import { buildNormalizedMatchKey } from '../identity/trackIdentity';
import { MusicalPerceptionEngine } from './MusicalPerceptionEngine';
import { SupabaseMpeRepository, type SupabaseOverride } from './SupabaseMpeRepository';
import type { TtmrDocument } from './ttmr';

export interface ForYouMpePerceptionSummary {
  analysisId: string;
  schemaVersion: string;
  sourceScope: string;
  primaryBpm: number | null;
  primaryBpmConfidence: number | null;
  estimatedKey: string | null;
  estimatedScale: string | null;
  keyConfidence: number | null;
  vocalPresenceRatio: number | null;
  percussiveEnergyRatio: number | null;
  timbralBrightness: number | null;
  dynamicRangeDb: number | null;
  meanRmsDb: number | null;
  spectralCentroidHzMean: number | null;
  sectionCount: number;
  overallConfidence: number | null;
}

export interface UserMpePreferenceProfile {
  sampleCount: number;
  meanBpm: number | null;
  meanPercussiveRatio: number | null;
  meanVocalPresence: number | null;
  meanBrightness: number | null;
  meanDynamicRangeDb: number | null;
  preferredKeys: string[];
}

export interface MpeExperimentCandidateDelta {
  trackId: string;
  title: string;
  artist: string;
  baselineRank: number;
  mpeAugmentedRank: number;
  baselineScore: number;
  mpeFeatureSimilarity: number | null;
  mpeAugmentedScore: number;
  hasTtmr: boolean;
}

export interface ForYouMpeExperimentReport {
  enabled: boolean;
  engineVersion: string;
  candidatesEvaluated: number;
  candidatesWithTtmr: number;
  historyTracksWithTtmr: number;
  backgroundAnalysesQueued: number;
  userMpeProfile: UserMpePreferenceProfile | null;
  rankComparisons: MpeExperimentCandidateDelta[];
}

export function extractPerceptionSummary(ttmr: TtmrDocument): ForYouMpePerceptionSummary {
  return {
    analysisId: ttmr.analysisId,
    schemaVersion: ttmr.schemaVersion,
    sourceScope: ttmr.provenance.sourceScope,
    primaryBpm: ttmr.globalFeatures.rhythm.primaryBpm,
    primaryBpmConfidence: ttmr.globalFeatures.rhythm.primaryBpmConfidence,
    estimatedKey: ttmr.globalFeatures.harmony.estimatedKey,
    estimatedScale: ttmr.globalFeatures.harmony.estimatedScale,
    keyConfidence: ttmr.globalFeatures.harmony.keyConfidence,
    vocalPresenceRatio: ttmr.globalFeatures.vocals.vocalPresenceRatio,
    percussiveEnergyRatio: ttmr.globalFeatures.instrumentation.percussiveEnergyRatio,
    timbralBrightness: ttmr.globalFeatures.instrumentation.timbralBrightness,
    dynamicRangeDb: ttmr.globalFeatures.energy.dynamicRangeDb,
    meanRmsDb: ttmr.globalFeatures.energy.meanRmsDb,
    spectralCentroidHzMean: ttmr.globalFeatures.acoustics.spectralCentroidHzMean,
    sectionCount: ttmr.structuralSections.length,
    overallConfidence: ttmr.quality.overallConfidence
  };
}

function buildFeatureVector(summary: ForYouMpePerceptionSummary): number[] | null {
  if (
    summary.primaryBpm === null &&
    summary.percussiveEnergyRatio === null &&
    summary.vocalPresenceRatio === null &&
    summary.timbralBrightness === null
  ) {
    return null;
  }
  return [
    summary.primaryBpm !== null ? Math.min(1.2, Math.max(0.2, summary.primaryBpm / 180)) : 0.58,
    summary.percussiveEnergyRatio !== null ? summary.percussiveEnergyRatio : 0.5,
    summary.vocalPresenceRatio !== null ? summary.vocalPresenceRatio : 0.5,
    summary.timbralBrightness !== null ? summary.timbralBrightness : 0.5,
    summary.dynamicRangeDb !== null ? Math.min(1.0, Math.max(0.0, summary.dynamicRangeDb / 24)) : 0.45
  ];
}

