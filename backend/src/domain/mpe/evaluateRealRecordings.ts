/**
 * Standalone MPE v1 Real-Audio Evaluation Script
 *
 * Resolves 4 musically distinct recordings via TuneMind's authorized open-catalog endpoints
 * (Audius open catalog & iTunes public 30s previews), analyzes each via MPE v1, verifies
 * TTMR v0.1 contract validity, tests cache reuse, and prints real processing & storage metrics.
 *
 * Run from backend/:
 *   npx ts-node src/domain/mpe/evaluateRealRecordings.ts
 */

import fs from 'fs';
import os from 'os';
import path from 'path';
import { resolveUniversalTrackProfile } from '../../api/v1/musicProfiles';
import { buildNormalizedMatchKey } from '../identity/trackIdentity';
import { MusicalPerceptionEngine } from './MusicalPerceptionEngine';
import { validateTtmrDocument } from './ttmr';

interface EvalTarget {
  category: string;
  title: string;
  artist: string;
}

const EVAL_TARGETS: EvalTarget[] = [
  {
    category: '1. Simple Instrumental Recording',
    title: 'Nuvole Bianche',
    artist: 'Ludovico Einaudi'
  },
  {
    category: '2. Vocal Song',
    title: 'Hello',
    artist: 'Adele'
  },
  {
    category: '3. Noticeable Energy & Structure Shifts',
    title: 'Delilah (pull me out of this)',
    artist: 'Fred again..'
  },
  {
    category: '4. Complex Rhythm & Instrumentation',
    title: 'Black Classical Music',
    artist: 'Yussef Dayes'
  }
];

async function runEvaluation(): Promise<void> {
  const evalRoot = path.join(os.tmpdir(), `tunemind-mpe-real-eval-${Date.now()}`);
  const storeDir = path.join(evalRoot, 'store');
  const tempDir = path.join(evalRoot, 'scratch');
  const engine = new MusicalPerceptionEngine({ storeDir, tempDir });

  console.log('=== TuneMind MPE v1 Real-Recording Evaluation ===');
  console.log(`Store directory: ${storeDir}`);

  const results: any[] = [];

  for (const target of EVAL_TARGETS) {
    console.log(`\n--- ${target.category}: "${target.title}" by ${target.artist} ---`);
    const profile = await resolveUniversalTrackProfile(target.title, target.artist);
    if (!profile || (!profile.audiusStreamUrl && !profile.previewUrl)) {
      console.log('No authorized audio stream or preview resolved.');
      results.push({ target, error: 'no_authorized_audio' });
      continue;
    }

    const trackKey = buildNormalizedMatchKey(profile.cleanTitle, profile.cleanArtist);
    const t0 = Date.now();
    const outcome = await engine.analyzeTrack({
      canonicalTrackKey: trackKey,
      trackId: profile.trackId,
      spotifyUri: profile.spotifyUri,
      title: profile.cleanTitle,
      artist: profile.cleanArtist,
      audiusStreamUrl: profile.audiusStreamUrl,
      previewUrl: profile.previewUrl
    });
    const wallMs = Date.now() - t0;

    // Verify immediate cache hit on second call
    const cacheCheck = await engine.analyzeTrack({
      canonicalTrackKey: trackKey,
      trackId: profile.trackId,
      title: profile.cleanTitle,
      artist: profile.cleanArtist,
      audiusStreamUrl: profile.audiusStreamUrl,
      previewUrl: profile.previewUrl
    });

    const ttmr = outcome.ttmr;
    const valid = validateTtmrDocument(ttmr);

    console.log(`Authorized source: ${ttmr.provenance.sourceType} (${ttmr.provenance.sourceScope}) | codec=${ttmr.audioFormat.codec}`);
    console.log(`Duration: ${ttmr.recordingIdentity.durationMs} ms | Wall time: ${wallMs} ms | Worker time: ${ttmr.processingDurationMs} ms | CacheHit on 2nd run: ${cacheCheck.cacheHit}`);
    console.log(`Validation: valid=${valid.valid} | Status=${ttmr.analysisStatus.state} | OverallConf=${ttmr.quality.overallConfidence}`);
    console.log(`Global Rhythm: BPM=${ttmr.globalFeatures.rhythm.primaryBpm} (conf=${ttmr.globalFeatures.rhythm.primaryBpmConfidence}), beats=${ttmr.globalFeatures.rhythm.beatCount}, onsetRate=${ttmr.globalFeatures.rhythm.meanOnsetRatePerSec}/s`);
    console.log(`Global Harmony: Key=${ttmr.globalFeatures.harmony.estimatedKey} ${ttmr.globalFeatures.harmony.estimatedScale} (conf=${ttmr.globalFeatures.harmony.keyConfidence}), chordChanges=${ttmr.musicalEvents.chordChanges.length}`);
    console.log(`Global Vocals: presence=${ttmr.globalFeatures.vocals.vocalPresenceRatio}, pitchHz=${ttmr.globalFeatures.vocals.predominantVocalPitchHz}, segments=${ttmr.musicalEvents.vocalSegments.length}`);
    console.log(`Global Energy: meanRmsDb=${ttmr.globalFeatures.energy.meanRmsDb}, dynRangeDb=${ttmr.globalFeatures.energy.dynamicRangeDb}, energyTransitions=${ttmr.musicalEvents.energyTransitions.length}`);
    console.log(`Instrumentation: harmRatio=${ttmr.globalFeatures.instrumentation.harmonicEnergyRatio}, percRatio=${ttmr.globalFeatures.instrumentation.percussiveEnergyRatio}, brightness=${ttmr.globalFeatures.instrumentation.timbralBrightness}`);
    console.log(`Sections: ${ttmr.structuralSections.length} | Temporal frames: ${ttmr.temporalMeasurements.frames.length} | Dense binary bytes: ${ttmr.temporalMeasurements.denseStreams.binaryByteSize}`);

    results.push({
      category: target.category,
      resolvedSource: profile.source,
      wallDurationMs: wallMs,
      cacheHitOnRepeat: cacheCheck.cacheHit,
      validation: valid,
      ttmr
    });
  }

  const metrics = engine.getStorageMetrics();
  console.log('\n=== Storage Footprint ===');
  console.log(JSON.stringify(metrics, null, 2));

  const outPath = path.resolve(process.cwd(), 'data', 'mpe_real_eval_report.json');
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, JSON.stringify({ generatedAt: new Date().toISOString(), metrics, results }, null, 2), 'utf-8');
  console.log(`Saved full evaluation report to: ${outPath}`);
}

runEvaluation().catch((err) => {
  console.error('Evaluation failed:', err);
  process.exit(1);
});
