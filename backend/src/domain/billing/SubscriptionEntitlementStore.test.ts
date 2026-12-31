import { createHmac, randomUUID } from 'node:crypto';
import request from 'supertest';
import { createApp } from '../../app';
import { SubscriptionEntitlementStore } from './SubscriptionEntitlementStore';

jest.mock('../../config/supabase', () => ({
  ...jest.requireActual('../../config/supabase'),
  getSupabaseAdminClient: () => null,
  getLiveSupabaseClient: () => null,
}));

describe('TuneMind Monetization, Pro/Ultra Tiers, Top-Ups & Cost Protection', () => {
  const originalPaywall = process.env.ENFORCE_PRO_PAYWALL;
  const originalPlayPurchases = process.env.TUNEMIND_PLAY_PURCHASES_APPROVED;

  beforeEach(() => {
    process.env.ENFORCE_PRO_PAYWALL = 'true';
  });

  afterEach(() => {
    if (originalPaywall === undefined) delete process.env.ENFORCE_PRO_PAYWALL;
    else process.env.ENFORCE_PRO_PAYWALL = originalPaywall;
    if (originalPlayPurchases === undefined) delete process.env.TUNEMIND_PLAY_PURCHASES_APPROVED;
    else process.env.TUNEMIND_PLAY_PURCHASES_APPROVED = originalPlayPurchases;
  });

  test('leaves the public catalog disabled without billing credentials', async () => {
    delete process.env.TUNEMIND_PLAY_PURCHASES_APPROVED;
    const response = await request(createApp()).get('/api/v1/billing/plans').expect(200);
    expect(response.body).toMatchObject({ playPurchasesEnabled: false, plans: [] });
  });

  test('For You, Wildcard, Chat and Voice require premium when the launch paywall is enabled', async () => {
    const originalSecret = process.env.SUPABASE_JWT_SECRET;
    const originalFlag = process.env.ENFORCE_PRO_PAYWALL;
    const originalTrialFlag = process.env.FREE_TRIAL_ENABLED;
    const secret = 'test-persistent-premium-gate';
    process.env.SUPABASE_JWT_SECRET = secret;
    process.env.ENFORCE_PRO_PAYWALL = 'true';
    process.env.FREE_TRIAL_ENABLED = 'false';
    try {
      const app = createApp();
      const userId = randomUUID();
      const header = Buffer.from(JSON.stringify({ alg: 'HS256' })).toString('base64url');
      const claims = Buffer.from(JSON.stringify({ sub: userId, exp: Math.floor(Date.now() / 1000) + 60 })).toString('base64url');
      const signed = header + '.' + claims;
      const token = signed + '.' + createHmac('sha256', secret).update(signed).digest('base64url');
      for (const path of [
        '/api/v1/discovery/daily-drop',
        '/api/v1/discovery/wildcard',
        '/api/v1/discovery/feedback',
        '/api/v1/reasoning/chat',
        '/api/v1/reasoning/chat-stream',
        '/api/v1/reasoning/tts',
        '/api/v1/reasoning/evaluate-satiety',
        '/api/v1/realtime/session',
        '/api/v1/realtime/admission',
      ]) {
        await request(app).post(path).send({}).expect(401);
        const response = await request(app)
          .post(path)
          .set('Authorization', 'Bearer ' + token)
          .send({ userId: randomUUID(), forceRefresh: true })
          .expect(402);
        expect(response.body.entitlement.userId).toBe(userId);
        expect(response.body.entitlement.freeForYouDailyPicks).toBe(0);
      }
      await request(app).get('/api/v1/discovery/insights').set('Authorization', 'Bearer ' + token).expect(200);
    } finally {
      if (originalSecret === undefined) delete process.env.SUPABASE_JWT_SECRET;
      else process.env.SUPABASE_JWT_SECRET = originalSecret;
      if (originalFlag === undefined) delete process.env.ENFORCE_PRO_PAYWALL;
      else process.env.ENFORCE_PRO_PAYWALL = originalFlag;
      if (originalTrialFlag === undefined) delete process.env.FREE_TRIAL_ENABLED;
      else process.env.FREE_TRIAL_ENABLED = originalTrialFlag;
    }
  });

  test.each([undefined, 'false'])('testing opens AI and preserves the Free subscription tier with switch %s', async (flag) => {
    if (flag === undefined) delete process.env.ENFORCE_PRO_PAYWALL;
    else process.env.ENFORCE_PRO_PAYWALL = flag;
    const priorSecret = process.env.SUPABASE_JWT_SECRET;
    const secret = 'test-free-feature-access';
    process.env.SUPABASE_JWT_SECRET = secret;
    try {
      const app = createApp();
      const userId = randomUUID();
      const header = Buffer.from(JSON.stringify({ alg: 'HS256' })).toString('base64url');
      const claims = Buffer.from(JSON.stringify({ sub: userId, exp: Math.floor(Date.now() / 1000) + 60 })).toString('base64url');
      const signed = header + '.' + claims;
      const auth = 'Bearer ' + signed + '.' + createHmac('sha256', secret).update(signed).digest('base64url');

      const response = await request(app).get('/api/v1/billing/entitlement').set('Authorization', auth).expect(200);
      expect(response.body.entitlement).toMatchObject({ userId, paywallEnforced: false, tier: 'FREE', hasProAccess: false });
      await request(app).post('/api/v1/realtime/admission').expect(401);
      await request(app).post('/api/v1/realtime/admission').set('Authorization', auth).expect(410);
      await request(app).get('/api/v1/discovery/insights').set('Authorization', auth).expect(200);
      for (const feature of ['agent', 'for_you', 'voice', 'deep_research'] as const) {
        const quota = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(userId, feature, { units: 1_000 });
        expect(quota.allowed).toBe(true);
        expect(quota.entitlement.boostWallet.researchRemaining).toBe(0);
      }
    } finally {
      if (priorSecret === undefined) delete process.env.SUPABASE_JWT_SECRET;
      else process.env.SUPABASE_JWT_SECRET = priorSecret;
    }
  });

  test('Production mode fails closed on unauthenticated API routes, missing Play service account, and missing RTDN secret', async () => {
    const prevEnv = process.env.NODE_ENV;
    const prevSa = process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON;
    const prevRtdn = process.env.GOOGLE_PLAY_RTDN_SECRET;
    process.env.NODE_ENV = 'production';
    delete process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON;
    delete process.env.GOOGLE_PLAY_RTDN_SECRET;

    try {
      const app = createApp();
      expect((await request(app).get('/api/v1/billing/entitlement?userId=victim')).status).toBe(401);
      expect((await request(app).post('/api/v1/reasoning/agent-chat').send({ query: 'hi' })).status).toBe(401);
      expect((await request(app).post('/api/v1/discovery/daily-drop').send({ userId: 'victim' })).status).toBe(401);
      expect((await request(app).get('/api/v1/track-cards/snapshot?user_id=victim')).status).toBe(401);
      expect((await request(app).post('/api/v1/intelligence/sync').send({ user_id: 'victim' })).status).toBe(401);
      expect((await request(app).get('/api/v1/events')).status).toBe(401);

      const rtdn = await request(app).post('/api/v1/billing/google-play/rtdn').send({});
      expect(rtdn.status).toBe(401);

      await request(app).post('/api/v1/billing/google-play/verify').send({
        purchaseToken: 'fake_token_1234567890',
      }).expect(401);
    } finally {
      if (prevEnv === undefined) delete process.env.NODE_ENV;
      else process.env.NODE_ENV = prevEnv;
      if (prevSa !== undefined) process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON = prevSa;
      if (prevRtdn !== undefined) process.env.GOOGLE_PLAY_RTDN_SECRET = prevRtdn;
    }
  });
});
