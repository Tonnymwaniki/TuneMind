-- 7-Day No-Card Discovery Free Trial for all new & existing non-subscribed TuneMind users.
-- Enforces strictly ONE 7-day trial per Supabase account AND ONE trial per hashed Android device.
begin;

create table if not exists public.discovery_free_trials (
  user_id uuid primary key references auth.users(id) on delete cascade,
  device_hash text,
  started_at timestamptz not null default now(),
  ends_at timestamptz not null check (ends_at > started_at and ends_at <= started_at + interval '192 hours'),
  created_at timestamptz not null default now()
);

create unique index if not exists discovery_free_trials_device_unique
  on public.discovery_free_trials (device_hash)
  where device_hash is not null;

create index if not exists discovery_free_trials_ends_idx
  on public.discovery_free_trials (ends_at desc);

alter table public.discovery_free_trials enable row level security;
revoke all on public.discovery_free_trials from public, anon, authenticated;
grant select, insert on public.discovery_free_trials to service_role;

-- Atomic claim-or-read RPC:
-- 1. If the user already has a trial row, returns it (active or expired).
-- 2. If p_auto_claim is true and p_device_hash has not been claimed by another user, grants a fresh 7-day trial.
-- 3. Otherwise returns ineligible without mutating.
create or replace function public.claim_or_get_discovery_trial(
  p_user uuid,
  p_device_hash text default null,
  p_days integer default 7,
  p_auto_claim boolean default true
) returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  rec public.discovery_free_trials%rowtype;
  now_ts timestamptz := date_trunc('milliseconds', clock_timestamp());
  clean_device text := nullif(trim(coalesce(p_device_hash, '')), '');
  clamped_days integer := least(7, greatest(1, coalesce(p_days, 7)));
  existing_device_owner uuid;
begin
  if p_user is null then
    raise invalid_parameter_value;
  end if;

  perform pg_advisory_xact_lock(hashtextextended('tunemind-discovery-trial-user:' || p_user::text, 811));
  if clean_device is not null then
    perform pg_advisory_xact_lock(hashtextextended('tunemind-discovery-trial-dev:' || clean_device, 823));
  end if;

  select * into rec from public.discovery_free_trials where user_id = p_user;
  if found then
    return jsonb_build_object(
      'userId', rec.user_id,
      'startedAtMs', floor(extract(epoch from rec.started_at) * 1000),
      'endsAtMs', floor(extract(epoch from rec.ends_at) * 1000),
      'active', (rec.started_at <= now_ts and now_ts < rec.ends_at),
      'claimedNow', false,
      'reason', case when now_ts < rec.ends_at then 'active' else 'expired' end
    );
  end if;

  if not p_auto_claim then
    return jsonb_build_object('active', false, 'claimedNow', false, 'reason', 'not_claimed');
  end if;

  if clean_device is not null then
    select user_id into existing_device_owner
      from public.discovery_free_trials
      where device_hash = clean_device
      limit 1;
    if existing_device_owner is not null and existing_device_owner <> p_user then
      return jsonb_build_object('active', false, 'claimedNow', false, 'reason', 'device_already_claimed');
    end if;
  end if;

  insert into public.discovery_free_trials (user_id, device_hash, started_at, ends_at)
  values (p_user, clean_device, now_ts, now_ts + make_interval(days => clamped_days))
  returning * into rec;

  return jsonb_build_object(
    'userId', rec.user_id,
    'startedAtMs', floor(extract(epoch from rec.started_at) * 1000),
    'endsAtMs', floor(extract(epoch from rec.ends_at) * 1000),
    'active', true,
    'claimedNow', true,
    'reason', 'active'
  );
end;
$$;

revoke all on function public.claim_or_get_discovery_trial(uuid, text, integer, boolean) from public, anon, authenticated;
grant execute on function public.claim_or_get_discovery_trial(uuid, text, integer, boolean) to service_role;

commit;
