/**
 * TuneMind Temporal Musical Representation (TTMR v0.1)
 *
 * Contract version: tunemind.ttmr/v0.1
 *
 * Rules enforced by this contract:
 * 1. Unknown values MUST be `null` (never coerced to 0).
 * 2. Preserve confidence and signal quality indicators.
 * 3. Preserve extractor and model versions.
 * 4. Do not silently overwrite previous analyses (versioned via `analysisId`, `revision`, `supersedesAnalysisId`).
 * 5. Distinguish recording-intrinsic musical characteristics from listener behavior (no user telemetry fields).
 * 6. Extensible via `extensions` for future MPE versions.
 */

export const TTMR_CONTRACT_VERSION = 'tunemind.ttmr/v0.1' as const;

export type TtmrSourceType =
  | 'audius_stream'
  | 'itunes_preview'
  | 'local_authorized_file'
  | 'os_live_capture'
  | 'authorized_url';

export type TtmrSourceScope = 'full_recording' | 'preview_clip' | 'live_window';

export type TtmrAnalysisState = 'complete' | 'partial' | 'failed' | 'audio_unavailable';

export interface TtmrRecordingIdentity {
  canonicalTrackKey: string;
  trackId: string;
  spotifyUri: string | null;
  title: string | null;
  artist: string | null;
  fingerprintSha256: string | null;
  pcmFingerprintSha256: string | null;
  durationMs: number | null;
  analyzedDurationMs: number | null;
}

export interface TtmrProvenance {
  sourceType: TtmrSourceType;
  sourceScope: TtmrSourceScope;
  sourceLabel: string;
  sourceUrlHash: string | null;
  authorized: boolean;
  authorizationBasis: string;
  acquiredAtIso: string;
  audioRetainedPermanently: false;
}

export interface TtmrAudioFormat {
  analysisSampleRateHz: number | null;
  originalSampleRateHz: number | null;
  analysisChannels: number | null;
  originalChannels: number | null;
  codec: string | null;
  byteSize: number | null;
}

export interface TtmrAnalysisStatus {
  state: TtmrAnalysisState;
  failureReason: string | null;
  warnings: string[];
}

export interface TtmrModuleVersion {
  name: string;
  version: string;
  library: string;
  status: 'ok' | 'partial' | 'unavailable' | 'failed';
  notes: string | null;
}

export interface TtmrExtractorVersions {
  engineVersion: string;
  modules: Record<string, TtmrModuleVersion>;
}

export interface TtmrQualityIndicators {
  overallConfidence: number | null;
  clippingRatio: number | null;
  silenceRatio: number | null;
  estimatedSnrDb: number | null;
  domainConfidences: Record<string, number | null>;
}

export interface TtmrTempoHypothesis {
  bpm: number;
  confidence: number;
  relation: string;
}

export interface TtmrGlobalFeatures {
  rhythm: {
    primaryBpm: number | null;
    primaryBpmConfidence: number | null;
    tempoHypotheses: TtmrTempoHypothesis[];
    meanOnsetRatePerSec: number | null;
    rhythmicStability: number | null;
    beatCount: number | null;
  };
  vocals: {
    vocalPresenceRatio: number | null;
    predominantVocalPitchHz: number | null;
    vocalPitchRangeSemitones: number | null;
    deliveryVariance: number | null;
    singerIdentitySupported: false;
  };
  melody: {
    predominantPitchHz: number | null;
    pitchRangeSemitones: number | null;
    contourDirectionBias: number | null;
    voicedPitchRatio: number | null;
  };
  harmony: {
    estimatedKey: string | null;
    estimatedScale: string | null;
    keyConfidence: number | null;
    harmonicChangeRatePerMin: number | null;
  };
  instrumentation: {
    harmonicEnergyRatio: number | null;
    percussiveEnergyRatio: number | null;
    familyProbabilities: Record<string, number | null>;
    timbralBrightness: number | null;
  };
  energy: {
    meanRmsDb: number | null;
    peakDb: number | null;
    dynamicRangeDb: number | null;
    crestFactor: number | null;
    energyVariance: number | null;
  };
  acoustics: {
    spectralCentroidHzMean: number | null;
    spectralRolloffHzMean: number | null;
    spectralFluxMean: number | null;
    spectralFlatnessMean: number | null;
    mfccMean: number[] | null;
    frequencyBandDistribution: Record<string, number> | null;
  };
}

export interface TtmrTemporalFrame {
  timeMs: number;
  endTimeMs: number;
  rmsDb: number | null;
  energyNorm: number | null;
  onsetDensityPerSec: number | null;
  localBpm: number | null;
  vocalActivityProb: number | null;
  vocalPitchHz: number | null;
  melodicPitchHz: number | null;
  melodicContourSlope: number | null;
  spectralCentroidHz: number | null;
  spectralRolloffHz: number | null;
  spectralFlux: number | null;
  percussiveRatio: number | null;
  dominantChord: string | null;
  chordConfidence: number | null;
}

