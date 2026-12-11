import { z } from 'zod';

const cap = z.number().int().positive().max(1_000_000);
const policy = z.object({
  version: z.string().trim().min(1).max(80),
  dailyAgentLimit: cap, monthlyAgentLimit: cap,
  dailyVoiceMinutesLimit: cap, monthlyVoiceMinutesLimit: cap, maxContinuousVoiceMinutes: cap,
  monthlyDeepResearchLimit: cap, dailyForYouLimit: cap, monthlyForYouLimit: cap,
});
const plan = z.object({ amountKes: cap, allowance: policy });
const plans = z.object({ PRO: plan, ULTRA: plan }).refine(({ PRO, ULTRA }) => {
  const keys = Object.keys(PRO.allowance).filter(key => key !== 'version') as Exclude<keyof typeof PRO.allowance, 'version'>[];
  return keys.every(key => ULTRA.allowance[key] >= PRO.allowance[key]) &&
    keys.some(key => ULTRA.allowance[key] > PRO.allowance[key]);
});

export type WebsiteTier = 'PRO' | 'ULTRA';
export type WebsiteAllowance = z.infer<typeof policy>;
export function approvedWebsitePlans(): z.infer<typeof plans> | null {
  if (process.env.TUNEMIND_WEBSITE_PLANS_APPROVED !== 'true') return null;
  try {
    const config = plans.safeParse(JSON.parse(process.env.TUNEMIND_WEBSITE_PLANS_JSON || '{}'));
    return config.success ? config.data : null;
  } catch {
    return null;
  }
}

export function readWebsiteAllowance(value: unknown): WebsiteAllowance | null {
  const result = policy.safeParse(value);
  return result.success ? result.data : null;
}
