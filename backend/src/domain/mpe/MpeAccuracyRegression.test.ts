import fs from 'fs';
import os from 'os';
import path from 'path';
import {
  MPE_CURRENT_ENGINE_VERSION,
  MusicalPerceptionEngine
} from './MusicalPerceptionEngine';
import { ForYouMpeBridge, type ForYouMpePerceptionSummary } from './ForYouMpeBridge';
import { buildCompactTtmrPayload, extractSummaryFromTtmr, SupabaseMpeRepository } from './SupabaseMpeRepository';
import { SelfLearningDiscoveryEngine } from '../recommendation/SelfLearningDiscoveryEngine';
import { buildNormalizedMatchKey } from '../identity/trackIdentity';
import { validateTtmrDocument } from './ttmr';

const SAMPLE_RATE = 22050;

function writeMonoWav(filePath: string, samples: Float32Array, sampleRate = SAMPLE_RATE): void {
  const numSamples = samples.length;
  const buffer = Buffer.alloc(44 + numSamples * 2);

  buffer.write('RIFF', 0);
  buffer.writeUInt32LE(36 + numSamples * 2, 4);
  buffer.write('WAVE', 8);
  buffer.write('fmt ', 12);
  buffer.writeUInt32LE(16, 16);
  buffer.writeUInt16LE(1, 20);
  buffer.writeUInt16LE(1, 22);
  buffer.writeUInt32LE(sampleRate, 24);
  buffer.writeUInt32LE(sampleRate * 2, 28);
  buffer.writeUInt16LE(2, 32);
  buffer.writeUInt16LE(16, 34);
  buffer.write('data', 36);
  buffer.writeUInt32LE(numSamples * 2, 40);

  for (let i = 0; i < numSamples; i++) {
    const clamped = Math.max(-1, Math.min(1, samples[i]));
    buffer.writeInt16LE(Math.round(clamped * 32767), 44 + i * 2);
  }
  fs.writeFileSync(filePath, buffer);
}

function makeSoloPianoLikeWav(filePath: string, durationSec = 12): void {
  const n = SAMPLE_RATE * durationSec;
  const out = new Float32Array(n);
  // 2s note events, sharp hammer attack + clean exponential decay, zero pitch vibrato
  const chordRoots = [261.63, 329.63, 392.0, 293.66, 349.23, 440.0];
  for (let i = 0; i < n; i++) {
    const t = i / SAMPLE_RATE;
    const noteIdx = Math.floor(t / 1.5);
    const noteT = t - noteIdx * 1.5;
    const f0 = chordRoots[noteIdx % chordRoots.length];
    const env = Math.min(1, noteT / 0.008) * Math.exp(-noteT * 2.4);
    const sig =
      0.55 * Math.sin(2 * Math.PI * f0 * t) +
      0.24 * Math.sin(2 * Math.PI * f0 * 2 * t) +
      0.10 * Math.sin(2 * Math.PI * f0 * 3 * t) +
      0.04 * Math.sin(2 * Math.PI * f0 * 4 * t);
    out[i] = 0.55 * env * sig;
  }
  writeMonoWav(filePath, out);
}

function makeGuitarPluckWav(filePath: string, durationSec = 12): void {
  const n = SAMPLE_RATE * durationSec;
  const out = new Float32Array(n);
  const notes = [196.0, 246.94, 293.66, 392.0, 220.0, 261.63, 329.63, 440.0];
  for (let i = 0; i < n; i++) {
    const t = i / SAMPLE_RATE;
    const step = Math.floor(t / 0.5);
    const stepT = t - step * 0.5;
    const f0 = notes[step % notes.length];
    const env = Math.min(1, stepT / 0.004) * Math.exp(-stepT * 5.2);
    const s =
      0.5 * Math.sin(2 * Math.PI * f0 * t) +
      0.28 * Math.sin(2 * Math.PI * f0 * 2 * t) +
      0.14 * Math.sin(2 * Math.PI * f0 * 3 * t);
    out[i] = 0.55 * env * s;
  }
  writeMonoWav(filePath, out);
}

