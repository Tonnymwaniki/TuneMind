import { arePlayPurchasesEnabled, canUseAiWithoutSubscription, isAiOpenAccess, isHostedAiTesting } from './premiumLaunch';

test('subscription-free AI access is opt-in and restricted to development', () => {
  const previous = process.env;
  try {
    process.env = { ...previous, NODE_ENV: 'development', TUNEMIND_AI_OPEN_ACCESS: 'true' };
    expect(isAiOpenAccess()).toBe(true);
    process.env.NODE_ENV = 'production';
    expect(isAiOpenAccess()).toBe(false);
    process.env.NODE_ENV = 'development';
    delete process.env.TUNEMIND_AI_OPEN_ACCESS;
    expect(isAiOpenAccess()).toBe(false);
  } finally {
    process.env = previous;
  }
});

test('hosted AI testing is separately opt-in and does not enable purchases or USB mode', () => {
  const previous = process.env;
  try {
    process.env = {
      ...previous, NODE_ENV: 'production', TUNEMIND_AI_OPEN_ACCESS: 'false',
      TUNEMIND_PREMIUM_AI_ENABLED: 'false', TUNEMIND_PLAY_PURCHASES_APPROVED: 'true'
    };
    delete process.env.TUNEMIND_AI_PUBLIC_TESTING;
    expect(canUseAiWithoutSubscription()).toBe(false);
    process.env.TUNEMIND_AI_PUBLIC_TESTING = 'true';
    expect(isHostedAiTesting()).toBe(false);
    expect(canUseAiWithoutSubscription()).toBe(false);
    process.env.TUNEMIND_PLAY_PURCHASES_APPROVED = 'false';
    expect(isHostedAiTesting()).toBe(true);
    expect(canUseAiWithoutSubscription()).toBe(true);
    expect(isAiOpenAccess()).toBe(false);
    expect(arePlayPurchasesEnabled()).toBe(false);
    process.env.NODE_ENV = 'development';
    expect(canUseAiWithoutSubscription()).toBe(false);
  } finally {
    process.env = previous;
  }
});
