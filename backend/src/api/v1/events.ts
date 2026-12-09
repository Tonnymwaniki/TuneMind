import { Router, Request, Response } from 'express';
import { EventIngestionService } from '../../domain/events/EventIngestionService';
import { requireAuthInProduction } from '../../middleware/authMiddleware';

const router = Router();
const ingestionService = new EventIngestionService();

/**
 * POST /api/v1/events
 *
 * Accepts batches or single raw ListeningEvents from the phone/companion client.
 *
 * Accepted payloads:
 *   - { "events": [ ListeningEvent, ... ] }
 *   - [ ListeningEvent, ... ]
 *   - { eventId: "...", mediaSource: "...", ... } (single event)
 */
router.post('/', requireAuthInProduction, async (req: Request, res: Response) => {
  let eventBatch: unknown[];

  const body = req.body as any;

  if (!body) {
    res.status(400).json({ error: 'Request body cannot be empty' });
    return;
  }

  if (Array.isArray(body)) {
    eventBatch = body;
  } else if (Array.isArray(body.events)) {
    eventBatch = body.events;
  } else if (typeof body === 'object' && (body.mediaSource || body.eventType || body.track)) {
    // Single event payload
    eventBatch = [body];
  } else {
    res.status(400).json({ error: 'Request body must be { "events": [...] } or a valid event object' });
    return;
  }

  if (eventBatch.length === 0) {
    res.status(200).json({ accepted: [], rejected: [] });
    return;
  }

  if (eventBatch.length > 500) {
    res.status(400).json({ error: 'Batch size exceeds maximum of 500 events.' });
    return;
  }

  try {
    const result = await ingestionService.ingestBatch(eventBatch, req.authUser?.id);
    console.log(`[POST /api/v1/events] Ingested ${result.accepted.length} event(s), rejected: ${result.rejected.length}`);
    res.status(200).json(result);
  } catch (err) {
    console.error('[POST /api/v1/events] Unhandled error:', err);
    res.status(500).json({ error: 'Internal server error' });
  }
});

/**
 * GET /api/v1/events
 *
 * Returns stored raw events (most recent first) for live stream visualization and debugging.
 */
router.get('/', requireAuthInProduction, (req: Request, res: Response) => {
  res.setHeader('Cache-Control', 'private, no-store');
  const store = ingestionService.getStore();
  const allEvents = store.listAll();
  const limit = Math.min(200, Math.max(1, parseInt(req.query['limit'] as string, 10) || 100));
  const offset = Math.max(0, parseInt(req.query['offset'] as string, 10) || 0);
  const userId = req.authUser?.id || (req.query['userId'] as string | undefined);

  let filtered = allEvents;
  if (userId && (req.authUser?.id || userId !== 'all')) {
    filtered = filtered.filter(e => e.user_id === userId);
  }

  // Reverse so newest events appear first, with strict offset + limit pagination
  const reversed = [...filtered].reverse().slice(offset, offset + limit);

  res.json({
    total: filtered.length,
    returned: reversed.length,
    has_more: offset + reversed.length < filtered.length,
    next_offset: offset + reversed.length,
    events: reversed
  });
});

/**
 * DELETE /api/v1/events
 *
 * Clears the caller's events. The unauthenticated development reset is for local tests.
 */
router.delete('/', (req: Request, res: Response) => {
  const isDev = process.env['NODE_ENV'] === 'development';
  if (!isDev && !req.authUser) {
    res.status(403).json({
      error: 'Forbidden',
      message: 'Purging telemetry events requires authentication or development mode.'
    });
    return;
  }

  try {
    const store = ingestionService.getStore();
    if (req.authUser) store.deleteByUserIds([req.authUser.id]);
    else store.clear();
    res.json({ status: 'ok', message: 'Telemetry events deleted.' });
  } catch {
    res.status(503).json({ error: 'Could not delete telemetry events.' });
  }
});

export default router;
export { ingestionService };
