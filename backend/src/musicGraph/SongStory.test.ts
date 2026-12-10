import { SubscriptionEntitlementStore } from '../domain/billing/SubscriptionEntitlementStore';
import { createHmac } from 'node:crypto';
import request from 'supertest';
import { createApp } from '../app';
import { SubscriptionEntitlementStore } from '../domain/billing/SubscriptionEntitlementStore';
import * as GeminiAdapter from '../domain/reasoning/GeminiAdapter';
import { SupabaseIntelligenceStore } from '../domain/storage/SupabaseIntelligenceStore';
import * as graphDb from './lib/db';
import * as graphEnv from './lib/env';
import * as graphAgent from './run';
import type { GraphCtx } from './tools/common';
import { build_journey, find_path, get_relations } from './tools/graph';
import * as graphMedia from './tools/media';
import { get_song_story } from './tools/story';

const newer = { id: 'fef0175d-5e09-4e9b-9c10-93dd95458701', name: 'New Recording', year: 2020, type: 'song' };
const older = { id: '5328339e-8976-4736-ab14-bcae8bbdc002', name: 'Original Recording', year: 1985, type: 'song' };
const mood = { id: '877b861d-7c6f-4447-bf57-9af9d8457b03', name: 'Reflective' };
const sample = {
  source_id: newer.id,
  target_id: older.id,
  relation: 'sampled',
  depth: 1,
  confidence: 1,
  provenance: 'fact',
  source_api: 'musicbrainz',
};
const inferredMood = {
  source_id: newer.id,
  target_id: mood.id,
  reached_id: mood.id,
  relation: 'has_mood',
  depth: 1,
  confidence: 0.8,
  provenance: 'inferred',
  source_api: 'gemini',
};

function createContext(): GraphCtx {
  return { state: { candidateIds: [] }, rankedLists: [], trace: [], turns: 1 };
}

function mockStoryIndex() {
  const entities = [newer, older, mood];
  const select = jest.fn(() => ({
    eq: (_column: string, id: string) => ({
      eq: () => ({
        maybeSingle: async () => ({
          data: [newer, older].find((song) => song.id === id) ?? null,
          error: null,
        }),
      }),
    }),
    in: async (_column: string, ids: string[]) => ({
      data: entities.filter((entity) => ids.includes(entity.id)),
      error: null,
    }),
  }));
  const rpc = jest.fn(async (name: string, params: { p_entity?: string }) => {
    const edge = { ...sample, reached_id: params.p_entity === newer.id ? older.id : newer.id };
    if (name === 'find_directed_path_rpc') {
      return { data: [{ path: [older.id, newer.id], relations: [edge], depth: 1 }], error: null };
    }
    if (name === 'get_directed_relations_rpc') {
      return { data: params.p_entity === newer.id ? [edge, inferredMood] : [edge], error: null };
    }
    throw new Error(`Unexpected RPC ${name}`);
  });
  jest.spyOn(graphDb, 'getGraphDb').mockReturnValue({
    from: (table: string) => {
      if (table === 'edges') return {
        select: () => ({ in: () => ({
          in: async () => ({ data: [] }),
          eq: async () => ({ data: [] }),
        }) }),
      };
      if (table !== 'entities') throw new Error(`Unexpected table ${table}`);
      return { select };
    },
    rpc,
  } as unknown as ReturnType<typeof graphDb.getGraphDb>);
  return { select, rpc };
}

afterEach(() => jest.restoreAllMocks());

it.each([newer, older])('keeps the stored sample direction in the story for $name', async (song) => {
  const { select, rpc } = mockStoryIndex();
  const ctx = createContext();
  await expect(get_song_story.run({ song_id: song.id }, ctx)).resolves.toMatchObject({
    song: { id: song.id, title: song.name, year: song.year },
    relations: [expect.objectContaining({ subject: newer.name, object: older.name, provenance: 'fact' }),
      ...(song === newer ? [expect.objectContaining({ object: mood.name, provenance: 'inferred' })] : [])],
  });
  expect(select).toHaveBeenCalledWith('id,name,year');
  expect(rpc).toHaveBeenCalledWith('get_directed_relations_rpc', expect.objectContaining({
    p_entity: song.id, p_dir: 'both', p_depth: 1,
  }));
  expect(ctx.songStory?.song.title).toBe(song.name);
});

it('keeps playback discovery traversal separate from the stored subject and object', async () => {
  mockStoryIndex();
  const ctx = createContext();
  await expect(get_relations.run({ entity_id: older.id }, ctx)).resolves.toMatchObject({
    edges: [{ from: newer.name, to: older.name, reached_id: newer.id }],
  });
  await expect(find_path.run({ from_id: older.id, to_id: newer.id }, ctx)).resolves.toMatchObject({
    steps: [
      { node: older.name, via: null },
      { node: newer.name, via: 'sampled', edge: { subject: newer.name, object: older.name } },
    ],
  });
});

it('builds an ordered listening journey with directed reasons and missing previews', async () => {
  mockStoryIndex();
  const preview = 'https://media.example/preview.mp3';
  jest.spyOn(graphMedia, 'fetchMedia')
    .mockResolvedValueOnce(null)
    .mockResolvedValueOnce({ preview_url: preview });
  const ctx = createContext();

  await expect(build_journey.run({ from_id: older.id, to_id: newer.id }, ctx)).resolves.toMatchObject({
    path: [older.name, newer.name],
    journey: [
      { track_id: older.id, reason: 'Starting point', preview_url: undefined },
      { track_id: newer.id, reason: 'New Recording → sampled → Original Recording', preview_url: preview },
    ],
  });
  expect(ctx.journey?.map((stop) => stop.title)).toEqual([older.name, newer.name]);
});

