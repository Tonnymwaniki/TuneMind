import crypto from 'crypto';
import { Router, Request, Response } from 'express';
import { getLiveSupabaseClient, getSupabaseAdminClient } from '../../config/supabase';

import { requireAuth } from '../../middleware/authMiddleware';
import { z } from 'zod';

const router = Router();

const experience = z.strictObject({
  id: z.uuid(),
  experience: z.enum(['loving', 'okay', 'problems']),
  category: z.enum(['bug', 'tracking', 'confusing', 'idea', 'love', 'other']),
  message: z.string().max(2000).regex(/^[^\u0000]*$/u).trim(),
  app_version: z.string().regex(/^[A-Za-z0-9.+_-]{1,40}$/),
  follow_up: z.boolean()
});

// Separate contract so older Help clients cannot accidentally create survey responses.
router.post('/experience', requireAuth, async (req, res) => {
  res.setHeader('Cache-Control', 'private, no-store');
  const input = experience.safeParse(req.body);
  if (!input.success) { res.status(400).json({ error: 'invalid' }); return; }
  const v = input.data;
  try {
    const client = getSupabaseAdminClient();
    if (!client) throw new Error('Unavailable');
    const { data, error } = await client.rpc('submit_listener_feedback', {
      p_owner: req.authUser!.id, p_id: v.id, p_experience: v.experience,
      p_category: v.category, p_message: v.message, p_version: v.app_version,
      p_follow_up: v.follow_up
    });
    if (error) throw error;
    if (data === 'stored') { res.json({ persisted: true, id: v.id }); return; }
    const code = data === 'limited' ? 429 : data === 'conflict' ? 409 :
      data === 'unverified' ? 422 : data === 'unauthorized' ? 401 : data === 'invalid' ? 400 : 503;
    res.status(code).json({ error: code === 503 ? 'unavailable' : data });
  } catch {
    res.status(503).json({ error: 'unavailable' });
  }
});

export interface SupportFeedbackRecord {
  id: string;
  user_id: string;
  user_email: string;
  category: string;
  message: string;
  diagnostics_json: Record<string, unknown>;
  app_version: string;
  status: 'OPEN' | 'REVIEWED';
  created_at: string;
}

const ALLOWED_CATEGORIES = new Set([
  'Bug Report',
  'Player Detection',
  'Voice & Agent',
  'Feature Idea',
  'Account & Privacy',
  'Other'
]);

const MAX_IN_MEMORY_FEEDBACK = 200;
const recentFeedbackBuffer: SupportFeedbackRecord[] = [];
const TEXT_DIAGNOSTICS = ['app_version', 'device', 'android_release'];
const BOOLEAN_DIAGNOSTICS = ['has_notification_access', 'has_mic_permission', 'battery_unrestricted'];

function sanitizeShortString(value: unknown, maxLen: number, fallback = ''): string {
  if (typeof value !== 'string') return fallback;
  const cleaned = value.trim().replace(/\s+/g, ' ');
  return cleaned.length > 0 ? cleaned.slice(0, maxLen) : fallback;
}

/**
 * POST /api/v1/support/feedback
 * Accepts structured user bug reports, player detection feedback, and diagnostics
 * from the Android SupportFeedbackScreen. Verified Bearer token overrides spoofed IDs.
 */