export interface TtmrDenseStreamDescriptor {
  name: string;
  dtype: 'float32';
  shape: number[];
  hopMs: number;
  byteOffset: number;
  byteLength: number;
}

export interface TtmrTemporalMeasurements {
  frameHopMs: number | null;
  windowMs: number | null;
  frames: TtmrTemporalFrame[];
  denseStreams: {
    binarySidecarPath: string | null;
    binaryByteSize: number | null;
    streams: TtmrDenseStreamDescriptor[];
  };
}

export interface TtmrBeatEvent {
  timeMs: number;
  strength: number | null;
  isDownbeatCandidate: boolean | null;
}

export interface TtmrOnsetEvent {
  timeMs: number;
  strength: number | null;
}

export interface TtmrVocalSegmentEvent {
  startMs: number;
  endMs: number;
  confidence: number;
  medianPitchHz: number | null;
  pitchContourDirection: string | null;
  deliveryStyleHint: string | null;
}

export interface TtmrChordChangeEvent {
  timeMs: number;
  endMs: number | null;
  chord: string;
  confidence: number;
  alternatives: Array<{ chord: string; probability: number }>;
}

export interface TtmrEnergyTransitionEvent {
  timeMs: number;
  direction: 'increase' | 'decrease';
  deltaDb: number;
  confidence: number;
}

export interface TtmrRhythmicChangeEvent {
  timeMs: number;
  changeType: string;
  beforeValue: number | null;
  afterValue: number | null;
  confidence: number;
}

export interface TtmrMusicalEvents {
  beatsMs: TtmrBeatEvent[];
  onsetsMs: TtmrOnsetEvent[];
  vocalSegments: TtmrVocalSegmentEvent[];
  chordChanges: TtmrChordChangeEvent[];
  energyTransitions: TtmrEnergyTransitionEvent[];
  rhythmicChanges: TtmrRhythmicChangeEvent[];
}

export interface TtmrStructuralSection {
  sectionIndex: number;
  startMs: number;
  endMs: number;
  label: string;
  labelCertainty: 'acoustic_boundary_only' | 'heuristic_role' | 'low_confidence';
  confidence: number;
  meanEnergyDb: number | null;
  dominantTexture: string | null;
}

export interface TtmrLearnedEmbeddings {
  status: 'available' | 'deferred_not_provisioned' | 'failed';
  modelId: string | null;
  modelVersion: string | null;
  dimensions: number | null;
  segmentHopMs: number | null;
  binarySidecarPath: string | null;
  binaryByteSize: number | null;
  notes: string | null;
}

export interface TtmrDocument {
  schemaVersion: typeof TTMR_CONTRACT_VERSION;
  analysisId: string;
  revision: number;
  supersedesAnalysisId: string | null;
  createdAtIso: string;
  processingDurationMs: number | null;
  recordingIdentity: TtmrRecordingIdentity;
  provenance: TtmrProvenance;
  audioFormat: TtmrAudioFormat;
  analysisStatus: TtmrAnalysisStatus;
  extractorVersions: TtmrExtractorVersions;
  quality: TtmrQualityIndicators;
  globalFeatures: TtmrGlobalFeatures;
  temporalMeasurements: TtmrTemporalMeasurements;
  musicalEvents: TtmrMusicalEvents;
  structuralSections: TtmrStructuralSection[];
  learnedEmbeddings: TtmrLearnedEmbeddings;
  extensions?: Record<string, unknown>;
}

export interface TtmrValidationResult {
  valid: boolean;
  errors: string[];
}

function isFiniteOrNull(v: unknown): boolean {
  return v === null || (typeof v === 'number' && Number.isFinite(v));
}

function isUnitIntervalOrNull(v: unknown): boolean {
  return v === null || (typeof v === 'number' && Number.isFinite(v) && v >= 0 && v <= 1);
}

/**
 * Validates a TTMR v0.1 document against structural, typing, and semantic invariants
 * (including strict null-vs-zero checks, timestamp monotonicity, and confidence bounds).
 */
