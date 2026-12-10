/**
 * TuneMind AI Economics, Unit Cost & Subscription Sustainability Simulator.
 *
 * All model rates, request sizes, allowances, pricing, fees, and scaling curves
 * are configurable at runtime — nothing is permanently hardcoded to a single vendor price.
 *
 * Run via CLI:
 *   npx tsx backend/tools/ai-economics-simulator.ts [--json] [--price-multiplier 1.25] [--pro-usd 4.99] [--ultra-usd 14.99]
 */

export interface GeminiRateCard {
  /** Primary reasoning model (e.g. gemini-4-hydrogen) rates in USD per 1M tokens */
  reasoningModelId: string;
  reasoningInputPer1M: number;
  reasoningOutputPer1M: number; // includes thinking/reasoning tokens billed as output
  reasoningCachedInputPer1M: number;
  reasoningCacheStoragePer1MPerHour: number;
  reasoningBatchInputPer1M: number;
  reasoningBatchOutputPer1M: number;

  /** Realtime voice model (e.g. gemini-4-live) rates in USD per 1M tokens */
  liveModelId: string;
  liveTextInputPer1M: number;
  liveTextOutputPer1M: number;
  liveAudioInputPer1M: number;
  liveAudioOutputPer1M: number;
  audioTokensPerSecond: number;

  /** Google Search Grounding (USD per 1,000 search requests after free monthly pool) */
  searchGroundingFreeRequestsPerMonth: number;
  searchGroundingPer1KRequests: number;

  /** Embeddings (gemini-embedding-001) USD per 1M tokens */
  embeddingPer1M: number;
}

export interface FeatureWorkloadConfig {
  /** For You daily batch/single-shot tokens (un-optimized vs optimized with cache/compact context) */
  forYouInputTokens: number;
  forYouCachedPrefixTokens: number;
  forYouOutputTokens: number;
  forYouThinkingTokens: number;

  /** Research Chatbot static prompt + tools measured from GeminiChatAgentService */
  chatStaticPrefixTokens: number;
  chatCacheHitRatio: number; // 0 if no explicit caching, ~0.80 when Gemini implicit/explicit cache active
  chatSimpleAvgInputNewTokens: number;
  chatSimpleOutputTokens: number;
  chatStandardSteps: number;
  chatStandardStepNewTokens: number;
  chatStandardOutputTokensPerStep: number;
  chatDeepSteps: number;
  chatDeepStepNewTokens: number;
  chatDeepOutputTokensPerStep: number;
  chatDeepSearchQueries: number;

  /** Voice Live Session profile */
  voiceStaticPrefixTokens: number; // system instructions + tool declarations (~3,800 measured when slimmed vs ~5,000)
  voiceUserSpeechFraction: number; // fraction of session time user audio is active (or 1.0 if un-gated silence!)
  voiceAssistantSpeechFraction: number; // fraction of session time assistant speaks
  voiceAvgTurnSeconds: number;
  voiceContextCompressionCapTokens: number; // ContextWindowCompressionConfig trigger threshold
  voiceToolsFractionTriggeringForYou: number;
  voiceToolsFractionTriggeringResearch: number;
}

export interface TierAllowances {
  tierName: 'Pro' | 'Ultra';
  monthlyPriceUsd: number;
  /** Daily & Monthly caps (0-trial design as requested by founder) */
  dailyVoiceMinutes: number;
  monthlyVoiceMinutes: number;
  maxContinuousVoiceMinutes: number;
  dailyResearchRequests: number;
  monthlyResearchRequests: number;
  monthlyDeepResearchRequests: number;
  dailyForYouRequests: number;
  monthlyForYouRequests: number;
}

