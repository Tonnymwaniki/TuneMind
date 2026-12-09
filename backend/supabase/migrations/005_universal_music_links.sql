-- TuneMind Universal Music Links V1
-- Stores ONLY permitted recording metadata and validated platform references.
-- Never stores sharer listening history, duration, account IDs, or private profile data.
-- RLS enabled with zero public policies; server uses SUPABASE_SERVICE_ROLE_KEY exclusively.

create table if not exists universal_music_links (
  slug text primary key,
  recording_id text not null unique,
  canonical_title text not null,
  primary_artist text not null,
  album_name text,
  recording_version text not null default 'studio',
  duration_ms int,
  isrc text,
  provider_links_json jsonb not null default '[]'::jsonb,
  visit_count int not null default 0,
  cta_click_count int not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index if not exists universal_music_links_rec_idx on universal_music_links (recording_id);

create table if not exists universal_link_broken_reports (
  id bigint generated always as identity primary key,
  slug text not null references universal_music_links(slug) on delete cascade,
  provider_id text not null,
  reason text not null default 'broken_or_mismatch',
  created_at timestamptz not null default now()
);

create table if not exists universal_link_analytics_events (
  id bigint generated always as identity primary key,
  event_type text not null,
  slug text,
  provider_id text,
  match_state text,
  created_at timestamptz not null default now()
);

create index if not exists universal_link_analytics_type_idx on universal_link_analytics_events (event_type, created_at desc);

alter table universal_music_links enable row level security;
alter table universal_link_broken_reports enable row level security;
alter table universal_link_analytics_events enable row level security;
