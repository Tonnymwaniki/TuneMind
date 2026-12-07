"""Musical structure extractor (MPE v0.1 Phase 8 improved).

Fixes macro-section over-segmentation (35-52 micro-slices -> realistic 6-16 macro sections on full songs),
eliminates quantized boundary confidence constants, clusters repeated musical patterns by cosine similarity,
and strictly preserves uncertainty (never claiming confirmed verse/chorus without certainty).
"""

from __future__ import annotations

from typing import Any, Dict, List

import librosa
import numpy as np
from scipy.signal import find_peaks


MODULE_META = {
    "name": "structure",
    "version": "1.1.0",
    "library": f"librosa=={librosa.__version__}+scipy",
}


def extract_structure(
    mfcc: np.ndarray,
    chroma: np.ndarray,
    rms_db_frames: np.ndarray,
    sr: int,
    hop_length: int,
    duration_ms: int,
) -> Dict[str, Any]:
    if duration_ms < 8000 or mfcc.shape[1] < 16:
        return {
            "status": "partial",
            "notes": "Recording shorter than 8s; single acoustic segment assigned without structural guessing",
            "confidence": 0.3,
            "sections": [
                {
                    "sectionIndex": 0,
                    "startMs": 0,
                    "endMs": duration_ms,
                    "label": "single_segment",
                    "labelCertainty": "acoustic_boundary_only",
                    "confidence": 0.5,
                    "meanEnergyDb": round(float(np.mean(rms_db_frames)), 2) if rms_db_frames.size > 0 else None,
                    "dominantTexture": None,
                }
            ],
            "repeatedClusters": [],
        }

    # Aggregate into 1.0-second coarse blocks for full songs (>= 60s), 0.5s for short clips
    block_sec = 1.0 if duration_ms >= 60_000 else 0.5
    n_cols = min(mfcc.shape[1], chroma.shape[1])
    combined = np.vstack([
        librosa.util.normalize(mfcc[1:13, :n_cols], axis=0),
        librosa.util.normalize(chroma[:, :n_cols], axis=0),
    ])

    block_frames = max(1, int(round(block_sec * sr / float(hop_length))))
    n_blocks = n_cols // block_frames
    if n_blocks < 8:
        return {
            "status": "partial",
            "notes": "Insufficient blocks for structural segmentation",
            "confidence": 0.3,
            "sections": [
                {
                    "sectionIndex": 0,
                    "startMs": 0,
                    "endMs": duration_ms,
                    "label": "section_0",
                    "labelCertainty": "acoustic_boundary_only",
                    "confidence": 0.45,
                    "meanEnergyDb": round(float(np.mean(rms_db_frames)), 2) if rms_db_frames.size > 0 else None,
                    "dominantTexture": None,
                }
            ],
            "repeatedClusters": [],
        }

    trimmed = combined[:, : n_blocks * block_frames]
    block_feat = trimmed.reshape(combined.shape[0], n_blocks, block_frames).mean(axis=2)
    norms = np.linalg.norm(block_feat, axis=0, keepdims=True) + 1e-8
    normed = block_feat / norms
    ssm = normed.T @ normed

    # Foote checkerboard novelty curve (L=6s lookback on full tracks, 2-3s on short clips)
    L = min(8, max(3, int(round(6.0 / block_sec))))
    L = min(L, max(2, n_blocks // 5))
    novelty = np.zeros(n_blocks, dtype=np.float32)
    for i in range(L, n_blocks - L):
        tl = np.mean(ssm[i - L : i, i - L : i])
        br = np.mean(ssm[i : i + L, i : i + L])
        tr = np.mean(ssm[i - L : i, i : i + L])
        bl = np.mean(ssm[i : i + L, i - L : i])
        novelty[i] = max(0.0, (tl + br) - (tr + bl))

    # Minimum section duration scales cleanly: >= 12s for full songs, >= 4s for short clips
    min_sec_dur = 12.0 if duration_ms >= 90_000 else (8.0 if duration_ms >= 45_000 else 4.0)
    min_sec_blocks = max(3, int(round(min_sec_dur / block_sec)))

    boundaries_blocks = [0]
    nov_active = novelty[L : n_blocks - L] if n_blocks > 2 * L else novelty
    nov_mean = float(np.mean(nov_active)) if nov_active.size > 0 else 0.0
    nov_std = float(np.std(nov_active)) if nov_active.size > 0 else 0.0
    max_nov = float(np.max(novelty)) if novelty.size > 0 else 0.0

    prom_map: Dict[int, float] = {}
    if max_nov > 0.03 and nov_std > 1e-5:
        min_height = nov_mean + 0.65 * nov_std
        min_prom = max(0.04, 0.55 * nov_std)
        peaks, props = find_peaks(novelty, height=min_height, prominence=min_prom, distance=min_sec_blocks)
        proms = props.get("prominences", np.ones_like(peaks, dtype=np.float32) * min_prom)
        for p, prom in zip(peaks, proms):
            if p >= min_sec_blocks // 2 and (n_blocks - p) >= min_sec_blocks // 2:
                boundaries_blocks.append(int(p))
                prom_map[int(p)] = float(prom)
    boundaries_blocks.append(n_blocks)

    block_ms = int(round((block_frames * hop_length / float(sr)) * 1000.0))
    rms_block = (
        rms_db_frames[: n_blocks * block_frames].reshape(n_blocks, block_frames).mean(axis=1)
        if rms_db_frames.size >= n_blocks * block_frames
        else np.zeros(n_blocks)
    )

    raw_sections: List[Dict[str, Any]] = []
    section_vecs: List[np.ndarray] = []
    energies: List[float] = []
    max_prom = max(prom_map.values()) if prom_map else max(max_nov, 1e-6)

    for idx in range(len(boundaries_blocks) - 1):
        b0 = boundaries_blocks[idx]
        b1 = boundaries_blocks[idx + 1]
        s_ms = 0 if idx == 0 else min(duration_ms, b0 * block_ms)
        e_ms = duration_ms if idx == len(boundaries_blocks) - 2 else min(duration_ms, b1 * block_ms)
        if e_ms <= s_ms:
            continue
        sec_e = float(np.mean(rms_block[b0:b1])) if b1 > b0 and rms_block.size >= b1 else -30.0
        energies.append(sec_e)
        vec = np.mean(normed[:, b0:b1], axis=1)
        vec = vec / (np.linalg.norm(vec) + 1e-8)
        section_vecs.append(vec)

        if idx == 0:
            # Start of recording is always boundary 0; confidence reflects overall segmentation clarity
            b_conf = float(np.clip(0.50 + 0.25 * (max_nov / max(nov_mean + 2 * nov_std, 1e-4)), 0.42, 0.78))
        else:
            prom_rel = prom_map.get(b0, 0.0) / max(max_prom, 1e-6)
            z_score = (float(novelty[b0]) - nov_mean) / max(nov_std, 1e-5)
            b_conf = float(np.clip(0.32 + 0.28 * prom_rel + 0.12 * min(z_score, 2.5), 0.30, 0.88))

        raw_sections.append(
            {
                "sectionIndex": len(raw_sections),
                "startMs": int(s_ms),
                "endMs": int(e_ms),
                "meanEnergyDb": round(sec_e, 2),
                "boundaryConfidence": round(b_conf, 4),
            }
        )

    # Cross-section pattern clustering using song-mean-centered features so global instrument timbre
    # does not force every section of a solo-instrument piece into one cluster.
    centered_feat = block_feat - np.mean(block_feat, axis=1, keepdims=True)
    section_centered_vecs: List[np.ndarray] = []
    for idx in range(len(boundaries_blocks) - 1):
        b0 = boundaries_blocks[idx]
        b1 = boundaries_blocks[idx + 1]
        if b1 <= b0:
            continue
        c_vec = np.mean(centered_feat[:, b0:b1], axis=1)
        c_norm = float(np.linalg.norm(c_vec))
        section_centered_vecs.append(c_vec / max(c_norm, 1e-8))

    cluster_ids: List[str] = []
    cluster_protos: List[np.ndarray] = []
    for vec in section_centered_vecs:
        assigned = None
        best_sim = -1.0
        for c_idx, proto in enumerate(cluster_protos):
            sim = float(np.dot(vec, proto))
            if sim >= 0.55 and sim > best_sim:
                best_sim = sim
                assigned = c_idx
        if assigned is None:
            assigned = len(cluster_protos)
            cluster_protos.append(vec)
        cluster_ids.append(chr(65 + (assigned % 26)))

    cluster_counts: Dict[str, int] = {}
    for cid in cluster_ids:
        cluster_counts[cid] = cluster_counts.get(cid, 0) + 1

    med_energy = float(np.median(energies)) if energies else -25.0
    sections_out: List[Dict[str, Any]] = []
    n_sec = len(raw_sections)
    for idx, sec in enumerate(raw_sections):
        e_db = sec["meanEnergyDb"]
        cid = cluster_ids[idx]
        is_repeated = cluster_counts[cid] >= 2
        dur_s = (sec["endMs"] - sec["startMs"]) / 1000.0

        if duration_ms < 45_000:
            label = f"pattern_{cid}" if is_repeated else f"segment_{cid}"
            certainty = "acoustic_boundary_only"
            conf = round(sec["boundaryConfidence"] * 0.85, 4)
        else:
            # Conservative role hints only where positional + energy + repetition cues align
            if idx == 0 and e_db < med_energy - 2.0 and dur_s <= 35.0:
                label = f"intro_candidate_{cid}"
                certainty = "heuristic_role"
            elif idx == n_sec - 1 and e_db < med_energy - 2.0 and dur_s <= 40.0:
                label = f"outro_candidate_{cid}"
                certainty = "heuristic_role"
            elif is_repeated and e_db >= med_energy + 1.8:
                label = f"repeated_high_energy_{cid}"
                certainty = "heuristic_role"
            elif is_repeated:
                label = f"repeated_pattern_{cid}"
                certainty = "heuristic_role"
            elif e_db <= med_energy - 2.5:
                label = f"low_energy_contrast_{cid}"
                certainty = "low_confidence"
            else:
                label = f"acoustic_section_{cid}"
                certainty = "acoustic_boundary_only"
            conf = round(sec["boundaryConfidence"] * (0.90 if is_repeated else 0.78), 4)

        sections_out.append(
            {
                "sectionIndex": sec["sectionIndex"],
                "startMs": sec["startMs"],
                "endMs": sec["endMs"],
                "label": label,
                "labelCertainty": certainty,
                "confidence": conf,
                "meanEnergyDb": e_db,
                "dominantTexture": "high_intensity" if e_db >= med_energy + 1.8 else ("quiet_contrast" if e_db <= med_energy - 2.2 else "moderate_or_steady"),
            }
        )

    repeated_summary = [
        {"cluster": k, "occurrences": v} for k, v in cluster_counts.items() if v >= 2
    ]

    overall_struct_conf = round(
        float(np.clip(np.mean([s["confidence"] for s in sections_out]) if sections_out else 0.35, 0.30, 0.82)),
        4,
    )

    return {
        "status": "ok",
        "notes": (
            "Checkerboard SSM novelty segmentation with cross-section cosine clustering; "
            "preserves acoustic_boundary_only / heuristic_role uncertainty without claiming confirmed verse/chorus"
        ),
        "confidence": overall_struct_conf,
        "sections": sections_out,
        "repeatedClusters": repeated_summary,
    }
