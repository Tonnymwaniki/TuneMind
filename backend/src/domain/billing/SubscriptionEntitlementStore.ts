import crypto from 'crypto';
import { activeReviewerGrant, ReviewerGrant, validReviewerGrant } from './ReviewerAccess';
import {
  DISCOVERY_TRIAL_DAYS,
  DISCOVERY_TRIAL_LIMITS,
  DiscoveryTrialGrant,
  isDiscoveryTrialEnabled,
  resolveOrClaimDiscoveryTrial,
  trialDaysRemainingFromEnd,
  validDiscoveryTrial,
} from './DiscoveryTrial';
import fs from 'fs';
import path from 'path';
import { getSupabaseAdminClient } from '../../config/supabase';
import { arePlayPurchasesEnabled, canUseAiWithoutSubscription, isPremiumAiEnabled } from '../../config/premiumLaunch';
import {
  activePlaySubscription, PLAY_BOOST_PACKS, PLAY_PLANS, playConfigured, readDurableBoostBalance,
} from './GooglePlaySubscriptions';

export type SubscriptionTier = 'FREE' | 'PRO' | 'ULTRA';
export type SubscriptionPlanId = keyof typeof PLAY_PLANS;

export type TopUpPackId =
  | 'tunemind_boost_voice_25'
  | 'tunemind_boost_research_pack'
  | 'tunemind_boost_ai_all_in';

export type AiFeatureKind = 'agent' | 'for_you' | 'voice' | 'voice_sec' | 'deep_research';

export interface BillingPlanOffer {
  planId: SubscriptionPlanId;
  tier: 'PRO' | 'ULTRA';
  title: string;
  billingPeriod: 'YEARLY' | 'MONTHLY';
  trialDays: 0;
  isRecommended: boolean;
  priceUsd: number;
  priceKes: number;
  globalPriceUsd: string;
  eastAfricaPriceKes: string;
  savingsBadge?: string;
  description: string;
  dailyVoiceMinutes: number;
  monthlyVoiceMinutes: number;
  maxContinuousVoiceMinutes: number;
  dailyResearchRequests: number;
  monthlyResearchRequests: number;
  monthlyDeepResearchRequests: number;
  dailyForYouRequests: number;
  monthlyForYouRequests: number;
}

export interface TopUpPackOffer {
  packId: TopUpPackId;
  title: string;
  subtitle: string;
  priceUsd: number;
  priceKes: number;
  globalPriceUsd: string;
  eastAfricaPriceKes: string;
  voiceMinutes: number;
  researchRequests: number;
  deepResearchRequests: number;
  forYouRequests: number;
  expiryDays: number;
  badge?: string;
}

export interface BoostWalletBalance {
  voiceMinutesRemaining: number;
  researchRemaining: number;
  deepResearchRemaining: number;
  forYouRemaining: number;
  expiresAtMs: number | null;
}

export interface UserEntitlementSnapshot {
  reviewerGrant?: ReviewerGrant | null;
  discoveryTrial?: DiscoveryTrialGrant | null;
  effectiveTier?: SubscriptionTier;
  userId: string;
  paywallEnforced: boolean;
  premiumAiEnabled: boolean;
  aiOpenAccess?: boolean;
  tier: SubscriptionTier;
  hasProAccess: boolean;
  hasUltraAccess: boolean;
  isTrial: boolean;
  planId: SubscriptionPlanId | null;
  billingSource: 'google_play' | 'discovery_trial' | 'none';
  playPurchasesEnabled: boolean;
  trialEndsAtMs: number | null;
  currentPeriodEndMs: number | null;
  trialDaysRemaining: number;
  autoRenewing: boolean;
  verificationMode: string;
  dailyAgentLimit: number;
  dailyAgentUsed: number;
  dailyAgentRemaining: number;
  weeklyAgentLimit: number;
  weeklyAgentUsed: number;
  monthlyAgentLimit: number;
  monthlyAgentUsed: number;
  dailyVoiceMinutesLimit: number;
  dailyVoiceMinutesUsed: number;
  dailyVoiceSecondsUsed: number;
  weeklyVoiceMinutesLimit: number;
  weeklyVoiceMinutesUsed: number;
  weeklyVoiceSecondsUsed: number;
  monthlyVoiceMinutesLimit: number;
  monthlyVoiceMinutesUsed: number;
  monthlyVoiceSecondsUsed: number;
  maxContinuousVoiceMinutes: number;
  monthlyDeepResearchLimit: number;
  monthlyDeepResearchUsed: number;
  dailyForYouRefreshLimit: number;
  dailyForYouRefreshesUsed: number;
  monthlyForYouLimit: number;
  monthlyForYouUsed: number;
  boostWallet: BoostWalletBalance;
  freeForYouDailyPicks: number;
  usdToKesRate: number;
  updatedAtMs: number;
}

