# Verification before deployment

All automated results below are local to the Android worktree. No test submitted production feedback.

| Check | Result | Evidence and limits |
| --- | --- | --- |
| Android debug assembly and JVM suite | Passed | From android, gradlew.bat --offline --max-workers=2 :app:testDebugUnitTest :app:assembleDebug. XML totals 320 tests, 0 failures, 0 skipped. Includes ListeningPlayWindowTest, FirstRunTest and ListeningSetupTest. |
| ListenerFeedbackTest | 6 passed within the 320 | Older install with no detection, new install delay, blocking, reconstructed cooldown state, completion, validation, missing token, expiry and one refresh, offline retry with unchanged payload, unconfirmed storage, verified receipt and error mapping. The restored-state test reconstructs values without restarting Android. |
| UI source checks | 4 passed | node --test android/check-feedback-ui.mjs checks Home placement and gating, roles, touch targets, scroll and IME wiring, consent and event names. These inspect Kotlin source, not rendered geometry. |
| Backend compilation | Passed | npm run build in backend runs TypeScript with no emit. |
| API and SQL | 29 passed across 4 suites | npm test -- --runInBand listenerFeedback productionSecurity privatePolicies partB. The test harness uses Express, local signed tokens, an RPC adapter and in-memory PGlite. It runs migration 017 twice, checks role privileges, receipt and owner, optional contact, same-ID retries, conflicts and hourly limits. An initial fixture used an ordinary service role and RLS hid the inserted row from its assertion. Matching Supabase service role BYPASSRLS in the test only fixed the fixture. No production policy was weakened. PostgREST and production auth were not exercised. |
| Founder report | Passed locally | Executed the actual read-only SQL with no records, then filtered tracking from two synthetic reports and verified counts and attention. |
| Live schema | Partial | Zero-row HEAD checks only. No customer records read and no live writes. |
| Git | Passed | git diff --check reported no whitespace errors. |

## Required device and integration checks

ADB showed no connected device and the emulator listed no configured virtual devices. An SDK image exists but no command-line AVD manager was installed. No device, TalkBack, live analytics, production API or Play test was performed.

1. On a staging account, upgrade an existing install and scroll Home past Ask Chat. Verify one visible impression. Switch tabs, open and close settings, rotate, force a process restart, and confirm cooldown. Dismiss on another account and verify 30-day suppression independently.
2. Test a 320 dp wide display, large fonts, TalkBack traversal, multiline input and open keyboard. Check radio selection, checkbox state, dismissal, failure announcement, retry and confirmation.
3. On fresh installation confirm no invitation during sign-in, setup, voice or first three minutes. Verify one play qualifies later and a zero-play install qualifies after one day. Confirm playback observation, history and Home navigation before and after submission.
4. In staging disconnect during submission, reconnect and retry. Check exactly one row, owner, version, message, and email only on verified consent. Switch accounts during an expired session and verify no cross-account submission. Confirm server errors never show success.
5. Retest with analytics off and on, checking the five opted-in events without message text. Confirm no automatic messages or Play review requests originate from the form.
