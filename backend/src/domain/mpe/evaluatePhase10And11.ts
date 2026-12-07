/**
 * Phase 10 & Phase 11 Evaluation Script
 *
 * Phase 10: Measures Persistent Python Daemon cold startup vs warm track processing,
 *           peak memory usage, JSON size, binary sidecar size, and cache-hit speed.
 * Phase 11: Evaluates MPE domain similarities (rhythm, energy, vocals, melody/harmony, combined)
 *           across the 14 complete recordings and compares For You baseline vs MPE experimental ranking
 *           (isolated from production user data; does not fabricate preference outcomes).
 *
 * Run from backend/:
 *   npx ts-node src/domain/mpe/evaluatePhase10And11.ts
 */

import fs from 'fs';
import os from 'os';
import path from 'path';
import { execFile } from 'child_process';
import { promisify } from 'util';
import { extractPerceptionSummary, ForYouMpeBridge } from './ForYouMpeBridge';
import { buildNormalizedMatchKey } from '../identity/trackIdentity';
import { MpeAnalysisStore } from './MpeAnalysisStore';
import { MusicalPerceptionEngine } from './MusicalPerceptionEngine';
import type { TtmrDocument } from './ttmr';

const execFileAsync = promisify(execFile);

function cosine(a: number[], b: number[]): number {
  let dot = 0;
  let ma = 0;
  let mb = 0;
  for (let i = 0; i < a.length; i++) {
    dot += a[i] * b[i];
    ma += a[i] * a[i];
    mb += b[i] * b[i];
  }
  const d = Math.sqrt(ma) * Math.sqrt(mb);
  return d > 1e-8 ? Math.max(0, Math.min(1, dot / d)) : 0;
}

function rbfSim(a: number[], b: number[], scale = 1.0): number {
  let sq = 0;
  for (let i = 0; i < a.length; i++) {
    sq += (a[i] - b[i]) ** 2;
  }
  return Math.exp(-sq / (2 * scale * scale));
}

function rhythmVec(t: TtmrDocument): number[] {
  const r = t.globalFeatures.rhythm;
  const sync = Number((t.extensions as any)?.syncopationIndex ?? 0.5);
  return [(r.primaryBpm ?? 100) / 180, (r.meanOnsetRatePerSec ?? 2.5) / 6.0, r.rhythmicStability ?? 0.5, sync];
}

function energyVec(t: TtmrDocument): number[] {
  const e = t.globalFeatures.energy;
  return [((e.meanRmsDb ?? -18) + 40) / 40, (e.dynamicRangeDb ?? 15) / 35, Math.min(1, (e.crestFactor ?? 5) / 15)];
}

function vocalVec(t: TtmrDocument): number[] {
  const v = t.globalFeatures.vocals;
  return [v.vocalPresenceRatio ?? 0, (v.predominantVocalPitchHz ?? 180) / 400];
}

function melodyHarmonyVec(t: TtmrDocument): number[] {
  const m = t.globalFeatures.melody;
  const h = t.globalFeatures.harmony;
  return [
    (m.predominantPitchHz ?? 180) / 400,
    (m.pitchRangeSemitones ?? 12) / 36,
    h.estimatedScale === 'major' ? 1 : 0,
    Math.min(1, (h.harmonicChangeRatePerMin ?? 10) / 30)
  ];
}

