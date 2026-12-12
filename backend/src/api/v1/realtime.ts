import { requirePremium } from '../../middleware/requirePremium';
import { Router, Request, Response } from 'express';
import { requireAuth, resolveEffectiveUserIdentity } from '../../middleware/authMiddleware';
import { enforceAiQuota } from './reasoning';
import { getOpenAIApiKey } from '../../domain/reasoning/OpenAIAdapter';
import { SupabaseIntelligenceStore } from '../../domain/storage/SupabaseIntelligenceStore';
import { TrackCardStore } from '../../domain/storage/TrackCardStore';

const router = Router();

// Used by the verified Supabase realtime function before a provider token is minted.
router.post('/admission', requireAuth, requirePremium, async (req: Request, res: Response) => {
  try {
    if (!(await enforceAiQuota(req, res, 'voice'))) return;
    res.json({ allowed: true });
  } catch {
    res.status(503).json({ error: 'Voice admission is unavailable.' });
  }
});

const OPENAI_CLIENT_SECRETS_URL = 'https://api.openai.com/v1/realtime/client_secrets';
const OPENAI_SESSIONS_URL = 'https://api.openai.com/v1/realtime/sessions';
const GEMINI_AUTH_TOKENS_URL = 'https://generativelanguage.googleapis.com/v1alpha/auth_tokens';

function sanitizeApiKey(raw: string): string {
  return raw.split(/[\r\n]/)[0].replace(/^Bearer\s+/i, '').trim();
}

/**
 * POST /api/v1/realtime/session
 * Validates the user's JWT, loads strictly user-scoped Supabase memory/cards,
 * and mints a short-lived ephemeral token (Gemini Live when GEMINI_API_KEY is active,
 * or OpenAI Realtime when configured/selected) so API keys stay server-side.
 */
