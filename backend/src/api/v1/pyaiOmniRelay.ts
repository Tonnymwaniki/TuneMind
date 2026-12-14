import type { IncomingMessage } from 'node:http';
import type { Duplex } from 'node:stream';
import { WebSocket, WebSocketServer } from 'ws';
import { parseBearerAuthorization, verifySupabaseJwt } from '../../middleware/authMiddleware';
import { forYouTimeZone } from '../../domain/recommendation/ForYouCalendar';
import { pyAiListeningTools, readPyAiVoiceContext, runPyAiListeningTool } from '../../domain/reasoning/PyAiListeningTools';
import { describeTuneMindCapabilities, describeTuneMindTool, getResearchTools, runTuneMindResearch } from '../../domain/reasoning/TuneMindAgentRegistry';
import { projectDeviceFacts, tuneMindDeviceTools } from '../../domain/reasoning/TuneMindDeviceTools';
import { isVoicePlannerEnabled, planMusicRequest, planMusicRequestTool, readLocalTimeTool, readVoiceLocalTime } from '../../domain/reasoning/TuneMindVoicePlanner';
import { isHostedAiTesting, isPremiumAiEnabled } from '../../config/premiumLaunch';
import { SubscriptionEntitlementStore } from '../../domain/billing/SubscriptionEntitlementStore';
import { hasActivePremiumAccess } from '../../middleware/requirePremium';

const OMNI_URL = 'wss://api.pyai.com/v1/omni?format=pcm16&rate=24000';
const AUDIO = 1;
const TRANSCRIPT = 2;
const CONTROL = 3;
const MAX_FRAME = 32 * 1024;
const MAX_BUFFER = 128 * 1024;
const OMNI_INPUT_SAMPLES_PER_MS = 24;
const TURN_PAUSE_MS = 2000;
const SESSION_MS = 180_000;
const IDLE_MS = 45_000;
const CONNECT_MS = 10_000;
const ESTIMATED_USD_PER_MINUTE = 0.05;
const ENDING = control({ type: 'session_ending' });
const PHONE_AUDIO_TOOL = {
  name: 'play_phone_audio',
  description: 'For an explicit request to play music from this phone or its local files, start playback in TuneMind. Omit title to pick any song, or pass the specific requested title and optional artist. The phone reports the actual outcome.',
  execution: 'client',
  parameters: {
    type: 'object',
    properties: { title: { type: 'string', maxLength: 180 }, artist: { type: 'string', maxLength: 120 } },
    additionalProperties: false
  }
};
const PHONE_AUDIO_SEARCH_TOOL = {
  ...PHONE_AUDIO_TOOL,
  name: 'search_phone_audio',
  description: 'Read titles and artists from the current phone’s Phone Audio library. Use for questions about songs or artists on the device, partial or uncertain names, or to offer real alternatives after playback cannot find a unique match. Supply title, artist, or both. This never starts playback.'
};
const PLAYBACK_STATUSES = ['playing', 'permission_required', 'no_match', 'ambiguous', 'empty_library', 'start_failed'] as const;
const SEARCH_STATUSES = ['matches', 'permission_required', 'no_match', 'empty_library', 'start_failed'] as const;

function playbackField(value: unknown, max: number): string {
  return typeof value === 'string' ? value.replace(/[\u0000-\u001f\u007f]/g, ' ').trim().slice(0, max) : '';
}

function playbackWords(text: string): string {
  return text.normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
}

