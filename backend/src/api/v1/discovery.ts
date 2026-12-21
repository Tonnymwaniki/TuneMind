import { Router, Request, Response } from 'express';
import {
  DiscoveryFeedbackEvent,
  SelfLearningDiscoveryEngine
} from '../../domain/recommendation/SelfLearningDiscoveryEngine';
import { SubscriptionEntitlementStore } from '../../domain/billing/SubscriptionEntitlementStore';
import { requireAuth, requireAuthInProduction, resolveEffectiveUserIdentity } from '../../middleware/authMiddleware';
import { MPE_CURRENT_ENGINE_VERSION, MusicalPerceptionEngine } from '../../domain/mpe/MusicalPerceptionEngine';
import { extractPerceptionSummary } from '../../domain/mpe/ForYouMpeBridge';
import { SupabaseMpeRepository } from '../../domain/mpe/SupabaseMpeRepository';
import { requirePremium } from '../../middleware/requirePremium';
import { forYouDay, forYouTimeZone } from '../../domain/recommendation/ForYouCalendar';
import { getSupabaseAdminClient, isSupabaseLive } from '../../config/supabase';
import { buildDeterministicTrackId, buildNormalizedMatchKey } from '../../domain/identity/trackIdentity';
import { isPlaybackAdvertisement } from '../../domain/events/playbackAdvertisement';

const router = Router();
const generatingDailyDrop = new Set<string>();

