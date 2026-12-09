# TUNEMIND — RETENTION AND CONNECTION ENGINE V1
## Architecture Audit & Final Implementation Report

**Status:** Version 1 Implementation Complete — Verified via Android JVM Unit Tests & Backend Jest Integration Tests  
**Last Updated:** 2026-12-10  
**Scope:** Existing TuneMind Android (`android/`), Backend (`backend/`), Supabase (`backend/supabase/migrations/004_retention_and_connection_v1.sql`), and Provider Compliance.

---

## 1. Existing Architecture Assessment

TuneMind already has a mature **3-tab navigation shell** (`FloatingGlassDock`: `Discover` -> `DopamineVaultScreen` [`Fresh` / `Resting` / `For You`], `TuneMind` -> `PulseAgentScreen`, `Flow` -> `RhythmDnaScreen` [`Overview` / `Library` / `History`]), a **self-healing local-first media observer** (`MediaSessionObserver.kt` + `TuneMindListenerService.kt` + `CrossAppPlayRecorder.kt`), **Room v23** (with `cross_app_play_log`, `listening_history`, `vault_song_states`, `vault_state_transitions`, `wrap_snapshots`, `ai_recommendation_crate`, `universal_artist_profile_cache`), **deterministic Musical DNA & Wrap Engine** (`WrapStatisticsAggregator`, `MusicalDNAEngine`, `WrapShareExporter`), **Supabase Auth + RLS**, and **production For You backend** (`SelfLearningDiscoveryEngine.ts` + `ForYouMpeBridge.ts`).

### Reusable Components (No Duplication)
- **Observation & Permanent Play Ledger:** `MediaSessionObserver.kt`, `TuneMindListenerService.kt`, `CrossAppPlayRecorder.kt`, `TuneMindDatabase.kt` (v23), `ListeningHistoryDao.kt`.
- **Canonical Song Identity & Universal Song Cards:** `TrackIdentityResolver.kt` (`tm_recording_<24hex>`), `TuneMindTrackCard.kt`, `UniversalSongMemoryProfileSheet`.
- **Dopamine Vault (Resting & Fresh):** `DopamineVaultEngine.kt` (`dv-v1.0.0`), `DopamineVaultDao.kt`, `vault_song_states`, `vault_state_transitions`.
- **Wrap, Musical DNA & Image Export:** `WrapStatisticsAggregator.kt`, `WrapPeriodResolver.kt`, `MusicalDNAEngine.kt`, `WrapCardRegistry.kt`, `WrapShareExporter.kt`, `WrapPublicShareClient.kt`.
- **Widget Foundation:** Classic `AppWidgetProvider` (`ListeningWidget.kt`) registered in `AndroidManifest.xml` (no Jetpack Glance dependency needed — keeping APK size small and low-end performance fast).
- **For You Recommendation Pipeline:** `ForYouDiscoveryView.kt`, `AiRecommendationDao.kt`, `backend/src/api/v1/discovery.ts`, `SelfLearningDiscoveryEngine.ts`, `ForYouMpeBridge.ts`.
- **Auth & Account Deletion:** `TuneMindAuthSessionManager.kt`, `backend/src/middleware/authMiddleware.ts` (`requireAuth`), `backend/src/api/v1/account.ts` (`DELETE /api/v1/account`).

