"""
TuneMind MPE Supabase Worker & Seeder (mpe-v1.1.0)

Runs outside Render Free (on your workstation, CI, or a Docker worker host)
and bridges authorized audio analysis to Supabase Postgres:

1. `--seed-curated`:
   Resolves public iTunes/Audius audio for `CURATED_GLOBAL_DISCOVERY_BANK_RAW`
   tracks in SelfLearningDiscoveryEngine.ts and populates `mpe_track_representations`.
2. `--once` or `--loop`:
   Polls `mpe_analysis_queue` for pending For You history & candidate tracks,
   downloads transient authorized audio, runs `mpe-v1.1.0` extraction,
   deletes temporary audio immediately, and writes compact summaries + TTMR globals
   to `mpe_track_representations`.
"""

import argparse
import ipaddress
import json
import os
import re
import socket
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Dict, List, Optional, Tuple

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
BACKEND_DIR = os.path.abspath(os.path.join(SCRIPT_DIR, ".."))
DISCOVERY_TS_PATH = os.path.join(
    BACKEND_DIR, "src", "domain", "recommendation", "SelfLearningDiscoveryEngine.ts"
)
ENV_PATH = os.path.join(BACKEND_DIR, ".env")
MAX_AUDIO_BYTES = 25 * 1024 * 1024


def load_env_fallback() -> None:
    if os.path.isfile(ENV_PATH):
        with open(ENV_PATH, "r", encoding="utf-8") as f:
            for line in f:
                s = line.strip()
                if not s or s.startswith("#") or "=" not in s:
                    continue
                k, v = s.split("=", 1)
                k = k.strip()
                v = v.strip().strip('"').strip("'")
                if k and k not in os.environ:
                    os.environ[k] = v


def build_normalized_match_key(title: str, artist: str) -> str:
    clean_title = (title or "").strip().lower()
    clean_title = re.sub(r"\s*\([^)]*\)", "", clean_title)
    clean_title = re.sub(r"\s*\[[^\]]*\]", "", clean_title)
    clean_title = re.sub(
        r"\s+-\s+(remaster(ed)?|radio edit|single version|live|deluxe|acoustic|explicit|clean).*$",
        "",
        clean_title,
        flags=re.IGNORECASE,
    )
    clean_title = re.sub(r"[^a-z0-9]+", " ", clean_title).strip()

    raw_primary = re.split(r"\s*(?:,|&|feat\.?|ft\.?|\bx\b)\s*", (artist or "").strip().lower())[0]
    clean_artist = re.sub(r"[^a-z0-9]+", " ", raw_primary).strip()
    final_artist = clean_artist if clean_artist and clean_artist != "unknown artist" else ""
    return f"{clean_title}|{final_artist}"


def is_safe_public_url(url: str) -> bool:
    try:
        parsed = urllib.parse.urlparse(url)
        if parsed.scheme not in ("https", "http") or not parsed.hostname:
            return False
        host = parsed.hostname.lower()
        if host in ("localhost", "127.0.0.1", "::1", "0.0.0.0"):
            return False
        try:
            ip = ipaddress.ip_address(host)
            if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_reserved:
                return False
        except ValueError:
            infos = socket.getaddrinfo(host, None)
            for info in infos:
                addr = info[4][0]
                ip = ipaddress.ip_address(addr)
                if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_reserved:
                    return False
        return True
    except Exception:
        return False


