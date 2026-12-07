import fs from 'fs';
import os from 'os';
import path from 'path';
import { ForYouMpeBridge } from './ForYouMpeBridge';
import { MpeAnalysisStore } from './MpeAnalysisStore';
import { MusicalPerceptionEngine } from './MusicalPerceptionEngine';
import { validateTtmrDocument } from './ttmr';
import { SelfLearningDiscoveryEngine } from '../recommendation/SelfLearningDiscoveryEngine';

function writePcm16MonoWav(filePath: string, samples: Float32Array, sampleRate = 22050): void {
  const numSamples = samples.length;
  const dataBytes = numSamples * 2;
  const buf = Buffer.alloc(44 + dataBytes);
  buf.write('RIFF', 0);
  buf.writeUInt32LE(36 + dataBytes, 4);
  buf.write('WAVE', 8);
  buf.write('fmt ', 12);
  buf.writeUInt32LE(16, 16); // PCM
  buf.writeUInt16LE(1, 20);  // linear PCM
  buf.writeUInt16LE(1, 22);  // mono
  buf.writeUInt32LE(sampleRate, 24);
  buf.writeUInt32LE(sampleRate * 2, 28);
  buf.writeUInt16LE(2, 32);
  buf.writeUInt16LE(16, 34);
  buf.write('data', 36);
  buf.writeUInt32LE(dataBytes, 40);

  for (let i = 0; i < numSamples; i++) {
    const clamped = Math.max(-1, Math.min(1, samples[i]));
    buf.writeInt16LE(Math.round(clamped * 32767), 44 + i * 2);
  }
  fs.writeFileSync(filePath, buf);
}

/**
 * Generates a 12-second ground-truth annotated musical signal:
 * - Tempo: exact 120.0 BPM (beat every 0.500s)
 * - 0.0s .. 4.0s: C major triad (261.63, 329.63, 392.00 Hz)
 * - 4.0s .. 8.0s: G major triad (392.00, 493.88, 587.33 Hz) + vocal-band melodic lead (440 Hz -> 523.25 Hz)
 * - 8.0s .. 12.0s: +9 dB energy jump (climax section) with C major triad + denser percussive clicks (8th notes)
 */
function buildGroundTruthMusicSignal(sampleRate = 22050): Float32Array {
  const durationSec = 12;
  const n = durationSec * sampleRate;
  const out = new Float32Array(n);

  for (let i = 0; i < n; i++) {
    const t = i / sampleRate;
    const isGSection = t >= 4.0 && t < 8.0;
    const isClimax = t >= 8.0;

    const amp = isClimax ? 0.55 : 0.18;
    const freqs = isGSection ? [196.0, 246.94, 293.66] : [261.63, 329.63, 392.0];
    let val = 0;
    for (const f of freqs) {
      val += Math.sin(2 * Math.PI * f * t) * 0.25;
    }

    // Vocal-register melodic sine phrase from 2.0s to 7.5s
    if (t >= 2.0 && t <= 7.5) {
      const leadFreq = t < 5.0 ? 440.0 : 523.25;
      val += Math.sin(2 * Math.PI * leadFreq * t) * 0.28;
    }

    // Crisp percussive beat impulses at 120 BPM (every 0.500s), plus 8th-note offbeats after 8.0s
    const beatPhase = t % 0.5;
    const eighthPhase = t % 0.25;
    let click = 0;
    if (beatPhase < 0.025) {
      const env = Math.exp(-beatPhase * 180);
      click += Math.sin(2 * Math.PI * 110 * beatPhase) * env * 0.8;
    }
    if (isClimax && eighthPhase < 0.02 && beatPhase >= 0.05) {
      const env = Math.exp(-eighthPhase * 220);
      click += ((i % 7) - 3) * 0.06 * env;
    }

    out[i] = Math.max(-0.95, Math.min(0.95, val * amp + click * (isClimax ? 0.9 : 0.5)));
  }

  return out;
}

/**
 * Generates a slow calm ambient instrumental signal (75 BPM gentle pulse, low centroid, minimal percussive transients).
 */
function buildCalmInstrumentalSignal(sampleRate = 22050): Float32Array {
  const durationSec = 10;
  const n = durationSec * sampleRate;
  const out = new Float32Array(n);
  for (let i = 0; i < n; i++) {
    const t = i / sampleRate;
    const pad =
      Math.sin(2 * Math.PI * 146.83 * t) * 0.30 +
      Math.sin(2 * Math.PI * 220.0 * t) * 0.22 +
      Math.sin(2 * Math.PI * 293.66 * t) * 0.14;
    const pulsePhase = t % 0.8; // 75 BPM gentle swell
    const swell = 0.7 + 0.3 * Math.sin(2 * Math.PI * (pulsePhase / 0.8));
    out[i] = pad * 0.45 * swell;
  }
  return out;
}

