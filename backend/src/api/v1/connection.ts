import crypto from 'node:crypto';
import { Router, type Request, type Response } from 'express';
import { z } from 'zod';
import { createRateLimiter } from '../../middleware/rateLimiter';
import { getSupabaseAdminClient } from '../../config/supabase';

const MIN_PLAYS_FOR_COMPAT = 10;
const MIN_CIRCLE_MEMBERS_FOR_AGGREGATE = 3;
const DEFAULT_MAX_CIRCLE_MEMBERS = 20;

const weightedItemSchema = z
  .object({
    key: z.string().min(1).max(80),
    label: z.string().min(1).max(100),
    weight: z.number().positive().max(100_000),
  })
  .strict();

const dnaVectorSchema = z
  .object({
    exploration: z.number().min(0).max(100),
    repetition: z.number().min(0).max(100),
    artistLoyalty: z.number().min(0).max(100),
    diversity: z.number().min(0).max(100),
    rediscovery: z.number().min(0).max(100),
    consistency: z.number().min(0).max(100),
  })
  .strict();

// Strictly derived summary snapshot — NEVER accepts raw listening logs, timestamps, or PII.
const derivedSummarySchema = z
  .object({
    totalPlays: z.number().int().min(0).max(1_000_000),
    totalMinutes: z.number().int().min(0).max(1_000_000).default(0),
    topArtists: z.array(weightedItemSchema).max(60),
    topSongs: z.array(weightedItemSchema).max(60),
    topGenres: z.array(weightedItemSchema).max(30).default([]),
    dna: dnaVectorSchema.optional(),
  })
  .strict();

const createInviteSchema = z
  .object({
    displayName: z.string().max(36).optional(),
    periodLabel: z.string().min(1).max(64).default('Last 30 Days'),
    expiresInDays: z.number().int().min(1).max(30).default(7),
    explicitConsent: z.literal(true),
    summary: derivedSummarySchema,
  })
  .strict();

const acceptInviteSchema = z
  .object({
    displayName: z.string().max(36).optional(),
    explicitConsent: z.literal(true),
    summary: derivedSummarySchema,
  })
  .strict();

const createCircleSchema = z
  .object({
    name: z.string().min(2).max(48),
    displayName: z.string().max(36).optional(),
    maxMembers: z.number().int().min(3).max(50).default(DEFAULT_MAX_CIRCLE_MEMBERS),
    explicitConsent: z.literal(true),
    summary: derivedSummarySchema.optional(),
  })
  .strict();

const joinCircleSchema = z
  .object({
    displayName: z.string().max(36).optional(),
    explicitConsent: z.literal(true),
    summary: derivedSummarySchema.optional(),
  })
  .strict();

const ALLOWED_RETENTION_EVENTS = [
  'first_observation_recorded',
  'first_daily_insight_viewed',
  'daily_insight_viewed',
  'widget_pinned',
  'widget_app_open',
  'time_machine_opened',
  'historical_memory_interaction',
  'compatibility_invite_created',
  'compatibility_invite_accepted',
  'compatibility_completed',
  'compatibility_card_exported',
  'circle_created',
  'circle_joined',
  'circle_summary_viewed',
  'artist_journey_viewed',
  'artist_milestone_exported',
  'discovery_preference_changed',
  'recommendation_feedback',
  'foreground_session_start',
] as const;

const retentionEventSchema = z
  .object({
    eventType: z.enum(ALLOWED_RETENTION_EVENTS),
    surface: z.string().max(40).optional(),
    metadataTag: z.string().max(64).optional(),
  })
  .strict();

export type DerivedSummary = z.infer<typeof derivedSummarySchema>;

function weightedJaccard(a: z.infer<typeof weightedItemSchema>[], b: z.infer<typeof weightedItemSchema>[]): number {
  const mapA = new Map<string, number>();
  const mapB = new Map<string, number>();
  const sumA = a.reduce((s, x) => s + x.weight, 0) || 1;
  const sumB = b.reduce((s, x) => s + x.weight, 0) || 1;
  a.forEach((x) => mapA.set(x.key.toLowerCase(), (mapA.get(x.key.toLowerCase()) ?? 0) + x.weight / sumA));
  b.forEach((x) => mapB.set(x.key.toLowerCase(), (mapB.get(x.key.toLowerCase()) ?? 0) + x.weight / sumB));
  const keys = new Set([...mapA.keys(), ...mapB.keys()]);
  if (!keys.size) return 0;
  let minSum = 0;
  let maxSum = 0;
  for (const k of keys) {
    const va = mapA.get(k) ?? 0;
    const vb = mapB.get(k) ?? 0;
    minSum += Math.min(va, vb);
    maxSum += Math.max(va, vb);
  }
  return maxSum > 0 ? minSum / maxSum : 0;
}

