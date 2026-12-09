import { getGraphDb } from '../src/musicGraph/lib/db';
import { embed } from '../src/musicGraph/lib/gemini';
import { hydrateSongs } from '../src/musicGraph/tools/common';

const BATCH = 50;
const MAX_SONGS = Number(process.argv[2] ?? Infinity);

async function themesFor(ids: string[]) {
  const db = getGraphDb();
  const { data } = await db
    .from('edges')
    .select('source_id, relation, t:entities!edges_target_id_fkey(name)')
    .in('source_id', ids)
    .in('relation', ['about_theme', 'has_mood']);
  const m = new Map<string, string[]>();
  (data ?? []).forEach((e: any) =>
    m.set(e.source_id, [...(m.get(e.source_id) ?? []), e.t?.name].filter(Boolean)),
  );
  return m;
}

async function fetchUnembeddedIds(limit: number): Promise<string[]> {
  const db = getGraphDb();
  // Prioritize songs that already have LRCLIB lyrics so semantic search covers enriched tracks first.
  const { data: lyricRows } = await db
    .from('lyrics')
    .select('song_id, entities!inner(id, embedding)')
    .not('plain', 'is', null)
    .is('entities.embedding', null)
    .limit(limit);
  const prioritized = (lyricRows ?? []).map((r: any) => r.song_id as string);
  if (prioritized.length >= limit) return prioritized.slice(0, limit);

  const { data: rows, error } = await db
    .from('entities')
    .select('id')
    .eq('type', 'song')
    .is('embedding', null)
    .limit(limit);
  if (error) throw error;
  const seen = new Set(prioritized);
  for (const r of rows ?? []) {
    if (!seen.has(r.id)) prioritized.push(r.id);
    if (prioritized.length >= limit) break;
  }
  return prioritized;
}

async function main() {
  const db = getGraphDb();
  let total = 0;
  while (total < MAX_SONGS) {
    const remaining = Number.isFinite(MAX_SONGS) ? Math.min(BATCH, MAX_SONGS - total) : BATCH;
    const ids = await fetchUnembeddedIds(remaining);
    if (!ids.length) break;

    const [songs, themes, { data: lyr }] = await Promise.all([
      hydrateSongs(ids),
      themesFor(ids),
      db.from('lyrics').select('song_id, plain').in('song_id', ids),
    ]);
    if (!songs.length) break;

    const lyricMap = new Map((lyr ?? []).map((l) => [l.song_id, l.plain as string | null]));
    // Embedded blob is internal only and never exposed through any API.
    const blobs = songs.map(
      (s) =>
        `${s.title} by ${s.artists.join(', ')}. ${s.year ?? ''} ${s.country ?? ''} ${s.language ?? ''}. ` +
        `Genres: ${s.genres.join(', ')}. Themes and moods: ${(themes.get(s.id) ?? []).join(', ')}. ` +
        `${(lyricMap.get(s.id) ?? '').slice(0, 600)}`,
    );
    const vecs = await embed(blobs, 'RETRIEVAL_DOCUMENT');

    for (let i = 0; i < songs.length; i += 10) {
      await Promise.all(
        songs.slice(i, i + 10).map((s, offset) =>
          db.from('entities').update({ embedding: vecs[i + offset] as any }).eq('id', s.id),
        ),
      );
    }
    total += songs.length;
    console.log(`embedded ${songs.length} (total=${total})`);
  }
  console.log('Embedding complete.');
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
