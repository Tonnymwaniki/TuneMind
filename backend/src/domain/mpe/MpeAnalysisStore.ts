import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import type { TtmrDocument } from './ttmr';
import { validateTtmrDocument } from './ttmr';

export interface MpeStorageMetrics {
  storeRoot: string;
  cachedRecordingsCount: number;
  totalRevisionsCount: number;
  ttmrJsonBytes: number;
  denseBinaryBytes: number;
  embeddingBinaryBytes: number;
  totalBytes: number;
}

interface RecordingIndexEntry {
  canonicalTrackKey: string;
  latestAnalysisId: string;
  latestRevision: number;
  pcmFingerprintSha256: string | null;
  engineVersion: string;
  state: string;
  revisions: Array<{
    analysisId: string;
    revision: number;
    createdAtIso: string;
    state: string;
    ttmrPath: string;
    denseSidecarPath: string | null;
    embeddingSidecarPath: string | null;
  }>;
}

/**
 * Versioned, non-overwriting storage for TTMR v0.1 documents and compact float32 dense sidecars.
 *
 * Separation invariant:
 * - Stores ONLY recording-intrinsic musical representations (shared across recordings).
 * - Never stores user IDs, listener history, or preference data.
 * - Never silently overwrites prior revisions; appends revisions under `revisions/`.
 */
export class MpeAnalysisStore {
  private readonly rootDir: string;
  private readonly indexPath: string;
  private index: Map<string, RecordingIndexEntry> = new Map();
  private fingerprintIndex: Map<string, string> = new Map(); // pcmFingerprintSha256 -> canonicalTrackKey

  constructor(rootDir?: string) {
    this.rootDir = path.resolve(rootDir || path.join(process.cwd(), 'data', 'mpe_store'));
    this.indexPath = path.join(this.rootDir, 'index.json');
    this.loadIndex();
  }

