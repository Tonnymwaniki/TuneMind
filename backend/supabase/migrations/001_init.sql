create extension if not exists vector;
create extension if not exists pg_trgm;

create table if not exists entities (
  id uuid primary key default gen_random_uuid(),
  key text not null unique,            -- 'mb:rec:<mbid>', 'mb:artist:<mbid>', 'genre:<slug>', 'theme:<slug>', 'mood:<slug>'
  type text not null check (type in
    ('song','artist','album','genre','place','era','theme','mood')),
  name text not null,
  mbid uuid,
  wikidata_id text,
  language text,
  country text,
  year int,
  meta jsonb not null default '{}',
  embedding vector(768),
  created_at timestamptz default now()
);
create index if not exists entities_type_idx on entities (type);
create index if not exists entities_name_trgm on entities using gin (name gin_trgm_ops);
create index if not exists entities_embedding_idx on entities using hnsw (embedding vector_cosine_ops);

-- Indexing only. NEVER expose this column through any API.
create table if not exists lyrics (
  song_id uuid primary key references entities(id) on delete cascade,
  plain text,
  lang text,
  source text default 'lrclib',
  tsv tsvector generated always as (to_tsvector('simple', coalesce(plain,''))) stored
);
create index if not exists lyrics_tsv_idx on lyrics using gin (tsv);
create index if not exists lyrics_trgm_idx on lyrics using gin (plain gin_trgm_ops);

-- Relations used: performed_by, featured, produced_by, member_of, sampled (A sampled B),
-- covered, influenced_by, from_scene, similar_to, has_genre, about_theme, has_mood
create table if not exists edges (
  source_id uuid not null references entities(id) on delete cascade,
  relation text not null,
  target_id uuid not null references entities(id) on delete cascade,
  confidence real not null default 1.0,
  provenance text not null check (provenance in ('fact','inferred','user_confirmed')),
  source_api text,
  evidence jsonb,
  primary key (source_id, relation, target_id)
);
create index if not exists edges_target_idx on edges (target_id, relation);

create table if not exists media (
  song_id uuid not null references entities(id) on delete cascade,
  source text not null,
  external_id text,
  art_url text, preview_url text, play_url text,
  fetched_at timestamptz default now(),
  primary key (song_id, source)
);

create table if not exists confirmed_matches (
  id bigint generated always as identity primary key,
  user_id text,
  song_id uuid references entities(id),
  query_text text,
  turns int,
  created_at timestamptz default now()
);

alter table entities enable row level security;
alter table lyrics enable row level security;
alter table edges enable row level security;
alter table media enable row level security;
alter table confirmed_matches enable row level security;

-- ---------- RPC functions ----------

create or replace function search_lyrics_rpc(q text, lim int default 20)
returns table (song_id uuid, score real)
language sql stable as $$
  select l.song_id,
         (0.6 * word_similarity(q, l.plain)
        + 0.4 * ts_rank(l.tsv, websearch_to_tsquery('simple', q)))::real as score
  from lyrics l
  where l.plain %> q
     or l.tsv @@ websearch_to_tsquery('simple', q)
  order by score desc
  limit lim;
$$;

create or replace function semantic_search_rpc(
  query_embedding vector(768), lim int default 20,
  f_genre text default null, f_lang text default null, f_country text default null,
  f_year_min int default null, f_year_max int default null)
returns table (id uuid, score real)
language sql stable as $$
  select e.id, (1 - (e.embedding <=> query_embedding))::real
  from entities e
  where e.type = 'song' and e.embedding is not null
    and (f_lang is null or lower(e.language) = lower(f_lang))
    and (f_country is null or upper(e.country) = upper(f_country))
    and (f_year_min is null or e.year >= f_year_min)
    and (f_year_max is null or e.year <= f_year_max)
    and (f_genre is null or exists (
          select 1 from edges g join entities ge on ge.id = g.target_id
          where g.source_id = e.id and g.relation = 'has_genre'
            and lower(ge.name) = lower(f_genre)))
  order by e.embedding <=> query_embedding
  limit lim;
$$;

create or replace function lookup_entity_rpc(q text, p_type text, lim int default 5)
returns table (id uuid, name text, mbid uuid, score real)
language sql stable as $$
  select id, name, mbid, similarity(name, q)::real
  from entities
  where type = p_type and (name % q or name ilike '%' || q || '%')
  order by similarity(name, q) desc
  limit lim;
$$;

create or replace function get_relations_rpc(
  p_entity uuid, p_rels text[], p_dir text default 'both', p_depth int default 1,
  p_min_conf real default 0.5, p_inferred boolean default true)
returns table (src uuid, relation text, dst uuid, depth int, confidence real, provenance text)
language sql stable as $$
  with recursive walk as (
    select p_entity as src, null::text as relation, p_entity as dst, 0 as depth,
           1.0::real as confidence, 'fact'::text as provenance, array[p_entity] as path
    union all
    select w.dst, e.relation,
           case when e.source_id = w.dst then e.target_id else e.source_id end,
           w.depth + 1, e.confidence, e.provenance,
           w.path || (case when e.source_id = w.dst then e.target_id else e.source_id end)
    from walk w
    join edges e on ((p_dir in ('out','both') and e.source_id = w.dst)
                  or (p_dir in ('in','both')  and e.target_id = w.dst))
    where w.depth < p_depth
      and e.relation = any(p_rels)
      and e.confidence >= p_min_conf
      and (p_inferred or e.provenance <> 'inferred')
      and not ((case when e.source_id = w.dst then e.target_id else e.source_id end) = any(w.path))
  )
  select src, relation, dst, depth, confidence, provenance from walk where depth > 0;
$$;

-- Shortest explainable path. Skips hub relations (genre/mood) so paths stay meaningful.
create or replace function find_path_rpc(p_from uuid, p_to uuid, p_max int default 4)
returns table (path uuid[], rels text[], depth int)
language sql stable as $$
  with recursive walk as (
    select p_from as node, array[p_from] as path, array[]::text[] as rels, 0 as depth
    union all
    select n.nxt, w.path || n.nxt, w.rels || e.relation, w.depth + 1
    from walk w
    join edges e on e.source_id = w.node or e.target_id = w.node
    cross join lateral (
      select case when e.source_id = w.node then e.target_id else e.source_id end as nxt) n
    where w.depth < p_max
      and w.node <> p_to
      and not (n.nxt = any(w.path))
      and e.confidence >= 0.6
      and e.relation not in ('has_genre','has_mood')
  )
  select path, rels, depth from walk where node = p_to order by depth limit 1;
$$;
