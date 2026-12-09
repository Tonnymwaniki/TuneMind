import type { GraphTool } from './common';
import { search_lyrics, semantic_search, lookup_entity } from './search';
import { get_relations, find_path, filter_candidates, build_journey } from './graph';
import { get_media } from './media';
import { propose_next_question, ask_user, confirm_match } from './dialog';
import { get_song_story } from './story';
import { get_community_memories, get_era_snapshot, get_life_timeline } from './chatContext';

export const musicGraphTools: Record<string, GraphTool> = {
  search_lyrics,
  semantic_search,
  lookup_entity,
  get_relations,
  get_song_story,
  get_era_snapshot,
  get_life_timeline,
  get_community_memories,
  find_path,
  build_journey,
  filter_candidates,
  get_media,
  propose_next_question,
  ask_user,
  confirm_match,
};

export const musicGraphDeclarations = Object.values(musicGraphTools).map((t) => t.declaration);
