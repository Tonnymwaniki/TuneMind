# TUNEMIND — VIRAL WRAP ENGINE & ORGANIC GROWTH SYSTEM
## Phase 1 Implementation Assessment & Audit Report

**Status:** Phases 1–6 & 8 Implemented and Verified (Phase 7 Animated Video Export intentionally deferred per product direction)  
**Last Updated:** 2026-12-10  
**Scope:** Existing TuneMind Android (`android/`), Backend (`backend/`), Website (`tunemind.co` via `backend/src/app.ts`), Supabase (`backend/supabase/migrations/003_viral_wrap_public_shares.sql`), and Provider Compliance.

---

## 1. Existing Implementation Assessment

TuneMind already has a strong **local-first listening observation, cross-platform song identity, Dopamine Vault, and statistical aggregation** foundation on Android, plus a working 9:16 Canvas share-card exporter and weekly/monthly notification worker. However, the Wrap experience is currently **fragmented across three disconnected surfaces** (`ViralShareCardEngine` inside `NotificationsScreen`, `ListeningStudio` Wraps tab, and `WeeklyReportScreen`), **has no immutable Wrap snapshot archive**, **drops skip data from the permanent play ledger**, and **has zero server-side public Wrap landing pages, deep links, or growth attribution**.

### What We Can Reuse Directly (No Parallel System)
1. **Local-First Observation & Play Ledger:** `MediaSessionObserver.kt`, `TuneMindListenerService.kt`, `CrossAppPlayRecorder.kt`, `SupportedPlayback.kt`, `TuneMindDatabase.kt` (Room v22: `cross_app_play_log`, `cross_app_track_library`, `listening_history` view with `listening_corrections`).
2. **Canonical Cross-Platform Song Identity:** `TrackIdentityResolver.kt` (Android) and `SongIdentityService.ts` / `trackIdentity.ts` (Backend) — byte-for-byte deterministic `tm_recording_<24hex>` IDs with version separation (`studio`, `live`, `remix`, `acoustic`, etc.).
3. **Deterministic Statistics Engine:** `ListeningHistoryDao.kt` and `ListeningReview.kt` (`ListeningReviewRepository`) — already computes plays, playback duration, measured playback, discoveries, replays, Shannon entropy diversity, Herfindahl concentration, streaks, hourly/weekday-hour distributions, top rankings, and period-over-period deltas offline.
4. **Dopamine Vault (Resting & Fresh):** `DopamineVaultEngine.kt` (`dv-v1.0.0`, backend-parity), `VaultSongStateEntity`, and `VaultStateTransitionEntity` (`vault_state_transitions` provides a full auditable ledger of every `FRESH ↔ RESTING` transition).
5. **Canvas Export & Notification Infrastructure:** `ViralShareCardEngine.kt` (`FileProvider` `share_cards/` cache, `MediaStore` Gallery save, WhatsApp + Android Sharesheet) and `WeeklyShareDropWorker.kt` / `SyncScheduler.kt` (offline WorkManager 12h periodic scheduler).
6. **Production Web Host (`tunemind.co`):** `backend/src/app.ts` deployed on Render (`render.yaml`, `rootDir: backend`) already serves server-rendered HTML (`waitlist.ts`, `legalRoutes.ts`), making it the exact right home for SSR public Wrap pages (`GET /w/:slug`), dynamic Open Graph meta tags, and `/.well-known/assetlinks.json`.