class SupabaseRestClient:
    def __init__(self, url: str, service_key: str) -> None:
        self.base_url = url.rstrip("/")
        self.key = service_key

    def _request(
        self,
        method: str,
        path_and_query: str,
        body: Optional[Any] = None,
        prefer: Optional[str] = None,
    ) -> Tuple[int, Any]:
        req_url = f"{self.base_url}/rest/v1/{path_and_query.lstrip('/')}"
        headers = {
            "apikey": self.key,
            "Authorization": f"Bearer {self.key}",
            "Content-Type": "application/json",
            "Accept": "application/json",
        }
        if prefer:
            headers["Prefer"] = prefer
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(req_url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=20) as resp:
                raw = resp.read().decode("utf-8")
                return resp.status, (json.loads(raw) if raw.strip() else None)
        except urllib.error.HTTPError as e:
            err_body = e.read().decode("utf-8", errors="replace")
            raise RuntimeError(f"Supabase {method} {path_and_query} -> {e.code}: {err_body}") from e

    def fetch_existing_keys(self, keys: List[str]) -> set:
        existing = set()
        for i in range(0, len(keys), 50):
            chunk = keys[i : i + 50]
            in_list = ",".join(f'"{k}"' for k in chunk)
            q = f"mpe_track_representations?select=canonical_track_key&canonical_track_key=in.({urllib.parse.quote(in_list)})"
            _, rows = self._request("GET", q)
            if isinstance(rows, list):
                for r in rows:
                    existing.add(str(r.get("canonical_track_key", "")).lower())
        return existing

    def fetch_pending_queue(self, limit: int = 5) -> List[Dict[str, Any]]:
        q = (
            "mpe_analysis_queue?select=*&status=eq.pending"
            f"&order=priority.desc,updated_at.asc&limit={int(limit)}"
        )
        _, rows = self._request("GET", q)
        return rows if isinstance(rows, list) else []

    def update_queue_status(
        self, canonical_key: str, status: str, attempts: Optional[int] = None, last_error: Optional[str] = None
    ) -> None:
        payload: Dict[str, Any] = {
            "status": status,
            "updated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        }
        if attempts is not None:
            payload["attempts"] = attempts
        if last_error is not None:
            payload["last_error"] = last_error[:500]
        q = f"mpe_analysis_queue?canonical_track_key=eq.{urllib.parse.quote(canonical_key)}"
        self._request("PATCH", q, body=payload)

    def upsert_representation(self, ttmr: Dict[str, Any]) -> None:
        ri = ttmr["recordingIdentity"]
        gf = ttmr["globalFeatures"]
        qual = ttmr["quality"]
        prov = ttmr["provenance"]
        summary = {
            "analysisId": ttmr["analysisId"],
            "schemaVersion": ttmr["schemaVersion"],
            "sourceScope": prov["sourceScope"],
            "primaryBpm": gf["rhythm"]["primaryBpm"],
            "primaryBpmConfidence": gf["rhythm"]["primaryBpmConfidence"],
            "estimatedKey": gf["harmony"]["estimatedKey"],
            "estimatedScale": gf["harmony"]["estimatedScale"],
            "keyConfidence": gf["harmony"]["keyConfidence"],
            "vocalPresenceRatio": gf["vocals"]["vocalPresenceRatio"],
            "percussiveEnergyRatio": gf["instrumentation"]["percussiveEnergyRatio"],
            "timbralBrightness": gf["instrumentation"]["timbralBrightness"],
            "dynamicRangeDb": gf["energy"]["dynamicRangeDb"],
            "meanRmsDb": gf["energy"]["meanRmsDb"],
            "spectralCentroidHzMean": gf["acoustics"]["spectralCentroidHzMean"],
            "sectionCount": len(ttmr.get("structuralSections", [])),
            "overallConfidence": qual.get("overallConfidence"),
        }
        compact_global = {
            "analysisId": ttmr["analysisId"],
            "revision": ttmr["revision"],
            "schemaVersion": ttmr["schemaVersion"],
            "createdAtIso": ttmr["createdAtIso"],
            "recordingIdentity": ri,
            "provenance": {
                "sourceType": prov["sourceType"],
                "sourceScope": prov["sourceScope"],
                "sourceLabel": prov["sourceLabel"],
                "authorized": prov["authorized"],
                "audioRetainedPermanently": False,
            },
            "analysisStatus": ttmr["analysisStatus"],
            "extractorVersions": {"engineVersion": ttmr["extractorVersions"]["engineVersion"]},
            "quality": qual,
            "globalFeatures": gf,
            "structuralSections": ttmr.get("structuralSections", []),
            "extensions": {
                "syncopationIndex": ttmr.get("extensions", {}).get("syncopationIndex"),
                "vocalUncertainRatio": ttmr.get("extensions", {}).get("vocalUncertainRatio"),
                "repeatedSectionClusters": ttmr.get("extensions", {}).get("repeatedSectionClusters", []),
            },
        }
        row = {
            "canonical_track_key": ri["canonicalTrackKey"],
            "track_id": ri.get("trackId"),
            "spotify_uri": ri.get("spotifyUri"),
            "title": ri.get("title") or ri["canonicalTrackKey"],
            "artist": ri.get("artist") or "Unknown Artist",
            "engine_version": ttmr["extractorVersions"]["engineVersion"],
            "schema_version": ttmr["schemaVersion"],
            "source_scope": prov["sourceScope"],
            "source_type": prov["sourceType"],
            "duration_ms": ri.get("durationMs"),
            "overall_confidence": qual.get("overallConfidence"),
            "summary_json": summary,
            "ttmr_global_json": compact_global,
            "updated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        }
        self._request(
            "POST",
            "mpe_track_representations?on_conflict=canonical_track_key",
            body=row,
            prefer="resolution=merge-duplicates",
        )


def download_temp_audio(url: str) -> Tuple[str, str]:
    if not is_safe_public_url(url):
        raise ValueError(f"Blocked non-public URL: {url}")
    req = urllib.request.Request(url, headers={"User-Agent": "TuneMind-MPE/1.1"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        ct = (resp.headers.get("Content-Type") or "").lower()
        ext = ".m4a" if ("mp4" in ct or "m4a" in ct or url.lower().endswith(".m4a")) else ".mp3"
        if "wav" in ct:
            ext = ".wav"
        data = resp.read(MAX_AUDIO_BYTES + 1)
        if len(data) > MAX_AUDIO_BYTES:
            raise ValueError("Downloaded audio exceeds 25 MB limit")
        fd, tmp_path = tempfile.mkstemp(prefix="tunemind_mpe_", suffix=ext)
        os.close(fd)
        with open(tmp_path, "wb") as f:
            f.write(data)
        return tmp_path, ct


def _strict_track_match(q_title: str, q_artist: str, cand_title: str, cand_artist: str) -> bool:
    t_clean, a_clean = build_normalized_match_key(q_title, q_artist).split("|")
    rt_t, rt_a = build_normalized_match_key(cand_title, cand_artist).split("|")
    if not t_clean or not rt_t:
        return False
    title_ok = t_clean in rt_t or rt_t in t_clean
    artist_ok = (not a_clean) or (a_clean in rt_a or rt_a in a_clean)
    return title_ok and artist_ok


def resolve_authorized_preview(title: str, artist: str) -> Optional[str]:
    for country in ("US", "KE", "NG", "ZA"):
        q = urllib.parse.urlencode({"term": f"{title} {artist}", "media": "music", "country": country, "limit": 6})
        url = f"https://itunes.apple.com/search?{q}"
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "TuneMind-MPE/1.1"})
            with urllib.request.urlopen(req, timeout=10) as resp:
                payload = json.loads(resp.read().decode("utf-8"))
            for res in payload.get("results", []):
                if _strict_track_match(title, artist, res.get("trackName", ""), res.get("artistName", "")):
                    prev = res.get("previewUrl")
                    if prev:
                        return str(prev)
        except Exception:
            pass

    # Fallback: Deezer public catalog 30s MP3 preview (strong African/global coverage)
    try:
        dq = urllib.parse.urlencode({"q": f"{title} {artist}", "limit": 6})
        durl = f"https://api.deezer.com/search?{dq}"
        req = urllib.request.Request(durl, headers={"User-Agent": "TuneMind-MPE/1.1"})
        with urllib.request.urlopen(req, timeout=10) as resp:
            dpayload = json.loads(resp.read().decode("utf-8"))
        for res in dpayload.get("data", []):
            art = (res.get("artist") or {}).get("name", "")
            if _strict_track_match(title, artist, res.get("title", ""), art):
                prev = res.get("preview")
                if prev:
                    return str(prev)
    except Exception:
        pass
    return None


def parse_curated_bank_entries() -> List[Dict[str, str]]:
    if not os.path.isfile(DISCOVERY_TS_PATH):
        return []
    with open(DISCOVERY_TS_PATH, "r", encoding="utf-8") as f:
        src = f.read()
    m = re.search(
        r"const CURATED_GLOBAL_DISCOVERY_BANK_RAW[\s\S]*?=\s*\[([\s\S]*?)\];",
        src,
    )
    if not m:
        return []
    block = m.group(1)
    entries = []
    for line in block.splitlines():
        tm = re.search(r"title:\s*'((?:\\'|[^'])*)'", line)
        am = re.search(r"artist:\s*'((?:\\'|[^'])*)'", line)
        if tm and am:
            entries.append(
                {
                    "title": tm.group(1).replace("\\'", "'"),
                    "artist": am.group(1).replace("\\'", "'"),
                }
            )
    return entries


def analyze_and_store(
    client: SupabaseRestClient,
    canonical_key: str,
    title: str,
    artist: str,
    url: str,
    source_type: str,
    source_scope: str,
    track_id: Optional[str] = None,
) -> bool:
    sys.path.insert(0, SCRIPT_DIR)
    from mpe.pipeline import analyze_audio_to_ttmr

    tmp_path = None
    try:
        tmp_path, _ = download_temp_audio(url)
        ttmr = analyze_audio_to_ttmr(
            audio_path=tmp_path,
            canonical_track_key=canonical_key,
            track_id=track_id or f"disc:{canonical_key}",
            title=title,
            artist=artist,
            source_type=source_type,
            source_scope=source_scope,
            source_label="Authorized Catalog Stream" if source_type == "audius_stream" else "iTunes Preview",
            source_url=url,
            authorization_basis="TuneMind external worker authorized catalog retrieval",
        )
        client.upsert_representation(ttmr)
        gf = ttmr["globalFeatures"]
        print(
            f"[OK] {title} — {artist} ({canonical_key}) | BPM={gf['rhythm']['primaryBpm']} | "
            f"Voc={gf['vocals']['vocalPresenceRatio']} | Key={gf['harmony']['estimatedKey']} {gf['harmony']['estimatedScale']}",
            flush=True,
        )
        return True
    finally:
        if tmp_path and os.path.isfile(tmp_path):
            try:
                os.remove(tmp_path)
            except OSError:
                pass


def process_pending_queue(client: SupabaseRestClient, limit: int = 5) -> int:
    jobs = client.fetch_pending_queue(limit=limit)
    processed = 0
    for job in jobs:
        key = str(job["canonical_track_key"])
        attempts = int(job.get("attempts") or 0) + 1
        client.update_queue_status(key, "processing", attempts=attempts)
        url = job.get("audius_stream_url") or job.get("preview_url")
        if not url:
            client.update_queue_status(key, "unavailable", attempts=attempts, last_error="No authorized stream/preview URL")
            continue
        source_type = "audius_stream" if job.get("audius_stream_url") else "itunes_preview_30s"
        source_scope = "full_recording" if source_type == "audius_stream" else "preview_clip"
        try:
            ok = analyze_and_store(
                client=client,
                canonical_key=key,
                title=str(job.get("title") or key),
                artist=str(job.get("artist") or "Unknown Artist"),
                url=str(url),
                source_type=source_type,
                source_scope=source_scope,
                track_id=job.get("track_id"),
            )
            client.update_queue_status(key, "done" if ok else "failed", attempts=attempts)
            processed += 1
        except Exception as exc:
            status = "failed" if attempts >= 3 else "pending"
            client.update_queue_status(key, status, attempts=attempts, last_error=str(exc))
            print(f"[ERR] {key}: {exc}", flush=True)
    return processed


def seed_curated_bank(client: SupabaseRestClient) -> None:
    entries = parse_curated_bank_entries()
    if not entries:
        print("No curated discovery entries parsed.", flush=True)
        return
    keys = [build_normalized_match_key(e["title"], e["artist"]) for e in entries]
    existing = client.fetch_existing_keys(keys)
    print(f"Found {len(entries)} curated bank tracks; {len(existing)} already cached in Supabase.", flush=True)

    for e, key in zip(entries, keys):
        if key in existing:
            continue
        preview_url = resolve_authorized_preview(e["title"], e["artist"])
        if not preview_url:
            print(f"[SKIP] No authorized preview found for {e['title']} — {e['artist']}", flush=True)
            continue
        try:
            analyze_and_store(
                client=client,
                canonical_key=key,
                title=e["title"],
                artist=e["artist"],
                url=preview_url,
                source_type="itunes_preview_30s",
                source_scope="preview_clip",
            )
        except Exception as exc:
            print(f"[WARN] Failed {e['title']}: {exc}", flush=True)


def main() -> int:
    load_env_fallback()
    parser = argparse.ArgumentParser(description="TuneMind MPE Supabase Queue Worker & Seeder")
    parser.add_argument("--seed-curated", action="store_true", help="Pre-analyze curated For You bank into Supabase")
    parser.add_argument("--once", action="store_true", help="Process pending queue once and exit")
    parser.add_argument("--loop", action="store_true", help="Continuously poll pending queue")
    parser.add_argument("--interval", type=int, default=15, help="Poll interval seconds for --loop")
    parser.add_argument("--limit", type=int, default=5, help="Batch size per poll")
    args = parser.parse_args()

    sb_url = (os.environ.get("SUPABASE_URL") or os.environ.get("VITE_SUPABASE_URL") or "").strip()
    sb_key = (os.environ.get("SUPABASE_SERVICE_ROLE_KEY") or "").strip()
    if not sb_url or not sb_key:
        print("ERROR: SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY must be set (env or backend/.env).", file=sys.stderr)
        return 1

    client = SupabaseRestClient(sb_url, sb_key)
    if args.seed_curated:
        seed_curated_bank(client)

    if args.once:
        n = process_pending_queue(client, limit=args.limit)
        print(f"Processed {n} queued track(s).", flush=True)
    elif args.loop:
        print(f"Starting continuous MPE Supabase queue loop (interval={args.interval}s)...", flush=True)
        while True:
            try:
                n = process_pending_queue(client, limit=args.limit)
                if n == 0:
                    time.sleep(args.interval)
            except KeyboardInterrupt:
                print("Stopped.", flush=True)
                break
            except Exception as exc:
                print(f"[LOOP WARN] {exc}", flush=True)
                time.sleep(args.interval)
    elif not args.seed_curated:
        parser.print_help()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
