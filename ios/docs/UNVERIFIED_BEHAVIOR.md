# Open validation gaps

* Blocking: compile and link all targets, inspect code signing and asset catalog output. Resolve XCTest failures before distribution. Tree parsing does not catch API availability or type errors.
* Run UI tests on iOS 17 and the latest supported OS. Inspect smallest and largest layouts, landscape, Dynamic Type, VoiceOver, contrast, denied permissions, background interruption and tab restoration. The test reopens Vault after relaunch to check persistence. Automatic selection restoration needs independent inspection.
* Run Instruments for startup, memory, battery and scrolling at 20,000 records. Initial disk reads and some view summaries are synchronous. Verify protected file behavior while locked, low disk, corrupt cache recovery and abrupt termination. Large imports have a per-file cap only.
* Verify staging Supabase publishable key support, refresh rotation, sign-out, ownership, revoked accounts, 429, subscription eligibility, chat quotas, link origin and deletion warnings. Cloud history is a snapshot, not a durable event cursor. Metadata duplicates with different IDs remain separate observations.
* Check MusicKit capability, entitlement availability, consent revocation and Apple Music membership on a signed device. Confirm speech focus, interruptions, Bluetooth, action sheets and protection of app-switcher snapshots on hardware.
* No Spotify, Android media parity, Apple transaction server registration, live voice relay or signed universal-link association is verified. Test StoreKit Xcode, sandbox and server notifications separately before considering purchase enablement.
* Legal and privacy review remains open for provider data, AI processing, account lifecycle, manifest accuracy, subscription terms and storefront disclosures.
