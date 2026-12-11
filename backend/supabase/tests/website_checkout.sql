-- Run in a disposable local database after migration 009. Rolls back fixture data.
begin;

do $$
declare
  owner uuid := gen_random_uuid();
  first_order uuid;
  renewal uuid;
  first_end timestamptz;
begin
  insert into auth.users(id) values (owner);
  insert into public.website_payment_orders(user_id,request_id,tier,amount_kes,allowance,state,provider_ref)
    values (owner,gen_random_uuid(),'PRO',10,'{"version":"fixture"}','pending','fixture-first') returning id into first_order;
  begin
    insert into public.website_payment_orders(user_id,request_id,tier,amount_kes,allowance)
      values (owner,gen_random_uuid(),'PRO',10,'{}');
    raise exception 'second open order was accepted';
  exception when unique_violation then null;
  end;
  assert public.activate_website_subscription(first_order,'wrong','receipt-first',10) = 'invalid';
  assert public.activate_website_subscription(first_order,'fixture-first','receipt-first',9) = 'invalid';
  assert public.activate_website_subscription(first_order,'fixture-first','receipt-first',10) = 'paid';
  assert public.activate_website_subscription(first_order,'fixture-first','receipt-first',10) = 'paid';
  assert (select count(*) from public.website_subscription_periods where user_id = owner) = 1;
  select expires_at into first_end from public.website_subscription_periods where order_id = first_order;
  insert into public.website_payment_orders(user_id,request_id,tier,amount_kes,allowance,state,provider_ref)
    values (owner,gen_random_uuid(),'PRO',10,'{"version":"fixture"}','pending','fixture-renewal') returning id into renewal;
  assert public.activate_website_subscription(renewal,'fixture-renewal','receipt-first',10) = 'review';
  update public.website_payment_orders set state = 'pending' where id = renewal;
  assert public.activate_website_subscription(renewal,'fixture-renewal','receipt-renewal',10) = 'paid';
  assert (select starts_at = first_end from public.website_subscription_periods where order_id = renewal);
  assert not public.record_website_payment_reversal(first_order,'wrong','reversal-fixture');
  assert public.record_website_payment_reversal(first_order,'receipt-first','reversal-fixture');
  assert public.record_website_payment_reversal(first_order,'receipt-first','reversal-fixture');
  assert (select revoked_at is not null from public.website_subscription_periods where order_id = first_order);
  assert not has_table_privilege('authenticated','public.website_payment_orders','SELECT');
  assert not has_function_privilege('authenticated','public.activate_website_subscription(uuid,text,text,integer)','EXECUTE');
end;
$$;

rollback;
