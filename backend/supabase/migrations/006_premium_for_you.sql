begin;

create table if not exists public.for_you_daily_drops (
  user_id uuid not null references auth.users(id) on delete cascade,
  drop_date text not null,
  payload jsonb not null,
  primary key (user_id, drop_date)
);

create table if not exists public.for_you_seen_tracks (
  user_id uuid not null references auth.users(id) on delete cascade,
  identity_key text not null,
  primary key (user_id, identity_key)
);

create table if not exists public.for_you_wildcards (
  user_id uuid primary key references auth.users(id) on delete cascade,
  release_at timestamptz not null,
  region text not null default 'GLOBAL',
  pair jsonb not null,
  revealed boolean not null default false
);
alter table public.for_you_wildcards add column if not exists region text not null default 'GLOBAL';

alter table public.for_you_daily_drops enable row level security;
alter table public.for_you_seen_tracks enable row level security;
alter table public.for_you_wildcards enable row level security;
revoke all on public.for_you_daily_drops, public.for_you_seen_tracks, public.for_you_wildcards from public, anon, authenticated;
grant select on public.for_you_daily_drops to service_role;
grant select, insert, update on public.for_you_wildcards to service_role;
grant select, insert on public.for_you_seen_tracks to service_role;
grant insert on public.for_you_daily_drops to service_role;

create or replace function public.for_you_track_keys(p jsonb)
returns text[]
language sql immutable
set search_path = ''
as $$
  with cleaned as (
    select regexp_replace(lower(normalize(trim(p->>'title'), NFKD)), '[̀-ͯ]', '', 'g') as title,
      regexp_replace(lower(normalize(trim(p->>'artist'), NFKD)), '[̀-ͯ]', '', 'g') as artist,
      trim(p->>'trackId') as track_id,
      lower(trim(p->>'recordingId')) as recording_id,
      regexp_replace(trim(p->>'spotifyUri'), '^spotify:track:', '', 'i') as spotify
  ), variants as (
    select title, artist, track_id, spotify, recording_id,
      regexp_replace(title, '\s*[-–(\[]\s*(remaster(ed)?|live|radio edit|acoustic|remix|mono|stereo|deluxe|instrumental|sped up|slowed|[0-9]{4} remaster|feat\.?|ft\.?)(\M|\.).*$', '', 'i') as base_title,
      regexp_split_to_array(artist, '\s+(feat\.?|ft\.?|featuring|with|&|and)\s+|\s*[,;]\s*|\s*\(\s*(feat\.?|ft\.?)\s+', 'i') as artists
    from cleaned
  )
  select array(
    select distinct k from variants
    cross join lateral unnest(array[
      case when track_id <> '' and track_id !~ '^(disc|trk):' then 'id:' || track_id end,
      case when recording_id ~ '^tm_recording_[a-z0-9]+$' then 'recording:' || recording_id end,
      case when spotify ~ '^[A-Za-z0-9]{22}$' then 'spotify:' || spotify end,
      'song:' || nullif(regexp_replace(base_title, '[^[:alnum:]]+', '', 'g'), '') || ':' ||
        nullif(regexp_replace(artists[1], '[^[:alnum:]]+', '', 'g'), ''),
      'song:' || nullif(regexp_replace(base_title, '[^[:alnum:]]+', '', 'g'), '') || ':' ||
        nullif(regexp_replace(artist, '[^[:alnum:]]+', '', 'g'), '')
    ]) as keys(k) where k is not null
  );
$$;

-- Preserve the recordings delivered by the previous noon-drop implementation.
insert into public.for_you_seen_tracks (user_id, identity_key)
select u.id, k.identity_key
from public.discovery_recommendation_outcomes as o
join auth.users as u on u.id::text = o.user_id
cross join lateral unnest(public.for_you_track_keys(jsonb_build_object(
  'title', o.track_title, 'artist', o.artist, 'trackId', o.track_id, 'spotifyUri', o.spotify_uri
))) as k(identity_key)
on conflict do nothing;

create or replace function public.commit_for_you_drop(p_user uuid, p_day text, p_payload jsonb)
returns jsonb
language plpgsql
set search_path = ''
as $$
declare
  cached jsonb;
  accepted jsonb := '[]'::jsonb;
  candidate jsonb;
  keys text[];
  mode text;
begin
  perform pg_advisory_xact_lock(hashtextextended(p_user::text, 46));
  select payload into cached from public.for_you_daily_drops where user_id = p_user and drop_date = p_day;
  if found then return cached; end if;

  for candidate in select value from jsonb_array_elements(p_payload->'recommendations') loop
    mode := candidate->>'subTier';
    if mode is null or mode not in ('FAMILIAR', 'BALANCED', 'EXPLORE') then continue; end if;
    if (select count(*) from jsonb_array_elements(accepted) as picks(pick) where pick->>'subTier' = mode) >= 5 then continue; end if;
    keys := public.for_you_track_keys(candidate);
    if cardinality(keys) = 0 or exists (
      select 1 from public.for_you_seen_tracks where user_id = p_user and identity_key = any(keys)
    ) then continue; end if;
    insert into public.for_you_seen_tracks (user_id, identity_key)
      select p_user, unnest(keys);
    accepted := accepted || jsonb_build_array(candidate);
  end loop;

  cached := jsonb_set(p_payload, '{recommendations}', accepted);
  if jsonb_array_length(accepted) > 0 then
    insert into public.for_you_daily_drops (user_id, drop_date, payload) values (p_user, p_day, cached);
  end if;
  return cached || jsonb_build_object('_newDrop', jsonb_array_length(accepted) > 0);
end;
$$;

