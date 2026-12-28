# Implementation and operations

## Mobile

MainActivity passes eligibility into PulseAgentScreen. ListenerInvitation.kt reuses SoftGlassCard, StudioFeaturePage, LocalAdaptiveTheme, the existing auth session manager, active backend endpoint and account-scoped tunemind_system_prefs. ListenerFeedback.kt holds eligibility, validation and receipt handling. Account preference keys listener_next and listener_sent contain no answers. The form uses saved activity state for drafts and the request ID across recreation. It does not implement an offline queue. An explicit close discards the draft. While sending, choices, edits and repeat taps are disabled. An HTTP 401 triggers one forced token refresh with an owner check.

## Storage and security

POST /api/v1/support/experience requires a Supabase bearer. Send id (UUID), experience (loving, okay, problems), category (bug, tracking, confusing, idea, love, other), message (empty allowed, maximum 2000 UTF-16 units), app_version and boolean follow_up. Unknown fields, including client-supplied owner and email, fail validation. No track history, artist, diagnostic bundle or device identifier is included. The backend calls submit_listener_feedback through the service client. Existing support_feedback.status defaults to OPEN. diagnostics_json holds only experience and follow_up. A verified auth.users email is copied only when the checkbox is selected. Unverified follow-up requests return 422. There is no automated outbound messaging.

An account transaction lock serializes writes and the rolling five-per-hour check, which includes legacy tickets. An identical retry by the same owner returns the original receipt even at the hourly limit. An ID reused with changed content conflicts. Changing the draft generates a new ID. A successful response requires HTTP 200, persisted true and the matching ID. Storage failures return 503. Never send the service role key to Android. Migration 017 is required on fresh setups as well as upgrades.

## Founder workflow

In the private Supabase dashboard, open the project SQL Editor and run FOUNDER_REPORT.sql using an authorized owner account. Leave the three filters NULL for all history, or replace the values in filters, for example 'tracking'::text, '2026-12-01'::date, '2027-01-01'::date. Totals include older Help tickets. Only survey reports have an experience. The newest 100 records include message, status, app version and attention flag. Open bugs, tracking issues, negative experiences and follow-up requests need attention. Use permitted_reply only to respond to the specific request. Keep results private. No dashboard URL or public view is created.

## PostHog

Use the existing Android project with environment production and surface android. Create a unique-user funnel over seven days with tm_feedback_invitation_shown → tm_feedback_opened → tm_feedback_submitted. Break out tm_feedback_invitation_dismissed and tm_feedback_submission_failed as separate event counts. A retry can produce both failure and success. Only opted-in users contribute. These counts cannot establish the total number of respondents. Use the SQL report for authoritative submissions. No response values or free text are sent via ProductAnalytics.
