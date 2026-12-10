import { createHmac, randomUUID } from 'node:crypto';
import request from 'supertest';
import { createApp } from '../../app';
import { SubscriptionEntitlementStore } from './SubscriptionEntitlementStore';

describe('TuneMind Monetization, 7-Day Trial & Cost Protection', () => {
  test('GET /api/v1/billing/plans returns Yearly ($29.99 / KES 1,800) and Monthly ($4.99 / KES 250) 7-day trial plans', async () => {
    const app = createApp();
    const res = await request(app).get('/api/v1/billing/plans');
    expect(res.status).toBe(200);
    expect(Array.isArray(res.body.plans)).toBe(true);
    const annual = res.body.plans.find((p: any) => p.planId === 'tunemind_pro_annual');
    const monthly = res.body.plans.find((p: any) => p.planId === 'tunemind_pro_monthly');
    expect(annual).toBeDefined();
    expect(annual.trialDays).toBe(7);
    expect(annual.globalPriceUsd).toContain('29.99');
    expect(annual.eastAfricaPriceKes).toContain('1,800');
    expect(monthly).toBeDefined();
    expect(monthly.trialDays).toBe(7);
    expect(monthly.eastAfricaPriceKes).toContain('250');
  });

  test('For You, Wildcard, Chat and Voice require premium even when the legacy flag is disabled', async () => {
    const originalSecret = process.env.SUPABASE_JWT_SECRET;
    const originalFlag = process.env.ENFORCE_PRO_PAYWALL;
    const secret = 'test-persistent-premium-gate';
    process.env.SUPABASE_JWT_SECRET = secret;
    process.env.ENFORCE_PRO_PAYWALL = 'false';
    try {
      const app = createApp();
      const userId = randomUUID();
      const header = Buffer.from(JSON.stringify({ alg: 'HS256' })).toString('base64url');
      const claims = Buffer.from(JSON.stringify({ sub: userId, exp: Math.floor(Date.now() / 1000) + 60 })).toString('base64url');
      const signed = header + '.' + claims;
      const token = signed + '.' + createHmac('sha256', secret).update(signed).digest('base64url');
      for (const path of [
        '/api/v1/discovery/daily-drop', '/api/v1/discovery/wildcard', '/api/v1/discovery/feedback',
        '/api/v1/reasoning/chat', '/api/v1/reasoning/chat-stream', '/api/v1/reasoning/tts',
        '/api/v1/reasoning/evaluate-satiety', '/api/v1/realtime/session', '/api/v1/realtime/admission'
      ]) {
        await request(app).post(path).send({}).expect(401);
        const response = await request(app).post(path).set('Authorization', 'Bearer ' + token)
          .send({ userId: randomUUID(), forceRefresh: true }).expect(402);
        expect(response.body.entitlement.userId).toBe(userId);
        expect(response.body.entitlement.freeForYouDailyPicks).toBe(0);
      }
      await request(app).get('/api/v1/discovery/insights').set('Authorization', 'Bearer ' + token).expect(402);
    } finally {
      if (originalSecret === undefined) delete process.env.SUPABASE_JWT_SECRET;
      else process.env.SUPABASE_JWT_SECRET = originalSecret;
      if (originalFlag === undefined) delete process.env.ENFORCE_PRO_PAYWALL;
      else process.env.ENFORCE_PRO_PAYWALL = originalFlag;
    }
  });

  test('Google Play verify activates 7-day Trial with 20/day Agent cap and RTDN expiration downgrades cleanly', async () => {
    const app = createApp();
    const userId = `billing-trial-${Date.now()}`;
    const rawToken = `play_test_token_${Date.now()}_abcdef123456`;

    const verifyRes = await request(app)
      .post('/api/v1/billing/google-play/verify')
      .send({
        userId,
        productId: 'tunemind_pro_annual',
        purchaseToken: rawToken,
        packageName: 'com.tunemind.app'
      });

    expect(verifyRes.status).toBe(200);
    expect(verifyRes.body.verified).toBe(true);
    expect(verifyRes.body.entitlement.tier).toBe('TRIAL');
    expect(verifyRes.body.entitlement.hasProAccess).toBe(true);
    expect(verifyRes.body.entitlement.dailyAgentLimit).toBe(20);
    expect(verifyRes.body.entitlement.trialDaysRemaining).toBeGreaterThanOrEqual(6);
    expect(JSON.stringify(verifyRes.body)).not.toContain(rawToken);

    // Exhaust 20 daily trial agent turns cleanly -> 21st returns TRIAL_QUOTA_REACHED
    for (let i = 0; i < 20; i++) {
      const q = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(userId, 'agent');
      expect(q.allowed).toBe(true);
    }
    const over = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(userId, 'agent');
    expect(over.allowed).toBe(false);
    expect(over.code).toBe('TRIAL_QUOTA_REACHED');

    // Simulate Google Play RTDN notificationType 13 (SUBSCRIPTION_EXPIRED)
    const rtdnRes = await SubscriptionEntitlementStore.handlePlayRtdnNotification({
      subscriptionNotification: {
        notificationType: 13,
        purchaseToken: rawToken,
        subscriptionId: 'tunemind_pro_annual'
      }
    });
    expect(rtdnRes.handled).toBe(true);

    const afterExpiry = await SubscriptionEntitlementStore.getEntitlement(userId);
    expect(afterExpiry.tier).toBe('FREE');
    expect(afterExpiry.hasProAccess).toBe(false);
  });

  test('ENFORCE_PRO_PAYWALL=false never grants a premium entitlement', async () => {
    const prev = process.env.ENFORCE_PRO_PAYWALL;
    process.env.ENFORCE_PRO_PAYWALL = 'false';
    try {
      const app = createApp();
      const res = await request(app).get(`/api/v1/billing/entitlement?userId=dev-${Date.now()}`);
      expect(res.status).toBe(200);
      expect(res.body.entitlement.hasProAccess).toBe(false);
      expect(res.body.entitlement.tier).toBe('FREE');
    } finally {
      if (prev === undefined) delete process.env.ENFORCE_PRO_PAYWALL;
      else process.env.ENFORCE_PRO_PAYWALL = prev;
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
      expect(rtdn.status).toBe(503);

      const verifyRes = await SubscriptionEntitlementStore.verifyGooglePlayPurchase({
        userId: 'attacker',
        productId: 'tunemind_pro_annual',
        purchaseToken: 'fake_token_1234567890',
        packageName: 'com.tunemind.app'
      });
      expect(verifyRes.verified).toBe(false);
    } finally {
      if (prevEnv === undefined) delete process.env.NODE_ENV;
      else process.env.NODE_ENV = prevEnv;
      if (prevSa !== undefined) process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON = prevSa;
      if (prevRtdn !== undefined) process.env.GOOGLE_PLAY_RTDN_SECRET = prevRtdn;
    }
  });
});
