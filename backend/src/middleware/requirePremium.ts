import { Request, Response, NextFunction } from 'express';
import { validReviewerGrant } from '../domain/billing/ReviewerAccess';
import { validDiscoveryTrial } from '../domain/billing/DiscoveryTrial';
import { SubscriptionEntitlementStore } from '../domain/billing/SubscriptionEntitlementStore';
import { canUseAiWithoutSubscription, isHostedAiTesting, isPremiumAiEnabled } from '../config/premiumLaunch';

export function hasActivePremiumAccess(entitlement: Awaited<ReturnType<typeof SubscriptionEntitlementStore.getEntitlement>>): boolean {
  if (entitlement.effectiveTier === 'ULTRA' && entitlement.hasUltraAccess &&
      validReviewerGrant(entitlement.userId, entitlement.reviewerGrant)) return true;
  if (entitlement.billingSource === 'discovery_trial' &&
      entitlement.verificationMode === 'discovery_trial_verified' &&
      entitlement.isTrial && entitlement.hasProAccess &&
      validDiscoveryTrial(entitlement.userId, entitlement.discoveryTrial)) return true;
  return entitlement.billingSource === 'google_play' &&
    entitlement.verificationMode === 'google_play_v2_verified' &&
    !entitlement.isTrial && entitlement.hasProAccess &&
    (entitlement.tier === 'PRO' || entitlement.tier === 'ULTRA') &&
    (entitlement.currentPeriodEndMs ?? 0) > Date.now();
}

function checkPremiumLaunch(res: Response): boolean {
  if (!isPremiumAiEnabled() && !isHostedAiTesting()) {
    res.status(503).json({
      status: 'coming_soon',
      code: 'PREMIUM_AI_COMING_SOON',
      message: 'For You, Research Chat and Voice are coming to TuneMind Pro and Ultra.'
    });
    return false;
  }
  return true;
}

export function requirePremiumLaunch(_req: Request, res: Response, next: NextFunction): void {
  if (checkPremiumLaunch(res)) next();
}

/** Checks the subscription when the paywall is enabled. */
export async function requirePremium(req: Request, res: Response, next: NextFunction): Promise<void> {
  if (!req.authUser) {
    res.status(401).json({ status: 'sign_in_required', message: 'Sign in to use this feature.' });
    return;
  }
  if (canUseAiWithoutSubscription()) {
    next();
    return;
  }
  if (!checkPremiumLaunch(res)) return;
  if (!SubscriptionEntitlementStore.isPaywallEnforced()) {
    next();
    return;
  }
  try {
    const rawDeviceId = req.header('x-tunemind-device-id') || undefined;
    const entitlement = await SubscriptionEntitlementStore.getEntitlement(req.authUser.id, { rawDeviceId });
    if (!hasActivePremiumAccess(entitlement)) {
      res.status(402).json({
        status: 'upgrade_required',
        code: 'PRO_TRIAL_REQUIRED',
        message: 'Available with TuneMind Pro and Ultra.',
        entitlement: { ...entitlement, hasProAccess: false, tier: 'FREE' }
      });
      return;
    }
    next();
  } catch {
    res.status(503).json({
      status: 'error',
      code: 'ENTITLEMENT_UNAVAILABLE',
      message: 'Subscription status is temporarily unavailable. Please try again.'
    });
  }
}
