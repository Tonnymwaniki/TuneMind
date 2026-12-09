import { Type } from '@google/genai';
import { getGraphDb } from '../lib/db';
import { type DirectedEdge, type GraphRelation, type GraphTool, type JourneyTrack, entityNames, hydrateSongs } from './common';
import { fetchMedia } from './media';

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

function nameEdges(rows: DirectedEdge[], names: Awaited<ReturnType<typeof entityNames>>): GraphRelation[] {
  return rows.flatMap((edge) => {
    const entity = names.get(edge.source_id);
    const subject = entity?.name;
    const object = names.get(edge.target_id)?.name;
    if (!subject || !object) return [];
    const type = entity.type === 'song' ? 'recording' : entity.type === 'artist' ? 'artist' : null;
    const source_url = edge.source_api === 'musicbrainz' && type && /^[0-9a-f-]{36}$/i.test(entity.mbid ?? '')
      ? `https://musicbrainz.org/${type}/${entity.mbid}` : undefined;
    return [{ ...edge, subject, object, source_url }];
  });
}

export async function getDirectedRelations(
  entityId: string,
  relationTypes: string[],
  direction: 'in' | 'out' | 'both' = 'both',
  depth = 1,
  includeInferred = true,
): Promise<GraphRelation[]> {
  const { data, error } = await getGraphDb().rpc('get_directed_relations_rpc', {
    p_entity: entityId,
    p_rels: relationTypes,
    p_dir: direction,
    p_depth: depth,
    p_min_conf: 0.5,
    p_inferred: includeInferred,
  });
  if (error) throw error;
  const rows: DirectedEdge[] = data ?? [];
  const ids = [...new Set(rows.flatMap((edge) => [edge.source_id, edge.target_id]))];
  return nameEdges(rows, await entityNames(ids));
}

export const get_relations: GraphTool = {
  declaration: {
    name: 'get_relations',
    description:
      'Walk the music graph. Read each edge as subject → relation → object, regardless of traversal direction. Label inferred edges AI-inferred.',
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
    const edges = await getDirectedRelations(
      a.entity_id,
      a.relation_types?.length ? a.relation_types : RELS,
      a.direction,
      a.depth,
      a.include_inferred,
    );
    if (edges.length) ctx.connections = { path: [], relations: edges.slice(0, 18) };
    ctx.trace.push({ tool: 'get_relations', args: a, summary: `${edges.length} edges` });
    return {
      edges: edges.map((edge) => ({
        ...edge,
        from: edge.subject,
        to: edge.object,
        to_id: edge.target_id,
        label: edge.provenance === 'inferred' ? 'AI-inferred' : edge.provenance,
      })),
    };
  },
};

type PathStep = {
  id: string;
  node?: string;
  type?: string;
  via: string | null;
  edge: GraphRelation | null;
};

async function tracePath(fromId: string, toId: string, maxHops: number): Promise<PathStep[]> {
  const { data, error } = await getGraphDb().rpc('find_directed_path_rpc', {
    p_from: fromId,
    p_to: toId,
    p_max: Math.max(1, Math.min(maxHops, 5)),
  });
  if (error) throw error;
  const row = data?.[0];
  if (!row) return [];
  const ids: string[] = row.path;
  const names = await entityNames(ids);
  const byDepth = new Map(nameEdges(row.relations, names).map((edge) => [edge.depth, edge]));
  return ids.map((id, index) => {
    const edge = byDepth.get(index) ?? null;
    return { id, node: names.get(id)?.name, type: names.get(id)?.type, via: edge?.relation ?? null, edge };
  });
}

export const find_path: GraphTool = {
  declaration: {
    name: 'find_path',
    description: 'Shortest connection between two entities. Use each step edge for its stored subject, object and provenance.',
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
    const steps = await tracePath(from_id, to_id, max_hops);
    if (!steps.length) return { path: null, note: 'No path found within the hop limit.' };
    ctx.connections = {
      path: steps.flatMap(({ node }) => node ? [node] : []),
      relations: steps.flatMap(({ edge }) => edge ? [edge] : []),
    };
    ctx.trace.push({ tool: 'find_path', args: { from_id, to_id }, summary: `${steps.length - 1} hops` });
    return { steps };
  },
};

