import { normalizeSpotifyUri, resolveCanonicalTrackIdentity } from '../identity/trackIdentity';

export const DAY_MS = 86_400_000;
export const HOUR_MS = 3_600_000;

export type VaultSongState = 'FRESH' | 'RESTING';

export type EvidenceQuality =
  | 'DIRECT_TIMED'
  | 'OBSERVED_SESSION'
  | 'INFERRED_SUMMARY'
  | 'UNAVAILABLE';

export type VaultTransitionReason =
  | 'EXPOSURE_THRESHOLD_REACHED'
  | 'RECOVERY_THRESHOLD_REACHED'
  | 'MANUAL_REST'
  | 'MANUAL_RESTORE'
  | 'MODEL_RECALIBRATION'
  | 'LEGACY_MIGRATION';

export interface VaultModelConfiguration {
  modelVersion: string;
  defaultRecoveryRateLambdaPerDay: number;
  eMax: number;
  enterRestingFreshnessThreshold: number;
  graduateToFreshFreshnessThreshold: number;
  minTransitionIntervalMs: number;
  shortReplayGapMs: number;
  duplicateWindowMs: number;
  minSessionDurationMs: number;
}

export const DEFAULT_VAULT_MODEL_CONFIG: VaultModelConfiguration = {
  modelVersion: 'dv-v1.0.0',
  defaultRecoveryRateLambdaPerDay: 0.28,
  eMax: 4.0,
  enterRestingFreshnessThreshold: 32,
  graduateToFreshFreshnessThreshold: 78,
  minTransitionIntervalMs: 6 * HOUR_MS,
  shortReplayGapMs: 4 * HOUR_MS,
  duplicateWindowMs: 30_000,
  minSessionDurationMs: 15_000
};

export interface VaultListeningEvidence {
  eventId: string;
  recordingId: string;
  observedAtMs: number;
  listenedMs?: number | null;
  durationMs?: number | null;
  sourcePlatform: string;
  wasSkipped?: boolean | null;
  isInterrupted?: boolean | null;
  evidenceQuality: EvidenceQuality;
}

export interface PersonalToleranceProfile {
  userId: string;
  userFatigueRepeatBaseline?: number;
  typicalRecoveryDays?: number;
  personalRecoveryRatePerDay?: number;
  resilienceScore?: number;
  renewedInterestScore?: number;
  updatedAtMs: number;
}

export interface VaultPredictiveEstimate {
  estimatedOverexposureAtMs?: number;
  estimatedRecoveryReadyAtMs?: number;
  confidence: number;
  behaviorChangeFlag?: string;
  basisSummary: string;
}

export interface MpeVaultSignal {
  recordingId: string;
  primaryBpm?: number;
  vocalPresenceRatio?: number;
  timbreSpectralCentroid?: number;
  harmonicComplexity?: number;
}

export interface MpeVaultSignalAdapter {
  getOptionalSignalsForRecording(recordingId: string): MpeVaultSignal | null;
}

export type RestingStatusLabel = 'Recovering' | 'Almost recovered' | 'Ready to rediscover';
export type FreshStatusLabel = 'Fresh' | 'Freshness declining' | 'Ready for rest';
export type VaultStatusLabel = RestingStatusLabel | FreshStatusLabel;

export interface UserSongVaultState {
  userId: string;
  recordingId: string;
  canonicalTrackKey: string;
  title: string;
  artist: string;
  spotifyUri?: string;
  albumArtUrl?: string;
  sourcePackage: string;
  currentState: VaultSongState;
  exposureLoad: number;
  manualAnchorExposure: number;
  freshnessScore: number;
  recoveryProgress: number;
  statusLabel: VaultStatusLabel;
  totalListeningMs: number;
  recentListeningCount: number;
  listeningSinceTransitionCount: number;
  lastPlayedAtMs: number;
  enteredCurrentStateAtMs: number;
  entryFreshnessScore: number;
  recoveryRate: number;
  modelVersion: string;
  lastCalculatedAtMs: number;
  lastEvidenceQuality: EvidenceQuality;
  explanationSummary: string;
  pinnedManualFresh?: boolean;
  predictiveEstimate?: VaultPredictiveEstimate;
}

export interface VaultStateTransition {
  transitionId: string;
  userId: string;
  recordingId: string;
  title: string;
  artist: string;
  previousState: VaultSongState | null;
  newState: VaultSongState;
  transitionedAtMs: number;
  triggeringEvidence: string;
  reasonCode: VaultTransitionReason;
  modelVersion: string;
  exposureAtTransition: number;
  freshnessAtTransition: number;
}

export interface EvaluateSongInput {
  userId: string;
  recordingId?: string;
  title: string;
  artist: string;
  spotifyUri?: string;
  albumArtUrl?: string;
  sourcePackage?: string;
  previousState?: UserSongVaultState | null;
  evidence: VaultListeningEvidence[];
  sensitivity?: number;
  personalProfile?: PersonalToleranceProfile | null;
  mpeSignal?: MpeVaultSignal | null;
  config?: Partial<VaultModelConfiguration>;
  nowMs?: number;
}