const SPEECH_RESTART = /^(?:(?:i(?= (?:i|to|too|uh+|um+|play|put|start)\b|$)|to|too|uh+|um+|erm+|ah+|hmm+|well|sorry|okay|ok|actually|please|hi|hey|hello|yo|yeah|yes|now|so|just|let s|tune\s*(?:in\s+)?mind)(?: |$))+/;
const PLAY_COMMAND = /^(?:(?:(?:can|could|would|will) (?:you|we)|i want you to|please|go ahead and|just) )*(?:play|start playing|put on|(?:i want to|i d like to|let me) (?:hear|listen to))\b/;
const LOCAL_AUDIO = /\b(?:local (?:files|music|audio|library)|phone (?:files|music|audio|library)|(?:my|the) (?:files|downloads)|(?:on|from) (?:my|the|this) (?:phone|device))\b/;
const UNSPECIFIED_TRACK = /^(?:(?:for )?me |us )?(?:anything|something|(?:some |any )?music|(?:a|any|some) (?:random )?(?:songs?|tracks?)|one of my songs)\b/;
const LOCAL_SOURCE_ONLY = /^(?:from|on|in) (?:(?:my|the|this|a) )?(?:files|downloads|phone|device|(?:local|phone) (?:files|music|audio|library))(?: please)?$/;

export function classifyPhoneAudioPlayback(text: string) {
  const clauses = text.split(/[.,;:!?…\r\n]+/).map(playbackWords).filter(Boolean);
  const request = clauses.map(clause => clause.replace(SPEECH_RESTART, '')).filter(Boolean).join(' ');
  // A later clause can cancel a command, but an example or question cannot authorize one.
  const cancelled = clauses.some(clause =>
    /^(?:no|wait|stop|cancel|never mind|do not|don t)$/.test(clause) ||
    /^(?:i (?:said|mean) |please |actually )*(?:don t|do not|never) (?:play|start|put on)\b/.test(clause));
  const command = request.match(PLAY_COMMAND)?.[0];
  const words = clauses.join(' ');
  const otherPlayer = /\b(?:on|in|from|using) (?:spotify|youtube music|apple music)\b/.test(words);
  const local = LOCAL_AUDIO.test(words) && !otherPlayer;
  const requested = Boolean(command) && !cancelled && !otherPlayer;
  const subject = request.slice(command?.length ?? 0).trim();
  const genericTrack = subject.match(UNSPECIFIED_TRACK)?.[0];
  const remainder = subject.slice(genericTrack?.length ?? 0).trim();
  return {
    requested, local, cancelled, otherPlayer,
    allowsUnspecified: requested && (LOCAL_SOURCE_ONLY.test(remainder) ||
      Boolean(genericTrack && (!remainder || /^(?:please|for me)$/.test(remainder))))
  };
}

function control(message: object): Buffer {
  return Buffer.concat([Buffer.from([CONTROL]), Buffer.from(JSON.stringify(message))]);
}