### Clean UI Placement (Zero New Bottom-Nav Tabs)
- **Daily Music Intelligence (Module B):** Compact 1–3 insight strip inside **Page 1 (`PulseAgentScreen`)** and/or **Page 2 (`RhythmDnaScreen → Overview`)**.
- **TuneMind Widgets (Module A):** 3 dedicated `AppWidgetProvider`s (`TodayMusicWidget`, `FreshRestingWidget`, `SundayWrapWidget`) with contextual setup in `SettingsScreen` / `NotificationsScreen`.
- **Music Time Machine (Module C):** Entry card inside **Page 2 (`RhythmDnaScreen → History`)** & `StatsScreen`, opening a full-screen `MusicTimeMachineScreen` modal overlay.
- **Artist Journey & Following (Module F):** Upgrade the existing artist `ModalBottomSheet` in `RhythmDnaScreen` (and artist taps in `StatsScreen`) into a full **Artist Journey** sheet/screen with milestones, streaks, anniversary, follow toggle, and Wrap-rendered milestone share card.
- **Interactive Discovery (Module G):** `Familiar / Balanced / Explore` mode selector + granular explicit feedback (`Like`, `Not interested`, `More like this`, `Less like this`, `Already know`, `Save for later`) directly inside **Page 0 (`DopamineVaultScreen → For You`, `ForYouDiscoveryView.kt`)**.
- **Musical Compatibility & Private Music Circles (Modules D & E):** Entry cards inside **Page 2 (`RhythmDnaScreen → Overview`)** & `ProfileScreen` (plus `https://tunemind.co/c/...` deep links), gated behind `RetentionFeatureFlags` and Supabase Auth (guests prompted to sign in).

---

## 2. Answers to All 40 Required Audit Questions

1. **Which requested features already exist?**
   Free listening stats (`StatsScreen.kt`, `ListeningReview.kt`), Universal Song Cards (`TuneMindTrackCard.kt`), Dopamine Vault (`DopamineVaultEngine.kt`), Musical DNA (`MusicalDNAEngine.kt`), Sunday/Monthly/Yearly/Mini Wraps & `WrapShareExporter.kt`, basic classic `ListeningWidget.kt`, and For You daily drops (`ForYouDiscoveryView.kt` + `SelfLearningDiscoveryEngine.ts`).
2. **Which are partially implemented?**
   Android Widgets (1 generic text-only `ListeningWidget.kt`, missing 3 purpose-built amber widgets & privacy toggle); Artist Profiles (basic bottom sheet in `RhythmDnaScreen.kt` with play count & track list, missing streaks/milestones/anniversaries/following); For You feedback (binary `isSaved`/`isDismissed` only, missing modes & granular feedback); First-day activation (Mini Wrap exists, missing tracking health & first-song confirmation checklist); Retention analytics (`wrap_growth_events` exists, missing broader retention cohort events).
3. **Which require entirely new functionality?**
   `RetentionFeatureFlags`, Daily Music Intelligence engine (`DailyInsightEngine`), Music Time Machine (`MusicTimeMachineEngine` + UI), Musical Compatibility Engine (consent-based invite + math + share card), Private Music Circles (backend + moderation + privacy-safe aggregates), Artist Following + Artist Milestone cards, and Discovery Preferences (`Familiar / Balanced / Explore`) + structured explicit feedback.
4. **Which existing statistics can be reused?**
   `WrapStatisticsAggregator.kt`, `ListeningReview.kt`, `ListeningHistoryDao.kt`, `CrossAppLibraryDao.kt`, `DopamineVaultDao.kt`, and `MusicalDNAEngine.kt` provide nearly all core counts, durations, streaks, comebacks, entropy, and Vault states locally offline.
5. **Can the Wrap insight engine support Daily Intelligence?**
   **Yes.** `WrapStatisticsAggregator` and `WrapCard` / `WrapRelevanceEngine` patterns can be directly reused by `DailyInsightEngine` over `[today]` vs `[yesterday]` + Vault transitions + all-time milestones, keeping all daily math deterministic and `$0` LLM cost.
6. **How reliable is current listening observation?**
   High after the recent 4-root-cause fix: `TuneMindListenerService` now runs a process-wide self-healing `MediaSessionObserver` with `requestRebind()`, 5s/12s watchdog reconciliation, fixed `AdvertisementFilterState`, and `CrossAppPlayRecorder` quick-skip logging.