export interface PlatformAndInfraConfig {
  /** Google Play service fee fraction (0.15 for first $1M USD annual developer earnings) */
  googlePlayFeeRate: number;
  /** Payment FX / tax reserve buffer fraction on gross (outside Play VAT-inclusive collection) */
  taxAndFxReserveRate: number;
  /** Variable infra cost per monthly active FREE user (local-first architecture keeps cloud egress tiny) */
  supabaseProBaseMonthlyUsd: number;
  supabaseIncludedMaus: number;
  supabaseExtraMauPer10KUsd: number;
  renderComputeBaseMonthlyUsd: number;
  renderExtraBandwidthPerUserMonthlyUsd: number;
  engineeringAndSupportMonthlyUsd: number;
  /** Operating reserve allocation (% of net pre-reserve surplus or revenue floor) */
  targetOperatingReserveShareOfRevenue: number;
  /** Dual currency display & Kenya digital marketplace VAT modeling */
  usdToKesRate: number;
  kenyaVatRate: number; // 16% VAT collected tax-inclusively by Google Play in Kenya
  providerPriceMultiplier: number; // 1.0 baseline, 1.25 (+25%), 1.50 (+50%), 2.0 (+100%)
}

export interface TopUpPackSpec {
  sku: string;
  title: string;
  priceUsd: number;
  voiceMinutes: number;
  standardResearchRequests: number;
  deepResearchRequests: number;
  forYouRequests: number;
  expiryDays: number;
}

export interface UserUsageProfileSpec {
  name: 'Light' | 'Regular' | 'Active' | 'Heavy' | 'Max-Allowance';
  weightInSubscriberBase: number; // fraction of Pro or Ultra subscribers matching this profile
  monthlyVoiceMinutesFraction: number;
  monthlyStandardResearchFraction: number;
  monthlyDeepResearchFraction: number;
  monthlyForYouFraction: number;
}

export interface SimulatorConfig {
  rates: GeminiRateCard;
  workload: FeatureWorkloadConfig;
  pro: TierAllowances;
  ultra: TierAllowances;
  topUpPacks: TopUpPackSpec[];
  infra: PlatformAndInfraConfig;
  proMixShare: number; // e.g., 0.85 Pro / 0.15 Ultra
  profiles: UserUsageProfileSpec[];
}

