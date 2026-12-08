-- TuneMind Universal Song Identity Card Architecture (Supabase PostgreSQL Migration)
-- Establishes one global canonical RecordingIdentity (`tm_recording_...`) decoupled from user-specific stats,
-- extensible RecordingPlatformIdentity relationships, identity match audit trail, and additive FK/index links
-- across track_cards, track_play_events, mpe_track_representations, and discovery outcomes.

CREATE TABLE IF NOT EXISTS public.recording_identities (
    recording_id TEXT PRIMARY KEY,
    canonical_title TEXT NOT NULL,
    primary_artist_id TEXT NULL,
    primary_artist_name TEXT NOT NULL DEFAULT 'Unknown Artist',
    album_id TEXT NULL,
    album_name TEXT NULL,
    duration_ms BIGINT NOT NULL DEFAULT 0,
    artwork_reference TEXT NULL,
    recording_version TEXT NOT NULL DEFAULT 'studio',
    version_qualifier TEXT NOT NULL DEFAULT '',
    version_aware_key TEXT NOT NULL DEFAULT '',
    isrc TEXT NULL,
    identity_confidence DOUBLE PRECISION NOT NULL DEFAULT 0.84,
    identity_status TEXT NOT NULL DEFAULT 'provisional' CHECK (identity_status IN ('verified', 'provisional', 'ambiguous')),
    schema_version TEXT NOT NULL DEFAULT 'tm.recording/v1',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_recording_identities_version_key
    ON public.recording_identities (version_aware_key);

CREATE INDEX IF NOT EXISTS idx_recording_identities_isrc
    ON public.recording_identities (isrc) WHERE isrc IS NOT NULL;

CREATE TABLE IF NOT EXISTS public.recording_platform_identities (
    platform_identity_id TEXT PRIMARY KEY,
    recording_id TEXT NOT NULL REFERENCES public.recording_identities(recording_id) ON DELETE CASCADE,
    platform TEXT NOT NULL,
    external_track_id TEXT NULL,
    external_album_id TEXT NULL,
    external_artist_id TEXT NULL,
    source_metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    matching_method TEXT NOT NULL DEFAULT 'strict_metadata',
    matching_confidence DOUBLE PRECISION NOT NULL DEFAULT 0.85,
    verification_status TEXT NOT NULL DEFAULT 'provisional' CHECK (verification_status IN ('verified', 'provisional', 'unverified', 'ambiguous')),
    first_observed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_observed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_rpi_recording_id
    ON public.recording_platform_identities (recording_id);

CREATE UNIQUE INDEX IF NOT EXISTS idx_rpi_platform_ext_track
    ON public.recording_platform_identities (platform, external_track_id)
    WHERE external_track_id IS NOT NULL AND external_track_id <> '';

CREATE TABLE IF NOT EXISTS public.identity_match_audit_log (
    audit_id BIGSERIAL PRIMARY KEY,
    recording_id TEXT NOT NULL,
    candidate_title TEXT NOT NULL,
    candidate_artist TEXT NOT NULL,
    platform TEXT NOT NULL,
    external_track_id TEXT NULL,
    decision TEXT NOT NULL,
    matching_method TEXT NOT NULL,
    confidence DOUBLE PRECISION NOT NULL,
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_identity_audit_recording
    ON public.identity_match_audit_log (recording_id, created_at DESC);

-- Additive non-destructive links on existing user & perception tables (zero historical loss)
ALTER TABLE IF EXISTS public.track_cards
    ADD COLUMN IF NOT EXISTS recording_id TEXT NULL,
    ADD COLUMN IF NOT EXISTS recording_version TEXT NOT NULL DEFAULT 'studio';

CREATE INDEX IF NOT EXISTS idx_track_cards_user_recording
    ON public.track_cards (user_id, recording_id) WHERE recording_id IS NOT NULL;

ALTER TABLE IF EXISTS public.track_play_events
    ADD COLUMN IF NOT EXISTS recording_id TEXT NULL;

CREATE INDEX IF NOT EXISTS idx_track_play_events_recording
    ON public.track_play_events (user_id, recording_id, played_at DESC) WHERE recording_id IS NOT NULL;

ALTER TABLE IF EXISTS public.mpe_track_representations
    ADD COLUMN IF NOT EXISTS recording_id TEXT NULL;

CREATE INDEX IF NOT EXISTS idx_mpe_track_reps_recording_id
    ON public.mpe_track_representations (recording_id) WHERE recording_id IS NOT NULL;

ALTER TABLE IF EXISTS public.discovery_recommendation_outcomes
    ADD COLUMN IF NOT EXISTS recording_id TEXT NULL;

-- Row Level Security: shared canonical recording records readable by authenticated users & managed by service_role
ALTER TABLE public.recording_identities ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.recording_platform_identities ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.identity_match_audit_log ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Service role full access to recording_identities" ON public.recording_identities;
CREATE POLICY "Service role full access to recording_identities"
    ON public.recording_identities FOR ALL
    USING (auth.role() = 'service_role')
    WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Authenticated users read recording_identities" ON public.recording_identities;
CREATE POLICY "Authenticated users read recording_identities"
    ON public.recording_identities FOR SELECT
    USING (auth.role() IN ('authenticated', 'service_role'));

DROP POLICY IF EXISTS "Service role full access to recording_platform_identities" ON public.recording_platform_identities;
CREATE POLICY "Service role full access to recording_platform_identities"
    ON public.recording_platform_identities FOR ALL
    USING (auth.role() = 'service_role')
    WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Authenticated users read recording_platform_identities" ON public.recording_platform_identities;
CREATE POLICY "Authenticated users read recording_platform_identities"
    ON public.recording_platform_identities FOR SELECT
    USING (auth.role() IN ('authenticated', 'service_role'));

DROP POLICY IF EXISTS "Service role full access to identity_match_audit_log" ON public.identity_match_audit_log;
CREATE POLICY "Service role full access to identity_match_audit_log"
    ON public.identity_match_audit_log FOR ALL
    USING (auth.role() = 'service_role')
    WITH CHECK (auth.role() = 'service_role');