router.post('/daily-drop', requireAuth, requirePremium, async (req: Request, res: Response) => {
  let stage = 'read_cached_drop';
  const effectiveUserId = req.authUser!.id;
  if (generatingDailyDrop.has(effectiveUserId)) {
    res.setHeader('Retry-After', '4');
    res.status(429).json({ code: 'DROP_IN_PROGRESS', message: 'Your daily picks are already syncing. Try again shortly.' });
    return;
  }
  generatingDailyDrop.add(effectiveUserId);
  try {
    const body = req.body || {};
    let timezone = forYouTimeZone(body.timezone);
    const db = getSupabaseAdminClient();
    if (!db) {
      res.status(503).json({ message: 'For You is temporarily unavailable.' });
      return;
    }
    stage = 'read_entitlement';
    const entitlement = await SubscriptionEntitlementStore.getEntitlement(effectiveUserId);
    const metered = process.env.NODE_ENV === 'production' && !entitlement.aiOpenAccess;
    if (metered) {
      const calendar = await db.rpc('for_you_billing_zone', { p_user: effectiveUserId, p_zone: timezone });
      if (calendar.error || typeof calendar.data !== 'string') throw new Error('For You calendar unavailable');
      timezone = calendar.data;
    }
    const dropDate = forYouDay(timezone) + '@12AM';
    const { data: cached, error: readError } = await db.from('for_you_daily_drops').select('payload')
      .eq('user_id', effectiveUserId).eq('drop_date', dropDate).maybeSingle();
    if (readError) throw readError;
    if (cached) {
      res.json({ ...cached.payload, entitlement, cacheHit: true });
      return;
    }
    const quota = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(effectiveUserId, 'for_you', { consume: false });
    if (!quota.allowed) {
      res.status(429).json({ status: 'quota_reached', code: quota.code, message: quota.message, entitlement });
      return;
    }

    const engine = new SelfLearningDiscoveryEngine();
    const toStringArray = (val: unknown, maxLen: number): string[] =>
      Array.isArray(val)
        ? val.map((x) => (typeof x === 'string' ? x.trim() : '')).filter(Boolean).slice(0, maxLen)
        : [];
    const musicRows = (val: unknown, maxLen: number) => Array.isArray(val)
      ? val.filter(row => row && typeof row === 'object' && !Array.isArray(row) && !isPlaybackAdvertisement(row)).slice(0, maxLen)
      : [];
    const headerSpotifyToken =
      typeof req.headers['x-spotify-access-token'] === 'string'
        ? req.headers['x-spotify-access-token'].trim()
        : undefined;
    const rawSpotifyToken =
      headerSpotifyToken ||
      (typeof body.spotifyAccessToken === 'string' ? body.spotifyAccessToken.trim() : '') ||
      (typeof body.spotify_access_token === 'string' ? body.spotify_access_token.trim() : '');

    stage = 'generate_picks';
    const result = await engine.generateDailyForYouDrop({
      userId: effectiveUserId,
      userEmail: req.authUser!.email,
      dropDate,
      discoveryModes: true,
      timezone,
      localHour: typeof body.localHour === 'number' ? body.localHour : undefined,
      timeSlot: body.timeSlot || body.time_slot,
      satietyLevel: Number(body.satietyLevel ?? body.satiety_level ?? 38),
      preferredProvider: body.preferredProvider || body.preferred_provider,
      avgVolumeRatio: typeof body.avgVolumeRatio === 'number' ? body.avgVolumeRatio : undefined,
      topArtists: toStringArray(body.topArtists, 40),
      userTasteAnchors: toStringArray(body.userTasteAnchors, 40),
      favoriteGenres: toStringArray(body.favoriteGenres, 12).map(value => value.slice(0, 40)),
      genreDistribution: body.genreDistribution && typeof body.genreDistribution === 'object'
        ? body.genreDistribution
        : undefined,
      artistGenres: body.artistGenres && typeof body.artistGenres === 'object'
        ? body.artistGenres
        : undefined,
      recentTracks: musicRows(body.recentTracks, 400),
      yesterdayTracks: musicRows(body.yesterdayTracks, 150),
      vaultTracks: musicRows(body.vaultTracks, 400),
      excludeTitles: toStringArray(body.excludeTitles, 2000),
      excludeKeys: toStringArray(body.excludeKeys || body.exclude_keys, 2500),
      excludedSpotifyUris: toStringArray(body.excludedSpotifyUris || body.excluded_spotify_uris, 1500),
      excludedTrackIds: toStringArray(body.excludedTrackIds || body.excluded_track_ids, 1500),
      spotifyAccessToken: rawSpotifyToken.length >= 20 ? rawSpotifyToken : undefined,
      yesterdayOutcomes: musicRows(body.yesterdayOutcomes, 400),
      playedFeedback: toStringArray(body.playedFeedback, 50),
      dismissedFeedback: toStringArray(body.dismissedFeedback, 50),
      enableMpe: typeof body.enableMpe === 'boolean' ? body.enableMpe : true,
      applyMpeExperimentalRerank: typeof body.applyMpeExperimentalRerank === 'boolean'
        ? body.applyMpeExperimentalRerank
        : process.env.MPE_FOR_YOU_RERANK === 'true',
      scheduleMpeBackground: typeof body.scheduleMpeBackground === 'boolean'
        ? body.scheduleMpeBackground
        : isSupabaseLive()
    });

    if (forYouDay(timezone) + '@12AM' !== dropDate) {
      res.status(409).json({ message: 'A new day started. Sync the current drop.' });
      return;
    }
    stage = 'commit_drop';
    const { data: committed, error: commitError } = await db.rpc(metered ? 'commit_metered_for_you_drop' : 'commit_for_you_drop', {
      p_user: effectiveUserId, p_day: dropDate, p_payload: result,
      ...(metered ? { p_monthly: entitlement.monthlyForYouLimit } : {})
    });
    if (metered && commitError?.code === 'P0003') {
      res.status(409).json({ message: 'A new day started. Sync the current drop.' });
      return;
    }
    if (metered && commitError?.code === 'P0002') {
      res.status(429).json({ status: 'quota_reached', message: 'Your For You allowance has been used.' });
      return;
    }
    if (commitError) throw commitError;
    if (!committed || typeof committed !== 'object' || !Array.isArray(committed.recommendations)) {
      throw new Error('Invalid For You commit result');
    }
    const { _newDrop, ...drop } = committed;
    stage = 'record_usage';
    const usage = !metered && result.isAiGenerated && _newDrop
      ? await SubscriptionEntitlementStore.checkAndConsumeAiQuota(effectiveUserId, 'for_you')
      : null;
    res.json({ ...drop, entitlement: metered && _newDrop
      ? await SubscriptionEntitlementStore.getEntitlement(effectiveUserId) : usage?.entitlement ?? entitlement });
  } catch (error) {
    console.error(`[discovery] Daily drop unavailable at ${stage}:`, error);
    res.status(503).json({ message: 'Your daily drop is temporarily unavailable.' });
  } finally {
    generatingDailyDrop.delete(effectiveUserId);
  }
});

