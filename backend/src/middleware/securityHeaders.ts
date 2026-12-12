import { Request, Response, NextFunction } from 'express';

/**
 * Production security headers and CORS policy middleware.
 * Protects HTTP routes against MIME sniffing, framing/clickjacking,
 * overly broad referrer leakage, and handles CORS preflight cleanly.
 */
export function securityHeaders(req: Request, res: Response, next: NextFunction): void {
  const origin = req.get('Origin');
  const origins = new Set(['https://tunemind.co']);
  for (const configured of (process.env.CORS_ALLOWED_ORIGIN || '').split(',')) {
    const candidate = configured.trim();
    if (/^https?:\/\/[^*/?#]+$/.test(candidate)) origins.add(candidate);
  }
  const allowed = origin && (
    origins.has(origin) ||
    (process.env.NODE_ENV !== 'production' && /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(origin))
  );

  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader(
    'Content-Security-Policy',
    "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: https:; frame-ancestors 'none'; base-uri 'self'; form-action 'self'"
  );
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('X-XSS-Protection', '0');
  res.setHeader('Permissions-Policy', 'camera=(), microphone=(self), geolocation=()');
  res.setHeader('Cross-Origin-Resource-Policy', 'cross-origin');

  if (req.secure) {
    res.setHeader('Strict-Transport-Security', 'max-age=31536000');
  }

  res.vary('Origin');
  if (allowed) {
    res.setHeader('Access-Control-Allow-Origin', origin);
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, PUT, PATCH, DELETE, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization, X-Requested-With, X-Spotify-Access-Token');
    res.setHeader('Access-Control-Max-Age', '600');
  }

  if (req.method === 'OPTIONS') {
    res.status(origin && !allowed ? 403 : 204).end();
    return;
  }

  next();
}