function cosineSim(a: number[], b: number[]): number {
  let dot = 0;
  let magA = 0;
  let magB = 0;
  for (let i = 0; i < a.length; i++) {
    dot += a[i] * b[i];
    magA += a[i] * a[i];
    magB += b[i] * b[i];
  }
  const denom = Math.sqrt(magA) * Math.sqrt(magB);
  if (denom <= 1e-8) return 0;
  return Math.max(0, Math.min(1, dot / denom));
}

/**
 * Isolated experimental bridge connecting MPE v1 TTMR perception to For You.
 *
 * Design guarantees:
 * - Never modifies listener history or fabricates musical values for tracks without audio.
 * - Uses ONLY cached TTMR documents synchronously during daily-drop generation so latency stays <5ms,
 *   while scheduling authorized candidate tracks for non-blocking background MPE analysis.
 * - Exposes side-by-side baseline vs MPE-augmented ranking telemetry for offline & A/B evaluation.
 */
export class ForYouMpeBridge {
  private readonly engine: MusicalPerceptionEngine;

  constructor(engine?: MusicalPerceptionEngine) {
    this.engine = engine || MusicalPerceptionEngine.getInstance();
  }

  public buildUserPreferenceProfile(
    positiveHistoryTracks: Array<{ trackId?: string; title: string; artist: string }>,
    preloadedSummaries?: Map<string, ForYouMpePerceptionSummary>
  ): UserMpePreferenceProfile | null {
    const summaries: ForYouMpePerceptionSummary[] = [];
    const keyCounts = new Map<string, number>();

    for (const tr of positiveHistoryTracks) {
      const key = buildNormalizedMatchKey(tr.title, tr.artist);
      let sum = preloadedSummaries?.get(key) || null;
      if (!sum) {
        const doc = this.engine.getCachedRepresentation({
          canonicalTrackKey: key,
          trackId: tr.trackId || key,
          title: tr.title,
          artist: tr.artist
        });
        if (doc) sum = extractPerceptionSummary(doc);
      }
      if (!sum) continue;
      summaries.push(sum);
      if (sum.estimatedKey && sum.estimatedScale) {
        const k = `${sum.estimatedKey} ${sum.estimatedScale}`;
        keyCounts.set(k, (keyCounts.get(k) || 0) + 1);
      }
    }

    if (summaries.length === 0) return null;

    const meanOf = (vals: Array<number | null>): number | null => {
      const valid = vals.filter((v): v is number => v !== null && Number.isFinite(v));
      if (valid.length === 0) return null;
      return Number((valid.reduce((s, x) => s + x, 0) / valid.length).toFixed(4));
    };

    const preferredKeys = Array.from(keyCounts.entries())
      .sort((a, b) => b[1] - a[1])
      .slice(0, 3)
      .map(([k]) => k);

    return {
      sampleCount: summaries.length,
      meanBpm: meanOf(summaries.map((s) => s.primaryBpm)),
      meanPercussiveRatio: meanOf(summaries.map((s) => s.percussiveEnergyRatio)),
      meanVocalPresence: meanOf(summaries.map((s) => s.vocalPresenceRatio)),
      meanBrightness: meanOf(summaries.map((s) => s.timbralBrightness)),
      meanDynamicRangeDb: meanOf(summaries.map((s) => s.dynamicRangeDb)),
      preferredKeys
    };
  }

  public lookupCachedPerception(
    candidate: {
      trackId: string;
      title: string;
      artist: string;
    },
    preloadedSummaries?: Map<string, ForYouMpePerceptionSummary>
  ): ForYouMpePerceptionSummary | null {
    const key = buildNormalizedMatchKey(candidate.title, candidate.artist);
    const remote = preloadedSummaries?.get(key);
    if (remote) return remote;
    const doc = this.engine.getCachedRepresentation({
      canonicalTrackKey: key,
      trackId: candidate.trackId,
      title: candidate.title,
      artist: candidate.artist
    });
    return doc ? extractPerceptionSummary(doc) : null;
  }

