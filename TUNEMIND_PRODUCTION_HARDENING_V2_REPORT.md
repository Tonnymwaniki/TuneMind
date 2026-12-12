# TuneMind production hardening V2

**12 December 2026 · PARTIAL · Hold public release.** Extended offline listening could cause Android to discard observations before the server received them. The previous retention query deleted old rows regardless of acknowledgement. The revised query retains every pending observation. A SQLite process-restart test recovered 3,002 pending rows, including the oldest. Two-owner fixtures also identified previously shared reasoning context and an empty-owner database policy edge case. The changes are local. Deployed behavior and historical exposure require separate verification.

## System and scope

The Android Kotlin/Compose app observes player notifications and media sessions, writes observations to account-specific Room storage, and schedules network-constrained WorkManager sync. The API verifies Supabase bearer tokens, ingests events, reconstructs sessions and supplies statistics and recommendations. Research and Voice use server-side model integrations. Supabase Auth, Postgres RLS, privileged server RPCs and local JSON fallback stores have distinct security boundaries. A deployment with a service-role client relies on the API itself enforcing ownership.

The Express backend serves the public launch and subscription pages. The root Vite app builds separately. Checkout already integrates PayHero. Initiation, independent verification and entitlement activation are distinct steps. Render configuration, Supabase project settings, Play signing and payment-provider configuration sit outside the checkout. This review uses the 14 enumerated controls and seven named scenarios from the brief. Prior evidence is identified below. The earlier report is [Production design and security audit](TUNEMIND_PRODUCTION_DESIGN_SECURITY_AUDIT.md).

## Security controls

| # | Status | Evidence and remaining work |
|---|---|---|
| 1. Keys | PARTIAL | Android build configuration exposes service origins, Supabase public key and OAuth client identifiers. Gemini, OpenAI, Anthropic, Spotify client secret/refresh token, PayHero token/callback secret, Supabase service role/JWT and signing credentials belong in protected environments. Check the distributed AAB, host secret inventory, object storage and build artifacts before release. |
| 2. Git history | PARTIAL | A filename-only pattern scan of tracked text and diffs across 293 reachable commits found no matches for the inspected private-key, JWT and common provider token patterns. The checked signing/config filename patterns had no tracked matches. Two tracked runtime stores, backend/data/billing_entitlements.json and backend/data/tunemind_events.json, have nonempty top-level structures at HEAD. Their provenance is undetermined. Restrict access and establish whether they contain customer data. Binary/archive contents and opaque tokens require a separate review. |
| 3. Database | PARTIAL | Migration 010 restricts direct support writes to the service role. Migration 011 prevents an absent/empty email claim matching an empty legacy owner across eleven policies. Valid UUID and nonempty legacy-email comparisons are retained. Base schema updated. Nine table policies exercised using Postgres semantics in PGlite. Verify actual grants, additional permissive policies, and hosted schema drift. |
| 4. Encryption | PARTIAL | Android encrypted auth preferences and disabled backup protect specific surfaces. Local password verifiers now use salted PBKDF2-HMAC-SHA256 with 600,000 iterations. Validated legacy verifiers upgrade on sign-in. Room records, JSON stores, server processing and AI input are separate plaintext-processing boundaries. Hosted disk/backup encryption, key custody and restoration remain unverified. |
| 5. Server authorisation | PARTIAL | Inspected router registrations, account, events, chat, billing, checkout, analytics, AI and websocket guards. Verified subject is used on representative routes. Development analytics rejects production access. EventStore now filters empty owners and partitions the recent-song cache by owner across reasoning call sites. Remaining work includes route-by-route negative coverage and hosted RPC privilege checks. |
| 6. Record access | PARTIAL | See isolation matrix below. Tests cover two authenticated subjects, manipulated owner fields, prohibited writes and selected indirect reads. |
| 7. Field tampering | PARTIAL | Support derives identity/status server-side and allowlists diagnostics. Checkout calculates prices server-side and gates entitlement transitions on independent verification. Billing and DB fixtures cover protected writes. Exhaustive combinations of quota, role and account update fields remain open. |
| 8. Authentication | PARTIAL | Backend expiry regression, private no-store responses and mock website sign-in are covered. Android removed the fallback that accepted a Google account name without provider sign-in. Selecting a saved cloud account now checks the token subject with Supabase before opening the local partition. Sign-out clears that account's saved tokens. Legacy local password profiles without a verifier require provider sign-in. Expired, unverifiable or offline saved cloud sessions require reconnection or reauthentication to switch profiles. Existing local data stays on disk. Hosted refresh rotation, revocation, logout, expired recovery links and legacy account recovery need staging accounts. |
| 9. Login protection | PARTIAL | Checkout gives equivalent email-link responses for unknown and known addresses. It handles throttling and avoids permanent client lockout. Verify Supabase Auth limits and proxy/IP configuration under the deployed topology. |
| 10. Query construction | PARTIAL | Reviewed typed Supabase query builders and checkout RPCs. Local SQL tests bind identity values. Dynamic identifiers in the checkout test adapter are fixture-only and allowlisted. No exhaustive review of every historical function or hosted extension was performed. |
| 11. Input/output | PARTIAL | Route-specific body caps, server validation, textContent rendering, support length limits and checkout wrapping exercised. Unicode/RTL survived focused tests. External catalog, import and AI tool inputs have incomplete coverage. |
| 12. Uploads | NOT APPLICABLE to general server file upload | No general binary upload entry point identified in the reviewed API. JSON telemetry has size limits. Local chat import and provider audio ingestion are separate surfaces with PARTIAL validation evidence. Hosted storage bucket permissions remain unverified. |
| 13. Minimal responses | PARTIAL | Selected account/support responses project fields, checkout returns public configuration and scoped order state, private endpoints apply cache controls. Check all historical/legacy routes against client needs before release. |
| 14. Headers | PARTIAL | Middleware and local tests cover CORS, HTTPS-aware HSTS, request limits and private responses. The existing storefront CSP and frame restrictions were inspected. Verify headers at the deployed proxy and the actual auth callback end to end. |

