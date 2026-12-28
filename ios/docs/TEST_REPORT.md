# Test evidence

Windows host, PowerShell, Node 24, Java 21, Python 3.12. Branch feature/tunemind-ios based on 2c7cdb8 with pre-existing unstaged and untracked Android/backend files. Existing CI used Ubuntu. No local swift, xcodebuild, Simulator, gh, Apple signing configuration for this target or usable connected Mac runner was identified. No external run dispatched.

|Check|Baseline|After implementation|
|---|---|---|
|android/gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest|Successful, 304 tests in 43 suites, zero failed, skipped or errors. Existing Kotlin warnings.|Successful incremental Gradle check, 48 tasks up to date. No independent fresh test execution on this pass.|
|backend npm run build|tsc --noEmit finished without diagnostics|Exit 0|
|Jest --runInBand --silent, ListeningTimeline, EpisodeReconstructor, DopamineVaultEngine, SongIdentityService|4 suites, 74 passed|4 suites, 74 passed|
|Protected content|SHA-256 below|Identical|
|iOS structure|No project|Portable checks pass on Windows. Static checks only.|
|XCTest, XCUITest, Release compile|Unavailable|Pending Mac CI|

Protection digest a0fad82a58ddff2b58b11bdf40bbf37918b23a427f439409e2378d483f1ef720. Sorted paths and file bytes from git ls-files -co --exclude-standard for android, backend and supabase. Ignores build outputs and ignored local files. The baseline included existing changes such as Android build.gradle.kts, manifest, app sources and backend event data. No reset, staging or cleanup of user files.

Initial Gradle cache lock access failed in the sandbox. Reran offline with cache access. PowerShell/npm lost quoting in the Jest filter. Invoked Jest with Node directly. The Swift syntax parser needed a temporary npm installation outside the repository. Simplified StoreKit control flow and moved the debug extension outside the main declaration. Grouped PBX sections for the parser and corrected a quoted-path assumption in the portable checker.

Local tools used @ast-grep/lang-swift with @ast-grep/napi for syntax, npm xcode for target discovery, js-yaml for workflow parsing and scripts/check.py for references, plist, PNG, subscription gate and route markers. These cannot verify Apple type checking, layout, signing or live API compatibility. No full backend Jest run, production requests, Android instrumentation or live billing.

Auth, pagination, file, timer, period, offline, chat, link, permission denial and retry tests use fixtures in Tests/CoreTests.swift. UITests/JourneyTests.swift covers logging, navigation, rest, relaunch, sharing affordance, accessibility audit and screenshot attachment. Both suites are authored only. See UNVERIFIED_BEHAVIOR.md.
