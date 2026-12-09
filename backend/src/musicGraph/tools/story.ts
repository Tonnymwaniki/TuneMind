import { Type } from '@google/genai';
import { getGraphDb } from '../lib/db';
import type { GraphTool, SongStory } from './common';
import { getDirectedRelations } from './graph';

const STORY_RELATIONS = [
  'sampled', 'covered', 'performed_by', 'featured', 'produced_by',
  'from_scene', 'influenced_by', 'has_genre', 'about_theme', 'has_mood',
];

export const get_song_story: GraphTool = {
  declaration: {
    name: 'get_song_story',
    description:
      'Tell the story of one indexed song. Returns its year and recorded credits, samples in both directions, covers, scene, genre and inferred themes when available. Read relationships as subject → relation → object.',
    parameters: {
      type: Type.OBJECT,
      properties: { song_id: { type: Type.STRING, description: 'Song entity ID from lookup_entity or song search' } },
      required: ['song_id'],
    },
  },
  async run({ song_id }, ctx) {
    if (typeof song_id !== 'string' || !song_id) return { error: 'A song entity ID is required.' };
    const { data: song, error } = await getGraphDb()
      .from('entities')
      .select('id,name,year')
      .eq('id', song_id)
      .eq('type', 'song')
      .maybeSingle();
    if (error) throw error;
    if (!song) return { error: 'This song is not in the Music Graph.' };

    const relations = await getDirectedRelations(song.id, STORY_RELATIONS);
    const story: SongStory = {
      song: { id: song.id, title: song.name, year: song.year },
      relations: relations.slice(0, 16),
    };
    ctx.songStory = story;
    ctx.trace.push({
      tool: 'get_song_story',
      args: { song_id },
      summary: `Found ${relations.length} indexed relationships for ${song.name}`,
    });
    return {
      ...story,
      note: 'Use indexed relationships and say when coverage is limited.',
    };
  },
};
