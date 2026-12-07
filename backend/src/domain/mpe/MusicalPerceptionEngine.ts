import { ChildProcessWithoutNullStreams, spawn } from 'child_process';
import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import readline from 'readline';
import { buildNormalizedMatchKey } from '../identity/trackIdentity';
import { AudioAcquisitionRequest, AudioAcquisitionService } from './AudioAcquisitionService';
import { MpeAnalysisStore, MpeStorageMetrics } from './MpeAnalysisStore';
import { SupabaseMpeRepository } from './SupabaseMpeRepository';
import { TTMR_CONTRACT_VERSION, TtmrDocument, TtmrSourceScope, TtmrSourceType, validateTtmrDocument } from './ttmr';

export const MPE_CURRENT_ENGINE_VERSION = 'mpe-v1.1.0';

export interface MpeAnalyzeTrackInput {
  canonicalTrackKey?: string;
  trackId: string;
  spotifyUri?: string | null;
  title?: string | null;
  artist?: string | null;
  localFilePath?: string | null;
  audiusStreamUrl?: string | null;
  previewUrl?: string | null;
  authorizedUrl?: string | null;
  osCaptureBufferPath?: string | null;
  authorizationBasis?: string;
  forceReanalyze?: boolean;
}

export interface MpeAnalysisOutcome {
  ttmr: TtmrDocument;
  cacheHit: boolean;
  validationErrors: string[];
}

function resolveWorkerRoot(): string {
  const candidates = [
    path.resolve(process.cwd(), 'mpe_worker'),
    path.resolve(process.cwd(), 'backend', 'mpe_worker'),
    path.resolve(__dirname, '..', '..', '..', 'mpe_worker')
  ];
  for (const c of candidates) {
    if (fs.existsSync(path.join(c, 'mpe', 'pipeline.py'))) {
      return c;
    }
  }
  return candidates[0];
}

function resolvePythonExecutable(workerRoot: string): string {
  const custom = (process.env.MPE_PYTHON_PATH || '').trim();
  if (custom && fs.existsSync(custom)) return custom;

  const winVenv = path.join(workerRoot, '.venv', 'Scripts', 'python.exe');
  if (fs.existsSync(winVenv)) return winVenv;

  const unixVenv = path.join(workerRoot, '.venv', 'bin', 'python');
  if (fs.existsSync(unixVenv)) return unixVenv;

  return process.platform === 'win32' ? 'python3.12' : 'python3';
}

interface PendingDaemonJob {
  resolve: (ttmr: TtmrDocument) => void;
  reject: (err: Error) => void;
  timer: NodeJS.Timeout;
}

/**
 * Persistent Python worker client communicating via newline-delimited JSON over stdin/stdout.
 * Eliminates ~6s cold import/JIT overhead across repeated analyses while keeping a single
 * bounded CPU worker process (realistic for limited-RAM CPU hosts).
 */
class PersistentMpeDaemon {
  private proc: ChildProcessWithoutNullStreams | null = null;
  private readyPromise: Promise<void> | null = null;
  private pending = new Map<string, PendingDaemonJob>();
  private queue: Promise<void> = Promise.resolve();

  constructor(private readonly pythonExe: string, private readonly workerRoot: string) {}

  private ensureStarted(): Promise<void> {
    if (this.proc && !this.proc.killed && this.readyPromise) {
      return this.readyPromise;
    }

    this.readyPromise = new Promise<void>((resolve, reject) => {
      const child = spawn(this.pythonExe, ['-u', '-m', 'mpe.daemon'], {
        cwd: this.workerRoot,
        stdio: ['pipe', 'pipe', 'pipe']
      });
      child.unref();
      this.proc = child;

      let settled = false;
      const startTimer = setTimeout(() => {
        if (!settled) {
          settled = true;
          this.killProc();
          reject(new Error('MPE persistent worker startup timed out'));
        }
      }, 45_000);
      startTimer.unref();

      const rl = readline.createInterface({ input: child.stdout });
      rl.on('line', (line) => {
        const trimmed = line.trim();
        if (!trimmed) return;
        try {
          const msg = JSON.parse(trimmed);
          if (msg.ready && !settled) {
            settled = true;
            clearTimeout(startTimer);
            resolve();
            return;
          }
          if (msg.id && this.pending.has(msg.id)) {
            const job = this.pending.get(msg.id)!;
            this.pending.delete(msg.id);
            clearTimeout(job.timer);
            if (msg.ok && msg.ttmr) {
              job.resolve(msg.ttmr as TtmrDocument);
            } else {
              job.reject(new Error(msg.error || 'MPE daemon worker returned error'));
            }
          }
        } catch {
          // ignore non-JSON stdout lines
        }
      });

      child.on('exit', (code) => {
        if (!settled) {
          settled = true;
          clearTimeout(startTimer);
          reject(new Error(`MPE daemon exited prematurely with code ${code}`));
        }
        for (const [id, job] of this.pending.entries()) {
          clearTimeout(job.timer);
          job.reject(new Error(`MPE daemon exited (code ${code}) during job ${id}`));
        }
        this.pending.clear();
        this.proc = null;
        this.readyPromise = null;
      });

      child.on('error', (err) => {
        if (!settled) {
          settled = true;
          clearTimeout(startTimer);
          reject(err);
        }
      });
    });

    return this.readyPromise;
  }

