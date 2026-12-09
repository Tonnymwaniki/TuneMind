# Music Graph Acceptance Checklist

1. Migration applies cleanly on Supabase (`001_init.sql` + `002_lyrics_helper.sql`). RLS is enabled on `entities`, `lyrics`, `edges`, `media`, and `confirmed_matches`.
2. `npm run ingest:seed -- 10` ingests artists with `>= 1.1s` MusicBrainz spacing and `MB_USER_AGENT` header. Re-running creates zero duplicates.
3. Sample direction verification (`A -sampled-> B` means A sampled B) validated against a known sample pair.
4. `npm run ingest:lyrics` populates `lyrics` and records misses in `data/lyrics_misses.jsonl`.
5. `search_lyrics` returns expected songs for 3 fragments (including misheard words); `semantic_search` returns mood-matched songs.
6. `get_relations` returns edges with provenance (`fact` / `inferred` / `user_confirmed`); `find_path` returns explainable paths within 4 hops.
7. `/api/chat` and `/api/v1/reasoning/chat-stream` return `ask_user` (`ui.type = 'ask'`, `<= 3` cards + 1 question + options), narrow via `filter_candidates`, and record `confirm_match` in `confirmed_matches`.
8. Automated test (`MusicGraph.test.ts`) fails on any 8-consecutive-word lyric substring leakage.
9. Answers referencing `about_theme` / `has_mood` / inferred edges explicitly say `"AI-inferred"`.
10. `/api/chat` and `/api/v1/reasoning/chat*` enforce 20 requests/minute per IP (`HTTP 429` on #21).
