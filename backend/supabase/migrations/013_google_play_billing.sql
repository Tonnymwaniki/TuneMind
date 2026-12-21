begin;

create table public.play_billing_accounts (
  account_hash text primary key,
  user_id uuid not null unique
);
alter table public.play_billing_accounts enable row level security;
revoke all on public.play_billing_accounts from public, anon, authenticated;
grant select, insert on public.play_billing_accounts to service_role;

-- Only the backend can read token ciphertext and write verified Play state.
create table public.play_subscription_purchases (
  token_hash text primary key,
  user_id uuid not null,
  token_ciphertext text not null,
  product_id text not null,
  base_plan_id text not null,
  state text not null,
  expires_at timestamptz,
  auto_renewing boolean not null default false,
  acknowledged boolean not null default false,
  verified_at timestamptz not null,
  last_attempt_at timestamptz not null default now(),
  superseded boolean not null default false,
  constraint play_subscription_product check (
    (product_id = 'tunemind_pro' and base_plan_id = 'pro-monthly') or
    (product_id = 'tunemind_ultra' and base_plan_id = 'ultra-monthly')
  )
);
create index play_subscription_owner on public.play_subscription_purchases(user_id, verified_at);
create index play_subscription_due on public.play_subscription_purchases(last_attempt_at)
  where not superseded;
alter table public.play_subscription_purchases enable row level security;
revoke all on public.play_subscription_purchases from anon, authenticated, public;
grant select, insert, update on public.play_subscription_purchases to service_role;

create function public.record_play_subscription(
  p_user uuid, p_hash text, p_ciphertext text, p_product text, p_plan text,
  p_state text, p_expiry timestamptz, p_renew boolean, p_acknowledged boolean,
  p_checked timestamptz, p_linked_hash text
) returns boolean language plpgsql set search_path = '' as $$
begin
  -- Serialize token claims and replacements, including claims on another account.
  perform pg_advisory_xact_lock(hashtextextended('tunemind-play-ownership', 417));
  if exists (select 1 from public.play_subscription_purchases
    where token_hash in (p_hash,p_linked_hash) and user_id <> p_user) then
    return false;
  end if;
  insert into public.play_subscription_purchases as purchase (
    token_hash,user_id,token_ciphertext,product_id,base_plan_id,state,expires_at,
    auto_renewing,acknowledged,verified_at
  ) values (
    p_hash,p_user,p_ciphertext,p_product,p_plan,p_state,p_expiry,p_renew,p_acknowledged,p_checked
  )
  on conflict (token_hash) do update set
    product_id=excluded.product_id, base_plan_id=excluded.base_plan_id,
    state=excluded.state, expires_at=excluded.expires_at,
    auto_renewing=excluded.auto_renewing, acknowledged=excluded.acknowledged,
    verified_at=excluded.verified_at
  where purchase.verified_at <= excluded.verified_at;
  if p_acknowledged and p_state in (
    'SUBSCRIPTION_STATE_ACTIVE','SUBSCRIPTION_STATE_IN_GRACE_PERIOD','SUBSCRIPTION_STATE_CANCELED'
  ) and p_expiry > now() then
    update public.play_subscription_purchases set superseded=true
      where token_hash=p_linked_hash and token_hash<>p_hash and user_id=p_user;
  end if;
  return true;
end;
$$;
revoke all on function public.record_play_subscription(uuid,text,text,text,text,text,timestamptz,boolean,boolean,timestamptz,text) from public, anon, authenticated;
grant execute on function public.record_play_subscription(uuid,text,text,text,text,text,timestamptz,boolean,boolean,timestamptz,text) to service_role;

create table public.subscription_ai_usage (
  user_id uuid not null,
  usage_date date not null,
  feature text not null check (feature in ('agent','voice','for_you','deep_research')),
  units integer not null check (units > 0),
  primary key (user_id, usage_date, feature)
);
alter table public.subscription_ai_usage enable row level security;
revoke all on public.subscription_ai_usage from public, anon, authenticated;
grant select, insert, update on public.subscription_ai_usage to service_role;

-- Keep a stable local-midnight calendar across devices and prevent alternating
-- device time zones from producing several daily drops.
create table public.for_you_billing_calendars (
  user_id uuid primary key,
  time_zone text not null
);
alter table public.for_you_billing_calendars enable row level security;
revoke all on public.for_you_billing_calendars from public, anon, authenticated;
grant select, insert on public.for_you_billing_calendars to service_role;

create function public.for_you_billing_zone(p_user uuid, p_zone text)
returns text language plpgsql set search_path = '' as $$
begin
  perform now() at time zone p_zone;
  insert into public.for_you_billing_calendars (user_id,time_zone)
    values (p_user,p_zone) on conflict (user_id) do nothing;
  return (select time_zone from public.for_you_billing_calendars where user_id=p_user);
end;
$$;
revoke all on function public.for_you_billing_zone(uuid,text) from public, anon, authenticated;
grant execute on function public.for_you_billing_zone(uuid,text) to service_role;

create function public.consume_subscription_ai_usage(
  p_user uuid, p_feature text, p_units integer, p_daily integer, p_monthly integer,
  p_consume boolean
) returns boolean language plpgsql set search_path = '' as $$
declare
  today date := (statement_timestamp() at time zone 'UTC')::date;
  daily_used bigint;
  monthly_used bigint;
begin
  if p_units < 1 or p_daily < 0 or p_monthly < 0 then return false; end if;
  perform pg_advisory_xact_lock(hashtextextended(p_user::text || ':' || p_feature, 681));
  select coalesce(sum(units) filter (where usage_date=today),0),coalesce(sum(units),0)
    into daily_used,monthly_used from public.subscription_ai_usage
    where user_id=p_user and feature=p_feature
      and usage_date >= date_trunc('month',today::timestamp)::date and usage_date<=today;
  if daily_used+p_units > p_daily or monthly_used+p_units > p_monthly then return false; end if;
  if p_consume then
    insert into public.subscription_ai_usage as usage (user_id,usage_date,feature,units)
      values (p_user,today,p_feature,p_units)
      on conflict (user_id,usage_date,feature) do update set units=usage.units+excluded.units;
  end if;
  return true;
end;
$$;
revoke all on function public.consume_subscription_ai_usage(uuid,text,integer,integer,integer,boolean) from public, anon, authenticated;
grant execute on function public.consume_subscription_ai_usage(uuid,text,integer,integer,integer,boolean) to service_role;

create function public.commit_metered_for_you_drop(
  p_user uuid, p_day text, p_payload jsonb, p_monthly integer
) returns jsonb language plpgsql set search_path = '' as $$
declare
  result jsonb;
  local_day text;
begin
  select to_char((statement_timestamp() at time zone time_zone)::date,'YYYY-MM-DD') || '@12AM'
    into local_day from public.for_you_billing_calendars where user_id = p_user;
  if local_day is distinct from p_day then
    raise exception using errcode='P0003', message='For You day changed';
  end if;
  result := public.commit_for_you_drop(p_user, p_day, p_payload);
  if result->>'_newDrop' = 'true' and p_payload->>'isAiGenerated' = 'true' and
    not public.consume_subscription_ai_usage(p_user,'for_you',1,p_monthly,p_monthly,true)
  then
    -- Abort both the new drop and any seen-track writes in the originating transaction.
    raise exception using errcode='P0002', message='For You allowance reached';
  end if;
  return result;
end;
$$;
revoke all on function public.commit_metered_for_you_drop(uuid,text,jsonb,integer) from public, anon, authenticated;
grant execute on function public.commit_metered_for_you_drop(uuid,text,jsonb,integer) to service_role;

commit;