export interface EvaluateSongResult {
  state: UserSongVaultState;
  transition: VaultStateTransition | null;
  deduplicatedEvidenceCount: number;
}

export type FreshReadinessCategory = 'COMEBACK' | 'UNPLAYED_GEM' | 'PEAK_FRESH' | 'WARMING_UP';

export interface VaultTrackPayload {
  id: string;
  title: string;
  artist: string;
  trackId: string;
  spotifyUri?: string;
  sourcePackage: string;
  quarantinedAtMs: number;
  totalDays: number;
  cooldownDaysRemaining: number;
  recoveryProgress: number;
  satietyScore: number;
  freshnessPercent: number;
  entryReason: string;
  isAutoQuarantined: boolean;
  lastPenaltyPlayAtMs?: number;
  updatedAtMs: number;
}

export interface GraduatedVaultTrack {
  id: string;
  trackId: string;
  title: string;
  artist: string;
  spotifyUri?: string;
  graduatedAtMs: number;
  totalRestedDays: number;
  previousSatietyScore: number;
  entryReason: string;
}

export interface FreshReadinessSummary {
  readinessScore: number;
  freshnessScore: number;
  statusLabel: FreshStatusLabel;
  category: FreshReadinessCategory;
  reason: string;
}

function clamp(v: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, v));
}

function roundTo(v: number, decimals: number): number {
  const factor = Math.pow(10, decimals);
  return Math.round(v * factor) / factor;
}

export function normalizeVaultKey(title: string, artist: string): string {
  return `${(title || '').trim().toLowerCase()}::${(artist || '').trim().toLowerCase()}`;
}

function qualityRank(q: EvidenceQuality): number {
  switch (q) {
    case 'DIRECT_TIMED': return 4;
    case 'OBSERVED_SESSION': return 3;
    case 'INFERRED_SUMMARY': return 2;
    case 'UNAVAILABLE':
    default: return 1;
  }
}

export class DopamineVaultEngine {
  public static resolveConfig(
    override?: Partial<VaultModelConfiguration>,
    sensitivity?: number
  ): VaultModelConfiguration {
    const base: VaultModelConfiguration = {
      ...DEFAULT_VAULT_MODEL_CONFIG,
      ...(override || {})
    };
    if (typeof sensitivity === 'number' && Number.isFinite(sensitivity)) {
      const s = clamp(sensitivity, 0.2, 1.0);
      // Higher repetition sensitivity slightly tightens exposure saturation & slower decay tolerance
      const sensitivityScale = 0.72 + 0.56 * s; // 0.832 at 0.20, 1.14 at 0.75, 1.28 at 1.0
      base.eMax = roundTo(DEFAULT_VAULT_MODEL_CONFIG.eMax / sensitivityScale, 3);
      base.defaultRecoveryRateLambdaPerDay = roundTo(
        DEFAULT_VAULT_MODEL_CONFIG.defaultRecoveryRateLambdaPerDay / Math.sqrt(sensitivityScale),
        4
      );
    }
    return base;
  }

  /**
   * Resolves per-(user, recording) recovery rate lambda_s (per day).
   * Falls back to configurable V1 default when V2 profile has no personalized rate.
   */
  public static resolveRecoveryRatePerDay(
    previousState?: UserSongVaultState | null,
    personalProfile?: PersonalToleranceProfile | null,
    config: VaultModelConfiguration = DEFAULT_VAULT_MODEL_CONFIG
  ): number {
    if (
      personalProfile?.personalRecoveryRatePerDay &&
      Number.isFinite(personalProfile.personalRecoveryRatePerDay) &&
      personalProfile.personalRecoveryRatePerDay > 0.02
    ) {
      return clamp(personalProfile.personalRecoveryRatePerDay, 0.05, 1.5);
    }
    if (
      previousState?.recoveryRate &&
      Number.isFinite(previousState.recoveryRate) &&
      previousState.recoveryRate > 0.02 &&
      previousState.modelVersion === config.modelVersion
    ) {
      return clamp(previousState.recoveryRate, 0.05, 1.5);
    }
    return clamp(config.defaultRecoveryRateLambdaPerDay, 0.05, 1.5);
  }

  /**
   * Deduplicates near-simultaneous listening observations for the same recording,
   * preserving the highest-reliability evidence record.
   */
  public static deduplicateEvidence(
    rawEvidence: VaultListeningEvidence[],
    duplicateWindowMs: number = DEFAULT_VAULT_MODEL_CONFIG.duplicateWindowMs
  ): VaultListeningEvidence[] {
    const valid = (rawEvidence || [])
      .filter((e) => e && Number.isFinite(e.observedAtMs) && e.observedAtMs > 0)
      .slice()
      .sort((a, b) => a.observedAtMs - b.observedAtMs);

    const result: VaultListeningEvidence[] = [];
    const seenIds = new Set<string>();

    for (const item of valid) {
      if (item.eventId && seenIds.has(item.eventId)) continue;
      if (item.eventId) seenIds.add(item.eventId);

      const prev = result[result.length - 1];
      if (prev && Math.abs(item.observedAtMs - prev.observedAtMs) <= duplicateWindowMs) {
        const currentScore = qualityRank(item.evidenceQuality) * 10_000_000 + (item.listenedMs || 0);
        const prevScore = qualityRank(prev.evidenceQuality) * 10_000_000 + (prev.listenedMs || 0);
        if (currentScore > prevScore) {
          result[result.length - 1] = item;
        }
        continue;
      }
      result.push(item);
    }
    return result;
  }

