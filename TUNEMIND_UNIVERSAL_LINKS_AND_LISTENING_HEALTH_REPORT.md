# TUNEMIND — UNIVERSAL MUSIC LINKS & LISTENING HEALTH CENTRE V1
## Architecture Audit & Implementation Report

**Status:** Version 1 Implementation Complete — Verified via Android JVM Unit Tests & Backend Jest Integration Tests  
**Last Updated:** 2026-12-10  
**Scope:** Android (`android/`), Backend & Public Website (`backend/`), Supabase (`backend/supabase/migrations/005_universal_music_links.sql`), and Provider Compliance.

---

## 1. Existing Architecture Assessment & Reused Components

TuneMind already provides strong canonical identity, local-first observation, metadata correction, and public web hosting foundations that were extended without duplication:

- **Canonical Recording Identity:** Reused `TrackIdentityResolver.kt` (`tm_recording_<24hex>` + `RecordingVersion`), `RecordingIdentityEntity`, and `RecordingPlatformIdentityEntity` (`CrossAppLibraryEntities.kt`).
- **Universal Song Cards & Profile Sheet:** Reused `TuneMindTrackCard.kt` and `UniversalSongMemoryProfileSheet` (`SongProfileSheet.kt`) to surface **Share Universal Song Link** across History, Library, Fresh, Resting, Dopamine Vault, For You, and Search without cluttering cards or modifying Play buttons.
- **Metadata Corrections:** Reused `ListeningCorrection` + `listening_history` SQLite view (`ListeningHistoryDao.kt`: `correct()` / `restore()`) so corrections never mutate raw `cross_app_play_log` rows and support 1-tap Undo without double-counting.
- **Observation & Sync Pipeline:** Reused `TuneMindListenerService.kt`, `MediaSessionObserver.kt`, `CrossAppPlayRecorder.kt`, `EventBufferRepository.kt`, `SyncScheduler.kt`, and `EventSyncWorker.kt` (no duplicate media observer).
- **Public Webpage & Domain:** Reused `backend/src/app.ts` and `https://tunemind.co` alongside `/w/:slug` Viral Wrap pages to host `/s/:slug` Universal Music Links and `/s/:slug/og.svg`.
- **Feature Flags:** Extended `RetentionFeatureFlags.kt` with all Universal Links & Listening Health flags.

---

## 2. Answers to All 25 Required Audit Questions

1. **How are canonical recordings currently identified?**
   Via `TrackIdentityResolver.kt` (`tm_recording_<24hex>` SHA-256 of normalized title, primary artist, and `RecordingVersion`), persisted in Room `recording_identities` and mirrored by `buildCanonicalRecordingId()` in `backend/src/domain/universalLinks/trackResolver.ts`.
2. **Which provider identifiers are already stored?**
   `CrossAppTrackEntity` stores `ytmVideoId`, `deezerUrl`, `audiusStreamUrl`, `primarySourcePackage`, and `sourcePackagesCsv`; `RecordingPlatformIdentityEntity` stores `(platform, externalTrackId, externalAlbumId, externalArtistId, sourcePackage, matchingMethod, matchingConfidence, verificationStatus)`.
3. **Which platforms support legitimate direct recording resolution?**
   - **Apple Music** (official public iTunes Search API `itunes.apple.com/search`, free, no auth).
   - **Deezer** (official public Deezer Search API `api.deezer.com/search`, free, no auth).
   - **Spotify & YouTube Music** (direct track links whenever a verified `spotifyTrackId` or `ytmVideoId` is already present on the recording).
4. **Which platforms require search-only fallbacks?**
   **Audiomack, Boomplay, Amazon Music, SoundCloud, Tidal** (and Spotify/YouTube Music when no verified track ID is already stored) use clearly labelled `SEARCH_ONLY` official search URLs — never fabricated IDs or misrepresented as verified matches.
5. **Are existing provider permissions sufficient?**
   **Yes** for V1. Apple iTunes Search and Deezer public search require no OAuth credentials, and search fallback URLs use official public web search endpoints. No scraping, DRM bypass, or unauthorized streaming embed is used.
