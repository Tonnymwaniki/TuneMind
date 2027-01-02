import crypto from 'crypto';
import { getSupabaseAdminClient } from '../../config/supabase';
import {
  buildTmRecordingIdFromKey,
  extractSpotifyBase62Id,
  IdentityStatus,
  isTmRecordingId,
  normalizePlatform,
  RecordingVersion,
  resolveCanonicalTrackIdentity,
  SupportedPlatform
} from './trackIdentity';

export interface RecordingIdentity {
  recordingId: string;
  canonicalTitle: string;
  primaryArtistId: string | null;
  primaryArtistName: string;
  albumId: string | null;
  albumName: string | null;
  durationMs: number;
  artworkReference: string | null;
  recordingVersion: RecordingVersion;
  versionQualifier: string;
  versionAwareKey: string;
  isrc: string | null;
  identityConfidence: number;
  identityStatus: IdentityStatus;
  createdAt: string;
  updatedAt: string;
  schemaVersion: 'tm.recording/v1';
}

export type MatchingMethod =
  | 'isrc'
  | 'external_id'
  | 'strict_metadata'
  | 'duration_assisted'
  | 'unresolved';

export type VerificationStatus = 'verified' | 'provisional' | 'unverified' | 'ambiguous';

export interface RecordingPlatformIdentity {
  platformIdentityId: string;
  recordingId: string;
  platform: SupportedPlatform;
  externalTrackId: string | null;
  externalAlbumId: string | null;
  externalArtistId: string | null;
  sourceMetadata: Record<string, unknown>;
  matchingMethod: MatchingMethod;
  matchingConfidence: number;
  verificationStatus: VerificationStatus;
  firstObservedAt: string;
  lastObservedAt: string;
}

export interface IdentityMatchAuditEntry {
  recordingId: string;
  candidateTitle: string;
  candidateArtist: string;
  platform: SupportedPlatform;
  externalTrackId: string | null;
  decision: 'matched_existing' | 'created_new' | 'kept_separate_version' | 'kept_separate_ambiguous';
  matchingMethod: MatchingMethod;
  confidence: number;
  reason: string;
  createdAt: string;
}

export interface ResolveRecordingRequest {
  recordingId?: string | null;
  trackId?: string | null;
  spotifyUri?: string | null;
  ytmVideoId?: string | null;
  externalTrackId?: string | null;
  externalAlbumId?: string | null;
  externalArtistId?: string | null;
  isrc?: string | null;
  title?: string | null;
  artist?: string | null;
  album?: string | null;
  durationMs?: number | null;
  artworkReference?: string | null;
  recordingVersion?: RecordingVersion | string | null;
  platform?: string | null;
  sourcePackage?: string | null;
  sourceMetadata?: Record<string, unknown>;
}

export interface ResolvedRecordingBundle {
  recording: RecordingIdentity;
  platformIdentity: RecordingPlatformIdentity | null;
  legacyTrackId: string;
  spotifyUri?: string;
  normalizedMatchKey: string;
  matchDecision: IdentityMatchAuditEntry['decision'];
  matchReason: string;
}

const DURATION_CONFLICT_MS = 15_000;

function makePlatformIdentityId(
  recordingId: string,
  platform: SupportedPlatform,
  externalTrackId: string | null
): string {
  const seed = `${recordingId}|${platform}|${externalTrackId || ''}`;
  const hash = crypto.createHash('sha256').update(seed).digest('hex').slice(0, 16);
  return `tm_plat_${hash}`;
}

export class SongIdentityService {
  private static recordingsById = new Map<string, RecordingIdentity>();
  private static recordingsByVersionKey = new Map<string, string[]>();
  private static recordingsByBaseKey = new Map<string, string[]>();
  private static recordingIdByIsrc = new Map<string, string>();
  private static platformIndex = new Map<string, RecordingPlatformIdentity>(); // `${platform}|${extId}`
  private static platformLinksByRecording = new Map<string, RecordingPlatformIdentity[]>();
  private static legacyAliasToRecordingId = new Map<string, string>();
  private static persistedRecordingFp = new Map<string, string>();
  private static persistedPlatformFp = new Map<string, string>();
  private static readonly MAX_PERSIST_CACHE = 5_000;
  private static auditLog: IdentityMatchAuditEntry[] = [];