function makeTempoBeatWav(filePath: string, bpm: number, durationSec = 18): void {
  const n = SAMPLE_RATE * durationSec;
  const out = new Float32Array(n);
  const beatPeriod = 60 / bpm;
  let noiseState = 1337;
  const nextRand = () => {
    noiseState = (noiseState * 1664525 + 1013904223) >>> 0;
    return (noiseState / 0xffffffff) * 2 - 1;
  };
  for (let i = 0; i < n; i++) {
    const t = i / SAMPLE_RATE;
    const phase = t % beatPeriod;
    const kickEnv = Math.exp(-phase * 28);
    const kickFreq = 52 + 95 * Math.exp(-phase * 40);
    const kick = 0.72 * kickEnv * Math.sin(2 * Math.PI * kickFreq * phase);
    const hatPhase = (t + beatPeriod / 2) % beatPeriod;
    const hat = 0.14 * Math.exp(-hatPhase * 65) * nextRand();
    const bass = 0.18 * Math.sin(2 * Math.PI * 65.41 * t);
    out[i] = Math.max(-0.95, Math.min(0.95, kick + hat + bass));
  }
  writeMonoWav(filePath, out);
}

function makeBassPlusHighMelodyWav(filePath: string, durationSec = 12): void {
  const n = SAMPLE_RATE * durationSec;
  const out = new Float32Array(n);
  const melody = [329.63, 392.0, 440.0, 392.0, 349.23, 329.63]; // E4, G4, A4, G4, F4, E4
  for (let i = 0; i < n; i++) {
    const t = i / SAMPLE_RATE;
    const bass = 0.50 * Math.sin(2 * Math.PI * 82.41 * t); // Strong E2 bass
    const melIdx = Math.floor(t / 1.0) % melody.length;
    const fMel = melody[melIdx];
    const mel =
      0.32 * Math.sin(2 * Math.PI * fMel * t) +
      0.10 * Math.sin(2 * Math.PI * fMel * 2 * t);
    out[i] = Math.max(-0.95, Math.min(0.95, bass + mel));
  }
  writeMonoWav(filePath, out);
}

function makePercussiveNoiseWav(filePath: string, durationSec = 10): void {
  const n = SAMPLE_RATE * durationSec;
  const out = new Float32Array(n);
  let state = 987654321;
  for (let i = 0; i < n; i++) {
    state = (state * 1664525 + 1013904223) >>> 0;
    const rnd = (state / 0xffffffff) * 2 - 1;
    out[i] = 0.35 * rnd;
  }
  writeMonoWav(filePath, out);
}

function makeTwoSectionAlternatingWav(filePath: string, durationSec = 45): void {
  const n = SAMPLE_RATE * durationSec;
  const out = new Float32Array(n);
  let state = 424242;
  const nextRand = () => {
    state = (state * 1664525 + 1013904223) >>> 0;
    return (state / 0xffffffff) * 2 - 1;
  };
  for (let i = 0; i < n; i++) {
    const t = i / SAMPLE_RATE;
    const inChorusB = t >= 15 && t < 30;
    if (inChorusB) {
      // Intense percussive electronic section B (15s - 30s)
      const beatT = t % 0.5;
      const kick = 0.7 * Math.exp(-beatT * 26) * Math.sin(2 * Math.PI * 62 * beatT);
      const bright = 0.25 * Math.sin(2 * Math.PI * 523.25 * t) + 0.12 * nextRand();
      out[i] = Math.max(-0.95, Math.min(0.95, kick + bright));
    } else {
      // Quiet mellow harmonic section A (0 - 15s and 30 - 45s)
      out[i] = 0.14 * Math.sin(2 * Math.PI * 261.63 * t) + 0.08 * Math.sin(2 * Math.PI * 329.63 * t);
    }
  }
  writeMonoWav(filePath, out);
}