  private safeSlug(key: string): string {
    const hash = crypto.createHash('sha256').update(key).digest('hex').slice(0, 12);
    const cleaned = key.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 40);
    return `${cleaned || 'track'}_${hash}`;
  }

  private loadIndex(): void {
    try {
      if (!fs.existsSync(this.indexPath)) return;
      const raw = JSON.parse(fs.readFileSync(this.indexPath, 'utf-8'));
      if (raw && typeof raw === 'object' && Array.isArray(raw.entries)) {
        for (const entry of raw.entries as RecordingIndexEntry[]) {
          if (!entry?.canonicalTrackKey) continue;
          this.index.set(entry.canonicalTrackKey, entry);
          if (entry.pcmFingerprintSha256) {
            this.fingerprintIndex.set(entry.pcmFingerprintSha256, entry.canonicalTrackKey);
          }
        }
      }
    } catch {
      // Non-fatal: empty index fallback
    }
  }

  private saveIndex(): void {
    fs.mkdirSync(this.rootDir, { recursive: true });
    const payload = {
      schemaVersion: 'tunemind.mpe-store-index/v1',
      updatedAtIso: new Date().toISOString(),
      entries: Array.from(this.index.values())
    };
    fs.writeFileSync(this.indexPath, JSON.stringify(payload, null, 2), 'utf-8');
  }

  public getSidecarTargetPaths(canonicalTrackKey: string, revision: number): {
    denseSidecarPath: string;
    embeddingSidecarPath: string;
  } {
    const slug = this.safeSlug(canonicalTrackKey);
    const revDir = path.join(this.rootDir, 'recordings', slug, `rev_${revision}`);
    return {
      denseSidecarPath: path.join(revDir, 'dense_streams.f32.bin'),
      embeddingSidecarPath: path.join(revDir, 'embeddings.f32.bin')
    };
  }

  public getNextRevisionInfo(canonicalTrackKey: string): {
    nextRevision: number;
    supersedesAnalysisId: string | null;
  } {
    const existing = this.index.get(canonicalTrackKey);
    if (!existing) {
      return { nextRevision: 1, supersedesAnalysisId: null };
    }
    return {
      nextRevision: existing.latestRevision + 1,
      supersedesAnalysisId: existing.latestAnalysisId
    };
  }

  public getLatestByTrackKey(canonicalTrackKey: string): TtmrDocument | null {
    const entry = this.index.get(canonicalTrackKey);
    if (!entry || entry.revisions.length === 0) return null;
    const latest = entry.revisions[entry.revisions.length - 1];
    try {
      if (!fs.existsSync(latest.ttmrPath)) return null;
      return JSON.parse(fs.readFileSync(latest.ttmrPath, 'utf-8')) as TtmrDocument;
    } catch {
      return null;
    }
  }

  public getByPcmFingerprint(pcmSha256: string): TtmrDocument | null {
    const key = this.fingerprintIndex.get(pcmSha256);
    if (!key) return null;
    return this.getLatestByTrackKey(key);
  }

  public getAllRevisions(canonicalTrackKey: string): TtmrDocument[] {
    const entry = this.index.get(canonicalTrackKey);
    if (!entry) return [];
    const docs: TtmrDocument[] = [];
    for (const rev of entry.revisions) {
      try {
        if (fs.existsSync(rev.ttmrPath)) {
          docs.push(JSON.parse(fs.readFileSync(rev.ttmrPath, 'utf-8')) as TtmrDocument);
        }
      } catch {
        // skip unreadable
      }
    }
    return docs;
  }

  public saveTtmr(doc: TtmrDocument): { stored: boolean; ttmrPath: string; errors: string[] } {
    const validation = validateTtmrDocument(doc);
    if (!validation.valid) {
      return { stored: false, ttmrPath: '', errors: validation.errors };
    }

    const key = doc.recordingIdentity.canonicalTrackKey;
    const slug = this.safeSlug(key);
    const revDir = path.join(this.rootDir, 'recordings', slug, `rev_${doc.revision}`);
    fs.mkdirSync(revDir, { recursive: true });
    const ttmrPath = path.join(revDir, 'ttmr.v0.1.json');

    // Never silently overwrite an existing revision file
    if (fs.existsSync(ttmrPath)) {
      return {
        stored: false,
        ttmrPath,
        errors: [`Revision ${doc.revision} already exists at ${ttmrPath}; increment revision instead of overwriting.`]
      };
    }

    fs.writeFileSync(ttmrPath, JSON.stringify(doc, null, 2), 'utf-8');

    const prev = this.index.get(key);
    const revEntry = {
      analysisId: doc.analysisId,
      revision: doc.revision,
      createdAtIso: doc.createdAtIso,
      state: doc.analysisStatus.state,
      ttmrPath,
      denseSidecarPath: doc.temporalMeasurements.denseStreams.binarySidecarPath,
      embeddingSidecarPath: doc.learnedEmbeddings.binarySidecarPath
    };

    const nextEntry: RecordingIndexEntry = prev
      ? {
          ...prev,
          latestAnalysisId: doc.analysisId,
          latestRevision: doc.revision,
          pcmFingerprintSha256: doc.recordingIdentity.pcmFingerprintSha256 || prev.pcmFingerprintSha256,
          engineVersion: doc.extractorVersions.engineVersion,
          state: doc.analysisStatus.state,
          revisions: [...prev.revisions, revEntry]
        }
      : {
          canonicalTrackKey: key,
          latestAnalysisId: doc.analysisId,
          latestRevision: doc.revision,
          pcmFingerprintSha256: doc.recordingIdentity.pcmFingerprintSha256,
          engineVersion: doc.extractorVersions.engineVersion,
          state: doc.analysisStatus.state,
          revisions: [revEntry]
        };

    this.index.set(key, nextEntry);
    if (doc.recordingIdentity.pcmFingerprintSha256) {
      this.fingerprintIndex.set(doc.recordingIdentity.pcmFingerprintSha256, key);
    }
    this.saveIndex();
    return { stored: true, ttmrPath, errors: [] };
  }

  /**
   * Reads a named Float32Array dense stream slice from the binary sidecar.
   */
  public readDenseStream(doc: TtmrDocument, streamName: string): Float32Array | null {
    const sidecarPath = doc.temporalMeasurements.denseStreams.binarySidecarPath;
    if (!sidecarPath || !fs.existsSync(sidecarPath)) return null;
    const desc = doc.temporalMeasurements.denseStreams.streams.find((s) => s.name === streamName);
    if (!desc) return null;

    const fd = fs.openSync(sidecarPath, 'r');
    try {
      const buf = Buffer.alloc(desc.byteLength);
      fs.readSync(fd, buf, 0, desc.byteLength, desc.byteOffset);
      return new Float32Array(buf.buffer, buf.byteOffset, desc.byteLength / 4);
    } finally {
      fs.closeSync(fd);
    }
  }

  public getStorageMetrics(): MpeStorageMetrics {
    let totalRevisions = 0;
    let ttmrJsonBytes = 0;
    let denseBinaryBytes = 0;
    let embeddingBinaryBytes = 0;

    for (const entry of this.index.values()) {
      for (const rev of entry.revisions) {
        totalRevisions += 1;
        try {
          if (rev.ttmrPath && fs.existsSync(rev.ttmrPath)) {
            ttmrJsonBytes += fs.statSync(rev.ttmrPath).size;
          }
          if (rev.denseSidecarPath && fs.existsSync(rev.denseSidecarPath)) {
            denseBinaryBytes += fs.statSync(rev.denseSidecarPath).size;
          }
          if (rev.embeddingSidecarPath && fs.existsSync(rev.embeddingSidecarPath)) {
            embeddingBinaryBytes += fs.statSync(rev.embeddingSidecarPath).size;
          }
        } catch {
          // ignore stat failures
        }
      }
    }

    return {
      storeRoot: this.rootDir,
      cachedRecordingsCount: this.index.size,
      totalRevisionsCount: totalRevisions,
      ttmrJsonBytes,
      denseBinaryBytes,
      embeddingBinaryBytes,
      totalBytes: ttmrJsonBytes + denseBinaryBytes + embeddingBinaryBytes
    };
  }
}