  static clearInMemoryStateForTests(): void {
    this.recordingsById.clear();
    this.recordingsByVersionKey.clear();
    this.recordingsByBaseKey.clear();
    this.recordingIdByIsrc.clear();
    this.platformIndex.clear();
    this.platformLinksByRecording.clear();
    this.legacyAliasToRecordingId.clear();
    this.auditLog = [];
  }

  private static extractExternalTrackId(req: ResolveRecordingRequest, platform: SupportedPlatform, resolvedSpotifyUri?: string): string | null {
    if (req.externalTrackId && req.externalTrackId.trim()) return req.externalTrackId.trim();
    if (platform === 'spotify' && resolvedSpotifyUri) {
      return extractSpotifyBase62Id(resolvedSpotifyUri) || resolvedSpotifyUri;
    }
    if (platform === 'youtube_music' && req.ytmVideoId && req.ytmVideoId.trim()) {
      return req.ytmVideoId.trim();
    }
    const rawTid = (req.trackId || '').trim();
    if (rawTid && !rawTid.startsWith('trk:') && !isTmRecordingId(rawTid)) {
      return rawTid;
    }
    return null;
  }

  /**
   * Resolves (or conservatively registers) a canonical RecordingIdentity and links any
   * reliable platform observation without merging distinct recording versions or guessing.
   */
  static async resolveOrRegister(req: ResolveRecordingRequest): Promise<ResolvedRecordingBundle> {
    const nowIso = new Date().toISOString();
    const identity = resolveCanonicalTrackIdentity({
      recordingId: req.recordingId,
      trackId: req.trackId,
      spotifyUri: req.spotifyUri,
      isrc: req.isrc,
      title: req.title,
      artist: req.artist,
      album: req.album,
      durationMs: req.durationMs,
      recordingVersion: req.recordingVersion
    });

    const platform = normalizePlatform(req.platform || req.sourcePackage);
    const cleanIsrc = req.isrc ? req.isrc.trim().toUpperCase() : null;
    const cleanDuration = Math.max(0, Math.round(Number(req.durationMs || 0) || 0));
    const externalTrackId = this.extractExternalTrackId(req, platform, identity.spotifyUri);

    let matchedRecording: RecordingIdentity | undefined;
    let matchingMethod: MatchingMethod = 'strict_metadata';
    let matchDecision: IdentityMatchAuditEntry['decision'] = 'created_new';
    let matchReason = 'Created canonical recording identity from version-aware metadata.';

    // 1. Direct canonical tm_recording_... lookup
    if (isTmRecordingId(req.recordingId)) {
      matchedRecording = this.recordingsById.get(req.recordingId!.trim().toLowerCase());
      if (matchedRecording) {
        matchingMethod = 'strict_metadata';
        matchDecision = 'matched_existing';
        matchReason = 'Matched existing canonical tm_recording_ identifier.';
      }
    }

    // 2. ISRC exact match (keeping recording version guarded)
    if (!matchedRecording && cleanIsrc) {
      const byIsrcId = this.recordingIdByIsrc.get(cleanIsrc);
      const candidate = byIsrcId ? this.recordingsById.get(byIsrcId) : undefined;
      if (candidate && candidate.recordingVersion === identity.recordingVersion) {
        matchedRecording = candidate;
        matchingMethod = 'isrc';
        matchDecision = 'matched_existing';
        matchReason = `Matched existing recording by ISRC (${cleanIsrc}).`;
      }
    }

    // 3. Exact platform + externalTrackId match
    if (!matchedRecording && platform !== 'unknown' && externalTrackId) {
      const platRec = this.platformIndex.get(`${platform}|${externalTrackId}`);
      if (platRec) {
        const candidate = this.recordingsById.get(platRec.recordingId);
        if (candidate) {
          matchedRecording = candidate;
          matchingMethod = 'external_id';
          matchDecision = 'matched_existing';
          matchReason = `Matched existing recording via ${platform} external ID (${externalTrackId}).`;
        }
      }
    }

    // 4. Version-aware metadata match with duration guard & explicit version-separation checks
    if (!matchedRecording) {
      const sameVersionIds = this.recordingsByVersionKey.get(identity.versionAwareKey) || [];
      for (const candidateId of sameVersionIds) {
        const candidate = this.recordingsById.get(candidateId);
        if (!candidate) continue;
        if (
          cleanDuration > 0 &&
          candidate.durationMs > 0 &&
          Math.abs(cleanDuration - candidate.durationMs) > DURATION_CONFLICT_MS
        ) {
          matchDecision = 'kept_separate_ambiguous';
          matchReason = `Kept separate due to duration divergence (${cleanDuration}ms vs ${candidate.durationMs}ms).`;
          continue;
        }
        matchedRecording = candidate;
        matchingMethod = cleanDuration > 0 && candidate.durationMs > 0 ? 'duration_assisted' : 'strict_metadata';
        matchDecision = 'matched_existing';
        matchReason = `Matched existing ${identity.recordingVersion} recording across platforms.`;
        break;
      }

      // Check whether we intentionally avoided merging with a DIFFERENT version of the same song
      if (!matchedRecording) {
        const sameBaseIds = this.recordingsByBaseKey.get(identity.normalizedMatchKey) || [];
        if (sameBaseIds.length > 0 && matchDecision !== 'kept_separate_ambiguous') {
          const existing = this.recordingsById.get(sameBaseIds[0]);
          if (existing && (existing.recordingVersion !== identity.recordingVersion || existing.versionQualifier !== identity.versionQualifier)) {
            matchDecision = 'kept_separate_version';
            matchReason = `Distinguished '${identity.recordingVersion}' (${identity.canonicalTitle}) from existing '${existing.recordingVersion}' recording.`;
          }
        }
      }
    }

    let finalRecordingId = matchedRecording?.recordingId || identity.recordingId;
    if (!matchedRecording && matchDecision === 'kept_separate_ambiguous' && cleanDuration > 0) {
      finalRecordingId = buildTmRecordingIdFromKey(`${identity.versionAwareKey}|dur=${Math.round(cleanDuration / 10000)}`);
    }

    let confidence = identity.identityConfidence;
    if (matchingMethod === 'isrc') confidence = Math.max(confidence, 0.98);
    else if (matchingMethod === 'external_id') confidence = Math.max(confidence, 0.95);
    else if (matchingMethod === 'duration_assisted') confidence = Math.max(confidence, 0.91);
    else if (matchDecision === 'kept_separate_ambiguous') confidence = Math.min(confidence, 0.62);

    const status: IdentityStatus =
      confidence >= 0.88 ? 'verified' :
      identity.identityStatus === 'ambiguous' || matchDecision === 'kept_separate_ambiguous' ? 'ambiguous' :
      'provisional';

    const storedRecording: RecordingIdentity = matchedRecording
      ? {
          ...matchedRecording,
          albumName: matchedRecording.albumName || (req.album?.trim() || null),
          durationMs: matchedRecording.durationMs || cleanDuration,
          artworkReference: matchedRecording.artworkReference || (req.artworkReference?.trim() || null),
          isrc: matchedRecording.isrc || cleanIsrc,
          identityConfidence: Math.max(matchedRecording.identityConfidence, confidence),
          identityStatus: matchedRecording.identityStatus === 'verified' ? 'verified' : status,
          updatedAt: nowIso
        }
      : {
          recordingId: finalRecordingId,
          canonicalTitle: identity.canonicalTitle,
          primaryArtistId: null,
          primaryArtistName: identity.primaryArtistName,
          albumId: req.externalAlbumId?.trim() || null,
          albumName: req.album?.trim() || null,
          durationMs: cleanDuration,
          artworkReference: req.artworkReference?.trim() || null,
          recordingVersion: identity.recordingVersion,
          versionQualifier: identity.versionQualifier,
          versionAwareKey: identity.versionAwareKey,
          isrc: cleanIsrc,
          identityConfidence: Number(confidence.toFixed(3)),
          identityStatus: status,
          createdAt: nowIso,
          updatedAt: nowIso,
          schemaVersion: 'tm.recording/v1'
        };

    this.recordingsById.set(storedRecording.recordingId, storedRecording);
    this.addToIndex(this.recordingsByVersionKey, storedRecording.versionAwareKey, storedRecording.recordingId);
    this.addToIndex(this.recordingsByBaseKey, identity.normalizedMatchKey, storedRecording.recordingId);
    if (storedRecording.isrc) {
      this.recordingIdByIsrc.set(storedRecording.isrc, storedRecording.recordingId);
    }
    this.legacyAliasToRecordingId.set(identity.trackId, storedRecording.recordingId);
    this.legacyAliasToRecordingId.set(identity.normalizedMatchKey, storedRecording.recordingId);
    if (identity.spotifyUri) {
      this.legacyAliasToRecordingId.set(identity.spotifyUri, storedRecording.recordingId);
    }

    // Attach platform relationship ONLY when a known platform is observed
    let platformLink: RecordingPlatformIdentity | null = null;
    if (platform !== 'unknown') {
      const pId = makePlatformIdentityId(storedRecording.recordingId, platform, externalTrackId);
      const existingLinks = this.platformLinksByRecording.get(storedRecording.recordingId) || [];
      const existingSame = existingLinks.find(
        (l) => l.platform === platform && (l.externalTrackId || null) === (externalTrackId || null)
      );

      const linkConfidence = externalTrackId ? Math.max(confidence, 0.90) : Math.min(confidence, 0.78);
      const linkMethod: MatchingMethod = externalTrackId
        ? (matchingMethod === 'isrc' ? 'isrc' : 'external_id')
        : (cleanDuration > 0 ? 'duration_assisted' : 'strict_metadata');
      const verification: VerificationStatus =
        linkConfidence >= 0.88 ? 'verified' :
        linkConfidence >= 0.70 ? 'provisional' : 'unverified';

      platformLink = existingSame
        ? {
            ...existingSame,
            externalAlbumId: existingSame.externalAlbumId || req.externalAlbumId?.trim() || null,
            externalArtistId: existingSame.externalArtistId || req.externalArtistId?.trim() || null,
            sourceMetadata: { ...existingSame.sourceMetadata, ...(req.sourceMetadata || {}) },
            matchingConfidence: Math.max(existingSame.matchingConfidence, Number(linkConfidence.toFixed(3))),
            verificationStatus: existingSame.verificationStatus === 'verified' ? 'verified' : verification,
            lastObservedAt: nowIso
          }
        : {
            platformIdentityId: pId,
            recordingId: storedRecording.recordingId,
            platform,
            externalTrackId,
            externalAlbumId: req.externalAlbumId?.trim() || null,
            externalArtistId: req.externalArtistId?.trim() || null,
            sourceMetadata: {
              ...(req.sourceMetadata || {}),
              ...(req.sourcePackage ? { sourcePackage: req.sourcePackage } : {}),
              ...(identity.spotifyUri && platform === 'spotify' ? { spotifyUri: identity.spotifyUri } : {})
            },
            matchingMethod: linkMethod,
            matchingConfidence: Number(linkConfidence.toFixed(3)),
            verificationStatus: verification,
            firstObservedAt: nowIso,
            lastObservedAt: nowIso
          };

      const filtered = existingLinks.filter((l) => l.platformIdentityId !== platformLink!.platformIdentityId);
      filtered.push(platformLink);
      this.platformLinksByRecording.set(storedRecording.recordingId, filtered);
      if (externalTrackId) {
        this.platformIndex.set(`${platform}|${externalTrackId}`, platformLink);
      }
    }

    const audit: IdentityMatchAuditEntry = {
      recordingId: storedRecording.recordingId,
      candidateTitle: identity.canonicalTitle,
      candidateArtist: identity.primaryArtistName,
      platform,
      externalTrackId,
      decision: matchDecision,
      matchingMethod,
      confidence: storedRecording.identityConfidence,
      reason: matchReason,
      createdAt: nowIso
    };
    this.auditLog.push(audit);
    if (this.auditLog.length > 1000) this.auditLog.shift();

    // Best-effort non-blocking Supabase persistence
    void this.persistToSupabase(storedRecording, platformLink, audit);

    return {
      recording: storedRecording,
      platformIdentity: platformLink,
      legacyTrackId: identity.trackId,
      spotifyUri: identity.spotifyUri,
      normalizedMatchKey: identity.normalizedMatchKey,
      matchDecision,
      matchReason
    };
  }

