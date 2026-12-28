BEGIN;
ALTER TABLE public.support_feedback ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.support_feedback FROM PUBLIC, anon, authenticated;
-- Keep legacy ticket history available through the authenticated owner-only API.
GRANT SELECT, INSERT, DELETE ON public.support_feedback TO service_role;

CREATE OR REPLACE FUNCTION public.submit_listener_feedback(
  p_owner uuid, p_id uuid, p_experience text, p_category text, p_message text,
  p_version text, p_follow_up boolean
) RETURNS text LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
  prior public.support_feedback%ROWTYPE;
  contact text;
  meta jsonb := jsonb_build_object('experience',p_experience,'follow_up',p_follow_up);
BEGIN
  IF p_owner IS NULL OR p_id IS NULL OR p_follow_up IS NULL
    OR coalesce(p_experience,'') NOT IN ('loving','okay','problems')
    OR coalesce(p_category,'') NOT IN ('bug','tracking','confusing','idea','love','other')
    OR p_message IS NULL OR length(p_message)>2000
    OR coalesce(p_version,'') !~ '^[A-Za-z0-9.+_-]{1,40}$'
  THEN RETURN 'invalid'; END IF;
  PERFORM pg_advisory_xact_lock(hashtextextended(p_owner::text, 17));
  SELECT * INTO prior FROM public.support_feedback WHERE id = p_id;
  IF FOUND THEN
    IF prior.user_id = p_owner::text AND prior.category = p_category AND prior.message = p_message
      AND prior.app_version = p_version AND prior.diagnostics_json = meta THEN RETURN 'stored'; END IF;
    RETURN 'conflict';
  END IF;
  IF (SELECT count(*) FROM public.support_feedback WHERE user_id = p_owner::text
       AND created_at >= now() - interval '1 hour') >= 5 THEN RETURN 'limited'; END IF;
  SELECT CASE WHEN email_confirmed_at IS NOT NULL THEN email END INTO contact
    FROM auth.users WHERE id = p_owner;
  IF NOT FOUND THEN RETURN 'unauthorized'; END IF;
  IF p_follow_up AND coalesce(contact,'') = '' THEN RETURN 'unverified'; END IF;
  INSERT INTO public.support_feedback(id,user_id,user_email,category,message,diagnostics_json,app_version)
    VALUES (p_id,p_owner::text,CASE WHEN p_follow_up THEN contact ELSE '' END,p_category,p_message,meta,p_version);
  RETURN 'stored';
END;
$$;
REVOKE ALL ON FUNCTION public.submit_listener_feedback(uuid,uuid,text,text,text,text,boolean)
  FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.submit_listener_feedback(uuid,uuid,text,text,text,text,boolean)
  TO service_role;
COMMIT;
