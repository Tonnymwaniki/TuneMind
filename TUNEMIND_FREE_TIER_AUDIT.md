# TuneMind free-tier master audit

**Audit date** 9 December 2026 (Africa/Nairobi)  
**Baseline** `928cf54` on `main`, including the existing working-tree changes in five Android observation/lifecycle files. This review did not change application source, deploy anything, or query production records.  
**Scope** The attached brief supplies the desired inventory and acceptance criteria. The checklist and 28 answers preserve the original audited baseline. The implementation updates below document changes after approval.

## Executive summary

TuneMind already has a working local-first observation and history pipeline, a Stats dashboard, personal Song Cards, a weekly report, a rolling 30-day share card, and the Fresh, Resting and Dopamine Vault flows. The Android UI, Room, Express and Supabase can support the upgrade without a second history system. The React site is a landing and legal surface, and is outside the analytics UI scope. [MainActivity.kt](android/app/src/main/java/com/tunemind/app/MainActivity.kt#L2093) · [Backend routes](backend/src/app.ts#L85) · [App.tsx](src/App.tsx)

**The expanded analytics release is not ready.** A signed, restricted release with the current free local surfaces is a candidate only after the P0 gates in the plan pass on the release APK. Current duration can be overstated by seeks, heuristic fallback, and provider track length. The visible all-time total is bounded, completion is a play-to-attempt proxy, and the release lacks reliable coverage disclosures. Room has destructive fallback paths. The server accepted invalid telemetry in the focused test run. Provider-data boundaries, AI entitlement coverage and the end-to-end deletion chain are unresolved. [S2](#evidence-index) · [E3](#evidence-index) · [E4](#evidence-index) · [E7](#evidence-index) · [BT](#evidence-index)

**Business rule.** Personal history, deterministic listening stats and insights, rankings, wraps, Song Cards, Fresh, Resting and Vault stay free. Account or permission requirements must be truthful and separate from billing. An AI quota or outage may disable optional Chat, voice, AI recommendations and natural-language playlist creation. It must never suppress the underlying history or ordinary deterministic features.

### Phase A implementation update

The first implementation batch addresses A1 and the calendar/coverage portion of A2. The audit below preserves the baseline and checklist statuses where the full acceptance criteria remain open.

| Audit entries | Implemented in this batch | Remaining verification or work |
| --- | --- | --- |
| 11.8, 11.14, 11.15 | Strict raw event validation with legacy nullable values, verified-account ownership in authenticated API requests, per-owner event retries, and acknowledgement after a successful file write. The Android queue keeps permanent rejections local, filters them from future attempts, and drains in bounded batches. | Signed upgrade and reconnect across real devices, queue retention under an extended outage, all cloud sync/AI boundaries. |
| 11.16, 11.17 | Authenticated raw telemetry deletion is account-scoped. Restart no longer clears Room. The v20 → v21 Room migration adds upload rejection state and retains existing rows. | Run the instrumentation and release upgrade fixtures. Full record-level deletion, failed-write health and cross-device invalidation stay open. |
| 1.1, 1.9–1.10, 1.13, 3.2, 3.7, 6.13, 7.2 and 7.11 | Calendar-day windows and chart buckets handle DST. The Stats History option shows available data with a coverage limit. Stats and Weekly Report label estimates and show play share without claiming completed songs. | Existing duration and skip input heuristics, complete history pagination, remaining share card text, and measured intervals across devices. |

This batch does not require Supabase SQL. The Room schema change runs inside the Android upgrade. Provider and AI admission review and the launch-readiness gates remain open.

First-batch verification passed the Android debug and instrumentation APK builds, 89 targeted Android JVM tests, the v20 → v21 migration SQL and queue checks in SQLite, and all 236 backend Jest tests. The 19 event-ingestion failures from the audit baseline were resolved. The migration instrumentation test and in-place upgrade still need execution on Android hardware or an emulator.

### Listening Studio implementation update

| Checklist area | Added after the baseline | Remaining coverage gaps |
| --- | --- | --- |
| 1–2, stats and rankings | Stats filters by local calendar range and source. All available local rows feed totals, unique entities and paged rankings by plays or time. Prior-period rank movement uses the previous top 50. | Historic cross-device completeness, licensed playlist identity and verified outcomes. Playback time includes estimates and corroborated intervals in varying proportions. |
| 3–6, charts, cards and behaviour | Listening Studio adds activity lines/bars, daily/hourly and weekly views, annual heatmap, monthly calendar and genre/player distributions. Song Cards and ranked artist/album rows open scoped statistics or history. Reviews calculate replay proximity, diversity, concentration and active-day averages. | Rich trends, session outcomes, known skip/completion denominators, verified audio route and stronger artist/release IDs. |
| 7–10, wraps, records, rediscovery and widgets | Existing Weekly Report links to historical day/week/month/quarter/year and available-history wraps. Rediscover adds personal records, optional reminders, past dates, random/forgotten entries, deterministic playlists and a widget selector. | Recaps are recalculated from history. Immutable archive snapshots, additional award triggers and hardware verification remain open. |
| 11, history controls | Scoped search and paging, correction and hide with undo, import previews and batch undo for TuneMind exports, and JSON, CSV and JSON Lines export. | Imports and corrections stay on the device in the active account’s local store. Cloud copies and legacy materialisations can still contain prior values. |
| 12 and overlapping social/AI mappings | A manual Taste Card compares genre selections without a hosted profile. Existing access checks now cover the production legacy Chat route and supported voice/TTS admission. Core personal listening views are free. | Hosted social flows, provider-dependent capabilities and deployment validation remain open. |

The individual baseline rows and 28 answers below retain their original evidence. The [implementation plan](TUNEMIND_FREE_TIER_IMPLEMENTATION_PLAN.md#implementation-and-release-status) records the current phase status and release dependencies.

The Listening Studio verification covered 103 targeted Android JVM tests, 237 backend tests and the Express TypeScript check. A SQLite fixture exercised 10,007 ranked entries, exact view compatibility with Room’s generated schema, retention of older rows, duration provenance, genre drill-down, local corrections and import undo. Those results establish the tested calculations, API behaviour and migration statements. They do not establish an in-place Android release upgrade, OEM playback capture or launcher behaviour.

## Reading the matrix

Each checkbox from the brief appears once in source order. The first 12 groups are the master checklist. Groups 13–22 are supplementary competitor mappings, and their totals include overlapping capabilities. **T** means implemented and tested at the stated layer. **U** means implemented by inspection with the target behaviour still unverified. **P** means partial. **M** means missing. **B** means blocked by a specific dependency or approval. **N** means not applicable to the agreed product. A passing JVM test is not evidence of a particular Android player's production behaviour. For missing features, evidence points to the closest existing flow or inspected boundary.

**P0** is a launch gate. **P1** is core work after the gates. **P2** is advanced free analytics. **P3** is later free convenience. **P4** is optional or separately gated. Phase letters and dependencies are in the [implementation plan](TUNEMIND_FREE_TIER_IMPLEMENTATION_PLAN.md). The inputs column lists prerequisite data, identity or approval.

## Coverage summary

| Status | Master | Supplementary | Total |
| --- | ---: | ---: | ---: |
| Implemented and tested | 5 | 0 | 5 |
| Implemented, unverified | 19 | 3 | 22 |
| Partial | 58 | 33 | 91 |
| Missing | 97 | 12 | 109 |
| Blocked | 1 | 6 | 7 |
| Not applicable | 0 | 2 | 2 |
| **Checklist rows** | **180** | **56** | **236** |

Overlapping supplementary rows are included in their own column. These are coverage counts, not a count of independent implementation tickets.

## Evidence index

| ID | Verified code, route, schema or test |
| --- | --- |
| E1 | [TuneMindListenerService.kt:35, 68, 86 and 264](android/app/src/main/java/com/tunemind/app/service/TuneMindListenerService.kt#L35), [MediaSessionObserver.kt:490, 578–625, 700–859](android/app/src/main/java/com/tunemind/app/media/MediaSessionObserver.kt#L578), [AndroidManifest.xml:131](android/app/src/main/AndroidManifest.xml#L131). Notification access, watchdog, active controller callbacks, destroy and filtering. Existing observer work is uncommitted at baseline. |
| E2 | [GenericMediaAdapter.kt:14–53](android/app/src/main/java/com/tunemind/app/media/adapters/GenericMediaAdapter.kt#L14), [PlaybackObservation.kt](android/app/src/main/java/com/tunemind/app/domain/model/PlaybackObservation.kt), [ObservationEventType.kt:8](android/app/src/main/java/com/tunemind/app/domain/event/ObservationEventType.kt#L8), [ListeningEventMapper.kt:39](android/app/src/main/java/com/tunemind/app/sync/ListeningEventMapper.kt#L39). Raw payload and event provenance. |
| E3 | [CrossAppLibraryEntities.kt:100–158](android/app/src/main/java/com/tunemind/app/data/local/CrossAppLibraryEntities.kt#L100), [CrossAppLibraryDao.kt:12–48, 96–100](android/app/src/main/java/com/tunemind/app/data/local/CrossAppLibraryDao.kt#L12), [TuneMindViewModel.kt:2869–2911](android/app/src/main/java/com/tunemind/app/ui/TuneMindViewModel.kt#L2869), [TuneMindDatabase.kt:61, 104–138](android/app/src/main/java/com/tunemind/app/data/local/TuneMindDatabase.kt#L104). Room play ledger, 500-row consumer, separate bounded raw evidence, v20 and destructive fallback. |
| E4 | [CrossAppPlayRecorder.kt:145–218, 360–427, 582–585](android/app/src/main/java/com/tunemind/app/data/local/CrossAppPlayRecorder.kt#L360), [PlaybackIntervalEstimator.kt:46](android/app/src/main/java/com/tunemind/app/domain/experiment/PlaybackIntervalEstimator.kt#L46). Current recorder and separate opt-in experiment interval estimator. |
| E5 | [ListeningSessionReconstructor.kt:20–112](android/app/src/main/java/com/tunemind/app/domain/reconstruction/ListeningSessionReconstructor.kt#L20), [ListeningMemoryBuilder.kt:20–102](android/app/src/main/java/com/tunemind/app/domain/memory/ListeningMemoryBuilder.kt#L20). Evidence-scoped episodes, ambiguity and derived memory. |
| E6 | [EventBufferRepository.kt:9–40](android/app/src/main/java/com/tunemind/app/data/local/EventBufferRepository.kt#L9), [EventQueueDao.kt:26–53](android/app/src/main/java/com/tunemind/app/data/local/EventQueueDao.kt#L26), [EventSyncWorker.kt:41–114, 153–183](android/app/src/main/java/com/tunemind/app/sync/EventSyncWorker.kt#L41), [SupabaseIntelligenceSyncManager.kt:609–729](android/app/src/main/java/com/tunemind/app/data/supabase/SupabaseIntelligenceSyncManager.kt#L609). Room raw buffer, ACKs, network constraint and distinct relational sync. |
| E7 | [SpotifyLibrarySyncEngine.kt:76, 429–479](android/app/src/main/java/com/tunemind/app/data/ingestion/SpotifyLibrarySyncEngine.kt#L429), [SpotifyPremiumConnectManager.kt:813–824](android/app/src/main/java/com/tunemind/app/provider/SpotifyPremiumConnectManager.kt#L813), [spotify.ts](backend/src/api/v1/spotify.ts). Spotify recently played and OAuth, with synthetic duration. |
| S1 | [StatsScreen.kt:331–482, 532–746, 759–869, 918–946](android/app/src/main/java/com/tunemind/app/ui/screens/StatsScreen.kt#L331), [StatsScreen.kt:1031](android/app/src/main/java/com/tunemind/app/ui/screens/StatsScreen.kt#L1031). Real cards, durations, a platform breakdown, bars, hour chart and truncated rankings. |
| S2 | [ListeningPlayDeduplicator.kt:66–128, 140–145, 280–455](android/app/src/main/java/com/tunemind/app/domain/memory/ListeningPlayDeduplicator.kt#L280), [aggregation and windows: 788–950, 960–1049, 1140–1313](android/app/src/main/java/com/tunemind/app/domain/memory/ListeningPlayDeduplicator.kt#L960). Four time presets, inconsistent heuristic thresholds, aggregation and bucketing. |
| H1 | [RhythmDnaScreen.kt:391–418, 758–826, 895–1018](android/app/src/main/java/com/tunemind/app/ui/screens/RhythmDnaScreen.kt#L758), [CrossAppLibraryDao.kt:12–18](android/app/src/main/java/com/tunemind/app/data/local/CrossAppLibraryDao.kt#L12). Day groups, source tabs, liked library and per-day 15-row cap. |
| C1 | [ObservationCoverage.kt:108–272](android/app/src/main/java/com/tunemind/app/domain/coverage/ObservationCoverage.kt#L108), [TuneMindViewModel.kt:2890–2977, 3099](android/app/src/main/java/com/tunemind/app/ui/TuneMindViewModel.kt#L2890). Earliest observation, boundaries, potential pruning, and current consumer wiring. |
| C2 | [SongMemoryProfileRepository.kt:116–246, 329–368](android/app/src/main/java/com/tunemind/app/domain/memory/SongMemoryProfileRepository.kt#L116), [SongProfileSheet.kt:73, 407–428, 525–617](android/app/src/main/java/com/tunemind/app/ui/components/SongProfileSheet.kt#L407). Local plus remote Song Card, source totals and six visible timeline items. |
| I1 | [TrackIdentityResolver.kt:6–54, 245–306, 331–428](android/app/src/main/java/com/tunemind/app/domain/model/TrackIdentityResolver.kt#L331), [SongIdentityService.ts:151–318](backend/src/domain/identity/SongIdentityService.ts#L151), [universal_song_identity_schema.sql](supabase/universal_song_identity_schema.sql). Version-aware recording IDs, aliases, ISRC, and metadata fallback. |
| I2 | [UniversalSongCardBuilder.ts:115–253](backend/src/domain/identity/UniversalSongCardBuilder.ts#L115), [songs.ts:68–251](backend/src/api/v1/songs.ts#L68), [TrackCardStore.ts:314, 420–432, 779](backend/src/domain/storage/TrackCardStore.ts#L420), [Supabase card and play tables](supabase/schema.sql#L568). Account card, memory, timeline, platforms and intelligence routes. |
| T1 | [MusicProfileScreen.kt:43, 328–379](android/app/src/main/java/com/tunemind/app/ui/screens/MusicProfileScreen.kt#L328), [UniversalMusicVisualRepository.kt](android/app/src/main/java/com/tunemind/app/data/ingestion/UniversalMusicVisualRepository.kt), [StatsScreen.kt:818](android/app/src/main/java/com/tunemind/app/ui/screens/StatsScreen.kt#L818). Profile, cached visuals, enriched genres and artist summary. |
| T2 | [TimePatternEngine.kt:18–106](android/app/src/main/java/com/tunemind/app/domain/temporal/TimePatternEngine.kt#L18), [ListeningPatternAnalyzer.kt](android/app/src/main/java/com/tunemind/app/domain/patterns/ListeningPatternAnalyzer.kt), [RecommendationEngine.kt](android/app/src/main/java/com/tunemind/app/domain/recommendation/RecommendationEngine.kt), [TuneMindViewModel.kt:2623–2626, 5700–5784](android/app/src/main/java/com/tunemind/app/ui/TuneMindViewModel.kt#L5700). Dayparts, repetition and local evidence-based recommendation paths. |
| W1 | [MainActivity.kt:2122](android/app/src/main/java/com/tunemind/app/MainActivity.kt#L2122), [WeeklyReportScreen.kt:37, 170–253](android/app/src/main/java/com/tunemind/app/ui/screens/WeeklyReportScreen.kt#L170). A real 7-day report entry and top tracks/artists. |
| W2 | [ViralShareCardEngine.kt:46–60, 115–156, 212–358, 1011–1120](android/app/src/main/java/com/tunemind/app/domain/share/ViralShareCardEngine.kt#L115). Rolling 7/30-day content, archetypes, bitmap export, cache cleanup and share. |
| W3 | [WeeklyShareDropWorker.kt:56–85](android/app/src/main/java/com/tunemind/app/sync/WeeklyShareDropWorker.kt#L56), [NotificationsScreen.kt:308, 831–840](android/app/src/main/java/com/tunemind/app/ui/screens/NotificationsScreen.kt#L308), [AndroidManifest.xml](android/app/src/main/AndroidManifest.xml). Existing recap notification gates. No widget provider found in the manifest or app code. |
| V1 | [DopamineVaultEngine.kt:207–278, 317–424, 430](android/app/src/main/java/com/tunemind/app/domain/vault/DopamineVaultEngine.kt#L317), [DopamineVaultRepository.kt:38–61, 88–169, 287](android/app/src/main/java/com/tunemind/app/domain/vault/DopamineVaultRepository.kt#L38). Versioned exposure, recovery and per-user state. |
| V2 | [DopamineVaultScreen.kt](android/app/src/main/java/com/tunemind/app/ui/screens/DopamineVaultScreen.kt), [TuneMindViewModel.kt:3762–3873, 4416](android/app/src/main/java/com/tunemind/app/ui/TuneMindViewModel.kt#L3762), [VaultRecoveryNotificationWorker.kt:143](android/app/src/main/java/com/tunemind/app/sync/VaultRecoveryNotificationWorker.kt#L143), [Backend Vault routes:178–245](backend/src/app.ts#L178). Existing controls, state transitions, digest and optional sync. |
| D1 | [AudioDeviceObserver.kt:84–143, 226–263, 469–520](android/app/src/main/java/com/tunemind/app/domain/audio/AudioDeviceObserver.kt#L226), [AudioDeviceDao.kt:13–31](android/app/src/main/java/com/tunemind/app/domain/audio/AudioDeviceDao.kt#L13). Device and volume observations; no proof of per-track route or audibility. |
| B1 | [analytics.ts:30, 64, 100, 134](backend/src/api/v1/analytics.ts#L30), [AnalyticsService.ts:158](backend/src/domain/analytics/AnalyticsService.ts#L158). Development-only raw callback/episode analytics, distinct from user metrics. |
| B2 | [events.ts:18–66](backend/src/api/v1/events.ts#L18), [EventValidator.ts:78–194](backend/src/domain/events/EventValidator.ts#L78), [EventIngestionService.ts:27–69](backend/src/domain/events/EventIngestionService.ts#L27), [EventStore.ts:82–161](backend/src/domain/events/EventStore.ts#L82). Auth, tolerant normalizer, ACK and in-memory/JSON persistence. |
| B3 | [account.ts:55–168](backend/src/api/v1/account.ts#L55), [Supabase RLS and event IDs](supabase/schema.sql#L243), [Supabase play indexes and RLS](supabase/schema.sql#L621), [Chat auth and owner checks](backend/src/api/v1/chatHistory.ts#L31). Server account delete and isolation boundaries. |
| P1 | [ProfileScreen.kt:716–775, 1016–1115](android/app/src/main/java/com/tunemind/app/ui/screens/ProfileScreen.kt#L716), [TuneMindViewModel.kt:5106–5168](android/app/src/main/java/com/tunemind/app/ui/TuneMindViewModel.kt#L5106), [TuneMindAccountStorage.kt:54–136](android/app/src/main/java/com/tunemind/app/data/auth/TuneMindAccountStorage.kt#L54), [Manifest:82](android/app/src/main/AndroidManifest.xml#L82). Summary export, local clear, account partition and device-backup setting. |
| L1 | [TuneMindPlaylists.kt:13–116](android/app/src/main/java/com/tunemind/app/data/local/TuneMindPlaylists.kt#L13), [MusicProviderRegistry.kt](android/app/src/main/java/com/tunemind/app/provider/MusicProviderRegistry.kt), [SpotifyMusicProvider.kt](android/app/src/main/java/com/tunemind/app/provider/SpotifyMusicProvider.kt), [MusicPlayerAutoLauncher.kt:639, 1217–1321](android/app/src/main/java/com/tunemind/app/provider/MusicPlayerAutoLauncher.kt#L639). Manual playlists, source preference, manual links and transport control. |
| L2 | [musicProfiles.ts:292–401, 442–479, 537–595, 627](backend/src/api/v1/musicProfiles.ts#L292), [Music Graph media sources](backend/src/musicGraph/tools/media.ts), [policy review](#provider-policy-review). Source enrichment, artwork, previews, links and unresolved downstream rights. |
| G1 | [reasoning.ts:23–46, 128–298, 368–499](backend/src/api/v1/reasoning.ts#L23), [SubscriptionEntitlementStore.ts:328–384](backend/src/domain/billing/SubscriptionEntitlementStore.ts#L328), [Graph fallback:92](backend/src/app.ts#L92), [Realtime token mint:61–154](supabase/functions/mint-realtime-session/index.ts#L61). AI checks exist on main routes, with alternate paths to reconcile. |
| X1 | [Chat community submission](backend/src/api/v1/chatHistory.ts), [moderation SQL](backend/supabase/migrations/005_chat_music_context.sql). No social graph, public analytics profile, widget service or broadcast system located in TuneMind Android or backend. Existing moderated Chat submissions are a distinct feature. |
| AT | [ListeningEventMapperTest.kt](android/app/src/test/java/com/tunemind/app/sync/ListeningEventMapperTest.kt), [ObservationIdentityTest.kt](android/app/src/test/java/com/tunemind/app/ObservationIdentityTest.kt), [ListeningSessionReconstructorTest.kt](android/app/src/test/java/com/tunemind/app/ListeningSessionReconstructorTest.kt), [instrumented adapter](android/app/src/androidTest/java/com/tunemind/app/media/GenericMediaAdapterTest.kt). JVM focused suite passed; the instrumented test was inspected only. |
| IT | [TrackIdentityResolverTest.kt](android/app/src/test/java/com/tunemind/app/domain/model/TrackIdentityResolverTest.kt), [SongIdentityService.test.ts](backend/src/domain/identity/SongIdentityService.test.ts), [songs.test.ts](backend/src/api/v1/songs.test.ts). Focused tests passed. |
| VT | [Android Vault tests](android/app/src/test/java/com/tunemind/app/domain/vault/DopamineVaultEngineTest.kt), [backend Vault tests](backend/src/domain/vault/DopamineVaultEngine.test.ts). Both pass in their focused test runs. |
| BT | [Event ingestion and validator tests](backend/src/domain/events/EventIngestionService.test.ts), [Android instrumentation for retention](android/app/src/androidTest/java/com/tunemind/app/data/local/EventBufferRepositoryTest.kt). Backend failures reproduced; instrumentation not run. |
| COMP | [Competitor source coverage](#competitor-source-coverage). External advertisements describe competitor features only. |

## Checklist and competitor mappings

### 1. Lifetime listening statistics

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 1.1 | Total listening time in seconds, minutes, hours and days | **P** | S1 S2 E4 | Qualified intervals per recording, epoch and display units | Now shows abbreviated totals with seek and import inflation risk. Use measured observed playback and explicit seconds, minutes, hours and days. | A P0 |
| 1.2 | Total play count | **P** | S1 S2 E4 | Qualified attempts and stable event IDs | Current verified-play label uses competing thresholds and bounded inputs. Count deduped qualified attempts. | A P0 |
| 1.3 | Unique songs listened to | **P** | S1 S2 I1 | Resolved recording IDs | Songs count exists. Replace legacy title grouping with version-aware IDs and coverage. | B P1 |
| 1.4 | Unique artists listened to | **P** | S1 S2 I1 | Stable artist credits | Current distinct display names can collide. Count eligible artist IDs. | B P1 |
| 1.5 | Unique albums listened to | **M** | S2 I1 | Confirmed release or release-group IDs | Add unique heard albums. Unknown releases stay separate. | B P1 |
| 1.6 | Unique genres explored | **P** | S1 T1 | Permitted genre assignments | Genre summaries exist. Count distinct covered genres and report missing metadata. | C P2 |
| 1.7 | Average daily listening duration | **M** | S1 S2 C1 | Observed duration and eligible calendar days | Add duration per covered day with zero/unknown distinction. | C P2 |
| 1.8 | Average daily play count | **M** | S1 S2 C1 | Qualified plays and eligible calendar days | Add plays per covered day. | C P2 |
| 1.9 | Complete listening history | **P** | H1 E3 E6 | Persistent play rows, range and cursor | History groups days but renders 15 per day from bounded input. Page all retained observations and disclose earlier gaps. | B P1 |
| 1.10 | Lifetime statistics | **P** | S1 S2 E3 | Entire eligible local ledger and coverage start | All Time uses the current snapshot, not a full ledger scan. Report all eligible retained history. | A P0 |
| 1.11 | Statistics by music platform | **U** | S1 S2 | Source package and attributed play or duration | Working app totals and shares. Verify multi-source attribution and distinguish unknown source. | B P1 |
| 1.12 | Custom date ranges | **M** | S1 S2 | Local date range, reporting zone | Expose validated start and end and keyset paging. | B P1 |
| 1.13 | Daily, weekly, monthly and annual statistics | **P** | S1 S2 W1 | Calendar periods and eligible events | Today and rolling 7/30 days exist. Add true calendar week, month and year. | C P2 |
| 1.14 | Historical period comparisons | **M** | S1 W1 | Two comparable ranges and coverage | Add baseline comparison using equal coverage or disclose mismatch. | C P2 |

### 2. Music rankings

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 2.1 | Top 10,000 songs | **P** | S1 E3 | Recording ID, ranked aggregate index | 12-song dashboard list exists. Add keyset pages to 10,000. | B P1 |
| 2.2 | Top 10,000 artists | **P** | S1 H1 E3 | Artist ID, ranked aggregate index | Five-artist list exists. Add keyset pages to 10,000. | B P1 |
| 2.3 | Top 10,000 albums | **M** | S1 I1 | Album identity and ranked aggregates | Build an album leaderboard with explicit unknown releases. | B P1 |
| 2.4 | Top genres | **P** | S1 T1 | Track genre mapping and period | Five enriched top genres exist. Scope to selected period using disclosed weighting. | C P2 |
| 2.5 | Top playlists where identifiable | **M** | L1 E2 | Observed playlist context or explicit launch context | Membership alone cannot attribute a play. Rank only identified playlist sessions. | C P2 |
| 2.6 | Rankings by play count | **P** | S1 S2 | Qualified play count and stable tie key | Current list sorts by plays, capped and without common contracts. | B P1 |
| 2.7 | Rankings by listening duration | **P** | S1 S2 | Disjoint observed duration and stable tie key | Duration is displayed and used as a tie-break. Add explicit sort. | B P1 |
| 2.8 | Ranking position changes | **M** | S1 S2 | Two ranked windows and identity | Add rank changes, including new and no-longer-ranked labels. | C P2 |
| 2.9 | Rising and declining songs | **M** | S1 T1 | Matched period shares and sufficient evidence | Compare normalized listening share and filter sparse results. | C P2 |
| 2.10 | Most replayed songs | **P** | S2 T2 | Qualified replay flag and recording identity | Repeated-track signals exist. Rank replays separately from total plays. | C P2 |
| 2.11 | Most skipped songs | **M** | S2 E4 | Classified attempts with early exit evidence | Only aggregate quick-skip proxy. Retain per-recording attempts and rank. | A/C P2 |
| 2.12 | Most completed songs | **M** | S2 E4 | Known duration and covered-position intervals | Current completion proxy cannot rank completed tracks. Add outcome evidence. | A/C P2 |
| 2.13 | Most discovered artists (define meaningful discovery metric) | **M** | S1 I1 C1 | Known artists, first qualified distinct recordings, baseline coverage | Proposed rank by new-to-user recordings per artist within selected window, with left-censoring notice. | C P2 |

### 3. Advanced graphs and visualisations

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 3.1 | Listening activity line graph | **M** | S1 S2 | Bucketed time series with known-versus-unknown days | Add accessible time-series line with a data table. | C P2 |
| 3.2 | Daily listening bar chart | **P** | S1 S2 | Calendar-day duration buckets | Existing activity bars switch bucket sizes and inherit estimate limitations. Offer true daily series. | C P2 |
| 3.3 | Artist distribution pie chart | **M** | S1 S2 | Attributed artist duration shares | Add chart and accessible ranked table with Other and unknown. | C P2 |
| 3.4 | Genre distribution chart | **P** | S1 T1 | Permitted tags and coverage | Genre bars exist, without consistent period denominator. Show fractional shares. | C P2 |
| 3.5 | Music platform distribution | **U** | S1 S2 | Source duration or count with denominator | Existing Music Apps Used distribution. Add low-coverage labels and verify sum and overlap policy. | B P1 |
| 3.6 | Annual listening heatmap | **M** | S1 C1 | Year calendar and coverage-aware daily buckets | Add heatmap with missing versus zero and keyboard/accessibility equivalents. | C P2 |
| 3.7 | 24-hour listening clock | **P** | S1 S2 | Playback intervals split into 24 local hours | 24-hour bars exist, no clock and attribution by start. Add accessible clock and DST handling. | C P2 |
| 3.8 | Seven-day listening clock | **M** | S1 T2 | Local weekday and hour intervals | Add 7×24 matrix using the same bucket engine. | C P2 |
| 3.9 | Monthly listening calendar | **M** | H1 S1 | Calendar days and paged history | Grouped days are not a calendar. Add month cells and history drill-down. | C P2 |
| 3.10 | Year-over-year comparison | **M** | S1 S2 | Two year ranges and equivalent coverage | Add aligned annual comparison with leap-day handling. | C P2 |
| 3.11 | Artist popularity timeline (personal listening popularity unless external data is authorised) | **M** | S1 I1 | Artist identity and period totals | Build personal artist time series. External popularity is independently gated. | C P2 |
| 3.12 | Genre evolution graph | **M** | T1 S2 | Temporally joined genre tags and music events | Add period genre share series. Track coverage and tag revisions. | C P2 |
| 3.13 | Song popularity timeline | **P** | C2 | Recording and period totals | Song event timeline exists. Add popularity by period from full eligible data. | C P2 |
| 3.14 | Cumulative listening duration graph | **M** | S1 S2 | Calendar bucket durations | Add running total with transparent gaps. | C P2 |
| 3.15 | Listening diversity graph | **M** | T1 S2 | Period artist/song/genre shares | Add metric registry diversity series on same buckets. | C P2 |
| 3.16 | Music tag cloud | **M** | T1 W2 | Permitted tags or owner labels and frequencies | Add optional accessible tag list and visualization. | D P3 |
| 3.17 | Album artwork collage | **M** | W2 L2 | Permitted artwork plus ranked records | Existing share images feature individual artwork. Add collage only with redistribution rights or placeholders. | D P3 |

### 4. Individual Song Card statistics

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 4.1 | Lifetime song play count | **P** | C2 E3 | Qualified plays and canonical recording ID | Card shows observed count, with local and remote divergence and incomplete coverage. Unify contract. | A/B P0 |
| 4.2 | Total time spent listening to the song | **P** | C2 E4 | Qualified playback intervals | Card shows tracked time. Replace seek-inflated or synthetic duration with labelled values. | A/B P0 |
| 4.3 | First observed play | **U** | C2 I2 | Earliest available qualified observed play | Initial timestamp exists. Label first retained/observed with coverage and remove unknown date fallback. | B P1 |
| 4.4 | Most recent play | **U** | C2 I2 | Most recent qualified play | Latest timestamp exists. Confirm local/remote/display synchronization. | B P1 |
| 4.5 | Complete song listening timeline | **P** | C2 I2 E3 | All qualified recording events and cursor | Local query defaults to 100, assembly takes up to 40 plays and the sheet six timeline items. Page all eligible events. | B P1 |
| 4.6 | Average listening duration per play | **M** | C2 S2 | Measured duration and matching attempt count | Add per-recording mean over duration-known plays. | B P1 |
| 4.7 | Completion rate | **M** | C2 E4 | Evidence-qualified completed and evaluable attempts | Global acceptance proxy is not a per-song completion rate. Show eligible count. | A/B P1 |
| 4.8 | Skip rate | **M** | C2 E4 | Explicit quick skips and evaluable attempts | Add per-song rate and unknown counts. | A/B P1 |
| 4.9 | Replay frequency | **M** | C2 S2 | Independent repeat starts and replay windows | Add recording-specific replay share and counts. | B P1 |
| 4.10 | Preferred listening hours | **M** | C2 S2 | Split per-recording local-hour intervals | Add hourly pattern after coverage threshold. | C P2 |
| 4.11 | Preferred listening days | **M** | C2 S2 | Per-recording day buckets | Add day-of-week pattern with date and coverage labels. | C P2 |
| 4.12 | Music platform breakdown | **U** | C2 I2 | Play rows grouped by source, cross-source resolution | Local and API platform sections exist. Verify scope and overlap attribution. | B P1 |
| 4.13 | Personal song ranking | **P** | S1 C2 | Stable recording leaderboard and period | List order gives placement for top subset. Add current rank to every eligible Song Card. | B P1 |
| 4.14 | Ranking history | **M** | S1 C2 | Stable ranks by period and version | Add compact rank history from shared aggregate snapshots. | C P2 |
| 4.15 | Days since last listened | **P** | C2 V1 | Latest qualified timestamp and reporting zone | Last date and Vault recency evidence exist. Add explicit calendar elapsed days. | B P1 |
| 4.16 | Longest period without listening | **M** | C2 C1 | Sorted qualified play dates and coverage gaps | Add longest fully observed gap, marking censored spans. | C P2 |
| 4.17 | Song freshness progress | **U** | C2 V1 V2 | Vault state and model version | Freshness percentage is wired to card. Verify card with real stored state and keep estimate label. | A P0 |
| 4.18 | Song resting progress | **U** | C2 V1 V2 | Vault recovery state and model version | Resting progress is wired to card. Preserve existing actions and verify on phone. | A P0 |
| 4.19 | Personal song milestones | **M** | C2 W1 | Durable event ledger and milestone thresholds | Add idempotent personal achievements, re-evaluated after corrections. | D P3 |

### 5. Artist and album intelligence

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 5.1 | Individual artist profiles | **P** | T1 I1 | Artist IDs, credit joins and eligible plays | Artist art/cache, leaderboards and aggregate rows exist. Add personal drill-down keyed by artist ID. | B P1 |
| 5.2 | Individual album profiles | **M** | I1 H1 | Release identity and permitted catalog metadata | No personal album profile. Add release drill-down and undefined album state. | B P1 |
| 5.3 | Total artist listening time | **U** | S2 S1 | Qualified duration and credited artist | Artist aggregate exists. Define fractional duration for cross-credit. | B P1 |
| 5.4 | Total artist play count | **U** | S2 S1 | Qualified plays and credited artist | Artist card count exists. Reconcile distinct identities and credit rules. | B P1 |
| 5.5 | Unique songs heard per artist | **U** | S2 S1 | Distinct recording IDs by artist | Artist dashboard reports song count. Validate version-aware cardinality. | B P1 |
| 5.6 | First and latest artist listening dates | **M** | C2 I1 | Earliest/latest qualified event per artist | Add first and latest observed artists dates and coverage. | B P1 |
| 5.7 | Artist listening streaks | **M** | T2 C1 | Covered calendar days and artist IDs | Add consecutive artist-day runs with gap censorship. | D P3 |
| 5.8 | Artist anniversaries | **M** | I1 C1 | First qualified day and date policy | Add anniversary derived from first observed artist play. | D P3 |
| 5.9 | Artist ranking evolution | **M** | S1 I1 | Versioned rank by period | Add artist rank changes using same ranking contract. | C P2 |
| 5.10 | Favourite album by artist | **M** | I1 S2 | Artist/release credits and play counts | Rank albums within artist using documented tie-breaks. | B P1 |
| 5.11 | Most listened-to song by artist | **P** | S1 W1 | Artist-to-recording credited plays | Global top song and artist lists exist independently. Add top recording scoped to artist. | B P1 |
| 5.12 | Album completion where track lists are available | **M** | L2 I1 | Verified edition track list and heard recording IDs | Show heard eligible tracks over known track list for the chosen release. | C P2 |
| 5.13 | Artist discovery timeline | **M** | T2 I1 C1 | Artist first qualified play with coverage | Add discovery timeline with earliest-covered label. | D P3 |
| 5.14 | Album listening timeline | **M** | C2 I1 | Album identity and qualified play rows | Add chronological release-specific memory view. | B P1 |

### 6. Listening behaviour and patterns

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 6.1 | Morning listening patterns | **P** | T2 S1 | Local hour plus daypart definition | Time affinity has morning and stats has hour bars. Expose comparable morning summaries. | C P2 |
| 6.2 | Afternoon listening patterns | **P** | T2 S1 | Local hour plus daypart definition | Afternoon classification exists in time profile. Add transparent metrics per slot. | C P2 |
| 6.3 | Evening listening patterns | **P** | T2 S1 | Local hour plus daypart definition | Evening classification exists. Add covered duration and plays. | C P2 |
| 6.4 | Night listening patterns | **P** | T2 S1 | Local hour plus overnight boundary policy | Night slots exist. Attribute overnight intervals to reporting dates. | C P2 |
| 6.5 | Weekday versus weekend behaviour | **M** | T2 S2 | Local day-of-week and eligible weekday/weekend counts | Add normalized weekday/weekend behaviour. | C P2 |
| 6.6 | Most active listening hour | **U** | S1 S2 | Local hourly playback buckets | Peak hour is shown from current buckets. Verify attribution and DST. | C P2 |
| 6.7 | Most active listening day | **P** | S1 S2 | Calendar-day buckets | Bucket data and activity visualization exist. Add explicit busiest date and tie rule. | C P2 |
| 6.8 | Most active listening month | **M** | S1 S2 | Calendar-month buckets and coverage | Add busiest complete calendar month or label partial coverage. | C P2 |
| 6.9 | Listening session duration | **P** | E5 B1 | Qualified attempts and bounded inactivity gap | Observer episodes and analytics sessions exist, but do not measure personal active listening sessions. | A/C P1 |
| 6.10 | Longest listening session | **M** | E5 B1 | Versioned sessions and duration | Add maximum qualified session active time. | C P2 |
| 6.11 | Average session duration | **M** | E5 B1 | Qualified sessions and duration denominator | Add mean active minutes per session. | C P2 |
| 6.12 | Repeat listening behaviour | **P** | S2 T2 | Qualified independent playback starts | Existing repetition patterns and merge heuristic. Separate confirmed replay from callback repeats. | A/C P1 |
| 6.13 | Skip behaviour | **P** | S1 S2 E4 | Evaluable attempts and transition reasons | Quick skips shown, Room and recommendation logic differ. Add unknown vs explicit policy. | A P0 |
| 6.14 | Listening device breakdown where available | **P** | D1 E2 | Consented route events joined to playback intervals | Device sessions and hearing views exist. No auditable per-route listening distribution. | C P2 |
| 6.15 | Music player preferences | **U** | S1 L1 | Platform share and explicitly selected default | Observed use and configurable target player exist. Keep observed usage separate from preference setting. | B P1 |
| 6.16 | New music versus familiar music ratio | **M** | T2 C1 | First qualified recording date, prior coverage, qualified plays | Add new-to-user versus previously heard share; exclude unknown baseline. | C P2 |
| 6.17 | Listening variety and concentration | **P** | T1 W2 | Eligible plays and distribution counts | Taste insights and entertainment archetypes exist. Add measured diversity and concentration. | C P2 |

### 7. Music wraps and recaps

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 7.1 | Daily wrap | **M** | S1 W1 | Closed local day and eligible metrics | Add deterministic daily wrap, reusing share/report components. | C P2 |
| 7.2 | Weekly wrap | **U** | W1 W2 | Rolling 7-day snapshot and eligible metrics | Working Weekly Report. Add calendar scope and replay/privacy validation in the shared wrap contract. | B/C P1 |
| 7.3 | Monthly wrap | **P** | W2 W3 | Closed month and stable snapshot | A last-30-days share card and monthly notification exist, not a closed report with archive. | C P2 |
| 7.4 | Quarterly wrap | **M** | W1 W2 | Calendar quarter and eligible metrics | Add closed quarter wrap. | C P2 |
| 7.5 | Annual wrap | **M** | W1 W2 | Calendar year and eligible metrics | Add closed annual wrap and separate share preview. | C P2 |
| 7.6 | Lifetime wrap | **M** | W1 C1 | All eligible history and true coverage | Add all-observed wrap with coverage date and sources. | C P2 |
| 7.7 | Top songs recap | **U** | W1 W2 | Qualified track ranks for recap window | Weekly report and image show top tracks. Reuse shared ranking and verify snapshot boundaries. | C P2 |
| 7.8 | Top artists recap | **U** | W1 | Qualified artist ranks for recap window | Weekly top artist section exists. Validate credit attribution and stable ranks. | C P2 |
| 7.9 | Top albums recap | **M** | W1 I1 | Release IDs and recap play/duration totals | Add albums once rankings exist. | C P2 |
| 7.10 | Top genres recap | **P** | W2 T1 | Period-eligible genre distributions | Share card reads taste summary rather than period-scoped genres. Use selected window. | C P2 |
| 7.11 | Listening time recap | **P** | W1 W2 S2 | Qualified observed durations | Displays inferred current totals. Use shared duration and coverage labels. | A/C P1 |
| 7.12 | New music discoveries | **M** | W1 T2 C1 | First qualified recording/artist dates | Add discovery counts and examples with calibrated baseline coverage. | C P2 |
| 7.13 | Biggest listening changes | **M** | W1 S2 | Two comparable periods and ranked deltas | Show statistically relevant changes with coverage and sample thresholds. | C P2 |
| 7.14 | Personal records achieved | **M** | W1 C1 | Record facts and stable period keys | Add records newly set in the window after milestones engine. | D P3 |
| 7.15 | Forgotten favourites rediscovered | **P** | V1 W1 | Prior favourite, absent span and new qualified play | Vault recovery exists. Detect actual revival and include in derived recap. | D P3 |
| 7.16 | Shareable recap images | **U** | W2 | Eligible metrics, optional art, user-controlled share action | Bitmap export/share exists. Verify metadata, privacy defaults and artwork rights. | C P2 |
| 7.17 | Historical wraps archive | **M** | W1 W3 | Closed periods, versioned summary and correction revision | Build private archive, recompute affected periods and avoid phantom reminders. | C P2 |

### 8. Personal records and milestones

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 8.1 | Most music listened to in one day | **M** | S2 C1 | Covered local-day totals | Compute maximum eligible day, maintain history and ties. | D P3 |
| 8.2 | Most music listened to in one week | **M** | S2 C1 | Calendar-week totals | Compute personal best closed week. | D P3 |
| 8.3 | Most music listened to in one month | **M** | S2 C1 | Calendar-month totals | Compute personal best closed month. | D P3 |
| 8.4 | Longest daily listening streak | **M** | C1 T2 | Consecutive eligible qualified listening days | Add longest run, disclose coverage gaps. | D P3 |
| 8.5 | Longest artist listening streak | **M** | C1 I1 | Consecutive eligible artist listening days | Add maximum artist-specific run. | D P3 |
| 8.6 | Genre exploration streaks | **M** | T1 C1 | Qualified day and reliable genre evidence | Define exploration streak separately from repeat or untagged listening. | D P3 |
| 8.7 | Song play milestones | **M** | C2 W3 | Qualified recording counts and original threshold rules | Add recording milestones as idempotent facts. | D P3 |
| 8.8 | Artist play milestones | **M** | S2 I1 | Qualified artist counts and threshold version | Add artist milestones on same engine. | D P3 |
| 8.9 | Listening duration milestones | **M** | S2 W3 | Qualified playback time and threshold version | Add eligible duration milestones based on verified time. | D P3 |
| 8.10 | Artist relationship anniversaries | **M** | I1 C1 | First artist qualified play and reporting zone | Add anniversary date with Feb 29 policy. | D P3 |
| 8.11 | First listening anniversaries | **M** | C2 C1 | First qualified recording/library date | Add user-visible anniversary and coverage labels. | D P3 |
| 8.12 | Hidden achievements | **M** | W3 C1 | Original versioned triggers and eligible observations | Add private achievements without activity manipulation. | D P3 |
| 8.13 | Personal record history | **M** | W1 C1 | Versioned record IDs and current revision | Build private record history and correction invalidation. | D P3 |
| 8.14 | Optional milestone notifications | **M** | W3 V2 | Owner-controlled milestone preference and notification permission | Existing recap/Vault notices do not send achievements. Add separate opt-in and dedupe. | D P3 |

### 9. Music rediscovery

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 9.1 | On This Day listening history | **M** | H1 C1 | Reporting date and completed historical intervals | Build retrospective history query with leap-day rules. | D P3 |
| 9.2 | Music listened to one month ago | **M** | H1 C1 | Reporting date minus one calendar month | Add exact-day lookback with invalid-day policy. | D P3 |
| 9.3 | Music listened to one year ago | **M** | H1 C1 | Reporting date minus one calendar year | Add exact-day lookback and preserve gaps. | D P3 |
| 9.4 | Forgotten favourites | **P** | V1 H1 | Liked or long-term repeat evidence and qualified absence | Vault surfaces recovered songs. Add independent transparent forgotten-favourites query. | D P3 |
| 9.5 | Random song from personal history | **M** | H1 L1 | Eligible owner-specific recording set | Add uniform seeded sample from retained history. | D P3 |
| 9.6 | Random artist from personal history | **M** | H1 I1 | Eligible artist IDs | Add uniform seeded artist sample. | D P3 |
| 9.7 | Random album from personal history | **M** | H1 I1 | Eligible album IDs | Add uniform seeded album sample. | D P3 |
| 9.8 | Songs not heard recently | **P** | V1 H1 | Last qualified play and valid baseline period | Recovery and history recency exist. Add complete filtered query without conflating missing data. | D P3 |
| 9.9 | Previously loved tracks | **U** | L1 H1 | Owner's liked-track state and eligible play rows | Library favourites work. Verify switch, offline and historical query coverage. | B P1 |
| 9.10 | Recovered songs | **T** | V1 V2 VT | Recording state, shared play evidence and transitions | Engine transition tests passed. Preserve recovered history and smoke-test device end to end. | A P0 |
| 9.11 | Fresh songs | **T** | V1 V2 VT | Recording identity and Vault evidence | Fresh state and UI exist, engine tested. Keep free and verify active device path. | A P0 |
| 9.12 | Resting songs | **T** | V1 V2 VT | Recording identity and Vault evidence | Resting state and UI exist, engine tested. Preserve timers, transitions and controls. | A P0 |
| 9.13 | Dopamine Vault | **T** | V1 V2 VT | Per-account Vault tables and deterministic evidence | Local engine and screens wired and engine tests pass. Preserve state, migration and worker semantics. | A P0 |
| 9.14 | Statistics-based playlists (deterministic, local lists; provider export only where permitted) | **P** | L1 T2 | Qualified rankings and local playlist stores | Manual playlists and deterministic recommendations exist. Add explicit saved stats-based recipes. Provider export gated. | D P3 |

### 10. Musical taste analysis

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 10.1 | Genre diversity score | **M** | T1 S2 | Covered fractional genre assignments | Add normalized Shannon diversity with sample and unknown coverage labels. | C P2 |
| 10.2 | Artist diversity score | **M** | T1 S2 | Stable artist credits and observed play shares | Add normalized Shannon artist diversity. | C P2 |
| 10.3 | Song diversity score | **M** | T1 S2 I1 | Distinct recording IDs and qualified play shares | Add normalized Shannon recording diversity. | C P2 |
| 10.4 | Mainstream versus obscure music score (requires authorised reference data) | **B** | L2 T1 | Licensed, versioned external popularity dataset with reference market | Global charts alone cannot establish score or usage rights. Await approved dataset. | Policy P4 |
| 10.5 | Personal musical taste profile | **U** | T1 | Permitted enrichment plus observed history | Music Profile and taste summary exist. Verify provenance, avoid paid analytics coupling. | B/C P1 |
| 10.6 | Taste evolution over time | **P** | T1 T2 | Comparable windows, stable tags and coverage | Taste-shift summary exists, without long-range comparable period series. | C P2 |
| 10.7 | Favourite music eras | **M** | T1 I1 | Verified release year and identity | Bucket observed plays by decade or period, reserve unknown year. | C P2 |
| 10.8 | New artist discovery rate | **M** | T2 C1 | First qualified artist play, covered days | Add new artist count per 30 covered days. | C P2 |
| 10.9 | Music exploration rate | **M** | T2 C1 | New qualified recording/artist flags and eligible plays | Add exploration share with known baseline, distinct from artist rate. | C P2 |
| 10.10 | Listening concentration score | **P** | W2 T1 | Qualified per-recording counts and distribution | Share image uses an entertainment obsession heuristic. Add actual top-N share and HHI. | C P2 |
| 10.11 | Personal music tags | **M** | T1 L1 | User-authored owner-scoped labels and recording IDs | Enriched genres and inferred tags exist. Add editable personal tags separately. | D P3 |
| 10.12 | Algorithmic listener archetypes | **P** | W2 T1 | Versioned explicit rules plus approved observed metrics | Share-card personality labels exist. Explain rules and treat labels as entertainment. | D P3 |

### 11. Data ownership and accuracy

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 11.1 | Full history search | **P** | H1 E3 | All retained play rows and normalized search index | Library/history navigation is bounded. Add cursor-based search over eligible listening records. | B P1 |
| 11.2 | Search by song, artist and album | **P** | H1 I1 | Normalized title, artist and release names | General search and library selection exist. Build actual 3-field history search. | B P1 |
| 11.3 | Filter by music platform | **P** | H1 S1 | Source package and filterable observed plays | Source/player tabs and breakdown exist. Apply filter to entire history query. | B P1 |
| 11.4 | Filter by date and period | **P** | H1 S1 S2 | Zone-aware dates and custom ranges | Day groups and preset Stats windows exist. Add arbitrary history periods. | B P1 |
| 11.5 | Edit inaccurate listening records | **M** | H1 I1 P1 | Stable event ID and durable owner correction overlay | No listening-row edit workflow. Add reversible changes and downstream invalidation. | B P1 |
| 11.6 | Delete individual records | **M** | H1 P1 E3 | Stable event ID and synced tombstone where enabled | Bulk clears exist. Add safe per-record delete and prevent re-import resurrection. | B P1 |
| 11.7 | Automatic metadata corrections | **P** | I1 I2 L2 | Versioned provenance rules and user corrections | Normalization/enrichment exist. Add reusable scoped rules with audit trail. | B P1 |
| 11.8 | Duplicate detection | **P** | S2 E6 B2 | Stable raw/import keys plus overlap evidence | Local/backend dedupe exists; permissive validation and conflicting merge windows remain. | A P0 |
| 11.9 | Recording version disambiguation | **T** | I1 I2 IT | Platform ID, ISRC, version text and corroboration | Identity tests cover live/remix separation and aliases. Carry version IDs into all aggregations and add undo. | A/B P0 |
| 11.10 | CSV export | **M** | P1 | Owner-approved canonical rows and versioned columns | Add streamed safe CSV via system document picker. | B P1 |
| 11.11 | JSON export | **P** | P1 | Complete eligible data and optional fields | Profile JSON share is real but exports at most 100 summary entries. Export actual eligible rows and manifest. | B P1 |
| 11.12 | Historical data import | **P** | E7 P1 | User-owned supported files and stable import identity | Spotify recent API ingestion exists. Chat import is separate. Add free dry-run, dedupe, commit and rollback for approved listening files. | B P1 |
| 11.13 | Offline listening history | **U** | E3 H1 | Local Room history under active account partition | Observed history stored and displayed offline. Verify reconnect and durable bounds. | A P0 |
| 11.14 | Offline event queue | **P** | E6 B2 BT | Room queue, device scope, backoff and ACKs | Queue works by implementation. Retention can prune pending, rejects can stall, focused ingestion baseline fails. | A P0 |
| 11.15 | Privacy controls | **P** | P1 E1 B3 | Explicit per-source consent and tested account partition | Permission onboarding, auth and RLS exist. Close route/AI, opt-out and privacy disclosure gaps. | A P0 |
| 11.16 | Data deletion controls | **P** | P1 B3 | Account and event identities, verified deletes and downstream invalidation | Local clear and account deletion exist. Verify coverage and remote rehydration prevention. | A P0 |
| 11.17 | Tracking health and missing-data indicators | **P** | C1 E1 | Permission state, coverage, source and queue evidence | Coverage model exists, no consistent persistent health and gaps across consumer screens. | A P0 |

### 12. Widgets and optional social features

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 12.1 | Top songs widget | **M** | W3 H1 | Private locally cached track ranks and home-widget provider | Add shared widget framework and top songs tile. | D P3 |
| 12.2 | Top artists widget | **M** | W3 H1 | Cached artist ranks and privacy preference | Add artist widget using same framework. | D P3 |
| 12.3 | Listening time widget | **M** | W3 S2 | Cached covered duration and dates | Add listening-time widget with stale/hidden state. | D P3 |
| 12.4 | Listening streak widget | **M** | W3 C1 | Cached qualified streak and zone | Add streak widget once deterministic streaks exist. | D P3 |
| 12.5 | Listening chart widget | **M** | W3 S2 | Cached activity buckets and accessible text | Add chart widget with platform fallback. | D P3 |
| 12.6 | Fresh songs widget | **M** | W3 V2 | Private Fresh cache and tap contract | Add widget linked to existing Fresh screen. | D P3 |
| 12.7 | Shareable music profile | **P** | W2 P1 | Owner preview, aggregation selection and privacy controls | Share cards exist; no publishable opt-in profile. Start share-only, gate public links. | E P4 |
| 12.8 | Friend taste comparison | **M** | P1 X1 | Mutual consent and isolated aggregates | No friend graph or comparison. Defer until privacy review and opt-in controls. | E P4 |
| 12.9 | Music compatibility score | **M** | P1 X1 | Mutual opt-in, eligible normalized taste vectors | Define explainable compatibility with minimum data and no lookup by default. | E P4 |
| 12.10 | Similar listener discovery | **M** | P1 X1 | Opted-in profiles and discovery safety model | Defer matching until discoverability and minors protections are tested. | E P4 |
| 12.11 | Optional live listening activity | **M** | P1 E1 X1 | Active consent, visible broadcast status and expiration | Local Now Playing only. No publisher/subscriber functionality. | E P4 |
| 12.12 | Optional social reactions | **M** | X1 L1 | Friend graph and moderated reaction controls | Local likes and moderated Chat contributions are distinct. No social reactions. | E P4 |

### stats.fm supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 13.1 | Historical file import, deletion and reimport with deduplication | **P** | 11.8 11.12 P1 | User file, import manifest and stable row keys | Only API recent ingestion and bulk controls. Add reversible and deduped import lifecycle in B. | B P1 |
| 13.2 | Automatic recent history synchronisation | **P** | E7 E6 11.14 | Permitted OAuth, account sync policy and limits | Existing Spotify recent sync and Room queue. Automatic coverage and duration truth need fixes. | A P0 |
| 13.3 | Public statistics profiles (opt-in) | **M** | 12.7 X1 | Explicit publishing, revocation and private-by-default model | Static share cards are not public profiles. Reuse optional social work. | E P4 |
| 13.4 | Music soulmates / friend comparisons | **M** | 12.8 12.9 | Consent and eligible taste data | Map to friend comparison and compatibility. No separate build. | E P4 |
| 13.5 | Ad-free analytics experience (product proposal; confirm monetisation decisions) | **U** | S1 W1 G1 | Product confirmation for no analytics advertising | No placement found on inspected analytics surfaces. Preserve free access. Confirm an ad-free commitment and verify release build. | A P0 |
| 13.6 | Extended album rankings and statistics-based playlists | **P** | 2.3 9.14 | Release-based ranks and local recipe generation | Manual playlists exist; finish ranking and deterministic generation. | B/D P2 |

### Last.fm supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 14.1 | Historical monthly reports and archive | **P** | 7.3 7.17 | Calendar month and persisted revised summaries | Rolling monthly share only. Build private archive once. | C P2 |
| 14.2 | Mainstream meter and musical matches | **B** | 10.4 12.9 | Approved reference distribution and permission for matches | External score blocked and friend matches unbuilt. Independent tasks after approval. | Policy/E P4 |
| 14.3 | Automatic track and album corrections applied to future observations | **P** | 11.7 I1 | Persistent, scoped correction rules and original metadata | Existing parser cleanup. Add future matching rules with undo. | B P1 |
| 14.4 | Blasts from the Past and playlist templates | **P** | 9.4 9.14 | Covered history and local recipe definitions | Recovery and manual playlists exist. Add period and rediscovery templates. | D P3 |
| 14.5 | Library sorting and search | **P** | 11.1 11.2 H1 | Search index and cursor-sort keys | Library/source groups and searches exist. Extend to full history scope. | B P1 |
| 14.6 | Custom display options | **P** | P1 T1 | Local display preferences and accessibility | Settings theme and display options exist. Add per-analytics view/units where useful. | C P2 |
| 14.7 | Username changes, profile badges, early feature access (optional account features) | **P** | P1 | Account display name, private badge and release program rules | Editable display name only. Username, badges and early-access program optional after launch. | E P4 |
| 14.8 | Merchandise discounts (record as competitor benefit; not a required TuneMind feature) | **N** | COMP | Separate merchandising business arrangement | Competitor benefit only. No TuneMind analytics work. | None |

### Trackify supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 15.1 | Minute-level history, with actual observed precision clearly labelled | **P** | H1 E2 | Timestamp precision and source/coverage badge | History has times. Distinguish provider timestamps and inferred event times from measured minutes. | A/B P1 |
| 15.2 | Ten or more useful chart types, advanced distribution charts | **P** | 3.1–3.17 | Shared bucket and distribution contracts | Some bars/segments exist. Deliver useful charts from master groups. | C P2 |
| 15.3 | Album leaderboards and playlist statistics where source is known | **M** | 2.3 2.5 | Stable release and explicit playlist context | No individual leaderboard in scoped implementation. | B/C P2 |
| 15.4 | Automatic sync, cross-service connections, friend comparisons | **P** | 13.2 17.1 12.8 | Provider approval and social consent | Generic OS observation and Spotify sync exist. Friend comparisons missing and integrations gated. | Policy/E P4 |

### Statiks supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 16.1 | Original tiered listening milestones (do not copy competitor thresholds blindly) | **M** | 8.7–8.9 | Original versioned achievement thresholds | Add original milestone rules in D, not copied cutoffs. | D P3 |
| 16.2 | Secret achievements, artist anniversaries, streak reminders | **M** | 8.8 8.10 8.12 8.14 | Record rules, zone and opt-in reminders | Map to generic milestone pipeline. | D P3 |
| 16.3 | Top 100 and extended rankings for arbitrary periods | **P** | 2.1–2.3 1.12 | Indexed rankings and arbitrary windows | Top subsets exist. Build paged rankings once. | B P1 |
| 16.4 | Track, artist and album timelines | **P** | 4.5 5.13 5.14 | Recording, artist and release event dimensions | Short song timeline exists, artist and album missing. | B/D P2 |
| 16.5 | On This Day and multiple home-screen widgets | **M** | 9.1 12.1–12.6 | Historical calendar and home-screen widget framework | Build retrospectives and widgets in D. | D P3 |

### Shuffl.fm supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 17.1 | Multiple connected services and unified unlimited history | **P** | E1 E3 E7 1.9 | Retained account events and permitted source capabilities | Multiple local sources, Spotify connector and capped view. Distinguish observation from linked API. | A/B P1 |
| 17.2 | Artist and genre streaks, genre distributions | **P** | 5.7 8.6 3.4 | Covered day and eligible genre tags | Genre summary exists. Both streaks require shared events and definitions. | C/D P3 |
| 17.3 | Algorithmic personality categories and listener neighbourhoods | **P** | 10.12 12.10 | Transparent archetype rules and opt-in neighbourhoods | Local share personas exist. Matching deferred. | D/E P4 |
| 17.4 | Shareable statistics cards and opt-in real-time broadcasts | **P** | 7.16 12.11 | Share snapshot and separate broadcast consent | Image share exists. Live broadcast absent. | C/E P4 |
| 17.5 | Playlist import/export with permitted interfaces | **B** | L1 L2 9.14 | Provider-specific permission and explicit user action | Local lists and Spotify paths exist. Enable provider import/export only after review; local export separate. | Policy P4 |
| 17.6 | AI insights, AI playlists, natural-language discovery (premium, not free requirements) | **P** | G1 T2 L2 | Paid model entitlement, identity, permissions and budget | Chat, For You and AI playlist paths exist. Eliminate bypasses and segregate provenance. | AI P0 |
| 17.7 | Priority support (optional business decision) | **N** | COMP | Owner support operations decision | Optional business benefit outside free analytics. | None |

### Tunesimo (formerly Airbuds) supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 18.1 | Weekly and annual recaps, shareable images | **P** | 7.2 7.5 7.16 | Eligible wrap windows and share preview | Weekly and images exist, annual missing. Reuse wrap engine. | C P2 |
| 18.2 | Friend activity, music compatibility, listening widgets | **M** | 12.1–12.12 | Permission and privacy model | No widget, friend activity or taste matching. Map to D/E. | D/E P4 |
| 18.3 | Song reactions, music conversations, community leaderboards | **M** | X1 12.12 | Opt-in accounts, moderation, report/block and minors rules | Private Chat and pending public memories are separate from music friend discussions. | E P4 |
| 18.4 | Trending music among friends, school/local trends, weekly polls (optional; privacy and moderation required) | **M** | X1 | Privacy review, location minimization, age safeguards and moderation | Defer local/school trend and poll proposals pending separate owner decision. | E P4 |
| 18.5 | Music playback handoff through permitted provider mechanisms | **P** | L1 L2 | User-initiated permitted provider action | Manual links and remote controls coexist. Reverify and isolate unsupported handoff modes. | A Policy P0 |

### Swipefy supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 19.1 | Swipe-based discovery and explicit like/dislike feedback | **P** | L1 T2 | Owner feedback and eligible catalog | Likes and recommendation feedback exist. Swipe flow and paired discovery feedback missing. | D P3 |
| 19.2 | Song ratings and reviews | **M** | L1 X1 | User ratings and moderation if public | No rating/review product. Keep optional and private if requested. | E P4 |
| 19.3 | Manual playlist creation and capacity | **U** | L1 | Local playlist and ordered member entities | Manual playlists exist. Large-list limits and UI capacity unverified. | B P1 |
| 19.4 | Playlist synchronisation and authorised music previews | **B** | L1 L2 | Permission for sync and each preview use | Connectors and preview playback exist. Provider permission/material policy and branding unresolved. | Policy P4 |
| 19.5 | Basic deterministic discovery versus paid AI discovery | **P** | T2 G1 | Local deterministic ranking and separate AI enforcement | Both paths exist. Audit fallbacks and label which consumes quota. | A P0 |

### Pano Scrobbler supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 20.1 | Source application tracking and source-player handoff | **P** | E1 L1 L2 | Source package and permitted explicit user action | Package observed and provider bridges exist. Verify filters and preserve manual safe links. | A P0 |
| 20.2 | Tag clouds, ranking changes, random historical tracks/artists/albums | **M** | 3.16 2.8 9.5–9.7 | Shared tags, ranks, eligible sets | All detailed features map to master rows. | C/D P3 |
| 20.3 | Personal tags, favourites, reusable metadata correction rules | **P** | 10.11 9.9 11.7 | Owner tags/favourites and scoped rules | Likes implemented; tags and user-managed correction rules missing. | B/D P3 |
| 20.4 | CSV and JSONL export (in addition to JSON) | **M** | 11.10 11.11 P1 | Versioned plain-text exports and approved records | JSON summary only. Add CSV and streamable JSONL using same export. | B P1 |
| 20.5 | Album artwork collages and digest reports | **P** | 3.17 7.2 7.17 | Permitted artwork and versioned digest | Weekly report exists; collage and report archive unfinished. | C/D P3 |
| 20.6 | Music identification app integration where available | **B** | L1 L2 | Compatible identification app and documented handoff capability | Chat music identification exists separately. External integration deferred pending provider and OS audit. | Policy P4 |
| 20.7 | Blocking, muting and automatic skipping: investigate only; do not implement provider playback automation without permission and owner approval | **B** | L1 L2 | Provider written permission and explicit owner approval | Manual controls and automated paths exist. Do not add automation. Review and isolate existing actions. | Policy P0 |

### Sonotrail supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 21.1 | Local notification/media-session observation | **U** | E1 E2 AT | Notification permission and publishing player | Observer wiring and supporting identity/reconstruction JVM tests exist. Instrumented adapter/device still needs execution. | A P0 |
| 21.2 | Bluetooth output-device observations where accessible and consented | **P** | D1 E2 | OS route evidence and explicit consent for labels | Bluetooth route tracking exists. Verify nearby-device permission, attribution and unknown cases. | A/C P1 |
| 21.3 | Offline history, CSV/JSON import and export | **P** | 11.10–11.14 P1 | Offline storage and file contracts | History local; CSV/import missing; JSON incomplete. | B P1 |
| 21.4 | Evaluate account-optional/local-only mode and minimal network permissions | **P** | P1 E6 G1 | Guest partition, sync opt-in and network gating | Guest/local paths exist. Verify power, analytics and export with no account or network. | A P0 |

### Mixtory supplementary mapping

| ID | Feature | Status | Evidence | Required inputs and dependencies | Finding and planned work | Phase / priority |
| --- | --- | --- | --- | --- | --- | --- |
| 22.1 | Loved-track filtering, current favourite artist | **P** | 9.9 5.4 H1 L1 | Liked state and period artist ranks | Library liked view and artist ranks exist. Add complete filtering plus current favourite definition. | B P1 |
| 22.2 | Weekly activity trends over multiple months | **P** | 3.2 1.14 S2 | Calendar weeks across multiple months and coverage | Existing rolling activity buckets. Add comparable multi-month weekly trend. | C P2 |
| 22.3 | Global artist rankings where authorised reference data exists | **B** | 10.4 L2 | Approved source with global scope and downstream rights | Public chart feeds are not clearance. Defer global ranking feature. | Policy P4 |
| 22.4 | Similar songs and artists (deterministic discovery free; AI recommendations premium) | **P** | T2 G1 | Local similarity signals plus separate model quota | Local recommendations and premium Chat exist. Add explicit similar artists/songs backed by permitted provenance. | C/AI P2 |
| 22.5 | Offline synchronisation queue | **P** | 11.14 E6 BT | WorkManager with stable ACK and per-owner queues | Queue implemented. Fix retention, identity and ingestion baseline before scale. | A P0 |

## Answers to all 28 audit questions

### 1. Existing features and placeholders

The matrix identifies every existing and incomplete feature. Stats bars, app share, artist rows, the rolling weekly report, 7/30-day share cards, Song Card memory sections and Vault actions are wired to current data. The monthly notification is a real scheduled trigger, but its underlying 30-day share card does not implement a historical monthly report. Several requirements are absent entirely, including a wrap archive, personal album profiles, home-screen widgets and peer comparisons. The development analytics endpoints are diagnostics. They do not back the public Android dashboard. [S1, W1–W3, C2, V2, B1](#evidence-index)

### 2. Raw events by player

| Source | Verified collection path and certainty |
| --- | --- |
| Spotify Android app | Generic media-session callback fields when the installed player publishes them. A separate OAuth recent-play connector creates provider-derived rows, plus metadata/library and playlist mirrors. The recent-play timestamp is usable when supplied. Assigned duration is a heuristic, currently track length with a 30-second floor. |
| YouTube Music | The same generic adapter. Title and package are observables when present; artist, album, identifiers, position, duration and state depend on that app/session. It can publish video-like or incomplete metadata. External YouTube catalog/preview code is separate provenance. |
| Boomplay, Audiomack | The same adapter, with installed app capability/launch paths. No provider-specific per-play schema or live field capture was verified. Optional fields remain unknown without a labelled trace. |
| Other installed players and local files | Generic notification/media-session eligibility and exclusions apply to external players. TuneMind's own player publishes internal events/snapshots through a separate path, and the generic observer skips TuneMind's package to avoid duplication. Local files are a separate legitimate library input. |
| Device context | Audio routes and volume can be observed separately. They are contextual signals. A live Bluetooth connection alone does not identify where a third-party stream was audible. |

Raw adapter fields include event/observer IDs, source package, wall-clock observation timestamp, title, artist, album, media ID/URI, duration, playback state, position, speed and monotonic position-update timestamp when exposed. It does not collect a universal ISRC, canonical album/artist ID, genre, release year, playlist context, actual room/device audibility or a reliable last-seek/repeat marker. Raw availability per player/app version still needs the device matrix. [E1, E2, E7, D1, L1](#evidence-index)

### 3. Playback state and elapsed playback

The observer registers state, metadata and destruction callbacks. Android playing, paused, stopped, buffering and connecting codes are available when publishers supply them. A metadata/ID change can signal a track change. The observation event enum has no explicit native seek/repeat event, so distinguishing them requires trustworthy continuity, a known player action, or a new start and position reset. Callbacks may be batched, missing, or represent different controllers. The recorder tracks wall-clock deltas but takes a maximum against media position. Seeking directly to 90 seconds can inflate the estimate. The pre-existing experiment estimator shows an interval-oriented alternative. It is scoped to experiment rows and does not fix user-facing stats. [E1–E5](#evidence-index)

### 4. Definitions and consistency

A raw callback is evidence, never a play by itself. In the current Stats path, the deduplicator uses a 20-second dwell rule, a short-track exception, a sub-14-second quick-skip rule and a four-minute collapse window. Its active-track branch may qualify immediately. The permanent recorder uses a separate five-second floor, a different collapse window and position-derived completion ratio. The For You outcome has its own time/fraction rules. There is no consistent provider-neutral stream definition, validated replay counter, new-to-user discovery metric or user listening-session contract. Backend sessions are observer/episode diagnostics. Calendar days use local midnight in parts of Android, with fixed millisecond subtraction in others. The plan specifies proposed common definitions. [E4, S2, T2, B1](#evidence-index)

### 5. Reliable duration, speed, route, context and identity

Duration and speed can be captured from Android when the player supplies meaningful values. Track length is separate from played time. Playback speed can help detect position discontinuities but is not listening duration. Route sessions require consent and do not establish per-player routing. Playlist membership or a configured preferred playlist cannot attribute where a listen came from. Genre/year must carry source, license and confidence. Provider recording ID/ISRC plus version context is stronger than normalized title and artist. Keep missing duration, ambiguous route, unavailable playlist, unknown year/genre and uncertain identity nullable. [E2, D1, E7, I1, L1, L2](#evidence-index)

### 6. Audibility and overlaps

Third-party session state cannot establish whether sound was heard. Silence, local/remote routing, mute, interruptions and attention are outside the reliable adapter contract. The dashboard's “Listening Time” and “Verified Plays” need coverage and confidence labels where estimates remain. The backend diagnostics already qualify callback counts. The existing cross-source mirror collapse is heuristic. It does not normalize all overlapping time intervals into non-overlapping user duration. Use union of eligible intervals for total time, separate source attribution, and preserve the distinction between uncertain and observed segments. [S1, S2, D1, B1](#evidence-index)

### 7. Lifecycle, clocks and offline handling

The listener tries rebinding/refresh and records observation boundaries when disconnect/destroy callbacks arrive. Android may kill the process without such callbacks, and recorder state/timers held in memory can be lost. Reconstruction scopes by observer/source and marks discontinuities/ambiguity, but there is no proven persisted per-boot interval boundary and coverage recovery across OEM process death and reboot. Local Room can keep offline observations; WorkManager waits for connectivity. Pruning caps retention at 3,000 raw observations and live observation at 1,500. Current fixed 24-hour arithmetic can misplace calendar/DST windows. There is no tested full consent-revocation, timezone migration or clock-skew recovery path. [E1, E3, E5, E6, C1, S2](#evidence-index)

### 8. Duplicates, import, partial plays and sync

Queue rows have event IDs; backend validation emits accepted IDs even for idempotent duplicates; Supabase has event uniqueness with upsert; relational play events have a separate insertion path and play-count trigger. Spotify recent history uses a deterministic provider/timestamp key. Per-source and mirror heuristics may suppress actual replays or fail to link mirror events. There is no user-file import manifest, replay-safe per-row correction ownership, durable cross-device interval reconciliation or test of late arrival across all sinks. Device/user ID consistency, conflict ownership, ACK meaning and queue pruning need positive tests. Idempotence exists at individual boundaries, not across the entire product. [E4, E6, E7, I2, B2, B3](#evidence-index)

### 9. Recordings, artist and album identity

Canonical Song Card uses version qualifiers, ISRC/external aliases and a duration-assisted guard. Focused Android and backend tests cover version separation and identity matching. Older normalized title/artist and mirror decisions can blur versions, similarly named artists or album editions. Artist stats aggregate display strings in the current path. Albums are mainly labels/metadata with no verified shared edition identity pipeline. No user-facing split/merge undo was located. Store reversible alias assignments over stable raw keys and re-aggregate affected records. [I1, I2, S2, E4, IT](#evidence-index)

### 10. Existing inputs versus changes needed

Retained Room rows suffice for explicit observed dates, tentative play count, known recording/source totals, fixed windows, basic rankings, per-song last date and pilot period comparisons with honest limitations. Existing metadata can support known-only album/genre/era views where use is authorised. Full history and top 10,000 need bounded SQL queries and indexes. Accurate listening duration, completion, skip, replay, session totals and route/playlist context need better observations or stable provenance. Corrections and reversible import need event-level overlays/receipts. Rankings, charts and archived wraps need shared derived facts. Old track length and position guesses cannot be transformed into trustworthy minutes from summary rows. [E2–E7, I1, S2](#evidence-index)

### 11. Coverage, lifetime and unknowns

Coverage models expose retention/gap signals, but the primary dashboard shows an All Time preset over a capped snapshot. The user cannot infer pre-install history, unlinked players, private sessions or reboots from that label. Android UI uses some generic empty states and several calculations synthesize duration or zero. Label `All observed history` with dates and sources, qualify imported coverage separately, and distinguish zero with adequate coverage from unknown or unobservable. [S1, S2, C1, E3, E7](#evidence-index)

### 12. Math, denominators, tie rules and periods

No arbitrary date picker, year heatmap, calendar-year wrap or period archive was located. Existing sorted lists and bars are real but local thresholds and window denominators differ. Current completion uses `accepted plays / (accepted plays + skips)`, clamped to 40–100% when nonzero in one path. That is not completion. Stats today uses local midnight, 7/30-day cutoffs subtract fixed 24-hour days, and some buckets attribute duration to the event start. Daily averages, stable global rank tie rules, inclusive boundaries and equal-coverage comparisons lack a common contract. The plan defines half-open ranges, bucket splitting and metric-specific eligibility. [S1, S2, W1, W2](#evidence-index)

### 13. Local execution and scaling costs

Stats and Vault already run on-device with Room, Kotlin and background workers. Current observation combination groups, merges and sorts snapshots in memory. Increasing limits alone grows CPU/heap, affects battery, and is unlikely to support deep history. EventStore persists JSON synchronously, so it is unsuitable as a high-volume production analytics database. Use indexed selector queries, incremental derived updates and coalesced WorkManager jobs. After representative synthetic loads and real low-end devices, measure database/page size, query cost, heap, battery, network and optional sync storage. No production-scale CPU, RAM, network or cost result was measured. [S2, E3, E6, B2](#evidence-index)

### 14. Ten-thousand-item paging

No verified 10,000-row user-ranking endpoint, keyset query or indexed Room page tests. The relevant caps include 500 watched play rows and UI top 5/12. Compose lazy rendering is not database pagination. Add a scoped aggregate snapshot, sort/score and stable final tie ID in the cursor, use small pages, and test no duplicate/drop under concurrent edits plus field-level low-end performance. [S1, E3, B1](#evidence-index)

### 15. Fresh, Resting and Vault

The existing engine maps listening evidence and canonical IDs into exposure, decay and state transitions. The repository stores per-user state and bootstraps legacy preferences; separate UI and digest code read it. The model and tests cover recovery/Fresh/Resting. Its percentages are estimates of listening-related exposure and readiness. Some product wording implies more certainty than the evidence supports. Verify and label this across Song Card, Vault, share copy and notifications. Keep transition state, user overrides and existing recording IDs intact when changing analytics. [I1, V1, V2, VT, C2](#evidence-index)

### 16. Wrap determinism and share privacy

Weekly Report and share model are locally computed from bounded current stats. The share renderer can also use current track, artwork, taste and Vault information. Existing 7/30-day formats are rolling, not closed period snapshots. There is no versioned archive with correction invalidation. A deterministic summary and a presentation render should be separated. A default share image should disclose only the user-previewed aggregates, with exact timestamps, identity, raw device/provider context, private notes and identifying metadata excluded. Test image output and share URIs. [W1–W3](#evidence-index)

### 17. Ownership workflows

Profile has a JSON share and clear/account deletion controls, and Chat has its own import/export. The listening export takes up to 100 summary tracks, not a complete event export. No individual listening event edit/delete, user listening file preview/revert, reproducible import manifests, or all-aggregate revision propagation was found. Use scoped overlay commands, receipts with stable row keys, separate delete/undo actions, privacy-preserving export and cross-device tombstones where permitted. Preserve old rows. [P1, B3, H1, E7, I2](#evidence-index)

### 18. Consent, privacy, retention and synchronization

Notification access is explained in app, revocable via Android, and required to observe external sessions. Account-partitioned Room and Supabase RLS exist. Android backup is disabled. Summary JSON uses Android share; Chat export uses a document picker. Account delete covers named backend stores, while the local clear path and pending/other-device ingestion can diverge. Generic transport/AI flows and route collection need specific consent and provenance proof, and no user-owned end-to-end encrypted listening sync was found. HTTPS or encrypted OAuth tokens are separate controls. Exercise sign-out, revoke, guest partition, account switching, account deletion including queued arrivals, hosted schema/permissions and retention before claiming end-to-end privacy. [E1, E6, P1, B3, D1, G1](#evidence-index)

### 19. Input provenance and feature trace

| Feature group | Primary inputs in current code | Boundaries |
| --- | --- | --- |
| 1–4, 6 and 11 | Raw MediaSession/own player, Room play log, Spotify recent rows, metadata cache, derived dedupe and buckets | Separate provider track length, raw metadata, event time and inferred duration. Label hardware/time gaps. |
| 5 and 10 | Listening ledger plus canonical identity aliases and artist/genre/year enrichment | Display names and tags can be ambiguous; enrich only under source terms. |
| 7–8 | Current local time, Stats windows and share/render inputs | Inputs are mutable with no archive. Verify report eligibility and the exact data leaving the device. |
| 9 | Vault exposure/recovery state, user overrides and likes, recent plays, local playlists | Listener behaviour model is derived; keep user changes/version and source separate. |
| 12 and competitor social proposals | Proposed opt-in aggregates and manual share only | Current local Now Playing and Chat moderation are not social profiles or broadcasts. |
| Optional premium | User prompts, opted-in eligible context, backend models, token mint, catalog and providers | No ingestion of prohibited data. Model responses kept out of deterministic stats lineage. |

Individual row inputs and evidence IDs give the narrower data trace. [Evidence index](#evidence-index)

### 20. Provider policies

See the [provider policy review](#provider-policy-review) for dated official sources, clauses and launch gates. Treat Android-observed third-party content, provider APIs and direct user files as separate provenance classes. OS access and user consent do not by themselves establish commercial or derived analytics rights. Existing competitor products establish no permission for TuneMind.

### 21. Spotify automation, quota, scraping and audio

The inspected warm/cold launch and MediaSession bridge have programmable play, pause, skip and seek paths. The agent and autonomy entry points can reach transport controls via the available integration. Confirm the actual release flags and call graph on a test device. The earlier audit documented referrer spoofing and Spotify embed page scraping; targeted searches for its literal markers found no matches in the currently inspected launcher/profile paths, so treat those prior findings as historical until the full signed-release graph is checked. Do not restore either path, use client swapping/bring-your-own credentials to evade access limits, use unauthorized audio, or reclassify automation as manual handoff. Keep a user-initiated, correctly attributed deep link only where the capability and terms allow it. [L1, L2, G1](#evidence-index) · [Earlier repository audit](SPOTIFY_INTEGRATION_COMPLIANCE_AUDIT.md#L180)

### 22. Free analytics and entitlement enforcement

The inspected Stats, History, Weekly Report, Song Cards and Vault routes do not show a subscription gate. Backend song/Vault routing uses authentication where configured, separately from AI entitlement. Main reasoning Chat and AI discovery enforce quota. `/api/chat` is optional-auth and rate limited by IP; `/tts` has a production authentication requirement and no visible quota call; the Supabase realtime token mint verifies JWT but no shared entitlement check was located. Android may also route to deterministic fallback when AI is unavailable. Verify a Free/expired account, anonymous allowed local mode, and all paid aliases on the signed release. There is no evidence that the current paid plan must be opened to read the inspected personal history paths. [H1, S1, W1, I2, V2, G1](#evidence-index)

### 23. Premium costs and limits

Gemini/OpenAI tool turns and generation, realtime voice tokens, TTS, optional Claude/provider fallback, per-track AI tags/embeddings, and external research/media APIs can incur cost or quota. MPE signal extraction and hosted workers have compute/storage costs when enabled. Add atomic per-account/request-id admission, stable per-feature token/time/tool ceilings, bounded realtime sessions, retries with receipts, global budget alerts/circuit breakers, and cache only where source licenses and privacy permit. Track actual requests and billed usage, not just UI attempts. Default deterministic recommendations to local eligible evidence. Pricing and caps require owner/operations decisions and measured usage. [G1, L2, T2](#evidence-index)

### 24. Social isolation, safeguards and minors

There is no personal analytics public profile or friend/broadcast subsystem to validate, and no scoped blocking, reporting or peer privacy controls for such features. Chat's approved community memories are a separate moderation flow. Keep social private/off and exclude live, proximity and school data from launch. Require explicit per-feature opt-in, youth safeguards, immediate revocation, access testing, blocks/reporting and moderation staffing before a separate review. [X1, P1](#evidence-index)

### 25. Competitor certainty and TuneMind-specific extensibility

The public-source evidence and gaps are recorded in [Competitor source coverage](#competitor-source-coverage). Do not label every competitor item as paid. Proposed TuneMind-specific choices include 10,000-item local paging, consistent fully free deterministic access, cross-source recording disambiguation and shared corrections, measured intervals and coverage indicators, plus privacy-preserving historical wraps integrated with Fresh, Resting and Vault. They are product design choices, not claims of market exclusivity.

### 26. Seven-day launch and regressions

A seven-day window supports accuracy and safety gates, preservation and smoke testing of the existing free surfaces, plus a small terminology/coverage slice. It does not support building and validating the full checklist. Launch-critical failures include destructive data migration, permission/AI leakage, exposed unapproved provider calls, incorrect account crossing or deletion, missing primary data in offline use, and irreconcilable claims about durations/completion. The plan identifies per-phase regression controls for observer sessions, identity, Vault transitions, paging, imports, share privacy and entitlement. Dates are relative to plan approval. [Implementation plan](TUNEMIND_FREE_TIER_IMPLEMENTATION_PLAN.md)

### 27. What tests establish

| Test layer | Run result and limits |
| --- | --- |
| Android focused JVM | **135/135 passed in 11 suites.** Listening memory, episode reconstruction, pattern analysis, history exploration, coverage, observation identity, mapper, canonical identity, Vault engine, dayslots and intelligence snapshots. Domain and synthetic coverage only. [Android tests](android/app/src/test/java/com/tunemind/app) |
| Backend focused Jest | **156 passed, 19 failed in 11 suites** using isolated storage and disabled provider credentials. Analytics, reconstruction, timelines, song identity/card APIs, billing, Vault and hardening ran. The failures are confined to `EventIngestionService.test.ts` and include malformed shape, timestamp, position/state and ACK/validation expectation mismatches. This is a red baseline, not evidence that the full validation contract is safe. [EventIngestionService.test.ts](backend/src/domain/events/EventIngestionService.test.ts) |
| Instrumentation | Generic adapter, Room migration, codec and queue tests exist. They were inspected but not run on a device in this audit. No live low-end perf, historical-file import, DST or free-tier device result established. [Android instrumentation](android/app/src/androidTest/java/com/tunemind/app) |
| Release and production | No production rows, signed release, provider console or device traces were checked. The plan assigns acceptance cases to Phase A–E, including an end-to-end free/expired matrix. |

### 28. Unknowns, blockers and decisions

- **Owner and release** Confirm the release deadline/markets, approval for Phase A, an ad-free analytics commitment if desired, and acceptable labels/no-data behaviour. Capture signed build, flags and supported OS/player version matrix. Approve tradeoffs before any migration or permission change.
- **Provider** Supply TuneMind's Spotify dashboard tier, acceptance/version or written permission and a licensed input-by-purpose list, plus permissions for third-party preview, artwork, import, derived analytics, AI and commercial paths. Use policy review for unresolved sources.
- **Data and QA** Supply redacted synthetic/repro samples, representative history sizes, anonymized import formats the user owns, a low-end device plus supported player apps, and a test Supabase environment with two users so retention/deletion can be proved.
- **Operations** Decide opt-in sync scope, retention, model cost ceilings and provider flags. Obtain verified deletion and migration backups and signed APK smoke proof. Independent policies apply to public shares, social, minors, export and data transfer. Keep all deferred features visible in the checklist.

## Provider policy review

**Checked 9 December 2026.** These are official source findings and launch controls, not a permission determination for this account. Capability review covers collection, purpose, storage, onward AI transfer, stats/derived outputs, profile sharing, linking, artwork, previews, imports and commercial use. Keep an owner-approved source/purpose matrix at release.

| Source and exact section | What it means for TuneMind |
| --- | --- |
| Spotify Developer Terms **Section II** definitions, **III** limited licence, **IV** restrictions and **V** users/data | Spotify Content is defined broadly. Review control of background playback under Streaming and all relevant uses of provenance. Restrictions cover scraping, use/ingestion into AI, persistent storage/aggregation and onward transfer. Check processing and consent under the account-specific accepted agreement. The indexed prior Terms result identifies Version 10 as effective 15 May 2025, while the canonical pages are now serving the replacement text. The complete applicable pre-transition acceptance record was not available. [Spotify Terms](https://developer.spotify.com/terms) · [Spotify announcement](https://developer.spotify.com/blog/2026-12-08-updates-to-spotify-for-developers) |
| Spotify Developer Policy **I.1.1–I.1.2**, **II.4.1–II.4.3**, **III.3, III.13–III.14**, **IV.1–IV.3**, **V.2**, **VI** and **VII** | Published replacement effective **7 January 2027 for existing developers**. These clauses address data minimization, disconnect and deletion, attribution and links, voice/agent control, derived metrics/profiles, scraping and AI, streaming and commercial limitations, preview promotional use, branding and quota. Do not ship an affected capability on the basis of the new date alone. Gate Spotify-derived analytics, AI transfer, voice/remote/autonomous actions, previews, art share and sync until exact approved use and transition obligations are confirmed. [Policy](https://developer.spotify.com/policy) · [Branding](https://developer.spotify.com/design) |
| Spotify access tier and user file | On **8 December 2026** Spotify announced Personal, Business and Partner tiers and removed the previous 250,000-MAU application criterion for Business. Personal tier is for personal, non-commercial projects; check the actual dashboard and reviewed use. A user data download is an official possibility, while downstream import/storage/derived use in TuneMind needs its own review and consent. Keep existing data segregated by provenance. [December announcement](https://developer.spotify.com/blog/2026-12-08-updates-to-spotify-for-developers) · [Access tiers](https://developer.spotify.com/personal/documentation/web-api/concepts/access-tiers) · [Understanding my data](https://support.spotify.com/us/article/understanding-my-data/) · [User terms](https://www.spotify.com/us/legal/end-user-agreement/) |
| YouTube API Developer Policies **III.E.1 and III.E.4**, **III.F**, **III.G**, **III.I.7–8** | Treat YouTube API data and any local Android observations as separate classes. API data has storage/refresh and derived-data restrictions, attribution and player integrity obligations. No offline audio extraction, separation or unapproved retention; use compliant embed/manual link where approved. Search hit URLs are not stream rights. [YouTube policy](https://developers.google.com/youtube/terms/developer-policies) |
| Apple iTunes Search API **Overview / Promo Content** and Apple Developer Program License Agreement **§3.3.6(D), MusicKit** | Existing store search is separate from a MusicKit integration. For store promotional content review attribution, direct badge/link, limited promotional purpose and stream-only preview restrictions. Art in exported collages and automatic preview journeys need separate clearance. Any future Apple Music history or provider actions require the applicable current MusicKit agreement and approval. [iTunes Search API](https://performance-partners.apple.com/search-api) · [Apple agreement](https://developer.apple.com/support/terms/apple-developer-program-license-agreement/) |
| Last.fm API, MusicBrainz and Cover Art Archive | Last.fm API intro calls for reaching out for commercial use and specific terms/limits apply to API metadata or charts. Do not assume commercial use from cached tags or that scrobbles authorize profiles/AI. MusicBrainz Data License separates CC0 core from licensed supplementary data and distinguishes API access; cover image rights are separate from database metadata. Verify exact dataset/attribution for title, tag, artist photo and external popularity sources. [Last.fm API introduction](https://www.last.fm/es/api/intro) · [Last.fm API terms](https://www.last.fm/tr/api/tos) · [MusicBrainz Data License](https://musicbrainz.org/doc/About/Data_License) · [Cover Art Archive](https://musicbrainz.org/doc/Cover_Art_Archive) |
| Deezer, Audius, Audiomack and Boomplay | Existing code has Deezer search/previews and Audius search/streaming. Deezer developer terms restrict the published personal/plugin grant and do not establish permission for TuneMind's commercial API use. Audius service and content terms are not blanket redistribution, caching or preview rights. Audiomack's official service terms apply to that platform. For Audiomack and Boomplay the inspected Android code is mainly generic observation and handoff. No approved API/data or commercial analytics scope for this release was verified. Keep unresolved previews, art and integration actions off; obtain current provider approval and exact terms before enabling. [Deezer developer terms](https://cdn-content.dzcdn.net/pdf/CGU-developers.pdf) · [Audius Terms of Use](https://audius.co/documents/TermsOfUse.pdf) · [Audius API](https://docs.audius.co/api/) · [Audiomack terms](https://audiomack.com/about/terms-of-service) |
| Android, Google Play and independent data | MediaSession access documents the technical permission boundary. Google Play **User Data → Prominent Disclosure & Consent**, privacy and account-deletion rules still apply. No assumption that a media session grants permission to reuse a provider's intellectual property or user data. Prefer explicitly authorised user and local signals, avoid silent permission or tracking additions, and trace chart/facts/LRCLIB sources separately. A publicly readable fact, lyric lookup or cover URL is not an overall license. [Android API](https://developer.android.com/reference/android/media/session/MediaSessionManager) · [Google Play User Data](https://support.google.com/googleplay/android-developer/answer/10144311) |

Do not drop existing records by default during provenance separation. Suppress unapproved processing or display and review retention/deletion obligations separately. For an ambiguous source, require current terms, account capability and written clearance for the specific downstream use before re-enabling. Local stats also need this source-level review when they include externally sourced content. Review product and privacy disclosures against the actual outgoing payload and release flags.

## Competitor source coverage

Official public product pages and store listings were checked. This is a current public documentation snapshot, not a reverse-engineered paywall inventory. The supplementary checklist above covers every requested item even when public evidence is incomplete.

| Competitor | Publicly supported scope | Remaining limits |
| --- | --- | --- |
| stats.fm | Top songs/artists/albums by time or streams, history file imports, friend/profile settings and data deletion. | Exact tier/cap/automatic sync and delete-reimport implementation guarantees not established from the public homepage. [Official site](https://stats.fm/) |
| Last.fm | Pro page documents reports, scrobble edits, library visuals, past favourites and playlist templates, early access and some merchandise benefits. | The exact rule semantics for future automatic corrections, current mainstream score scope and musical-match gating require separate product proof. [Official Pro benefits](https://www.last.fm/pro/benefits) |
| Trackify | Site lists listening history/import, detailed graphs, recaps, friend features and its public album charts. | Public claims are not proof of actual minute-level precision, exact catalogue of paid charts, or playlist source provenance. [Official site](https://trackify.am/) · [Album charts](https://trackify.am/charts/albums) |
| Statiks | Official page documents Spotify import, milestones and iPhone/iPad widgets. The site explicitly distinguishes Android widget availability and the free top widget. | Do not assume exact Android tier parity, secret achievement rules or arbitrary ranking caps. [Official FAQ](https://statiks.app/) |
| Shuffl.fm | Advertises cross-service aggregation, complete history, AI playlists/insights, musical neighbours and sharing current plays. | Exact streak algorithms, all import/export permissions, priority support and private tier splits unverified. [Official site](https://shuffl.fm/) |
| Tunesimo | Official help and store list weekly recaps, widgets, reaction/conversation and friend activity. | Annual recap specifics, school/local features and exact Star/Plus entitlements remain unverified here. [Weekly recap](https://help.tunesimo.com/en/articles/33-weekly-recap) · [Widget help](https://help.tunesimo.com/en/collections/2-widget) · [Google Play](https://play.google.com/store/apps/details?id=com.capp.poplive) |
| Swipefy | Store listing documents swiping, previews, playlist creation and connections. | Current Pro breakdown, capacity caps, rating/review and AI entitlement details unverified. [Google Play](https://play.google.com/store/apps/details?id=app.swipefy.mobile) |
| Pano Scrobbler | Open project describes source scrobbling, multiple connectors, charts, edits and optional integrations. | No assumption that every supplementary format/automation switch is available on every OS or paid tier. Its automation does not authorize TuneMind to control provider playback. [Official repository](https://github.com/kawaiiDango/pano-scrobbler) |
| Sonotrail | Developer's Play listing describes notification logging, Bluetooth/earphone context, local/no-account behavior and CSV/JSON import/export. | Real OEM coverage, unknowns and implementation accuracy were not tested. [Google Play](https://play.google.com/store/apps/details?id=app.sonotrail) |
| Mixtory | Developer's listing documents offline queue/history, loved-track filtering, active artist, weekly trends, global and similar results. | Exact global data licensing and ranking formulas aren't public product evidence for TuneMind. [Google Play](https://play.google.com/store/apps/details?id=com.ifyou.mixtory) |

## Audit method and evidence limits

Read every line of the owner brief; inspected current Android entry points, observer and player paths, Room migrations and DAOs, analytics, identity and Vault, Compose presentation, Express endpoints/tests, Supabase tables, billing, privacy/permission entry points and the React landing shell. Searched the Android/backend/schema for the target categories, including widget providers, analytics archive, album profile, friend graph and import/export. “Missing” means no functional path was located in those inspected surfaces. No permission-denied provider code was executed. Existing dirty code and tracked data were preserved. The test runs used local JVM or disposable backend state. Exact real-source behavior, rates, licensing and production flags remain open.
