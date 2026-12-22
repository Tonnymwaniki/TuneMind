import { Request, Response, NextFunction } from 'express';
import { SubscriptionEntitlementStore } from '../domain/billing/SubscriptionEntitlementStore';
import { canUseAiWithoutSubscription, isHostedAiTesting, isPremiumAiEnabled } from '../config/premiumLaunch';

export function hasActivePremiumAccess(entitlement: Awaited<ReturnType<typeof SubscriptionEntitlementStore.getEntitlement>>): boolean {
  const expiry = entitlement.isTrial ? entitlement.trialEndsAtMs : entitlement.currentPeriodEndMs;
  return entitlement.hasProAccess && Boolean(expiry && expiry > Date.now()) &&
    entitlement.verificationMode !== 'play_token_recorded_pending_service_account';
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
    const entitlement = await SubscriptionEntitlementStore.getEntitlement(req.authUser.id);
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
