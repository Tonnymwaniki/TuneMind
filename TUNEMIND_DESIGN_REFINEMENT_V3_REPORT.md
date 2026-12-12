# TuneMind — Production Design Refinement V3 Report

**Date:** 12 December 2026  
**Scope:** Public Website (`backend/src/api/v1/publicWebsite.ts`), Vite Dashboard (`src/`), and Android Jetpack Compose Application (`android/app/src/main/java/com/tunemind/app/ui/`).  
**Visual Direction Preserved:** Deep molten-ember consumer music intelligence (`#120c0b` primary canvas, warm dark layered surfaces, concentrated `#ffb17b` / `#f5884f` ember accents, adaptive Compose palettes).

---

## 1. Existing Design Architecture

| Layer | Verified Implementation | Status |
| --- | --- | --- |
| **Public Website** | Server-rendered HTML/CSS/JS served by Express via `backend/src/api/v1/publicWebsite.ts` (`/`, `/launch.css`, `/subscribe`, `/checkout.js`, `/favicon.svg`), mounted in `backend/src/app.ts`. Historical `/waitlist` redirects to `/`. | **VERIFIED** |
| **Vite Dashboard** | Separate React 18 + Tailwind CSS v4 frontend under `src/App.tsx` and `src/index.css` (built with Vite 6). | **VERIFIED** |
| **Android Compose Theme** | `ui/theme/Color.kt` (`DeepObsidianAmber`), `TuneMindPalettes.kt` (4 circadian palettes + 5 mood profiles), `Shape.kt` (`TuneMindShapes`, `TuneMindButtonShape`), `Type.kt` (`TuneMindTypography`), `AdaptiveThemeEngine.kt`, `TuneMindTheme.kt`, and newly added `DesignTokens.kt` (`TuneMindSpacing`, `TuneMindRadii`, `TuneMindBorders`, `TuneMindMotion`, `rememberReducedMotion`). | **VERIFIED** |
| **Android Shared Components** | 22 components under `ui/components/`, including `SoftGlassCard.kt`, `BouncyPhysics.kt`, `FloatingGlassDock.kt`, `TuneMindTrackCard.kt`, `StudioAmbientBackground.kt`, `TuneMindLoaders.kt`, `SongProfileSheet.kt`, `VaultSongDetailSheet.kt`. | **VERIFIED** |
| **Prior Audits Reviewed** | `TUNEMIND_PRODUCTION_DESIGN_SECURITY_AUDIT.md` and `TUNEMIND_PUBLIC_LAUNCH_AND_PAYHERO_V1_REPORT.md`. All prior security, PayHero, and waitlist removal work was preserved without duplication. | **VERIFIED** |

---

## 2. Findings from Both Reference Videos

- **Video 5 ("20 AI Design Slop Indicators" — @charles.unemployed):** Applied as a diagnostic lens for intentionality rather than a rigid ban list. In TuneMind, the highest-impact issues were boxed-in borders around every card/control, redundant hairline dividers, generic `FontFamily.Serif` headings paired with overly tight negative tracking (`-0.4.sp` to `-0.6.sp`), forced periods on display headlines, and repetitive all-caps eyebrow badges.
- **Video 6 ("Day 4 of Removing AI Slop" — @charles.unemployed):** Guided concrete improvements in visual hierarchy, tonal surface layering, concentric nested corner geometry (`inner = outer - padding`), authentication flow polish (deterministic keyboard focus traversal, visible OAuth cancellation notices, inline legal links), and restrained motion that respects `prefers-reduced-motion` / Android animator scale.

---

## 3. Assessment of All 20 Design Indicators