  public static formatUserProfileForAiPrompt(profile: UserMpePreferenceProfile | null): string | null {
    if (!profile || profile.sampleCount <= 0) return null;
    const parts: string[] = [];
    if (profile.meanBpm !== null) {
      parts.push(`tempo sweet spot ~${Math.round(profile.meanBpm)} BPM`);
    }
    if (profile.meanVocalPresence !== null) {
      const vLabel =
        profile.meanVocalPresence >= 0.55
          ? 'vocal-led'
          : profile.meanVocalPresence <= 0.2
            ? 'mostly instrumental'
            : 'balanced vocal/instrumental';
      parts.push(`${vLabel} (${Math.round(profile.meanVocalPresence * 100)}% vocal presence)`);
    }
    if (profile.meanPercussiveRatio !== null) {
      const pLabel =
        profile.meanPercussiveRatio >= 0.35
          ? 'rhythmic/percussive drive'
          : 'smooth harmonic texture';
      parts.push(`${pLabel} (${Math.round(profile.meanPercussiveRatio * 100)}% percussive)`);
    }
    if (profile.meanBrightness !== null) {
      const bLabel =
        profile.meanBrightness >= 0.5 ? 'crisp/bright timbre' : profile.meanBrightness <= 0.25 ? 'warm/mellow timbre' : 'balanced timbre';
      parts.push(bLabel);
    }
    if (profile.meanDynamicRangeDb !== null) {
      parts.push(`~${profile.meanDynamicRangeDb.toFixed(1)} dB dynamic range`);
    }
    if (profile.preferredKeys.length > 0) {
      parts.push(`frequent tonal centers: ${profile.preferredKeys.join(', ')}`);
    }
    if (parts.length === 0) return null;
    return `Measured Audio DNA (MPE from ${profile.sampleCount} analyzed tracks): ${parts.join('; ')}. Match this sonic feel alongside genre, and cite concrete musical fit in "reason".`;
  }

  public async preloadSummariesForTracks(
    tracks: Array<{ title: string; artist: string }>,
    supabaseOverride?: SupabaseOverride
  ): Promise<Map<string, ForYouMpePerceptionSummary>> {
    const keys = tracks.map((t) => buildNormalizedMatchKey(t.title, t.artist)).filter(Boolean);
    return SupabaseMpeRepository.fetchCachedSummariesByKeys(keys, supabaseOverride);
  }

  public computeSimilarityToProfile(
    candidateSummary: ForYouMpePerceptionSummary,
    profile: UserMpePreferenceProfile | null
  ): number | null {
    if (!profile || profile.sampleCount <= 0) return null;
    const cVec = buildFeatureVector(candidateSummary);
    if (!cVec) return null;

    const pVec = [
      profile.meanBpm !== null ? Math.min(1.2, Math.max(0.2, profile.meanBpm / 180)) : cVec[0],
      profile.meanPercussiveRatio !== null ? profile.meanPercussiveRatio : cVec[1],
      profile.meanVocalPresence !== null ? profile.meanVocalPresence : cVec[2],
      profile.meanBrightness !== null ? profile.meanBrightness : cVec[3],
      profile.meanDynamicRangeDb !== null ? Math.min(1.0, Math.max(0.0, profile.meanDynamicRangeDb / 24)) : cVec[4]
    ];

    const sim = cosineSim(cVec, pVec);
    const confWeight = candidateSummary.overallConfidence !== null
      ? Math.max(0.35, candidateSummary.overallConfidence)
      : 0.5;
    return Number((sim * (0.7 + 0.3 * confWeight)).toFixed(4));
  }

