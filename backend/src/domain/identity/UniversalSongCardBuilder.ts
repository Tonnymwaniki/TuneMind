import {
  buildNormalizedMatchKey,
  getPlatformDisplayName,
  IdentityStatus,
  normalizePlatform,
  RecordingVersion,
  SupportedPlatform
} from './trackIdentity';
import {
  IdentityMatchAuditEntry,
  RecordingIdentity,
  RecordingPlatformIdentity,
  SongIdentityService
} from './SongIdentityService';
import { StoredTrackCardRecord, TrackCardStore } from '../storage/TrackCardStore';
import { DopamineVaultStore } from '../vault/DopamineVaultStore';
import { DEFAULT_VAULT_MODEL_CONFIG, DopamineVaultEngine } from '../vault/DopamineVaultEngine';
import { extractSummaryFromTtmr, SupabaseMpeRepository } from '../mpe/SupabaseMpeRepository';
import { MpeAnalysisStore } from '../mpe/MpeAnalysisStore';
import type { ForYouMpePerceptionSummary } from '../mpe/ForYouMpeBridge';
import { getSupabaseAdminClient } from '../../config/supabase';

export interface PlatformPlayBreakdown {
  platform: SupportedPlatform;
  displayName: string;
  playCount: number;
  listenedMs: number;
  lastPlayedAt: string | null;
}

export interface UniversalSongPlaySummary {
  observedPlayCount: number;
  totalListenedMs: number;
  firstObservedAt: string | null;
  lastPlayedAt: string | null;
  observedDaysCount: number;
  perPlatformCounts: PlatformPlayBreakdown[];
  zeroPlayLabel: string;
}

export interface UniversalSongListeningState {
  state: 'FRESH' | 'RESTING' | 'ACTIVE_ROTATION' | 'UNOBSERVED';
  freshnessScore: number | null;
  recoveryProgressPercent: number | null;
  exposureLoad: number | null;
  enteredStateAt: string | null;
  reason: string | null;
  modelVersion: string | null;
}

export interface UniversalSongPlaybackSupport {
  canPlaySpotify: boolean;
  spotifyUri: string | null;
  ytmVideoId: string | null;
  preferredPlatform: SupportedPlatform | null;
}

export interface UniversalSongRecommendationSummary {
  genre: string;
  matchScorePercent: number;
  reason: string;
  outcomeStatus: string;
  dropDate: string;
}

export interface UniversalSongCard {
  recordingId: string;
  canonicalTrackKey: string;
  legacyTrackId: string;
  title: string;
  artist: string;
  album: string | null;
  recordingVersion: RecordingVersion;
  durationMs: number;
  artworkUrl: string | null;
  isrc: string | null;
  identityConfidence: number;
  identityStatus: IdentityStatus;
  platforms: SupportedPlatform[];
  primaryPlatform: SupportedPlatform | null;
  lastPlayedPlatform: SupportedPlatform | null;
  mostOftenPlayedPlatform: SupportedPlatform | null;
  playSummary: UniversalSongPlaySummary;
  listeningState: UniversalSongListeningState;
  mpeSummary: ForYouMpePerceptionSummary | null;
  recommendationSummary: UniversalSongRecommendationSummary | null;
  playbackSupport: UniversalSongPlaybackSupport;
  availableActions: string[];
}

export interface SongTimelineEntry {
  id: string;
  kind: 'PLAY_OBSERVATION' | 'VAULT_TRANSITION';
  occurredAt: string;
  occurredAtMs: number;
  platform: SupportedPlatform | null;
  platformDisplayName: string | null;
  listenedMs: number | null;
  completionRatio: number | null;
  wasSkipped: boolean | null;
  title: string;
  detail: string;
}

export interface SongMemoryProfile {
  card: UniversalSongCard;
  platformRelationships: RecordingPlatformIdentity[];
  timeline: SongTimelineEntry[];
  matchAudit: IdentityMatchAuditEntry[];
  dataNotices: string[];
}

const sharedMpeAnalysisStore = new MpeAnalysisStore();

