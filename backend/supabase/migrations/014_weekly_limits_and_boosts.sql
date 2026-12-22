begin;

-- 0. Allow exact active-second Voice tracking ('voice_sec') in subscription_ai_usage.
alter table public.subscription_ai_usage
  drop constraint if exists subscription_ai_usage_feature_check;
alter table public.subscription_ai_usage
  add constraint subscription_ai_usage_feature_check
  check (feature in ('agent', 'voice', 'voice_sec', 'for_you', 'deep_research'));

-- 1. Paced Daily + Weekly + Monthly AI usage enforcement (UTC calendar day, ISO week, calendar month).
create or replace function public.consume_subscription_ai_usage_paced(
  p_user uuid,
  p_feature text,
  p_units integer,
  p_daily integer,
  p_weekly integer,
  p_monthly integer,
  p_consume boolean
) returns boolean language plpgsql set search_path = '' as $$
declare
  today date := (statement_timestamp() at time zone 'UTC')::date;
  week_start date := date_trunc('week', today::timestamp)::date;
  month_start date := date_trunc('month', today::timestamp)::date;
  scan_start date := least(week_start, month_start);
  daily_used bigint;
  weekly_used bigint;
  monthly_used bigint;
begin
  if p_units < 1 or p_daily < 0 or p_weekly < 0 or p_monthly < 0 then return false; end if;
  perform pg_advisory_xact_lock(hashtextextended(p_user::text || ':' || p_feature, 681));
  if p_feature = 'voice_sec' then
    -- Include both new exact-second rows ('voice_sec') and any legacy minute rows ('voice' * 60).
    select
      coalesce(sum(case when feature = 'voice' then units * 60 else units end) filter (where usage_date = today), 0),
      coalesce(sum(case when feature = 'voice' then units * 60 else units end) filter (where usage_date >= week_start), 0),
      coalesce(sum(case when feature = 'voice' then units * 60 else units end) filter (where usage_date >= month_start), 0)
    into daily_used, weekly_used, monthly_used
    from public.subscription_ai_usage
    where user_id = p_user
      and feature in ('voice_sec', 'voice')
      and usage_date >= scan_start
      and usage_date <= today;
  else
    select
      coalesce(sum(units) filter (where usage_date = today), 0),
      coalesce(sum(units) filter (where usage_date >= week_start), 0),
      coalesce(sum(units) filter (where usage_date >= month_start), 0)
    into daily_used, weekly_used, monthly_used
    from public.subscription_ai_usage
    where user_id = p_user
      and feature = p_feature
      and usage_date >= scan_start
      and usage_date <= today;
  end if;

  if daily_used + p_units > p_daily
     or weekly_used + p_units > p_weekly
     or monthly_used + p_units > p_monthly then
    return false;
  end if;

  if p_consume then
    insert into public.subscription_ai_usage as usage (user_id, usage_date, feature, units)
      values (p_user, today, p_feature, p_units)
      on conflict (user_id, usage_date, feature) do update set units = usage.units + excluded.units;
  end if;
  return true;
end;
$$;
revoke all on function public.consume_subscription_ai_usage_paced(uuid,text,integer,integer,integer,integer,boolean) from public, anon, authenticated;
grant execute on function public.consume_subscription_ai_usage_paced(uuid,text,integer,integer,integer,integer,boolean) to service_role;

-- 2. Google Play One-Time Boost Purchases (INAPP consumables valid for 30 days).
create table if not exists public.play_boost_purchases (
  token_hash text primary key,
  user_id uuid not null,
  product_id text not null check (product_id in ('tunemind_boost_voice', 'tunemind_boost_chat', 'tunemind_boost_ai')),
  voice_minutes_remaining integer not null default 0 check (voice_minutes_remaining >= 0),
  research_remaining integer not null default 0 check (research_remaining >= 0),
  purchased_at timestamptz not null default now(),
  expires_at timestamptz not null
);
alter table public.play_boost_purchases
  drop constraint if exists play_boost_purchases_product_id_check;
alter table public.play_boost_purchases
  add constraint play_boost_purchases_product_id_check
  check (product_id in ('tunemind_boost_voice', 'tunemind_boost_chat', 'tunemind_boost_ai'));
