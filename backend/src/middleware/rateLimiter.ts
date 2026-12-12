import { Request, Response, NextFunction } from 'express';

export interface RateLimiterOptions {
  windowMs: number;
  max: number;
  keyPrefix?: string;
  message?: string;
  skipWhenEnvDisabled?: boolean;
  keyGenerator?: (req: Request) => string;
}

interface RateBucket {
  count: number;
  resetAt: number;
}

const MAX_BUCKET_ENTRIES = 5000;

function extractClientIp(req: Request): string {
  // Rely on Express's req.ip (governed by app.set('trust proxy', 1)) rather than trusting raw X-Forwarded-For headers
  return req.ip || req.socket?.remoteAddress || 'unknown';
}

/**
 * In-memory fixed-window rate limiter by verified account or client IP.
 * Suitable for single-instance Render deployments with bounded memory cleanup.
 */
export function createRateLimiter(options: RateLimiterOptions) {
  const windowMs = Math.max(1000, options.windowMs);
  const max = Math.max(1, options.max);
  const keyPrefix = options.keyPrefix || 'global';
  const message = options.message || 'Too many requests. Please slow down and try again shortly.';
  const buckets = new Map<string, RateBucket>();
  let nextSweepAt = 0;

  const pruneExpired = (now: number) => {
    for (const [k, bucket] of buckets.entries()) {
      if (bucket.resetAt <= now) {
        buckets.delete(k);
      }
    }
  };

  return (req: Request, res: Response, next: NextFunction): void => {
    if (process.env.NODE_ENV !== 'production' && options.skipWhenEnvDisabled !== false && process.env.DISABLE_RATE_LIMIT === 'true') {
      next();
      return;
    }

    const now = Date.now();
    if (now >= nextSweepAt) {
      pruneExpired(now);
      nextSweepAt = now + Math.min(windowMs, 5_000);
    }

    const subjectKey = options.keyGenerator
      ? options.keyGenerator(req)
      : (req.authUser?.id ? `user:${req.authUser.id}` : `ip:${extractClientIp(req)}`);
    const key = `${keyPrefix}:${subjectKey}`;
    let bucket = buckets.get(key);
    if (!bucket && buckets.size >= MAX_BUCKET_ENTRIES) {
      const retry = Math.max(1, Math.ceil((nextSweepAt - now) / 1000));
      res.setHeader('Retry-After', String(retry));
      res.status(429).json({ error: 'Too many requests', message, retry_after_seconds: retry });
      return;
    }
    if (!bucket || bucket.resetAt <= now) {
      bucket = { count: 0, resetAt: now + windowMs };
      buckets.set(key, bucket);
    }

    bucket.count += 1;

    const remaining = Math.max(0, max - bucket.count);
    const resetSeconds = Math.max(1, Math.ceil((bucket.resetAt - now) / 1000));

    res.setHeader('X-RateLimit-Limit', String(max));
    res.setHeader('X-RateLimit-Remaining', String(remaining));
    res.setHeader('X-RateLimit-Reset', String(Math.ceil(bucket.resetAt / 1000)));

    if (bucket.count > max) {
      res.setHeader('Retry-After', String(resetSeconds));
      res.status(429).json({
        error: 'Too many requests',
        message,
        retry_after_seconds: resetSeconds
      });
      return;
    }

    next();
  };
}
