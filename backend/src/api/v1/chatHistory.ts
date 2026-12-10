import { Router } from 'express';
import { z } from 'zod';
import { getSupabaseAdminClient } from '../../config/supabase';
import { requireAuth } from '../../middleware/authMiddleware';
import { requirePremium } from '../../middleware/requirePremium';

const router = Router();
const pageSize = 10;
const publicColumns = 'id,revision,mutation_id,document,deleted';
const message = z.object({
  id: z.string().uuid(),
  parent_id: z.string().uuid().nullable().optional(),
  is_user: z.boolean(),
  text: z.string().max(24_000),
  timestamp_ms: z.number().int().nonnegative(),
}).passthrough();

const document = z.object({
  id: z.string().uuid(),
  title: z.string().trim().min(1).max(80),
  created_at_ms: z.number().int().nonnegative(),
  updated_at_ms: z.number().int().nonnegative(),
  active_leaf_id: z.string().uuid(),
  messages: z.array(message).min(1).max(500),
}).refine((thread) => {
  const seen = new Set<string>();
  for (const node of thread.messages) {
    if (seen.has(node.id) || (node.parent_id && !seen.has(node.parent_id))) return false;
    seen.add(node.id);
  }
  return seen.has(thread.active_leaf_id);
});

const mutation = z.object({
  revision: z.number().int().nonnegative().max(Number.MAX_SAFE_INTEGER),
  mutation_id: z.string().uuid(),
  document: document.nullable(),
});

const preferences = z.object({
  show_activity: z.boolean().optional(),
  show_summary: z.boolean().optional(),
  region: z.string().regex(/^(GLOBAL|[A-Z]{2})$/).optional(),
});
const optionalTrackText = z.string().max(600).optional();
const journeyDocument = z.object({
  id: z.string().uuid(),
  title: z.string().trim().min(1).max(160),
  position: z.number().int().min(0).max(30),
  tracks: z.array(z.object({
    title: z.string().trim().min(1).max(400),
    artist: z.string().max(400),
    album: optionalTrackText,
    album_art_url: optionalTrackText,
    genre: optionalTrackText,
    reason: optionalTrackText,
    spotify_uri: z.string().regex(/^spotify:track:[A-Za-z0-9]{22}$/).optional(),
    ytm_video_id: z.string().regex(/^[A-Za-z0-9_-]{11}$/).optional(),
    track_id: optionalTrackText,
    duration_ms: z.number().int().nonnegative().optional(),
    provenance_label: optionalTrackText,
    is_ai_inferred: z.boolean().optional()
  })).min(1).max(30),
}).refine(journey => journey.position <= journey.tracks.length);
const journeyMutation = mutation.extend({ document: journeyDocument });
const journeyColumns = 'revision,mutation_id,document';
const moment = z.object({
  id: z.string().uuid(),
  title: z.string().trim().min(1).max(160),
  note: z.string().trim().min(1).max(1200),
  happened_on: z.iso.date().nullable().optional(),
});

router.use((_req, res, next) => {
  res.setHeader('Cache-Control', 'private, no-store');
  next();
}, requireAuth);

router.get('/conversations', async (req, res) => {
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Chat history is unavailable.' }); return; }
  const offset = z.coerce.number().int().nonnegative().max(100_000).catch(0).parse(req.query.offset);
  const { data, error } = await db.from('chat_conversations').select(publicColumns)
    .eq('user_id', req.authUser!.id).order('id').range(offset, offset + pageSize - 1);
  if (error) { res.status(503).json({ error: 'Could not load chat history.' }); return; }
  res.json({ conversations: data, next_offset: data.length === pageSize ? offset + pageSize : null });
});

router.delete('/conversations', async (req, res) => {
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Chat history is unavailable.' }); return; }
  const { error } = await db.rpc('clear_chat_conversations', { p_user_id: req.authUser!.id });
  if (error) { res.status(503).json({ error: 'Could not clear chat history.' }); return; }
  res.json({ deleted: true });
});

router.put('/conversations/:id', async (req, res) => {
  const id = z.string().uuid().safeParse(req.params.id);
  const input = mutation.safeParse(req.body);
  if (!id.success || !input.success || (input.data.document && input.data.document.id !== id.data)) {
    res.status(400).json({ error: 'Invalid conversation.' });
    return;
  }
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Chat history is unavailable.' }); return; }
  const { revision, mutation_id, document: thread } = input.data;
  if (Buffer.byteLength(JSON.stringify(thread)) > 1_000_000) {
    res.status(413).json({ error: 'This conversation is too large to sync.' });
    return;
  }
  const { data, error } = await db.rpc('save_chat_conversation', {
    p_user_id: req.authUser!.id, p_id: id.data, p_revision: revision,
    p_mutation_id: mutation_id, p_document: thread, p_deleted: thread === null,
  }).select(publicColumns).maybeSingle();
  if (error) { res.status(503).json({ error: 'Could not save the conversation.' }); return; }
  res.status(data?.mutation_id === mutation_id ? 200 : 409).json({ conversation: data });
});

