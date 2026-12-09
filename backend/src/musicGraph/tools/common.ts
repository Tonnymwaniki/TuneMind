import type { FunctionDeclaration } from '@google/genai';
import { getGraphDb } from '../lib/db';
import type { EraSnapshot, LifeMoment } from './chatContext';

export type GraphState = { candidateIds: string[] };

export type GraphTraceStep = {
  tool: string;
  args: unknown;
  summary: string;
};

export type GraphCtx = {
  state: GraphState;
  rankedLists: string[][];
  trace: GraphTraceStep[];
  userId?: string;
  lastQuery?: string;
  turns: number;
  songStory?: SongStory;
  connections?: GraphConnections;
  journey?: JourneyTrack[];
  eraSnapshots?: EraSnapshot[];
  timeline?: LifeMoment[];
};

export type DirectedEdge = {
  source_id: string;
  relation: string;
  target_id: string;
  reached_id: string;
  depth: number;
  confidence: number;
  provenance: 'fact' | 'inferred' | 'user_confirmed';
  source_api: string | null;
};

export type GraphRelation = DirectedEdge & {
  subject: string;
  object: string;
  source_url?: string;
};

export type GraphConnections = {
  path: string[];
  relations: GraphRelation[];
};

export type JourneyTrack = {
  track_id: string;
  title: string;
  artist: string;
  reason: string;
  album_art_url?: string;
  preview_url?: string;
  play_url?: string;
};

export type SongStory = {
  song: { id: string; title: string; year: number | null };
  relations: GraphRelation[];
};

export type GraphTool = {
  declaration: FunctionDeclaration;
  run: (args: any, ctx: GraphCtx) => Promise<any>;
};

export function rrf(lists: string[][], k = 60): string[] {
  const s = new Map<string, number>();
  for (const l of lists) {
    l.forEach((id, i) => s.set(id, (s.get(id) ?? 0) + 1 / (k + i + 1)));
  }
  return [...s.entries()].sort((a, b) => b[1] - a[1]).map(([id]) => id);
}

export type SongCard = {
  id: string;
  title: string;
  artists: string[];
  year: number | null;
  language: string | null;
  country: string | null;
  genres: string[];
  themes?: string[];
  moods?: string[];
  inferred_fields?: string[];
  is_ai_inferred?: boolean;
  meta: any;
};

// Never selects lyrics. Keep it that way.
export async function hydrateSongs(ids: string[]): Promise<SongCard[]> {
  if (!ids.length) return [];
  const db = getGraphDb();
  const [{ data: songs }, { data: credits }, { data: genres }, { data: inferredTags }] = await Promise.all([
    db.from('entities').select('id,name,year,language,country,meta').in('id', ids),
    db
      .from('edges')
      .select('source_id, relation, artist:entities!edges_target_id_fkey(name)')
      .in('source_id', ids)
      .in('relation', ['performed_by', 'featured']),
    db
      .from('edges')
      .select('source_id, genre:entities!edges_target_id_fkey(name)')
      .in('source_id', ids)
      .eq('relation', 'has_genre'),
    db
      .from('edges')
      .select('source_id, relation, provenance, t:entities!edges_target_id_fkey(name)')
      .in('source_id', ids)
      .in('relation', ['about_theme', 'has_mood']),
  ]);

  const byId = new Map((songs ?? []).map((s: any) => [s.id, s]));
  return ids
    .filter((id) => byId.has(id))
    .map((id) => {
      const s: any = byId.get(id);
      const songInferred = (inferredTags ?? []).filter((x: any) => x.source_id === id);
      const themes = songInferred
        .filter((x: any) => x.relation === 'about_theme')
        .map((x: any) => x.t?.name)
        .filter(Boolean);
      const moods = songInferred
        .filter((x: any) => x.relation === 'has_mood')
        .map((x: any) => x.t?.name)
        .filter(Boolean);
      const inferredFields = Array.isArray(s.meta?.inferred_fields) ? s.meta.inferred_fields : [];
      return {
        id,
        title: s.name,
        year: s.year ?? null,
        language: s.language ?? null,
        country: s.country ?? null,
        meta: s.meta ?? {},
        artists: (credits ?? [])
          .filter((c: any) => c.source_id === id)
          .map((c: any) => c.artist?.name)
          .filter(Boolean),
        genres: (genres ?? [])
          .filter((g: any) => g.source_id === id)
          .map((g: any) => g.genre?.name)
          .filter(Boolean),
        themes,
        moods,
        inferred_fields: inferredFields,
        is_ai_inferred: songInferred.some((x: any) => x.provenance === 'inferred') || inferredFields.length > 0,
      };
    });
}

export async function entityNames(ids: string[]) {
  if (!ids.length) return new Map<string, any>();
  const db = getGraphDb();
  const { data } = await db.from('entities').select('id,name,type,mbid').in('id', ids);
  return new Map((data ?? []).map((e: any) => [e.id, e]));
}
