import { createCipheriv, createDecipheriv, createHash, randomBytes } from 'node:crypto';
import { analyticsConfigured, verifiedChange } from '../analytics/product';
import { GoogleAuth, OAuth2Client } from 'google-auth-library';
import { getSupabaseAdminClient } from '../../config/supabase';

export const PLAY_PACKAGE = 'com.tunemind.app';
export const PLAY_PLANS = {
  tunemind_pro: { tier: 'PRO', basePlan: 'pro-monthly', voice: 30, chat: 120 },
  tunemind_ultra: { tier: 'ULTRA', basePlan: 'ultra-monthly', voice: 75, chat: 300 },
} as const;
export const PLAY_BOOST_PACKS = {
  tunemind_boost_voice: {
    title: 'Voice Boost',
    subtitle: '+10 Autonomous AI Voice minutes (valid 30 days)',
    voiceMinutes: 10,
    researchRequests: 0,
    validityDays: 30,
  },
  tunemind_boost_chat: {
    title: 'Chat Boost',
    subtitle: '+25 Music Research Chat requests (valid 30 days)',
    voiceMinutes: 0,
    researchRequests: 25,
    validityDays: 30,
  },
  tunemind_boost_ai: {
    title: 'AI Power Boost',
    subtitle: '+15 Voice minutes & +25 Research Chat requests (valid 30 days)',
    voiceMinutes: 15,
    researchRequests: 25,
    validityDays: 30,
  },
} as const;
export type BoostPackId = keyof typeof PLAY_BOOST_PACKS;
const origin = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications/' + PLAY_PACKAGE;
const activeStates = new Set(['SUBSCRIPTION_STATE_ACTIVE', 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD', 'SUBSCRIPTION_STATE_CANCELED']);
const accountVerifier = new OAuth2Client();
const refreshes = new Map<string, Promise<void>>();
const refreshInterval = 15 * 60_000;
const maxStateAge = 60 * 60_000;

type PlanId = keyof typeof PLAY_PLANS;
interface PlayLine {
  latestSuccessfulOrderId?: string;
  productId?: string;
  expiryTime?: string;
  offerDetails?: { basePlanId?: string };
  autoRenewingPlan?: { autoRenewEnabled?: boolean };
}
interface PlayPurchase {
  testPurchase?: object;
  startTime?: string;
  subscriptionState?: string;
  acknowledgementState?: string;
  externalAccountIdentifiers?: { obfuscatedExternalAccountId?: string };
  linkedPurchaseToken?: string;
  lineItems?: PlayLine[];
}

export const playHash = (value: string) => createHash('sha256').update(value).digest('hex');
export const playAccount = (user: string) => playHash('tunemind:play:' + user);

function key(): Buffer {
  const value = process.env.GOOGLE_PLAY_TOKEN_ENCRYPTION_KEY || '';
  if (!/^[a-f0-9]{64}$/i.test(value)) throw new Error('Play storage is not configured');
  return Buffer.from(value, 'hex');
}

export function playConfigured(): boolean {
  return Boolean(process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON && getSupabaseAdminClient() &&
    /^[a-f0-9]{64}$/i.test(process.env.GOOGLE_PLAY_TOKEN_ENCRYPTION_KEY || ''));
}

function seal(token: string): string {
  const iv = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', key(), iv);
  const encrypted = Buffer.concat([cipher.update(token, 'utf8'), cipher.final()]);
  return Buffer.concat([iv, cipher.getAuthTag(), encrypted]).toString('base64');
}

function open(value: string): string {
  const bytes = Buffer.from(value, 'base64');
  const decipher = createDecipheriv('aes-256-gcm', key(), bytes.subarray(0, 12));
  decipher.setAuthTag(bytes.subarray(12, 28));
  return Buffer.concat([decipher.update(bytes.subarray(28)), decipher.final()]).toString('utf8');
}

let auth: GoogleAuth | undefined;
async function publisher(path: string, method: 'GET' | 'POST') {
  auth ??= new GoogleAuth({
    credentials: JSON.parse(process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON || '{}'),
    scopes: ['https://www.googleapis.com/auth/androidpublisher'],
  });
  const client = await auth.getClient();
  return client.request({ url: origin + path, method, timeout: 8000, retry: false, validateStatus: () => true,
    ...(method === 'POST' ? { data: {} } : {}) });
}

export function interpretPlayPurchase(purchase: PlayPurchase, now = Date.now()) {
  const lines = (purchase.lineItems ?? []).flatMap(line => {
    const id = line.productId ?? '';
    if (!Object.prototype.hasOwnProperty.call(PLAY_PLANS, id)) return [];
    const product = id as PlanId;
    const plan = PLAY_PLANS[product];
    if (line.offerDetails?.basePlanId !== plan.basePlan) return [];
    const expiry = Date.parse(line.expiryTime ?? '');
    return [{ product, plan, expiry, renew: line.autoRenewingPlan?.autoRenewEnabled === true }];
  });
  // A pending deferred replacement can have a line with no expiry. Its predecessor remains active.
  const line = lines.sort((a, b) => (Number.isFinite(b.expiry) ? b.expiry : 0) -
    (Number.isFinite(a.expiry) ? a.expiry : 0))[0];
  if (!line) return null;
  const state = purchase.subscriptionState ?? 'SUBSCRIPTION_STATE_UNSPECIFIED';
  return { ...line, state, entitled: activeStates.has(state) && line.expiry > now,
    acknowledged: purchase.acknowledgementState === 'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED' };
}

export async function preparePlayAccount(user: string): Promise<string> {
  const db = getSupabaseAdminClient();
  if (!db || !playConfigured()) throw new Error('Play unavailable');
  const accountHash = playAccount(user);
  const { error } = await db.from('play_billing_accounts')
    .upsert({ user_id: user, account_hash: accountHash }, { onConflict: 'account_hash', ignoreDuplicates: true });
  if (error) throw new Error('Play account could not be registered');
  return accountHash;
}

export async function syncPlayPurchase(token: string, authenticatedUser?: string): Promise<boolean> {
  const db = getSupabaseAdminClient();
  if (!db || !playConfigured()) throw new Error('Play unavailable');
  const checked = new Date().toISOString();
  const hash = playHash(token);
  const existing = await db.from('play_subscription_purchases').select('user_id,state,expires_at,acknowledged,product_id')
    .eq('token_hash', hash).maybeSingle();
  if (existing.error) throw new Error('Play storage unavailable');
  if (authenticatedUser && existing.data && existing.data.user_id !== authenticatedUser) return false;
  const response = await publisher('/purchases/subscriptionsv2/tokens/' + encodeURIComponent(token), 'GET');
  if (response.status === 404 || response.status === 410) {
    if (existing.data) {
      const { error } = await db.from('play_subscription_purchases')
        .update({ state: 'SUBSCRIPTION_STATE_EXPIRED', verified_at: checked })
        .eq('token_hash', hash).lte('verified_at', checked);
      if (error) throw new Error('Play expiry could not be recorded');
    }
    return false;
  }
  if (response.status === 400) return false;
  if (response.status !== 200) throw new Error('Play verification temporarily unavailable');
  const purchase = response.data as PlayPurchase;
  const externalAccount = purchase.externalAccountIdentifiers?.obfuscatedExternalAccountId;
  const interpreted = interpretPlayPurchase(purchase);
  if (!externalAccount || !interpreted) return false;
  let user = authenticatedUser ?? existing.data?.user_id;
  if (!user) {
    const account = await db.from('play_billing_accounts').select('user_id').eq('account_hash', externalAccount).maybeSingle();
    if (account.error) throw new Error('Play account lookup failed');
    user = account.data?.user_id;
  }
  if (!user || playAccount(user) !== externalAccount) return false;

  const { product, plan, expiry, renew, state, entitled } = interpreted;
  const linked = purchase.linkedPurchaseToken ? playHash(purchase.linkedPurchaseToken) : null;
  const save = async (acknowledged: boolean) => {
    const { data, error } = await db.rpc('record_play_subscription', {
      p_user: user, p_hash: hash, p_ciphertext: seal(token), p_product: product, p_plan: plan.basePlan,
      p_state: state, p_expiry: Number.isFinite(expiry) ? new Date(expiry).toISOString() : null,
      p_renew: renew, p_acknowledged: acknowledged, p_checked: checked, p_linked_hash: linked,
    });
    if (error) throw new Error('Play subscription could not be recorded');
    return data === true;
  };
  if (!await save(interpreted.acknowledged)) return false;
  if (entitled && !interpreted.acknowledged) {
    const ack = await publisher('/purchases/subscriptions/' + product + '/tokens/' + encodeURIComponent(token) + ':acknowledge', 'POST');
    if (ack.status !== 200 && ack.status !== 204) {
      // Another worker may have acknowledged this token. Re-read on the next retry.
      throw new Error('Play acknowledgement temporarily unavailable');
    }
    if (!await save(true)) return false;
  }
  if (!purchase.testPurchase && analyticsConfigured()) {
    const line = purchase.lineItems?.find(l=>l.productId===product && Date.parse(l.expiryTime || '')===expiry);
    void verifiedChange({user,token,hash,linked,plan:plan.tier,state,previous:existing.data ?? undefined,expiry,checked,
      started:purchase.startTime,orderId:line?.latestSuccessfulOrderId,
      lookup:async id=>{
        const order = await publisher('/orders/'+encodeURIComponent(id),'GET');
        if (order.status!==200) throw new Error('Order unavailable');
        return order.data;
      }}).catch(()=>{});
  }
  return entitled;
}

export async function activePlaySubscription(user: string) {
  const db = getSupabaseAdminClient();
  if (!db || !playConfigured()) return null;
  const query = () => db.from('play_subscription_purchases')
    .select('product_id,state,expires_at,auto_renewing,acknowledged,verified_at,last_attempt_at,token_hash,token_ciphertext')
    .eq('user_id', user).eq('superseded', false).order('verified_at', { ascending: false }).limit(8);
  let rows = await query();
  if (rows.error) throw new Error('Play entitlement unavailable');
  const stale = rows.data.filter(row => Date.parse(row.last_attempt_at) < Date.now() - refreshInterval &&
    Date.parse(row.verified_at) < Date.now() - refreshInterval &&
    (row.state !== 'SUBSCRIPTION_STATE_EXPIRED' || Date.parse(row.expires_at) > Date.now()));
  if (stale.length) {
    let refresh = refreshes.get(user);
    if (!refresh) {
      refresh = (async () => {
        for (const row of stale) await reconcileRecord(row, user).catch(() => undefined);
      })().finally(() => refreshes.delete(user));
      refreshes.set(user, refresh);
    }
    await refresh;
    rows = await query();
    if (rows.error) throw new Error('Play entitlement unavailable');
  }
  const candidates = rows.data.filter(row => row.acknowledged && activeStates.has(row.state) &&
    Date.parse(row.verified_at) >= Date.now() - maxStateAge && Date.parse(row.expires_at) > Date.now());
  const row = candidates.find(candidate => candidate.product_id === 'tunemind_ultra') ?? candidates[0];
  if (!row) return null;
  const product = row.product_id as PlanId;
  return { product, tier: PLAY_PLANS[product].tier, expiry: Date.parse(row.expires_at),
    renew: row.auto_renewing, checked: Date.parse(row.verified_at) };
}

async function reconcileRecord(row: { token_hash: string; token_ciphertext: string; last_attempt_at: string }, user: string) {
  const db = getSupabaseAdminClient();
  if (!db) throw new Error('Play reconciliation unavailable');
  // The attempt timestamp is separate from verified_at so failures never extend access.
  const { data, error } = await db.from('play_subscription_purchases')
    .update({ last_attempt_at: new Date().toISOString() }).eq('token_hash', row.token_hash)
    .eq('last_attempt_at', row.last_attempt_at).select('token_hash').maybeSingle();
  if (error) throw new Error('Play reconciliation unavailable');
  if (data) await syncPlayPurchase(open(row.token_ciphertext), user);
}

export async function reconcileDuePlayPurchases() {
  const db = getSupabaseAdminClient();
  if (!db || !playConfigured()) throw new Error('Play reconciliation unavailable');
  const { data, error } = await db.from('play_subscription_purchases')
    .select('user_id,token_hash,token_ciphertext,last_attempt_at').eq('superseded', false)
    .neq('state', 'SUBSCRIPTION_STATE_EXPIRED').neq('state','SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED')
    .lt('last_attempt_at', new Date(Date.now() - refreshInterval).toISOString())
    .order('last_attempt_at').limit(20);
  if (error) throw new Error('Play reconciliation unavailable');
  const outcomes = await Promise.allSettled(data.map(row => reconcileRecord(row, row.user_id)));
  return { checked: outcomes.length, failures: outcomes.filter(outcome => outcome.status === 'rejected').length };
}

export async function authenticatePlayPush(header: string | undefined, scheduled = false): Promise<boolean> {
  const audience = scheduled ? process.env.GOOGLE_PLAY_RECONCILE_AUDIENCE : process.env.GOOGLE_PLAY_PUBSUB_AUDIENCE;
  const expectedEmail = scheduled ? process.env.GOOGLE_PLAY_RECONCILE_SERVICE_ACCOUNT : process.env.GOOGLE_PLAY_PUBSUB_SERVICE_ACCOUNT;
  const token = header?.match(/^Bearer ([^ ]+)$/i)?.[1];
  if (!audience || !expectedEmail || !token) return false;
  try {
    const ticket = await accountVerifier.verifyIdToken({ idToken: token, audience });
    const claim = ticket.getPayload();
    return claim?.email_verified === true && claim.email === expectedEmail;
  } catch {
    return false;
  }
}

export async function verifyPlayBoostPurchase(productId: string, token: string, userId: string): Promise<boolean> {
  if (!(productId in PLAY_BOOST_PACKS)) return false;
  const pack = PLAY_BOOST_PACKS[productId as BoostPackId];
  const db = getSupabaseAdminClient();
  if (!db || !playConfigured()) throw new Error('Play boost verification unavailable');
  const response = await publisher(
    `/purchases/products/${encodeURIComponent(productId)}/tokens/${encodeURIComponent(token)}`,
    'GET'
  );
  if (response.status === 404 || response.status === 410) return false;
  if (response.status < 200 || response.status >= 300) throw new Error('Play product lookup failed');
  const purchase = response.data as { purchaseState?: number; obfuscatedExternalAccountId?: string };
  // purchaseState 0 = Purchased, 1 = Canceled, 2 = Pending
  if (purchase?.purchaseState !== 0) return false;
  if (purchase.obfuscatedExternalAccountId && purchase.obfuscatedExternalAccountId !== playAccount(userId)) {
    return false;
  }
  const expiresAt = new Date(Date.now() + pack.validityDays * 24 * 60 * 60 * 1000).toISOString();
  const { data, error } = await db.rpc('record_play_boost_purchase', {
    p_user: userId,
    p_hash: playHash(token),
    p_product: productId,
    p_voice: pack.voiceMinutes,
    p_research: pack.researchRequests,
    p_expires: expiresAt,
  });
  if (error) throw new Error('Play boost storage unavailable');
  return data === true;
}

export async function readDurableBoostBalance(userId: string): Promise<{
  voiceMinutesRemaining: number;
  researchRemaining: number;
  deepResearchRemaining: number;
  forYouRemaining: number;
  expiresAtMs: number | null;
}> {
  const db = getSupabaseAdminClient();
  if (!db) {
    return { voiceMinutesRemaining: 0, researchRemaining: 0, deepResearchRemaining: 0, forYouRemaining: 0, expiresAtMs: null };
  }
  try {
    const { data, error } = await db
      .from('play_boost_purchases')
      .select('voice_minutes_remaining,research_remaining,expires_at')
      .eq('user_id', userId)
      .gt('expires_at', new Date().toISOString());
    if (error || !Array.isArray(data) || data.length === 0) {
      return { voiceMinutesRemaining: 0, researchRemaining: 0, deepResearchRemaining: 0, forYouRemaining: 0, expiresAtMs: null };
    }
    let voice = 0;
    let research = 0;
    let maxExpiry = 0;
    for (const row of data) {
      voice += Number(row.voice_minutes_remaining || 0);
      research += Number(row.research_remaining || 0);
      const exp = Date.parse(String(row.expires_at || ''));
      if (Number.isFinite(exp) && exp > maxExpiry) maxExpiry = exp;
    }
    return {
      voiceMinutesRemaining: voice,
      researchRemaining: research,
      deepResearchRemaining: 0,
      forYouRemaining: 0,
      expiresAtMs: maxExpiry > 0 ? maxExpiry : null,
    };
  } catch {
    return { voiceMinutesRemaining: 0, researchRemaining: 0, deepResearchRemaining: 0, forYouRemaining: 0, expiresAtMs: null };
  }
}
