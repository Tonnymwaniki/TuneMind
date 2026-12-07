"""MPE v1 Pipeline Orchestrator & CLI entrypoint (Phase 3-10 optimized)."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import time
import uuid
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

import librosa
import numpy as np
from scipy.signal import butter, sosfiltfilt

from . import MPE_ENGINE_VERSION
from .acoustics import MODULE_META as ACOUSTICS_META, extract_acoustics
from .audio_loader import TARGET_SR, load_authorized_audio
from .embeddings import extract_learned_embeddings
from .energy_dynamics import MODULE_META as ENERGY_META, extract_energy_dynamics
from .harmony import MODULE_META as HARMONY_META, extract_harmony
from .instrumentation import MODULE_META as INSTR_META, extract_instrumentation
from .melody import MODULE_META as MELODY_META, extract_melody
from .rhythm import MODULE_META as RHYTHM_META, extract_rhythm
from .structure import MODULE_META as STRUCTURE_META, extract_structure
from .vocals import MODULE_META as VOCALS_META, extract_vocals


HOP_LENGTH = 1024
FRAME_HOP_MS = 500
WINDOW_MS = 1000

_HP_SOS = butter(4, 125.0, btype="highpass", fs=TARGET_SR, output="sos")


def _write_dense_streams(
    dense_path: Optional[str],
    arrays: List[tuple[str, np.ndarray, float]],
) -> Dict[str, Any]:
    if not dense_path or not arrays:
        return {
            "binarySidecarPath": None,
            "binaryByteSize": None,
            "streams": [],
        }

    os.makedirs(os.path.dirname(os.path.abspath(dense_path)), exist_ok=True)
    descriptors: List[Dict[str, Any]] = []
    offset = 0
    with open(dense_path, "wb") as f:
        for name, arr, hop_ms in arrays:
            f32 = np.ascontiguousarray(arr, dtype=np.float32)
            raw = f32.tobytes()
            f.write(raw)
            descriptors.append(
                {
                    "name": name,
                    "dtype": "float32",
                    "shape": [int(x) for x in f32.shape],
                    "hopMs": round(float(hop_ms), 4),
                    "byteOffset": offset,
                    "byteLength": len(raw),
                }
            )
            offset += len(raw)

    return {
        "binarySidecarPath": dense_path,
        "binaryByteSize": offset,
        "streams": descriptors,
    }


def analyze_audio_to_ttmr(
    audio_path: str,
    canonical_track_key: str,
    track_id: str,
    spotify_uri: Optional[str] = None,
    title: Optional[str] = None,
    artist: Optional[str] = None,
    source_type: str = "local_authorized_file",
    source_scope: str = "full_recording",
    source_label: str = "authorized_local_audio",
    source_url: Optional[str] = None,
    authorization_basis: str = "User or open-catalog authorized audio sample",
    dense_sidecar_path: Optional[str] = None,
    embedding_sidecar_path: Optional[str] = None,
    revision: int = 1,
    supersedes_analysis_id: Optional[str] = None,
) -> Dict[str, Any]:
    t_start = time.perf_counter()
    warnings: List[str] = []

    loaded = load_authorized_audio(audio_path, target_sr=TARGET_SR)
    y = loaded.samples
    sr = loaded.sample_rate
    duration_ms = loaded.duration_ms
    duration_sec = duration_ms / 1000.0

    # Shared STFT + fast STFT-domain HPSS (eliminates slow istft + 5 redundant STFTs)
    S_full = np.abs(librosa.stft(y, n_fft=2048, hop_length=HOP_LENGTH)).astype(np.float32)
    S_harm, S_perc = librosa.decompose.hpss(S_full, kernel_size=(15, 15))
    freqs = librosa.fft_frequencies(sr=sr, n_fft=2048)

    rms_raw = librosa.feature.rms(S=S_full, frame_length=2048, hop_length=HOP_LENGTH)[0]
    rms_db_raw = 20.0 * np.log10(np.maximum(rms_raw, 1e-8))

    # Shared MFCC on harmonic component (for vocal articulation)
    mfcc_harm = librosa.feature.mfcc(S=librosa.power_to_db(S_harm ** 2 + 1e-10), sr=sr, n_mfcc=13)

    # Single shared YIN pitch track on 125 Hz high-passed audio (suppresses <125 Hz bass roots)
    if y.size >= 4096 and float(np.max(np.abs(y))) >= 1e-5:
        y_hp = sosfiltfilt(_HP_SOS, y).astype(np.float32)
        f0_mel = librosa.yin(
            y_hp,
            fmin=95.0,
            fmax=1150.0,
            sr=sr,
            frame_length=2048,
            hop_length=HOP_LENGTH,
        )
        f0_times_sec = librosa.times_like(f0_mel, sr=sr, hop_length=HOP_LENGTH)
    else:
        f0_mel = np.array([], dtype=np.float32)
        f0_times_sec = np.array([], dtype=np.float32)

    # Timeline grid at FRAME_HOP_MS (500ms) preserving exact [0, duration_ms] timestamps
    n_frames = max(1, int(np.ceil(duration_ms / float(FRAME_HOP_MS))))
    frame_times_ms = np.arange(n_frames, dtype=np.int64) * FRAME_HOP_MS

    # Run specialized extractors on shared spectral/pitch primitives
    acoustics_res = extract_acoustics(
        S_full=S_full, freqs=freqs, sr=sr, hop_length=HOP_LENGTH, frame_times_ms=frame_times_ms, frame_hop_ms=FRAME_HOP_MS
    )
    instr_res = extract_instrumentation(
        S_full=S_full,
        S_harm=S_harm,
        S_perc=S_perc,
        freqs=freqs,
        centroid=acoustics_res["centroidFrames"],
        sr=sr,
        hop_length=HOP_LENGTH,
        frame_times_ms=frame_times_ms,
        frame_hop_ms=FRAME_HOP_MS,
    )
    perc_ratio_global = instr_res["global"]["percussiveEnergyRatio"] or 0.0
    rhythm_res = extract_rhythm(
        S_full=S_full,
        percussive_ratio=float(perc_ratio_global),
        sr=sr,
        hop_length=HOP_LENGTH,
        duration_sec=duration_sec,
        frame_times_ms=frame_times_ms,
        frame_hop_ms=FRAME_HOP_MS,
    )
    vocals_res = extract_vocals(
        S_full=S_full,
        S_harm=S_harm,
        freqs=freqs,
        rms_db=rms_db_raw,
        f0_mel=f0_mel,
        f0_times_sec=f0_times_sec,
        mfcc_harm=mfcc_harm,
        sr=sr,
        hop_length=HOP_LENGTH,
        frame_times_ms=frame_times_ms,
        frame_hop_ms=FRAME_HOP_MS,
    )
    melody_res = extract_melody(
        S_harm=S_harm,
        freqs=freqs,
        rms_db=rms_db_raw,
        f0_mel=f0_mel,
        f0_times_sec=f0_times_sec,
        sr=sr,
        hop_length=HOP_LENGTH,
        frame_times_ms=frame_times_ms,
        frame_hop_ms=FRAME_HOP_MS,
    )
    harmony_res = extract_harmony(
        S_harm=S_harm,
        rms_db=rms_db_raw,
        sr=sr,
        hop_length=HOP_LENGTH,
        duration_sec=duration_sec,
        frame_times_ms=frame_times_ms,
        frame_hop_ms=FRAME_HOP_MS,
    )
    energy_res = extract_energy_dynamics(
        y=y,
        rms_db=rms_db_raw,
        sr=sr,
        hop_length=HOP_LENGTH,
        frame_times_ms=frame_times_ms,
        frame_hop_ms=FRAME_HOP_MS,
    )

    mfcc_dense = acoustics_res.get("dense", {}).get("mfcc")
    chroma_dense = harmony_res.get("chromaMatrix")
    if mfcc_dense is not None and chroma_dense is not None:
        structure_res = extract_structure(
            mfcc=mfcc_dense,
            chroma=chroma_dense,
            rms_db_frames=rms_db_raw,
            sr=sr,
            hop_length=HOP_LENGTH,
            duration_ms=duration_ms,
        )
    else:
        structure_res = {
            "status": "partial",
            "notes": "Skipped structure segmentation due to missing MFCC or chroma matrices",
            "confidence": 0.1,
            "sections": [],
            "repeatedClusters": [],
        }

    emb_res = extract_learned_embeddings(y, sr, sidecar_output_path=embedding_sidecar_path)

    # Assemble time-aligned frames
    frames_out: List[Dict[str, Any]] = []
    for i, t_ms_raw in enumerate(frame_times_ms):
        t_ms = int(t_ms_raw)
        end_ms = min(duration_ms, t_ms + FRAME_HOP_MS)
        r_f = rhythm_res["perFrame"][i] if i < len(rhythm_res["perFrame"]) else {}
        v_f = vocals_res["perFrame"][i] if i < len(vocals_res["perFrame"]) else {}
        m_f = melody_res["perFrame"][i] if i < len(melody_res["perFrame"]) else {}
        h_f = harmony_res["perFrame"][i] if i < len(harmony_res["perFrame"]) else {}
        in_f = instr_res["perFrame"][i] if i < len(instr_res["perFrame"]) else {}
        e_f = energy_res["perFrame"][i] if i < len(energy_res["perFrame"]) else {}
        a_f = acoustics_res["perFrame"][i] if i < len(acoustics_res["perFrame"]) else {}

        frames_out.append(
            {
                "timeMs": t_ms,
                "endTimeMs": end_ms,
                "rmsDb": e_f.get("rmsDb"),
                "energyNorm": e_f.get("energyNorm"),
                "onsetDensityPerSec": r_f.get("onsetDensityPerSec"),
                "localBpm": r_f.get("localBpm"),
                "vocalActivityProb": v_f.get("vocalActivityProb"),
                "vocalPitchHz": v_f.get("vocalPitchHz"),
                "melodicPitchHz": m_f.get("melodicPitchHz"),
                "melodicContourSlope": m_f.get("melodicContourSlope"),
                "spectralCentroidHz": a_f.get("spectralCentroidHz"),
                "spectralRolloffHz": a_f.get("spectralRolloffHz"),
                "spectralFlux": a_f.get("spectralFlux"),
                "percussiveRatio": in_f.get("percussiveRatio"),
                "dominantChord": h_f.get("dominantChord"),
                "chordConfidence": h_f.get("chordConfidence"),
            }
        )

    dense_hop_ms = (HOP_LENGTH / float(sr)) * 1000.0
    dense_arrays: List[tuple[str, np.ndarray, float]] = []
    if mfcc_dense is not None:
        dense_arrays.append(("mfcc_13xT", mfcc_dense, dense_hop_ms))
    if chroma_dense is not None:
        dense_arrays.append(("chroma_stft_12xT", chroma_dense, dense_hop_ms))
    flux_dense = acoustics_res.get("dense", {}).get("spectralFlux")
    if flux_dense is not None:
        dense_arrays.append(("spectral_flux_1xT", flux_dense, dense_hop_ms))

    dense_meta = _write_dense_streams(dense_sidecar_path, dense_arrays)

    module_entries = {
        "rhythm": {**RHYTHM_META, "status": rhythm_res["status"], "notes": rhythm_res.get("notes")},
        "vocals": {**VOCALS_META, "status": vocals_res["status"], "notes": vocals_res.get("notes")},
        "melody": {**MELODY_META, "status": melody_res["status"], "notes": melody_res.get("notes")},
        "harmony": {**HARMONY_META, "status": harmony_res["status"], "notes": harmony_res.get("notes")},
        "instrumentation": {**INSTR_META, "status": instr_res["status"], "notes": instr_res.get("notes")},
        "energy_dynamics": {**ENERGY_META, "status": energy_res["status"], "notes": energy_res.get("notes")},
        "structure": {**STRUCTURE_META, "status": structure_res["status"], "notes": structure_res.get("notes")},
        "acoustics": {**ACOUSTICS_META, "status": acoustics_res["status"], "notes": acoustics_res.get("notes")},
        "learned_embeddings": emb_res["moduleStatus"],
    }

    for mod_name, info in module_entries.items():
        if info["status"] in ("partial", "failed") and info.get("notes"):
            warnings.append(f"{mod_name}: {info['notes']}")

    if source_scope == "preview_clip":
        warnings.append("Analyzed authorized preview clip rather than full recording duration.")

    domain_confs = {
        "rhythm": rhythm_res["confidence"],
        "vocals": vocals_res["confidence"],
        "melody": melody_res["confidence"],
        "harmony": harmony_res["confidence"],
        "instrumentation": instr_res["confidence"],
        "energy_dynamics": energy_res["confidence"],
        "structure": structure_res["confidence"],
        "acoustics": acoustics_res["confidence"],
    }
    valid_confs = [float(v) for v in domain_confs.values() if v is not None]
    overall_conf = round(float(np.mean(valid_confs)), 4) if valid_confs else None

    core_partial = any(
        module_entries[k]["status"] != "ok"
        for k in ("rhythm", "harmony", "energy_dynamics", "acoustics")
    )
    analysis_state = "partial" if core_partial else "complete"

    source_url_hash = hashlib.sha256(source_url.encode("utf-8")).hexdigest()[:16] if source_url else None
    processing_ms = round((time.perf_counter() - t_start) * 1000.0, 2)

    return {
        "schemaVersion": "tunemind.ttmr/v0.1",
        "analysisId": f"ttmr_{uuid.uuid4().hex[:16]}",
        "revision": revision,
        "supersedesAnalysisId": supersedes_analysis_id,
        "createdAtIso": datetime.now(timezone.utc).isoformat(),
        "processingDurationMs": processing_ms,
        "recordingIdentity": {
            "canonicalTrackKey": canonical_track_key,
            "trackId": track_id,
            "spotifyUri": spotify_uri,
            "title": title,
            "artist": artist,
            "fingerprintSha256": loaded.file_sha256,
            "pcmFingerprintSha256": loaded.pcm_sha256,
            "durationMs": duration_ms,
            "analyzedDurationMs": duration_ms,
        },
        "provenance": {
            "sourceType": source_type,
            "sourceScope": source_scope,
            "sourceLabel": source_label,
            "sourceUrlHash": source_url_hash,
            "authorized": True,
            "authorizationBasis": authorization_basis,
            "acquiredAtIso": datetime.now(timezone.utc).isoformat(),
            "audioRetainedPermanently": False,
        },
        "audioFormat": {
            "analysisSampleRateHz": sr,
            "originalSampleRateHz": loaded.original_sample_rate,
            "analysisChannels": 1,
            "originalChannels": loaded.original_channels,
            "codec": loaded.codec,
            "byteSize": loaded.byte_size,
        },
        "analysisStatus": {
            "state": analysis_state,
            "failureReason": None,
            "warnings": warnings,
        },
        "extractorVersions": {
            "engineVersion": MPE_ENGINE_VERSION,
            "modules": module_entries,
        },
        "quality": {
            "overallConfidence": overall_conf,
            "clippingRatio": loaded.clipping_ratio,
            "silenceRatio": loaded.silence_ratio,
            "estimatedSnrDb": loaded.estimated_snr_db,
            "domainConfidences": domain_confs,
        },
        "globalFeatures": {
            "rhythm": rhythm_res["global"],
            "vocals": vocals_res["global"],
            "melody": melody_res["global"],
            "harmony": harmony_res["global"],
            "instrumentation": instr_res["global"],
            "energy": energy_res["global"],
            "acoustics": acoustics_res["global"],
        },
        "temporalMeasurements": {
            "frameHopMs": FRAME_HOP_MS,
            "windowMs": WINDOW_MS,
            "frames": frames_out,
            "denseStreams": dense_meta,
        },
        "musicalEvents": {
            "beatsMs": rhythm_res["beatsMs"],
            "onsetsMs": rhythm_res["onsetsMs"],
            "vocalSegments": vocals_res["vocalSegments"],
            "chordChanges": harmony_res["chordChanges"],
            "energyTransitions": energy_res["energyTransitions"],
            "rhythmicChanges": rhythm_res["rhythmicChanges"],
        },
        "structuralSections": structure_res["sections"],
        "learnedEmbeddings": emb_res["learnedEmbeddings"],
        "extensions": {
            "syncopationIndex": rhythm_res.get("syncopationIndex"),
            "vocalUncertainRatio": vocals_res.get("uncertainRatio"),
            "repeatedSectionClusters": structure_res.get("repeatedClusters", []),
            "instrumentationFrames": instr_res.get("timbralFrames", []),
        },
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="TuneMind MPE v1 Audio Analyzer")
    parser.add_argument("--input", required=True, help="Path to authorized audio file")
    parser.add_argument("--track-key", required=True)
    parser.add_argument("--track-id", required=True)
    parser.add_argument("--spotify-uri", default=None)
    parser.add_argument("--title", default=None)
    parser.add_argument("--artist", default=None)
    parser.add_argument("--source-type", default="local_authorized_file")
    parser.add_argument("--source-scope", default="full_recording")
    parser.add_argument("--source-label", default="authorized_local_audio")
    parser.add_argument("--source-url", default=None)
    parser.add_argument("--authorization-basis", default="Authorized open/local audio for MPE analysis")
    parser.add_argument("--dense-out", default=None)
    parser.add_argument("--embedding-out", default=None)
    parser.add_argument("--revision", type=int, default=1)
    parser.add_argument("--supersedes", default=None)
    parser.add_argument("--json-out", default=None, help="Optional output file; otherwise writes stdout")
    args = parser.parse_args()

    ttmr = analyze_audio_to_ttmr(
        audio_path=args.input,
        canonical_track_key=args.track_key,
        track_id=args.track_id,
        spotify_uri=args.spotify_uri,
        title=args.title,
        artist=args.artist,
        source_type=args.source_type,
        source_scope=args.source_scope,
        source_label=args.source_label,
        source_url=args.source_url,
        authorization_basis=args.authorization_basis,
        dense_sidecar_path=args.dense_out,
        embedding_sidecar_path=args.embedding_out,
        revision=args.revision,
        supersedes_analysis_id=args.supersedes,
    )

    payload = json.dumps(ttmr, ensure_ascii=False)
    if args.json_out:
        os.makedirs(os.path.dirname(os.path.abspath(args.json_out)), exist_ok=True)
        with open(args.json_out, "w", encoding="utf-8") as f:
            f.write(payload)
    else:
        sys.stdout.write(payload)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
