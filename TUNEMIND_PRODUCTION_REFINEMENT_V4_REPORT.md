# TuneMind production refinement V4

**13 December 2026 · PARTIAL · Hold public release until the durability and staging gates are closed.** Under a local burst of 100 replay clients, 1,200 observations were acknowledged in 2.44 seconds, down from 11.46 seconds. Shared Wrap views can no longer overwrite a concurrent revocation. Android and backend builds passed, and Chrome verified the website checkout using fixtures. Raw observations still depend on the backend filesystem configured for the Render service. The checked-in free deployment has no persistent disk. [Render free instance storage](https://render.com/docs/free)

The table and test results below identify local evidence, source-level findings and checks that need a device or hosted environment. The existing workspace includes earlier changes. This report lists the files touched by V4. No production deployment, paid inference, real M-Pesa payment or new infrastructure was used.

## 1. Existing architecture

- **COMPLETE for the inspected source.** Kotlin/Compose drives native navigation, the adaptive molten-ember theme, playback controls and listening surfaces. The media observer collects player observations, Room partitions local data by account and WorkManager replays queued batches. History and personal statistics use normalized listening data and local aggregates. Player actions retain their existing provider or phone-audio paths. [Codebase context](CODEBASE_CONTEXT.md)
- Express serves the launch and checkout pages, the JSON API and public sharing pages. The root Vite app is a separate web build. Supabase supplies account authentication, Postgres data and privileged RPCs. The service-role client bypasses RLS, so endpoint-level ownership remains essential. The raw observation endpoint persists to EventStore JSON on the backend. The Supabase listening table also serves derived listening data and has a different schema. [API entry point](backend/src/app.ts) · [EventStore](backend/src/domain/events/EventStore.ts) · [Base database migration](backend/supabase/migrations/001_init.sql)
- The three premium AI groups remain Research, Voice and For You. Research uses server tools and streaming responses, Voice uses a server admission path and live audio sessions, and For You combines candidates, per-account feedback, daily drops and MPE enrichment. Free listening statistics, history, Wraps, Fresh, Resting and Dopamine Vault retain their existing access rules. Checkout separates request initiation, provider verification and entitlement activation. [Discovery API](backend/src/api/v1/discovery.ts) · [Checkout API](backend/src/api/v1/checkout.ts)

## 2. Previous audit coverage and remaining work

| Earlier work | Retained baseline and V4 follow-up |
| --- | --- |
| Free-tier master audit | Retained existing listening analysis, share surfaces and access rules. Reused the established observation format, account partitioning and non-AI statistics. Exact source fidelity and hosted synchronisation remain separate checks. [Free-tier audit](TUNEMIND_FREE_TIER_AUDIT.md) |
| Production design and security | Retained prior CORS, request limits, HSTS, payment verification and accessible checkout status. Added a verified-only payment transition, state-bound UI feedback, targeted admission controls and Wrap revocation protection. [Design and security audit](TUNEMIND_PRODUCTION_DESIGN_SECURITY_AUDIT.md) |
| Production hardening V2 | Reused existing auth, two-owner fixtures, RLS corrections and the pending-event retention fix. The local SQLite restart fixture again recovered 3,002 pending observations. Hosted grants, account recovery, device restore and providers remain release checks. [Hardening V2](TUNEMIND_PRODUCTION_HARDENING_V2_REPORT.md) |

## 3. UI transition assessment

| Surface | Status | Finding |
| --- | --- | --- |
| Navigation, Overview and History | PARTIAL | Existing full-screen and local navigation patterns are in place. A change in Daily Insights size and growing history were prior layout concerns. V4 kept the existing navigation and history scope. Native back stack, large-text layouts and scroll behavior need a device. |
| Song Cards and Song Memory Profile | PARTIAL | Compact cards and the detail sheet share canonical recording identity. The detail sheet is a separate Compose window. V4 animates the selected artwork locally while keeping the playback controls available. A cross-window hero and interrupted-gesture behavior remain DEFERRED. |
| Stats, rankings and DNA | PARTIAL | Play-time totals have a clear range-change boundary. Other values include different time windows and may represent provisional data or ranks. Play counts, rankings, DNA axes, milestones, Fresh and Resting progress, Vault and Wrap totals retain their current rendering. |
| Preferences, favourites and For You | PARTIAL | Settings, favourite state, feedback, discovery load/empty states and the Wildcard reveal already have local state or route responses. V4 did not apply a blanket success animation. Per-operation persistence, provider outcomes and offline retry still require seeded acceptance, including an account switch. |
| Voice and Research | PARTIAL | Voice needed a distinction between joining and actual microphone capture. Research already streamed messages with inline actions and citations. The new labels use audio state and recorded tool steps. Device verification is open. |
| Public website and checkout | IMPLEMENTED AND TESTED | Added plan selection, focus/press responses and a settlement animation tied to the verified response using the existing CSS and semantic controls. |

## 4. Implemented motion refinements

- **PARTIAL · Song Profile.** Artwork fades and scales in when the canonical recording changes. Playback and the detail layout are immediately available. The local effect runs once per selection and respects system motion settings.
- **PARTIAL · Stats.** The play-time label crossfades when the displayed statistics window changes. The text is the actual computed value. Routine live updates keep their existing presentation.
- **PARTIAL · Voice.** Connection and microphone preparation have distinct labels. Listening requires an active local AudioRecord capture. Capture failure, disconnection and interruption clear that signal. Idle and reduced-motion states avoid continuously animating the orb, and active states retain descriptive labels.
- **PARTIAL · Research.** The waiting state says when the app is preparing. Tool progress displays from actual recorded tool steps. Streaming message identity, cancellation, errors, retry and citation rendering retain their existing paths.
- **IMPLEMENTED AND TESTED · Website.** Hover, press and focus states use the existing palette. A plan link preselects a server-approved plan through sign-in. A verified paid response gets a one-time transition. Selecting a plan or receiving an accepted payment request leaves settlement status pending. Chrome exercised selection, pending, verified, renewal and failure using fixtures. [Website routes](backend/src/api/v1/publicWebsite.ts)

## 5. Accessibility and animation performance

- **IMPLEMENTED AND TESTED · Web fixture.** Chrome exercised 320, 390, 768 and 1440 px, keyboard focus, the accessibility tree, live checkout status and reduced motion. Text contrast measured 10.61:1 for ordinary and failed status, 12.31:1 for verified status, 17.25:1 for email input text and 10.27:1 for the sign-in button. The verified animation is enabled with ordinary motion and suppressed with reduced motion.
- **PARTIAL · Android.** The motion helper observes the system animation-scale setting. Song artwork uses opacity and scale, stats swaps one label and Voice uses semantic state text. The debug APK and JVM tests passed. ADB was available and listed zero attached devices. Frame timing, TalkBack, large system fonts, microphone permission transitions and prolonged power use on modest hardware remain BLOCKED. [Compose motion scale](https://developer.android.com/reference/kotlin/androidx/compose/ui/MotionDurationScale) · [Compose shared elements](https://developer.android.com/develop/ui/compose/animation/shared-elements)

## 6. API rate-limiting findings

| Surface | Control and scope |
| --- | --- |
| General v1 traffic | Existing 120 requests/minute per verified account or IP, with a bounded limiter map and periodic cleanup. A development bypass is ignored in production. |
| Sign-in, registration, recovery | Direct Supabase Auth. Actual signup, OTP/recovery throttles and edge IP behavior need hosted verification. Spotify OAuth exchange separately allows 15 requests per 15 minutes. [Supabase Auth limits](https://supabase.com/docs/guides/auth/rate-limits) |
| Listening submission | 30 POST requests/minute per authenticated account, 1 MiB request body limit. An Android run sends at most five batches of 100. New and legacy event types preserve the existing envelope. |
| Voice, Research and For You | Voice route group 15/minute plus existing admission. Research reasoning API 35/minute, with the separate legacy chat path retaining its existing per-IP control. For You daily drop 12/minute and one in-flight request per owner per process. |
| Public song and Wrap links | Independent 120/minute IP buckets for each public route family. Existing Wrap publication and telemetry have distinct lower limits. |
| Account, support and waitlist | Account and support share 20 requests per 15 minutes. Waitlist has its own 20 per 15 minutes. |
| Checkout | Up to eight new initiation attempts per 15 minutes per authenticated account. An existing request UUID is resolved before the initiation budget. Status polling separately allows 30 requests/minute. The callback still triggers independent provider verification. |

**IMPLEMENTED AND TESTED** for production bypass prevention, account-separated budgets and discovery concurrency in local fixtures. Rate exhaustion returns HTTP 429 with `Retry-After`. Each limiter holds at most 5,000 subjects. **PARTIAL** across processes and deployed proxy boundaries. Review managed or shared state only when a multi-instance deployment requires it. [Rate limiter](backend/src/middleware/rateLimiter.ts) · [OWASP API resource consumption](https://api-security.owasp.org/editions/2023/en/0xa4-unrestricted-resource-consumption/)

## 7. Authentication and data isolation

| Data | Verified evidence and gap |
| --- | --- |
| Listening observations and history | Server replaces submitted owner with the verified subject. EventStore filters by owner before parsing. Two-subject fixture and owner-scoped RLS tests cover selected reads/writes. Hosted replay and account switching remain open. |
| Song Cards and personal stats | Signed requests use the token subject on tested snapshot, growth and Vault routes. Policy fixtures cover relevant listening and taste tables. Seeded hosted aggregates, exports and restore remain open. |
| Preferences | Account metadata keyed by verified user. Selected account reads are tested. Per-setting cloud restore and conflict behavior across two devices remain open. |
| AI conversations | Existing chat history routes and RLS use authenticated ownership. Previous tests cover representative RPCs. Cloud conversation switching and device import remain open. |
| Recommendation history | Daily drops and served recommendation history are owner scoped. Cross-owner drop admission and recommendation-outcome policy fixtures were run. Hosted grant and candidate corpus checks remain open. |
| Orders and entitlement | Authorization scopes orders by owner and derives entitlements from the server. Payment tests use a test Postgres adapter and a mocked provider. Production callback shape and Android entitlement sync remain open. |
| Community and compatibility | Source paths distinguish public sharing and signed relationship operations. The V4 cross-account fixtures cover representative private routes and do not establish every discovery, block or compatibility visibility rule. |
| Public Wraps | Slug access is public by design and revoke requires a capability token verified using its hash. Hosted reads now always check stored revocation, and view updates modify only a counter. A failed write returns 503. |

**PARTIAL.** The local Postgres fixture exercises owner predicates with two subjects and migrations 010 and 011. It does not prove live grants, extra permissive policies, bucket settings or service-role protections outside tested routes. API responses carry private no-store headers unless a route explicitly supplies its own public policy. [Private policy test](backend/src/api/v1/privatePolicies.test.ts) · [Ownership regression tests](backend/src/api/v1/productionSecurity.test.ts) · [OWASP object-level authorization](https://api-security.owasp.org/editions/2023/en/0xa1-broken-object-level-authorization/)

## 8. Environment and secret security

**PARTIAL.** Inspected source separates private Gemini, other model-provider, Spotify server, PayHero, Supabase service-role/JWT and signing credentials from public origins, OAuth client IDs and Supabase public keys. The checkout browser configuration only accepts a recognisable public Auth key. The PayHero callback path is redacted by the request logger and its secret is checked in constant time. Android auth storage uses existing encrypted storage. Room and backend raw stores remain separate processing and data-retention boundaries.

A targeted scan printed filenames and counts only. The selected provider-token and private-key patterns returned no hits. This is limited evidence. The checked-in runtime data files already flagged in V2 still need a provenance decision. The release AAB, generated assets, Firebase API-key restrictions, hosted environment and credentials, encryption of storage/backups and deployed log retention were unverified. Inspect and rotate any credential only if exposure is established. [V2 secret handling and scan scope](TUNEMIND_PRODUCTION_HARDENING_V2_REPORT.md)

## 9. Caching strategy and actual implementation

| Object | Key, expiry, invalidation, capacity and persistence |
| --- | --- |
| Verified authentication | Existing process cache keyed by token digest. TTL is the shorter of 60 seconds and remaining token validity, bounded at 10,000 entries. Expiry, eviction and process restart clear entries. Cached token expiry was tested. |
| Account metadata | Existing process cache keyed by verified account, 60-second default TTL, 5,000 entries and explicit per-owner invalidation. Account profile cache lives in process memory. Keep secrets, raw history and payment decisions out. |
| Daily recommendations | Supabase uses verified account and local civil date as the durable key. The calendar and existing eligibility checks govern reuse. One in-flight request per owner per process is new and releases on completion/failure. Commit deduplicates persisted drops. Backend persistence has no V4 retention change. |
| Wraps | Supabase slug remains the source of truth when configured. HTML/OG are no-store, reads check expiry and revocation and shared pages cannot revive a revoked snapshot through counter updates. Local memory fallback is for development. Avoid CDN snapshot caching until a verified revocation strategy exists. |
| Public music metadata | Existing recording/slug records govern stored links. Consider a bounded cache keyed by canonical recording, locale and provider set only after measured benefit. Suggested pilot cap is 1,000 entries for ten minutes with invalidation on correction or withdrawal. |
| Personal statistics, DNA, artist and Song Card summaries | Existing Room reads and derived paths serve these values. A future cache would include verified owner, canonical identity where relevant, period, source filters and data revision. Invalidate on import, correction, deletion and new affected plays. A bounded five-minute process cache for at most 1,000 entries is a starting experiment if tracing justifies it. |
| Research content and Voice sessions | No shared response or conversation cache added. Request context includes private history and tool authorization. Future deduplication would use a per-account request identity and require repeatability and deletion semantics. |

**PARTIAL.** Daily-drop deduplication has a mocked concurrency test. Provider cache-hit rate, model billing and cache effectiveness in production remain unmeasured. Reusable nonpersonal metadata and recorded usage should precede any model-context cache decision. No new plan limits, prompts or model downgrade were introduced. [Daily drop route](backend/src/api/v1/discovery.ts) · [Account metadata cache](backend/src/domain/storage/AccountMetadataCache.ts)

## 10. Asynchronous jobs

**PARTIAL.** Android already uses network-constrained WorkManager for event sync and scheduled work for daily discovery, Wrap reminders and other notifications. Observation retries use unique work and exponential backoff. Owner and token subject are checked before dispatch, rows remain pending until acknowledgement, and each run is bounded. Payment has its own persisted order state and verification lease. MPE has a separate worker workflow.

Wrap requests persist prepared snapshots. V4 moved ancillary Wrap view counter and analytics work out of the HTML response wait while keeping storage and settlement operations on their authoritative paths. Large imports, historical recalculation, bulk metadata and analytical aggregation remain candidates after tracing identifies a user-visible wait. A future server worker should reuse approved Postgres infrastructure, if justified. Use owner-scoped job records, an idempotency key, atomic claim and time-bounded lease, bounded attempts with exponential backoff, cancellation checks before publishing, a terminal failure record, and aggregate queue-depth, age and failure metrics. Keep payloads and logs within the owner boundary. A worker kill/recovery check against a hosted job store is DEFERRED. [Android sync worker](android/app/src/main/java/com/tunemind/app/sync/EventSyncWorker.kt)

## 11. Event ingestion reliability

**IMPLEMENTED AND TESTED locally.** Validated Zod output is persisted, with server-owned intake timestamps and ownership. Same-account event IDs are idempotent. Invalid events are rejected separately. Storage failure leaves the batch retryable and produces no successful acknowledgements. An accepted batch commits in one atomic file write before publication in process memory. The transaction preserves the original occurrence times, schema versions, source and playback boundaries. Existing ads remain excluded.

**PARTIAL for production durability.** Android uses up to 100 observations per request and up to five batches per run. The 3,000-row retention target applies to completed observations. Unacknowledged rows may exceed it, which retains recoverable offline listening at the cost of temporary device storage growth. The replay fixture demonstrated 3,002 pending observations across a writer-process exit. Server events survive ordinary process restart only while their file survives. Render replacement can discard storage after successful acknowledgement with the checked-in free service configuration. Until the service has verified durable storage, cloud recovery and analytics built from raw observations remain a release blocker. Preserve a single ingestion path and retain the current event identity and provenance contract in any storage upgrade. [Ingestion service](backend/src/domain/events/EventIngestionService.ts) · [Render configuration](render.yaml) · [Android event queue](android/app/src/main/java/com/tunemind/app/data/local/EventBufferRepository.kt)

## 12. Database performance

| Read or write pattern | Evidence |
| --- | --- |
| Android time-range listening/history | SQLite fixture used the production query shape with 25,000 synthetic rows and 100 iterations. Without the existing compound index p50/p95 were 32.36/45.54 ms. With it p50/p95 were 1.41/2.53 ms. The plan used a bounded range instead of scanning and sorting the table. |
| Backend raw history | Early owner filtering and bounded pagination cut JSON decoding for unrelated accounts. The backend still scans an in-memory array and serializes the whole event file once per successful batch. |
| Song identity, relationships and links | Reviewed canonical recording identifiers, local listening/track-library joins, Postgres owner predicates and the public link recording index. Hosted selectivity and per-owner distribution need realistic staging fixtures. |
| Payment and subscriptions | Orders have owner/request uniqueness and an open-order constraint. Subscription periods have an owner index. Test payment flows use the existing migration 009 and mocked verification. Hosted query plans were unavailable. |
| Discovery feedback and Wrap retrieval | Reviewed recommendation outcome ownership, daily-drop key and Wrap slug/expiry indexes. Authoritative Wrap reads and narrow counter writes remove an application-level race. Hosted latency and index usage remain unmeasured. |

**PARTIAL.** Profiling supported use of the existing index and API changes. V4 supplies no new SQL migration. A future storage change needs staging rollback/replay and query plans at representative data volumes. [History DAO](android/app/src/main/java/com/tunemind/app/data/local/ListeningHistoryDao.kt) · [Checkout migration](backend/supabase/migrations/009_website_checkout.sql) · [Wrap migration](backend/supabase/migrations/003_viral_wrap_public_shares.sql)

## 13. Load testing methodology

**COMPLETE for the local scenarios.** The same Node HTTP loopback harness tested the source before and after the optimization. It uses temporary storage, synthetic account tokens and events, disables external providers and does not contact production. Replay runs used 20 and 100 simultaneous accounts with 12 observations each. Health used single bursts of 20, 100, 500 and 1,000 clients. Authenticated history used three request waves at each of those levels. Waves are bounded samples of repeated traffic. Sustained production traffic and geographically distributed latency remain unmeasured.

Request latency percentiles include all attempts, including time to a transport error. Transport errors are counted separately from HTTP status. Process CPU and sampled RSS are local and include the in-process load generator. Each version has one observed run. [Reproducible load harness](backend/scripts/refinement-v4-load.cjs)

## 14. Measured performance results

| Replay burst | Observations acknowledged | Wall time before → after | p50/p95/p99 before → after | Throughput before → after | CPU before → after | RSS before → after |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 20 clients | 240/240 in each | 1,619 → 801 ms | 1,588/1,593/1,605 → 764/771/787 ms | 148 → 300/s | 1,578 → 1,063 ms | 160 → 144 MiB |
| 100 clients | 1,200/1,200 in each | 11,459 → 2,436 ms | 8,812/11,435/11,436 → 1,922/2,404/2,405 ms | 105 → 493/s | 9,594 → 2,374 ms | 173 → 172 MiB |

| History concurrency, three waves | HTTP 200 before → after | Transport errors before → after | Wall time before → after | p95 before → after |
| --- | ---: | ---: | ---: | ---: |
| 20 | 60 → 60 of 60 | 0 → 0 | 1,488 → 563 ms | 480 → 147 ms |
| 100 | 300 → 300 of 300 | 0 → 0 | 6,716 → 1,085 ms | 2,167 → 355 ms |
| 500 | 1,203 → 1,464 of 1,500 | 297 → 36 | 31,770 → 3,590 ms | 11,182 → 1,236 ms |
| 1,000 | 1,187 → 1,464 of 3,000 | 1,813 → 1,536 | 34,965 → 3,915 ms | 10,456 → 1,124 ms |

The 20 and 100 history waves used 1,266 → 390 ms and 6,499 → 1,329 ms of process CPU. Sampled RSS was 177 → 179 MiB and 182 → 186 MiB. Health HTTP 200 counts at 20, 100, 500 and 1,000 were 20 → 20, 97 → 100, 332 → 332 and 430 → 488. Corresponding p95 across attempts was 51 → 54, 233 → 214, 721 → 765 and 988 → 972 ms.

**PARTIAL.** The previous event write serialized the complete store per observation. At 100 concurrent replay clients, one write per batch cut elapsed time by 79% and reduced local process CPU by 75%. Users should spend less time waiting for replay, subject to device and hosted tests. Early owner filtering helped history completion. At 500 and 1,000 clients even the health endpoint lost connections, so socket/host capacity and server capacity cannot be separated by this harness. No successful load qualification is claimed at those levels. A two-account mocked For You fixture verified a duplicate pending request incurred no second model call. Provider latency, cost and cache-hit ratio were not measured.

## 15. Exact files changed

| Area | Paths relative to the repository |
| --- | --- |
| Android | `android/app/src/main/java/com/tunemind/app/MainActivity.kt`, `domain/voice/RealtimeVoiceAgent.kt`, `ui/components/SongProfileSheet.kt`, `ui/screens/AgentChatTab.kt`, `ui/screens/PulseAgentScreen.kt`, `ui/screens/StatsScreen.kt`, `ui/theme/DesignTokens.kt`. The abbreviated entries share the same Android package root as MainActivity. |
| Backend routes and policy | `backend/src/app.ts`, `backend/src/middleware/rateLimiter.ts`, `backend/src/api/v1/checkout.ts`, `backend/src/api/v1/discovery.ts`, `backend/src/api/v1/events.ts`, `backend/src/api/v1/publicWebsite.ts`, `backend/src/api/v1/publicWraps.ts`. |
| Backend observation domain | `backend/src/domain/events/EventIngestionService.ts`, `backend/src/domain/events/EventStore.ts`, `backend/src/domain/events/EventValidator.ts`. |
| Tests and diagnostics | `backend/scripts/checkout-resilience.cjs`, `backend/scripts/refinement-v4-load.cjs`, `backend/src/api/v1/productionSecurity.test.ts`, `backend/src/api/v1/publicWraps.test.ts`, `backend/src/domain/events/EventIngestionService.test.ts`. |
| Report | `TUNEMIND_PRODUCTION_REFINEMENT_V4_REPORT.md`. |

## 16. Tests executed and outcomes

| Check | Outcome |
| --- | --- |
| Android `assembleDebug` and `testDebugUnitTest` | PASS. APK built, 271 unit tests passed, zero failures or errors. |
| Backend TypeScript compile | PASS. `npm run build:emit`. |
| Backend targeted Jest run | PASS. Six suites and 83 tests covering ingestion, Wraps, checkout, entitlement, representative production security and RLS. A later forced-exit run of Wrap and checkout passed its assertions and hit a Windows libuv shutdown error. The final run of those two suites used `--detectOpenHandles` without forced exit, passed all 10 tests and exited cleanly. |
| Root Vite build | PASS. 1,588 modules transformed and production assets emitted. |
| Express website Chrome fixture | PASS. Mock OTP, plan selection, lost network, retry, pending, verified, renewal and failure. Keyboard focus, accessibility tree, contrast, viewport sizes and reduced-motion outcomes passed. |
| Local queue restart and query-plan fixtures | PASS. SQLite process restart retained 3,002 pending rows. Both indexed and unindexed timing paths ran. |
| Failure handling | PASS for tested invalid or expired authentication, failed storage writes, duplicate listening IDs, two-account discovery admission, settlement callback replay and repeated entitlement queries. Browser reconnection and mock checkout slow-network behavior were exercised. |
| Device and staging resilience | BLOCKED for physical device interruption, hosted database delay, worker kill and distributed restart, real provider timeout, cache-outage behavior in a distributed deployment, and live subscription synchronization. The local failed-write fixtures measure refusal to acknowledge, rather than hosted timeout or recovery. |

The first combined run showed that Express 4 needed explicit forwarding of rejected Wrap handlers. It also showed that payment initiation throttling could consume budget before resolving an existing request. The browser found that checkout URL cleanup dropped the selected plan. The code was corrected at each entry point and the targeted reruns passed.

## 17. Skills and tools discovered and used

| Tool or reference | Result |
| --- | --- |
| Video Understanding skill and public source discovery | **BLOCKED** for timestamped motion/security analysis. Found a candidate Charles clip by creator and title metadata. Its media could not be retrieved through the available tool. Could not confirm the exact Swerik clip. This report uses repo evidence and primary platform guidance for implementation decisions. [Charles clip candidate](https://www.tiktok.com/@charles.unemployed/video/7704685504305876242) |
| Android Compose, Gradle, ADB | Used existing in-repo tokens, Gradle and Compose APIs. ADB reported zero devices. Android Studio System Trace or Macrobenchmark can measure a physical test device with appropriate capture settings. [Android system tracing](https://developer.android.com/topic/performance/tracing) |
| Browser, test isolation and profiling | Used existing Chrome DevTools fixture, Vite, Node/Jest, the Postgres policy fixture, SQLite and the local load harness. No new tooling was installed. |
| Optional tools | Existing local capability was enough for this pass. For isolated staging, follow the official k6 installer. For a dedicated browser suite, install Playwright and its browser binaries from its project documentation. For broader secret scanning, use an approved release of Gitleaks with redacted output. [k6 installation](https://grafana.com/docs/k6/latest/set-up/install-k6/) · [Playwright installation](https://playwright.dev/docs/intro) · [Gitleaks releases](https://github.com/gitleaks/gitleaks/releases) |

## 18. Outstanding launch blockers

| Priority | Status | Required evidence |
| --- | --- | --- |
| P0 · Raw observation durability | BLOCKED | Verify that acknowledged events survive replacement of the Render instance. Approve durable storage for the current ingestion path, then test replacement, restore and duplicate replay. |
| P0 · Hosted private-data boundary | BLOCKED | Use two seeded staging accounts to verify live RLS, grants, service-role scope, account switching, recovery, exports and deletion with distinguishable records. Check the provenance of tracked runtime data. |
| P0 · Live checkout opening | BLOCKED for opening payments | Keep live initiation gated pending approved provider acceptance, an uncertain-payment recovery drill and Android entitlement sync. Local mock verification and no-charge tests are complete for the tested paths. |
| P1 · Device acceptance | BLOCKED | Run modest-device frame tracing, TalkBack, large fonts, microphone deny/revoke and interrupted Voice/Research, plus offline replay across app lifecycle. |
| P1 · Capacity qualification | PARTIAL | 20/100 local waves completed after changes. 500/1,000 produced transport loss and need isolated staging tests on separate load and service hosts before scaling decisions. |
| Source reference fidelity | BLOCKED | Original clips or recordings are needed to map changes to their timestamped examples. |

## 19. Future scaling recommendations

1. **P0.** Resolve observation durability first. For a single instance, measure the current file size and use the existing ingestion path with verified durable storage if that meets retention and recovery needs. If volume requires Postgres, use an owner/event uniqueness constraint and an authoritative write path with ack-after-commit, indexed history, resumable backfill and snapshot/rollback rehearsal.
2. **P1.** Capture rate-limit counts, replay age, failed flushes, pool time, provider tokens/minutes and checkout review state. Keep private identifiers and content out of aggregate monitoring. Replay the measured workload from a separate host and record completion, CPU, p95/p99 and error class.
3. **P1.** Keep one in-flight generation per account today. Introduce a durable owner/date lease only if measured concurrency reaches multiple instances. Verify payment/order idempotency and generation failure recovery under process death before enabling horizontal scaling.
4. **P2/P3.** Tune animation and asynchronous work only after measurements show which paths matter. Shared-element experiments, additional caches, distributed limiters and a server job queue remain DEFERRED. Leave AI plan pricing and cost limits to a measured product decision.

## 20. Founder actions required

1. Confirm the desired cloud retention and authorize a durable backend storage choice for acknowledged observations. Approve staging replacement and restore tests as part of that change.
2. Provide two test accounts or equivalent staging access for Supabase grants, Auth rate limits, account recovery and privacy acceptance. Establish the origin and retention policy of the tracked runtime JSON before sharing a release build.
3. Make a representative Android device available for accessibility and motion testing, and share the original video clips or direct links if source-by-source review is required.
4. Keep real checkout and paid AI acceptance pending authorization. When approved, run the already-defined provider checks with staged payment and model credentials.

### Checklist coverage

| Brief item | Status and report section |
| --- | --- |
| 1. Existing motion | PARTIAL · 3 |
| 2. Song Cards | PARTIAL · 3–4 |
| 3. Numbers | PARTIAL · 3–4 |
| 4. Feedback | PARTIAL · 3–4, 16 |
| 5. Voice states | PARTIAL · 4–5 |
| 6. Research chat | PARTIAL · 4–5 |
| 7. Website interactions | IMPLEMENTED AND TESTED · 4–5 |
| 8. Accessibility and reduced motion | PARTIAL · 5, 16 |
| 9. Native frame budget | BLOCKED · 5, 18 |
| 10. API rate limits | PARTIAL · 6 |
| 11. Ownership and auth | PARTIAL · 7 |
| 12. RLS | PARTIAL · 7 |
| 13. Environments and secrets | PARTIAL · 8 |
| 14. Caching | PARTIAL · 9 |
| 15. Inference cost | PARTIAL · 9, 14 |
| 16. Event ingestion | PARTIAL · 11 |
| 17. Jobs | PARTIAL · 10 |
| 18. Database performance | PARTIAL · 12 |
| 19. Baseline | PARTIAL · 13–14 |
| 20. Concurrency scenarios | COMPLETE for local runs · 13–14 |
| 21. Failures and recovery | PARTIAL · 11, 16, 18 |
| 22. Bottlenecks | PARTIAL · 14, 19 |