7. **How are observation gaps handled?**
   `ListeningSessionReconstructor.kt` marks `hasObservationGap`; `CrossAppPlayRecorder.kt` caps dwell deltas at `MAX_DELTA_MS = 300_000L` and uses `SupportedPlayback.kt` corroborated intervals (`measured_playback_ms`). Time Machine & Daily Insights must explicitly display `"Earliest TuneMind record: <date>"` and never claim lifetime absence.
8. **Can historical listening be queried efficiently?**
   **Yes.** `cross_app_play_log` has a composite index `index_cross_app_play_log_played_at_ms_play_log_id (played_at_ms DESC, play_log_id DESC)`, and `listening_history` view respects user corrections cleanly. Adding date-range queries on `played_at_ms` is O(log N).
9. **Can existing Universal Song Cards be reused everywhere?**
   **Yes.** `TuneMindTrackCard.kt` and `UniversalSongMemoryProfileSheet` work across Fresh, Resting, Library, History, Search, Time Machine, and Artist Journeys with unified playback handoff.
10. **How are artist identities currently resolved?**
    Via normalized lowercase artist name (`artist_key`) in `universal_artist_profile_cache` (`CrossAppLibraryEntities.kt:223-255`), enriched by `UniversalMusicVisualRepository.kt`. No canonical `artist_id` table exists yet; V1 Artist Journeys should use exact normalized artist matching (splitting `"feat."`/`"&"` credits cleanly) rather than naive substring matching (`RhythmDnaScreen.kt:1246`).
11. **How is Musical DNA currently calculated?**
    `MusicalDNAEngine.kt` (v1) computes 6 deterministic `[0..100]` dimensions (`exploration`, `repetition`, `artistLoyalty`, `diversity`, `rediscovery`, `consistency`), a SHA-256 `fingerprintSeed`, and 9 archetypes (gated at `>= 10` plays and `>= 3` unique songs).
12. **Can Musical DNA support compatibility comparisons?**
    **Yes.** A user's 6-element normalized DNA vector `[0..100]^6` supports cosine similarity directly (`dot(A,B) / (||A|| * ||B||)`) with zero raw listening history exposure.
13. **Which compatibility dimensions have sufficient data?**
    - **Always strong:** Weighted Artist overlap (35%) and Weighted Song (`tm_recording_*`) overlap (30%) + Musical DNA cosine similarity (20%) when both users have `>= 10` plays.
    - **Optional / renormalized:** Genre distribution similarity (15%) — only included when both users have `>= 40%` genre coverage; otherwise weights cleanly renormalize across Artist (41%), Song (35%), and DNA (24%).
14. **How will compatibility consent be recorded?**
    Explicit opt-in per invite: Inviter creates an invite with an explicitly previewed, minimal derived snapshot (top artists/songs/genres/DNA only — zero timestamps or raw logs) and `inviter_consented_at`. Invitee views what will be shared and taps **Accept & Compare**, recording `invitee_consented_at` before the comparison is computed or revealed.
15. **Can comparisons work without exposing raw listening history?**
    **Yes.** Only compact derived summary vectors (top 50 artists with weights, top 50 canonical `tm_recording_*` song IDs with weights, genre counts, and 6-number DNA profile) are exchanged after explicit consent — never raw play logs, timestamps, or device IDs.
16. **How will invitation expiration work?**
    Server-enforced `expires_at` (default 7 days for Compatibility invites, configurable 7–30 days for Circle invites) plus 128-bit unguessable invite codes (`crypto.randomBytes(16).toString('base64url')`). Expired invites return HTTP `410` and cannot be accepted.
17. **Does existing authentication support private Circles?**
    **Yes.** `TuneMindAuthSessionManager` + `backend/src/middleware/authMiddleware.ts` (`requireAuth`) verify real Supabase Auth UUIDs (`auth.users.id`). Guest users must sign in before creating/joining Circles or Compatibility comparisons.
18. **What moderation controls are already available?**
    None yet. V1 Circles must include: Circle owner role, member removal, invite revocation/rotation, leave Circle, block unwanted invites, report inappropriate Circle name/behavior (`circle_reports` table), rate limiting, and zero open chat/posting.
