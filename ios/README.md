# TuneMind for iOS

Native SwiftUI, iPhone, iOS 17+. Development build. The [unsigned Release build and two Simulator suites passed](https://github.com/Tonnymwaniki/TuneMind/actions/runs/52284440262). Physical devices and live services remain unverified. No package downloads or backend changes required. Start with [parity](docs/IOS_FEATURE_PARITY.md) and [test evidence](docs/TEST_REPORT.md).

## Run on macOS

1. Install Xcode 16 or later with an iOS 17+ Simulator runtime. Open TuneMind.xcodeproj and select the shared TuneMind scheme, then an iPhone Simulator. Use Product > Run. No signing team is needed for the Simulator.
2. Start the journal, log a song, open History, select its Song Card, rest it and inspect Vault. Studio provides stats and text Wraps. To import, choose a UTF-8 JSON array in History. Each record needs a stable UUID string named id, title, optional artist and date in ISO 8601 format with seconds and a zone, without fractional seconds. Maximum 5 MB, 20,000 rows per import. Reuse the same IDs on reimport. Conflicting IDs abort the entire update.
3. For approved staging only, create ignored ios/Local.xcconfig with the following settings. Replace the host names with bare hosts, without schemes, paths, credentials or trailing slashes. Use only a Supabase publishable client key. All values ship in the app.

```xcconfig
TM_API_HOST = api.staging.example.invalid
TM_AUTH_HOST = project.example.invalid
TM_PUBLIC_KEY = sb_publishable_REPLACE
```

Use Settings to sign in with an existing staging email account. The stock configuration disables network account features. Sign-out clears the local account snapshot and credentials and reopens the device journal. It does not revoke sessions on other devices. Do not test deletion against a production account.

## Validate

From the repository root run `python3 ios/scripts/check.py`. On macOS from ios/ run:

```sh
udid=$(python3 scripts/simulator.py compact)
xcrun simctl bootstatus "$udid" -b
xcodebuild -project TuneMind.xcodeproj -scheme TuneMind -destination "platform=iOS Simulator,id=$udid" test
```

Use disposable simulators for UI tests. The [workflow](../.github/workflows/ios.yml) checks structure on iOS PRs. iOS pushes to feature/tunemind-ios run the standard Mac jobs automatically in the public repository. For pull requests, Mac jobs require TUNEMIND_MAC_CI=true. The workflow must exist on the default branch for manual dispatch. No secrets or signing files are required. Inspect both device names and OS versions in job logs. A single installed runtime cannot establish multi-version support.

[Architecture](docs/ARCHITECTURE.md) · [Tracking research](docs/IOS_MUSIC_TRACKING_RESEARCH.md) · [Release checklist](docs/RELEASE_READINESS.md) · [Remaining work](docs/NEXT_STEPS.md)
