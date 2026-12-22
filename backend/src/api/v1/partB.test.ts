import request from 'supertest';
import express from 'express';
import { createHmac, randomUUID } from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createApp } from '../../app';
import { SubscriptionEntitlementStore } from '../../domain/billing/SubscriptionEntitlementStore';
import { createRateLimiter } from '../../middleware/rateLimiter';
import { clearAuthCacheForTests } from '../../middleware/authMiddleware';
import * as supabaseConfig from '../../config/supabase';

const ORIGINAL_NODE_ENV = process.env['NODE_ENV'];
const ORIGINAL_DISABLE_RL = process.env['DISABLE_RATE_LIMIT'];
const ORIGINAL_OBSERVATION_STORE = process.env.TUNEMIND_OBSERVATION_STORE;
const ORIGINAL_OBSERVATION_FILE = process.env.TUNEMIND_OBSERVATION_FILE;
const testDirectory = fs.mkdtempSync(path.join(os.tmpdir(), 'tunemind-part-b-'));
const testObservations = path.join(testDirectory, 'observations.json');

beforeEach(() => {
  process.env.TUNEMIND_OBSERVATION_STORE = 'file';
  process.env.TUNEMIND_OBSERVATION_FILE = testObservations;
});

afterEach(() => {
  jest.restoreAllMocks();
  process.env['NODE_ENV'] = ORIGINAL_NODE_ENV;
  process.env['DISABLE_RATE_LIMIT'] = ORIGINAL_DISABLE_RL;
  if (ORIGINAL_OBSERVATION_STORE === undefined) delete process.env.TUNEMIND_OBSERVATION_STORE;
  else process.env.TUNEMIND_OBSERVATION_STORE = ORIGINAL_OBSERVATION_STORE;
  if (ORIGINAL_OBSERVATION_FILE === undefined) delete process.env.TUNEMIND_OBSERVATION_FILE;
  else process.env.TUNEMIND_OBSERVATION_FILE = ORIGINAL_OBSERVATION_FILE;
  clearAuthCacheForTests();
});

afterAll(() => {
  fs.rmSync(testObservations, { force: true });
  fs.rmdirSync(testDirectory);
});

