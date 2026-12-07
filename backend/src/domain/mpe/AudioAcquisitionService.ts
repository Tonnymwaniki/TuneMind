import crypto from 'crypto';
import fs from 'fs';
import os from 'os';
import path from 'path';
import { isSafeExternalHttpUrl } from '../../utils/ssrfGuard';
import type { TtmrSourceScope, TtmrSourceType } from './ttmr';

export interface AudioAcquisitionRequest {
  canonicalTrackKey: string;
  trackId: string;
  title?: string | null;
  artist?: string | null;
  localFilePath?: string | null;
  audiusStreamUrl?: string | null;
  previewUrl?: string | null;
  authorizedUrl?: string | null;
  osCaptureBufferPath?: string | null;
  authorizationBasis?: string;
}

export interface AcquiredAudioHandle {
  authorized: true;
  localPath: string;
  isTemporaryFile: boolean;
  sourceType: TtmrSourceType;
  sourceScope: TtmrSourceScope;
  sourceLabel: string;
  sourceUrl: string | null;
  authorizationBasis: string;
  acquiredAtIso: string;
  byteSize: number;
  sha256: string;
  cleanup: () => void;
}

export interface UnavailableAudioResult {
  authorized: false;
  reason: string;
  sourceTypeAttempted: TtmrSourceType | null;
}

export type AudioAcquisitionResult = AcquiredAudioHandle | UnavailableAudioResult;

const MAX_DOWNLOAD_BYTES = 25 * 1024 * 1024; // 25 MB safety cap
const DOWNLOAD_TIMEOUT_MS = 18_000;

function sha256FileSync(filePath: string): { sha256: string; byteSize: number } {
  const buf = fs.readFileSync(filePath);
  const sha256 = crypto.createHash('sha256').update(buf).digest('hex');
  return { sha256, byteSize: buf.length };
}

function inferExtensionFromUrlOrContentType(urlStr: string, contentType?: string | null): string {
  const ct = (contentType || '').toLowerCase();
  if (ct.includes('audio/wav') || ct.includes('audio/x-wav')) return '.wav';
  if (ct.includes('audio/mpeg') || ct.includes('audio/mp3')) return '.mp3';
  if (ct.includes('audio/mp4') || ct.includes('audio/m4a') || ct.includes('audio/aac')) return '.m4a';
  if (ct.includes('audio/ogg') || ct.includes('audio/opus')) return '.ogg';
  if (ct.includes('audio/flac')) return '.flac';
  try {
    const ext = path.extname(new URL(urlStr).pathname).toLowerCase();
    if (['.wav', '.mp3', '.m4a', '.aac', '.ogg', '.opus', '.flac'].includes(ext)) return ext;
  } catch {
    // ignore
  }
  return '.audio';
}

/**
 * Separates authorized audio acquisition from signal analysis.
 *
 * Enforces TuneMind boundaries:
 * - Never bypasses DRM or streaming-app capture protections (Spotify/Boomplay/Audiomack).
 * - Never fabricates audio features from title/artist metadata.
 * - Downloads remote authorized streams (e.g. Audius full stream or iTunes 30s preview)
 *   to a transient file and immediately cleans up after analysis (`audioRetainedPermanently: false`).
 */
export class AudioAcquisitionService {
  private readonly tempRootDir: string;

  constructor(tempRootDir?: string) {
    this.tempRootDir = tempRootDir || path.join(os.tmpdir(), 'tunemind-mpe-scratch');
  }