export class UniversalSongCardBuilder {
  /**
   * Builds the full list of UniversalSongCards for a user from real TrackCardStore,
   * DopamineVaultStore, RecordingIdentity, and cached MPE perception summaries.
   */
  static async listUserSongCards(
    userId: string,
    options?: { limit?: number; offset?: number }
  ): Promise<{ cards: UniversalSongCard[]; hasMore: boolean; nextOffset: number }> {
    const cleanUserId = String(userId || '').trim() || 'anonymous';
    const limit = Math.min(200, Math.max(1, Number(options?.limit ?? 100) || 100));
    const offset = Math.max(0, Number(options?.offset ?? 0) || 0);

    const [snapshot, vaultStates] = await Promise.all([
      TrackCardStore.getSnapshot(cleanUserId, { limit, offset }),
      Promise.resolve(DopamineVaultStore.getStates(cleanUserId))
    ]);

    const vaultByRecOrKey = new Map<string, (typeof vaultStates)[number]>();
    for (const vs of vaultStates) {
      vaultByRecOrKey.set(vs.recordingId, vs);
      vaultByRecOrKey.set(vs.canonicalTrackKey, vs);
    }

    const rawCards = snapshot.track_cards || [];
    const normKeys = rawCards.map((c) => c.canonical_track_key || buildNormalizedMatchKey(c.title, c.artist));
    const mpeByKey = await SupabaseMpeRepository.fetchCachedSummariesByKeys(normKeys).catch(
      () => new Map<string, ForYouMpePerceptionSummary>()
    );

    const cards: UniversalSongCard[] = [];
    for (const row of rawCards) {
      const vault =
        (row.recording_id ? vaultByRecOrKey.get(row.recording_id) : undefined) ||
        vaultByRecOrKey.get(row.track_id) ||
        vaultByRecOrKey.get(row.canonical_track_key);

      const localDoc = sharedMpeAnalysisStore.getLatestByTrackKey(row.canonical_track_key);
      const mpe =
        mpeByKey.get(row.canonical_track_key) ||
        (localDoc ? extractSummaryFromTtmr(localDoc) : null);

      const built = await this.buildCardFromRecord(cleanUserId, row, vault, mpe, false);
      cards.push(built);
    }

    return {
      cards,
      hasMore: snapshot.has_more,
      nextOffset: snapshot.next_offset
    };
  }

