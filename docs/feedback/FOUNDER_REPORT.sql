-- Private Supabase SQL Editor only. No view, grants or writes.
-- Set category to 'tracking', 'bug', 'idea', 'confusing', 'love', 'other'
-- or an exact legacy category. Dates are UTC, end exclusive. NULL means all.
WITH filters AS (
 SELECT NULL::text AS category, NULL::date AS start_day, NULL::date AS end_day
), reports AS (
 SELECT s.id,s.created_at,s.category,s.app_version,s.status,s.message,
        s.diagnostics_json->>'experience' AS experience,
        CASE WHEN s.diagnostics_json->>'follow_up' = 'true' THEN NULLIF(s.user_email,'') END AS permitted_reply,
        s.status='OPEN' AND (s.category IN ('tracking','bug','Player Detection','Bug Report')
          OR s.diagnostics_json->>'experience'='problems' OR s.diagnostics_json->>'follow_up'='true') AS attention
 FROM public.support_feedback s CROSS JOIN filters f
 WHERE (f.category IS NULL OR s.category=f.category)
   AND (f.start_day IS NULL OR s.created_at >= f.start_day::timestamp AT TIME ZONE 'UTC')
   AND (f.end_day IS NULL OR s.created_at < f.end_day::timestamp AT TIME ZONE 'UTC')
), totals AS (
 SELECT count(*) AS total,
 count(*) FILTER (WHERE category IN ('bug','Bug Report')) AS bugs,
 count(*) FILTER (WHERE category IN ('tracking','Player Detection')) AS tracking_issues,
 count(*) FILTER (WHERE category IN ('idea','Feature Idea')) AS requests,
 count(*) FILTER (WHERE experience='loving') AS loving,
 count(*) FILTER (WHERE experience='okay') AS okay,
 count(*) FILTER (WHERE experience='problems') AS problems,
 count(*) FILTER (WHERE attention) AS needs_attention
 FROM reports
)
SELECT totals.*, recent.* FROM totals LEFT JOIN LATERAL (
 SELECT * FROM reports ORDER BY created_at DESC LIMIT 100
) recent ON true ORDER BY recent.created_at DESC;
