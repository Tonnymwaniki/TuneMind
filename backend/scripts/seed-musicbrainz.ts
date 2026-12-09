import { getGraphDb } from '../src/musicGraph/lib/db';
import { getGraphEnv } from '../src/musicGraph/lib/env';
import { getJson } from '../src/musicGraph/lib/http';

const MB = 'https://musicbrainz.org/ws/2';
const COUNTRIES = ['KE', 'TZ', 'UG', 'NG', 'ZA', 'GH'];
const TAGS = ['gengetone', 'benga', 'bongo flava', 'afrobeats', 'amapiano', 'taarab', 'kenyan gospel', 'genge'];
const CURATED_ARTISTS = [
  'Sauti Sol',
  'Nyashinski',
  'Diamond Platnumz',
  'Harmonize',
  'Burna Boy',
  'Wizkid',
  'Tems',
  'Tyla',
  'Black Sherif',
  'Eddy Kenzo',
];
const rawArgs = process.argv.slice(2);
const ONLY_ARG = rawArgs.find((a) => a.startsWith('--only='))?.slice('--only='.length);
const ARTISTS_PER_SEED = Number(rawArgs.find((a) => /^\d+$/.test(a)) ?? 50);
const RECORDINGS_PER_ARTIST = 100;

const slug = (s: string) => s.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/(^-|-$)/g, '');

function mb(path: string, params: Record<string, string>) {
  const env = getGraphEnv();
  const url = `${MB}/${path}?${new URLSearchParams({ fmt: 'json', ...params })}`;
  return getJson(url, {
    minGapMs: 1100,
    headers: { 'User-Agent': env.MB_USER_AGENT },
  });
}

async function upsertEntity(row: any): Promise<string> {
  const db = getGraphDb();
  const { data, error } = await db.from('entities').upsert(row, { onConflict: 'key' }).select('id').single();
  if (error) throw error;
  return data.id;
}

async function bulkUpsertEntities(rows: any[]): Promise<Map<string, string>> {
  const db = getGraphDb();
  const deduped = new Map<string, any>();
  for (const row of rows) {
    if (!row?.key) continue;
    const prev = deduped.get(row.key);
    // Keep richer metadata when merging a stub and a full entity record in the same batch.
    deduped.set(row.key, prev ? { ...prev, ...row, country: row.country ?? prev.country, year: row.year ?? prev.year } : row);
  }
  const uniqueRows = [...deduped.values()];
  const idByKey = new Map<string, string>();
  for (let i = 0; i < uniqueRows.length; i += 100) {
    const chunk = uniqueRows.slice(i, i + 100);
    const { data, error } = await db.from('entities').upsert(chunk, { onConflict: 'key' }).select('id,key');
    if (error) throw error;
    for (const r of data ?? []) idByKey.set(r.key, r.id);
  }
  return idByKey;
}

async function bulkAddEdges(
  rows: Array<{ source_id: string; relation: string; target_id: string; confidence?: number }>,
) {
  const db = getGraphDb();
  const deduped = new Map<string, any>();
  for (const row of rows) {
    if (!row.source_id || !row.relation || !row.target_id) continue;
    deduped.set(`${row.source_id}|${row.relation}|${row.target_id}`, {
      provenance: 'fact',
      confidence: 1,
      source_api: 'musicbrainz',
      ...row,
    });
  }
  const uniqueEdges = [...deduped.values()];
  for (let i = 0; i < uniqueEdges.length; i += 200) {
    const chunk = uniqueEdges.slice(i, i + 200);
    const { error } = await db
      .from('edges')
      .upsert(chunk, { onConflict: 'source_id,relation,target_id', ignoreDuplicates: true });
    if (error) throw error;
  }
}

function artistStubRow(a: { id: string; name: string }, country?: string) {
  return {
    key: `mb:artist:${a.id}`,
    type: 'artist',
    name: a.name,
    mbid: a.id,
    country: country ?? null,
  };
}