/**
 * Generates a fast, bright percussive groove (150 BPM = 0.4s beat, high spectral centroid).
 */
function buildFastPercussiveSignal(sampleRate = 22050): Float32Array {
  const durationSec = 10;
  const n = durationSec * sampleRate;
  const out = new Float32Array(n);
  for (let i = 0; i < n; i++) {
    const t = i / sampleRate;
    const beatPhase = t % 0.4; // 150 BPM
    let sig = 0;
    if (beatPhase < 0.03) {
      const env = Math.exp(-beatPhase * 150);
      sig += Math.sin(2 * Math.PI * 1800 * beatPhase) * env * 0.7;
      sig += Math.sin(2 * Math.PI * 90 * beatPhase) * env * 0.6;
    }
    sig += Math.sin(2 * Math.PI * 880 * t) * 0.08;
    out[i] = Math.max(-0.95, Math.min(0.95, sig));
  }
  return out;
}

describe('MPE v1 (Musical Perception Engine) + TTMR v0.1', () => {
  const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'tunemind-mpe-jest-'));
  const storeDir = path.join(tmpRoot, 'store');
  const tempDir = path.join(tmpRoot, 'scratch');
  const audioDir = path.join(tmpRoot, 'audio');
  fs.mkdirSync(audioDir, { recursive: true });

  const gtWav = path.join(audioDir, 'ground_truth_120bpm.wav');
  const calmWav = path.join(audioDir, 'calm_instrumental.wav');
  const fastWav = path.join(audioDir, 'fast_percussive.wav');
  const silentWav = path.join(audioDir, 'silent_short.wav');

  beforeAll(() => {
    writePcm16MonoWav(gtWav, buildGroundTruthMusicSignal());
    writePcm16MonoWav(calmWav, buildCalmInstrumentalSignal());
    writePcm16MonoWav(fastWav, buildFastPercussiveSignal());
    writePcm16MonoWav(silentWav, new Float32Array(22050)); // 1.0s digital silence
  });

  afterAll(() => {
    try {
      fs.rmSync(tmpRoot, { recursive: true, force: true });
    } catch {
      // ignore
    }
  });

  it('extracts valid time-aligned TTMR v0.1 matching ground-truth tempo, energy jump, and binary sidecars', async () => {
    const engine = new MusicalPerceptionEngine({ storeDir, tempDir });
    const outcome = await engine.analyzeTrack({
      canonicalTrackKey: 'ground truth 120bpm|tunemind synth',
      trackId: 'test:gt_120',
      title: 'Ground Truth 120BPM',
      artist: 'TuneMind Synth',
      localFilePath: gtWav,
      authorizationBasis: 'Synthetic ground-truth signal generated in test'
    });

    expect(outcome.cacheHit).toBe(false);
    expect(outcome.validationErrors).toEqual([]);
    const ttmr = outcome.ttmr;
    expect(validateTtmrDocument(ttmr).valid).toBe(true);
    expect(ttmr.schemaVersion).toBe('tunemind.ttmr/v0.1');
    expect(ttmr.analysisStatus.state).toBe('complete');
    expect(ttmr.provenance.audioRetainedPermanently).toBe(false);
    expect(ttmr.globalFeatures.vocals.singerIdentitySupported).toBe(false);
    expect(ttmr.learnedEmbeddings.status).toBe('deferred_not_provisioned');

    // Ground truth duration = 12,000 ms
    expect(ttmr.recordingIdentity.durationMs).toBeGreaterThanOrEqual(11950);
    expect(ttmr.recordingIdentity.durationMs).toBeLessThanOrEqual(12050);

    // Ground truth tempo = 120 BPM (allow octave-equivalent 60/120/240 within +/-5%)
    const bpm = ttmr.globalFeatures.rhythm.primaryBpm!;
    expect(bpm).not.toBeNull();
    const bpmCandidates = [bpm, ...ttmr.globalFeatures.rhythm.tempoHypotheses.map((h) => h.bpm)];
    expect(bpmCandidates.some((b) => Math.abs(b - 120) <= 6)).toBe(true);

    // Timestamps strictly aligned within [0, durationMs]
    const frames = ttmr.temporalMeasurements.frames;
    expect(frames.length).toBeGreaterThanOrEqual(20);
    expect(frames[0].timeMs).toBe(0);
    expect(frames[frames.length - 1].endTimeMs).toBe(ttmr.recordingIdentity.durationMs);

    // Ground truth energy increase around t = 8000ms (+/- 1500ms)
    const energyIncreases = ttmr.musicalEvents.energyTransitions.filter((e) => e.direction === 'increase');
    expect(energyIncreases.some((e) => Math.abs(e.timeMs - 8000) <= 1500)).toBe(true);

    // Compact float32 binary sidecar readable and non-empty
    expect(ttmr.temporalMeasurements.denseStreams.binaryByteSize).toBeGreaterThan(0);
    const mfccArr = engine.readDenseStream(ttmr, 'mfcc_13xT');
    expect(mfccArr).not.toBeNull();
    expect(mfccArr!.length).toBeGreaterThan(13 * 100);
    engine.shutdownWorker();
  }, 45_000);

  it('caches representations by identity/fingerprint and appends non-overwriting revisions on forceReanalyze', async () => {
    const engine = new MusicalPerceptionEngine({ storeDir, tempDir });

    const cachedHit = await engine.analyzeTrack({
      canonicalTrackKey: 'ground truth 120bpm|tunemind synth',
      trackId: 'test:gt_120',
      title: 'Ground Truth 120BPM',
      artist: 'TuneMind Synth',
      localFilePath: gtWav
    });
    expect(cachedHit.cacheHit).toBe(true);
    expect(cachedHit.ttmr.revision).toBe(1);

    const rev2 = await engine.analyzeTrack({
      canonicalTrackKey: 'ground truth 120bpm|tunemind synth',
      trackId: 'test:gt_120',
      title: 'Ground Truth 120BPM',
      artist: 'TuneMind Synth',
      localFilePath: gtWav,
      forceReanalyze: true
    });
    expect(rev2.cacheHit).toBe(false);
    expect(rev2.ttmr.revision).toBe(2);
    expect(rev2.ttmr.supersedesAnalysisId).toBe(cachedHit.ttmr.analysisId);
    expect(rev2.ttmr.recordingIdentity.pcmFingerprintSha256).toBe(cachedHit.ttmr.recordingIdentity.pcmFingerprintSha256);
    expect(rev2.ttmr.globalFeatures.rhythm.primaryBpm).toBe(cachedHit.ttmr.globalFeatures.rhythm.primaryBpm);

    const history = engine.getAllRevisions('ground truth 120bpm|tunemind synth');
    expect(history.length).toBe(2);
    expect(history[0].revision).toBe(1);
    expect(history[1].revision).toBe(2);
    engine.shutdownWorker();
  }, 45_000);

  it('handles missing/silent features using null (never 0) and records audio_unavailable when access is restricted', async () => {
    const engine = new MusicalPerceptionEngine({ storeDir, tempDir });

    const silentOutcome = await engine.analyzeTrack({
      canonicalTrackKey: 'silent track|none',
      trackId: 'test:silent',
      title: 'Silent Clip',
      artist: 'None',
      localFilePath: silentWav
    });
    expect(validateTtmrDocument(silentOutcome.ttmr).valid).toBe(true);
    expect(silentOutcome.ttmr.analysisStatus.state).toBe('partial');
    expect(silentOutcome.ttmr.globalFeatures.rhythm.primaryBpm).toBeNull();
    expect(silentOutcome.ttmr.globalFeatures.harmony.estimatedKey).toBeNull();

    const unavailOutcome = await engine.analyzeTrack({
      canonicalTrackKey: 'drm protected track|spotify only',
      trackId: 'spotify:track:4cOdK2wGLETKBW3PvgPWqT',
      title: 'Protected Track',
      artist: 'Streaming Artist'
    });
    expect(validateTtmrDocument(unavailOutcome.ttmr).valid).toBe(true);
    expect(unavailOutcome.ttmr.analysisStatus.state).toBe('audio_unavailable');
    expect(unavailOutcome.ttmr.globalFeatures.rhythm.primaryBpm).toBeNull();
    expect(unavailOutcome.ttmr.globalFeatures.energy.meanRmsDb).toBeNull();
    engine.shutdownWorker();
  }, 45_000);

  it('produces clearly distinguishable TTMR representations for calm vs fast percussive recordings', async () => {
    const engine = new MusicalPerceptionEngine({ storeDir, tempDir });

    const [calm, fast] = await Promise.all([
      engine.analyzeTrack({
        canonicalTrackKey: 'calm instrumental|mpe test',
        trackId: 'test:calm',
        title: 'Calm Instrumental',
        artist: 'MPE Test',
        localFilePath: calmWav
      }),
      engine.analyzeTrack({
        canonicalTrackKey: 'fast percussive|mpe test',
        trackId: 'test:fast',
        title: 'Fast Percussive',
        artist: 'MPE Test',
        localFilePath: fastWav
      })
    ]);

    expect(fast.ttmr.globalFeatures.instrumentation.percussiveEnergyRatio!).toBeGreaterThan(
      calm.ttmr.globalFeatures.instrumentation.percussiveEnergyRatio!
    );
    expect(fast.ttmr.globalFeatures.acoustics.spectralCentroidHzMean!).toBeGreaterThan(
      calm.ttmr.globalFeatures.acoustics.spectralCentroidHzMean!
    );
    expect(fast.ttmr.globalFeatures.rhythm.meanOnsetRatePerSec!).toBeGreaterThan(
      calm.ttmr.globalFeatures.rhythm.meanOnsetRatePerSec!
    );
    engine.shutdownWorker();
  }, 90_000);

  it('connects cached TTMR representations to For You recommendation scoring without breaking baseline', async () => {
    const engine = new MusicalPerceptionEngine({ storeDir, tempDir });
    await Promise.all([
      engine.analyzeTrack({
        canonicalTrackKey: 'ground truth 120bpm|tunemind synth',
        trackId: 'test:gt_120',
        title: 'Ground Truth 120BPM',
        artist: 'TuneMind Synth',
        localFilePath: gtWav
      }),
      engine.analyzeTrack({
        canonicalTrackKey: 'calm instrumental|mpe test',
        trackId: 'test:calm',
        title: 'Calm Instrumental',
        artist: 'MPE Test',
        localFilePath: calmWav
      }),
      engine.analyzeTrack({
        canonicalTrackKey: 'fast percussive|mpe test',
        trackId: 'test:fast',
        title: 'Fast Percussive',
        artist: 'MPE Test',
        localFilePath: fastWav
      })
    ]);
    const bridge = new ForYouMpeBridge(engine);

    const profile = bridge.buildUserPreferenceProfile([
      { trackId: 'test:gt_120', title: 'Ground Truth 120BPM', artist: 'TuneMind Synth' }
    ]);
    expect(profile).not.toBeNull();
    expect(profile!.sampleCount).toBe(1);
    expect(profile!.meanBpm).not.toBeNull();

    const evalRes = bridge.evaluateCandidatesAndScheduleBackground({
      candidates: [
        { trackId: 'test:fast', title: 'Fast Percussive', artist: 'MPE Test', mlScore: 0.86 },
        { trackId: 'test:calm', title: 'Calm Instrumental', artist: 'MPE Test', mlScore: 0.85 },
        { trackId: 'test:unknown', title: 'Unanalyzed Song', artist: 'Unknown', mlScore: 0.84 }
      ],
      positiveHistoryTracks: [
        { trackId: 'test:gt_120', title: 'Ground Truth 120BPM', artist: 'TuneMind Synth' }
      ],
      scheduleBackground: false,
      applyExperimentalRerank: false
    });

    // Baseline order preserved when applyExperimentalRerank = false
    expect(evalRes.candidates.map((c) => c.trackId)).toEqual(['test:fast', 'test:calm', 'test:unknown']);
    expect(evalRes.candidates[0].mpePerception).toBeDefined();
    expect(evalRes.candidates[2].mpePerception).toBeUndefined();
    expect(evalRes.experiment.candidatesWithTtmr).toBe(2);
    expect(evalRes.experiment.rankComparisons.length).toBe(3);

    // Ensure SelfLearningDiscoveryEngine produces valid mpeExperiment telemetry cleanly
    const discovery = new SelfLearningDiscoveryEngine();
    const drop = await discovery.generateDailyForYouDrop({
      userId: `mpe-integration-${Date.now()}`,
      dropDate: '2026-12-04@12PM',
      timezone: 'Africa/Nairobi',
      timeSlot: 'Evening',
      skipClaude: true,
      enableMpe: true,
      recentTracks: [{ title: 'Kese (Dance)', artist: 'Wizkid', genre: 'Afrobeats', playCount: 3 }]
    });
    expect(drop.status).toBe('ok');
    expect(drop.mpeExperiment).toBeDefined();
    expect(drop.mpeExperiment!.enabled).toBe(true);
    expect(drop.mpeExperiment!.engineVersion).toBe('mpe-v1.1.0');
    engine.shutdownWorker();
  }, 90_000);
});
