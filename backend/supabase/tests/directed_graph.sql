begin;

do $$
declare
  original_id uuid;
  newer_id uuid;
  mood_id uuid;
  edge record;
  route record;
begin
  insert into entities (key, type, name) values ('test:directed-graph:original', 'song', 'Original Recording')
    returning id into original_id;
  insert into entities (key, type, name) values ('test:directed-graph:newer', 'song', 'New Recording')
    returning id into newer_id;
  insert into entities (key, type, name) values ('test:directed-graph:mood', 'mood', 'Reflective')
    returning id into mood_id;
  insert into edges (source_id, relation, target_id, confidence, provenance, source_api) values
    (newer_id, 'sampled', original_id, 1.0, 'fact', 'musicbrainz'),
    (newer_id, 'has_mood', mood_id, 0.8, 'inferred', 'gemini');

  select * into strict edge from get_directed_relations_rpc(newer_id, array['sampled']);
  if edge.source_id <> newer_id or edge.target_id <> original_id or edge.reached_id <> original_id then
    raise exception 'The outgoing sample edge lost its stored direction';
  end if;

  select * into strict edge from get_directed_relations_rpc(original_id, array['sampled']);
  if edge.source_id <> newer_id or edge.target_id <> original_id or edge.reached_id <> newer_id
    or edge.provenance <> 'fact' or edge.source_api <> 'musicbrainz' then
    raise exception 'The incoming sample edge lost its stored direction or provenance';
  end if;

  select * into strict edge from get_directed_relations_rpc(
    original_id, array['sampled', 'has_mood'], 'both', 2
  ) where relation = 'has_mood';
  if edge.source_id <> newer_id or edge.target_id <> mood_id or edge.depth <> 2
    or edge.provenance <> 'inferred' then
    raise exception 'The second hop lost its inferred provenance or endpoints';
  end if;

  if exists (select 1 from get_directed_relations_rpc(
    newer_id, array['has_mood'], p_inferred => false
  )) then
    raise exception 'An inferred edge survived the provenance filter';
  end if;

  select * into strict route from find_directed_path_rpc(original_id, newer_id);
  if route.path <> array[original_id, newer_id] or route.relations->0->>'source_id' <> newer_id::text
    or route.relations->0->>'target_id' <> original_id::text
    or route.relations->0->>'provenance' <> 'fact' then
    raise exception 'The path confused its traversal order with the stored relationship';
  end if;

  perform get_relations_rpc(original_id, array['sampled']);
  perform find_path_rpc(original_id, newer_id);
end;
$$;

rollback;