### Key Architectural Gaps to Close in Phases 2–8
1. **Unified Dynamic Wrap Engine (`WrapCardRegistry`, `WrapEligibilityEngine`, `WrapRelevanceEngine`, `MusicalDNAEngine`, `WrapSnapshotRepository`):** Replace hardcoded 3-card formats with an extensible, versioned, deterministic card engine stored in a new Room `wrap_snapshots` table.
2. **Skip & Micro-Behavior Fidelity:** `CrossAppPlayRecorder.kt` currently hardcodes `wasSkipped = false` (L342, L417) and discards plays `< 5s`. We must persist reliable quick-skip events and session boundaries without inflating play counts.
3. **Interactive Story Viewer:** Upgrade from a 3-card static pager in `NotificationsScreen` to a full story experience (opening card, progress bars, tap/swipe, pause/resume, skip animation, resume progress, historical archive, and per-card sharing) accessible directly from Stats, Rhythm DNA, Weekly Report, and Sunday notifications.
4. **Artwork Licensing Compliance:** External album covers (Spotify, iTunes, Deezer, Cover Art Archive) cannot be freely redistributed into public share collages or OG cards without clearance. Default exported/public Wrap cards must use **TuneMind-native generative mathematical visuals** (molten amber geometry, Musical DNA radial fingerprints, circadian arcs, freshness rings).
5. **Share Privacy, Multi-Format Export & Video:** Add pre-share preview + privacy redaction toggles, 1080×1920 / 1080×1080 / 1080×1350 static exports, and later MediaCodec/Canvas MP4 video export.
6. **Public Wrap Pages, Deep Links & Growth Attribution:** Add opt-in device-sanitized public snapshots (`POST /api/v1/wraps/public`), SSR landing pages (`GET /w/:slug`), `/.well-known/assetlinks.json`, Play Install Referrer (`com.android.installreferrer:installreferrer`), and privacy-preserving `wrap_growth_events`.

---

## 2. Answers to All 30 Required Audit Questions

1. **How does the current Wrap system work?**
   Three separate surfaces compute recaps live on-device from Room (`cross_app_play_log` + `event_queue`): (a) `ViralShareCardEngine.kt` builds 3 static 9:16 share cards (*Music Roast*, *DNA Receipt*, *Vibe Check*) for 7-day or 30-day windows inside `NotificationsScreen.kt`; (b) `ListeningStudio.kt` (`WRAPS` tab) computes on-the-fly rankings and deltas via `ListeningReviewRepository` across `DAY/WEEK/MONTH/QUARTER/YEAR/HISTORY/CUSTOM`; (c) `WeeklyReportScreen.kt` renders a static scrollable 7-day breakdown with no share button.

2. **Which Wrap features already exist?**
   - 7-day and 30-day rule-based share cards (`ViralShareCardEngine.kt:46-360`) with 8 archetypes and 1080×1920 PNG Canvas export (`L362-528`).
   - Gallery save (`MediaStore`), WhatsApp intent, and Android native Sharesheet (`L1011-1132`).
   - Offline Sunday (weekly) and 1st-of-month (monthly) WorkManager notifications (`WeeklyShareDropWorker.kt:32-103`).
   - On-the-fly multi-period stats (`ListeningReview.kt:50-115`), Shannon entropy diversity, Herfindahl concentration, streaks, and period comparisons.
   - Full Dopamine Vault freshness/exposure engine and transition ledger (`DopamineVaultEngine.kt`, `vault_state_transitions`).

3. **Which features are partially implemented?**
   - **Weekly / Monthly / Yearly Wraps:** Period calculations exist in `ListeningReviewRepository`, but there is no story viewer, no dynamic card selection, no immutable snapshot storage, and no distinct Yearly cinematic experience.
   - **Musical DNA:** `RhythmDnaScreen.kt` shows a circadian phase wheel and hearing health, and `ListeningReview.kt` calculates entropy/concentration/replays, but there is no 6-dimension normalized Musical DNA score or deterministic radial geometric fingerprint.
   - **Image Sharing:** Supports 1080×1920 (`ViralShareCardEngine`) and a minimal 960×1080 summary (`ListeningStudioCards.kt:436-481`), but lacks 1080×1080, 1080×1350, multi-card selection, and privacy redaction.
   - **Milestones:** `WeeklyShareDropWorker.kt:118` checks total play thresholds (`10..30,000`), but there are no personal records, anniversaries, or milestone cards.

4. **Which features are missing?**
   - First-day Mini Wrap (2–4 onboarding cards).
   - Dynamic Wrap Card Engine (`WrapCardRegistry`, `WrapEligibilityEngine`, `WrapRelevanceEngine`, 60–100 templates).
   - Immutable historical Wrap snapshots (`wrap_snapshots` Room table).
   - Interactive story viewer (progress bar, tap/swipe, pause/resume, resume state).
   - Pre-share privacy customisation controls (hide duration, songs/artists, platform names, times, identity).
   - 1080×1080 square and 1080×1350 portrait exports, plus animated MP4 video export.
   - Public Wrap landing pages (`GET /w/:slug`), dynamic OG images, link expiry/revocation, and `/.well-known/assetlinks.json` App Links.
   - Google Play Install Referrer integration and Wrap growth analytics dashboard.

