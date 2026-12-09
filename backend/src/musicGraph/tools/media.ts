import { Type } from '@google/genai';
import { getGraphDb } from '../lib/db';
import { getGraphEnv } from '../lib/env';
import { getJson } from '../lib/http';
import { type GraphTool, hydrateSongs } from './common';

export async function fetchMedia(songId: string) {
  const db = getGraphDb();
  const { data: cached } = await db.from('media').select('*').eq('song_id', songId);
  if (cached?.length) return cached.find((m) => m.preview_url) ?? cached[0];

  const [song] = await hydrateSongs([songId]);
  if (!song) return null;
  const artist = song.artists[0] ?? '';

  try {
    // Deezer: no key, ~50 req / 5s
    const q = encodeURIComponent(`track:"${song.title}" artist:"${artist}"`);
    const j = await getJson(`https://api.deezer.com/search?q=${q}&limit=1`, { minGapMs: 150 });
    const t = j?.data?.[0];
    if (t) {
      const row = {
        song_id: songId,
        source: 'deezer',
        external_id: String(t.id),
        art_url: t.album?.cover_medium ?? null,
        preview_url: t.preview ?? null,
        play_url: t.link ?? null,
      };
      await db.from('media').upsert(row);
      return row;
    }
  } catch {}

  try {
    // iTunes fallback
    const q = encodeURIComponent(`${song.title} ${artist}`);
    const j = await getJson(`https://itunes.apple.com/search?term=${q}&entity=song&limit=1`, { minGapMs: 300 });
    const t = j?.results?.[0];
    if (t) {
      const row = {
        song_id: songId,
        source: 'itunes',
        external_id: String(t.trackId),
        art_url: t.artworkUrl100 ?? null,
        preview_url: t.previewUrl ?? null,
        play_url: t.trackViewUrl ?? null,
      };
      await db.from('media').upsert(row);
      return row;
    }
  } catch {}

  const env = getGraphEnv();
  if (env.YOUTUBE_API_KEY) {
    // YouTube fallback: best coverage for local music. 100 quota units per search.
    try {
      const q = encodeURIComponent(`${song.title} ${artist}`);
      const j = await getJson(
        `https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&maxResults=1&q=${q}&key=${env.YOUTUBE_API_KEY}`,
      );
      const v = j?.items?.[0];
      if (v) {
        const row = {
          song_id: songId,
          source: 'youtube',
          external_id: v.id.videoId,
          art_url: v.snippet.thumbnails?.medium?.url ?? null,
          preview_url: null,
          play_url: `https://www.youtube.com/watch?v=${v.id.videoId}`,
        };
        await db.from('media').upsert(row);
        return row;
      }
    } catch {}
  }
  return null;
}

export const get_media: GraphTool = {
  declaration: {
    name: 'get_media',
    description: 'Get cover art, 30s preview and play link for a song. Cached after first call.',
    parameters: {
      type: Type.OBJECT,
      properties: { song_id: { type: Type.STRING } },
      required: ['song_id'],
    },
  },
  async run({ song_id }, ctx) {
    const m = await fetchMedia(song_id);
    ctx.trace.push({ tool: 'get_media', args: { song_id }, summary: m ? m.source : 'none' });
    return m ?? { note: 'No media found' };
  },
};