| # | Indicator | Where Observed | Actual Problem? | Useful Purpose? | Changes Made / Status |
| --- | --- | --- | --- | --- | --- |
| **1** | **Excessive tags and pills** | `TuneMindPricingScreen.kt` (eyebrow pill, cadence/tier/boost badges); `src/App.tsx` (status/mode/palette pills); `ForYouDiscoveryView.kt` (region pills). | Yes on Pricing eyebrow and Vite dashboard. | Meaningful status chips (region selector, active tier, playback state) are useful. | Replaced decorative all-caps eyebrow pill in `TuneMindPricingScreen.kt` with a clean sentence-case header. Preserved functional status/region controls. **IMPLEMENTED** |
| **2** | **Excessive italics** | Only 1 occurrence in Android (`AgentChatTab.kt:1430` for markdown `*italic*`); none on public website or Vite dashboard. | No. | Markdown emphasis is legitimate. | Left unchanged. **VERIFIED** |
| **3** | **Generic serif font usage** | `PulseAgentScreen.kt:426` and `AgentChatTab.kt:382` used system `FontFamily.Serif`. | Yes — generic system serif clashed with TuneMind's modern sans-serif consumer identity. | No. | Replaced with clean `FontFamily.Default` display typography matching `TuneMindTypography`. **IMPLEMENTED** |
| **4** | **Excessive negative letter spacing** | `publicWebsite.ts` (`-.04em` on all headings); `StatsScreen.kt:389` (`-0.6.sp`); `PulseAgentScreen.kt:430`, `AgentChatTab.kt:386`, `DopamineVaultScreen.kt:739` (`-0.4.sp`). | Yes — visibly compressed words like "Subscriptions" and "understands" on compact screens. | Slight tightening on large display text is fine when restrained. | Relaxed web headings to `-0.025em` (`h1`) / `-0.018em` (`h2`) / `-0.01em` (`h3`); relaxed Android display titles to `-0.15.sp` / `-0.2.sp`; codified in `Type.kt`. **IMPLEMENTED** |
| **5** | **Overly detailed interfaces** | `ForYouDiscoveryView.kt` (double-nested card padding squeezing content); `DopamineVaultScreen.kt` (dense stacked controls); `src/App.tsx` (`h-screen overflow-hidden` clipping footer). | Yes where layout density caused clipping or cramped cards. | Rich listening stats and controls are core to TuneMind's value. | Removed double padding in `ForYouDiscoveryView.kt` Pro & Wildcard cards; fixed `min-h-screen` layout in `src/App.tsx`. Preserved all stats. **PARTIAL** |
| **6** | **Overusing dividers** | `publicWebsite.ts` (top border on every section + double line under `/subscribe` header); `ProfileScreen.kt` (20 `StudioHairlineDivider`s); `SettingsScreen.kt` (25). | Yes on `/subscribe` and section transitions; moderate on Profile/Settings. | Hairlines inside long lists aid scanning when restrained. | Removed section `border-top` dividers on public website in favor of alternating tonal bands (`--bg-canvas` / `--bg-band`). Profile/Settings full divider pass **DEFERRED** to P2 device QA. |
| **7** | **Excessive colour shades and opacity levels** | `publicWebsite.ts` (ad-hoc hex values throughout CSS); Android screens (20+ ad-hoc `Color.White.copy(alpha = ...)` values); `src/App.tsx`. | Yes — reduced maintainability and surface contrast consistency. | Semantic tonal steps are needed for dark UI depth. | Consolidated public website CSS into semantic `:root` design tokens (`--bg-canvas`, `--bg-band`, `--bg-surface`, `--bg-surface-raised`, `--border-subtle`, `--border-interactive`). Android token migration started via `DesignTokens.kt`. **PARTIAL** |
| **8** | **Borders around everything** | `publicWebsite.ts` (every step, feature, and plan card had a `1px solid #50362a` border); `PulseAgentScreen.kt` (16 `.border` calls); `TuneMindPricingScreen.kt` (4-sided border on sticky bottom deck); `StatsScreen.kt` (bordered unselected chips). | Yes — created a boxed-in SaaS look. | Borders remain helpful on focused inputs, secondary buttons, and featured/selected states. | Removed borders from static web feature/step/plan cards (kept subtle border on AI cards and interactive featured plan); removed redundant `.border` on `PulseAgentScreen.kt` Ask Chat card, unselected `StatsScreen.kt` horizon chips, and replaced 4-sided sticky bar border in `TuneMindPricingScreen.kt` with a top hairline. **IMPLEMENTED** |
| **9** | **Overly detailed diagrams** | `publicWebsite.ts` 5-step listening pipeline; Android charts (`ListeningStudioCards.kt`, `StatsScreen.kt`). | No on Android; web pipeline lacked brief plain-language descriptions. | Clear pipeline steps explain how TuneMind works across players. | Refined the web 5-step pipeline into concise, plain-language consumer cards without technical jargon. **IMPLEMENTED** |
| **10** | **Verbose text** | `publicWebsite.ts` hero & plan descriptions; `TuneMindPricingScreen.kt`. | Mild — plan comparison on web needed scannable structure rather than prose. | Privacy, M-Pesa, and feature disclosures must remain clear. | Tightened web copy and added scannable bullet lists for Free, Pro, and Ultra while preserving all legal/billing disclosures. **IMPLEMENTED** |
| **11** | **Decorative code breadcrumbs** | Not present on public website, Vite dashboard, or Android screens. | No. | N/A. | Clean — no change required. **NOT APPLICABLE** |
| **12** | **Excessive section numbering** | `publicWebsite.ts` had hidden CSS counters on `.steps`; no numbered sections elsewhere. | No — ordering genuinely matters in the 5-step listening pipeline. | Ordered steps (`01`–`05`) clarify the observation-to-insight flow. | Made step numbers explicit tabular numerals only inside the ordered "From listening to insight" flow; kept all other sections unnumbered. **IMPLEMENTED** |
| **13** | **Repetitive eyebrow labels** | `TuneMindPricingScreen.kt:199` (`TUNEMIND INTELLIGENCE`); `src/App.tsx` (uppercase `tracking-[0.2em]` labels). | Yes on Pricing screen and Vite dashboard. | Minimal context labels are fine when in sentence case. | Replaced Pricing all-caps eyebrow pill with clean sentence-case title. Full Vite dashboard eyebrow cleanup **DEFERRED** (secondary dev surface). **PARTIAL** |
| **14** | **Decorative dithering** | Not present across web or Android. | No. | N/A. | Clean — no change required. **NOT APPLICABLE** |
| **15** | **ASCII imagery** | Not present across web or Android. | No. | N/A. | Clean — no change required. **NOT APPLICABLE** |
| **16** | **Decorative squiggles** | Not present across web or Android. | No. | N/A. | Clean — no change required. **NOT APPLICABLE** |
| **17** | **Excessive monospace fonts** | Localized to `ViralShareCardPreview.kt` (receipt aesthetic), `AgentChatTab.kt` (code blocks), `ListeningHealthDialog.kt` (report), `src/index.css` (`code, pre`). | No. | Legitimate technical/receipt contexts. | Preserved unchanged. **VERIFIED** |
| **18** | **Excessive all-caps subtitles** | `TuneMindPricingScreen.kt:199`; `src/App.tsx`. | Yes on Pricing screen. | None on consumer titles. | Converted `TuneMindPricingScreen.kt` header to sentence case (`TuneMind AI` / `AI Boosts`). **IMPLEMENTED** |
| **19** | **Generic gradient backgrounds** | `publicWebsite.ts` `.visual` had a box-clipped radial gradient creating a visible rectangular seam behind the vinyl record. | Yes — visible rectangular artifact in desktop and mobile screenshots. | Restrained molten-ember radial glow on `.hero` strengthens brand identity. | Removed the box-clipped `.visual` gradient and refined `.hero` atmospheric radial ember falloff. Verified clean in after screenshots. **IMPLEMENTED** |
| **20** | **Periods in every title** | `publicWebsite.ts` `<h1>Music that understands you.</h1>`; `PulseAgentScreen.kt:385-406` (12 of 14 daily hero headlines + all 4 now-playing headlines ended with periods). | Yes — formulaic punctuation harmed headline rhythm. | Question marks remain natural on questions. | Removed forced periods from web `h1` ("Music that understands you") and all 16 declarative hero headlines in `PulseAgentScreen.kt`. **IMPLEMENTED** |