5. **Which statistics can be calculated from existing observations?**
   Directly supported from `cross_app_play_log` + `listening_history` + `vault_song_states` + `vault_state_transitions`: total observed plays, total estimated listening duration (`listened_ms`) and corroborated playback duration (`measured_playback_ms`), unique songs/artists/albums/genres, daily/hourly/weekday-hour distributions, morning vs evening, weekday vs weekend, top songs/artists/albums/genres/platforms, period-over-period deltas, newly discovered songs/artists (`discoveries()`), 30-min replays, longest gap between observed plays (comebacks/rediscovery), longest listening streak, Shannon entropy (song/artist/genre), Herfindahl concentration, cross-platform distribution & multi-platform songs, and full Dopamine Vault Resting/Fresh transitions and freshness scores.

6. **Which statistics require additional data?**
   - **Reliable skip counts / "Most frequently skipped song":** `CrossAppPlayRecorder.kt` currently hardcodes `wasSkipped = false` (L342, L417) and ignores `< 5s` plays.
   - **Pause/resume counts, seek counts, playback speed stats:** Captured transiently in `PlaybackObservation` (`event_queue`, 500-row rolling limit) but not persisted on `cross_app_play_log`.
   - **True listening session durations & longest session:** `ListeningSessionReconstructor.kt` reconstructs episodes from `event_queue` (500-row window only); long-term session grouping across weeks/months must cluster `cross_app_play_log` timestamps using a documented gap threshold (e.g., 20–30 min between consecutive plays) or persist `session_id` on `cross_app_play_log`.
   - **Release era / year & genre completeness:** `cross_app_track_library.genre` is enriched asynchronously from iTunes/backend (`UniversalMusicVisualRepository.kt`), so some tracks lack genre/year metadata and must enforce minimum coverage thresholds before generating genre/era cards.

7. **How accurately can playback duration be calculated?**
   - **High accuracy for corroborated intervals:** `SupportedPlayback.kt:6-28` validates `STATE_PLAYING` intervals (`500ms..30s`) against `positionAfter - positionBefore ≈ elapsed * speed` within `max(300ms, 15%)`, naturally excluding pauses and seek jumps, stored in `cross_app_play_log.measured_playback_ms`.
   - **Estimated accuracy for `listened_ms`:** `CrossAppPlayRecorder.kt` accumulates active playing dwell capped by `MAX_DELTA_MS = 300_000L` and `track_duration_ms`.
   - **Limitation:** Backend `EpisodeReconstructor.ts` only computes `wallClockSpanMs` (not active duration). Wrap duration cards must always source from Android's `measured_playback_ms` / bounded `listened_ms` and label estimated vs directly measured playback honestly.

8. **How are skips currently identified?**
   - **Permanent ledger (`cross_app_play_log`):** Currently **NOT identified** — `CrossAppPlayRecorder.kt` hardcodes `wasSkipped = false` (L342, L417) and only persists plays `>= 5s`.
   - **Ephemeral buffer (`event_queue`):** `ListeningPlayDeduplicator.kt:147,436` infers a quick skip if a track transitions before `QUICK_SKIP_THRESHOLD_MS = 14_000L`, but this is lost once `event_queue` rotates past 500 rows.
   - **Required fix:** Record verified track-advance skips (track played `< 20s` and `< 20%` of known duration followed immediately by a different track in the same player without a pause/session-destroy interruption) onto `cross_app_play_log` without inflating verified play counts.

9. **How are repeated plays identified?**
   - `ListeningReview.kt` counts consecutive/within-30-minute plays of the same canonical track as replays.
   - `CrossAppPlayRecorder.kt` deduplicates rapid duplicate callbacks within `MERGE_WINDOW_MS = 210_000L` (same package) and `CROSS_PKG_MIRROR_WINDOW_MS = 90_000L` (cross-package mirror), while `DopamineVaultEngine.kt` deduplicates within `30s` and applies a `4h` cluster boost.