6. **Can existing Wrap sharing infrastructure be reused?**
   **Yes.** `backend/src/app.ts` public routing, SVG social preview generation (`og.svg`), Play Store referrer redirect (`/install`), rate limiting, and Android native `Intent.ACTION_SEND` Sharesheet patterns are reused directly.
7. **Is the public website ready to host music links?**
   **Yes.** `createUniversalLinksRouter()` is mounted directly in `backend/src/app.ts` serving `GET /s/:slug`, `GET /s/:slug/og.svg`, and `GET /s/:slug/install` on `https://tunemind.co`.
8. **How will recording match confidence be calculated?**
   `scoreCandidateMatch()` in `trackResolver.ts`: exact ISRC match → `VERIFIED (0.99)`; version mismatch (`studio` vs `remix`/`live`/`acoustic`/`cover`/`sped_up`/`slowed`/`instrumental`/`radio_edit`/`remaster`) → `AMBIGUOUS (0.25)`; otherwise weighted token similarity (`0.55 * title + 0.45 * artist`) with duration corroboration (`+0.08` within 4s, `-0.35` if >25s diff); `>= 0.90` `VERIFIED`, `>= 0.78` `HIGH_CONFIDENCE`, `< 0.78` `AMBIGUOUS`.
9. **How will incorrect recording matches be corrected?**
   Visitors can submit broken/mismatch reports via `POST /api/v1/universal-links/:slug/report` (stored in `universal_link_broken_reports`), and users can apply non-destructive personal metadata corrections + Undo in Listening Health (`listening_corrections`).
10. **How will public link security be maintained?**
    1) Unguessable random slugs (`crypto.randomBytes(8).toString('base64url')`); 2) Strict HTTPS host allowlist (`validateProviderUrl`) blocking `javascript:`, `http://`, IP literals, credentials, and open redirects; 3) Zero sharer PII, listening history, or account IDs stored in `universal_music_links`; 4) Per-IP rate limiting + Supabase RLS enabled with zero public policies.
11. **How does the existing listening observer work?**
    `TuneMindListenerService` binds to Android's `NotificationListenerService`, initializes the process-wide `MediaSessionObserver`, listens to active `MediaController` callbacks, filters ads (`MediaAdvertisementFilter`), and feeds `CrossAppPlayRecorder` + `EventBufferRepository`.
12. **Which diagnostic information already exists?**
    `PermissionUtils.hasNotificationListenerPermission`, `TuneMindListenerService.isConnected`, `ActivePlaybackSnapshot`, `EventQueueDao.getUnsynced`, `CrossAppPlayLogEntity.syncedToCloud`, and `importBatchId`. V1 adds `ListeningPipelineDiagnostics` atomic counters and `observation_gaps` persistence.
13. **Can observer availability be measured reliably?**
    **Yes, conservatively.** `TuneMindListenerService` now records confirmed `OBSERVER_DISCONNECTED` / `PERMISSION_REVOKED` rows in `observation_gaps` and closes them on `onListenerConnected()`. `ListeningHealthEngine.computeCoverageSummary()` reports observer availability honestly and never equates observer availability with % of actual music captured.
14. **How are duplicate observations currently prevented?**
    `CrossAppPlayRecorder` applies a 2-second heartbeat debounce (`lastHeartbeatAtByTrack`), per-package active session tracking (`activeByPackage`), and cooldown deduplication (`lastCountedPlayAtByKey` / `lastAnyPkgPlayAtByKey`) alongside `ListeningPlayDeduplicator`.
15. **How are legitimate repeated plays identified?**
    When a user finishes/restarts a song after the session verification window and cooldown elapse, `CrossAppPlayRecorder` opens a fresh `ActiveSessionState` with a new `playLogId` UUID so genuine repeats are counted accurately.
16. **Can the current event queue silently lose records?**
    `EventBufferRepository` caps raw observation ticks in `event_queue` at `MAX_OBSERVATIONS = 3,000` (pruning oldest every 50 inserts), **but** permanent plays in `cross_app_play_log` and `cross_app_track_library` are **never pruned**. Listening Health now exposes `eventQueueCount / 3000` transparently.
