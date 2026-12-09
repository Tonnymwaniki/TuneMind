import { Type } from '@google/genai';
import { getGraphDb } from '../lib/db';
import { type GraphTool, entityNames, hydrateSongs } from './common';

const RELS = [
  'performed_by',
  'featured',
  'produced_by',
  'member_of',
  'sampled',
  'covered',
  'influenced_by',
  'from_scene',
  'similar_to',
  'has_genre',
  'about_theme',
  'has_mood',
];

export const get_relations: GraphTool = {
  declaration: {
    name: 'get_relations',
    description:
      'Walk the music graph from an entity. "sampled" edges mean source sampled target. Edges marked provenance=inferred are AI-inferred, not facts.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        entity_id: { type: Type.STRING },
        relation_types: { type: Type.ARRAY, items: { type: Type.STRING, enum: RELS } },
        direction: { type: Type.STRING, enum: ['in', 'out', 'both'] },
        depth: { type: Type.INTEGER, description: '1 to 3' },
        include_inferred: { type: Type.BOOLEAN },
      },
      required: ['entity_id'],
    },
  },
  async run(a, ctx) {
    const db = getGraphDb();
    const { data, error } = await db.rpc('get_relations_rpc', {
      p_entity: a.entity_id,
      p_rels: a.relation_types?.length ? a.relation_types : RELS,
      p_dir: a.direction ?? 'both',
      p_depth: Math.min(a.depth ?? 1, 3),
      p_min_conf: 0.5,
      p_inferred: a.include_inferred ?? true,
    });
    if (error) throw error;
    const rows = (data ?? []).slice(0, 60);
    const names = await entityNames([...new Set(rows.flatMap((r: any) => [r.src, r.dst]))] as string[]);
    ctx.trace.push({ tool: 'get_relations', args: a, summary: `${rows.length} edges` });
    return {
      edges: rows.map((r: any) => ({
        from: names.get(r.src)?.name,
        relation: r.relation,
        to: names.get(r.dst)?.name,
        to_id: r.dst,
        depth: r.depth,
        provenance: r.provenance,
        label: r.provenance === 'inferred' ? 'AI-inferred' : r.provenance,
        confidence: r.confidence,
      })),
    };
  },
};

export const find_path: GraphTool = {
  declaration: {
    name: 'find_path',
    description: 'Shortest explainable connection between two entities (e.g. two artists).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        from_id: { type: Type.STRING },
        to_id: { type: Type.STRING },
        max_hops: { type: Type.INTEGER },
      },
      required: ['from_id', 'to_id'],
    },
  },
  async run({ from_id, to_id, max_hops = 4 }, ctx) {
    const db = getGraphDb();
    const { data, error } = await db.rpc('find_path_rpc', {
      p_from: from_id,
      p_to: to_id,
      p_max: Math.min(max_hops, 5),
    });
    if (error) throw error;
    const row = data?.[0];
    if (!row) return { path: null, note: 'No path found within the hop limit.' };
    const names = await entityNames(row.path);
    ctx.trace.push({ tool: 'find_path', args: { from_id, to_id }, summary: `${row.depth} hops` });
    return {
      steps: row.path.map((id: string, i: number) => ({
        node: names.get(id)?.name,
        via: i === 0 ? null : row.rels[i - 1],
      })),
    };
  },
};

export const filter_candidates: GraphTool = {
  declaration: {
    name: 'filter_candidates',
    description:
      'Narrow the current candidate songs using what the user just told you. Omit candidate_ids to use the current shortlist.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        candidate_ids: { type: Type.ARRAY, items: { type: Type.STRING } },
        genre: { type: Type.STRING },
        language: { type: Type.STRING },
        country: { type: Type.STRING },
        year_min: { type: Type.INTEGER },
        year_max: { type: Type.INTEGER },
        vocal: { type: Type.STRING, enum: ['male', 'female', 'group', 'mixed'] },
        tempo: { type: Type.STRING, enum: ['slow', 'mid', 'fast'] },
      },
    },
  },
  async run(a, ctx) {
    const ids: string[] = a.candidate_ids?.length ? a.candidate_ids : ctx.state.candidateIds;
    const songs = await hydrateSongs(ids);
    const kept = songs.filter(
      (s) =>
        (!a.language || s.language?.toLowerCase() === a.language.toLowerCase()) &&
        (!a.country || s.country?.toLowerCase() === a.country.toLowerCase()) &&
        (!a.year_min || (s.year ?? 0) >= a.year_min) &&
        (!a.year_max || (s.year ?? 9999) <= a.year_max) &&
        (!a.genre || s.genres.some((g) => g.toLowerCase() === a.genre.toLowerCase())) &&
        (!a.vocal || s.meta?.vocal === a.vocal) &&
        (!a.tempo || s.meta?.tempo === a.tempo),
    );
    if (!kept.length) {
      return {
        kept: 0,
        note: 'Filter matched nothing; shortlist unchanged. Metadata may be missing.',
        results: songs.slice(0, 5),
      };
    }
    ctx.state.candidateIds = kept.map((s) => s.id);
    ctx.trace.push({ tool: 'filter_candidates', args: a, summary: `${kept.length} left` });
    return { kept: kept.length, results: kept.slice(0, 5) };
  },
};