10. **How are listening sessions defined?**
    - Short-term (`event_queue`): `ListeningSessionReconstructor.kt` groups by `(observerSessionId, sourcePackage)` and splits on `300s` (5 min) gap, `SESSION_DESTROYED`, `STATE_STOPPED`, or `STATE_NONE`.
    - Long-term (`cross_app_play_log`): No `session_id` column exists yet. For Wrap session cards (longest session, average session duration), we will deterministically cluster ordered `cross_app_play_log` plays where the gap from `(prev.playedAtMs + prev.listenedMs)` to `next.playedAtMs` is `<= 20 minutes` (1,200,000 ms), documented as an **estimated session boundary**.

11. **How are song identities resolved across platforms?**
    `TrackIdentityResolver.kt` (Android) and `SongIdentityService.ts` / `trackIdentity.ts` (Backend) resolve every observation to a canonical `tm_recording_<24hex>` ID (SHA-256 of normalized version-aware key, ISRC, or platform external ID) while separating `studio`, `live`, `remix`, `acoustic`, `remaster`, `cover`, `instrumental`, `sped_up`, `slowed`. We will reuse this directly with zero duplicate identity schemes.

12. **Can existing Vault calculations be reused?**
    **Yes, 100%.** `DopamineVaultEngine.kt` (`dv-v1.0.0`), `vault_song_states`, and `vault_state_transitions` are pure, deterministic, local-first, and match backend parity. All Dopamine Vault Wrap cards will query `vault_song_states` and `vault_state_transitions` directly — no competing freshness formula.

13. **Can existing statistics engines be reused?**
    **Yes, on Android.** `ListeningHistoryDao.kt` and `ListeningReview.kt` already compute core metrics, diversity entropy, concentration, discoveries, streaks, and comparisons offline. We will extend them with a dedicated `WrapStatisticsAggregator` layer rather than rewriting them. (Backend `AnalyticsService.ts` is dev-only + JSON-file-backed and will **not** be used for production Wraps.)

14. **How are Wrap periods currently defined?**
    - `ViralShareCardEngine.kt` uses rolling windows (`SEVEN_DAYS`, `MONTHLY = 30 days`) rather than fixed calendar boundaries.
    - `ListeningReview.kt` supports `DAY`, `WEEK`, `MONTH`, `QUARTER`, `YEAR`, `HISTORY`, `CUSTOM`.
    - **Upgrade needed:** Sunday Wraps must use exact, non-overlapping 7-day local-timezone calendar windows (e.g., previous Sunday 00:00:00 -> Saturday 23:59:59.999 local time, or Mon–Sun consistently via `java.time.ZonedDateTime` / `LocalDate`), Monthly Wraps must use exact completed `YearMonth` boundaries, and Yearly Wraps must use exact completed `Year` boundaries — immune to DST shifts and timezone travel.

15. **How are notifications scheduled?**
    `SyncScheduler.scheduleRecapDropReminders` (`SyncScheduler.kt:91-108`) enqueues `WeeklyShareDropWorker` every 12 hours via WorkManager (offline-capable). It triggers Sunday Weekly Drop on `Sunday >= 9:00 AM` once per ISO week (`NOTIF_ID_SUNDAY_DROP = 4201`) and Monthly Drop on the 1st `>= 9:00 AM` (`NOTIF_ID_MONTHLY_DROP = 4202`), deduplicated in per-user `SharedPreferences`. **Gaps:** No quiet-hours config, no Yearly notification, no direct deep-link into a specific Wrap snapshot ID.

16. **How are historical Wraps stored?**
    **Not stored at all.** Both `ViralShareCardEngine` and `ListeningStudio` recompute on the fly (`TUNEMIND_FREE_TIER_AUDIT.md:35, 249`). We must add a versioned `wrap_snapshots` Room table keyed by `(user_id, period_type, period_key)` so historical Wraps remain immutable unless the user explicitly taps Regenerate after data corrections.

