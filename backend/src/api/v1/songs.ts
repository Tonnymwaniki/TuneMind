import { Router, Request, Response } from 'express';
import { requireAuthInProduction, resolveEffectiveUserIdentity } from '../../middleware/authMiddleware';
import { UniversalSongCardBuilder } from '../../domain/identity/UniversalSongCardBuilder';
import { SongIdentityService } from '../../domain/identity/SongIdentityService';

const songsRouter = Router();

function extractHints(req: Request) {
  return {
    title: typeof req.query.title === 'string' ? req.query.title : undefined,
    artist: typeof req.query.artist === 'string' ? req.query.artist : undefined,
    album: typeof req.query.album === 'string' ? req.query.album : undefined,
    spotifyUri: typeof req.query.spotify_uri === 'string'
      ? req.query.spotify_uri
      : typeof req.query.spotifyUri === 'string'
      ? req.query.spotifyUri
      : undefined,
    sourcePackage: typeof req.query.source_package === 'string'
      ? req.query.source_package
      : typeof req.query.sourcePackage === 'string'
      ? req.query.sourcePackage
      : undefined
  };
}

/**
 * POST /api/v1/songs/resolve
 * Deterministically resolves or registers a canonical RecordingIdentity (`tm_recording_...`)
 * and optional RecordingPlatformIdentity with version separation and audit logging.
 */
songsRouter.post('/resolve', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const body = req.body || {};
    const bundle = await SongIdentityService.resolveOrRegister({
      recordingId: body.recording_id || body.recordingId,
      trackId: body.track_id || body.trackId,
      spotifyUri: body.spotify_uri || body.spotifyUri,
      ytmVideoId: body.ytm_video_id || body.ytmVideoId,
      externalTrackId: body.external_track_id || body.externalTrackId,
      isrc: body.isrc,
      title: body.title,
      artist: body.artist,
      album: body.album,
      durationMs: body.duration_ms ?? body.durationMs,
      artworkReference: body.artwork_reference || body.artworkReference,
      recordingVersion: body.recording_version || body.recordingVersion,
      platform: body.platform,
      sourcePackage: body.source_package || body.sourcePackage
    });

    res.json({
      status: 'ok',
      recording: bundle.recording,
      platform_identity: bundle.platformIdentity,
      match_decision: bundle.matchDecision,
      match_reason: bundle.matchReason
    });
  } catch (err: any) {
    console.error('[SongsAPI] POST /resolve error:', err);
    res.status(500).json({ error: err?.message || 'Failed to resolve recording identity' });
  }
});

/**
 * GET /api/v1/songs/:recordingId
 * Returns the shared UniversalSongCard summary + full SongMemoryProfile metadata for a song.
 */
songsRouter.get('/:recordingId', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const identity = resolveEffectiveUserIdentity(
      req,
      typeof req.query.user_id === 'string' ? req.query.user_id : undefined,
      typeof req.query.user_email === 'string' ? req.query.user_email : undefined
    );
    const profile = await UniversalSongCardBuilder.buildSongMemoryProfile(
      identity.userId,
      String(req.params.recordingId || ''),
      extractHints(req)
    );
    if (!profile) {
      res.status(404).json({ error: 'Recording identity not found' });
      return;
    }
    res.json({
      status: 'ok',
      user_id: identity.userId,
      ...profile
    });
  } catch (err: any) {
    console.error('[SongsAPI] GET /:recordingId error:', err);
    res.status(500).json({ error: err?.message || 'Failed to load song card' });
  }
});

/**
 * GET /api/v1/songs/:recordingId/memory
 * Personal listening memory for a canonical recording (observed plays, last vs most often played platform, sessions).
 */
songsRouter.get('/:recordingId/memory', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const identity = resolveEffectiveUserIdentity(
      req,
      typeof req.query.user_id === 'string' ? req.query.user_id : undefined,
      typeof req.query.user_email === 'string' ? req.query.user_email : undefined
    );
    const profile = await UniversalSongCardBuilder.buildSongMemoryProfile(
      identity.userId,
      String(req.params.recordingId || ''),
      extractHints(req)
    );
    if (!profile) {
      res.status(404).json({ error: 'Recording identity not found' });
      return;
    }
    res.json({
      status: 'ok',
      recordingId: profile.card.recordingId,
      title: profile.card.title,
      artist: profile.card.artist,
      recordingVersion: profile.card.recordingVersion,
      lastPlayedPlatform: profile.card.lastPlayedPlatform,
      mostOftenPlayedPlatform: profile.card.mostOftenPlayedPlatform,
      playSummary: profile.card.playSummary,
      listeningState: profile.card.listeningState,
      dataNotices: profile.dataNotices
    });
  } catch (err: any) {
    console.error('[SongsAPI] GET /:recordingId/memory error:', err);
    res.status(500).json({ error: err?.message || 'Failed to load song memory' });
  }
});

