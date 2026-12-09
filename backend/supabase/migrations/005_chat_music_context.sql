create table if not exists public.chat_era_entries (
  year integer not null check (year between 1900 and 2100),
  region text not null check (region = 'GLOBAL' or region ~ '^[A-Z]{2}$'),
  chart text not null,
  rank integer not null check (rank > 0),
  title text not null,
  artist text not null,
  source_url text not null check (source_url like 'https://%'),
  primary key (year, region, chart, rank)
);

create table if not exists public.chat_music_moments (
  user_id uuid not null references auth.users(id) on delete cascade,
  id uuid not null,
  title text not null,
  note text not null,
  happened_on date,
  created_at timestamptz not null default now(),
  primary key (user_id, id)
);

create index if not exists chat_music_moments_owner_date
  on public.chat_music_moments (user_id, happened_on desc, created_at desc);

alter table public.chat_era_entries enable row level security;
alter table public.chat_music_moments enable row level security;

create table if not exists public.chat_community_memories (
  user_id uuid not null references auth.users(id) on delete cascade,
  id uuid not null,
  title text not null,
  note text not null check (char_length(trim(note)) between 1 and 500),
  status text not null default 'pending' check (status in ('pending', 'approved', 'rejected')),
  created_at timestamptz not null default now(),
  primary key (user_id, id)
);

create index if not exists chat_community_memories_lookup
  on public.chat_community_memories (title, status, created_at desc);
alter table public.chat_community_memories enable row level security;

create or replace function public.submit_chat_community_memory(
  p_user_id uuid, p_id uuid, p_title text, p_note text
)
returns boolean
language plpgsql
set search_path = ''
as $$
begin
  perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(p_user_id::text, 0));
  if exists (select 1 from public.chat_community_memories where user_id = p_user_id and id = p_id) then
    return true;
  end if;
  if (select count(*) from public.chat_community_memories
      where user_id = p_user_id and created_at > now() - interval '1 day') >= 5 then
    return false;
  end if;
  insert into public.chat_community_memories (user_id, id, title, note)
  values (p_user_id, p_id, p_title, p_note);
  return true;
end;
$$;

revoke all on function public.submit_chat_community_memory(uuid, uuid, text, text)
  from public, anon, authenticated;
grant execute on function public.submit_chat_community_memory(uuid, uuid, text, text) to service_role;
