# TUNEMIND — SPOTIFY INTEGRATION & DEVELOPER POLICY COMPLIANCE AUDIT

**Audit Mode:** Strictly Read-Only Evidence-Based Technical & Policy Audit  
**Codebase Audited:** `C:/Users/hp/Documents/TuneMind` (Android Kotlin app, TypeScript/Express backend, Supabase Postgres schema)  
**Secrets & Credentials Hygiene:** No client secrets, access tokens, refresh tokens, API keys, or encryption keys are printed in this report; only file locations, storage patterns, and risks are documented.

---

## 1. Executive Summary

TuneMind's Spotify integration is **much richer and deeper than a simple deep-link launcher**, yet **does not use the official Spotify App Remote SDK** (`com.spotify.android:auth` and `spotify-app-remote` are completely absent from Gradle dependencies). Instead, TuneMind combines five mechanisms:

1. **OAuth 2.0 Authorization Code Flow with PKCE (`S256`) + Optional BYOC (Bring Your Own Client ID)** backed by either a central `BuildConfig.SPOTIFY_CLIENT_ID` or user-supplied Spotify Developer Client IDs entered in Settings.
2. **Direct Spotify Web API Integration** (both on Android via `SpotifyPremiumConnectManager.kt` and on the Express backend via `SpotifyUserApiClient.ts`), reading user profile, playlists, liked tracks, recently played, top tracks/artists, playback state/devices, catalog search, and controlling Spotify Connect playback (`PUT /v1/me/player/play`, pause, next, previous, seek, shuffle, repeat, volume, transfer, queue).
3. **Android OS Media / Wake Workarounds** (`MediaBrowserCompat` binding to Spotify's `MediaBrowserService`, `ACTION_MEDIA_BUTTON` broadcasts, active `MediaSession` transport controls, and fallback Android `ACTION_VIEW` / `MEDIA_PLAY_FROM_SEARCH` intents).
4. **Full Library & Listening Sync + AI Context Injection**, persistently mirroring Spotify-sourced playlists, liked tracks, recently played items (`sp_recent_...`), top tracks, and top artists into Room (`cross_app_track_library`, `cross_app_play_log`, `tunemind_playlists`, `tunemind_playlist_tracks`, visual/artist caches) and Supabase (`track_cards`, `user_playlists`, `user_playlist_items`), while also feeding live Spotify Web API tool outputs (`query_spotify_account`, `search_spotify_live`) and Spotify-sourced exclusions/anchors into Claude and Gemini prompts.
5. **Independent OS-Level Observation (`MediaSessionObserver.kt` + `TuneMindListenerService`)**, which passively records track titles/artists/play time whenever any installed player—including Spotify—plays audio on the device. **This passive Android OS observation layer is distinct from Spotify Web API data** and represents TuneMind's healthiest, platform-independent intelligence foundation.

### Overall Launch-Readiness Verdict: **NOT LAUNCH-READY AS-IS (4 RED Blockers + 4 ORANGE High-Risk Gaps)**

TuneMind cannot safely launch publicly to general users with its current Spotify implementation unchanged. There are **four critical (`RED`) policy/compliance blockers** directly evidenced in code, plus **Spotify's 2026 Development Mode quota constraints** (`ORANGE`) that prevent scaling beyond 5 allowlisted accounts under a central Client ID and undermine BYOC for Spotify Free users:

| Risk Tier | Count | Critical Summary |
| :--- | :---: | :--- |
| **RED (Critical Violation / High Enforcement Risk)** | **4** | (1) Spoofed Google Assistant package referrer (`com.google.android.googlequicksearchbox`) injected into Spotify launch intents; (2) Scraping `https://open.spotify.com/embed/playlist/<id>` HTML (`__NEXT_DATA__`) to bypass Spotify Web API `403`/`404` editorial playlist restrictions; (3) Third-party voice assistant + optional Autonomous DJ controlling Spotify playback via voice/AI tool calls without Spotify certification; (4) Missing Spotify visual brand attribution (`res` has zero Spotify logo assets) & indefinite persistence + AI/LLM prompt ingestion + derived metrics built over Spotify Web API content. |
| **ORANGE (Serious Compliance / Launch Constraint)** | **4** | (1) Central Development Mode **5-user allowlist cap** + **BYOC fragility** (2026 Spotify Developer rules require a Premium account to own Dev Mode apps and expose users to undocumented Client ID quota workarounds); (2) Commercial / Paid Pro tier interaction alongside Streaming SDA (`PUT /v1/me/player/play`) control; (3) Deep links omitting Spotify Content Linking parameters (`utm_campaign`, `android-app://<tunemind-package>` consistently); (4) Missing `30-day`/freshness TTL & disconnect purge on mirrored Spotify API content in Room + Supabase, plus unencrypted SharedPreferences / env-key fallback paths. |
| **YELLOW (Moderate / Technical Debt & Stale Code)** | **3** | (1) Stale documentation/interface references (`app_remote_connected`, comments claiming "Spotify App Remote") despite zero App Remote SDK; (2) Android Web API vs Backend Web API duplication; (3) Backend returning plaintext `refresh_token` back to mobile over HTTPS (`GET /api/v1/spotify/connection`). |
| **GREEN (Compliant / Sound Foundations)** | **4** | (1) **Zero usage of deprecated Spotify endpoints** (`/v1/audio-features`, `/v1/audio-analysis`, `/v1/recommendations` — 0 occurrences verified); (2) Strict **zero `client_secret`** PKCE `S256` OAuth flow & AES-256-GCM encrypted token storage baseline; (3) Independent passive Android `NotificationListenerService` / `MediaSession` observation (`MediaSessionObserver.kt`); (4) Clean MPE audio isolation (`AudioAcquisitionService.ts` uses Audius/Deezer/iTunes/YouTube, **never** decodes/streams/downloads Spotify DRM audio). |

---

## 2. Spotify Integration Architecture Discovered

TuneMind operates a **hybrid client + backend Spotify architecture** with **no Spotify native Android SDKs compiled in**:

* **No Spotify App Remote SDK / No Spotify Android Auth SDK:** Verified in `android/app/build.gradle.kts:151-204`. Neither `spotify-app-remote` nor `com.spotify.android:auth` is linked. Comments in `AgentSettingsStore.kt:13-14` and the legacy field `app_remote_connected?: boolean` in `ClaudeMusicReasoningProvider.ts:294` are stale artifacts; live playback uses Web API Connect and OS intents/MediaBrowser instead.
* **Custom OAuth PKCE Engine (`SpotifyPremiumConnectManager.kt`):** Generates a PKCE code verifier/challenge (`S256`), opens Chrome Custom Tabs / external browser to Spotify Accounts authorize endpoint with `REDIRECT_URI = "tunemind://spotify-callback"`, receives the callback in `AuthCallbackActivity.kt`, exchanges the code for access/refresh tokens with zero `client_secret`, persists credentials locally (`EncryptedSharedPreferences`, with fallback), and pushes the connection metadata + refresh token to Express (`POST /api/v1/spotify/connection`).
* **Central Client ID + Optional BYOC:** Default `BuildConfig.SPOTIFY_CLIENT_ID` is injected at build time (`android/app/build.gradle.kts:67, 107`, placeholder documented in `.env.example:2`). Users can override this in Settings (`SettingsScreen.kt:1275-1545`) by entering their own Spotify Developer Client ID (stored per-device in SharedPreferences).
* **Dual Web API Executors:**
  * **Android Client (`SpotifyPremiumConnectManager.kt`):** Executes `/v1/me`, `/v1/me/player`, `/v1/me/player/devices`, `/v1/me/player/play`, `/v1/me/player/pause`, next/prev/seek/shuffle/repeat/volume/transfer/queue, `/v1/search`, `/v1/me/tracks` (likes), `/v1/me/playlists`, `/v1/playlists/...`, `/v1/me/player/recently-played`, `/v1/me/top/tracks`, `/v1/me/top/artists`, plus HTML scraping fallback on `open.spotify.com/embed/playlist/...`.
  * **Express Backend (`SpotifyUserApiClient.ts`):** Refreshes user access tokens using stored `(client_id, refresh_token)` via `SpotifyConnectionStore.ts` (`user_spotify_connections` table in Supabase) and executes `/v1/search`, `/v1/me/player/...`, `/v1/me/tracks`, `/v1/me/playlists`, `/v1/playlists/{id}/items`, `/v1/me/player/recently-played`, `/v1/me/top/tracks`, `/v1/me/top/artists`, artist top tracks—gracefully handling `403`/`404` on editorial playlists without HTML scraping.
* **Multi-Tier Playback Router (`MusicPlayerAutoLauncher.kt`):** Routes playback across Connect API (`1S`), TuneMind open-catalog audio (`1A`), YouTube embed (`1C`), active OS `MediaSession` controls (`2`), and cold Android `Intent` launches (`4`, including `MEDIA_PLAY_FROM_SEARCH` and `ACTION_VIEW` with `spotify:track:...` / `open.spotify.com/...`).

---

## 3. Relevant File Inventory

| Component / Layer | Exact File Path | Lines Verified | Responsibility & Spotify Interaction |
| :--- | :--- | :--- | :--- |
| **Gradle & Config** | `android/app/build.gradle.kts` | `67, 107, 151-204` | Defines `BuildConfig.SPOTIFY_CLIENT_ID`; confirms **zero** Spotify App Remote or Spotify Auth SDK dependencies. |
| **Env Template** | `.env.example` | `2` | Documents `SPOTIFY_CLIENT_ID` configuration variable (no secrets exposed). |
| **Android Manifest** | `android/app/src/main/AndroidManifest.xml` | `104-120, 132-139` | Declares `<queries>` for `com.spotify.music`, `com.spotify.lite`, `MEDIA_PLAY_FROM_SEARCH`, `MediaBrowserService`, `MEDIA_BUTTON`; `AuthCallbackActivity` intent-filter for `tunemind://spotify-callback`; `TuneMindListenerService` (`NotificationListenerService`); permissions `REORDER_TASKS`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`. |
| **OAuth Callback** | `android/app/src/main/java/com/tunemind/app/data/ingestion/AuthCallbackActivity.kt` | `1-78` | Captures `tunemind://spotify-callback`, hands URI to `SpotifyPremiumConnectManager.handleCallbackUri`, and triggers immediate `SpotifyLibrarySyncEngine.syncAll(..., forceRefresh = true)`. |
| **Connect & Web API Core** | `android/app/src/main/java/com/tunemind/app/provider/SpotifyPremiumConnectManager.kt` | `168, 174-178, 258-259, 1573-1710, 2456-2543` | Core PKCE OAuth, BYOC Client ID storage, `EncryptedSharedPreferences` (+ plaintext fallback), Connect Web API playback & device wake, `MediaBrowserCompat` binding, `ACTION_MEDIA_BUTTON` dispatch, and `open.spotify.com/embed/playlist/...` HTML scraping. |
| **Playback Router** | `android/app/src/main/java/com/tunemind/app/provider/MusicPlayerAutoLauncher.kt` | `49-50, 806, 844, 882, 928-933, 985-989` | Multi-tier playback dispatcher (`1S` Connect, `1A` local open audio, `1C` YouTube embed, `2` warm MediaSession, `4` cold Intents). Injects `GOOGLE_ASSISTANT_REFERRER` (`com.google.android.googlequicksearchbox`) on Spotify fallback intents (`lines 806, 844, 928, 985`). |
| **Provider Adapter** | `android/app/src/main/java/com/tunemind/app/provider/SpotifyMusicProvider.kt` | `1-89` | Resolves track URIs (`spotify:track:...` or `open.spotify.com/search/...`) and delegates playback to `MusicPlayerAutoLauncher.launchWithAutoPlay`. |
| **Library Sync Engine** | `android/app/src/main/java/com/tunemind/app/data/ingestion/SpotifyLibrarySyncEngine.kt` | `184-254, 429-586` | Pulls Liked Songs, Playlists & Playlist Tracks, Recently Played (`sp_recent_...`), Top Tracks, and Top Artists from Spotify Web API; persists into Room DB and syncs via `SupabaseIntelligenceSyncManager` to backend Postgres. |
| **Manual Tap Entry** | `android/app/src/main/java/com/tunemind/app/MainActivity.kt` | `1445-1535` | `playAnyTrack` routes manual song card taps through `agentVoiceManager.playTrackImmediatelyWithVoice(...)`. |
| **Voice / DJ Manager** | `android/app/src/main/java/com/tunemind/app/domain/voice/AgentVoiceManager.kt` | `1638-1710` (+ token forwarding) | Sends `spotify_access_token` + `spotify_device_name` to backend AI; executes `playTrackImmediatelyWithVoice`; runs opt-in Autonomous DJ end-of-song monitor watching Spotify playback completion. |
| **Agent Voice Tools** | `android/app/src/main/java/com/tunemind/app/domain/voice/TuneMindVoiceTools.kt` | `835-916, 926-1060, 1103, 1165, 1381, 1410` | Voice/AI tool execution: `execControlPlayback` (pause/resume/next/prev/seek/volume/shuffle/repeat/transfer), `execPlayTrack`, `execPlaySpotifyContext`, `execPlayTrackSequence`, `execQueueSpotifyTrack`, `execSearchSpotifyCatalog`, `execGetSpotifyArtistTopTracks`, `execGetSpotifyAccountLibrary`, `execSetSpotifyTrackLike`. |
| **Agent Settings** | `android/app/src/main/java/com/tunemind/app/domain/voice/AgentSettingsStore.kt` | `13-14` (+ toggles) | Stores defaults: `_stayInTuneMindEnabled = true`, `_strictNoAppSwitchEnabled = false`, `_autonomousDjEnabled = false`. Contains stale App Remote docstring. |
| **Execution Engine** | `android/app/src/main/java/com/tunemind/app/domain/execution/TuneMindExecutionEngine.kt` | `710-860` | Executes backend `OsExecutionCommand` playback intents cleanly via `MusicPlayerAutoLauncher`. |
| **Settings UI & BYOC** | `android/app/src/main/java/com/tunemind/app/ui/screens/SettingsScreen.kt` | `510-860, 1275-1545` | 3-step BYOC setup modal (`showSpotifySetupSheet`), 1-Tap Connect (`Connect Spotify (Premium or Free)` at `line 1523`), Cold-Wake check, Auto-Return `SYSTEM_ALERT_WINDOW` toggle, `Spotify Free: Never Play 30s Previews` toggle, Notification Listener toggle. |
| **ViewModel Sync & Picks** | `android/app/src/main/java/com/tunemind/app/ui/TuneMindViewModel.kt` | Library/ForYou handlers | Handles 2-way Liked Songs sync (`saveTrackToCrossAppLiked`), library sync, playlist export, For You URI verification (`searchExactTrackUri`), `playRecommendation`, `playAiRecommendation`. |
| **Track Card UI & Assets** | `android/app/src/main/java/com/tunemind/app/ui/components/TuneMindTrackCard.kt` & `android/app/src/main/res` | `164-189` & `res/` scan | `TuneMindTrackCard` holds `spotifyUri` without Spotify logo badge/attribution UI; `res/` contains **zero** `*spotify*` drawable assets. |
| **OS Media Observer** | `android/app/src/main/java/com/tunemind/app/media/MediaSessionObserver.kt` | `1-100` | Passive Android `NotificationListenerService` + `MediaSessionManager` observation (`GenericMediaAdapter`). |
| **Open Catalog Resolver** | `android/app/src/main/java/com/tunemind/app/provider/UniversalTrackResolver.kt` | `1-120` | Resolves Audius/Deezer/iTunes/YouTube via `/api/v1/music/*` without Spotify credentials. |
| **Backend Spotify API** | `backend/src/api/v1/spotify.ts` | `1-127` | Authenticated endpoints to save, read (`line 47` returns decrypted `refresh_token`), or clear user's Spotify connection in Supabase. |
| **Backend Token Store** | `backend/src/domain/storage/SpotifyConnectionStore.ts` | `40-43, 58-73` | Encrypts/decrypts Spotify `refresh_token` using AES-256-GCM; falls back to `SUPABASE_SERVICE_ROLE_KEY`/`SUPABASE_JWT_SECRET` SHA-256 if `SPOTIFY_TOKEN_ENCRYPTION_KEY` env var is omitted. |
| **Backend Spotify Client** | `backend/src/domain/spotify/SpotifyUserApiClient.ts` | `1-687` (`506-517`) | Server-side Spotify Web API client (search, library, recently played, top tracks/artists, playback control); handles playlist `403`/`404` gracefully without scraping. |
| **Backend AI Reasoning** | `backend/src/domain/reasoning/ClaudeMusicReasoningProvider.ts` | `294, 2162-2320` | Feeds live Spotify tool outputs (`query_spotify_account`, `search_spotify_live`) directly into Claude/Gemini conversation tool loops. Contains legacy `app_remote_connected` interface field. |
| **Backend For You AI** | `backend/src/domain/recommendation/SelfLearningDiscoveryEngine.ts` | `1883-1895, 2112-2195, 2267-2272` | Builds Gemini/Claude For You prompts with taste anchors & exclusion lists blending Spotify `getRecentlyPlayed`/`getTopTracks`/`getSavedLikedTracks`, and verifies picks via `spotifyClient`. |
| **Backend Card Store & DB** | `backend/src/domain/storage/TrackCardStore.ts` & `supabase/schema.sql` | `5-90` & `520-570` | Persists `track_cards` (`spotify_uri`, `album_art_url`, `preview_url`, `recording_id`), `user_playlists`, `user_playlist_items`, and `user_spotify_connections`. |
| **Commercial Tiers** | `backend/src/api/v1/billing.ts` | `14-31` | Defines Free vs Paid Pro features (`TUNEMIND_BILLING_PLANS`). Free includes library/playlists & Premium in-TuneMind playback; Pro gates Pulse AI Voice Agent, 15-song For You drop, and Dopamine Vault insights. |
| **MPE Audio Service** | `backend/src/domain/mpe/AudioAcquisitionService.ts` | `1-100` | Acquires open/preview audio for MPE acoustic feature extraction from non-Spotify sources (no Spotify stream ripping/decoding). |

---

## 4. Actual UX & Playback Flows (Scenarios A–E)

### Scenario A: User Manually Selects a Song
1. **Selection:** User taps a song card in TuneMind (Home, Vault, Playlist, or For You).
2. **Routing (`MainActivity.kt:1445-1535`):** `playAnyTrack` invokes `agentVoiceManager.playTrackImmediatelyWithVoice(...)`.
3. **Identifier Passed:** If a valid `spotify:track:...` URI is missing or unverified, `TuneMindViewModel` (`searchExactTrackUri`) / `SpotifyMusicProvider.resolveTrack` resolves `spotify:track:<id>` or constructs `https://open.spotify.com/search/<encoded>`.
4. **Execution (`MusicPlayerAutoLauncher.kt`):**
   * **Tier 1S (Spotify Connect Web API):** If Spotify OAuth is connected and user has Spotify Premium (plus an active/wakeable Spotify Connect device), TuneMind sends `PUT /v1/me/player/play` with `uris: ["spotify:track:..."]`. Spotify plays inside the Spotify app/service **in the background**, and TuneMind **attempts to stay in the foreground** (`_stayInTuneMindEnabled = true`).
   * **Tier 1A / 1C (Open Audio / YouTube Embed):** If Connect playback is skipped or unavailable and non-Spotify audio is available (`1A` Audius/Deezer/iTunes preview unless disabled for Free previews, or `1C` YouTube Music embed), TuneMind plays those directly—**no Spotify playback occurs**.
   * **Tier 2 / 4 (Warm MediaSession / Cold Intent Handoff):** If Tier 1 does not handle playback, `SpotifyPremiumConnectManager.coldWakeSpotifySilently` attempts `MediaBrowserCompat` (`playFromUri`), warm `MediaSession` play, or `ACTION_MEDIA_BUTTON` dispatch; on cold handoff (`MusicPlayerAutoLauncher.kt:806, 844, 928-933, 985-989`), TuneMind launches `ACTION_VIEW` (`spotify:track:...`) or `MEDIA_PLAY_FROM_SEARCH` into `com.spotify.music`.
   * **Autoplay & Audio Ownership:** **Spotify owns 100% of Spotify audio playback.** TuneMind never decodes or streams Spotify audio bytes. On cold deep-link fallback, TuneMind injects `START_PLAYBACK=true`, `autostart=true`, `play=true`, and **`GOOGLE_ASSISTANT_REFERRER`** to coerce autoplay, and optionally auto-returns TuneMind to the foreground if the user toggled Auto-Return (`SYSTEM_ALERT_WINDOW`).

### Scenario B: Spotify Premium User
* **Mechanism Used:** **Spotify Web API (`PUT /v1/me/player/play`)** + **`MediaBrowserCompat` (`playFromUri`)** + **Android Intents fallback**. **NOT** Spotify App Remote SDK (absent from Gradle).
* **Foreground Behavior:** When Spotify Connect succeeds (device active or successfully woken via `coldWakeSpotifySilently`), **TuneMind stays in the foreground** (`_stayInTuneMindEnabled = true` in `AgentSettingsStore.kt`) while Spotify plays in the background. When forced to fall back to cold `ACTION_VIEW`, Spotify opens to the foreground unless Auto-Return (`SYSTEM_ALERT_WINDOW` / `REORDER_TASKS`) pulls TuneMind back.
* **No Spotify Audio Streaming/Decoding:** Confirmed TuneMind never touches Spotify's audio CDN or DRM stream.

### Scenario C: Spotify Free User
* **Web API Restriction Handling:** Spotify Web API playback endpoints (`PUT /v1/me/player/play`) return HTTP `403` (`PREMIUM_REQUIRED`) for Free accounts; TuneMind does not crash and falls back via `MusicPlayerAutoLauncher`.
* **Preview vs Deep Link:** `SettingsScreen.kt` exposes a toggle `"Spotify Free: Never Play 30s Previews"`. When open-catalog / preview playback is disabled or unavailable, TuneMind falls back to opening Spotify via Android deep link (`ACTION_VIEW` with `spotify:track:...` or `open.spotify.com/search/...`, or `MEDIA_PLAY_FROM_SEARCH`), where Spotify enforces Free-tier playback rules (shuffle/ads/manual tap depending on track & market).
* **BYOC Breakage for Free Users (Critical Operational Gap):** `SettingsScreen.kt:1523` explicitly advertises `"Connect Spotify (Premium or Free)"`. Under Spotify's **February/March 2026 Development Mode updates**, developer apps in Development Mode require the **developer app owner to hold an active Spotify Premium subscription**. Free users following TuneMind's BYOC setup guide to create their own Developer Client ID are blocked by Spotify from creating/authorizing a working Dev Mode Client ID.

### Scenario D: TuneMind AI Voice Agent
* **Actual Capabilities Confirmed in `TuneMindVoiceTools.kt`, `AgentVoiceManager.kt`, and `ClaudeMusicReasoningProvider.ts`:**
  1. **Recognises song & library voice requests** (via Vosk/Android STT -> Express `ClaudeMusicReasoningProvider` with `query_spotify_account` and `search_spotify_live`).
  2. **Searches Spotify live catalog (`search_spotify_live`, `execSearchSpotifyCatalog`) & reads user's library (`query_spotify_account`, `execGetSpotifyAccountLibrary`)** and resolves `spotify:track:...` URIs.
  3. **Automatically initiates Spotify playback (`execPlayTrack`, `execPlaySpotifyContext`, `execPlayTrackSequence`, `playTrackImmediatelyWithVoice`)** via Spotify Connect Web API / `MediaBrowserCompat` / intents.
  4. **Controls Spotify playback directly via voice (`execControlPlayback` in `TuneMindVoiceTools.kt:835-916`):** pause, resume, next, previous, `seek_to_ms`, `set_volume_percent`, `set_shuffle`, `set_repeat_mode`, `transfer_spotify_device`, `execQueueSpotifyTrack`, and `execSetSpotifyTrackLike`.
  5. **Autonomous DJ End-of-Song Monitor (`AgentVoiceManager.kt:1638-1710`):** Disabled by default (`_autonomousDjEnabled = false`), but when enabled, monitors Spotify playback completion (`TuneMindListenerService`), pauses Spotify's native autoplay, asks Claude for the next pick, and triggers playback automatically.

### Scenario E: Spotify Connection & BYOC
* **Hybrid Central + BYOC Model:** TuneMind reads a default `BuildConfig.SPOTIFY_CLIENT_ID` at build time, AND ships a prominent 3-step **"BYOC"** onboarding modal (`SettingsScreen.kt:1275-1545`, `showSpotifySetupSheet`) instructing end users to open `developer.spotify.com/dashboard`, create their own Spotify Developer app, add Redirect URI `tunemind://spotify-callback`, and paste their Client ID into TuneMind.
* **PKCE & No Client Secret:** Uses Authorization Code + PKCE (`S256`), `REDIRECT_URI = "tunemind://spotify-callback"`, **no `client_secret`**.
* **12 Requested OAuth Scopes (`SpotifyPremiumConnectManager.kt:174-178`):**
  `user-modify-playback-state`, `user-read-playback-state`, `user-read-currently-playing`, `user-library-modify`, `user-library-read`, `playlist-modify-public`, `playlist-modify-private`, `playlist-read-private`, `playlist-read-collaborative`, `user-read-private`, `user-top-read`, `user-read-recently-played`.
* **Token Storage & Security Findings:**
  * Android stores tokens in `EncryptedSharedPreferences` (AES-256-GCM), **but** `openEncryptedOrFallbackPrefs` (`SpotifyPremiumConnectManager.kt:258-259`) silently falls back to **unencrypted** `MODE_PRIVATE` `SharedPreferences` if Android KeyStore throws.
  * Express (`SpotifyConnectionStore.ts:58-73`) encrypts `(refresh_token)` using AES-256-GCM in Supabase `user_spotify_connections`, **but** lines `40-43` fall back to deriving the encryption key from `SUPABASE_SERVICE_ROLE_KEY` or `SUPABASE_JWT_SECRET` SHA-256 if `SPOTIFY_TOKEN_ENCRYPTION_KEY` is not explicitly configured.
  * `backend/src/api/v1/spotify.ts:47` returns the decrypted plaintext `refresh_token` over HTTPS to the authenticated user's mobile client (`GET /api/v1/spotify/connection`) to facilitate multi-device session restore.
* **Why Users Experience Connection Errors:**
  1. **Development Mode 5-User Allowlist Cap (2026 rules):** If using TuneMind's central `SPOTIFY_CLIENT_ID` in Development Mode, user #6+ gets `403` / `INVALID_CLIENT` / User Not Registered errors unless manually allowlisted (max 5 total users!).
  2. **2026 Premium Requirement on Dev Mode Apps:** Free users following BYOC instructions cannot use their own Dev Mode Client ID because Spotify now restricts Development Mode app ownership to Premium subscribers.
  3. **BYOC Copy-Paste Typos:** Users mistyping `tunemind://spotify-callback` or selecting wrong SDK checkboxes in the Spotify Dashboard trigger `INVALID_CLIENT: Invalid redirect URI`.
  4. **Scope Reduction / Extended Mode Review Rejection:** Requesting 12 aggressive write/read scopes (`user-modify-playback-state`, `playlist-modify-*`, `user-library-modify`) makes Extended Quota approval hard without formal commercial/design review.

---

## 5. Auth & BYOC Assessment

| Dimension | Finding | Risk / Operational Reality |
| :--- | :--- | :--- |
| **PKCE Implementation** | Code challenge `S256`, no `client_secret` in APK or DB | **Compliant** with Spotify's Mobile Authorization Code + PKCE specification. |
| **Central Client ID Scalability** | Subject to Spotify's **2026 Development Mode**: max **5 allowlisted users**, pooled quota, Premium owner required. Extended Quota Mode requires **250k MAU + registered business entity + compliance review**. | **Critical Distribution Blocker:** A single central Client ID in Development Mode cannot onboard the general public on Google Play (hard stop at user #5). |
| **BYOC Workaround** | `SettingsScreen.kt` guides users to register individual Developer apps and paste their Client ID (`line 1275-1545`). | **High Compliance & UX Risk (`ORANGE`):** (a) Terrible consumer onboarding friction; (b) **Broken for Free users** under Spotify's 2026 Premium-only Development Mode rule; (c) Directing commercial consumers to spin up individual Developer apps to circumvent Spotify's Extended Quota review risks enforcement under Developer Terms (Section II / anti-circumvention / unauthorized distribution). |
| **Storage Fallbacks** | `openEncryptedOrFallbackPrefs` (unencrypted Android fallback) & `SpotifyConnectionStore.ts:40-43` (JWT/Service-Role key fallback) & `spotify.ts:47` returning plaintext `refresh_token` | **Moderate Security Hardening Needed (`ORANGE`):** Fail closed if KeyStore/`SPOTIFY_TOKEN_ENCRYPTION_KEY` fails, and keep refresh tokens strictly server-side if backend proxies API calls (or only issue short-lived tokens). |

---

## 6. Spotify Data vs. TuneMind-Observed Data

A critical distinction must be drawn between **Spotify Web API / Spotify Platform Content** (strictly governed by Spotify Developer Terms & Policy) and **TuneMind's Independent Observations & Open-Catalog Analysis**:

| Data Element | Origin / Source | Code Location(s) | Storage & Persistence | Used in AI / Derived Metrics? | Policy Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Liked Songs, User Playlists, Playlist Items** | **Spotify Web API** (`/v1/me/tracks`, `/v1/me/playlists`, `/v1/playlists/{id}/items`) | `SpotifyLibrarySyncEngine.kt:184-254`, `SpotifyUserApiClient.ts` | Stored indefinitely in Room (`cross_app_track_library`, `tunemind_playlists`, `tunemind_playlist_tracks`) & Supabase (`track_cards`, `user_playlists`, `user_playlist_items`) | Yes — injected into `ClaudeMusicReasoningProvider.ts` (`query_spotify_account`) & `SelfLearningDiscoveryEngine.ts` exclusions | **High Risk (`RED`/`ORANGE`):** Indefinite storage without TTL/deletion on disconnect + AI prompt feed + derived user profiling. |
| **Editorial / Followed Playlist Tracklists** | **Scraped Spotify Embed HTML** (`https://open.spotify.com/embed/playlist/<id>` `__NEXT_DATA__`) | `SpotifyPremiumConnectManager.kt:2456-2543` | Synced into local playlists & track cards | Available to playback & library views | **CRITICAL VIOLATION (`RED`):** Bypasses Spotify Web API `403`/`404` restriction via HTML scraping. |
| **Recently Played (`sp_recent_...`), Top Tracks, Top Artists** | **Spotify Web API** (`/v1/me/player/recently-played`, `/v1/me/top/*`) | `SpotifyLibrarySyncEngine.kt:429-586`, `SpotifyUserApiClient.ts`, `SelfLearningDiscoveryEngine.ts:1883-1895` | Stored in Room `cross_app_play_log` & `universal_artist_profile_cache` + synced to backend | Yes — drives For You exclusion/anchors & Dopamine Vault play metrics + Claude `query_spotify_account` | **CRITICAL VIOLATION (`RED`):** Indefinite storage + combining Spotify API data into AI prompts & derived Vault metrics. |
| **Spotify Artwork URLs, `spotify:track:...` URIs, 30s `preview_url`** | **Spotify Web API** (+ Embed HTML `__NEXT_DATA__` fallback) | `SpotifyLibrarySyncEngine.kt`, `TrackCardStore.ts:5-90` | Persisted indefinitely in Room caches & Supabase `track_cards` | Rendered without Spotify logo attribution | **Violation (`RED`/`ORANGE`):** Missing Spotify branding attribution + indefinite caching without freshness purge. |
| **Active Playing Track, Artist, Duration, Position, Play/Skip Events** | **Android OS** (`NotificationListenerService` + `MediaSessionManager`) | `MediaSessionObserver.kt:1-100`, `TuneMindListenerService` | Room `cross_app_play_log` & Supabase `track_cards` / play events | Drives Dopamine Vault satiety & MPE metadata matching | **Generally Permitted (`GREEN`/`YELLOW`)** as **user's own device OS observation**—provided it is kept cleanly separated from Spotify Web API data and not labeled/redistributed as Spotify Platform Data. |
| **Acoustic Audio Analysis (MPE: BPM, key, energy, brightness, etc.)** | **Audius / Deezer / iTunes / YouTube open audio previews** | `AudioAcquisitionService.ts:1-100`, `UniversalTrackResolver.kt` | Backend MPE tables (`recording_mpe` / `audio_features`) | Yes — drives MPE matching & recommendations | **COMPLIANT (`GREEN`):** Uses zero Spotify audio streams, zero Spotify audio CDN, and zero deprecated Spotify `/audio-features`. |

---

## 7. Data-Flow & AI Processing Assessment

1. **No LLM Model Training Verified, But Direct AI Prompt Ingestion & Agentic Tool Loops Occur:**
   * TuneMind does **not** fine-tune or train neural weights on Spotify data.
   * **However**, `ClaudeMusicReasoningProvider.ts:2162-2320` directly feeds live Spotify Web API JSON (`query_spotify_account` -> top artists, top tracks, liked songs, playlists, recently played, playback state; `search_spotify_live` -> search tracks) into third-party LLMs (Anthropic Claude / Google Gemini) inside every conversational reasoning loop!
   * Similarly, `SelfLearningDiscoveryEngine.ts:1883-1895, 2112-2195, 2267-2272` mixes Spotify Web API `getRecentlyPlayed`, `getTopTracks`, and `getSavedLikedTracks` into the For You discovery exclusion/anchor context passed into Gemini/Claude prompts, and resolves Spotify URIs in `verifyWithCatalog`.
   * Spotify Developer Policy explicitly forbids: *"Do not use the Spotify Platform or any Spotify Content to train a machine learning or AI model **or otherwise ingest Spotify Content into a machine learning or AI model**."* Sending Spotify Web API payloads directly into third-party LLM prompts (`Claude` / `Gemini`) sits directly in the crosshairs of `"otherwise ingest Spotify Content into a machine learning or AI model"`.
2. **Derived Metrics & User Profiling:**
   * `SpotifyLibrarySyncEngine.kt` converts Spotify `recently-played` items (`sp_recent_...`) and `liked`/`top` tracks into `cross_app_play_log` / `track_cards` entries alongside TuneMind's Dopamine Vault satiety/freshness & play counts, while `TrackCardStore.ts` stores them indefinitely on Supabase. Spotify Policy prohibits analyzing Spotify Content or Services to create derived metrics, user profiles, or usage statistics outside permitted transient SDA operation.
3. **No Deprecated Audio Endpoints Used (`GREEN`):**
   * Verified `0` references to `/v1/audio-features`, `/v1/audio-analysis`, or `/v1/recommendations` anywhere in `android/app/src` or `backend/src`.

---

## 8. Official Policy Verification (Live Citations)

All findings are evaluated against Spotify's current published documentation and policies:

| Official Spotify Document | Canonical URL | Key Governing Clauses Verified |
| :--- | :--- | :--- |
| **Spotify Developer Policy** | `https://developer.spotify.com/policy` | **AI/ML Ban:** Prohibits training or *"otherwise ingest[ing] Spotify Content into a machine learning or AI model"* and creating derived metrics/user profiles/usage stats. **Voice-Control Ban:** Section III explicitly prohibits *"a voice-enabled SDA that enables a user to control Spotify with their voice, or any kind of voice assistant that provides voice-control functionality"* (even when voice is converted to LLM text/tool calls). **Streaming & Commercial Rules:** Streaming sound recordings is strictly limited to Spotify Premium subscribers; commercial monetization (selling access, subscriptions, ads tied to Streaming SDAs) is heavily restricted. |
| **Spotify Developer Terms** | `https://developer.spotify.com/terms` | **Section IV (Storing & Local Caching):** Prohibits aggregating or creating databases/compilations of Spotify Content; mandates keeping displayed data fresh, deleting stale content, and **never storing Spotify Content indefinitely**. Local caching limited strictly to temporary metadata/artwork caching or Premium conditional offline downloads. Prohibits scraping/circumventing platform access controls & reverse engineering. **Section V:** Data Protection Appendix timelines/deletion upon user disconnect. |
| **Quota Modes & 2026 Dev Mode Updates** | `https://developer.spotify.com/documentation/web-api/concepts/quota-modes` | **Development Mode (Updated Feb/Mar/Jul 2026):** Limited to **5 allowlisted users**, 25 client IDs per developer account, pooled quota, **requires active Premium subscription** on developer account, and restricts several Web API endpoints (e.g., editorial playlist restrictions). **Extended Quota Mode:** Requires commercial entity, **250k MAU** threshold, and formal policy/design approval. |
| **Android Content Linking** | `https://developer.spotify.com/documentation/content-linking` | Recommends opening tracks/context via `ACTION_VIEW` (`https://open.spotify.com/...` or `spotify:...`), setting `Intent.EXTRA_REFERRER` to **your own app's package** (`android-app://<your-package>`), and appending `utm_campaign` / `utm_source` parameters for attribution—not impersonating Google Assistant. |
| **Design & Branding Guidelines** | `https://developer.spotify.com/documentation/design` | Any integration displaying Spotify metadata or triggering Spotify playback must display the **official Spotify logo** (full logo preferred; icon only where space-constrained), preserve unmodified/uncropped rounded album artwork without overlaying text/controls/own branding, and follow color (`#1ED760`) & clear-space rules. |

---

## 9. Classified Findings Matrix

### RED — Critical Policy Violations / Must Fix Before Launch

#### Finding `RED-01`: Spoofed Google Assistant Package Referrer (`GOOGLE_ASSISTANT_REFERRER`)
* **Finding ID:** `RED-01`
* **Classification:** `RED` (Critical — Confirmed Violation)
* **Exact Location:** `android/app/src/main/java/com/tunemind/app/provider/MusicPlayerAutoLauncher.kt:49-50, 806, 844, 928-933, 985-989` (contrasting clean attribution at `line 882`)
* **Actual Behavior:** Declares `GOOGLE_ASSISTANT_REFERRER = "android-app://com.google.android.googlequicksearchbox/https/www.google.com"` and injects it via `Intent.EXTRA_REFERRER` alongside `START_PLAYBACK=true`, `autostart=true`, and `play=true` on fallback `MEDIA_PLAY_FROM_SEARCH` and `ACTION_VIEW` intents targeting `com.spotify.music` so Spotify treats the launch as coming from Google Assistant and auto-plays.
* **Official Spotify Policy / Terms:** Spotify Developer Terms (prohibition on misrepresentation, unauthorized automation, and circumventing platform restrictions) & Spotify Android Content Linking (`developer.spotify.com/documentation/content-linking`), which specifies passing `android-app://${context.packageName}` as `EXTRA_REFERRER` and `utm_campaign`.
* **Applicability & Status:** Directly applicable; **Confirmed** in source code.
* **Impact:** High risk of Spotify app ban, Google Play Store policy scrutiny (package impersonation / deceptive behavior), and immediate Extended Quota rejection.
* **Pre-Launch Action Required:** **YES (Immediate Mandatory Removal).** Replace all occurrences of `GOOGLE_ASSISTANT_REFERRER` with `"android-app://${context.packageName}"` (matching `line 882`) and remove deceptive autoplay coercion extras on cold handoff intents.

#### Finding `RED-02`: HTML Scraping of `open.spotify.com/embed/playlist` (`__NEXT_DATA__`)
* **Finding ID:** `RED-02`
* **Classification:** `RED` (Critical — Confirmed Violation)
* **Exact Location:** `android/app/src/main/java/com/tunemind/app/provider/SpotifyPremiumConnectManager.kt:2456-2543` (`fetchPlaylistTracksFromPublicEmbed`; contrast `backend/src/domain/spotify/SpotifyUserApiClient.ts:506-517` which cleanly accepts `403`/`404`)
* **Actual Behavior:** When Spotify's Web API returns `403`/`404` for restricted/editorial playlists, Android sends an HTTP request with a spoofed Chrome `User-Agent` to `https://open.spotify.com/embed/playlist/$cleanId`, regex-parses `<script id="__NEXT_DATA__">`, and extracts `trackList` metadata (`title`, `uri`, `subtitle`, `duration`, `audioPreview.url`).
* **Official Spotify Policy / Terms:** Spotify Developer Terms (prohibition against scraping, crawling, extracting data outside approved APIs, or circumventing technical limitations/HTTP `403`/`404` blocks).
* **Applicability & Status:** Directly applicable; **Confirmed** in source code.
* **Impact:** Textbook Terms of Service breach resulting in API credential revocation or legal/DMCA escalation; also brittle against embed HTML changes.
* **Pre-Launch Action Required:** **YES (Immediate Mandatory Removal).** Delete `fetchPlaylistTracksFromPublicEmbed` and mirror `SpotifyUserApiClient.ts:506-517`'s graceful handling of restricted playlists.

#### Finding `RED-03`: Uncertified Voice Assistant Controlling Spotify Playback (+ Voice-to-LLM Tool Execution & Autonomous DJ)
* **Finding ID:** `RED-03`
* **Classification:** `RED` (Critical — Confirmed Policy Conflict)
* **Exact Location:** `android/app/src/main/java/com/tunemind/app/domain/voice/TuneMindVoiceTools.kt:835-916` (`execControlPlayback`), `926-1060` (`execPlayTrack`), `1103` (`execPlaySpotifyContext`), `1165` (`execPlayTrackSequence`), `1381` (`execQueueSpotifyTrack`), `1410` (`execSearchSpotifyCatalog`); `AgentVoiceManager.kt:1638-1710`; `backend/src/domain/reasoning/ClaudeMusicReasoningProvider.ts:2162-2320`
* **Actual Behavior:** TuneMind's Pulse AI voice agent accepts spoken commands, resolves tracks via Claude/Gemini tool loops (`search_spotify_live`, `query_spotify_account`), starts playback (`PUT /v1/me/player/play` / `MediaBrowserCompat`), pauses, skips, seeks, sets volume, shuffles, repeats, queues, transfers Connect devices, and (when Autonomous DJ is enabled) pauses Spotify autoplay at song end to play the next AI pick.
* **Official Spotify Policy / Terms:** Spotify Developer Policy Section III explicitly bans creating *"a voice-enabled SDA that enables a user to control Spotify with their voice, or any kind of voice assistant that provides voice-control functionality"* without Spotify certification (covering voice-to-text LLM tool calling).
* **Applicability & Status:** Directly applicable to Spotify Web API / Spotify playback control triggered via voice; **Confirmed** in source code. (Voice control over **TuneMind's own non-Spotify open audio player (`1A`/`1C`)** is outside Spotify's policy scope!)
* **Impact:** Automatic disqualification from Extended Quota review and immediate developer suspension if enforced.
* **Pre-Launch Action Required:** **YES (Pre-Launch Architectural Separation Needed).** Disable voice-triggered Spotify Web API playback control (`PUT /v1/me/player/*`) unless formally certified by Spotify; restrict voice-agent automatic playback & DJ transport controls to non-Spotify players or manual deep-link card suggestions where the user taps Play.

#### Finding `RED-04`: LLM Prompt Ingestion of Spotify Content + Indefinite DB Storage + Derived Metrics + Zero Spotify Branding Assets
* **Finding ID:** `RED-04`
* **Classification:** `RED` (Critical — Confirmed Composite Policy Violation)
* **Exact Location:**
  * AI Ingestion: `backend/src/domain/reasoning/ClaudeMusicReasoningProvider.ts:2162-2320` (`query_spotify_account`, `search_spotify_live`); `backend/src/domain/recommendation/SelfLearningDiscoveryEngine.ts:1883-1895, 2112-2195, 2267-2272`
  * Indefinite Storage: `android/app/src/main/java/com/tunemind/app/data/ingestion/SpotifyLibrarySyncEngine.kt:184-254, 429-586`; `backend/src/domain/storage/TrackCardStore.ts:5-90` (`track_cards`, `user_playlists`, `user_playlist_items`, `supabase/schema.sql:520-570`)
  * Missing Branding Assets: `android/app/src/main/res` (`0` Spotify logo files); `android/app/src/main/java/com/tunemind/app/ui/components/TuneMindTrackCard.kt:164-189`
* **Actual Behavior:** (a) Feeds raw Spotify Web API payloads directly into third-party Claude/Gemini prompts; (b) permanently mirrors Spotify liked songs, playlists, recently played (`sp_recent_...`), top tracks, top artists, and artwork in Room and Postgres with no expiry TTL or disconnect purge; (c) combines Spotify API plays with TuneMind Dopamine Vault metrics; (d) displays Spotify-sourced tracks/cards without the official Spotify logo.
* **Official Spotify Policy / Terms:** Developer Policy AI/ML ban (*"otherwise ingest Spotify Content into a machine learning or AI model"*), ban on derived metrics/user profiling, Developer Terms Section IV (no indefinite storage / no compilations), and Design & Branding Guidelines (`developer.spotify.com/documentation/design`).
* **Applicability & Status:** Directly applicable to Spotify Web API-derived records; **Confirmed** in source code. (Contrast: Passive `MediaSessionObserver.kt` device listening records + non-Spotify open catalog metadata are NOT Spotify Web API Content.)
* **Impact:** Major Terms breach (especially feeding Spotify Web API outputs to Claude/Gemini and storing permanent user-library mirrors in Supabase without TTL/cleanup) + Trademark/Brand Guidelines non-compliance.
* **Pre-Launch Action Required:** **YES.** (1) Stop feeding Spotify Web API outputs (`query_spotify_account`, `search_spotify_live`, `getRecentlyPlayed`/`getTopTracks`) into Gemini/Claude prompts—drive AI reasoning strictly from TuneMind's OS-observed history + open catalog; (2) Add cache TTL/refresh and full wipe of Spotify Web API data on disconnect; (3) Integrate official Spotify logo attribution assets per Design Guidelines wherever Spotify metadata or links appear.

---

### ORANGE — High-Risk Launch Blockers & Security Hardening Gaps

#### Finding `ORANGE-01`: Development Mode 5-User Cap & Unapproved BYOC Distribution Model
* **Finding ID:** `ORANGE-01`
* **Classification:** `ORANGE` (High Operational & Policy Risk — Confirmed)
* **Exact Location:** `android/app/build.gradle.kts:67, 107`; `android/app/src/main/java/com/tunemind/app/ui/screens/SettingsScreen.kt:510-860, 1275-1545` (`showSpotifySetupSheet`, `line 1523` `"Connect Spotify (Premium or Free)"`)
* **Actual Behavior:** Central `SPOTIFY_CLIENT_ID` uses Spotify Development Mode (capped at **5 allowlisted users** under 2026 rules). To scale without Extended Quota approval, Settings guides consumers step-by-step to open `developer.spotify.com/dashboard`, create personal Developer apps, register `tunemind://spotify-callback`, and paste their Client ID (`BYOC`).
* **Official Spotify Policy / Terms:** `developer.spotify.com/documentation/web-api/concepts/quota-modes` (Feb/Mar/Jul 2026 rules: 5-user limit, **developer must hold Spotify Premium**, 250k MAU + business requirement for Extended Quota) & Developer Terms against circumventing quota limits.
* **Applicability & Status:** **Confirmed.** Breaks `"Premium or Free"` promise (`SettingsScreen.kt:1523`) immediately for Free users trying BYOC in 2026, creates severe consumer friction, and risks being flagged as quota-bypass distribution.
* **Impact:** Cannot onboard general public users smoothly via Spotify Web API at launch.
* **Pre-Launch Action Required:** **YES.** Do **not** rely on consumer BYOC as a Play Store growth hack. Keep optional advanced/power-user BYOC only if clearly labeled/scoped or pursue formal Spotify partnership/Extended Quota while centering public launch around **MediaSession observation + Open Catalog + clean Spotify Content Linking (`ACTION_VIEW`)**.

#### Finding `ORANGE-02`: Commercial Pro Subscription Gating Alongside Streaming SDA Controls
* **Finding ID:** `ORANGE-02`
* **Classification:** `ORANGE` (High Policy Ambiguity / Risk — Confirmed)
* **Exact Location:** `backend/src/api/v1/billing.ts:14-31` (`TUNEMIND_BILLING_PLANS`) + `SpotifyPremiumConnectManager.kt` (`PUT /v1/me/player/play`)
* **Actual Behavior:** TuneMind Free allows Spotify library sync and in-TuneMind Connect playback (`PUT /v1/me/player/play` for Premium), while TuneMind Pro (`paid subscription`) unlocks the Pulse AI Voice Agent, 15-song For You drop, and Dopamine Vault analytics—which leverage connected Spotify data and trigger Spotify playback.
* **Official Spotify Policy / Terms:** Spotify Developer Policy restricts commercial monetization of Streaming SDAs (cannot sell a Streaming SDA or monetize features built primarily on Spotify Content/control without commercial license/approval).
* **Applicability & Status:** Partially mitigated because Free tier includes basic playback, **but** paid features (Voice Agent controlling Spotify, For You verified with Spotify URIs, Vault using `sp_recent_...`) tie paid subscriptions directly to Spotify platform interactions. **Needs careful decoupling or Spotify commercial approval.**
* **Pre-Launch Action Required:** **YES.** Decouple Pro tier deliverables cleanly from Spotify Web API features (Pro should exclusively monetize TuneMind's independent MPE acoustic intelligence, Dopamine Vault from OS `MediaSession` telemetry, and Open Catalog playback).

#### Finding `ORANGE-03`: Incomplete Content Linking Attribution & Unsolicited Silent OS Wake Mechanisms
* **Finding ID:** `ORANGE-03`
* **Classification:** `ORANGE` (High Technical & Policy Friction — Confirmed)
* **Exact Location:** `MusicPlayerAutoLauncher.kt:806, 844, 928, 985` (missing `utm_campaign`); `SpotifyPremiumConnectManager.kt:1573-1710` (`coldWakeSpotifySilently` via `MediaBrowserCompat` + targeted `ACTION_MEDIA_BUTTON` broadcasts); `AndroidManifest.xml` (`SYSTEM_ALERT_WINDOW`, `REORDER_TASKS`)
* **Actual Behavior:** Uses hidden `MediaBrowserCompat.connect` (`playFromUri`), synthetic `ACTION_MEDIA_BUTTON` events, and optional `SYSTEM_ALERT_WINDOW` overlays to wake Spotify silently without leaving TuneMind; deep links omit `utm_campaign` / `utm_source`.
* **Official Spotify Policy / Terms:** Content Linking documentation (`developer.spotify.com/documentation/content-linking`) expects clean `ACTION_VIEW` with `utm_campaign` + own package `EXTRA_REFERRER`; Android Play Store (`SYSTEM_ALERT_WINDOW`) + Spotify anti-automation scrutiny increases when hijacking `MediaBrowserService` / forcing task reordering.
* **Pre-Launch Action Required:** Add standard `utm_campaign=tunemind` to `open.spotify.com` links, fix `EXTRA_REFERRER`, and ensure cold wakes rely only on official playback handoffs or explicit user-approved OS media controls without deceptive task hijacking.

#### Finding `ORANGE-04`: Credential & Encryption Fallback Weaknesses
* **Finding ID:** `ORANGE-04`
* **Classification:** `ORANGE` (Security Hardening Needed — Confirmed)
* **Exact Location:** `SpotifyPremiumConnectManager.kt:258-259` (`openEncryptedOrFallbackPrefs`); `SpotifyConnectionStore.ts:40-43` (encryption key derivation fallback); `backend/src/api/v1/spotify.ts:47` (returns plaintext `refresh_token` in JSON response)
* **Actual Behavior:** Android silently falls back to unencrypted `MODE_PRIVATE` SharedPreferences if `EncryptedSharedPreferences` fails; Express falls back to deriving the AES-256-GCM key from `SUPABASE_SERVICE_ROLE_KEY` or `SUPABASE_JWT_SECRET` if `SPOTIFY_TOKEN_ENCRYPTION_KEY` is unset; `GET /api/v1/spotify/connection` sends the decrypted `refresh_token` back to the client over HTTPS.
* **Official Spotify Policy / Terms:** Developer Terms Security & Data Protection requirements (industry-standard protection of tokens).
* **Pre-Launch Action Required:** Require `SPOTIFY_TOKEN_ENCRYPTION_KEY` strictly in production (fail startup if missing), remove plaintext SharedPreferences fallback (prompt re-auth on KeyStore error), and avoid shipping `refresh_token` in API responses if unnecessary.

---

### YELLOW — Moderate Technical Debt & Cleanup Items

#### Finding `YELLOW-01`: Stale "Spotify App Remote" References in Comments & Payload Schema
* **Location:** `ClaudeMusicReasoningProvider.ts:294` (`app_remote_connected?: boolean`), `AgentSettingsStore.kt:13-14`
* **Behavior:** Comments and a payload flag mention "Spotify App Remote", whereas no App Remote SDK exists in `build.gradle.kts`.
* **Action:** Clean up stale terminology so internal docs, support answers, and future engineers are not misled.

#### Finding `YELLOW-02`: Duplicate Spotify Web API Clients Across Android & Backend
* **Location:** `SpotifyPremiumConnectManager.kt` vs `SpotifyUserApiClient.ts`
* **Behavior:** Search, library fetch, playlists, and playback calls are implemented twice (Kotlin + TypeScript), increasing divergence (e.g., Android added embed scraping while Backend handled 403 cleanly).
* **Action:** Consolidate compliant Web API calls cleanly or keep consistent behavior across both layers.

#### Finding `YELLOW-03`: Aggressive 12-Scope Request Upfront
* **Location:** `SpotifyPremiumConnectManager.kt:174-178`
* **Behavior:** Requests all read + write library/playlist/playback scopes immediately on first connect (`playlist-modify-*`, `user-library-modify`, `user-modify-playback-state`, `user-top-read`, `user-read-recently-played`).
* **Action:** Scope down to strictly minimal scopes needed for compliant features (improves user trust and Spotify review odds).

---

### GREEN — Confirmed Compliant Strengths

#### Finding `GREEN-01`: Zero Use of Deprecated Spotify Endpoints
* **Location:** Verified `0` matches across `android/app/src` and `backend/src` for `audio-features`, `audio-analysis`, and `v1/recommendations`.
* **Compliance:** Completely avoids Spotify's Nov 2024 / 2025 deprecated & restricted endpoints.

#### Finding `GREEN-02`: Clean PKCE `S256` OAuth & Zero Embedded Client Secret
* **Location:** `SpotifyPremiumConnectManager.kt` (`S256`, no `client_secret`), `android/app/build.gradle.kts`, `.env.example`.
* **Compliance:** Follows OAuth 2.0 Authorization Code with PKCE best practices for native mobile apps.

#### Finding `GREEN-03`: Independent Passive Android OS `MediaSession` Telemetry (`MediaSessionObserver.kt`)
* **Location:** `android/app/src/main/java/com/tunemind/app/media/MediaSessionObserver.kt:1-100`, `AndroidManifest.xml:132-139`
* **Compliance:** Observes playback events exposed by Android OS (`NotificationListenerService` + `MediaSessionManager`) across **all** user media apps with user permission—not reliant on Spotify Web API data when decoupled properly.

#### Finding `GREEN-04`: Clean MPE Audio Isolation (Zero Spotify Audio Extraction/Decoding)
* **Location:** `backend/src/domain/mpe/AudioAcquisitionService.ts:1-100`, `UniversalTrackResolver.kt`
* **Compliance:** Musical Perception Engine (MPE) acquires acoustic audio exclusively from open/preview catalogs (Audius, Deezer, iTunes, YouTube)—**never** downloads, rips, caches, or decodes Spotify DRM audio streams.

---

## 10. Direct Launch-Readiness Answers (All 10 Questions)

1. **Does TuneMind use Spotify App Remote SDK?**
   **No.** Confirmed zero `spotify-app-remote` dependency in `android/app/build.gradle.kts:151-204`. Playback uses Spotify Web API Connect (`PUT /v1/me/player/play`), `MediaBrowserCompat`, and Android intents (`ACTION_VIEW`, `MEDIA_PLAY_FROM_SEARCH`).
2. **Does TuneMind use only Spotify Web API, deep links, or a hybrid?**
   **Hybrid:** Web API (`Connect` + catalog/library/recently-played/top), plus `MediaBrowserCompat` + `ACTION_MEDIA_BUTTON` + Android `ACTION_VIEW` / `MEDIA_PLAY_FROM_SEARCH` intents + embed HTML scraping (`__NEXT_DATA__`).
3. **Does TuneMind depend on Spotify's deprecated audio-features/audio-analysis/recommendations endpoints?**
   **No (`0` occurrences found).** MPE and For You operate independently of those endpoints.
4. **Can TuneMind launch publicly with one central `SPOTIFY_CLIENT_ID` without Extended Quota approval?**
   **No.** Under Spotify's current Development Mode rules, one central Client ID is hard-capped at **5 allowlisted Spotify users**. Public multi-user distribution of Spotify Web API OAuth requires **Extended Quota Mode** (250k MAU + business approval—blocked for indie pre-launch).
5. **Is the current BYOC flow compliant, reliable, and suitable for non-technical Play Store users?**
   **No (`ORANGE-01`).** It has high UX friction, **breaks for Spotify Free users** under 2026 Dev Mode Premium-owner rules (contradicting `SettingsScreen.kt:1523`), and risks Spotify enforcement as a quota-bypass workaround.
6. **Does the voice agent violate Spotify's voice-control / assistant rules?**
   **Yes (`RED-03`).** `TuneMindVoiceTools.kt` and `AgentVoiceManager.kt` let voice commands trigger Spotify Web API search, playback initiation, pause/resume/skip/seek/volume/shuffle/repeat/transfer, and Autonomous DJ interruptions—which Spotify Developer Policy Section III explicitly prohibits without certification.
7. **Does TuneMind use Spotify data to train, prompt, or build AI recommendations?**
   **Yes for AI prompting & derived exclusions (`RED-04`); No for neural weight training.** `ClaudeMusicReasoningProvider.ts:2162-2320` injects live Spotify Web API tool JSON into Claude/Gemini prompts, and `SelfLearningDiscoveryEngine.ts:1883-1895, 2112-2195` blends Spotify `recently-played`/`top-tracks`/`liked` data into Gemini/Claude For You prompts.
8. **Does TuneMind properly distinguish Spotify-sourced data from TuneMind-observed `MediaSession` listening data?**
   **Partially, then conflates them (`SpotifyLibrarySyncEngine.kt` + `TrackCardStore.ts`).** While `MediaSessionObserver.kt` cleanly collects independent OS telemetry, `SpotifyLibrarySyncEngine` imports Spotify Web API `recently-played` (`sp_recent_...`), `top_tracks`, `liked_songs`, and `playlists` directly into the **same** `cross_app_play_log`, `cross_app_track_library`, and Supabase `track_cards` tables without source-lifecycle TTL separation.
9. **Does TuneMind display required Spotify attribution/branding & link properly?**
   **No (`RED-04`, `ORANGE-03`).** `android/app/src/main/res` contains **zero** Spotify logo drawables; `TuneMindTrackCard.kt` lacks Spotify logo attribution; deep links omit `utm_campaign` and mostly use `GOOGLE_ASSISTANT_REFERRER` (`RED-01`).
10. **Are there any critical (`RED`) issues that must be resolved before launch?**
    **Yes — 4 `RED` blockers:** (`RED-01`) Spoofed Google Assistant referrer; (`RED-02`) Embed HTML scraping; (`RED-03`) Uncertified voice control of Spotify playback; (`RED-04`) LLM prompt ingestion + indefinite DB mirroring + derived profiling of Spotify Web API data + missing Spotify branding assets.

---

## 11. Prioritized Action Plan (Preserving TuneMind's Core Magic)

TuneMind's strongest differentiators—**cross-app listening memory (`MediaSessionObserver`)**, **MPE acoustic perception (`AudioAcquisitionService`)**, **Dopamine Vault**, **For You discovery**, and **Pulse AI voice DJ over open audio (`1A`/`1C`)**—do **not** require violating Spotify's Developer Policy.

### Priority 1 — Immediate Blockers (Mandatory Pre-Launch Cleanup)
1. **Delete `GOOGLE_ASSISTANT_REFERRER`** in `MusicPlayerAutoLauncher.kt:49-50, 806, 844, 928, 985`; pass `"android-app://${context.packageName}"` via `EXTRA_REFERRER` and add `utm_campaign=tunemind` on `https://open.spotify.com/...` deep links.
2. **Delete `fetchPlaylistTracksFromPublicEmbed`** (`SpotifyPremiumConnectManager.kt:2456-2543`) so restricted editorial playlists fail gracefully (`403`/`404`) exactly like `SpotifyUserApiClient.ts:506-517`.
3. **Hard-gate Voice Agent & Autonomous DJ away from Spotify Web API playback control:** When audio plays via TuneMind's non-Spotify open catalog (`1A`/`1C`), Pulse AI Voice Agent & Autonomous DJ keep 100% full voice control; for Spotify tracks triggered via voice, return a visual card + clean Spotify Content Linking button (`Open in Spotify`) instead of silently invoking `PUT /v1/me/player/*` via voice/AI.

### Priority 2 — Data Boundary, AI Hygiene & Launch Architecture
4. **Decouple AI Prompts & Permanent DB from Spotify Web API:**
   * Do **not** feed Spotify Web API tool outputs (`query_spotify_account`, `search_spotify_live`, `getRecentlyPlayed`) into Claude/Gemini prompts or Dopamine Vault metrics.
   * Power **For You**, **Dopamine Vault**, **Pulse AI**, and **Universal Song Identity Cards** primarily from **(a) User-approved OS `MediaSession` telemetry (`MediaSessionObserver`)** + **(b) TuneMind's MPE & Open Catalog (`Audius`/`Deezer`/`iTunes`/`YouTube`)**.
   * Tag any ephemeral Spotify Web API display cache with a strict short TTL + instant purge upon user disconnect.
5. **Rethink Public Spotify Connection UX (Avoid BYOC Play Store Trap):**
   * For general Play Store launch, **do not force consumers to create Developer Dashboard accounts (BYOC)**—especially since Spotify Free users are blocked under 2026 Dev Mode rules. Use **Passive `MediaSession` Tracking + Clean Spotify Content Linking (`ACTION_VIEW`) + Open-Catalog In-App Playback** as the rock-solid zero-friction default for every user, while applying formally for Spotify Extended Quota / Partner integration only if Web API sync is needed long-term.

### Priority 3 — Branding, Commercial Isolation & Security Hardening
6. **Add Official Spotify Attribution Assets (`developer.spotify.com/documentation/design`):** Render the official full Spotify logo badge on cards/links containing Spotify metadata or opening Spotify, and enforce uncropped rounded artwork with zero overlays.
7. **Ensure Pro Subscription Value is 100% Independent of Spotify SDA:** Frame Pro clearly around TuneMind MPE intelligence, Dopamine Vault analytics (powered by OS `MediaSession`), and Pulse AI over open audio.
8. **Harden Token Storage:** Require `SPOTIFY_TOKEN_ENCRYPTION_KEY` strictly in Express (`SpotifyConnectionStore.ts`), remove plaintext SharedPreferences fallback (`SpotifyPremiumConnectManager.kt:258-259`), and stop returning raw `refresh_token` strings to mobile if not strictly required.

### Priority 4 — Cleanup & Housekeeping
9. Remove stale `app_remote_connected` / "Spotify App Remote" references (`ClaudeMusicReasoningProvider.ts:294`, `AgentSettingsStore.kt:13-14`).
10. Trim OAuth scopes down to only actively compliant, necessary scopes if keeping any optional Web API integration.

---

## 12. Unanswered Questions for Spotify Developer Support / Partnerships

If TuneMind decides to keep a deeper connected Spotify integration post-launch, formally clarify these items with Spotify Partnerships / Policy Review before submitting an Extended Quota application:

1. **AI Personal Music Intelligence Boundary:** Under what commercial/partner licensing, if any, may a third-party personal wellness/music app reference user-owned Spotify playlist names in conversational UX without violating the *"ingest Spotify Content into a machine learning or AI model"* clause?
2. **Pre-250k MAU Quota Access Path:** Given the 2026 Development Mode 5-user limit and the 250k MAU Extended Quota threshold, what partner program or commercial tier allows a new legitimate Android music-intelligence startup to onboard >5 beta/launch users onto Web API Connect/read scopes?
3. **Voice-to-Card Navigation (Without Playback Auto-Trigger):** Does using voice solely to open a Spotify track card inside TuneMind—requiring a **manual user tap** on an official "Listen on Spotify" deep-link button (no Web API `play` call, no autoplay extras)—comply with Section III Voice-Control rules?
