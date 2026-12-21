import { z } from 'zod';

const cap = z.number().int().positive().max(1_000_000);
const policy = z.object({
  version: z.string().trim().min(1).max(80),
  dailyAgentLimit: cap, monthlyAgentLimit: cap,
  dailyVoiceMinutesLimit: cap, monthlyVoiceMinutesLimit: cap, maxContinuousVoiceMinutes: cap,
  monthlyDeepResearchLimit: cap, dailyForYouLimit: cap, monthlyForYouLimit: cap,
});
export type WebsiteAllowance = z.infer<typeof policy>;
export function readWebsiteAllowance(value: unknown): WebsiteAllowance | null {
  const result = policy.safeParse(value);
  return result.success ? result.data : null;
}
