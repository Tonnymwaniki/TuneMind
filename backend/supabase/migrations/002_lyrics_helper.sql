create or replace function songs_missing_lyrics(lim int default 50)
returns table (id uuid) language sql stable as $$
  select e.id from entities e
  left join lyrics l on l.song_id = e.id
  where e.type = 'song' and l.song_id is null
  limit lim;
$$;