/** Verified defaults as of December 10, 2026 (configurable for any future change) */
export const DEFAULT_SIMULATOR_CONFIG: SimulatorConfig = {
  rates: {
    reasoningModelId: 'gemini-4-hydrogen',
    reasoningInputPer1M: 1.50,
    reasoningOutputPer1M: 7.50,
    reasoningCachedInputPer1M: 0.075,
    reasoningCacheStoragePer1MPerHour: 1.00,
    reasoningBatchInputPer1M: 0.75,
    reasoningBatchOutputPer1M: 3.75,

    liveModelId: 'gemini-4-live',
    liveTextInputPer1M: 0.75,
    liveTextOutputPer1M: 4.50,
    liveAudioInputPer1M: 3.00,
    liveAudioOutputPer1M: 12.00,
    audioTokensPerSecond: 25,

    searchGroundingFreeRequestsPerMonth: 5000,
    searchGroundingPer1KRequests: 14.00,
    embeddingPer1M: 0.15,
  },
  workload: {
    // Grounded in measured SelfLearningDiscoveryEngine.ts modePrompt (~1,150 input tokens; output ~1,600 tokens)
    forYouInputTokens: 1150,
    forYouCachedPrefixTokens: 0,
    forYouOutputTokens: 1600,
    forYouThinkingTokens: 600,

    // Grounded in measured GeminiChatAgentService (1,701 sys + 3,316 tools = 5,017 tokens static prefix)
    chatStaticPrefixTokens: 5017,
    chatCacheHitRatio: 0.70, // with explicit Gemini context caching enabled
    chatSimpleAvgInputNewTokens: 250,
    chatSimpleOutputTokens: 280,
    chatStandardSteps: 2,
    chatStandardStepNewTokens: 550,
    chatStandardOutputTokensPerStep: 420,
    chatDeepSteps: 4,
    chatDeepStepNewTokens: 1100,
    chatDeepOutputTokensPerStep: 750,
    chatDeepSearchQueries: 2,

    // Grounded in TuneMindVoiceTools (slimmed to essential voice tools ~1,800 tok) + instructions (~1,200 tok)
    voiceStaticPrefixTokens: 3000,
    voiceUserSpeechFraction: 0.45, // With local VAD silence suppression enabled (vs 1.00 un-gated!)
    voiceAssistantSpeechFraction: 0.40,
    voiceAvgTurnSeconds: 18,
    voiceContextCompressionCapTokens: 16000,
    voiceToolsFractionTriggeringForYou: 0.05,
    voiceToolsFractionTriggeringResearch: 0.05,
  },
  pro: {
    tierName: 'Pro',
    monthlyPriceUsd: 4.99,
    dailyVoiceMinutes: 8,
    monthlyVoiceMinutes: 45, // Sustainable max ceiling; ~1.5-2 min/day avg or 5-8 min focused sessions
    maxContinuousVoiceMinutes: 6,
    dailyResearchRequests: 12,
    monthlyResearchRequests: 120,
    monthlyDeepResearchRequests: 8,
    dailyForYouRequests: 2, // 1 scheduled midnight 15-song drop + 1 optional playlist/custom pull
    monthlyForYouRequests: 35,
  },
  ultra: {
    tierName: 'Ultra',
    monthlyPriceUsd: 14.99,
    dailyVoiceMinutes: 20,
    monthlyVoiceMinutes: 140, // Strictly Max-Allowance positive (~2h20m/mo live voice with VAD + context compression)
    maxContinuousVoiceMinutes: 12,
    dailyResearchRequests: 35,
    monthlyResearchRequests: 350,
    monthlyDeepResearchRequests: 30,
    dailyForYouRequests: 4,
    monthlyForYouRequests: 60,
  },
  topUpPacks: [
    {
      sku: 'tunemind_boost_voice_25',
      title: '+25 Live Voice Minutes (90-day expiry)',
      priceUsd: 1.99,
      voiceMinutes: 25,
      standardResearchRequests: 0,
      deepResearchRequests: 0,
      forYouRequests: 0,
      expiryDays: 90,
    },
    {
      sku: 'tunemind_boost_research_pack',
      title: '+40 Standard & +5 Deep Research (90-day expiry)',
      priceUsd: 1.99,
      voiceMinutes: 0,
      standardResearchRequests: 40,
      deepResearchRequests: 5,
      forYouRequests: 0,
      expiryDays: 90,
    },
    {
      sku: 'tunemind_boost_ai_all_in',
      title: 'All-In Boost (+30 Voice Min, +50 Std, +6 Deep, +15 For You)',
      priceUsd: 3.99,
      voiceMinutes: 30,
      standardResearchRequests: 50,
      deepResearchRequests: 6,
      forYouRequests: 15,
      expiryDays: 90,
    },
  ],
  infra: {
    googlePlayFeeRate: 0.15,
    taxAndFxReserveRate: 0.02,
    supabaseProBaseMonthlyUsd: 25,
    supabaseIncludedMaus: 100_000,
    supabaseExtraMauPer10KUsd: 32.50,
    renderComputeBaseMonthlyUsd: 32, // Starter ($7) + Pro workspace ($25) baseline
    renderExtraBandwidthPerUserMonthlyUsd: 0.0025, // ~25 KB daily JSON/public links per free user/mo
    engineeringAndSupportMonthlyUsd: 0, // Toggleable overhead parameter for scaling analysis
    targetOperatingReserveShareOfRevenue: 0.15,
    usdToKesRate: 130.15, // CBK / Mid-market Dec 2026 (~130.10-130.20 KES/USD)
    kenyaVatRate: 0.16,
    providerPriceMultiplier: 1.0,
  },
  proMixShare: 0.85,
  profiles: [
    {
      name: 'Light',
      weightInSubscriberBase: 0.35,
      monthlyVoiceMinutesFraction: 0.12,
      monthlyStandardResearchFraction: 0.10,
      monthlyDeepResearchFraction: 0.10,
      monthlyForYouFraction: 0.45,
    },
    {
      name: 'Regular',
      weightInSubscriberBase: 0.35,
      monthlyVoiceMinutesFraction: 0.35,
      monthlyStandardResearchFraction: 0.30,
      monthlyDeepResearchFraction: 0.25,
      monthlyForYouFraction: 0.80,
    },
    {
      name: 'Active',
      weightInSubscriberBase: 0.20,
      monthlyVoiceMinutesFraction: 0.65,
      monthlyStandardResearchFraction: 0.60,
      monthlyDeepResearchFraction: 0.55,
      monthlyForYouFraction: 0.90,
    },
    {
      name: 'Heavy',
      weightInSubscriberBase: 0.08,
      monthlyVoiceMinutesFraction: 0.88,
      monthlyStandardResearchFraction: 0.85,
      monthlyDeepResearchFraction: 0.85,
      monthlyForYouFraction: 1.0,
    },
    {
      name: 'Max-Allowance',
      weightInSubscriberBase: 0.02,
      monthlyVoiceMinutesFraction: 1.0,
      monthlyStandardResearchFraction: 1.0,
      monthlyDeepResearchFraction: 1.0,
      monthlyForYouFraction: 1.0,
    },
  ],
};

