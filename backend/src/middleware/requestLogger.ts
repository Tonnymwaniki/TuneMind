import { Request, Response, NextFunction } from 'express';

/**
 * Simple request logger middleware.
 * Phase 1: Logs method, path, and response status.
 */
export function requestLogger(req: Request, res: Response, next: NextFunction): void {
  const start = Date.now();
  // Express rewrites req.path while a mounted router is handling the request.
  const path = req.path.replace(/(\/api\/v1\/checkout\/payhero\/callback)\/[^/]+/i, '$1/[redacted]');
  res.on('finish', () => {
    const ms = Date.now() - start;
    console.log(`${req.method} ${path} → ${res.statusCode} (${ms}ms)`);
  });
  next();
}