## Cross-account isolation

| Data | Evidence and scope |
|---|---|
| Listening events | Signed-owner ingestion/deletion fixtures, filtered EventStore reads and two-role listening_events policies. |
| Listening history | Owner-scoped cache and regressions for two listeners with multilingual metadata. Re-test cloud and local account switching on one device. |
| Universal Song Cards | Two signed callers requested the other identity at track-cards/snapshot. SQL owner policies exercised for track_cards and track_play_events. |
| Personal statistics | Growth/report auth and missing-report tests, plus owner policies on taste genome/models. Full aggregate and export coverage outstanding. |
| Fresh and Resting | Fresh ranking uses caller-supplied evidence. Resting consumes scoped listening data. End-to-end seeded ranking visibility for each account remains open. |
| Dopamine Vault | Spoofed owner query at intelligence/vault/state retained the signed subject for each account. Seeded device/cloud merge remains open. |
| Research conversations | Existing chat history fixtures and private RPC coverage in the prior audit. Test signed client import and local account switching on staging. |
| Recommendation feedback | Two-owner Postgres policy checks on discovery_recommendation_outcomes include rejected reassignment. |
| Subscription entitlements | Signed API entitlement reads use the token subject. Checkout SQL fixtures cover privileged activation. |
| Payment records | Checkout mock-provider/PGlite fixtures exercise migration 009 permissions and order flow. Run two-account checks against staged deployed grants. |
| Account preferences | account/me remained scoped to each signed subject. Per-setting writes and device restore across two accounts remain open. |

