import { getLiveSupabaseClient } from '../../config/supabase';
import { resolveCanonicalTrackIdentity } from '../identity/trackIdentity';
import {
  DEFAULT_VAULT_MODEL_CONFIG,
  DopamineVaultEngine,
  EvidenceQuality,
  UserSongVaultState,
  VaultListeningEvidence,
  VaultModelConfiguration,
  VaultSongState,
  VaultStateTransition,
  normalizeVaultKey
} from './DopamineVaultEngine';

export interface SupabaseOverride {
  supabaseUrl?: string;
  supabaseKey?: string;
}

export class DopamineVaultStore {
  private static statesByUser = new Map<string, Map<string, UserSongVaultState>>();
  private static transitionsByUser = new Map<string, VaultStateTransition[]>();
  private static configsByVersion = new Map<string, VaultModelConfiguration>([
    [DEFAULT_VAULT_MODEL_CONFIG.modelVersion, DEFAULT_VAULT_MODEL_CONFIG]
  ]);

  public static clearInMemoryStateForTests(): void {
    this.statesByUser.clear();
    this.transitionsByUser.clear();
    this.configsByVersion.clear();
    this.configsByVersion.set(DEFAULT_VAULT_MODEL_CONFIG.modelVersion, DEFAULT_VAULT_MODEL_CONFIG);
  }

  public static getConfig(version = DEFAULT_VAULT_MODEL_CONFIG.modelVersion): VaultModelConfiguration {
    return this.configsByVersion.get(version) || DEFAULT_VAULT_MODEL_CONFIG;
  }

  public static registerConfig(config: VaultModelConfiguration): void {
    this.configsByVersion.set(config.modelVersion, config);
  }

  private static getUserStateMap(userId: string): Map<string, UserSongVaultState> {
    let map = this.statesByUser.get(userId);
    if (!map) {
      map = new Map<string, UserSongVaultState>();
      this.statesByUser.set(userId, map);
    }
    return map;
  }

  public static getStates(userId: string): UserSongVaultState[] {
    return Array.from(this.getUserStateMap(userId).values());
  }

  public static getTransitions(userId: string, recordingId?: string): VaultStateTransition[] {
    const all = this.transitionsByUser.get(userId) || [];
    if (!recordingId) return all;
    return all.filter((t) => t.recordingId === recordingId);
  }

