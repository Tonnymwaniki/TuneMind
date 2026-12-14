import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import { getLiveSupabaseClient, getSupabaseAdminClient } from '../../config/supabase';
import { arePlayPurchasesEnabled, canUseAiWithoutSubscription, isPremiumAiEnabled } from '../../config/premiumLaunch';
import { readWebsiteAllowance } from './WebsitePlans';

export type SubscriptionTier = 'FREE' | 'PRO' | 'ULTRA';
export type SubscriptionPlanId =
  | 'tunemind_pro_monthly'
  | 'tunemind_pro_annual'
  | 'tunemind_ultra_monthly'
  | 'tunemind_ultra_annual';

export type TopUpPackId =
  | 'tunemind_boost_voice_25'
  | 'tunemind_boost_research_pack'
  | 'tunemind_boost_ai_all_in';

export type AiFeatureKind = 'agent' | 'for_you' | 'voice' | 'deep_research';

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
  userId: string;
  paywallEnforced: boolean;
  premiumAiEnabled: boolean;
  aiOpenAccess?: boolean;
  tier: SubscriptionTier;
  hasProAccess: boolean;
  hasUltraAccess: boolean;
  isTrial: boolean;
  planId: SubscriptionPlanId | null;
  billingSource: 'google_play' | 'payhero' | 'none';
  playPurchasesEnabled: boolean;
  trialEndsAtMs: number | null;
  currentPeriodEndMs: number | null;
  trialDaysRemaining: number;
  autoRenewing: boolean;
  verificationMode: string;
  dailyAgentLimit: number;
  dailyAgentUsed: number;
  dailyAgentRemaining: number;
  monthlyAgentLimit: number;
  monthlyAgentUsed: number;
  dailyVoiceMinutesLimit: number;
  dailyVoiceMinutesUsed: number;
  monthlyVoiceMinutesLimit: number;
  monthlyVoiceMinutesUsed: number;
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

interface StoredSubscriptionRecord {
  userId: string;
  tier: SubscriptionTier;
  planId: SubscriptionPlanId | null;
  billingSource: 'google_play' | 'none';
  currentPeriodEndMs: number | null;
  autoRenewing: boolean;
  purchaseTokenHash: string | null;
  verificationMode: string;
  updatedAtMs: number;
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
  agentMonthlyUsed: number;
  voiceDailyMinutesUsed: number;
  voiceMonthlyMinutesUsed: number;
  deepResearchMonthlyUsed: number;
  forYouDailyUsed: number;
  forYouMonthlyUsed: number;
}

const PACKAGE_NAME = 'com.tunemind.app';
const DAY_MS = 24 * 60 * 60 * 1000;
export const USD_TO_KES_RATE = 130.15;