  static getByRecordingId(recordingIdOrAlias: string): RecordingIdentity | null {
    const clean = (recordingIdOrAlias || '').trim();
    if (!clean) return null;
    const direct = this.recordingsById.get(clean.toLowerCase());
    if (direct) return direct;
    const mappedId = this.legacyAliasToRecordingId.get(clean) || this.legacyAliasToRecordingId.get(clean.toLowerCase());
    return mappedId ? this.recordingsById.get(mappedId) || null : null;
  }

  static getPlatformsForRecording(recordingId: string): RecordingPlatformIdentity[] {
    return [...(this.platformLinksByRecording.get(recordingId.toLowerCase()) || [])];
  }

  static getAuditTrailForRecording(recordingId: string): IdentityMatchAuditEntry[] {
    return this.auditLog.filter((a) => a.recordingId === recordingId.toLowerCase());
  }

  static async fetchRecordingFromSupabase(recordingId: string): Promise<{
    recording: RecordingIdentity | null;
    platforms: RecordingPlatformIdentity[];
  }> {
    const inMem = this.getByRecordingId(recordingId);
    if (inMem) {
      return {
        recording: inMem,
        platforms: this.getPlatformsForRecording(inMem.recordingId)
      };
    }

    const admin = getSupabaseAdminClient();
    if (!admin) return { recording: null, platforms: [] };

    try {
      const cleanId = recordingId.trim().toLowerCase();
      const { data: recRow } = await admin
        .from('recording_identities')
        .select('*')
        .eq('recording_id', cleanId)
        .maybeSingle();

      if (!recRow) return { recording: null, platforms: [] };

      const recording: RecordingIdentity = {
        recordingId: String(recRow.recording_id),
        canonicalTitle: String(recRow.canonical_title || 'Unknown Track'),
        primaryArtistId: recRow.primary_artist_id ? String(recRow.primary_artist_id) : null,
        primaryArtistName: String(recRow.primary_artist_name || 'Unknown Artist'),
        albumId: recRow.album_id ? String(recRow.album_id) : null,
        albumName: recRow.album_name ? String(recRow.album_name) : null,
        durationMs: Number(recRow.duration_ms || 0),
        artworkReference: recRow.artwork_reference ? String(recRow.artwork_reference) : null,
        recordingVersion: (recRow.recording_version || 'studio') as RecordingVersion,
        versionQualifier: String(recRow.version_qualifier || ''),
        versionAwareKey: String(recRow.version_aware_key || ''),
        isrc: recRow.isrc ? String(recRow.isrc) : null,
        identityConfidence: Number(recRow.identity_confidence ?? 0.84),
        identityStatus: (recRow.identity_status || 'provisional') as IdentityStatus,
        createdAt: String(recRow.created_at || new Date().toISOString()),
        updatedAt: String(recRow.updated_at || new Date().toISOString()),
        schemaVersion: 'tm.recording/v1'
      };
      this.recordingsById.set(recording.recordingId, recording);

      const { data: platRows } = await admin
        .from('recording_platform_identities')
        .select('*')
        .eq('recording_id', recording.recordingId);

      const platforms: RecordingPlatformIdentity[] = (platRows || []).map((p: any) => ({
        platformIdentityId: String(p.platform_identity_id),
        recordingId: String(p.recording_id),
        platform: normalizePlatform(p.platform),
        externalTrackId: p.external_track_id ? String(p.external_track_id) : null,
        externalAlbumId: p.external_album_id ? String(p.external_album_id) : null,
        externalArtistId: p.external_artist_id ? String(p.external_artist_id) : null,
        sourceMetadata: (p.source_metadata && typeof p.source_metadata === 'object') ? p.source_metadata : {},
        matchingMethod: (p.matching_method || 'strict_metadata') as MatchingMethod,
        matchingConfidence: Number(p.matching_confidence ?? 0.85),
        verificationStatus: (p.verification_status || 'provisional') as VerificationStatus,
        firstObservedAt: String(p.first_observed_at || recording.createdAt),
        lastObservedAt: String(p.last_observed_at || recording.updatedAt)
      }));
      this.platformLinksByRecording.set(recording.recordingId, platforms);
      return { recording, platforms };
    } catch {
      return { recording: null, platforms: [] };
    }
  }

