import { createHmac, randomUUID } from 'node:crypto';
import request from 'supertest';
import { createApp } from '../../app';
import { SubscriptionEntitlementStore } from './SubscriptionEntitlementStore';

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

  test('GET /api/v1/billing/plans returns Pro & Ultra zero-trial plans in dual USD/KES plus Top-Up Boost packs', async () => {
    process.env.TUNEMIND_PLAY_PURCHASES_APPROVED = 'true';
    const app = createApp();
    const res = await request(app).get('/api/v1/billing/plans');
    expect(res.status).toBe(200);
    expect(res.body.trialDays).toBe(0);
    expect(Array.isArray(res.body.plans)).toBe(true);
    expect(Array.isArray(res.body.topUpPacks)).toBe(true);

    const proAnnual = res.body.plans.find((p: any) => p.planId === 'tunemind_pro_annual');
    const proMonthly = res.body.plans.find((p: any) => p.planId === 'tunemind_pro_monthly');
    const ultraMonthly = res.body.plans.find((p: any) => p.planId === 'tunemind_ultra_monthly');
    const voiceBoost = res.body.topUpPacks.find((b: any) => b.packId === 'tunemind_boost_voice_25');

    expect(proAnnual).toBeDefined();
    expect(proAnnual.trialDays).toBe(0);
    expect(proAnnual.globalPriceUsd).toContain('49.99');
    expect(proAnnual.eastAfricaPriceKes).toContain('6,506');

    expect(proMonthly).toBeDefined();
    expect(proMonthly.trialDays).toBe(0);
    expect(proMonthly.globalPriceUsd).toContain('4.99');
    expect(proMonthly.eastAfricaPriceKes).toContain('649');

    expect(ultraMonthly).toBeDefined();
    expect(ultraMonthly.globalPriceUsd).toContain('14.99');
    expect(ultraMonthly.eastAfricaPriceKes).toContain('1,951');

    expect(voiceBoost).toBeDefined();
    expect(voiceBoost.globalPriceUsd).toBe('$1.99');
    expect(voiceBoost.eastAfricaPriceKes).toBe('KSh 259');
  });

  test('For You, Wildcard, Chat and Voice require premium when the launch paywall is enabled', async () => {
    const originalSecret = process.env.SUPABASE_JWT_SECRET;
    const originalFlag = process.env.ENFORCE_PRO_PAYWALL;
    const secret = 'test-persistent-premium-gate';
    process.env.SUPABASE_JWT_SECRET = secret;
    process.env.ENFORCE_PRO_PAYWALL = 'true';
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
    }
  });

  test('Google Play verify activates PRO/ULTRA with zero trial, supports Top-Up Boost overflow after daily limit, and handles RTDN expiration', async () => {
    const app = createApp();
    const userId = `billing-pro-${Date.now()}`;
    const rawToken = `play_test_token_${Date.now()}_abcdef123456`;

    const verifyRes = await request(app).post('/api/v1/billing/google-play/verify').send({
      userId,
      productId: 'tunemind_pro_monthly',
      purchaseToken: rawToken,
      packageName: 'com.tunemind.app',
    });

    expect(verifyRes.status).toBe(200);
    expect(verifyRes.body.verified).toBe(true);
    expect(verifyRes.body.entitlement.tier).toBe('PRO');
    expect(verifyRes.body.entitlement.isTrial).toBe(false);
    expect(verifyRes.body.entitlement.hasProAccess).toBe(true);
    expect(verifyRes.body.entitlement.dailyAgentLimit).toBe(12);
    expect(verifyRes.body.entitlement.dailyVoiceMinutesLimit).toBe(8);
    expect(JSON.stringify(verifyRes.body)).not.toContain(rawToken);

    // Exhaust 12 daily Pro agent turns -> 13th hits PRO_FAIR_USE_REACHED
    for (let i = 0; i < 12; i++) {
      const q = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(userId, 'agent');
      expect(q.allowed).toBe(true);
    }
    const over = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(userId, 'agent');
    expect(over.allowed).toBe(false);
    expect(over.code).toBe('PRO_FAIR_USE_REACHED');

    // User purchases Research Boost Top-Up pack -> seamlessly resumes via boost_wallet!
    const topUpToken = `play_boost_token_${Date.now()}_zyxw987654`;
    const boostRes = await request(app).post('/api/v1/billing/google-play/verify').send({
      userId,
      productId: 'tunemind_boost_research_pack',
      purchaseToken: topUpToken,
      packageName: 'com.tunemind.app',
    });
    expect(boostRes.status).toBe(200);
    expect(boostRes.body.isConsumableTopUp).toBe(true);
    expect(boostRes.body.entitlement.boostWallet.researchRemaining).toBe(40);

    const resumed = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(userId, 'agent');
    expect(resumed.allowed).toBe(true);
    expect(resumed.consumedFrom).toBe('boost_wallet');
    expect(resumed.entitlement.boostWallet.researchRemaining).toBe(39);

    // Simulate Google Play RTDN notificationType 13 (SUBSCRIPTION_EXPIRED)
    const rtdnRes = await SubscriptionEntitlementStore.handlePlayRtdnNotification({
      subscriptionNotification: {
        notificationType: 13,
        purchaseToken: rawToken,
        subscriptionId: 'tunemind_pro_monthly',
      },
    });
    expect(rtdnRes.handled).toBe(true);

    const afterExpiry = await SubscriptionEntitlementStore.getEntitlement(userId);
    expect(afterExpiry.tier).toBe('FREE');
    expect(afterExpiry.hasProAccess).toBe(false);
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
      await request(app).post('/api/v1/realtime/admission').set('Authorization', auth).expect(200);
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
      expect(rtdn.status).toBe(503);

      const verifyRes = await SubscriptionEntitlementStore.verifyGooglePlayPurchase({
        userId: 'attacker',
        productId: 'tunemind_pro_annual',
        purchaseToken: 'fake_token_1234567890',
        packageName: 'com.tunemind.app',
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