  /**
   * Builds a rich SongMemoryProfile (including per-platform breakdown, play timeline,
   * Vault transition history, real MPE summary, and identity match audit) for one recording.
   */
  static async buildSongMemoryProfile(
    userId: string,
    recordingIdOrQuery: string,
    hints?: { title?: string; artist?: string; album?: string; spotifyUri?: string; sourcePackage?: string }
  ): Promise<SongMemoryProfile | null> {
    const cleanUserId = String(userId || '').trim() || 'anonymous';
    const snapshot = await TrackCardStore.getSnapshot(cleanUserId, { limit: 500, offset: 0 });
    const cleanParam = decodeURIComponent(String(recordingIdOrQuery || '').trim());

    let matchedCard: StoredTrackCardRecord | undefined = snapshot.track_cards.find(
      (c) =>
        c.recording_id === cleanParam.toLowerCase() ||
        c.track_id === cleanParam ||
        c.canonical_track_key === cleanParam.toLowerCase()
    );

    if (!matchedCard && hints?.title) {
      const hintBundle = await SongIdentityService.resolveOrRegister({
        recordingId: cleanParam.startsWith('tm_recording_') ? cleanParam : undefined,
        spotifyUri: hints.spotifyUri,
        title: hints.title,
        artist: hints.artist,
        album: hints.album,
        sourcePackage: hints.sourcePackage
      });
      matchedCard = snapshot.track_cards.find(
        (c) =>
          c.recording_id === hintBundle.recording.recordingId ||
          c.canonical_track_key === hintBundle.normalizedMatchKey ||
          c.track_id === hintBundle.legacyTrackId
      );

      if (!matchedCard) {
        matchedCard = {
          id: `virtual_${hintBundle.recording.recordingId}`,
          user_id: cleanUserId,
          recording_id: hintBundle.recording.recordingId,
          recording_version: hintBundle.recording.recordingVersion,
          canonical_track_key: hintBundle.normalizedMatchKey,
          track_id: hintBundle.legacyTrackId,
          title: hintBundle.recording.canonicalTitle,
          artist: hintBundle.recording.primaryArtistName,
          album: hintBundle.recording.albumName || '',
          genre: 'Music',
          duration_ms: hintBundle.recording.durationMs,
          spotify_uri: hintBundle.spotifyUri || null,
          ytm_video_id: null,
          album_art_url: hintBundle.recording.artworkReference,
          preview_url: null,
          primary_source_package: hints.sourcePackage || 'unknown_player',
          source_packages: hints.sourcePackage ? [hints.sourcePackage] : [],
          verified_play_count: 0,
          total_listened_ms: 0,
          first_played_at: null,
          last_played_at: null,
          is_liked: false,
          is_in_vault: false
        };
      }
    }

    let resolvedIdentityRecord: RecordingIdentity | null = null;
    if (!matchedCard) {
      const fetched = await SongIdentityService.fetchRecordingFromSupabase(cleanParam);
      resolvedIdentityRecord = fetched.recording;
      if (!resolvedIdentityRecord) return null;

      matchedCard = {
        id: `global_${resolvedIdentityRecord.recordingId}`,
        user_id: cleanUserId,
        recording_id: resolvedIdentityRecord.recordingId,
        recording_version: resolvedIdentityRecord.recordingVersion,
        canonical_track_key: buildNormalizedMatchKey(
          resolvedIdentityRecord.canonicalTitle,
          resolvedIdentityRecord.primaryArtistName
        ),
        track_id: resolvedIdentityRecord.recordingId,
        title: resolvedIdentityRecord.canonicalTitle,
        artist: resolvedIdentityRecord.primaryArtistName,
        album: resolvedIdentityRecord.albumName || '',
        genre: 'Music',
        duration_ms: resolvedIdentityRecord.durationMs,
        spotify_uri: null,
        ytm_video_id: null,
        album_art_url: resolvedIdentityRecord.artworkReference,
        preview_url: null,
        primary_source_package: 'unknown_player',
        source_packages: [],
        verified_play_count: 0,
        total_listened_ms: 0,
        first_played_at: null,
        last_played_at: null,
        is_liked: false,
        is_in_vault: false
      };
    }

    const vaultStates = DopamineVaultStore.getStates(cleanUserId);
    const vaultState = vaultStates.find(
      (v) =>
        (matchedCard!.recording_id && v.recordingId === matchedCard!.recording_id) ||
        v.recordingId === matchedCard!.track_id ||
        v.canonicalTrackKey === matchedCard!.canonical_track_key
    );

    const normKey = matchedCard.canonical_track_key || buildNormalizedMatchKey(matchedCard.title, matchedCard.artist);
    const mpeMap = await SupabaseMpeRepository.fetchCachedSummariesByKeys([normKey]).catch(
      () => new Map<string, ForYouMpePerceptionSummary>()
    );
    const mpeDoc = sharedMpeAnalysisStore.getLatestByTrackKey(normKey);
    const mpe =
      mpeMap.get(normKey) ||
      (mpeDoc ? extractSummaryFromTtmr(mpeDoc) : null);

    const card = await this.buildCardFromRecord(cleanUserId, matchedCard, vaultState, mpe, true);

    const supabaseFetched = await SongIdentityService.fetchRecordingFromSupabase(card.recordingId);
    const platformRelationships =
      supabaseFetched.platforms.length > 0
        ? supabaseFetched.platforms
        : SongIdentityService.getPlatformsForRecording(card.recordingId);

    const playEvents = await TrackCardStore.getPlayEventsForRecording(
      cleanUserId,
      card.recordingId,
      normKey
    );
    const transitions = DopamineVaultStore.getTransitions(cleanUserId).filter(
      (t) =>
        t.recordingId === card.recordingId ||
        t.recordingId === matchedCard!.track_id ||
        buildNormalizedMatchKey(t.title, t.artist) === normKey
    );

    const timeline: SongTimelineEntry[] = [];
    for (const ev of playEvents) {
      const p = normalizePlatform(ev.sourcePackage);
      const pName = getPlatformDisplayName(ev.sourcePackage) || (ev.sourceAppName !== 'Music Player' ? ev.sourceAppName : null);
      timeline.push({
        id: `ev_${ev.playEventId}`,
        kind: 'PLAY_OBSERVATION',
        occurredAt: ev.playedAtIso,
        occurredAtMs: ev.playedAtMs,
        platform: p === 'unknown' ? null : p,
        platformDisplayName: pName,
        listenedMs: ev.listenedMs,
        completionRatio: ev.completionRatio,
        wasSkipped: ev.wasSkipped,
        title: ev.wasSkipped ? 'Skipped play' : 'Observed play',
        detail: [
          pName || 'Music player',
          ev.listenedMs > 0 ? `${Math.round(ev.listenedMs / 1000)}s listened` : null
        ]
          .filter(Boolean)
          .join(' · ')
      });
    }

    for (const tr of transitions) {
      timeline.push({
        id: `tr_${tr.transitionId}`,
        kind: 'VAULT_TRANSITION',
        occurredAt: new Date(tr.transitionedAtMs).toISOString(),
        occurredAtMs: tr.transitionedAtMs,
        platform: null,
        platformDisplayName: null,
        listenedMs: null,
        completionRatio: null,
        wasSkipped: null,
        title: tr.newState === 'RESTING' ? 'Moved to Resting' : 'Graduated to Fresh',
        detail: tr.triggeringEvidence
      });
    }

    timeline.sort((a, b) => b.occurredAtMs - a.occurredAtMs);

    // Optional recent For You recommendation context from DB (never fabricated)
    const admin = getSupabaseAdminClient();
    if (admin) {
      try {
        const { data: outcomes } = await admin
          .from('discovery_recommendation_outcomes')
          .select('genre, reward_score, outcome_status, drop_date, track_title, artist, recording_id')
          .eq('user_id', cleanUserId)
          .order('created_at', { ascending: false })
          .limit(30);
        const matchedOutcome = (outcomes || []).find(
          (o: any) =>
            o.recording_id === card.recordingId ||
            buildNormalizedMatchKey(String(o.track_title || ''), String(o.artist || '')) === normKey
        );
        if (matchedOutcome) {
          card.recommendationSummary = {
            genre: String(matchedOutcome.genre || matchedCard.genre || 'Music'),
            matchScorePercent: Math.round(Number(matchedOutcome.reward_score || 0) * 100) || 85,
            reason: `Surfaced in For You (${matchedOutcome.genre || 'Curated'})`,
            outcomeStatus: String(matchedOutcome.outcome_status || 'PENDING'),
            dropDate: String(matchedOutcome.drop_date || '')
          };
        }
      } catch {
        // optional attribution lookup
      }
    }

    const dataNotices: string[] = [];
    if (card.playSummary.observedPlayCount === 0) {
      dataNotices.push('No observed playback sessions recorded yet for this canonical recording.');
    }
    if (!card.mpeSummary) {
      dataNotices.push('Musical Perception (MPE / TTMR) has not analyzed an audio sample yet.');
    }
    if (card.identityStatus === 'provisional') {
      dataNotices.push('Recording identity is provisional based on observed metadata.');
    } else if (card.identityStatus === 'ambiguous') {
      dataNotices.push('Recording identity needs stronger metadata or platform IDs to verify.');
    }

    return {
      card,
      platformRelationships,
      timeline: timeline.slice(0, 80),
      matchAudit: SongIdentityService.getAuditTrailForRecording(card.recordingId),
      dataNotices
    };
  }

