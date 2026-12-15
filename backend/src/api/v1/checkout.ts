import { timingSafeEqual } from 'node:crypto';
import { Router } from 'express';
import { z } from 'zod';
import { getSupabaseAdminClient } from '../../config/supabase';
import { isPremiumAiEnabled } from '../../config/premiumLaunch';
import { PayHero, normalizeKenyanMobile } from '../../domain/billing/PayHero';
import { sendSubscriptionWelcomeEmail } from '../../domain/billing/SubscriptionEmailService';
import { approvedWebsitePlans, readWebsiteAllowance, WebsiteTier } from '../../domain/billing/WebsitePlans';
import { SubscriptionEntitlementStore } from '../../domain/billing/SubscriptionEntitlementStore';
import { requireAuth } from '../../middleware/authMiddleware';
import { createRateLimiter } from '../../middleware/rateLimiter';

const fields = 'id,tier,state,amount_kes,currency';
const openStates = ['dispatching', 'unknown', 'pending', 'review'];
const input = z.object({ tier: z.enum(['PRO', 'ULTRA']), phone: z.string().max(30), requestId: z.string().uuid() });
const callback = z.object({ response: z.object({ User_Reference: z.string().uuid() }) });

function provider() {
  const token = process.env.PAYHERO_BASIC_AUTH_TOKEN?.trim();
  const channel = Number(process.env.PAYHERO_CHANNEL_ID);
  const secret = process.env.PAYHERO_CALLBACK_SECRET || '';
  if (!token || !Number.isSafeInteger(channel) || channel < 1 || !/^[a-f0-9]{64}$/.test(secret)) return null;
  const base = process.env.TUNEMIND_CHECKOUT_PUBLIC_ORIGIN || '';
  try {
    const url = new URL(base);
    if (url.protocol !== 'https:' || url.origin !== base || url.username || url.password) return null;
    return new PayHero(token, channel, url.origin + '/api/v1/checkout/payhero/callback/' + secret);
  } catch { return null; }
}

function canInitiate(owner: string) {
  const mode = process.env.TUNEMIND_PAYHERO_MODE;
  return mode === 'test' ? owner === process.env.TUNEMIND_PAYHERO_TEST_USER_ID
    : liveCheckoutEnabled();
}

function liveCheckoutEnabled(): boolean {
  return isPremiumAiEnabled() && process.env.TUNEMIND_PAYHERO_MODE === 'live'
    && process.env.TUNEMIND_PAYHERO_LIVE_APPROVED === 'true';
}

export function publicCheckoutConfig() {
  let authUrl: string;
  try {
    const configured = new URL(process.env.SUPABASE_URL || '');
    if (configured.protocol !== 'https:' || configured.username || configured.password || configured.pathname !== '/' || configured.search || configured.hash) {
      return { enabled: false } as const;
    }
    authUrl = configured.origin;
  } catch { return { enabled: false } as const; }
  const publicKey = process.env.SUPABASE_ANON_KEY || '';
  let publicAuth = /^sb_publishable_[\w-]+$/.test(publicKey);
  try { publicAuth ||= JSON.parse(Buffer.from(publicKey.split('.')[1], 'base64url').toString()).role === 'anon'; } catch { /* Invalid key */ }
  const allowedMode = process.env.TUNEMIND_PAYHERO_MODE === 'test' || liveCheckoutEnabled();
  if (!allowedMode || !approvedWebsitePlans() || !provider() || !publicAuth || !getSupabaseAdminClient()) {
    return { enabled: false } as const;
  }
  return { enabled: true, authUrl, publicKey } as const;
}

async function reconcile(id: string, owner?: string) {
  const db = getSupabaseAdminClient();
  if (!db) throw new Error('Checkout database unavailable');
  let query = db.from('website_payment_orders').select(`${fields},provider_ref,user_id,allowance`).eq('id', id);
  if (owner) query = query.eq('user_id', owner);
  const { data: order, error } = await query.maybeSingle();
  if (error) throw error;
  if (!order) return null;
  const { provider_ref: reference, user_id: orderUserId, allowance: orderAllowance, ...output } = order;
  const payhero = provider();
  if (output.state !== 'pending' || !reference || !payhero) return output;
  const now = new Date();
  const claim = await db.from('website_payment_orders')
    .update({ next_check_at: new Date(now.getTime() + 60_000).toISOString() })
    .eq('id', id).eq('state', 'pending').lte('next_check_at', now.toISOString()).select('id').maybeSingle();
  if (claim.error) throw claim.error;
  if (!claim.data) return output;
  let verified;
  try { verified = await payhero.verify({ id, reference, amountKes: output.amount_kes }); }
  catch { return output; }
  if (verified.state === 'paid') {
    const { data, error: activationError } = await db.rpc('activate_website_subscription', {
      p_order: id, p_provider_ref: reference, p_receipt: verified.receipt, p_amount_kes: output.amount_kes
    });
    if (activationError) throw activationError;
    if (data === 'paid' && typeof orderUserId === 'string' && (output.tier === 'PRO' || output.tier === 'ULTRA')) {
      void sendSubscriptionWelcomeEmail({
        orderId: id,
        userId: orderUserId,
        tier: output.tier as WebsiteTier,
        amountKes: output.amount_kes,
        receipt: verified.receipt,
        allowance: readWebsiteAllowance(orderAllowance),
      });
    }
    return { ...output, state: data };
  }
  if (verified.state !== 'pending') {
    const update = await db.from('website_payment_orders').update({ state: verified.state })
      .eq('id', id).eq('state', 'pending').select(fields).maybeSingle();
    if (update.error) throw update.error;
    return update.data ?? output;
  }
  return output;
}