export interface QuotaCheckResult {
  allowed: boolean;
  consumedFrom?: 'plan_allowance' | 'boost_wallet';
  entitlement: UserEntitlementSnapshot;
  code?: 'PRO_TRIAL_REQUIRED' | 'PRO_FAIR_USE_REACHED';
  message?: string;
}

export interface VerifyGooglePlayInput {
  userId: string;
  productId: string;
  purchaseToken: string;
  packageName?: string;
  orderId?: string;
}

interface BoostGrantRecord {
  tokenHash: string;
  packId: TopUpPackId;
  voiceMinutesRemaining: number;
  researchRemaining: number;
  deepResearchRemaining: number;
  forYouRemaining: number;
  grantedAtMs: number;
  expiresAtMs: number;
}

interface UsageBucket {
  dateKey: string;
  monthKey: string;
  agentDailyUsed: number;
  agentWeeklyUsed?: number;
  agentMonthlyUsed: number;
  voiceDailyMinutesUsed: number;
  voiceDailySecondsUsed?: number;
  voiceWeeklyMinutesUsed?: number;
  voiceWeeklySecondsUsed?: number;
  voiceMonthlyMinutesUsed: number;
  voiceMonthlySecondsUsed?: number;
  deepResearchMonthlyUsed: number;
  forYouDailyUsed: number;
  forYouMonthlyUsed: number;
}

const PACKAGE_NAME = 'com.tunemind.app';
const DAY_MS = 24 * 60 * 60 * 1000;
export const USD_TO_KES_RATE = 130.15;

export const TUNEMIND_BILLING_PLANS = Object.entries(PLAY_PLANS).map(([productId, plan]) => ({
  productId, basePlanId: plan.basePlan, tier: plan.tier, billingPeriod: 'MONTHLY',
  voiceMinutes: plan.voice, researchRequests: plan.chat, songsPerDailyDrop: 17,
}));

export const TUNEMIND_PLAY_BOOST_PACKS = Object.entries(PLAY_BOOST_PACKS).map(([productId, pack]) => ({
  productId,
  title: pack.title,
  subtitle: pack.subtitle,
  voiceMinutes: pack.voiceMinutes,
  researchRequests: pack.researchRequests,
  validityDays: pack.validityDays,
}));

export const TUNEMIND_TOPUP_PACKS: TopUpPackOffer[] = [
  {
    packId: 'tunemind_boost_voice_25',
    title: 'Voice Boost +15 Min',
    subtitle: 'Instant +15 Live Voice minutes when you hit your daily or monthly limit.',
    priceUsd: 0.99,
    priceKes: 99,
    globalPriceUsd: '$0.99',
    eastAfricaPriceKes: 'KSh 99',
    voiceMinutes: 15,
    researchRequests: 0,
    deepResearchRequests: 0,
    forYouRequests: 0,
    expiryDays: 90,
    badge: 'Fast Top-Up',
  },
  {
    packId: 'tunemind_boost_research_pack',
    title: 'Research Boost +25 / +3',
    subtitle: '+25 Standard Chat & +3 Deep Research queries for heavy discovery days.',
    priceUsd: 0.99,
    priceKes: 99,
    globalPriceUsd: '$0.99',
    eastAfricaPriceKes: 'KSh 99',
    voiceMinutes: 0,
    researchRequests: 25,
    deepResearchRequests: 3,
    forYouRequests: 0,
    expiryDays: 90,
    badge: 'Deep Dive',
  },
  {
    packId: 'tunemind_boost_ai_all_in',
    title: 'All-In AI Boost',
    subtitle: '+20 Voice min, +35 Std Research, +4 Deep Research & +15 For You drops.',
    priceUsd: 1.99,
    priceKes: 199,
    globalPriceUsd: '$1.99',
    eastAfricaPriceKes: 'KSh 199',
    voiceMinutes: 20,
    researchRequests: 35,
    deepResearchRequests: 4,
    forYouRequests: 15,
    expiryDays: 90,
    badge: 'Best Bundle',
  },
];

