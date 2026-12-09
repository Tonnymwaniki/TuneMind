import { Type } from '@google/genai';
import { getGraphDb } from '../lib/db';
import type { GraphTool } from './common';

export type EraSnapshot = {
  year: number;
  region: string;
  coverage: 'sourced' | 'none';
  charts: Array<{ chart: string; rank: number; title: string; artist: string; source_url: string }>;
};

export type LifeMoment = { id: string; title: string; note: string; happened_on: string | null };

export const get_era_snapshot: GraphTool = {
  declaration: {
    name: 'get_era_snapshot',
    description: 'Look up sourced historical chart ranks for a year and region. Chart ranks establish popularity, not its cause. Report missing coverage.',
    parameters: {
      type: Type.OBJECT,
      properties: { year: { type: Type.INTEGER }, region: { type: Type.STRING, description: 'ISO alpha-2 or GLOBAL' } },
      required: ['year'],
    },
  },
  async run({ year, region = 'GLOBAL' }, ctx) {
    if (!Number.isInteger(year) || year < 1900 || year > 2100 || !/^(GLOBAL|[A-Z]{2})$/.test(region)) {
      return { error: 'Enter a valid year and region.' };
    }
    const { data, error } = await getGraphDb().from('chat_era_entries')
      .select('chart,rank,title,artist,source_url')
      .eq('year', year).eq('region', region).order('rank').order('chart').limit(24);
    if (error) throw error;
    const charts = data ?? [];
    const snapshot: EraSnapshot = { year, region, coverage: charts.length ? 'sourced' : 'none', charts };
    ctx.eraSnapshots = [...(ctx.eraSnapshots ?? []).filter((era) => era.year !== year || era.region !== region), snapshot].slice(-3);
    ctx.trace.push({ tool: 'get_era_snapshot', args: { year, region }, summary: charts.length ? 'Loaded sourced chart ranks' : 'No historical chart coverage' });
    return snapshot;
  },
};

export const get_life_timeline: GraphTool = {
  declaration: {
    name: 'get_life_timeline',
    description: 'Read the authenticated listener’s private saved music moments, only when the listener requests their own timeline or memories.',
    parameters: { type: Type.OBJECT, properties: { year: { type: Type.INTEGER } } },
  },
  async run({ year }, ctx) {
    if (!ctx.userId) return { error: 'Sign in to see your private music moments.' };
    if (year !== undefined && (!Number.isInteger(year) || year < 1900 || year > 2100)) {
      return { error: 'Enter a valid year.' };
    }
    let query = getGraphDb().from('chat_music_moments').select('id,title,note,happened_on')
      .eq('user_id', ctx.userId);
    if (year !== undefined) query = query.gte('happened_on', `${year}-01-01`).lte('happened_on', `${year}-12-31`);
    const { data, error } = await query.order('happened_on', { ascending: false, nullsFirst: false })
      .order('created_at', { ascending: false }).limit(20);
    if (error) throw error;
    ctx.timeline = data ?? [];
    ctx.trace.push({ tool: 'get_life_timeline', args: { year }, summary: 'Loaded your saved music moments' });
    return { moments: ctx.timeline };
  },
};

export const get_community_memories: GraphTool = {
  declaration: {
    name: 'get_community_memories',
    description: 'Read approved community recollections for a song title. Always identify these as Community memory, unverified.',
    parameters: { type: Type.OBJECT, properties: { title: { type: Type.STRING } }, required: ['title'] },
  },
  async run({ title }, ctx) {
    const song = typeof title === 'string' ? title.trim().slice(0, 160) : '';
    if (!song) return { error: 'Enter a song title.' };
    const { data, error } = await getGraphDb().from('chat_community_memories').select('title,note')
      .eq('title', song).eq('status', 'approved').order('created_at', { ascending: false }).limit(5);
    if (error) throw error;
    const memories = data ?? [];
    ctx.trace.push({ tool: 'get_community_memories', args: { title: song }, summary: memories.length + ' approved memories' });
    return { memories, label: 'Community memory, unverified' };
  },
};