  /**
   * Calculates normalized exposure contribution D_i for a single listening event.
   * Respects uncertainty when duration or completion evidence is unavailable or interrupted.
   */
  public static computeSessionExposureContribution(
    event: VaultListeningEvidence,
    shortReplayCountNearby: number = 0,
    config: VaultModelConfiguration = DEFAULT_VAULT_MODEL_CONFIG
  ): number {
    const listened = typeof event.listenedMs === 'number' && Number.isFinite(event.listenedMs) && event.listenedMs > 0
      ? event.listenedMs
      : null;
    const duration = typeof event.durationMs === 'number' && Number.isFinite(event.durationMs) && event.durationMs > 20_000
      ? event.durationMs
      : null;

    if (event.isInterrupted) {
      return 0.25;
    }

    let baseWeight: number;
    if (event.evidenceQuality === 'UNAVAILABLE' && listened === null) {
      baseWeight = 0.55;
    } else if (listened !== null && listened < config.minSessionDurationMs) {
      // Accidental glimpse or player handoff interruption
      baseWeight = 0.18;
    } else if (listened !== null && duration !== null) {
      const ratio = clamp(listened / duration, 0, 1);
      if (ratio >= 0.75) {
        baseWeight = 1.0;
      } else if (ratio >= 0.35) {
        baseWeight = 0.75;
      } else if (ratio >= 0.12) {
        baseWeight = 0.55;
      } else {
        baseWeight = 0.25;
      }
    } else if (listened !== null) {
      // Duration missing: scale conservatively by listened seconds up to 3 min
      const approxRatio = clamp(listened / 180_000, 0.15, 1.0);
      baseWeight = 0.35 + 0.65 * approxRatio;
    } else if (event.wasSkipped === true) {
      baseWeight = 0.45;
    } else {
      // Observed session start without timing telemetry
      baseWeight = event.evidenceQuality === 'OBSERVED_SESSION' ? 0.72 : 0.55;
    }

    const clusterBoost = shortReplayCountNearby > 0
      ? clamp(1 + Math.min(shortReplayCountNearby, 3) * 0.10, 1.0, 1.30)
      : 1.0;

    return roundTo(baseWeight * clusterBoost, 4);
  }

  /**
   * Core V1 exponential decay exposure accumulation:
   * E_s(t) = Σ D_i * exp(-lambda_s * (t - t_i)) + decaying manual rest anchor (if any).
   */
  public static calculateExposureAtTime(
    evidence: VaultListeningEvidence[],
    recoveryRateLambdaPerDay: number,
    nowMs: number,
    config: VaultModelConfiguration = DEFAULT_VAULT_MODEL_CONFIG,
    manualAnchor?: { anchorExposure: number; anchoredAtMs: number }
  ): number {
    const lambda = clamp(recoveryRateLambdaPerDay, 0.02, 2.0);
    const ordered = this.deduplicateEvidence(evidence, config.duplicateWindowMs);

    let sum = 0;
    for (let i = 0; i < ordered.length; i++) {
      const ev = ordered[i];
      if (ev.observedAtMs > nowMs) continue;
      const ageDays = Math.max(0, nowMs - ev.observedAtMs) / DAY_MS;
      if (ageDays * lambda > 18) continue; // exp(-18) < 2e-8

      let nearbyReplays = 0;
      for (let j = i - 1; j >= 0; j--) {
        if (ev.observedAtMs - ordered[j].observedAtMs <= config.shortReplayGapMs) {
          nearbyReplays++;
        } else {
          break;
        }
      }
      const dI = this.computeSessionExposureContribution(ev, nearbyReplays, config);
      sum += dI * Math.exp(-lambda * ageDays);
    }

    if (manualAnchor && manualAnchor.anchorExposure > 0 && nowMs >= manualAnchor.anchoredAtMs) {
      const anchorAgeDays = Math.max(0, nowMs - manualAnchor.anchoredAtMs) / DAY_MS;
      sum += manualAnchor.anchorExposure * Math.exp(-lambda * anchorAgeDays);
    }

    return roundTo(sum, 4);
  }

  /**
   * Freshness = 100 * (1 - clamp(E_s / E_max, 0, 1))
   */
  public static computeFreshnessScore(
    exposureLoad: number,
    eMax: number = DEFAULT_VAULT_MODEL_CONFIG.eMax
  ): number {
    const safeEMax = Math.max(0.5, eMax);
    const normalized = clamp(Math.max(0, exposureLoad) / safeEMax, 0, 1);
    return Math.round(100 * (1 - normalized));
  }

