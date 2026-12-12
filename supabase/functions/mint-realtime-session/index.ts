// Supabase Edge Function: mint-realtime-session
// Validates the caller's Supabase JWT, loads strictly user-scoped preferences/history,
// and mints a short-lived OpenAI Realtime ephemeral client secret so OPENAI_API_KEY never leaves the server.

import { createClient } from 'https://esm.sh/@supabase/supabase-js@2';

const OPENAI_CLIENT_SECRETS_URL = 'https://api.openai.com/v1/realtime/client_secrets';
const OPENAI_SESSIONS_URL = 'https://api.openai.com/v1/realtime/sessions';
const GEMINI_AUTH_TOKENS_URL = 'https://generativelanguage.googleapis.com/v1alpha/auth_tokens';

function sanitizeApiKey(raw: string): string {
  return raw.split(/[\r\n]/)[0].replace(/^Bearer\s+/i, '').trim();
}

Deno.serve(async (req: Request) => {
  const origin = req.headers.get('Origin');
  const allowedOrigins = ['https://tunemind.co', ...(Deno.env.get('CORS_ALLOWED_ORIGIN') ?? '').split(',').map(value => value.trim())];
  const allowedOrigin = origin && allowedOrigins.includes(origin);
  const corsHeaders = {
    'Cache-Control': 'private, no-store',
    Vary: 'Origin',
    ...(allowedOrigin ? {
      'Access-Control-Allow-Origin': origin,
      'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type',
      'Access-Control-Allow-Methods': 'POST, OPTIONS'
    } : {})
  };
  if (req.method === 'OPTIONS') {
    return new Response(null, { status: origin && !allowedOrigin ? 403 : 204, headers: corsHeaders });
  }

  if (req.method !== 'POST') {
    return new Response(JSON.stringify({ error: 'Method not allowed' }), {
      status: 405,
      headers: { ...corsHeaders, 'Content-Type': 'application/json' }
    });
  }

  try {
    const supabaseUrl = Deno.env.get('SUPABASE_URL') ?? '';
    const supabaseAnonKey = Deno.env.get('SUPABASE_ANON_KEY') ?? '';
    const openAiApiKey = sanitizeApiKey(Deno.env.get('OPENAI_API_KEY') ?? '');
    const geminiApiKey = sanitizeApiKey(
      Deno.env.get('GEMINI_API_KEY') ??
      Deno.env.get('GOOGLE_AI_API_KEY') ??
      Deno.env.get('GOOGLE_API_KEY') ??
      ''
    );

    if (!supabaseUrl || !supabaseAnonKey) {
      return new Response(JSON.stringify({ error: 'Supabase environment is not configured' }), {
        status: 500,
        headers: { ...corsHeaders, 'Content-Type': 'application/json' }
      });
    }
    if (!openAiApiKey && !geminiApiKey) {
      return new Response(JSON.stringify({ error: 'Neither GEMINI_API_KEY nor OPENAI_API_KEY is configured in Supabase Edge Function secrets' }), {
        status: 500,
        headers: { ...corsHeaders, 'Content-Type': 'application/json' }
      });
    }

    const authHeader = req.headers.get('Authorization') ?? '';
    const token = /^Bearer\s+(\S+)$/i.exec(authHeader.trim())?.[1];
    if (!token || token.length > 8192) {
      return new Response(JSON.stringify({ error: 'Missing Authorization Bearer JWT' }), {
        status: 401,
        headers: { ...corsHeaders, 'Content-Type': 'application/json' }
      });
    }

    // Bind client to the caller's JWT so RLS isolates every query strictly to auth.uid()
    const supabase = createClient(supabaseUrl, supabaseAnonKey, {
      global: { headers: { Authorization: `Bearer ${token}` } },
      auth: { persistSession: false, autoRefreshToken: false }
    });

    const { data: userData, error: userErr } = await supabase.auth.getUser(token);
    if (userErr || !userData?.user) {
      return new Response(JSON.stringify({ error: 'Invalid or expired Supabase JWT' }), {
        status: 401,
        headers: { ...corsHeaders, 'Content-Type': 'application/json' }
      });
    }

    const user = userData.user;
    const admissionUrl = new URL(
      '/api/v1/realtime/admission',
      Deno.env.get('TUNEMIND_REALTIME_BACKEND_URL') || 'https://tunemind.co'
    );
    if (admissionUrl.protocol !== 'https:' || admissionUrl.username || admissionUrl.password) {
      return new Response(JSON.stringify({ error: 'Voice admission is unavailable.' }), {
        status: 503, headers: { ...corsHeaders, 'Content-Type': 'application/json' }
      });
    }
    const admission = await fetch(admissionUrl, {
      method: 'POST',
      redirect: 'error',
      headers: { Authorization: `Bearer ${token}` },
      signal: AbortSignal.timeout(8_000)
    }).catch(() => null);
    if (!admission?.ok || !(await admission.json().catch(() => null))?.allowed) {
      const status = admission?.status === 402 || admission?.status === 429 ? admission.status : 503;
      return new Response(JSON.stringify({
        error: status === 402 ? 'Realtime voice requires TuneMind Pro or a trial.'
          : status === 429 ? 'The voice allowance has been reached.'
          : 'Voice admission is unavailable.'
      }), { status, headers: { ...corsHeaders, 'Content-Type': 'application/json' } });
    }
    const userId = user.id;
    const userEmail = (user.email ?? '').trim().toLowerCase();
    const userFilter = userEmail
      ? `user_id.eq.${userId},user_id.eq.${userEmail}`
      : `user_id.eq.${userId}`;

    // Load strictly user-scoped preferences, taste genome, top cards, and recent interventions in parallel
    const [profileRes, genomeRes, topCardsRes, recentTurnsRes] = await Promise.all([
      supabase
        .from('profiles')
        .select('display_name, spotify_connected, private_session_enabled, merge_duplicate_plays, preferred_target_player, taste_archetype')
        .eq('id', userId)
        .maybeSingle(),
      supabase
        .from('user_taste_genome')
        .select('top_artists_json, approved_tracks_json, rejected_tracks_json')
        .or(userFilter)
        .limit(1)
        .maybeSingle(),
      supabase
        .from('track_cards')
        .select('title, artist, verified_play_count, is_in_vault, spotify_uri')
        .or(userFilter)
        .order('verified_play_count', { ascending: false })
        .limit(8),
      supabase
        .from('agent_interventions')
        .select('trigger_transcript, agent_tts_response, os_intent, created_at')
        .or(userFilter)
        .order('created_at', { ascending: false })
        .limit(4)
    ]);

    const parseJsonArray = (raw: unknown): unknown[] => {
      if (typeof raw !== 'string' || !raw.trim()) return [];
      try {
        const parsed = JSON.parse(raw);
        return Array.isArray(parsed) ? parsed : [];
      } catch {
        return [];
      }
    };

    const configuredProvider = String(
      Deno.env.get('REALTIME_PROVIDER') || 'auto'
    ).trim().toLowerCase();

    const useGemini =
      (configuredProvider === 'gemini' && Boolean(geminiApiKey)) ||
      (configuredProvider !== 'openai' && Boolean(geminiApiKey));

    let activeProvider = useGemini ? 'gemini' : 'openai';
    let clientSecret = '';
    let wsUrl = '';
    let expiresAt: string | number | null = null;
    let resolvedModel = '';
    let resolvedVoice = '';

    if (activeProvider === 'gemini') {
      const geminiModelRaw = String(
        Deno.env.get('GEMINI_LIVE_MODEL') || 'models/gemini-4-live'
      ).trim();
      const geminiModel = geminiModelRaw.startsWith('models/') ? geminiModelRaw : `models/${geminiModelRaw}`;
      resolvedVoice = String(Deno.env.get('GEMINI_LIVE_VOICE') || 'Aoede').trim();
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
        return new Response(
          JSON.stringify({
            error: `Failed to mint Gemini Live ephemeral token (${authTokResp.status})`
          }),
          { status: 502, headers: { ...corsHeaders, 'Content-Type': 'application/json' } }
        );
      }

      const tokJson: any = await authTokResp.json();
      clientSecret = String(tokJson?.name || '').trim();
      expiresAt = tokJson?.expireTime ?? expireIso;
      resolvedModel = geminiModel;
      wsUrl = `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContentConstrained?access_token=${encodeURIComponent(clientSecret)}`;
    } else {
      const model = String(Deno.env.get('OPENAI_REALTIME_MODEL') || 'gpt-realtime').trim();
      const voice = String(Deno.env.get('OPENAI_TTS_VOICE') || 'coral').trim();
      resolvedVoice = voice;

      let minted: any = null;
      const gaResp = await fetch(OPENAI_CLIENT_SECRETS_URL, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${openAiApiKey}`,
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
            Authorization: `Bearer ${openAiApiKey}`,
            'Content-Type': 'application/json'
          },
          body: JSON.stringify({
            model: model === 'gpt-realtime' ? 'gpt-4o-realtime-preview' : model,
            voice
          })
        });
        if (!legacyResp.ok) {
          await legacyResp.body?.cancel().catch(() => {});
          return new Response(
            JSON.stringify({
              error: `Failed to mint OpenAI Realtime secret (${gaResp.status}/${legacyResp.status})`
            }),
            { status: 502, headers: { ...corsHeaders, 'Content-Type': 'application/json' } }
          );
        }
        minted = await legacyResp.json();
      }

      clientSecret = minted?.value ?? minted?.client_secret?.value ?? '';
      expiresAt = minted?.expires_at ?? minted?.client_secret?.expires_at ?? null;
      resolvedModel = minted?.session?.model ?? minted?.model ?? model;
    }

    if (!clientSecret) {
      return new Response(JSON.stringify({ error: `${activeProvider} returned an empty ephemeral token` }), {
        status: 502,
        headers: { ...corsHeaders, 'Content-Type': 'application/json' }
      });
    }

    const profile = profileRes.data ?? null;
    const genome = genomeRes.data ?? null;

    return new Response(
      JSON.stringify({
        status: 'ok',
        provider: activeProvider,
        client_secret: clientSecret,
        ws_url: wsUrl,
        expires_at: expiresAt,
        model: resolvedModel,
        voice: resolvedVoice,
        user_context: {
          user_id: userId,
          email: userEmail,
          display_name: profile?.display_name ?? user.user_metadata?.full_name ?? user.user_metadata?.name ?? 'TuneMind Listener',
          taste_archetype: profile?.taste_archetype ?? '',
          preferred_target_player: profile?.preferred_target_player ?? '',
          spotify_connected_in_profile: Boolean(profile?.spotify_connected),
          private_session_enabled: Boolean(profile?.private_session_enabled),
          merge_duplicate_plays: profile?.merge_duplicate_plays ?? true,
          top_artists: parseJsonArray(genome?.top_artists_json).slice(0, 8),
          recently_approved_tracks: parseJsonArray(genome?.approved_tracks_json).slice(-6),
          recently_rejected_tracks: parseJsonArray(genome?.rejected_tracks_json).slice(-6),
          top_track_cards: topCardsRes.data ?? [],
          recent_interventions: recentTurnsRes.data ?? []
        }
      }),
      {
        status: 200,
        headers: { ...corsHeaders, 'Content-Type': 'application/json' }
      }
    );
  } catch {
    return new Response(
      JSON.stringify({ error: 'Could not create a realtime voice session' }),
      {
        status: 500,
        headers: { ...corsHeaders, 'Content-Type': 'application/json' }
      }
    );
  }
});
