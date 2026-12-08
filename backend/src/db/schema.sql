-- Enable UUID extension if not already enabled
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- Core Listening Telemetry
CREATE TABLE IF NOT EXISTS listening_events (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    event_id TEXT UNIQUE,
    user_id TEXT NOT NULL,
    session_id TEXT,
    device_id TEXT,
    event_type TEXT NOT NULL, -- e.g., 'PLAY', 'SKIP', 'PAUSE'
    track_id TEXT,
    track_title TEXT NOT NULL,
    artist TEXT NOT NULL,
    spotify_uri TEXT,
    play_count INTEGER NOT NULL DEFAULT 0,
    media_source TEXT, -- e.g., 'com.spotify.music'
    occurred_at TIMESTAMPTZ DEFAULT NOW(),
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Acoustic Telemetry (Biological Impact)
CREATE TABLE IF NOT EXISTS acoustic_telemetry (
    track_id TEXT PRIMARY KEY, -- e.g., canonical track_id
    bpm INT,
    energy FLOAT,
    musical_key TEXT,
    valence FLOAT,
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

-- Claude Memory (Agent Interventions)
CREATE TABLE IF NOT EXISTS agent_interventions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id TEXT NOT NULL,
    trigger_transcript TEXT,
    computed_satiety INT,
    agent_tts_response TEXT,
    os_intent TEXT,
    target_search_query TEXT,
    track_id TEXT,
    spotify_uri TEXT,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Indexes for fast Claude lookups
CREATE INDEX IF NOT EXISTS idx_listening_user ON listening_events(user_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_listening_track_id ON listening_events(track_id);
CREATE INDEX IF NOT EXISTS idx_interventions_user ON agent_interventions(user_id, created_at DESC);

-- Self-Learning Discovery: Per-User Contextual Genre/Time/Volume Taste Weights
CREATE TABLE IF NOT EXISTS ml_user_taste_models (
    user_id TEXT PRIMARY KEY,
    learning_iterations INT NOT NULL DEFAULT 0,
    evaluated_outcomes INT NOT NULL DEFAULT 0,
    positive_outcomes INT NOT NULL DEFAULT 0,
    genre_weights JSONB NOT NULL DEFAULT '{}'::jsonb,
    time_slot_affinity JSONB NOT NULL DEFAULT '{}'::jsonb,
    volume_profile JSONB NOT NULL DEFAULT '{}'::jsonb,
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

-- Self-Learning Discovery: Daily Recommendation Impressions & Outcomes
CREATE TABLE IF NOT EXISTS discovery_recommendation_outcomes (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id TEXT NOT NULL,
    drop_date DATE NOT NULL,
    track_id TEXT,
    track_title TEXT NOT NULL,
    artist TEXT NOT NULL,
    spotify_uri TEXT,
    genre TEXT NOT NULL,
    sub_tier TEXT NOT NULL,
    outcome_status TEXT NOT NULL DEFAULT 'PENDING', -- PENDING | PLAYED | COMPLETED | SAVED | SKIPPED | DISMISSED | IGNORED
    completion_ratio FLOAT DEFAULT 0,
    volume_ratio FLOAT DEFAULT 0,
    time_slot TEXT,
    listened_ms BIGINT DEFAULT 0,
    track_duration_ms BIGINT DEFAULT 0,
    reward_score FLOAT DEFAULT 0,
    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_discovery_outcomes_user_date
    ON discovery_recommendation_outcomes(user_id, drop_date DESC);

-- Dopamine Vault V1: Versioned model configs, per-(user, recording) states, & transition history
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

-- Universal Song Identity Card Architecture
CREATE TABLE IF NOT EXISTS recording_identities (
    recording_id TEXT PRIMARY KEY,
    canonical_title TEXT NOT NULL,
    primary_artist_id TEXT,
    primary_artist_name TEXT NOT NULL DEFAULT 'Unknown Artist',
    album_id TEXT,
    album_name TEXT,
    duration_ms BIGINT NOT NULL DEFAULT 0,
    artwork_reference TEXT,
    recording_version TEXT NOT NULL DEFAULT 'studio',
    version_qualifier TEXT NOT NULL DEFAULT '',
    version_aware_key TEXT NOT NULL DEFAULT '',
    isrc TEXT,
    identity_confidence FLOAT NOT NULL DEFAULT 0.84,
    identity_status TEXT NOT NULL DEFAULT 'provisional',
    schema_version TEXT NOT NULL DEFAULT 'tm.recording/v1',
    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS recording_platform_identities (
    platform_identity_id TEXT PRIMARY KEY,
    recording_id TEXT NOT NULL REFERENCES recording_identities(recording_id) ON DELETE CASCADE,
    platform TEXT NOT NULL,
    external_track_id TEXT,
    external_album_id TEXT,
    external_artist_id TEXT,
    source_metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    matching_method TEXT NOT NULL DEFAULT 'strict_metadata',
    matching_confidence FLOAT NOT NULL DEFAULT 0.85,
    verification_status TEXT NOT NULL DEFAULT 'provisional',
    first_observed_at TIMESTAMPTZ DEFAULT NOW(),
    last_observed_at TIMESTAMPTZ DEFAULT NOW()
);