export const TUNEMIND_BILLING_PLANS: BillingPlanOffer[] = [
  {
    planId: 'tunemind_pro_annual',
    tier: 'PRO',
    title: 'TuneMind Pro Yearly',
    billingPeriod: 'YEARLY',
    trialDays: 0,
    isRecommended: true,
    priceUsd: 49.99,
    priceKes: 6506,
    globalPriceUsd: '$49.99 / year',
    eastAfricaPriceKes: 'KSh 6,506 / year',
    savingsBadge: 'Save 17% · Most Popular',
    description: 'Full Gemini AI Voice, Research Chat & 15 Daily For You drops. Billed yearly via Google Play.',
    dailyVoiceMinutes: 8,
    monthlyVoiceMinutes: 45,
    maxContinuousVoiceMinutes: 6,
    dailyResearchRequests: 12,
    monthlyResearchRequests: 120,
    monthlyDeepResearchRequests: 8,
    dailyForYouRequests: 2,
    monthlyForYouRequests: 35,
  },
  {
    planId: 'tunemind_pro_monthly',
    tier: 'PRO',
    title: 'TuneMind Pro Monthly',
    billingPeriod: 'MONTHLY',
    trialDays: 0,
    isRecommended: false,
    priceUsd: 4.99,
    priceKes: 399,
    globalPriceUsd: '$4.99 / month',
    eastAfricaPriceKes: 'KSh 399 / month',
    savingsBadge: 'Essential AI',
    description: 'Full Gemini AI Voice, Research Chat & Daily For You drops. Cancel anytime in Google Play.',
    dailyVoiceMinutes: 5,
    monthlyVoiceMinutes: 25,
    maxContinuousVoiceMinutes: 5,
    dailyResearchRequests: 5,
    monthlyResearchRequests: 60,
    monthlyDeepResearchRequests: 3,
    dailyForYouRequests: 1,
    monthlyForYouRequests: 30,
  },
  {
    planId: 'tunemind_ultra_annual',
    tier: 'ULTRA',
    title: 'TuneMind Ultra Yearly',
    billingPeriod: 'YEARLY',
    trialDays: 0,
    isRecommended: false,
    priceUsd: 149.99,
    priceKes: 19521,
    globalPriceUsd: '$149.99 / year',
    eastAfricaPriceKes: 'KSh 19,521 / year',
    savingsBadge: 'Save 17% · Power AI',
    description: '3x larger monthly Voice, Research & Deep Research allowances. Billed yearly via Google Play.',
    dailyVoiceMinutes: 20,
    monthlyVoiceMinutes: 140,
    maxContinuousVoiceMinutes: 12,
    dailyResearchRequests: 35,
    monthlyResearchRequests: 350,
    monthlyDeepResearchRequests: 30,
    dailyForYouRequests: 4,
    monthlyForYouRequests: 60,
  },
  {
    planId: 'tunemind_ultra_monthly',
    tier: 'ULTRA',
    title: 'TuneMind Ultra Monthly',
    billingPeriod: 'MONTHLY',
    trialDays: 0,
    isRecommended: false,
    priceUsd: 14.99,
    priceKes: 1299,
    globalPriceUsd: '$14.99 / month',
    eastAfricaPriceKes: 'KSh 1,299 / month',
    savingsBadge: 'Power Capacity',
    description: '90 Voice min/mo, 200 Research queries & 15 Deep Research sessions. Cancel anytime.',
    dailyVoiceMinutes: 15,
    monthlyVoiceMinutes: 90,
    maxContinuousVoiceMinutes: 10,
    dailyResearchRequests: 20,
    monthlyResearchRequests: 200,
    monthlyDeepResearchRequests: 15,
    dailyForYouRequests: 2,
    monthlyForYouRequests: 60,
  },
];

export const TUNEMIND_TOPUP_PACKS: TopUpPackOffer[] = [
  {
    packId: 'tunemind_boost_voice_25',
    title: 'Voice Boost +25 Min',
    subtitle: 'Instant +25 Live Voice minutes when you hit your daily or monthly limit.',
    priceUsd: 1.99,
    priceKes: 259,
    globalPriceUsd: '$1.99',
    eastAfricaPriceKes: 'KSh 259',
    voiceMinutes: 25,
    researchRequests: 0,
    deepResearchRequests: 0,
    forYouRequests: 0,
    expiryDays: 90,
    badge: 'Fast Top-Up',
  },
  {
    packId: 'tunemind_boost_research_pack',
    title: 'Research Boost +40 / +5',
    subtitle: '+40 Standard Chat & +5 Deep Research queries for heavy discovery days.',
    priceUsd: 1.99,
    priceKes: 259,
    globalPriceUsd: '$1.99',
    eastAfricaPriceKes: 'KSh 259',
    voiceMinutes: 0,
    researchRequests: 40,
    deepResearchRequests: 5,
    forYouRequests: 0,
    expiryDays: 90,
    badge: 'Deep Dive',
  },
  {
    packId: 'tunemind_boost_ai_all_in',
    title: 'All-In AI Boost',
    subtitle: '+30 Voice min, +50 Std Research, +6 Deep Research & +15 For You drops.',
    priceUsd: 3.99,
    priceKes: 519,
    globalPriceUsd: '$3.99',
    eastAfricaPriceKes: 'KSh 519',
    voiceMinutes: 30,
    researchRequests: 50,
    deepResearchRequests: 6,
    forYouRequests: 15,
    expiryDays: 90,
    badge: 'Best Bundle',
  },
];

function isSubscriptionPlanId(productId: string): productId is SubscriptionPlanId {
  return TUNEMIND_BILLING_PLANS.some((p) => p.planId === productId);
}