19. **Can Circle aggregates preserve member privacy?**
    **Yes.** Enforce a minimum participation threshold (`>= 3` consenting members with contributed summaries before showing group aggregates, and only surface shared artists/songs played by `>= 2` members) so no single member's private listening can be inferred.
20. **Which community capabilities should remain disabled?**
    Global public artist fan leaderboards, public fan discussions, open chat/DMs, public social feeds, and automatic matchmaking — deferred to future versions; `artistCommunityFoundations` and `privateMusicCircles` ship behind `RetentionFeatureFlags` so they can be toggled cleanly.
21. **Can artist milestones reuse the Wrap renderer?**
    **Yes.** `WrapShareExporter.kt` renders any `WrapCard` (including `MILESTONE_BADGE` and `HERO_STAT` cards) in 9:16, 1:1, and 4:5 with TuneMind-native generative artwork and privacy controls.
22. **Does the existing For You engine support adjustable exploration?**
    Not yet — `SelfLearningDiscoveryEngine.ts` currently uses a fixed split (12 genre + 3 wildcards). Adding `discoveryMode: 'familiar' | 'balanced' | 'explore'` cleanly adjusts candidate mix ratios and diversity/novelty ranking weights both locally (`RecommendationEngine.kt`) and on backend (`SelfLearningDiscoveryEngine.ts`) with zero LLM cost.
23. **How is recommendation feedback currently stored?**
    Locally in Room `ai_recommendation_crate` (`isSaved`, `isDismissed`, `wasPlayed`) and remotely in Supabase `discovery_recommendation_outcomes` (`outcome` enum). We will add a structured `discovery_feedback` Room table + extend `POST /api/v1/discovery/feedback` to store `LIKE`, `NOT_INTERESTED`, `MORE_LIKE_THIS`, `LESS_LIKE_THIS`, `ALREADY_KNOW`, `SAVE_FOR_LATER` with `recordingId`, `modelVersion`, `discoveryMode`, and timestamp — kept strictly separate from passive skips.
24. **Can discovery preferences influence actual ranking?**
    **Yes.** `Familiar` boosts established artist/genre affinity & reduces wildcards (`85% familiar / 15% new`), `Balanced` keeps `65% / 35%`, and `Explore` boosts novelty, high-entropy genres, and unplayed artists (`35% / 65%`), while explicit `NOT_INTERESTED` / `LESS_LIKE_THIS` / `ALREADY_KNOW` immediately suppress/downrank matching tracks and artists.
25. **Which features require additional provider permissions?**
    None for V1! All 7 capabilities rely exclusively on Android OS `MediaSession` observations, TuneMind-native generative artwork, and user-approved derived snapshots — avoiding Spotify Web API redistribution/AI restrictions and third-party album art collage restrictions.
26. **Which features can operate offline?**
    **5 of 7 work 100% offline:** TuneMind Widgets, Daily Music Intelligence, Music Time Machine, Personal Artist Journeys + Milestones, and Local Discovery Preferences/Feedback caching.
27. **Which features require backend infrastructure?**
    Two-user **Musical Compatibility**, **Private Music Circles**, remote **For You** re-ranking sync, and aggregated **Retention Analytics**.
28. **What are the expected infrastructure costs?**
    **$0 additional paid services.** Reuses existing Render Express backend + Supabase Postgres with tiny JSONB rows (derived summaries only, no raw logs, no vector DB, no LLM calls).
29. **What is the battery impact of widgets?**
    Near-zero when built with classic `AppWidgetProvider` + `RemoteViews`: zero background polling loops; widgets update only on Android's `30-min` window or event-driven broadcasts after meaningful play/Vault changes (throttled to `>= 60s`).
