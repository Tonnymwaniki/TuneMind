import request from 'supertest';
import { createApp } from '../app';
import { findLeakedLyricFragment, stripDisallowedLyricFields } from './lib/lyricSafety';
import { normalizeVector } from './lib/gemini';
import { trimGraphContents } from './run';
import { rrf } from './tools/common';
import { pickBestDiscriminatingQuestion } from './tools/dialog';

describe('TuneMind Music Graph Search & Safety', () => {
  it('merges ranked candidate lists accurately with Reciprocal Rank Fusion (RRF)', () => {
    const merged = rrf([
      ['song-a', 'song-b', 'song-c'],
      ['song-b', 'song-d', 'song-a'],
    ]);
    expect(merged[0]).toBe('song-b');
    expect(merged[1]).toBe('song-a');
    expect(new Set(merged)).toEqual(new Set(['song-a', 'song-b', 'song-c', 'song-d']));
  });

  it('picks the highest information-gain discriminating question', () => {
    const candidates = [
      { id: '1', title: 'S1', artists: ['A1'], year: 2020, language: 'Swahili', country: 'KE', genres: ['Gengetone'], meta: {} },
      { id: '2', title: 'S2', artists: ['A2'], year: 2021, language: 'Swahili', country: 'KE', genres: ['Gengetone'], meta: {} },
      { id: '3', title: 'S3', artists: ['A3'], year: 2005, language: 'English', country: 'KE', genres: ['Genge'], meta: {} },
      { id: '4', title: 'S4', artists: ['A4'], year: 1998, language: 'English', country: 'KE', genres: ['Benga'], meta: {} },
    ];
    const q = pickBestDiscriminatingQuestion(candidates);
    expect(q.options.length).toBeGreaterThanOrEqual(2);
    expect(['genre', 'decade', 'language']).toContain(q.attribute);
  });

  it('MUST NEVER leak any 8 consecutive words of stored lyrics in tool outputs or API responses', () => {
    const storedLyrics = [
      'Walking down the Nairobi street under warm amber lights tonight remembering everything we built together',
    ];
    const safeOutput = stripDisallowedLyricFields({
      id: 'song-1',
      title: 'Nairobi Lights',
      plain: storedLyrics[0],
      plainLyrics: storedLyrics[0],
      lyrics: storedLyrics[0],
      reply_text: 'This track feels upbeat and nostalgic, tagged with themes like city nights (AI-inferred).',
    });

    expect((safeOutput as any).plain).toBeUndefined();
    expect((safeOutput as any).plainLyrics).toBeUndefined();
    expect((safeOutput as any).lyrics).toBeUndefined();
    expect(findLeakedLyricFragment(safeOutput, storedLyrics, 8)).toBeNull();

    const leaked = {
      reply_text: 'I think the line is walking down the Nairobi street under warm amber lights.',
    };
    expect(findLeakedLyricFragment(leaked, storedLyrics, 8)).toBe(
      'walking down the nairobi street under warm amber',
    );
  });

  it('normalizes truncated 768-dim vectors cleanly', () => {
    const v = normalizeVector([3, 4]);
    const mag = Math.sqrt(v.reduce((s, x) => s + x * x, 0));
    expect(mag).toBeCloseTo(1.0, 5);
  });

  it('trims conversation history while keeping valid user turn alignment', () => {
    const items = Array.from({ length: 30 }, (_, i) => ({
      role: (i % 2 === 0 ? 'user' : 'model') as 'user' | 'model',
      parts: [{ text: `msg-${i}` }],
    }));
    const trimmed = trimGraphContents(items, 10);
    expect(trimmed.length).toBeLessThanOrEqual(10);
    expect(trimmed[0].role).toBe('user');
  });

  it('enforces the 20 requests/minute per-IP rate limit on /api/chat', async () => {
    const prevRateDisable = process.env.DISABLE_RATE_LIMIT;
    delete process.env.DISABLE_RATE_LIMIT;
    const app = createApp();

    // Send 20 invalid-body requests (count against IP bucket without calling external APIs)
    for (let i = 0; i < 20; i++) {
      const res = await request(app).post('/api/chat').send({});
      expect(res.status).toBe(400);
    }

    const blocked = await request(app).post('/api/chat').send({});
    expect(blocked.status).toBe(429);

    if (prevRateDisable !== undefined) {
      process.env.DISABLE_RATE_LIMIT = prevRateDisable;
    }
  });
});
