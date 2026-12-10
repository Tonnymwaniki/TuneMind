import {
  DEFAULT_SIMULATOR_CONFIG,
  computeFeatureUnitCosts,
  evaluateTierProfiles,
  evaluateTopUpPacks,
  runPriceSensitivityAnalysis,
  simulateScaleAndConversion,
} from '../../../tools/ai-economics-simulator';

describe('TuneMind AI Economics Simulator', () => {
  test('computes feature unit costs strictly from configurable rates with no division/NaN errors', () => {
    const unit = computeFeatureUnitCosts(DEFAULT_SIMULATOR_CONFIG);
    expect(unit.forYouStandardUsd).toBeGreaterThan(0);
    expect(unit.forYouBatchUsd).toBeCloseTo(unit.forYouStandardUsd * 0.5, 4);
    expect(unit.chatDeepWithGroundingUsd).toBeGreaterThan(unit.chatStandardUsd);
    expect(unit.chatStandardUsd).toBeGreaterThan(unit.chatSimpleUsd);
    expect(unit.voiceCost10MinUngatedSilenceUsd).toBeGreaterThan(unit.voiceCost10MinUsd);
  });

  test('Max-Allowance Pro and Ultra subscribers remain unit-sustainable under recommended allowances', () => {
    const pro = evaluateTierProfiles(DEFAULT_SIMULATOR_CONFIG, DEFAULT_SIMULATOR_CONFIG.pro);
    const ultra = evaluateTierProfiles(DEFAULT_SIMULATOR_CONFIG, DEFAULT_SIMULATOR_CONFIG.ultra);

    expect(pro.blendedContributionPerSubscriberUsd).toBeGreaterThan(2.0);
    expect(ultra.blendedContributionPerSubscriberUsd).toBeGreaterThan(6.0);
    // Max-allowance worst case never loses money even at 100% cap saturation
    expect(pro.maxAllowanceSurplusOrDeficitUsd).toBeGreaterThanOrEqual(0);
    expect(ultra.maxAllowanceSurplusOrDeficitUsd).toBeGreaterThanOrEqual(0);
  });

  test('scale simulation computes break-even conversion and stays positive even at +100% provider price increase', () => {
    const scale100k = simulateScaleAndConversion(DEFAULT_SIMULATOR_CONFIG, 100_000);
    expect(scale100k.breakEvenConversionRatePct).toBeLessThan(0.25);
    expect(scale100k.scenarios).toHaveLength(6);

    const sens = runPriceSensitivityAnalysis(DEFAULT_SIMULATOR_CONFIG, 100_000, 0.03);
    expect(sens).toHaveLength(4);
    expect(sens[3].operatingSurplusAt100kMau3PctUsd).toBeGreaterThan(0);
  });

  test('consumable top-up packs remain profitable even after Kenya 16% VAT-inclusive deductions and display dual USD/KES pricing', () => {
    const pro = evaluateTierProfiles(DEFAULT_SIMULATOR_CONFIG, DEFAULT_SIMULATOR_CONFIG.pro);
    const ultra = evaluateTierProfiles(DEFAULT_SIMULATOR_CONFIG, DEFAULT_SIMULATOR_CONFIG.ultra);
    expect(pro.monthlyPriceKes).toBeGreaterThan(600);
    expect(ultra.monthlyPriceKes).toBeGreaterThan(1900);

    const packs = evaluateTopUpPacks(DEFAULT_SIMULATOR_CONFIG);
    expect(packs).toHaveLength(3);
    for (const pack of packs) {
      expect(pack.priceKes).toBeGreaterThan(200);
      expect(pack.worstCaseSurplusGlobalUsd).toBeGreaterThan(0.5);
      expect(pack.worstCaseSurplusKenyaVatUsd).toBeGreaterThan(0.3);
    }
  });
});