30. **How will background widget updates be scheduled?**
    Event-driven push via `TuneMindWidgets.requestRefresh(context)` (throttled) when `CrossAppPlayRecorder` persists a verified play or `DopamineVaultRepository` updates state, plus Android's `updatePeriodMillis = 1800000` (30 min) fallback and WorkManager Sunday Wrap refresh.
31. **How will insufficient listening history be handled?**
    Explicit minimum evidence thresholds per module (e.g., `>= 1` play for Today widget, `>= 3` plays for Daily Insight, `>= 10` plays & `>= 3` songs for Musical DNA & Compatibility, `>= 3` members for Circle aggregates). Below threshold, show honest empty/building states — never fabricate numbers.
32. **How will first-day activation be measured?**
    Privacy-preserving events (`first_observation_recorded`, `time_to_first_stat_sec`, `first_daily_insight_viewed`, `first_mini_wrap_generated`, `widget_pinned`) tracked locally & aggregated anonymously in `wrap_growth_events` / `retention_events`.
33. **How will daily and weekly retention be measured?**
    Cohort tracking keyed on **active foreground app opens** (explicitly excluding background `MediaSessionObserver` ticks!) for Day-1, Day-7, and Day-30 returning users.
34. **How will user consent withdrawal be handled?**
    One-tap **Delete Comparison / Withdraw Consent** (`DELETE /api/v1/compatibility/:id`) immediately purges both sides' comparison data; **Leave Circle** (`DELETE /api/v1/circles/:id/members/me`) immediately removes the member's summary and recomputes aggregates.
35. **How will account deletion affect social snapshots?**
    All new Supabase social tables (`compatibility_invites`, `compatibility_comparisons`, `music_circles`, `circle_members`, `user_followed_artists`, `discovery_feedback_v1`) must use `ON DELETE CASCADE` on `auth.users(id)` **and** be explicitly added to `DELETE /api/v1/account` (`backend/src/api/v1/account.ts`), dissolving or transferring owned Circles cleanly.
36. **Which database migrations are necessary?**
    - **Android Room (v23 -> v24):** `daily_insights_history` (repetition prevention), `user_followed_artists`, `discovery_feedback` (structured explicit feedback).
    - **Supabase (`004_retention_and_connection_v1.sql`):** `compatibility_invites`, `compatibility_comparisons`, `music_circles`, `circle_members`, `circle_invites`, `circle_reports`, `user_followed_artists`, `retention_analytics_events` (all with RLS enabled).
37. **Which existing API contracts require changes?**
    Backwards-compatible additive changes only: `POST /api/v1/discovery/daily-drop` accepts optional `discoveryMode`, `POST /api/v1/discovery/feedback` accepts the 6 explicit feedback types + `discoveryMode`, and `DELETE /api/v1/account` adds cleanup for new social tables.
38. **Which screens require modification?**
    Minimal, surgical additions preserving existing UX: `PulseAgentScreen` (Daily Intelligence strip), `RhythmDnaScreen` (Time Machine entry, upgraded Artist Journey sheet, Compatibility/Circles entry), `ForYouDiscoveryView` (Discovery Mode + Feedback controls), `SettingsScreen` (Widgets setup & Feature Flags/privacy), and `AndroidManifest.xml` (3 widget receivers).
39. **What regression risks exist?**
    Room migration v23 -> v24 (must be strictly additive `CREATE TABLE IF NOT EXISTS`), `ForYouDiscoveryView` card layout density on smaller screens, widget updates causing main-thread DB reads (must run on `Dispatchers.IO` with `goAsync()`), and ensuring Guest users don't crash on auth-gated Compatibility/Circles.
40. **Which capabilities are genuinely ready for production in V1?**
    - **Production-ready immediately in V1:** Module A (3 Widgets), Module B (Daily Music Intelligence), Module C (Music Time Machine), Module F (Personal Artist Journeys + Milestones + Follow), Module G (Interactive Discovery Modes + Explicit Feedback), Module D (Consent-Based 2-Person Compatibility).
    - **Shipped as tested foundation behind feature flag (opt-in/toggleable):** Module E (Private Music Circles) & Artist Community Foundations.

