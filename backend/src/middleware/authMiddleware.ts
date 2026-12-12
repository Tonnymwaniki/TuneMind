import crypto from 'crypto';
import { Request, Response, NextFunction } from 'express';
import { getLiveSupabaseClient, getSupabaseAdminClient } from '../config/supabase';
import { SupabaseIntelligenceStore } from '../domain/storage/SupabaseIntelligenceStore';
import { recordAuthAuditEvent } from './authAuditLogger';

export interface AuthenticatedUser {
  id: string;
  email?: string;
  provider?: string;
}

declare global {
  namespace Express {
    interface Request {
      authUser?: AuthenticatedUser;
    }
  }
}

interface CachedTokenEntry {
  user: AuthenticatedUser;
  expiresAtMs: number;
}

const TOKEN_CACHE_TTL_MS = 60_000;
const MAX_CACHE_ENTRIES = 10_000;
const verifiedTokenCache = new Map<string, CachedTokenEntry>();

function base64UrlDecodeToBuffer(segment: string): Buffer {
  const padded = segment.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (segment.length % 4)) % 4);
  return Buffer.from(padded, 'base64');
}

/**
 * Verifies a Supabase HS256 JWT locally using SUPABASE_JWT_SECRET (0ms network cost during traffic spikes).
 * Returns null cleanly if secret is not configured or token uses asymmetric signing (falls back to Supabase Auth API).
 */
function tryVerifySupabaseHs256Locally(token: string): CachedTokenEntry | 'INVALID' | null {
  const jwtSecret = (process.env.SUPABASE_JWT_SECRET || '').trim();
  if (!jwtSecret) return null;

  const parts = token.split('.');
  if (parts.length !== 3) return 'INVALID';

  try {
    const header = JSON.parse(base64UrlDecodeToBuffer(parts[0]).toString('utf8'));
    if (!header || header.alg !== 'HS256') {
      return null; // Let Supabase HTTP verifier handle ES256/RS256 tokens
    }

    const expectedSig = crypto
      .createHmac('sha256', jwtSecret)
      .update(`${parts[0]}.${parts[1]}`)
      .digest();
    const actualSig = base64UrlDecodeToBuffer(parts[2]);
    if (expectedSig.length !== actualSig.length || !crypto.timingSafeEqual(expectedSig, actualSig)) {
      return 'INVALID';
    }

    const payload = JSON.parse(base64UrlDecodeToBuffer(parts[1]).toString('utf8'));
    const expiresAtMs = typeof payload?.exp === 'number' ? payload.exp * 1000 : NaN;
    if (!Number.isFinite(expiresAtMs) || expiresAtMs <= Date.now() ||
        (payload.nbf !== undefined && (typeof payload.nbf !== 'number' || payload.nbf * 1000 > Date.now())) ||
        (payload.role !== undefined && payload.role !== 'authenticated')) {
      return 'INVALID';
    }

    const uid = typeof payload?.sub === 'string' ? payload.sub.trim() : '';
    if (!uid) return 'INVALID';

    return {
      expiresAtMs,
      user: {
        id: uid,
        email: typeof payload?.email === 'string' ? payload.email.trim().toLowerCase() : undefined,
        provider: typeof payload?.app_metadata?.provider === 'string'
          ? payload.app_metadata.provider
          : undefined
      }
    };
  } catch {
    return null;
  }
}

function hashToken(token: string): string {
  return crypto.createHash('sha256').update(token).digest('hex');
}

function cacheVerifiedToken(key: string, user: AuthenticatedUser, tokenExpiryMs: number): void {
  const now = Date.now();
  if (!Number.isFinite(tokenExpiryMs) || tokenExpiryMs <= now) return;
  verifiedTokenCache.delete(key);
  if (verifiedTokenCache.size >= MAX_CACHE_ENTRIES) {
    const oldestKey = verifiedTokenCache.keys().next().value;
    if (oldestKey) verifiedTokenCache.delete(oldestKey);
  }
  verifiedTokenCache.set(key, { user, expiresAtMs: Math.min(tokenExpiryMs, now + TOKEN_CACHE_TTL_MS) });
}

export function clearAuthCacheForTests(): void {
  verifiedTokenCache.clear();
}

export function extractBearerToken(req: Request): string | null {
  const authHeader = req.headers.authorization || req.headers.Authorization;
  return parseBearerAuthorization(authHeader);
}

export function parseBearerAuthorization(authHeader: unknown): string | null {
  if (typeof authHeader !== 'string') return null;
  const trimmed = authHeader.trim();
  if (!trimmed.toLowerCase().startsWith('bearer ')) return null;
  const token = trimmed.slice(7).trim();
  return token.length > 0 && token.length <= 8192 ? token : null;
}

