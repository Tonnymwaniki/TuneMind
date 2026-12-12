# TuneMind public launch and PayHero V1

This audit covers the repository and local verification. Closed testing completion and the founder’s standalone PayHero test are founder-reported. TuneMind’s public Play production listing, deployed checkout, live payment and Android recognition of an actual PayHero purchase remain unverified.

## 1. Existing architecture

| Layer | Verified implementation and data flow |
| --- | --- |
| Android | Kotlin, Compose, Android notification/media observations, local persistence, account sync and adaptive styling. `MainActivity.kt` hosts UI entry points. `TuneMindViewModel.kt` coordinates listening, account and feature flows. `TuneMindBillingManager.kt` refreshes server entitlement and integrates Play Billing. |
| Backend | `backend/src/app.ts` mounts an Express/TypeScript API. Listening events feed analytics, personal listening state, story and discovery services. Raw events and some fallback state have local JSON paths. Hosted backend configuration is in `render.yaml`. |
| Website | The public domain uses the backend’s server-rendered HTML route. The Vite/React app under `src/` is a separate dashboard entry point. Public wraps, metadata links and legal pages have independent backend routes. |
| Supabase | Account IDs come from Supabase Auth. Backend middleware verifies bearer tokens, with configured JWT or Supabase verification. Chat history, graph, listening journeys, cloud stores and payments use backend/Supabase migrations. Website checkout writes with the server service role. |
| Observability and privacy | `requestLogger.ts`, analytics APIs, Android Crashlytics build integration, `/privacy`, `/terms` and `/delete-account` exist. `api/v1/account.ts` handles data deletion. Production retention, consent and analytics settings need an operator review. |
| Integrations | Gemini, optional alternative AI providers, music catalog/graph services, Spotify OAuth paths and existing Play purchase verification. Production credentials, service grants and availability are account-specific. |

## 2. Premium AI feature audit

| Feature | Verified from code | Remaining work and readiness |
| --- | --- | --- |
| Autonomous AI Voice | `RealtimeVoiceAgent.kt` captures microphone audio and streams turns over a realtime socket with audio playback. `api/v1/realtime.ts` and `supabase/functions/mint-realtime-session` supply sessions. `TuneMindVoiceTools.kt` exposes music tools and can play matching local audio; supported external players retain their own controls. `api/v1/chatHistory.ts` and migration 008 support account-backed listening journeys. | **PARTIAL.** Establish durable session-minute metering, max-session enforcement, reconnect/session limits, account isolation and voice continuity across devices. General admission usage exists. Full automatic voice transcript persistence and background, in-app Spotify playback were not verified. Production voice tests and credential-specific Gemini 4 Live compatibility are required. |
| Music Research Chatbot | `GeminiChatAgentService.ts`, `GeminiAdapter.ts` and `api/v1/reasoning.ts` implement chat/streaming, artist, album and song investigation, lyric detective, music-graph grounding and evidence-dependent citations. `api/v1/chatHistory.ts` and migration 004 support scoped history and import. The adapter uses `GEMINI_MODEL` and existing fallback candidates. | **PARTIAL.** General agent turn quotas exist. Separate deep-research jobs, reliable per-feature cost metering, durable/enforced research allowances and citation-quality tests remain. Confirm the exact Gemini 4 Hydrogen model ID, project access and grounding behaviour before migration. |
| For You AI recommendations | `SelfLearningDiscoveryEngine.ts` combines listening history, candidate retrieval, deterministic scoring, learning signals and optional AI synthesis. `ForYouMpeBridge.ts` and `SupabaseMpeRepository.ts` expose cached TTMR/music perception features for coverage-dependent re-ranking. `api/v1/discovery.ts` serves daily drops, wildcard and feedback. Migration 006 stores daily recommendation state and repeat protections. | **PARTIAL.** Verify catalog accuracy, repeat behaviour, all three modes, midnight/timezone scheduling and wildcard behaviour with representative accounts. Validate TTMR coverage, inference infrastructure spend and feedback quality. Confirm that generation, caching and allowance consumption agree under concurrent refreshes. Establish Hydrogen quality and cost on real recommendation traffic before a model change. |