The new privatePolicies fixture executes policy expressions from the base schema against minimal test tables. It impersonates the database role and supplies synthetic UUID subjects. It also applies migrations 010 and 011. It does not recreate all hosted roles, storage buckets, tables or additional policies. The signed HTTP tests use fixture credentials and assert the returned subject. Some responses are empty-state snapshots, so production acceptance still requires distinguishable seeded content for both accounts.

## Failure scenarios and feature resilience

| Scenario | Status | Result |
|---|---|---|
| A. Bad connection | PARTIAL | Chrome lost the network during checkout submission and retried after reconnection with 250 ms simulated latency. The request UUID survived and a double submission produced one mock order. Local support persistence failures now surface an error. Offline Android cold start, live microphone disconnection, repeated network flaps and retry after server acceptance still need device tests. |
| B. Big text | PARTIAL | Real Chrome checked 320, 390, 768 and 1440 px viewports. A long mixed RTL/emoji/accented checkout status at 200% root font size produced no horizontal page overflow. This measures page text scaling. Android system font scales, browser zoom, TalkBack and all navigation/dialog layouts remain open. |
| C. Lost save | PARTIAL | File-backed SQLite with the production DAO queries retained 3,002 unacknowledged events across writer process exit and database reopen. After acknowledgement/rejection the oldest completed rows were eligible for pruning. A corresponding Android Room instrumentation test is included. Full app force-stop, reboot, settings, feedback, relationships and draft recovery remain device checks. |
| D. Dark mode | PARTIAL | Chrome measured 10.27:1 for the sign-in button, 17.25:1 for email input text, 12.31:1 for verified-payment text and 10.61:1 for sign-in and failed-payment status text. All five exceeded the 4.5:1 threshold used by the fixture. Reduced motion, keyboard focus, live status and labels also passed. Android cards, charts, notifications, error states and system bars still need inspection. [WCAG text contrast](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html) |
| E. Charged twice | COMPLETE for tested mock flows | SQL-backed checkout fixtures cover rapid/retry initiation, receipt uniqueness, repeat callbacks, manual renewal, reversal and reconciliation after an unknown result. A verified mock payment grants access. Unknown initiation does not trigger a blind second dispatch. Provider production settlement remains DEFERRED. |
| F. Back navigation | PARTIAL | Chrome navigated away during pending checkout, used browser Back, then authenticated again and recovered the same pending order without another submission. The token stays in memory. Mobile registration, settings, Song Cards, Research, Voice and discovery back-stack restoration remain unverified. |
| G. Long names | PARTIAL | Browser checkout status and backend listening fixtures exercise long or multilingual text. No horizontal overflow in the tested status. On-device song/artist/album names, usernames, playlists, filenames, searches, chat and translated actions still require layout checks. |

**Listening observer.** WorkManager uses connectivity constraints, bounded batches and exponential retry. Queue pruning now distinguishes pending from completed rows in EventQueueDao.kt. Prolonged offline capture can use additional disk space. Test low-storage behavior, notification permission revocation, replacing a player session, background restrictions and reboot on a test device.

**Voice and Research.** Existing websocket tests cover admission and concurrent sessions. Research bounds model steps, passes an abort signal to the provider call and checks cancellation after the response. Two new fixture cases confirm that a late model response after cancellation or timeout cannot finish the turn or trigger a second invocation. Existing tests reject forged history roles and exercise local tools and chart responses. Unplugged microphone, permission denial, idle billing cessation, partial grounding, external-content instruction isolation, very long conversations and cancellation of in-flight external tools still need broader coverage.

**For You.** Existing suites exercise recommendation logic, identity resolution, MPE and fallback components. The recent reasoning cache is now owner-specific. Empty and sparse history, incomplete catalog metadata, model errors and repeat prevention still need an integrated multi-day test with two accounts. Fixture model names do not prove which model Render uses.

**Entitlements.** Mock integration tests verify delayed success, replay, reversal and manual renewal. Check deployed expiry, upgrade/downgrade overlap and concurrent provider reconciliation in staging. Prices and allowances were outside this change.