---

## 4. Website Changes (`backend/src/api/v1/publicWebsite.ts`)

- **P0 Bug Fix — `[hidden]` Override on `/subscribe`:** Added `[hidden]{display:none!important}` so `.button{display:inline-flex}` no longer forces `Check payment` and `Renew` buttons to appear when checkout is closed or inactive. Verified in before/after mobile screenshots.
- **Hero & Atmospheric Seam Fix:** Removed the clipped rectangular gradient on `.visual`, refined `.hero` molten-ember radial glow, removed forced period from `<h1>Music that understands you</h1>`, and added `.hero .wrap > * { min-width: 0 }` plus responsive `h1` clamp (`clamp(2.35rem, 6.4vw, 5.2rem)`).
- **Editorial Surface Hierarchy:** Replaced boxed borders on static cards and `border-top` dividers between sections with alternating tonal bands (`#120c0b` / `#19100e`) and elevated `#211512` surfaces.
- **Product Story & Plans:** Upgraded the 5-step listening pipeline (`01`–`05`) with plain-language descriptions, clearly distinguished **Autonomous AI Voice**, **Music Research Chat**, and **For You**, and structured **Free / Pro / Ultra** with scannable lists showing Free's complete core intelligence and Pro/Ultra differing by usage capacity without inventing prices or limits.
- **Favicon Route:** Added `GET /favicon.svg` (molten-ember disc SVG) and updated `/subscribe` CSP to `img-src 'self'`, eliminating `/favicon.ico` 404s.
- **Checkout Surface:** Wrapped `/subscribe` status and forms in a `.checkout-panel` surface with concentric inner field radii (`--radius-card: 1.25rem`, `--radius-field: 0.65rem`), removed the double divider under `<header>`, and added accessible field spacing/placeholders.
- **Vite Dashboard (`src/index.css`, `src/App.tsx`):** Added `@media (prefers-reduced-motion: reduce)` for CSS animations, gated the 65ms `waveTick` interval on `prefers-reduced-motion`, changed root container from `h-screen overflow-hidden` to `min-h-screen overflow-x-hidden` so the footer never clips, and aligned focus/footer accents with molten-ember (`#FFB17B`).

