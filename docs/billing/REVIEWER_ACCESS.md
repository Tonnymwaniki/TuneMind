# Complimentary reviewer access

Prepared locally. No migration, administrator enrollment, production deployment or grant is authorized.

## How access works

Google Play remains the only payment provider. The server keeps tier, planId, billingSource, verificationMode, currentPeriodEndMs and autoRenewing about paid purchases. effectiveTier includes complimentary privileges. reviewerGrant is a separate optional object from an authenticated entitlement lookup. No receipt, transaction, trial, subscription, boost, revenue event or renewal is created. Existing purchase and restore paths stay intact. The backend ignores user IDs supplied in query parameters.

Paid Ultra wins. A reviewer with Pro gets Ultra allowances during the grant and retains their Pro subscription and renewal settings. A review-only account returns to Free. Revocation takes effect at the next server authorization or reviewer debit. It cannot undo a request already executed. Active voice uses its existing periodic usage checks and three-minute admission window. Review access requires the normal premium feature launch configuration. No open-access flag is needed or changed.

Limits come from SubscriptionEntitlementStore.resolveLimitsForTier. Daily, weekly and monthly chat limits are 35, 120 and 300. Voice limits are 15, 40 and 75 minutes with three minutes per session. For You has 2 daily refresh units and 62 monthly units, subject to the existing daily drop and cache rules. Deep research has no separate units. Review activity counts toward the existing account's usage windows. Revoking or reissuing does not reset any counters. Review debits do not spend purchased boosts or use the legacy unpaced fallback.

Android reads grants only from authenticated billing refreshes. No positive reviewer state is saved on disk. The UI refreshes active reviewer access every minute in the foreground and on resume, with a maximum 90-second local verification interval capped by actual expiry. A failed refresh drops reviewer access. New grants are discovered by refreshing Subscription & Usage or reopening the app. Grant controls are absent from Android.

## Local verification

- Android debug assembly and JVM tests ran with the local Gradle cache. ReviewerAccessTest covers owner mismatch, expiry, short verification lifetime, malformed responses, disabled AI and fallback to paid Pro.
- Backend type checking and eight Jest suites cover reviewer access, Google Play verification and subscriptions, entitlement resolution, premium flags, production security and voice admission. ReviewerAccess.test.ts runs migration 018 twice against in-memory PGlite using the existing paced usage function and synthetic role and account fixtures. The API test uses local fixture JWTs and a mocked Supabase transport. No real purchase, reviewer, or auth token is required.
- Still required after approval in staging: verify actual Supabase role privileges and PostgREST schema discovery, the Android UI and account switching on a device, and hosted model access with quota reporting. These tests did not deploy the migration or call live AI providers.

## Operations only after explicit approval

1. Review backend/supabase/migrations/018_reviewer_access.sql after 014 and the existing billing migrations. The private schema must remain outside PostgREST's exposed schemas. Use staging first. Verify that the function owner can access its private tables, grant lookup is service-only, and ordinary accounts cannot read the private schema. The migration seeds no administrators or grants.
2. The DB owner must separately enroll a trusted administrator's existing Supabase Auth UUID in tunemind_review.admins. Verify the account out of band and protect it with MFA. Never rely on email, editable user metadata or a shared Android secret. Remove the admin row to withdraw management privileges. This does not revoke previously issued grants.
3. Deploy the backend before distributing the updated Android build. Keep normal paywall and AI flags. A missing or unavailable grant lookup yields no complimentary benefit. If the paid store itself fails, the normal unavailable response still applies.
4. With the allowlisted admin's own authenticated Supabase session, call the PostgREST RPC manage_reviewer_grant. Pass p_action = issue and p_user = the reviewed account's auth.users.id UUID. Omit p_grant. No client-defined tier, timestamps or issuer are accepted. Save the returned id and UTC expires_at privately. The DB sets the exact duration to 168 hours. A repeated issue during active access returns the existing grant. Only a deliberate new issue after expiry or revocation starts another window.
5. To revoke, call the same RPC with p_action = revoke, the same p_user and p_grant = the original returned id. An old ID cannot revoke a replacement. The actor cannot act on their own account. The DB owner can inspect issued_by, issued_at, expires_at, revoked_by and revoked_at in the private grants table. Deleting a recipient cascades their grant records.
6. Confirm grant and paid state separately through the recipient's authenticated /api/v1/billing/entitlement. Check Chat, Voice and For You, refresh, offline behavior, expiry, account switch and Play restore in staging. Do not share tokens or include a real account in test fixtures. For rollback revoke active grants first and remove admin membership. Keep audit records and paid billing intact.
