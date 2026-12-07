"""Melody extractor (MPE v0.1 Phase 5 improved).

Fixes bass-root locking:
- Uses a 135 Hz high-passed harmonic waveform (`y_mel`) so 65-125 Hz bass guitar / left-hand roots
  do not hijack melodic F0 tracking.
- Cross-checks YIN F0 against harmonic spectral salience in S_harm (135-1200 Hz) so unpitched / pure
  percussive frames return `melodicPitchHz: null`.
"""

from __future__ import annotations

from typing import Any, Dict, List, Optional

import librosa
import numpy as np


MODULE_META = {
    "name": "melody",
    "version": "1.1.0",
    "library": f"librosa=={librosa.__version__}",
}


def extract_melody(
    S_harm: np.ndarray,
    freqs: np.ndarray,
    rms_db: np.ndarray,
    f0_mel: np.ndarray,
    f0_times_sec: np.ndarray,
    sr: int,
    hop_length: int,
    frame_times_ms: Optional[np.ndarray] = None,
    frame_hop_ms: int = 500,
) -> Dict[str, Any]:
    n_stft = S_harm.shape[1]
    if n_stft < 8 or float(np.max(S_harm)) < 1e-6:
        return {
            "status": "partial",
            "notes": "Harmonic content too quiet or short for melody tracking",
            "confidence": 0.1,
            "global": {
                "predominantPitchHz": None,
                "pitchRangeSemitones": None,
                "contourDirectionBias": None,
                "voicedPitchRatio": None,
            },
            "perFrame": [],
        }

    # Check melodic-register harmonic energy (135 Hz - 2400 Hz) vs total harmonic energy
    mel_band = (freqs >= 135.0) & (freqs <= 2400.0)
    mel_energy = np.sum(S_harm[mel_band, :] ** 2, axis=0)
    tot_energy = np.sum(S_harm ** 2, axis=0) + 1e-12
    mel_share = mel_energy / tot_energy

    stft_times_sec = librosa.frames_to_time(np.arange(n_stft), sr=sr, hop_length=hop_length)
    mel_share_on_f0 = np.interp(f0_times_sec, stft_times_sec, mel_share)
    rms_on_f0 = np.interp(f0_times_sec, stft_times_sec, rms_db[:n_stft])

    # Voiced gating: melodic register >= 135 Hz, non-silent, and meaningful mid-band harmonic energy
    voiced = (
        np.isfinite(f0_mel)
        & (f0_mel >= 135.0)
        & (f0_mel <= 1150.0)
        & (rms_on_f0 > -50.0)
        & (mel_share_on_f0 >= 0.18)
    )

    per_frame: List[Dict[str, Optional[float]]] = []
    slopes: List[float] = []

    if frame_times_ms is not None and frame_times_ms.size > 0:
        hop_sec = frame_hop_ms / 1000.0
        prev_pitch: Optional[float] = None
        for t_ms in frame_times_ms:
            t_sec = float(t_ms) / 1000.0
            mask = (f0_times_sec >= t_sec) & (f0_times_sec < t_sec + hop_sec) & voiced
            if np.sum(mask) >= 1:
                pitch_hz = float(np.median(f0_mel[mask]))
                slope: Optional[float] = None
                if prev_pitch is not None and prev_pitch > 0:
                    slope = round(float((12.0 * np.log2(pitch_hz / prev_pitch)) / max(hop_sec, 0.1)), 3)
                    slopes.append(slope)
                prev_pitch = pitch_hz
                per_frame.append(
                    {
                        "melodicPitchHz": round(pitch_hz, 2),
                        "melodicContourSlope": slope,
                    }
                )
            else:
                prev_pitch = None
                per_frame.append({"melodicPitchHz": None, "melodicContourSlope": None})

    voiced_ratio = round(float(np.mean(voiced)), 4) if voiced.size > 0 else None
    valid_f0 = f0_mel[voiced]

    predom_hz: Optional[float] = None
    range_semi: Optional[float] = None
    contour_bias: Optional[float] = None

    if valid_f0.size >= 4:
        predom_hz = round(float(np.median(valid_f0)), 2)
        p10 = float(np.percentile(valid_f0, 10))
        p90 = float(np.percentile(valid_f0, 90))
        if p10 > 0 and p90 >= p10:
            range_semi = round(float(12.0 * np.log2(p90 / p10)), 2)
    if slopes:
        contour_bias = round(float(np.mean(slopes)), 4)

    conf = round(float(np.clip(0.35 + (voiced_ratio or 0.0) * 0.45, 0.20, 0.78)), 4)
    return {
        "status": "ok" if predom_hz is not None else "partial",
        "notes": (
            "Predominant melodic F0 tracked above 135 Hz bass floor on harmonic component; "
            "monophonic F0 represents salient lead rather than full polyphonic transcription"
        ),
        "confidence": conf,
        "global": {
            "predominantPitchHz": predom_hz,
            "pitchRangeSemitones": range_semi,
            "contourDirectionBias": contour_bias,
            "voicedPitchRatio": voiced_ratio,
        },
        "perFrame": per_frame,
    }