**Status:** **IMPLEMENTED AND TESTED**

---

## 5. Android Changes

- **`ForYouDiscoveryView.kt` (P0):** Eliminated double-nested padding (`18.dp + 18.dp = 36.dp`) on the Pro upsell card and (`18.dp + 16.dp = 34.dp`) on `WildcardCard` by passing `contentPadding` once to `SoftGlassCard`.
- **`PulseAgentScreen.kt` (P1):** Replaced generic `FontFamily.Serif` and `-0.4.sp` tracking on daily hero headlines with `FontFamily.Default` and `-0.15.sp`; removed forced periods from 16 hero headlines; removed redundant `.border` on the `Ask Chat` `SoftGlassCard`.
- **`AgentChatTab.kt` (P1):** Replaced generic `FontFamily.Serif` and `-0.4.sp` tracking on empty-state heading with `FontFamily.Default` and `-0.15.sp`.
- **`StatsScreen.kt` (P1):** Fixed `-0.6.sp` tracking on hero duration to `-0.2.sp`; aligned hero `SoftGlassCard` concentric geometry (`24.dp` outer, `16.dp` padding, `8.dp` inner chips/badge); removed redundant borders on unselected horizon chips.
- **`DopamineVaultScreen.kt` (P1/P0 a11y):** Fixed `-0.4.sp` tracking on section title to `-0.15.sp`; enlarged the Guide `IconButton` touch target from `30.dp` to `44.dp`.
- **`TuneMindPricingScreen.kt` (P1):** Replaced the bordered gradient all-caps eyebrow pill (`TUNEMIND INTELLIGENCE` / `AI BOOST TOP-UPS`) with a clean sentence-case header (`TuneMind AI` / `AI Boosts`); replaced the 4-sided border on the sticky bottom deck with a top `0.5.dp` `HorizontalDivider`.

