"""Instrumentation and timbre extractor (MPE v0.1 Phase 6 improved).

Fixes solo-piano/acoustic-guitar bass saturation by isolating true sub-bass (30-150 Hz)
from low-mid warmth (150-350 Hz), computes per-frame timbral trajectories, and preserves
uncertainty on broad sound-family likelihoods (never claiming single-instrument separation).
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional

import librosa
import numpy as np


MODULE_META = {
    "name": "instrumentation",
    "version": "1.1.0",
    "library": f"librosa=={librosa.__version__}",
}


def extract_instrumentation(
    S_full: np.ndarray,
    S_harm: np.ndarray,
    S_perc: np.ndarray,
    freqs: np.ndarray,
    centroid: np.ndarray,
    sr: int,
    hop_length: int,
    frame_times_ms: Optional[np.ndarray] = None,
    frame_hop_ms: int = 500,
) -> Dict[str, Any]:
    if S_full.shape[1] < 4 or float(np.max(S_full)) < 1e-6:
        return {
            "status": "partial",
            "notes": "Audio too short or silent for timbral/instrument estimation",
            "confidence": 0.1,
            "global": {
                "harmonicEnergyRatio": None,
                "percussiveEnergyRatio": None,
                "familyProbabilities": {},
                "timbralBrightness": None,
            },
            "perFrame": [],
            "timbralFrames": [],
        }

    pow_full = S_full ** 2 + 1e-12
    pow_h = S_harm ** 2
    pow_p = S_perc ** 2

    e_h = float(np.sum(pow_h))
    e_p = float(np.sum(pow_p))
    total_hp = max(e_h + e_p, 1e-12)
    harm_ratio = round(float(e_h / total_hp), 4)
    perc_ratio = round(float(e_p / total_hp), 4)

    total_spec = float(np.sum(pow_full)) + 1e-12
    sub_bass_band = (freqs >= 30.0) & (freqs < 150.0)
    low_mid_band = (freqs >= 150.0) & (freqs < 350.0)
    mid_harm_band = (freqs >= 350.0) & (freqs < 2500.0)
    high_band = (freqs >= 2500.0) & (freqs <= 8500.0)

    sub_bass_share = float(np.sum(pow_full[sub_bass_band, :]) / total_spec)
    low_mid_share = float(np.sum(pow_full[low_mid_band, :]) / total_spec)
    mid_share = float(np.sum(pow_full[mid_harm_band, :]) / total_spec)
    high_share = float(np.sum(pow_full[high_band, :]) / total_spec)

    brightness = float(np.clip(np.mean(centroid) / 4500.0, 0.0, 1.0))

    # Broad sound-family likelihoods (explicitly uncertain, capped at 0.90)
    drums_prob = float(np.clip(perc_ratio * 1.45 + high_share * 0.45, 0.05, 0.90))
    # True bass/kick-low-end tracks sub-150Hz minus acoustic-guitar/piano low-mid spill
    bass_prob = float(np.clip(sub_bass_share * 1.25 - max(0.0, low_mid_share - sub_bass_share) * 0.25, 0.05, 0.90))
    harmonic_inst_prob = float(np.clip(harm_ratio * 0.72 + mid_share * 0.65 + low_mid_share * 0.35, 0.05, 0.90))
    bright_synth_air_prob = float(np.clip(high_share * 2.20 + brightness * 0.35, 0.05, 0.90))

    col_h = np.sum(pow_h, axis=0)
    col_p = np.sum(pow_p, axis=0)
    col_tot = np.sum(pow_full, axis=0)
    col_sub = np.sum(pow_full[sub_bass_band, :], axis=0) / col_tot
    col_mid = np.sum(pow_full[mid_harm_band, :], axis=0) / col_tot
    col_high = np.sum(pow_full[high_band, :], axis=0) / col_tot

    times_sec = librosa.times_like(col_h, sr=sr, hop_length=hop_length)
    per_frame: List[Dict[str, Optional[float]]] = []
    timbral_frames: List[Dict[str, Optional[float]]] = []

    if frame_times_ms is not None and frame_times_ms.size > 0:
        hop_sec = frame_hop_ms / 1000.0
        for t_ms in frame_times_ms:
            t_sec = float(t_ms) / 1000.0
            mask = (times_sec >= t_sec) & (times_sec < t_sec + hop_sec)
            if np.any(mask):
                sh = float(np.sum(col_h[mask]))
                sp = float(np.sum(col_p[mask]))
                tot = sh + sp
                pr = round(sp / tot, 4) if tot > 1e-12 else None
                per_frame.append({"percussiveRatio": pr})
                timbral_frames.append(
                    {
                        "timeMs": int(t_ms),
                        "percussiveRatio": pr,
                        "subBassShare": round(float(np.mean(col_sub[mask])), 4),
                        "midHarmonicShare": round(float(np.mean(col_mid[mask])), 4),
                        "highTextureShare": round(float(np.mean(col_high[mask])), 4),
                    }
                )
            else:
                per_frame.append({"percussiveRatio": None})
                timbral_frames.append(
                    {
                        "timeMs": int(t_ms),
                        "percussiveRatio": None,
                        "subBassShare": None,
                        "midHarmonicShare": None,
                        "highTextureShare": None,
                    }
                )

    return {
        "status": "ok",
        "notes": (
            "Broad sound-family likelihoods from HPSS and sub-band ratios (30-150 Hz sub-bass, "
            "150-350 Hz low-mid, 350-2500 Hz mid, 2500-8500 Hz high). Does not isolate individual instruments."
        ),
        "confidence": 0.58,
        "global": {
            "harmonicEnergyRatio": harm_ratio,
            "percussiveEnergyRatio": perc_ratio,
            "familyProbabilities": {
                "drums_and_percussion": round(drums_prob, 4),
                "bass_low_end": round(bass_prob, 4),
                "harmonic_keys_guitar_strings": round(harmonic_inst_prob, 4),
                "bright_synth_or_cymbals": round(bright_synth_air_prob, 4),
            },
            "timbralBrightness": round(brightness, 4),
        },
        "perFrame": per_frame,
        "timbralFrames": timbral_frames,
    }
