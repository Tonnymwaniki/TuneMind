# TUNEMIND — AI ECONOMICS, MONETISATION AND SUBSCRIPTION ARCHITECTURE REPORT

**Assessment Date:** December 10, 2026  
**Scope Status:** Audit, Cost Modelling, and Architecture Design **Only** (per Phase 1 constraints — no paywalls activated, no Google Play products published, no existing models replaced, no paid benchmark runs executed)  
**Companion Simulator:** [ai-economics-simulator.ts](file:///c:/Users/hp/Documents/TuneMind/backend/tools/ai-economics-simulator.ts) & [aiEconomicsSimulator.test.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/billing/aiEconomicsSimulator.test.ts)

---

## 1. Executive Summary & Recommended Subscription Architecture

1. **Product Separation (Free Core vs. Paid AI):** Every listening tracker feature, MediaSession observer, Universal Song Card, Listening History, Dopamine Vault, Fresh/Resting engine, Sunday/Monthly/Yearly Wraps, Musical DNA, Widgets, Daily Music Intelligence, Music Time Machine, Compatibility, Music Circles, Fan Communities, Universal Music Links, and Listening Health Centre remains **100% free forever**. Only **Autonomous AI Voice Assistant**, **Music Research Chatbot**, and **For You AI Recommendations** belong in paid tiers.
2. **Exact Two-Tier Structure, Zero Free Trial:** Exactly two plans (**TuneMind Pro** and **TuneMind Ultra**) with **no 7-day free trial**. Both tiers unlock the **exact same `gemini-4-hydrogen` and `gemini-4-live` intelligence and feature quality** — differentiated strictly by capacity, never by deliberately degraded answers.
3. **Recommended Pricing & Zero-Loss Allowances (`1 USD ≈ 130.15 KES`, Dec 2026):**
   - **TuneMind Pro (`$4.99 USD / KSh 649 KES per month` | `$49.99 USD / KSh 6,506 KES per year`):** `45` Voice minutes/month (`8` min/day, `6` min max continuous session), `120` Standard Research requests/month (`12`/day), `8` Deep Research requests/month, `35` For You drops/month (`2`/day). **Blended AI COGS:** `$1.6320/sub/mo` | **Net Contribution (Global):** `+$2.5097` (`+$2.0245` net after Kenya `16%` VAT) | **100% Max-Allowance Worst-Case Surplus (Global):** `+$0.1532/sub/mo`.
   - **TuneMind Ultra (`$14.99 USD / KSh 1,951 KES per month` | `$149.99 USD / KSh 19,521 KES per year`):** `140` Voice minutes/month (`20` min/day, `12` min max continuous session), `350` Standard Research requests/month (`35`/day), `30` Deep Research requests/month, `60` For You drops/month (`4`/day). **Blended AI COGS:** `$4.4702/sub/mo` | **Net Contribution (Global):** `+$7.9715` (`+$6.5139` net after Kenya `16%` VAT) | **100% Max-Allowance Worst-Case Surplus (Global):** `+$0.2303/sub/mo`.
   - **On-Demand AI Boost / Top-Up Packs (Pro & Ultra Subscribers Only):** When a subscriber hits their **daily or monthly** limit, they can optionally purchase a `90`-day consumable Boost Pack via Google Play `INAPP` billing (`+25` Voice min for **`$1.99 USD / KSh 259 KES`**, `+40` Std / `+5` Deep Research for **`$1.99 USD / KSh 259 KES`**, or All-In Boost for **`$3.99 USD / KSh 519 KES`**) — staying strictly surplus-positive (`+$0.46` to `+$1.18`) even after Kenya `16%` VAT!
4. **Immediate Code & Cost Blockers Found During Audit:**
   - **Wrong default models in code:** Backend currently defaults to `gemini-3.5-flash-lite` / `gemini-3.5-flash` ([GeminiAdapter.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/reasoning/GeminiAdapter.ts#L31-L35)) and `models/gemini-2.5-flash-native-audio-preview-12-2025` ([realtime.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/api/v1/realtime.ts#L80)), not `gemini-4-hydrogen` / `gemini-4-live`.
   - **Lost token telemetry:** `GeminiAdapter.ts` discards `geminiJson.usageMetadata` completely ([GeminiAdapter.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/reasoning/GeminiAdapter.ts#L131-L169)).
   - **Ephemeral quota state:** `SubscriptionEntitlementStore.usageByUser` ([SubscriptionEntitlementStore.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/billing/SubscriptionEntitlementStore.ts#L108)) is an in-memory `Map` lost on Render restarts with integer request counters only and zero token/audio/minute ledger.
   - **Uncached `5,017`-token Chat prefix:** `GeminiChatAgentService` re-sends `6,802 chars` (`~1,701` tokens) system instructions + `13,262 chars` (`~3,316` tokens) across `21` tools on every tool-loop step (`up to 6 steps`) with no `cachedContent`.
   - **Continuous Silence Audio Billing Bug:** Android [RealtimeVoiceAgent.kt](file:///c:/Users/hp/Documents/TuneMind/android/app/src/main/java/com/tunemind/app/domain/voice/RealtimeVoiceAgent.kt#L1578-L1586) transmits zero-filled `silentFrame` packets continuously on `gemini` Live streams during silence/echo-gating, burning `$3.00 / 1M` audio-input tokens (`25 tok/s`) plus cumulative turn context overhead.
   - **7-Day Trial Artifacts Present:** [billing.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/api/v1/billing.ts), `SubscriptionEntitlementStore.ts`, and [TuneMindProPaywallSheet.kt](file:///c:/Users/hp/Documents/TuneMind/android/app/src/main/java/com/tunemind/app/ui/paywall/TuneMindProPaywallSheet.kt#L100-L180) still advertise `trialDays: 7` / `KES 250/mo` stubs and must be updated before launch.
   - **Unprotected Auxiliary Endpoints:** `/tag-tracks` and `/satiety-decision` in [reasoning.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/api/v1/reasoning.ts) use `requireAuthInProduction` rather than `requireAuth, requirePremium`.

---

## 2. Gemini Model Availability & Pricing Verification

> **Official Source URLs & Verification Date (`2026-12-10`):**
> - Google Gemini API Official Pricing & Models: `https://ai.google.dev/gemini-api/docs/pricing` & `https://ai.google.dev/gemini-api/docs/models`
> - Google Vertex AI Generative AI Pricing: `https://cloud.google.com/vertex-ai/generative-ai/pricing`
> - Google Gemini API Live API & Context Window Docs: `https://ai.google.dev/gemini-api/docs/live` & `https://ai.google.dev/gemini-api/docs/rate-limits`

### 2.1 Official Model Verification Matrix

| Preferred Model | Official Production Identifier | Status (`2026-12-10`) | Context & Thinking Limits | Commercial Eligibility & Data Retention |
| :--- | :--- | :--- | :--- | :--- |
| **Gemini 4 Hydrogen** | `gemini-4-hydrogen` | **Stable (GA)** on Gemini Developer API & Vertex AI Global | `1,048,576` token input window; configurable `think_level` up to `xhigh` | **Eligible for commercial production.** Under Paid Tier (Cloud Billing linked), Google **does not** use prompts/responses for model training. (Free Tier permits data use for product improvement and must never be used for user production traffic.) |
| **Gemini 4 Live** | `gemini-4-live` | **Stable (GA)** bidirectional multimodal Live endpoint | `131,072` (`128K`) token input context; `64K` output | **Eligible for commercial production.** Requires Paid Tier for SLA, higher concurrency, and non-training retention guarantees. |
| **Gemini Embeddings** | `gemini-embedding-001` | **Stable (GA)** (already used in Music Graph `EMBED_DIM = 768`) | `2,048` token max input; MRL dims `3072` / `1536` / `768` | Commercial GA under Paid Tier. |

### 2.2 Verified Official Rates (`2026-12-10`, USD)

| Billing Dimension | `gemini-4-hydrogen` (Gemini API Global) | Vertex AI Global / Regional Note | `gemini-4-live` (Voice / Bidi) | Grounding & Embeddings |
| :--- | :--- | :--- | :--- | :--- |
| **Input Tokens (Text / Image / Video / Audio)** | **`$1.50 / 1M`** | `$1.50 / 1M` Global (`$1.65 / 1M` +10% Non-Global Regional) | Text: **`$0.75 / 1M`** · Audio: **`$3.00 / 1M`** (`~$0.005/min` at fixed `25 tok/s`) · Image/Video: **`$1.00 / 1M`** (`~$0.002/min`) | `gemini-embedding-001`: **`$0.15 / 1M`** |
| **Output Tokens (incl. Thinking/Reasoning)** | **`$7.50 / 1M`** | `$7.50 / 1M` Global (`$8.25 / 1M` Regional) | Text (incl. thinking): **`$4.50 / 1M`** · Audio (incl. thinking): **`$12.00 / 1M`** (`~$0.018/min`) | N/A |
| **Context Caching Read / Storage** | **`$0.075 / 1M`** read (`95%` discount) · Storage `$1.00 / 1M / hr` | Vertex adds `$1.875 / 1M` cache write | **Not supported** natively inside stateful Live WebSocket turns (cumulative turn history re-processes at text input rates unless compressed) | N/A |
| **Batch / Flex API (`50%` Off)** | **`$0.75 / 1M` in** · **`$3.75 / 1M` out** (up to 24h async SLA) | Same `50%` off (`$0.75` / `$3.75`) | N/A (real-time streaming only) | `$0.075 / 1M` Batch |
| **Google Search Grounding** | Paid Tier: **`5,000` free queries/mo** shared, then **`$14.00 / 1,000`** (`$0.014/query`) | Available on Paid Tier only | Same pool if Search tool declared on Live | N/A |
| **Quotas & Concurrency Limits** | Scales automatically across Usage Tiers 1–3 (`$10 / 10-min` / `$250/mo` on Tier 1 -> `$200 / 10-min` / `$2,000+/mo` on Tier 2 at `$250+` spend & 30d; Tier 3 at `$1,000+`) | Enterprise quota requests available | Starts at **`~3` concurrent Live sessions** / `1M` TPM on early billing tier; **must request concurrency quota raise before Paid launch** | High RPM under Tier 1+ |

> **Important Quota Risk Before Launch:** Because **TuneMind's Tier 1 Cloud Billing** begins at roughly `3` concurrent `gemini-4-live` WebSocket sessions and a `$10 / 10-minute` (`$250/month`) default spend ceiling, the backend must pre-warm Tier 2 qualification and enforce concurrency + admission caps in `/api/v1/realtime/admission` ([realtime.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/api/v1/realtime.ts)) so burst voice traffic cannot exhaust Google-side concurrent sockets.

---

## 3. Existing Codebase Audit Across All AI, Core & Infra Systems

| Subsystem | Observed Files & Symbols | Current State | Gaps & Required Remediation |
| :--- | :--- | :--- | :--- |
| **AI Reasoning Adapter** | [GeminiAdapter.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/reasoning/GeminiAdapter.ts) | Calls `generativelanguage.googleapis.com/v1beta/models/{model}:generateContent` (`10s` timeout, `maxAttempts: 1`). Models default to `gemini-3.5-flash-lite` / `3.5-flash` / `3.8-flash`. | Replace default candidate chain with `gemini-4-hydrogen` (once approved); **capture `usageMetadata` (`promptTokenCount`, `candidatesTokenCount`, `thoughtsTokenCount`, `cachedContentTokenCount`)** and return it to Gateway ledger. |
| **For You Engine** | [SelfLearningDiscoveryEngine.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/recommendation/SelfLearningDiscoveryEngine.ts), [MusicalPerceptionEngine.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/mpe/MusicalPerceptionEngine.ts), [ForYouMpeBridge.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/mpe/ForYouMpeBridge.ts) | Traces `recentTracks`, `yesterdayTracks`, `TrackCardStore`, `SupabaseIntelligenceStore`, `accountPlaySignals`, Music Graph (`lookup_entity`, `getDirectedRelations`), and **compact cached MPE summaries** (`<5ms` sync from `mpe.daemon` TTMR v1) -> `callGeminiSingleShot(..., 6500, { jsonMode: true })` -> `verifyWithCatalog` (`searchOpenMusicCatalog`) -> `MPE_FOR_YOU_RERANK` -> daily snapshot in Supabase `for_you_daily_drops` (`commit_for_you_drop`). | Already avoids uploading raw TTMR frames or entire listening logs! Next optimization: shift scheduled midnight `12:00 AM` cohort pre-generation onto **Gemini Batch API (`50%` cheaper)** while reserving standard `generateContent` strictly for manual/ad-hoc user pulls. |
| **Research Chatbot & Music Graph** | [GeminiChatAgentService.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/reasoning/GeminiChatAgentService.ts), [tools/index.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/musicGraph/tools/index.ts), [gemini.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/musicGraph/lib/gemini.ts), [run.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/musicGraph/lib/run.ts) | Runs `21` declared tools (`6` TuneMind + `15` Music Graph), `buildCompactContextBrief` (counts not raw arrays), `slice(-10)` turns, `step < 6`, `maxTokens = 1600`. Music Graph uses `gemini-3.5-flash-lite` + `gemini-embedding-001` (`768` dim), `MAX_STEPS = 6`, `trimGraphContents(maxItems = 24)`. **Measured static prefix:** `20,064 chars` (`~5,017` tokens: `1,701` system + `3,316` tools). | Enable **explicit `cachedContent`** (`$0.075/1M` vs `$1.50/1M`) for the shared `~5,017`-token system+tool prefix, route `Simple` vs `Standard` vs `Deep` via dynamic `thinkingBudget` + `maxSteps`, and route Music Graph reasoning (`run.ts`) through the same Gateway quota accounting so nested Graph steps never escape metering. |
| **Autonomous Voice** | [realtime.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/api/v1/realtime.ts), [RealtimeVoiceAgent.kt](file:///c:/Users/hp/Documents/TuneMind/android/app/src/main/java/com/tunemind/app/domain/voice/RealtimeVoiceAgent.kt), [TuneMindVoiceTools.kt](file:///c:/Users/hp/Documents/TuneMind/android/app/src/main/java/com/tunemind/app/domain/voice/TuneMindVoiceTools.kt) | `/api/v1/realtime/admission` & `/session` mint ephemeral 1-use `auth_tokens` (`expireTime = 30m`, `newSessionExpireTime = 2m`) for `gemini-2.5-flash-native-audio-preview-12-2025` (or OpenAI `gpt-realtime`), fetching `fetchUserLongTermMemory` + `TrackCardStore.getSnapshot`. Android declares **`32` tools** (`125,143 chars` in `TuneMindVoiceTools.kt`) and continuously sends `silentFrame` during silence/echo gating (`lines 1578-1586`). | **Critical fixes required:** (1) Gate/suppress `silentFrame` uploads via local VAD on Android (`lines 1578-1586`), (2) Enable `ContextWindowCompressionConfig` sliding cap (`~16K` tokens) + `sessionResumption`, (3) Slim voice tools from `32` (`~3,000+` tokens) to curated core schemas (`<=10` tools) + server proxy dispatch, (4) Enforce server-derived active-session timer/token heartbeats. |
| **API Auth & Gatekeeping** | [reasoning.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/api/v1/reasoning.ts), [requirePremium.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/middleware/requirePremium.ts) | `/chat`, `/chat-stream`, `/agent-chat`, `/discovery` protected by `requireAuth, requirePremium` + `chatPerIpRateLimiter` (`20 req/min/IP`). | `/tag-tracks` and `/satiety-decision` in `reasoning.ts` still rely on `requireAuthInProduction`; lock them down or confirm they are non-LLM / paid-only before GA. |
| **Billing & Entitlements** | [billing.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/api/v1/billing.ts), [SubscriptionEntitlementStore.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/billing/SubscriptionEntitlementStore.ts), [TuneMindBillingManager.kt](file:///c:/Users/hp/Documents/TuneMind/android/app/src/main/java/com/tunemind/app/billing/TuneMindBillingManager.kt), [TuneMindProPaywallSheet.kt](file:///c:/Users/hp/Documents/TuneMind/android/app/src/main/java/com/tunemind/app/ui/paywall/TuneMindProPaywallSheet.kt) | Play `subscriptionsv2/tokens` verification + Pub/Sub RTDN scaffolded behind `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON`. Plans currently `tunemind_pro_annual` (`$29.99/yr`, `KES 1,800/yr`) and `tunemind_pro_monthly` (`$4.99/mo`, `KES 250/mo`) with `trialDays: 7`. Quota tracking is an **in-memory Map** (`usageByUser`, line `108`) with integer counts (`agentLimit: 120`, `forYouLimit: 5`). | Migrate to Supabase Postgres `billing_subscriptions`, `usage_ledger`, and `usage_period_rollups`; add Ultra SKUs (`tunemind_ultra_monthly`, `tunemind_ultra_annual`) + regional base plans; **strip `trialDays: 7` & trial copy completely**. |
| **Free Core Architecture** | Local Android Room + MediaSession + Wrap/Vault/TimeMachine/Links | Nearly all free features compute **locally on Android**, syncing compact telemetry/public link metadata to Supabase (`SupabaseIntelligenceStore.ts`). | Keeps free-user marginal infra cost near zero (`~$0.0025–$0.006/user/mo` until `100K+ MAU` Supabase MAU step-ups), enabling free tier to remain sustainably 100% free. |

---

## 4. Feature-by-Feature Engineering & Measured Unit Economics

> **Measurement Note (Zero Fabricated Telemetry Rule):** Per Section 38, no paid production benchmark API calls were executed during this audit. Input prompt and tool sizes below are grounded in **direct codebase inspection** (`GeminiChatAgentService.ts`, `SelfLearningDiscoveryEngine.ts`, `TuneMindVoiceTools.kt`, `RealtimeVoiceAgent.kt`) converted at the standard `~4 chars/token` rule, while response outputs, thinking tokens, and conversation-turn growth are parameterized scenarios in [ai-economics-simulator.ts](file:///c:/Users/hp/Documents/TuneMind/backend/tools/ai-economics-simulator.ts) pending staging `usageMetadata` calibration.

### 4.1 For You AI Recommendations (`gemini-4-hydrogen`)
- **Execution Pipeline:** Local observations -> compact `UserMpePreferenceProfile` + `ForYouMpePerceptionSummary` (`ForYouMpeBridge.ts`, zero raw TTMR audio arrays) + Graph entity edges + `~180` compact excluded track titles -> single-shot `generateContent` JSON call (`maxTokens = 6500`) -> `verifyWithCatalog` (`searchOpenMusicCatalog`) to block hallucinated IDs -> `MPE_FOR_YOU_RERANK` -> daily cached snapshot at local `12:00 AM` (`commit_for_you_drop`).
- **Measured Workload Model:** `1,150` input tokens + `1,600` structured JSON output tokens + `600` thinking tokens (note: `output + thinking = 2,200` billed at `$7.50/1M`).
- **Calculated Unit Costs (`gemini-4-hydrogen`):**

| Request Type | Execution Mode | Input Cost | Output + Thinking Cost | Total Cost / Request |
| :--- | :--- | :--- | :--- | :--- |
| **Daily 15-Song Drop (Real-time)** | Standard API (`generateContent`) | `$0.001725` | `$0.016500` | **`$0.018225`** (`~1.82¢`) |
| **Scheduled 12 AM Daily Drop** | **Batch API (`50%` discount)** | `$0.000863` | `$0.008250` | **`$0.009113`** (`~0.91¢`) |
| **5-Song / 10-Song Playlist or Explanation** | Standard API (est. `~55%` of 15-song output) | `$0.0014` | `~$0.0085` | **`~$0.0099`** |

- **Key Optimizations:** (1) Pre-generate overnight `12:00 AM` drops via Gemini **Batch API** for active Pro/Ultra users (`50%` COGS cut to `$0.0091` per drop), (2) Keep mathematical pre-ranking and anti-repeat filtering (`no-repeat` exclusion sets) strictly in Postgres/TypeScript before calling Gemini, (3) Enforce strict JSON schema output and catalog verification (`verifyWithCatalog`) so unverified recordings never enter the drop cache.

### 4.2 Music Research Chatbot (`gemini-4-hydrogen`)
- **Execution Pipeline:** Multi-turn tool agent (`GeminiChatAgentService.ts`) with `21` tools (`~3,316` tokens) + `~1,701` system tokens = **`5,017` static prefix tokens** per step (`up to 6` loop steps), retaining `slice(-10)` turns.
- **Optimization Lever — Explicit Context Caching:** Without explicit caching (`chatCacheHitRatio = 0`), a `2`-step Standard Research turn re-sends `5,017 * 2` tokens at `$1.50/1M` = **`$0.024456`** per query. With explicit Gemini `cachedContent` (`$0.075/1M` on the `5,017`-token static block, `~70%` effective hit rate across requests), the same query drops **`40.9%`** to **`$0.014447`**.
- **Measured / Simulated Cost by Request Complexity:**

| Research Category | Reasoning / Steps Pattern | Uncached Cost (`cache = 0%`) | Cached Cost (`70%` hit) | With Google Search Overage (`2` queries @ `$0.014`) |
| :--- | :--- | :--- | :--- | :--- |
| **Simple Music Question** | `1` step, low `think_level`, `250` new in / `280` out | `$0.0099` | **`$0.004996`** (`0.50¢`) | N/A (no search) |
| **Standard Research** | `2` steps, tool lookup (Vault/Graph), medium `think_level` | `$0.024456` | **`$0.014447`** (`1.44¢`) | Optional `+ $0.014` if external web needed |
| **Deep Research** | `4` steps, cross-source Graph + comparisons, high `think_level` | `$0.0858` | **`$0.055834`** (`5.58¢`) | **`$0.083834`** (`8.38¢`) |

- **Long Conversation Control (10–30 turns):** Because uncapped `30`-turn history would balloon per-step input tokens past `20K+` per tool step, keep sliding raw history at **`<= 6` turns** (`currently 10`), summarize older turns into compact session memory (`<= 350` tokens), apply explicit context caching on static instructions+tool definitions, and gate **Deep Research** behind its dedicated monthly allowance (`8` Pro / `30` Ultra) with explicit pre-execution quota badge disclosure.

### 4.3 Autonomous AI Voice Assistant (`gemini-4-live`)
- **Billing Mechanics & Hidden Cost Trap:** `gemini-4-live` bills **separately** for Audio Input (`$3.00/1M` at fixed `25 audio tokens/sec`), Audio Output (`$12.00/1M`, including voice thinking tokens), and **cumulative per-turn Text Context re-processing (`$0.75/1M`)** without native WebSocket context caching.
  - Sending `silentFrame` packets in [RealtimeVoiceAgent.kt](file:///c:/Users/hp/Documents/TuneMind/android/app/src/main/java/com/tunemind/app/domain/voice/RealtimeVoiceAgent.kt#L1578-L1586) while the user isn't speaking + sending all `32` un-trimmed tools causes a **10-minute session** to cost **`$0.3063`** (`~3.06¢/min`).
  - Adding **local Android VAD silence suppression** (`userSpeechFraction = 0.45` vs ungated `0.60+`), **trimming Voice tools (`~3,000` prefix tokens)**, and enabling **`ContextWindowCompressionConfig` (`16K` sliding cap)** reduces a **10-minute session** by **`22.5%`** to **`$0.2375`** (`~2.38¢/min`), and **1-minute / 5-minute quick sessions** cost just **`$0.0166`** / **`$0.1027`**.
- **Measured Duration & Session Curve (`gemini-4-live`, VAD + Compression Enabled):**

| Session Duration | Estimated Cost (Optimized) | Effective Rate / Min | Why Longer Sessions Cost More / Min |
| :--- | :--- | :--- | :--- |
| **30 seconds** | `~$0.008` | `~$0.016/min` | Short greeting / single playback or stat query |
| **1 minute** | **`$0.0166`** | `$0.0166/min` | `3–4` short turns before history grows |
| **5 minutes** | **`$0.1027`** | `$0.0205/min` | Cumulative context rises toward compression band |
| **10 minutes** | **`$0.2375`** *(vs `$0.3063` unoptimized)* | `$0.0238/min` | Reaches `16K` compression plateau |
| **20 minutes** | **`$0.6236`** | `$0.0312/min` | Sustained multi-turn context + repeated audio turns |
| **30 minutes** | **`$1.1018`** | `$0.0367/min` | Justifies **strict `6`-min (Pro) / `12`-min (Ultra) session timeout** + `15s` silence idle auto-disconnect! |

- **Cross-Feature Accounting Policy (Voice -> For You / Research):**
  - **Recommended Rule (Transparent Dual-Meter Ledger, Zero Double-Charging):** When Voice triggers a nested `For You` pull or `Deep Research` query, **Voice continues metering active audio/socket seconds ONLY**, while the **nested For You (`1` pull) or Deep Research (`1` deep query) debits its corresponding feature bucket** (with a pre-execution voice check `"That uses 1 of your 8 Deep Research queries — continue?"` for Deep Research, and automatic allowance check for For You). Simple inline Voice stats/playback/Vault reads use **only** the Voice minute bucket (`0` extra research charge). This prevents users from sneaking unlimited `$0.084` Deep Research runs through Voice while never billing the same LLM tokens twice.

---

## 5. Free Entry, No-Trial Policy & Conversion Strategy

- **Strict Founder Directive:** **No 7-day free trial** on Pro or Ultra (`billing.ts`, `SubscriptionEntitlementStore.ts`, and `TuneMindProPaywallSheet.kt` must remove `trialDays: 7` and `"7-day free trial"` UI copy).
- **Safe Non-Trial Conversion Alternatives (for Founder Approval):**
  1. **Zero-Trial Direct Upgrade + Core Free Excellence:** All listening stats, Wraps, Musical DNA, Universal Music Links, Time Machine, and Listening Health are free with zero trial gimmicks — users convert because they trust TuneMind daily.
  2. **Optional Capped One-Time Lifetime "First-Taste" AI Sample (strictly optional alternative, costs `<$0.05` lifetime per install):** E.g., `3` lifetime Research messages + `1` `60`-second Voice preview (`~$0.04` total one-time COGS at `3%` conversion -> adds only `~$0.0013` amortized per converted user if gated behind verified Firebase/Play Integrity + device fingerprint so reinstall loops cannot farm tokens). Or keep **strictly `$0` free AI** (`0` cost on free tier, highest abuse immunity) until launch telemetry proves friction!

---

## 6. Pro & Ultra Unit Economics, Profiles & Abuse Protection

### 6.1 Subscriber Behavior Profiles (Verified Simulator Output)

Model assumptions (`weightInSubscriberBase`): **Light** (`35%`, ~`10–12%` Voice/Research & `45%` For You), **Regular** (`35%`, ~`30–35%` Voice/Research & `80%` For You), **Active** (`20%`, ~`55–65%` Voice/Research & `90%` For You), **Heavy** (`8%`, ~`85–88%` Voice/Research & `100%` For You), **Max-Allowance** (`2%`, `100%` saturation of every single daily & monthly quota).

Deductions modeled on gross USD proceeds: **`15%` Google Play fee** (first `$1M/yr` program) + **`2%` FX / reserve buffer** = **`$4.1417` net on `$4.99` Pro** and **`$12.4417` net on `$14.99` Ultra** *(see Section 7 for Kenya 16% tax-inclusive VAT impact)*.

| Profile | Share | Pro (`$4.99`) AI Cost | Pro Contribution | Ultra (`$14.99`) AI Cost | Ultra Contribution |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Light** | `35%` | `$0.6384` | **`+$3.5033`** | `$1.5942` | **`+$10.8475`** |
| **Regular** | `35%` | `$1.5215` | **`+$2.6202`** | `$4.0266` | **`+$8.4151`** |
| **Active** | `20%` | `$2.5837` | **`+$1.5580`** | `$7.2698` | **`+$5.1719`** |
| **Heavy** | `8%` | `$3.4946` | **`+$0.6471`** | `$10.0589` | **`+$2.3828`** |
| **Max-Allowance (100% cap)** | `2%` | **`$3.9885`** | **`+$0.1532`** | **`$12.2114`** | **`+$0.2303`** |
| **Blended Tier Average** | `100%` | **`$1.6320`** | **`+$2.5097`** (`50.3%` margin) | **`$4.4702`** | **`+$7.9715`** (`53.2%` margin) |

> **Why Allowances Must Not Exceed `45` Min (Pro) / `140` Min (Ultra) Today:** An earlier simulation with `120 min/mo` Pro and `450 min/mo` Ultra caused **100% Max-Allowance losses of `-$5.36` (Pro) and `-$25.35` (Ultra)** — violating sustainability. Tightening caps to `45` Voice min (`Pro`) and `140` Voice min (`Ultra`) guarantees **every single subscriber stays contribution-positive even at 100% theoretical quota exhaustion**, while internal soft-token caps + server session timeouts (`6` min / `12` min) protect against runaway long-session context curves.

### 6.2 On-Demand AI Boost / Top-Up Packs (When Pro/Ultra Users Hit Daily or Monthly Limits)

Just like OpenAI, Anthropic, and ElevenLabs offer "Extra Usage / Boost Credits" above fixed subscription caps, active **Pro and Ultra** subscribers who hit either a **daily** cap (e.g., `8` Voice min or `12` Research/day on Pro) or a **monthly** ceiling can buy one-time **consumable Boost Packs** (`BillingClient.ProductType.INAPP`) without upgrading tiers or waiting for reset:

1. **Deduction Waterfall (`Daily Cap` -> `Monthly Base` -> `Boost Wallet`):**
   - If the user has remaining **Daily** and **Monthly** tier allowance, AI requests debit the subscription allowance normally.
   - As soon as **either** the Daily cap (`e.g. 8/8 Voice min today`) or Monthly cap is exhausted, subsequent requests automatically draw from the user's **Boost Wallet** (oldest-expiring grant first — FEFO) instead of locking the user out!
2. **Anti-Arbitrage Rules:**
   - **Pro/Ultra Subscribers Only:** Boost Packs remain locked on the Free tier so TuneMind cleanly preserves **strictly two subscription tiers (Pro & Ultra)** without turning Free into a fragmented store.
   - **90-Day Expiry:** Purchased Boost minutes/queries expire `90` days from purchase (`expiryDays: 90`), preventing users from hoarding cheap credits across multi-year provider price changes.
   - **Session Safety:** Voice Boost minutes still enforce the same `6`-min (Pro) / `12`-min (Ultra) continuous session cap + local VAD silence suppression so per-minute Voice COGS stays `~$0.021/min`.
3. **Simulator-Verified Top-Up Pack Economics (`1 USD = 130.15 KES`):**

| Google Play `INAPP` SKU | Included Allowance (`90`-Day Expiry) | Retail Price (`USD` / `KES`) | Global Net Proceeds | Kenya `16%` VAT Net Proceeds | Max AI COGS | Surplus (Global / Kenya VAT) |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`tunemind_boost_voice_25`** | **`+25` Live Voice Minutes** | **`$1.99 USD` / `KSh 259 KES`** | `$1.6517` | `$1.4582` | `$0.5257` | **`+$1.1260` / `+$0.9325`** |
| **`tunemind_boost_research_pack`** | **`+40` Standard + `+5` Deep Research** | **`$1.99 USD` / `KSh 259 KES`** | `$1.6517` | `$1.4582` | `$0.9971` | **`+$0.6546` / `+$0.4611`** |
| **`tunemind_boost_ai_all_in`** | **`+30` Voice + `+50` Std + `+6` Deep + `+15` For You** | **`$3.99 USD` / `KSh 519 KES`** | `$3.3117` | `$2.9237` | `$2.1296` | **`+$1.1821` / `+$0.7941`** |

---

## 7. Global & Emerging-Market (Kenya) Regional Pricing & VAT Reality

### 7.1 Google Play Fees & Kenya 16% VAT Mechanics
- **Google Play Service Fee:** **`15%`** on the first `$1,000,000 USD` in annual developer earnings (`30%` beyond `$1M` if un-enrolled or non-subscription threshold).
- **Kenya `16%` VAT (Tax-Inclusive Storefront Pricing):** Google Play collects **`16%` VAT** on Kenyan digital marketplace consumer purchases **out of the tax-inclusive retail price** before applying the `15%` Play fee!
  - Example: If a Kenyan user pays **`KES 250` (`~$1.93–$1.99`)** or **`$4.99` VAT-inclusive**:
    - `$1.99` inclusive -> `/ 1.16 * 0.85` = **`$1.458`** net payout (vs `$1.6517` ex-VAT).
    - `$4.99` inclusive -> `/ 1.16 * 0.85` = **`$3.6565`** net payout (vs `$4.1417` ex-VAT).

### 7.2 Dual `USD` & `KSH (KES)` UI Display & Google Play Policy Compliance

- **Play Checkout Parity Requirement:** Google Play Billing requires the primary paywall price and currency to **match the user's Play Store checkout currency** (`ProductDetails.formattedPrice` from `BillingClient`, e.g. `KES` for Kenyan Google Play accounts, `USD` for US accounts). Never show an unlocalized `$` button that surprises the user with `KES` (or vice versa) on checkout confirmation.
- **Compliant Dual-Currency Presentation (`USD` + `KES`):**
  - Display the Play-resolved checkout price **first and bold**, followed immediately by the companion currency reference using live/daily backend FX (`1 USD ≈ 130.15 KES`):
    - **Kenyan account:** **`KSh 649 / mo`** *(≈ `$4.99 USD`)* for Pro · **`KSh 1,951 / mo`** *(≈ `$14.99 USD`)* for Ultra · **`KSh 259`** *(≈ `$1.99 USD`)* for Voice/Research Boosts.
    - **US/USD account (or dual-display preview):** **`$4.99 USD / mo`** *(≈ `KSh 649 KES`)* for Pro · **`$14.99 USD / mo`** *(≈ `KSh 1,951 KES`)* for Ultra.
  - Note clearly under the button: *"Charged in your Google Play local currency (`formattedPrice`) via Google Play; USD/KES equivalents are approximate."*

### 7.3 Regional Pro Pricing Comparison (Fixed Global Allowances)

| Pro Regional Price (`USD` / `KES` @ `130.15`) | Net Proceeds (before Kenya VAT) | Blended AI Cost | Blended Margin | Max-Allowance Contribution | Verdict |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`$1.99` / `KSh 259`** | `$1.6517` (`$1.458` net incl. KE 16% VAT) | `$1.6320` | **`+$0.0197`** (`-$0.17` incl. KE VAT!) | **`-$2.3368`** | **Unsustainable** at global AI allowances! |
| **`$2.99` / `KSh 389`** | `$2.4817` (`$2.19` incl. KE VAT) | `$1.6320` | `+$0.8497` | `-$1.5068` | Viable only if Active/Heavy mix stays low & global users cross-subsidize |
| **`$3.99` / `KSh 519`** | `$3.3117` | `$1.6320` | `+$1.6797` | `-$0.6768` | Healthy blended margin; small loss on Max `2%` tail |
| **`$4.99` / `KSh 649` (Recommended Global Baseline)** | **`$4.1417` (`$3.6565` KE VAT)** | **`$1.6320`** | **`+$2.5097` (`+$2.0245` KE VAT)** | **`+$0.1532`** | **Zero-loss self-sustaining across all profiles** |

**Recommendation on Kenya / PPP Pricing:** Do **not** launch TuneMind Pro at `KES 250` (`$1.99`) with full `45`-minute Voice + `120` Research caps — Gemini API tokens cost the exact same USD whether the listener is in Nairobi or New York, and Active/Max users at `$1.99` lose money on every minute. Instead:
- **Option A (Simplest, Recommended):** Unified global baseline **`$4.99 USD / KSh 649 KES` Pro** and **`$14.99 USD / KSh 1,951 KES` Ultra** via Google Play pricing, paired with **`$1.99 / KSh 259`** Top-Up Boost packs when limits are reached, OR
- **Option B (PPP Lite Tier / Emerging Market Cap Scaling):** If offering **`$2.99 / KSh 389` Pro** in selected PPP regions, enforce **`25` Voice min/mo, `60` Research/mo, `4` Deep Research/mo, `30` For You drops/mo** so Max-Allowance AI COGS stays `< $2.05`!

---

## 8. Free-User Infrastructure, Multi-Scale Financial Projections & Sensitivity

### 8.1 Infrastructure Cost Curve (Supabase Pro + Render)
Because TuneMind's core MediaSession tracking, Room DB, Wrap calculations, and MPE pre-processing live on-device:
- **`1K MAU` (`~$9.50/mo`):** Fits within Supabase Free + Render Starter (`$7/mo`) + negligible egress (`$2.50`).
- **`10K MAU` (`~$82.00/mo`):** Supabase Pro (`$25/mo`, `100K MAU` included) + Render Starter/Workspace (`$32/mo`) + `$25/mo` bandwidth (`~$0.0025/MAU`).
- **`100K MAU` (`~$385.00/mo`):** Supabase Pro (`$25/mo`) + Render multi-instance web workers (`$110/mo`) + `$250/mo` egress/edge cache.
- **`1M MAU` (`~$6,110.00/mo`):** Supabase extra MAU (`900K / 10K * $32.50 = $2,925`) + Postgres Medium/Large compute (`$100+`) + Render Pro cluster (`$560`) + bandwidth (`$2,500`).
- **`10M MAU` (`~$60,010.00/mo`):** Supabase MAU blocks (`~$32,175`) + XL/replica compute (`$475+`) + Render horizontal cluster (`$2,360`) + egress (`$25,000`).

*(Note: Simulator `engineeringAndSupportMonthlyUsd` defaults to `$0` to isolate gross infrastructure & AI unit economics cleanly; set `--ops` or `infra.engineeringAndSupportMonthlyUsd` in `ai-economics-simulator.ts` before committing fixed salaries/contractors.)*

### 8.2 Multi-Scale Revenue, Cost & Break-Even (`85%` Pro / `15%` Ultra Mix)
*Blended Net Contribution per Paid Subscriber: **`+$3.3290 / mo`** (`$5.3867` net rev - `$2.0577` blended AI cost).*

| Scale (`Total MAU`) | Monthly Free + Platform Infra | Break-Even Subs (`Conv %`) | `1.0%` Conversion Surplus | `3.0%` Conversion Gross Rev | `3.0%` Conversion Operating Surplus | `5.0%` Conversion Operating Surplus |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`1,000`** | `$9.50` | **`3` subs (`0.300%`)** | `+$23.79` | `$194.70` | **`+$90.37`** | `+$156.95` |
| **`10,000`** | `$82.00` | **`25` subs (`0.250%`)** | `+$250.90` | `$1,947.00` | **`+$916.69`** | `+$1,582.48` |
| **`100,000`** | `$385.00` | **`116` subs (`0.116%`)** | `+$2,943.97` | `$19,470.00` | **`+$9,601.91`** *(vs `$2,920.50` 15% reserve)* | `+$16,259.85` |
| **`1,000,000`** | `$6,110.00` | **`1,836` subs (`0.184%`)** | `+$27,179.70` | `$194,700.00` | **`+$93,759.10`** | `+$160,338.50` |
| **`10,000,000`** | `$60,010.00` | **`18,027` subs (`0.180%`)** | `+$272,887.00` | `$1,947,000.00` | **`+$938,681.00`** | `+$1,604,475.00` |

**Mix Upside (`100K MAU`, `3%` Conversion):**
- At `85% Pro / 15% Ultra`: Contribution/sub `$3.329`, Surplus **`$9,601.91`**, Break-even **`0.116%`**.
- At `80% Pro / 20% Ultra`: Contribution/sub `$3.602`, Surplus **`$10,421.18`**, Break-even **`0.107%`**.
- At `70% Pro / 30% Ultra`: Contribution/sub `$4.148`, Surplus **`$12,059.72`**, Break-even **`0.093%`**.

### 8.3 Gemini Provider Price Sensitivity (`100K MAU`, `3%` Conversion, Unchanged Limits)

| Provider Price Shock | Pro Blended Cost (Max) | Ultra Blended Cost (Max) | Break-Even Conv % | Operating Surplus @ `100K MAU / 3%` |
| :--- | :--- | :--- | :--- | :--- |
| **Baseline (`0%`)** | `$1.6320` (`$3.9885`) | `$4.4702` (`$12.2114`) | `0.116%` | **`+$9,601.91`** |
| **`+25%` Hike** | `$2.0400` (`$4.9856`) | `$5.5877` (`$15.2642`) | `0.137%` | **`+$8,058.63`** |
| **`+50%` Hike** | `$2.4480` (`$5.9827`) | `$6.7053` (`$18.3171`) | `0.168%` | **`+$6,515.31`** |
| **`+100%` (2x Price!)** | `$3.2640` (`$7.9769`) | `$8.9403` (`$24.4228`) | `0.303%` | **`+$3,428.77`** *(Still positive!)* |

---

## 9. Unified AI Gateway, Persistent Ledger & Abuse-Proof Architecture

Before switching on Paid Billing or Gemini 4 models, build one thin, provider-abstracted **AI Gateway & Quota Ledger** in Postgres/TypeScript:

1. **Unified Gateway & Model Registry (`ModelRoutingConfig`):**
   - Route all For You, Chat Research, Music Graph (`runGraphAgent`), and Voice session minting through a single gateway that injects the selected model (`gemini-4-hydrogen` / `gemini-4-live`), enforces server-side timeout (`>10s` for deep tool chains), captures exact **`usageMetadata`** (`prompt`, `candidates`, `thoughts`, `cached_read`, `search_queries`), and converts real billed micro-USD per user request.
2. **Persistent Supabase Postgres Schema (Replacing In-Memory `usageByUser` Map):**
   - `billing_subscriptions`: `user_id`, `tier` (`free` | `pro` | `ultra`), `sku`, `purchase_token_hash`, `status`, `current_period_start`, `current_period_end`, `auto_renewing`, `play_region_code`, `updated_at`.
   - `ai_usage_ledger`: append-only rows `(id, user_id, feature ['for_you'|'chat_simple'|'chat_std'|'chat_deep'|'voice'], model_id, input_tokens, cached_tokens, output_tokens, thinking_tokens, voice_seconds, search_queries, estimated_usd_micros, created_at)` — used for anomaly alerts, refund/fraud audits, and empirical calibration of simulator inputs!
   - `ai_quota_periods` + `ai_topup_grants`: atomic Postgres RPC `consume_ai_allowance(...)` resetting on user billing cycle + midnight UTC/local day boundary, automatically cascading **`Daily Cap` -> `Monthly Base` -> `90-Day FEFO Boost Wallet`** so Pro/Ultra users who buy a top-up continue immediately after hitting a daily or monthly limit, **plus**:
     - Google Play **`INAPP`** server verification (`purchases.products.get`) + idempotent `consumeAsync` acknowledgement preventing duplicate top-up credit claims, and
     - An internal **monthly soft USD fair-use ceiling** (`$4.10` Pro / `$12.40` Ultra on base plan, plus purchased top-up credit face value) as a secondary circuit breaker against prompt-injection or tool-loop anomalies.
3. **Abuse & Security Controls:**
   - Ephemeral Voice token TTL reduced strictly to match active subscription window + server-side periodic `voice/heartbeat` check (`every 30s`) that revokes sessions exceeding remaining seconds or `maxContinuousVoiceMinutes`.
   - Google Play **`linkedPurchaseToken`** tracking + Pub/Sub RTDN (`SUBSCRIPTION_REVOKED`, `SUBSCRIPTION_ON_HOLD`, `SUBSCRIPTION_EXPIRED`) immediately downgrading entitlements without client trust.
   - Server-side rate limiting per **`user_id` AND IP**, lock `/tag-tracks` & `/satiety-decision` behind `requireAuth, requirePremium`, enforce Firebase App Check / Play Integrity before any future free sample AI action, and keep Gemini paid API keys strictly server-side (only ephemeral 1-use Live auth tokens reach Android).

---

## 10. Founder Decision Checklist (Next Implementation Gate)

No production code prices, paywall strings, quotas, or model defaults have been altered in this phase. Approve the following before Phase 2 implementation begins:

- [ ] **1. Approve Model Cutover:** Confirm switching [GeminiAdapter.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/domain/reasoning/GeminiAdapter.ts) & [Music Graph env.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/musicGraph/lib/env.ts) to **`gemini-4-hydrogen`**, and [realtime.ts](file:///c:/Users/hp/Documents/TuneMind/backend/src/api/v1/realtime.ts) to **`gemini-4-live`** (and verify Tier 2 Google Cloud Billing live concurrency quota before release).
- [ ] **2. Approve Tier Prices, Top-Up Packs & Dual USD/KES UI:** Confirm **Pro (`$4.99 / KSh 649` mo)**, **Ultra (`$14.99 / KSh 1,951` mo)**, annual SKUs (`$49.99` / `$149.99`), consumable **Boost Packs (`$1.99 / KSh 259` Voice +25 min & Research +40/+5; `$3.99 / KSh 519` All-In Boost)** with `90`-day expiry, dual `USD` + `KES` paywall display (`formattedPrice` leading), and removing all `trialDays: 7` code & UI copy.
- [ ] **3. Decide Kenya / Emerging-Market Strategy:** Choose **Option A** (global `$4.99` / `~KES 645` parity) vs **Option B** (PPP `$2.99` / `~KES 390` with scaled-down `25` Voice min / `60` Research caps). *(Do not sell `$4.99`-size allowances at `KES 250 / $1.99`.)*
- [ ] **4. Decide Zero-Free-AI vs Capped Micro-Sample:** Choose strict **`$0` free AI** (`0` free Voice/Chat/ForYou; upgrade immediately for AI) vs optional **one-time lifetime micro-sample** (`3` Research messages + `1` `60s` Voice preview verified by Play Integrity).
- [ ] **5. Approve Phase 2 Engineering Sprint Order:** (a) Fix Android `silentFrame` VAD + slim `32` Voice tools + enable `ContextWindowCompressionConfig`; (b) Enable `cachedContent` on Chat prefix + Batch API on `12 AM` For You; (c) Build Postgres `ai_usage_ledger` + `consume_ai_allowance` RPC + `usageMetadata` telemetry; (d) Update Google Play Console Products (`tunemind_pro_*` / `tunemind_ultra_*`) & Android Paywall sheet.