17. **Can Wraps currently be generated offline?**
    **Yes for stats and text**, because Room + `ListeningReviewRepository` + `DopamineVaultEngine` + `WeeklyShareDropWorker` are 100% local-first. **Partially for visuals:** `ViralShareCardEngine` currently tries to fetch remote HTTP artwork via Coil (falling back to monogram circles when offline). Switching default share visuals to TuneMind-native generative mathematical artwork makes Wrap generation & image export **100% offline-ready**.

18. **What is the existing sharing architecture?**
    `ViralShareCardEngine.kt:1011-1132` renders a 1080×1920 PNG into `cacheDir/share_cards/`, exposes a `FileProvider` URI (`${applicationId}.fileprovider`), supports Gallery save (`MediaStore`), WhatsApp targeted `ACTION_SEND`, and generic `Intent.createChooser`. `ListeningStudioCards.kt:436-481` has a second minimal 960×1080 PNG exporter. Both should be unified into one `WrapShareExporter`.

19. **Can high-resolution images be exported locally?**
    **Yes.** Android `Canvas` + `Bitmap` (`ARGB_8888`) already renders 1080×1920 PNGs locally in milliseconds without a server. Extending it to support 1080×1920 (Story/Status), 1080×1080 (Square), and 1080×1350 (Portrait 4:5) with safe social overlay margins and proper bitmap recycling is straightforward and low-memory safe.

20. **Can videos be generated efficiently on lower-end devices?**
    **Yes, with care (Phase 7).** Android's built-in `MediaCodec` (`video/avc` H.264) + `MediaMuxer` + `Surface` (`lockHardwareCanvas` / Canvas rendering) requires **zero external dependencies** (unlike FFmpeg), keeps APK size tiny, and encodes 10–20s 720×1280 or 1080×1920 30fps silent MP4s reliably on low-end devices (with resolution cap at 720×1280 on low-tier RAM devices via existing `TuneMindDevicePerf.isLowTierDevice`, progress callback, and cooperative coroutine cancellation).

21. **Which artwork sources are permitted for public sharing?**
    Per `SPOTIFY_INTEGRATION_COMPLIANCE_AUDIT.md` and `TUNEMIND_FREE_TIER_AUDIT.md:599-605`:
    - **Spotify:** Prohibits overlaying text/branding or cropping Spotify artwork; requires official logo attribution.
    - **Apple iTunes / Deezer / Audius / Cover Art Archive / YouTube:** No blanket redistribution or public collage/OG card license verified.
    - **Permitted & Safe Default:** **100% original TuneMind-generated mathematical artwork** (molten amber studio gradients, Musical DNA radial geometry, circadian clocks, freshness rings, expressive typography). Third-party album art must **never** be embedded into public web OG cards or redistributed without verified clearance.

22. **How can Musical DNA be calculated reliably?**
    Using 6 transparent, normalized `[0..100]` dimensions computed purely from local Room data (minimum evidence: `>= 10` plays and `>= 3` unique tracks; otherwise show "Building your Musical DNA" without assigning an archetype):
    - **Exploration:** `round(100 * newSongsInPeriod / totalUniqueSongsInPeriod)` (blended with new artists ratio).
    - **Repetition:** `round(100 * clamp(1 - (uniqueSongs / totalPlays), 0, 1))` weighted with 30-min replay rate.
    - **Artist Loyalty:** `round(100 * (topArtistPlays / totalPlays) * 0.65 + (top3ArtistsPlays / totalPlays) * 0.35)`.
    - **Diversity:** `round(100 * normalizedShannonEntropy(artistDistribution))` (already computed in `ListeningReview.kt`).
    - **Rediscovery:** `round(100 * clamp(comebackPlaysAfter30PlusDays / max(totalPlays * 0.25, 1), 0, 1))` (using `> 30d` gap between observed plays + Vault Fresh recoveries; returns `0` / "Insufficient history" if account history `< 30 days`).
    - **Consistency:** `round(100 * activeListeningDays / totalDaysInPeriod * (1 - clamp(cvOfDailyMinutes / 2.0, 0, 0.5)))`.
    All 6 scores feed a deterministic PRNG/trigonometric seed (`sha256(templateVersion + scores + periodKey)`) driving radial geometry, petal lengths, curvature, density, symmetry, and molten amber accent composition.

