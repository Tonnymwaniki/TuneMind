# Native client boundary

Decision at 2c7cdb8 with local edits present. SwiftUI on iOS 17+ uses system navigation, Dynamic Type, Keychain, protected files, MusicKit and StoreKit 2. Android's app/build.gradle.kts is a single Android Compose application using Room/KSP and platform services. Kotlin domain engines offer reference algorithms but no independent multiplatform target or iOS tests. KMP would require extracting those dependencies and introducing Gradle/native tooling. Compose Multiplatform adds UI migration without solving media access. Neither justifies touching the live app.

## Dependency map before implementation

* No Android build dependency. Copy launcher artwork once from android/app/src/main/res/drawable-nodpi/ic_launcher_full_art.png. Reference ui/theme/Color.kt and Type.kt for obsidian, amber and bold system titles.
* Match data/auth/TuneMindAuthSessionManager.kt email and refresh grants against Supabase Auth. Only public client configuration belongs in the bundle. Use backend/src/middleware/authMiddleware.ts bearer identity, never a caller-selected owner.
* backend/src/app.ts mounts api/v1/events.ts. domain/events/ListeningObservationStorage.ts serializes payload_json as a string. backend/supabase/migrations/012_listening_observations.sql owns uniqueness and deletion. Read bounded pages, reject foreign owners, normalize only music fields. No upload of manual records. Development analytics/timeline is unsuitable for production.
* api/v1/account.ts, billing.ts, universalLinks.ts and musicGraph/run.ts define account deletion, plan, link and chat boundaries. Server owns entitlement, AI quotas and public links. Never use a server key. No database, auth or route changes.
* Keep manual history and rest timers on device. Separate account cache from guest state. Replace a cloud snapshot only after successful pagination. No polling, analytics SDK, or background entitlement. No implicit uploads to AI or link services.