  public static async hydrateFromSupabase(userId: string, override?: SupabaseOverride): Promise<boolean> {
    const client = getLiveSupabaseClient(override?.supabaseUrl, override?.supabaseKey);
    if (!client) return false;

    try {
      const [{ data: statesData, error: statesErr }, { data: transData, error: transErr }] = await Promise.all([
        client.from('user_song_vault_states').select('*').eq('user_id', userId).limit(500),
        client
          .from('vault_state_transitions')
          .select('*')
          .eq('user_id', userId)
          .order('transitioned_at_ms', { ascending: false })
          .limit(300)
      ]);

      if (!statesErr && Array.isArray(statesData)) {
        const map = this.getUserStateMap(userId);
        for (const r of statesData as any[]) {
          const recId = String(r.recording_id || '');
          if (!recId) continue;
          const st: UserSongVaultState = {
            userId,
            recordingId: recId,
            canonicalTrackKey: String(r.canonical_track_key || normalizeVaultKey(r.title, r.artist)),
            title: String(r.title || ''),
            artist: String(r.artist || 'Unknown Artist'),
            spotifyUri: r.spotify_uri || undefined,
            albumArtUrl: r.album_art_url || undefined,
            sourcePackage: String(r.source_package || 'unknown_player'),
            currentState: (r.current_state === 'RESTING' ? 'RESTING' : 'FRESH') as VaultSongState,
            exposureLoad: Number(r.exposure_load || 0),
            manualAnchorExposure: Number(r.manual_anchor_exposure || 0),
            freshnessScore: Number(r.freshness_score ?? 100),
            recoveryProgress: Number(r.recovery_progress ?? 1),
            statusLabel: r.status_label || 'Fresh',
            totalListeningMs: Number(r.total_listening_ms || 0),
            recentListeningCount: Number(r.recent_listening_count || 0),
            listeningSinceTransitionCount: Number(r.listening_since_transition_count || 0),
            lastPlayedAtMs: Number(r.last_played_at_ms || 0),
            enteredCurrentStateAtMs: Number(r.entered_current_state_at_ms || 0),
            entryFreshnessScore: Number(r.entry_freshness_score ?? 100),
            recoveryRate: Number(r.recovery_rate || DEFAULT_VAULT_MODEL_CONFIG.defaultRecoveryRateLambdaPerDay),
            modelVersion: String(r.model_version || DEFAULT_VAULT_MODEL_CONFIG.modelVersion),
            lastCalculatedAtMs: Number(r.last_calculated_at_ms || 0),
            lastEvidenceQuality: (r.last_evidence_quality || 'UNAVAILABLE') as EvidenceQuality,
            explanationSummary: String(r.explanation_summary || ''),
            pinnedManualFresh: Boolean(r.pinned_manual_fresh)
          };
          const existing = map.get(recId);
          if (!existing || st.lastCalculatedAtMs >= existing.lastCalculatedAtMs) {
            map.set(recId, st);
          }
        }
      }

      if (!transErr && Array.isArray(transData)) {
        const parsed: VaultStateTransition[] = (transData as any[]).map((r) => ({
          transitionId: String(r.transition_id),
          userId,
          recordingId: String(r.recording_id),
          title: String(r.title || ''),
          artist: String(r.artist || ''),
          previousState: r.previous_state ? (r.previous_state === 'RESTING' ? 'RESTING' : 'FRESH') : null,
          newState: r.new_state === 'RESTING' ? 'RESTING' : 'FRESH',
          transitionedAtMs: Number(r.transitioned_at_ms || 0),
          triggeringEvidence: String(r.triggering_evidence || ''),
          reasonCode: r.reason_code || 'EXPOSURE_THRESHOLD_REACHED',
          modelVersion: String(r.model_version || DEFAULT_VAULT_MODEL_CONFIG.modelVersion),
          exposureAtTransition: Number(r.exposure_at_transition || 0),
          freshnessAtTransition: Number(r.freshness_at_transition || 0)
        }));
        const existing = this.transitionsByUser.get(userId) || [];
        const seen = new Set(existing.map((e) => e.transitionId));
        const merged = [...existing, ...parsed.filter((p) => !seen.has(p.transitionId))]
          .sort((a, b) => b.transitionedAtMs - a.transitionedAtMs)
          .slice(0, 500);
        this.transitionsByUser.set(userId, merged);
      }

      return true;
    } catch {
      return false;
    }
  }

  public static async persistStatesAndTransitions(
    userId: string,
    states: UserSongVaultState[],
    newTransitions: VaultStateTransition[],
    override?: SupabaseOverride
  ): Promise<boolean> {
    const map = this.getUserStateMap(userId);
    for (const s of states) {
      map.set(s.recordingId, s);
    }

    if (newTransitions.length > 0) {
      const existing = this.transitionsByUser.get(userId) || [];
      const seen = new Set(existing.map((e) => e.transitionId));
      const uniqueIncoming = newTransitions.filter((t) => !seen.has(t.transitionId));
      const merged = [...uniqueIncoming, ...existing]
        .sort((a, b) => b.transitionedAtMs - a.transitionedAtMs)
        .slice(0, 500);
      this.transitionsByUser.set(userId, merged);
    }

    const client = getLiveSupabaseClient(override?.supabaseUrl, override?.supabaseKey);
    if (!client) return false;

    let saved = false;
    try {
      if (states.length > 0) {
        const rows = states.map((s) => ({
          user_id: s.userId,
          recording_id: s.recordingId,
          canonical_track_key: s.canonicalTrackKey,
          title: s.title,
          artist: s.artist,
          spotify_uri: s.spotifyUri || null,
          album_art_url: s.albumArtUrl || null,
          source_package: s.sourcePackage,
          current_state: s.currentState,
          exposure_load: s.exposureLoad,
          manual_anchor_exposure: s.manualAnchorExposure,
          freshness_score: s.freshnessScore,
          recovery_progress: s.recoveryProgress,
          status_label: s.statusLabel,
          total_listening_ms: s.totalListeningMs,
          recent_listening_count: s.recentListeningCount,
          listening_since_transition_count: s.listeningSinceTransitionCount,
          last_played_at_ms: s.lastPlayedAtMs,
          entered_current_state_at_ms: s.enteredCurrentStateAtMs,
          entry_freshness_score: s.entryFreshnessScore,
          recovery_rate: s.recoveryRate,
          model_version: s.modelVersion,
          last_calculated_at_ms: s.lastCalculatedAtMs,
          last_evidence_quality: s.lastEvidenceQuality,
          explanation_summary: s.explanationSummary,
          pinned_manual_fresh: Boolean(s.pinnedManualFresh),
          updated_at: new Date().toISOString()
        }));
        const { error } = await client
          .from('user_song_vault_states')
          .upsert(rows, { onConflict: 'user_id,recording_id' });
        if (!error) saved = true;
      }

      if (newTransitions.length > 0) {
        const transRows = newTransitions.map((t) => ({
          transition_id: t.transitionId,
          user_id: t.userId,
          recording_id: t.recordingId,
          title: t.title,
          artist: t.artist,
          previous_state: t.previousState,
          new_state: t.newState,
          transitioned_at_ms: t.transitionedAtMs,
          triggering_evidence: t.triggeringEvidence,
          reason_code: t.reasonCode,
          model_version: t.modelVersion,
          exposure_at_transition: t.exposureAtTransition,
          freshness_at_transition: t.freshnessAtTransition
        }));
        const { error } = await client
          .from('vault_state_transitions')
          .upsert(transRows, { onConflict: 'transition_id' });
        if (!error) saved = true;
      }
    } catch {
      return saved;
    }
    return saved;
  }

