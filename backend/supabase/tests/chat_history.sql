begin;

do $$
declare
  first_owner uuid := gen_random_uuid();
  second_owner uuid := gen_random_uuid();
  thread_id uuid := gen_random_uuid();
  create_id uuid := gen_random_uuid();
  edit_id uuid := gen_random_uuid();
  stale_id uuid := gen_random_uuid();
  delete_id uuid := gen_random_uuid();
  row_value public.chat_conversations;
begin
  insert into auth.users (id) values (first_owner), (second_owner);
  select * into strict row_value from save_chat_conversation(first_owner, thread_id, 0, create_id, '{"title":"Original"}', false);
  if row_value.revision <> 1 or row_value.mutation_id <> create_id then
    raise exception 'Initial import was not acknowledged';
  end if;

  select * into strict row_value from save_chat_conversation(first_owner, thread_id, 0, create_id, '{"title":"Original"}', false);
  if row_value.revision <> 1 then raise exception 'Import was duplicated on retry'; end if;

  perform save_chat_conversation(second_owner, thread_id, 0, gen_random_uuid(), '{"title":"Other account"}', false);
  perform save_chat_conversation(first_owner, thread_id, 1, edit_id, '{"title":"Edited"}', false);
  select * into strict row_value from save_chat_conversation(first_owner, thread_id, 1, stale_id, '{"title":"Stale"}', false);
  if row_value.mutation_id <> edit_id or row_value.document->>'title' <> 'Edited' then
    raise exception 'A stale client overwrote a newer document';
  end if;

  perform save_chat_conversation(first_owner, thread_id, 2, delete_id, null, true);
  select * into strict row_value from save_chat_conversation(first_owner, thread_id, 3, stale_id, '{"title":"Restored"}', false);
  if not row_value.deleted or row_value.document is not null then
    raise exception 'An old client restored a deleted conversation';
  end if;
  if (select document->>'title' from public.chat_conversations where user_id = second_owner and id = thread_id)
    is distinct from 'Other account' then
    raise exception 'Two accounts shared a conversation';
  end if;
  perform clear_chat_conversations(first_owner);
  if exists (select 1 from public.chat_conversations where user_id = second_owner and deleted) then
    raise exception 'Clearing Chat touched a different account';
  end if;
  delete from auth.users where id = first_owner;
  if exists (select 1 from public.chat_conversations where user_id = first_owner) then
    raise exception 'Account deletion did not cascade to Chat';
  end if;

  if has_function_privilege('anon', 'public.save_chat_conversation(uuid, uuid, bigint, uuid, jsonb, boolean)', 'execute')
    or has_function_privilege('authenticated', 'public.save_chat_conversation(uuid, uuid, bigint, uuid, jsonb, boolean)', 'execute') then
    raise exception 'A browser role can call the owner-scoped write function directly';
  end if;
end;
$$;

rollback;
