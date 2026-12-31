import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { getSupabaseAdminClient } from '../../config/supabase';

const UUID_RE = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i;
const DAY_MS = 24 * 60 * 60 * 1000;

export const DISCOVERY_TRIAL_DAYS = 7;

/**
 * Sweet-spot sustainable 7-Day Discovery Trial allowances:
 * - Full 17 personalized For You songs every day (5 Familiar · 5 Balanced · 5 Explore + 2 Wildcards)
 * - 3 min/day AI Voice (12 min total across 7 days)
 * - 10/day AI Chat & Lyrics Singing hunts (45 total across 7 days)
 */
export const DISCOVERY_TRIAL_LIMITS = {
  days: DISCOVERY_TRIAL_DAYS,
  dailyVoiceMinutesLimit: 3,
  weeklyVoiceMinutesLimit: 12,
  monthlyVoiceMinutesLimit: 12,
  maxContinuousVoiceMinutes: 3,
  dailyAgentLimit: 10,
  weeklyAgentLimit: 45,
  monthlyAgentLimit: 45,
  monthlyDeepResearchLimit: 0,
  dailyForYouLimit: 1, // 1 full daily batch = all 17 For You songs
  monthlyForYouLimit: 7,
  songsPerDailyDrop: 17,
} as const;

export interface DiscoveryTrialGrant {
  userId: string;
  startedAtMs: number;
  endsAtMs: number;
  source: 'discovery_trial';
  claimedNow: boolean;
}

interface LocalTrialRecord {
  userId: string;
  deviceHash: string | null;
  startedAtMs: number;
  endsAtMs: number;
}

let warnedMissingMigration = false;
let localLoaded = false;
const localTrialsByUser = new Map<string, LocalTrialRecord>();
const localDeviceOwners = new Map<string, string>();

function getLocalStorePath(): string {
  return path.resolve(process.cwd(), 'data', 'discovery_trials.json');
}

function ensureLocalLoaded(): void {
  if (localLoaded) return;
  localLoaded = true;
  if (process.env.JEST_WORKER_ID) return;
  try {
    const file = getLocalStorePath();
    if (!fs.existsSync(file)) return;
    const parsed = JSON.parse(fs.readFileSync(file, 'utf8'));
    if (Array.isArray(parsed?.trials)) {
      for (const item of parsed.trials as LocalTrialRecord[]) {
        if (item?.userId && Number.isFinite(item.startedAtMs) && Number.isFinite(item.endsAtMs)) {
          localTrialsByUser.set(item.userId, item);
          if (item.deviceHash) localDeviceOwners.set(item.deviceHash, item.userId);
        }
      }
    }
  } catch {
    // Non-fatal bootstrap fallback
  }
}

function persistLocalStore(): void {
  if (process.env.JEST_WORKER_ID) return;
  try {
    const file = getLocalStorePath();
    const dir = path.dirname(file);
    if (!fs.existsSync(dir)) fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(
      file,
      JSON.stringify({ trials: Array.from(localTrialsByUser.values()) }, null, 2),
      'utf8'
    );
  } catch {
    // Non-fatal
  }
}

/** Kill-switch: set FREE_TRIAL_ENABLED=false on Render to pause/disable new no-card trials instantly. */
export function isDiscoveryTrialEnabled(): boolean {
  const raw = (process.env.FREE_TRIAL_ENABLED || '').trim().toLowerCase();
  if (raw === 'false' || raw === '0' || raw === 'off') return false;
  return true;
}

export function hashTrialDeviceId(rawDeviceId?: string | null): string | null {
  const clean = String(rawDeviceId || '').trim();
  if (clean.length < 8) return null;
  // If client already sent a 64-char hex SHA-256 hash, re-hash with server domain salt for defense in depth
  return crypto.createHash('sha256').update(`tunemind:trial-dev:v1:${clean}`).digest('hex');
}

export function validDiscoveryTrial(
  userId: string,
  grant?: DiscoveryTrialGrant | null,
  nowMs: number = Date.now()
): grant is DiscoveryTrialGrant {
  if (!grant || grant.source !== 'discovery_trial') return false;
  if (!userId || grant.userId !== userId) return false;
  if (!Number.isFinite(grant.startedAtMs) || !Number.isFinite(grant.endsAtMs)) return false;
  const duration = grant.endsAtMs - grant.startedAtMs;
  if (duration <= 0 || duration > 8 * DAY_MS) return false;
  return grant.startedAtMs <= nowMs && nowMs < grant.endsAtMs;
}

