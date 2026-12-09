create table if not exists public.chat_conversations (
  user_id uuid not null references auth.users(id) on delete cascade,
  id uuid not null,
  revision bigint not null default 1,
  mutation_id uuid not null,
  document jsonb,
  deleted boolean not null default false,
  updated_at timestamptz not null default now(),
  primary key (user_id, id),
  check (deleted = (document is null))
);

create index if not exists chat_conversations_owner_updated
  on public.chat_conversations (user_id, updated_at desc, id);

create table if not exists public.chat_preferences (
  user_id uuid primary key references auth.users(id) on delete cascade,
  show_activity boolean not null default true,
  show_summary boolean not null default false,
  region text not null default 'GLOBAL',
  check (region = 'GLOBAL' or region ~ '^[A-Z]{2}$')
);
alter table public.chat_preferences add column if not exists show_summary boolean not null default false;

alter table public.chat_conversations enable row level security;
alter table public.chat_preferences enable row level security;

-- The API supplies the verified owner; clients cannot invoke this operation directly.
create or replace function public.save_chat_conversation(
  p_user_id uuid, p_id uuid, p_revision bigint, p_mutation_id uuid,
  p_document jsonb, p_deleted boolean
)
returns setof public.chat_conversations
language plpgsql
set search_path = ''
as $$
begin
  if p_revision = 0 then
    insert into public.chat_conversations (user_id, id, mutation_id, document, deleted)
    values (p_user_id, p_id, p_mutation_id, p_document, p_deleted)
    on conflict (user_id, id) do nothing;
  else
    update public.chat_conversations
    set revision = revision + 1, mutation_id = p_mutation_id,
        document = p_document, deleted = p_deleted, updated_at = now()
    where user_id = p_user_id and id = p_id and revision = p_revision
      and mutation_id <> p_mutation_id and not deleted;
  end if;

  return query
    select * from public.chat_conversations
    where user_id = p_user_id and id = p_id;
end;
$$;

revoke all on function public.save_chat_conversation(uuid, uuid, bigint, uuid, jsonb, boolean)
  from public, anon, authenticated;
grant execute on function public.save_chat_conversation(uuid, uuid, bigint, uuid, jsonb, boolean)
  to service_role;

create or replace function public.clear_chat_conversations(p_user_id uuid)
returns void
language sql
set search_path = ''
as $$
  update public.chat_conversations
  set revision = revision + 1, mutation_id = pg_catalog.gen_random_uuid(),
      document = null, deleted = true, updated_at = now()
  where user_id = p_user_id and not deleted;
$$;

revoke all on function public.clear_chat_conversations(uuid) from public, anon, authenticated;
grant execute on function public.clear_chat_conversations(uuid) to service_role;