Voice uses `/api/v1/realtime` admission/session endpoints, Chat uses `/api/v1/reasoning/chat` and `/chat-stream`, and For You uses `/api/v1/discovery/daily-drop` and `/wildcard`. Server-side auth and the existing premium gate apply to premium generation paths. Confirm parity for the production Edge voice mint path and evaluate daily and monthly enforcement independently. Owner-only storage and server-side gates matter even when Android has cached UI state. None of the three features has completed a paid-account acceptance test.

Gemini 4 Hydrogen has public published token rates of USD 1.50 per million input tokens and USD 7.50 per million output tokens. Actual per-answer costs also depend on token volume, retries, cache, tools and grounding. Gemini 4 Live was publicly announced. Project-specific availability, voice protocol compatibility and effective audio/session cost remain open. Existing model configuration and ranking were preserved. Budget using real token and audio measurements before approving capacity. [Google Gemini 4 Hydrogen](https://blog.google/innovation-and-ai/models-and-research/gemini-models/introducing-gemini-4-Hydrogen/) · [Google Gemini 4 Live](https://blog.google/innovation-and-ai/models-and-research/gemini-models/gemini-4-live-gemini-4-live-translate/)

## 3. Current website findings

**IMPLEMENTED previously.** The existing domain target and Express route served a waitlist landing, an accompanying script, and a Supabase-backed waitlist API. Legal and account-deletion pages already exist with configured `support@tunemind.co`. On 11 December 2026 an HTTPS request to `tunemind.co/health` returned 200. A signed-out request to the official Play listing URL with Kenya localization returned 404. Confirm the release and country availability in Play Console before enabling the website button.

## 4. Website redesign changes

**IMPLEMENTED locally.** The public home now has a dark ember design, CSS-based record and audio visualization, an explanation of the listening pipeline, free capabilities, three AI groups, plan comparison, Android release state, support and legal. The site uses semantic navigation, responsive grids, a keyboard skip link, visible focus, reduced motion, title/description and Open Graph metadata. Checkout has its own accessible state text and forms. The website is one long-form home with anchored sections and a separate subscription page. Feature examples are descriptions and the CSS visual. Interactive product demonstrations and an Open Graph preview image remain open.

## 5. Removed waitlist UI and preserved data

**IMPLEMENTED locally.** `/` presents the permanent home, `/waitlist` redirects there, and the old public waitlist script is no longer served. The registration API, database migration and historical rows are preserved. A launch announcement would require a consent review before sending. No contacts were deleted or contacted.

## 6. Free vs Pro vs Ultra functionality

| Free | Pro | Ultra |
| --- | --- | --- |
| Lifetime and advanced stats, history, Song Cards, weekly/Sunday, monthly and yearly stories, Musical DNA, Fresh, Resting, Dopamine Vault, Time Machine, mathematical insights, widgets, Artist Journeys, compatibility, Circles, universal links, Listening Health and deterministic discovery/rediscovery where implemented. No new gates on these routes. | Autonomous AI Voice, Music Research Chat, and For You premium recommendations. | The same three AI capabilities with higher approved capacity. |

**IMPLEMENTED locally.** Website plans start unavailable. `WebsitePlans.ts` validates explicit approval and structured KES pricing and policy for exactly Pro and Ultra. The version and limits are saved with each order. The deterministic genre and listening-pattern summary at `/api/v1/discovery/insights` is available to signed-in Free accounts. **PARTIAL.** Existing Play plan and top-up constants remain for compatibility, with prices and new purchases gated by explicit approval. Versioned website allowance metadata is available in the shared entitlement. Separate durable usage enforcement across voice, deep research and For You is still a commercial release blocker.

## 7. Existing subscription infrastructure

`SubscriptionEntitlementStore.ts`, `api/v1/billing.ts`, and migration 007 already handle Free/Pro/Ultra state, Play verification and notification updates, legacy boosts, generic quota checks and an AI ledger schema. Existing runtime paths include in-memory/on-disk state and broad usage counters. The general `ENFORCE_PRO_PAYWALL` test override retains its existing behavior. An expired website period no longer qualifies for PayHero entitlement. An active legacy Play purchase continues to be recognized. A production rollout needs deliberate enforcement configuration and a migration-backed usage authority.

## 8. PayHero integration design

**IMPLEMENTED locally.** Typed provider abstraction and PayHero adapter feed server-owned purchase orders. V1 records one STK dispatch attempt per order, a provider reference, an independent receipt and a separate account entitlement period. The checkout sends Kenyan KES only, with manual monthly renewal. An indeterminate dispatch is held for reconciliation. A known order survives a process restart. Same-tier early renewals extend from the current expiry. Tier changes and billing-source changes wait until the active period ends. A service-role-only operation records an independently confirmed full reversal and revokes the corresponding period. Payment-side refund execution, partial refunds, automatic reconciliation jobs, renewal notices and a support console are **DEFERRED**. [PayHero authentication](https://docs.payhero.co.ke/docs/authorization) · [STK request](https://docs.payhero.co.ke/docs/post-initiate-mpesa-stk-push-request)

## 9. Implemented file paths

| Area | Paths |
| --- | --- |
| Website and API | `backend/src/app.ts`, `backend/src/api/v1/publicWebsite.ts`, `backend/src/api/v1/checkout.ts`, `backend/src/api/v1/billing.ts`, `backend/src/api/v1/discovery.ts` |
| Billing | `backend/src/domain/billing/PayHero.ts`, `WebsitePlans.ts`, `SubscriptionEntitlementStore.ts` in the same directory |
| Data and checks | `backend/supabase/migrations/009_website_checkout.sql`, `backend/supabase/tests/website_checkout.sql`, `backend/src/domain/billing/PayHero.test.ts`, `backend/src/domain/billing/SubscriptionEntitlementStore.test.ts`, `backend/src/api/v1/waitlist.test.ts` |
| Configuration and logs | `.env.example`, `backend/src/middleware/requestLogger.ts` |
| Android | `android/app/src/main/java/com/tunemind/app/MainActivity.kt`, `billing/TuneMindBillingManager.kt`, `ui/TuneMindViewModel.kt`, `sync/UpgradeNudgeNotificationWorker.kt`, `ui/screens/NotificationsScreen.kt` under the same package |

## 10. Backend routes

| Route | Purpose |
| --- | --- |
| `GET /` | Public site for HTML requests, existing JSON for the non-HTML API usage. |
| `GET /waitlist` | Redirect to public home. |
| `GET /launch.css`, `GET /subscribe`, `GET /checkout.js` | Public CSS and separate web checkout assets. |
| `GET /api/v1/checkout/config` | Availability and validated public Supabase auth configuration. |
| `GET /api/v1/checkout/plans` | Signed-in, eligible account receives approved KES prices. |
| `POST /api/v1/checkout/orders` | Signed-in, eligible and idempotent order initiation. |
| `GET /api/v1/checkout/orders/open` | Signed-in account can recover its open order in another browser session. |
| `GET /api/v1/checkout/orders/:id` | Owner-specific status and throttled independent reconciliation. |
| `POST /api/v1/checkout/payhero/callback/:secret` | PayHero notification triggers verification. |
| `GET /api/v1/billing/entitlement` | Shared account entitlement used by Android. |

## 11. Database changes

Migration 009 adds `website_payment_orders`, `website_subscription_periods`, `activate_website_subscription` and `record_website_payment_reversal`. It relies on `auth.users` and the `user_subscriptions` schema from migration 007. The database enforces one open order per account, owner/request uniqueness, provider reference and receipt uniqueness, and one period per paid order. The period stores account, source via the linked order, plan, activation, start, expiry, revocation, manual renewal and allowance policy. Both tables have RLS and privileges restricted to the service role. Production migration and retention review are pending.

## 12. Payment verification logic

1. Require an authenticated account, eligible environment, approved plan and valid Kenyan M-Pesa number. Price comes from the server. Record the order before sending the STK request.
2. Store the provider reference from a queued response. Queue acceptance never activates access. An uncertain dispatch locks the account’s open order for operator review.
3. A callback carrying the expected order hint or an authenticated owner status check triggers a rate-limited provider lookup. Check the M-Pesa provider, successful status, valid receipt and matching payment reference. If PayHero returns the M-Pesa receipt as its top-level reference, require the exact TuneMind order ID in `external_reference` as well.
4. Prefer the authenticated status response when it includes both the TuneMind order ID and the exact KES amount. If either field is absent, require a matching authenticated account ledger entry with the receipt, original provider reference and amount. Supplied mismatches in order ID, amount, currency or channel require review. If currency or channel is omitted, the configured KES M-Pesa channel binds the original request. The real KCB status fields, any required ledger entry and settlement are still **BLOCKED** on founder-assisted evidence. Missing evidence keeps the order pending.
5. Activate once in a database transaction. Duplicate callbacks and receipt reuse cannot open additional periods. Definitive failed status closes the order. Confirm the real provider statuses for cancellation and expiry during controlled testing. Delayed and missing callbacks fall back to owner polling while the order is pending.

[PayHero transaction status](https://docs.payhero.co.ke/docs/get-transaction-status) · [PayHero account transactions](https://docs.payhero.co.ke/docs/get-account-transactions) · [PayHero payment callbacks](https://docs.payhero.co.ke/docs/payment-callback)

## 13. Security protections

Prices and policy snapshots are server-selected. Authenticated owner scope, provider uniqueness, transaction locking and RLS prevent cross-account access and replay. The provider adapter pins the HTTPS base and disables redirects. The callback path comparison is constant-time, and the Express request logger redacts its secret. Hosting/access logs must also be verified before enabling traffic. The browser handles no PIN. The server does not persist the phone number in the order or write provider bodies to request logs. The browser keeps its sign-in bearer token in memory and clears the URL fragment. The checkout has a scoped content security policy and no-store responses for account data. Verify Supabase rate limits, auth email delivery and platform log redaction in the hosted environment.

## 14. Android entitlement integration

**IMPLEMENTED locally.** The existing Android billing refresh consumes the same account entitlement, including PayHero-backed tier, expiry and allowances. The code requires an explicit server flag before launching a new Play subscription or boost; it still can restore existing Play purchases. The app includes no PayHero entry point. **BLOCKED.** A purchase under the founder’s TuneMind account followed by a foreground/refresh check on a device has yet to run. The existing server test override can allow signed-in AI for development while purchases remain disabled.

## 15. Google Play billing compliance assessment

Android uses Play billing for the legacy in-app buy path when enabled. Website checkout is on the public domain. Android can recognize an existing account entitlement after sign-in. Keep Android and Play listing/onboarding copy free of directions to an external digital purchase unless the applicable programme explicitly permits them. Review all entry points, screenshots, subscription management copy and eligibility in Play Console before release. The website’s download action remains off until the listing is verified unauthenticated for Kenya. [Google Play Payments policy](https://support.google.com/googleplay/android-developer/answer/9858738)

## 16. Test execution evidence

- **TESTED.** Migration 009 ran twice against a disposable PostgreSQL-compatible PGlite database. SQL assertions passed for order uniqueness, provider and price mismatch, repeated activation, receipt reuse, early renewal, reversal and restricted privileges.
- **TESTED.** `npm run build` in `backend/` passed TypeScript checking. The focused Jest run passed 25 tests across four suites, covering mocked PayHero verification, website and historical waitlist HTTP behavior, premium enforcement and legacy billing. No tests here used provider credentials or moved money.
- **TESTED.** The existing Vite dashboard production build succeeded. Website HTTP tests checked the home, old-link redirect, checkout defaults, unsigned requests, callback path rejection, responsive and reduced-motion CSS rules, and checkout JavaScript parsing.
- **TESTED.** Android `:app:compileDebugKotlin --offline` succeeded with the final entitlement and purchase-gating changes using the cached Gradle distribution. The compiler reported existing warnings in other code paths.
- **TESTED.** Headless Chrome rendered the local public page at 390, 768 and 1440 CSS pixels. The hero used one column at the first two widths and two at desktop, the page had no horizontal overflow in those renders, and reduced-motion mode disabled the hero animation.
- **TESTED with simulated payments.** `checkout.integration.test.ts` exercises the deployed API contract through Express and the Supabase client against migration 009 in disposable PGlite. It covers the founder restriction, checkout disabled mode, server-owned prices, duplicate requests, callbacks, callback log redaction, polling, invalid and failed payments, unknown results, Android's entitlement endpoint, voice admission, reversals and SQL renewal logic. From `backend/`, run `npm test -- --runInBand checkout.integration`. The test replaces PayHero calls with simulated responses and uses synthetic account tokens. It never requests an STK Push or writes to hosted Supabase.
- **PARTIAL.** A real-device performance/accessibility audit, production Supabase magic link and physical-device checkout remain unverified. Provider fixtures are simulated and do not establish PayHero settlement behaviour.

## 17. Remaining blockers

- **NEEDS FOUNDER ACTION.** Confirm the PayHero settlement channel, securely configure its credentials, provide the founder’s existing Supabase UID through server settings, and approve the small transaction amount and test policy before any test charge.
- **BLOCKED.** Verify real KCB-channel amount, order and receipt fields from PayHero, callback delivery, cancellation, expiry, settlement and recovery before customer payments. Confirm the ledger shape if the status payload omits fields and uses the fallback. Uncertain dispatches, overlap cases and unmatched ledger entries need an operator support owner. Configure a reconciliation review cadence and a secure hosted log policy.
- **PARTIAL.** Complete durable AI allowances and operational metering with all three feature owners, run device/model acceptance, and verify Google Play release/compliance. Add public account creation only after the account onboarding workflow has been agreed and tested. Checkout currently uses an existing TuneMind account.
- **PARTIAL.** Review legal copy before paid activation. Explain M-Pesa data sharing with PayHero, KES price and expiry, manual renewal, cancellation, refund procedure and financial record retention/deletion. The existing published pages were preserved. Confirm any live receipts, support obligations and data handling with the appropriate owner.

## 18. Founder setup instructions

1. **PayHero dashboard.** Sign in to your PayHero account. Open **API Keys → Add new API Key**, label it for TuneMind, create it, and copy the **Basic Authorization Token** to your secure credential store. Put only the token in `PAYHERO_BASIC_AUTH_TOKEN`, without the `Basic ` prefix. The account login and M-Pesa PIN stay with you. [PayHero authentication instructions](https://docs.payhero.co.ke/docs/authorization)
2. **Payment channel.** Open **Payment Channels → My Payment Channels**. Choose the enabled M-Pesa collection channel you intend TuneMind to use. Record its numeric ID and confirm the intended business till/paybill or PayHero settlement destination, account approval, and how proceeds and fees appear in the account ledger. If the dashboard cannot establish the settlement arrangement, confirm it with PayHero support before testing. [PayHero channel documentation](https://docs.payhero.co.ke/docs/get-payment-channels)
3. **Render and Supabase.** In **Render Dashboard → TuneMind backend service → Environment**, add the token, `PAYHERO_CHANNEL_ID`, and a fresh random 64-character lowercase hexadecimal `PAYHERO_CALLBACK_SECRET`. Keep `TUNEMIND_PAYHERO_MODE=off`, `TUNEMIND_PAYHERO_LIVE_APPROVED=false`, `TUNEMIND_WEBSITE_PLANS_APPROVED=false` and `TUNEMIND_PLAY_PURCHASES_APPROVED=false`. Keep existing `SUPABASE_URL`, public `SUPABASE_ANON_KEY`, server-only `SUPABASE_SERVICE_ROLE_KEY` and auth verification configured. For local development use the project’s private `.env` setup. `.env.example` contains placeholders. Do not send credentials through chat or check them into Git.
4. **HTTPS callback and sign-in.** Use `TUNEMIND_CHECKOUT_PUBLIC_ORIGIN=https://tunemind.co` for the current HTTPS backend if deploying there, without a trailing slash. Each STK initiation sends `https://tunemind.co/api/v1/checkout/payhero/callback/<secret>` to PayHero. Verify reachability and log redaction. In **Supabase → Authentication → URL Configuration**, add `https://tunemind.co/subscribe` to redirect URLs. Verify sign-in email delivery and the magic-link template. Find the existing founder account in **Authentication → Users** and set its UID in `TUNEMIND_PAYHERO_TEST_USER_ID`.
5. **Migration and plans.** Verify migration 007 is present and deploy migration 009 to the controlled Supabase database. In `TUNEMIND_WEBSITE_PLANS_JSON`, define `PRO` and `ULTRA`, each with `amountKes` as an approved whole KES amount and `allowance` containing `version`, `dailyAgentLimit`, `monthlyAgentLimit`, `dailyVoiceMinutesLimit`, `monthlyVoiceMinutesLimit`, `maxContinuousVoiceMinutes`, `monthlyDeepResearchLimit`, `dailyForYouLimit` and `monthlyForYouLimit`. Enter approved positive integers and set Ultra equal or higher for each limit with at least one higher value. Approve a test policy and small test amount explicitly before changing either plan approval or checkout mode. Test values must be replaced with approved live policy values before production.
6. **Controlled transaction.** After separate approval for the exact charge, enable `TUNEMIND_PAYHERO_MODE=test` and the approved test plan. This mode is a TuneMind account restriction and submits a real STK request if configured against PayHero production. Open `/subscribe`, sign in with the founder account, select Pro and enter the founder’s M-Pesa number. Verify the prompt, authorisation, authenticated provider status, principal ledger entry, callback and one persisted Pro entitlement. Sign into Android with the same account and check all three AI entry points, allowances and expiry. Capture redacted evidence.
7. **Failure and reconciliation.** With approved test actions, exercise cancellation, timeout, missing/delayed callbacks and repeated callbacks. Use fixture payments for spoofing and amount mismatch. A missing reference or a provider timeout remains an open case. The billing operator should search PayHero using the TuneMind order ID and settle the status before allowing another attempt. Only record a reversal once PayHero confirms a full reversal or refund. Re-check the account’s entitlement after revoking the corresponding period.

## 19. Exact next action for the founder

**NEEDS FOUNDER ACTION.** In PayHero, identify the enabled M-Pesa channel and its numeric ID, create a TuneMind API credential, and enter both privately in Render. Keep checkout off. Confirm only that the channel and credential are configured. The next collaborative step is to agree to a specific small test charge and policy, then to run the founder-only test. No charge has been requested from PayHero or initiated.

## 20. Production release checklist

- [ ] Obtain redacted evidence of the exact customer scenario in Section 18, including Android recognition on the same account.
- [ ] Validate provider ledger and callback behavior, terminal states, concurrency, duplicate receipt handling, recoverable failures, reversals and hosted reconciliation support.
- [ ] Verify website mobile layout, keyboard flow, auth email, browser policies and rendered metadata on the host.
- [ ] Make the three approved allowance policies durable and enforce them server-side. Confirm provider access, effective costs, safe fallbacks and test-mode separation.
- [ ] Confirm final prices, plan capacity, legal/support copy, production Play availability, policy treatment and payment privacy handling.
- [ ] Get explicit production approval. Set the actual live policy and enable both live mode and the live approval flag only after checks pass. Confirm free features, legal and account deletion regressions.

## 21. International payments expansion readiness

**DEFERRED.** The independent provider interface, immutable orders and account entitlement periods give another provider an integration point. The current route, currency constraints, phone validation and customer UI are intentionally Kenya-first. International support will require market-specific price/currency snapshots, a new adapter and verification lifecycle, country availability, refund rules, provider-specific reconciliation, and review of Play rules for each market.