export function computeFeatureUnitCosts(cfg: SimulatorConfig) {
  const m = cfg.infra.providerPriceMultiplier;
  const r = cfg.rates;
  const w = cfg.workload;

  // 1. For You Single-Shot Daily Drop (15 tracks across 3 modes)
  const forYouStandardUsd =
    ((w.forYouInputTokens / 1e6) * r.reasoningInputPer1M +
      ((w.forYouOutputTokens + w.forYouThinkingTokens) / 1e6) * r.reasoningOutputPer1M) *
    m;
  const forYouBatchUsd =
    ((w.forYouInputTokens / 1e6) * r.reasoningBatchInputPer1M +
      ((w.forYouOutputTokens + w.forYouThinkingTokens) / 1e6) * r.reasoningBatchOutputPer1M) *
    m;

  // 2. Chat / Music Research Costs
  const chatInputCostPerStep = (newTok: number) => {
    const cachedTok = w.chatStaticPrefixTokens * w.chatCacheHitRatio;
    const uncachedTok = w.chatStaticPrefixTokens * (1 - w.chatCacheHitRatio) + newTok;
    return (
      ((cachedTok / 1e6) * r.reasoningCachedInputPer1M +
        (uncachedTok / 1e6) * r.reasoningInputPer1M) *
      m
    );
  };

  const chatSimpleUsd =
    chatInputCostPerStep(w.chatSimpleAvgInputNewTokens) +
    (w.chatSimpleOutputTokens / 1e6) * r.reasoningOutputPer1M * m;

  let chatStandardUsd = 0;
  for (let s = 0; s < w.chatStandardSteps; s++) {
    const historyGrowth = s * (w.chatStandardStepNewTokens + w.chatStandardOutputTokensPerStep);
    chatStandardUsd +=
      chatInputCostPerStep(w.chatStandardStepNewTokens + historyGrowth) +
      (w.chatStandardOutputTokensPerStep / 1e6) * r.reasoningOutputPer1M * m;
  }

  let chatDeepUsd = 0;
  for (let s = 0; s < w.chatDeepSteps; s++) {
    const historyGrowth = s * (w.chatDeepStepNewTokens + w.chatDeepOutputTokensPerStep);
    chatDeepUsd +=
      chatInputCostPerStep(w.chatDeepStepNewTokens + historyGrowth) +
      (w.chatDeepOutputTokensPerStep / 1e6) * r.reasoningOutputPer1M * m;
  }
  const searchChargePerQuery = (r.searchGroundingPer1KRequests / 1000) * m;
  const chatDeepWithGroundingUsd = chatDeepUsd + w.chatDeepSearchQueries * searchChargePerQuery;

  // 3. Voice Live Session Cost per Minute (Cumulative turn-by-turn model + audio rate)
  const estimateVoiceSessionCostUsd = (durationMinutes: number, ungatedSilence = false): number => {
    const totalSeconds = Math.max(1, durationMinutes * 60);
    const turns = Math.max(1, Math.round(totalSeconds / w.voiceAvgTurnSeconds));
    const userFraction = ungatedSilence ? 1.0 - w.voiceAssistantSpeechFraction : w.voiceUserSpeechFraction;
    const userAudioTokensTotal = totalSeconds * userFraction * r.audioTokensPerSecond;
    const assistantAudioTokensTotal = totalSeconds * w.voiceAssistantSpeechFraction * r.audioTokensPerSecond;
    const avgTurnContextTokens = Math.min(
      w.voiceContextCompressionCapTokens,
      (userAudioTokensTotal + assistantAudioTokensTotal) * 0.45
    );
    // Re-processed text/session context turns (system prefix + compressed history per turn)
    const contextReprocessTokens = turns * (w.voiceStaticPrefixTokens + avgTurnContextTokens * 0.5);

    const rawCost =
      (userAudioTokensTotal / 1e6) * r.liveAudioInputPer1M +
      (assistantAudioTokensTotal / 1e6) * r.liveAudioOutputPer1M +
      (contextReprocessTokens / 1e6) * r.liveTextInputPer1M;
    return rawCost * m;
  };

  return {
    forYouStandardUsd,
    forYouBatchUsd,
    chatSimpleUsd,
    chatStandardUsd,
    chatDeepUsd,
    chatDeepWithGroundingUsd,
    voiceCost1MinUsd: estimateVoiceSessionCostUsd(1, false),
    voiceCost5MinUsd: estimateVoiceSessionCostUsd(5, false),
    voiceCost10MinUsd: estimateVoiceSessionCostUsd(10, false),
    voiceCost10MinUngatedSilenceUsd: estimateVoiceSessionCostUsd(10, true),
    voiceCost20MinUsd: estimateVoiceSessionCostUsd(20, false),
    voiceCost30MinUsd: estimateVoiceSessionCostUsd(30, false),
    estimateVoiceSessionCostUsd,
  };
}