export class SubscriptionEntitlementStore {
  private static usageByUser = new Map<string, UsageBucket>();
  private static boostsByUser = new Map<string, BoostGrantRecord[]>();
  private static claimedBoostTokens = new Set<string>();
  private static diskLoaded = false;

  private static getStoreFilePath(): string {
    return path.resolve(process.cwd(), 'data', 'local_play_boosts.json');
  }

  private static ensureDiskLoaded(): void {
    if (this.diskLoaded) return;
    this.diskLoaded = true;
    try {
      const file = this.getStoreFilePath();
      if (!fs.existsSync(file)) return;
      const parsed = JSON.parse(fs.readFileSync(file, 'utf8'));
      if (parsed?.boosts && typeof parsed.boosts === 'object') {
        for (const [uid, grants] of Object.entries(parsed.boosts)) {
          if (Array.isArray(grants)) {
            this.boostsByUser.set(uid, grants as BoostGrantRecord[]);
            for (const g of grants as BoostGrantRecord[]) {
              if (g.tokenHash) this.claimedBoostTokens.add(g.tokenHash);
            }
          }
        }
      }
    } catch {
      // Non-fatal local store bootstrap
    }
  }

  private static persistToDisk(): void {
    try {
      const file = this.getStoreFilePath();
      const dir = path.dirname(file);
      if (!fs.existsSync(dir)) fs.mkdirSync(dir, { recursive: true });
      const boostsObj: Record<string, BoostGrantRecord[]> = {};
      for (const [uid, list] of this.boostsByUser.entries()) {
        boostsObj[uid] = list;
      }
      const payload = {
        boosts: boostsObj,
      };
      fs.writeFileSync(file, JSON.stringify(payload, null, 2), 'utf8');
    } catch {
      // Non-fatal
    }
  }

  public static normalizeUserId(userId?: string | null): string {
    const clean = String(userId || '').trim();
    return clean || 'tunemind-default-user';
  }

  public static hashToken(rawToken: string): string {
    return crypto.createHash('sha256').update(rawToken.trim()).digest('hex');
  }

  public static todayUtcDateKey(): string {
    return new Date().toISOString().slice(0, 10);
  }

  public static currentUtcMonthKey(): string {
    return new Date().toISOString().slice(0, 7);
  }

  public static isPaywallEnforced(): boolean {
    if (process.env.NODE_ENV === 'production') return true;
    const flag = (process.env.ENFORCE_PRO_PAYWALL || '').trim().toLowerCase();
    return flag === 'true' || flag === '1';
  }

  private static resolveLimitsForTier(tier: SubscriptionTier) {
    switch (tier) {
      case 'ULTRA':
        return {
          dailyAgentLimit: 35,
          weeklyAgentLimit: 120,
          monthlyAgentLimit: 300,
          dailyVoiceMinutesLimit: 15,
          weeklyVoiceMinutesLimit: 40,
          monthlyVoiceMinutesLimit: 75,
          maxContinuousVoiceMinutes: 3,
          monthlyDeepResearchLimit: 0,
          dailyForYouLimit: 2,
          monthlyForYouLimit: 62,
        };
      case 'PRO':
        return {
          dailyAgentLimit: 15,
          weeklyAgentLimit: 50,
          monthlyAgentLimit: 120,
          dailyVoiceMinutesLimit: 8,
          weeklyVoiceMinutesLimit: 20,
          monthlyVoiceMinutesLimit: 30,
          maxContinuousVoiceMinutes: 3,
          monthlyDeepResearchLimit: 0,
          dailyForYouLimit: 1,
          monthlyForYouLimit: 31,
        };
      default:
        return {
          dailyAgentLimit: 0,
          weeklyAgentLimit: 0,
          monthlyAgentLimit: 0,
          dailyVoiceMinutesLimit: 0,
          weeklyVoiceMinutesLimit: 0,
          monthlyVoiceMinutesLimit: 0,
          maxContinuousVoiceMinutes: 0,
          monthlyDeepResearchLimit: 0,
          dailyForYouLimit: 0,
          monthlyForYouLimit: 0,
        };
    }
  }

