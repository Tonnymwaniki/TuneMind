begin;

create table if not exists public.chat_listening_journeys (
  user_id uuid primary key references auth.users(id) on delete cascade,
  revision bigint not null default 1,
  mutation_id uuid not null,
  document jsonb not null
);

alter table public.chat_listening_journeys enable row level security;
revoke all on public.chat_listening_journeys from public, anon, authenticated;
grant select, insert, update on public.chat_listening_journeys to service_role;

create or replace function public.save_chat_listening_journey(
  p_user_id uuid, p_revision bigint, p_mutation_id uuid, p_document jsonb
)
returns setof public.chat_listening_journeys
language plpgsql
set search_path = ''
as $$
begin
  if p_revision = 0 then
    insert into public.chat_listening_journeys (user_id, mutation_id, document)
    values (p_user_id, p_mutation_id, p_document)
    on conflict (user_id) do nothing;
  else
    update public.chat_listening_journeys
    set revision = revision + 1, mutation_id = p_mutation_id, document = p_document
    where user_id = p_user_id and revision = p_revision and mutation_id <> p_mutation_id;
  end if;
  return query select * from public.chat_listening_journeys where user_id = p_user_id;
end;
$$;

revoke all on function public.save_chat_listening_journey(uuid, bigint, uuid, jsonb)
  from public, anon, authenticated;
grant execute on function public.save_chat_listening_journey(uuid, bigint, uuid, jsonb) to service_role;

commit;
