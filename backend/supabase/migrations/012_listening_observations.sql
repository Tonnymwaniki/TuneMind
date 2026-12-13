BEGIN;

-- The existing listening_events table holds derived track summaries.
CREATE TABLE IF NOT EXISTS public.listening_observations (
    sequence bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    event_id text NOT NULL CHECK (char_length(event_id) BETWEEN 1 AND 512),
    event_key text GENERATED ALWAYS AS (lower(event_id)) STORED,
    session_id text NOT NULL,
    device_id text NOT NULL,
    schema_version text NOT NULL,
    event_type text NOT NULL,
    occurred_at timestamptz NOT NULL,
    received_at timestamptz NOT NULL,
    media_source text NOT NULL,
    payload_json jsonb NOT NULL CHECK (jsonb_typeof(payload_json) = 'object'),
    ingested_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, event_key)
);

CREATE INDEX IF NOT EXISTS listening_observations_owner_sequence
    ON public.listening_observations (user_id, sequence DESC);
CREATE INDEX IF NOT EXISTS listening_observations_owner_ingested
    ON public.listening_observations (user_id, ingested_at DESC, sequence DESC);

ALTER TABLE public.listening_observations ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.listening_observations FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.listening_observations TO service_role;
REVOKE ALL ON SEQUENCE public.listening_observations_sequence_seq FROM PUBLIC, anon, authenticated;
GRANT USAGE ON SEQUENCE public.listening_observations_sequence_seq TO service_role;

-- Legacy library snapshots are separate from immutable Android observations.
-- A late snapshot can fill missing metadata or increase a count.
CREATE OR REPLACE FUNCTION public.merge_listening_track_snapshots(p_user uuid, p_rows jsonb)
RETURNS void
LANGUAGE sql
SECURITY INVOKER
SET search_path = ''
AS $$
    INSERT INTO public.listening_observations AS existing (
        user_id, event_id, session_id, device_id, schema_version, event_type,
        occurred_at, received_at, media_source, payload_json, ingested_at
    )
    SELECT DISTINCT ON (lower(r.event_id))
        p_user, r.event_id, r.session_id, r.device_id, r.schema_version, r.event_type,
        r.occurred_at, r.received_at, r.media_source, r.payload_json, r.ingested_at
    FROM jsonb_to_recordset(p_rows) AS r(
        event_id text, session_id text, device_id text, schema_version text, event_type text,
        occurred_at timestamptz, received_at timestamptz, media_source text, payload_json jsonb,
        ingested_at timestamptz
    )
    WHERE r.event_id LIKE 'client-sync-%'
      AND r.session_id = 'live-phone-sync'
      AND r.event_type = 'METADATA_CHANGED'
    ORDER BY lower(r.event_id), (r.payload_json #>> '{track,playCount}')::numeric DESC NULLS LAST
    ON CONFLICT (user_id, event_key) DO UPDATE
      SET payload_json = jsonb_build_object('track', jsonb_build_object(
            'trackId', coalesce(nullif(excluded.payload_json #>> '{track,trackId}', ''), existing.payload_json #>> '{track,trackId}'),
            'spotifyUri', coalesce(nullif(excluded.payload_json #>> '{track,spotifyUri}', ''), existing.payload_json #>> '{track,spotifyUri}'),
            'title', excluded.payload_json #>> '{track,title}',
            'artist', excluded.payload_json #>> '{track,artist}',
            'playCount', greatest(
                coalesce((existing.payload_json #>> '{track,playCount}')::numeric, 0),
                coalesce((excluded.payload_json #>> '{track,playCount}')::numeric, 0)
            )
        )),
        received_at = greatest(existing.received_at, excluded.received_at)
      WHERE existing.session_id = 'live-phone-sync' AND existing.event_type = 'METADATA_CHANGED'
      AND (
        coalesce((excluded.payload_json #>> '{track,playCount}')::numeric, 0)
            > coalesce((existing.payload_json #>> '{track,playCount}')::numeric, 0)
        OR (nullif(existing.payload_json #>> '{track,trackId}', '') IS NULL AND nullif(excluded.payload_json #>> '{track,trackId}', '') IS NOT NULL)
        OR (nullif(existing.payload_json #>> '{track,spotifyUri}', '') IS NULL AND nullif(excluded.payload_json #>> '{track,spotifyUri}', '') IS NOT NULL)
      );
$$;

REVOKE ALL ON FUNCTION public.merge_listening_track_snapshots(uuid, jsonb) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.merge_listening_track_snapshots(uuid, jsonb) TO service_role;

COMMIT;