function dnaCosineSimilarity(a: z.infer<typeof dnaVectorSchema>, b: z.infer<typeof dnaVectorSchema>): number {
  const va = [a.exploration, a.repetition, a.artistLoyalty, a.diversity, a.rediscovery, a.consistency];
  const vb = [b.exploration, b.repetition, b.artistLoyalty, b.diversity, b.rediscovery, b.consistency];
  let dot = 0;
  let magA = 0;
  let magB = 0;
  for (let i = 0; i < va.length; i++) {
    dot += va[i] * vb[i];
    magA += va[i] * va[i];
    magB += vb[i] * vb[i];
  }
  const denom = Math.sqrt(magA) * Math.sqrt(magB);
  return denom > 0 ? Math.max(0, Math.min(1, dot / denom)) : 0;
}

/**
 * Transparent, versioned Musical Compatibility calculation (compat-v1.0).
 *
 * Provisional weights: Artist 35%, Song 30%, Genre 15%, Musical DNA 20%.
 * Renormalizes automatically when optional Genre or DNA dimensions are absent.
 * Never returns a misleading score when either user has < 10 observed plays.
 */
export function computeMusicalCompatibility(a: DerivedSummary, b: DerivedSummary) {
  if (a.totalPlays < MIN_PLAYS_FOR_COMPAT || b.totalPlays < MIN_PLAYS_FOR_COMPAT) {
    return {
      modelVersion: 'compat-v1.0',
      sufficientData: false,
      score: null,
      note: `Both listeners need at least ${MIN_PLAYS_FOR_COMPAT} observed plays for a reliable comparison.`,
      sharedArtists: [],
      sharedSongs: [],
      sharedGenres: [],
      discoveriesForA: [],
      discoveriesForB: [],
      dimensions: {},
    };
  }

  const artistSim = weightedJaccard(a.topArtists, b.topArtists);
  const songSim = weightedJaccard(a.topSongs, b.topSongs);
  const hasGenres = a.topGenres.length >= 2 && b.topGenres.length >= 2;
  const genreSim = hasGenres ? weightedJaccard(a.topGenres, b.topGenres) : null;
  const hasDna = Boolean(a.dna && b.dna);
  const dnaSim = hasDna ? dnaCosineSimilarity(a.dna!, b.dna!) : null;

  let wArtist = 0.35;
  let wSong = 0.30;
  let wGenre = hasGenres ? 0.15 : 0;
  let wDna = hasDna ? 0.20 : 0;
  const totalW = wArtist + wSong + wGenre + wDna;
  wArtist /= totalW;
  wSong /= totalW;
  wGenre /= totalW;
  wDna /= totalW;

  const rawScore =
    artistSim * wArtist +
    songSim * wSong +
    (genreSim ?? 0) * wGenre +
    (dnaSim ?? 0) * wDna;
  const score = Math.round(Math.max(0, Math.min(1, rawScore)) * 100);

  const bArtistKeys = new Set(b.topArtists.map((x) => x.key.toLowerCase()));
  const sharedArtists = a.topArtists
    .filter((x) => bArtistKeys.has(x.key.toLowerCase()))
    .map((x) => x.label)
    .slice(0, 10);

  const bSongKeys = new Set(b.topSongs.map((x) => x.key.toLowerCase()));
  const aSongKeys = new Set(a.topSongs.map((x) => x.key.toLowerCase()));
  const sharedSongs = a.topSongs
    .filter((x) => bSongKeys.has(x.key.toLowerCase()))
    .map((x) => x.label)
    .slice(0, 10);

  const bGenreKeys = new Set(b.topGenres.map((x) => x.key.toLowerCase()));
  const sharedGenres = a.topGenres
    .filter((x) => bGenreKeys.has(x.key.toLowerCase()))
    .map((x) => x.label)
    .slice(0, 8);

  const discoveriesForA = b.topSongs.filter((x) => !aSongKeys.has(x.key.toLowerCase())).slice(0, 5).map((x) => x.label);
  const discoveriesForB = a.topSongs.filter((x) => !bSongKeys.has(x.key.toLowerCase())).slice(0, 5).map((x) => x.label);

  return {
    modelVersion: 'compat-v1.0',
    sufficientData: true,
    score,
    note: 'Represents observed musical similarity only — not personality or relationship compatibility.',
    sharedArtists,
    sharedSongs,
    sharedGenres,
    discoveriesForA,
    discoveriesForB,
    dimensions: {
      artistSimilarityPct: Math.round(artistSim * 100),
      songSimilarityPct: Math.round(songSim * 100),
      genreSimilarityPct: genreSim !== null ? Math.round(genreSim * 100) : null,
      dnaSimilarityPct: dnaSim !== null ? Math.round(dnaSim * 100) : null,
      explorationDiff: hasDna ? Math.round(a.dna!.exploration - b.dna!.exploration) : null,
      repetitionDiff: hasDna ? Math.round(a.dna!.repetition - b.dna!.repetition) : null,
    },
  };
}