  public evaluateCandidatesAndScheduleBackground<
    T extends {
      trackId: string;
      spotifyUri?: string;
      title: string;
      artist: string;
      previewUrl?: string;
      audiusStreamUrl?: string;
      bpm?: number;
      mlScore: number;
      mpePerception?: ForYouMpePerceptionSummary;
      mpeExperimentalScore?: number;
    }
  >(params: {
    candidates: T[];
    positiveHistoryTracks: Array<{
      trackId?: string;
      title: string;
      artist: string;
      previewUrl?: string;
      audiusStreamUrl?: string;
    }>;
    preloadedSummaries?: Map<string, ForYouMpePerceptionSummary>;
    learnedProfileFallback?: UserMpePreferenceProfile | null;
    scheduleBackground?: boolean;
    applyExperimentalRerank?: boolean;
  }): {
    candidates: Array<T & { mpePerception?: ForYouMpePerceptionSummary; mpeExperimentalScore?: number }>;
    experiment: ForYouMpeExperimentReport;
  } {
    const builtProfile = this.buildUserPreferenceProfile(
      params.positiveHistoryTracks,
      params.preloadedSummaries
    );
    const userProfile = builtProfile || params.learnedProfileFallback || null;
    const toSchedule: Array<{
      canonicalTrackKey: string;
      trackId: string;
      spotifyUri?: string | null;
      title: string;
      artist: string;
      previewUrl?: string | null;
      audiusStreamUrl?: string | null;
    }> = [];

    if (params.scheduleBackground) {
      for (const hist of params.positiveHistoryTracks.slice(0, 8)) {
        if (!hist.previewUrl && !hist.audiusStreamUrl) continue;
        const hKey = buildNormalizedMatchKey(hist.title, hist.artist);
        const existing = this.lookupCachedPerception(
          { trackId: hist.trackId || hKey, title: hist.title, artist: hist.artist },
          params.preloadedSummaries
        );
        if (!existing) {
          toSchedule.push({
            canonicalTrackKey: hKey,
            trackId: hist.trackId || hKey,
            title: hist.title,
            artist: hist.artist,
            previewUrl: hist.previewUrl || null,
            audiusStreamUrl: hist.audiusStreamUrl || null
          });
        }
      }
    }

    let withTtmr = 0;
    const enriched = params.candidates.map((cand, idx) => {
      const summary = this.lookupCachedPerception(cand, params.preloadedSummaries);
      if (!summary) {
        if (params.scheduleBackground && (cand.audiusStreamUrl || cand.previewUrl)) {
          toSchedule.push({
            canonicalTrackKey: buildNormalizedMatchKey(cand.title, cand.artist),
            trackId: cand.trackId,
            spotifyUri: cand.spotifyUri || null,
            title: cand.title,
            artist: cand.artist,
            previewUrl: cand.previewUrl || null,
            audiusStreamUrl: cand.audiusStreamUrl || null
          });
        }
        return {
          item: cand,
          baselineRank: idx + 1,
          baselineScore: cand.mlScore,
          mpeSimilarity: null as number | null,
          mpeAugmentedScore: cand.mlScore,
          hasTtmr: false
        };
      }

      withTtmr += 1;
      const sim = userProfile ? this.computeSimilarityToProfile(summary, userProfile) : null;
      // Isolated experimental blend: 82% baseline intelligence + 18% MPE similarity when available
      const augmented = sim !== null
        ? Number(Math.min(0.99, Math.max(0.05, cand.mlScore * 0.82 + sim * 0.18)).toFixed(4))
        : cand.mlScore;

      const updatedItem: T = {
        ...cand,
        bpm: cand.bpm ?? (summary.primaryBpm !== null && (summary.primaryBpmConfidence ?? 0) >= 0.35
          ? Math.round(summary.primaryBpm)
          : undefined),
        mpePerception: summary,
        mpeExperimentalScore: augmented
      };

      return {
        item: updatedItem,
        baselineRank: idx + 1,
        baselineScore: cand.mlScore,
        mpeSimilarity: sim,
        mpeAugmentedScore: augmented,
        hasTtmr: true
      };
    });

    const queuedCount = params.scheduleBackground && toSchedule.length > 0
      ? this.engine.scheduleBackgroundAnalysis(toSchedule, 20)
      : 0;

    // Compute experimental rank order without mutating baseline order unless explicitly opted in
    const byExperimental = [...enriched].sort((a, b) => b.mpeAugmentedScore - a.mpeAugmentedScore);
    const experimentalRankMap = new Map<string, number>();
    byExperimental.forEach((entry, rIdx) => {
      experimentalRankMap.set(entry.item.trackId + '::' + entry.baselineRank, rIdx + 1);
    });

    const rankComparisons: MpeExperimentCandidateDelta[] = enriched.map((e) => ({
      trackId: e.item.trackId,
      title: e.item.title,
      artist: e.item.artist,
      baselineRank: e.baselineRank,
      mpeAugmentedRank: experimentalRankMap.get(e.item.trackId + '::' + e.baselineRank) || e.baselineRank,
      baselineScore: e.baselineScore,
      mpeFeatureSimilarity: e.mpeSimilarity,
      mpeAugmentedScore: e.mpeAugmentedScore,
      hasTtmr: e.hasTtmr
    }));

    const finalList = params.applyExperimentalRerank
      ? byExperimental.map((e) => e.item)
      : enriched.map((e) => e.item);

    return {
      candidates: finalList,
      experiment: {
        enabled: true,
        engineVersion: 'mpe-v1.1.0',
        candidatesEvaluated: params.candidates.length,
        candidatesWithTtmr: withTtmr,
        historyTracksWithTtmr: userProfile?.sampleCount || 0,
        backgroundAnalysesQueued: queuedCount,
        userMpeProfile: userProfile,
        rankComparisons
      }
    };
  }
}
