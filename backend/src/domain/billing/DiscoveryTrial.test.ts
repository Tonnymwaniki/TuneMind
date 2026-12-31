import { getSupabaseAdminClient } from '../../config/supabase';
import {
  DISCOVERY_TRIAL_DAYS,
  DISCOVERY_TRIAL_LIMITS,
  resetLocalDiscoveryTrialsForTest,
  resolveOrClaimDiscoveryTrial,
  trialDaysRemainingFromEnd,
  validDiscoveryTrial,
} from './DiscoveryTrial';
import { SubscriptionEntitlementStore } from './SubscriptionEntitlementStore';
import { hasActivePremiumAccess } from '../../middleware/requirePremium';

jest.mock('../../config/supabase', () => ({ getSupabaseAdminClient: jest.fn() }));

const originalEnv = process.env;

beforeEach(() => {
  process.env = { ...originalEnv, FREE_TRIAL_ENABLED: 'true' };
  resetLocalDiscoveryTrialsForTest();
  (getSupabaseAdminClient as jest.Mock).mockReturnValue(null);
});

afterAll(() => {
  process.env = originalEnv;
});

describe('7-Day Discovery Free Trial', () => {
  const userA = '11111111-1111-4111-8111-111111111111';
  const userB = '22222222-2222-4222-8222-222222222222';

  test('auto-claims a 7-day trial once per account and blocks second trial on same device', async () => {
    const startMs = Date.UTC(2026, 11, 31, 12, 0, 0);
    const first = await resolveOrClaimDiscoveryTrial(userA, {
      rawDeviceId: 'redmi-device-token-abc123456',
      nowMs: startMs,
    });
    expect(first).not.toBeNull();
    expect(first!.claimedNow).toBe(true);
    expect(trialDaysRemainingFromEnd(first!.endsAtMs, startMs)).toBe(DISCOVERY_TRIAL_DAYS);
    expect(validDiscoveryTrial(userA, first, startMs)).toBe(true);

    // Same user returning on day 3 gets the same active trial (claimedNow = false)
    const day3Ms = startMs + 2 * 24 * 60 * 60 * 1000;
    const returning = await resolveOrClaimDiscoveryTrial(userA, {
      rawDeviceId: 'redmi-device-token-abc123456',
      nowMs: day3Ms,
    });
    expect(returning).not.toBeNull();
    expect(returning!.claimedNow).toBe(false);
    expect(trialDaysRemainingFromEnd(returning!.endsAtMs, day3Ms)).toBe(5);

    // Different account on the SAME physical device is blocked from farming a second free trial
    const secondAccountSameDevice = await resolveOrClaimDiscoveryTrial(userB, {
      rawDeviceId: 'redmi-device-token-abc123456',
      nowMs: day3Ms,
    });
    expect(secondAccountSameDevice).toBeNull();

    // After 7 full days, the trial expires cleanly
    const day8Ms = startMs + 7 * 24 * 60 * 60 * 1000 + 1000;
    const expired = await resolveOrClaimDiscoveryTrial(userA, {
      rawDeviceId: 'redmi-device-token-abc123456',
      nowMs: day8Ms,
    });
    expect(expired).toBeNull();
  });

  test('respects FREE_TRIAL_ENABLED=false kill-switch instantly', async () => {
    process.env.FREE_TRIAL_ENABLED = 'false';
    const trial = await resolveOrClaimDiscoveryTrial(userA, { rawDeviceId: 'device-xyz-999999' });
    expect(trial).toBeNull();
  });

  test('grants active 7-day trial entitlement with sweet-spot daily/7d caps and all 17 daily For You songs', async () => {
    const startMs = Date.now();
    const endsMs = startMs + 7 * 24 * 60 * 60 * 1000;
    process.env = {
      ...originalEnv,
      NODE_ENV: 'production',
      FREE_TRIAL_ENABLED: 'true',
      GOOGLE_PLAY_SERVICE_ACCOUNT_JSON: '{}',
      GOOGLE_PLAY_TOKEN_ENCRYPTION_KEY: '31'.repeat(32),
      TUNEMIND_PLAY_PURCHASES_APPROVED: 'true',
    };

    const from = jest.fn((_table: string) => {
      const query = {
        select: () => query,
        eq: () => query,
        order: () => query,
        gte: () => query,
        limit: () => ({ data: [] }),
        lte: () => ({ data: [] }),
        gt: () => ({ data: [] }),
      };
      return query;
    });
    const rpc = jest.fn((fn: string) => {
      if (fn === 'claim_or_get_discovery_trial') {
        return Promise.resolve({
          data: {
            userId: userA,
            startedAtMs: startMs,
            endsAtMs: endsMs,
            active: true,
            claimedNow: true,
            reason: 'active',
          },
          error: null,
        });
      }
      return Promise.resolve({ data: null, error: null });
    });
    (getSupabaseAdminClient as jest.Mock).mockReturnValue({ from, rpc });

    const ent = await SubscriptionEntitlementStore.getEntitlement(userA, {
      rawDeviceId: 'redmi-abc-12345678',
    });
    expect(ent.isTrial).toBe(true);
    expect(ent.billingSource).toBe('discovery_trial');
    expect(ent.hasProAccess).toBe(true);
    expect(ent.hasUltraAccess).toBe(false);
    expect(ent.tier).toBe('FREE'); // paid Play tier stays FREE for revenue integrity
    expect(ent.effectiveTier).toBe('PRO');
    expect(ent.trialDaysRemaining).toBe(7);
    expect(ent.dailyVoiceMinutesLimit).toBe(DISCOVERY_TRIAL_LIMITS.dailyVoiceMinutesLimit);
    expect(ent.weeklyVoiceMinutesLimit).toBe(DISCOVERY_TRIAL_LIMITS.weeklyVoiceMinutesLimit);
    expect(ent.dailyAgentLimit).toBe(DISCOVERY_TRIAL_LIMITS.dailyAgentLimit);
    expect(ent.weeklyAgentLimit).toBe(DISCOVERY_TRIAL_LIMITS.weeklyAgentLimit);
    expect(ent.dailyForYouRefreshLimit).toBe(1);
    expect(ent.freeForYouDailyPicks).toBe(17);
    expect(hasActivePremiumAccess(ent)).toBe(true);
  });
});
