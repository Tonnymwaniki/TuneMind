export function isAiOpenAccess(): boolean {
  return process.env.NODE_ENV === 'development' && process.env.TUNEMIND_AI_OPEN_ACCESS === 'true';
}

export function isHostedAiTesting(): boolean {
  return process.env.NODE_ENV === 'production' && process.env.TUNEMIND_PLAY_PURCHASES_APPROVED !== 'true'
    && process.env.TUNEMIND_AI_PUBLIC_TESTING === 'true';
}

export function canUseAiWithoutSubscription(): boolean {
  return isAiOpenAccess() || isHostedAiTesting();
}

export function isPremiumAiEnabled(): boolean {
  const setting = process.env.TUNEMIND_PREMIUM_AI_ENABLED;
  if (process.env.NODE_ENV === 'production') return setting === 'true';
  return setting !== 'false';
}

export function arePlayPurchasesEnabled(): boolean {
  return isPremiumAiEnabled() && process.env.TUNEMIND_PLAY_PURCHASES_APPROVED === 'true';
}