  public analyze(payload: Record<string, unknown>, timeoutMs = 120_000): Promise<TtmrDocument> {
    const run = async (): Promise<TtmrDocument> => {
      await this.ensureStarted();
      if (!this.proc || this.proc.killed) {
        throw new Error('MPE daemon process unavailable');
      }
      const reqId = crypto.randomUUID();
      return new Promise<TtmrDocument>((resolve, reject) => {
        const timer = setTimeout(() => {
          this.pending.delete(reqId);
          this.killProc();
          reject(new Error(`MPE daemon analysis timed out after ${timeoutMs}ms`));
        }, timeoutMs);
        timer.unref();

        this.pending.set(reqId, { resolve, reject, timer });
        this.proc!.stdin.write(JSON.stringify({ id: reqId, ...payload }) + '\n');
      });
    };

    const next = this.queue.then(run, run);
    this.queue = next.then(
      () => undefined,
      () => undefined
    );
    return next;
  }

  public killProc(): void {
    if (this.proc && !this.proc.killed) {
      try {
        this.proc.stdin.write(JSON.stringify({ id: 'shutdown', cmd: 'shutdown' }) + '\n');
      } catch {
        // ignore
      }
      try {
        this.proc.kill();
      } catch {
        // ignore
      }
    }
    this.proc = null;
    this.readyPromise = null;
  }
}

/**
 * Musical Perception Engine (MPE v0.1 / v1.1.0) Coordinator.
 */
export class MusicalPerceptionEngine {
  private static sharedInstance: MusicalPerceptionEngine | null = null;

  private readonly store: MpeAnalysisStore;
  private readonly acquisition: AudioAcquisitionService;
  private readonly workerRoot: string;
  private readonly pythonExe: string;
  private readonly daemon: PersistentMpeDaemon;
  private readonly inFlight = new Map<string, Promise<MpeAnalysisOutcome>>();
  private readonly backgroundQueue: MpeAnalyzeTrackInput[] = [];
  private isProcessingQueue = false;

  constructor(options?: { storeDir?: string; tempDir?: string; workerRoot?: string; pythonExe?: string }) {
    this.store = new MpeAnalysisStore(options?.storeDir);
    this.acquisition = new AudioAcquisitionService(options?.tempDir);
    this.workerRoot = options?.workerRoot || resolveWorkerRoot();
    this.pythonExe = options?.pythonExe || resolvePythonExecutable(this.workerRoot);
    this.daemon = new PersistentMpeDaemon(this.pythonExe, this.workerRoot);
  }

  public static getInstance(): MusicalPerceptionEngine {
    if (!this.sharedInstance) {
      this.sharedInstance = new MusicalPerceptionEngine();
    }
    return this.sharedInstance;
  }

  public shutdownWorker(): void {
    this.daemon.killProc();
  }

  public hasLocalPythonWorker(): boolean {
    if (process.env.MPE_ENABLE_LOCAL_WORKER === 'false') return false;
    if (process.env.MPE_ENABLE_LOCAL_WORKER === 'true') return true;
    return (
      fs.existsSync(this.pythonExe) &&
      fs.existsSync(path.join(this.workerRoot, 'mpe', 'daemon.py'))
    );
  }

  public static resolveCanonicalKey(input: {
    canonicalTrackKey?: string;
    trackId: string;
    title?: string | null;
    artist?: string | null;
  }): string {
    if (input.canonicalTrackKey && input.canonicalTrackKey.trim()) {
      return input.canonicalTrackKey.trim().toLowerCase();
    }
    const mk = buildNormalizedMatchKey(input.title, input.artist);
    if (mk && mk !== '|') return mk;
    return input.trackId.trim().toLowerCase();
  }

