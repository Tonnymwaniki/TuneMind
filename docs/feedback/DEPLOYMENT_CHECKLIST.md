# Release checklist

Nothing in this checklist has been deployed.

1. Review migration 017 with the database owner. Confirm no separate client depends on direct support_feedback reads. Check RLS and existing schema, service role access and function owner read rights on auth.users. Preserve existing tickets and take the usual backup.
2. In staging apply backend/supabase/migrations/017_listener_feedback.sql after existing migrations. Verify anon and authenticated cannot select, insert or execute directly. Use isolated test accounts for verified and unverified email. Run the founder query privately.
3. Deploy the reviewed backend to staging using existing Supabase server configuration. No new client secrets or paid services are needed. Check 401, 422, 429, duplicate UUID handling, storage failure and end-to-end receipt. Test existing Help and account deletion.
4. Use a small phone, large system text, TalkBack and keyboard. Check upgraded and new installations, zero-play tracking issues, Play update prompt, Home navigation, account switching, permission flow, voice, background detection, offline retry and rotation. Check disabled analytics sends nothing, enabled analytics sends event names only plus standard metadata. Review privacy notice, retention and Play Data safety before publishing.
5. Obtain approval before production SQL, backend rollout or Play release. Apply SQL first, deploy backend second and smoke-test with approval, then publish a higher Android version code in stages. Do not bundle local credentials. Monitor 401, 429 and 503 rates, submissions and opted-in funnel counts.
6. If necessary pause Android rollout. Keep the endpoint compatible with installed clients. For a security incident revoke function execution from service_role to fail closed pending investigation. Preserve submitted reports and do not reopen direct table grants. No outreach is authorized.
