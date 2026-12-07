-- TuneMind MPE v1.1.0 Production Persistence & Queue Schema (Supabase PostgreSQL)
-- Strict separation:
-- - Stores ONLY recording-intrinsic musical perception summaries and public analysis queue items.
-- - NEVER stores user IDs, listener histories, or private credentials in MPE tables.

CREATE TABLE IF NOT EXISTS public.mpe_track_representations (
  canonical_track_key TEXT PRIMARY KEY,
  track_id TEXT NULL,
  spotify_uri TEXT NULL,
  title TEXT NOT NULL,
  artist TEXT NOT NULL,
  engine_version TEXT NOT NULL DEFAULT 'mpe-v1.1.0',
  schema_version TEXT NOT NULL DEFAULT 'tunemind.ttmr/v0.1',
  source_scope TEXT NOT NULL DEFAULT 'preview_clip',
  source_type TEXT NULL,
  duration_ms INTEGER NULL,
  overall_confidence DOUBLE PRECISION NULL,
  summary_json JSONB NOT NULL,
  ttmr_global_json JSONB NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_mpe_track_reps_updated_at
  ON public.mpe_track_representations (updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_mpe_track_reps_track_id
  ON public.mpe_track_representations (track_id);

ALTER TABLE public.mpe_track_representations ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Service role full access to mpe_track_representations" ON public.mpe_track_representations;
CREATE POLICY "Service role full access to mpe_track_representations"
  ON public.mpe_track_representations
  FOR ALL
  USING (auth.role() = 'service_role')
  WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Authenticated users can read mpe_track_representations" ON public.mpe_track_representations;
CREATE POLICY "Authenticated users can read mpe_track_representations"
  ON public.mpe_track_representations
  FOR SELECT
  USING (auth.role() IN ('authenticated', 'service_role'));

CREATE TABLE IF NOT EXISTS public.mpe_analysis_queue (
  canonical_track_key TEXT PRIMARY KEY,
  track_id TEXT NULL,
  spotify_uri TEXT NULL,
  title TEXT NOT NULL,
  artist TEXT NOT NULL,
  preview_url TEXT NULL,
  audius_stream_url TEXT NULL,
  priority INTEGER NOT NULL DEFAULT 5,
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'processing', 'done', 'failed', 'unavailable')),
  attempts INTEGER NOT NULL DEFAULT 0,
  last_error TEXT NULL,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_mpe_analysis_queue_pending
  ON public.mpe_analysis_queue (status, priority DESC, updated_at ASC);

ALTER TABLE public.mpe_analysis_queue ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Service role full access to mpe_analysis_queue" ON public.mpe_analysis_queue;
CREATE POLICY "Service role full access to mpe_analysis_queue"
  ON public.mpe_analysis_queue
  FOR ALL
  USING (auth.role() = 'service_role')
  WITH CHECK (auth.role() = 'service_role');

-- Telemetry columns on For You outcome tracking so real skip/completion/save lift can be measured
ALTER TABLE IF EXISTS public.discovery_recommendation_outcomes
  ADD COLUMN IF NOT EXISTS mpe_has_ttmr BOOLEAN NULL,
  ADD COLUMN IF NOT EXISTS mpe_similarity DOUBLE PRECISION NULL,
  ADD COLUMN IF NOT EXISTS mpe_bpm DOUBLE PRECISION NULL,
  ADD COLUMN IF NOT EXISTS mpe_vocal_ratio DOUBLE PRECISION NULL;
