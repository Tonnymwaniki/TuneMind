import type { GraphTool } from './common';
import { search_lyrics, semantic_search, lookup_entity } from './search';
import { get_relations, find_path, filter_candidates } from './graph';
import { get_media } from './media';
import { propose_next_question, ask_user, confirm_match } from './dialog';

export const musicGraphTools: Record<string, GraphTool> = {
  search_lyrics,
  semantic_search,
  lookup_entity,
  get_relations,
  find_path,
  filter_candidates,
  get_media,
  propose_next_question,
  ask_user,
  confirm_match,
};

export const musicGraphDeclarations = Object.values(musicGraphTools).map((t) => t.declaration);
