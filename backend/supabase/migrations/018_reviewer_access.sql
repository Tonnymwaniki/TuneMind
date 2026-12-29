-- No accounts are enrolled by this migration. Admin membership is maintained by the DB owner.
begin;
create schema if not exists tunemind_review;
revoke all on schema tunemind_review from public, anon, authenticated, service_role;
create table if not exists tunemind_review.admins (
  user_id uuid primary key references auth.users(id) on delete cascade
);
create table if not exists tunemind_review.grants (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  issued_by uuid not null check (issued_by <> user_id),
  issued_at timestamptz not null,
  expires_at timestamptz not null check (expires_at = issued_at + interval '168 hours'),
  revoked_at timestamptz,
  revoked_by uuid,
  check ((revoked_at is null) = (revoked_by is null))
);
create index if not exists reviewer_owner_expiry on tunemind_review.grants(user_id,expires_at desc)
  where revoked_at is null;
alter table tunemind_review.admins enable row level security;
alter table tunemind_review.grants enable row level security;
revoke all on tunemind_review.admins, tunemind_review.grants from public, anon, authenticated, service_role;

-- Only an authenticated, explicitly allowlisted administrator can mutate grants.
create or replace function public.manage_reviewer_grant(p_action text,p_user uuid,p_grant uuid default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  actor uuid := auth.uid();
  item tunemind_review.grants%rowtype;
  stamp timestamptz;
begin
  if actor is null or actor = p_user or not exists (
      select 1 from tunemind_review.admins where user_id = actor
  ) then raise insufficient_privilege; end if;
  if p_user is null then raise invalid_parameter_value; end if;
  perform pg_advisory_xact_lock(hashtextextended(p_user::text,18));
  stamp := date_trunc('milliseconds',clock_timestamp());
  if p_action = 'issue' and p_grant is null then
    select * into item from tunemind_review.grants
      where user_id=p_user and revoked_at is null and expires_at>stamp
      order by expires_at desc limit 1;
    if not found then
      insert into tunemind_review.grants(user_id,issued_by,issued_at,expires_at)
        values(p_user,actor,stamp,stamp+interval '168 hours') returning * into item;
    end if;
  elsif p_action = 'revoke' and p_grant is not null then
    update tunemind_review.grants set revoked_at=stamp,revoked_by=actor
      where user_id=p_user and id=p_grant and revoked_at is null and expires_at>stamp
      returning * into item;
    if not found then raise exception 'No matching active grant'; end if;
  else raise invalid_parameter_value;
  end if;
  return to_jsonb(item);
end;
$$;

create or replace function public.active_reviewer_grant(p_user uuid)
returns jsonb language sql security definer set search_path = '' as $$
  select jsonb_build_object('id',id,'userId',user_id,
    'issuedAtMs',floor(extract(epoch from issued_at)*1000),
    'expiresAtMs',floor(extract(epoch from expires_at)*1000))
  from tunemind_review.grants where user_id=p_user and revoked_at is null
    and issued_at <= statement_timestamp() and expires_at > statement_timestamp()
  order by expires_at desc limit 1
$$;

-- Authorize again at debit time. Never fall back to an unpaced debit for a review.
create or replace function public.consume_reviewer_ai_usage(
  p_user uuid,p_grant uuid,p_feature text,p_units integer,p_daily integer,
  p_weekly integer,p_monthly integer,p_consume boolean
) returns boolean language plpgsql security definer set search_path = '' as $$
begin
  perform pg_advisory_xact_lock(hashtextextended(p_user::text,18));
  if not exists(select 1 from tunemind_review.grants where id=p_grant and user_id=p_user
      and revoked_at is null and issued_at<=clock_timestamp() and expires_at>clock_timestamp())
    then return false; end if;
  return public.consume_subscription_ai_usage_paced(p_user,p_feature,p_units,p_daily,p_weekly,p_monthly,p_consume);
end;
$$;
revoke all on function public.manage_reviewer_grant(text,uuid,uuid) from public,anon,authenticated,service_role;
grant execute on function public.manage_reviewer_grant(text,uuid,uuid) to authenticated;
revoke all on function public.active_reviewer_grant(uuid),
  public.consume_reviewer_ai_usage(uuid,uuid,text,integer,integer,integer,integer,boolean)
  from public,anon,authenticated;
grant execute on function public.active_reviewer_grant(uuid),
  public.consume_reviewer_ai_usage(uuid,uuid,text,integer,integer,integer,integer,boolean)
  to service_role;
commit;
