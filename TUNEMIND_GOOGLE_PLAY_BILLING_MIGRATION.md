# TuneMind Google Play Billing migration

Development branch `codex/google-play-billing`. The Play production submission and live website, backend, catalog and database remain on their existing deployments.

## Product contract

| Plan | Play product | Base plan | Kenya display price | Voice and Research Chat per UTC calendar month |
| --- | --- | --- | --- | --- |
| Free | — | — | Free | Listening intelligence stays available without payment |
| Pro | `tunemind_pro` | `pro-monthly` | KSh 249/month | 15 Voice minutes and 25 Research Chat requests |
| Ultra | `tunemind_ultra` | `ultra-monthly` | KSh 499/month | 36 Voice minutes and 60 Research Chat requests |

Paid users get one For You drop per local day on the account's saved calendar, with up to 15 songs and access to World Wildcards. Voice currently reserves three minutes when a session is admitted and caps the connection at three minutes. The client displays remaining reserved allowance. Early exits currently leave the full reservation in place. The monthly plan uses Play's localized recurring price. Downgrades are scheduled for renewal and upgrades request a prorated charge. Google Play confirms the actual effective date and charge. Usage belongs to the TuneMind account and survives plan changes. Annual and boost purchases are outside this release.

## Gateway audit and preservation

An aggregate read from the Supabase project configured in the development environment returned two historical website orders, one active unrevoked website membership, zero dispatching, pending, unknown or review orders, zero recorded reversals and zero unexpired paid entries in the legacy Play table. Provider-side disputes or refunds were not verified. The legacy website entitlement reader and its original allowance policy remain in place. Existing payment and subscription rows remain intact. The development backend has no website checkout, provider API client, settlement endpoint or receipt-email sender.

Before production cutover, repeat the counts and reconcile open orders and disputes in the provider dashboard. Keep an accounting export and access to the provider for post-payment support. After the approved cutover, disable the old provider callback and remove obsolete payment credentials from production configuration. Retain access for authorized accounting and refunds. The record-keeping tables and historic migrations are intentionally preserved. No active replacement account or Paystack code was found in the inspected runtime.

## Staging and rollout

1. Apply [013_google_play_billing.sql](backend/supabase/migrations/013_google_play_billing.sql) to **staging Supabase**. It is additive and expects the existing For You migration. Stage the backend and Pages build from the same commit. Do not deploy this branch to production before completing the license tests and confirming the transition for existing members.
2. Grant a dedicated Google Cloud service account access to the Android Publisher API and the app's subscription and order-management permissions in Play Console. Configure `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` privately on the backend and set `GOOGLE_PLAY_TOKEN_ENCRYPTION_KEY` to a stable, random 32-byte key encoded as 64 hexadecimal characters. Keep a secured backup for reconciliation. Do not rotate without re-encrypting stored tokens.
3. Configure Play Real-time Developer Notifications for a Pub/Sub topic and grant the Play notification publisher access. Use authenticated push to `POST /api/v1/billing/google-play/rtdn`. Set `GOOGLE_PLAY_PUBSUB_AUDIENCE` to the push token audience and `GOOGLE_PLAY_PUBSUB_SERVICE_ACCOUNT` to the configured push identity. Validate with a Play test notification. Schedule an authenticated call every 15 minutes to `POST /api/v1/billing/google-play/reconcile`, using the separate `GOOGLE_PLAY_RECONCILE_AUDIENCE` and `GOOGLE_PLAY_RECONCILE_SERVICE_ACCOUNT` identity. The scheduled worker handles bounded batches. Check backlog and tune scheduling for production volume.
4. Approve a separate internal test build for a Play license tester. Use only Google Play test payment instruments. Confirm both localized plans, purchase and pending payment, restore on the same TuneMind account, rejection on a different TuneMind account, upgrade, deferred downgrade, cancellation with remaining time, renewal, grace, hold, refund or revocation, and reconnect during verification. Confirm a free account can still access all listening history and paywall bypass is disabled when purchases are approved. Keep the submitted production release intact.
5. After acceptance and founder approval, apply the production database migration before deploying the backend. Publish the verified website and update the Cloudflare production router to serve the new static `/subscribe` page or let the updated Render origin serve it. Retire the old checkout only after rechecking order state. Await explicit approval before making the new Android build available in production. Set both `TUNEMIND_PREMIUM_AI_ENABLED=true` and `TUNEMIND_PLAY_PURCHASES_APPROVED=true` only after the purchase and entitlement flow is ready. The approved launch ignores hosted public testing bypass.

## Configuration boundaries

The backend validates Google-reported product IDs, base plan IDs, expiry, acknowledgement and the obfuscated TuneMind account identifier. Pub/Sub verifies Google's OIDC signature and the configured identity. Raw purchase tokens are encrypted at rest in the service-only billing table for reconciliation. The client has no authority to set the verified plan, account balance or expiration.

The Android app uses PyAI Omni for live Voice. The model actually selected for Voice reasoning and the deployed PyAI credit balance still require deployment verification. This billing change does not switch the Gemini model or certify provider cost projections.

## Verification on December 21, 2026

- Backend TypeScript type check and the focused 42-test regression suite passed. A follow-up database test run passed all 11 tests, including the added timezone lock check.
- Android debug Kotlin compilation and both BillingUiState tests passed with Play Billing Library 9.2.1. The final source recompiled successfully in an offline verification run. The installed library still accepts the deprecated purchase product-list accessor used by the Android client.
- Cloudflare Pages exported 10 public pages and 5 product images. All three Worker tests passed. Local Chrome at 320, 390 and 1440 pixels found both paid plans, zero checkout forms and no horizontal overflow on the subscription page.
- The public Google Play listing returned HTTP 404 for a request targeting Kenya. ADB listed no connected test device. Keep the website change staged until the store destination resolves and the purchase flow is available. A license-test purchase, real Play account acknowledgement, renewal, restore and RTDN delivery require the staging credentials and an authorized test release. No customers were charged.
