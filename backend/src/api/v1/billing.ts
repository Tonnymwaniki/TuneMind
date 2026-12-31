import { Router } from 'express';
import { snapshot } from '../../domain/analytics/product';
import { z } from 'zod';
import { requireAuth } from '../../middleware/authMiddleware';
import { SubscriptionEntitlementStore, TUNEMIND_BILLING_PLANS, TUNEMIND_PLAY_BOOST_PACKS } from '../../domain/billing/SubscriptionEntitlementStore';
import { DISCOVERY_TRIAL_DAYS, DISCOVERY_TRIAL_LIMITS, isDiscoveryTrialEnabled } from '../../domain/billing/DiscoveryTrial';
import { arePlayPurchasesEnabled, isPremiumAiEnabled } from '../../config/premiumLaunch';
import {
  authenticatePlayPush, PLAY_PACKAGE, playConfigured, preparePlayAccount, reconcileDuePlayPurchases, syncPlayPurchase, verifyPlayBoostPurchase,
} from '../../domain/billing/GooglePlaySubscriptions';
import { createRateLimiter } from '../../middleware/rateLimiter';

const router = Router();
const limitVerify = createRateLimiter({ windowMs: 60_000, max: 20, keyPrefix: 'play-verify', message: 'Try again in a minute.' });
const purchaseToken = z.string().trim().min(16).max(4096);

router.use((_req, res, next) => { res.setHeader('Cache-Control', 'no-store'); next(); });
router.get('/plans', (_req, res) => {
  const enabled = arePlayPurchasesEnabled() && playConfigured();
  const trialEnabled = isDiscoveryTrialEnabled();
  res.json({
    status: 'ok',
    billingProvider: 'google_play',
    premiumAiEnabled: isPremiumAiEnabled(),
    playPurchasesEnabled: enabled,
    trialDays: trialEnabled ? DISCOVERY_TRIAL_DAYS : 0,
    trialAllowances: trialEnabled
      ? {
          days: DISCOVERY_TRIAL_LIMITS.days,
          dailyVoiceMinutes: DISCOVERY_TRIAL_LIMITS.dailyVoiceMinutesLimit,
          totalVoiceMinutes: DISCOVERY_TRIAL_LIMITS.weeklyVoiceMinutesLimit,
          dailyChatRequests: DISCOVERY_TRIAL_LIMITS.dailyAgentLimit,
          totalChatRequests: DISCOVERY_TRIAL_LIMITS.weeklyAgentLimit,
          dailyForYouSongs: DISCOVERY_TRIAL_LIMITS.songsPerDailyDrop,
        }
      : null,
    plans: enabled ? TUNEMIND_BILLING_PLANS : [],
    boostPacks: enabled ? TUNEMIND_PLAY_BOOST_PACKS : [],
  });
});
router.get('/entitlement', requireAuth, async (req, res) => {
  try {
    const rawDeviceId = req.header('x-tunemind-device-id') || undefined;
    const entitlement = await SubscriptionEntitlementStore.getEntitlement(req.authUser!.id, { rawDeviceId });
    res.json({ status: 'ok', entitlement });
    snapshot(req.authUser!.id, entitlement.billingSource === 'google_play' ? entitlement.tier : 'FREE');
  } catch {
    res.status(503).json({ status: 'error', message: 'Subscription status is temporarily unavailable' });
  }
});
router.post('/google-play/account', requireAuth, limitVerify, async (req, res) => {
  try {
    const user = req.authUser!.id;
    const entitlement = await SubscriptionEntitlementStore.getEntitlement(user);
    if (!entitlement.playPurchasesEnabled) { res.sendStatus(503); return; }
    res.json({ accountId: await preparePlayAccount(user) });
  } catch {
    res.sendStatus(503);
  }
});
router.post('/google-play/verify', requireAuth, limitVerify, async (req, res) => {
  const token = purchaseToken.safeParse(req.body?.purchaseToken);
  if (!token.success) { res.sendStatus(400); return; }
  try {
    const user = req.authUser!.id;
    const verified = await syncPlayPurchase(token.data, user);
    const entitlement = await SubscriptionEntitlementStore.getEntitlement(user);
    res.status(verified ? 200 : 422).json({ verified, entitlement });
  } catch {
    res.status(503).json({ message: 'Google Play verification is temporarily unavailable.' });
  }
});
router.post('/google-play/verify-boost', requireAuth, limitVerify, async (req, res) => {
  const parsed = z.object({
    productId: z.string().trim().min(3).max(80),
    purchaseToken,
  }).safeParse(req.body);
  if (!parsed.success) { res.sendStatus(400); return; }
  try {
    const user = req.authUser!.id;
    const verified = await verifyPlayBoostPurchase(parsed.data.productId, parsed.data.purchaseToken, user);
    const entitlement = await SubscriptionEntitlementStore.getEntitlement(user);
    res.status(verified ? 200 : 422).json({ verified, entitlement });
  } catch {
    res.status(503).json({ message: 'Google Play boost verification is temporarily unavailable.' });
  }
});
router.post('/google-play/restore', requireAuth, limitVerify, async (req, res) => {
  const input = z.array(z.object({ purchaseToken })).max(10).safeParse(req.body?.purchases);
  if (!input.success) { res.sendStatus(400); return; }
  try {
    const user = req.authUser!.id;
    let restored = false;
    for (const item of input.data) restored = await syncPlayPurchase(item.purchaseToken, user) || restored;
    res.json({ restored, entitlement: await SubscriptionEntitlementStore.getEntitlement(user) });
  } catch {
    res.status(503).json({ message: 'Google Play restore is temporarily unavailable.' });
  }
});
router.post('/google-play/rtdn', async (req, res) => {
  if (!await authenticatePlayPush(req.get('authorization'))) { res.sendStatus(401); return; }
  let payload;
  try {
    const encoded = z.string().min(1).max(16000).parse(req.body?.message?.data);
    payload = JSON.parse(Buffer.from(encoded, 'base64').toString('utf8'));
  } catch {
    res.sendStatus(400); return;
  }
  if (payload?.packageName !== PLAY_PACKAGE) { res.sendStatus(204); return; }
  const token = purchaseToken.safeParse(payload?.subscriptionNotification?.purchaseToken ??
    payload?.voidedPurchaseNotification?.purchaseToken);
  if (!token.success) { res.sendStatus(204); return; }
  try {
    await syncPlayPurchase(token.data);
    res.sendStatus(204);
  } catch {
    // A retryable response leaves the Pub/Sub notification unacknowledged.
    res.sendStatus(503);
  }
});
router.post('/google-play/reconcile', async (req, res) => {
  if (!await authenticatePlayPush(req.get('authorization'), true)) { res.sendStatus(401); return; }
  try {
    const report = await reconcileDuePlayPurchases();
    res.status(report.failures ? 503 : 200).json(report);
  } catch {
    res.sendStatus(503);
  }
});

export default router;
