import { getSupabaseAdminClient } from '../../config/supabase';

const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;
export interface ReviewerGrant {
  id: string;
  userId: string;
  issuedAtMs: number;
  expiresAtMs: number;
  source: 'reviewer_grant';
  tier: 'ULTRA';
}

export function validReviewerGrant(user: string, grant?: ReviewerGrant | null, now = Date.now()): grant is ReviewerGrant {
  return !!grant && uuid.test(user) && grant.userId === user &&
    typeof grant.id === 'string' && uuid.test(grant.id) &&
    grant.source === 'reviewer_grant' && grant.tier === 'ULTRA' &&
    Number.isSafeInteger(grant.issuedAtMs) && Number.isSafeInteger(grant.expiresAtMs) &&
    grant.expiresAtMs - grant.issuedAtMs === 168 * 3600000 &&
    grant.issuedAtMs <= now && now < grant.expiresAtMs;
}

// Never use request fields, user metadata or a cached positive result.
export async function activeReviewerGrant(user: string): Promise<ReviewerGrant | null> {
  if (!uuid.test(user)) return null;
  try {
    const db = getSupabaseAdminClient();
    if (!db) return null;
    const { data, error } = await db.rpc('active_reviewer_grant', { p_user: user });
    if (error || !data) return null;
    const grant: ReviewerGrant = { id: data.id, userId: data.userId, issuedAtMs: data.issuedAtMs,
      expiresAtMs: data.expiresAtMs, tier: 'ULTRA', source: 'reviewer_grant' };
    return validReviewerGrant(user, grant) ? grant : null;
  } catch {
    // A missing migration or an unavailable grant store cannot remove paid access.
    return null;
  }
}