---

## 3. Initial Feature Inventory (Phase 1 Baseline)

| Module | Capability | Current Status | Notes |
|---|---|---|---|
| Shared | `RetentionFeatureFlags` & Retention Analytics | DEFERRED -> V1 Phase 1 | No centralized flag registry today |
| Shared | First-Day Activation & Tracking Health | PARTIAL | Mini Wrap exists; needs checklist & health indicator |
| A | Widget 1: Today's Music | PARTIAL | Generic text `ListeningWidget.kt` exists; needs dedicated amber widget |
| A | Widget 2: Fresh and Resting | MISSING | Needs dedicated Vault widget |
| A | Widget 3: Sunday Wrap | MISSING | Needs dedicated Wrap countdown/status widget |
| B | Daily Music Intelligence (15 templates + relevance + consolidated notification) | MISSING | Reuses `WrapStatisticsAggregator` |
| C | Music Time Machine (On This Day, 1W/1M Ago, Forgotten Favourites, Comebacks, Random Memory, Snapshot) | MISSING | Reuses `ListeningHistoryDao` + `TuneMindTrackCard` |
| D | Musical Compatibility Engine (Consent invites, 4-dim math, share card) | MISSING | Reuses `MusicalDNAEngine` + `WrapShareExporter` |
| E | Private Music Circles (Max 20, moderation, privacy-safe aggregates) | MISSING | Behind `RetentionFeatureFlags.privateMusicCircles` |
| F | Personal Artist Journeys, Milestones, Share Card & Follow | PARTIAL | Basic bottom sheet in `RhythmDnaScreen.kt` |
| G | Interactive Discovery (`Familiar / Balanced / Explore` + 6 explicit feedback types) | PARTIAL | `ForYouDiscoveryView` has binary Save/Dismiss only |

---

## 4. Post-Implementation Feature Inventory & Evidence

