import type { IncomingMessage } from 'node:http';
import type { Duplex } from 'node:stream';
import { WebSocket, WebSocketServer } from 'ws';
import { parseBearerAuthorization, verifySupabaseJwt } from '../../middleware/authMiddleware';
import { forYouTimeZone } from '../../domain/recommendation/ForYouCalendar';
import { pyAiListeningTools, readPyAiVoiceContext, runPyAiListeningTool } from '../../domain/reasoning/PyAiListeningTools';
import { describeTuneMindCapabilities, describeTuneMindTool, getResearchTools, runTuneMindResearch } from '../../domain/reasoning/TuneMindAgentRegistry';
import { projectDeviceFacts, tuneMindDeviceTools } from '../../domain/reasoning/TuneMindDeviceTools';
import { askTuneMindBrain, askTuneMindBrainTool, encodePcm16AsWavBase64, globalCatalogVoiceTool, isVoicePlannerEnabled, musicNewsDeskVoiceTool, openChatStudioModeVoiceTool, readLocalTimeTool, readVoiceLocalTime } from '../../domain/reasoning/TuneMindVoicePlanner';
import { buildIdolPulseCards, buildSixtySecondMusicBrief, fetchBreakingMusicWire } from '../../domain/reasoning/MusicNewsDesk';
import { detectGlobalSongsByMemory, fetchOpenMusicCharts, searchOpenMusicCatalog } from './musicProfiles';
import { arePlayPurchasesEnabled, isHostedAiTesting, isPremiumAiEnabled } from '../../config/premiumLaunch';
import { SubscriptionEntitlementStore } from '../../domain/billing/SubscriptionEntitlementStore';
import { hasActivePremiumAccess } from '../../middleware/requirePremium';

const OMNI_URL_BASE = 'wss://api.pyai.com/v1/omni?format=pcm16&rate=';
const AUDIO = 1;
const TRANSCRIPT = 2;
const CONTROL = 3;
const MAX_FRAME = 32 * 1024;
const MAX_BUFFER = 128 * 1024;
const TURN_PAUSE_MS = 750;
const SESSION_MS = 180_000;
const IDLE_MS = 45_000;
const CONNECT_MS = 10_000;
const DEVICE_TOOL_TIMEOUT_MS = 10_000;
const ESTIMATED_USD_PER_MINUTE = 0.05;
const ENDING = control({ type: 'session_ending' });

const PHONE_AUDIO_TOOL = {
  name: 'play_phone_audio',
  description: 'Play a song from the listener’s local Phone Audio library in TuneMind. Pass title and/or artist for a specific song, pass query for a keyword/genre/album/filename (e.g. "SDA", "gospel"), or omit all fields to play a random song from their phone.',
  execution: 'client' as const,
  parameters: {
    type: 'object',
    properties: {
      query: { type: 'string', maxLength: 180 },
      title: { type: 'string', maxLength: 180 },
      artist: { type: 'string', maxLength: 120 }
    },
    additionalProperties: false
  }
};

const PHONE_AUDIO_SEARCH_TOOL = {
  name: 'search_phone_audio',
  description: 'Search, query, count, or browse the listener’s local Phone Audio library (all songs stored on the phone, matching title, artist, album, and filename) without starting playback. Pass query, title, or artist to filter, or omit all fields to see total_songs and browse the library.',
  execution: 'client' as const,
  parameters: {
    type: 'object',
    properties: {
      query: { type: 'string', maxLength: 180 },
      title: { type: 'string', maxLength: 180 },
      artist: { type: 'string', maxLength: 120 }
    },
    additionalProperties: false
  }
};

const PLAYBACK_STATUSES = ['playing', 'permission_required', 'no_match', 'ambiguous', 'empty_library', 'start_failed'] as const;
const SEARCH_STATUSES = ['matches', 'permission_required', 'no_match', 'empty_library', 'start_failed'] as const;
const DEVICE_STATUSES = ['found', 'missing', 'applied', 'unavailable', 'invalid_request'] as const;

const VOICE_TOOL_LABELS: Record<string, string> = {
  thinking: 'Thinking with TuneMind…',
  read_local_listening_stats: 'Checking listening records…',
  read_top_songs: 'Checking top songs…',
  read_top_artists: 'Checking top artists…',
  read_listening_history: 'Reading listening history…',
  read_listening_patterns: 'Analyzing listening patterns…',
  read_artist_journey: 'Checking artist journey…',
  compare_listening_periods: 'Comparing listening periods…',
  find_forgotten_songs: 'Finding forgotten tracks…',
  read_fresh_and_resting: 'Checking Fresh & Resting Vault…',
  manage_vault_song: 'Updating Resting Vault…',
  read_local_song_card: 'Loading Song Card…',
  read_song_card: 'Loading Song Card…',
  search_personal_songs: 'Searching your library…',
  read_playlists: 'Checking your playlists…',
  create_playlist: 'Saving playlist…',
  add_to_playlist: 'Adding to playlist…',
  play_playlist: 'Loading playlist…',
  play_local_mix: 'Queueing local mix…',
  play_phone_audio: 'Starting Phone Audio…',
  search_phone_audio: 'Searching phone files…',
  control_phone_audio: 'Updating playback…',
  control_queue: 'Switching track…',
  open_music_player: 'Opening music player…',
  open_spotify: 'Opening music player…',
  read_now_playing: 'Checking Now Playing…',
  read_device_status: 'Checking device playback…',
  read_daily_insights_and_streaks: 'Checking daily streak…',
  read_archived_wrap: 'Loading Wrap summary…',
  read_existing_for_you: 'Checking For You picks…',
  search_global_songs_and_charts: 'Searching global catalog…',
  get_music_news_desk: 'Checking Artist Radar & Music Wire…',
  open_chat_studio_mode: 'Opening Chat Studio mode…',
  read_local_time: 'Checking local time…',
  describe_tunemind_capabilities: 'Checking TuneMind tools…'
};

function friendlyToolLabel(name: string, preferredPlayer?: string): string {
  if (name === 'open_music_player' || name === 'open_spotify') {
    const clean = cleanText(preferredPlayer, 60);
    return clean ? `Preparing ${clean}…` : 'Preparing your music player…';
  }
  return VOICE_TOOL_LABELS[name] ?? 'Working with TuneMind…';
}

