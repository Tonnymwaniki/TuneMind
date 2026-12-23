import { requirePremium } from './middleware/requirePremium';
import express, { Request, Response, NextFunction } from 'express';
import { requestLogger } from './middleware/requestLogger';
import { securityHeaders } from './middleware/securityHeaders';
import { createRateLimiter } from './middleware/rateLimiter';
import { optionalAuth, requireAuth, requireAuthInProduction, resolveEffectiveUserIdentity } from './middleware/authMiddleware';
import eventsRouter, { requireObservationAccess } from './api/v1/events';
import analyticsRouter from './api/v1/analytics';
import { apiFailure } from './domain/analytics/product';
import reasoningRouter, { chatPerIpRateLimiter, enforceAiQuota } from './api/v1/reasoning';
import realtimeRouter from './api/v1/realtime';
import discoveryRouter from './api/v1/discovery';
import musicProfilesRouter from './api/v1/musicProfiles';
import supportRouter from './api/v1/support';
import accountRouter from './api/v1/account';
import chatHistoryRouter from './api/v1/chatHistory';
import spotifyRouter from './api/v1/spotify';
import trackCardsRouter from './api/v1/trackCards';
import songsRouter, { userSongsRouter } from './api/v1/songs';
import billingRouter from './api/v1/billing';
import legalRouter from './api/v1/legalRoutes';
import { createPublicWrapsRouter } from './api/v1/publicWraps';
import { createConnectionRouter } from './api/v1/connection';
import { createUniversalLinksRouter } from './api/v1/universalLinks';
import waitlistRouter from './api/v1/waitlist';
import publicWebsiteRouter, { renderPublicWebsite } from './api/v1/publicWebsite';
import { SupabaseIntelligenceStore } from './domain/storage/SupabaseIntelligenceStore';
import { DEFAULT_VAULT_MODEL_CONFIG, DopamineVaultEngine, VaultListeningEvidence } from './domain/vault/DopamineVaultEngine';
import { DopamineVaultStore } from './domain/vault/DopamineVaultStore';