async function main(): Promise<void> {
  const datasetPath = path.resolve(process.cwd(), 'data', 'mpe_eval_dataset', 'dataset_resolved.json');
  const v11EvalPath = path.resolve(process.cwd(), 'data', 'mpe_eval_reports', 'eval_v1_1.json');
  if (!fs.existsSync(datasetPath) || !fs.existsSync(v11EvalPath)) {
    throw new Error('Missing eval dataset or eval_v1_1.json; run run_dataset_eval.py --tag v1_1 first.');
  }

  const dataset = JSON.parse(fs.readFileSync(datasetPath, 'utf-8')) as Array<any>;
  const evalData = JSON.parse(fs.readFileSync(v11EvalPath, 'utf-8')) as { items: Array<any> };

  // ── PHASE 10: Persistent Daemon Benchmark (Cold vs Warm + Cache Hit + Memory) ──
  const tmpStore = fs.mkdtempSync(path.join(os.tmpdir(), 'tunemind-mpe-p10-'));
  const engine = new MusicalPerceptionEngine({ storeDir: path.join(tmpStore, 'store'), tempDir: path.join(tmpStore, 'tmp') });

  const benchTargets = dataset.slice(0, 3); // 3 full recordings (~2.5-4 min each)
  const timings: Array<any> = [];

  for (let i = 0; i < benchTargets.length; i++) {
    const it = benchTargets[i];
    const t0 = Date.now();
    const res = await engine.analyzeTrack({
      canonicalTrackKey: `${it.title.toLowerCase()}|${it.artist.toLowerCase()}`,
      trackId: `audius:${it.audiusId}`,
      title: it.title,
      artist: it.artist,
      localFilePath: it.localPath
    });
    const wallMs = Date.now() - t0;

    const tc0 = Date.now();
    const cached = await engine.analyzeTrack({
      canonicalTrackKey: `${it.title.toLowerCase()}|${it.artist.toLowerCase()}`,
      trackId: `audius:${it.audiusId}`,
      title: it.title,
      artist: it.artist,
      localFilePath: it.localPath
    });
    const cacheHitMs = Date.now() - tc0;

    timings.push({
      order: i + 1,
      mode: i === 0 ? 'cold_daemon_start_plus_track' : 'warm_persistent_daemon',
      id: it.id,
      durationMs: res.ttmr.recordingIdentity.durationMs,
      wallMs,
      workerProcessingMs: res.ttmr.processingDurationMs,
      ipcAndOverheadMs: Math.round((wallMs - (res.ttmr.processingDurationMs || 0)) * 100) / 100,
      cacheHitConfirmed: cached.cacheHit,
      cacheHitMs
    });
  }

  // Measure Python worker peak/current RSS memory while daemon is alive via PowerShell/WMI or python
  let daemonMemoryMb: number | null = null;
  try {
    const { stdout } = await execFileAsync('powershell', [
      '-NoProfile',
      '-Command',
      "(Get-Process python* -ErrorAction SilentlyContinue | Sort-Object WorkingSet64 -Descending | Select-Object -First 1).WorkingSet64"
    ]);
    const bytes = Number(stdout.trim());
    if (Number.isFinite(bytes) && bytes > 0) {
      daemonMemoryMb = Math.round((bytes / (1024 * 1024)) * 100) / 100;
    }
  } catch {
    // ignore
  }

  const storageMetrics = engine.getStorageMetrics();
  engine.shutdownWorker();

  // ── PHASE 11: MPE Domain Similarity & For You Baseline vs Experimental Evaluation ──
  const isoStoreDir = path.join(tmpStore, 'p11_store');
  const isoStore = new MpeAnalysisStore(isoStoreDir);
  const ttmrById = new Map<string, TtmrDocument>();

  for (const item of evalData.items) {
    const doc = JSON.parse(fs.readFileSync(item.ttmrPath, 'utf-8')) as TtmrDocument;
    doc.recordingIdentity.canonicalTrackKey = buildNormalizedMatchKey(item.title, item.artist);
    isoStore.saveTtmr(doc);
    ttmrById.set(item.id, doc);
  }

  const p11Engine = new MusicalPerceptionEngine({ storeDir: isoStoreDir });
  const bridge = new ForYouMpeBridge(p11Engine);

  // Test 3 diverse anchor listener profiles against the remaining tracks
  const scenarios = [
    { name: 'Solo_Piano_Listener', seedId: 'inst_piano_ambient' },
    { name: 'Female_Pop_Vocal_Listener', seedId: 'vocal_female_pop' },
    { name: 'Electronic_Beat_Listener', seedId: 'inst_electronic_100bpm' }
  ];

  const scenarioReports: Array<any> = [];
  for (const sc of scenarios) {
    const seedDoc = ttmrById.get(sc.seedId)!;
    const candidates = evalData.items
      .filter((x) => x.id !== sc.seedId)
      .map((x, idx) => ({
        trackId: ttmrById.get(x.id)?.recordingIdentity.trackId || `eval:${x.id}`,
        title: x.title,
        artist: x.artist,
        // Neutral uniform-ish baseline scores simulating equal bandit genre prior
        mlScore: Number((0.90 - idx * 0.005).toFixed(3))
      }));

    const res = bridge.evaluateCandidatesAndScheduleBackground({
      candidates,
      positiveHistoryTracks: [
        {
          trackId: seedDoc.recordingIdentity.trackId,
          title: seedDoc.recordingIdentity.title || '',
          artist: seedDoc.recordingIdentity.artist || ''
        }
      ],
      scheduleBackground: false,
      applyExperimentalRerank: false
    });

    // Compute per-domain similarities for every candidate vs seed
    const domainBreakdown = evalData.items
      .filter((x) => x.id !== sc.seedId)
      .map((x) => {
        const cDoc = ttmrById.get(x.id)!;
        const rSim = Number(rbfSim(rhythmVec(seedDoc), rhythmVec(cDoc), 0.35).toFixed(4));
        const eSim = Number(rbfSim(energyVec(seedDoc), energyVec(cDoc), 0.35).toFixed(4));
        const vSim = Number(rbfSim(vocalVec(seedDoc), vocalVec(cDoc), 0.35).toFixed(4));
        const mhSim = Number(rbfSim(melodyHarmonyVec(seedDoc), melodyHarmonyVec(cDoc), 0.40).toFixed(4));
        const combined = bridge.computeSimilarityToProfile(
          extractPerceptionSummary(cDoc),
          res.experiment.userMpeProfile!
        );
        return {
          id: x.id,
          category: x.category,
          rhythmSim: rSim,
          energySim: eSim,
          vocalSim: vSim,
          melodyHarmonySim: mhSim,
          combinedMpeSim: combined
        };
      })
      .sort((a, b) => (b.combinedMpeSim ?? 0) - (a.combinedMpeSim ?? 0));

    scenarioReports.push({
      scenario: sc.name,
      seedId: sc.seedId,
      baselinePreservedOrder: res.candidates.map((c) => c.title).slice(0, 5),
      userMpeProfile: res.experiment.userMpeProfile,
      top5ByCombinedMpeSimilarity: domainBreakdown.slice(0, 5),
      bottom3ByCombinedMpeSimilarity: domainBreakdown.slice(-3),
      rankDeltasSample: res.experiment.rankComparisons.slice(0, 6)
    });
  }

  const outReport = {
    generatedAt: new Date().toISOString(),
    phase10Performance: {
      nodeHeapUsedMb: Math.round((process.memoryUsage().heapUsed / (1024 * 1024)) * 100) / 100,
      pythonDaemonWorkingSetMb: daemonMemoryMb,
      timings,
      storageMetrics
    },
    phase11ForYouEvaluation: {
      note: 'Baseline ranking preserved by default. Real listener enjoyment cannot be inferred solely from musical similarity without ground-truth user feedback outcomes.',
      scenarios: scenarioReports
    }
  };

  const outPath = path.resolve(process.cwd(), 'data', 'mpe_eval_reports', 'eval_phase10_11.json');
  fs.writeFileSync(outPath, JSON.stringify(outReport, null, 2), 'utf-8');
  console.log('Saved Phase 10 & 11 report:', outPath);
  console.log(JSON.stringify(outReport, null, 2));

  try {
    fs.rmSync(tmpStore, { recursive: true, force: true });
  } catch {
    // ignore
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
