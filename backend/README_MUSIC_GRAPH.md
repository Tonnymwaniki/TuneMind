# TuneMind Music Graph Search & Knowledge Graph Guide

## Architecture Alignment
- **Backend:** Express + TypeScript (`backend/`) exposing:
  - `POST /api/v1/reasoning/chat-stream` & `POST /api/v1/reasoning/chat` (Android Chat Agent — unified personal TuneMind tools + all 10 Music Graph tools)
  - `POST /api/chat` (Graph Detective route compatible with the Task Brief, protected by a 20 req/min per-IP limiter)
- **Database:** Supabase Postgres + `pgvector` + `pg_trgm` (`backend/supabase/migrations/001_init.sql`, `002_lyrics_helper.sql`) with Row-Level Security enabled and zero public policies.
- **Models:** Gemini Flash (`gemini-2.5-flash` / fallback) + `gemini-embedding-001` (`EMBED_DIM=768`).

## Setup & Run Order
1. **Apply SQL Migrations in Supabase:**
   Run [001_init.sql](backend/supabase/migrations/001_init.sql) and then [002_lyrics_helper.sql](backend/supabase/migrations/002_lyrics_helper.sql) in the Supabase Dashboard SQL Editor.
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

## Non-Negotiables Enforced
- Full lyrics are stored strictly for indexing in `lyrics` and **never** returned in any SQL query, tool output, API payload, or UI (`MusicGraph.test.ts` checks 8-word contiguous lyric substrings).
- Edges carry explicit `provenance` (`fact` | `inferred` | `user_confirmed`) and AI-inferred tags/edges are labeled `"AI-inferred"`.
- End-user Chat requires zero MusicBrainz credentials; `confirmed_matches.user_id` works cleanly for both signed-in and guest TuneMind users.
