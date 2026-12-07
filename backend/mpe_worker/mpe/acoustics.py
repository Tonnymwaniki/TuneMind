"""Acoustic characteristics extractor (MPE v0.1 Phase 7/10 optimized).

Computes spectral centroid, rolloff, flux, flatness, MFCCs, and 5-band energy distribution
from the shared STFT magnitude matrix `S_full`.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional

import librosa
import numpy as np


MODULE_META = {
    "name": "acoustics",
    "version": "1.1.0",
    "library": f"librosa=={librosa.__version__}",
}


def extract_acoustics(
    S_full: np.ndarray,
    freqs: np.ndarray,
    sr: int,
    hop_length: int,
    frame_times_ms: Optional[np.ndarray] = None,
    frame_hop_ms: int = 500,
) -> Dict[str, Any]:
    if S_full.shape[1] < 4 or float(np.max(S_full)) < 1e-6:
        return {
            "status": "partial",
            "notes": "Audio too short or silent for spectral extraction",
            "confidence": 0.1,
            "global": {
                "spectralCentroidHzMean": None,
                "spectralRolloffHzMean": None,
                "spectralFluxMean": None,
                "spectralFlatnessMean": None,
                "mfccMean": None,
                "frequencyBandDistribution": None,
            },
            "perFrame": [],
            "dense": {},
            "centroidFrames": np.array([], dtype=np.float32),
        }

    S_power = S_full ** 2
    centroid = librosa.feature.spectral_centroid(S=S_full, sr=sr)[0]
    rolloff = librosa.feature.spectral_rolloff(S=S_full, sr=sr, roll_percent=0.85)[0]
    flatness = librosa.feature.spectral_flatness(S=S_full)[0]

    S_norm = S_full / (np.sum(S_full, axis=0, keepdims=True) + 1e-10)
    diff = np.maximum(0.0, np.diff(S_norm, axis=1, prepend=S_norm[:, :1]))
    flux = np.sqrt(np.sum(diff ** 2, axis=0)).astype(np.float32)

    mfcc = librosa.feature.mfcc(S=librosa.power_to_db(S_power + 1e-10), sr=sr, n_mfcc=13)
    times_sec = librosa.times_like(centroid, sr=sr, hop_length=hop_length)

    tot_pow = float(np.sum(S_power)) + 1e-12
    bands = {
        "sub_bass_20_60hz": float(np.sum(S_power[(freqs >= 20) & (freqs < 60), :]) / tot_pow),
        "bass_60_250hz": float(np.sum(S_power[(freqs >= 60) & (freqs < 250), :]) / tot_pow),
        "low_mid_250_500hz": float(np.sum(S_power[(freqs >= 250) & (freqs < 500), :]) / tot_pow),
        "mid_500_2000hz": float(np.sum(S_power[(freqs >= 500) & (freqs < 2000), :]) / tot_pow),
        "high_2000hz_plus": float(np.sum(S_power[freqs >= 2000, :]) / tot_pow),
    }
    bands_rounded = {k: round(v, 5) for k, v in bands.items()}

    per_frame: List[Dict[str, Optional[float]]] = []
    if frame_times_ms is not None and frame_times_ms.size > 0:
        hop_sec = frame_hop_ms / 1000.0
        for t_ms in frame_times_ms:
            t_sec = float(t_ms) / 1000.0
            mask = (times_sec >= t_sec) & (times_sec < t_sec + hop_sec)
            if np.any(mask):
                per_frame.append(
                    {
                        "spectralCentroidHz": round(float(np.mean(centroid[mask])), 2),
                        "spectralRolloffHz": round(float(np.mean(rolloff[mask])), 2),
                        "spectralFlux": round(float(np.mean(flux[mask])), 5),
                    }
                )
            else:
                per_frame.append(
                    {
                        "spectralCentroidHz": None,
                        "spectralRolloffHz": None,
                        "spectralFlux": None,
                    }
                )

    return {
        "status": "ok",
        "notes": None,
        "confidence": 0.96,
        "global": {
            "spectralCentroidHzMean": round(float(np.mean(centroid)), 2),
            "spectralRolloffHzMean": round(float(np.mean(rolloff)), 2),
            "spectralFluxMean": round(float(np.mean(flux)), 5),
            "spectralFlatnessMean": round(float(np.mean(flatness)), 5),
            "mfccMean": [round(float(x), 4) for x in np.mean(mfcc, axis=1)],
            "frequencyBandDistribution": bands_rounded,
        },
        "perFrame": per_frame,
        "dense": {
            "mfcc": mfcc.astype(np.float32),
            "spectralFlux": flux.astype(np.float32),
        },
        "centroidFrames": centroid.astype(np.float32),
    }
