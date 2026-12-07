"""Harmony extractor (MPE v0.1 Phase 5 improved).

Uses shared harmonic spectrogram S_harm for fast, clean chromagram estimation, applies temporal
median smoothing to suppress 1-frame transient chord flickers, and gates ambiguous/atonal frames
to `dominantChord: null` while preserving top chord probability alternatives.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional, Tuple

import librosa
import numpy as np
from scipy.ndimage import median_filter


MODULE_META = {
    "name": "harmony",
    "version": "1.1.0",
    "library": f"librosa=={librosa.__version__}+scipy",
}

PITCH_CLASSES = ["C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"]

MAJOR_PROFILE = np.array([6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88], dtype=np.float32)
MINOR_PROFILE = np.array([6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17], dtype=np.float32)

CHORD_TEMPLATES: List[Tuple[str, np.ndarray]] = []
for root in range(12):
    maj = np.zeros(12, dtype=np.float32)
    maj[root] = 1.0
    maj[(root + 4) % 12] = 0.85
    maj[(root + 7) % 12] = 0.90
    maj /= np.linalg.norm(maj)
    CHORD_TEMPLATES.append((f"{PITCH_CLASSES[root]}:maj", maj))

    min_t = np.zeros(12, dtype=np.float32)
    min_t[root] = 1.0
    min_t[(root + 3) % 12] = 0.85
    min_t[(root + 7) % 12] = 0.90
    min_t /= np.linalg.norm(min_t)
    CHORD_TEMPLATES.append((f"{PITCH_CLASSES[root]}:min", min_t))


def _estimate_key(mean_chroma: np.ndarray) -> Tuple[Optional[str], Optional[str], Optional[float]]:
    if float(np.sum(mean_chroma)) < 1e-6:
        return None, None, None
    c_norm = (mean_chroma - np.mean(mean_chroma)) / (np.std(mean_chroma) + 1e-8)
    best_score = -1e9
    second_score = -1e9
    best_key = None
    best_scale = None

    for shift in range(12):
        for scale_name, prof in [("major", MAJOR_PROFILE), ("minor", MINOR_PROFILE)]:
            rotated = np.roll(prof, shift)
            p_norm = (rotated - np.mean(rotated)) / (np.std(rotated) + 1e-8)
            corr = float(np.dot(c_norm, p_norm) / 12.0)
            if corr > best_score:
                second_score = best_score
                best_score = corr
                best_key = PITCH_CLASSES[shift]
                best_scale = scale_name
            elif corr > second_score:
                second_score = corr

    margin = max(0.0, best_score - second_score)
    conf = float(np.clip(0.35 + 0.45 * max(0.0, best_score) + 0.80 * margin, 0.15, 0.95))
    return best_key, best_scale, round(conf, 4)


def _score_chord_vector(chroma_vec: np.ndarray) -> Tuple[Optional[str], float, List[Dict[str, Any]]]:
    norm = float(np.linalg.norm(chroma_vec))
    if norm < 1e-6:
        return None, 0.0, []
    v = chroma_vec / norm
    sims = np.array([float(np.dot(v, tpl)) for _, tpl in CHORD_TEMPLATES], dtype=np.float32)
    exp_s = np.exp((sims - np.max(sims)) * 7.0)
    probs = exp_s / np.sum(exp_s)
    top_idx = np.argsort(probs)[::-1][:3]
    best_name = CHORD_TEMPLATES[int(top_idx[0])][0]
    best_prob = float(probs[int(top_idx[0])])
    second_prob = float(probs[int(top_idx[1])])
    alts = [
        {"chord": CHORD_TEMPLATES[int(idx)][0], "probability": round(float(probs[int(idx)]), 4)}
        for idx in top_idx[1:]
    ]
    # Preserve uncertainty when chroma distribution is nearly flat / ambiguous
    if best_prob < 0.16 or (best_prob - second_prob) < 0.025:
        return None, round(best_prob, 4), alts
    return best_name, round(best_prob, 4), alts


def extract_harmony(
    S_harm: np.ndarray,
    rms_db: np.ndarray,
    sr: int,
    hop_length: int,
    duration_sec: float,
    frame_times_ms: Optional[np.ndarray] = None,
    frame_hop_ms: int = 500,
) -> Dict[str, Any]:
    if duration_sec < 1.0 or float(np.max(S_harm)) < 1e-5:
        return {
            "status": "partial",
            "notes": "Harmonic content too quiet or short for key/chord estimation",
            "confidence": 0.1,
            "global": {
                "estimatedKey": None,
                "estimatedScale": None,
                "keyConfidence": None,
                "harmonicChangeRatePerMin": None,
            },
            "chordChanges": [],
            "perFrame": [],
            "chromaMatrix": None,
        }

    # Fast STFT chromagram computed directly on harmonic component S_harm^2
    chroma = librosa.feature.chroma_stft(S=S_harm ** 2, sr=sr, n_fft=2048, hop_length=hop_length)
    # Temporal median smoothing (~1.0s) suppresses brief percussive bleed / passing tones
    smooth_k = max(3, int(round(1.0 * sr / float(hop_length))) | 1)
    chroma_smooth = median_filter(chroma, size=(1, smooth_k))
    times_sec = librosa.times_like(chroma_smooth, sr=sr, hop_length=hop_length)

    active = rms_db[: chroma_smooth.shape[1]] > -52.0
    mean_chroma = np.mean(chroma_smooth[:, active], axis=1) if np.any(active) else np.mean(chroma_smooth, axis=1)
    est_key, est_scale, key_conf = _estimate_key(mean_chroma)

    per_frame: List[Dict[str, Any]] = []
    chord_changes: List[Dict[str, Any]] = []

    if frame_times_ms is not None and frame_times_ms.size > 0:
        hop_sec = frame_hop_ms / 1000.0
        prev_chord: Optional[str] = None
        for t_ms in frame_times_ms:
            t_sec = float(t_ms) / 1000.0
            mask = (times_sec >= t_sec) & (times_sec < t_sec + hop_sec)
            if np.any(mask):
                vec = np.mean(chroma_smooth[:, mask], axis=1)
                chord_name, chord_conf, alts = _score_chord_vector(vec)
                if chord_name is None:
                    per_frame.append({"dominantChord": None, "chordConfidence": round(chord_conf, 4) if chord_conf > 0 else None})
                else:
                    per_frame.append({"dominantChord": chord_name, "chordConfidence": chord_conf})
                    if prev_chord != chord_name:
                        if chord_changes:
                            chord_changes[-1]["endMs"] = int(t_ms)
                        chord_changes.append(
                            {
                                "timeMs": int(t_ms),
                                "endMs": None,
                                "chord": chord_name,
                                "confidence": chord_conf,
                                "alternatives": alts,
                            }
                        )
                        prev_chord = chord_name
            else:
                per_frame.append({"dominantChord": None, "chordConfidence": None})

        if chord_changes and chord_changes[-1]["endMs"] is None:
            chord_changes[-1]["endMs"] = int(frame_times_ms[-1]) + frame_hop_ms

    # Merge tiny <1000ms chord flickers on longer tracks
    filtered_changes: List[Dict[str, Any]] = []
    for ch in chord_changes:
        dur = (ch["endMs"] or ch["timeMs"]) - ch["timeMs"]
        if dur >= 1000 or len(chord_changes) <= 4:
            if filtered_changes and filtered_changes[-1]["chord"] == ch["chord"]:
                filtered_changes[-1]["endMs"] = ch["endMs"]
            else:
                filtered_changes.append(ch)

    harm_rate = (
        round((max(0, len(filtered_changes) - 1) / max(duration_sec / 60.0, 1e-3)), 2)
        if filtered_changes
        else 0.0
    )

    return {
        "status": "ok" if est_key is not None else "partial",
        "notes": "Key via Krumhansl-Schmuckler profile correlation; chords represent uncertain major/minor triad probabilities",
        "confidence": key_conf if key_conf is not None else 0.35,
        "global": {
            "estimatedKey": est_key,
            "estimatedScale": est_scale,
            "keyConfidence": key_conf,
            "harmonicChangeRatePerMin": harm_rate,
        },
        "chordChanges": filtered_changes,
        "perFrame": per_frame,
        "chromaMatrix": chroma_smooth.astype(np.float32),
    }
