"""Persistent MPE worker daemon using newline-delimited JSON over stdin/stdout.

Eliminates per-track 6s Python/librosa/numba cold import overhead across repeated For You analyses.
"""

from __future__ import annotations

import json
import sys
import traceback

from .pipeline import analyze_audio_to_ttmr


def main() -> int:
    # Signal readiness once imports & JIT setup are loaded
    sys.stdout.write(json.dumps({"ready": True}) + "\n")
    sys.stdout.flush()

    for raw_line in sys.stdin:
        line = raw_line.strip()
        if not line:
            continue
        req_id = None
        try:
            req = json.loads(line)
            req_id = req.get("id")
            if req.get("cmd") == "shutdown":
                sys.stdout.write(json.dumps({"id": req_id, "ok": True, "shutdown": True}) + "\n")
                sys.stdout.flush()
                return 0

            ttmr = analyze_audio_to_ttmr(
                audio_path=req["input"],
                canonical_track_key=req["trackKey"],
                track_id=req["trackId"],
                spotify_uri=req.get("spotifyUri"),
                title=req.get("title"),
                artist=req.get("artist"),
                source_type=req.get("sourceType", "local_authorized_file"),
                source_scope=req.get("sourceScope", "full_recording"),
                source_label=req.get("sourceLabel", "authorized_local_audio"),
                source_url=req.get("sourceUrl"),
                authorization_basis=req.get("authorizationBasis", "Authorized open/local audio for MPE analysis"),
                dense_sidecar_path=req.get("denseOut"),
                embedding_sidecar_path=req.get("embeddingOut"),
                revision=int(req.get("revision", 1)),
                supersedes_analysis_id=req.get("supersedes"),
            )
            sys.stdout.write(json.dumps({"id": req_id, "ok": True, "ttmr": ttmr}, ensure_ascii=False) + "\n")
            sys.stdout.flush()
        except Exception as exc:
            sys.stdout.write(
                json.dumps(
                    {
                        "id": req_id,
                        "ok": False,
                        "error": str(exc),
                        "traceback": traceback.format_exc()[-600:],
                    },
                    ensure_ascii=False,
                )
                + "\n"
            )
            sys.stdout.flush()

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
