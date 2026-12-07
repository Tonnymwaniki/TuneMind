"""Rhythm extractor (MPE v0.1 Phase 4 improved).

Fixes:
- Eliminates librosa's start_bpm=120 prior lock-in (which forced 172 BPM DnB -> 117.45 BPM).
- Resolves 0.5x / 2x half-time & double-time octave ambiguity using percussive density & onset rate.
- Calibrates BPM confidence using beat-coverage consistency + IBI stability (honest lower confidence on rubato).
- Removes redundant unused plp() computation and computes syncopation metric from beat-grid alignment.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional

import librosa
import numpy as np
from scipy.signal import find_peaks


MODULE_META = {
    "name": "rhythm",
    "version": "1.1.0",
    "library": f"librosa=={librosa.__version__}+scipy",
}


def extract_rhythm(
    S_full: np.ndarray,
    percussive_ratio: float,
    sr: int,
    hop_length: int,
    duration_sec: float,
    frame_times_ms: Optional[np.ndarray] = None,
    frame_hop_ms: int = 500,
) -> Dict[str, Any]:
    if duration_sec < 1.0 or float(np.max(S_full)) < 1e-5:
        return {
            "status": "partial",
            "notes": "Audio too short or silent for reliable rhythm extraction",
            "confidence": 0.1,
            "global": {
                "primaryBpm": None,
                "primaryBpmConfidence": None,
                "tempoHypotheses": [],
                "meanOnsetRatePerSec": None,
                "rhythmicStability": None,
                "beatCount": None,
            },
            "beatsMs": [],
            "onsetsMs": [],
            "rhythmicChanges": [],
            "perFrame": [],
            "syncopationIndex": None,
        }

    # Log-magnitude STFT onset strength (shared S_full, zero redundant STFT)
    S_db = librosa.amplitude_to_db(S_full, ref=np.max)
    onset_env = librosa.onset.onset_strength(S=S_db, sr=sr, hop_length=hop_length)
    onset_times_sec = librosa.times_like(onset_env, sr=sr, hop_length=hop_length)

    # Onset detection with unnormalized floor to suppress ripples on ambient pads
    onset_frames = librosa.onset.onset_detect(
        onset_envelope=onset_env, sr=sr, hop_length=hop_length, backtrack=False, delta=0.10, wait=2
    )
    min_onset_strength = max(0.35, float(np.percentile(onset_env, 95)) * 0.22) if onset_env.size > 0 else 0.35
    onset_frames = np.array([f for f in onset_frames if onset_env[f] >= min_onset_strength], dtype=np.int64)
    onset_pos_sec = librosa.frames_to_time(onset_frames, sr=sr, hop_length=hop_length)

    onsets_out: List[Dict[str, Any]] = []
    if onset_frames.size > 0:
        max_o = max(float(np.max(onset_env[onset_frames])), 1e-8)
        for i, of in enumerate(onset_frames):
            onsets_out.append(
                {
                    "timeMs": max(0, int(round(float(onset_pos_sec[i]) * 1000.0))),
                    "strength": round(float(np.clip(onset_env[of] / max_o, 0.0, 1.0)), 4),
                }
            )
    mean_onset_rate = round(float(len(onsets_out) / max(duration_sec, 1e-3)), 4) if onsets_out else 0.0

    # Wide-range tempogram without 120 BPM bias
    tempogram = librosa.feature.tempogram(onset_envelope=onset_env, sr=sr, hop_length=hop_length)
    mean_tg = np.mean(tempogram, axis=1)
    tempo_freqs = librosa.tempo_frequencies(tempogram.shape[0], sr=sr, hop_length=hop_length)

    valid_mask = (tempo_freqs >= 48.0) & (tempo_freqs <= 200.0) & np.isfinite(tempo_freqs)
    valid_indices = np.where(valid_mask)[0]

    hypotheses: List[Dict[str, Any]] = []
    if valid_indices.size > 0:
        tg_slice = mean_tg[valid_indices]
        freqs_slice = tempo_freqs[valid_indices]
        peak_idx, _ = find_peaks(tg_slice, distance=2)
        if peak_idx.size == 0:
            peak_idx = np.array([int(np.argmax(tg_slice))])
        sorted_peaks = peak_idx[np.argsort(tg_slice[peak_idx])[::-1]]
        max_strength = max(float(np.max(tg_slice[sorted_peaks])), 1e-8)

        seen_bpms: List[float] = []
        for idx in sorted_peaks[:10]:
            bpm_val = float(freqs_slice[idx])
            rel_conf = float(np.clip(tg_slice[idx] / max_strength, 0.05, 0.99))
            if any(abs(bpm_val - b) < 3.5 for b in seen_bpms):
                continue
            seen_bpms.append(bpm_val)
            hypotheses.append(
                {
                    "bpm": round(bpm_val, 2),
                    "confidence": round(rel_conf, 4),
                    "relation": "primary_candidate" if len(hypotheses) == 0 else "secondary_pulse",
                }
            )
            if len(hypotheses) >= 5:
                break

    # Octave-aware primary tempo selection:
    # 1. Start from top tempogram candidate
    seed_bpm = hypotheses[0]["bpm"] if hypotheses else 110.0

    # 2. Check half-time / double-time candidates in hypotheses:
    #    - Sparse/harmonic slow ballads & ambient piano (<0.12 percussive, <2.6 onsets/s):
    #      if top peak > 135 BPM and a half-time peak (~T/2 in [55, 95]) has >= 0.68 relative strength, prefer T/2!
    #    - High-energy fast electronic/DnB (>=0.20 percussive, >=3.2 onsets/s):
    #      if top peak < 96 BPM and a double-time peak (~2*T in [145, 190]) has >= 0.72 relative strength, prefer 2*T!
    if hypotheses:
        top_b = hypotheses[0]["bpm"]
        if percussive_ratio < 0.14 and mean_onset_rate < 2.8 and top_b > 132.0:
            half_cand = next(
                (h for h in hypotheses[1:] if 52.0 <= h["bpm"] <= 95.0 and abs((top_b / h["bpm"]) - 2.0) < 0.18 and h["confidence"] >= 0.65),
                None,
            )
            if half_cand:
                seed_bpm = half_cand["bpm"]
        elif percussive_ratio >= 0.20 and mean_onset_rate >= 3.0 and top_b < 96.0:
            dbl_cand = next(
                (h for h in hypotheses[1:] if 140.0 <= h["bpm"] <= 192.0 and abs((h["bpm"] / top_b) - 2.0) < 0.18 and h["confidence"] >= 0.70),
                None,
            )
            if dbl_cand:
                seed_bpm = dbl_cand["bpm"]

    # Relabel hypothesis relations relative to chosen seed_bpm
    for i, h in enumerate(hypotheses):
        if abs(h["bpm"] - seed_bpm) < 3.5:
            h["relation"] = "primary_candidate"
        else:
            ratio = h["bpm"] / max(seed_bpm, 1e-3)
            if abs(ratio - 2.0) < 0.12:
                h["relation"] = "double_time_hypothesis"
            elif abs(ratio - 0.5) < 0.08:
                h["relation"] = "half_time_hypothesis"
            elif abs(ratio - 1.5) < 0.10 or abs(ratio - 0.667) < 0.08:
                h["relation"] = "metrical_ratio_3_2"
            else:
                h["relation"] = "secondary_pulse"

    # Beat tracking seeded by disambiguated tempogram BPM (not hardcoded 120 BPM!)
    tempo_est, beat_frames = librosa.beat.beat_track(
        onset_envelope=onset_env,
        sr=sr,
        hop_length=hop_length,
        start_bpm=seed_bpm,
        tightness=75.0,
        units="frames",
    )
    primary_bpm = float(np.atleast_1d(tempo_est)[0]) if tempo_est is not None else None
    if primary_bpm is not None and (not np.isfinite(primary_bpm) or primary_bpm <= 0):
        primary_bpm = seed_bpm

    beat_times_sec = librosa.frames_to_time(beat_frames, sr=sr, hop_length=hop_length)
    beats_out: List[Dict[str, Any]] = []
    if beat_frames.size > 0:
        max_b_env = max(float(np.max(onset_env[beat_frames])), 1e-8)
        for i, bf in enumerate(beat_frames):
            t_ms = int(round(float(beat_times_sec[i]) * 1000.0))
            strength = float(np.clip(onset_env[bf] / max_b_env, 0.0, 1.0))
            beats_out.append(
                {
                    "timeMs": max(0, t_ms),
                    "strength": round(strength, 4),
                    "isDownbeatCandidate": (i % 4 == 0),
                }
            )

    # Inter-beat interval stability + beat coverage calibration
    rhythmic_stability: Optional[float] = None
    if beat_times_sec.size >= 4:
        ibis = np.diff(beat_times_sec)
        med_ibi = float(np.median(ibis))
        if med_ibi > 0:
            cv = float(np.std(ibis) / med_ibi)
            rhythmic_stability = round(float(np.clip(1.0 - cv * 2.2, 0.0, 1.0)), 4)

    # Syncopation estimate: ratio of off-beat onset strength (at 0.5 beat phase) vs on-beat strength
    syncopation_idx: Optional[float] = None
    if beat_times_sec.size >= 6 and onset_pos_sec.size >= 6:
        on_hits = 0
        off_hits = 0
        for o_t in onset_pos_sec:
            idx = int(np.searchsorted(beat_times_sec, o_t))
            d_left = abs(o_t - beat_times_sec[idx - 1]) if idx > 0 else 999.0
            d_right = abs(beat_times_sec[idx] - o_t) if idx < beat_times_sec.size else 999.0
            nearest_d = min(d_left, d_right)
            local_ibi = (
                float(beat_times_sec[min(idx, beat_times_sec.size - 1)] - beat_times_sec[max(0, idx - 1)])
                if 0 < idx < beat_times_sec.size
                else 60.0 / max(primary_bpm or 110.0, 40.0)
            )
            if nearest_d <= max(0.06, 0.16 * local_ibi):
                on_hits += 1
            else:
                off_hits += 1
        tot_hits = on_hits + off_hits
        if tot_hits > 0:
            syncopation_idx = round(float(off_hits / tot_hits), 4)

    # Local tempo curve from tempogram
    tg_valid = tempogram[valid_indices, :] if valid_indices.size > 0 else tempogram
    freqs_valid = tempo_freqs[valid_indices] if valid_indices.size > 0 else tempo_freqs
    local_bpm_curve = freqs_valid[np.argmax(tg_valid, axis=0)] if tg_valid.size > 0 else np.zeros(onset_env.size)

    per_frame: List[Dict[str, Optional[float]]] = []
    if frame_times_ms is not None and frame_times_ms.size > 0:
        half_win_sec = max(0.5, frame_hop_ms / 1000.0)
        for t_ms in frame_times_ms:
            t_sec = float(t_ms) / 1000.0
            win_start = max(0.0, t_sec - half_win_sec)
            win_end = t_sec + half_win_sec
            onset_cnt = int(np.sum((onset_pos_sec >= win_start) & (onset_pos_sec < win_end)))
            density = round(onset_cnt / max(win_end - win_start, 0.1), 3)

            env_mask = (onset_times_sec >= t_sec) & (onset_times_sec < t_sec + frame_hop_ms / 1000.0)
            if np.any(env_mask) and local_bpm_curve.size == onset_times_sec.size:
                loc_bpm = float(np.median(local_bpm_curve[env_mask]))
                loc_bpm_val = round(loc_bpm, 2) if np.isfinite(loc_bpm) and loc_bpm > 0 else None
            else:
                loc_bpm_val = round(primary_bpm, 2) if primary_bpm else None

            per_frame.append(
                {
                    "onsetDensityPerSec": density,
                    "localBpm": loc_bpm_val,
                }
            )

    # Rhythmic changes across 3s windows
    rhythmic_changes: List[Dict[str, Any]] = []
    if len(per_frame) >= 6:
        densities = np.array([pf["onsetDensityPerSec"] or 0.0 for pf in per_frame], dtype=np.float32)
        last_change_ms = -4000
        for i in range(3, len(per_frame) - 2):
            t_ms = int(frame_times_ms[i]) if frame_times_ms is not None else i * frame_hop_ms
            if t_ms - last_change_ms < 3500:
                continue
            before_d = float(np.mean(densities[max(0, i - 3) : i]))
            after_d = float(np.mean(densities[i : min(len(densities), i + 3)]))
            if max(before_d, after_d) > 1.0 and abs(after_d - before_d) / max(before_d, 0.5) >= 0.70 and abs(after_d - before_d) >= 1.6:
                rhythmic_changes.append(
                    {
                        "timeMs": t_ms,
                        "changeType": "rhythmic_density_increase" if after_d > before_d else "rhythmic_density_decrease",
                        "beforeValue": round(before_d, 3),
                        "afterValue": round(after_d, 3),
                        "confidence": round(float(np.clip(abs(after_d - before_d) / 5.0, 0.35, 0.90)), 3),
                    }
                )
                last_change_ms = t_ms

    # Calibrated BPM confidence: blends tempogram peak, beat stability, beat coverage, and percussive clarity
    primary_conf: Optional[float] = None
    if primary_bpm is not None:
        expected_beats = max(1.0, duration_sec * (primary_bpm / 60.0))
        coverage = float(np.clip(len(beats_out) / expected_beats, 0.0, 1.0))
        base_conf = hypotheses[0]["confidence"] if hypotheses else 0.5
        stab_term = rhythmic_stability if rhythmic_stability is not None else 0.4
        perc_clarity = float(np.clip(0.50 + percussive_ratio * 1.4, 0.50, 1.0))
        primary_conf = round(
            float(np.clip((0.35 * base_conf + 0.35 * stab_term + 0.30 * coverage) * perc_clarity, 0.15, 0.95)),
            4,
        )
        if len(beats_out) < 4 or primary_conf < 0.22:
            primary_bpm = None
            primary_conf = None

    return {
        "status": "ok" if primary_bpm is not None else "partial",
        "notes": None if primary_bpm is not None else "Weak or irregular pulse; reliable primary BPM not established",
        "confidence": primary_conf if primary_conf is not None else 0.3,
        "global": {
            "primaryBpm": round(primary_bpm, 2) if primary_bpm is not None else None,
            "primaryBpmConfidence": primary_conf,
            "tempoHypotheses": hypotheses[:4],
            "meanOnsetRatePerSec": mean_onset_rate,
            "rhythmicStability": rhythmic_stability,
            "beatCount": len(beats_out),
        },
        "beatsMs": beats_out,
        "onsetsMs": onsets_out,
        "rhythmicChanges": rhythmic_changes,
        "perFrame": per_frame,
        "syncopationIndex": syncopation_idx,
    }
