-- TuneMind Retention & Connection Engine V1
-- Consent-based Musical Compatibility, Private Music Circles, Artist Following, and Retention Analytics.
-- RLS enabled with zero public policies; server uses SUPABASE_SERVICE_ROLE_KEY with verified JWT auth.

create table if not exists compatibility_invites (
  code text primary key,
  inviter_user_id text not null,
  inviter_display_name text,
  period_label text not null,
  inviter_summary_json jsonb not null,
  inviter_consented_at timestamptz not null default now(),
  expires_at timestamptz not null,
  consumed_at timestamptz,
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);

create index if not exists compat_invites_inviter_idx on compatibility_invites (inviter_user_id);

create table if not exists compatibility_comparisons (
  id uuid primary key default gen_random_uuid(),
  invite_code text references compatibility_invites(code) on delete set null,
  user_a_id text not null,
  user_b_id text not null,
  user_a_name text,
  user_b_name text,
  model_version text not null default 'compat-v1.0',
  period_label text not null,
  result_json jsonb not null,
  user_a_consented_at timestamptz not null,
  user_b_consented_at timestamptz not null,
  created_at timestamptz not null default now()
);

create index if not exists compat_comp_users_idx on compatibility_comparisons (user_a_id, user_b_id);

create table if not exists music_circles (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  owner_user_id text not null,
  max_members int not null default 20,
  created_at timestamptz not null default now()
);

create table if not exists circle_members (
  circle_id uuid not null references music_circles(id) on delete cascade,
  user_id text not null,
  display_name text,
  role text not null default 'member' check (role in ('owner', 'member')),
  summary_json jsonb,
  consented_at timestamptz not null default now(),
  joined_at timestamptz not null default now(),
  primary key (circle_id, user_id)
);

create table if not exists circle_invites (
  code text primary key,
  circle_id uuid not null references music_circles(id) on delete cascade,
  created_by_user_id text not null,
  expires_at timestamptz not null,
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists circle_reports (
  id bigint generated always as identity primary key,
  circle_id uuid not null references music_circles(id) on delete cascade,
  reporter_user_id text not null,
  reason text not null,
  created_at timestamptz not null default now()
);

create table if not exists user_followed_artists (
  user_id text not null,
  artist_key text not null,
  artist_name text not null,
  followed_at timestamptz not null default now(),
  primary key (user_id, artist_key)
);

create table if not exists retention_analytics_events (
  id bigint generated always as identity primary key,
  event_type text not null,
  surface text,
  metadata_tag text,
  created_at timestamptz not null default now()
);

create index if not exists retention_events_type_idx on retention_analytics_events (event_type, created_at desc);

alter table compatibility_invites enable row level security;
alter table compatibility_comparisons enable row level security;
alter table music_circles enable row level security;
alter table circle_members enable row level security;
alter table circle_invites enable row level security;
alter table circle_reports enable row level security;
alter table user_followed_artists enable row level security;
alter table retention_analytics_events enable row level security;
