begin;
create table if not exists public.product_analytics_consent (
  user_id uuid primary key references auth.users(id) on delete cascade,
  opted_in_at timestamptz not null default now(),
  refreshed_at timestamptz not null default now()
);
create table if not exists public.product_analytics_sent (
  event_id uuid primary key,
  user_id uuid not null references public.product_analytics_consent(user_id) on delete cascade,
  created_at timestamptz not null default now()
);
create index if not exists product_analytics_sent_user on public.product_analytics_sent(user_id);
alter table public.product_analytics_consent enable row level security;
alter table public.product_analytics_sent enable row level security;
revoke all on public.product_analytics_consent, public.product_analytics_sent from public, anon, authenticated;
grant select,insert,update,delete on public.product_analytics_consent, public.product_analytics_sent to service_role;
commit;