  /**
   * Consistent progress representation:
   * - RESTING: recoveryProgress increases monotonically [0.0..1.0] as exposure decays toward graduateThreshold.
   * - FRESH: returns 1.0 (while UI shows freshnessScore [0..100] remaining).
   */
  public static computeRecoveryProgress(
    freshnessScore: number,
    currentState: VaultSongState,
    entryFreshnessScore: number,
    config: VaultModelConfiguration = DEFAULT_VAULT_MODEL_CONFIG
  ): number {
    if (currentState === 'FRESH') {
      return 1.0;
    }
    const targetExit = clamp(config.graduateToFreshFreshnessThreshold, 50, 99);
    const baselineEntry = clamp(
      Math.min(entryFreshnessScore, config.enterRestingFreshnessThreshold),
      0,
      targetExit - 10
    );
    if (freshnessScore >= targetExit) {
      return 1.0;
    }
    const span = Math.max(10, targetExit - baselineEntry);
    const raw = clamp((freshnessScore - baselineEntry) / span, 0, 1);
    return roundTo(raw, 3);
  }

  public static computeStatusLabel(
    currentState: VaultSongState,
    freshnessScore: number,
    recoveryProgress: number
  ): VaultStatusLabel {
    if (currentState === 'RESTING') {
      if (recoveryProgress >= 1.0) return 'Ready to rediscover';
      if (recoveryProgress >= 0.70) return 'Almost recovered';
      return 'Recovering';
    }
    if (freshnessScore >= 70) return 'Fresh';
    if (freshnessScore >= 42) return 'Freshness declining';
    return 'Ready for rest';
  }

  public static buildPlainExplanation(params: {
    currentState: VaultSongState;
    statusLabel: VaultStatusLabel;
    recentListeningCount: number;
    listeningSinceTransitionCount: number;
    freshnessScore: number;
    recoveryProgress: number;
    lastEvidenceQuality: EvidenceQuality;
  }): string {
    const gapNote = params.lastEvidenceQuality === 'UNAVAILABLE'
      ? ' Detailed playback duration was unavailable for some listens, so estimates remain conservative.'
      : '';
    if (params.currentState === 'RESTING') {
      if (params.statusLabel === 'Ready to rediscover') {
        return 'Listening exposure has faded enough for this song to return to Fresh.' + gapNote;
      }
      if (params.statusLabel === 'Almost recovered') {
        return `This song is almost ready to rediscover (${Math.round(params.recoveryProgress * 100)}% recovered). Giving it a little more space will restore its spark.` + gapNote;
      }
      return `This song was played repeatedly (${params.recentListeningCount} recent sessions). Its exposure is gradually fading while it rests.` + gapNote;
    }
    if (params.statusLabel === 'Ready for rest') {
      return `Freshness is getting low (${params.freshnessScore}%) after ${params.listeningSinceTransitionCount} listens in Fresh rotation. A short rest will keep it from feeling worn out.` + gapNote;
    }
    if (params.statusLabel === 'Freshness declining') {
      return `You've listened ${params.listeningSinceTransitionCount} times since recovery (${params.freshnessScore}% fresh remaining). Still enjoyable, with exposure building gradually.` + gapNote;
    }
    if (params.recentListeningCount <= 0) {
      return 'Little to no recent listening detected — sitting at high musical freshness and ready whenever you want to play it.';
    }
    return `Well-spaced listening keeps this song crisp (${params.freshnessScore}% fresh across ${params.recentListeningCount} recent sessions).` + gapNote;
  }

  /**
   * V3 helper: non-binding probabilistic estimate of time until graduation or next rest threshold.
   */
  public static estimateV3Trajectory(params: {
    currentState: VaultSongState;
    exposureLoad: number;
    lambdaPerDay: number;
    config: VaultModelConfiguration;
    evidenceCount: number;
    nowMs: number;
  }): VaultPredictiveEstimate {
    const confidence = roundTo(clamp(0.35 + Math.min(params.evidenceCount, 10) * 0.055, 0.35, 0.90), 2);
    const eExit = params.config.eMax * (1 - params.config.graduateToFreshFreshnessThreshold / 100);
    if (params.currentState === 'RESTING') {
      if (params.exposureLoad <= eExit || params.lambdaPerDay <= 0) {
        return {
          estimatedRecoveryReadyAtMs: params.nowMs,
          confidence,
          basisSummary: 'Estimated ready based on current decayed exposure.'
        };
      }
      const daysNeeded = Math.log(params.exposureLoad / Math.max(0.05, eExit)) / params.lambdaPerDay;
      const clampedDays = clamp(daysNeeded, 0, 21);
      return {
        estimatedRecoveryReadyAtMs: Math.round(params.nowMs + clampedDays * DAY_MS),
        confidence,
        basisSummary: `Estimated ~${roundTo(clampedDays, 1)} days until recovery threshold based on decay rate.`
      };
    }
    return {
      confidence,
      basisSummary: 'Fresh rotation; overexposure timing depends on upcoming play frequency.'
    };
  }