**Status:** **IMPLEMENTED AND COMPILED** (real-device visual QA pending physical device/emulator).

---

## 6. Authentication Refinements (`ui/onboarding/OnboardingScreen.kt` & `/subscribe`)

- **P0 Fix — Visible OAuth Notice:** Rendered `authInfoNotice` on the main onboarding screen (`!showEmailSheet && !authInfoNotice.isNullOrBlank()`) so Google sign-in cancellation and timeout messages are no longer silently dropped.
- **P1 Fix — Deterministic Keyboard Focus Traversal:** Added explicit `FocusRequester` chain (`email` → `displayName` in Sign Up / `password` in Sign In → `Done` submit) inside the email bottom sheet.
- **P1 Fix — Inline Legal Links During Sign-Up:** Added clickable `Read Terms` (`onOpenLegal(1)`) and `Read Privacy Policy` (`onOpenLegal(0)`) links directly under the Sign-Up consent checkbox so users can review policies without abandoning the sheet.
- **P1 Fix — Concentric Preview Card Geometry:** Aligned the onboarding preview card to `20.dp` outer radius, `12.dp` padding, and `8.dp` inner radius via `TuneMindRadii.concentricInnerShape(TuneMindRadii.lg, 12.dp)`.
- **Web Subscription Sign-In (`/subscribe`):** Preserved anti-enumeration messaging and bearer-in-memory flow while fixing `[hidden]` visibility, field spacing, and focus outlines.

**Status:** **IMPLEMENTED AND COMPILED** (live Supabase OAuth & reset flows remain staging checks).

---

## 7. Design Token Changes

- **Web (`backend/src/api/v1/publicWebsite.ts`):** Consolidated colors, surface hierarchy, borders, concentric radii (`--radius-card`, `--radius-inner`, `--radius-field`, `--radius-action`), section spacing, and motion durations/easing into `:root` custom properties.
- **Android (`ui/theme/DesignTokens.kt`, `Type.kt`, `TuneMindTheme.kt`):**
  - Added `TuneMindSpacing` (`xxs=4.dp` through `xxl=32.dp`), `TuneMindRadii` (with `concentricInner` / `concentricInnerShape` helpers), `TuneMindBorders` (`hairline`, `subtle`, `focused`), `TuneMindMotion` (`150/260/420ms`), and `rememberReducedMotion()`.
  - Exposed `TuneMindTheme.spacing`, `TuneMindTheme.radii`, `TuneMindTheme.borders`, and `TuneMindTheme.motion`.
  - Completed `TuneMindTypography` in `Type.kt` with `displaySmall`, `titleLarge`, `titleMedium`, `titleSmall`, and balanced display `letterSpacing`.

**Status:** **IMPLEMENTED AND COMPILED**

---

## 8. Motion and Microinteraction Changes

- **Android (`ui/components/BouncyPhysics.kt`):** Updated `tactilePressScale` and `bouncyClickable` to honor `rememberReducedMotion()` (checking both `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` and `LocalAdaptiveTheme.current.animationDurationMs == 0`), disabling spring bounce animations when reduced motion is active.
- **Public Website (`publicWebsite.ts`):** Added restrained hover transitions (`160ms cubic-bezier(.22,1,.36,1)`) on links, buttons, and feature cards, all cleanly disabled under `@media(prefers-reduced-motion:reduce)`. Kept hero meter pulse finite (2 iterations) and disabled under reduced motion.
- **Vite Dashboard (`src/index.css`, `src/App.tsx`):** Added `@media (prefers-reduced-motion: reduce)` CSS overrides and gated the 65ms `waveTick` loop on `matchMedia('(prefers-reduced-motion: reduce)')`.

**Status:** **IMPLEMENTED AND TESTED**

---

## 9. Skills Discovered and Used