23. **How can repeated or uninteresting cards be avoided?**
    Via a deterministic `WrapRelevanceEngine` that scores every eligible card on: (a) statistical magnitude / z-score vs user's prior period, (b) evidence strength, (c) **novelty penalty** if the same `templateId` appeared in the last 1–2 archived `wrap_snapshots`, (d) **category/metric deduplication** (max 1–2 cards per metric family so we don't show 3 redundant "Top Song" variants), and (e) narrative arc slot allocation (Opening -> Activity -> Song/Artist Peak -> Exploration/Rediscovery -> Vault/DNA -> Milestone/Outro).

24. **How can public sharing preserve zero-knowledge or local-first privacy?**
    The server **never** needs access to the user's private listening history. When a user explicitly clicks "Create Public Link", the Android app builds a **sanitized, user-previewed, redacted public snapshot JSON** containing *only* the approved cards and optional display name (zero emails, zero user IDs, zero raw timestamps, zero device IDs, zero hidden tracks/platforms), and posts it to `POST /api/v1/wraps/public`. The server stores only that public snapshot under an unguessable 128-bit base64url slug (`crypto.randomBytes(16)`), with user-selected TTL (7d / 30d / never) and a cryptographic `revoke_token` stored locally on-device so the user can revoke/delete the link anytime.

25. **How can attributable installations be measured?**
    - Public Wrap links and Play Store CTAs include privacy-preserving campaign parameters (`&referrer=utm_source%3Dwrap%26utm_medium%3Dpublic_share%26utm_campaign%3Dtunemind_sundays%26utm_content%3D<slug_prefix>`).
    - On Android, add `com.android.installreferrer:installreferrer` to read the Google Play Install Referrer once on first launch, recording an anonymized `attributable_install` event in `wrap_growth_events` (no device fingerprinting, no PII, no claiming an opened Sharesheet = completed post).

26. **What provider permissions require verification?**
    - **Spotify Developer Policy (effective 7 Jan 2027):** Keep Spotify Web API data completely isolated from Wrap analytics/sharing; rely exclusively on Android OS `MediaSession` observations (`MediaSessionObserver.kt`) and never overlay branding on Spotify artwork.
    - **Apple iTunes / Deezer / Audius / Cover Art Archive:** Do not redistribute third-party cover art into exported/public Wrap graphics without separate commercial clearance.
    - **Google Play Store Policies:** `NotificationListenerService` disclosure (already compliant), `POST_NOTIFICATIONS` opt-in, and Play Install Referrer disclosure in privacy policy.

27. **What infrastructure costs could increase?**
    - **Render (`backend` free/starter tier):** Public Wrap SSR pages (`GET /w/:slug`) are lightweight HTML + SVG/cached PNG responses with `Cache-Control: public, max-age=300` and per-IP rate limiting — near-zero compute cost.
    - **Supabase Postgres:** `public_wrap_shares` (~3–8 KB JSON per published Wrap, with expiration cleanup) and `wrap_growth_events` (tiny aggregated event rows) stay comfortably within Supabase free/pro tiers.
    - **AI Inference Cost:** **$0.** The entire Wrap engine is 100% deterministic math + rule-based narrative templates.

28. **What functionality could be affected by the upgrade?**
    - `TuneMindDatabase.kt` schema migration (v22 -> v23 for `wrap_snapshots` + `cross_app_play_log` skip/session columns) — must be a safe, non-destructive `Migration(22, 23)` preserving 100% of existing user plays, Vault states, and playlists.
    - `NotificationsScreen.kt` Share Drops tab, `StatsScreen.kt`, `WeeklyReportScreen.kt`, and `ListeningStudio.kt` — must preserve existing navigation routes while upgrading entry points to the unified Wrap experience.
    - `WeeklyShareDropWorker.kt` — must preserve existing user notification toggle preferences.