export function validateTtmrDocument(doc: unknown): TtmrValidationResult {
  const errors: string[] = [];
  if (!doc || typeof doc !== 'object') {
    return { valid: false, errors: ['TTMR document must be a non-null object'] };
  }
  const d = doc as Partial<TtmrDocument>;

  if (d.schemaVersion !== TTMR_CONTRACT_VERSION) {
    errors.push(`Invalid schemaVersion: expected "${TTMR_CONTRACT_VERSION}", got "${String(d.schemaVersion)}"`);
  }
  if (!d.analysisId || typeof d.analysisId !== 'string') {
    errors.push('analysisId must be a non-empty string');
  }
  if (typeof d.revision !== 'number' || !Number.isInteger(d.revision) || d.revision < 1) {
    errors.push('revision must be an integer >= 1');
  }
  if (!d.createdAtIso || Number.isNaN(Date.parse(d.createdAtIso))) {
    errors.push('createdAtIso must be a valid ISO-8601 date-time string');
  }

  if (!d.recordingIdentity || typeof d.recordingIdentity !== 'object') {
    errors.push('recordingIdentity is required');
  } else {
    if (!d.recordingIdentity.canonicalTrackKey) errors.push('recordingIdentity.canonicalTrackKey is required');
    if (!d.recordingIdentity.trackId) errors.push('recordingIdentity.trackId is required');
    if (d.recordingIdentity.durationMs !== null && d.recordingIdentity.durationMs <= 0) {
      errors.push('recordingIdentity.durationMs must be null or > 0 (never 0 for unknown)');
    }
    if (d.recordingIdentity.analyzedDurationMs !== null && d.recordingIdentity.analyzedDurationMs <= 0) {
      errors.push('recordingIdentity.analyzedDurationMs must be null or > 0');
    }
  }

  if (!d.provenance || typeof d.provenance !== 'object') {
    errors.push('provenance is required');
  } else {
    if (d.provenance.audioRetainedPermanently !== false) {
      errors.push('provenance.audioRetainedPermanently must be false');
    }
  }

  if (!d.quality || typeof d.quality !== 'object') {
    errors.push('quality is required');
  } else {
    if (!isUnitIntervalOrNull(d.quality.overallConfidence)) {
      errors.push('quality.overallConfidence must be null or in [0, 1]');
    }
    for (const [k, v] of Object.entries(d.quality.domainConfidences || {})) {
      if (!isUnitIntervalOrNull(v)) {
        errors.push(`quality.domainConfidences.${k} must be null or in [0, 1]`);
      }
    }
  }

  if (!d.globalFeatures || typeof d.globalFeatures !== 'object') {
    errors.push('globalFeatures is required');
  } else {
    if (d.globalFeatures.vocals?.singerIdentitySupported !== false) {
      errors.push('globalFeatures.vocals.singerIdentitySupported must be false in v0.1');
    }
    if (d.globalFeatures.rhythm?.primaryBpm !== null && (!Number.isFinite(d.globalFeatures.rhythm?.primaryBpm) || (d.globalFeatures.rhythm?.primaryBpm ?? 0) <= 0)) {
      errors.push('globalFeatures.rhythm.primaryBpm must be null or > 0 (unknown BPM must never be 0)');
    }
    if (!isFiniteOrNull(d.globalFeatures.energy?.meanRmsDb)) {
      errors.push('globalFeatures.energy.meanRmsDb must be finite number or null');
    }
  }

  if (!d.temporalMeasurements || !Array.isArray(d.temporalMeasurements.frames)) {
    errors.push('temporalMeasurements.frames must be an array');
  } else {
    let prevTime = -1;
    for (let i = 0; i < d.temporalMeasurements.frames.length; i++) {
      const f = d.temporalMeasurements.frames[i];
      if (typeof f.timeMs !== 'number' || f.timeMs < prevTime) {
        errors.push(`temporalMeasurements.frames[${i}].timeMs must be non-decreasing`);
        break;
      }
      prevTime = f.timeMs;
    }
  }

  if (!d.musicalEvents || typeof d.musicalEvents !== 'object') {
    errors.push('musicalEvents is required');
  } else {
    let prevBeat = -1;
    for (const b of d.musicalEvents.beatsMs || []) {
      if (b.timeMs < prevBeat) {
        errors.push('musicalEvents.beatsMs must be sorted in ascending timeMs order');
        break;
      }
      prevBeat = b.timeMs;
    }
    for (const vs of d.musicalEvents.vocalSegments || []) {
      if (vs.endMs < vs.startMs) {
        errors.push('vocalSegments endMs must be >= startMs');
        break;
      }
    }
  }

  if (!Array.isArray(d.structuralSections)) {
    errors.push('structuralSections must be an array');
  } else {
    for (const sec of d.structuralSections) {
      if (sec.endMs < sec.startMs) {
        errors.push(`structuralSections[${sec.sectionIndex}] endMs must be >= startMs`);
        break;
      }
      if (sec.confidence < 0 || sec.confidence > 1) {
        errors.push(`structuralSections[${sec.sectionIndex}] confidence must be in [0, 1]`);
        break;
      }
    }
  }

  if (!d.learnedEmbeddings || typeof d.learnedEmbeddings !== 'object') {
    errors.push('learnedEmbeddings is required');
  }

  return {
    valid: errors.length === 0,
    errors
  };
}