| Source / Skill | Capabilities | Status |
| --- | --- | --- |
| **Installed: `a11y-debugging` & `chrome-devtools`** (`chrome-devtools-plugin`) | Accessibility auditing (web.dev guidelines, focus states, tap targets, contrast) and Chrome automation. | **VERIFIED** (guided accessibility audit; local headless Chrome used directly for before/after screenshots) |
| **Installed: `context7-mcp`** | Up-to-date framework/library documentation lookup. | **VERIFIED** (available; existing Compose/Express APIs sufficed) |
| **Installed: `redesign-screen` / `best-practices`** (`mobbin`) | Real-app UI pattern benchmarking. | **VERIFIED** (available; not needed for targeted code-level token/a11y fixes) |
| **Repo `.agents/skills` (`skills-lock.json`)** | `ad-creative`, `brag`, `code-film`, `fal-audio-generation` (marketing/video/audio skills; no UI hardening skill). | **VERIFIED** |
| **Marketplace Official Candidate 1: Android CLI** (`antigravity-plugins-official/plugin/android-cli-plugin`) | Official Google Android development CLI & skills (including edge-to-edge and Compose workflows). Install via Agent Marketplace card (requires user approval; not installed automatically). | **DEFERRED** (user approval required) |
| **Marketplace Official Candidate 2: Google Developer Knowledge** (`antigravity-plugins-official/plugin/google-developer-knowledge`) | Official Google documentation retrieval across Android, Web, and Gemini. Install via Agent Marketplace card (requires user approval; not installed automatically). | **DEFERRED** (user approval required) |

---

## 10. Accessibility Review

- **Verified & Fixed:**
  - `/subscribe` hidden interactive controls (`Check payment`, `Renew`) are now properly hidden via `[hidden]{display:none!important}` (previously exposed in DOM & visual tree when inactive).
  - Visible 2px `#ffb17b` `:focus-visible` outlines across all links, buttons, inputs, selects, and `<summary>` elements on web; skip-to-content link preserved.
  - Minimum `44px` tap targets on web actions and `46px` height on checkout inputs; enlarged `DopamineVaultScreen.kt` Guide button from `30.dp` to `44.dp`.
  - Reduced-motion support added to `BouncyPhysics.kt`, `src/index.css`, and `src/App.tsx`, and verified on `publicWebsite.ts`.
  - Deterministic keyboard focus traversal (`ImeAction.Next` / `Done`) in Android email sign-in/sign-up sheet.
- **Pending On-Device Verification (PARTIAL):**
  - Android TalkBack traversal order, system font scaling at 150%–200%, and display-size scaling across Home, Song Cards, For You, Voice, and Research Chat (no physical device/emulator attached in this environment).

---

## 11. Performance Review

- **Public Website:** Zero external fonts, zero third-party JS bundles, inline CSS/SVG favicon, finite 2-cycle hero meter animation (no continuous GPU drain), zero expensive `backdrop-filter` blur on low-end Android browsers.
- **Vite Dashboard:** Gating the 65ms `waveTick` interval under reduced motion eliminates unnecessary React re-renders for reduced-motion users.
- **Android:** `rememberReducedMotion()` reads `ANIMATOR_DURATION_SCALE` once per context via `remember(context)` (no per-frame IPC), and removing redundant `.border` modifiers reduces draw passes. Real frame-timing/jank profiling on budget Android hardware remains **PARTIAL** (requires device).

---

## 12. Exact Files Modified / Created in V3

| Scope | File |
| --- | --- |
| **Public Website & Tests** | `backend/src/api/v1/publicWebsite.ts`, `backend/src/api/v1/waitlist.test.ts` |
| **Vite Dashboard** | `src/index.css`, `src/App.tsx` |
| **Android Theme & Tokens** | `android/app/src/main/java/com/tunemind/app/ui/theme/DesignTokens.kt` *(new)*, `Type.kt`, `TuneMindTheme.kt` |
| **Android Motion & Navigation** | `android/app/src/main/java/com/tunemind/app/ui/components/BouncyPhysics.kt`, `FloatingGlassDock.kt` |
| **Android Auth & Screens** | `android/app/src/main/java/com/tunemind/app/ui/onboarding/OnboardingScreen.kt`, `ForYouDiscoveryView.kt`, `PulseAgentScreen.kt`, `AgentChatTab.kt`, `StatsScreen.kt`, `DopamineVaultScreen.kt`, `TuneMindPricingScreen.kt` |
| **Deliverable** | `TUNEMIND_DESIGN_REFINEMENT_V3_REPORT.md` |