// In-memory mirrors for local/test runs alongside Supabase persistence
const memInvites = new Map<string, any>();
const memComparisons = new Map<string, any>();
const memCircles = new Map<string, any>();
const memCircleMembers = new Map<string, any[]>();
const memCircleInvites = new Map<string, any>();
const memRetentionEvents: Array<{ event_type: string; surface: string | null; metadata_tag: string | null; created_at: string }> = [];

function resolveActorId(req: Request): string | null {
  if (req.authUser?.id) return req.authUser.id;
  if (process.env.NODE_ENV !== 'production') {
    const devHdr = String(req.header('X-Dev-User-Id') || '').trim();
    if (devHdr) return devHdr;
  }
  return null;
}

export function createConnectionRouter(): Router {
  const router = Router();
  const socialLimiter = createRateLimiter({
    windowMs: 60_000,
    max: 20,
    keyPrefix: 'connection-v1',
    message: 'Too many requests. Please slow down.',
  });

  // ─── MODULE D: MUSICAL COMPATIBILITY ─────────────────────────────────────

  router.post('/api/v1/compatibility/invites', socialLimiter, async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) {
      res.status(401).json({ error: 'AUTH_REQUIRED', message: 'Sign in to create a compatibility invite.' });
      return;
    }
    const parsed = createInviteSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: 'INVALID_INVITE_PAYLOAD', details: parsed.error.issues.slice(0, 4) });
      return;
    }

    const d = parsed.data;
    const code = crypto.randomBytes(12).toString('base64url');
    const nowIso = new Date().toISOString();
    const expiresAt = new Date(Date.now() + d.expiresInDays * 86_400_000).toISOString();
    const row = {
      code,
      inviter_user_id: actorId,
      inviter_display_name: d.displayName?.trim() || 'TuneMind Listener',
      period_label: d.periodLabel,
      inviter_summary_json: d.summary,
      inviter_consented_at: nowIso,
      expires_at: expiresAt,
      consumed_at: null,
      revoked_at: null,
      created_at: nowIso,
    };
    memInvites.set(code, row);
    const db = getSupabaseAdminClient();
    if (db) {
      try { await db.from('compatibility_invites').upsert(row, { onConflict: 'code' }); } catch { /* non-fatal */ }
    }
    res.status(201).json({ code, expiresAt, periodLabel: d.periodLabel });
  });

  router.post('/api/v1/compatibility/invites/:code/accept', socialLimiter, async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) {
      res.status(401).json({ error: 'AUTH_REQUIRED' });
      return;
    }
    const parsed = acceptInviteSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: 'INVALID_ACCEPT_PAYLOAD', details: parsed.error.issues.slice(0, 4) });
      return;
    }

    const code = String(req.params.code || '').trim();
    let invite = memInvites.get(code);
    if (!invite) {
      const db = getSupabaseAdminClient();
      if (db) {
        const { data } = await db.from('compatibility_invites').select('*').eq('code', code).maybeSingle();
        if (data) invite = data;
      }
    }
    if (!invite || invite.revoked_at) {
      res.status(404).json({ error: 'INVITE_NOT_FOUND' });
      return;
    }
    if (new Date(invite.expires_at).getTime() < Date.now()) {
      res.status(410).json({ error: 'INVITE_EXPIRED' });
      return;
    }
    if (invite.inviter_user_id === actorId) {
      res.status(400).json({ error: 'CANNOT_COMPARE_SELF' });
      return;
    }

    const result = computeMusicalCompatibility(invite.inviter_summary_json, parsed.data.summary);
    const comparisonId = crypto.randomUUID();
    const nowIso = new Date().toISOString();
    const comparison = {
      id: comparisonId,
      invite_code: code,
      user_a_id: invite.inviter_user_id,
      user_b_id: actorId,
      user_a_name: invite.inviter_display_name,
      user_b_name: parsed.data.displayName?.trim() || 'TuneMind Listener',
      model_version: result.modelVersion,
      period_label: invite.period_label,
      result_json: result,
      user_a_consented_at: invite.inviter_consented_at,
      user_b_consented_at: nowIso,
      created_at: nowIso,
    };
    memComparisons.set(comparisonId, comparison);
    invite.consumed_at = nowIso;

    const db = getSupabaseAdminClient();
    if (db) {
      try {
        await db.from('compatibility_comparisons').insert(comparison);
        await db.from('compatibility_invites').update({ consumed_at: nowIso }).eq('code', code);
      } catch { /* non-fatal */ }
    }

    res.status(201).json({
      comparisonId,
      periodLabel: comparison.period_label,
      participants: [comparison.user_a_name, comparison.user_b_name],
      result,
    });
  });

  router.get('/api/v1/compatibility/:id', async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) {
      res.status(401).json({ error: 'AUTH_REQUIRED' });
      return;
    }
    const id = String(req.params.id || '').trim();
    let comp = memComparisons.get(id);
    if (!comp) {
      const db = getSupabaseAdminClient();
      if (db) {
        const { data } = await db.from('compatibility_comparisons').select('*').eq('id', id).maybeSingle();
        if (data) comp = data;
      }
    }
    if (!comp) {
      res.status(404).json({ error: 'NOT_FOUND' });
      return;
    }
    if (comp.user_a_id !== actorId && comp.user_b_id !== actorId) {
      res.status(403).json({ error: 'FORBIDDEN' });
      return;
    }
    res.json({
      comparisonId: comp.id,
      periodLabel: comp.period_label,
      participants: [comp.user_a_name, comp.user_b_name],
      result: comp.result_json,
    });
  });

  router.delete('/api/v1/compatibility/:id', async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) {
      res.status(401).json({ error: 'AUTH_REQUIRED' });
      return;
    }
    const id = String(req.params.id || '').trim();
    let comp = memComparisons.get(id);
    const db = getSupabaseAdminClient();
    if (!comp && db) {
      const { data } = await db.from('compatibility_comparisons').select('*').eq('id', id).maybeSingle();
      if (data) comp = data;
    }
    if (!comp) {
      res.status(404).json({ error: 'NOT_FOUND' });
      return;
    }
    if (comp.user_a_id !== actorId && comp.user_b_id !== actorId) {
      res.status(403).json({ error: 'FORBIDDEN' });
      return;
    }
    memComparisons.delete(id);
    if (db) {
      try { await db.from('compatibility_comparisons').delete().eq('id', id); } catch { /* non-fatal */ }
    }
    res.json({ deleted: true, consentWithdrawn: true });
  });

  // ─── MODULE E: PRIVATE MUSIC CIRCLES (MAX 20, PRIVACY-SAFE AGGREGATES) ──

  router.post('/api/v1/circles', socialLimiter, async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) { res.status(401).json({ error: 'AUTH_REQUIRED' }); return; }
    const parsed = createCircleSchema.safeParse(req.body);
    if (!parsed.success) { res.status(400).json({ error: 'INVALID_CIRCLE' }); return; }

    const id = crypto.randomUUID();
    const nowIso = new Date().toISOString();
    const circle = { id, name: parsed.data.name.trim(), owner_user_id: actorId, max_members: parsed.data.maxMembers, created_at: nowIso };
    const ownerMember = {
      circle_id: id,
      user_id: actorId,
      display_name: parsed.data.displayName?.trim() || 'Owner',
      role: 'owner',
      summary_json: parsed.data.summary ?? null,
      consented_at: nowIso,
      joined_at: nowIso,
    };
    memCircles.set(id, circle);
    memCircleMembers.set(id, [ownerMember]);

    const db = getSupabaseAdminClient();
    if (db) {
      try {
        await db.from('music_circles').insert(circle);
        await db.from('circle_members').insert(ownerMember);
      } catch { /* non-fatal */ }
    }
    res.status(201).json({ circleId: id, name: circle.name, maxMembers: circle.max_members });
  });

  router.post('/api/v1/circles/:id/invites', socialLimiter, async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) { res.status(401).json({ error: 'AUTH_REQUIRED' }); return; }
    const circleId = String(req.params.id || '').trim();
    const circle = memCircles.get(circleId);
    if (!circle) { res.status(404).json({ error: 'CIRCLE_NOT_FOUND' }); return; }
    if (circle.owner_user_id !== actorId) { res.status(403).json({ error: 'OWNER_ONLY' }); return; }

    const code = crypto.randomBytes(10).toString('base64url');
    const expiresAt = new Date(Date.now() + 7 * 86_400_000).toISOString();
    const inv = { code, circle_id: circleId, created_by_user_id: actorId, expires_at: expiresAt, revoked_at: null, created_at: new Date().toISOString() };
    memCircleInvites.set(code, inv);
    res.status(201).json({ code, circleId, expiresAt });
  });

  router.post('/api/v1/circles/join/:code', socialLimiter, async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) { res.status(401).json({ error: 'AUTH_REQUIRED' }); return; }
    const parsed = joinCircleSchema.safeParse(req.body);
    if (!parsed.success) { res.status(400).json({ error: 'INVALID_JOIN_PAYLOAD' }); return; }

    const code = String(req.params.code || '').trim();
    const inv = memCircleInvites.get(code);
    if (!inv || inv.revoked_at) { res.status(404).json({ error: 'INVITE_NOT_FOUND' }); return; }
    if (new Date(inv.expires_at).getTime() < Date.now()) { res.status(410).json({ error: 'INVITE_EXPIRED' }); return; }

    const circle = memCircles.get(inv.circle_id);
    const members = memCircleMembers.get(inv.circle_id) ?? [];
    if (!circle) { res.status(404).json({ error: 'CIRCLE_NOT_FOUND' }); return; }
    if (members.length >= circle.max_members && !members.some((m) => m.user_id === actorId)) {
      res.status(409).json({ error: 'CIRCLE_FULL' });
      return;
    }

    const nowIso = new Date().toISOString();
    const updated = members.filter((m) => m.user_id !== actorId);
    updated.push({
      circle_id: circle.id,
      user_id: actorId,
      display_name: parsed.data.displayName?.trim() || 'Listener',
      role: circle.owner_user_id === actorId ? 'owner' : 'member',
      summary_json: parsed.data.summary ?? null,
      consented_at: nowIso,
      joined_at: nowIso,
    });
    memCircleMembers.set(circle.id, updated);
    res.json({ joined: true, circleId: circle.id, name: circle.name, memberCount: updated.length });
  });

  router.get('/api/v1/circles/:id/summary', async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) { res.status(401).json({ error: 'AUTH_REQUIRED' }); return; }
    const circleId = String(req.params.id || '').trim();
    const circle = memCircles.get(circleId);
    const members = memCircleMembers.get(circleId) ?? [];
    if (!circle || !members.some((m) => m.user_id === actorId)) {
      res.status(403).json({ error: 'FORBIDDEN' });
      return;
    }

    const contributing = members.filter((m) => m.summary_json && m.summary_json.totalPlays > 0);
    if (contributing.length < MIN_CIRCLE_MEMBERS_FOR_AGGREGATE) {
      res.json({
        circleId,
        name: circle.name,
        memberCount: members.length,
        aggregateAvailable: false,
        privacyNotice: `At least ${MIN_CIRCLE_MEMBERS_FOR_AGGREGATE} contributing members are required before group aggregates are shown, protecting individual privacy.`,
        commonArtists: [],
        sharedSongs: [],
        collectiveMinutes: null,
      });
      return;
    }

    // Only surface artists/songs listened to by >= 2 distinct members so no single member is exposed.
    const artistMembers = new Map<string, { label: string; memberCount: number }>();
    const songMembers = new Map<string, { label: string; memberCount: number }>();
    let totalMinutes = 0;

    for (const m of contributing) {
      const s: DerivedSummary = m.summary_json;
      totalMinutes += s.totalMinutes ?? 0;
      const seenA = new Set<string>();
      for (const a of s.topArtists) {
        const k = a.key.toLowerCase();
        if (seenA.has(k)) continue;
        seenA.add(k);
        const cur = artistMembers.get(k);
        artistMembers.set(k, { label: a.label, memberCount: (cur?.memberCount ?? 0) + 1 });
      }
      const seenS = new Set<string>();
      for (const song of s.topSongs) {
        const k = song.key.toLowerCase();
        if (seenS.has(k)) continue;
        seenS.add(k);
        const cur = songMembers.get(k);
        songMembers.set(k, { label: song.label, memberCount: (cur?.memberCount ?? 0) + 1 });
      }
    }

    const commonArtists = [...artistMembers.values()]
      .filter((x) => x.memberCount >= 2)
      .sort((a, b) => b.memberCount - a.memberCount)
      .slice(0, 8);
    const sharedSongs = [...songMembers.values()]
      .filter((x) => x.memberCount >= 2)
      .sort((a, b) => b.memberCount - a.memberCount)
      .slice(0, 8);

    res.json({
      circleId,
      name: circle.name,
      memberCount: members.length,
      contributingMembers: contributing.length,
      aggregateAvailable: true,
      collectiveMinutes: totalMinutes,
      commonArtists,
      sharedSongs,
    });
  });

  router.delete('/api/v1/circles/:id/members/:target', async (req: Request, res: Response) => {
    const actorId = resolveActorId(req);
    if (!actorId) { res.status(401).json({ error: 'AUTH_REQUIRED' }); return; }
    const circleId = String(req.params.id || '').trim();
    const targetParam = String(req.params.target || '').trim();
    const targetUserId = targetParam === 'me' ? actorId : targetParam;

    const circle = memCircles.get(circleId);
    const members = memCircleMembers.get(circleId) ?? [];
    if (!circle) { res.status(404).json({ error: 'CIRCLE_NOT_FOUND' }); return; }
    if (targetUserId !== actorId && circle.owner_user_id !== actorId) {
      res.status(403).json({ error: 'OWNER_ONLY' });
      return;
    }
    const remaining = members.filter((m) => m.user_id !== targetUserId);
    memCircleMembers.set(circleId, remaining);
    res.json({ removed: true, remainingMembers: remaining.length });
  });

  // ─── RETENTION ANALYTICS ─────────────────────────────────────────────────

  router.post('/api/v1/analytics/retention-events', socialLimiter, async (req: Request, res: Response) => {
    const parsed = retentionEventSchema.safeParse(req.body);
    if (!parsed.success) { res.status(400).json({ error: 'INVALID_RETENTION_EVENT' }); return; }
    const ev = {
      event_type: parsed.data.eventType,
      surface: parsed.data.surface ?? null,
      metadata_tag: parsed.data.metadataTag ?? null,
      created_at: new Date().toISOString(),
    };
    memRetentionEvents.push(ev);
    if (memRetentionEvents.length > 5000) memRetentionEvents.shift();
    const db = getSupabaseAdminClient();
    if (db) {
      try { await db.from('retention_analytics_events').insert(ev); } catch { /* non-fatal */ }
    }
    res.status(202).json({ accepted: true });
  });

  router.get('/api/v1/analytics/retention-summary', async (_req: Request, res: Response) => {
    const counts: Record<string, number> = {};
    for (const ev of memRetentionEvents) {
      counts[ev.event_type] = (counts[ev.event_type] ?? 0) + 1;
    }
    res.json({
      measuredEvents: counts,
      note: 'Distinguishes active foreground engagement from background observation events; zero private song history collected.',
    });
  });

  return router;
}