export function evaluateTierProfiles(cfg: SimulatorConfig, tier: TierAllowances) {
  const unit = computeFeatureUnitCosts(cfg);
  const voicePerMin5MinSession = unit.voiceCost5MinUsd / 5;
  const voicePerMinMaxSession = unit.estimateVoiceSessionCostUsd(tier.maxContinuousVoiceMinutes, false) / tier.maxContinuousVoiceMinutes;

  const profiles = cfg.profiles.map((p) => {
    const voiceMins = tier.monthlyVoiceMinutes * p.monthlyVoiceMinutesFraction;
    const stdResearch = tier.monthlyResearchRequests * p.monthlyStandardResearchFraction;
    const deepResearch = tier.monthlyDeepResearchRequests * p.monthlyDeepResearchFraction;
    const forYouReqs = tier.monthlyForYouRequests * p.monthlyForYouFraction;

    const voiceRate = p.name === 'Max-Allowance' ? voicePerMinMaxSession : voicePerMin5MinSession;
    const voiceCost = voiceMins * voiceRate;
    const researchCost = stdResearch * unit.chatStandardUsd + deepResearch * unit.chatDeepWithGroundingUsd;
    const forYouCost = forYouReqs * unit.forYouStandardUsd;
    const totalAiCost = voiceCost + researchCost + forYouCost;

    const grossRevenue = tier.monthlyPriceUsd;
    const playFee = grossRevenue * cfg.infra.googlePlayFeeRate;
    const taxFxReserve = grossRevenue * cfg.infra.taxAndFxReserveRate;
    const netProceeds = grossRevenue - playFee - taxFxReserve;
    const contributionMarginUsd = netProceeds - totalAiCost;

    return {
      profile: p.name,
      weight: p.weightInSubscriberBase,
      voiceCostUsd: round4(voiceCost),
      researchCostUsd: round4(researchCost),
      forYouCostUsd: round4(forYouCost),
      totalAiCostUsd: round4(totalAiCost),
      grossRevenueUsd: grossRevenue,
      netProceedsUsd: round4(netProceeds),
      contributionMarginUsd: round4(contributionMarginUsd),
    };
  });

  const blendedCost = profiles.reduce((acc, row) => acc + row.totalAiCostUsd * row.weight, 0);
  const maxAllowanceCost = profiles.find((r) => r.profile === 'Max-Allowance')!;
  const netProceeds = tier.monthlyPriceUsd * (1 - cfg.infra.googlePlayFeeRate - cfg.infra.taxAndFxReserveRate);

  return {
    tier: tier.tierName,
    monthlyPriceUsd: tier.monthlyPriceUsd,
    monthlyPriceKes: Math.round(tier.monthlyPriceUsd * cfg.infra.usdToKesRate),
    netProceedsAfterPlayAndFxUsd: round4(netProceeds),
    kenyaVatInclusiveNetUsd: round4((tier.monthlyPriceUsd / (1 + cfg.infra.kenyaVatRate)) * (1 - cfg.infra.googlePlayFeeRate)),
    blendedAiCostPerSubscriberUsd: round4(blendedCost),
    blendedContributionPerSubscriberUsd: round4(netProceeds - blendedCost),
    maxAllowanceAiCostUsd: maxAllowanceCost.totalAiCostUsd,
    maxAllowanceSurplusOrDeficitUsd: maxAllowanceCost.contributionMarginUsd,
    profiles,
  };
}