it('returns the song story on the Android JSON and NDJSON routes', async () => {
  mockStoryIndex();
  jest.spyOn(graphEnv, 'isMusicGraphConfigured').mockReturnValue(true);
  jest.spyOn(GeminiAdapter, 'isGeminiActive').mockReturnValue(true);
  jest.spyOn(SubscriptionEntitlementStore, 'checkAndConsumeAiQuota').mockResolvedValue({
    allowed: true,
    entitlement: {} as Awaited<ReturnType<typeof SubscriptionEntitlementStore.getEntitlement>>,
  });
  jest.spyOn(SupabaseIntelligenceStore, 'recordAgentIntervention').mockResolvedValue(true);
  const storyCall = {
    model: 'test-model',
    content: [{ type: 'tool_use', id: 'story', name: 'get_song_story', input: { song_id: newer.id } }],
  };
  const reply = {
    model: 'test-model',
    content: [{
      type: 'tool_use', id: 'reply', name: 'submit_chat_response',
      input: { reply_text: 'It sampled the Original Recording.', display_mode: 'none' },
    }],
  };
  jest.spyOn(GeminiAdapter, 'callGeminiMessagesWithTools')
    .mockResolvedValueOnce(storyCall).mockResolvedValueOnce(reply)
    .mockResolvedValueOnce(storyCall).mockResolvedValueOnce(reply);

  const app = createApp();
  const payload = { message: 'What did the New Recording sample?' };
  const previousSecret = process.env.SUPABASE_JWT_SECRET;
  process.env.SUPABASE_JWT_SECRET = 'premium-song-story-test-key';
  const token = mockPremiumSession('song-story-user');
  const json = await request(app).post('/api/v1/reasoning/chat').set('Authorization', token).send(payload).expect(200);
  const stream = await request(app).post('/api/v1/reasoning/chat-stream').set('Authorization', token).send(payload).expect(200);
  if (previousSecret === undefined) delete process.env.SUPABASE_JWT_SECRET;
  else process.env.SUPABASE_JWT_SECRET = previousSecret;
  const events = stream.text.trim().split('\n').map((line) => JSON.parse(line));
  const result = events.find((event) => event.type === 'result');

  expect(json.body.song_story).toMatchObject({
    song: { id: newer.id, title: newer.name },
    relations: [expect.objectContaining({ subject: newer.name, object: older.name }),
      expect.objectContaining({ provenance: 'inferred' })],
  });
  expect(result?.payload.song_story).toEqual(json.body.song_story);
  expect(events).toContainEqual(expect.objectContaining({ type: 'tool_done', tool: 'get_song_story' }));
  expect(events.filter((event) => event.type === 'text_delta').map((event) => event.text).join(''))
    .toBe(json.body.reply_text);
});


function mockPremiumSession(userId: string): string {
  const secret = process.env.SUPABASE_JWT_SECRET!;
  const entitlement = {
    userId, hasProAccess: true, tier: 'PRO' as const,
    currentPeriodEndMs: Date.now() + 60 * 60 * 1000,
    verificationMode: 'google_play_v3_verified', dailyAgentLimit: 120
  } as Awaited<ReturnType<typeof SubscriptionEntitlementStore.getEntitlement>>;
  jest.spyOn(SubscriptionEntitlementStore, 'getEntitlement').mockResolvedValue(entitlement);
  jest.spyOn(SubscriptionEntitlementStore, 'checkAndConsumeAiQuota').mockResolvedValue({ allowed: true, entitlement });
  const header = Buffer.from(JSON.stringify({ alg: 'HS256' })).toString('base64url');
  const claims = Buffer.from(JSON.stringify({ sub: userId, exp: Math.floor(Date.now() / 1000) + 60 })).toString('base64url');
  const signed = header + '.' + claims;
  return 'Bearer ' + signed + '.' + createHmac('sha256', secret).update(signed).digest('base64url');
}

it('takes the standalone Graph identity only from a verified bearer session', async () => {
  const previousSecret = process.env.SUPABASE_JWT_SECRET;
  const testSecret = 'song-story-test-only-key';
  process.env.SUPABASE_JWT_SECRET = testSecret;
  const run = jest.spyOn(graphAgent, 'runGraphAgent').mockResolvedValue({
    text: 'A public graph reply.', ui: null, contents: [], state: { candidateIds: [] }, trace: [],
  });
  try {
    const app = createApp();
    const payload = { message: 'Tell me about this song', userId: 'unverified-client-id' };
    await request(app).post('/api/chat').send(payload).expect(401);
    expect(run).not.toHaveBeenCalled();
    const token = mockPremiumSession('verified-test-session');
    await request(app).post('/api/chat').set('Authorization', token).send(payload).expect(200);
    expect(run.mock.calls[0][0].userId).toBe('verified-test-session');
  } finally {
    if (previousSecret === undefined) delete process.env.SUPABASE_JWT_SECRET;
    else process.env.SUPABASE_JWT_SECRET = previousSecret;
  }
});