  private static addToIndex(map: Map<string, string[]>, key: string, id: string): void {
    if (!key) return;
    const list = map.get(key) || [];
    if (!list.includes(id)) {
      list.push(id);
      map.set(key, list);
    }
  }

  private static recordingFingerprint(rec: RecordingIdentity): string {
    return [
      rec.canonicalTitle,
      rec.primaryArtistName,
      rec.albumName || '',
      rec.durationMs,
      rec.artworkReference || '',
      rec.recordingVersion,
      rec.versionQualifier,
      rec.isrc || '',
      rec.identityConfidence,
      rec.identityStatus
    ].join('|');
  }

  private static platformFingerprint(p: RecordingPlatformIdentity): string {
    return [
      p.recordingId,
      p.platform,
      p.externalTrackId || '',
      p.externalAlbumId || '',
      p.externalArtistId || '',
      p.matchingMethod,
      p.matchingConfidence,
      p.verificationStatus
    ].join('|');
  }

  private static putBounded(map: Map<string, string>, key: string, val: string): void {
    if (map.size >= this.MAX_PERSIST_CACHE && !map.has(key)) {
      const oldest = map.keys().next().value;
      if (oldest !== undefined) map.delete(oldest);
    }
    map.set(key, val);
  }

  private static async persistToSupabase(
    rec: RecordingIdentity,
    platformLink: RecordingPlatformIdentity | null,
    audit: IdentityMatchAuditEntry
  ): Promise<void> {
    const admin = getSupabaseAdminClient();
    if (!admin) return;
    try {
      const recFp = this.recordingFingerprint(rec);
      if (this.persistedRecordingFp.get(rec.recordingId) !== recFp) {
        this.putBounded(this.persistedRecordingFp, rec.recordingId, recFp);
        await admin.from('recording_identities').upsert({
          recording_id: rec.recordingId,
          canonical_title: rec.canonicalTitle,
          primary_artist_id: rec.primaryArtistId,
          primary_artist_name: rec.primaryArtistName,
          album_id: rec.albumId,
          album_name: rec.albumName,
          duration_ms: rec.durationMs,
          artwork_reference: rec.artworkReference,
          recording_version: rec.recordingVersion,
          version_qualifier: rec.versionQualifier,
          version_aware_key: rec.versionAwareKey,
          isrc: rec.isrc,
          identity_confidence: rec.identityConfidence,
          identity_status: rec.identityStatus,
          schema_version: rec.schemaVersion,
          updated_at: rec.updatedAt
        }, { onConflict: 'recording_id', ignoreDuplicates: true });
      }

      if (platformLink) {
        const platFp = this.platformFingerprint(platformLink);
        if (this.persistedPlatformFp.get(platformLink.platformIdentityId) !== platFp) {
          this.putBounded(this.persistedPlatformFp, platformLink.platformIdentityId, platFp);
          await admin.from('recording_platform_identities').upsert({
            platform_identity_id: platformLink.platformIdentityId,
            recording_id: platformLink.recordingId,
            platform: platformLink.platform,
            external_track_id: platformLink.externalTrackId,
            external_album_id: platformLink.externalAlbumId,
            external_artist_id: platformLink.externalArtistId,
            source_metadata: platformLink.sourceMetadata,
            matching_method: platformLink.matchingMethod,
            matching_confidence: platformLink.matchingConfidence,
            verification_status: platformLink.verificationStatus,
            first_observed_at: platformLink.firstObservedAt,
            last_observed_at: platformLink.lastObservedAt
          }, { onConflict: 'platform_identity_id', ignoreDuplicates: true });
        }
      }

      // Only log genuinely interesting disambiguation conflicts — never flood audit_log on routine syncs/restarts.
      if (audit.decision === 'kept_separate_version' || audit.decision === 'kept_separate_ambiguous') {
        await admin.from('identity_match_audit_log').insert({
          recording_id: audit.recordingId,
          candidate_title: audit.candidateTitle,
          candidate_artist: audit.candidateArtist,
          platform: audit.platform,
          external_track_id: audit.externalTrackId,
          decision: audit.decision,
          matching_method: audit.matchingMethod,
          confidence: audit.confidence,
          reason: audit.reason
        });
      }
    } catch {
      // Non-fatal: Supabase schema migration might not yet be applied on a user's project
    }
  }
}
