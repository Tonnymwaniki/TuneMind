-- TuneMind Viral Wrap Engine: Optional Public Wrap Shares & Privacy-Preserving Growth Analytics
-- RLS enabled with zero public policies; server uses SUPABASE_SERVICE_ROLE_KEY exclusively.

create table if not exists public_wrap_shares (
  slug text primary key,
  snapshot_version int not null default 1,
  period_type text not null check (period_type in ('mini', 'sunday', 'monthly', 'yearly')),
  period_label text not null,
  date_range_label text not null,
  display_name text,
  theme_id text not null default 'molten_amber',
  brand_phrase text not null default 'Your music. Your story.',
  cards_json jsonb not null default '[]'::jsonb,
  dna_json jsonb,
  revoke_token_hash text not null,
  expires_at timestamptz,
  revoked_at timestamptz,
  view_count int not null default 0,
  cta_click_count int not null default 0,
  created_at timestamptz not null default now()
);

create index if not exists public_wrap_shares_expires_idx on public_wrap_shares (expires_at);
create index if not exists public_wrap_shares_created_idx on public_wrap_shares (created_at desc);

create table if not exists wrap_growth_events (
  id bigint generated always as identity primary key,
  event_type text not null,
  period_type text,
  card_category text,
  share_slug text,
  campaign_id text,
  created_at timestamptz not null default now()
);

create index if not exists wrap_growth_events_type_created_idx on wrap_growth_events (event_type, created_at desc);

alter table public_wrap_shares enable row level security;
alter table wrap_growth_events enable row level security;