  private static getUsageBucket(userId: string): UsageBucket {
    const dateKey = this.todayUtcDateKey();
    const monthKey = this.currentUtcMonthKey();
    const existing = this.usageByUser.get(userId);
    if (!existing) {
      const fresh: UsageBucket = {
        dateKey,
        monthKey,
        agentDailyUsed: 0,
        agentMonthlyUsed: 0,
        voiceDailyMinutesUsed: 0,
        voiceMonthlyMinutesUsed: 0,
        deepResearchMonthlyUsed: 0,
        forYouDailyUsed: 0,
        forYouMonthlyUsed: 0,
      };
      this.usageByUser.set(userId, fresh);
      return fresh;
    }
    if (existing.monthKey !== monthKey) {
      existing.monthKey = monthKey;
      existing.agentMonthlyUsed = 0;
      existing.voiceMonthlyMinutesUsed = 0;
      existing.deepResearchMonthlyUsed = 0;
      existing.forYouMonthlyUsed = 0;
    }
    if (existing.dateKey !== dateKey) {
      existing.dateKey = dateKey;
      existing.agentDailyUsed = 0;
      existing.voiceDailyMinutesUsed = 0;
      existing.forYouDailyUsed = 0;
    }
    return existing;
  }

  private static getActiveBoostGrants(userId: string, nowMs = Date.now()): BoostGrantRecord[] {
    this.ensureDiskLoaded();
    const grants = (this.boostsByUser.get(userId) || []).filter(
      (g) =>
        g.expiresAtMs > nowMs &&
        (g.voiceMinutesRemaining > 0 ||
          g.researchRemaining > 0 ||
          g.deepResearchRemaining > 0 ||
          g.forYouRemaining > 0)
    );
    grants.sort((a, b) => a.expiresAtMs - b.expiresAtMs);
    this.boostsByUser.set(userId, grants);
    return grants;
  }

  private static getBoostWalletBalance(userId: string, nowMs = Date.now()): BoostWalletBalance {
    const grants = this.getActiveBoostGrants(userId, nowMs);
    if (grants.length === 0) {
      return {
        voiceMinutesRemaining: 0,
        researchRemaining: 0,
        deepResearchRemaining: 0,
        forYouRemaining: 0,
        expiresAtMs: null,
      };
    }
    return {
      voiceMinutesRemaining: grants.reduce((s, g) => s + g.voiceMinutesRemaining, 0),
      researchRemaining: grants.reduce((s, g) => s + g.researchRemaining, 0),
      deepResearchRemaining: grants.reduce((s, g) => s + g.deepResearchRemaining, 0),
      forYouRemaining: grants.reduce((s, g) => s + g.forYouRemaining, 0),
      expiresAtMs: grants[0]?.expiresAtMs ?? null,
    };
  }

  private static tryConsumeBoostCredit(
    userId: string,
    kind: AiFeatureKind,
    amount = 1,
    consume = true
  ): boolean {
    const grants = this.getActiveBoostGrants(userId);
    const field: keyof Pick<
      BoostGrantRecord,
      'voiceMinutesRemaining' | 'researchRemaining' | 'deepResearchRemaining' | 'forYouRemaining'
    > =
      kind === 'voice'
        ? 'voiceMinutesRemaining'
        : kind === 'deep_research'
        ? 'deepResearchRemaining'
        : kind === 'for_you'
        ? 'forYouRemaining'
        : 'researchRemaining';

    const availableTotal = grants.reduce((acc, g) => acc + g[field], 0);
    if (availableTotal < amount) return false;
    if (!consume) return true;

    let rem = amount;
    for (const grant of grants) {
      if (rem <= 0) break;
      const take = Math.min(rem, grant[field]);
      if (take > 0) {
        grant[field] -= take;
        rem -= take;
      }
    }
    this.persistToDisk();
    return true;
  }

