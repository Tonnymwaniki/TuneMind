import { appendFileSync, mkdirSync } from 'node:fs';
import { getGraphDb } from '../src/musicGraph/lib/db';
import { getGraphEnv } from '../src/musicGraph/lib/env';
import { getJson } from '../src/musicGraph/lib/http';
import { hydrateSongs } from '../src/musicGraph/tools/common';

mkdirSync('data', { recursive: true });

async function lrclib(title: string, artist: string): Promise<string | null> {
  const env = getGraphEnv();
  const H = { 'User-Agent': env.MB_USER_AGENT };
  const q = new URLSearchParams({ track_name: title, artist_name: artist });
  let r = await getJson(`https://lrclib.net/api/get?${q}`, { minGapMs: 250, headers: H });
  if (!r) {
    const list = await getJson(`https://lrclib.net/api/search?${q}`, { minGapMs: 250, headers: H });
    r = Array.isArray(list) ? list[0] ?? null : null;
  }
  return r && !r.instrumental && r.plainLyrics ? String(r.plainLyrics) : null;
}

const MAX_SONGS = Number(process.argv[2] ?? Infinity);

async function main() {
  const db = getGraphDb();
  let processed = 0;
  let hits = 0;
  while (processed < MAX_SONGS) {
    const batchLim = Number.isFinite(MAX_SONGS) ? Math.min(50, MAX_SONGS - processed) : 50;
    const { data: songs, error } = await db.rpc('songs_missing_lyrics', { lim: batchLim });
    if (error) throw error;
    if (!songs?.length) break;

    const cards = await hydrateSongs(songs.map((s: any) => s.id));
    if (!cards.length) break;

    for (const s of cards) {
      processed += 1;
      const text = s.artists[0] ? await lrclib(s.title, s.artists[0]).catch(() => null) : null;
      if (text) {
        hits += 1;
        await db.from('lyrics').upsert({ song_id: s.id, plain: text, source: 'lrclib' });
        console.log('✓', s.title, `(${hits} hits / ${processed})`);
      } else {
        await db.from('lyrics').upsert({ song_id: s.id, plain: null, source: 'miss' });
        appendFileSync(
          'data/lyrics_misses.jsonl',
          JSON.stringify({ id: s.id, title: s.title, artist: s.artists[0] }) + '\n',
        );
      }
      if (processed >= MAX_SONGS) break;
    }
  }
  console.log(`Lyrics enrichment complete. processed=${processed}, hits=${hits}`);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