  /**
   * Reconciles raw client states/evidence through the single authoritative DopamineVaultEngine.
   */
  public static async reconcileForUser(params: {
    userId: string;
    songs: Array<{
      recordingId?: string;
      title: string;
      artist: string;
      spotifyUri?: string;
      albumArtUrl?: string;
      sourcePackage?: string;
      evidence?: VaultListeningEvidence[];
      manualAction?: 'REST' | 'RESTORE';
    }>;
    sensitivity?: number;
    config?: Partial<VaultModelConfiguration>;
    nowMs?: number;
    override?: SupabaseOverride;
  }): Promise<{
    states: UserSongVaultState[];
    newTransitions: VaultStateTransition[];
    allTransitions: VaultStateTransition[];
    persistedToSupabase: boolean;
  }> {
    const nowMs = params.nowMs ?? Date.now();
    await this.hydrateFromSupabase(params.userId, params.override);
    const stateMap = this.getUserStateMap(params.userId);
    const updatedStates: UserSongVaultState[] = [];
    const newTransitions: VaultStateTransition[] = [];

    for (const song of params.songs || []) {
      if (!song || !song.title) continue;
      const identity = resolveCanonicalTrackIdentity({
        trackId: song.recordingId,
        spotifyUri: song.spotifyUri,
        title: song.title,
        artist: song.artist
      });
      const prevState = stateMap.get(identity.trackId) || null;
      const evidence = song.evidence || [];

      const res = song.manualAction
        ? DopamineVaultEngine.applyManualTransition({
            userId: params.userId,
            recordingId: identity.trackId,
            title: song.title,
            artist: song.artist || 'Unknown Artist',
            targetState: song.manualAction === 'REST' ? 'RESTING' : 'FRESH',
            spotifyUri: identity.spotifyUri,
            albumArtUrl: song.albumArtUrl,
            sourcePackage: song.sourcePackage,
            previousState: prevState,
            evidence,
            sensitivity: params.sensitivity,
            config: params.config,
            nowMs
          })
        : DopamineVaultEngine.evaluateSong({
            userId: params.userId,
            recordingId: identity.trackId,
            title: song.title,
            artist: song.artist || 'Unknown Artist',
            spotifyUri: identity.spotifyUri,
            albumArtUrl: song.albumArtUrl,
            sourcePackage: song.sourcePackage,
            previousState: prevState,
            evidence,
            sensitivity: params.sensitivity,
            config: params.config,
            nowMs
          });

      updatedStates.push(res.state);
      if (res.transition) {
        newTransitions.push(res.transition);
      }
    }

    const persistedToSupabase = await this.persistStatesAndTransitions(
      params.userId,
      updatedStates,
      newTransitions,
      params.override
    );

    return {
      states: this.getStates(params.userId),
      newTransitions,
      allTransitions: this.getTransitions(params.userId),
      persistedToSupabase
    };
  }
}