  public static async getEntitlement(
    userId: string,
    options?: { rawDeviceId?: string | null; autoClaimTrial?: boolean }
  ): Promise<UserEntitlementSnapshot> {
    const cleanId = this.normalizeUserId(userId);
    const play = this.isDurableBilling() ? await activePlaySubscription(cleanId) : null;
    // Keep tier, plan, expiry and renewal strictly about Play for old clients and revenue reporting.
    const paidTier = play?.tier ?? 'FREE';
    const usage = this.isDurableBilling() ? await this.readDurableUsage(cleanId) : this.getUsageBucket(cleanId);
    const boostWallet = this.isDurableBilling()
      ? await readDurableBoostBalance(cleanId)
      : this.getBoostWalletBalance(cleanId);

    const reviewerGrant = this.isDurableBilling() && paidTier !== 'ULTRA'
      ? await activeReviewerGrant(cleanId) : null;

    // 7-Day No-Card Discovery Trial for all new & existing non-subscribed accounts when paywall is active
    const discoveryTrial =
      paidTier === 'FREE' &&
      !reviewerGrant &&
      this.isPaywallEnforced() &&
      !canUseAiWithoutSubscription() &&
      isDiscoveryTrialEnabled()
        ? await resolveOrClaimDiscoveryTrial(cleanId, {
            rawDeviceId: options?.rawDeviceId,
            autoClaim: options?.autoClaimTrial !== false,
          })
        : null;
    const trialActive = validDiscoveryTrial(cleanId, discoveryTrial);

    const effectiveTier: SubscriptionTier = reviewerGrant
      ? 'ULTRA'
      : paidTier !== 'FREE'
      ? paidTier
      : trialActive
      ? 'PRO'
      : 'FREE';

    const limits = trialActive
      ? {
          dailyAgentLimit: DISCOVERY_TRIAL_LIMITS.dailyAgentLimit,
          weeklyAgentLimit: DISCOVERY_TRIAL_LIMITS.weeklyAgentLimit,
          monthlyAgentLimit: DISCOVERY_TRIAL_LIMITS.monthlyAgentLimit,
          dailyVoiceMinutesLimit: DISCOVERY_TRIAL_LIMITS.dailyVoiceMinutesLimit,
          weeklyVoiceMinutesLimit: DISCOVERY_TRIAL_LIMITS.weeklyVoiceMinutesLimit,
          monthlyVoiceMinutesLimit: DISCOVERY_TRIAL_LIMITS.monthlyVoiceMinutesLimit,
          maxContinuousVoiceMinutes: DISCOVERY_TRIAL_LIMITS.maxContinuousVoiceMinutes,
          monthlyDeepResearchLimit: DISCOVERY_TRIAL_LIMITS.monthlyDeepResearchLimit,
          dailyForYouLimit: DISCOVERY_TRIAL_LIMITS.dailyForYouLimit,
          monthlyForYouLimit: DISCOVERY_TRIAL_LIMITS.monthlyForYouLimit,
        }
      : this.resolveLimitsForTier(effectiveTier);

    const trialEndsAtMs = trialActive && discoveryTrial ? discoveryTrial.endsAtMs : null;
    const trialDaysRemaining = trialActive ? trialDaysRemainingFromEnd(trialEndsAtMs) : 0;

    return {
      userId: cleanId,
      reviewerGrant,
      discoveryTrial: trialActive ? discoveryTrial : null,
      effectiveTier,
      paywallEnforced: this.isPaywallEnforced(),
      premiumAiEnabled: isPremiumAiEnabled(),
      aiOpenAccess: canUseAiWithoutSubscription(),
      tier: paidTier,
      hasProAccess: effectiveTier === 'PRO' || effectiveTier === 'ULTRA',
      hasUltraAccess: effectiveTier === 'ULTRA',
      isTrial: trialActive,
      planId: play?.product ?? null,
      billingSource: play ? 'google_play' : trialActive ? 'discovery_trial' : 'none',
      playPurchasesEnabled: arePlayPurchasesEnabled() && playConfigured(),
      trialEndsAtMs,
      currentPeriodEndMs: play?.expiry ?? trialEndsAtMs,
      trialDaysRemaining,
      autoRenewing: play?.renew ?? false,
      verificationMode: play
        ? 'google_play_v2_verified'
        : trialActive
        ? 'discovery_trial_verified'
        : 'none',
      dailyAgentLimit: limits.dailyAgentLimit,
      dailyAgentUsed: usage.agentDailyUsed,
      dailyAgentRemaining: Math.max(0, limits.dailyAgentLimit - usage.agentDailyUsed),
      weeklyAgentLimit: limits.weeklyAgentLimit,
      weeklyAgentUsed: usage.agentWeeklyUsed ?? usage.agentDailyUsed,
      monthlyAgentLimit: limits.monthlyAgentLimit,
      monthlyAgentUsed: usage.agentMonthlyUsed,
      dailyVoiceMinutesLimit: limits.dailyVoiceMinutesLimit,
      dailyVoiceMinutesUsed: usage.voiceDailyMinutesUsed,
      dailyVoiceSecondsUsed: usage.voiceDailySecondsUsed ?? usage.voiceDailyMinutesUsed * 60,
      weeklyVoiceMinutesLimit: limits.weeklyVoiceMinutesLimit,
      weeklyVoiceMinutesUsed: usage.voiceWeeklyMinutesUsed ?? usage.voiceDailyMinutesUsed,
      weeklyVoiceSecondsUsed: usage.voiceWeeklySecondsUsed ?? (usage.voiceWeeklyMinutesUsed ?? usage.voiceDailyMinutesUsed) * 60,
      monthlyVoiceMinutesLimit: limits.monthlyVoiceMinutesLimit,
      monthlyVoiceMinutesUsed: usage.voiceMonthlyMinutesUsed,
      monthlyVoiceSecondsUsed: usage.voiceMonthlySecondsUsed ?? usage.voiceMonthlyMinutesUsed * 60,
      maxContinuousVoiceMinutes: limits.maxContinuousVoiceMinutes,
      monthlyDeepResearchLimit: limits.monthlyDeepResearchLimit,
      monthlyDeepResearchUsed: usage.deepResearchMonthlyUsed,
      dailyForYouRefreshLimit: limits.dailyForYouLimit,
      dailyForYouRefreshesUsed: usage.forYouDailyUsed,
      monthlyForYouLimit: limits.monthlyForYouLimit,
      monthlyForYouUsed: usage.forYouMonthlyUsed,
      boostWallet,
      freeForYouDailyPicks: trialActive ? DISCOVERY_TRIAL_LIMITS.songsPerDailyDrop : 0,
      usdToKesRate: USD_TO_KES_RATE,
      updatedAtMs: play?.checked ?? Date.now(),
    };
  }