export function createCheckoutRouter(): Router {
  const router = Router();
  const initiationLimiter = createRateLimiter({ windowMs: 15 * 60_000, max: 8, keyPrefix: 'payment-initiation',
    message: 'Too many payment attempts. Check any open payment before trying again.' });
  const statusLimiter = createRateLimiter({ windowMs: 60_000, max: 30, keyPrefix: 'payment-status',
    message: 'Payment status is being checked too often. Try again shortly.' });
  router.use((_req, res, next) => { res.set('Cache-Control', 'private, no-store'); next(); });

  router.get('/config', (_req, res) => res.json(publicCheckoutConfig()));

  router.get('/plans', requireAuth, (req, res) => {
    const plans = approvedWebsitePlans();
    const enabled = Boolean(plans && provider() && canInitiate(req.authUser!.id));
    res.json({ enabled, plans: enabled && plans ? [
      { tier: 'PRO', amountKes: plans.PRO.amountKes }, { tier: 'ULTRA', amountKes: plans.ULTRA.amountKes }
    ] : [] });
  });

  router.post('/orders', requireAuth, async (req, res) => {
    try {
      const owner = req.authUser!.id;
      const payhero = provider();
      const plans = approvedWebsitePlans();
      const db = getSupabaseAdminClient();
      if (!plans || !payhero || !db || !canInitiate(owner)) {
        res.status(503).json({ error: 'Subscriptions are not yet available.' }); return;
      }
      const parsed = input.safeParse(req.body);
      const phone = parsed.success ? normalizeKenyanMobile(parsed.data.phone) : null;
      if (!parsed.success || !phone) { res.status(400).json({ error: 'Enter a Kenyan M-Pesa number and select a plan.' }); return; }
      const { tier, requestId } = parsed.data;
      const existing = await db.from('website_payment_orders').select(fields)
        .eq('user_id', owner).eq('request_id', requestId).maybeSingle();
      if (existing.error) throw existing.error;
      if (existing.data) { res.json({ order: existing.data }); return; }
      let admitted = false;
      initiationLimiter(req, res, () => { admitted = true; });
      if (!admitted) return;
      const entitlement = await SubscriptionEntitlementStore.getEntitlement(owner);
      if (entitlement.hasProAccess && (entitlement.billingSource !== 'payhero' || entitlement.tier !== tier)) {
        res.status(409).json({ error: 'Your current plan must expire before switching plans or payment methods.' }); return;
      }
      const plan = plans[tier];
      const inserted = await db.from('website_payment_orders').insert({
        user_id: owner, request_id: requestId, tier, amount_kes: plan.amountKes, allowance: plan.allowance
      }).select(fields).single();
      if (inserted.error?.code === '23505') {
        const recent = await db.from('website_payment_orders').select(fields).eq('user_id', owner)
          .in('state', openStates).maybeSingle();
        res.status(409).json({ error: 'An order already exists.', order: recent.data }); return;
      }
      if (inserted.error || !inserted.data) throw inserted.error;
      const order = inserted.data;
      let reference: string;
      try { reference = await payhero.initiate({ id: order.id, amountKes: order.amount_kes, phone }); }
      catch {
        await db.from('website_payment_orders').update({ state: 'unknown' }).eq('id', order.id).eq('state', 'dispatching');
        res.status(202).json({ order: { ...order, state: 'unknown' } }); return;
      }
      const stored = await db.from('website_payment_orders').update({ state: 'pending', provider_ref: reference })
        .eq('id', order.id).eq('state', 'dispatching');
      if (stored.error) throw stored.error;
      res.status(202).json({ order: { ...order, state: 'pending' } });
    } catch {
      res.status(503).json({ error: 'Checkout could not confirm the request. Check the existing order before trying again.' });
    }
  });

  router.get('/orders/open', requireAuth, statusLimiter, async (req, res) => {
    try {
      const db = getSupabaseAdminClient();
      if (!db) throw new Error('Checkout database unavailable');
      const { data, error } = await db.from('website_payment_orders').select(fields)
        .eq('user_id', req.authUser!.id).in('state', openStates).maybeSingle();
      if (error) throw error;
      res.json({ order: data });
    } catch { res.status(503).json({ error: 'Could not check for an open payment.' }); }
  });

  router.get('/orders/:id', requireAuth, statusLimiter, async (req, res) => {
    const id = z.string().uuid().safeParse(req.params.id);
    if (!id.success) { res.status(404).json({ error: 'Order not found.' }); return; }
    try {
      const order = await reconcile(id.data, req.authUser!.id);
      if (!order) { res.status(404).json({ error: 'Order not found.' }); return; }
      res.json({ order });
    } catch { res.status(503).json({ error: 'Could not check this order yet.' }); }
  });

  router.post('/payhero/callback/:secret', async (req, res) => {
    const expected = Buffer.from(process.env.PAYHERO_CALLBACK_SECRET || '');
    const provided = Buffer.from(req.params.secret);
    if (expected.length !== 64 || provided.length !== expected.length || !timingSafeEqual(provided, expected)) {
      res.sendStatus(404); return;
    }
    const hint = callback.safeParse(req.body);
    if (!hint.success) { res.sendStatus(400); return; }
    try {
      // A callback only wakes reconciliation. Its payment fields never grant access.
      await reconcile(hint.data.response.User_Reference);
      res.sendStatus(204);
    } catch { res.sendStatus(503); }
  });

  return router;
}