---

## 13. Test Commands and Outcomes

| Command | Outcome | Status |
| --- | --- | --- |
| `Push-Location backend; npm run build; Pop-Location` | Passed (`tsc --noEmit`, 0 errors) | **TESTED** |
| `Push-Location backend; npm test -- --runInBand waitlist.test.ts; Pop-Location` | Passed (1 suite, 6/6 tests passed: home HTML, `/waitlist` redirect, checkout defaults, responsive & reduced-motion CSS, checkout JS syntax, waitlist API) | **TESTED** |
| `npm run build` (root Vite frontend) | Passed (`vite build`, 1588 modules, built in 18.76s) | **TESTED** |
| `.\gradlew.bat :app:compileDebugKotlin --offline` | `BUILD SUCCESSFUL in 1m 32s` (verified all new/edited Kotlin & Compose files) | **TESTED** |
| `.\gradlew.bat :app:installDebug --offline` | `BUILD SUCCESSFUL in 1m 16s` — installed `app-debug.apk` onto physical Android 14 device (`2409BRN2CA`, `720x1640`, 320dpi) | **TESTED** |
| Live Android 14 ADB visual QA (`V8ZLDYJBQWA6IZS8`) | Captured and visually inspected 7 live screenshots: Launch, Home (`PulseAgentScreen`), Discover/Fresh (`DopamineVaultScreen`), Stats (`StatsScreen`), Research Chat (`AgentChatTab`), For You + Wildcard (`ForYouDiscoveryView`), and 1.5x system font scale (`settings put system font_scale 1.5`, then restored to `0.86`) | **TESTED** |
| Headless Chrome before/after capture (`capture_web.mjs`) | Captured and visually inspected 6 screenshots (`before`/`after` for `/` 1440px, `/` 390px, `/subscribe` 390px) | **TESTED** |

---

## 14. Before-and-After Evidence

Headless Chrome screenshots were captured against the local Express server and directly inspected:
- **`before_home_desktop_1440.png` → `after_home_desktop_1440.png`:** Confirmed removal of the rectangular gradient box seam behind the vinyl visual, cleaner headline tracking without forced period, and smoother molten-ember atmosphere.
- **`before_subscribe_mobile_390.png` → `after_subscribe_mobile_390.png`:** Confirmed P0 fix — the stray `Check payment` and `Renew` buttons (previously visible despite `hidden`) are completely hidden when subscriptions are closed, the double divider under `<header>` is gone, and status sits inside a rounded tonal `.checkout-panel`.
- **`before_home_mobile_390.png` → `after_home_mobile_390.png`:** Confirmed clean hero hierarchy and button layout; noted that desktop Windows Chrome `--window-size=390,844` enforces a ~480px minimum desktop window width internally, so real mobile device emulation via DevTools / physical Android Chrome is recommended for final 360px/390px verification.
- **Android Live Device Screenshots (Physical Android 14 — `2409BRN2CA`, `720x1640`):** **VERIFIED & INSPECTED**
  - **Home (`android_02_home.png`):** Verified clean sans-serif `"New day, new frequencies"` (no generic serif, no forced period), borderless tonal `Ask Chat` card, clean `Midday Flow Mix` and `Nothing playing` hierarchy on deep molten-ember.
  - **Discover / Fresh (`android_03_discover.png`):** Verified `-0.15.sp` header tracking, `44.dp` Guide icon target, crisp Song Cards with freshness bars, and long-title handling across real user tracks.
  - **Stats (`android_04_stats.png`):** Verified concentric `24.dp` outer / `16.dp` pad / `8.dp` inner chip geometry in the hero card, borderless unselected horizon chips (`Today`, `30 Days`, `History`) with ember border only on active `• 7 Days`, and `-0.2.sp` tracking on `1.8 hrs`.
  - **Research Chat (`android_05_chat.png`):** Verified clean sans-serif `"What's on your mind?"` empty state, borderless starter prompts, and clear bottom composer.
  - **For You & Wildcard (`android_06_foryou.png`):** Verified P0 double-padding fix on `WildcardCard` — all 6 region chips (`Global`, `Kenya`, `Nigeria`, `South Africa`, `UK`, `US`) fit cleanly on one row inside balanced 16dp padding, with ember loading skeletons above.
  - **1.5x Font Scale Stress Test (`android_07_stats_font150.png` → `android_09_font150_warm.png`):** Verified readable scaling and graceful truncation on Home cards at `1.5x` font scale. After patching `FloatingGlassDock.kt` to scale to `74.dp` at `fontScale > 1.2f`, use concentric `25.dp` inner pills (`TuneMindRadii.concentricInnerShape(30.dp, 5.dp)`), add `TextOverflow.Ellipsis`, and honor `rememberReducedMotion()`, re-verification (`android_09_font150_warm.png`) confirmed the dock sits cleanly above the 3-button Android navigation bar (`□ ○ ◁`) with zero overlap or label clipping.

