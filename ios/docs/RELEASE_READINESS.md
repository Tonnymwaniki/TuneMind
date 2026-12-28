# Release status — blocked

No app signing, service purchase, product creation, deployment, archive upload or submission was performed.

## Signing and platform access

1. An authorized developer with an existing team should add the Apple account under Xcode > Settings > Accounts. In Certificates, Identifiers & Profiles register an explicit iOS App ID. Confirm ownership of the proposed com.tunemind.ios or set TM_BUNDLE_ID in ignored Local.xcconfig. Never commit keys, profiles or certificates.
2. Select the app target, Signing & Capabilities, automatic signing, and the owning Team for Debug and Release. Set DEVELOPMENT_TEAM in Local.xcconfig as needed. Use a registered development device and Xcode-managed development profile. Confirm the bundle identifier and App ID match before requesting a distribution profile.
3. Enable MusicKit on the App ID only with approval, refresh provisioning, verify the MusicKit configuration for the target and set TM_MUSIC = YES for that signed build. Keep the default entitlement dictionary empty for the offline build. No background audio, push or associated domains are needed. Verify [MusicKit user authorization](https://developer.apple.com/documentation/applemusicapi/user-authentication-for-musickit) and denial on hardware.
4. Build both configurations with the TuneMind scheme. Run tests and review xcresult screenshots. Resolve all blockers in UNVERIFIED_BEHAVIOR.md. Verify the signed archive's entitlements, icons and privacy report in Organizer.

## Billing and privacy

[Apple review guidelines](https://developer.apple.com/app-store/review/guidelines/) sections 3.1.1, 3.1.2, 5.1.1 and 5.1.2 guide digital benefits, renewable terms, deletion and user consent. Verify storefront-specific rules before shipping. Keep purchase controls out of Release. Google Play verification remains untouched.

Use the TuneMind-StoreKit scheme on a Simulator. Confirm Edit Scheme > Run > Options points at Testing.storekit and Arguments includes -StoreKitTest. Under Settings > Subscription test purchase, cancellation, pending, renewal, expiry, refund and restore using Xcode's transaction manager. The local product and price are test-only. See [StoreKit testing](https://developer.apple.com/documentation/xcode/setting-up-storekit-testing-in-xcode), [current entitlements](https://developer.apple.com/documentation/storekit/transaction/currententitlements) and [user-initiated restore](https://developer.apple.com/documentation/storekit/appstore/sync%28%29).

Before enabling sales, obtain separate authorization for App Store Connect products and a versioned backend for signed transaction verification, account binding, replay handling, refunds, revocation and App Store Server Notifications. Add transaction update handling, pending recovery, localized prices, renewal details, terms and privacy links. Test sandbox purchases and cross-account restore. No local transaction may directly unlock server features.

Review actual collection and retention with the provider owners. Align PrivacyInfo.xcprivacy and App Store privacy answers with real account, purchase, chat and public link handling. Verify third-party AI consent, public link deletion, support contact, valid privacy URL and in-app account deletion with disposable staging identities. Verify no test services, logs or secret keys are bundled.

## App Store Connect and TestFlight

Draft name **TuneMind**. Subtitle **Your listening journal**. Draft description: “Keep a private music journal, explore your listening patterns and give favorite songs a rest. Share a weekly, monthly or yearly summary. History reflects what you add or sync and may be incomplete.” Keywords: music,journal,history,stats,wrap. Category Music. No claims of continuous tracking. Supply verified support and privacy links, rights confirmation, age rating, export answers, real screenshots, accessibility details and reviewer access before release.

Only after upload authorization, create the matching app record, assign a unique build number, archive the Release scheme for Any iOS Device and validate in Organizer. Review the export and signing summary. Upload only the approved archive through Distribute App > App Store Connect. After processing and compliance review, select the build in TestFlight, provide test notes and an internal group, then request separate approval for wider testing or submission. Hold distribution until signed device checks and deletion tests pass.
