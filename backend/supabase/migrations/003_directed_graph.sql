-- Keep the original RPCs available while older backend instances are running.
create or replace function get_directed_relations_rpc(
  p_entity uuid, p_rels text[], p_dir text default 'both', p_depth int default 1,
  p_min_conf real default 0.5, p_inferred boolean default true
)
returns table (
  source_id uuid, relation text, target_id uuid, reached_id uuid,
  depth int, confidence real, provenance text, source_api text
)
language sql stable as $$
  with recursive walk as (
    select null::uuid as source_id, null::text as relation, null::uuid as target_id,
           p_entity as reached_id, 0 as depth, null::real as confidence,
           null::text as provenance, null::text as source_api, array[p_entity] as visited
    union all
    select e.source_id, e.relation, e.target_id, n.reached_id, w.depth + 1,
           e.confidence, e.provenance, e.source_api, w.visited || n.reached_id
    from walk w
    join edges e on ((p_dir in ('out', 'both') and e.source_id = w.reached_id)
                  or (p_dir in ('in', 'both') and e.target_id = w.reached_id))
    cross join lateral (
      select case when e.source_id = w.reached_id then e.target_id else e.source_id end as reached_id
    ) n
    where w.depth < least(greatest(p_depth, 1), 3)
      and e.relation = any(p_rels)
      and e.confidence >= p_min_conf
      and (p_inferred or e.provenance <> 'inferred')
      and not (n.reached_id = any(w.visited))
  )
  select source_id, relation, target_id, reached_id, depth, confidence, provenance, source_api
  from walk
  where depth > 0
  order by depth, (provenance = 'inferred'), array_position(p_rels, relation),
           confidence desc, source_id, relation, target_id
  limit 60;
$$;

create or replace function find_directed_path_rpc(p_from uuid, p_to uuid, p_max int default 4)
returns table (path uuid[], relations jsonb, depth int)
language sql stable as $$
  with recursive walk as (
    select p_from as node, array[p_from] as path, '[]'::jsonb as relations, 0 as depth
    union all
    select n.reached_id, w.path || n.reached_id, w.relations || jsonb_build_array(jsonb_build_object(
      'source_id', e.source_id, 'relation', e.relation, 'target_id', e.target_id,
      'reached_id', n.reached_id, 'depth', w.depth + 1, 'confidence', e.confidence,
      'provenance', e.provenance, 'source_api', e.source_api
    )), w.depth + 1
    from walk w
    join edges e on e.source_id = w.node or e.target_id = w.node
    cross join lateral (
      select case when e.source_id = w.node then e.target_id else e.source_id end as reached_id
    ) n
    where w.depth < least(greatest(p_max, 0), 5)
      and w.node <> p_to
      and not (n.reached_id = any(w.path))
      and e.confidence >= 0.6
      and e.relation not in ('has_genre', 'has_mood')
  )
  select path, relations, depth
  from walk where node = p_to
  order by depth, path, relations
  limit 1;
$$;