  public getCachedRepresentation(input: {
    canonicalTrackKey?: string;
    trackId: string;
    title?: string | null;
    artist?: string | null;
  }): TtmrDocument | null {
    const key = MusicalPerceptionEngine.resolveCanonicalKey(input);
    const doc = this.store.getLatestByTrackKey(key);
    if (!doc) return null;
    if (doc.analysisStatus.state === 'complete' || doc.analysisStatus.state === 'partial') {
      return doc;
    }
    return null;
  }

  public getLatestRecordIncludingUnavailable(canonicalTrackKey: string): TtmrDocument | null {
    return this.store.getLatestByTrackKey(canonicalTrackKey.trim().toLowerCase());
  }

  public getAllRevisions(canonicalTrackKey: string): TtmrDocument[] {
    return this.store.getAllRevisions(canonicalTrackKey.trim().toLowerCase());
  }

  public readDenseStream(doc: TtmrDocument, streamName: string): Float32Array | null {
    return this.store.readDenseStream(doc, streamName);
  }

  public getStorageMetrics(): MpeStorageMetrics {
    return this.store.getStorageMetrics();
  }

  public async analyzeTrack(input: MpeAnalyzeTrackInput): Promise<MpeAnalysisOutcome> {
    const canonicalKey = MusicalPerceptionEngine.resolveCanonicalKey(input);

    if (!input.forceReanalyze) {
      const existing = this.store.getLatestByTrackKey(canonicalKey);
      if (
        existing &&
        existing.extractorVersions.engineVersion === MPE_CURRENT_ENGINE_VERSION &&
        (existing.analysisStatus.state === 'complete' || existing.analysisStatus.state === 'partial')
      ) {
        return { ttmr: existing, cacheHit: true, validationErrors: [] };
      }
    }

    const active = this.inFlight.get(canonicalKey);
    if (active && !input.forceReanalyze) {
      return active;
    }

    const promise = this.runAnalysisPipeline(canonicalKey, input).finally(() => {
      this.inFlight.delete(canonicalKey);
    });
    this.inFlight.set(canonicalKey, promise);
    return promise;
  }

  public scheduleBackgroundAnalysis(inputs: MpeAnalyzeTrackInput[], maxQueue = 12, priority = 5): number {
    const queueBatch: MpeAnalyzeTrackInput[] = [];
    for (const item of inputs.slice(0, maxQueue)) {
      const key = MusicalPerceptionEngine.resolveCanonicalKey(item);
      if (this.getCachedRepresentation(item) || this.inFlight.has(key)) continue;
      if (!item.localFilePath && !item.audiusStreamUrl && !item.previewUrl && !item.authorizedUrl) continue;
      queueBatch.push(item);
    }

    if (queueBatch.length === 0) return 0;

    // Always persist authorized remote stream/preview items into Supabase queue so an external
    // Python worker can analyze tracks asynchronously when Render Free cannot host librosa.
    const remoteItems = queueBatch
      .filter((item) => Boolean(item.previewUrl || item.audiusStreamUrl))
      .map((item) => ({
        canonicalTrackKey: MusicalPerceptionEngine.resolveCanonicalKey(item),
        trackId: item.trackId,
        spotifyUri: item.spotifyUri || null,
        title: item.title || '',
        artist: item.artist || '',
        previewUrl: item.previewUrl || null,
        audiusStreamUrl: item.audiusStreamUrl || null,
        priority
      }))
      .filter((x) => Boolean(x.title && x.artist));

    if (remoteItems.length > 0) {
      void SupabaseMpeRepository.enqueueTracksForAnalysis(remoteItems);
    }

    let enqueuedLocal = 0;
    if (this.hasLocalPythonWorker()) {
      for (const item of queueBatch) {
        const key = MusicalPerceptionEngine.resolveCanonicalKey(item);
        if (this.backgroundQueue.some((q) => MusicalPerceptionEngine.resolveCanonicalKey(q) === key)) continue;
        this.backgroundQueue.push(item);
        enqueuedLocal += 1;
      }
      if (enqueuedLocal > 0 && !this.isProcessingQueue) {
        void this.drainBackgroundQueue();
      }
    }

    return Math.max(enqueuedLocal, remoteItems.length);
  }

  private async drainBackgroundQueue(): Promise<void> {
    if (this.isProcessingQueue) return;
    this.isProcessingQueue = true;
    try {
      while (this.backgroundQueue.length > 0) {
        const next = this.backgroundQueue.shift();
        if (!next) continue;
        await this.analyzeTrack(next).catch(() => {});
      }
    } finally {
      this.isProcessingQueue = false;
    }
  }