  /**
   * Evaluates authoritative state, normalized freshness/recovery scores, and hysteresis-guarded transition.
   */
  public static evaluateSong(input: EvaluateSongInput): EvaluateSongResult {
    const nowMs = input.nowMs ?? Date.now();
    const config = this.resolveConfig(input.config, input.sensitivity);
    const identity = resolveCanonicalTrackIdentity({
      trackId: input.recordingId,
      spotifyUri: input.spotifyUri,
      title: input.title,
      artist: input.artist
    });
    const recordingId = identity.trackId;
    const canonicalTrackKey = normalizeVaultKey(input.title, input.artist);
    const prev = input.previousState ?? null;
    const lambdaPerDay = this.resolveRecoveryRatePerDay(prev, input.personalProfile, config);

    const deduped = this.deduplicateEvidence(input.evidence || [], config.duplicateWindowMs);
    const validEvents = deduped.filter((e) => e.observedAtMs <= nowMs);

    const manualAnchor = prev && prev.manualAnchorExposure > 0 && prev.enteredCurrentStateAtMs > 0
      ? { anchorExposure: prev.manualAnchorExposure, anchoredAtMs: prev.enteredCurrentStateAtMs }
      : undefined;

    const exposureLoad = this.calculateExposureAtTime(
      validEvents,
      lambdaPerDay,
      nowMs,
      config,
      manualAnchor
    );
    const freshnessScore = this.computeFreshnessScore(exposureLoad, config.eMax);

    const sevenDaysAgo = nowMs - 7 * DAY_MS;
    let totalListeningMs = 0;
    let recentListeningCount = 0;
    let listeningSinceTransitionCount = 0;
    let lastPlayedAtMs = prev?.lastPlayedAtMs || 0;
    let bestQuality: EvidenceQuality = prev?.lastEvidenceQuality || 'UNAVAILABLE';

    const enteredAtPrev = prev?.enteredCurrentStateAtMs || 0;
    for (const ev of validEvents) {
      if (typeof ev.listenedMs === 'number' && ev.listenedMs > 0) {
        totalListeningMs += Math.round(ev.listenedMs);
      }
      if (ev.observedAtMs >= sevenDaysAgo) {
        recentListeningCount++;
      }
      if (enteredAtPrev <= 0 || ev.observedAtMs > enteredAtPrev) {
        listeningSinceTransitionCount++;
      }
      if (ev.observedAtMs > lastPlayedAtMs) {
        lastPlayedAtMs = ev.observedAtMs;
      }
      if (qualityRank(ev.evidenceQuality) >= qualityRank(bestQuality)) {
        bestQuality = ev.evidenceQuality;
      }
    }

    const previousVaultState: VaultSongState = prev?.currentState ?? 'FRESH';
    const timeSinceLastTransitionMs = prev ? Math.max(0, nowMs - prev.enteredCurrentStateAtMs) : config.minTransitionIntervalMs;
    const dwellElapsed = prev ? timeSinceLastTransitionMs >= config.minTransitionIntervalMs : true;

    let nextState: VaultSongState = previousVaultState;
    let transitionedAtMs = prev?.enteredCurrentStateAtMs || nowMs;
    let entryFreshnessScore = prev?.entryFreshnessScore ?? freshnessScore;
    let nextManualAnchor = prev?.manualAnchorExposure ?? 0;
    let transition: VaultStateTransition | null = null;
    let pinnedManualFresh = Boolean(prev?.pinnedManualFresh);

    // Clear manual pin if new listening plays pushed exposure critically high after dwell interval
    if (previousVaultState === 'FRESH') {
      const hitEnterThreshold = freshnessScore <= config.enterRestingFreshnessThreshold;
      const enoughEvidence = recentListeningCount >= 2 || exposureLoad >= config.eMax * 0.72;
      if (hitEnterThreshold && enoughEvidence && dwellElapsed && (!pinnedManualFresh || listeningSinceTransitionCount >= 2)) {
        nextState = 'RESTING';
        transitionedAtMs = nowMs;
        entryFreshnessScore = freshnessScore;
        nextManualAnchor = 0;
        pinnedManualFresh = false;
        transition = {
          transitionId: `tr_${recordingId}_${nowMs}_FR`,
          userId: input.userId,
          recordingId,
          title: input.title.trim(),
          artist: input.artist.trim(),
          previousState: prev ? 'FRESH' : null,
          newState: 'RESTING',
          transitionedAtMs: nowMs,
          triggeringEvidence: `Freshness dropped to ${freshnessScore}% across ${recentListeningCount} recent sessions (exposure ${roundTo(exposureLoad, 2)}/${config.eMax}).`,
          reasonCode: 'EXPOSURE_THRESHOLD_REACHED',
          modelVersion: config.modelVersion,
          exposureAtTransition: exposureLoad,
          freshnessAtTransition: freshnessScore
        };
      }
    } else if (previousVaultState === 'RESTING') {
      const hitGraduateThreshold = freshnessScore >= config.graduateToFreshFreshnessThreshold;
      if (hitGraduateThreshold && dwellElapsed) {
        nextState = 'FRESH';
        transitionedAtMs = nowMs;
        entryFreshnessScore = freshnessScore;
        nextManualAnchor = 0;
        transition = {
          transitionId: `tr_${recordingId}_${nowMs}_RF`,
          userId: input.userId,
          recordingId,
          title: input.title.trim(),
          artist: input.artist.trim(),
          previousState: 'RESTING',
          newState: 'FRESH',
          transitionedAtMs: nowMs,
          triggeringEvidence: `Exposure decayed to ${roundTo(exposureLoad, 2)}/${config.eMax}, restoring freshness to ${freshnessScore}%.`,
          reasonCode: 'RECOVERY_THRESHOLD_REACHED',
          modelVersion: config.modelVersion,
          exposureAtTransition: exposureLoad,
          freshnessAtTransition: freshnessScore
        };
      }
    }

    const recoveryProgress = this.computeRecoveryProgress(
      freshnessScore,
      nextState,
      entryFreshnessScore,
      config
    );
    const statusLabel = this.computeStatusLabel(nextState, freshnessScore, recoveryProgress);
    const explanationSummary = this.buildPlainExplanation({
      currentState: nextState,
      statusLabel,
      recentListeningCount,
      listeningSinceTransitionCount: transition ? 0 : listeningSinceTransitionCount,
      freshnessScore,
      recoveryProgress,
      lastEvidenceQuality: bestQuality
    });

    const state: UserSongVaultState = {
      userId: input.userId,
      recordingId,
      canonicalTrackKey,
      title: input.title.trim(),
      artist: input.artist.trim() || 'Unknown Artist',
      spotifyUri: normalizeSpotifyUri(input.spotifyUri || identity.spotifyUri),
      albumArtUrl: input.albumArtUrl || prev?.albumArtUrl,
      sourcePackage: input.sourcePackage || prev?.sourcePackage || 'unknown_player',
      currentState: nextState,
      exposureLoad,
      manualAnchorExposure: nextState === 'RESTING' ? nextManualAnchor : 0,
      freshnessScore,
      recoveryProgress,
      statusLabel,
      totalListeningMs,
      recentListeningCount,
      listeningSinceTransitionCount: transition ? 0 : listeningSinceTransitionCount,
      lastPlayedAtMs,
      enteredCurrentStateAtMs: transitionedAtMs,
      entryFreshnessScore,
      recoveryRate: lambdaPerDay,
      modelVersion: config.modelVersion,
      lastCalculatedAtMs: nowMs,
      lastEvidenceQuality: bestQuality,
      explanationSummary,
      pinnedManualFresh,
      predictiveEstimate: this.estimateV3Trajectory({
        currentState: nextState,
        exposureLoad,
        lambdaPerDay,
        config,
        evidenceCount: validEvents.length,
        nowMs
      })
    };

    return {
      state,
      transition,
      deduplicatedEvidenceCount: validEvents.length
    };
  }