  public static async checkAndConsumeAiQuota(
    userId: string,
    feature: AiFeatureKind,
    options?: { consume?: boolean; units?: number }
  ): Promise<QuotaCheckResult> {
    const cleanId = this.normalizeUserId(userId);
    const ent = await this.getEntitlement(cleanId);
    const units = Math.max(1, options?.units ?? 1);
    const shouldConsume = options?.consume !== false;

    if (canUseAiWithoutSubscription() || !ent.paywallEnforced) {
      return { allowed: true, consumedFrom: 'plan_allowance', entitlement: ent };
    }

    if (!ent.hasProAccess) {
      return {
        allowed: false,
        entitlement: ent,
        code: 'PRO_TRIAL_REQUIRED',
        message:
          feature === 'agent' || feature === 'deep_research'
            ? 'Upgrade to TuneMind Pro or Ultra to unlock AI Music Research.'
            : feature === 'voice'
            ? 'Upgrade to TuneMind Pro or Ultra to unlock the Voice Music Companion.'
            : 'For You daily curation is included with TuneMind Pro and Ultra.',
      };
    }

    if (this.isDurableBilling()) {
      const db = getSupabaseAdminClient();
      if (!db) throw new Error('AI quota storage is unavailable');
      const [daily, weekly, monthly] = feature === 'agent'
        ? [ent.dailyAgentLimit, ent.weeklyAgentLimit, ent.monthlyAgentLimit]
        : feature === 'voice_sec'
        ? [ent.dailyVoiceMinutesLimit * 60, ent.weeklyVoiceMinutesLimit * 60, ent.monthlyVoiceMinutesLimit * 60]
        : feature === 'voice'
        ? [ent.dailyVoiceMinutesLimit, ent.weeklyVoiceMinutesLimit, ent.monthlyVoiceMinutesLimit]
        : feature === 'for_you' ? [ent.dailyForYouRefreshLimit, ent.monthlyForYouLimit, ent.monthlyForYouLimit]
        : [ent.monthlyDeepResearchLimit, ent.monthlyDeepResearchLimit, ent.monthlyDeepResearchLimit];

      let allowedByPlan = false;
      const review = ent.reviewerGrant;
      if (review && !validReviewerGrant(cleanId, review)) throw new Error('Reviewer access expired');
      const paced = await db.rpc(review ? 'consume_reviewer_ai_usage' : 'consume_subscription_ai_usage_paced', {
        ...(review ? { p_grant: review.id } : {}),
        p_user: cleanId, p_feature: feature, p_units: units, p_daily: daily,
        p_weekly: weekly, p_monthly: monthly, p_consume: shouldConsume,
      });
      if (!paced.error) {
        allowedByPlan = paced.data === true;
      } else {
        if (review) throw new Error('Reviewer usage verification unavailable');
        // Safe fallback if migration 014 has not been applied yet
        const legacyFeature = feature === 'voice_sec' ? 'voice' : feature;
        const legacyUnits = feature === 'voice_sec' ? Math.max(1, Math.round(units / 60)) : units;
        const legacyDaily = feature === 'voice_sec' ? ent.dailyVoiceMinutesLimit : daily;
        const legacyMonthly = feature === 'voice_sec' ? ent.monthlyVoiceMinutesLimit : monthly;
        const legacyRpc = await db.rpc('consume_subscription_ai_usage', {
          p_user: cleanId, p_feature: legacyFeature, p_units: legacyUnits, p_daily: legacyDaily,
          p_monthly: legacyMonthly, p_consume: shouldConsume,
        });
        if (legacyRpc.error) throw new Error('AI quota storage is unavailable');
        allowedByPlan = legacyRpc.data === true;
      }

      if (allowedByPlan) {
        return {
          allowed: true,
          consumedFrom: 'plan_allowance',
          entitlement: shouldConsume ? await this.getEntitlement(cleanId) : ent,
        };
      }

      if (!review && (feature === 'voice' || feature === 'voice_sec' || feature === 'agent')) {
        const boost = await db.rpc('consume_play_boost_usage', {
          p_user: cleanId, p_feature: feature, p_units: units, p_consume: shouldConsume,
        });
        if (!boost.error && boost.data === true) {
          return {
            allowed: true,
            consumedFrom: 'boost_wallet',
            entitlement: shouldConsume ? await this.getEntitlement(cleanId) : ent,
          };
        }
      }

      return {
        allowed: false,
        entitlement: ent,
        code: 'PRO_FAIR_USE_REACHED',
        message: ent.isTrial
          ? feature === 'voice' || feature === 'voice_sec'
            ? `You've used today's Free Trial Voice allowance (${ent.dailyVoiceMinutesLimit} min/day · ${ent.weeklyVoiceMinutesLimit} min across ${DISCOVERY_TRIAL_DAYS} days). Resets tomorrow, or subscribe to TuneMind Pro/Ultra to keep going right now.`
            : feature === 'for_you'
            ? `You've already unlocked today's 17 For You songs! Your next fresh 17-song drop arrives tomorrow.`
            : `You've used today's Free Trial Chat & Lyrics allowance (${ent.dailyAgentLimit}/day · ${ent.weeklyAgentLimit} across ${DISCOVERY_TRIAL_DAYS} days). Resets tomorrow, or subscribe to TuneMind Pro/Ultra to keep going.`
          : 'You reached your current AI allowance. Upgrade to Ultra, add a Boost Pack, or wait for your next reset.',
      };
    }
    const usage = this.getUsageBucket(cleanId);

    if (feature === 'agent') {
      const withinPlan =
        usage.agentDailyUsed + units <= ent.dailyAgentLimit &&
        usage.agentMonthlyUsed + units <= ent.monthlyAgentLimit;
      if (withinPlan) {
        if (shouldConsume) {
          usage.agentDailyUsed += units;
          usage.agentMonthlyUsed += units;
        }
        return { allowed: true, consumedFrom: 'plan_allowance', entitlement: await this.getEntitlement(cleanId) };
      }
      if (this.tryConsumeBoostCredit(cleanId, 'agent', units, shouldConsume)) {
        return { allowed: true, consumedFrom: 'boost_wallet', entitlement: await this.getEntitlement(cleanId) };
      }
      return {
        allowed: false,
        entitlement: ent,
        code: 'PRO_FAIR_USE_REACHED',
        message: 'You reached your Music Research allowance. Try again after it resets.',
      };
    }

    if (feature === 'deep_research') {
      if (usage.deepResearchMonthlyUsed + units <= ent.monthlyDeepResearchLimit) {
        if (shouldConsume) {
          usage.deepResearchMonthlyUsed += units;
        }
        return { allowed: true, consumedFrom: 'plan_allowance', entitlement: await this.getEntitlement(cleanId) };
      }
      if (this.tryConsumeBoostCredit(cleanId, 'deep_research', units, shouldConsume)) {
        return { allowed: true, consumedFrom: 'boost_wallet', entitlement: await this.getEntitlement(cleanId) };
      }
      return {
        allowed: false,
        entitlement: ent,
        code: 'PRO_FAIR_USE_REACHED',
        message: 'You reached your Deep Research allowance for this month.',
      };
    }

    if (feature === 'voice') {
      const withinVoice =
        usage.voiceDailyMinutesUsed + units <= ent.dailyVoiceMinutesLimit &&
        usage.voiceMonthlyMinutesUsed + units <= ent.monthlyVoiceMinutesLimit;
      if (withinVoice) {
        if (shouldConsume) {
          usage.voiceDailyMinutesUsed += units;
          usage.voiceMonthlyMinutesUsed += units;
        }
        return { allowed: true, consumedFrom: 'plan_allowance', entitlement: await this.getEntitlement(cleanId) };
      }
      if (this.tryConsumeBoostCredit(cleanId, 'voice', units, shouldConsume)) {
        return { allowed: true, consumedFrom: 'boost_wallet', entitlement: await this.getEntitlement(cleanId) };
      }
      return {
        allowed: false,
        entitlement: ent,
        code: 'PRO_FAIR_USE_REACHED',
        message: 'You reached your Voice allowance. Try again after it resets.',
      };
    }

    // feature === 'for_you'
    const withinForYou =
      usage.forYouDailyUsed + units <= ent.dailyForYouRefreshLimit &&
      usage.forYouMonthlyUsed + units <= ent.monthlyForYouLimit;
    if (withinForYou) {
      if (shouldConsume) {
        usage.forYouDailyUsed += units;
        usage.forYouMonthlyUsed += units;
      }
      return { allowed: true, consumedFrom: 'plan_allowance', entitlement: await this.getEntitlement(cleanId) };
    }
    if (this.tryConsumeBoostCredit(cleanId, 'for_you', units, shouldConsume)) {
      return { allowed: true, consumedFrom: 'boost_wallet', entitlement: await this.getEntitlement(cleanId) };
    }
    return {
      allowed: false,
      entitlement: ent,
      code: 'PRO_FAIR_USE_REACHED',
      message: 'You reached your For You allowance. Try again after it resets.',
    };
  }

