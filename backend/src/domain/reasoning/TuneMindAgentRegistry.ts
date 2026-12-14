import { musicGraphTools } from '../../musicGraph/tools';
import type { GraphCtx } from '../../musicGraph/tools/common';
import { isMusicGraphConfigured } from '../../musicGraph/lib/env';
import { pyAiListeningTools } from './PyAiListeningTools';

const name = { type: 'string', maxLength: 160 };
const entityType = { type: 'string', enum: ['song', 'artist', 'album', 'genre'] };
const researchTools = [
  {
    name: 'research_music',
    description: 'Find a song, artist, album or genre in the Music Graph. For a uniquely resolved song, returns indexed credits and relationships with provenance. Clarify ambiguous names.',
    parameters: { type: 'object', properties: { name, entity_type: entityType }, required: ['name', 'entity_type'], additionalProperties: false }
  },
  {
    name: 'compare_music',
    description: 'Find any indexed relationship between two music entities, with attributed facts. Use for unfamiliar comparisons. A missing path only describes Music Graph coverage.',
    parameters: {
      type: 'object', properties: { name, other_name: name, entity_type: entityType, other_type: entityType },
      required: ['name', 'other_name', 'entity_type', 'other_type'], additionalProperties: false
    }
  }
].map(tool => ({ ...tool, execution: 'client' as const }));

export const describeTuneMindTool = {
  name: 'describe_tunemind_capabilities',
  description: 'List real TuneMind features and which operations are available in this session. Use for questions about the app and to discover which music information you can request.',
  execution: 'client' as const,
  parameters: { type: 'object', properties: { feature: { type: 'string', maxLength: 75 } }, additionalProperties: false }
};

export const getResearchTools = () => isMusicGraphConfigured() ? researchTools : [];

const features = [
  { feature: 'Listening Studio', description: 'Activity, rankings and history are based on verified listening observations.', access: 'free', tools: pyAiListeningTools.filter(tool => /listening|top_|personal_songs|forgotten|journey|song_card/.test(tool.name)).map(tool => tool.name) },
  { feature: 'Fresh, Resting and Dopamine Vault', description: 'Fresh highlights ready-to-play tracks. Resting tracks are recovering from listening saturation. Voice sees explicit synced states only.', access: 'free', tools: ['read_synced_vault'] },
  { feature: 'Phone Audio', description: 'Music indexed on the phone can be found in Library and played inside TuneMind with Music & Audio permission.', access: 'free', tools: ['search_phone_audio', 'play_phone_audio', 'read_phone_playback', 'control_phone_audio'] },
  { feature: 'Wraps and Musical DNA', description: 'The Android app builds listening stories and listening-pattern summaries. Voice reads archived Wraps.', access: 'free', tools: ['read_archived_wrap'] },
  { feature: 'For You', description: 'Daily AI recommendations are available through Familiar, Balanced and Explore. Voice can inspect an existing drop.', access: 'premium', tools: ['read_existing_for_you'] },
  { feature: 'Research Chat and Voice', description: 'TuneMind can answer listening questions and research music. Music Graph answers depend on indexed evidence.', access: 'premium', tools: ['research_music', 'compare_music'] },
  { feature: 'Music players and tracking', description: 'TuneMind opens a supported app or search. The user taps Play when the provider requires it. Voice can check available players and tracking permissions.', access: 'free', tools: ['read_device_context'] },
];

export function describeTuneMindCapabilities(query: unknown, advertisedTools: ReadonlySet<string>) {
  const phrase = typeof query === 'string' ? query.trim().toLowerCase().slice(0, 75) : '';
  const matches = features.filter(({ feature, description }) => `${feature} ${description}`.toLowerCase().includes(phrase));
  return {
    found: matches.length > 0,
    features: matches.map(({ tools, ...feature }) => ({
      ...feature, availableVoiceTools: tools.filter(tool => advertisedTools.has(tool))
    }))
  };
}

export async function runTuneMindResearch(name: string, args: Record<string, unknown>, signal: AbortSignal) {
  const context: GraphCtx = { state: { candidateIds: [] }, rankedLists: [], trace: [], turns: 1 };
  const lookup = async (value: unknown, rawType: unknown) => {
    if (typeof value !== 'string' || !value.trim() || !entityType.enum.some(type => type === rawType)) return [];
    signal.throwIfAborted();
    const { matches } = await musicGraphTools.lookup_entity.run({ name: value.trim().slice(0, 160), type: rawType }, context);
    signal.throwIfAborted();
    return (Array.isArray(matches) ? matches : []).filter(row =>
      row && typeof row.id === 'string' && typeof row.name === 'string').slice(0, 4);
  };
  const summary = (row: { name: string; year?: number; type?: string }) => ({
    name: row.name.slice(0, 160), year: row.year ?? null, type: row.type ?? null
  });
  const selects = (rows: { id: string; name: string }[], query: unknown) => {
    const exact = rows.filter(row => row.name.trim().toLowerCase() === String(query).trim().toLowerCase());
    return exact.length === 1 ? exact[0] : rows.length === 1 ? rows[0] : undefined;
  };
  const first = lookup(args.name, args.entity_type);
  if (name === 'compare_music') {
    const [left, right] = await Promise.all([first, lookup(args.other_name, args.other_type)]);
    const from = selects(left, args.name);
    const to = selects(right, args.other_name);
    if (!from || !to) return { source: 'music_graph', status: 'clarify_entities', first: left.map(summary), second: right.map(summary) };
    const { steps } = await musicGraphTools.find_path.run({ from_id: from.id, to_id: to.id, max_hops: 3 }, context);
    signal.throwIfAborted();
    return { source: 'music_graph', status: steps?.length ? 'found' : 'no_indexed_path', first: summary(from), second: summary(to),
      path: context.connections?.path ?? [], relations: context.connections?.relations ?? [] };
  }
  const rows = await first;
  const selected = selects(rows, args.name);
  if (!selected || args.entity_type !== 'song') return {
    source: 'music_graph', status: !rows.length ? 'not_indexed' : selected ? 'found' : 'clarify_entity',
    candidates: rows.map(summary)
  };
  const story = await musicGraphTools.get_song_story.run({ song_id: selected.id }, context);
  signal.throwIfAborted();
  return { source: 'music_graph', status: story.error ? 'not_indexed' : 'found', song: summary(selected),
    relations: context.songStory?.relations.slice(0, 6) ?? [] };
}