  /**
   * Explicit user-initiated transition between Fresh and Resting, audited cleanly in VaultStateTransition.
   */
  public static applyManualTransition(params: {
    userId: string;
    recordingId?: string;
    title: string;
    artist: string;
    targetState: VaultSongState;
    spotifyUri?: string;
    albumArtUrl?: string;
    sourcePackage?: string;
    previousState?: UserSongVaultState | null;
    evidence?: VaultListeningEvidence[];
    sensitivity?: number;
    config?: Partial<VaultModelConfiguration>;
    nowMs?: number;
  }): EvaluateSongResult {
    const nowMs = params.nowMs ?? Date.now();
    const config = this.resolveConfig(params.config, params.sensitivity);
    const baseline = this.evaluateSong({
      userId: params.userId,
      recordingId: params.recordingId,
      title: params.title,
      artist: params.artist,
      spotifyUri: params.spotifyUri,
      albumArtUrl: params.albumArtUrl,
      sourcePackage: params.sourcePackage,
      previousState: params.previousState,
      evidence: params.evidence || [],
      sensitivity: params.sensitivity,
      config,
      nowMs
    }).state;

    if (params.targetState === 'RESTING') {
      const targetEnterExposure = config.eMax * (1 - config.enterRestingFreshnessThreshold / 100) + 0.12;
      const neededAnchor = Math.max(0, roundTo(targetEnterExposure - baseline.exposureLoad, 4));
      const nextExposure = roundTo(baseline.exposureLoad + neededAnchor, 4);
      const nextFreshness = this.computeFreshnessScore(nextExposure, config.eMax);
      const nextProgress = 0.0;
      const statusLabel = this.computeStatusLabel('RESTING', nextFreshness, nextProgress);

      const nextState: UserSongVaultState = {
        ...baseline,
        currentState: 'RESTING',
        exposureLoad: nextExposure,
        manualAnchorExposure: neededAnchor,
        freshnessScore: nextFreshness,
        recoveryProgress: nextProgress,
        statusLabel,
        listeningSinceTransitionCount: 0,
        enteredCurrentStateAtMs: nowMs,
        entryFreshnessScore: nextFreshness,
        pinnedManualFresh: false,
        explanationSummary: 'Moved to Resting by you so it can cool down before returning to Fresh.',
        predictiveEstimate: this.estimateV3Trajectory({
          currentState: 'RESTING',
          exposureLoad: nextExposure,
          lambdaPerDay: baseline.recoveryRate,
          config,
          evidenceCount: (params.evidence || []).length,
          nowMs
        })
      };
      const transition: VaultStateTransition = {
        transitionId: `tr_${baseline.recordingId}_${nowMs}_MR`,
        userId: params.userId,
        recordingId: baseline.recordingId,
        title: baseline.title,
        artist: baseline.artist,
        previousState: params.previousState?.currentState ?? null,
        newState: 'RESTING',
        transitionedAtMs: nowMs,
        triggeringEvidence: 'Listener manually moved song into Resting.',
        reasonCode: 'MANUAL_REST',
        modelVersion: config.modelVersion,
        exposureAtTransition: nextExposure,
        freshnessAtTransition: nextFreshness
      };
      return { state: nextState, transition, deduplicatedEvidenceCount: (params.evidence || []).length };
    }

    // Target FRESH (Manual restore or explicit Add to Fresh)
    const restoredFreshness = Math.max(config.graduateToFreshFreshnessThreshold, baseline.freshnessScore, 88);
    const nextState: UserSongVaultState = {
      ...baseline,
      currentState: 'FRESH',
      manualAnchorExposure: 0,
      freshnessScore: restoredFreshness,
      recoveryProgress: 1.0,
      statusLabel: this.computeStatusLabel('FRESH', restoredFreshness, 1.0),
      listeningSinceTransitionCount: 0,
      enteredCurrentStateAtMs: nowMs,
      entryFreshnessScore: restoredFreshness,
      pinnedManualFresh: true,
      explanationSummary: 'Moved back into Fresh by you and ready to play whenever you want.'
    };
    const transition: VaultStateTransition = {
      transitionId: `tr_${baseline.recordingId}_${nowMs}_MF`,
      userId: params.userId,
      recordingId: baseline.recordingId,
      title: baseline.title,
      artist: baseline.artist,
      previousState: params.previousState?.currentState ?? null,
      newState: 'FRESH',
      transitionedAtMs: nowMs,
      triggeringEvidence: 'Listener manually restored song to Fresh.',
      reasonCode: 'MANUAL_RESTORE',
      modelVersion: config.modelVersion,
      exposureAtTransition: baseline.exposureLoad,
      freshnessAtTransition: restoredFreshness
    };
    return { state: nextState, transition, deduplicatedEvidenceCount: (params.evidence || []).length };
  }