router.post('/wildcard', requireAuth, requirePremium, async (req: Request, res: Response) => {
  try {
    const db = getSupabaseAdminClient();
    if (!db) throw new Error('Admin database unavailable');
    const rawRegion = typeof req.body?.region === 'string' ? req.body.region.trim().toUpperCase() : 'GLOBAL';
    const allowedRegions = new Set(['GLOBAL', 'KE', 'NG', 'ZA', 'GB', 'US']);
    const region = allowedRegions.has(rawRegion) ? rawRegion : 'GLOBAL';
    const { data, error } = await db.rpc('get_for_you_wildcard', {
      p_user: req.authUser!.id,
      p_zone: forYouTimeZone(req.body?.timezone),
      p_reveal: req.body?.reveal === true,
      p_region: region
    });
    if (error) throw error;
    res.json(data);
  } catch (error) {
    console.error('[discovery] Wildcard unavailable:', error);
    res.status(503).json({ message: 'Wildcard is temporarily unavailable.' });
  }
});

/**
 * POST /api/v1/discovery/feedback
 * Records real-time recommendation feedback (PLAYED, COMPLETED, SAVED, SKIPPED, DISMISSED, IGNORED)
 * along with listen duration and volume ratio so the model trains immediately.
 */
router.post('/feedback', requireAuth, requirePremium, async (req: Request, res: Response) => {
  try {
    const body = req.body || {};
    if (isPlaybackAdvertisement(body)) {
      res.status(400).json({ status: 'error', message: 'Advertisements do not count as discovery feedback' });
      return;
    }
    const identity = resolveEffectiveUserIdentity(
      req,
      body.userId || body.user_id,
      body.userEmail || body.user_email
    );
    const rawOutcome = String(body.outcome || 'PLAYED').toUpperCase();
    const mappedOutcome: DiscoveryFeedbackEvent['outcome'] = (
      rawOutcome === 'LIKE' || rawOutcome === 'MORE_LIKE_THIS' || rawOutcome === 'SAVE_FOR_LATER'
        ? 'SAVED'
        : rawOutcome === 'NOT_INTERESTED' || rawOutcome === 'LESS_LIKE_THIS'
          ? 'DISMISSED'
          : rawOutcome === 'ALREADY_KNOW'
            ? 'COMPLETED'
            : rawOutcome
    ) as DiscoveryFeedbackEvent['outcome'];
    const event: DiscoveryFeedbackEvent = {
      userId: (req.authUser ? identity.userId : (body.userId || body.user_id)) || identity.userId,
      trackId: body.trackId || body.track_id,
      spotifyUri: body.spotifyUri || body.spotify_uri,
      title: String(body.title || ''),
      artist: String(body.artist || ''),
      genre: body.genre,
      subTier: body.subTier,
      outcome: mappedOutcome,
      listenedMs: Number(body.listenedMs || 0),
      durationMs: Number(body.durationMs || 0),
      volumeRatio: typeof body.volumeRatio === 'number' ? body.volumeRatio : undefined,
      timeSlot: body.timeSlot,
      dropDate: body.dropDate
    };

    if (!event.title.trim()) {
      res.status(400).json({ status: 'error', message: 'title is required' });
      return;
    }

    const engine = new SelfLearningDiscoveryEngine();
    const summary = await engine.recordFeedback(event, {
      supabaseUrl: body.supabase_url,
      supabaseKey: body.supabase_anon_key
    });

    res.json({
      status: 'ok',
      learningSummary: summary
    });
  } catch (error) {
    console.error('[discovery.ts] Error recording discovery feedback:', error);
    res.status(500).json({
      status: 'error',
      message: (error as Error).message
    });
  }
});

