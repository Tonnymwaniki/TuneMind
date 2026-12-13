export function isPremiumAiEnabled(): boolean {
  const setting = process.env.TUNEMIND_PREMIUM_AI_ENABLED;
  if (process.env.NODE_ENV === 'production') return setting === 'true';
  return setting !== 'false';
}

export function arePlayPurchasesEnabled(): boolean {
  return isPremiumAiEnabled() && process.env.TUNEMIND_PLAY_PURCHASES_APPROVED === 'true';
}