  private async runAnalysisPipeline(canonicalKey: string, input: MpeAnalyzeTrackInput): Promise<MpeAnalysisOutcome> {
    const acqReq: AudioAcquisitionRequest = {
      canonicalTrackKey: canonicalKey,
      trackId: input.trackId,
      title: input.title,
      artist: input.artist,
      localFilePath: input.localFilePath,
      audiusStreamUrl: input.audiusStreamUrl,
      previewUrl: input.previewUrl,
      authorizedUrl: input.authorizedUrl,
      osCaptureBufferPath: input.osCaptureBufferPath,
      authorizationBasis: input.authorizationBasis
    };

    const acquired = await this.acquisition.acquire(acqReq);
    const { nextRevision, supersedesAnalysisId } = this.store.getNextRevisionInfo(canonicalKey);

    if (!acquired.authorized) {
      const unavailableDoc = this.buildFailureOrUnavailableTtmr({
        canonicalTrackKey: canonicalKey,
        input,
        state: 'audio_unavailable',
        reason: acquired.reason,
        sourceType: acquired.sourceTypeAttempted || 'authorized_url',
        sourceScope: 'preview_clip',
        sourceLabel: 'unavailable',
        authorized: false,
        revision: nextRevision,
        supersedesAnalysisId
      });
      const saved = this.store.saveTtmr(unavailableDoc);
      return { ttmr: unavailableDoc, cacheHit: false, validationErrors: saved.errors };
    }

    try {
      if (!input.forceReanalyze) {
        const existingByTrack = this.store.getLatestByTrackKey(canonicalKey);
        if (
          existingByTrack &&
          existingByTrack.recordingIdentity.fingerprintSha256 === acquired.sha256 &&
          existingByTrack.extractorVersions.engineVersion === MPE_CURRENT_ENGINE_VERSION &&
          (existingByTrack.analysisStatus.state === 'complete' || existingByTrack.analysisStatus.state === 'partial')
        ) {
          return { ttmr: existingByTrack, cacheHit: true, validationErrors: [] };
        }
      }

      const sidecars = this.store.getSidecarTargetPaths(canonicalKey, nextRevision);
      const parsed = await this.daemon.analyze({
        input: acquired.localPath,
        trackKey: canonicalKey,
        trackId: input.trackId,
        spotifyUri: input.spotifyUri || null,
        title: input.title || null,
        artist: input.artist || null,
        sourceType: acquired.sourceType,
        sourceScope: acquired.sourceScope,
        sourceLabel: acquired.sourceLabel,
        sourceUrl: acquired.sourceUrl || null,
        authorizationBasis: acquired.authorizationBasis,
        denseOut: sidecars.denseSidecarPath,
        embeddingOut: sidecars.embeddingSidecarPath,
        revision: nextRevision,
        supersedes: supersedesAnalysisId
      });

      if (!input.forceReanalyze && parsed.recordingIdentity.pcmFingerprintSha256) {
        const dup = this.store.getByPcmFingerprint(parsed.recordingIdentity.pcmFingerprintSha256);
        if (
          dup &&
          dup.recordingIdentity.canonicalTrackKey === canonicalKey &&
          dup.extractorVersions.engineVersion === MPE_CURRENT_ENGINE_VERSION &&
          (dup.analysisStatus.state === 'complete' || dup.analysisStatus.state === 'partial')
        ) {
          return { ttmr: dup, cacheHit: true, validationErrors: [] };
        }
      }

      const validation = validateTtmrDocument(parsed);
      if (!validation.valid) {
        const failedDoc = this.buildFailureOrUnavailableTtmr({
          canonicalTrackKey: canonicalKey,
          input,
          state: 'failed',
          reason: `TTMR validation failed: ${validation.errors.join('; ')}`,
          sourceType: acquired.sourceType,
          sourceScope: acquired.sourceScope,
          sourceLabel: acquired.sourceLabel,
          authorized: true,
          revision: nextRevision,
          supersedesAnalysisId
        });
        this.store.saveTtmr(failedDoc);
        return { ttmr: failedDoc, cacheHit: false, validationErrors: validation.errors };
      }

      const saved = this.store.saveTtmr(parsed);
      if (saved.stored) {
        void SupabaseMpeRepository.upsertTrackRepresentation(parsed);
      }
      return { ttmr: parsed, cacheHit: false, validationErrors: saved.errors };
    } catch (err: any) {
      const failedDoc = this.buildFailureOrUnavailableTtmr({
        canonicalTrackKey: canonicalKey,
        input,
        state: 'failed',
        reason: `MPE worker execution failed: ${err?.message || String(err)}`,
        sourceType: acquired.sourceType,
        sourceScope: acquired.sourceScope,
        sourceLabel: acquired.sourceLabel,
        authorized: true,
        revision: nextRevision,
        supersedesAnalysisId
      });
      const saved = this.store.saveTtmr(failedDoc);
      return { ttmr: failedDoc, cacheHit: false, validationErrors: saved.errors };
    } finally {
      acquired.cleanup();
    }
  }

