import { Type } from '@google/genai';
import { getGraphDb } from '../src/musicGraph/lib/db';
import { getGraphEnv } from '../src/musicGraph/lib/env';
import { generateWithFallback } from '../src/musicGraph/lib/gemini';
import { hydrateSongs } from '../src/musicGraph/tools/common';

const slug = (s: string) => s.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/(^-|-$)/g, '');
const LIMIT = Number(process.argv[2] ?? 200);

const schema = {
  type: Type.OBJECT,
  properties: {
    language: { type: Type.STRING, description: 'Main language of the lyrics, e.g. Swahili, Sheng, English, Luo' },
    vocal: { type: Type.STRING, enum: ['male', 'female', 'group', 'mixed', 'unknown'] },
    tempo: { type: Type.STRING, enum: ['slow', 'mid', 'fast', 'unknown'] },
    themes: {
      type: Type.ARRAY,
      items: {
        type: Type.OBJECT,
        properties: { name: { type: Type.STRING }, confidence: { type: Type.NUMBER } },
        required: ['name', 'confidence'],
      },
    },
    moods: {
      type: Type.ARRAY,
      items: {
        type: Type.OBJECT,
        properties: { name: { type: Type.STRING }, confidence: { type: Type.NUMBER } },
        required: ['name', 'confidence'],
      },
    },
  },
  required: ['language', 'themes', 'moods'],
};

async function main() {
  const db = getGraphDb();
  const env = getGraphEnv();

  const { data: rows, error } = await db
    .from('lyrics')
    .select('song_id, plain')
    .not('plain', 'is', null)
    .limit(LIMIT);
  if (error) throw error;

  for (const row of rows ?? []) {
    const { data: done } = await db
      .from('edges')
      .select('source_id')
      .eq('source_id', row.song_id)
      .eq('relation', 'about_theme')
      .limit(1);
    if (done?.length) continue;

    const [song] = await hydrateSongs([row.song_id]);
    if (!song) continue;

    let res: any = null;
    try {
      res = await generateWithFallback(
        {
          contents: `Song: "${song.title}" by ${song.artists.join(', ')}.\nLyrics excerpt:\n${String(row.plain).slice(0, 900)}\n\nClassify this song. Themes are 1-3 word topics (e.g. "longing for home", "street hustle"). Give 2-4 themes and 1-3 moods with honest confidence 0-1. Use "unknown" if unsure. Do not quote the lyrics.`,
          config: { responseMimeType: 'application/json', responseSchema: schema, temperature: 0.2 },
        },
        env.GEMINI_MODEL,
      );
    } catch (err: any) {
      console.warn(`! skipping "${song.title}" after retries:`, String(err?.message || err).slice(0, 120));
      continue;
    }

    let out: any;
    try {
      out = JSON.parse(res.text ?? '{}');
    } catch {
      continue;
    }

    await db
      .from('entities')
      .update({
        language: song.language ?? out.language ?? null,
        meta: {
          ...song.meta,
          vocal: out.vocal !== 'unknown' ? out.vocal : undefined,
          tempo: out.tempo !== 'unknown' ? out.tempo : undefined,
          inferred_fields: ['language', 'vocal', 'tempo'],
        },
      })
      .eq('id', song.id);

    for (const [kind, rel, list] of [
      ['theme', 'about_theme', out.themes],
      ['mood', 'has_mood', out.moods],
    ] as const) {
      for (const t of list ?? []) {
        if (!t?.name) continue;
        const { data: ent } = await db
          .from('entities')
          .upsert({ key: `${kind}:${slug(t.name)}`, type: kind, name: t.name }, { onConflict: 'key' })
          .select('id')
          .single();
        if (!ent) continue;
        await db.from('edges').upsert(
          {
            source_id: song.id,
            relation: rel,
            target_id: ent.id,
            provenance: 'inferred',
            confidence: Math.max(0, Math.min(1, Number(t.confidence ?? 0.7))),
            source_api: 'gemini',
          },
          { onConflict: 'source_id,relation,target_id' },
        );
      }
    }
    console.log('tagged (AI-inferred)', song.title);
  }
  console.log('Tagging complete.');
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