create index if not exists play_boost_owner_expiry
  on public.play_boost_purchases (user_id, expires_at);
alter table public.play_boost_purchases enable row level security;
revoke all on public.play_boost_purchases from public, anon, authenticated;
grant select, insert, update on public.play_boost_purchases to service_role;

-- 3. Idempotent credit of a verified Google Play boost purchase.
create or replace function public.record_play_boost_purchase(
  p_user uuid,
  p_hash text,
  p_product text,
  p_voice integer,
  p_research integer,
  p_expires timestamptz
) returns boolean language plpgsql set search_path = '' as $$
declare
  existing_owner uuid;
begin
  perform pg_advisory_xact_lock(hashtextextended('tunemind-play-boost:' || p_hash, 719));
  select user_id into existing_owner from public.play_boost_purchases where token_hash = p_hash;
  if existing_owner is not null then
    return existing_owner = p_user;
  end if;
  insert into public.play_boost_purchases (
    token_hash, user_id, product_id, voice_minutes_remaining, research_remaining, expires_at
  ) values (
    p_hash, p_user, p_product, greatest(0, p_voice), greatest(0, p_research), p_expires
  );
  return true;
end;
$$;
revoke all on function public.record_play_boost_purchase(uuid,text,text,integer,integer,timestamptz) from public, anon, authenticated;
grant execute on function public.record_play_boost_purchase(uuid,text,text,integer,integer,timestamptz) to service_role;

-- 4. Atomic consumption of active boost balance when daily/weekly/monthly plan cap is reached.
create or replace function public.consume_play_boost_usage(
  p_user uuid,
  p_feature text,
  p_units integer,
  p_consume boolean
) returns boolean language plpgsql set search_path = '' as $$
declare
  needed integer := p_units;
  available bigint := 0;
  rec record;
  take_now integer;
begin
  if p_units < 1 or p_feature not in ('voice', 'voice_sec', 'agent') then return false; end if;
  perform pg_advisory_xact_lock(hashtextextended('tunemind-play-boost-spend:' || p_user::text || ':' || p_feature, 733));

  if p_feature in ('voice', 'voice_sec') then
    if p_feature = 'voice_sec' then
      needed := greatest(1, ceil(p_units::numeric / 60.0)::integer);
    end if;
    select coalesce(sum(voice_minutes_remaining), 0) into available
      from public.play_boost_purchases
      where user_id = p_user and expires_at > now() and voice_minutes_remaining > 0;
    if available < needed then return false; end if;
    if not p_consume then return true; end if;
    for rec in
      select token_hash, voice_minutes_remaining from public.play_boost_purchases
      where user_id = p_user and expires_at > now() and voice_minutes_remaining > 0
      order by expires_at asc, purchased_at asc
    loop
      exit when needed <= 0;
      take_now := least(needed, rec.voice_minutes_remaining);
      update public.play_boost_purchases
        set voice_minutes_remaining = voice_minutes_remaining - take_now
        where token_hash = rec.token_hash;
      needed := needed - take_now;
    end loop;
    return needed <= 0;
  else
    select coalesce(sum(research_remaining), 0) into available
      from public.play_boost_purchases
      where user_id = p_user and expires_at > now() and research_remaining > 0;
    if available < needed then return false; end if;
    if not p_consume then return true; end if;
    for rec in
      select token_hash, research_remaining from public.play_boost_purchases
      where user_id = p_user and expires_at > now() and research_remaining > 0
      order by expires_at asc, purchased_at asc
    loop
      exit when needed <= 0;
      take_now := least(needed, rec.research_remaining);
      update public.play_boost_purchases
        set research_remaining = research_remaining - take_now
        where token_hash = rec.token_hash;
      needed := needed - take_now;
    end loop;
    return needed <= 0;
  end if;
end;
$$;
revoke all on function public.consume_play_boost_usage(uuid,text,integer,boolean) from public, anon, authenticated;
grant execute on function public.consume_play_boost_usage(uuid,text,integer,boolean) to service_role;

commit;