  public async acquire(req: AudioAcquisitionRequest): Promise<AudioAcquisitionResult> {
    // Path 1: Authorized local file (never deleted on cleanup)
    if (req.localFilePath && req.localFilePath.trim()) {
      const resolved = path.resolve(req.localFilePath.trim());
      if (!fs.existsSync(resolved) || !fs.statSync(resolved).isFile()) {
        return {
          authorized: false,
          reason: `Local authorized file not found: ${resolved}`,
          sourceTypeAttempted: 'local_authorized_file'
        };
      }
      const { sha256, byteSize } = sha256FileSync(resolved);
      if (byteSize === 0) {
        return {
          authorized: false,
          reason: 'Local authorized audio file is empty (0 bytes)',
          sourceTypeAttempted: 'local_authorized_file'
        };
      }
      return {
        authorized: true,
        localPath: resolved,
        isTemporaryFile: false,
        sourceType: 'local_authorized_file',
        sourceScope: 'full_recording',
        sourceLabel: path.basename(resolved),
        sourceUrl: null,
        authorizationBasis: req.authorizationBasis || 'Authorized local audio file',
        acquiredAtIso: new Date().toISOString(),
        byteSize,
        sha256,
        cleanup: () => {
          // Local caller-owned file is not removed
        }
      };
    }

    // Path 2: OS Live Capture sample buffer (only when OS & source app explicitly permitted capture)
    if (req.osCaptureBufferPath && req.osCaptureBufferPath.trim()) {
      const resolved = path.resolve(req.osCaptureBufferPath.trim());
      if (fs.existsSync(resolved) && fs.statSync(resolved).isFile()) {
        const { sha256, byteSize } = sha256FileSync(resolved);
        return {
          authorized: true,
          localPath: resolved,
          isTemporaryFile: false,
          sourceType: 'os_live_capture',
          sourceScope: 'live_window',
          sourceLabel: 'android_audio_playback_capture',
          sourceUrl: null,
          authorizationBasis: req.authorizationBasis || 'OS-permitted AudioPlaybackCapture window',
          acquiredAtIso: new Date().toISOString(),
          byteSize,
          sha256,
          cleanup: () => {}
        };
      }
    }

    // Path 3: Authorized open-catalog stream/preview URLs
    const remoteCandidates: Array<{
      url: string;
      sourceType: TtmrSourceType;
      sourceScope: TtmrSourceScope;
      label: string;
      basis: string;
    }> = [];

    if (req.audiusStreamUrl && req.audiusStreamUrl.trim()) {
      remoteCandidates.push({
        url: req.audiusStreamUrl.trim(),
        sourceType: 'audius_stream',
        sourceScope: 'full_recording',
        label: 'Audius Open Catalog Stream',
        basis: 'Audius public developer stream endpoint (app_name=TuneMind)'
      });
    }
    if (req.authorizedUrl && req.authorizedUrl.trim()) {
      remoteCandidates.push({
        url: req.authorizedUrl.trim(),
        sourceType: 'authorized_url',
        sourceScope: 'full_recording',
        label: 'Authorized Open Audio URL',
        basis: req.authorizationBasis || 'Explicitly authorized open-license URL'
      });
    }
    if (req.previewUrl && req.previewUrl.trim()) {
      remoteCandidates.push({
        url: req.previewUrl.trim(),
        sourceType: 'itunes_preview',
        sourceScope: 'preview_clip',
        label: 'iTunes 30s Public Preview',
        basis: 'iTunes Search API public 30s preview endpoint'
      });
    }

    let lastFailure = 'No authorized audio source URL or local sample available (third-party DRM/capture protected).';
    for (const candidate of remoteCandidates) {
      if (!isSafeExternalHttpUrl(candidate.url)) {
        lastFailure = `Rejected unsafe or non-public URL for ${candidate.label}`;
        continue;
      }

      try {
        const resp = await fetch(candidate.url, {
          headers: { Accept: 'audio/*,*/*;q=0.8' },
          signal: AbortSignal.timeout(DOWNLOAD_TIMEOUT_MS)
        });
        if (!resp.ok) {
          lastFailure = `${candidate.label} returned HTTP ${resp.status}`;
          continue;
        }

        const contentLength = Number(resp.headers.get('content-length') || 0);
        if (contentLength > MAX_DOWNLOAD_BYTES) {
          lastFailure = `${candidate.label} exceeds ${MAX_DOWNLOAD_BYTES} byte transient cap`;
          continue;
        }

        const arrBuf = await resp.arrayBuffer();
        const buf = Buffer.from(arrBuf);
        if (buf.length < 256 || buf.length > MAX_DOWNLOAD_BYTES) {
          lastFailure = `${candidate.label} payload size invalid (${buf.length} bytes)`;
          continue;
        }

        fs.mkdirSync(this.tempRootDir, { recursive: true });
        const ext = inferExtensionFromUrlOrContentType(candidate.url, resp.headers.get('content-type'));
        const tmpName = `mpe_${crypto.randomUUID()}${ext}`;
        const tmpPath = path.join(this.tempRootDir, tmpName);
        fs.writeFileSync(tmpPath, buf);

        const sha256 = crypto.createHash('sha256').update(buf).digest('hex');
        return {
          authorized: true,
          localPath: tmpPath,
          isTemporaryFile: true,
          sourceType: candidate.sourceType,
          sourceScope: candidate.sourceScope,
          sourceLabel: candidate.label,
          sourceUrl: candidate.url,
          authorizationBasis: candidate.basis,
          acquiredAtIso: new Date().toISOString(),
          byteSize: buf.length,
          sha256,
          cleanup: () => {
            try {
              if (fs.existsSync(tmpPath)) fs.unlinkSync(tmpPath);
            } catch {
              // ignore cleanup errors
            }
          }
        };
      } catch (err: any) {
        lastFailure = `${candidate.label} acquisition failed: ${err?.message || String(err)}`;
      }
    }

    return {
      authorized: false,
      reason: lastFailure,
      sourceTypeAttempted: remoteCandidates[0]?.sourceType || null
    };
  }
}
