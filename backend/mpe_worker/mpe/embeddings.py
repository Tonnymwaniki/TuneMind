"""Learned musical representation extractor (MERT evaluation & optional adapter).

MPE v1 evaluates MERT (m-a-p/MERT-v1-95M):
- Requires PyTorch + transformers + nnAudio + ~380 MB model weights + trust_remote_code=True.
- Deferred by default on low-RAM / CPU-only hosts; NEVER fabricates fake embeddings.
"""

from __future__ import annotations

import importlib.util
import os
from typing import Any, Dict

import numpy as np


MODULE_META = {
    "name": "learned_embeddings",
    "version": "1.0.0",
    "library": "m-a-p/MERT-v1-95M (optional)",
}


def extract_learned_embeddings(
    y: np.ndarray,
    sr: int,
    sidecar_output_path: str | None = None,
) -> Dict[str, Any]:
    enable_mert = os.environ.get("MPE_ENABLE_MERT", "0").strip() == "1"
    has_torch = importlib.util.find_spec("torch") is not None
    has_transformers = importlib.util.find_spec("transformers") is not None

    if not enable_mert or not has_torch or not has_transformers:
        return {
            "moduleStatus": {
                **MODULE_META,
                "status": "unavailable",
                "notes": (
                    "MERT-v1-95M deferred in MPE v1 default runtime "
                    "(requires torch+transformers+nnAudio and ~380MB weights; set MPE_ENABLE_MERT=1 when provisioned)"
                ),
            },
            "learnedEmbeddings": {
                "status": "deferred_not_provisioned",
                "modelId": "m-a-p/MERT-v1-95M",
                "modelVersion": None,
                "dimensions": None,
                "segmentHopMs": None,
                "binarySidecarPath": None,
                "binaryByteSize": None,
                "notes": (
                    "Evaluated for MPE v1: deferred on CPU/2.4GB-avail-RAM host to prevent memory pressure. "
                    "Explicit MIR modules provide full temporal perception without fake embeddings."
                ),
            },
        }

    # Optional path if MERT is explicitly provisioned & enabled
    try:
        import torch
        from transformers import AutoModel, Wav2Vec2FeatureExtractor

        model_name = os.environ.get("MPE_MERT_MODEL_ID", "m-a-p/MERT-v1-95M")
        processor = Wav2Vec2FeatureExtractor.from_pretrained(model_name, trust_remote_code=True)
        model = AutoModel.from_pretrained(model_name, trust_remote_code=True)
        model.eval()

        target_mert_sr = int(getattr(processor, "sampling_rate", 24000))
        if sr != target_mert_sr:
            import librosa

            y_mert = librosa.resample(y, orig_sr=sr, target_sr=target_mert_sr)
        else:
            y_mert = y

        seg_samples = target_mert_sr * 5
        hop_samples = target_mert_sr * 5
        seg_vecs = []
        with torch.no_grad():
            for start in range(0, max(1, y_mert.size), hop_samples):
                chunk = y_mert[start : start + seg_samples]
                if chunk.size < target_mert_sr:
                    break
                inputs = processor(chunk, sampling_rate=target_mert_sr, return_tensors="pt")
                outputs = model(**inputs, output_hidden_states=True)
                # Mean pool last layer across time
                emb = outputs.last_hidden_state.mean(dim=1).squeeze(0).cpu().numpy().astype(np.float32)
                seg_vecs.append(emb)

        if not seg_vecs:
            raise RuntimeError("Audio shorter than 1s MERT segment window")

        mat = np.vstack(seg_vecs).astype(np.float32)
        byte_size = int(mat.nbytes)
        saved_path = None
        if sidecar_output_path:
            os.makedirs(os.path.dirname(sidecar_output_path), exist_ok=True)
            mat.tofile(sidecar_output_path)
            saved_path = sidecar_output_path

        return {
            "moduleStatus": {
                **MODULE_META,
                "status": "ok",
                "notes": f"Extracted {mat.shape[0]} segment embeddings of dim {mat.shape[1]}",
            },
            "learnedEmbeddings": {
                "status": "available",
                "modelId": model_name,
                "modelVersion": "v1",
                "dimensions": int(mat.shape[1]),
                "segmentHopMs": 5000,
                "binarySidecarPath": saved_path,
                "binaryByteSize": byte_size,
                "notes": "5-second segment mean-pooled last hidden state embeddings",
            },
        }
    except Exception as exc:
        return {
            "moduleStatus": {
                **MODULE_META,
                "status": "failed",
                "notes": f"MERT extraction failed: {exc}",
            },
            "learnedEmbeddings": {
                "status": "failed",
                "modelId": "m-a-p/MERT-v1-95M",
                "modelVersion": None,
                "dimensions": None,
                "segmentHopMs": None,
                "binarySidecarPath": None,
                "binaryByteSize": None,
                "notes": f"MERT invocation failed cleanly without fabricating vectors: {exc}",
            },
        }