| Module | Capability | Final Status | Implementation Evidence (File Paths) |
|---|---|---|---|
| Shared | Configurable Feature Flags (all 11 capabilities toggleable) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/retention/RetentionFeatureFlags.kt` (`KEY_PRIVATE_MUSIC_CIRCLES` defaults `false` in production) |
| Shared | Room v24 Schema & Migration (`daily_insights_history`, `followed_artists`, `discovery_feedback`) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/retention/RetentionEntities.kt`, `android/app/src/main/java/com/tunemind/app/data/local/TuneMindDatabase.kt` (`MIGRATION_23_24`) |
| Shared | Privacy-Preserving Retention Analytics (active foreground events only, zero PII) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/retention/RetentionAnalyticsClient.kt`, `backend/src/api/v1/connection.ts` (`/api/v1/analytics/retention-events`, `/retention-summary`), `backend/supabase/migrations/004_retention_and_connection_v1.sql` |
| A | Widget 1 — Today's Music (duration, plays, artists, top song, privacy mask) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/widget/TuneMindWidgets.kt` (`TodayMusicWidget`), `res/layout/widget_tunemind_amber.xml`, `res/drawable/bg_tunemind_amber_widget.xml`, `AndroidManifest.xml` |
| A | Widget 2 — Fresh & Resting (Vault counts, recovering song, progress) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/widget/TuneMindWidgets.kt` (`FreshRestingWidget`), `AndroidManifest.xml` |
| A | Widget 3 — Sunday Wrap (countdown, week label, availability, weekly plays) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/widget/TuneMindWidgets.kt` (`SundayWrapWidget`), `AndroidManifest.xml` |
| A | Battery-safe throttled widget refresh on verified play | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/widget/TuneMindWidgets.kt` (`TuneMindWidgetUpdater`, 90s throttle), `android/app/src/main/java/com/tunemind/app/data/local/CrossAppPlayRecorder.kt` |
| B | Daily Music Intelligence (15 deterministic templates, repetition penalty, $0 LLM) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/retention/DailyInsightEngine.kt`, `android/app/src/main/java/com/tunemind/app/ui/retention/RetentionHubModals.kt` (`DailyIntelligenceOverviewCard`), wired into `RhythmDnaScreen.kt` (Flow → Overview) |
| C | Music Time Machine (On This Day, 1W/1M Ago, Forgotten Favourites, Comebacks, Random Memory, Date Snapshot, Earliest-Record Honesty) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/retention/MusicTimeMachineEngine.kt`, `android/app/src/main/java/com/tunemind/app/ui/retention/RetentionHubModals.kt` (`MusicTimeMachineDialog`), wired into `RhythmDnaScreen.kt` |
| D | Musical Compatibility Engine (consent-based invite/accept, 4-dim math with renormalization, `>= 10` plays guard, participant-only access, one-tap consent withdrawal, Wrap-rendered share card) | **COMPLETE** | `backend/src/api/v1/connection.ts` (`computeMusicalCompatibility`, `/api/v1/compatibility/*`), `backend/supabase/migrations/004_retention_and_connection_v1.sql`, `android/app/src/main/java/com/tunemind/app/ui/retention/ConnectionHubDialog.kt`, wired into `RhythmDnaScreen.kt` |
| E | Private Music Circles (max 20 members, owner controls, expiring invites, `>= 3` member aggregate privacy floor, `>= 2` member overlap filter, leave/remove/report, account deletion cascade) | **FOUNDATION READY** | `backend/src/api/v1/connection.ts` (`/api/v1/circles/*`), `backend/src/api/v1/account.ts`, `backend/supabase/migrations/004_retention_and_connection_v1.sql`, `ConnectionHubDialog.kt` (gated behind `KEY_PRIVATE_MUSIC_CIRCLES = false` in production) |
| F | Personal Artist Journeys (total time/plays/unique songs, first/last listen, favourite song, streak, milestones, 1-year anniversary, personal rank, Artist Follow toggle, Wrap-rendered milestone card) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/retention/ArtistJourneyEngine.kt`, `android/app/src/main/java/com/tunemind/app/ui/retention/RetentionHubModals.kt` (`ArtistJourneyDialog`), wired into `RhythmDnaScreen.kt` (`selectedHistoryArtist` sheet) |
| F | Global Public Artist Fan Communities / Global Leaderboards / Artist Messaging | **DEFERRED** | Deferred by design until authorized global comparison datasets and moderation infrastructure exist. |
| G | Interactive Music Discovery (`Familiar / Balanced / Explore` mode + 6 explicit feedback types + deterministic offline reranker + backend feedback mapping) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/retention/DiscoveryPreferenceStore.kt`, `android/app/src/main/java/com/tunemind/app/ui/screens/ForYouDiscoveryView.kt`, `android/app/src/main/java/com/tunemind/app/ui/screens/DopamineVaultScreen.kt`, `backend/src/api/v1/discovery.ts` |

---

## 5. Mathematical Formulas & Privacy Guarantees

- **Musical Compatibility (`compat-v1.0`):**
  - Minimum evidence guard: Both listeners must have `>= 10` observed non-skipped plays; otherwise returns `sufficientData: false, score: null`.
  - Provisional weights: Weighted Artist Jaccard `0.35`, Weighted Song (`tm_recording_*`) Jaccard `0.30`, Weighted Genre Jaccard `0.15` (only if both have `>= 2` genres), Musical DNA 6-D Cosine Similarity `0.20` (if both have DNA). Absent optional dimensions are zeroed and remaining weights are renormalized to sum to `1.0`.
  - Strictly derived summaries only (`topArtists`, `topSongs`, `topGenres`, 6-number `dna`) — zero raw play logs, timestamps, or device IDs ever transmitted.
- **Private Music Circles Privacy Floor:**
  - Group aggregates require `>= 3` consenting contributing members; below that, `aggregateAvailable: false` with a privacy notice.
  - Only artists and songs present in `>= 2` distinct members' summaries are surfaced so no single member's private taste can be inferred.
- **Daily Music Intelligence & Time Machine Honesty:**
  - All 15 daily insight templates operate deterministically over observed non-skipped plays and Vault transitions (`$0` LLM inference).
  - Repetition penalty rotates away from templates recorded in `daily_insights_history`.
  - Time Machine always discloses `earliestObservedDateLabel` and never claims lifetime absence across observation gaps.
- **Account Deletion Cascade (`DELETE /api/v1/account`):**
  - Updated `backend/src/api/v1/account.ts` to wipe `user_followed_artists`, `circle_members`, `compatibility_invites`, `compatibility_comparisons`, and owned `music_circles`.

---

## 6. Automated Verification Results

All automated test suites were executed after the final code edit:

1. **Backend TypeScript Compilation:**
   - Command: `Set-Location backend; npm run build` (`tsc --noEmit`)
   - Result: **PASS (0 errors)**
2. **Backend Jest Integration & Unit Suite:**
   - Command: `Set-Location backend; npx jest src/api/v1/connection.test.ts src/api/v1/publicWraps.test.ts`
   - Result: **PASS — 2/2 test suites passed, 7/7 tests passed**
     - `connection.test.ts`: Compatibility math & genre renormalization & `< 10` plays guard; full invite → self-accept block (`400`) → consent accept (`201`) → unauthorized outsider block (`403`) → consent withdrawal delete (`200` → `404`); Private Circle `< 3` member privacy floor & `>= 2` member overlap exclusion & member leave; Retention Analytics strict schema validation (rejecting unknown PII fields with `400`).
     - `publicWraps.test.ts`: Regression verification of Viral Wrap public links, OG SVG, Play Store redirect, revocation, and growth analytics.
3. **Android Compilation & JVM Unit Suite:**
   - Command: `Set-Location android; .\gradlew.bat testDebugUnitTest --tests "com.tunemind.app.domain.retention.RetentionEngineTest" --tests "com.tunemind.app.domain.wrap.WrapEngineTest" --no-daemon`
   - Result: **BUILD SUCCESSFUL — 13/13 tests passed**
     - `RetentionEngineTest`: Empty/skipped daily insights guard, comeback + yesterday delta + Vault Fresh transition detection, template repetition penalty rotation, Time Machine (On This Day, 1W ago, Forgotten Favourites, Comebacks, Random Memory, Date Snapshot, earliest-record disclosure), Artist Journey (rank, streak, milestone, 1-year anniversary, WrapCard export without global % claims), Discovery Reranker (`FAMILIAR` vs `EXPLORE` ordering + `NOT_INTERESTED` active suppression).
     - `WrapEngineTest`: Full regression pass on Viral Wrap Engine (period boundaries, leap year, DNA determinism, card eligibility, relevance selection).

---

## 7. Deployment Action Required & Production Readiness

- **Supabase SQL Migration:** Run `backend/supabase/migrations/004_retention_and_connection_v1.sql` in the Supabase SQL Editor to provision `compatibility_invites`, `compatibility_comparisons`, `music_circles`, `circle_invites`, `circle_members`, `circle_reports`, `user_followed_artists`, and `retention_analytics_events` with RLS policies.
- **Cost Impact:** `$0` additional recurring infrastructure or LLM cost. All 7 V1 retention capabilities remain 100% free-tier; paid tier stays exclusively reserved for advanced AI voice, chat, and AI playlists.
- **Production Readiness:** **READY FOR LAUNCH** — Widgets, Daily Music Intelligence, Music Time Machine, Personal Artist Journeys, Interactive Discovery, and Musical Compatibility are production-ready; Private Music Circles ships safely behind `KEY_PRIVATE_MUSIC_CIRCLES = false` for controlled beta rollout.