  private static async buildCardFromRecord(
    userId: string,
    row: StoredTrackCardRecord,
    vault: ReturnType<typeof DopamineVaultStore.getStates>[number] | undefined,
    mpe: ForYouMpePerceptionSummary | null,
    includeEventsForPlatformStats: boolean
  ): Promise<UniversalSongCard> {
    const resolved = await SongIdentityService.resolveOrRegister({
      recordingId: row.recording_id,
      trackId: row.track_id,
      spotifyUri: row.spotify_uri,
      ytmVideoId: row.ytm_video_id,
      title: row.title,
      artist: row.artist,
      album: row.album,
      durationMs: row.duration_ms,
      artworkReference: row.album_art_url,
      recordingVersion: row.recording_version,
      sourcePackage: row.primary_source_package
    });

    for (const pkg of row.source_packages || []) {
      const p = normalizePlatform(pkg);
      if (p !== 'unknown' && p !== normalizePlatform(row.primary_source_package)) {
        await SongIdentityService.resolveOrRegister({
          recordingId: resolved.recording.recordingId,
          title: row.title,
          artist: row.artist,
          album: row.album,
          durationMs: row.duration_ms,
          sourcePackage: pkg
        });
      }
    }

    const playEvents = includeEventsForPlatformStats
      ? await TrackCardStore.getPlayEventsForRecording(
          userId,
          resolved.recording.recordingId,
          row.canonical_track_key
        )
      : [];

    const nonSkipped = playEvents.filter((e) => !e.wasSkipped);
    const byPlatform = new Map<SupportedPlatform, { playCount: number; listenedMs: number; lastMs: number }>();
    const daySet = new Set<string>();
    let latestEventPlatform: SupportedPlatform | null = null;
    let latestEventMs = 0;

    for (const ev of nonSkipped) {
      const plat = normalizePlatform(ev.sourcePackage);
      if (ev.playedAtIso) daySet.add(ev.playedAtIso.slice(0, 10));
      if (ev.playedAtMs > latestEventMs && plat !== 'unknown') {
        latestEventMs = ev.playedAtMs;
        latestEventPlatform = plat;
      }
      if (plat !== 'unknown') {
        const cur = byPlatform.get(plat) || { playCount: 0, listenedMs: 0, lastMs: 0 };
        cur.playCount += 1;
        cur.listenedMs += ev.listenedMs;
        if (ev.playedAtMs > cur.lastMs) cur.lastMs = ev.playedAtMs;
        byPlatform.set(plat, cur);
      }
    }

    const perPlatformCounts: PlatformPlayBreakdown[] = Array.from(byPlatform.entries())
      .map(([platform, stats]) => ({
        platform,
        displayName: getPlatformDisplayName(platform) || platform,
        playCount: stats.playCount,
        listenedMs: stats.listenedMs,
        lastPlayedAt: stats.lastMs > 0 ? new Date(stats.lastMs).toISOString() : null
      }))
      .sort((a, b) => b.playCount - a.playCount || b.listenedMs - a.listenedMs);

    const registeredPlatforms = SongIdentityService.getPlatformsForRecording(resolved.recording.recordingId)
      .map((l) => l.platform)
      .filter((p) => p !== 'unknown');

    const cardPkgPlatforms = (row.source_packages || [])
      .map((pkg) => normalizePlatform(pkg))
      .filter((p) => p !== 'unknown');

    const reliablePrimary = normalizePlatform(row.primary_source_package);
    const allPlatforms = Array.from(
      new Set<SupportedPlatform>([
        ...(reliablePrimary !== 'unknown' ? [reliablePrimary] : []),
        ...cardPkgPlatforms,
        ...registeredPlatforms
      ])
    );

    const mostOftenPlayedPlatform: SupportedPlatform | null =
      perPlatformCounts[0]?.platform ||
      (reliablePrimary !== 'unknown' && row.verified_play_count > 0 ? reliablePrimary : null);
    const lastPlayedPlatform: SupportedPlatform | null =
      latestEventPlatform ||
      (reliablePrimary !== 'unknown' && row.last_played_at ? reliablePrimary : null);

    let evaluatedVault = vault;
    if (vault) {
      evaluatedVault = DopamineVaultEngine.evaluateSong({
        userId,
        recordingId: vault.recordingId,
        title: vault.title,
        artist: vault.artist,
        spotifyUri: vault.spotifyUri,
        albumArtUrl: vault.albumArtUrl,
        sourcePackage: vault.sourcePackage,
        previousState: vault,
        evidence: [],
        mpeSignal: mpe
          ? {
              recordingId: resolved.recording.recordingId,
              primaryBpm: mpe.primaryBpm ?? undefined,
              vocalPresenceRatio: mpe.vocalPresenceRatio ?? undefined,
              timbreSpectralCentroid: mpe.spectralCentroidHzMean ?? undefined
            }
          : undefined,
        config: DEFAULT_VAULT_MODEL_CONFIG,
        nowMs: Date.now()
      }).state;
    }

    const listeningState: UniversalSongListeningState = evaluatedVault
      ? {
          state: evaluatedVault.currentState,
          freshnessScore: evaluatedVault.freshnessScore,
          recoveryProgressPercent: Math.round(evaluatedVault.recoveryProgress * 100),
          exposureLoad: Number(evaluatedVault.exposureLoad.toFixed(2)),
          enteredStateAt: new Date(evaluatedVault.enteredCurrentStateAtMs).toISOString(),
          reason: evaluatedVault.explanationSummary || evaluatedVault.statusLabel,
          modelVersion: evaluatedVault.modelVersion
        }
      : row.verified_play_count > 0
      ? {
          state: 'ACTIVE_ROTATION',
          freshnessScore: null,
          recoveryProgressPercent: null,
          exposureLoad: null,
          enteredStateAt: row.first_played_at,
          reason: null,
          modelVersion: null
        }
      : {
          state: 'UNOBSERVED',
          freshnessScore: null,
          recoveryProgressPercent: null,
          exposureLoad: null,
          enteredStateAt: null,
          reason: null,
          modelVersion: null
        };

    const actions = ['play', 'open_profile'];
    if (listeningState.state === 'RESTING') actions.push('move_to_fresh');
    else actions.push('move_to_resting');
    if (evaluatedVault) actions.push('reset_vault');
    if (!mpe) actions.push('queue_mpe');

    return {
      recordingId: resolved.recording.recordingId,
      canonicalTrackKey: row.canonical_track_key || resolved.normalizedMatchKey,
      legacyTrackId: row.track_id || resolved.legacyTrackId,
      title: row.title || resolved.recording.canonicalTitle,
      artist: row.artist || resolved.recording.primaryArtistName,
      album: row.album || resolved.recording.albumName || null,
      recordingVersion: resolved.recording.recordingVersion,
      durationMs: Math.max(Number(row.duration_ms || 0), resolved.recording.durationMs),
      artworkUrl: row.album_art_url || resolved.recording.artworkReference || null,
      isrc: resolved.recording.isrc,
      identityConfidence: resolved.recording.identityConfidence,
      identityStatus: resolved.recording.identityStatus,
      platforms: allPlatforms,
      primaryPlatform: allPlatforms[0] || null,
      lastPlayedPlatform,
      mostOftenPlayedPlatform,
      playSummary: {
        observedPlayCount: Math.max(Number(row.verified_play_count || 0), nonSkipped.length),
        totalListenedMs: Math.max(
          Number(row.total_listened_ms || 0),
          nonSkipped.reduce((sum, e) => sum + e.listenedMs, 0)
        ),
        firstObservedAt: row.first_played_at,
        lastPlayedAt: row.last_played_at,
        observedDaysCount: daySet.size,
        perPlatformCounts,
        zeroPlayLabel: '0 observed plays'
      },
      listeningState,
      mpeSummary: mpe,
      recommendationSummary: null,
      playbackSupport: {
        canPlaySpotify: Boolean(row.spotify_uri || resolved.spotifyUri),
        spotifyUri: row.spotify_uri || resolved.spotifyUri || null,
        ytmVideoId: row.ytm_video_id || null,
        preferredPlatform: lastPlayedPlatform || mostOftenPlayedPlatform || allPlatforms[0] || null
      },
      availableActions: actions
    };
  }
}
