import { readFile } from 'node:fs/promises';
import { z } from 'zod';
import { getGraphDb } from '../src/musicGraph/lib/db';

const entries = z.array(z.object({
  year: z.number().int().min(1900).max(2100),
  region: z.string().regex(/^(GLOBAL|[A-Z]{2})$/),
  chart: z.string().trim().min(1).max(160),
  rank: z.number().int().positive(),
  title: z.string().trim().min(1).max(240),
  artist: z.string().trim().min(1).max(240),
  source_url: z.url({ protocol: /^https$/ }),
})).min(1);

async function main() {
  const path = process.argv[2];
  if (!path) throw new Error('Pass a JSON file of verified historical chart facts.');
  const rows = entries.parse(JSON.parse(await readFile(path, 'utf8')));
  const keys = new Set(rows.map(({ year, region, chart, rank }) => JSON.stringify([year, region, chart, rank])));
  if (keys.size !== rows.length) throw new Error('The input contains multiple entries for a chart rank.');

  const db = getGraphDb();
  for (let offset = 0; offset < rows.length; offset += 200) {
    const { error } = await db.from('chat_era_entries').upsert(rows.slice(offset, offset + 200), {
      onConflict: 'year,region,chart,rank',
    });
    if (error) throw error;
  }
  console.log('Imported', rows.length, 'verified chart rows.');
}

main().catch((error) => { console.error(error instanceof Error ? error.message : error); process.exitCode = 1; });
