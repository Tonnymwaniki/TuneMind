BEGIN;
-- Guest and signed-in submissions both go through the validated support API.
DROP POLICY IF EXISTS "Users can submit support feedback" ON public.support_feedback;
REVOKE INSERT ON public.support_feedback FROM PUBLIC, anon, authenticated;
GRANT INSERT ON public.support_feedback TO service_role;
COMMIT;