export function createApp(): express.Express {
  const app = express();

  app.disable('x-powered-by');
  app.set('trust proxy', 1);

  // ─── Core Security & Parsing Middleware ────────────────────────────────────
  app.use(securityHeaders);
  app.use((req: Request, res: Response, next: NextFunction) => {
    const p = req.path.toLowerCase();
    if (p.includes('/.git') || p.endsWith('.map') || p.includes('..')) {
      res.status(404).end();
      return;
    }
    next();
  });
  app.use(requestLogger);
  app.use(['/api/v1/support', '/api/v1/account', '/api/v1/billing', '/api/v1/waitlist'],
    express.json({ limit: '48kb' }));
  app.use(['/api/chat', '/api/v1/reasoning', '/api/v1/realtime', '/api/v1/discovery'],
    express.json({ limit: '512kb' }));
  app.use('/api/v1/events', express.json({ limit: '1mb' }));
  app.use(express.json({ limit: '5mb' }));

  // ─── Tiered Rate Limiters ──────────────────────────────────────────────────
  const apiGlobalLimiter = createRateLimiter({
    windowMs: 60_000,
    max: 120,
    keyPrefix: 'api-global',
    message: 'API rate limit exceeded. Please wait a moment and try again.'
  });

  const aiComputeLimiter = createRateLimiter({
    windowMs: 60_000,
    max: 35,
    keyPrefix: 'api-ai',
    message: 'AI reasoning rate limit reached. Please try again in a minute.'
  });

  const sensitiveOpsLimiter = createRateLimiter({
    windowMs: 15 * 60_000,
    max: 20,
    keyPrefix: 'api-sensitive',
    message: 'Too many support or account requests. Please wait a few minutes.'
  });

  const authOAuthLimiter = createRateLimiter({
    windowMs: 15 * 60_000,
    max: 15,
    keyPrefix: 'api-oauth-auth',
    message: 'Too many authentication or OAuth exchange attempts. Please wait 15 minutes and try again.'
  });

  const waitlistLimiter = createRateLimiter({
    windowMs: 15 * 60_000,
    max: 20,
    keyPrefix: 'api-waitlist',
    message: 'Too many waitlist requests. Please wait a few minutes and try again.'
  });
  const eventReplayLimiter = createRateLimiter({ windowMs: 60_000, max: 30, keyPrefix: 'event-replay',
    message: 'Listening sync is busy. Your phone can retry the saved plays.' });
  const voiceSessionLimiter = createRateLimiter({ windowMs: 60_000, max: 15, keyPrefix: 'voice-session',
    message: 'Too many voice connections. Try reconnecting shortly.' });
  const dailyDiscoveryLimiter = createRateLimiter({ windowMs: 60_000, max: 12, keyPrefix: 'daily-discovery',
    message: 'Discovery is busy. Try syncing your picks shortly.' });
  const publicWrapLimiter = createRateLimiter({ windowMs: 60_000, max: 120, keyPrefix: 'public-wrap' });
  const publicMusicLimiter = createRateLimiter({ windowMs: 60_000, max: 120, keyPrefix: 'public-music-link' });

  app.use('/api/v1', (_req: Request, res: Response, next: NextFunction) => {
    res.setHeader('Cache-Control', 'private, no-store');
    next();
  }, optionalAuth, apiGlobalLimiter);
  app.use('/w', publicWrapLimiter);
  app.use('/s', publicMusicLimiter);

  // ─── Public Legal, Viral Wrap Landing Pages & Mobile App Version Routes ────
  app.use('/', legalRouter);
  app.use('/', createPublicWrapsRouter());
  app.use('/', createConnectionRouter());
  app.use('/', createUniversalLinksRouter());

  // ─── API v1 Routes ─────────────────────────────────────────────────────────
  app.use('/api/v1/waitlist', waitlistLimiter, waitlistRouter);
  app.post('/api/v1/events', eventReplayLimiter);
  app.use('/api/v1/events', eventsRouter);
  app.use('/api/v1/analytics', analyticsRouter);
  app.use('/api/v1', (req,res,next) => {
    res.once('finish', () => {
      if (res.statusCode >= 500 && req.authUser?.id) apiFailure(req.authUser.id);
    });
    next();
  });
  app.use('/api/v1/reasoning', aiComputeLimiter, reasoningRouter);

  // Brief-compatible `/api/chat` endpoint backed by Music Graph Detective + 20 req/min per-IP limiter
  app.post('/api/chat', chatPerIpRateLimiter, requireAuth, requirePremium, async (req: Request, res: Response) => {
    try {
      const body = req.body || {};
      const message = String(body.message ?? '').slice(0, 1000).trim();
      if (!message) {
        res.status(400).json({ error: 'message required' });
        return;
      }
      if (!(await enforceAiQuota(req, res))) return;
      const { runGraphAgent, readClientGraphHistory } = await import('./musicGraph/run');
      const contents = [...readClientGraphHistory(body.contents), { role: 'user', parts: [{ text: message }] }];
      const candidateIds = Array.isArray(body.state?.candidateIds)
        ? body.state.candidateIds.filter((id: unknown) => typeof id === 'string' && id.length <= 128).slice(0, 30)
        : [];
      const turns = Number.isSafeInteger(body.turns) && body.turns >= 0 ? Math.min(body.turns, 1000) + 1 : 1;
      const out = await runGraphAgent({
        contents,
        state: { candidateIds },
        userId: req.authUser?.id,
        lastQuery: typeof body.lastQuery === 'string' ? body.lastQuery.slice(0, 1000) : message,
        turns,
      });
      res.json({ ...out, turns });
    } catch {
      console.error('[/api/chat] Research request failed');
      res.status(500).json({ status: 'error', message: 'Music research is temporarily unavailable.' });
    }
  });
  app.use('/api/v1/realtime', voiceSessionLimiter, realtimeRouter);
  app.post('/api/v1/discovery/daily-drop', dailyDiscoveryLimiter);
  app.use('/api/v1/discovery', discoveryRouter);
  app.use('/api/v1/music', musicProfilesRouter);
  app.use('/api/v1/support', sensitiveOpsLimiter, supportRouter);
  app.use('/api/v1/account', sensitiveOpsLimiter, accountRouter);
  app.use('/api/v1/chat', chatHistoryRouter);
  app.use('/api/v1/spotify', authOAuthLimiter, spotifyRouter);
  app.use('/api/v1/track-cards', trackCardsRouter);
  app.use('/api/v1/songs', songsRouter);
  app.use('/api/v1/users/me/songs', userSongsRouter);
  app.use('/api/v1/billing', billingRouter);

  // ─── Live Supabase Intelligence Sync & Long-Term Growth Endpoints ──────────
  app.post('/api/v1/intelligence/sync', requireObservationAccess, async (req: Request, res: Response) => {
    try {
      const body = req.body || {};
      const identity = resolveEffectiveUserIdentity(req, body.user_id, body.user_email);
      const userId = identity.userId;

      const tracks = Array.isArray(body.tracks) ? body.tracks : [];
      const syncRes = await SupabaseIntelligenceStore.syncTracksAndTelemetryToSupabase(userId, tracks, {
        hearingTelemetry: body.hearing_telemetry,
        vaultTracks: body.vault_tracks,
        restoredTrackTimestamps: body.restored_track_timestamps
      });

      if (body.intervention && typeof body.intervention === 'object') {
        await SupabaseIntelligenceStore.recordAgentIntervention(
          {
            user_id: userId,
            trigger_transcript: body.intervention.trigger_transcript || 'app_event',
            computed_satiety: Number(body.intervention.computed_satiety ?? 24),
            agent_tts_response: body.intervention.agent_tts_response || '',
            os_intent: body.intervention.os_intent || body.intervention.action || 'NONE',
            target_search_query: body.intervention.target_search_query || '',
            action: body.intervention.action,
            track_id: body.intervention.track_id || body.intervention.trackId,
            track_title: body.intervention.track_title,
            track_artist: body.intervention.track_artist,
            spotify_uri: body.intervention.spotify_uri || body.intervention.spotifyUri,
            circadian_daypart: body.intervention.circadian_daypart
          }
        );
      }

      const summary = await SupabaseIntelligenceStore.fetchUserLongTermMemory(userId);
      res.json({
        status: 'synced',
        user_id: userId,
        synced_tracks_count: syncRes.syncedTracksCount,
        live_supabase_stored: syncRes.liveSupabaseStored,
        reconciled_vault_count: syncRes.reconciledVaultCount,
        graduated_count: syncRes.graduatedCount,
        vault_tracks: summary.vaultTracks || [],
        graduated_vault_tracks: summary.graduatedVaultTracks || [],
        intelligence_summary: summary
      });
    } catch (err: any) {
      console.error('[IntelligenceSync] Error:', err);
      res.status(500).json({ error: err?.message || 'Intelligence sync failed' });
    }
  });

  app.post('/api/v1/intelligence/vault/reconcile', requireAuthInProduction, async (req: Request, res: Response) => {
    try {
      const body = req.body || {};
      const identity = resolveEffectiveUserIdentity(req, body.user_id, body.user_email);
      const userId = identity.userId;
      const sensitivity = Number(body.repetition_sensitivity ?? 0.75);
      const rawVault = Array.isArray(body.vault_tracks) ? body.vault_tracks : [];
      const rawSongs = Array.isArray(body.songs) ? body.songs : [];
      const restoredTimestamps =
        body.restored_track_timestamps && typeof body.restored_track_timestamps === 'object'
          ? body.restored_track_timestamps
          : undefined;

      const vaultReconcile = await DopamineVaultStore.reconcileForUser({
        userId,
        songs: rawSongs,
        sensitivity
      });

      const legacyReconciled = DopamineVaultEngine.reconcileLegacyVaultTracks(rawVault, Date.now(), restoredTimestamps);
      const syncRes = await SupabaseIntelligenceStore.syncTracksAndTelemetryToSupabase(
        userId,
        Array.isArray(body.tracks) ? body.tracks : [],
        {
          vaultTracks: legacyReconciled.activeVault,
          restoredTrackTimestamps: restoredTimestamps
        }
      );

      res.json({
        status: 'reconciled',
        user_id: userId,
        model_config: DopamineVaultEngine.resolveConfig(undefined, sensitivity),
        states: vaultReconcile.states,
        new_transitions: vaultReconcile.newTransitions,
        all_transitions: vaultReconcile.allTransitions,
        active_vault: legacyReconciled.activeVault,
        graduated_tracks: legacyReconciled.graduatedTracks,
        live_supabase_stored: syncRes.liveSupabaseStored || vaultReconcile.persistedToSupabase
      });
    } catch (err: any) {
      console.error('[VaultReconcile] Error:', err);
      res.status(500).json({ error: err?.message || 'Vault reconcile failed' });
    }
  });

  app.get('/api/v1/intelligence/vault/state', requireAuthInProduction, async (req: Request, res: Response) => {
    try {
      const identity = resolveEffectiveUserIdentity(
        req,
        String(req.query.user_id || ''),
        String(req.query.user_email || '')
      );
      await DopamineVaultStore.hydrateFromSupabase(identity.userId);
      res.json({
        status: 'ok',
        user_id: identity.userId,
        model_version: DEFAULT_VAULT_MODEL_CONFIG.modelVersion,
        model_config: DopamineVaultStore.getConfig(),
        states: DopamineVaultStore.getStates(identity.userId),
        transitions: DopamineVaultStore.getTransitions(identity.userId)
      });
    } catch (err: any) {
      res.status(500).json({ error: err?.message || 'Failed to load Vault state' });
    }
  });

  app.post('/api/v1/intelligence/vault/action', requireAuthInProduction, async (req: Request, res: Response) => {
    try {
      const body = req.body || {};
      const identity = resolveEffectiveUserIdentity(req, body.user_id, body.user_email);
      const action = String(body.action || '').toUpperCase() === 'REST' ? 'REST' : 'RESTORE';
      const reconciled = await DopamineVaultStore.reconcileForUser({
        userId: identity.userId,
        songs: [
          {
            recordingId: body.recording_id || body.recordingId,
            title: String(body.title || ''),
            artist: String(body.artist || 'Unknown Artist'),
            spotifyUri: body.spotify_uri || body.spotifyUri,
            albumArtUrl: body.album_art_url || body.albumArtUrl,
            sourcePackage: body.source_package || body.sourcePackage,
            evidence: Array.isArray(body.evidence) ? body.evidence : [],
            manualAction: action
          }
        ],
        sensitivity: typeof body.repetition_sensitivity === 'number' ? body.repetition_sensitivity : undefined
      });
      res.json({
        status: 'ok',
        user_id: identity.userId,
        states: reconciled.states,
        new_transitions: reconciled.newTransitions,
        persisted_to_supabase: reconciled.persistedToSupabase
      });
    } catch (err: any) {
      res.status(500).json({ error: err?.message || 'Vault action failed' });
    }
  });

  app.post('/api/v1/intelligence/fresh/rank', async (req: Request, res: Response) => {
    try {
      const body = req.body || {};
      const identity = resolveEffectiveUserIdentity(req, body.user_id, body.user_email);
      const sensitivity = Number(body.repetition_sensitivity ?? 0.75);
      const rawCandidates = Array.isArray(body.candidates) ? body.candidates : [];
      const activeVault = Array.isArray(body.vault_tracks) ? body.vault_tracks : [];
      const vaultKeys = new Set(
        activeVault
          .filter((v: any) => v && v.title)
          .map((v: any) => `${String(v.title).trim().toLowerCase()}::${String(v.artist || '').trim().toLowerCase()}`)
      );

      const nowMs = Date.now();
      const ranked = rawCandidates
        .filter((c: any) => c && c.title)
        .filter((c: any) => {
          const k = `${String(c.title).trim().toLowerCase()}::${String(c.artist || '').trim().toLowerCase()}`;
          return !vaultKeys.has(k);
        })
        .map((c: any) => {
          const playTimestamps = Array.isArray(c.playTimestampsMs)
            ? c.playTimestampsMs.map(Number).filter(Number.isFinite)
            : [];
          const evidence: VaultListeningEvidence[] = Array.isArray(c.evidence)
            ? c.evidence
            : playTimestamps.map((ts: number, idx: number) => ({
                eventId: `${c.trackId || c.title}_${ts}_${idx}`,
                recordingId: String(c.trackId || c.title),
                observedAtMs: ts,
                listenedMs: null,
                durationMs: null,
                sourcePlatform: String(c.sourceLabel || 'unknown_player'),
                evidenceQuality: 'OBSERVED_SESSION'
              }));
          const evaluated = DopamineVaultEngine.evaluateSong({
            userId: identity.userId,
            recordingId: c.trackId,
            title: String(c.title).trim(),
            artist: String(c.artist || 'Unknown Artist').trim(),
            spotifyUri: c.spotifyUri,
            evidence,
            sensitivity,
            nowMs
          });
          const readiness = DopamineVaultEngine.computeFreshReadiness({
            freshnessScore: evaluated.state.freshnessScore,
            playCount: Number(c.playCount ?? playTimestamps.length ?? 0),
            lastPlayedAtMs: Number(c.lastPlayedAtMs || playTimestamps[0] || 0),
            isLikedOrSaved: Boolean(c.isLikedOrSaved),
            wasRecentlyRecovered: Boolean(c.isGraduatedComeback),
            sourceLabel: c.sourceLabel,
            nowMs
          });
          return {
            title: String(c.title).trim(),
            artist: String(c.artist || 'Unknown Artist').trim(),
            trackId: evaluated.state.recordingId,
            spotifyUri: evaluated.state.spotifyUri,
            playCount: Number(c.playCount ?? playTimestamps.length ?? 0),
            shouldAutoQuarantine: evaluated.state.currentState === 'RESTING',
            ...readiness
          };
        })
        .filter((r: any) => !r.shouldAutoQuarantine)
        .sort((a: any, b: any) => b.readinessScore - a.readinessScore);

      res.json({
        status: 'ok',
        user_id: identity.userId,
        fresh_count: ranked.length,
        fresh_tracks: ranked
      });
    } catch (err: any) {
      console.error('[FreshRank] Error:', err);
      res.status(500).json({ error: err?.message || 'Fresh ranking failed' });
    }
  });

  app.get('/api/v1/intelligence/growth', requireAuth, async (req: Request, res: Response) => {
    res.setHeader('Cache-Control', 'private, no-store');
    try {
      const summary = await SupabaseIntelligenceStore.fetchUserLongTermMemory(req.authUser!.id);
      res.json(summary);
    } catch {
      res.status(500).json({ error: 'Failed to load intelligence growth summary' });
    }
  });

  app.use(publicWebsiteRouter);
  app.get('/waitlist', (_req: Request, res: Response) => {
    res.redirect(302, '/');
  });

  app.get('/', (req: Request, res: Response) => {
    res.vary('Accept');
    if (req.accepts(['html', 'json']) !== 'json') {
      res.type('html').send(renderPublicWebsite());
      return;
    }
    res.json({
      status: 'online',
      service: 'TuneMind Cloud Brain (24/7 Online)',
      voice_status: 'in_app',
      health_endpoint: '/health',
      privacy_endpoint: '/privacy',
      terms_endpoint: '/terms',
      delete_account_endpoint: '/delete-account',
      version_endpoint: '/api/v1/app/version',
      timestamp: new Date().toISOString()
    });
  });

  app.get('/health', (_req: Request, res: Response) => {
    res.json({
      status: 'ok',
      phase: 2,
      service: 'TuneMind Fullstack Intelligence Platform',
      timestamp: new Date().toISOString()
    });
  });

  // Malformed JSON / Payload Too Large error handler
  app.use((err: any, _req: Request, res: Response, next: NextFunction) => {
    if (err && err.type === 'entity.too.large') {
      res.status(413).json({ error: 'Payload too large' });
      return;
    }
    if (err instanceof SyntaxError && 'body' in err) {
      res.status(400).json({ error: 'Invalid JSON request body' });
      return;
    }
    next(err);
  });

  // ─── 404 handler for HTTP routes ───────────────────────────────────────────
  app.use((_req: Request, res: Response) => {
    res.status(404).json({ error: 'Not found' });
  });

  return app;
}

const app = createApp();
export default app;