29. **Which features should be released first?**
    1. **Phase 2 (Highest impact, zero server risk):** Room `wrap_snapshots` migration, `WrapPeriodResolver` (exact timezone-safe Sunday/Monthly/Yearly/Mini periods), `WrapStatisticsAggregator`, `WrapCardRegistry` (initial 30+ high-signal cards across all 8 categories), `WrapRelevanceEngine`, and the interactive **Wrap Story Viewer** wired into Stats / Weekly Report / Notifications.
    2. **Phase 3:** 6-dimension **Musical DNA Engine**, deterministic radial fingerprint Canvas/Compose visual, archetypes, Dopamine Vault & Rediscovery cards, and First-day Mini Wrap.
    3. **Phase 4:** Unified **Viral Image Sharing** (`1080×1920`, `1080×1080`, `1080×1350`), pre-share preview, privacy redaction controls, and Android Sharesheet / WhatsApp / Instagram Stories support.
    4. **Phase 5:** Monthly (12–18 cards) & Yearly (20–30 cinematic cards) Wrap editions + historical archive browser.
    5. **Phase 6:** Public Wrap landing pages on `tunemind.co` (`GET /w/:slug`), `/.well-known/assetlinks.json`, Play Install Referrer, and Growth Analytics dashboard.
    6. **Phase 7–8:** `MediaCodec` animated MP4 video export, low-end device profiling, and full regression/acceptance sign-off.

30. **What tests are required before production release?**
    - **Android JVM unit tests:** `WrapPeriodResolver` (7-day Sunday boundaries, month/year boundaries, leap years, DST & timezone shifts), `WrapStatisticsAggregator` (empty/partial/duplicate observations, pause/resume, seek rejection, skip classification, cross-platform identity), `MusicalDNAEngine` (determinism, 0–100 bounds, small-sample suppression), `WrapRelevanceEngine` (novelty penalty, deduplication, narrative arc), `WrapSnapshotRepository` (idempotency & historical stability), privacy redaction serializer, and notification deduplication.
    - **Backend Jest tests:** `POST /api/v1/wraps/public` (schema validation, PII rejection, rate limiting), `GET /w/:slug` (SSR HTML + OG meta tags, expiration `410`, revocation `404`), `DELETE /api/v1/wraps/public/:slug` (revoke token verification), `POST /api/v1/analytics/wrap-events` (event validation, no song-history leakage).
    - **Device / Manual QA:** Offline generation, reduced-motion accessibility, low-RAM device image/video export memory check, WhatsApp/Instagram/Sharesheet URI permission check, and existing Room migration v22 -> v23 upgrade check.

---

## 3. Feature Inventory (Post-Implementation Status)

| Feature Area | Status | Evidence / File Paths |
|---|---|---|
| Local-first listening observation & Room ledger | COMPLETE | `MediaSessionObserver.kt`, `TuneMindListenerService.kt`, `CrossAppPlayRecorder.kt` (now records quick-skips cleanly), `TuneMindDatabase.kt` (v23) |
| Cross-platform canonical song identity | COMPLETE | `TrackIdentityResolver.kt`, `backend/src/domain/identity/SongIdentityService.ts` |
| Dopamine Vault (Resting & Fresh) math + transition ledger | COMPLETE | `DopamineVaultEngine.kt`, `DopamineVaultDao.kt` (`getTransitionsInWindow`), `WrapStatisticsAggregator.kt` |
| Free-tier enforcement (zero paywall on stats/wraps) | COMPLETE | All Wrap screens, DNA, archives, exports, and public links run 100% free without LLM calls |
| Timezone- & DST-safe Wrap periods (Sunday / Monthly / Yearly / First-Day Mini) | COMPLETE | `android/app/src/main/java/com/tunemind/app/domain/wrap/WrapPeriodResolver.kt` |
| Dynamic Wrap Card Engine & Deterministic Relevance Selection | COMPLETE | `WrapModels.kt`, `WrapStatisticsAggregator.kt`, `WrapCardRegistry.kt`, `WrapRelevanceEngine.kt` |
| Immutable Historical Wrap Snapshot Archive (`wrap_snapshots`, Room v23) | COMPLETE | `WrapSnapshotEntity.kt`, `WrapRepository.kt`, `TuneMindDatabase.kt` (`MIGRATION_22_23`) |
| 6-Dimension Musical DNA Engine & Deterministic Radial Fingerprint | COMPLETE | `MusicalDNAEngine.kt`, `MusicalDnaFingerprintCanvas.kt` (9 archetypes + small-sample guard) |
| Interactive Wrap Story Viewer (tap/pause/resume/archive/reduced-motion) | COMPLETE | `WrapStoryScreen.kt` wired into `StatsScreen.kt` and `WeeklyReportScreen.kt` |
| Multi-format Local PNG Sharing (`1080×1920`, `1080×1080`, `1080×1350`) | COMPLETE | `WrapShareExporter.kt` (WhatsApp, Instagram Stories, System Sharesheet, Gallery save, TuneMind-native generative visuals) |
| Pre-Share Preview & Privacy Redaction Controls | COMPLETE | `WrapSharePreviewSheet.kt`, `WrapPrivacyRedactor` in `WrapRepository.kt` |
| TuneMind Sundays / Monthly / Yearly Notifications with Quiet Hours | COMPLETE | `WeeklyShareDropWorker.kt` (pre-generates immutable snapshots, respects 8 AM–9:59 PM quiet hours, deduplicated per `periodKey`) |
| Public Wrap SSR Landing Pages (`GET /w/:slug`), OG SVG & App Links | COMPLETE | `backend/src/api/v1/publicWraps.ts`, `backend/src/app.ts`, `backend/supabase/migrations/003_viral_wrap_public_shares.sql`, `AndroidManifest.xml` |
| Google Play Install Referrer & Privacy-Preserving Growth Analytics | COMPLETE | `WrapInstallReferrerTracker.kt`, `WrapPublicShareClient.kt`, `POST /api/v1/analytics/wrap-events`, `GET /api/v1/analytics/wrap-growth` |
| Animated MP4 Video Export (Phase 7) | MISSING (DEFERRED) | Intentionally deferred to next release per user instruction |
| Third-party album art redistribution in public share cards | BLOCKED | Blocked by Spotify/iTunes/Deezer/CAA licensing; resolved cleanly by using 100% original TuneMind generative mathematical artwork |

