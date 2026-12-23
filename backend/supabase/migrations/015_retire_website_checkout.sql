-- Preserve historical receipts and account-deletion cascades. No legacy
-- checkout may activate or change an entitlement after the Play cutover.
begin;
drop function if exists public.activate_website_subscription(uuid,text,text,integer);
drop function if exists public.record_website_payment_reversal(uuid,text,text);
revoke insert, update, delete on table
  public.website_payment_orders, public.website_subscription_periods
  from service_role, authenticated, anon, public;
commit;