export const build_journey: GraphTool = {
  declaration: {
    name: 'build_journey',
    description: 'Build an ordered listening journey between two indexed songs or artists. Use the returned order and reasons.',
    parameters: {
      type: Type.OBJECT,
      properties: { from_id: { type: Type.STRING }, to_id: { type: Type.STRING } },
      required: ['from_id', 'to_id'],
    },
  },
  async run({ from_id, to_id }, ctx) {
    const steps = await tracePath(from_id, to_id, 5);
    if (!steps.length) return { journey: [], note: 'No connection found within five hops.' };
    const songIds = new Set(steps.filter((step) => step.type === 'song').map((step) => step.id));
    const stops: { id: string; reason: string }[] = [];
    const creditedArtists = new Set(steps.flatMap(({ edge }) => edge?.relation === 'performed_by'
      ? [edge.target_id] : []));

    for (const [index, step] of steps.entries()) {
      const edge = step.edge;
      const link = edge
        ? `${edge.subject} → ${edge.relation.replace(/_/g, ' ')} → ${edge.object}${edge.provenance === 'inferred' ? ' (AI-inferred)' : ''}`
        : index === 0 ? 'Starting point' : 'Stop on the indexed path';
      if (step.type === 'song') {
        stops.push({ id: step.id, reason: link });
      } else if (step.type === 'artist' && !creditedArtists.has(step.id)) {
        const credits = await getDirectedRelations(step.id, ['performed_by'], 'in', 1, false);
        const credit = credits.find((item) => !songIds.has(item.source_id));
        if (credit) {
          songIds.add(credit.source_id);
          stops.push({ id: credit.source_id, reason: `${link}. Track credited to ${step.node}.` });
        }
      }
    }

    const songs = await hydrateSongs(stops.map((stop) => stop.id));
    if (songs.length < 2) return { journey: [], note: 'The path has fewer than two indexed songs.' };
    const reasons = new Map(stops.map(({ id, reason }) => [id, reason]));
    const journey: JourneyTrack[] = await Promise.all(songs.map(async (song) => {
      const media = await fetchMedia(song.id).catch(() => null);
      return {
        track_id: song.id,
        title: song.title,
        artist: song.artists.join(', '),
        reason: reasons.get(song.id) ?? 'Stop on the indexed path',
        album_art_url: media?.art_url ?? undefined,
        preview_url: media?.preview_url ?? undefined,
        play_url: media?.play_url ?? undefined,
      };
    }));
    ctx.journey = journey;
    ctx.connections = {
      path: steps.flatMap(({ node }) => node ? [node] : []),
      relations: steps.flatMap(({ edge }) => edge ? [edge] : []),
    };
    ctx.trace.push({ tool: 'build_journey', args: { from_id, to_id }, summary: `${journey.length} journey stops` });
    return { path: ctx.connections.path, journey };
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
        exclude_ids: { type: Type.ARRAY, items: { type: Type.STRING }, description: 'IDs the user explicitly rejected' },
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
    const excluded = new Set(Array.isArray(a.exclude_ids) ? a.exclude_ids : []);
    const songs = await hydrateSongs(ids.filter(id => !excluded.has(id)));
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
      if (excluded.size) ctx.state.candidateIds = songs.map((song) => song.id);
      return {
        kept: 0,
        note: excluded.size ? 'Excluded the rejected candidates. Ask for another clue if the list is empty.'
          : 'Filter matched nothing; shortlist unchanged. Metadata may be missing.',
        results: songs.slice(0, 5),
      };
    }
    ctx.state.candidateIds = kept.map((s) => s.id);
    ctx.trace.push({ tool: 'filter_candidates', args: a, summary: `${kept.length} left` });
    return { kept: kept.length, results: kept.slice(0, 5) };
  },
};