  private buildFailureOrUnavailableTtmr(params: {
    canonicalTrackKey: string;
    input: MpeAnalyzeTrackInput;
    state: 'failed' | 'audio_unavailable';
    reason: string;
    sourceType: TtmrSourceType;
    sourceScope: TtmrSourceScope;
    sourceLabel: string;
    authorized: boolean;
    revision: number;
    supersedesAnalysisId: string | null;
  }): TtmrDocument {
    return {
      schemaVersion: TTMR_CONTRACT_VERSION,
      analysisId: `ttmr_${crypto.randomUUID().replace(/-/g, '').slice(0, 16)}`,
      revision: params.revision,
      supersedesAnalysisId: params.supersedesAnalysisId,
      createdAtIso: new Date().toISOString(),
      processingDurationMs: null,
      recordingIdentity: {
        canonicalTrackKey: params.canonicalTrackKey,
        trackId: params.input.trackId,
        spotifyUri: params.input.spotifyUri || null,
        title: params.input.title || null,
        artist: params.input.artist || null,
        fingerprintSha256: null,
        pcmFingerprintSha256: null,
        durationMs: null,
        analyzedDurationMs: null
      },
      provenance: {
        sourceType: params.sourceType,
        sourceScope: params.sourceScope,
        sourceLabel: params.sourceLabel,
        sourceUrlHash: null,
        authorized: params.authorized,
        authorizationBasis: params.input.authorizationBasis || 'Unavailable or restricted source',
        acquiredAtIso: new Date().toISOString(),
        audioRetainedPermanently: false
      },
      audioFormat: {
        analysisSampleRateHz: null,
        originalSampleRateHz: null,
        analysisChannels: null,
        originalChannels: null,
        codec: null,
        byteSize: null
      },
      analysisStatus: {
        state: params.state,
        failureReason: params.reason,
        warnings: [params.reason]
      },
      extractorVersions: {
        engineVersion: MPE_CURRENT_ENGINE_VERSION,
        modules: {}
      },
      quality: {
        overallConfidence: null,
        clippingRatio: null,
        silenceRatio: null,
        estimatedSnrDb: null,
        domainConfidences: {}
      },
      globalFeatures: {
        rhythm: {
          primaryBpm: null,
          primaryBpmConfidence: null,
          tempoHypotheses: [],
          meanOnsetRatePerSec: null,
          rhythmicStability: null,
          beatCount: null
        },
        vocals: {
          vocalPresenceRatio: null,
          predominantVocalPitchHz: null,
          vocalPitchRangeSemitones: null,
          deliveryVariance: null,
          singerIdentitySupported: false
        },
        melody: {
          predominantPitchHz: null,
          pitchRangeSemitones: null,
          contourDirectionBias: null,
          voicedPitchRatio: null
        },
        harmony: {
          estimatedKey: null,
          estimatedScale: null,
          keyConfidence: null,
          harmonicChangeRatePerMin: null
        },
        instrumentation: {
          harmonicEnergyRatio: null,
          percussiveEnergyRatio: null,
          familyProbabilities: {},
          timbralBrightness: null
        },
        energy: {
          meanRmsDb: null,
          peakDb: null,
          dynamicRangeDb: null,
          crestFactor: null,
          energyVariance: null
        },
        acoustics: {
          spectralCentroidHzMean: null,
          spectralRolloffHzMean: null,
          spectralFluxMean: null,
          spectralFlatnessMean: null,
          mfccMean: null,
          frequencyBandDistribution: null
        }
      },
      temporalMeasurements: {
        frameHopMs: null,
        windowMs: null,
        frames: [],
        denseStreams: {
          binarySidecarPath: null,
          binaryByteSize: null,
          streams: []
        }
      },
      musicalEvents: {
        beatsMs: [],
        onsetsMs: [],
        vocalSegments: [],
        chordChanges: [],
        energyTransitions: [],
        rhythmicChanges: []
      },
      structuralSections: [],
      learnedEmbeddings: {
        status: 'deferred_not_provisioned',
        modelId: 'm-a-p/MERT-v1-95M',
        modelVersion: null,
        dimensions: null,
        segmentHopMs: null,
        binarySidecarPath: null,
        binaryByteSize: null,
        notes: 'Skipped because audio analysis did not run.'
      }
    };
  }
}
