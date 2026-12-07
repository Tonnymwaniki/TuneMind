"""Energy and dynamics extractor (MPE v0.1 Phase 7 verified).

Uses shared STFT rms_db and raw samples, strictly distinguishing physical dBFS/dB units
from normalized [0, 1] energy trajectory (`energyNorm`). Does not equate digital RMS with
perceived LUFS loudness.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional

import librosa
import numpy as np


MODULE_META = {
    "name": "energy_dynamics",
    "version": "1.1.0",
    "library": f"librosa=={librosa.__version__}",
}


def extract_energy_dynamics(
    y: np.ndarray,
    rms_db: np.ndarray,
    sr: int,
    hop_length: int,
    frame_times_ms: Optional[np.ndarray] = None,
    frame_hop_ms: int = 500,
) -> Dict[str, Any]:
    if y.size < 1024 or rms_db.size < 2 or float(np.max(np.abs(y))) < 1e-6:
        return {
            "status": "partial",
            "notes": "Audio too quiet or short for dynamic analysis",
            "confidence": 0.2,
            "global": {
                "meanRmsDb": None,
                "peakDb": None,
                "dynamicRangeDb": None,
                "crestFactor": None,
                "energyVariance": None,
            },
            "energyTransitions": [],
            "perFrame": [],
        }

    times_sec = librosa.times_like(rms_db, sr=sr, hop_length=hop_length)

    global_rms = float(np.sqrt(np.mean(y.astype(np.float64) ** 2)))
    peak_amp = float(np.max(np.abs(y)))
    mean_rms_db = round(float(20.0 * np.log10(max(global_rms, 1e-8))), 3)
    peak_db = round(float(20.0 * np.log10(max(peak_amp, 1e-8))), 3)
    crest_factor = round(float(peak_amp / max(global_rms, 1e-8)), 3)

    active_db = rms_db[rms_db > -60.0]
    if active_db.size >= 4:
        p95 = float(np.percentile(active_db, 95))
        p10 = float(np.percentile(active_db, 10))
        dyn_range = round(max(0.0, p95 - p10), 3)
        energy_var = round(float(np.var(active_db)), 4)
    else:
        dyn_range = round(float(np.max(rms_db) - np.min(rms_db)), 3)
        energy_var = round(float(np.var(rms_db)), 4)

    db_min = float(np.percentile(rms_db, 5))
    db_max = float(np.percentile(rms_db, 98))
    db_span = max(db_max - db_min, 1.0)

    per_frame: List[Dict[str, Optional[float]]] = []
    frame_db_vals: List[float] = []
    if frame_times_ms is not None and frame_times_ms.size > 0:
        hop_sec = frame_hop_ms / 1000.0
        for t_ms in frame_times_ms:
            t_sec = float(t_ms) / 1000.0
            mask = (times_sec >= t_sec) & (times_sec < t_sec + hop_sec)
            if np.any(mask):
                val_db = float(np.mean(rms_db[mask]))
                norm_e = float(np.clip((val_db - db_min) / db_span, 0.0, 1.0))
                frame_db_vals.append(val_db)
                per_frame.append(
                    {
                        "rmsDb": round(val_db, 3),
                        "energyNorm": round(norm_e, 4),
                    }
                )
            else:
                frame_db_vals.append(mean_rms_db)
                per_frame.append({"rmsDb": None, "energyNorm": None})

    # Energy transitions across 2-second before/after windows (>= 3.0 dB shift)
    transitions: List[Dict[str, Any]] = []
    win_frames = max(2, int(round(2000.0 / max(frame_hop_ms, 100))))
    if len(frame_db_vals) >= win_frames * 2 + 1:
        arr = np.array(frame_db_vals, dtype=np.float32)
        last_t_ms = -3000
        for i in range(win_frames, len(arr) - win_frames + 1):
            t_ms = int(frame_times_ms[i]) if frame_times_ms is not None else i * frame_hop_ms
            if t_ms - last_t_ms < 2500:
                continue
            before = float(np.mean(arr[i - win_frames : i]))
            after = float(np.mean(arr[i : i + win_frames]))
            delta = after - before
            if abs(delta) >= 3.0:
                transitions.append(
                    {
                        "timeMs": t_ms,
                        "direction": "increase" if delta > 0 else "decrease",
                        "deltaDb": round(delta, 3),
                        "confidence": round(float(np.clip(abs(delta) / 10.0, 0.45, 0.95)), 4),
                    }
                )
                last_t_ms = t_ms

    return {
        "status": "ok",
        "notes": "Physical dBFS digital RMS/peak dynamics (not K-weighted LUFS)",
        "confidence": 0.95,
        "global": {
            "meanRmsDb": mean_rms_db,
            "peakDb": peak_db,
            "dynamicRangeDb": dyn_range,
            "crestFactor": crest_factor,
            "energyVariance": energy_var,
        },
        "energyTransitions": transitions,
        "perFrame": per_frame,
    }