---

## 15. Remaining Design Issues

1. **Android TalkBack & Auth Round-Trip Pass (P1 — PARTIAL):** Live TalkBack traversal order, Google OAuth, and password reset round-trip remain to be verified on device. *(The `FloatingGlassDock` 1.5x font-scale issue has been fixed and verified on `2409BRN2CA`.)*
2. **Legacy Hardcoded Colors on Auth & Pricing (P2 — PARTIAL):** `OnboardingScreen.kt` and `TuneMindPricingScreen.kt` still contain hardcoded dark violet/cyan hex colors (`#09090B`, `#120A24`, `#00F0FF`) instead of full `LocalAdaptiveTheme` molten-ember tokens. Left untouched beyond structural/a11y fixes to avoid unintended contrast regressions without on-device visual verification.
3. **Profile & Settings Divider Density (P2 — DEFERRED):** `ProfileScreen.kt` (20 dividers) and `SettingsScreen.kt` (25 dividers) can be further simplified into grouped surface cards during a dedicated device QA pass.
4. **Public Website Authentic Product Screenshots / OG Image (P2 — DEFERRED):** Real Android screenshots exist in `assets/screenshots/` and `play_store_assets/screenshots/`, and can be selectively exposed via explicit allowlisted static routes + an Open Graph preview image once final Play Store visuals are locked.

---

## 16. Launch Blockers vs Optional Improvements

| Priority | Item | Classification |
| --- | --- | --- |
| **P0 (Resolved)** | `/subscribe` hidden buttons visible (`[hidden]` CSS override); lost OAuth `authInfoNotice` on Android onboarding; double-nested padding in `ForYouDiscoveryView.kt`; missing `prefers-reduced-motion` on Vite dashboard & `BouncyPhysics.kt`. | **IMPLEMENTED / TESTED** |
| **P1 (Pre-Launch Check)** | Physical Android device QA (TalkBack, 200% font scale, compact screen, Google OAuth & password reset round-trip, Play Store listing confirmation before flipping `TUNEMIND_PLAY_PRODUCTION_CONFIRMED=true`). | **LAUNCH BLOCKER** (external/device verification) |
| **P2 (Post-Launch / Iterative)** | Full migration of `OnboardingScreen.kt` and `TuneMindPricingScreen.kt` hex colors to `LocalAdaptiveTheme`; grouping `ProfileScreen.kt` / `SettingsScreen.kt` rows to reduce dividers; adding allowlisted product screenshots & OG image to `publicWebsite.ts`. | **OPTIONAL IMPROVEMENT** |
| **P3 (Optional)** | Shared-element transitions (`Song Card → Song Memory Profile`) and Vite dashboard full visual refresh. | **DEFERRED** |