describe('Part B Production Backend Hardening & Public Routes', () => {
  test('GET /health returns 200 with security headers and no X-Powered-By', async () => {
    const app = createApp();
    const res = await request(app).get('/health');
    expect(res.status).toBe(200);
    expect(res.body.status).toBe('ok');
    expect(res.headers['x-content-type-options']).toBe('nosniff');
    expect(res.headers['x-frame-options']).toBe('DENY');
    expect(res.headers['referrer-policy']).toBe('no-referrer');
    expect(res.headers['x-powered-by']).toBeUndefined();
  });

  test('GET /privacy and GET /terms serve HTML legal pages', async () => {
    const app = createApp();

    const privacyRes = await request(app).get('/privacy');
    expect(privacyRes.status).toBe(200);
    expect(privacyRes.headers['content-type']).toContain('text/html');
    expect(privacyRes.text).toContain('TuneMind Privacy Policy');

    const termsRes = await request(app).get('/terms');
    expect(termsRes.status).toBe(200);
    expect(termsRes.headers['content-type']).toContain('text/html');
    expect(termsRes.text).toContain('TuneMind Terms of Service');
  });

  test('GET /api/v1/app/version returns Android version metadata', async () => {
    const app = createApp();
    const res = await request(app).get('/api/v1/app/version');
    expect(res.status).toBe(200);
    expect(res.body.status).toBe('ok');
    expect(res.body.platform).toBe('android');
    expect(typeof res.body.latest_version).toBe('string');
    expect(typeof res.body.min_supported_version).toBe('string');
    expect(typeof res.body.force_update).toBe('boolean');
  });

  test('POST /api/v1/support/feedback validates message and accepts valid tickets', async () => {
    const insert = jest.fn().mockResolvedValue({ error: null });
    jest.spyOn(supabaseConfig, 'getSupabaseAdminClient').mockReturnValue({ from: () => ({ insert }) } as any);
    const app = createApp();

    const badRes = await request(app)
      .post('/api/v1/support/feedback')
      .send({ category: 'Bug Report', message: 'hi' });
    expect(badRes.status).toBe(400);

    const okRes = await request(app)
      .post('/api/v1/support/feedback')
      .send({
        category: 'Bug Report',
        message: 'Spotify sync takes a second attempt after reconnecting.',
        user_email: 'listener@example.com',
        diagnostics: { app_version: '0.1.0', version_code: 1 }
      });
    expect(okRes.status).toBe(201);
    expect(okRes.body.persisted).toBe(true);
    expect(okRes.body.status).toBe('received');
    expect(okRes.body.category).toBe('Bug Report');
    expect(typeof okRes.body.id).toBe('string');
  });

  test('DELETE /api/v1/account and GET /api/v1/account/me reject missing Bearer token with 401', async () => {
    const app = createApp();

    const delRes = await request(app).delete('/api/v1/account');
    expect(delRes.status).toBe(401);

    const meRes = await request(app).get('/api/v1/account/me');
    expect(meRes.status).toBe(401);
  });

  test('DELETE /api/v1/events requires authentication or development mode', async () => {
    const app = createApp();

    process.env['NODE_ENV'] = 'production';
    const prodRes = await request(app).delete('/api/v1/events');
    expect(prodRes.status).toBe(403);

    process.env['NODE_ENV'] = 'development';
    const devRes = await request(app).delete('/api/v1/events');
    expect(devRes.status).toBe(200);
    expect(devRes.body.status).toBe('ok');
  });

  test('production chat and voice admission require sign-in and reject Free AI requests', async () => {
    const originalSecret = process.env.SUPABASE_JWT_SECRET;
    const originalPremiumLaunch = process.env.TUNEMIND_PREMIUM_AI_ENABLED;
    const secret = 'test-ai-admission-key';
    const userId = randomUUID();
    const free = await SubscriptionEntitlementStore.getEntitlement(userId);
    expect(free.tier).toBe('FREE');
    const lookup = jest.spyOn(SubscriptionEntitlementStore, 'getEntitlement').mockResolvedValue(free);
    process.env.NODE_ENV = 'production';
    process.env.SUPABASE_JWT_SECRET = secret;
    process.env.TUNEMIND_PREMIUM_AI_ENABLED = 'true';
    try {
      const app = createApp();
      const header = Buffer.from(JSON.stringify({ alg: 'HS256' })).toString('base64url');
      const payload = Buffer.from(JSON.stringify({
        sub: userId, exp: Math.floor(Date.now() / 1000) + 60
      })).toString('base64url');
      const signed = `${header}.${payload}`;
      const token = `${signed}.${createHmac('sha256', secret).update(signed).digest('base64url')}`;
      for (const path of ['/api/chat', '/api/v1/realtime/admission']) {
        await request(app).post(path).send({ message: 'Hello' }).expect(401);
        const denied = await request(app).post(path).set('Authorization', `Bearer ${token}`)
          .send({ message: 'Hello' }).expect(402);
        expect(denied.body.code).toBe('PRO_TRIAL_REQUIRED');
        expect(lookup).toHaveBeenCalledWith(userId);
        lookup.mockRejectedValueOnce(new Error('AI usage storage unavailable'));
        const unavailable = await request(app).post(path).set('Authorization', `Bearer ${token}`)
          .send({ message: 'Hello' }).expect(503);
        expect(unavailable.body.code).toBe('ENTITLEMENT_UNAVAILABLE');
      }
    } finally {
      if (originalSecret === undefined) delete process.env.SUPABASE_JWT_SECRET;
      else process.env.SUPABASE_JWT_SECRET = originalSecret;
      if (originalPremiumLaunch === undefined) delete process.env.TUNEMIND_PREMIUM_AI_ENABLED;
      else process.env.TUNEMIND_PREMIUM_AI_ENABLED = originalPremiumLaunch;
    }
  });

  test('authenticated raw events stay with their verified account on upload and deletion', async () => {
    const originalSecret = process.env.SUPABASE_JWT_SECRET;
    const secret = 'event-ownership-test-key';
    process.env.SUPABASE_JWT_SECRET = secret;
    process.env.NODE_ENV = 'production';
    const ownerA = randomUUID();
    const ownerB = randomUUID();
    function session(owner: string): string {
      const header = Buffer.from(JSON.stringify({ alg: 'HS256' })).toString('base64url');
      const payload = Buffer.from(JSON.stringify({
        sub: owner, exp: Math.floor(Date.now() / 1000) + 60
      })).toString('base64url');
      const signed = `${header}.${payload}`;
      return `Bearer ${signed}.${createHmac('sha256', secret).update(signed).digest('base64url')}`;
    }
    try {
      const app = createApp();
      const event = {
        eventId: randomUUID(), sessionId: 'session-1', deviceId: 'device-1',
        schemaVersion: '1.0', eventType: 'PLAYBACK_STATE_CHANGED', userId: ownerB,
        occurredAt: '2026-10-17T09:00:00Z', mediaSource: 'com.example.player',
        playback: { isPlaying: true, positionMs: 0 }
      };
      for (const owner of [ownerA, ownerB]) {
        const response = await request(app).post('/api/v1/events').set('Authorization', session(owner))
          .send({ events: [event] }).expect(200);
        expect(response.body.accepted).toEqual([event.eventId]);
      }
      const own = await request(app).get('/api/v1/events').query({ userId: ownerB })
        .set('Authorization', session(ownerA)).expect(200);
      expect(own.body.events.map((row: { user_id: string }) => row.user_id)).toEqual([ownerA]);
      await request(app).delete('/api/v1/events').set('Authorization', session(ownerA)).expect(200);
      const another = await request(app).get('/api/v1/events').set('Authorization', session(ownerB)).expect(200);
      expect(another.body.events.map((row: { user_id: string }) => row.user_id)).toEqual([ownerB]);
    } finally {
      if (originalSecret === undefined) delete process.env.SUPABASE_JWT_SECRET;
      else process.env.SUPABASE_JWT_SECRET = originalSecret;
    }
  });

  test('createRateLimiter blocks requests past threshold with 429 and Retry-After', async () => {
    delete process.env['DISABLE_RATE_LIMIT'];
    const miniApp = express();
    miniApp.use(createRateLimiter({ windowMs: 60_000, max: 2, keyPrefix: 'test-rl' }));
    miniApp.get('/ping', (_req, res) => res.json({ ok: true }));

    const r1 = await request(miniApp).get('/ping');
    expect(r1.status).toBe(200);
    expect(r1.headers['x-ratelimit-remaining']).toBe('1');

    const r2 = await request(miniApp).get('/ping');
    expect(r2.status).toBe(200);
    expect(r2.headers['x-ratelimit-remaining']).toBe('0');

    const r3 = await request(miniApp).get('/ping');
    expect(r3.status).toBe(429);
    expect(r3.body.error).toBe('Too many requests');
    expect(r3.headers['retry-after']).toBeDefined();
  });
});