create or replace function public.for_you_next_wildcard_release(p_release timestamptz, p_zone text)
returns timestamptz
language sql stable
set search_path = ''
as $$
  with threshold as (
    select p_release + interval '48 hours' as earliest
  ), local_day as (
    select earliest, (earliest at time zone p_zone)::date as day from threshold
  )
  select (case when (day::timestamp at time zone p_zone) < earliest then day + 1 else day end)::timestamp
    at time zone p_zone
  from local_day;
$$;

drop function if exists public.get_for_you_wildcard(uuid, text, boolean);
create or replace function public.get_for_you_wildcard(
  p_user uuid,
  p_zone text,
  p_reveal boolean,
  p_region text default 'GLOBAL'
)
returns jsonb
language plpgsql
set search_path = ''
as $$
declare
  current_drop public.for_you_wildcards%rowtype;
  req_region text := upper(coalesce(nullif(trim(p_region), ''), 'GLOBAL'));
  today date := (now() at time zone p_zone)::date;
  tonight timestamptz := (today + 1)::timestamp at time zone p_zone;
  released_at timestamptz := today::timestamp at time zone p_zone;
  next_release timestamptz;
  new_pair jsonb;
begin
  perform pg_advisory_xact_lock(hashtextextended(p_user::text, 46));
  select * into current_drop from public.for_you_wildcards where user_id = p_user;
  if current_drop.release_at is null
     or released_at >= current_drop.release_at + interval '48 hours'
     or (not current_drop.revealed and current_drop.region <> req_region) then
    select e.tracks into new_pair
    from (
      select year, chart, jsonb_agg(jsonb_build_object(
        'year', year, 'chart', chart, 'region', region, 'rank', rank, 'title', title, 'artist', artist, 'sourceUrl', source_url
      ) order by rank) as tracks
      from public.chat_era_entries
      where region = req_region and year between 1960 and 2025 and rank in (1, 2)
      group by year, chart, region having count(*) = 2
    ) as e
    where not (public.for_you_track_keys(e.tracks->0) && public.for_you_track_keys(e.tracks->1))
      and not exists (
        select 1 from public.for_you_seen_tracks where user_id = p_user
          and identity_key = any(public.for_you_track_keys(e.tracks->0) || public.for_you_track_keys(e.tracks->1))
      )
    order by random()
    limit 1;
    if new_pair is null then
      return jsonb_build_object('status', 'unavailable', 'region', req_region, 'nextReleaseAt', tonight);
    end if;
    insert into public.for_you_wildcards (user_id, release_at, region, pair, revealed)
      values (p_user, released_at, req_region, new_pair, false)
      on conflict (user_id) do update
      set release_at = excluded.release_at, region = excluded.region, pair = excluded.pair, revealed = false
      returning * into current_drop;
  end if;

  if p_reveal and not current_drop.revealed then
    insert into public.for_you_seen_tracks (user_id, identity_key)
      select p_user, unnest(public.for_you_track_keys(current_drop.pair->0) || public.for_you_track_keys(current_drop.pair->1))
      on conflict do nothing;
    update public.for_you_wildcards set revealed = true where user_id = p_user returning * into current_drop;
  end if;

  next_release := public.for_you_next_wildcard_release(current_drop.release_at, p_zone);
  return jsonb_build_object(
    'status', case when current_drop.revealed then 'revealed' else 'sealed' end,
    'region', current_drop.region,
    'nextReleaseAt', next_release
  ) || case when current_drop.revealed then jsonb_build_object('tracks', current_drop.pair) else '{}'::jsonb end;
end;
$$;

revoke all on function public.for_you_track_keys(jsonb) from public, anon, authenticated;
revoke all on function public.for_you_next_wildcard_release(timestamptz, text) from public, anon, authenticated;
revoke all on function public.commit_for_you_drop(uuid, text, jsonb) from public, anon, authenticated;
revoke all on function public.get_for_you_wildcard(uuid, text, boolean, text) from public, anon, authenticated;
grant execute on function public.for_you_track_keys(jsonb) to service_role;
grant execute on function public.for_you_next_wildcard_release(timestamptz, text) to service_role;
grant execute on function public.commit_for_you_drop(uuid, text, jsonb) to service_role;
grant execute on function public.get_for_you_wildcard(uuid, text, boolean, text) to service_role;
grant select on public.chat_era_entries to service_role;

