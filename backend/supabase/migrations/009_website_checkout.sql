begin;

create table if not exists public.website_payment_orders (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  request_id uuid not null,
  tier text not null check (tier in ('PRO','ULTRA')),
  amount_kes integer not null check (amount_kes > 0),
  currency text not null default 'KES' check (currency = 'KES'),
  allowance jsonb not null,
  provider text not null default 'payhero',
  provider_ref text,
  receipt text,
  reversal_reference text,
  reversed_at timestamptz,
  state text not null default 'dispatching' check (state in ('dispatching','unknown','pending','paid','failed','review','reversed')),
  next_check_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  unique (user_id, request_id),
  unique (provider, provider_ref),
  unique (provider, receipt)
);
create unique index if not exists website_payment_orders_one_open
  on public.website_payment_orders (user_id)
  where state in ('dispatching','unknown','pending','review');

create table if not exists public.website_subscription_periods (
  order_id uuid primary key references public.website_payment_orders(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  tier text not null check (tier in ('PRO','ULTRA')),
  allowance jsonb not null,
  activated_at timestamptz not null default now(),
  starts_at timestamptz not null,
  expires_at timestamptz not null check (expires_at > starts_at),
  revoked_at timestamptz,
  renewal_mode text not null default 'manual' check (renewal_mode = 'manual')
);
create index if not exists website_subscription_periods_user
  on public.website_subscription_periods (user_id, expires_at desc);

alter table public.website_payment_orders enable row level security;
alter table public.website_subscription_periods enable row level security;
revoke all on public.website_payment_orders, public.website_subscription_periods from public, anon, authenticated;
grant select, insert, update on public.website_payment_orders, public.website_subscription_periods to service_role;

create or replace function public.activate_website_subscription(
  p_order uuid, p_provider_ref text, p_receipt text, p_amount_kes integer
) returns text language plpgsql set search_path = '' as $$
declare
  payment public.website_payment_orders%rowtype;
  active_end timestamptz;
  start_at timestamptz;
begin
  select * into payment from public.website_payment_orders where id = p_order for update;
  if not found then return 'missing'; end if;
  if payment.state = 'paid' then return 'paid'; end if;
  if payment.state <> 'pending' or payment.provider_ref is distinct from p_provider_ref
     or payment.amount_kes <> p_amount_kes or p_receipt is null or p_receipt = '' then return 'invalid'; end if;
  perform pg_advisory_xact_lock(hashtextextended(payment.user_id::text, 913));
  if exists (
    select 1 from public.user_subscriptions s where s.user_id = payment.user_id::text
      and s.tier <> 'FREE' and (s.current_period_end is null or s.current_period_end > now())
  ) or exists (
    select 1 from public.website_subscription_periods p where p.user_id = payment.user_id
      and p.tier <> payment.tier and p.expires_at > now() and p.revoked_at is null
  ) then
    update public.website_payment_orders set state = 'review', receipt = p_receipt where id = p_order;
    return 'review';
  end if;
  select max(expires_at) into active_end from public.website_subscription_periods
    where user_id = payment.user_id and revoked_at is null and tier = payment.tier;
  start_at := greatest(now(),active_end);
  insert into public.website_subscription_periods (order_id,user_id,tier,allowance,starts_at,expires_at)
    values (payment.id,payment.user_id,payment.tier,payment.allowance,start_at,
      ((start_at at time zone 'Africa/Nairobi') + interval '1 month') at time zone 'Africa/Nairobi');
  update public.website_payment_orders set state = 'paid', receipt = p_receipt where id = p_order;
  return 'paid';
exception when unique_violation then
  update public.website_payment_orders set state = 'review' where id = p_order and state = 'pending';
  return 'review';
end;
$$;
revoke all on function public.activate_website_subscription(uuid,text,text,integer) from public, anon, authenticated;
grant execute on function public.activate_website_subscription(uuid,text,text,integer) to service_role;

-- A billing operator calls this only after confirming a full refund or reversal with PayHero.
create or replace function public.record_website_payment_reversal(
  p_order uuid, p_receipt text, p_reversal_reference text
) returns boolean language plpgsql set search_path = '' as $$
declare
  payment public.website_payment_orders%rowtype;
begin
  select * into payment from public.website_payment_orders where id = p_order for update;
  if not found or p_receipt is null or payment.receipt is distinct from p_receipt
     or nullif(btrim(p_reversal_reference), '') is null then return false; end if;
  if payment.state = 'reversed' then return payment.reversal_reference = p_reversal_reference; end if;
  if payment.state not in ('paid','review') then return false; end if;
  perform pg_advisory_xact_lock(hashtextextended(payment.user_id::text, 913));
  update public.website_subscription_periods set revoked_at = now() where order_id = p_order;
  update public.website_payment_orders set state = 'reversed', reversal_reference = p_reversal_reference,
    reversed_at = now() where id = p_order;
  return true;
end;
$$;
revoke all on function public.record_website_payment_reversal(uuid,text,text) from public, anon, authenticated;
grant execute on function public.record_website_payment_reversal(uuid,text,text) to service_role;

commit;
