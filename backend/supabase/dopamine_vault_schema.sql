-- TuneMind Dopamine Vault V1 Schema (Supabase / Postgres)
-- Additive migration preserving existing `listening_events` and `user_taste_genome` records.

CREATE TABLE IF NOT EXISTS vault_model_configurations (
    model_version TEXT PRIMARY KEY,
    default_recovery_rate FLOAT NOT NULL DEFAULT 0.28,
    e_max FLOAT NOT NULL DEFAULT 4.0,
    enter_resting_freshness_threshold INT NOT NULL DEFAULT 32,
    graduate_fresh_freshness_threshold INT NOT NULL DEFAULT 78,
    min_transition_interval_ms BIGINT NOT NULL DEFAULT 21600000,
    config_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

INSERT INTO vault_model_configurations (
    model_version,
    default_recovery_rate,
    e_max,
    enter_resting_freshness_threshold,
    graduate_fresh_freshness_threshold,
    min_transition_interval_ms,
    config_json
) VALUES (
    'dv-v1.0.0',
    0.28,
    4.0,
    32,
    78,
    21600000,
    '{"shortReplayGapMs":14400000,"duplicateWindowMs":30000,"minSessionDurationMs":15000}'::jsonb
)
ON CONFLICT (model_version) DO NOTHING;

CREATE TABLE IF NOT EXISTS user_song_vault_states (
    user_id TEXT NOT NULL,
    recording_id TEXT NOT NULL,
    canonical_track_key TEXT NOT NULL,
    title TEXT NOT NULL,
    artist TEXT NOT NULL,
    spotify_uri TEXT,
    album_art_url TEXT,
    source_package TEXT NOT NULL DEFAULT 'unknown_player',
    current_state TEXT NOT NULL CHECK (current_state IN ('FRESH', 'RESTING')),
    exposure_load FLOAT NOT NULL DEFAULT 0,
    manual_anchor_exposure FLOAT NOT NULL DEFAULT 0,
    freshness_score INT NOT NULL DEFAULT 100,
    recovery_progress FLOAT NOT NULL DEFAULT 1.0,
    status_label TEXT NOT NULL DEFAULT 'Fresh',
    total_listening_ms BIGINT NOT NULL DEFAULT 0,
    recent_listening_count INT NOT NULL DEFAULT 0,
    listening_since_transition_count INT NOT NULL DEFAULT 0,
    last_played_at_ms BIGINT NOT NULL DEFAULT 0,
    entered_current_state_at_ms BIGINT NOT NULL DEFAULT 0,
    entry_freshness_score INT NOT NULL DEFAULT 100,
    recovery_rate FLOAT NOT NULL DEFAULT 0.28,
    model_version TEXT NOT NULL DEFAULT 'dv-v1.0.0',
    last_calculated_at_ms BIGINT NOT NULL DEFAULT 0,
    last_evidence_quality TEXT NOT NULL DEFAULT 'UNAVAILABLE',
    explanation_summary TEXT NOT NULL DEFAULT '',
    pinned_manual_fresh BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ DEFAULT NOW(),
    PRIMARY KEY (user_id, recording_id)
);

CREATE INDEX IF NOT EXISTS idx_vault_states_user_state
    ON user_song_vault_states (user_id, current_state, freshness_score DESC);

CREATE INDEX IF NOT EXISTS idx_vault_states_calculated
    ON user_song_vault_states (user_id, last_calculated_at_ms DESC);

CREATE TABLE IF NOT EXISTS vault_state_transitions (
    transition_id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    recording_id TEXT NOT NULL,
    title TEXT NOT NULL,
    artist TEXT NOT NULL,
    previous_state TEXT,
    new_state TEXT NOT NULL CHECK (new_state IN ('FRESH', 'RESTING')),
    transitioned_at_ms BIGINT NOT NULL,
    triggering_evidence TEXT NOT NULL,
    reason_code TEXT NOT NULL,
    model_version TEXT NOT NULL DEFAULT 'dv-v1.0.0',
    exposure_at_transition FLOAT NOT NULL DEFAULT 0,
    freshness_at_transition INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_vault_transitions_user_time
    ON vault_state_transitions (user_id, transitioned_at_ms DESC);

CREATE INDEX IF NOT EXISTS idx_vault_transitions_user_rec
    ON vault_state_transitions (user_id, recording_id, transitioned_at_ms DESC);

-- Row Level Security (strict per-user privacy + Render backend service_role access)
ALTER TABLE public.vault_model_configurations ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS "Service role full access to vault_model_configurations" ON public.vault_model_configurations;
CREATE POLICY "Service role full access to vault_model_configurations"
    ON public.vault_model_configurations
    FOR ALL
    USING (auth.role() = 'service_role')
    WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Authenticated users can read vault_model_configurations" ON public.vault_model_configurations;
CREATE POLICY "Authenticated users can read vault_model_configurations"
    ON public.vault_model_configurations
    FOR SELECT
    USING (auth.role() IN ('authenticated', 'service_role'));

ALTER TABLE public.user_song_vault_states ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS "Service role full access to user_song_vault_states" ON public.user_song_vault_states;
CREATE POLICY "Service role full access to user_song_vault_states"
    ON public.user_song_vault_states
    FOR ALL
    USING (auth.role() = 'service_role')
    WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Users manage own user_song_vault_states" ON public.user_song_vault_states;
CREATE POLICY "Users manage own user_song_vault_states"
    ON public.user_song_vault_states
    FOR ALL
    USING (auth.uid()::text = user_id)
    WITH CHECK (auth.uid()::text = user_id);

ALTER TABLE public.vault_state_transitions ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS "Service role full access to vault_state_transitions" ON public.vault_state_transitions;
CREATE POLICY "Service role full access to vault_state_transitions"
    ON public.vault_state_transitions
    FOR ALL
    USING (auth.role() = 'service_role')
    WITH CHECK (auth.role() = 'service_role');

DROP POLICY IF EXISTS "Users read own vault_state_transitions" ON public.vault_state_transitions;
CREATE POLICY "Users read own vault_state_transitions"
    ON public.vault_state_transitions
    FOR SELECT
    USING (auth.uid()::text = user_id);