  /**
   * Computes Fresh readiness ranking tier for recommendation/agent consumption using unified Freshness.
   */
  public static computeFreshReadiness(params: {
    freshnessScore: number;
    playCount: number;
    lastPlayedAtMs?: number;
    isLikedOrSaved?: boolean;
    wasRecentlyRecovered?: boolean;
    sourceLabel?: string;
    nowMs?: number;
  }): FreshReadinessSummary {
    const nowMs = params.nowMs ?? Date.now();
    const safeFresh = clamp(Math.round(params.freshnessScore), 0, 100);
    const plays = Math.max(0, Math.round(params.playCount || 0));
    const daysSinceLast = params.lastPlayedAtMs && params.lastPlayedAtMs > 0
      ? Math.max(0, (nowMs - params.lastPlayedAtMs) / DAY_MS)
      : 0;

    const dormancyBoost = plays === 0 ? 5 : clamp(Math.log1p(daysSinceLast) * 3.5, 0, 8);
    const comebackBoost = params.wasRecentlyRecovered ? 6 : 0;
    const savedBoost = params.isLikedOrSaved ? 3 : 0;
    const readinessScore = clamp(Math.round(safeFresh + dormancyBoost + comebackBoost + savedBoost), 0, 100);
    const statusLabel = this.computeStatusLabel('FRESH', safeFresh, 1.0) as FreshStatusLabel;

    let category: FreshReadinessCategory;
    let reason: string;
    if (params.wasRecentlyRecovered) {
      category = 'COMEBACK';
      reason = 'Recovered cleanly · Ready to rediscover';
    } else if (plays === 0) {
      category = 'UNPLAYED_GEM';
      reason = `${params.sourceLabel || (params.isLikedOrSaved ? 'Saved' : 'Library')} · Untouched`;
    } else if (safeFresh >= 70) {
      category = 'PEAK_FRESH';
      reason = daysSinceLast >= 2 ? `Fresh · ${Math.floor(daysSinceLast)}d since last play` : `Fresh · ${plays} ${plays === 1 ? 'listen' : 'listens'}`;
    } else {
      category = 'WARMING_UP';
      reason = `${statusLabel} · ${safeFresh}% remaining`;
    }

    return {
      readinessScore,
      freshnessScore: safeFresh,
      statusLabel,
      category,
      reason
    };
  }