export function evaluateTopUpPacks(cfg: SimulatorConfig) {
  const unit = computeFeatureUnitCosts(cfg);
  const voiceRate6Min = unit.estimateVoiceSessionCostUsd(cfg.pro.maxContinuousVoiceMinutes, false) / cfg.pro.maxContinuousVoiceMinutes;

  return cfg.topUpPacks.map((pack) => {
    const maxAiCostUsd =
      pack.voiceMinutes * voiceRate6Min +
      pack.standardResearchRequests * unit.chatStandardUsd +
      pack.deepResearchRequests * unit.chatDeepWithGroundingUsd +
      pack.forYouRequests * unit.forYouStandardUsd;
    const netProceedsUsd = pack.priceUsd * (1 - cfg.infra.googlePlayFeeRate - cfg.infra.taxAndFxReserveRate);
    const kenyaVatInclusiveNetUsd =
      (pack.priceUsd / (1 + cfg.infra.kenyaVatRate)) * (1 - cfg.infra.googlePlayFeeRate);

    return {
      sku: pack.sku,
      title: pack.title,
      priceUsd: pack.priceUsd,
      priceKes: Math.round(pack.priceUsd * cfg.infra.usdToKesRate),
      netProceedsUsd: round4(netProceedsUsd),
      kenyaVatInclusiveNetUsd: round4(kenyaVatInclusiveNetUsd),
      worstCaseAiCostUsd: round4(maxAiCostUsd),
      worstCaseSurplusGlobalUsd: round4(netProceedsUsd - maxAiCostUsd),
      worstCaseSurplusKenyaVatUsd: round4(kenyaVatInclusiveNetUsd - maxAiCostUsd),
      expiryDays: pack.expiryDays,
    };
  });
}