/**
 * GET /api/v1/discovery/insights
 * Returns the user's learned genre weights, time-of-day volume profile, and daily match score.
 */
router.get('/insights', requireAuth, async (req: Request, res: Response) => {
  try {
    const identity = resolveEffectiveUserIdentity(
      req,
      typeof req.query.userId === 'string' ? req.query.userId : (typeof req.query.user_id === 'string' ? req.query.user_id : undefined),
      typeof req.query.userEmail === 'string' ? req.query.userEmail : undefined
    );
    const userId = (req.authUser ? identity.userId : String(req.query.userId || req.query.user_id || '')) || identity.userId;
    const engine = new SelfLearningDiscoveryEngine();
    const insights = await engine.getInsights(userId);
    res.json({
      status: 'ok',
      ...insights
    });
  } catch (error) {
    console.error('[discovery.ts] Error fetching discovery insights:', error);
    res.status(500).json({
      status: 'error',
      message: (error as Error).message
    });
  }
});

/**
 * GET /api/v1/discovery/mpe/status
 * Reports MPE v1 storage metrics, engine version, and MERT capability state for For You.
 */
router.get('/mpe/status', requireAuthInProduction, async (_req: Request, res: Response) => {
  const engine = MusicalPerceptionEngine.getInstance();
  const supabaseStats = await SupabaseMpeRepository.getStatusStats();
  res.json({
    status: 'ok',
    engineVersion: MPE_CURRENT_ENGINE_VERSION,
    contractVersion: 'tunemind.ttmr/v0.1',
    learnedEmbeddingsDefaultState: 'deferred_not_provisioned',
    localWorkerAvailable: engine.hasLocalPythonWorker(),
    rerankEnabledByDefault: process.env.MPE_FOR_YOU_RERANK === 'true',
    storage: engine.getStorageMetrics(),
    supabase: supabaseStats
  });
});

/**
 * GET /api/v1/discovery/mpe/ttmr?title=...&artist=...&trackKey=...
 * Returns the cached TTMR v0.1 representation for a For You candidate recording if available.
 */
router.get('/mpe/ttmr', requireAuthInProduction, async (req: Request, res: Response) => {
  const trackKey = typeof req.query.trackKey === 'string' ? req.query.trackKey : undefined;
  const title = typeof req.query.title === 'string' ? req.query.title : undefined;
  const artist = typeof req.query.artist === 'string' ? req.query.artist : undefined;
  const trackId = typeof req.query.trackId === 'string' ? req.query.trackId : '';

  if (!trackKey && !title) {
    res.status(400).json({ status: 'error', message: 'trackKey or title is required' });
    return;
  }

  const engine = MusicalPerceptionEngine.getInstance();
  const doc = engine.getCachedRepresentation({
    canonicalTrackKey: trackKey,
    trackId: trackId || trackKey || buildDeterministicTrackId(title, artist, 'disc'),
    title,
    artist
  });
  if (doc) {
    res.json({
      status: 'ok',
      source: 'local_store',
      summary: extractPerceptionSummary(doc),
      ttmr: doc
    });
    return;
  }

  const resolvedKey = (trackKey || buildNormalizedMatchKey(title, artist)).trim().toLowerCase();
  const remote = resolvedKey ? await SupabaseMpeRepository.fetchStoredRecordByKey(resolvedKey) : null;
  if (!remote) {
    res.status(404).json({ status: 'not_found', message: 'No cached TTMR v0.1 analysis for this recording' });
    return;
  }
  res.json({
    status: 'ok',
    source: 'supabase',
    summary: remote.summary,
    ttmr: remote.ttmrGlobal
  });
});