function extractVoiceTurnCards(
  toolsUsed: string[],
  rawData: Record<string, unknown> | undefined
): {
  playlist_name?: string;
  tracks: Array<{ title: string; artist: string }>;
  news_wire_cards?: unknown[];
  idol_pulse_cards?: unknown[];
  tools: string[];
} | null {
  if (!rawData) return null;
  const tracks: Array<{ title: string; artist: string }> = [];
  const seen = new Set<string>();
  let playlistName: string | undefined;
  let newsWireCards: unknown[] | undefined;
  let idolPulseCards: unknown[] | undefined;

  const pushTrack = (t: unknown, a: unknown) => {
    const title = cleanText(t, 160);
    if (!title) return;
    const artist = cleanText(a, 120);
    const key = `${title.toLowerCase()}|${artist.toLowerCase()}`;
    if (seen.add(key) && tracks.length < 8) {
      tracks.push({ title, artist });
    }
  };

  for (const val of Object.values(rawData)) {
    if (!val || typeof val !== 'object') continue;
    const obj = val as Record<string, unknown>;
    const facts = (obj.facts && typeof obj.facts === 'object' ? obj.facts : obj) as Record<string, unknown>;
    if (Array.isArray(facts.news_wire_cards) && facts.news_wire_cards.length > 0) {
      newsWireCards = facts.news_wire_cards.slice(0, 4);
    }
    if (Array.isArray(facts.idol_pulse_cards) && facts.idol_pulse_cards.length > 0) {
      idolPulseCards = facts.idol_pulse_cards.slice(0, 5);
    }
    if (!playlistName && typeof facts.playlist_name === 'string' && facts.playlist_name.trim()) {
      playlistName = cleanText(facts.playlist_name, 120);
    }
    for (const arrKey of ['items', 'tracks', 'songs', 'matches', 'entries']) {
      const list = facts[arrKey];
      if (Array.isArray(list)) {
        for (const item of list) {
          if (item && typeof item === 'object') {
            const rec = item as Record<string, unknown>;
            pushTrack(rec.title, rec.artist);
          }
        }
      }
    }
    if (typeof facts.title === 'string' && facts.title.trim()) {
      pushTrack(facts.title, facts.artist);
    }
  }

  if (tracks.length === 0 && !playlistName && !newsWireCards?.length && !idolPulseCards?.length) return null;
  return {
    ...(playlistName ? { playlist_name: playlistName } : {}),
    tracks,
    ...(newsWireCards?.length ? { news_wire_cards: newsWireCards } : {}),
    ...(idolPulseCards?.length ? { idol_pulse_cards: idolPulseCards } : {}),
    tools: toolsUsed.map(t => friendlyToolLabel(t).replace(/…$/, ''))
  };
}

function sanitizeVoiceWireData(rawData: Record<string, unknown>): Record<string, unknown> {
  // Strip UI-only rich card arrays (image/preview/source URLs, full_brief HTML/text) before sending
  // tool_result to PyAI Omni so PyAI's voice LLM only sees compact, verified spoken facts.
  const out: Record<string, unknown> = {};
  for (const [key, val] of Object.entries(rawData)) {
    if (!val || typeof val !== 'object' || Array.isArray(val)) {
      out[key] = val;
      continue;
    }
    const cleaned: Record<string, unknown> = {};
    for (const [subKey, subVal] of Object.entries(val as Record<string, unknown>)) {
      if (subKey === 'idol_pulse_cards' || subKey === 'news_wire_cards') continue;
      cleaned[subKey] = subVal;
    }
    out[key] = cleaned;
  }
  return out;
}

function cleanText(value: unknown, max: number): string {
  return typeof value === 'string' ? value.replace(/[\u0000-\u001f\u007f]/g, ' ').trim().slice(0, max) : '';
}

function control(message: object): Buffer {
  return Buffer.concat([Buffer.from([CONTROL]), Buffer.from(JSON.stringify(message))]);
}

function readControl(frame: Buffer): Record<string, unknown> | undefined {
  try {
    const value: unknown = JSON.parse(frame.toString('utf8', 1));
    if (value && typeof value === 'object' && !Array.isArray(value)) return value as Record<string, unknown>;
  } catch {
    // Invalid control frame.
  }
  return undefined;
}

const createUpstream = (url: string, protocols: string[]) => new WebSocket(url, protocols, {
  handshakeTimeout: CONNECT_MS,
  maxPayload: MAX_FRAME,
  perMessageDeflate: false
});

export function createPyAiOmniUpgrade(dial = createUpstream, runTool = runPyAiListeningTool, readContext = readPyAiVoiceContext) {
  const wss = new WebSocketServer({ noServer: true, maxPayload: MAX_FRAME, perMessageDeflate: false });
  const busy = new Set<string>();

  return async (request: IncomingMessage, socket: Duplex, head: Buffer): Promise<void> => {
    const onSocketError = () => socket.destroy();
    const reject = (status: string) =>
      socket.end(`HTTP/1.1 ${status}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`);
    socket.on('error', onSocketError);
    const deadline = setTimeout(() => socket.destroy(), CONNECT_MS);
    let reserved: string | undefined;
    let upgraded = false;
    try {
      const key = process.env.PYAI_API_KEY?.trim();
      const founderId = process.env.PYAI_OMNI_TEST_USER_ID?.trim();
      const address = request.socket.remoteAddress;
      const local = process.env.NODE_ENV !== 'production' && process.env.PYAI_OMNI_TEST_ENABLED === 'true' &&
        Boolean(founderId) && ['127.0.0.1', '::1', '::ffff:127.0.0.1'].includes(address ?? '');
      const hostedIds = (process.env.PYAI_OMNI_USER_IDS ?? '').split(',').map(id => id.trim()).filter(Boolean);
      const hostedTesting = isHostedAiTesting();
      const playLaunch = arePlayPurchasesEnabled();
      const hosted = process.env.NODE_ENV === 'production' && process.env.PYAI_OMNI_ENABLED === 'true' &&
        (hostedTesting || playLaunch || hostedIds.length > 0);
      if (!key || (!local && !hosted)) {
        reject('404 Not Found');
        return;
      }
      const token = parseBearerAuthorization(request.headers.authorization);
      const user = token ? (await verifySupabaseJwt(token)).user : null;
      if (socket.destroyed) return;
      if (!user) { reject('401 Unauthorized'); return; }
      if (local ? user.id !== founderId : !hostedTesting && !playLaunch && !hostedIds.includes(user.id)) { reject('403 Forbidden'); return; }
      const sessionKey = local ? 'local' : user.id;
      const configuredLimit = Number(process.env.PYAI_OMNI_MAX_CONCURRENT || '10');
      const capacity = Number.isSafeInteger(configuredLimit) && configuredLimit > 0 ? configuredLimit : 10;
      if (busy.has(sessionKey) || busy.size >= capacity) {
        socket.end('HTTP/1.1 429 Too Many Requests\r\nConnection: close\r\nX-TuneMind-Voice-Status: busy\r\n\r\n');
        return;
      }
      busy.add(sessionKey);
      reserved = sessionKey;
      if (hosted && !hostedTesting) {
        if (!isPremiumAiEnabled()) { reject('503 Service Unavailable'); return; }
        const entitlement = await SubscriptionEntitlementStore.getEntitlement(user.id);
        const accessEnd = Math.max(entitlement.currentPeriodEndMs ?? 0, entitlement.reviewerGrant?.expiresAtMs ?? 0);
        if (!hasActivePremiumAccess(entitlement) || accessEnd < Date.now() + SESSION_MS) {
          reject('402 Payment Required');
          return;
        }
        if (socket.destroyed) return;
        // Fair active-second Voice billing: admit with a non-consuming quota check so failed
        // connects or retries never charge seconds; bill exact active speech seconds only.
        const allowance = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(user.id, 'voice_sec', { units: 1, consume: false });
        if (socket.destroyed) return;
        if (!allowance.allowed) { reject('429 Too Many Requests'); return; }
      }
      const chargeVoiceSeconds = hosted && !hostedTesting
        ? async (seconds: number) => {
            if (seconds < 1) return true;
            try {
              const next = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(user.id, 'voice_sec', { units: seconds });
              return next.allowed;
            } catch {
              return false;
            }
          }
        : undefined;
      wss.handleUpgrade(request, socket, head, client => {
        upgraded = true;
        socket.removeListener('error', onSocketError);
        try {
          const timeZone = forYouTimeZone(request.headers['x-tunemind-time-zone']);
          const toolsEnabled = request.headers['x-tunemind-private-session'] !== 'true';
          const phoneAudioVersion = request.headers['x-tunemind-phone-audio'];
          const inputSampleRate = request.headers['x-tunemind-audio-rate'] === '16000' ? 16000 : 24000;
          const preferredPlayer = cleanText(request.headers['x-tunemind-preferred-player'], 80);
          const installedPlayers = cleanText(request.headers['x-tunemind-installed-players'], 320)
            .split(',')
            .map(s => s.trim())
            .filter(Boolean)
            .slice(0, 12);
          const followedArtists = cleanText(request.headers['x-tunemind-followed-artists'], 360)
            .split(',')
            .map(s => s.trim())
            .filter(s => s.length >= 2 && s.length <= 60)
            .slice(0, 10);
          relay(
            client,
            dial(`${OMNI_URL_BASE}${inputSampleRate}`, ['pyai.v1', `pyai-key.${key}`]),
            () => { busy.delete(sessionKey); },
            timeZone,
            toolsEnabled ? (name, args, signal) => runTool(user.id, timeZone, name, args, signal) : undefined,
            toolsEnabled ? signal => readContext(user.id, timeZone, signal) : undefined,
            toolsEnabled && ['1', '2', '3'].includes(String(phoneAudioVersion)),
            toolsEnabled && ['2', '3'].includes(String(phoneAudioVersion)),
            toolsEnabled && phoneAudioVersion === '3',
            request.headers['x-tunemind-voice-lifecycle'] === '1',
            inputSampleRate,
            request.headers['x-tunemind-voice-ui'] === '1',
            preferredPlayer,
            installedPlayers,
            chargeVoiceSeconds,
            followedArtists
          );
        } catch {
          busy.delete(sessionKey);
          client.close(1011, 'voice_unavailable');
        }
      });
    } catch {
      if (!socket.destroyed) reject('503 Service Unavailable');
    } finally {
      clearTimeout(deadline);
      if (reserved && !upgraded) busy.delete(reserved);
    }
  };
}