export function computeMonthlyFixedAndFreeInfraCost(cfg: SimulatorConfig, totalMau: number): number {
  const inf = cfg.infra;
  let supabaseUsd = 0;
  if (totalMau > 1_000) {
    // 1K MAU fits comfortably inside free/starter tiers; 10K+ moves to Supabase Pro + scaled compute
    supabaseUsd = inf.supabaseProBaseMonthlyUsd;
    if (totalMau > inf.supabaseIncludedMaus) {
      const extraBlocks = Math.ceil((totalMau - inf.supabaseIncludedMaus) / 10_000);
      supabaseUsd += extraBlocks * inf.supabaseExtraMauPer10KUsd;
    }
    if (totalMau >= 500_000) supabaseUsd += 100; // Medium/Large Postgres compute upgrade
    if (totalMau >= 2_000_000) supabaseUsd += 350; // XL/read-replica compute headroom
  }

  let renderUsd = totalMau <= 1_000 ? 7 : inf.renderComputeBaseMonthlyUsd;
  if (totalMau >= 100_000) renderUsd += 78; // Pro multi-instance web workers
  if (totalMau >= 1_000_000) renderUsd += 450; // Horizontal cluster + bandwidth pool
  if (totalMau >= 5_000_000) renderUsd += 1800;

  const extraBandwidth = totalMau * inf.renderExtraBandwidthPerUserMonthlyUsd;
  return round2(supabaseUsd + renderUsd + extraBandwidth + inf.engineeringAndSupportMonthlyUsd);
}

export function simulateScaleAndConversion(
  cfg: SimulatorConfig,
  totalMau: number,
  conversionRates: number[] = [0.005, 0.01, 0.02, 0.03, 0.05, 0.10]
) {
  const proEval = evaluateTierProfiles(cfg, cfg.pro);
  const ultraEval = evaluateTierProfiles(cfg, cfg.ultra);
  const ultraMix = 1 - cfg.proMixShare;

  const blendedGrossRevPerSub =
    cfg.pro.monthlyPriceUsd * cfg.proMixShare + cfg.ultra.monthlyPriceUsd * ultraMix;
  const blendedNetRevPerSub =
    proEval.netProceedsAfterPlayAndFxUsd * cfg.proMixShare +
    ultraEval.netProceedsAfterPlayAndFxUsd * ultraMix;
  const blendedAiCostPerSub =
    proEval.blendedAiCostPerSubscriberUsd * cfg.proMixShare +
    ultraEval.blendedAiCostPerSubscriberUsd * ultraMix;
  const blendedContributionPerSub = blendedNetRevPerSub - blendedAiCostPerSub;

  const freeAndPlatformInfraUsd = computeMonthlyFixedAndFreeInfraCost(cfg, totalMau);
  const breakEvenPaidSubscribers =
    blendedContributionPerSub > 0 ? Math.ceil(freeAndPlatformInfraUsd / blendedContributionPerSub) : Infinity;
  const breakEvenConversionRatePct =
    totalMau > 0 && Number.isFinite(breakEvenPaidSubscribers)
      ? round4((breakEvenPaidSubscribers / totalMau) * 100)
      : Infinity;

  const scenarios = conversionRates.map((conv) => {
    const paidSubs = Math.round(totalMau * conv);
    const grossRevenueUsd = round2(paidSubs * blendedGrossRevPerSub);
    const netProceedsUsd = round2(paidSubs * blendedNetRevPerSub);
    const totalAiCostUsd = round2(paidSubs * blendedAiCostPerSub);
    const operatingSurplusUsd = round2(netProceedsUsd - totalAiCostUsd - freeAndPlatformInfraUsd);
    const reserveTargetUsd = round2(grossRevenueUsd * cfg.infra.targetOperatingReserveShareOfRevenue);
    return {
      conversionPct: round2(conv * 100),
      paidSubscribers: paidSubs,
      grossRevenueUsd,
      netProceedsUsd,
      totalAiCostUsd,
      infraAndFixedUsd: freeAndPlatformInfraUsd,
      operatingSurplusUsd,
      reserveTargetUsd,
      sustainableAfterReserves: operatingSurplusUsd >= reserveTargetUsd,
    };
  });

  return {
    totalMau,
    freeAndPlatformInfraUsd,
    blendedContributionPerSubUsd: round4(blendedContributionPerSub),
    breakEvenPaidSubscribers,
    breakEvenConversionRatePct,
    scenarios,
  };
}

