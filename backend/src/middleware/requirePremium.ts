import { Request, Response, NextFunction } from 'express';
import { SubscriptionEntitlementStore } from '../domain/billing/SubscriptionEntitlementStore';

export function hasActivePremiumAccess(entitlement: Awaited<ReturnType<typeof SubscriptionEntitlementStore.getEntitlement>>): boolean {
  const expiry = entitlement.isTrial ? entitlement.trialEndsAtMs : entitlement.currentPeriodEndMs;
  return entitlement.hasProAccess && Boolean(expiry && expiry > Date.now()) &&
    entitlement.verificationMode !== 'play_token_recorded_pending_service_account';
}

/** Checks the subscription when the paywall is enabled. */
export async function requirePremium(req: Request, res: Response, next: NextFunction): Promise<void> {
  if (!req.authUser) {
    res.status(401).json({ status: 'sign_in_required', message: 'Sign in to use this feature.' });
    return;
  }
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
        message: 'Available with TuneMind Pro.',
        entitlement: { ...entitlement, hasProAccess: false, tier: 'FREE' }
      });
      return;
    }
    next();
  } catch (error) {
    next(error);
  }
}