router.post('/session', requireAuth, requirePremium, async (req: Request, res: Response) => {
  res.setHeader('Cache-Control', 'private, no-store');
  try {
    const apiKey = sanitizeApiKey(getOpenAIApiKey());
    const geminiApiKey = sanitizeApiKey(
      process.env.GEMINI_API_KEY ||
      process.env.GOOGLE_AI_API_KEY ||
      process.env.GOOGLE_API_KEY ||
      ''
    );
    const body = req.body || {};
    const requestsGemini4 = body.model === 'gemini-4-live';

    if ((!apiKey || requestsGemini4) && !geminiApiKey) {
      return res.status(503).json({ code: 'AI_PROVIDER_UNAVAILABLE', error: 'Voice is temporarily unavailable.' });
    }
    if (!(await enforceAiQuota(req, res, 'voice'))) return;

    const identity = resolveEffectiveUserIdentity(req, body.user_id, body.user_email);
    const userId = identity.userId;

    const configuredProvider = String(
      process.env.REALTIME_PROVIDER || 'auto'
    ).trim().toLowerCase();

    const useGemini = requestsGemini4 || (configuredProvider !== 'openai' && Boolean(geminiApiKey));

    const [memory, cardSnap] = await Promise.all([
      SupabaseIntelligenceStore.fetchUserLongTermMemory(userId).catch(() => null),
      TrackCardStore.getSnapshot(userId).catch(() => null)
    ]);

    let activeProvider: 'gemini' | 'openai' = useGemini ? 'gemini' : 'openai';
    let clientSecret = '';
    let wsUrl = '';
    let expiresAt: string | number | null = null;
    let resolvedModel = '';
    let resolvedVoice = '';

    if (activeProvider === 'gemini') {
      const geminiModelRaw = String(
        (requestsGemini4 ? 'models/gemini-4-live' : process.env.GEMINI_LIVE_MODEL) || 'models/gemini-4-live'
      ).trim();
      const geminiModel = geminiModelRaw.startsWith('models/') ? geminiModelRaw : `models/${geminiModelRaw}`;
      resolvedVoice = String(process.env.GEMINI_LIVE_VOICE || 'Aoede').trim();
      const expireIso = new Date(Date.now() + 30 * 60_000).toISOString();
      const newSessionExpireIso = new Date(Date.now() + 2 * 60_000).toISOString();

      const authTokResp = await fetch(GEMINI_AUTH_TOKENS_URL, {
        method: 'POST',
        headers: {
          'x-goog-api-key': geminiApiKey,
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({
          uses: 1,
          expireTime: expireIso,
          newSessionExpireTime: newSessionExpireIso
        }),
        signal: AbortSignal.timeout(10_000)
      });

      if (!authTokResp.ok) {
        await authTokResp.body?.cancel().catch(() => {});
        const busy = authTokResp.status === 429;
        return res.status(502).json({
          code: busy ? 'AI_PROVIDER_BUSY' : 'AI_PROVIDER_UNAVAILABLE',
          error: busy ? 'Voice is at capacity. Try again in a moment.' : 'Voice is temporarily unavailable.'
        });
      }

      const tokJson: any = await authTokResp.json();
      clientSecret = String(tokJson?.name || '').trim();
      expiresAt = tokJson?.expireTime ?? expireIso;
      resolvedModel = geminiModel;
      wsUrl = `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContentConstrained?access_token=${encodeURIComponent(clientSecret)}`;
    } else {
      const model = String(process.env.OPENAI_REALTIME_MODEL || 'gpt-realtime').trim();
      const voice = String(process.env.OPENAI_TTS_VOICE || 'coral').trim();
      resolvedVoice = voice;

      let minted: any = null;
      const gaResp = await fetch(OPENAI_CLIENT_SECRETS_URL, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${apiKey}`,
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({
          expires_after: { anchor: 'created_at', seconds: 600 },
          session: {
            type: 'realtime',
            model,
            audio: {
              output: { voice }
            }
          }
        })
      });

      if (gaResp.ok) {
        minted = await gaResp.json();
      } else {
        await gaResp.body?.cancel().catch(() => {});
        const legacyResp = await fetch(OPENAI_SESSIONS_URL, {
          method: 'POST',
          headers: {
            Authorization: `Bearer ${apiKey}`,
            'Content-Type': 'application/json'
          },
          body: JSON.stringify({
            model: model === 'gpt-realtime' ? 'gpt-4o-realtime-preview' : model,
            voice
          })
        });
        if (!legacyResp.ok) {
          await legacyResp.body?.cancel().catch(() => {});
          return res.status(502).json({
            error: `OpenAI Realtime mint failed (${gaResp.status}/${legacyResp.status})`
          });
        }
        minted = await legacyResp.json();
      }

      clientSecret = minted?.value ?? minted?.client_secret?.value ?? '';
      expiresAt = minted?.expires_at ?? minted?.client_secret?.expires_at ?? null;
      resolvedModel = minted?.session?.model ?? minted?.model ?? model;
    }

    if (!clientSecret) {
      return res.status(502).json({ error: `${activeProvider} returned an empty ephemeral client secret` });
    }

    const topCards = (cardSnap?.track_cards || [])
      .slice()
      .sort((a, b) => (b.verified_play_count || 0) - (a.verified_play_count || 0))
      .slice(0, 8)
      .map(c => ({
        title: c.title,
        artist: c.artist,
        verified_play_count: c.verified_play_count || 0,
        is_in_vault: Boolean(c.is_in_vault),
        spotify_uri: c.spotify_uri || null
      }));

    return res.json({
      status: 'ok',
      provider: activeProvider,
      client_secret: clientSecret,
      ws_url: wsUrl,
      expires_at: expiresAt,
      model: resolvedModel,
      voice: resolvedVoice,
      user_context: {
        user_id: userId,
        email: identity.userEmail || '',
        top_artists: memory?.topArtistsOverTime?.slice(0, 8) || [],
        recently_approved_tracks: memory?.approvedTracks?.slice(-6) || [],
        recently_rejected_tracks: memory?.rejectedTracks?.slice(-6) || [],
        top_track_cards: topCards,
        recent_interventions: memory?.recentInterventions?.slice(0, 4) || []
      }
    });
  } catch {
    console.error('[Realtime] Session mint failed');
    return res.status(500).json({ error: 'Failed to create a realtime voice session' });
  }
});

export default router;