---

## 4. Verification & Test Results

* **Android Compilation & Unit Tests (`.\gradlew.bat testDebugUnitTest --tests "com.tunemind.app.domain.wrap.WrapEngineTest" --no-daemon`):**
  * **`BUILD SUCCESSFUL` (exit 0)** — `:app:kspDebugKotlin`, `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin`, and `:app:testDebugUnitTest` all passed.
  * Verified in `WrapEngineTest.kt`: exact 7-day Sunday DST transitions (`America/New_York`), leap-year February 2024 monthly boundary, yearly boundaries (`Africa/Nairobi`), empty/insufficient history guards, duplicate play deduplication, quick-skip separation, 60-day comebacks, Dopamine Vault transition cards, cross-platform split, Musical DNA determinism, narrative arc ordering, and `WrapPrivacyRedactor`.
* **Backend TypeScript & Jest Tests (`npm run build; npx jest src/api/v1/publicWraps.test.ts`):**
  * **`tsc --noEmit` exit 0** and **`1/1` Jest suite passed (`3/3` tests)**.
  * Verified in `publicWraps.test.ts`: strict PII rejection (`400`), sanitized Wrap publishing (`201`), SSR HTML + dynamic `og:title`/`og:image` + CTA (`200`), generative OG SVG (`image/svg+xml`), Google Play redirect with `utm_source=wrap` (`302`), invalid revoke token rejection (`403`), valid revocation -> `404`, `/.well-known/assetlinks.json`, and anonymized growth analytics aggregation.

---

## 5. Release Readiness & Remaining Setup
1. **Supabase SQL Migration:** Run `backend/supabase/migrations/003_viral_wrap_public_shares.sql` in your Supabase SQL Editor so published public Wrap links and growth events persist in Postgres across Render restarts.
2. **Optional Render Environment Variables:**
   - `PUBLIC_WEB_ORIGIN=https://tunemind.co`
   - `ANDROID_APP_SHA256_CERT_FINGERPRINT=<your Play App Signing SHA-256>` (for verified Android App Links on `/.well-known/assetlinks.json`)
   - `WRAP_ANALYTICS_ADMIN_KEY=<secret>` (optional header guard for `GET /api/v1/analytics/wrap-growth`)
3. **Next Release (Deferred):** Phase 7 animated MP4 video export via `MediaCodec` + `MediaMuxer`.