function readControl(frame: Buffer): Record<string, unknown> | undefined {
  try {
    const value: unknown = JSON.parse(frame.toString('utf8', 1));
    if (value && typeof value === 'object' && !Array.isArray(value)) return value as Record<string, unknown>;
  } catch {
    // Invalid configuration or control frames cannot be interpreted.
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
          // A private Android listening session can still use voice without sharing history.
          const toolsEnabled = request.headers['x-tunemind-private-session'] !== 'true';
          const phoneAudioVersion = request.headers['x-tunemind-phone-audio'];
          relay(client, dial(OMNI_URL, ['pyai.v1', `pyai-key.${key}`]), () => { busy = false; },
            timeZone,
            toolsEnabled ? (name, args, signal) => runTool(user.id, timeZone, name, args, signal) : undefined,
            toolsEnabled ? signal => readContext(user.id, timeZone, signal) : undefined,
            toolsEnabled && ['1', '2', '3'].includes(String(phoneAudioVersion)),
            toolsEnabled && ['2', '3'].includes(String(phoneAudioVersion)),
            toolsEnabled && phoneAudioVersion === '3',
            request.headers['x-tunemind-voice-lifecycle'] === '1');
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
  client: WebSocket, upstream: WebSocket, release: () => void, timeZone: string,
  runTool?: (name: string, args: Record<string, unknown>, signal: AbortSignal) => Promise<object>,
  readContext?: (signal: AbortSignal) => ReturnType<typeof readPyAiVoiceContext>,
  phoneAudioEnabled = false,
  phoneSearchEnabled = false,
  deviceToolsEnabled = false,
  deviceManagesIdle = false
) {
  const start = performance.now();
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
  const acceptedCalls = new Set<string>();
  const researchTools = runTool ? getResearchTools() : [];
  const voicePlannerEnabled = Boolean(runTool && isVoicePlannerEnabled());
  const plannerReadTools = [
    ...pyAiListeningTools, ...researchTools, ...(phoneSearchEnabled ? [PHONE_AUDIO_SEARCH_TOOL] : []),
    ...(deviceToolsEnabled ? tuneMindDeviceTools.filter(tool => tool.name !== 'control_phone_audio') : [])
  ];
  const tools = [
    ...(runTool ? [...pyAiListeningTools, describeTuneMindTool, readLocalTimeTool, ...researchTools] : []),
    ...(voicePlannerEnabled ? [planMusicRequestTool] : []),
    ...(phoneAudioEnabled ? [PHONE_AUDIO_TOOL] : []),
    ...(phoneSearchEnabled ? [PHONE_AUDIO_SEARCH_TOOL] : []),
    ...(deviceToolsEnabled ? tuneMindDeviceTools : [])
  ];
  const toolRegistry = new Map(tools.map(tool => [tool.name, tool]));
  const awaitingSpeech = new Map<string, { name: string; sent: number }>();
  let inFlight = 0;
  let micFrames = 0;
  let earlyMicFrames = 0;
  let micSamples = 0;
  let peakMicSample = 0;
  let callerTurn = 0;
  let latestCallerRequest = '';
  let playbackIntent = classifyPhoneAudioPlayback('');
  let plannerCalls = 0;
  let lastPlannedTurn = 0;
  let playbackTurn = 0;
  let phoneAudioChoice: { turn: number; titles: string[] } | undefined;
  let pendingPlayback: {
    id: string; toolName: string; turn: number; deadline: number;
    timer: ReturnType<typeof setTimeout>; resolvingPlayback?: boolean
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
    clearTimeout(pendingPlayback?.timer);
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
      console.info('[PyAI Omni] test usage', {
        durationMs, firstMicFrameMs, firstCallerTurnMs, firstAudioMs, setupMs: configuredAt, endReason: reason,
        earlyMicFrames, micFrames, micAudioMs: Math.round(micSamples / OMNI_INPUT_SAMPLES_PER_MS),
        peakMicSample, lastCallerTurn: callerTurn,
        estimatedUsd: Number((durationMs / 60_000 * ESTIMATED_USD_PER_MINUTE).toFixed(4))
      });
    }
  }

  function resetIdle() {
    if (deviceManagesIdle) return;
    clearTimeout(idle);
    idle = setTimeout(() => end(1000, 'idle_timeout', true), IDLE_MS);
  }

  function indicateWaitingForChoice() {
    if (deviceManagesIdle && client.readyState === WebSocket.OPEN) {
      client.send(control({ event: 'waiting_for_song_choice' }), { binary: true });
    }
  }

  function configure() {
    if (ended || upstream.readyState !== WebSocket.OPEN) return;
    upstream.send(control({
      type: 'configure',
      persona: [
        'Your name is TuneMind. Have a natural conversation about the listener’s music. Treat repetitions, restarts and fillers as part of the same thought. If the request is incomplete or a name is unclear, ask one short clarifying question without guessing or commenting on how the listener speaks.',
        'Respond to the listener’s first greeting or question without requiring a wake word or repetition. Identify yourself as TuneMind when asked. Respond to greetings even when speech recognition renders your name imperfectly.',
        'Keep greetings brief and do not add a time of day based on what a greeting sounds like. Only state the current time or date using a clock result.',
        runTool
          ? 'Use the clock for time and date requests. For personal information, select the matching read-only tools. Combine results for multi-step requests. Answer aloud in your own words using retrieved facts. Respect source, date coverage, and known gaps. Never present an inferred graph relationship as a verified credit.'
          : 'Personal listening data is unavailable for this session. You can still discuss music.',
        voicePlannerEnabled
          ? 'Call plan_music_request for complex music questions or when the right source is unclear. You can omit tools and let Gemini Flash choose from the enabled read-only catalog. Use the actual lookup results in your spoken answer. If planning is unavailable, use direct tools or ask one clarifying question. Use direct playback and clock tools for clear commands.'
          : '',
        phoneAudioEnabled
          ? 'For an explicit Phone Audio playback request, call play_phone_audio and wait for its result. Omit title only if the listener asks for any song or specifies just an artist. Say playback started only if the phone returns playing. For needs_song_details, ask for the title or artist you missed. For an unclear match, ask which song they meant and use the candidates from the phone. If the phone finds nothing, explain that. Never claim a match without a device result.'
          : 'Phone Audio actions, when available, are handled locally on the device.',
        phoneSearchEnabled
          ? 'Use search_phone_audio for questions about device songs or artists. If the listener specifies a different player, do not search Phone Audio or switch sources. If a search returns awaiting_song_choice, ask which of the candidates the listener meant. If a search returns playing, the device has already started the requested song. A clear match for an explicit local playback request does not need a second confirmation.'
          : '',
        'Spotify playback requires the listener to tap Play.'
      ].filter(Boolean).join('\n'),
      language: 'en', endpointing_ms: TURN_PAUSE_MS, idle_check_in: 'off',
      ...(tools.length ? { tools } : {})
    }), { binary: true });
  }

  async function onToolCall(frame: Record<string, unknown>) {
    const id = frame.call_id;
    if (typeof id !== 'string' || !id || id.length > 160 || acceptedCalls.has(id)) return;
    const reply = (payload: { error: string } | { result: object }) => {
      if (!ended && upstream.readyState === WebSocket.OPEN) {
        upstream.send(control({ type: 'tool_result', call_id: id, ...payload }), { binary: true });
      }
    };
    const name = frame.name;
    const tool = typeof name === 'string' ? toolRegistry.get(name) : undefined;
    const playback = phoneAudioEnabled && name === PHONE_AUDIO_TOOL.name;
    const search = phoneSearchEnabled && name === PHONE_AUDIO_SEARCH_TOOL.name;
    const device = deviceToolsEnabled && tuneMindDeviceTools.some(entry => entry.name === name);
    if (!tool || typeof name !== 'string') {
      reply({ error: 'This tool is unavailable.' });
      return;
    }
    if (acceptedCalls.size >= 12 || inFlight >= 3) {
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
    const supplied = Object.fromEntries(Object.keys(tool.parameters.properties).flatMap(key =>
      received[key] === undefined ? [] : [[key, received[key]]]));
    if (name === readLocalTimeTool.name) {
      reply({ result: { success: true, ...readVoiceLocalTime(timeZone) } });
      return;
    }
    if (name === planMusicRequestTool.name) {
      const requested = Array.isArray(supplied.tools) ? supplied.tools.slice(0, 3) : [];
      const selected = plannerReadTools.filter(entry => !requested.length || requested.includes(entry.name))
        .map(({ name, description }) => ({ name, description }));
      if (!latestCallerRequest || callerTurn <= lastPlannedTurn || plannerCalls >= 2 ||
          (playbackIntent.requested && playbackIntent.local) || selected.length === 0) {
        reply({ result: { success: true, status: 'use_direct_tools' } });
        return;
      }
      const plannedTurn = callerTurn;
      lastPlannedTurn = plannedTurn;
      plannerCalls++;
      inFlight++;
      const startedAt = performance.now();
      try {
        const plan = await planMusicRequest(latestCallerRequest, selected, toolAbort.signal);
        reply({ result: { success: true, ...(callerTurn === plannedTurn ? plan : { status: 'use_direct_tools' }) } });
        if (!ended) console.info('[PyAI Omni] specialist planner', { status: 'status' in plan ? plan.status : 'unknown',
          durationMs: Math.round(performance.now() - startedAt) });
      } finally {
        inFlight--;
      }
      return;
    }
    if ((playback || search) && playbackIntent.otherPlayer) {
      console.info('[PyAI Omni] Phone Audio', { turn: callerTurn, tool: name, status: 'different_player_requested' });
      reply({ result: { success: true, status: 'different_player_requested' } });
      return;
    }
    if (playback || search || device) {
      // A source phrase such as "a local files" is not a title. The accepted
      // caller turn can authorize a random pick even if Omni routes it to search.
      const pickFromPhone = phoneAudioEnabled && (playback || search) &&
        playbackIntent.local && playbackIntent.allowsUnspecified;
      const startsPlayback = playback || pickFromPhone;
      const writesPlayer = startsPlayback || name === 'control_phone_audio';
      if (startsPlayback && callerTurn === phoneAudioChoice?.turn) {
        indicateWaitingForChoice();
        reply({ result: { success: true, status: 'awaiting_song_choice' } });
        return;
      }
      if (pendingPlayback || callerTurn === 0 || (writesPlayer && callerTurn <= playbackTurn) ||
          client.readyState !== WebSocket.OPEN) {
        reply({ result: { success: true, status: 'needs_new_request' } });
        if (!device) console.info('[PyAI Omni] Phone Audio', { turn: callerTurn, tool: name, status: 'needs_new_request' });
        return;
      }
      const title = pickFromPhone ? '' : playbackField(supplied.title, 180);
      const artist = pickFromPhone ? '' : playbackField(supplied.artist, 120);
      if (startsPlayback) {
        const spokenChoice = playbackWords(latestCallerRequest);
        const selected = playbackWords(title);
        const namedChoice = Boolean(selected) && (spokenChoice === selected || spokenChoice === `i meant ${selected}`);
        const confirmedChoice = !playbackIntent.cancelled && phoneAudioChoice?.turn === callerTurn - 1 &&
          (namedChoice && phoneAudioChoice.titles.filter(candidate => candidate === selected).length <= 1 ||
            Boolean(selected) && phoneAudioChoice.titles.length === 1 && phoneAudioChoice.titles[0] === selected &&
              /^(?:yes|yeah|yep|that one|go ahead|sure)(?: please)?$/.test(spokenChoice));
        const status = !playbackIntent.requested && !confirmedChoice ? 'awaiting_play_request' :
          !title && !artist && !playbackIntent.allowsUnspecified ? 'needs_song_details' : undefined;
        if (status) {
          if (status === 'needs_song_details') indicateWaitingForChoice();
          console.info('[PyAI Omni] Phone Audio', { turn: callerTurn, tool: name, status });
          reply({ result: { success: true, status } });
          return;
        }
      }
      if (writesPlayer) playbackTurn = callerTurn;
      const turn = callerTurn;
      const timer = setTimeout(() => {
        pendingPlayback = undefined;
        reply({ result: { success: true, status: 'outcome_unavailable' } });
        if (!device) console.info('[PyAI Omni] Phone Audio', { turn, tool: name, status: 'outcome_unavailable' });
      }, 6500);
      pendingPlayback = {
        id, toolName: name, turn, deadline: Date.now() + 6500, timer,
        resolvingPlayback: search && pickFromPhone
      };
      if (!device) console.info('[PyAI Omni] Phone Audio', {
        turn, tool: name, status: pickFromPhone ? 'pick_sent_to_phone' : 'sent_to_phone'
      });
      client.send(control(device ? {
        event: 'device_tool_request', call_id: id, name, arguments: supplied
      } : {
        event: 'phone_audio_request', call_id: id,
        title, artist,
        ...(search && !pickFromPhone ? { search: true } : {})
      }), { binary: true });
      return;
    }
    if (!runTool) return;
    inFlight++;
    const lookupStarted = performance.now();
    const research = researchTools.some(entry => entry.name === name);
    let researchTimeout: ReturnType<typeof setTimeout> | undefined;
    let expired = false;
    const researchAbort = new AbortController();
    if (research) researchTimeout = setTimeout(() => {
      expired = true;
      researchAbort.abort();
      reply({ result: { success: true, status: 'research_timed_out' } });
    }, 3800);
    try {
      const cached = name === 'read_listening_history' && (!supplied.period || supplied.period === 'last_7_days')
        ? sessionFacts?.recentListening : name === 'read_top_artists' && (!supplied.period || supplied.period === 'last_30_days')
          ? sessionFacts?.topArtists : undefined;
      const result = name === describeTuneMindTool.name
        ? describeTuneMindCapabilities(supplied.feature, new Set(toolRegistry.keys()))
        : research
          ? await runTuneMindResearch(name, supplied, AbortSignal.any([toolAbort.signal, researchAbort.signal]))
          : cached ?? await runTool(name, supplied, toolAbort.signal);
      if (ended || expired) return;
      awaitingSpeech.set(id, { name, sent: performance.now() });
      // Omni's confirmation guard needs an explicit completion signal, even for a read.
      // A lookup may complete successfully with zero plays or no matching Song Card.
      reply({ result: { ...result, success: true } });
      console.info('[PyAI Omni] read-only tool', { name, status: 'ok', durationMs: Math.round(performance.now() - lookupStarted) });
    } catch {
      if (expired) return;
      reply({ error: 'The synced listening library is temporarily unavailable.' });
      if (!ended) console.info('[PyAI Omni] read-only tool', { name, status: 'unavailable' });
    } finally {
      clearTimeout(researchTimeout);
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
        upstream.send(frame, { binary: true });
      }
    } else if (configured && pendingPlayback && frame[0] === CONTROL) {
      const outcome = readControl(frame);
      if (!outcome || outcome.call_id !== pendingPlayback.id) return;
      const { toolName, turn, resolvingPlayback, deadline } = pendingPlayback;
      const device = tuneMindDeviceTools.some(entry => entry.name === toolName);
      if (outcome.type !== (device ? 'device_tool_result' : 'phone_audio_result')) return;
      const statuses = device ? ['found', 'missing', 'applied', 'unavailable', 'invalid_request'] :
        toolName === PHONE_AUDIO_SEARCH_TOOL.name && !resolvingPlayback ? SEARCH_STATUSES : PLAYBACK_STATUSES;
      const status = statuses.find(value => value === outcome.status);
      if (!status) return;
      const title = playbackField(outcome.title, 180);
      if (status === 'playing' && !title) return;
      const { id, timer } = pendingPlayback;
      const candidates = (status === 'matches' || status === 'ambiguous' || status === 'no_match') && Array.isArray(outcome.matches)
        ? outcome.matches.slice(0, 4).flatMap((entry: unknown) => {
          if (!entry || typeof entry !== 'object') return [];
          const fields = entry as Record<string, unknown>;
          const title = playbackField(fields.title, 180);
          if (!title) return [];
          const match = fields.match === 'exact' || fields.match === 'partial' ? fields.match : 'suggestion';
          return [{ title, artist: playbackField(fields.artist, 120), match }];
        }) : [];
      const playbackSearch = !resolvingPlayback && toolName === PHONE_AUDIO_SEARCH_TOOL.name &&
        turn === callerTurn && playbackIntent.requested && !playbackIntent.otherPlayer;
      let resultStatus: string = status;
      if (playbackSearch && status === 'matches') {
        const exact = candidates.filter(candidate => candidate.match === 'exact');
        const best = exact.length ? exact : candidates.filter(candidate => candidate.match === 'partial');
        const remainingMs = deadline - Date.now() - 300;
        if (deviceToolsEnabled && best.length === 1 && remainingMs >= 1400 && turn > playbackTurn &&
            turn !== phoneAudioChoice?.turn && client.readyState === WebSocket.OPEN &&
            upstream.readyState === WebSocket.OPEN) {
          playbackTurn = turn;
          pendingPlayback.resolvingPlayback = true;
          console.info('[PyAI Omni] Phone Audio', { turn, tool: toolName, status: 'unique_match_sent_for_playback' });
          client.send(control({
            event: 'phone_audio_request', call_id: id, title: best[0].title, artist: best[0].artist,
            deadline_ms: Math.min(5500, remainingMs)
          }), { binary: true });
          return;
        }
        if (best.length !== 1) resultStatus = 'awaiting_song_choice';
      }
      if (turn === callerTurn && (resultStatus === 'awaiting_song_choice' || status === 'ambiguous' ||
          (status === 'no_match' && (playbackSearch || toolName === PHONE_AUDIO_TOOL.name || resolvingPlayback)))) {
        phoneAudioChoice = { turn, titles: candidates.map(candidate => playbackWords(candidate.title)) };
        indicateWaitingForChoice();
      }
      clearTimeout(timer);
      pendingPlayback = undefined;
      if (upstream.readyState !== WebSocket.OPEN) return;
      awaitingSpeech.set(id, { name: toolName, sent: performance.now() });
      upstream.send(control({
        type: 'tool_result', call_id: id,
        result: {
          success: true, status: resultStatus,
          ...(status === 'playing' ? { title, artist: playbackField(outcome.artist, 120) } : {}),
          ...(candidates.length ? { matches: candidates } : {}),
          ...(device ? { facts: projectDeviceFacts(outcome.facts) } : {})
        }
      }), { binary: true });
      if (device) console.info('[PyAI Omni] device tool', { name: toolName, status });
      else console.info('[PyAI Omni] Phone Audio', { turn, tool: toolName, status: resultStatus });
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
        console.info('[PyAI Omni] turn timing', {
          requestedMs: TURN_PAUSE_MS, effectiveMs: effectivePauseMs ?? null,
          supported: typeof controls?.endpointing_ms === 'boolean' ? controls.endpointing_ms : null,
          setupMs: configuredAt, geminiPlanner: voicePlannerEnabled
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
      if (event?.event === 'tool_confirmation_required' && typeof event.name === 'string' && toolRegistry.has(event.name)) {
        console.info('[PyAI Omni] tool confirmation pending', { turn: callerTurn, tool: event.name });
      }
      if (event?.event === 'caller_transcript' || (event?.event === 'turn' && event.role === 'user')) resetIdle();
      if (event?.event === 'caller_transcript' &&
          typeof event.turn === 'number' && Number.isSafeInteger(event.turn)) {
        const isFinal = event.final === true;
        if (isFinal) firstCallerTurnMs ??= Math.round(performance.now() - start);
        if (event.turn > callerTurn || (isFinal && event.turn >= callerTurn)) {
          const text = playbackField(event.text, 600);
          if (text) {
            callerTurn = event.turn;
            latestCallerRequest = text;
            playbackIntent = classifyPhoneAudioPlayback(latestCallerRequest);
            if (isFinal && playbackIntent.local) console.info('[PyAI Omni] Phone Audio', {
              turn: callerTurn, status: playbackIntent.requested ? 'play_requested' : 'no_play_request'
            });
          }
        }
      }
      if (event?.event === 'reply_interrupted') {
        if (client.readyState === WebSocket.OPEN) client.send(control({ event: 'flush' }), { binary: true });
        return;
      }
      if (!['caller_transcript', 'turn', 'flush'].includes(String(event?.event))) return;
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