router.get('/settings', async (req, res) => {
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Chat settings are unavailable.' }); return; }
  const { data, error } = await db.from('chat_preferences').select('show_activity,show_summary,region')
    .eq('user_id', req.authUser!.id).maybeSingle();
  if (error) { res.status(503).json({ error: 'Could not load Chat settings.' }); return; }
  res.json(data ?? { show_activity: true, show_summary: false, region: 'GLOBAL' });
});

router.put('/settings', async (req, res) => {
  const input = preferences.safeParse(req.body);
  if (!input.success) { res.status(400).json({ error: 'Invalid Chat settings.' }); return; }
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Chat settings are unavailable.' }); return; }
  const { data, error } = await db.from('chat_preferences')
    .upsert({ user_id: req.authUser!.id, ...input.data }, { onConflict: 'user_id' })
    .select('show_activity,show_summary,region').single();
  if (error) { res.status(503).json({ error: 'Could not save Chat settings.' }); return; }
  res.json(data);
});

router.get('/journey', requirePremium, async (req, res) => {
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Journey sync is unavailable.' }); return; }
  const { data, error } = await db.from('chat_listening_journeys').select(journeyColumns)
    .eq('user_id', req.authUser!.id).maybeSingle();
  if (error) { res.status(503).json({ error: 'Could not load the listening journey.' }); return; }
  res.json({ journey: data });
});

router.put('/journey', requirePremium, async (req, res) => {
  const input = journeyMutation.safeParse(req.body);
  if (!input.success) { res.status(400).json({ error: 'Invalid listening journey.' }); return; }
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Journey sync is unavailable.' }); return; }
  const { data, error } = await db.rpc('save_chat_listening_journey', {
    p_user_id: req.authUser!.id,
    p_revision: input.data.revision,
    p_mutation_id: input.data.mutation_id,
    p_document: input.data.document,
  }).select(journeyColumns).maybeSingle();
  if (error) { res.status(503).json({ error: 'Could not save the listening journey.' }); return; }
  res.status(data?.mutation_id === input.data.mutation_id ? 200 : 409).json({ journey: data });
});

router.get('/moments', async (req, res) => {
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Music moments are unavailable.' }); return; }
  const offset = z.coerce.number().int().nonnegative().max(100_000).catch(0).parse(req.query.offset);
  const { data, error } = await db.from('chat_music_moments').select('id,title,note,happened_on,created_at')
    .eq('user_id', req.authUser!.id).order('id').range(offset, offset + pageSize - 1);
  if (error) { res.status(503).json({ error: 'Could not load music moments.' }); return; }
  res.json({ moments: data, next_offset: data.length === pageSize ? offset + pageSize : null });
});

router.put('/moments', async (req, res) => {
  const input = moment.safeParse(req.body);
  if (!input.success) { res.status(400).json({ error: 'Enter a title and note with an optional date.' }); return; }
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Music moments are unavailable.' }); return; }
  const { error } = await db.from('chat_music_moments').upsert({
    ...input.data, user_id: req.authUser!.id,
  }, { onConflict: 'user_id,id' });
  if (error) { res.status(503).json({ error: 'Could not save the moment.' }); return; }
  res.json({ saved: true });
});

router.delete('/moments/:id', async (req, res) => {
  const id = z.string().uuid().safeParse(req.params.id);
  if (!id.success) { res.status(400).json({ error: 'Invalid moment.' }); return; }
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Music moments are unavailable.' }); return; }
  const { error } = await db.from('chat_music_moments').delete()
    .eq('id', id.data).eq('user_id', req.authUser!.id);
  if (error) { res.status(503).json({ error: 'Could not delete that moment.' }); return; }
  res.json({ deleted: true });
});

router.put('/community', async (req, res) => {
  const input = moment.extend({ note: z.string().trim().min(1).max(500) }).safeParse(req.body);
  if (!input.success) { res.status(400).json({ error: 'Enter a song title and a memory up to 500 characters.' }); return; }
  const db = getSupabaseAdminClient();
  if (!db) { res.status(503).json({ error: 'Community memories are unavailable.' }); return; }
  const { data, error } = await db.rpc('submit_chat_community_memory', {
    p_user_id: req.authUser!.id, p_id: input.data.id, p_title: input.data.title, p_note: input.data.note,
  });
  if (error) { res.status(503).json({ error: 'Could not submit the memory.' }); return; }
  if (data !== true) { res.status(429).json({ error: 'Daily community submission limit reached.' }); return; }
  res.status(202).json({ status: 'pending_review' });
});

export default router;
