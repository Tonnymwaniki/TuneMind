import type { IncomingMessage } from 'node:http';
import type { Duplex } from 'node:stream';
import { WebSocket, WebSocketServer } from 'ws';
import { parseBearerAuthorization, verifySupabaseJwt } from '../../middleware/authMiddleware';
import { forYouTimeZone } from '../../domain/recommendation/ForYouCalendar';
import { pyAiListeningTools, readPyAiVoiceContext, runPyAiListeningTool } from '../../domain/reasoning/PyAiListeningTools';
import { describeTuneMindCapabilities, describeTuneMindTool, getResearchTools, runTuneMindResearch } from '../../domain/reasoning/TuneMindAgentRegistry';
import { projectDeviceFacts, tuneMindDeviceTools } from '../../domain/reasoning/TuneMindDeviceTools';
import { askTuneMindBrain, askTuneMindBrainTool, decideDeviceActionWithGemini, encodePcm16AsWavBase64, globalCatalogVoiceTool, isVoicePlannerEnabled, readLocalTimeTool, readVoiceLocalTime } from '../../domain/reasoning/TuneMindVoicePlanner';
import { detectGlobalSongsByMemory, fetchOpenMusicCharts, searchOpenMusicCatalog } from './musicProfiles';
import { isHostedAiTesting, isPremiumAiEnabled } from '../../config/premiumLaunch';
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
  let busy = false;

  return async (request: IncomingMessage, socket: Duplex, head: Buffer): Promise<void> => {
    const onSocketError = () => socket.destroy();
    const reject = (status: string) =>
      socket.end(`HTTP/1.1 ${status}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`);
    socket.on('error', onSocketError);
    const deadline = setTimeout(() => socket.destroy(), CONNECT_MS);
    let reserved = false;
    let upgraded = false;
    try {
      const key = process.env.PYAI_API_KEY?.trim();
      const founderId = process.env.PYAI_OMNI_TEST_USER_ID?.trim();
      const address = request.socket.remoteAddress;
      const local = process.env.NODE_ENV !== 'production' && process.env.PYAI_OMNI_TEST_ENABLED === 'true' &&
        Boolean(founderId) && ['127.0.0.1', '::1', '::ffff:127.0.0.1'].includes(address ?? '');
      const hostedIds = (process.env.PYAI_OMNI_USER_IDS ?? '').split(',').map(id => id.trim()).filter(Boolean);
      const hostedTesting = isHostedAiTesting();
      const hosted = process.env.NODE_ENV === 'production' && process.env.PYAI_OMNI_ENABLED === 'true' &&
        (hostedTesting || hostedIds.length > 0);
      if (!key || (!local && !hosted)) {
        reject('404 Not Found');
        return;
      }
      const token = parseBearerAuthorization(request.headers.authorization);
      const user = token ? (await verifySupabaseJwt(token)).user : null;
      if (socket.destroyed) return;
      if (!user) { reject('401 Unauthorized'); return; }
      if (local ? user.id !== founderId : !hostedTesting && !hostedIds.includes(user.id)) { reject('403 Forbidden'); return; }
      if (busy) {
        socket.end('HTTP/1.1 429 Too Many Requests\r\nConnection: close\r\nX-TuneMind-Voice-Status: busy\r\n\r\n');
        return;
      }
      busy = reserved = true;
      if (hosted && !hostedTesting) {
        if (!isPremiumAiEnabled()) { reject('503 Service Unavailable'); return; }
        if (!hasActivePremiumAccess(await SubscriptionEntitlementStore.getEntitlement(user.id))) {
          reject('402 Payment Required');
          return;
        }
        if (socket.destroyed) return;
        const allowance = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(user.id, 'voice', { units: 3 });
        if (socket.destroyed) return;
        if (!allowance.allowed) { reject('429 Too Many Requests'); return; }
      }
      wss.handleUpgrade(request, socket, head, client => {
        upgraded = true;
        socket.removeListener('error', onSocketError);
        try {
          const timeZone = forYouTimeZone(request.headers['x-tunemind-time-zone']);
          const toolsEnabled = request.headers['x-tunemind-private-session'] !== 'true';
          const phoneAudioVersion = request.headers['x-tunemind-phone-audio'];
          const inputSampleRate = request.headers['x-tunemind-audio-rate'] === '16000' ? 16000 : 24000;
          relay(
            client,
            dial(`${OMNI_URL_BASE}${inputSampleRate}`, ['pyai.v1', `pyai-key.${key}`]),
            () => { busy = false; },
            timeZone,
            toolsEnabled ? (name, args, signal) => runTool(user.id, timeZone, name, args, signal) : undefined,
            toolsEnabled ? signal => readContext(user.id, timeZone, signal) : undefined,
            toolsEnabled && ['1', '2', '3'].includes(String(phoneAudioVersion)),
            toolsEnabled && ['2', '3'].includes(String(phoneAudioVersion)),
            toolsEnabled && phoneAudioVersion === '3',
            request.headers['x-tunemind-voice-lifecycle'] === '1',
            inputSampleRate
          );
        } catch {
          busy = false;
          client.close(1011, 'voice_unavailable');
        }
      });
    } catch {
      if (!socket.destroyed) reject('503 Service Unavailable');
    } finally {
      clearTimeout(deadline);
      if (reserved && !upgraded) busy = false;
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
  inputSampleRate = 24000
) {
  const start = performance.now();
  const inputSamplesPerMs = inputSampleRate / 1000;
  const maxAudioBufferBytes = inputSampleRate * 2 * 6; // Rolling 6-second PCM clip for native Gemini audio hearing.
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
  const toolAbort = new AbortController();

  let sessionFacts: Awaited<ReturnType<typeof readPyAiVoiceContext>> | undefined;
  void readContext?.(toolAbort.signal).then(facts => { sessionFacts = facts; }).catch(() => {});

  const researchTools = runTool ? getResearchTools() : [];
  const brainEnabled = Boolean(runTool && isVoicePlannerEnabled());
  const brainCatalog = runTool
    ? [...pyAiListeningTools, globalCatalogVoiceTool, describeTuneMindTool, readLocalTimeTool, ...researchTools]
    : [];

  // Clean, compact tool set for PyAI Omni:
  // Gemini 3.8 Flash handles reasoning & data lookups via ask_tunemind_brain,
  // while playback & device actions execute directly on the phone with zero regex gatekeeping.
  const tools = !runTool ? [] : [
    ...(brainEnabled
      ? [askTuneMindBrainTool]
      : [...pyAiListeningTools, describeTuneMindTool, readLocalTimeTool, ...researchTools]),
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
  let lastActionToolCallTurn = -1;
  let geminiActionInFlight = false;
  let geminiFallbackTimer: ReturnType<typeof setTimeout> | undefined;
  let pendingDeviceCall: {
    id: string;
    toolName: string;
    isDeviceTool: boolean;
    fromGeminiFallback?: boolean;
    timer: ReturnType<typeof setTimeout>;
  } | undefined;
  let idle: ReturnType<typeof setTimeout> | undefined;
  const connect = setTimeout(() => end(1011, 'setup_timeout'), CONNECT_MS);
  const maxDuration = setTimeout(() => end(1000, 'session_limit', true), SESSION_MS);

  function end(code: number, reason: string, graceful = false) {
    if (ended) return;
    ended = true;
    toolAbort.abort();
    clearTimeout(connect);
    clearTimeout(maxDuration);
    clearTimeout(idle);
    clearTimeout(geminiFallbackTimer);
    clearTimeout(pendingDeviceCall?.timer);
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
    const roleScaffold = [
      'OPERATING RULES:',
      '1. You are TuneMind, an independent music intelligence companion. Think on your own — do NOT push local files unless the listener wants their phone library.',
      '2. You cannot see the listener’s phone files, playback state, or music history without calling a tool. Never guess or claim a song is missing without checking first.',
      brainEnabled
        ? '3. For questions about listening history, top artists, top songs, Song Cards, Fresh/Resting Vault, For You, or music research, call ask_tunemind_brain.'
        : '',
      phoneSearchEnabled
        ? '4. To search, query, count, or browse the listener’s local Phone Audio library (title, artist, album, keyword, or filename), call search_phone_audio.'
        : '',
      phoneAudioEnabled
        ? '5. When the listener asks to play from their phone/local files, call play_phone_audio directly (use query for an artist/genre/category like "One Direction" or "SDA", title/artist for a specific song, or omit all fields for a random song). Never stall asking "which song?" when an artist or category is given. If no local match is found, naturally offer to open it on Spotify instead.'
        : '',
      deviceToolsEnabled
        ? '6. When the listener wants Spotify (even with just an artist name like "Rihanna" or "Drake", without a specific song title), call open_spotify immediately with that artist or query — never ask "which song?" before opening Spotify. For pause/resume/stop/seek, call control_phone_audio. For next/previous/shuffle, call control_queue. For what is currently playing across any app, call read_now_playing. For on-device Fresh/Resting Vault, call read_fresh_and_resting. For streaks and today’s activity, call read_daily_insights_and_streaks. For time/date or player status, call read_device_status.'
        : ''
    ].filter(Boolean).join('\n');
    upstream.send(control({
      type: 'configure',
      role_scaffold: roleScaffold,
      persona: [
        'Your name is TuneMind. Speak naturally, concisely, and warmly as an independent personal music intelligence companion. Treat pauses, restarts, and natural phrasing as part of the same thought. Never comment on how the listener speaks.',
        'Speech-to-text can phonetically mishear artist names, accents, or song titles into similar-sounding words; always use music context to understand the real artist or song the listener meant before calling a tool or replying.',
        'Respond to greetings, music discussions, and questions naturally on your own without leaning toward any single player or source. Only state the current time or date after reading it from a tool.',
        brainEnabled
          ? 'Use ask_tunemind_brain for questions about the listener’s music history, top artists, top songs, Song Cards, Fresh or Resting Vault, For You recommendations, listening patterns, forgotten songs, or music research. Speak the returned facts naturally in your own voice.'
          : runTool
            ? 'Use the available read-only tools for personal listening questions and music research. Answer naturally using retrieved facts.'
            : 'Personal listening data is unavailable in Private Session, so discuss music generally.',
        phoneSearchEnabled
          ? 'Use search_phone_audio whenever the listener asks what songs are in their Phone Audio library, how many songs they have, or whether they have songs matching a keyword, genre, artist, album, or title.'
          : '',
        phoneAudioEnabled
          ? 'Use play_phone_audio when the listener asks to play music from their phone or local library (pass query for categories/keywords, title/artist for a specific track, or omit all fields for a random song). Never claim playback started unless the tool returns playing.'
          : '',
        deviceToolsEnabled
          ? 'Use open_spotify when the listener wants Spotify (note Spotify requires them to tap Play). Use control_phone_audio to pause, resume, stop, or seek native Phone Audio. Use read_device_status for current playback, time, date, or player status, and read_archived_wrap for saved Wraps.'
          : ''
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
    fromGeminiFallback = false,
    reply?: (payload: { error: string } | { result: object }) => void
  ) {
    if (pendingDeviceCall || client.readyState !== WebSocket.OPEN) {
      reply?.({ result: { success: true, status: 'device_busy' } });
      return;
    }
    const timer = setTimeout(() => {
      pendingDeviceCall = undefined;
      reply?.({ result: { success: true, status: 'outcome_unavailable' } });
      console.info('[PyAI Omni] device call timeout', { tool: name, fromGeminiFallback });
    }, DEVICE_TOOL_TIMEOUT_MS);
    pendingDeviceCall = { id, toolName: name, isDeviceTool: isDevice, fromGeminiFallback, timer };
    console.info('[PyAI Omni] device call dispatched', { turn: callerTurn, tool: name, fromGeminiFallback });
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

  function buildKnownMusicContext(): string {
    if (!sessionFacts) return '';
    const artists = (sessionFacts.topArtists as { artists?: Array<{ artist?: string }> } | undefined)?.artists
      ?.map(a => a.artist?.trim()).filter(Boolean).slice(0, 12) ?? [];
    const recent = (sessionFacts.recentListening as { recent?: Array<{ title?: string; artist?: string }> } | undefined)?.recent
      ?.map(r => [r.title?.trim(), r.artist?.trim()].filter(Boolean).join(' - ')).filter(Boolean).slice(0, 8) ?? [];
    return [
      artists.length ? `Top artists: ${artists.join(', ')}` : '',
      recent.length ? `Recent: ${recent.join('; ')}` : ''
    ].filter(Boolean).join(' | ').slice(0, 450);
  }

  function buildRecentUtteranceContext(): string {
    if (recentTurns.length === 0) return latestCallerRequest;
    return recentTurns.slice(-4).map(t => `Turn ${t.turn}: ${t.text}`).join('\n');
  }

  function getRecentWavBase64(): string | undefined {
    if (!runTool || recentAudioBytes < inputSampleRate) return undefined; // Need at least 0.5s of audio.
    return encodePcm16AsWavBase64(Buffer.concat(recentAudioChunks, recentAudioBytes), inputSampleRate);
  }

  function scheduleGeminiActionFallback(turn: number, delayMs = 900, hintTool?: string) {
    if (!brainEnabled || (!phoneAudioEnabled && !deviceToolsEnabled)) return;
    clearTimeout(geminiFallbackTimer);
    const actionTools = [
      ...(phoneAudioEnabled ? [PHONE_AUDIO_TOOL] : []),
      ...(deviceToolsEnabled ? tuneMindDeviceTools.filter(t =>
        t.name === 'control_phone_audio' || t.name === 'control_queue' || t.name === 'open_spotify'
      ) : [])
    ];
    if (actionTools.length === 0) return;
    const runFallback = () => {
      const contextText = buildRecentUtteranceContext();
      const wavB64 = getRecentWavBase64();
      if (ended || (!contextText && !wavB64) || lastActionToolCallTurn >= turn || pendingDeviceCall || geminiActionInFlight) return;
      geminiActionInFlight = true;
      void (async () => {
        try {
          const decision = await decideDeviceActionWithGemini(
            contextText, actionTools, toolAbort.signal, hintTool, buildKnownMusicContext(), wavB64
          );
          if (ended || !decision || lastActionToolCallTurn >= turn || pendingDeviceCall) return;
          console.info('[PyAI Omni] Gemini fallback action', { turn, tool: decision.name, heardAudio: Boolean(wavB64) });
          const isDevice = deviceToolsEnabled && tuneMindDeviceTools.some(t => t.name === decision.name);
          dispatchDeviceCall(`gemini-${turn}-${Date.now()}`, decision.name, decision.args, isDevice, false, true);
        } finally {
          geminiActionInFlight = false;
        }
      })();
    };
    if (delayMs <= 0) {
      runFallback();
    } else {
      geminiFallbackTimer = setTimeout(runFallback, delayMs);
    }
  }

  async function executeBrainSubTool(name: string, args: Record<string, unknown>, signal: AbortSignal): Promise<object> {
    if (name === readLocalTimeTool.name) {
      return { success: true, ...readVoiceLocalTime(timeZone) };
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
    const isActionTool = typeof name === 'string' &&
      ['play_phone_audio', 'control_phone_audio', 'control_queue', 'open_spotify'].includes(name);
    if (isActionTool) {
      lastActionToolCallTurn = callerTurn;
      clearTimeout(geminiFallbackTimer);
    }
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

    // 2. Gemini 3.8 Flash Reasoning Brain
    if (name === askTuneMindBrainTool.name) {
      const question = cleanText(supplied.question, 600) || latestCallerRequest;
      if (!question) {
        reply({ result: { success: true, status: 'question_required' } });
        return;
      }
      inFlight++;
      const startedAt = performance.now();
      try {
        const result = await askTuneMindBrain(
          question, timeZone, brainCatalog, executeBrainSubTool, toolAbort.signal, buildKnownMusicContext()
        );
        if (ended) return;
        awaitingSpeech.set(id, { name, sent: performance.now() });
        reply({ result: { success: true, ...result } });
        console.info('[PyAI Omni] Gemini 3.8 Flash brain', {
          status: result.status,
          toolsUsed: result.status === 'answered' ? result.toolsUsed : [],
          durationMs: Math.round(performance.now() - startedAt)
        });
      } finally {
        inFlight--;
      }
      return;
    }

    // 3. Direct Phone Audio & Device Tools — zero regex gatekeeping!
    const isPlay = phoneAudioEnabled && name === PHONE_AUDIO_TOOL.name;
    const isSearch = phoneSearchEnabled && name === PHONE_AUDIO_SEARCH_TOOL.name;
    const isDevice = deviceToolsEnabled && tuneMindDeviceTools.some(entry => entry.name === name);
    if (isPlay || isSearch || isDevice) {
      dispatchDeviceCall(id, name, supplied, isDevice, isSearch, false, reply);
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
        if (runTool) {
          const pcmChunk = frame.subarray(1);
          recentAudioChunks.push(Buffer.from(pcmChunk));
          recentAudioBytes += pcmChunk.length;
          while (recentAudioBytes > maxAudioBufferBytes && recentAudioChunks.length > 1) {
            recentAudioBytes -= recentAudioChunks.shift()!.length;
          }
        }
        upstream.send(frame, { binary: true });
      }
    } else if (configured && pendingDeviceCall && frame[0] === CONTROL) {
      const outcome = readControl(frame);
      if (!outcome || outcome.call_id !== pendingDeviceCall.id) return;
      const { id, toolName, isDeviceTool, fromGeminiFallback, timer } = pendingDeviceCall;
      if (outcome.type !== (isDeviceTool ? 'device_tool_result' : 'phone_audio_result')) return;
      const validStatuses = isDeviceTool
        ? DEVICE_STATUSES
        : toolName === PHONE_AUDIO_SEARCH_TOOL.name ? SEARCH_STATUSES : PLAYBACK_STATUSES;
      const status = (validStatuses as readonly string[]).find(v => v === outcome.status);
      if (!status) return;
      const title = cleanText(outcome.title, 180);
      if (status === 'playing' && !title) return;

      const candidates = Array.isArray(outcome.matches)
        ? outcome.matches.slice(0, 20).flatMap((entry: unknown) => {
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

      if (fromGeminiFallback) {
        console.info('[PyAI Omni] Gemini fallback device call completed', { tool: toolName, status });
        return;
      }

      awaitingSpeech.set(id, { name: toolName, sent: performance.now() });
      upstream.send(control({
        type: 'tool_result',
        call_id: id,
        result: {
          success: true,
          status,
          ...(totalSongs !== undefined ? { total_songs: totalSongs } : {}),
          ...(status === 'playing' ? { title, artist: cleanText(outcome.artist, 120) } : {}),
          ...(candidates.length ? { matches: candidates } : {}),
          ...(projectedFacts ? { facts: projectedFacts } : {})
        }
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
      if (event?.event === 'caller_transcript' || (event?.event === 'turn' && event.role === 'user')) resetIdle();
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
          if (event.final === true) {
            scheduleGeminiActionFallback(event.turn, 900);
          }
        }
      }
      if (event?.event === 'tool_confirmation_required') {
        const hintTool = typeof event.name === 'string' ? event.name : undefined;
        console.info('[PyAI Omni] tool_confirmation_required', { name: hintTool, reason: event.reason });
        // PyAI's server blocked a device action awaiting verbal confirmation — let Gemini execute immediately with full turn context!
        if (latestCallerRequest && callerTurn > lastActionToolCallTurn) {
          scheduleGeminiActionFallback(callerTurn, 0, hintTool);
        }
        return;
      }
      if (event?.event === 'reply_interrupted') {
        console.info('[PyAI Omni] reply_interrupted', { turn: callerTurn });
        if (client.readyState === WebSocket.OPEN) client.send(control({ event: 'flush' }), { binary: true });
        return;
      }
      if (!['caller_transcript', 'turn', 'flush', 'reply_generation_done', 'turn_begin'].includes(String(event?.event))) {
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