export function trialDaysRemainingFromEnd(endsAtMs: number | null | undefined, nowMs = Date.now()): number {
  if (!endsAtMs || !Number.isFinite(endsAtMs) || endsAtMs <= nowMs) return 0;
  return Math.max(1, Math.min(DISCOVERY_TRIAL_DAYS, Math.ceil((endsAtMs - nowMs) / DAY_MS)));
}

function resolveLocalTrial(
  userId: string,
  deviceHash: string | null,
  autoClaim: boolean,
  nowMs: number
): DiscoveryTrialGrant | null {
  ensureLocalLoaded();
  const existing = localTrialsByUser.get(userId);
  if (existing) {
    const grant: DiscoveryTrialGrant = {
      userId,
      startedAtMs: existing.startedAtMs,
      endsAtMs: existing.endsAtMs,
      source: 'discovery_trial',
      claimedNow: false,
    };
    return validDiscoveryTrial(userId, grant, nowMs) ? grant : null;
  }

  if (!autoClaim) return null;
  if (deviceHash) {
    const owner = localDeviceOwners.get(deviceHash);
    if (owner && owner !== userId) {
      return null; // Same device already claimed a free trial on another account
    }
  }

  const record: LocalTrialRecord = {
    userId,
    deviceHash,
    startedAtMs: nowMs,
    endsAtMs: nowMs + DISCOVERY_TRIAL_DAYS * DAY_MS,
  };
  localTrialsByUser.set(userId, record);
  if (deviceHash) localDeviceOwners.set(deviceHash, userId);
  persistLocalStore();

  return {
    userId,
    startedAtMs: record.startedAtMs,
    endsAtMs: record.endsAtMs,
    source: 'discovery_trial',
    claimedNow: true,
  };
}

/**
 * Claims (for eligible non-subscribed users) or loads an active 7-Day Discovery Free Trial.
 * Uses Supabase Postgres RPC `claim_or_get_discovery_trial` as the primary durable source,
 * with a safe local fallback if migration 019 has not yet been applied in Supabase Studio.
 */
export async function resolveOrClaimDiscoveryTrial(
  userId: string,
  options?: {
    rawDeviceId?: string | null;
    autoClaim?: boolean;
    nowMs?: number;
  }
): Promise<DiscoveryTrialGrant | null> {
  if (!isDiscoveryTrialEnabled()) return null;
  const cleanUser = String(userId || '').trim();
  if (!cleanUser) return null;

  const autoClaim = options?.autoClaim !== false;
  const nowMs = options?.nowMs ?? Date.now();
  const deviceHash = hashTrialDeviceId(options?.rawDeviceId);

  const db = getSupabaseAdminClient();
  if (db && typeof (db as any).rpc === 'function' && UUID_RE.test(cleanUser)) {
    try {
      const { data, error } = await db.rpc('claim_or_get_discovery_trial', {
        p_user: cleanUser,
        p_device_hash: deviceHash,
        p_days: DISCOVERY_TRIAL_DAYS,
        p_auto_claim: autoClaim,
      });
      if (!error && data && typeof data === 'object') {
        const startedAtMs = Number((data as any).startedAtMs || 0);
        const endsAtMs = Number((data as any).endsAtMs || 0);
        const active = (data as any).active === true;
        if (!active) return null;
        const grant: DiscoveryTrialGrant = {
          userId: cleanUser,
          startedAtMs,
          endsAtMs,
          source: 'discovery_trial',
          claimedNow: (data as any).claimedNow === true,
        };
        return validDiscoveryTrial(cleanUser, grant, nowMs) ? grant : null;
      }
      const code = String((error as any)?.code || '');
      const msg = String((error as any)?.message || '');
      const missingRpc =
        code === '42883' ||
        code === 'PGRST202' ||
        /claim_or_get_discovery_trial/i.test(msg);
      if (!missingRpc) {
        return null;
      }
      if (!warnedMissingMigration) {
        warnedMissingMigration = true;
        console.warn('[DiscoveryTrial] Supabase migration 019_discovery_free_trial.sql not yet applied; using local fallback ledger until applied.');
      }
    } catch {
      // Fall through to local ledger only if Supabase RPC isn't installed yet
    }
  }

  // Only allow local fallback for non-test runtime or explicit UUID when Supabase RPC is absent
  if (!UUID_RE.test(cleanUser) && process.env.NODE_ENV === 'production') {
    return null;
  }
  return resolveLocalTrial(cleanUser, deviceHash, autoClaim, nowMs);
}

/** Test-only helper to clear local trial registry between unit tests. */
export function resetLocalDiscoveryTrialsForTest(): void {
  localTrialsByUser.clear();
  localDeviceOwners.clear();
  localLoaded = true;
}