/**
 * GET /api/v1/songs/:recordingId/timeline
 * Observed chronological play timeline and Dopamine Vault transitions.
 */
songsRouter.get('/:recordingId/timeline', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const identity = resolveEffectiveUserIdentity(
      req,
      typeof req.query.user_id === 'string' ? req.query.user_id : undefined,
      typeof req.query.user_email === 'string' ? req.query.user_email : undefined
    );
    const profile = await UniversalSongCardBuilder.buildSongMemoryProfile(
      identity.userId,
      String(req.params.recordingId || ''),
      extractHints(req)
    );
    if (!profile) {
      res.status(404).json({ error: 'Recording identity not found' });
      return;
    }
    res.json({
      status: 'ok',
      recordingId: profile.card.recordingId,
      timeline: profile.timeline
    });
  } catch (err: any) {
    console.error('[SongsAPI] GET /:recordingId/timeline error:', err);
    res.status(500).json({ error: err?.message || 'Failed to load song timeline' });
  }
});

/**
 * GET /api/v1/songs/:recordingId/platforms
 * Verified/provisional platform identity relationships for a canonical recording.
 */
songsRouter.get('/:recordingId/platforms', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const identity = resolveEffectiveUserIdentity(
      req,
      typeof req.query.user_id === 'string' ? req.query.user_id : undefined,
      typeof req.query.user_email === 'string' ? req.query.user_email : undefined
    );
    const profile = await UniversalSongCardBuilder.buildSongMemoryProfile(
      identity.userId,
      String(req.params.recordingId || ''),
      extractHints(req)
    );
    if (!profile) {
      res.status(404).json({ error: 'Recording identity not found' });
      return;
    }
    res.json({
      status: 'ok',
      recordingId: profile.card.recordingId,
      platforms: profile.platformRelationships,
      matchAudit: profile.matchAudit
    });
  } catch (err: any) {
    console.error('[SongsAPI] GET /:recordingId/platforms error:', err);
    res.status(500).json({ error: err?.message || 'Failed to load recording platforms' });
  }
});

/**
 * GET /api/v1/songs/:recordingId/intelligence
 * Optional Musical Perception (MPE/TTMR) + Dopamine Vault intelligence + recommendation attribution.
 */
songsRouter.get('/:recordingId/intelligence', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const identity = resolveEffectiveUserIdentity(
      req,
      typeof req.query.user_id === 'string' ? req.query.user_id : undefined,
      typeof req.query.user_email === 'string' ? req.query.user_email : undefined
    );
    const profile = await UniversalSongCardBuilder.buildSongMemoryProfile(
      identity.userId,
      String(req.params.recordingId || ''),
      extractHints(req)
    );
    if (!profile) {
      res.status(404).json({ error: 'Recording identity not found' });
      return;
    }
    res.json({
      status: 'ok',
      recordingId: profile.card.recordingId,
      listeningState: profile.card.listeningState,
      mpeSummary: profile.card.mpeSummary,
      recommendationSummary: profile.card.recommendationSummary,
      dataNotices: profile.dataNotices
    });
  } catch (err: any) {
    console.error('[SongsAPI] GET /:recordingId/intelligence error:', err);
    res.status(500).json({ error: err?.message || 'Failed to load song intelligence' });
  }
});

export const userSongsRouter = Router();

/**
 * GET /api/v1/users/me/songs
 * Returns the authenticated user's UniversalSongCard collection.
 */
userSongsRouter.get('/', requireAuthInProduction, async (req: Request, res: Response) => {
  try {
    const identity = resolveEffectiveUserIdentity(
      req,
      typeof req.query.user_id === 'string' ? req.query.user_id : undefined,
      typeof req.query.user_email === 'string' ? req.query.user_email : undefined
    );
    const limit = Math.min(200, Math.max(1, parseInt(String(req.query.limit || '100'), 10) || 100));
    const offset = Math.max(0, parseInt(String(req.query.offset || '0'), 10) || 0);
    const list = await UniversalSongCardBuilder.listUserSongCards(identity.userId, { limit, offset });
    res.json({
      status: 'ok',
      user_id: identity.userId,
      songs: list.cards,
      has_more: list.hasMore,
      next_offset: list.nextOffset
    });
  } catch (err: any) {
    console.error('[SongsAPI] GET /users/me/songs error:', err);
    res.status(500).json({ error: err?.message || 'Failed to list user songs' });
  }
});

export default songsRouter;
