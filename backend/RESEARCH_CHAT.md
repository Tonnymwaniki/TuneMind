# Research Chat

This upgrade extends the existing authenticated chat and chat-stream endpoints. Existing account checks, premium controls and Research Chat turn quotas still apply. No schema change is needed.

## Server configuration

Keep GEMINI_API_KEY on the backend. The Android client never needs a Google API key. No Brave Search key is used.

| Setting | Behavior |
| --- | --- |
| GEMINI_MODEL | Optional override for the first chat model. Defaults to gemini-3.8-flash for Research Chat. The existing adapter retains fallback models. |
| GEMINI_SEARCH_MODEL | Optional override for the Google Search interaction. Defaults to gemini-3.8-flash. Must support Google Search and the Interactions API. |
| GEMINI_SEARCH_ENABLED | Set to false to disable Google grounding. Otherwise enabled for clients with the grounding UI. |
| GEMINI_SEARCH_MONTHLY_REQUEST_LIMIT | Optional maximum number of attempted Google interactions per UTC month per running backend process. Zero disables searches. This counter resets on restart and does not coordinate instances. |

One grounded interaction is permitted per chat turn. There are no automatic retries of that interaction. A single interaction can generate multiple billable searches. Use Google Cloud billing and quota reporting to monitor actual costs. See [Google Search grounding](https://ai.google.dev/gemini-api/docs/google-search) and [Google terms](https://ai.google.dev/gemini-api/terms).

## Data flow

The planner selects public research, catalog, private listening, graph and playlist tools. The search adapter accepts bounded public fields and sends a separate stateless Google request. It does not attach the chat transcript, account or listening snapshot. Artist names and search clues can be personal preferences. Query filtering is a safeguard and cannot guarantee removal of all personal information typed into a topic.

The client advertises grounding_ui only when it can display the response and associated suggestions. Web content is a live section. The app stores a marker to explain why an older conversation needs a fresh lookup. Raw Google results and suggestion HTML are not carried into subsequent prompts, stored in the local message JSON or used to produce provider links. Chat text and independent music cards use the normal history path.

Catalog discovery samples up to four pages of Deezer editions per artist and inspects at most five releases, or two per artist for a three-artist release radar. A catalog date can be a reissue. The earliest available edition does not establish an artist's first recording. A hidden gem must be outside the fetched artist top list and have a positive rank below the sample median. Missing ranks do not count as low exposure. Personal filtering uses the recent Android snapshot, currently up to 60 rows. It cannot establish lifetime absence.

## Song Detective

Android opens the same full-screen Lyrics mode from Overview → Explore → Song Detective, Research Chat → Discover, and the chat composer mode menu. The conversation and draft under the window stay in place. Closing the window discards the investigation, including confirmations and rejections. Each explicit search consumes a Research Chat turn through the existing authenticated stream. Cancel stops the Android call and signals the server. It does not refund a consumed turn.

The client sends mode_hint=lyrics and a detective object with fragment, clues, rejected, use_history and web. The request carries no chat transcript or file library. The optional recent listening comparison uses at most 60 title/artist pairs from the live account. The server does not pass that snapshot to Gemini or Google Search. Gemini receives the entered words, clues and rejected titles for interpretation. Optional grounded search receives public clue fields only. Do not put private details in clue fields. Google output is displayed separately. Grounding is never evidence for a direct recording link.

- Search the existing Supabase search_lyrics_rpc and hydrate recordings. Try up to two alternate spellings if the first lookup is empty. No new tables, paid lyrics provider or bulk ingestion are required.
- Verify up to five proposed recording identities in the public catalog. Keep version suffixes and separate non-Latin recordings. Query LRCLIB by recording metadata, compare a bounded word sequence in memory, then discard the provider text. Exact, phonetic and approximate comparisons use normalized words in order.
- Present up to three choices. A strong label requires corroborated words, no conflicting artist clue and a clear lead. A catalog listing alone never establishes a lyric match. The score is a ranking heuristic, not a calibrated probability. Missing metadata, language, country and coverage can all affect retrieval.
- Rejected identities stay out of subsequent candidate cards in the same investigation. Start over clears them. Confirmation is local to this search and has no effect on recommendations, saved chat history or another listener.

### Validation

Run the SongDetective backend suite and the Android DetectiveStreamTest with the usual project test runners. Automated retrieval fixtures are synthetic. For a real benchmark, use authorized test material with known recording identities, include English, Swahili, Sheng and mixed language examples, misheard and story-only prompts, similar covers and no-match controls. Measure top-one and top-three retrieval, false strong matches, time to first result and provider availability separately. Do not log raw fragments or provider texts. Manual checks should include an account change during a request, no network, keyboard visibility, Back, preferred-player behavior, cancellation and Google attribution.

## Release checks

- Ask about a documented debut and a pre-fame recording. Check the distinction between an edition date and sourced career history.
- Ask for an artist with a duplicate name. Check the profile or request a clarifying track before accepting a match.
- Request new releases for the last seven days. Verify dates in the phone time zone and ensure an empty week stays empty.
- Ask for a regional chart on a specific date. Check territory, time window, source links and the Google suggestion widget. Never use a live chart in place of an archive.
- Change the default player, try the same song twice, and confirm that an exact destination or labeled search opens. Check Phone Audio separately.
- Request a draft with no repeated artists and a duration target. Confirm it reports shortfalls, uses verified rows and requires a separate save action after research.
- Test a search timeout, disabled grounding, cancellation, offline playback and an older client. Check that no Google markup, source click tracking or credentials enter analytics.
- Before release, verify the live provider response, suggestion widget and links on a physical Android device. Catalog and simulated tests do not establish these behaviors.
