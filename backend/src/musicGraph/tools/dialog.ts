import { Type } from '@google/genai';
import { getGraphDb } from '../lib/db';
import { type GraphTool, hydrateSongs, type SongCard } from './common';
import { fetchMedia } from './media';

// Pure information-gain selector. Exported separately for unit tests.
export function pickBestDiscriminatingQuestion(songs: SongCard[]): {
  question: string;
  options: string[];
  attribute?: string;
} {
  const attrs: Record<string, (s: SongCard) => string | null> = {
    genre: (s) => s.genres[0] ?? null,
    decade: (s) => (s.year ? `${Math.floor(s.year / 10) * 10}s` : null),
    language: (s) => s.language,
    country: (s) => s.country,
    vocal: (s) => s.meta?.vocal ?? null,
    tempo: (s) => s.meta?.tempo ?? null,
  };
  const labels: Record<string, string> = {
    genre: 'What genre does it feel like?',
    decade: 'Roughly when did you first hear it?',
    language: 'What language is it mostly in?',
    country: 'Where is the artist from?',
    vocal: 'Is the lead voice male, female or a group?',
    tempo: 'Is it slow, mid-tempo or fast?',
  };
  let best: { attr: string; options: string[]; score: number } | null = null;
  for (const [attr, fn] of Object.entries(attrs)) {
    const counts = new Map<string, number>();
    songs.forEach((s) => {
      const v = fn(s);
      if (v) counts.set(v, (counts.get(v) ?? 0) + 1);
    });
    if (counts.size < 2) continue;
    const total = [...counts.values()].reduce((a, b) => a + b, 0);
    const entropy = -[...counts.values()].reduce(
      (e, c) => e + (c / total) * Math.log2(c / total),
      0,
    );
    const options = [...counts.entries()]
      .sort((a, b) => b[1] - a[1])
      .slice(0, 4)
      .map(([v]) => v);
    if (!best || entropy > best.score) best = { attr, options, score: entropy };
  }
  if (!best) {
    return {
      question: 'Can you remember anything else, such as where you heard it or who sang it?',
      options: [],
    };
  }
  return { question: labels[best.attr], options: best.options, attribute: best.attr };
}

export const propose_next_question: GraphTool = {
  declaration: {
    name: 'propose_next_question',
    description:
      'Find the single most useful question to ask to split the remaining candidates. Returns a question and 2-4 options.',
    parameters: { type: Type.OBJECT, properties: {} },
  },
  async run(_a, ctx) {
    const songs = await hydrateSongs(ctx.state.candidateIds.slice(0, 30));
    const q = pickBestDiscriminatingQuestion(songs);
    ctx.trace.push({
      tool: 'propose_next_question',
      args: {},
      summary: q.attribute ? `asked by ${q.attribute}` : 'open follow-up',
    });
    return q;
  },
};

// TERMINAL: ends the agent loop and sends up to 3 cards + 1 question to the UI.
export const ask_user: GraphTool = {
  declaration: {
    name: 'ask_user',
    description:
      'Show up to 3 song cards and ask the user one question. This ends your turn. Always use it to respond when you have candidates.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        message: { type: Type.STRING, description: 'One or two short sentences' },
        question: { type: Type.STRING },
        options: { type: Type.ARRAY, items: { type: Type.STRING } },
        show_ids: { type: Type.ARRAY, items: { type: Type.STRING }, description: 'Max 3 song ids' },
      },
      required: ['message', 'show_ids'],
    },
  },
  async run(a, ctx) {
    const ids: string[] = (a.show_ids ?? []).slice(0, 3);
    const songs = await hydrateSongs(ids);
    const cards = await Promise.all(
      songs.map(async (s) => {
        const m: any = await fetchMedia(s.id).catch(() => null);
        return {
          ...s,
          art_url: m?.art_url ?? null,
          preview_url: m?.preview_url ?? null,
          play_url: m?.play_url ?? null,
        };
      }),
    );
    ctx.trace.push({ tool: 'ask_user', args: { show_ids: ids }, summary: `shown ${cards.length} cards` });
    return {
      __terminal: true,
      ui: {
        type: 'ask',
        message: a.message,
        question: a.question ?? null,
        options: Array.isArray(a.options) ? a.options.slice(0, 4) : [],
        cards,
      },
    };
  },
};

// TERMINAL: user said "that's it".
export const confirm_match: GraphTool = {
  declaration: {
    name: 'confirm_match',
    description:
      'Call when the user confirms a song is the one they meant. Stores the match. If the song is not in the index, pass new_song.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        song_id: { type: Type.STRING },
        new_song: {
          type: Type.OBJECT,
          properties: {
            title: { type: Type.STRING },
            artist: { type: Type.STRING },
            youtube_id: { type: Type.STRING },
          },
        },
      },
    },
  },
  async run(a, ctx) {
    const db = getGraphDb();
    let songId: string | undefined = a.song_id;
    if (!songId && a.new_song?.title) {
      const key = `user:song:${(a.new_song.youtube_id ?? a.new_song.title + (a.new_song.artist ?? '')).toLowerCase()}`;
      const { data } = await db
        .from('entities')
        .upsert(
          {
            key,
            type: 'song',
            name: a.new_song.title,
            meta: { source: 'user_confirmed', artist_text: a.new_song.artist ?? '' },
          },
          { onConflict: 'key' },
        )
        .select('id')
        .single();
      songId = data?.id;
    }
    if (!songId) return { error: 'No song_id or new_song provided' };

    await db.from('confirmed_matches').insert({
      user_id: ctx.userId ?? null,
      song_id: songId,
      query_text: ctx.lastQuery ?? null,
      turns: ctx.turns,
    });
    const [song] = await hydrateSongs([songId]);
    const media = song ? await fetchMedia(song.id).catch(() => null) : null;
    ctx.trace.push({ tool: 'confirm_match', args: { song_id: songId }, summary: 'confirmed match stored' });
    return {
      __terminal: true,
      ui: {
        type: 'confirmed',
        song: song
          ? {
              ...song,
              art_url: media?.art_url ?? null,
              preview_url: media?.preview_url ?? null,
              play_url: media?.play_url ?? null,
            }
          : null,
      },
    };
  },
};
