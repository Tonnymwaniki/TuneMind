"""Vocal characteristics extractor (MPE v0.1 Phase 3 improved).

Combines multi-cue vocal evidence to reject harmonic instruments (solo piano, acoustic guitar,
orchestra, electronic pads, brass/percussion bleed) while preserving vocal recall and uncertainty:
  1. Harmonic formant articulation (delta-MFCC[1:7] RMS on harmonic STFT S_harm)
  2. Upper-mid air / breath / consonant presence (3500-8000 Hz ratio)
  3. Mid-band harmonic spectral contrast (rejects sparse harmonic instruments > 33 dB)
  4. Vocal-band harmonic flatness guard (rejects noisy brass/hi-hat bleed > 0.045)
  5. F0 continuity & melodic inflection in human vocal register (95-780 Hz)

Explicitly does NOT claim singer identity (singerIdentitySupported = False).
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional

import librosa
import numpy as np


MODULE_META = {
    "name": "vocals",
    "version": "1.1.0",
    "library": f"librosa=={librosa.__version__}+numpy",
}


def _sigmoid(x: np.ndarray | float) -> np.ndarray | float:
    return 1.0 / (1.0 + np.exp(-np.clip(x, -20.0, 20.0)))


def extract_vocals(
    S_full: np.ndarray,
    S_harm: np.ndarray,
    freqs: np.ndarray,
    rms_db: np.ndarray,
    f0_mel: np.ndarray,
    f0_times_sec: np.ndarray,
    mfcc_harm: np.ndarray,
    sr: int,
    hop_length: int,
    frame_times_ms: Optional[np.ndarray] = None,
    frame_hop_ms: int = 500,
) -> Dict[str, Any]:
    n_stft = S_full.shape[1]
    if n_stft < 8 or float(np.max(S_full)) < 1e-6:
        return {
            "status": "partial",
            "notes": "Audio too short or silent for vocal activity estimation",
            "confidence": 0.1,
            "global": {
                "vocalPresenceRatio": None,
                "predominantVocalPitchHz": None,
                "vocalPitchRangeSemitones": None,
                "deliveryVariance": None,
                "singerIdentitySupported": False,
            },
            "vocalSegments": [],
            "perFrame": [],
            "uncertainRatio": None,
        }

    pow_full = S_full ** 2 + 1e-12
    pow_h = S_harm ** 2 + 1e-12
    tot_full = np.sum(pow_full, axis=0) + 1e-12
    tot_h = np.sum(pow_h, axis=0) + 1e-12

    voc_mask = (freqs >= 300.0) & (freqs <= 3400.0)
    air_mask = (freqs >= 3500.0) & (freqs <= 8000.0)

    voc_harm_ratio = np.sum(pow_h[voc_mask, :], axis=0) / tot_h
    air_ratio = np.sum(pow_full[air_mask, :], axis=0) / tot_full

    # 1. Harmonic formant articulation (delta-MFCC[1:7] RMS on S_harm -> excludes drum transients)
    dmfcc_h = librosa.feature.delta(mfcc_harm, width=5)
    artic_h = np.sqrt(np.mean(dmfcc_h[1:7, :] ** 2, axis=0))

    # 2. Mid-band harmonic spectral contrast (solo piano/guitar > 33 dB; vocal mixes 23-30 dB)
    contrast_h = librosa.feature.spectral_contrast(S=S_harm + 1e-6, sr=sr)
    contr_mid = np.mean(contrast_h[2:5, :], axis=0)

    # 3. Vocal-band harmonic flatness (noisy brass/hi-hat bleed > 0.045; clean vocals 0.008-0.040)
    flat_voc = librosa.feature.spectral_flatness(S=S_harm[voc_mask, :] + 1e-8)[0]

    # Align lengths safely
    min_len = min(n_stft, rms_db.size, artic_h.size, contr_mid.size, flat_voc.size)
    voc_harm_ratio = voc_harm_ratio[:min_len]
    air_ratio = air_ratio[:min_len]
    artic_h = artic_h[:min_len]
    contr_mid = contr_mid[:min_len]
    flat_voc = flat_voc[:min_len]
    active_mask = rms_db[:min_len] > -48.0

    # Interpolate high-passed F0 (100-820 Hz vocal register) onto STFT grid
    stft_times_sec = librosa.frames_to_time(np.arange(min_len), sr=sr, hop_length=hop_length)
    f0_interp = np.interp(stft_times_sec, f0_times_sec, np.nan_to_num(f0_mel, nan=0.0))
    voiced_voc = np.isfinite(f0_interp) & (f0_interp >= 95.0) & (f0_interp <= 780.0)

    # Smooth frame cues over ~650 ms window so per-frame estimates reflect vocal phrases
    fps = sr / float(hop_length)
    k_len = max(3, int(round(0.65 * fps)))
    kernel = np.ones(k_len, dtype=np.float32) / float(k_len)

    artic_s = np.convolve(artic_h, kernel, mode="same")
    air_s = np.convolve(air_ratio, kernel, mode="same")
    contr_s = np.convolve(contr_mid, kernel, mode="same")
    flat_s = np.convolve(flat_voc, kernel, mode="same")
    vharm_s = np.convolve(voc_harm_ratio, kernel, mode="same")

    # Multi-cue scoring calibrated against 14 real recordings:
    # - Formant articulation: centered around 3.85 (piano ~1.4, guitar ~2.1, vocals ~4.0-5.7)
    score_artic = _sigmoid((artic_s - 3.85) * 1.45)
    # - Breath/consonant air presence: piano/guitar <=0.002, vocals >=0.015 (smooth ramp)
    score_air = np.clip((air_s - 0.004) / 0.016, 0.0, 1.0)
    # - Harmonic contrast penalty: solo harmonic instruments (>32.5 dB) suppressed cleanly
    penalty_sparse_inst = np.clip((contr_s - 31.5) / 5.5, 0.0, 1.0)
    # - Noisy brass/percussion bleed penalty: flat_voc > 0.044 suppresses non-vocal afrobeat/horn bleed
    penalty_noisy_bleed = np.clip((flat_s - 0.042) / 0.020, 0.0, 1.0)
    # - Harmonic core & F0 presence boost
    score_core = np.clip((vharm_s - 0.20) / 0.45, 0.0, 1.0)
    score_pitch = np.convolve(voiced_voc.astype(np.float32), kernel, mode="same")

    raw_prob = (
        0.44 * score_artic
        + 0.28 * score_air
        + 0.16 * score_core
        + 0.12 * score_pitch
        - 0.34 * penalty_sparse_inst
        - 0.36 * penalty_noisy_bleed
    )
    # If there is zero high-frequency breath/consonant air (< 0.003) AND articulation is below 4.3,
    # cap probability so dry solo piano/guitar never crosses 0.40
    dry_inst_cap = np.where((air_s < 0.003) & (artic_s < 4.3), 0.32, 1.0)
    vocal_prob = np.clip(np.minimum(raw_prob, dry_inst_cap), 0.0, 1.0)
    vocal_prob = np.where(active_mask, vocal_prob, 0.0)

    # Map to 500ms TTMR temporal frames
    per_frame: List[Dict[str, Optional[float]]] = []
    if frame_times_ms is not None and frame_times_ms.size > 0:
        hop_sec = frame_hop_ms / 1000.0
        for t_ms in frame_times_ms:
            t_sec = float(t_ms) / 1000.0
            mask = (stft_times_sec >= t_sec) & (stft_times_sec < t_sec + hop_sec)
            if np.any(mask):
                p_val = float(np.mean(vocal_prob[mask]))
                v_f0 = f0_interp[mask & voiced_voc]
                pitch_val = round(float(np.median(v_f0)), 2) if (p_val >= 0.50 and v_f0.size >= 1) else None
                per_frame.append(
                    {
                        "vocalActivityProb": round(p_val, 4),
                        "vocalPitchHz": pitch_val,
                    }
                )
            else:
                per_frame.append({"vocalActivityProb": None, "vocalPitchHz": None})

    # Extract contiguous vocal segments (threshold >= 0.52, min duration >= 750ms, merge gap <= 500ms)
    segments: List[Dict[str, Any]] = []
    positive_vocal = vocal_prob >= 0.52
    uncertain_vocal = (vocal_prob >= 0.38) & (vocal_prob < 0.52)

    in_seg = False
    seg_start_idx = 0
    raw_spans: List[tuple[int, int]] = []
    for i, flag in enumerate(positive_vocal):
        if flag and not in_seg:
            in_seg = True
            seg_start_idx = i
        elif not flag and in_seg:
            in_seg = False
            raw_spans.append((seg_start_idx, i - 1))
    if in_seg:
        raw_spans.append((seg_start_idx, len(positive_vocal) - 1))

    merged_spans: List[tuple[int, int]] = []
    for s_idx, e_idx in raw_spans:
        if not merged_spans:
            merged_spans.append((s_idx, e_idx))
        else:
            prev_s, prev_e = merged_spans[-1]
            if float(stft_times_sec[s_idx] - stft_times_sec[prev_e]) <= 0.50:
                merged_spans[-1] = (prev_s, e_idx)
            else:
                merged_spans.append((s_idx, e_idx))

    all_vocal_pitches: List[float] = []
    pitch_variances: List[float] = []

    for s_idx, e_idx in merged_spans:
        start_ms = int(round(float(stft_times_sec[s_idx]) * 1000.0))
        end_ms = int(round(float(stft_times_sec[e_idx]) * 1000.0))
        if end_ms - start_ms < 750:
            continue
        seg_prob = float(np.mean(vocal_prob[s_idx : e_idx + 1]))
        seg_f0 = f0_interp[s_idx : e_idx + 1]
        seg_mask = voiced_voc[s_idx : e_idx + 1]
        valid_pitches = seg_f0[seg_mask]

        median_pitch: Optional[float] = None
        contour_dir: Optional[str] = None
        delivery_hint: Optional[str] = None

        if valid_pitches.size >= 3:
            median_pitch = round(float(np.median(valid_pitches)), 2)
            all_vocal_pitches.extend(valid_pitches.tolist())
            semi = 12.0 * np.log2(np.maximum(valid_pitches, 1e-3) / float(np.median(valid_pitches)))
            semi_std = float(np.std(semi))
            pitch_variances.append(semi_std)
            half = valid_pitches.size // 2
            delta = float(np.median(valid_pitches[half:]) - np.median(valid_pitches[:half]))
            if delta > 8.0:
                contour_dir = "ascending"
            elif delta < -8.0:
                contour_dir = "descending"
            else:
                contour_dir = "level_or_undulating"

            if semi_std < 1.2:
                delivery_hint = "steady_or_chanted"
            elif semi_std > 3.2:
                delivery_hint = "expressive_wide_pitch"
            else:
                delivery_hint = "melodic_phrasing"

        segments.append(
            {
                "startMs": max(0, start_ms),
                "endMs": max(start_ms + 1, end_ms),
                "confidence": round(float(np.clip(seg_prob, 0.20, 0.90)), 4),
                "medianPitchHz": median_pitch,
                "pitchContourDirection": contour_dir,
                "deliveryStyleHint": delivery_hint,
            }
        )

    if np.any(active_mask):
        vocal_presence_ratio = round(float(np.mean(positive_vocal[active_mask])), 4)
        uncertain_ratio = round(float(np.mean(uncertain_vocal[active_mask])), 4)
    else:
        vocal_presence_ratio = None
        uncertain_ratio = None

    predom_pitch: Optional[float] = None
    pitch_range_semi: Optional[float] = None
    delivery_var: Optional[float] = None
    if len(all_vocal_pitches) >= 5:
        arr = np.array(all_vocal_pitches, dtype=np.float32)
        predom_pitch = round(float(np.median(arr)), 2)
        p10 = float(np.percentile(arr, 10))
        p90 = float(np.percentile(arr, 90))
        if p10 > 0 and p90 >= p10:
            pitch_range_semi = round(float(12.0 * np.log2(p90 / p10)), 2)
    if pitch_variances:
        delivery_var = round(float(np.mean(pitch_variances)), 3)

    # Confidence drops when uncertain_ratio is high (e.g. ambiguous brass/synth lead)
    unc_pen = (uncertain_ratio or 0.0) * 0.45
    domain_conf = round(float(np.clip(0.76 - unc_pen, 0.30, 0.85)), 4)

    return {
        "status": "ok",
        "notes": (
            "Multi-cue harmonic vocal detection (formant delta-MFCC, upper-mid air ratio, "
            "harmonic spectral contrast & flatness gating; no neural stem separation in v0.1)"
        ),
        "confidence": domain_conf,
        "global": {
            "vocalPresenceRatio": vocal_presence_ratio,
            "predominantVocalPitchHz": predom_pitch,
            "vocalPitchRangeSemitones": pitch_range_semi,
            "deliveryVariance": delivery_var,
            "singerIdentitySupported": False,
        },
        "vocalSegments": segments,
        "perFrame": per_frame,
        "uncertainRatio": uncertain_ratio,
    }