  /**
   * Projects legacy `vault_tracks` arrays onto the unified E_s(t) exponential decay model
   * so older sync payloads & `user_taste_genome` snapshots stay consistent without a second formula.
   */
  public static reconcileLegacyVaultTracks(
    rawItems: Array<Record<string, any>>,
    nowMs = Date.now(),
    restoredTrackTimestamps?: Record<string, number>,
    config: VaultModelConfiguration = DEFAULT_VAULT_MODEL_CONFIG
  ): {
    activeVault: VaultTrackPayload[];
    graduatedTracks: GraduatedVaultTrack[];
  } {
    const seenKeys = new Set<string>();
    const activeVault: VaultTrackPayload[] = [];
    const graduatedTracks: GraduatedVaultTrack[] = [];

    for (const raw of rawItems || []) {
      if (!raw || !raw.title) continue;
      const cleanTitle = String(raw.title).trim();
      const cleanArtist = String(raw.artist || 'Unknown Artist').trim();
      if (!cleanTitle) continue;
      const dedupeKey = normalizeVaultKey(cleanTitle, cleanArtist);
      if (seenKeys.has(dedupeKey)) continue;
      seenKeys.add(dedupeKey);

      const identity = resolveCanonicalTrackIdentity({
        trackId: raw.trackId || raw.track_id,
        spotifyUri: raw.spotifyUri || raw.spotify_uri,
        title: cleanTitle,
        artist: cleanArtist
      });

      const rawTotalDays = clamp(Number(raw.totalDays ?? raw.total_days ?? 3.5) || 3.5, 0.5, 14.0);
      let quarantinedAtMs = Number(raw.quarantinedAtMs ?? raw.quarantined_at_ms ?? 0);
      if (!Number.isFinite(quarantinedAtMs) || quarantinedAtMs <= 0) {
        const remDays = Number(raw.cooldownDaysRemaining ?? raw.cooldown_days_remaining);
        quarantinedAtMs = Number.isFinite(remDays) && remDays >= 0
          ? Math.round(nowMs - Math.max(0, rawTotalDays - remDays) * DAY_MS)
          : nowMs;
      }

      const restoredAt =
        restoredTrackTimestamps?.[identity.trackId] ??
        restoredTrackTimestamps?.[dedupeKey] ??
        0;
      if (restoredAt > quarantinedAtMs) continue;

      const entrySatiety = clamp(Math.round(Number(raw.satietyScore ?? raw.satiety_score ?? 82)), 40, 99);
      const entryFreshness = clamp(100 - entrySatiety, 1, config.enterRestingFreshnessThreshold);
      const entryExposure = config.eMax * (1 - entryFreshness / 100);
      const eExit = Math.max(0.05, config.eMax * (1 - config.graduateToFreshFreshnessThreshold / 100));
      // Derive lambda consistent with expected cooldown span when migrating legacy entries
      const lambdaPerDay = clamp(Math.log(Math.max(eExit + 0.1, entryExposure) / eExit) / rawTotalDays, 0.08, 1.5);
      const elapsedDays = Math.max(0, nowMs - quarantinedAtMs) / DAY_MS;
      const currentExposure = roundTo(entryExposure * Math.exp(-lambdaPerDay * elapsedDays), 4);
      const freshnessScore = this.computeFreshnessScore(currentExposure, config.eMax);
      const recoveryProgress = this.computeRecoveryProgress(freshnessScore, 'RESTING', entryFreshness, config);
      const isGraduated = freshnessScore >= config.graduateToFreshFreshnessThreshold &&
        (nowMs - quarantinedAtMs) >= config.minTransitionIntervalMs;
      const entryReason = String(raw.entryReason || raw.entry_reason || 'Exposure recovery');

      if (isGraduated) {
        graduatedTracks.push({
          id: String(raw.id || `vault-${identity.trackId}`),
          trackId: identity.trackId,
          title: cleanTitle,
          artist: cleanArtist,
          spotifyUri: normalizeSpotifyUri(identity.spotifyUri),
          graduatedAtMs: nowMs,
          totalRestedDays: roundTo(elapsedDays, 1),
          previousSatietyScore: entrySatiety,
          entryReason
        });
        continue;
      }

      const daysToExit = currentExposure > eExit
        ? roundTo(Math.max(0, Math.log(currentExposure / eExit) / lambdaPerDay), 1)
        : 0;
      activeVault.push({
        id: String(raw.id || `vault-${identity.trackId}`),
        title: cleanTitle,
        artist: cleanArtist,
        trackId: identity.trackId,
        spotifyUri: normalizeSpotifyUri(identity.spotifyUri),
        sourcePackage: String(raw.sourcePackage || raw.source_package || 'unknown_player'),
        quarantinedAtMs,
        totalDays: rawTotalDays,
        cooldownDaysRemaining: daysToExit,
        recoveryProgress,
        satietyScore: Math.max(5, 100 - freshnessScore),
        freshnessPercent: freshnessScore,
        entryReason,
        isAutoQuarantined: Boolean(raw.isAutoQuarantined ?? raw.is_auto_quarantined ?? false),
        lastPenaltyPlayAtMs: Number(raw.lastPenaltyPlayAtMs ?? raw.last_penalty_play_at_ms ?? 0) || undefined,
        updatedAtMs: nowMs
      });
    }

    return { activeVault, graduatedTracks };
  }
}