17. **How does synchronisation failure recovery work?**
    `SyncScheduler` uses Android `WorkManager` with `NetworkType.CONNECTED` and exponential backoff (`EventSyncWorker`). When in guest or private-session mode, Listening Health explicitly displays `"Disabled (Local-only mode)"` rather than an error.
18. **Can observation gaps be detected accurately?**
    Confirmed listener disconnect and permission-revocation gaps are recorded accurately in `observation_gaps` with `start_ms`, `end_ms`, `category`, `confidence`, and `recovered` status.
19. **How are metadata corrections currently handled?**
    Via Room `listening_corrections` joined onto `cross_app_play_log` by the `listening_history` view — preserving the original observation untouched and allowing instant 1-tap `restore()` Undo.
20. **How will manually added records be distinguished?**
    Explicitly tagged with `sourcePackage = "manual_user_entry"`, `importBatchId = "manual_user_entry"`, `sourceAppName = "<Platform> (Manual)"`, and unknown duration preserved honestly as `0L`.
21. **Is backup functionality genuinely available?**
    Not yet (local-first Room storage only). Listening Health displays this honestly (`"Local-first Room storage active. Automated cloud backup is not yet enabled in V1."`) rather than a fictional backup status.
22. **What permissions are necessary?**
    Only Android Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`) and optional Battery Optimisation exemption — zero unnecessary permissions requested.
23. **What infrastructure costs could increase?**
    **$0.** Uses existing Express backend, existing Supabase tier, free public iTunes/Deezer APIs, and local Android Room diagnostics.
24. **What battery impact is expected?**
    Negligible — zero background polling added; diagnostics are read on-demand when the user opens Listening Health, and gap recording is purely event-driven on OS connect/disconnect callbacks.
25. **Which capabilities are ready for production?**
    All V1 Universal Music Link capabilities (9-platform resolver, URL validator, `/s/:slug` landing page, OG SVG, preferred-platform memory, offline cache, Share Song sheet) and Listening Health Centre (observer status, live tracking test, detected players, storage/sync/coverage diagnostics, missing play reports, manual records, non-destructive metadata corrections + Undo, privacy-safe diagnostic export).

---

## 3. Supported Provider Matrix

| Provider | Resolution Tier | Direct Track Link Condition | Search Fallback | URL Host Allowlist |
|---|---|---|---|---|
| **Apple Music** | `VERIFIED` / `HIGH_CONFIDENCE` | Official public iTunes Search API (version + duration scored) | Yes (`music.apple.com`) | `music.apple.com`, `itunes.apple.com` |
| **Deezer** | `VERIFIED` / `HIGH_CONFIDENCE` | Official public Deezer Search API (version + duration scored) | Yes (`www.deezer.com`) | `www.deezer.com`, `deezer.com` |
| **Spotify** | `VERIFIED` (when ID present) / `SEARCH_ONLY` | Verified 22-char base62 track ID from recording | Yes (`open.spotify.com/search`) | `open.spotify.com` |
| **YouTube Music** | `VERIFIED` (when ID present) / `SEARCH_ONLY` | Verified 11-char `ytmVideoId` from recording | Yes (`music.youtube.com/search`) | `music.youtube.com`, `www.youtube.com`, `youtu.be` |
| **Audiomack** | `SEARCH_ONLY` | Public unauthenticated search API unavailable | Yes (`audiomack.com/search`) | `audiomack.com` |
| **Boomplay** | `SEARCH_ONLY` | Public unauthenticated search API unavailable | Yes (`www.boomplay.com/search`) | `www.boomplay.com`, `boomplay.com` |
| **Amazon Music** | `SEARCH_ONLY` | Public unauthenticated search API unavailable | Yes (`music.amazon.com/search`) | `music.amazon.com` |
| **SoundCloud** | `SEARCH_ONLY` | Public unauthenticated search API unavailable | Yes (`soundcloud.com/search`) | `soundcloud.com` |
| **Tidal** | `SEARCH_ONLY` | Public unauthenticated search API unavailable | Yes (`listen.tidal.com/search`) | `listen.tidal.com`, `tidal.com` |

---

## 4. Feature Inventory & Evidence

| Area | Capability | Status | File Paths |
|---|---|---|---|
| Part A | Universal Track Resolver (version-aware, confidence scoring, 9 adapters, strict HTTPS validator) | **COMPLETE** | `backend/src/domain/universalLinks/trackResolver.ts` |
| Part A | Universal Link API, `/s/:slug` Public Webpage, Preferred Platform `localStorage`, `/s/:slug/og.svg`, `/install`, Broken Link Reports & Analytics | **COMPLETE** | `backend/src/api/v1/universalLinks.ts`, `backend/src/app.ts`, `backend/supabase/migrations/005_universal_music_links.sql` |
| Part A | Android Universal Link Client (Room v25 offline cache + honest offline fallback) & Share Preview Dialog | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/links/UniversalMusicLinkClient.kt`, `android/app/src/main/java/com/tunemind/app/ui/links/UniversalShareSongDialog.kt` |
| Part A | Share Song integrated into Universal Song Cards via `UniversalSongMemoryProfileSheet` | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/ui/components/SongProfileSheet.kt` |
| Part A | Universal Album / Artist / Playlist Links & QR Sharing | **DEFERRED** | Foundation ready via `recording_id` / slug schema; deferred to V2 per spec Section 16. |
| Part B | Room v25 (`observation_gaps`, `missing_play_reports`, `universal_link_cache`) & Listener Gap Tracking | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/health/HealthEntities.kt`, `TuneMindDatabase.kt` (`MIGRATION_24_25`), `TuneMindListenerService.kt` |
| Part B | Listening Health Engine, Coverage Calculator & Privacy-Safe Diagnostic Exporter | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/domain/health/ListeningHealthEngine.kt` |
| Part B | Listening Health & Tracking Centre UI (Observer Status, Live Tracking Test, Detected Players, Storage/Sync/Coverage, Missing Play / Manual Entry, Metadata Corrections + Undo, Redacted Export) | **COMPLETE** | `android/app/src/main/java/com/tunemind/app/ui/health/ListeningHealthDialog.kt`, wired into `SettingsScreen.kt` |
| Part B | Automated Cloud Backup & Restore | **DEFERRED** | Displayed honestly as unavailable in V1 Backup Health card. |

---

## 5. Automated Verification Results

All automated test suites were executed after the final code edit:

1. **Backend TypeScript Compilation (`npm run build` / `tsc --noEmit`):** **PASS (0 errors)**
2. **Backend Jest Suite (`npx jest src/api/v1/universalLinks.test.ts src/api/v1/connection.test.ts src/api/v1/publicWraps.test.ts`):**
   - **PASS — 3/3 test suites passed, 10/10 tests passed**
   - Verified version mismatch rejection (`studio` vs `remix`/`live`/`sped_up`), exact ISRC `VERIFIED`, HTTPS allowlist blocking `javascript:`/`http://`/IPs/spoofed hosts, duplicate link reuse, `/s/:slug` HTML + OG tags + preferred platform JS, `/s/:slug/og.svg`, `/s/:slug/install` `302`, broken link reporting, and strict PII-rejecting analytics (`400`).
3. **Android Compile & JVM Unit Tests (`.\gradlew.bat testDebugUnitTest --tests "com.tunemind.app.domain.health.ListeningHealthAndLinksTest" --tests "com.tunemind.app.domain.retention.RetentionEngineTest" --tests "com.tunemind.app.domain.wrap.WrapEngineTest" --no-daemon`):**
   - **BUILD SUCCESSFUL — 17/17 tests passed**
   - Verified `ObserverHealthStatus` (`READY` vs `DISCONNECTED` vs `PERMISSION_MISSING` vs `ACTIVE`), confirmed downtime coverage calculation, diagnostic report PII redaction & manufacturer opt-in toggle, Universal Link share message formatting, plus full regression on Retention & Wrap engines.

---

## 6. Deployment Checklist

- Run `backend/supabase/migrations/005_universal_music_links.sql` in the Supabase SQL Editor.
- Deploy updated `backend/` to serve `/s/:slug`, `/s/:slug/og.svg`, `/s/:slug/install`, and `/api/v1/universal-links/*`.
- Install updated Android build (`Room v25`, `MIGRATION_24_25`).