/**
 * POST /api/v1/discovery/mpe/analyze
 * Runs or returns cached MPE v1 perception for an authorized For You candidate recording.
 */
router.post('/mpe/analyze', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const body = req.body || {};
    const title = typeof body.title === 'string' ? body.title.trim() : '';
    const artist = typeof body.artist === 'string' ? body.artist.trim() : '';
    const trackId =
      typeof body.trackId === 'string' && body.trackId.trim()
        ? body.trackId.trim()
        : buildDeterministicTrackId(title, artist, 'disc');

    if (!title && !body.canonicalTrackKey) {
      res.status(400).json({ status: 'error', message: 'title or canonicalTrackKey is required' });
      return;
    }

    const engine = MusicalPerceptionEngine.getInstance();
    const resolvedKey =
      typeof body.canonicalTrackKey === 'string' && body.canonicalTrackKey.trim()
        ? body.canonicalTrackKey.trim().toLowerCase()
        : buildNormalizedMatchKey(title, artist);

    if (!body.forceReanalyze && !engine.hasLocalPythonWorker() && isSupabaseLive()) {
      const remote = resolvedKey ? await SupabaseMpeRepository.fetchStoredRecordByKey(resolvedKey) : null;
      if (remote) {
        res.json({
          status: 'ok',
          cacheHit: true,
          source: 'supabase',
          summary: remote.summary,
          ttmr: remote.ttmrGlobal
        });
        return;
      }
      const queued = await SupabaseMpeRepository.enqueueTracksForAnalysis([
        {
          canonicalTrackKey: resolvedKey,
          trackId,
          spotifyUri: typeof body.spotifyUri === 'string' ? body.spotifyUri : null,
          title: title || resolvedKey,
          artist: artist || 'Unknown Artist',
          audiusStreamUrl: typeof body.audiusStreamUrl === 'string' ? body.audiusStreamUrl : null,
          previewUrl: typeof body.previewUrl === 'string' ? body.previewUrl : null,
          priority: 10
        }
      ]);
      res.status(202).json({
        status: queued > 0 ? 'queued' : 'audio_unavailable',
        message:
          queued > 0
            ? 'Queued for external MPE worker processing into Supabase.'
            : 'No authorized audio URL provided or already queued.'
      });
      return;
    }

    const outcome = await engine.analyzeTrack({
      canonicalTrackKey: typeof body.canonicalTrackKey === 'string' ? body.canonicalTrackKey : undefined,
      trackId,
      spotifyUri: typeof body.spotifyUri === 'string' ? body.spotifyUri : null,
      title: title || null,
      artist: artist || null,
      audiusStreamUrl: typeof body.audiusStreamUrl === 'string' ? body.audiusStreamUrl : null,
      previewUrl: typeof body.previewUrl === 'string' ? body.previewUrl : null,
      authorizedUrl: typeof body.authorizedUrl === 'string' ? body.authorizedUrl : null,
      authorizationBasis: typeof body.authorizationBasis === 'string' ? body.authorizationBasis : undefined,
      forceReanalyze: Boolean(body.forceReanalyze)
    });

    res.json({
      status: 'ok',
      cacheHit: outcome.cacheHit,
      validationErrors: outcome.validationErrors,
      summary: extractPerceptionSummary(outcome.ttmr),
      ttmr: outcome.ttmr
    });
  } catch (error) {
    console.error('[discovery.ts] MPE analyze error:', error);
    res.status(500).json({ status: 'error', message: (error as Error).message });
  }
});

