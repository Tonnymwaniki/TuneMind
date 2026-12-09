# TuneMind Music Graph Search & Knowledge Graph Guide

## Architecture Alignment
- **Backend:** Express + TypeScript (`backend/`) exposing:
  - `POST /api/v1/reasoning/chat-stream` and `POST /api/v1/reasoning/chat` for the Android Chat Agent and Music Graph tools
  - `/api/v1/chat` for account conversations, settings, private music moments, and community submissions
  - `POST /api/chat` (Graph Detective route compatible with the Task Brief, protected by a 20 req/min per-IP limiter)
- **Database:** Supabase Postgres + `pgvector` + `pg_trgm`, with the migrations in [supabase/migrations](supabase/migrations/) and Row-Level Security enabled.
- **Models:** Gemini Flash (`gemini-2.5-flash` / fallback) + `gemini-embedding-001` (`EMBED_DIM=768`).

## Setup & Run Order
1. **Apply SQL Migrations in Supabase:**
   Run [001_init.sql](supabase/migrations/001_init.sql), [002_lyrics_helper.sql](supabase/migrations/002_lyrics_helper.sql), and [003_directed_graph.sql](supabase/migrations/003_directed_graph.sql) in order. Apply 003 before deploying the Song Stories backend. The migration adds directed RPCs and keeps the earlier RPCs available for older deployments.
   For account Chat, apply [004_chat_history.sql](supabase/migrations/004_chat_history.sql) and [005_chat_music_context.sql](supabase/migrations/005_chat_music_context.sql) before deploying the updated backend. Users select device conversations in the Chat drawer. Import preserves the original conversation IDs and binds the selection to the signed-in account on that device.
2. **Environment Variables (`backend/.env`):**
   - `GEMINI_API_KEY`
   - `GEMINI_MODEL=gemini-2.5-flash`
   - `GEMINI_EMBED_MODEL=gemini-embedding-001`
   - `EMBED_DIM=768`
   - `SUPABASE_URL`
   - `SUPABASE_SERVICE_ROLE_KEY`
   - `MB_USER_AGENT=Tunemind/0.1 (hello@tunemind.app)` (server-to-server MusicBrainz app identifier — no user email required)
   - `YOUTUBE_API_KEY` (optional fallback media search)
3. **Run Ingestion Pipeline (from `backend/`, idempotent & resumable):**
   ```bash
   npm run ingest:seed -- 10
   npm run ingest:lyrics
   npm run ingest:tag -- 200
   npm run ingest:embed
   ```
   *(Re-run `npm run ingest:embed` after `ingest:tag` so inferred themes & moods are reflected in song embeddings.)*

For Time mode, import a JSON array of historical chart facts using `npm run ingest:chat-charts -- <file>`. Each row needs `year`, `region` (ISO alpha-2 or `GLOBAL`), `chart`, `rank`, `title`, `artist`, and an HTTPS `source_url`. Use verified sources you are permitted to store. An empty index yields a no-coverage card.

Community memories use `chat_community_memories`. Review pending submissions in Supabase. Set `status` to `approved` or `rejected` after review. The agent can read approved submissions and labels them as unverified recollections.

## Non-Negotiables Enforced
- Full lyrics are stored strictly for indexing in `lyrics` and **never** returned in any SQL query, tool output, API payload, or UI (`MusicGraph.test.ts` checks 8-word contiguous lyric substrings).
- Edges carry explicit `provenance` (`fact` | `inferred` | `user_confirmed`) and AI-inferred tags/edges are labeled `"AI-inferred"`.
- End-user Chat requires zero MusicBrainz credentials; `confirmed_matches.user_id` works cleanly for both signed-in and guest TuneMind users.
