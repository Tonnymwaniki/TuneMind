import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import { getLiveSupabaseClient, getSupabaseAdminClient } from '../../config/supabase';
import { arePlayPurchasesEnabled, canUseAiWithoutSubscription, isPremiumAiEnabled } from '../../config/premiumLaunch';
import { readWebsiteAllowance } from './LegacyWebsiteAllowance';
import {
  activePlaySubscription, PLAY_BOOST_PACKS, PLAY_PLANS, playConfigured, readDurableBoostBalance,
} from './GooglePlaySubscriptions';

export type SubscriptionTier = 'FREE' | 'PRO' | 'ULTRA';
export type SubscriptionPlanId = keyof typeof PLAY_PLANS
  | 'tunemind_pro_monthly'
  | 'tunemind_pro_annual'
  | 'tunemind_ultra_monthly'
  | 'tunemind_ultra_annual';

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
    if (!Number.isFinite(activeEnd) || activeEnd <= nowMs ||
        rec.verificationMode === 'play_token_recorded_pending_service_account') {
      return 'FREE';
    }
    if (rec.tier === 'ULTRA' || rec.planId?.startsWith('tunemind_ultra_')) return 'ULTRA';
    return 'PRO';
  }

  public static async getEntitlement(userId: string): Promise<UserEntitlementSnapshot> {
    const cleanId = this.normalizeUserId(userId);
    const legacy = await this.loadSubscriptionRecord(cleanId);
    const play = this.isDurableBilling() ? await activePlaySubscription(cleanId) : null;
    const rec: StoredSubscriptionRecord = play ? {
      ...legacy, tier: play.tier, planId: play.product, billingSource: 'google_play',
      currentPeriodEndMs: play.expiry, autoRenewing: play.renew,
      verificationMode: 'google_play_v2_verified', updatedAtMs: play.checked,
    } : legacy;
    const playTier = this.evaluateEffectiveTier(rec);
    const website = await this.activeWebsiteSubscription(cleanId);
    const useWebsite = website && (playTier === 'FREE' || (playTier === 'PRO' && website.tier === 'ULTRA'));
    const effectiveTier = useWebsite ? website.tier : playTier;
    const limits = useWebsite
      ? {
          ...website.allowance,
          weeklyAgentLimit: website.allowance.monthlyAgentLimit,
          weeklyVoiceMinutesLimit: website.allowance.monthlyVoiceMinutesLimit,
        }
      : this.resolveLimitsForTier(effectiveTier);
    const usage = this.isDurableBilling() ? await this.readDurableUsage(cleanId) : this.getUsageBucket(cleanId);
    const boostWallet = this.isDurableBilling()
      ? await readDurableBoostBalance(cleanId)
      : this.getBoostWalletBalance(cleanId);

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
      playPurchasesEnabled: arePlayPurchasesEnabled() && playConfigured(),
      trialEndsAtMs: null,
      currentPeriodEndMs: useWebsite ? website.expiry : effectiveTier === 'FREE' ? null : rec.currentPeriodEndMs,
      trialDaysRemaining: 0,
      autoRenewing: !useWebsite && effectiveTier !== 'FREE' && rec.autoRenewing,
      verificationMode: useWebsite ? 'payhero_verified' : rec.verificationMode,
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
      const paced = await db.rpc('consume_subscription_ai_usage_paced', {
        p_user: cleanId, p_feature: feature, p_units: units, p_daily: daily,
        p_weekly: weekly, p_monthly: monthly, p_consume: shouldConsume,
      });
      if (!paced.error) {
        allowedByPlan = paced.data === true;
      } else {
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

      if (feature === 'voice' || feature === 'voice_sec' || feature === 'agent') {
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
        message: 'You reached your current AI allowance. Upgrade to Ultra, add a Boost Pack, or wait for your next reset.',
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
