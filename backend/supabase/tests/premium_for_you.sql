begin;

do $$
declare
  owner uuid := '3efb97a4-0b32-4026-834b-5904ce640441';
  other_owner uuid := 'cd2be083-ab09-460a-91dc-2fe52b09d390';
  slate jsonb;
  first_drop jsonb;
  result jsonb;
  released jsonb;
  next_release timestamptz;
begin
  insert into auth.users (id) values (owner), (other_owner);

  if has_function_privilege('authenticated', 'public.get_for_you_wildcard(uuid,text,boolean,text)', 'EXECUTE')
      or has_table_privilege('anon', 'public.for_you_daily_drops', 'SELECT') then
    raise exception 'Recommendation data and reveal must be server-only';
  end if;
  if public.for_you_next_wildcard_release('2026-12-09 21:00:00Z', 'Africa/Nairobi') <> '2026-12-11 21:00:00Z' then
    raise exception 'Nairobi Wildcard must rotate at midnight exactly 48 hours later';
  end if;
  if public.for_you_next_wildcard_release('2026-03-08 05:00:00Z', 'America/New_York') <> '2026-03-11 04:00:00Z' then
    raise exception 'Spring forward must skip the 47-hour midnight';
  end if;

  select jsonb_build_object('recommendations', jsonb_agg(jsonb_build_object(
    'title', mode || '-' || i, 'artist', 'Test Artist', 'subTier', mode
  ))) into slate
  from unnest(array['FAMILIAR', 'BALANCED', 'EXPLORE']) as modes(mode)
  cross join generate_series(1, 7) as songs(i);
  first_drop := public.commit_for_you_drop(owner, '2026-12-10@12AM', slate);
  if jsonb_array_length(first_drop->'recommendations') <> 15 then
    raise exception 'Each of the three modes must be capped at five';
  end if;
  result := public.commit_for_you_drop(owner, '2026-12-10@12AM', '{}'::jsonb);
  if result <> first_drop - '_newDrop' then
    raise exception 'Concurrent or repeated sync must return the committed drop';
  end if;

  result := public.commit_for_you_drop(owner, '2026-12-11@12AM', '{"recommendations":[
    {"title":"FAMILIAR-1 (Remastered)","artist":"Test Artist (feat. Somebody)","subTier":"EXPLORE"},
    {"title":"A different song","artist":"Test Artist","subTier":"FAMILIAR"}
  ]}'::jsonb);
  if jsonb_array_length(result->'recommendations') <> 1 then
    raise exception 'Alternate formatting, remasters and artist credits must not enable repeats';
  end if;
  result := public.commit_for_you_drop(other_owner, '2026-12-10@12AM', slate);
  if jsonb_array_length(result->'recommendations') <> 15 then
    raise exception 'Accounts must have separate recommendation history';
  end if;

  result := public.get_for_you_wildcard(owner, 'Africa/Nairobi', false);
  if result->>'status' <> 'sealed' or result ? 'tracks' then
    raise exception 'Sealed Wildcard leaks its contents';
  end if;
  released := public.get_for_you_wildcard(owner, 'Africa/Nairobi', true);
  if released->>'status' <> 'revealed' or jsonb_array_length(released->'tracks') <> 2 then
    raise exception 'Tap must reveal one chart pair';
  end if;
  if (released->'tracks'->0->>'rank')::int <> 1 or (released->'tracks'->1->>'rank')::int <> 2
      or released->'tracks'->0->>'year' <> released->'tracks'->1->>'year' then
    raise exception 'Wildcard must contain ranks 1 and 2 from the same year';
  end if;
  next_release := (released->>'nextReleaseAt')::timestamptz;
  if next_release - (select release_at from public.for_you_wildcards where user_id = owner) <> interval '48 hours' then
    raise exception 'Wildcard next release is not 48 hours later';
  end if;

  result := public.commit_for_you_drop(owner, '2026-12-12@12AM', jsonb_build_object(
    'recommendations', jsonb_build_array((released->'tracks'->0) || '{"subTier":"BALANCED"}')
  ));
  if jsonb_array_length(result->'recommendations') <> 0 then
    raise exception 'Daily picks must share the same no-repeat ledger as Wildcard';
  end if;
  if public.get_for_you_wildcard(owner, 'Africa/Nairobi', false) <> released then
    raise exception 'Revealed Wildcard should persist across requests';
  end if;
  update public.for_you_wildcards set release_at = release_at - interval '48 hours' where user_id = owner;
  result := public.get_for_you_wildcard(owner, 'Africa/Nairobi', true);
  if result->'tracks' @> (released->'tracks'->0) or result->'tracks' @> (released->'tracks'->1) then
    raise exception 'Wildcard repeated a track from a previous pair';
  end if;
end;
$$;

rollback;