## Reproduction and release gates

Use a clean checkout with disposable local fixture storage, no production environment files or provider credentials, and installed lockfile dependencies. The full backend suite writes local event and entitlement fixtures. Avoid running it against a developer's real data directory.

| Check | Command and evidence |
|---|---|
| Backend | From backend, npm run build and npm test -- --runInBand. TypeScript passed. The final isolated Jest run passed 292 tests across 32 suites, including the checkout, two-owner security and AI cancellation fixtures. |
| SQLite restart | From root, node backend/scripts/offline-queue-recovery.cjs. Passed with Node built-in SQLite. Uses the actual annotated DAO queries and a temporary database. |
| Browser | From backend, node --require tsx/cjs scripts/checkout-resilience.cjs. Passed with locally installed Chrome. CHROME_PATH can select another Chrome executable. Fixtures use loopback HTTP and simulated provider states. |
| Website | From root, npm run build passed. The Express storefront is verified separately by the browser fixture. |
| Android | From android, gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest. Both APKs built and 263 JVM cases passed. ADB listed no device and no configured AVD was reported. Device results are BLOCKED. On a disposable device, run gradlew.bat :app:connectedDebugAndroidTest. The script android/scripts/Test-VisibleActionFontScale.ps1 checks an onscreen action at 1.0, 1.3 and 2.0 using the accessibility tree. Its PowerShell syntax passed. Device execution is open. |
| Dependencies | npm audit --omit=dev --json returned zero advisories in the root and backend workspaces during the retry. The earlier full backend audit recorded 18 moderate development-tree findings. Gradle/Python advisories and deployed versions need separate checks. |
| Tools and guidance | Read prior audit and project guidance. No AGENTS.md or installed task-specific security skill was identified. Used repository Jest/Supertest, PGlite, Gradle/JUnit/Room, Chrome DevTools and Git. |

For an additional secret scan, obtain approval for installation, select a pinned Windows release from the official Gitleaks project, verify its checksum, extract the executable and run gitleaks git --redact locally. Review results privately. Android device verification can follow the platform-specific checks in the OWASP guide. [Gitleaks releases](https://github.com/gitleaks/gitleaks/releases) · [OWASP Mobile Application Security Testing Guide](https://mas.owasp.org/MASTG/)

| Priority | Required owner action and release evidence |
|---|---|
| P0 | Establish whether tracked runtime stores or previously exposed deployment artifacts contain real private data. Restrict access, review copies/logs and follow incident procedures for any confirmed exposure. For a confirmed credential leak, revoke/rotate with the issuer, update dependent services, verify health and audit use. Shared-history cleanup requires coordinated approval. |
| P0 | Deploy the tested account-scoping fixes to isolated staging. Apply SQL 010 then 011 against the existing base schema. Check privileges and seeded reads/writes for two users, including legacy and empty owners. Verify production uses fixed revisions before opening registration or paid access. [010 support submission access](backend/supabase/migrations/010_support_submission_access.sql) · [011 nonempty legacy owner](backend/supabase/migrations/011_nonempty_legacy_owner.sql) |
| P1 | Verify local-account recovery without a saved verifier, device sign-in/out, offline capture, queued resend after restart, account switching, and backup restore. Exercise hosted token revocation, model limits and payment entitlement transitions using test credentials. |
| P2 | Measure Android font scales, dark contrast, multilingual layout, accessibility focus and Back across all named screens. Record device/OS, screenshots, scale and observed results. |
| P3 | Add the isolated browser/SQL/device matrix to CI and track repeated offline queue growth and provider cancellation latency. |

**Assessment.** Local tests support staging the changes. Public launch still depends on deployed isolation, confirmed data provenance, Android device recovery and accessibility, and a tested restore path. No deployment, credential rotation, paid model call or real payment was part of this audit.