export async function verifySupabaseJwt(token: string): Promise<{
  user: AuthenticatedUser | null;
  serverConfigured: boolean;
}> {
  const key = hashToken(token);
  const now = Date.now();
  const cached = verifiedTokenCache.get(key);
  if (cached && cached.expiresAtMs > now) {
    return { user: cached.user, serverConfigured: true };
  }

  const localResult = tryVerifySupabaseHs256Locally(token);
  if (localResult === 'INVALID') {
    verifiedTokenCache.delete(key);
    return { user: null, serverConfigured: true };
  }
  if (localResult) {
    cacheVerifiedToken(key, localResult.user, localResult.expiresAtMs);
    return { user: localResult.user, serverConfigured: true };
  }

  const client = getSupabaseAdminClient() || getLiveSupabaseClient();
  if (!client) {
    return { user: null, serverConfigured: false };
  }

  try {
    const { data, error } = await client.auth.getUser(token);
    if (error || !data?.user?.id) {
      verifiedTokenCache.delete(key);
      return { user: null, serverConfigured: true };
    }

    const user: AuthenticatedUser = {
      id: data.user.id,
      email: data.user.email ? data.user.email.trim().toLowerCase() : undefined,
      provider: typeof data.user.app_metadata?.provider === 'string'
        ? data.user.app_metadata.provider
        : undefined
    };

    // Read the already verified token's expiry solely to bound caching.
    const expiry = JSON.parse(base64UrlDecodeToBuffer(token.split('.')[1]).toString('utf8')).exp;
    if (typeof expiry !== 'number' || !Number.isFinite(expiry * 1000) || expiry * 1000 <= Date.now()) {
      return { user: null, serverConfigured: true };
    }
    cacheVerifiedToken(key, user, expiry * 1000);

    return { user, serverConfigured: true };
  } catch {
    console.warn('[AuthMiddleware] Token verification failed');
    return { user: null, serverConfigured: true };
  }
}

/**
 * Verifies Authorization: Bearer <jwt> when provided and attaches req.authUser,
 * while allowing unauthenticated guest or local-dev requests to proceed.
 */
export async function optionalAuth(req: Request, _res: Response, next: NextFunction): Promise<void> {
  const token = extractBearerToken(req);
  if (!token) {
    next();
    return;
  }

  const { user } = await verifySupabaseJwt(token);
  if (user) {
    req.authUser = user;
  }
  next();
}

/**
 * Enforces a verified Supabase Bearer JWT on protected endpoints (e.g. account deletion).
 */
export async function requireAuth(req: Request, res: Response, next: NextFunction): Promise<void> {
  const token = extractBearerToken(req);
  if (!token) {
    recordAuthAuditEvent(req, 'AUTH_FAILURE', { reason: 'missing_bearer_token' });
    res.status(401).json({
      error: 'Unauthorized',
      message: 'Authorization Bearer token is required.'
    });
    return;
  }

  const { user, serverConfigured } = await verifySupabaseJwt(token);
  if (!serverConfigured) {
    res.status(503).json({
      error: 'AuthUnavailable',
      message: 'Supabase authentication is not configured on the server.'
    });
    return;
  }

  if (!user) {
    recordAuthAuditEvent(req, 'AUTH_FAILURE', { reason: 'invalid_or_expired_jwt' });
    res.status(401).json({
      error: 'Unauthorized',
      message: 'Invalid or expired authentication session.'
    });
    return;
  }

  req.authUser = user;
  next();
}

/**
 * Enforces a verified Supabase Bearer JWT in production (`NODE_ENV === 'production'`),
 * while allowing unauthenticated local development and Jest test runs.
 */
export async function requireAuthInProduction(req: Request, res: Response, next: NextFunction): Promise<void> {
  if (process.env.NODE_ENV !== 'production') {
    await optionalAuth(req, res, next);
    return;
  }
  await requireAuth(req, res, next);
}

/**
 * Resolves the effective user identifier for data queries/writes.
 * When a verified JWT is present, authenticated identity always takes precedence
 * over spoofable body/query user_id or user_email fields.
 */
export function resolveEffectiveUserIdentity(
  req: Request,
  rawUserId?: string,
  rawUserEmail?: string
): { userId: string; userEmail: string; isAuthenticated: boolean } {
  if (req.authUser?.id) {
    return {
      userId: req.authUser.id,
      userEmail: req.authUser.email || '',
      isAuthenticated: true
    };
  }

  return {
    userId: SupabaseIntelligenceStore.normalizeUserId(rawUserId, rawUserEmail),
    userEmail: (rawUserEmail || '').trim().toLowerCase(),
    isAuthenticated: false
  };
}
