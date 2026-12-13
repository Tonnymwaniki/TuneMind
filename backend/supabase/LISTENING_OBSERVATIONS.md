# Listening observation storage

Android sync uses the same `/api/v1/events` endpoint. Production defaults to Supabase. Android acknowledges only rows the server confirms after the database accepts the batch. Supabase enforces unique event IDs per signed-in user and deletes observations when the Auth account is deleted. Local development defaults to the existing file adapter.

## Switching production to Supabase

1. Run [012_listening_observations.sql](migrations/012_listening_observations.sql) in the existing TuneMind Supabase project. The migration is additive and leaves the derived `listening_events` table in place.
2. If you have a trusted copy of previous production observations, import it before enabling the new backend. Use an export from the old store that you are authorized to access. Keep exports, owner maps and service-role keys out of Git. The copy must be taken as close to cutover as possible because writes accepted on the old service after the export are not in the copy. Lost ephemeral files cannot be recovered by running this migration.
3. Deploy this backend revision. Confirm Render has the existing `SUPABASE_URL` and server-only `SUPABASE_SERVICE_ROLE_KEY`. Set `TUNEMIND_OBSERVATION_STORE=supabase` if you want the choice explicit.
4. On staging, sync a new observation as a test user, confirm it can be read only as that user, and restart or replace the service. Read it again and replay the same event ID. Expect one stored observation. If Supabase is down or unconfigured, the new route leaves observations queued for retry and never falls back to an ephemeral file.

From the `backend` directory, with the service-role credentials available in its environment:

```powershell
npx tsx scripts/transfer-listening-observations.ts import "C:\private\tunemind-events.json"
```

For older email-keyed records, supply a local JSON map as a third argument. Each key is the exact former owner and each value is that same user's Supabase Auth UUID. Import validates the file before writing, keeps the original intake timestamps, skips known dev fixture records and ads, and can be safely repeated. A missing Auth account makes its batch fail rather than silently assigning someone else's owner.

## Moving to a paid Render disk later

1. Attach a persistent Render disk at `/var/data`. Keep the service on Supabase while setting it up. Take the final export with production ingestion and deletion paused, so the file reflects the completed database state.
2. From the `backend` directory, export to a new private local file:

   ```powershell
   npx tsx scripts/transfer-listening-observations.ts export "C:\private\tunemind-events.json"
   ```

3. Copy the private export to `/var/data/tunemind_events.json` on the mounted disk. Set `TUNEMIND_OBSERVATION_STORE=file` and `TUNEMIND_OBSERVATION_FILE=/var/data/tunemind_events.json` together, then restart and repeat the two-owner and replay checks before accepting traffic. Retain the old Supabase copy under your retention policy until the cutover is verified. If you later switch back to Supabase, reconcile events and any deletions made during the disk period before activating the database again.
