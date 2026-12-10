import { createHmac } from 'node:crypto';
import express from 'express';
import request from 'supertest';
import chatHistoryRouter from './chatHistory';
import * as supabase from '../../config/supabase';
import { SubscriptionEntitlementStore } from '../../domain/billing/SubscriptionEntitlementStore';

const owner = '57d0b046-e588-4475-8b3d-fde3f53cdf02';
const thread = 'd1f34998-c985-42e9-b3e6-d3171c550608';
const mutation = 'b416f2d5-6dd6-4710-835c-002d1667db30';
const first = '766d32de-3b34-483c-8188-e27c2cbde047';
const second = '2aa5db93-aebb-4f77-bd32-28a42ad6d941';
const secret = 'chat-history-test-key';

function app() {
  return express().use(express.json()).use('/chat', chatHistoryRouter);
}

function session() {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256' })).toString('base64url');
  const claim = Buffer.from(JSON.stringify({ sub: owner, exp: Math.floor(Date.now() / 1000) + 60 })).toString('base64url');
  const signed = `${header}.${claim}`;
  return `Bearer ${signed}.${createHmac('sha256', secret).update(signed).digest('base64url')}`;
}

describe('Account Chat history', () => {
  const original = process.env.SUPABASE_JWT_SECRET;

  beforeEach(() => { process.env.SUPABASE_JWT_SECRET = secret; });
  afterEach(() => {
    jest.restoreAllMocks();
    if (original === undefined) delete process.env.SUPABASE_JWT_SECRET;
    else process.env.SUPABASE_JWT_SECRET = original;
  });

  test('requires a verified session for the conversation list', async () => {
    await request(app()).get('/chat/conversations').expect(401);
  });

  test('imports a conversation under the verified owner and preserves the message tree', async () => {
    const stored = { id: thread, revision: 1, mutation_id: mutation };
    const rpc = jest.fn(() => ({ select: () => ({ maybeSingle: async () => ({ data: stored, error: null }) }) }));
    jest.spyOn(supabase, 'getSupabaseAdminClient').mockReturnValue({
      rpc,
    } as unknown as ReturnType<typeof supabase.getSupabaseAdminClient>);
    const doc = {
      id: thread, title: 'Song story', created_at_ms: 42, updated_at_ms: 48, active_leaf_id: second,
      messages: [
        { id: first, is_user: true, text: 'Tell me its story', timestamp_ms: 42, parent_id: null },
        { id: second, is_user: false, text: 'Here is the story', timestamp_ms: 48, parent_id: first, song_story: { title: 'Track' } },
      ],
    };
    await request(app()).put(`/chat/conversations/${thread}`).set('Authorization', session())
      .send({ revision: 0, mutation_id: mutation, document: doc, user_id: 'ignored' }).expect(200);
    expect(rpc).toHaveBeenCalledWith('save_chat_conversation', {
      p_user_id: owner, p_id: thread, p_revision: 0, p_mutation_id: mutation, p_document: doc, p_deleted: false,
    });
  });

  test('rejects a conversation with a parent outside the submitted tree', async () => {
    await request(app()).put(`/chat/conversations/${thread}`).set('Authorization', session()).send({
      revision: 0,
      mutation_id: mutation,
      document: {
        id: thread, title: 'Story', created_at_ms: 0, updated_at_ms: 0, active_leaf_id: first,
        messages: [{ id: first, is_user: true, text: 'hello', timestamp_ms: 0, parent_id: second }],
      },
    }).expect(400);
  });

  test('saves a journey under the verified owner and returns the winning revision on a stale edit', async () => {
    jest.spyOn(SubscriptionEntitlementStore, 'isPaywallEnforced').mockReturnValue(false);
    await request(app()).get('/chat/journey').expect(401);
    const document = {
      id: thread, title: 'Mugithi journey', position: 1,
      tracks: [{ title: 'First track', artist: 'First artist' }, { title: 'Next track', artist: 'Next artist' }],
    };
    const saved = { revision: 2, mutation_id: mutation, document };
    const maybeSingle = jest.fn().mockResolvedValue({ data: saved, error: null });
    const eq = jest.fn(() => ({ maybeSingle }));
    const rpc = jest.fn(() => ({ select: () => ({ maybeSingle }) }));
    jest.spyOn(supabase, 'getSupabaseAdminClient').mockReturnValue({
      rpc, from: () => ({ select: () => ({ eq }) })
    } as unknown as ReturnType<typeof supabase.getSupabaseAdminClient>);

    await request(app()).put('/chat/journey').set('Authorization', session())
      .send({ revision: 1, mutation_id: mutation, document, user_id: 'ignored' }).expect(200);
    expect(rpc).toHaveBeenCalledWith('save_chat_listening_journey', {
      p_user_id: owner, p_revision: 1, p_mutation_id: mutation, p_document: document,
    });
    const loaded = await request(app()).get('/chat/journey?user_id=ignored').set('Authorization', session()).expect(200);
    expect(eq).toHaveBeenCalledWith('user_id', owner);
    expect(loaded.body.journey).toEqual(saved);

    const conflict = await request(app()).put('/chat/journey').set('Authorization', session())
      .send({ revision: 1, mutation_id: first, document: { ...document, position: 0 } }).expect(409);
    expect(conflict.body.journey).toEqual(saved);
    await request(app()).put('/chat/journey').set('Authorization', session())
      .send({ revision: 2, mutation_id: first, document: { ...document, position: 9 } }).expect(400);
  });
});
