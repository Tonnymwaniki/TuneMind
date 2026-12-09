import { Type } from '@google/genai';
import { getGraphDb } from '../lib/db';
import { embed } from '../lib/gemini';
import { type GraphTool, rrf, hydrateSongs } from './common';

export const search_lyrics: GraphTool = {
  declaration: {
    name: 'search_lyrics',
    description:
      'Fuzzy + keyword search over lyric fragments. Tolerates misheard or partial words. Use when the user quotes or half-remembers lyrics. NEVER outputs full lyrics.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        text: { type: Type.STRING, description: 'The lyric fragment as the user typed it' },
        limit: { type: Type.INTEGER },
      },
      required: ['text'],
    },
  },
  async run({ text, limit = 20 }, ctx) {
    const db = getGraphDb();
    const { data, error } = await db.rpc('search_lyrics_rpc', { q: text, lim: limit });
    if (error) throw error;
    const ids = (data ?? []).map((r: any) => r.song_id);
    ctx.rankedLists.push(ids);
    ctx.state.candidateIds = rrf(ctx.rankedLists).slice(0, 30);
    ctx.trace.push({ tool: 'search_lyrics', args: { text }, summary: `${ids.length} lyric matches` });
    return { results: await hydrateSongs(ids.slice(0, 10)) };
  },
};

export const semantic_search: GraphTool = {
  declaration: {
    name: 'semantic_search',
    description:
      'Vector search by meaning, mood or theme (e.g. "song about missing home in the rain"). Optional filters narrow the index.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        description: { type: Type.STRING },
        genre: { type: Type.STRING },
        language: { type: Type.STRING },
        country: { type: Type.STRING, description: 'ISO country code, e.g. KE' },
        year_min: { type: Type.INTEGER },
        year_max: { type: Type.INTEGER },
        limit: { type: Type.INTEGER },
      },
      required: ['description'],
    },
  },
  async run(a, ctx) {
    const db = getGraphDb();
    const [vec] = await embed([a.description], 'RETRIEVAL_QUERY');
    const { data, error } = await db.rpc('semantic_search_rpc', {
      query_embedding: vec,
      lim: a.limit ?? 20,
      f_genre: a.genre ?? null,
      f_lang: a.language ?? null,
      f_country: a.country ?? null,
      f_year_min: a.year_min ?? null,
      f_year_max: a.year_max ?? null,
    });
    if (error) throw error;
    const ids = (data ?? []).map((r: any) => r.id);
    ctx.rankedLists.push(ids);
    ctx.state.candidateIds = rrf(ctx.rankedLists).slice(0, 30);
    ctx.trace.push({ tool: 'semantic_search', args: a, summary: `${ids.length} semantic matches` });
    return { results: await hydrateSongs(ids.slice(0, 10)) };
  },
};

export const lookup_entity: GraphTool = {
  declaration: {
    name: 'lookup_entity',
    description: 'Resolve a name to a canonical entity id. Use before get_relations or find_path.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        name: { type: Type.STRING },
        type: { type: Type.STRING, enum: ['song', 'artist', 'album', 'genre', 'place'] },
      },
      required: ['name', 'type'],
    },
  },
  async run({ name, type }, ctx) {
    const db = getGraphDb();
    const { data, error } = await db.rpc('lookup_entity_rpc', { q: name, p_type: type, lim: 5 });
    if (error) throw error;
    ctx.trace.push({ tool: 'lookup_entity', args: { name, type }, summary: `${data?.length ?? 0} matches` });
    return { matches: data ?? [] };
  },
};