/**
 * POST /api/v1/discovery/mpe/ingest
 * Accepts compact MPE musical perception extracted on-device from local or live Android playback.
 * Stores ONLY recording-intrinsic acoustic features in Supabase (`mpe_track_representations`),
 * never user IDs or permanent raw audio.
 */
router.post('/mpe/ingest', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const body = req.body || {};
    const title = typeof body.title === 'string' ? body.title.trim() : '';
    const artist = typeof body.artist === 'string' ? body.artist.trim() : '';
    if (!title) {
      res.status(400).json({ status: 'error', message: 'title is required' });
      return;
    }

    const canonicalTrackKey = (
      typeof body.canonicalTrackKey === 'string' && body.canonicalTrackKey.trim()
        ? body.canonicalTrackKey.trim().toLowerCase()
        : buildNormalizedMatchKey(title, artist)
    );
    const clamp = (val: unknown, min: number, max: number): number | null => {
      const n = Number(val);
      if (!Number.isFinite(n)) return null;
      return Number(Math.max(min, Math.min(max, n)).toFixed(4));
    };

    const sourceScope = body.sourceScope === 'full_recording' ? 'full_recording' : 'preview_clip';
    const sourceType = typeof body.sourceType === 'string' && body.sourceType.trim()
      ? body.sourceType.trim().slice(0, 64)
      : 'android_on_device_local';

    const summary = {
      analysisId: typeof body.analysisId === 'string' && body.analysisId.trim()
        ? body.analysisId.trim().slice(0, 64)
        : `mpe_dev_${Date.now().toString(36)}`,
      schemaVersion: 'tunemind.ttmr/v0.1',
      sourceScope,
      primaryBpm: clamp(body.primaryBpm, 35, 240),
      primaryBpmConfidence: clamp(body.primaryBpmConfidence, 0, 1),
      estimatedKey: typeof body.estimatedKey === 'string' && body.estimatedKey.trim() ? body.estimatedKey.trim().slice(0, 8) : null,
      estimatedScale: body.estimatedScale === 'major' || body.estimatedScale === 'minor' ? body.estimatedScale : null,
      keyConfidence: clamp(body.keyConfidence, 0, 1),
      vocalPresenceRatio: clamp(body.vocalPresenceRatio, 0, 1),
      percussiveEnergyRatio: clamp(body.percussiveEnergyRatio, 0, 1),
      timbralBrightness: clamp(body.timbralBrightness, 0, 1),
      dynamicRangeDb: clamp(body.dynamicRangeDb, 0, 60),
      meanRmsDb: clamp(body.meanRmsDb, -80, 0),
      spectralCentroidHzMean: clamp(body.spectralCentroidHzMean, 20, 11025),
      sectionCount: typeof body.sectionCount === 'number' && body.sectionCount >= 1 ? Math.round(body.sectionCount) : 1,
      overallConfidence: clamp(body.overallConfidence, 0, 1) ?? 0.65
    };

    const saved = await SupabaseMpeRepository.upsertSummaryRecord({
      canonicalTrackKey,
      trackId: typeof body.trackId === 'string' ? body.trackId.trim() : buildDeterministicTrackId(title, artist, 'trk'),
      spotifyUri: typeof body.spotifyUri === 'string' ? body.spotifyUri.trim() : null,
      title,
      artist: artist || 'Unknown Artist',
      durationMs: typeof body.durationMs === 'number' && body.durationMs > 0 ? Math.round(body.durationMs) : null,
      sourceType,
      engineVersion: typeof body.engineVersion === 'string' && body.engineVersion.trim()
        ? body.engineVersion.trim().slice(0, 32)
        : 'mpe-android-v1',
      summary
    });

    res.json({
      status: 'ok',
      canonicalTrackKey,
      ...saved
    });
  } catch (error) {
    console.error('[discovery.ts] MPE ingest error:', error);
    res.status(500).json({ status: 'error', message: (error as Error).message });
  }
});

export default router;