router.post('/feedback', async (req: Request, res: Response) => {
  try {
    const body = (req.body && typeof req.body === 'object') ? req.body as Record<string, unknown> : {};
    const rawMessage = typeof body.message === 'string' ? body.message.trim() : '';

    if (rawMessage.length < 3) {
      res.status(400).json({
        status: 'error',
        error: 'Validation error',
        message: 'Feedback message must be at least 3 characters.'
      });
      return;
    }

    if (rawMessage.length > 4000) {
      res.status(400).json({
        status: 'error',
        error: 'Validation error',
        message: 'Feedback message cannot exceed 4000 characters.'
      });
      return;
    }

    const rawCategory = sanitizeShortString(body.category, 60, 'Other');
    const category = ALLOWED_CATEGORIES.has(rawCategory) ? rawCategory : 'Other';

    const diagnosticsObj: Record<string, unknown> =
      body.diagnostics && typeof body.diagnostics === 'object' && !Array.isArray(body.diagnostics)
        ? body.diagnostics as Record<string, unknown>
        : {};

    const diagnostics: Record<string, unknown> = {};
    for (const key of TEXT_DIAGNOSTICS) {
      const value = sanitizeShortString(diagnosticsObj[key], 100);
      if (value) diagnostics[key] = value;
    }
    for (const key of BOOLEAN_DIAGNOSTICS) {
      if (typeof diagnosticsObj[key] === 'boolean') diagnostics[key] = diagnosticsObj[key];
    }
    if (typeof diagnosticsObj.version_code === 'number' && Number.isSafeInteger(diagnosticsObj.version_code)) {
      diagnostics.version_code = diagnosticsObj.version_code;
    }
    const appVersion = sanitizeShortString(
      diagnosticsObj.app_version ?? body.app_version,
      40,
      ''
    );

    const id = crypto.randomUUID();
    const createdAt = new Date().toISOString();

    const record: SupportFeedbackRecord = {
      id,
      user_id: req.authUser?.id || 'anonymous',
      user_email: req.authUser?.email || '',
      category,
      message: rawMessage,
      diagnostics_json: diagnostics,
      app_version: appVersion,
      status: 'OPEN',
      created_at: createdAt
    };

    let persisted = false;
    const client = getSupabaseAdminClient() || getLiveSupabaseClient();
    if (client) {
      try {
        const { error } = await client
          .from('support_feedback')
          .insert(record);
        if (error) {
          console.warn('[Support API] Supabase insert failed');
        } else {
          persisted = true;
        }
      } catch {
        console.warn('[Support API] Supabase insert failed');
      }
    }

    if (!persisted && (client || process.env.NODE_ENV !== 'development')) {
      res.status(503).json({ status: 'unavailable', message: 'Feedback could not be confirmed. Please retry.' });
      return;
    }
    recentFeedbackBuffer.unshift(record);
    if (recentFeedbackBuffer.length > MAX_IN_MEMORY_FEEDBACK) recentFeedbackBuffer.length = MAX_IN_MEMORY_FEEDBACK;
    console.log(`[Support API] Feedback received (${id}) | persisted=${persisted}`);

    res.status(201).json({
      status: 'received',
      id,
      category,
      persisted,
      created_at: createdAt
    });
  } catch {
    console.error('[Support API] Could not record feedback');
    res.status(500).json({
      status: 'error',
      error: 'Failed to record support feedback'
    });
  }
});

/**
 * GET /api/v1/support/feedback
 * Returns either the caller's own submitted tickets (when authenticated) or dev buffer.
 */
router.get('/feedback', async (req: Request, res: Response) => {
  res.setHeader('Cache-Control', 'private, no-store');
  const isDev = process.env.NODE_ENV === 'development';
  if (!isDev && !req.authUser) {
    res.status(401).json({ error: 'Authentication required to view support tickets.' });
    return;
  }

  const userId = req.authUser?.id;
  const client = getSupabaseAdminClient() || getLiveSupabaseClient();

  if (client && userId) {
    try {
      const { data, error } = await client
        .from('support_feedback')
        .select('id, category, message, app_version, status, created_at')
        .eq('user_id', userId)
        .order('created_at', { ascending: false })
        .limit(25);
      if (!error && Array.isArray(data)) {
        res.json({ status: 'ok', tickets: data });
        return;
      }
    } catch {
      console.warn('[Support API] Failed querying Supabase tickets');
    }
  }

  const filtered = userId
    ? recentFeedbackBuffer.filter(r => r.user_id === userId)
    : recentFeedbackBuffer.slice(0, 25);

  res.json({
    status: 'ok',
    tickets: filtered.map(({ id, category, message, app_version, status, created_at }) => ({
      id,
      category,
      message,
      app_version,
      status,
      created_at
    }))
  });
});

export default router;