describe('MPE v1.1.0 Accuracy Regression Suite', () => {
  let tmpRoot: string;
  let engine: MusicalPerceptionEngine;

  beforeAll(() => {
    tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'tunemind-mpe-reg-'));
    engine = new MusicalPerceptionEngine({
      storeDir: path.join(tmpRoot, 'store'),
      tempDir: path.join(tmpRoot, 'tmp')
    });
  });

  afterAll(() => {
    engine.shutdownWorker();
    fs.rmSync(tmpRoot, { recursive: true, force: true });
  });

  it('rejects false vocal detection on solo piano and acoustic guitar recordings', async () => {
    const pianoWav = path.join(tmpRoot, 'solo_piano.wav');
    const guitarWav = path.join(tmpRoot, 'solo_guitar.wav');
    makeSoloPianoLikeWav(pianoWav, 12);
    makeGuitarPluckWav(guitarWav, 12);

    const pianoRes = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:solo-piano',
      trackId: 'reg:solo-piano',
      title: 'Reg Solo Piano',
      artist: 'MPE Regression',
      localFilePath: pianoWav
    });
    const guitarRes = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:solo-guitar',
      trackId: 'reg:solo-guitar',
      title: 'Reg Solo Guitar',
      artist: 'MPE Regression',
      localFilePath: guitarWav
    });

    expect(pianoRes.validationErrors).toEqual([]);
    expect(guitarRes.validationErrors).toEqual([]);
    expect(pianoRes.ttmr.extractorVersions.engineVersion).toBe(MPE_CURRENT_ENGINE_VERSION);
    expect(pianoRes.ttmr.globalFeatures.vocals.vocalPresenceRatio!).toBeLessThan(0.15);
    expect(guitarRes.ttmr.globalFeatures.vocals.vocalPresenceRatio!).toBeLessThan(0.2);
  }, 90_000);

  it('tracks accurate BPM without 0.5x/2x lock-in on 75 BPM and 100 BPM grooves', async () => {
    const slowWav = path.join(tmpRoot, 'beat_75bpm.wav');
    const medWav = path.join(tmpRoot, 'beat_100bpm.wav');
    makeTempoBeatWav(slowWav, 75, 18);
    makeTempoBeatWav(medWav, 100, 18);

    const slowRes = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:beat-75',
      trackId: 'reg:beat-75',
      title: 'Reg Beat 75',
      artist: 'MPE Regression',
      localFilePath: slowWav
    });
    const medRes = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:beat-100',
      trackId: 'reg:beat-100',
      title: 'Reg Beat 100',
      artist: 'MPE Regression',
      localFilePath: medWav
    });

    const slowBpm = slowRes.ttmr.globalFeatures.rhythm.primaryBpm!;
    const medBpm = medRes.ttmr.globalFeatures.rhythm.primaryBpm!;
    expect(slowBpm).toBeGreaterThanOrEqual(70);
    expect(slowBpm).toBeLessThanOrEqual(80);
    expect(medBpm).toBeGreaterThanOrEqual(95);
    expect(medBpm).toBeLessThanOrEqual(105);
    expect(medRes.ttmr.musicalEvents.beatsMs.length).toBeGreaterThanOrEqual(18);
    expect((medRes.ttmr.extensions as any)?.syncopationIndex).toBeGreaterThanOrEqual(0);
  }, 90_000);

  it('tracks predominant melody above 135 Hz even with strong 82 Hz sub-bass', async () => {
    const bassMelWav = path.join(tmpRoot, 'bass_melody.wav');
    makeBassPlusHighMelodyWav(bassMelWav, 12);

    const res = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:bass-melody',
      trackId: 'reg:bass-melody',
      title: 'Reg Bass Plus Melody',
      artist: 'MPE Regression',
      localFilePath: bassMelWav
    });

    const melHz = res.ttmr.globalFeatures.melody.predominantPitchHz;
    expect(melHz).not.toBeNull();
    expect(melHz!).toBeGreaterThanOrEqual(240);
    expect(res.ttmr.globalFeatures.melody.pitchRangeSemitones!).toBeGreaterThanOrEqual(2);
  }, 60_000);

  it('preserves chord and harmonic uncertainty as null on broadband unpitched noise', async () => {
    const noiseWav = path.join(tmpRoot, 'noise_unpitched.wav');
    makePercussiveNoiseWav(noiseWav, 10);

    const res = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:noise-unpitched',
      trackId: 'reg:noise-unpitched',
      title: 'Reg Unpitched Noise',
      artist: 'MPE Regression',
      localFilePath: noiseWav
    });

    expect(res.validationErrors).toEqual([]);
    const nullChords = res.ttmr.temporalMeasurements.frames.filter((f) => f.dominantChord === null).length;
    expect(nullChords / res.ttmr.temporalMeasurements.frames.length).toBeGreaterThanOrEqual(0.5);
  }, 60_000);

  it('separates sub-bass energy from midrange solo piano instrumentation', async () => {
    const beatWav = path.join(tmpRoot, 'beat_100bpm.wav');
    const pianoWav = path.join(tmpRoot, 'solo_piano.wav');

    const beatRes = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:beat-100',
      trackId: 'reg:beat-100',
      title: 'Reg Beat 100',
      artist: 'MPE Regression',
      localFilePath: beatWav
    });
    const pianoRes = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:solo-piano',
      trackId: 'reg:solo-piano',
      title: 'Reg Solo Piano',
      artist: 'MPE Regression',
      localFilePath: pianoWav
    });

    expect(beatRes.cacheHit).toBe(true);
    expect(pianoRes.cacheHit).toBe(true);
    const beatBass = beatRes.ttmr.globalFeatures.instrumentation.familyProbabilities.bass_low_end;
    const pianoBass = pianoRes.ttmr.globalFeatures.instrumentation.familyProbabilities.bass_low_end;
    expect(beatBass).not.toBeNull();
    expect(pianoBass).not.toBeNull();
    expect(beatBass).toBeGreaterThan(pianoBass! + 0.35);
    const beatSub =
      beatRes.ttmr.globalFeatures.acoustics.frequencyBandDistribution!.sub_bass_20_60hz +
      beatRes.ttmr.globalFeatures.acoustics.frequencyBandDistribution!.bass_60_250hz;
    const pianoSub =
      pianoRes.ttmr.globalFeatures.acoustics.frequencyBandDistribution!.sub_bass_20_60hz +
      pianoRes.ttmr.globalFeatures.acoustics.frequencyBandDistribution!.bass_60_250hz;
    expect(beatSub).toBeGreaterThan(pianoSub + 0.3);
    expect(Array.isArray((beatRes.ttmr.extensions as any)?.instrumentationFrames)).toBe(true);
  }, 60_000);

  it('segments alternating A-B-A energy structure without over-segmentation or fake labels', async () => {
    const abaWav = path.join(tmpRoot, 'aba_structure.wav');
    makeTwoSectionAlternatingWav(abaWav, 45);

    const res = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:aba-structure',
      trackId: 'reg:aba-structure',
      title: 'Reg ABA Structure',
      artist: 'MPE Regression',
      localFilePath: abaWav
    });

    expect(res.validationErrors).toEqual([]);
    expect(res.ttmr.structuralSections.length).toBeGreaterThanOrEqual(2);
    expect(res.ttmr.structuralSections.length).toBeLessThanOrEqual(6);
    for (const sec of res.ttmr.structuralSections) {
      expect(['acoustic_boundary_only', 'heuristic_role', 'low_confidence']).toContain(sec.labelCertainty);
    }
    expect(Array.isArray((res.ttmr.extensions as any)?.repeatedSectionClusters)).toBe(true);
  }, 90_000);

  it('preserves TTMR revisions, reads v1.1 chroma_stft_12xT sidecars, and guards null user profiles', async () => {
    const pianoWav = path.join(tmpRoot, 'solo_piano.wav');
    const rev2 = await engine.analyzeTrack({
      canonicalTrackKey: 'reg:solo-piano',
      trackId: 'reg:solo-piano',
      title: 'Reg Solo Piano',
      artist: 'MPE Regression',
      localFilePath: pianoWav,
      forceReanalyze: true
    });

    expect(rev2.cacheHit).toBe(false);
    expect(rev2.ttmr.revision).toBe(2);
    expect(validateTtmrDocument(rev2.ttmr).valid).toBe(true);
    expect(engine.getAllRevisions('reg:solo-piano').length).toBe(2);

    const chromaDesc = rev2.ttmr.temporalMeasurements.denseStreams.streams.find(
      (s) => s.name === 'chroma_stft_12xT'
    );
    expect(chromaDesc).toBeDefined();
    const chroma = engine.readDenseStream(rev2.ttmr, 'chroma_stft_12xT');
    expect(chroma).not.toBeNull();
    expect(chroma!.length).toBe(chromaDesc!.shape[0] * chromaDesc!.shape[1]);

    const bridge = new ForYouMpeBridge(engine);
    const nullSim = bridge.computeSimilarityToProfile(
      {
        analysisId: rev2.ttmr.analysisId,
        schemaVersion: rev2.ttmr.schemaVersion,
        sourceScope: 'full_recording',
        primaryBpm: 90,
        primaryBpmConfidence: 0.7,
        estimatedKey: 'C',
        estimatedScale: 'major',
        keyConfidence: 0.7,
        vocalPresenceRatio: 0.01,
        percussiveEnergyRatio: 0.1,
        timbralBrightness: 0.3,
        dynamicRangeDb: 12,
        meanRmsDb: -16,
        spectralCentroidHzMean: 900,
        sectionCount: 3,
        overallConfidence: 0.75
      },
      null
    );
    expect(nullSim).toBeNull();
  }, 90_000);

  it('supports Supabase-preloaded MPE summaries, compact TTMR payloads, and AI prompt formatting', async () => {
    const emptyEngine = new MusicalPerceptionEngine({
      storeDir: path.join(tmpRoot, 'empty_store'),
      tempDir: path.join(tmpRoot, 'empty_tmp')
    });
    try {
      const bridge = new ForYouMpeBridge(emptyEngine);
      const doc = engine.getCachedRepresentation({
        canonicalTrackKey: 'reg:beat-100',
        trackId: 'reg:beat-100',
        title: 'Reg Beat 100',
        artist: 'MPE Regression'
      });
      expect(doc).not.toBeNull();

      const summary = extractSummaryFromTtmr(doc!);
      const compact = buildCompactTtmrPayload(doc!);
      expect((compact as any).temporalMeasurements).toBeUndefined();
      expect(compact.recordingIdentity.canonicalTrackKey).toBe('reg:beat-100');

      const seedKey = buildNormalizedMatchKey('History Song', 'Test Artist');
      const candKey = buildNormalizedMatchKey('Candidate Song', 'Cand Artist');
      const preloaded = new Map<string, ForYouMpePerceptionSummary>([
        [seedKey, summary],
        [candKey, { ...summary, analysisId: 'ttmr_cand_preloaded' }]
      ]);

      const res = bridge.evaluateCandidatesAndScheduleBackground({
        candidates: [{ trackId: 'cand:1', title: 'Candidate Song', artist: 'Cand Artist', mlScore: 0.88 }],
        positiveHistoryTracks: [{ trackId: 'hist:1', title: 'History Song', artist: 'Test Artist' }],
        preloadedSummaries: preloaded,
        scheduleBackground: false,
        applyExperimentalRerank: true
      });

      expect(res.experiment.candidatesWithTtmr).toBe(1);
      expect(res.experiment.historyTracksWithTtmr).toBe(1);
      expect(res.candidates[0].mpePerception?.analysisId).toBe('ttmr_cand_preloaded');
      const promptStr = ForYouMpeBridge.formatUserProfileForAiPrompt(res.experiment.userMpeProfile);
      expect(promptStr).toContain('Measured Audio DNA (MPE from 1 analyzed tracks)');
      expect(ForYouMpeBridge.formatUserProfileForAiPrompt(null)).toBeNull();
    } finally {
      emptyEngine.shutdownWorker();
    }
  }, 30_000);

  it('ingests on-device MPE summary into repository cache and reinforces time-slot MPE weights on outcomes', async () => {
    const ingestTitle = `OnDeviceGroove_${Date.now()}`;
    const ingestArtist = 'LocalTestArtist';
    const key = buildNormalizedMatchKey(ingestTitle, ingestArtist);

    const saved = await SupabaseMpeRepository.upsertSummaryRecord({
      canonicalTrackKey: key,
      title: ingestTitle,
      artist: ingestArtist,
      durationMs: 185000,
      sourceType: 'android_local_file',
      engineVersion: 'mpe-android-v1',
      summary: {
        analysisId: 'mpe_dev_test_1',
        schemaVersion: 'tunemind.ttmr/v0.1',
        sourceScope: 'preview_clip',
        primaryBpm: 112,
        primaryBpmConfidence: 0.82,
        estimatedKey: 'A',
        estimatedScale: 'minor',
        keyConfidence: 0.78,
        vocalPresenceRatio: 0.68,
        percussiveEnergyRatio: 0.45,
        timbralBrightness: 0.52,
        dynamicRangeDb: 11.4,
        meanRmsDb: -14.2,
        spectralCentroidHzMean: 1650,
        sectionCount: 1,
        overallConfidence: 0.79
      }
    });
    expect(saved.cachedInMemory).toBe(true);

    const fetched = await SupabaseMpeRepository.fetchCachedSummariesByKeys([key]);
    expect(fetched.get(key)?.primaryBpm).toBe(112);

    const discovery = new SelfLearningDiscoveryEngine();
    const uid = `mpe-learn-${Date.now()}`;
    await discovery.recordFeedback({
      userId: uid,
      title: ingestTitle,
      artist: ingestArtist,
      genre: 'Afrobeats',
      outcome: 'COMPLETED',
      listenedMs: 170000,
      durationMs: 185000,
      volumeRatio: 0.75,
      timeSlot: 'Evening'
    });

    const insights = await discovery.getInsights(uid);
    expect(insights.summary.evaluatedOutcomes).toBeGreaterThanOrEqual(1);
    const drop = await discovery.generateDailyForYouDrop({
      userId: uid,
      dropDate: '2026-12-07@12PM',
      timeSlot: 'Evening',
      skipClaude: true,
      enableMpe: true,
      recentTracks: [{ title: ingestTitle, artist: ingestArtist, genre: 'Afrobeats', playCount: 2 }]
    });
    expect(drop.status).toBe('ok');
    expect(drop.mpeExperiment?.userMpeProfile?.meanBpm).toBe(112);
    expect(drop.mpeExperiment?.userMpeProfile?.preferredKeys).toContain('A minor');
  }, 45_000);
});