  private static isDurableBilling(): boolean {
    return process.env.NODE_ENV === 'production' || process.env.TUNEMIND_DURABLE_BILLING === 'true';
  }

  private static currentUtcWeekStartKey(): string {
    const now = new Date();
    const utcDay = now.getUTCDay(); // 0 = Sun, 1 = Mon, ...
    const diffToMonday = utcDay === 0 ? 6 : utcDay - 1;
    const monday = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() - diffToMonday));
    return monday.toISOString().slice(0, 10);
  }

  private static async readDurableUsage(userId: string): Promise<UsageBucket> {
    const db = getSupabaseAdminClient();
    if (!db) throw new Error('AI usage storage unavailable');
    const today = this.todayUtcDateKey();
    const weekStart = this.currentUtcWeekStartKey();
    const monthStart = this.currentUtcMonthKey() + '-01';
    const scanStart = weekStart < monthStart ? weekStart : monthStart;
    const { data, error } = await db.from('subscription_ai_usage').select('usage_date,feature,units')
      .eq('user_id', userId).gte('usage_date', scanStart).lte('usage_date', today);
    if (error) throw new Error('AI usage storage unavailable');
    const total = (feature: AiFeatureKind, scope: 'day' | 'week' | 'month') => data
      .filter(row => {
        if (row.feature !== feature) return false;
        if (scope === 'day') return row.usage_date === today;
        if (scope === 'week') return row.usage_date >= weekStart;
        return row.usage_date >= monthStart;
      })
      .reduce((sum, row) => sum + row.units, 0);
    const voiceSec = (scope: 'day' | 'week' | 'month') =>
      total('voice_sec', scope) + total('voice', scope) * 60;
    const vDaySec = voiceSec('day');
    const vWeekSec = voiceSec('week');
    const vMonthSec = voiceSec('month');
    return {
      dateKey: today,
      monthKey: this.currentUtcMonthKey(),
      agentDailyUsed: total('agent', 'day'),
      agentWeeklyUsed: total('agent', 'week'),
      agentMonthlyUsed: total('agent', 'month'),
      voiceDailyMinutesUsed: Math.floor(vDaySec / 60),
      voiceDailySecondsUsed: vDaySec,
      voiceWeeklyMinutesUsed: Math.floor(vWeekSec / 60),
      voiceWeeklySecondsUsed: vWeekSec,
      voiceMonthlyMinutesUsed: Math.floor(vMonthSec / 60),
      voiceMonthlySecondsUsed: vMonthSec,
      deepResearchMonthlyUsed: total('deep_research', 'month'),
      forYouDailyUsed: total('for_you', 'day'),
      forYouMonthlyUsed: total('for_you', 'month'),
    };
  }
}
