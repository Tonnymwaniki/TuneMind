import { getSupabaseAdminClient } from '../../config/supabase';
import { SubscriptionEntitlementStore } from './SubscriptionEntitlementStore';
import { hasActivePremiumAccess } from '../../middleware/requirePremium';

jest.mock('../../config/supabase', () => ({ getSupabaseAdminClient: jest.fn() }));

const original = process.env;
afterEach(() => { process.env = original; });

test.each([
  ['no purchase', null, true, 60000, 'FREE'],
  ['expired', 'tunemind_pro', true, -60000, 'FREE'],
  ['unacknowledged', 'tunemind_ultra', false, 60000, 'FREE'],
  ['verified Pro', 'tunemind_pro', true, 60000, 'PRO'],
  ['verified Ultra', 'tunemind_ultra', true, 60000, 'ULTRA'],
] as const)('%s uses only Play purchase data', async (_, product, acknowledged, delta, tier) => {
  process.env = { ...original, NODE_ENV: 'production', FREE_TRIAL_ENABLED: 'false',
    GOOGLE_PLAY_SERVICE_ACCOUNT_JSON: '{}',
    GOOGLE_PLAY_TOKEN_ENCRYPTION_KEY: '31'.repeat(32), TUNEMIND_PLAY_PURCHASES_APPROVED: 'true' };
  const now = new Date().toISOString();
  const from = jest.fn((table: string) => {
    const data = table === 'play_subscription_purchases' && product ? [{
      product_id: product, acknowledged, state: 'SUBSCRIPTION_STATE_ACTIVE',
      verified_at: now, last_attempt_at: now, expires_at: new Date(Date.now() + delta).toISOString(),
    }] : [];
    const query = {
      select: () => query, eq: () => query, order: () => query, gte: () => query,
      limit: () => ({ data }), lte: () => ({ data }), gt: () => ({ data }),
    };
    return query;
  });
  (getSupabaseAdminClient as jest.Mock).mockReturnValue({ from });
  const result = await SubscriptionEntitlementStore.getEntitlement('owner');
  expect(hasActivePremiumAccess(result)).toBe(tier !== 'FREE');
  expect(hasActivePremiumAccess({ ...result, billingSource: 'none' })).toBe(false);
  expect(hasActivePremiumAccess({ ...result, verificationMode: 'unverified' })).toBe(false);
  expect(result).toMatchObject({
    tier, hasProAccess: tier !== 'FREE', hasUltraAccess: tier === 'ULTRA',
    billingSource: tier === 'FREE' ? 'none' : 'google_play',
    planId: tier === 'FREE' ? null : product, aiOpenAccess: false,
  });
  expect(from.mock.calls.map(([table]) => table).sort()).toEqual([
    'play_boost_purchases', 'play_subscription_purchases', 'subscription_ai_usage',
  ]);
});
