"""Authorized audio loading, normalization, fingerprinting, and signal quality checks."""

from __future__ import annotations

import hashlib
import os
import subprocess
from dataclasses import dataclass
from typing import Optional

import numpy as np
import soundfile as sf


TARGET_SR = 22050


@dataclass
class LoadedAudio:
    samples: np.ndarray  # mono float32 in [-1, 1]
    sample_rate: int
    original_sample_rate: int
    original_channels: int
    duration_ms: int
    codec: Optional[str]
    byte_size: int
    file_sha256: str
    pcm_sha256: str
    clipping_ratio: float
    silence_ratio: float
    estimated_snr_db: Optional[float]


def _sha256_file(path: str) -> tuple[str, int]:
    h = hashlib.sha256()
    total = 0
    with open(path, "rb") as f:
        while True:
            chunk = f.read(65536)
            if not chunk:
                break
            h.update(chunk)
            total += len(chunk)
    return h.hexdigest(), total


def _decode_with_ffmpeg(path: str, target_sr: int = TARGET_SR) -> tuple[np.ndarray, int, int, Optional[str]]:
    import imageio_ffmpeg

    ffmpeg_exe = imageio_ffmpeg.get_ffmpeg_exe()
    # Probe original format info via stderr header parsing + decode to mono f32le
    cmd = [
        ffmpeg_exe,
        "-nostdin",
        "-i",
        path,
        "-vn",
        "-ac",
        "1",
        "-ar",
        str(target_sr),
        "-f",
        "f32le",
        "-acodec",
        "pcm_f32le",
        "pipe:1",
    ]
    proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
    if proc.returncode != 0 or len(proc.stdout) < 4:
        err_tail = proc.stderr.decode("utf-8", errors="ignore")[-400:]
        raise RuntimeError(f"ffmpeg decode failed (rc={proc.returncode}): {err_tail}")

    stderr_txt = proc.stderr.decode("utf-8", errors="ignore")
    orig_sr = target_sr
    orig_ch = 1
    codec = os.path.splitext(path)[1].lstrip(".").lower() or None

    import re

    m = re.search(r"Audio:\s*([^,\s]+).*?(\d+)\s*Hz,\s*(mono|stereo|\d+\s*channels)", stderr_txt)
    if m:
        codec = m.group(1).strip()
        orig_sr = int(m.group(2))
        ch_raw = m.group(3)
        if ch_raw == "mono":
            orig_ch = 1
        elif ch_raw == "stereo":
            orig_ch = 2
        else:
            digits = re.search(r"\d+", ch_raw)
            orig_ch = int(digits.group(0)) if digits else 2

    samples = np.frombuffer(proc.stdout, dtype=np.float32).copy()
    return samples, orig_sr, orig_ch, codec


def load_authorized_audio(path: str, target_sr: int = TARGET_SR) -> LoadedAudio:
    if not os.path.isfile(path):
        raise FileNotFoundError(f"Audio file not found: {path}")

    file_sha256, byte_size = _sha256_file(path)
    if byte_size == 0:
        raise ValueError("Audio file is empty (0 bytes)")

    samples: Optional[np.ndarray] = None
    orig_sr = target_sr
    orig_ch = 1
    codec: Optional[str] = os.path.splitext(path)[1].lstrip(".").lower() or None

    # Try soundfile first for fast lossless WAV/FLAC/OGG decoding
    ext = os.path.splitext(path)[1].lower()
    if ext in {".wav", ".flac", ".ogg", ".opus", ".aiff", ".aif"}:
        try:
            info = sf.info(path)
            data, sr = sf.read(path, dtype="float32", always_2d=True)
            orig_sr = int(sr)
            orig_ch = int(data.shape[1])
            codec = info.subtype or info.format or codec
            mono = np.mean(data, axis=1).astype(np.float32)
            if sr != target_sr:
                import librosa

                mono = librosa.resample(mono, orig_sr=sr, target_sr=target_sr).astype(np.float32)
            samples = mono
        except Exception:
            samples = None

    if samples is None:
        samples, orig_sr, orig_ch, codec = _decode_with_ffmpeg(path, target_sr=target_sr)

    if samples.size == 0:
        raise ValueError("Decoded audio contains 0 samples")

    # Sanitize NaN/Inf
    if not np.all(np.isfinite(samples)):
        samples = np.nan_to_num(samples, nan=0.0, posinf=1.0, neginf=-1.0).astype(np.float32)

    duration_ms = max(1, int(round((samples.size / float(target_sr)) * 1000.0)))

    # Canonical PCM fingerprint (16-bit quantized for stability across decoders)
    pcm_i16 = np.clip(samples * 32767.0, -32768.0, 32767.0).astype(np.int16)
    pcm_sha256 = hashlib.sha256(pcm_i16.tobytes()).hexdigest()

    # Signal quality metrics
    abs_s = np.abs(samples)
    clipping_ratio = float(np.mean(abs_s >= 0.995))

    # Frame RMS silence ratio (-55 dBFS threshold)
    frame_len = 2048
    hop = 512
    if samples.size >= frame_len:
        import librosa

        rms = librosa.feature.rms(y=samples, frame_length=frame_len, hop_length=hop)[0]
        rms_db = 20.0 * np.log10(np.maximum(rms, 1e-8))
        silence_ratio = float(np.mean(rms_db < -55.0))
        if np.any(rms_db >= -55.0) and np.any(rms_db < -55.0):
            signal_db = float(np.percentile(rms_db[rms_db >= -55.0], 75))
            noise_db = float(np.percentile(rms_db[rms_db < -55.0], 50))
            estimated_snr_db = round(max(0.0, signal_db - noise_db), 2)
        else:
            p90 = float(np.percentile(rms_db, 90))
            p10 = float(np.percentile(rms_db, 10))
            estimated_snr_db = round(max(0.0, p90 - p10), 2)
    else:
        silence_ratio = float(np.mean(abs_s < 1e-3))
        estimated_snr_db = None

    return LoadedAudio(
        samples=samples,
        sample_rate=target_sr,
        original_sample_rate=orig_sr,
        original_channels=orig_ch,
        duration_ms=duration_ms,
        codec=codec,
        byte_size=byte_size,
        file_sha256=file_sha256,
        pcm_sha256=pcm_sha256,
        clipping_ratio=round(clipping_ratio, 6),
        silence_ratio=round(silence_ratio, 4),
        estimated_snr_db=estimated_snr_db,
    )