function isTopUpPackId(productId: string): productId is TopUpPackId {
  return TUNEMIND_TOPUP_PACKS.some((p) => p.packId === productId);
}

export class SubscriptionEntitlementStore {
  private static subsByUser = new Map<string, StoredSubscriptionRecord>();
  private static usageByUser = new Map<string, UsageBucket>();
  private static boostsByUser = new Map<string, BoostGrantRecord[]>();
  private static claimedBoostTokens = new Set<string>();
  private static tokenHashToUser = new Map<string, string>();
  private static diskLoaded = false;

  private static getStoreFilePath(): string {
    return path.resolve(process.cwd(), 'data', 'billing_entitlements.json');
  }

  private static ensureDiskLoaded(): void {
    if (this.diskLoaded) return;
    this.diskLoaded = true;
    try {
      const file = this.getStoreFilePath();
      if (!fs.existsSync(file)) return;
      const parsed = JSON.parse(fs.readFileSync(file, 'utf8'));
      if (Array.isArray(parsed?.subscriptions)) {
        for (const row of parsed.subscriptions) {
          if (row && typeof row.userId === 'string') {
            this.subsByUser.set(row.userId, row);
            if (row.purchaseTokenHash) {
              this.tokenHashToUser.set(String(row.purchaseTokenHash), row.userId);
            }
          }
        }
      }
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
        subscriptions: Array.from(this.subsByUser.values()).slice(-2000),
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
          monthlyAgentLimit: 350,
          dailyVoiceMinutesLimit: 20,
          monthlyVoiceMinutesLimit: 140,
          maxContinuousVoiceMinutes: 12,
          monthlyDeepResearchLimit: 30,
          dailyForYouLimit: 4,
          monthlyForYouLimit: 60,
        };
      case 'PRO':
        return {
          dailyAgentLimit: 12,
          monthlyAgentLimit: 120,
          dailyVoiceMinutesLimit: 8,
          monthlyVoiceMinutesLimit: 45,
          maxContinuousVoiceMinutes: 6,
          monthlyDeepResearchLimit: 8,
          dailyForYouLimit: 2,
          monthlyForYouLimit: 35,
        };
      default:
        return {
          dailyAgentLimit: 0,
          monthlyAgentLimit: 0,
          dailyVoiceMinutesLimit: 0,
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

  private static async loadSubscriptionRecord(userId: string): Promise<StoredSubscriptionRecord> {
    this.ensureDiskLoaded();
    const cleanId = this.normalizeUserId(userId);

    const sb = getLiveSupabaseClient();
    if (sb) {
      try {
        const { data, error } = await sb
          .from('user_subscriptions')
          .select('*')
          .eq('user_id', cleanId)
          .maybeSingle();

        if (!error && data) {
          const rawTier = String(data.tier || 'FREE').toUpperCase();
          const normalizedTier: SubscriptionTier =
            rawTier === 'ULTRA' ? 'ULTRA' : rawTier === 'PRO' || rawTier === 'TRIAL' ? 'PRO' : 'FREE';
          const rec: StoredSubscriptionRecord = {
            userId: cleanId,
            tier: normalizedTier,
            planId: (data.plan_id as SubscriptionPlanId | null) || null,
            billingSource: (data.billing_source as 'google_play' | 'none') || 'none',
            currentPeriodEndMs: data.current_period_end ? new Date(data.current_period_end).getTime() : null,
            autoRenewing: Boolean(data.auto_renewing),
            purchaseTokenHash: data.purchase_token_hash ? String(data.purchase_token_hash) : null,
            verificationMode: String(data.verification_mode || 'supabase'),
            updatedAtMs: data.updated_at ? new Date(data.updated_at).getTime() : Date.now(),
          };
          this.subsByUser.set(cleanId, rec);
          if (rec.purchaseTokenHash) {
            this.tokenHashToUser.set(rec.purchaseTokenHash, cleanId);
          }
          return rec;
        }
      } catch {
        // Fallback to local memory/disk store
      }
    }

    const mem = this.subsByUser.get(cleanId);
    if (mem) return mem;

    return {
      userId: cleanId,
      tier: 'FREE',
      planId: null,
      billingSource: 'none',
      currentPeriodEndMs: null,
      autoRenewing: false,
      purchaseTokenHash: null,
      verificationMode: 'default_free',
      updatedAtMs: Date.now(),
    };
  }

  private static async saveSubscriptionRecord(rec: StoredSubscriptionRecord): Promise<void> {
    this.ensureDiskLoaded();
    this.subsByUser.set(rec.userId, rec);
    if (rec.purchaseTokenHash) {
      this.tokenHashToUser.set(rec.purchaseTokenHash, rec.userId);
    }
    this.persistToDisk();

    const sb = getLiveSupabaseClient();
    if (sb) {
      try {
        await sb.from('user_subscriptions').upsert(
          {
            user_id: rec.userId,
            tier: rec.tier,
            plan_id: rec.planId,
            billing_source: rec.billingSource,
            trial_started_at: null,
            trial_ends_at: null,
            current_period_end: rec.currentPeriodEndMs ? new Date(rec.currentPeriodEndMs).toISOString() : null,
            auto_renewing: rec.autoRenewing,
            purchase_token_hash: rec.purchaseTokenHash,
            verification_mode: rec.verificationMode,
            updated_at: new Date(rec.updatedAtMs).toISOString(),
          },
          { onConflict: 'user_id' }
        );
      } catch {
        // Safe fallback if SQL migration hasn't run yet
      }
    }
  }

  private static evaluateEffectiveTier(rec: StoredSubscriptionRecord, nowMs = Date.now()): SubscriptionTier {
    if (rec.tier === 'FREE') return 'FREE';
    const activeEnd = rec.currentPeriodEndMs ?? 0;
    if (activeEnd > 0 && nowMs > activeEnd) {
      return 'FREE';
    }
    if (rec.tier === 'ULTRA' || rec.planId?.startsWith('tunemind_ultra_')) return 'ULTRA';
    return 'PRO';
  }

  public static async getEntitlement(userId: string): Promise<UserEntitlementSnapshot> {
    const cleanId = this.normalizeUserId(userId);
    const rec = await this.loadSubscriptionRecord(cleanId);
    const playTier = this.evaluateEffectiveTier(rec);
    const website = await this.activeWebsiteSubscription(cleanId);
    const useWebsite = website && (playTier === 'FREE' || (playTier === 'PRO' && website.tier === 'ULTRA'));
    const effectiveTier = useWebsite ? website.tier : playTier;
    const limits = useWebsite ? website.allowance : this.resolveLimitsForTier(effectiveTier);
    const usage = this.getUsageBucket(cleanId);
    const boostWallet = this.getBoostWalletBalance(cleanId);

    return {
      userId: cleanId,
      paywallEnforced: this.isPaywallEnforced(),
      premiumAiEnabled: isPremiumAiEnabled(),
      aiOpenAccess: canUseAiWithoutSubscription(),
      tier: effectiveTier,
      hasProAccess: effectiveTier === 'PRO' || effectiveTier === 'ULTRA',
      hasUltraAccess: effectiveTier === 'ULTRA',
      isTrial: false,
      planId: useWebsite ? (website.tier === 'PRO' ? 'tunemind_pro_monthly' : 'tunemind_ultra_monthly') : effectiveTier === 'FREE' ? null : rec.planId,
      billingSource: useWebsite ? 'payhero' : effectiveTier === 'FREE' ? 'none' : rec.billingSource,
      playPurchasesEnabled: arePlayPurchasesEnabled(),
      trialEndsAtMs: null,
      currentPeriodEndMs: useWebsite ? website.expiry : effectiveTier === 'FREE' ? null : rec.currentPeriodEndMs,
      trialDaysRemaining: 0,
      autoRenewing: !useWebsite && effectiveTier !== 'FREE' && rec.autoRenewing,
      verificationMode: useWebsite ? 'payhero_verified' : rec.verificationMode,
      dailyAgentLimit: limits.dailyAgentLimit,
      dailyAgentUsed: usage.agentDailyUsed,
      dailyAgentRemaining: Math.max(0, limits.dailyAgentLimit - usage.agentDailyUsed),
      monthlyAgentLimit: limits.monthlyAgentLimit,
      monthlyAgentUsed: usage.agentMonthlyUsed,
      dailyVoiceMinutesLimit: limits.dailyVoiceMinutesLimit,
      dailyVoiceMinutesUsed: usage.voiceDailyMinutesUsed,
      monthlyVoiceMinutesLimit: limits.monthlyVoiceMinutesLimit,
      monthlyVoiceMinutesUsed: usage.voiceMonthlyMinutesUsed,
      maxContinuousVoiceMinutes: limits.maxContinuousVoiceMinutes,
      monthlyDeepResearchLimit: limits.monthlyDeepResearchLimit,
      monthlyDeepResearchUsed: usage.deepResearchMonthlyUsed,
      dailyForYouRefreshLimit: limits.dailyForYouLimit,
      dailyForYouRefreshesUsed: usage.forYouDailyUsed,
      monthlyForYouLimit: limits.monthlyForYouLimit,
      monthlyForYouUsed: usage.forYouMonthlyUsed,
      boostWallet,
      freeForYouDailyPicks: 0,
      usdToKesRate: USD_TO_KES_RATE,
      updatedAtMs: rec.updatedAtMs,
    };
  }

  private static async activeWebsiteSubscription(userId: string) {
    const db = getSupabaseAdminClient();
    if (!db) return null;
    const now = new Date().toISOString();
    try {
      const { data, error } = await db.from('website_subscription_periods').select('tier,expires_at,allowance')
        .eq('user_id', userId).is('revoked_at', null).lte('starts_at', now).gt('expires_at', now)
        .order('expires_at', { ascending: false }).limit(1).maybeSingle();
      if (error || !data || (data.tier !== 'PRO' && data.tier !== 'ULTRA')) return null;
      const allowance = readWebsiteAllowance(data.allowance);
      const expiry = Date.parse(data.expires_at);
      return allowance && expiry > Date.now() ? { tier: data.tier as 'PRO' | 'ULTRA', allowance, expiry } : null;
    } catch {
      return null;
    }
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

  private static async getGooglePlayAccessToken(serviceAccountJsonRaw: string): Promise<string | null> {
    try {
      const creds = JSON.parse(serviceAccountJsonRaw);
      const clientEmail = String(creds?.client_email || '').trim();
      const privateKey = String(creds?.private_key || '').trim();
      if (!clientEmail || !privateKey) return null;

      const nowSec = Math.floor(Date.now() / 1000);
      const headerB64 = Buffer.from(JSON.stringify({ alg: 'RS256', typ: 'JWT' })).toString('base64url');
      const claimB64 = Buffer.from(
        JSON.stringify({
          iss: clientEmail,
          scope: 'https://www.googleapis.com/auth/androidpublisher',
          aud: 'https://oauth2.googleapis.com/token',
          iat: nowSec,
          exp: nowSec + 3600,
        })
      ).toString('base64url');
      const signingInput = `${headerB64}.${claimB64}`;
      const signer = crypto.createSign('RSA-SHA256');
      signer.update(signingInput);
      const sigB64 = signer.sign(privateKey, 'base64url');
      const jwt = `${signingInput}.${sigB64}`;

      const tokenRes = await fetch('https://oauth2.googleapis.com/token', {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({
          grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
          assertion: jwt,
        }),
      });
      if (!tokenRes.ok) return null;
      const body: any = await tokenRes.json();
      return typeof body?.access_token === 'string' ? body.access_token : null;
    } catch {
      return null;
    }
  }

  public static async verifyGooglePlayPurchase(input: VerifyGooglePlayInput): Promise<{
    verified: boolean;
    entitlement: UserEntitlementSnapshot;
    error?: string;
    isConsumableTopUp?: boolean;
  }> {
    const cleanUserId = this.normalizeUserId(input.userId);
    const pkg = (input.packageName || PACKAGE_NAME).trim();
    const productId = String(input.productId || '').trim();
    const purchaseToken = String(input.purchaseToken || '').trim();

    if (pkg !== PACKAGE_NAME) {
      return {
        verified: false,
        entitlement: await this.getEntitlement(cleanUserId),
        error: 'Invalid packageName',
      };
    }
    if (!isSubscriptionPlanId(productId) && !isTopUpPackId(productId)) {
      return {
        verified: false,
        entitlement: await this.getEntitlement(cleanUserId),
        error: 'Unsupported Google Play productId',
      };
    }
    if (purchaseToken.length < 16) {
      return {
        verified: false,
        entitlement: await this.getEntitlement(cleanUserId),
        error: 'Invalid purchaseToken',
      };
    }

    const tokenHash = this.hashToken(purchaseToken);
    const nowMs = Date.now();
    const saRaw = (process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON || '').trim();

    // Handle Top-Up Consumable INAPP Packs
    if (isTopUpPackId(productId)) {
      this.ensureDiskLoaded();
      const pack = TUNEMIND_TOPUP_PACKS.find((p) => p.packId === productId)!;
      if (this.claimedBoostTokens.has(tokenHash)) {
        return {
          verified: true,
          isConsumableTopUp: true,
          entitlement: await this.getEntitlement(cleanUserId),
        };
      }

      if (saRaw.startsWith('{')) {
        const oauthToken = await this.getGooglePlayAccessToken(saRaw);
        if (oauthToken) {
          try {
            const prodUrl = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${encodeURIComponent(
              PACKAGE_NAME
            )}/purchases/products/${encodeURIComponent(productId)}/tokens/${encodeURIComponent(purchaseToken)}`;
            const verifyRes = await fetch(prodUrl, {
              method: 'GET',
              headers: { Authorization: `Bearer ${oauthToken}` },
            });
            if (!verifyRes.ok) {
              return {
                verified: false,
                entitlement: await this.getEntitlement(cleanUserId),
                error: `Google Play top-up verification failed (${verifyRes.status})`,
              };
            }
            const prodInfo: any = await verifyRes.json();
            if (Number(prodInfo?.purchaseState) !== 0) {
              return {
                verified: false,
                entitlement: await this.getEntitlement(cleanUserId),
                error: 'Top-up purchase is pending or canceled',
              };
            }
          } catch (err: any) {
            return {
              verified: false,
              entitlement: await this.getEntitlement(cleanUserId),
              error: err?.message || 'Google Play top-up network verification failed',
            };
          }
        }
      } else if (process.env.NODE_ENV === 'production') {
        return {
          verified: false,
          entitlement: await this.getEntitlement(cleanUserId),
          error: 'Google Play billing verification is not configured on the server.',
        };
      }

      const existing = this.getActiveBoostGrants(cleanUserId, nowMs);
      existing.push({
        tokenHash,
        packId: productId,
        voiceMinutesRemaining: pack.voiceMinutes,
        researchRemaining: pack.researchRequests,
        deepResearchRemaining: pack.deepResearchRequests,
        forYouRemaining: pack.forYouRequests,
        grantedAtMs: nowMs,
        expiresAtMs: nowMs + pack.expiryDays * DAY_MS,
      });
      this.boostsByUser.set(cleanUserId, existing);
      this.claimedBoostTokens.add(tokenHash);
      this.persistToDisk();

      return {
        verified: true,
        isConsumableTopUp: true,
        entitlement: await this.getEntitlement(cleanUserId),
      };
    }

    // Handle Subscription SKUs (PRO or ULTRA, 0-day trial)
    const subProductId = productId as SubscriptionPlanId;
    const planMeta = TUNEMIND_BILLING_PLANS.find((p) => p.planId === subProductId)!;

    if (saRaw.startsWith('{')) {
      const oauthToken = await this.getGooglePlayAccessToken(saRaw);
      if (oauthToken) {
        try {
          const apiUrl = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${encodeURIComponent(
            PACKAGE_NAME
          )}/purchases/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`;
          const verifyRes = await fetch(apiUrl, {
            method: 'GET',
            headers: { Authorization: `Bearer ${oauthToken}` },
          });

          if (!verifyRes.ok) {
            return {
              verified: false,
              entitlement: await this.getEntitlement(cleanUserId),
              error: `Google Play verification failed (${verifyRes.status})`,
            };
          }

          const subInfo: any = await verifyRes.json();
          const state = String(subInfo?.subscriptionState || '');
          const isActiveState =
            state === 'SUBSCRIPTION_STATE_ACTIVE' ||
            state === 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD';

          if (!isActiveState) {
            await this.saveSubscriptionRecord({
              userId: cleanUserId,
              tier: 'FREE',
              planId: null,
              billingSource: 'google_play',
              currentPeriodEndMs: null,
              autoRenewing: false,
              purchaseTokenHash: tokenHash,
              verificationMode: `google_play_${state.toLowerCase()}`,
              updatedAtMs: nowMs,
            });
            return {
              verified: false,
              entitlement: await this.getEntitlement(cleanUserId),
              error: `Subscription not active (${state})`,
            };
          }

          const lineItem = Array.isArray(subInfo?.lineItems) ? subInfo.lineItems[0] : null;
          const expiryIso = lineItem?.expiryTime ? String(lineItem.expiryTime) : null;
          const defaultWindowDays = planMeta.billingPeriod === 'YEARLY' ? 365 : 30;
          const expiryMs = expiryIso ? new Date(expiryIso).getTime() : nowMs + defaultWindowDays * DAY_MS;
          const autoRenew = Boolean(lineItem?.autoRenewingPlan?.autoRenewEnabled);

          await this.saveSubscriptionRecord({
            userId: cleanUserId,
            tier: planMeta.tier,
            planId: subProductId,
            billingSource: 'google_play',
            currentPeriodEndMs: expiryMs,
            autoRenewing: autoRenew,
            purchaseTokenHash: tokenHash,
            verificationMode: 'google_play_v3_verified',
            updatedAtMs: nowMs,
          });

          return {
            verified: true,
            entitlement: await this.getEntitlement(cleanUserId),
          };
        } catch (err: any) {
          return {
            verified: false,
            entitlement: await this.getEntitlement(cleanUserId),
            error: err?.message || 'Google Play network verification failed',
          };
        }
      }
    }

    if (process.env.NODE_ENV === 'production') {
      return {
        verified: false,
        entitlement: await this.getEntitlement(cleanUserId),
        error: 'Google Play billing verification is not configured on the server.',
      };
    }

    // Staging / Non-Production mode: immediately activate PRO or ULTRA (zero free trial)
    const periodMs = (planMeta.billingPeriod === 'YEARLY' ? 365 : 30) * DAY_MS;
    await this.saveSubscriptionRecord({
      userId: cleanUserId,
      tier: planMeta.tier,
      planId: subProductId,
      billingSource: 'google_play',
      currentPeriodEndMs: nowMs + periodMs,
      autoRenewing: true,
      purchaseTokenHash: tokenHash,
      verificationMode: 'play_token_recorded_pending_service_account',
      updatedAtMs: nowMs,
    });

    return {
      verified: true,
      entitlement: await this.getEntitlement(cleanUserId),
    };
  }

  public static async handlePlayRtdnNotification(rawNotification: any): Promise<{
    handled: boolean;
    notificationType?: number;
  }> {
    try {
      const subNotif = rawNotification?.subscriptionNotification;
      if (!subNotif) return { handled: false };
      const notificationType = Number(subNotif.notificationType || 0);
      const purchaseToken = String(subNotif.purchaseToken || '').trim();
      const productId = String(subNotif.subscriptionId || 'tunemind_pro_annual');
      if (!purchaseToken) return { handled: false };

      this.ensureDiskLoaded();
      const tokenHash = this.hashToken(purchaseToken);
      const mappedUserId = this.tokenHashToUser.get(tokenHash);
      if (!mappedUserId) {
        return { handled: false, notificationType };
      }

      // Expired (13), Revoked (12), On Hold (5), Paused (10)
      if ([5, 10, 12, 13].includes(notificationType)) {
        await this.saveSubscriptionRecord({
          userId: mappedUserId,
          tier: 'FREE',
          planId: null,
          billingSource: 'google_play',
          currentPeriodEndMs: null,
          autoRenewing: false,
          purchaseTokenHash: tokenHash,
          verificationMode: `rtdn_revoked_${notificationType}`,
          updatedAtMs: Date.now(),
        });
        return { handled: true, notificationType };
      }

      await this.verifyGooglePlayPurchase({
        userId: mappedUserId,
        productId,
        purchaseToken,
        packageName: PACKAGE_NAME,
      });
      return { handled: true, notificationType };
    } catch {
      return { handled: false };
    }
  }
}