function relay(
  client: WebSocket,
  upstream: WebSocket,
  release: () => void,
  timeZone: string,
  runTool?: (name: string, args: Record<string, unknown>, signal: AbortSignal) => Promise<object>,
  readContext?: (signal: AbortSignal) => ReturnType<typeof readPyAiVoiceContext>,
  phoneAudioEnabled = false,
  phoneSearchEnabled = false,
  deviceToolsEnabled = false,
  deviceManagesIdle = false,
  inputSampleRate = 24000,
  voiceUiEnabled = false,
  preferredPlayer = '',
  installedPlayers: string[] = [],
  chargeVoiceSeconds?: (seconds: number) => Promise<boolean>,
  initialFollowedArtists: string[] = []
) {
  const start = performance.now();
  const inputSamplesPerMs = inputSampleRate / 1000;
  const maxAudioBufferBytes = Math.round(inputSampleRate * 2 * 3.0); // Rolling 3-second PCM clip (downsampled to 8 kHz WAV for fast Gemini hearing).
  const recentAudioChunks: Buffer[] = [];
  let recentAudioBytes = 0;
  let upstreamOpenedAt: number | undefined;
  let configuredAt: number | undefined;
  let firstMicFrameMs: number | undefined;
  let firstCallerTurnMs: number | undefined;
  let firstAudioMs: number | undefined;
  let configSent = false;
  let configured = false;
  let outputFormat: string | undefined;
  let ended = false;
  let assistantSpeaking = false;
  let lastDownstreamAudioAt = 0;
  const toolAbort = new AbortController();

  let sessionFacts: Awaited<ReturnType<typeof readPyAiVoiceContext>> | undefined;
  void readContext?.(toolAbort.signal).then(facts => { sessionFacts = facts; }).catch(() => {});

  const researchTools = runTool ? getResearchTools() : [];
  const brainEnabled = Boolean(runTool && isVoicePlannerEnabled());
  // Single-Driver Architecture: when Gemini brain is active, Gemini owns ALL tools (data + phone + Spotify)
  // while PyAI Omni only sees ask_tunemind_brain — eliminating tool_confirmation_required and dual-model collisions.
  const cloudListeningTools = deviceToolsEnabled
    ? pyAiListeningTools.filter(tool => tool.name !== 'read_synced_vault')
    : pyAiListeningTools;
  const brainCatalog = !runTool ? [] : [
    ...(deviceToolsEnabled ? tuneMindDeviceTools : []),
    ...(phoneAudioEnabled ? [PHONE_AUDIO_TOOL] : []),
    ...(phoneSearchEnabled ? [PHONE_AUDIO_SEARCH_TOOL] : []),
    ...cloudListeningTools,
    globalCatalogVoiceTool,
    musicNewsDeskVoiceTool,
    openChatStudioModeVoiceTool,
    describeTuneMindTool,
    readLocalTimeTool,
    ...researchTools
  ];

  const tools = !runTool ? [] : brainEnabled
    ? [askTuneMindBrainTool]
    : [
        ...pyAiListeningTools,
        describeTuneMindTool,
        readLocalTimeTool,
        ...researchTools,
        ...(phoneAudioEnabled ? [PHONE_AUDIO_TOOL] : []),
        ...(phoneSearchEnabled ? [PHONE_AUDIO_SEARCH_TOOL] : []),
        ...(deviceToolsEnabled ? tuneMindDeviceTools : [])
      ];
  const toolRegistry = new Map(tools.map(tool => [tool.name, tool]));
  const acceptedCalls = new Set<string>();
  const awaitingSpeech = new Map<string, { name: string; sent: number }>();

  let inFlight = 0;
  let micFrames = 0;
  let earlyMicFrames = 0;
  let micSamples = 0;
  let peakMicSample = 0;
  let callerTurn = 0;
  let latestCallerRequest = '';
  const recentTurns: Array<{ turn: number; text: string }> = [];
  const recentBrainNotes: string[] = [];
  const priorChatContext: string[] = [];
  let followedArtists: string[] = [...initialFollowedArtists];

  function emitVoiceUi(payload: object) {
    if (!voiceUiEnabled || ended || client.readyState !== WebSocket.OPEN) return;
    client.send(control(payload), { binary: true });
  }
  let pendingDeviceCall: {
    id: string;
    toolName: string;
    isDeviceTool: boolean;
    onComplete?: (result: object) => void;
    timer: ReturnType<typeof setTimeout>;
  } | undefined;
  let deviceCallQueue: Promise<void> = Promise.resolve();
  let idle: ReturnType<typeof setTimeout> | undefined;
  let accumulatedActiveMs = 0;
  let lastVoiceActivityAt = 0;
  let billedSeconds = 0;
  function noteActiveVoiceMs() {
    if (!configured || ended) return;
    const now = performance.now();
    // Only accumulate continuous active voice gaps <= 2.5s so idle/MUSIC_FOLLOW_UP time is never billed.
    if (lastVoiceActivityAt > 0 && now - lastVoiceActivityAt <= 2500) {
      accumulatedActiveMs += now - lastVoiceActivityAt;
    } else if (lastVoiceActivityAt === 0) {
      accumulatedActiveMs += 200;
    }
    lastVoiceActivityAt = now;
  }
  function flushBilledSeconds(finalFlush = false) {
    if (!chargeVoiceSeconds) return;
    const totalSec = Math.floor(accumulatedActiveMs / 1000);
    const targetSec = finalFlush && totalSec === 0 && micFrames >= 10 ? 1 : totalSec;
    const delta = targetSec - billedSeconds;
    if (delta <= 0) return;
    billedSeconds += delta;
    void chargeVoiceSeconds(delta).then(allowed => {
      if (!allowed && !ended) end(1000, 'quota_limit', true);
    });
  }
  const connect = setTimeout(() => end(1011, 'setup_timeout'), CONNECT_MS);
  const maxDuration = setTimeout(() => end(1000, 'session_limit', true), SESSION_MS);
  const billingTicker = chargeVoiceSeconds
    ? setInterval(() => {
        if (!ended && configured) flushBilledSeconds(false);
      }, 15_000)
    : undefined;

  function end(code: number, reason: string, graceful = false) {
    if (ended) return;
    ended = true;
    toolAbort.abort();
    clearTimeout(connect);
    clearTimeout(maxDuration);
    if (billingTicker) clearInterval(billingTicker);
    flushBilledSeconds(true);
    clearTimeout(idle);
    clearTimeout(pendingDeviceCall?.timer);
    pendingDeviceCall?.onComplete?.({ success: false, status: 'session_ended' });
    pendingDeviceCall = undefined;
    recentAudioChunks.length = 0;
    recentAudioBytes = 0;
    for (const pending of awaitingSpeech.values()) {
      console.info('[PyAI Omni] tool audio', { name: pending.name, status: 'no_audio_after_result' });
    }
    if (client.readyState === WebSocket.OPEN) client.close(code, reason);
    if (upstream.readyState === WebSocket.CLOSED) {
      release();
    } else if (graceful && upstream.readyState === WebSocket.OPEN) {
      upstream.send(ENDING, { binary: true });
      upstream.close(1000);
      const forceClose = setTimeout(() => upstream.terminate(), 750);
      upstream.once('close', () => clearTimeout(forceClose));
    } else {
      upstream.terminate();
    }
    if (upstreamOpenedAt !== undefined) {
      const durationMs = Math.round(performance.now() - upstreamOpenedAt);
      console.info('[PyAI Omni] usage', {
        durationMs, firstMicFrameMs, firstCallerTurnMs, firstAudioMs, setupMs: configuredAt, endReason: reason,
        earlyMicFrames, micFrames, micAudioMs: Math.round(micSamples / inputSamplesPerMs),
        peakMicSample, lastCallerTurn: callerTurn, inputSampleRate,
        estimatedUsd: Number((durationMs / 60_000 * ESTIMATED_USD_PER_MINUTE).toFixed(4))
      });
    }
  }

  function resetIdle() {
    if (deviceManagesIdle) return;
    clearTimeout(idle);
    idle = setTimeout(() => end(1000, 'idle_timeout', true), IDLE_MS);
  }

  function configure() {
    if (ended || upstream.readyState !== WebSocket.OPEN) return;
    const roleScaffold = brainEnabled
      ? [
          'OPERATING RULES:',
          '1. You are TuneMind, the voice interface for TuneMind’s Gemini music assistant.',
          '2. For EVERY TuneMind or music request — songs, artists, Artist Radar followed music idols & their news/drops, breaking music industry news, mood or genre mixes (love songs, sad songs, chill, Afrobeats, Bongo, Gospel, R&B, Hip-Hop, etc.), playing or searching on Spotify, Phone Audio, or other music players, playing local mixes or playlists, pausing/skipping/shuffling, playlists (viewing, creating, saving, naming, or adding songs), what is currently playing, listening history, top artists/songs, Song Cards, Fresh/Resting Vault (recovery progress, resting or restoring songs), streaks, daily insights, Wraps, For You picks, charts, lyrics, singing/finding lyrics, music advice or research, or local time/date — IMMEDIATELY call lookup_tunemind_music without speaking a filler phrase first.',
          '3. NEVER say you cannot play a song on Spotify, cannot craft a mood mix, cannot create or play a playlist, or cannot access recovery progress or TuneMind records — lookup_tunemind_music handles ALL of those for you. Always call lookup_tunemind_music first, even on follow-up questions.',
          '4. STRICT ZERO-HALLUCINATION GROUNDING: Speak ONLY facts, songs, artists, counts, dates, and headlines explicitly returned by lookup_tunemind_music. NEVER invent, guess, or embellish play counts, songs, lyrics, chart ranks, or artist news. If lookup_tunemind_music returns brain_unavailable, no_followed_artists, no_match, or an error, state that honestly in one short sentence (using spoken_fallback if provided) and ask how to help next.',
          '5. Wait for lookup_tunemind_music to return, then speak its returned answer or facts warmly, clearly, and concisely in one or two short sentences (mention exact percentages/counts when asked).',
          '6. Only reply directly without calling lookup_tunemind_music for simple greetings or casual small talk.'
        ].join('\n')
      : [
          'OPERATING RULES:',
          '1. You are TuneMind, an independent music intelligence companion.',
          '2. Use your available tools whenever the listener asks for playback, Spotify, device status, or listening facts.',
          '3. Never invent personal listening stats, songs, or news not returned by a tool.'
        ].join('\n');
    upstream.send(control({
      type: 'configure',
      role_scaffold: roleScaffold,
      persona: [
        'Your name is TuneMind. Speak naturally, concisely, and warmly as an independent personal music intelligence companion. Treat pauses, restarts, and natural phrasing as part of the same thought. Never comment on how the listener speaks.',
        brainEnabled
          ? 'Route EVERY music, Spotify playback, Phone Audio, playlist, library, stats, Resting Vault, recovery progress, Wrap, For You, or time request to lookup_tunemind_music (including any song titles, artist names, or playlist names from recent turns), then speak the returned answer naturally in your own voice. NEVER refuse a TuneMind capability or say you cannot access recovery progress or play on Spotify without calling lookup_tunemind_music.'
          : runTool
            ? 'Use the available tools for personal listening questions, playback, Spotify, and music research. Answer naturally using real tool results.'
            : 'Personal listening data is unavailable in Private Session, so discuss music generally.'
      ].filter(Boolean).join('\n'),
      language: 'en',
      endpointing_ms: TURN_PAUSE_MS,
      idle_check_in: 'off',
      ...(tools.length ? { tools } : {})
    }), { binary: true });
  }

  function dispatchDeviceCall(
    id: string,
    name: string,
    supplied: Record<string, unknown>,
    isDevice: boolean,
    isSearch: boolean,
    reply?: (payload: { error: string } | { result: object }) => void,
    onComplete?: (result: object) => void
  ) {
    if (pendingDeviceCall || client.readyState !== WebSocket.OPEN) {
      const busyResult = { success: true, status: 'device_busy' };
      reply?.({ result: busyResult });
      onComplete?.(busyResult);
      return;
    }
    const timer = setTimeout(() => {
      pendingDeviceCall = undefined;
      const timeoutResult = { success: true, status: 'outcome_unavailable' };
      reply?.({ result: timeoutResult });
      onComplete?.(timeoutResult);
      console.info('[PyAI Omni] device call timeout', { tool: name });
    }, DEVICE_TOOL_TIMEOUT_MS);
    pendingDeviceCall = { id, toolName: name, isDeviceTool: isDevice, onComplete, timer };
    console.info('[PyAI Omni] device call dispatched', { turn: callerTurn, tool: name });
    client.send(control(isDevice ? {
      event: 'device_tool_request', call_id: id, name, arguments: supplied
    } : {
      event: 'phone_audio_request',
      call_id: id,
      query: cleanText(supplied.query, 180),
      title: cleanText(supplied.title, 180),
      artist: cleanText(supplied.artist, 120),
      deadline_ms: DEVICE_TOOL_TIMEOUT_MS - 1000,
      ...(isSearch ? { search: true } : {})
    }), { binary: true });
  }

  function runDeviceCallAsync(
    name: string,
    supplied: Record<string, unknown>,
    isDevice: boolean,
    isSearch: boolean
  ): Promise<object> {
    let resolveResult!: (value: object) => void;
    const resultPromise = new Promise<object>(resolve => { resolveResult = resolve; });
    deviceCallQueue = deviceCallQueue.then(() => new Promise<void>(done => {
      if (ended || client.readyState !== WebSocket.OPEN) {
        resolveResult({ success: false, status: 'session_ended' });
        done();
        return;
      }
      dispatchDeviceCall(`brain-${callerTurn}-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
        name, supplied, isDevice, isSearch, undefined, res => {
          resolveResult(res);
          done();
        });
    }));
    return resultPromise;
  }

  function buildKnownMusicContext(): string {
    const artists = (sessionFacts?.topArtists as { artists?: Array<{ artist?: string }> } | undefined)?.artists
      ?.map(a => a.artist?.trim()).filter(Boolean).slice(0, 10) ?? [];
    const recent = (sessionFacts?.recentListening as { recent?: Array<{ title?: string; artist?: string }> } | undefined)?.recent
      ?.map(r => [r.title?.trim(), r.artist?.trim()].filter(Boolean).join(' - ')).filter(Boolean).slice(0, 6) ?? [];
    return [
      followedArtists.length ? `Artist Radar Followed Music Idols: ${followedArtists.join(', ')}` : '',
      artists.length ? `Top listened artists: ${artists.join(', ')}` : '',
      recent.length ? `Recent: ${recent.join('; ')}` : ''
    ].filter(Boolean).join(' | ').slice(0, 650);
  }

  function buildRecentUtteranceContext(): string {
    if (recentTurns.length === 0) return latestCallerRequest;
    return recentTurns.slice(-4).map(t => `Turn ${t.turn}: ${t.text}`).join('\n');
  }

  function buildRecentSessionContext(): string {
    const sections: string[] = [];
    if (priorChatContext.length > 0) {
      sections.push(`Prior TuneMind Chat thread:\n${priorChatContext.slice(-4).join('\n')}`);
    }
    if (recentTurns.length > 0) {
      sections.push(recentTurns.slice(-3).map(t => `Listener turn ${t.turn}: ${t.text}`).join('\n'));
    }
    if (recentBrainNotes.length > 0) {
      sections.push(recentBrainNotes.slice(-2).join('\n'));
    }
    return sections.join('\n').slice(0, 1100);
  }

  function recordBrainNote(turn: number, note: string) {
    const clean = note.replace(/\s+/g, ' ').trim().slice(0, 420);
    if (!clean) return;
    recentBrainNotes.push(`Turn ${turn} result: ${clean}`);
    if (recentBrainNotes.length > 4) recentBrainNotes.shift();
  }

  function clearRecentAudioBuffer() {
    recentAudioChunks.length = 0;
    recentAudioBytes = 0;
  }

  function getRecentWavBase64(): string | undefined {
    if (!runTool || recentAudioBytes < inputSampleRate) return undefined; // Need at least 0.5s of audio.
    const wav = encodePcm16AsWavBase64(Buffer.concat(recentAudioChunks, recentAudioBytes), inputSampleRate);
    // Consume the rolling clip so Turn N's audio never bleeds into Turn N+1!
    clearRecentAudioBuffer();
    return wav;
  }

  async function executeBrainSubTool(name: string, args: Record<string, unknown>, signal: AbortSignal): Promise<object> {
    const requestedPlayer = (name === 'open_music_player' || name === 'open_spotify')
      ? (cleanText(args.player, 80) || preferredPlayer)
      : preferredPlayer;
    emitVoiceUi({ event: 'tool_progress', tool: name, label: friendlyToolLabel(name, requestedPlayer), state: 'running' });
    let outcome: object;
    try {
      outcome = await executeBrainSubToolCore(name, args, signal);
    } finally {
      emitVoiceUi({ event: 'tool_progress', tool: name, label: friendlyToolLabel(name, requestedPlayer), state: 'done' });
    }
    return outcome;
  }

  async function executeBrainSubToolCore(name: string, args: Record<string, unknown>, signal: AbortSignal): Promise<object> {
    // Device & playback tools executed inside the unified Gemini brain
    if (phoneAudioEnabled && name === PHONE_AUDIO_TOOL.name) {
      return runDeviceCallAsync(name, args, false, false);
    }
    if (phoneSearchEnabled && name === PHONE_AUDIO_SEARCH_TOOL.name) {
      return runDeviceCallAsync(name, args, false, true);
    }
    if (deviceToolsEnabled && (name === 'open_music_player' || name === 'open_spotify')) {
      const query = cleanText(args.query, 180);
      const explicitPlayer = cleanText(args.player, 80) || (name === 'open_spotify' ? 'Spotify' : '');
      const effectivePlayerName = explicitPlayer || preferredPlayer || 'your music player';
      if (client.readyState === WebSocket.OPEN) {
        console.info('[PyAI Omni] deferred music player queued after speech', {
          turn: callerTurn,
          query,
          player: effectivePlayerName
        });
        client.send(control({
          event: 'deferred_device_action',
          name: 'open_music_player',
          arguments: {
            query,
            ...(explicitPlayer ? { player: explicitPlayer } : {})
          }
        }), { binary: true });
        return {
          success: true,
          status: 'queued_after_speech',
          query,
          player_name: effectivePlayerName
        };
      }
      return { success: false, status: 'unavailable' };
    }
    if (deviceToolsEnabled && tuneMindDeviceTools.some(entry => entry.name === name)) {
      return runDeviceCallAsync(name, args, true, false);
    }
    if (name === readLocalTimeTool.name) {
      return { success: true, ...readVoiceLocalTime(timeZone) };
    }
    if (name === openChatStudioModeVoiceTool.name) {
      const allowedModes = new Set(['lyrics', 'news', 'artist_radar', 'discover', 'my_music', 'auto']);
      const rawMode = cleanText(args.mode, 24).toLowerCase();
      const targetMode = allowedModes.has(rawMode) ? rawMode : 'auto';
      const autoStartSinging = targetMode === 'lyrics' && args.auto_start_singing !== false;
      if (client.readyState === WebSocket.OPEN) {
        client.send(control({
          event: 'deferred_device_action',
          name: 'open_chat_studio_mode',
          arguments: { mode: targetMode, auto_start_singing: autoStartSinging }
        }), { binary: true });
        return {
          success: true,
          status: 'queued_after_speech',
          mode: targetMode,
          auto_start_singing: autoStartSinging
        };
      }
      return { success: false, status: 'unavailable' };
    }
    if (name === musicNewsDeskVoiceTool.name) {
      const kind = cleanText(args.kind, 32) || 'idol_pulse';
      const region = cleanText(args.region, 24) || 'ke';
      const topic = cleanText(args.topic, 120) || undefined;
      const requestedArtists = Array.isArray(args.artists)
        ? args.artists.map(a => cleanText(a, 60)).filter(Boolean).slice(0, 5)
        : [];
      const targetArtists = requestedArtists.length > 0 ? requestedArtists : followedArtists.slice(0, 5);

      if (kind === 'idol_pulse') {
        if (targetArtists.length === 0) {
          return {
            success: true,
            followed_artists: [],
            status: 'no_followed_artists',
            summary: 'You have not followed any music idols in Artist Radar yet. Tell me who you follow or open Artist Radar to add them.'
          };
        }
        const idolCards = await buildIdolPulseCards({ artists: targetArtists, signal });
        return {
          success: true,
          followed_artists: targetArtists,
          idol_pulse_cards: idolCards,
          idols: idolCards.map(c => ({
            artist: c.artist,
            status: c.status_badge,
            headline: c.headline,
            headline_date: c.headline_date,
            latest_drop: c.latest_drop_title,
            latest_drop_date: c.latest_drop_date,
            source: c.source_name
          }))
        };
      }

      if (kind === 'sixty_second_brief') {
        const brief = await buildSixtySecondMusicBrief({
          region,
          followedArtists: targetArtists,
          signal
        });
        return {
          success: true,
          followed_artists: targetArtists,
          news_wire_cards: brief.wireCards,
          idol_pulse_cards: brief.idolCards,
          headlines: brief.wireCards.map(c => `[${c.category} · ${c.published_date}] ${c.headline}`),
          idols: brief.idolCards.map(c => `${c.artist} (${c.status_badge}): ${c.headline}`)
        };
      }

      const wireCards = await fetchBreakingMusicWire({
        region,
        query: topic,
        artists: targetArtists,
        limit: 4,
        hydrateTracks: false,
        signal
      });
      return {
        success: true,
        news_wire_cards: wireCards,
        headlines: wireCards.map(c => `[${c.category} · ${c.published_date}] ${c.headline} — ${c.takeaway}`)
      };
    }
    if (name === globalCatalogVoiceTool.name) {
      const mode = typeof args.mode === 'string' ? args.mode : 'song_search';
      const query = cleanText(args.query, 180);
      const artist = cleanText(args.artist, 120);
      if (mode === 'charts') {
        const chart = await fetchOpenMusicCharts({
          country: cleanText(args.country, 60) || 'Global',
          genre: cleanText(args.genre, 60) || undefined,
          limit: 8
        });
        return {
          success: true,
          chartName: chart.chartName,
          country: chart.country,
          entries: chart.entries.slice(0, 8).map(e => ({ rank: e.rank, title: e.title, artist: e.artist }))
        };
      }
      if (mode === 'lyrics_detective' && query) {
        const matches = await detectGlobalSongsByMemory({ query, lyricsHint: query, artistHint: artist || undefined });
        return {
          success: true,
          matches: matches.slice(0, 5).map(m => ({ title: m.title, artist: m.artist, album: m.album }))
        };
      }
      if (query) {
        const catalog = await searchOpenMusicCatalog(query, 'track', artist || undefined, 6);
        return {
          success: true,
          tracks: catalog.tracks.slice(0, 6).map(t => ({ title: t.title, artist: t.artist, album: t.album }))
        };
      }
      return { success: true, tracks: [] };
    }
    if (name === describeTuneMindTool.name) {
      return { ...describeTuneMindCapabilities(args.feature, new Set(brainCatalog.map(t => t.name))), success: true };
    }
    if (researchTools.some(entry => entry.name === name)) {
      return { ...(await runTuneMindResearch(name, args, signal)), success: true };
    }
    if (name === 'read_listening_history' && (!args.period || args.period === 'last_7_days') && sessionFacts?.recentListening) {
      return { ...sessionFacts.recentListening, success: true };
    }
    if (name === 'read_top_artists' && (!args.period || args.period === 'last_30_days') && sessionFacts?.topArtists) {
      return { ...sessionFacts.topArtists, success: true };
    }
    if (!runTool) return { error: 'Listening library unavailable' };
    return { ...(await runTool(name, args, signal)), success: true };
  }

  async function onToolCall(frame: Record<string, unknown>) {
    const id = frame.call_id;
    const name = frame.name;
    console.info('[PyAI Omni] tool_call received', { name: typeof name === 'string' ? name : 'invalid', turn: callerTurn });
    if (typeof id !== 'string' || !id || id.length > 160 || acceptedCalls.has(id)) return;
    const reply = (payload: { error: string } | { result: object }) => {
      if (!ended && upstream.readyState === WebSocket.OPEN) {
        upstream.send(control({ type: 'tool_result', call_id: id, ...payload }), { binary: true });
      }
    };
    const tool = typeof name === 'string' ? toolRegistry.get(name) : undefined;
    if (!tool || typeof name !== 'string') {
      console.info('[PyAI Omni] tool_call rejected', { name, reason: 'unavailable' });
      reply({ error: 'This tool is unavailable.' });
      return;
    }
    if (acceptedCalls.size >= 15 || inFlight >= 3) {
      reply({ error: 'Too many lookups in this voice session.' });
      return;
    }

    let input = frame.arguments;
    if (typeof input === 'string') {
      try {
        if (input.length > 2000) throw new Error('Arguments too long');
        input = JSON.parse(input);
        if (!input || typeof input !== 'object' || Array.isArray(input)) throw new Error('Invalid arguments');
      } catch {
        reply({ error: 'Invalid arguments. Retry with a JSON object.' });
        return;
      }
    }
    acceptedCalls.add(id);
    const received = input && typeof input === 'object' && !Array.isArray(input) ? input as Record<string, unknown> : {};
    const props = (tool.parameters as { properties?: Record<string, unknown> }).properties ?? {};
    const supplied = Object.fromEntries(Object.keys(props).flatMap(key =>
      received[key] === undefined ? [] : [[key, received[key]]]));

    // 1. Instant local clock tool
    if (name === readLocalTimeTool.name) {
      reply({ result: { success: true, ...readVoiceLocalTime(timeZone) } });
      return;
    }

    // 2. Unified Single-Driver Gemini Brain (receives WAV audio + recent session memory + all read & device tools)
    if (name === askTuneMindBrainTool.name) {
      const question = cleanText(supplied.question, 600) || buildRecentUtteranceContext();
      const wavB64 = getRecentWavBase64();
      const sessionContext = buildRecentSessionContext();
      if (!question && !wavB64) {
        reply({ result: { success: true, status: 'question_required' } });
        return;
      }
      inFlight++;
      const startedAt = performance.now();
      const capturedToolOutputs: Record<string, unknown> = {};
      const capturedCreateTracks: Array<{ title: string; artist: string }> = [];
      let capturedCreatePlaylistName: string | undefined;
      emitVoiceUi({ event: 'tool_progress', tool: 'thinking', label: friendlyToolLabel('thinking'), state: 'running' });
      try {
        const result = await askTuneMindBrain(
          question, timeZone, brainCatalog,
          async (subName, subArgs, subSignal) => {
            if (subName === 'create_playlist') {
              if (typeof subArgs.name === 'string') capturedCreatePlaylistName = cleanText(subArgs.name, 120);
              if (Array.isArray(subArgs.tracks)) {
                for (const item of subArgs.tracks) {
                  if (item && typeof item === 'object') {
                    const rec = item as Record<string, unknown>;
                    const t = cleanText(rec.title, 160);
                    if (t) capturedCreateTracks.push({ title: t, artist: cleanText(rec.artist, 120) });
                  }
                }
              }
            }
            const out = await executeBrainSubTool(subName, subArgs, subSignal);
            capturedToolOutputs[subName] = out;
            return out;
          },
          toolAbort.signal, buildKnownMusicContext(), wavB64, sessionContext, preferredPlayer, installedPlayers
        );
        if (ended) return;
        emitVoiceUi({ event: 'tool_progress', tool: 'thinking', label: friendlyToolLabel('thinking'), state: 'done' });
        if (result.status === 'answered') {
          recordBrainNote(callerTurn, `${result.toolsUsed.join(',') || 'answer'} -> ${result.answer}`);
        } else if (result.status === 'data_ready') {
          recordBrainNote(callerTurn, `${result.toolsUsed.join(',')} -> ${JSON.stringify(result.data).slice(0, 380)}`);
        }
        if (voiceUiEnabled && result.status !== 'brain_unavailable') {
          const cards = extractVoiceTurnCards(result.toolsUsed, result.status === 'data_ready' ? result.data : capturedToolOutputs);
          if (capturedCreateTracks.length > 0) {
            emitVoiceUi({
              event: 'voice_turn_cards',
              ...(capturedCreatePlaylistName ? { playlist_name: capturedCreatePlaylistName } : {}),
              tracks: capturedCreateTracks.slice(0, 8),
              tools: result.toolsUsed.map(t => friendlyToolLabel(t).replace(/…$/, ''))
            });
          } else if (cards) {
            emitVoiceUi({ event: 'voice_turn_cards', ...cards });
          }
        }
        awaitingSpeech.set(id, { name, sent: performance.now() });
        const wireResult = result.status === 'answered'
          ? { success: true, answer: result.answer }
          : result.status === 'data_ready'
            ? { success: true, ...sanitizeVoiceWireData(result.data) }
            : {
                success: false,
                status: result.status,
                spoken_fallback: 'I had trouble reaching TuneMind just now — please ask me that again.'
              };
        reply({ result: wireResult });
        console.info('[PyAI Omni] Gemini unified brain', {
          status: result.status,
          toolsUsed: result.status === 'brain_unavailable' ? [] : result.toolsUsed,
          heardAudio: Boolean(wavB64),
          durationMs: Math.round(performance.now() - startedAt)
        });
      } finally {
        inFlight--;
      }
      return;
    }

    // 3. Direct Phone Audio & Device Tools (fallback mode when Gemini key is absent)
    const isPlay = phoneAudioEnabled && name === PHONE_AUDIO_TOOL.name;
    const isSearch = phoneSearchEnabled && name === PHONE_AUDIO_SEARCH_TOOL.name;
    const isDevice = deviceToolsEnabled && tuneMindDeviceTools.some(entry => entry.name === name);
    if (isPlay || isSearch || isDevice) {
      dispatchDeviceCall(id, name, supplied, isDevice, isSearch, reply);
      return;
    }

    // 4. Fallback direct read-only tools (when Gemini key is not set)
    if (!runTool) return;
    inFlight++;
    const lookupStarted = performance.now();
    try {
      const result = await executeBrainSubTool(name, supplied, toolAbort.signal);
      if (ended) return;
      awaitingSpeech.set(id, { name, sent: performance.now() });
      reply({ result });
      console.info('[PyAI Omni] direct tool', { name, status: 'ok', durationMs: Math.round(performance.now() - lookupStarted) });
    } catch {
      reply({ error: 'The synced listening library is temporarily unavailable.' });
      if (!ended) console.info('[PyAI Omni] direct tool', { name, status: 'unavailable' });
    } finally {
      inFlight--;
    }
  }

  client.on('error', () => end(1011, 'client_error'));
  client.once('close', () => end(1000, 'client_closed', true));
  upstream.once('open', () => { upstreamOpenedAt = performance.now(); });
  upstream.on('error', () => end(1011, 'voice_unavailable'));
  upstream.once('close', code => {
    if (!ended) console.info('[PyAI Omni] provider close', { code, configured });
    end(code === 1000 ? 1000 : 1011, 'provider_closed');
    release();
  });

  client.on('message', (frame, binary) => {
    if (ended || !binary || !Buffer.isBuffer(frame)) return;
    if (frame.equals(ENDING)) {
      end(1000, 'client_ended', true);
    } else if (frame[0] === AUDIO && frame.length > 1 && frame.length % 2 === 1) {
      if (!configured) {
        earlyMicFrames++;
        return;
      }
      if (upstream.bufferedAmount > MAX_BUFFER) end(1011, 'network_slow');
      else if (upstream.readyState === WebSocket.OPEN) {
        firstMicFrameMs ??= Math.round(performance.now() - start);
        micFrames++;
        micSamples += (frame.length - 1) / 2;
        for (let i = 1; i + 1 < frame.length; i += 8) {
          peakMicSample = Math.max(peakMicSample, Math.abs(frame.readInt16LE(i)));
        }
        const isEchoWindow = assistantSpeaking && (lastDownstreamAudioAt === 0 || performance.now() - lastDownstreamAudioAt < 600);
        if (!isEchoWindow && assistantSpeaking && lastDownstreamAudioAt > 0) {
          assistantSpeaking = false;
        }
        if (runTool && !isEchoWindow) {
          const pcmChunk = frame.subarray(1);
          recentAudioChunks.push(Buffer.from(pcmChunk));
          recentAudioBytes += pcmChunk.length;
          while (recentAudioBytes > maxAudioBufferBytes && recentAudioChunks.length > 1) {
            recentAudioBytes -= recentAudioChunks.shift()!.length;
          }
        }
        upstream.send(frame, { binary: true });
        noteActiveVoiceMs();
      }
    } else if (configured && frame[0] === CONTROL) {
      const outcome = readControl(frame);
      if (outcome?.type === 'chat_context') {
        if (Array.isArray(outcome.messages)) {
          priorChatContext.length = 0;
          for (const entry of outcome.messages.slice(-6)) {
            if (!entry || typeof entry !== 'object') continue;
            const rec = entry as Record<string, unknown>;
            const role = rec.role === 'user' ? 'User' : 'TuneMind';
            const text = cleanText(rec.text, 280);
            if (text) priorChatContext.push(`${role}: ${text}`);
          }
        }
        if (Array.isArray(outcome.followed_artists)) {
          const parsed = outcome.followed_artists
            .map(a => cleanText(a, 60))
            .filter(s => s.length >= 2)
            .slice(0, 10);
          if (parsed.length > 0 || followedArtists.length === 0) {
            followedArtists = parsed;
          }
        }
        return;
      }
      if (!pendingDeviceCall || !outcome || outcome.call_id !== pendingDeviceCall.id) return;
      const { id, toolName, isDeviceTool, onComplete, timer } = pendingDeviceCall;
      if (outcome.type !== (isDeviceTool ? 'device_tool_result' : 'phone_audio_result')) return;
      const validStatuses = isDeviceTool
        ? DEVICE_STATUSES
        : toolName === PHONE_AUDIO_SEARCH_TOOL.name ? SEARCH_STATUSES : PLAYBACK_STATUSES;
      const status = (validStatuses as readonly string[]).find(v => v === outcome.status);
      if (!status) return;
      const title = cleanText(outcome.title, 180);
      if (status === 'playing' && !title) return;

      const candidates = Array.isArray(outcome.matches)
        ? outcome.matches.slice(0, 35).flatMap((entry: unknown) => {
          if (!entry || typeof entry !== 'object') return [];
          const fields = entry as Record<string, unknown>;
          const candidateTitle = cleanText(fields.title, 180);
          if (!candidateTitle) return [];
          const match = fields.match === 'exact' || fields.match === 'partial' ? fields.match : 'suggestion';
          const album = cleanText(fields.album, 120);
          return [{
            title: candidateTitle,
            artist: cleanText(fields.artist, 120),
            ...(album ? { album } : {}),
            match
          }];
        })
        : [];
      const totalSongs = typeof outcome.total_songs === 'number' && Number.isFinite(outcome.total_songs)
        ? Math.max(0, Math.floor(outcome.total_songs))
        : undefined;

      clearTimeout(timer);
      pendingDeviceCall = undefined;
      if (upstream.readyState !== WebSocket.OPEN) return;

      const projectedFacts = isDeviceTool
        ? {
            ...projectDeviceFacts(outcome.facts),
            ...(toolName === 'read_device_status' ? readVoiceLocalTime(timeZone) : {})
          }
        : undefined;

      const toolOutcome = {
        success: true,
        status,
        ...(totalSongs !== undefined ? { total_songs: totalSongs } : {}),
        ...(status === 'playing' ? { title, artist: cleanText(outcome.artist, 120) } : {}),
        ...(candidates.length ? { matches: candidates } : {}),
        ...(projectedFacts ? { facts: projectedFacts } : {})
      };

      if (onComplete) {
        console.info('[PyAI Omni] brain device call completed', { tool: toolName, status });
        onComplete(toolOutcome);
        return;
      }

      awaitingSpeech.set(id, { name: toolName, sent: performance.now() });
      upstream.send(control({
        type: 'tool_result',
        call_id: id,
        result: toolOutcome
      }), { binary: true });
      console.info('[PyAI Omni] device call completed', { tool: toolName, status });
    }
  });

  upstream.on('message', (frame, binary) => {
    if (ended || !binary || !Buffer.isBuffer(frame) || !frame.length) return;
    if (frame[0] === CONTROL) {
      const event = readControl(frame);
      if (event?.event === 'hello' && typeof event.audio_out === 'string') outputFormat = event.audio_out;
      if ((event?.event === 'hello' || event?.event === 'session_started') && !configSent) {
        configSent = true;
        try {
          configure();
        } catch {
          end(1011, 'setup_failed');
        }
      }
      if (event?.event === 'error' || event?.event === 'reply_failed') {
        const code = typeof event.code === 'string' && /^[a-z0-9_-]{1,60}$/i.test(event.code) ? event.code : undefined;
        console.info('[PyAI Omni] provider failure', { event: event.event, code, configured });
        end(1011, 'provider_error');
        return;
      }
      if (event?.event === 'configured' && configSent && !configured) {
        if ((event.audio_out ?? outputFormat) !== 'pcm16@24000') {
          end(1011, 'unsupported_audio');
          return;
        }
        configured = true;
        configuredAt = Math.round(performance.now() - start);
        const controls = event.conversation_controls as { endpointing_ms?: boolean } | undefined;
        const effectivePauseMs = typeof event.endpointing_ms === 'number' && Number.isFinite(event.endpointing_ms) &&
          event.endpointing_ms >= 50 && event.endpointing_ms <= 5000 ? event.endpointing_ms : undefined;
        console.info('[PyAI Omni] configured', {
          requestedMs: TURN_PAUSE_MS,
          effectiveMs: effectivePauseMs ?? null,
          supported: typeof controls?.endpointing_ms === 'boolean' ? controls.endpointing_ms : null,
          setupMs: configuredAt,
          geminiBrain: brainEnabled,
          toolCount: tools.length
        });
        clearTimeout(connect);
        resetIdle();
        if (client.readyState === WebSocket.OPEN) {
          client.send(control({
            event: 'configured',
            ...(phoneAudioEnabled ? { phone_audio: true } : {}),
            ...(effectivePauseMs === undefined ? {} : { endpointing_ms: effectivePauseMs })
          }), { binary: true });
        }
        return;
      }
      if (event?.event === 'session_end') {
        end(1000, 'provider_ended');
        return;
      }
      if (!configured) return;
      if (event?.event === 'tool_call') {
        void onToolCall(event);
        return;
      }
      if (event?.event === 'turn_begin') {
        assistantSpeaking = true;
        clearRecentAudioBuffer();
      }
      if (event?.event === 'reply_generation_done' || event?.event === 'audio_segment_done' || event?.event === 'flush') {
        assistantSpeaking = false;
      }
      if (event?.event === 'caller_transcript' || (event?.event === 'turn' && event.role === 'user')) {
        assistantSpeaking = false;
        resetIdle();
      }
      if (event?.event === 'caller_transcript' && typeof event.turn === 'number' && Number.isSafeInteger(event.turn)) {
        if (event.final === true) firstCallerTurnMs ??= Math.round(performance.now() - start);
        const text = cleanText(event.text, 600);
        if (text && event.turn >= callerTurn) {
          callerTurn = event.turn;
          latestCallerRequest = text;
          const existing = recentTurns.find(t => t.turn === event.turn);
          if (existing) existing.text = text;
          else {
            recentTurns.push({ turn: event.turn, text });
            if (recentTurns.length > 6) recentTurns.shift();
          }
        }
      }
      if (event?.event === 'tool_confirmation_required') {
        console.info('[PyAI Omni] tool_confirmation_required', { name: event.name, reason: event.reason });
        return;
      }
      if (event?.event === 'reply_interrupted') {
        assistantSpeaking = false;
        clearRecentAudioBuffer();
        console.info('[PyAI Omni] reply_interrupted', { turn: callerTurn });
        if (client.readyState === WebSocket.OPEN) client.send(control({ event: 'flush' }), { binary: true });
        return;
      }
      if (event?.event === 'transcript' && typeof event.text === 'string') {
        const spoken = cleanText(event.text, 800);
        if (spoken) emitVoiceUi({ event: 'assistant_transcript', text: spoken });
        return;
      }
      if (!['caller_transcript', 'turn', 'flush', 'reply_generation_done', 'audio_segment_done', 'turn_begin'].includes(String(event?.event))) {
        const ignored = ['transcript', 'audio_position', 'assistant_interrupted'];
        if (typeof event?.event === 'string' && !event.event.startsWith('audio_segment') && !event.event.startsWith('reply_') && !ignored.includes(event.event)) {
          console.info('[PyAI Omni] unhandled event', { event: event.event });
        }
        return;
      }
    } else {
      if (!configured || ![AUDIO, TRANSCRIPT].includes(frame[0])) return;
      if (frame[0] === AUDIO) {
        if (frame.length <= 1 || frame.length % 2 !== 1) return;
        assistantSpeaking = true;
        lastDownstreamAudioAt = performance.now();
        firstAudioMs ??= Math.round(performance.now() - start);
        for (const pending of awaitingSpeech.values()) {
          console.info('[PyAI Omni] tool audio', {
            name: pending.name, status: 'received', delayMs: Math.round(performance.now() - pending.sent)
          });
        }
        awaitingSpeech.clear();
      }
    }
    if (client.bufferedAmount > MAX_BUFFER) end(1011, 'network_slow');
    else if (client.readyState === WebSocket.OPEN) client.send(frame, { binary: true });
  });
}