export function runPriceSensitivityAnalysis(cfg: SimulatorConfig, totalMau = 100_000, conversion = 0.03) {
  return [1.0, 1.25, 1.5, 2.0].map((mult) => {
    const bumped: SimulatorConfig = {
      ...cfg,
      infra: { ...cfg.infra, providerPriceMultiplier: mult },
    };
    const proEval = evaluateTierProfiles(bumped, bumped.pro);
    const ultraEval = evaluateTierProfiles(bumped, bumped.ultra);
    const scale = simulateScaleAndConversion(bumped, totalMau, [conversion]);
    const row = scale.scenarios[0];
    return {
      providerPriceIncrease: mult === 1 ? 'Baseline (0%)' : `+${Math.round((mult - 1) * 100)}%`,
      proBlendedCostUsd: proEval.blendedAiCostPerSubscriberUsd,
      proMaxCostUsd: proEval.maxAllowanceAiCostUsd,
      ultraBlendedCostUsd: ultraEval.blendedAiCostPerSubscriberUsd,
      ultraMaxCostUsd: ultraEval.maxAllowanceAiCostUsd,
      breakEvenConversionPct: scale.breakEvenConversionRatePct,
      operatingSurplusAt100kMau3PctUsd: row.operatingSurplusUsd,
    };
  });
}

function round2(n: number): number {
  return Math.round(n * 100) / 100;
}

function round4(n: number): number {
  return Math.round(n * 10000) / 10000;
}

if (require.main === module) {
  const args = process.argv.slice(2);
  const asJson = args.includes('--json');
  const readNumFlag = (flag: string, fallback: number): number => {
    const idx = args.indexOf(flag);
    if (idx >= 0 && args[idx + 1]) {
      const parsed = Number(args[idx + 1]);
      if (Number.isFinite(parsed) && parsed > 0) return parsed;
    }
    return fallback;
  };

  const cfg: SimulatorConfig = {
    ...DEFAULT_SIMULATOR_CONFIG,
    pro: { ...DEFAULT_SIMULATOR_CONFIG.pro, monthlyPriceUsd: readNumFlag('--pro-usd', 4.99) },
    ultra: { ...DEFAULT_SIMULATOR_CONFIG.ultra, monthlyPriceUsd: readNumFlag('--ultra-usd', 14.99) },
    infra: {
      ...DEFAULT_SIMULATOR_CONFIG.infra,
      providerPriceMultiplier: readNumFlag('--price-multiplier', 1.0),
    },
  };

  const report = {
    unitCosts: computeFeatureUnitCosts(cfg),
    proTier: evaluateTierProfiles(cfg, cfg.pro),
    ultraTier: evaluateTierProfiles(cfg, cfg.ultra),
    topUpPacks: evaluateTopUpPacks(cfg),
    infraByPopulation: [1_000, 10_000, 100_000, 1_000_000, 10_000_000].map((mau) => ({
      mau,
      monthlyInfraUsd: computeMonthlyFixedAndFreeInfraCost(cfg, mau),
    })),
    scale100kMau: simulateScaleAndConversion(cfg, 100_000),
    sensitivityAt100kMau3Pct: runPriceSensitivityAnalysis(cfg, 100_000, 0.03),
  };

  if (asJson) {
    console.log(JSON.stringify(report, null, 2));
  } else {
    console.log('=== TuneMind AI Economics Simulator ===');
    console.log('Unit costs (USD):', report.unitCosts);
    console.log('\nPro Tier ($' + cfg.pro.monthlyPriceUsd + ' / KES ' + report.proTier.monthlyPriceKes + '):', report.proTier);
    console.log('\nUltra Tier ($' + cfg.ultra.monthlyPriceUsd + ' / KES ' + report.ultraTier.monthlyPriceKes + '):', report.ultraTier);
    console.log('\nTop-Up / Boost Packs:', report.topUpPacks);
    console.log('\nFree/Infra Cost Curve:', report.infraByPopulation);
    console.log('\n100K MAU Conversion Scenarios:', report.scale100kMau);
    console.log('\nProvider Price Sensitivity (+25%, +50%, +100%):', report.sensitivityAt100kMau3Pct);
  }
}