export async function ingestArtist(mbid: string, fallbackCountry?: string) {
  const db = getGraphDb();
  const { data: existing } = await db
    .from('entities')
    .select('id,meta')
    .eq('key', `mb:artist:${mbid}`)
    .maybeSingle();
  if (existing?.meta?.ingested) return;

  const a = await mb(`artist/${mbid}`, { inc: 'genres+artist-rels' });
  if (!a) return;

  const artistId = await upsertEntity({
    key: `mb:artist:${mbid}`,
    type: 'artist',
    name: a.name,
    mbid,
    country: a.country ?? fallbackCountry ?? null,
    meta: { type: a.type ?? null, ingested: false },
  });

  const preEntities: any[] = [];
  for (const g of a.genres ?? []) {
    preEntities.push({ key: `genre:${slug(g.name)}`, type: 'genre', name: g.name });
  }
  for (const r of a.relations ?? []) {
    if (r.type === 'member of band' && r.artist) {
      preEntities.push(artistStubRow(r.artist));
    }
  }
  const preIds = await bulkUpsertEntities(preEntities);
  const preEdges: Array<{ source_id: string; relation: string; target_id: string; confidence?: number }> = [];
  for (const g of a.genres ?? []) {
    const genreId = preIds.get(`genre:${slug(g.name)}`);
    if (genreId) preEdges.push({ source_id: artistId, relation: 'has_genre', target_id: genreId, confidence: 0.9 });
  }
  for (const r of a.relations ?? []) {
    if (r.type === 'member of band' && r.artist) {
      const other = preIds.get(`mb:artist:${r.artist.id}`);
      if (!other) continue;
      if (r.direction === 'backward') preEdges.push({ source_id: other, relation: 'member_of', target_id: artistId });
      else preEdges.push({ source_id: artistId, relation: 'member_of', target_id: other });
    }
  }
  await bulkAddEdges(preEdges);

  let rec = await mb('recording', {
    artist: mbid,
    inc: 'artist-credits+recording-rels',
    limit: String(RECORDINGS_PER_ARTIST),
  }).catch(() => null);
  if (!rec) {
    rec = await mb('recording', {
      artist: mbid,
      inc: 'artist-credits',
      limit: String(RECORDINGS_PER_ARTIST),
    });
  }

  const seen = new Set<string>();
  const keptRecordings: any[] = [];
  const batchEntities: any[] = [];
  for (const r of rec?.recordings ?? []) {
    const titleKey = String(r.title || '').toLowerCase().replace(/\(.*?\)/g, '').trim();
    if (!titleKey || seen.has(titleKey) || /\b(live|remix|instrumental|karaoke|acoustic)\b/i.test(r.title)) {
      continue;
    }
    seen.add(titleKey);
    keptRecordings.push(r);

    const year = r['first-release-date'] ? Number(String(r['first-release-date']).slice(0, 4)) : null;
    batchEntities.push({
      key: `mb:rec:${r.id}`,
      type: 'song',
      name: r.title,
      mbid: r.id,
      year: Number.isFinite(year) ? year : null,
      country: a.country ?? fallbackCountry ?? null,
    });

    for (const c of r['artist-credit'] ?? []) {
      if (c?.artist) batchEntities.push(artistStubRow(c.artist));
    }
    for (const rel of r.relations ?? []) {
      if (rel.type === 'samples material' && rel.recording) {
        batchEntities.push({
          key: `mb:rec:${rel.recording.id}`,
          type: 'song',
          name: rel.recording.title,
          mbid: rel.recording.id,
        });
      }
      if (rel.type === 'producer' && rel.artist) {
        batchEntities.push(artistStubRow(rel.artist));
      }
    }
  }

  const idMap = await bulkUpsertEntities(batchEntities);
  const edgeBatch: Array<{ source_id: string; relation: string; target_id: string }> = [];
  for (const r of keptRecordings) {
    const songId = idMap.get(`mb:rec:${r.id}`);
    if (!songId) continue;
    for (const [i, c] of (r['artist-credit'] ?? []).entries()) {
      if (!c?.artist) continue;
      const credId = idMap.get(`mb:artist:${c.artist.id}`);
      if (!credId) continue;
      const feat = i > 0 && /feat|ft\.?/i.test(r['artist-credit'][i - 1]?.joinphrase ?? '');
      edgeBatch.push({ source_id: songId, relation: feat ? 'featured' : 'performed_by', target_id: credId });
    }
    for (const rel of r.relations ?? []) {
      if (rel.type === 'samples material' && rel.recording) {
        const otherId = idMap.get(`mb:rec:${rel.recording.id}`);
        if (!otherId) continue;
        if (rel.direction === 'backward') edgeBatch.push({ source_id: otherId, relation: 'sampled', target_id: songId });
        else edgeBatch.push({ source_id: songId, relation: 'sampled', target_id: otherId });
      }
      if (rel.type === 'producer' && rel.artist) {
        const prodId = idMap.get(`mb:artist:${rel.artist.id}`);
        if (prodId) edgeBatch.push({ source_id: songId, relation: 'produced_by', target_id: prodId });
      }
    }
  }
  await bulkAddEdges(edgeBatch);

  await db.from('entities').update({ meta: { type: a.type ?? null, ingested: true } }).eq('id', artistId);
  console.log(`✓ ${a.name} (${seen.size} songs, ${edgeBatch.length} edges)`);
}

async function main() {
  const env = getGraphEnv();
  console.log(`[seed-musicbrainz] Using User-Agent="${env.MB_USER_AGENT}" minGapMs=1100`);
  if (ONLY_ARG) {
    const found = await mb('artist', { query: `artist:"${ONLY_ARG}"`, limit: '3' });
    const top = found?.artists?.[0];
    if (top) await ingestArtist(top.id, top.country);
    console.log('Done.');
    return;
  }

  const seeds: { q: string; limit: number; country?: string }[] = [
    ...CURATED_ARTISTS.map((name) => ({ q: `artist:"${name}"`, limit: 1 })),
    ...COUNTRIES.map((c) => ({ q: `country:${c}`, limit: Math.min(ARTISTS_PER_SEED, 100), country: c })),
    ...TAGS.map((t) => ({ q: `tag:"${t}"`, limit: Math.min(ARTISTS_PER_SEED, 100) })),
  ];
  for (const s of seeds) {
    console.log(`\n== seed ${s.q}`);
    const found = await mb('artist', { query: s.q, limit: String(s.limit) });
    for (const art of found?.artists ?? []) {
      try {
        await ingestArtist(art.id, s.country);
      } catch (e) {
        console.error('! failed', art.name, e);
      }
    }
  }
  console.log('Done.');
}

if (require.main === module) {
  main().catch((err) => {
    console.error(err);
    process.exit(1);
  });
}
