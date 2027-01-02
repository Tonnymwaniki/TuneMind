# Android activation measurement

Build 18 (1.1.1) is the audit baseline. These changes require a new Android release. They do not change existing installations, earlier events, the backend or Google Play counts.

## What each count means

Use three separate populations. Google Play reports acquisitions and app opens under its own reporting rules. The two PostHog populations below have different scopes and identifiers. Do not divide one population by another to calculate abandonment.

1. **Welcome sessions** use an optional, random in-memory identifier. Users can opt in during the preview or before sign-in. Earlier preview interactions are not replayed. `tm_app_first_open` requires a fresh installation in its first foreground process. `tm_welcome_viewed` marks the start of consented observation, not every impression.
2. **Signed-in accounts** require a separate, affirmative account choice on this installation. The app offers that choice in Overview, Listening setup and Settings. The identifier is scoped to the account and environment. Do not identify, alias or join it to a welcome session. Private Session pauses collection.

### Welcome and registration

- `tm_preview_solved` records a completed preview interaction.
- `tm_google_auth_started` leads to `_completed`, `_failed`, `_cancelled` or `_interrupted`. A browser returning without a callback in time is an interruption, not proof of user cancellation.
- `tm_registration_started` can end in `_completed`, `_failed` or `_confirmation_required`. A confirmation email alone does not establish a session.
- `tm_email_login_started` can end in `_completed` or `_failed`. Returning email sign-ins are separate from registrations.
- `tm_onboarding_completed` can also occur for an already opted-in account. Restrict a welcome funnel to identifiers that have a welcome event. No email, error text or credentials are included.

### Listening activation

`tm_app_opened` is a consented account foreground event with a 30-minute cooldown. Opting in while already open can produce one. Check unique distinct IDs for active accounts.

| Event | Interpretation |
| --- | --- |
| `tm_permissions_explained` | The listening setup screen was shown while sharing was enabled. |
| `tm_detection_settings_opened` | The user tapped the music detection settings action. This does not prove Android granted access. |
| `tm_detection_setup_skipped` | Setup was closed with notification access still disabled. Users can enable it later. |
| `tm_permissions_granted` | Android notification listener access was observed, including existing grants. This says nothing about optional microphone, storage or alerts. |
| `tm_listener_connected` | Android actually connected the listener or it was already connected on resume. |
| `tm_first_music_detected` | First eligible newly saved verified play while sharing was enabled. A built-in player can record without external notification access. |

Listening milestones are deduplicated locally per account and environment. A reinstall or clearing data can reset local state. Permission observations may arrive in a different order or be absent when permission predates consent. Do not enforce a strict sequence across all modes.

A normal track needs 15 seconds of verified listening. For clips of 5–40 seconds, reaching half the duration also qualifies. Ads, imports, historical backfills, duplicate resumes and failed inserts do not trigger first music. The pending marker stores only a timestamp under the account's analytics key. Foreground or another eligible play retries it after SDK rejection. Opting out or starting a private session clears pending work. Existing reported markers are preserved to avoid inventing another first play. SDK admission and flush are not a delivery receipt.

## Verify a candidate

- Release builds require the public project token at Android build time. Backend variables alone cannot supply the APK. Keep it in the local ignored configuration or the build environment. Never use a personal API key.
- On a clean test install check the default-off path, welcome-only consent, email confirmation, Google cancellation and successful sign-in. Verify account analytics are still off after welcome-only consent.
- With account analytics enabled, open listening setup, leave without granting, return and allow music detection. Confirm Android connects. Play a new full-length song for 20–30 seconds and check History. Replay and reopen setup. Expect a single first-play event and no duplicate permission milestones.
- Repeat with another account, Private Session and opt-out. Never send listening titles or artist names. Debug and USB builds use the test environment. For production verification select the actual released version.

Use the following aggregate query for the signed-in population. For a test run replace `production` with `test`. Each version is a separate breakdown. Do not sum unique counts across versions.

```sql
SELECT properties.app_version AS version, event,
       uniqExact(distinct_id) AS accounts, count() AS events_seen
FROM events
WHERE properties.surface = 'android'
  AND properties.environment = 'production'
  AND timestamp >= now() - INTERVAL 14 DAY
  AND event IN ('tm_app_opened', 'tm_permissions_explained',
    'tm_detection_settings_opened', 'tm_detection_setup_skipped',
    'tm_permissions_granted', 'tm_listener_connected', 'tm_first_music_detected')
GROUP BY version, event
ORDER BY version, event
```