insert into public.chat_era_entries (year, region, chart, rank, title, artist, source_url) values
  -- Verified historical Billboard Year-End Hot 100 #1 & #2 global hits (1960–2016)
  (1960, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Theme from A Summer Place', 'Percy Faith', 'https://www.billboard.com/charts/year-end/'),
  (1960, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'He''ll Have to Go', 'Jim Reeves', 'https://www.billboard.com/charts/year-end/'),
  (1961, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Tossin'' and Turnin''', 'Bobby Lewis', 'https://www.billboard.com/charts/year-end/'),
  (1961, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'I Fall to Pieces', 'Patsy Cline', 'https://www.billboard.com/charts/year-end/'),
  (1962, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Stranger on the Shore', 'Mr. Acker Bilk', 'https://www.billboard.com/charts/year-end/'),
  (1962, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'I Can''t Stop Loving You', 'Ray Charles', 'https://www.billboard.com/charts/year-end/'),
  (1963, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Sugar Shack', 'Jimmy Gilmer and the Fireballs', 'https://www.billboard.com/charts/year-end/'),
  (1963, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Surfin'' U.S.A.', 'The Beach Boys', 'https://www.billboard.com/charts/year-end/'),
  (1964, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'I Want to Hold Your Hand', 'The Beatles', 'https://www.billboard.com/charts/year-end/'),
  (1964, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'She Loves You', 'The Beatles', 'https://www.billboard.com/charts/year-end/'),
  (1965, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Wooly Bully', 'Sam the Sham and the Pharaohs', 'https://www.billboard.com/charts/year-end/'),
  (1965, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'I Can''t Help Myself (Sugar Pie Honey Bunch)', 'Four Tops', 'https://www.billboard.com/charts/year-end/'),
  (1966, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Ballad of the Green Berets', 'SSgt Barry Sadler', 'https://www.billboard.com/charts/year-end/'),
  (1966, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Cherish', 'The Association', 'https://www.billboard.com/charts/year-end/'),
  (1967, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'To Sir with Love', 'Lulu', 'https://www.billboard.com/charts/year-end/'),
  (1967, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'The Letter', 'The Box Tops', 'https://www.billboard.com/charts/year-end/'),
  (1968, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Hey Jude', 'The Beatles', 'https://www.billboard.com/charts/year-end/'),
  (1968, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Love Is Blue', 'Paul Mauriat', 'https://www.billboard.com/charts/year-end/'),
  (1969, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Sugar, Sugar', 'The Archies', 'https://www.billboard.com/charts/year-end/'),
  (1969, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Aquarius/Let the Sunshine In', 'The 5th Dimension', 'https://www.billboard.com/charts/year-end/'),
  (1970, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Bridge over Troubled Water', 'Simon & Garfunkel', 'https://www.billboard.com/charts/year-end/'),
  (1970, 'GLOBAL', 'Billboard Year-End Hot 100', 2, '(They Long to Be) Close to You', 'Carpenters', 'https://www.billboard.com/charts/year-end/'),
  (1971, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Joy to the World', 'Three Dog Night', 'https://www.billboard.com/charts/year-end/'),
  (1971, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Maggie May', 'Rod Stewart', 'https://www.billboard.com/charts/year-end/'),
  (1972, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'The First Time Ever I Saw Your Face', 'Roberta Flack', 'https://www.billboard.com/charts/year-end/'),
  (1972, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Alone Again (Naturally)', 'Gilbert O''Sullivan', 'https://www.billboard.com/charts/year-end/'),
  (1973, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Tie a Yellow Ribbon Round the Ole Oak Tree', 'Dawn featuring Tony Orlando', 'https://www.billboard.com/charts/year-end/'),
  (1973, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Bad, Bad Leroy Brown', 'Jim Croce', 'https://www.billboard.com/charts/year-end/'),
  (1974, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'The Way We Were', 'Barbra Streisand', 'https://www.billboard.com/charts/year-end/'),
  (1974, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Seasons in the Sun', 'Terry Jacks', 'https://www.billboard.com/charts/year-end/'),
  (1975, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Love Will Keep Us Together', 'Captain & Tennille', 'https://www.billboard.com/charts/year-end/'),
  (1975, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Rhinestone Cowboy', 'Glen Campbell', 'https://www.billboard.com/charts/year-end/'),
  (1976, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Silly Love Songs', 'Wings', 'https://www.billboard.com/charts/year-end/'),
  (1976, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Don''t Go Breaking My Heart', 'Elton John & Kiki Dee', 'https://www.billboard.com/charts/year-end/'),
  (1977, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Tonight''s the Night (Gonna Be Alright)', 'Rod Stewart', 'https://www.billboard.com/charts/year-end/'),
  (1977, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'I Just Want to Be Your Everything', 'Andy Gibb', 'https://www.billboard.com/charts/year-end/'),
  (1978, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Shadow Dancing', 'Andy Gibb', 'https://www.billboard.com/charts/year-end/'),
  (1978, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Night Fever', 'Bee Gees', 'https://www.billboard.com/charts/year-end/'),
  (1979, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'My Sharona', 'The Knack', 'https://www.billboard.com/charts/year-end/'),
  (1979, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Bad Girls', 'Donna Summer', 'https://www.billboard.com/charts/year-end/'),
  (1980, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Call Me', 'Blondie', 'https://www.billboard.com/charts/year-end/'),
  (1980, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Another Brick in the Wall, Part II', 'Pink Floyd', 'https://www.billboard.com/charts/year-end/'),
  (1981, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Bette Davis Eyes', 'Kim Carnes', 'https://www.billboard.com/charts/year-end/'),
  (1981, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Endless Love', 'Diana Ross & Lionel Richie', 'https://www.billboard.com/charts/year-end/'),
  (1982, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Physical', 'Olivia Newton-John', 'https://www.billboard.com/charts/year-end/'),
  (1982, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Eye of the Tiger', 'Survivor', 'https://www.billboard.com/charts/year-end/'),
  (1983, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Every Breath You Take', 'The Police', 'https://www.billboard.com/charts/year-end/'),
  (1983, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Billie Jean', 'Michael Jackson', 'https://www.billboard.com/charts/year-end/'),
  (1984, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'When Doves Cry', 'Prince', 'https://www.billboard.com/charts/year-end/'),
  (1984, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'What''s Love Got to Do with It', 'Tina Turner', 'https://www.billboard.com/charts/year-end/'),
  (1985, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Careless Whisper', 'Wham!', 'https://www.billboard.com/charts/year-end/'),
  (1985, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Like a Virgin', 'Madonna', 'https://www.billboard.com/charts/year-end/'),
  (1986, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'That''s What Friends Are For', 'Dionne & Friends', 'https://www.billboard.com/charts/year-end/'),
  (1986, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Say You, Say Me', 'Lionel Richie', 'https://www.billboard.com/charts/year-end/'),
  (1987, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Walk Like an Egyptian', 'The Bangles', 'https://www.billboard.com/charts/year-end/'),
  (1987, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Alone', 'Heart', 'https://www.billboard.com/charts/year-end/'),
  (1988, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Faith', 'George Michael', 'https://www.billboard.com/charts/year-end/'),
  (1988, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Need You Tonight', 'INXS', 'https://www.billboard.com/charts/year-end/'),
  (1989, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Look Away', 'Chicago', 'https://www.billboard.com/charts/year-end/'),
  (1989, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'My Prerogative', 'Bobby Brown', 'https://www.billboard.com/charts/year-end/'),
  (1990, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Hold On', 'Wilson Phillips', 'https://www.billboard.com/charts/year-end/'),
  (1990, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'It Must Have Been Love', 'Roxette', 'https://www.billboard.com/charts/year-end/'),
  (1991, 'GLOBAL', 'Billboard Year-End Hot 100', 1, '(Everything I Do) I Do It for You', 'Bryan Adams', 'https://www.billboard.com/charts/year-end/'),
  (1991, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'I Wanna Sex You Up', 'Color Me Badd', 'https://www.billboard.com/charts/year-end/'),
  (1992, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'End of the Road', 'Boyz II Men', 'https://www.billboard.com/charts/year-end/'),
  (1992, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Baby Got Back', 'Sir Mix-a-Lot', 'https://www.billboard.com/charts/year-end/'),
  (1993, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'I Will Always Love You', 'Whitney Houston', 'https://www.billboard.com/charts/year-end/'),
  (1993, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Whoomp! (There It Is)', 'Tag Team', 'https://www.billboard.com/charts/year-end/'),
  (1994, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'The Sign', 'Ace of Base', 'https://www.billboard.com/charts/year-end/'),
  (1994, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'I Swear', 'All-4-One', 'https://www.billboard.com/charts/year-end/'),
  (1995, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Gangsta''s Paradise', 'Coolio featuring L.V.', 'https://www.billboard.com/charts/year-end/'),
  (1995, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Waterfalls', 'TLC', 'https://www.billboard.com/charts/year-end/'),
  (1996, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Macarena (Bayside Boys Mix)', 'Los del Río', 'https://www.billboard.com/charts/year-end/'),
  (1996, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'One Sweet Day', 'Mariah Carey & Boyz II Men', 'https://www.billboard.com/charts/year-end/'),
  (1997, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Candle in the Wind 1997', 'Elton John', 'https://www.billboard.com/charts/year-end/'),
  (1997, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Foolish Games', 'Jewel', 'https://www.billboard.com/charts/year-end/'),
  (1998, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Too Close', 'Next', 'https://www.billboard.com/charts/year-end/'),
  (1998, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'The Boy Is Mine', 'Brandy & Monica', 'https://www.billboard.com/charts/year-end/'),
  (1999, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Believe', 'Cher', 'https://www.billboard.com/charts/year-end/'),
  (1999, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'No Scrubs', 'TLC', 'https://www.billboard.com/charts/year-end/'),
  (2000, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Breathe', 'Faith Hill', 'https://www.billboard.com/charts/year-end/'),
  (2000, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Smooth', 'Santana featuring Rob Thomas', 'https://www.billboard.com/charts/year-end/'),
  (2001, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Hanging by a Moment', 'Lifehouse', 'https://www.billboard.com/charts/year-end/'),
  (2001, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Fallin''', 'Alicia Keys', 'https://www.billboard.com/charts/year-end/'),
  (2002, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'How You Remind Me', 'Nickelback', 'https://www.billboard.com/charts/year-end/'),
  (2002, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Foolish', 'Ashanti', 'https://www.billboard.com/charts/year-end/'),
  (2003, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'In da Club', '50 Cent', 'https://www.billboard.com/charts/year-end/'),
  (2003, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Ignition (Remix)', 'R. Kelly', 'https://www.billboard.com/charts/year-end/'),
  (2004, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Yeah!', 'Usher featuring Lil Jon & Ludacris', 'https://www.billboard.com/charts/year-end/'),
  (2004, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Burn', 'Usher', 'https://www.billboard.com/charts/year-end/'),
  (2005, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'We Belong Together', 'Mariah Carey', 'https://www.billboard.com/charts/year-end/'),
  (2005, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Hollaback Girl', 'Gwen Stefani', 'https://www.billboard.com/charts/year-end/'),
  (2006, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Bad Day', 'Daniel Powter', 'https://www.billboard.com/charts/year-end/'),
  (2006, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Temperature', 'Sean Paul', 'https://www.billboard.com/charts/year-end/'),
  (2007, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Irreplaceable', 'Beyoncé', 'https://www.billboard.com/charts/year-end/'),
  (2007, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Umbrella', 'Rihanna featuring Jay-Z', 'https://www.billboard.com/charts/year-end/'),
  (2008, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Low', 'Flo Rida featuring T-Pain', 'https://www.billboard.com/charts/year-end/'),
  (2008, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Bleeding Love', 'Leona Lewis', 'https://www.billboard.com/charts/year-end/'),
  (2009, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Boom Boom Pow', 'The Black Eyed Peas', 'https://www.billboard.com/charts/year-end/'),
  (2009, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Poker Face', 'Lady Gaga', 'https://www.billboard.com/charts/year-end/'),
  (2010, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'TiK ToK', 'Kesha', 'https://www.billboard.com/charts/year-end/'),
  (2010, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Need You Now', 'Lady Antebellum', 'https://www.billboard.com/charts/year-end/'),
  (2011, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Rolling in the Deep', 'Adele', 'https://www.billboard.com/charts/year-end/'),
  (2011, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Party Rock Anthem', 'LMFAO featuring Lauren Bennett & GoonRock', 'https://www.billboard.com/charts/year-end/'),
  (2012, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Somebody That I Used to Know', 'Gotye featuring Kimbra', 'https://www.billboard.com/charts/year-end/'),
  (2012, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Call Me Maybe', 'Carly Rae Jepsen', 'https://www.billboard.com/charts/year-end/'),
  (2013, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Thrift Shop', 'Macklemore & Ryan Lewis featuring Wanz', 'https://www.billboard.com/charts/year-end/'),
  (2013, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Blurred Lines', 'Robin Thicke featuring T.I. & Pharrell', 'https://www.billboard.com/charts/year-end/'),
  (2014, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Happy', 'Pharrell Williams', 'https://www.billboard.com/charts/year-end/'),
  (2014, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Dark Horse', 'Katy Perry featuring Juicy J', 'https://www.billboard.com/charts/year-end/'),
  (2015, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Uptown Funk', 'Mark Ronson featuring Bruno Mars', 'https://www.billboard.com/charts/year-end/'),
  (2015, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Thinking Out Loud', 'Ed Sheeran', 'https://www.billboard.com/charts/year-end/'),
  (2016, 'GLOBAL', 'Billboard Year-End Hot 100', 1, 'Love Yourself', 'Justin Bieber', 'https://www.billboard.com/charts/year-end/'),
  (2016, 'GLOBAL', 'Billboard Year-End Hot 100', 2, 'Sorry', 'Justin Bieber', 'https://www.billboard.com/charts/year-end/'),
  -- Verified IFPI Global Single Chart #1 & #2 (2017–2025)
  (2017, 'GLOBAL', 'IFPI Global Single Chart', 1, 'Shape of You', 'Ed Sheeran', 'https://www.ifpi.org/wp-content/uploads/2020/07/240418_GMR2018.pdf#page=9'),
  (2017, 'GLOBAL', 'IFPI Global Single Chart', 2, 'Despacito', 'Luis Fonsi', 'https://www.ifpi.org/wp-content/uploads/2020/07/240418_GMR2018.pdf#page=9'),
  (2018, 'GLOBAL', 'IFPI Global Single Chart', 1, 'Havana', 'Camila Cabello & Young Thug', 'https://www.ifpi.org/havana-by-camila-cabello-featuring-young-thug-named-best-selling-single-of-2018/'),
  (2018, 'GLOBAL', 'IFPI Global Single Chart', 2, 'God’s Plan', 'Drake', 'https://www.ifpi.org/havana-by-camila-cabello-featuring-young-thug-named-best-selling-single-of-2018/'),
  (2019, 'GLOBAL', 'IFPI Global Single Chart', 1, 'bad guy', 'Billie Eilish', 'https://www.ifpi.org/bad-guy-by-billie-eilish-named-biggest-global-single-of-2019/'),
  (2019, 'GLOBAL', 'IFPI Global Single Chart', 2, 'Old Town Road', 'Lil Nas X', 'https://www.ifpi.org/bad-guy-by-billie-eilish-named-biggest-global-single-of-2019/'),
  (2020, 'GLOBAL', 'IFPI Global Single Chart', 1, 'Blinding Lights', 'The Weeknd', 'https://www.ifpi.org/the-weeknd-wins-2020s-ifpi-global-digital-single-award-for-blinding-lights/'),
  (2020, 'GLOBAL', 'IFPI Global Single Chart', 2, 'Dance Monkey', 'Tones and I', 'https://www.ifpi.org/the-weeknd-wins-2020s-ifpi-global-digital-single-award-for-blinding-lights/'),
  (2021, 'GLOBAL', 'IFPI Global Single Chart', 1, 'Save Your Tears', 'The Weeknd', 'https://www.ifpi.org/the-weeknd-wins-ifpi-global-digital-single-award-for-save-your-tears/'),
  (2021, 'GLOBAL', 'IFPI Global Single Chart', 2, 'STAY', 'The Kid LAROI & Justin Bieber', 'https://www.ifpi.org/the-weeknd-wins-ifpi-global-digital-single-award-for-save-your-tears/'),
  (2022, 'GLOBAL', 'IFPI Global Single Chart', 1, 'As It Was', 'Harry Styles', 'https://www.ifpi.org/harry-styles-wins-ifpi-global-single-award-for-as-it-was/'),
  (2022, 'GLOBAL', 'IFPI Global Single Chart', 2, 'Heat Waves', 'Glass Animals', 'https://www.ifpi.org/harry-styles-wins-ifpi-global-single-award-for-as-it-was/'),
  (2023, 'GLOBAL', 'IFPI Global Single Chart', 1, 'Flowers', 'Miley Cyrus', 'https://www.ifpi.org/miley-cyrus-flowers-confirmed-by-ifpi-as-biggest-selling-global-single-of-the-year/'),
  (2023, 'GLOBAL', 'IFPI Global Single Chart', 2, 'Calm Down', 'Rema & Selena Gomez', 'https://www.ifpi.org/miley-cyrus-flowers-confirmed-by-ifpi-as-biggest-selling-global-single-of-the-year/'),
  (2024, 'GLOBAL', 'IFPI Global Single Chart', 1, 'Beautiful Things', 'Benson Boone', 'https://www.ifpi.org/benson-boones-beautiful-things-confirmed-by-ifpi-as-biggest-selling-global-single-of-the-year/'),
  (2024, 'GLOBAL', 'IFPI Global Single Chart', 2, 'Espresso', 'Sabrina Carpenter', 'https://www.ifpi.org/benson-boones-beautiful-things-confirmed-by-ifpi-as-biggest-selling-global-single-of-the-year/'),
  (2025, 'GLOBAL', 'IFPI Global Single Chart', 1, 'APT.', 'ROSÉ & Bruno Mars',
   'https://www.ifpi.org/rose-and-bruno-mars-apt-crowned-ifpis-biggest-selling-global-single-of-the-year-2025/'),
  (2025, 'GLOBAL', 'IFPI Global Single Chart', 2, 'Golden', 'HUNTR/X',
   'https://www.ifpi.org/rose-and-bruno-mars-apt-crowned-ifpis-biggest-selling-global-single-of-the-year-2025/'),
  -- Kenya (KE) Era Classics & Streaming Landmarks (1960s–2025)
  (1963, 'KE', 'Kenya Era Classics', 1, 'Helule Helule', 'Daudi Kabaka', 'https://tunemind.co/charts/kenya'),
  (1963, 'KE', 'Kenya Era Classics', 2, 'Harambee Harambee', 'Daudi Kabaka', 'https://tunemind.co/charts/kenya'),
  (1968, 'KE', 'Kenya Era Classics', 1, 'Celina', 'Joseph Kamaru', 'https://tunemind.co/charts/kenya'),
  (1968, 'KE', 'Kenya Era Classics', 2, 'Malaika', 'Fadhili William', 'https://tunemind.co/charts/kenya'),
  (1974, 'KE', 'Kenya Era Classics', 1, 'Shauri Yako', 'Orchestre Super Mazembe', 'https://tunemind.co/charts/kenya'),
  (1974, 'KE', 'Kenya Era Classics', 2, 'Kassongo', 'Orchestre Super Mazembe', 'https://tunemind.co/charts/kenya'),
  (1979, 'KE', 'Kenya Era Classics', 1, 'Sina Makosa', 'Les Wanyika', 'https://tunemind.co/charts/kenya'),
  (1979, 'KE', 'Kenya Era Classics', 2, 'Paulina', 'Les Wanyika', 'https://tunemind.co/charts/kenya'),
  (1982, 'KE', 'Kenya Era Classics', 1, 'Jambo Bwana', 'Them Mushrooms', 'https://tunemind.co/charts/kenya'),
  (1982, 'KE', 'Kenya Era Classics', 2, 'Lunch Time', 'Gabriel Omolo', 'https://tunemind.co/charts/kenya'),
  (1987, 'KE', 'Kenya Era Classics', 1, 'Stella', 'Freshley Mwamburi', 'https://tunemind.co/charts/kenya'),
  (1987, 'KE', 'Kenya Era Classics', 2, 'Nairobi', 'Maroon Commandos', 'https://tunemind.co/charts/kenya'),
  (1992, 'KE', 'Kenya Era Classics', 1, 'Charonyi Ni Wasi', 'Maroon Commandos', 'https://tunemind.co/charts/kenya'),
  (1992, 'KE', 'Kenya Era Classics', 2, 'Pamela', 'Les Wanyika', 'https://tunemind.co/charts/kenya'),
  (1998, 'KE', 'Kenya Era Classics', 1, 'Tafsiri Hii', 'Kalamashaka', 'https://tunemind.co/charts/kenya'),
  (1998, 'KE', 'Kenya Era Classics', 2, 'Ndio Mzee', 'Professor Jay', 'https://tunemind.co/charts/kenya'),
  (2000, 'KE', 'Kenya Era Classics', 1, 'Mega Rider', 'Nameless', 'https://tunemind.co/charts/kenya'),
  (2000, 'KE', 'Kenya Era Classics', 2, 'Atoti', 'Gidi Gidi Maji Maji', 'https://tunemind.co/charts/kenya'),
  (2002, 'KE', 'Kenya Era Classics', 1, 'Unbwogable', 'Gidi Gidi Maji Maji', 'https://tunemind.co/charts/kenya'),
  (2002, 'KE', 'Kenya Era Classics', 2, 'Boomba Train', 'E-Sir featuring Nameless', 'https://tunemind.co/charts/kenya'),
  (2003, 'KE', 'Kenya Era Classics', 1, 'Mos Mos', 'E-Sir featuring Brenda', 'https://tunemind.co/charts/kenya'),
  (2003, 'KE', 'Kenya Era Classics', 2, 'Ninanoki', 'Nameless featuring Amani', 'https://tunemind.co/charts/kenya'),
  (2004, 'KE', 'Kenya Era Classics', 1, 'Manyake', 'Circuite & Joel', 'https://tunemind.co/charts/kenya'),
  (2004, 'KE', 'Kenya Era Classics', 2, 'Kwaheri', 'Jua Cali featuring Sanaipei Tande', 'https://tunemind.co/charts/kenya'),
  (2005, 'KE', 'Kenya Era Classics', 1, 'Keroro', 'Nonini', 'https://tunemind.co/charts/kenya'),
  (2005, 'KE', 'Kenya Era Classics', 2, 'Ruka', 'Jua Cali', 'https://tunemind.co/charts/kenya'),
  (2006, 'KE', 'Kenya Era Classics', 1, 'Sinzia', 'Nameless', 'https://tunemind.co/charts/kenya'),
  (2006, 'KE', 'Kenya Era Classics', 2, 'Wasee', 'Kleptomaniax', 'https://tunemind.co/charts/kenya'),
  (2008, 'KE', 'Kenya Era Classics', 1, 'Bongo Lala', 'Jua Cali', 'https://tunemind.co/charts/kenya'),
  (2008, 'KE', 'Kenya Era Classics', 2, 'Lazizi', 'Sauti Sol', 'https://tunemind.co/charts/kenya'),
  (2010, 'KE', 'Kenya Era Classics', 1, 'Blue Sky', 'Sauti Sol', 'https://tunemind.co/charts/kenya'),
  (2010, 'KE', 'Kenya Era Classics', 2, 'Kare', 'P-Unit', 'https://tunemind.co/charts/kenya'),
  (2012, 'KE', 'Kenya Era Classics', 1, 'You Guy', 'P-Unit featuring Collo', 'https://tunemind.co/charts/kenya'),
  (2012, 'KE', 'Kenya Era Classics', 2, 'Still the One', 'Sauti Sol', 'https://tunemind.co/charts/kenya'),
  (2014, 'KE', 'Kenya Era Classics', 1, 'Sura Yako', 'Sauti Sol', 'https://tunemind.co/charts/kenya'),
  (2014, 'KE', 'Kenya Era Classics', 2, 'Nishike', 'Sauti Sol', 'https://tunemind.co/charts/kenya'),
  (2016, 'KE', 'Kenya Era Classics', 1, 'Mungu Pekee', 'Nyashinski', 'https://tunemind.co/charts/kenya'),
  (2016, 'KE', 'Kenya Era Classics', 2, 'Kuliko Jana', 'Sauti Sol', 'https://tunemind.co/charts/kenya'),
  (2017, 'KE', 'Kenya Era Classics', 1, 'Malaika', 'Nyashinski', 'https://tunemind.co/charts/kenya'),
  (2017, 'KE', 'Kenya Era Classics', 2, 'Melanin', 'Sauti Sol featuring Patoranking', 'https://tunemind.co/charts/kenya'),
  (2018, 'KE', 'Kenya Era Classics', 1, 'Short N Sweet', 'Sauti Sol featuring Nyashinski', 'https://tunemind.co/charts/kenya'),
  (2018, 'KE', 'Kenya Era Classics', 2, 'Kwangwaru', 'Harmonize featuring Diamond Platnumz', 'https://tunemind.co/charts/kenya'),
  (2019, 'KE', 'Kenya Streaming Highlights', 1, 'Wamlambez', 'Sailors', 'https://tunemind.co/charts/kenya'),
  (2019, 'KE', 'Kenya Streaming Highlights', 2, 'Extravaganza', 'Sauti Sol', 'https://tunemind.co/charts/kenya'),
  (2020, 'KE', 'Kenya Streaming Highlights', 1, 'Suzanna', 'Sauti Sol', 'https://tunemind.co/charts/kenya'),
  (2020, 'KE', 'Kenya Streaming Highlights', 2, 'Utawezana', 'Femi One featuring Mejja', 'https://tunemind.co/charts/kenya'),
  (2021, 'KE', 'Kenya Streaming Highlights', 1, 'Sipangwingwi', 'Exray Taniua featuring Trio Mio & Ssaru', 'https://tunemind.co/charts/kenya'),
  (2021, 'KE', 'Kenya Streaming Highlights', 2, 'Shamra Shamra', 'Mejja', 'https://tunemind.co/charts/kenya'),
  (2022, 'KE', 'Kenya Streaming Highlights', 1, 'Miondoko', 'Rico Gang', 'https://tunemind.co/charts/kenya'),
  (2022, 'KE', 'Kenya Streaming Highlights', 2, 'Vaida', 'Harry Richie', 'https://tunemind.co/charts/kenya'),
  (2023, 'KE', 'Kenya Streaming Highlights', 1, 'Kuna Kuna', 'Vic West featuring Fathermoh, Savara, Brandy Maina & Thee Exit Band', 'https://tunemind.co/charts/kenya'),
  (2023, 'KE', 'Kenya Streaming Highlights', 2, 'Wangu', 'Nadia Mukami featuring Sanaipei Tande', 'https://tunemind.co/charts/kenya'),
  (2024, 'KE', 'Kenya Streaming Highlights', 1, 'Anguka Nayo', 'Wadagliz', 'https://tunemind.co/charts/kenya'),
  (2024, 'KE', 'Kenya Streaming Highlights', 2, 'Set It', 'Dyana Cods featuring AJAY', 'https://tunemind.co/charts/kenya'),
  (2025, 'KE', 'Kenya Streaming Highlights', 1, 'Rada', 'Bien', 'https://tunemind.co/charts/kenya'),
  (2025, 'KE', 'Kenya Streaming Highlights', 2, 'Kudade', 'Fathermoh featuring Harry Craze', 'https://tunemind.co/charts/kenya'),
  -- Nigeria (NG) Era Highlights
  (2004, 'NG', 'Nigeria Era Classics', 1, 'African Queen', '2Baba', 'https://tunemind.co/charts/nigeria'),
  (2004, 'NG', 'Nigeria Era Classics', 2, 'Do Me', 'P-Square', 'https://tunemind.co/charts/nigeria'),
  (2011, 'NG', 'Nigeria Era Classics', 1, 'Holla at Your Boy', 'Wizkid', 'https://tunemind.co/charts/nigeria'),
  (2011, 'NG', 'Nigeria Era Classics', 2, 'Oliver Twist', 'D''banj', 'https://tunemind.co/charts/nigeria'),
  (2018, 'NG', 'Nigeria Era Classics', 1, 'Ye', 'Burna Boy', 'https://tunemind.co/charts/nigeria'),
  (2018, 'NG', 'Nigeria Era Classics', 2, 'Soco', 'Starboy featuring Wizkid, Ceeza Milli, Spotless & Terri', 'https://tunemind.co/charts/nigeria'),
  (2020, 'NG', 'Nigeria Streaming Highlights', 1, 'Essence', 'Wizkid featuring Tems', 'https://tunemind.co/charts/nigeria'),
  (2020, 'NG', 'Nigeria Streaming Highlights', 2, 'FEM', 'Davido', 'https://tunemind.co/charts/nigeria'),
  (2022, 'NG', 'Nigeria Streaming Highlights', 1, 'Last Last', 'Burna Boy', 'https://tunemind.co/charts/nigeria'),
  (2022, 'NG', 'Nigeria Streaming Highlights', 2, 'Calm Down', 'Rema', 'https://tunemind.co/charts/nigeria'),
  (2023, 'NG', 'Nigeria Streaming Highlights', 1, 'Lonely at the Top', 'Asake', 'https://tunemind.co/charts/nigeria'),
  (2023, 'NG', 'Nigeria Streaming Highlights', 2, 'Unavailable', 'Davido featuring Musa Keys', 'https://tunemind.co/charts/nigeria'),
  (2024, 'NG', 'Nigeria Streaming Highlights', 1, 'Tshwala Bam', 'TitoM & Yuppe', 'https://tunemind.co/charts/nigeria'),
  (2024, 'NG', 'Nigeria Streaming Highlights', 2, 'Ogechi', 'BoyPee, Hyce & Brown Joel', 'https://tunemind.co/charts/nigeria'),
  -- South Africa (ZA) Era Highlights
  (2000, 'ZA', 'South Africa Era Classics', 1, 'Vulindlela', 'Brenda Fassie', 'https://tunemind.co/charts/south-africa'),
  (2000, 'ZA', 'South Africa Era Classics', 2, 'Weekend Special', 'Brenda Fassie', 'https://tunemind.co/charts/south-africa'),
  (2019, 'ZA', 'South Africa Streaming Highlights', 1, 'Jerusalema', 'Master KG featuring Nomcebo Zikode', 'https://tunemind.co/charts/south-africa'),
  (2019, 'ZA', 'South Africa Streaming Highlights', 2, 'Labantwana Ama Uber', 'Semi Tee featuring Miano & Kammu Dee', 'https://tunemind.co/charts/south-africa'),
  (2023, 'ZA', 'South Africa Streaming Highlights', 1, 'Water', 'Tyla', 'https://tunemind.co/charts/south-africa'),
  (2023, 'ZA', 'South Africa Streaming Highlights', 2, 'Mnike', 'Tyler ICU & Tumelo_za', 'https://tunemind.co/charts/south-africa'),
  (2024, 'ZA', 'South Africa Streaming Highlights', 1, 'Tshwala Bam', 'TitoM & Yuppe featuring S.N.E & EeQue', 'https://tunemind.co/charts/south-africa'),
  (2024, 'ZA', 'South Africa Streaming Highlights', 2, 'Imithandazo', 'Kabza De Small & Mthunzi', 'https://tunemind.co/charts/south-africa'),
  -- UK (GB) Official Year-End Highlights
  (1995, 'GB', 'UK Official Year-End', 1, 'Unchained Melody', 'Robson & Jerome', 'https://www.officialcharts.com/charts/end-of-year-singles-chart/'),
  (1995, 'GB', 'UK Official Year-End', 2, 'Gangsta''s Paradise', 'Coolio', 'https://www.officialcharts.com/charts/end-of-year-singles-chart/'),
  (2011, 'GB', 'UK Official Year-End', 1, 'Someone Like You', 'Adele', 'https://www.officialcharts.com/charts/end-of-year-singles-chart/'),
  (2011, 'GB', 'UK Official Year-End', 2, 'Moves Like Jagger', 'Maroon 5 featuring Christina Aguilera', 'https://www.officialcharts.com/charts/end-of-year-singles-chart/'),
  (2023, 'GB', 'UK Official Year-End', 1, 'Flowers', 'Miley Cyrus', 'https://www.officialcharts.com/charts/end-of-year-singles-chart/'),
  (2023, 'GB', 'UK Official Year-End', 2, 'Sprinter', 'Dave & Central Cee', 'https://www.officialcharts.com/charts/end-of-year-singles-chart/'),
  (2024, 'GB', 'UK Official Year-End', 1, 'Stick Season', 'Noah Kahan', 'https://www.officialcharts.com/charts/end-of-year-singles-chart/'),
  (2024, 'GB', 'UK Official Year-End', 2, 'Beautiful Things', 'Benson Boone', 'https://www.officialcharts.com/charts/end-of-year-singles-chart/'),
  -- US (US) Billboard Year-End Highlights
  (2003, 'US', 'Billboard Year-End Hot 100', 1, 'In da Club', '50 Cent', 'https://www.billboard.com/charts/year-end/'),
  (2003, 'US', 'Billboard Year-End Hot 100', 2, 'Ignition (Remix)', 'R. Kelly', 'https://www.billboard.com/charts/year-end/'),
  (2015, 'US', 'Billboard Year-End Hot 100', 1, 'Uptown Funk', 'Mark Ronson featuring Bruno Mars', 'https://www.billboard.com/charts/year-end/'),
  (2015, 'US', 'Billboard Year-End Hot 100', 2, 'Thinking Out Loud', 'Ed Sheeran', 'https://www.billboard.com/charts/year-end/'),
  (2023, 'US', 'Billboard Year-End Hot 100', 1, 'Last Night', 'Morgan Wallen', 'https://www.billboard.com/charts/year-end/'),
  (2023, 'US', 'Billboard Year-End Hot 100', 2, 'Flowers', 'Miley Cyrus', 'https://www.billboard.com/charts/year-end/'),
  (2024, 'US', 'Billboard Year-End Hot 100', 1, 'Lose Control', 'Teddy Swims', 'https://www.billboard.com/charts/year-end/'),
  (2024, 'US', 'Billboard Year-End Hot 100', 2, 'A Bar Song (Tipsy)', 'Shaboozey', 'https://www.billboard.com/charts/year-end/')
on conflict do nothing;

commit;
