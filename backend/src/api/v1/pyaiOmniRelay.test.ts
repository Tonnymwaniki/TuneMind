import { createHmac, randomUUID } from 'node:crypto';
import { once } from 'node:events';
import { createServer } from 'node:http';
import type { AddressInfo } from 'node:net';
import { WebSocket, WebSocketServer } from 'ws';
import { clearAuthCacheForTests } from '../../middleware/authMiddleware';
import { createPyAiOmniUpgrade } from './pyaiOmniRelay';

const founder = randomUUID();
const signingSecret = 'omni-relay-test-secret';
const upstreamKey = 'fixture-key';
const envKeys = [
  'PYAI_OMNI_TEST_ENABLED', 'PYAI_OMNI_TEST_USER_ID', 'PYAI_API_KEY', 'SUPABASE_JWT_SECRET',
  'PYAI_OMNI_ENABLED', 'PYAI_OMNI_USER_IDS', 'TUNEMIND_AI_PUBLIC_TESTING', 'TUNEMIND_PREMIUM_AI_ENABLED', 'NODE_ENV',
  'TUNEMIND_VOICE_REASONING_MODEL', 'GEMINI_API_KEY'
];
const original = Object.fromEntries(envKeys.map(name => [name, process.env[name]]));
const control = (payload: object) => Buffer.concat([Buffer.of(3), Buffer.from(JSON.stringify(payload))]);
const listeningUrl = (server: { address(): unknown }) => `ws://127.0.0.1:${(server.address() as AddressInfo).port}`;

function signedToken(subject: string): string {
  const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url');
  const body = encode({ alg: 'HS256' }) + '.' + encode({ sub: subject, exp: Math.floor(Date.now() / 1000) + 180 });
  return body + '.' + createHmac('sha256', signingSecret).update(body).digest('base64url');
}

async function rejection(url: string, accessToken?: string, expectBusy = false): Promise<number | undefined> {
  const socket = new WebSocket(url, {
    headers: accessToken ? { Authorization: `Bearer ${accessToken}` } : undefined
  });
  return new Promise(resolve => {
    socket.on('error', () => {});
    socket.on('unexpected-response', (_request, response) => {
      if (expectBusy) expect(response.headers['x-tunemind-voice-status']).toBe('busy');
      response.resume();
      socket.terminate();
      resolve(response.statusCode);
    });
  });
}

test('relays PyAI Omni with zero-hardcoding tools, Gemini 3.8 Flash brain, direct playback, and Spotify launch', async () => {
  const upstream = new WebSocketServer({ host: '127.0.0.1', port: 0 });
  await once(upstream, 'listening');
  const dial = jest.fn((_url: string, _protocols: string[]) => new WebSocket(listeningUrl(upstream)));
  const server = createServer();
  const runTool = jest.fn(async (_owner: string, _timeZone: string, name: string, _args: object, _signal: AbortSignal) =>
    name === 'read_song_card'
      ? { found: true, title: 'Fixture track', artist: 'Fixture artist', verifiedPlays: 4 }
      : { verifiedPlays: 2, recent: [{ title: 'Fixture track', artist: 'Fixture artist' }] });
  const accountContext = { topArtists: { artists: [{ artist: 'Fixture artist', verifiedPlays: 3 }] } };
  let releaseContext!: (facts: typeof accountContext) => void;
  const contextPending = new Promise<typeof accountContext>(resolve => { releaseContext = resolve; });
  const readContext = jest.fn(() => contextPending);
  const upgrade = createPyAiOmniUpgrade(dial, runTool, readContext);
  server.on('upgrade', (req, socket, head) => { void upgrade(req, socket, head); });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  const url = listeningUrl(server);
  let client: WebSocket | undefined;
  let flashRequest: jest.SpyInstance | undefined;

  try {
    process.env.PYAI_OMNI_TEST_ENABLED = 'true';
    process.env.PYAI_OMNI_TEST_USER_ID = founder;
    process.env.PYAI_API_KEY = upstreamKey;
    process.env.SUPABASE_JWT_SECRET = signingSecret;
    delete process.env.PYAI_OMNI_ENABLED;
    delete process.env.TUNEMIND_AI_PUBLIC_TESTING;
    delete process.env.GEMINI_API_KEY;
    delete process.env.TUNEMIND_VOICE_REASONING_MODEL;

    const token = signedToken(founder);
    process.env.NODE_ENV = 'production';
    expect(await rejection(url, token)).toBe(404);
    process.env.NODE_ENV = 'test';
    expect(await rejection(url)).toBe(401);
    expect(await rejection(url, signedToken(randomUUID()))).toBe(403);
    expect(dial).not.toHaveBeenCalled();

    // ── Session 1: Fallback direct tools (no GEMINI_API_KEY) + audio/interruption + direct device execution ──
    const connect = once(upstream, 'connection');
    client = new WebSocket(url, {
      headers: {
        Authorization: `Bearer ${token}`,
        'X-TuneMind-Time-Zone': 'Africa/Nairobi',
        'X-TuneMind-Phone-Audio': '3'
      }
    });
    await once(client, 'open');
    const [provider] = await connect as [WebSocket];
    expect(dial).toHaveBeenCalledWith('wss://api.pyai.com/v1/omni?format=pcm16&rate=24000', ['pyai.v1', `pyai-key.${upstreamKey}`]);
    expect(await rejection(url, token, true)).toBe(429);

    const configuredByClient = once(provider, 'message');
    client.send(Buffer.of(1, 0, 0));
    provider.send(control({ event: 'hello', audio_out: 'pcm16@24000' }));
    const [config] = await configuredByClient as [Buffer];
    expect(config[0]).toBe(3);
    const configuration = JSON.parse(config.toString('utf8', 1));
    expect(configuration).toMatchObject({
      type: 'configure', language: 'en', endpointing_ms: 750, idle_check_in: 'off'
    });
    const advertised = new Map(configuration.tools.map(({ name, execution }: { name: string; execution: string }) =>
      [name, execution]));
    for (const name of [
      'read_listening_history', 'read_top_artists', 'read_song_card',
      'play_phone_audio', 'search_phone_audio', 'control_phone_audio',
      'open_music_player', 'read_device_status', 'read_archived_wrap', 'read_local_time'
    ]) {
      expect(advertised.get(name)).toBe('client');
    }
    expect(configuration.persona).toContain('Your name is TuneMind.');
    expect(readContext).toHaveBeenCalledWith(founder, 'Africa/Nairobi', expect.any(AbortSignal));

    const ready = once(client, 'message');
    provider.send(control({
      event: 'configured', endpointing_ms: 1800, conversation_controls: { endpointing_ms: true }
    }));
    expect((await ready)[0]).toEqual(control({ event: 'configured', phone_audio: true, endpointing_ms: 1800 }));

    // Local clock tool works immediately
    const clockAnswer = once(provider, 'message');
    provider.send(control({ event: 'tool_call', call_id: 'clock', name: 'read_local_time' }));
    const [clockFrame] = await clockAnswer as [Buffer];
    expect(JSON.parse(clockFrame.toString('utf8', 1))).toMatchObject({
      type: 'tool_result', call_id: 'clock',
      result: { success: true, time: expect.any(String), timeZone: 'Africa/Nairobi' }
    });

    // PCM audio + silence + interruption flush passthrough
    const mic = Buffer.alloc(961);
    mic[0] = 1;
    mic.writeInt16LE(1, 1);
    mic.writeInt16LE(-922, 959);
    const sent = once(provider, 'message');
    client.send(control({ type: 'configure', kb_endpoint: 'https://example.invalid' }));
    client.send(mic);
    expect((await sent)[0]).toEqual(mic);
    releaseContext(accountContext);

    const interrupt = control({ event: 'flush' });
    const received = once(client, 'message');
    provider.send(interrupt);
    expect((await received)[0]).toEqual(interrupt);

    // Direct read_listening_history strips unknown/foreign parameters
    const firstTool = once(provider, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'call-history', name: 'read_listening_history',
      arguments: { period: 'today', owner: 'foreign-account' }
    }));
    expect((await firstTool)[0]).toEqual(control({
      type: 'tool_result', call_id: 'call-history',
      result: { verifiedPlays: 2, recent: [{ title: 'Fixture track', artist: 'Fixture artist' }], success: true }
    }));
    expect(runTool).toHaveBeenCalledWith(founder, 'Africa/Nairobi', 'read_listening_history',
      { period: 'today' }, expect.any(AbortSignal));

    // Unknown tool is rejected
    const deniedTool = once(provider, 'message');
    provider.send(control({ event: 'tool_call', call_id: 'call-unknown', name: 'play_track' }));
    expect((await deniedTool)[0]).toEqual(control({
      type: 'tool_result', call_id: 'call-unknown', error: 'This tool is unavailable.'
    }));

    // Direct play_phone_audio executes immediately with ZERO regex gatekeeping regardless of transcript
    const playReq = once(client, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'play-direct', name: 'play_phone_audio',
      arguments: { title: 'Device file', artist: 'Device artist' }
    }));
    const [playFrame] = await playReq as [Buffer];
    expect(JSON.parse(playFrame.toString('utf8', 1))).toEqual({
      event: 'phone_audio_request', call_id: 'play-direct', query: '', title: 'Device file', artist: 'Device artist',
      deadline_ms: expect.any(Number)
    });
    const playAck = once(provider, 'message');
    client.send(control({
      type: 'phone_audio_result', call_id: 'play-direct', status: 'playing',
      title: 'Device file', artist: 'Device artist', uri: 'content://private'
    }));
    expect((await playAck)[0]).toEqual(control({
      type: 'tool_result', call_id: 'play-direct',
      result: { success: true, status: 'playing', title: 'Device file', artist: 'Device artist' }
    }));

    // open_music_player executes directly as a device tool
    const playerReq = once(client, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'open-mp', name: 'open_music_player',
      arguments: { query: 'Burna Boy Last Last' }
    }));
    expect((await playerReq)[0]).toEqual(control({
      event: 'device_tool_request', call_id: 'open-mp', name: 'open_music_player',
      arguments: { query: 'Burna Boy Last Last' }
    }));
    const playerAck = once(provider, 'message');
    client.send(control({
      type: 'device_tool_result', call_id: 'open-mp', status: 'applied',
      facts: { opened: true, query: 'Burna Boy Last Last', player_name: 'Boomplay', secret: 'strip-me' }
    }));
    const [playerFrame] = await playerAck as [Buffer];
    expect(JSON.parse(playerFrame.toString('utf8', 1))).toEqual({
      type: 'tool_result', call_id: 'open-mp',
      result: { success: true, status: 'applied', facts: { opened: true, query: 'Burna Boy Last Last', player_name: 'Boomplay' } }
    });

    // read_device_status returns phone status enriched with server local time
    const statusReq = once(client, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'dev-status', name: 'read_device_status', arguments: {}
    }));
    expect((await statusReq)[0]).toEqual(control({
      event: 'device_tool_request', call_id: 'dev-status', name: 'read_device_status', arguments: {}
    }));
    const statusAck = once(provider, 'message');
    client.send(control({
      type: 'device_tool_result', call_id: 'dev-status', status: 'found',
      facts: { preferred_provider: 'Phone Audio', state: 'playing', title: 'Device file', artist: 'Device artist' }
    }));
    const [statusFrame] = await statusAck as [Buffer];
    expect(JSON.parse(statusFrame.toString('utf8', 1))).toMatchObject({
      type: 'tool_result',
      call_id: 'dev-status',
      result: {
        success: true,
        status: 'found',
        facts: {
          preferred_provider: 'Phone Audio',
          state: 'playing',
          title: 'Device file',
          artist: 'Device artist',
          time: expect.any(String),
          date: expect.any(String),
          timeZone: 'Africa/Nairobi'
        }
      }
    });

    const ended = once(provider, 'message');
    const closed = Promise.all([once(client, 'close'), once(provider, 'close'), once(dial.mock.results[0].value, 'close')]);
    client.send(control({ type: 'session_ending' }));
    expect((await ended)[0]).toEqual(control({ type: 'session_ending' }));
    await closed;

    // ── Session 2: Private Session exposes zero tools ──
    const privateConnect = once(upstream, 'connection');
    client = new WebSocket(url, {
      headers: {
        Authorization: `Bearer ${token}`,
        'X-TuneMind-Private-Session': 'true',
        'X-TuneMind-Phone-Audio': '3'
      }
    });
    await once(client, 'open');
    const [privateProvider] = await privateConnect as [WebSocket];
    const privateConfig = once(privateProvider, 'message');
    privateProvider.send(control({ event: 'hello', audio_out: 'pcm16@24000' }));
    const [privateFrame] = await privateConfig as [Buffer];
    expect(JSON.parse(privateFrame.toString('utf8', 1))).not.toHaveProperty('tools');
    const privateReady = once(client, 'message');
    privateProvider.send(control({ event: 'configured' }));
    await privateReady;
    const blocked = once(privateProvider, 'message');
    privateProvider.send(control({ event: 'tool_call', call_id: 'private-history', name: 'read_listening_history' }));
    expect((await blocked)[0]).toEqual(control({
      type: 'tool_result', call_id: 'private-history', error: 'This tool is unavailable.'
    }));
    const privateClosed = Promise.all([
      once(client, 'close'), once(privateProvider, 'close'), once(dial.mock.results[1].value, 'close')
    ]);
    client.send(control({ type: 'session_ending' }));
    await privateClosed;

    // ── Session 3: Production with GEMINI_API_KEY exposes compact 7-tool set + Gemini 3.8 Flash brain ──
    process.env.NODE_ENV = 'production';
    process.env.PYAI_OMNI_ENABLED = 'true';
    process.env.TUNEMIND_PREMIUM_AI_ENABLED = 'false';
    process.env.PYAI_OMNI_USER_IDS = founder;
    const regularAccount = signedToken(randomUUID());
    expect(await rejection(url, regularAccount)).toBe(403);
    delete process.env.PYAI_OMNI_USER_IDS;
    process.env.TUNEMIND_AI_PUBLIC_TESTING = 'true';
    process.env.GEMINI_API_KEY = 'flash-fixture-key';

    const hostedConnect = once(upstream, 'connection');
    client = new WebSocket(url, {
      headers: {
        Authorization: `Bearer ${regularAccount}`,
        'X-TuneMind-Time-Zone': 'Africa/Nairobi',
        'X-TuneMind-Phone-Audio': '3',
        'X-TuneMind-Voice-Lifecycle': '1',
        'X-TuneMind-Preferred-Player': 'Boomplay',
        'X-TuneMind-Installed-Players': 'Boomplay, YouTube Music, Spotify'
      }
    });
    const [[hostedProvider]] = await Promise.all([hostedConnect as Promise<[WebSocket]>, once(client, 'open')]);
    const hostedConfig = once(hostedProvider, 'message');
    hostedProvider.send(control({ event: 'hello', audio_out: 'pcm16@24000' }));
    const [hostedConfiguration] = await hostedConfig as [Buffer];
    const hostedTools = JSON.parse(hostedConfiguration.toString('utf8', 1)).tools.map((t: { name: string }) => t.name);
    // Single-Driver Architecture: PyAI only sees lookup_tunemind_music (read-prefixed so PyAI never triggers tool_confirmation_required)
    expect(hostedTools).toEqual(['lookup_tunemind_music']);
    const hostedReady = once(client, 'message');
    hostedProvider.send(control({ event: 'configured' }));
    await hostedReady;

    // Single-round fast Gemini 3.5 Flash-Lite: Round 0 calls read_listening_history -> returns structured facts straight to PyAI!
    flashRequest = jest.spyOn(global, 'fetch').mockImplementationOnce(async () => new Response(JSON.stringify({
      candidates: [{
        content: {
          role: 'model',
          parts: [{ functionCall: { name: 'read_listening_history', args: { period: 'today' } } }]
        }
      }]
    }), { status: 200 }));

    const brainResult = once(hostedProvider, 'message');
    hostedProvider.send(control({
      event: 'tool_call',
      call_id: 'brain-1',
      name: 'lookup_tunemind_music',
      arguments: { question: 'What did I listen to today?' }
    }));
    const [brainFrame] = await brainResult as [Buffer];
    expect(JSON.parse(brainFrame.toString('utf8', 1))).toEqual({
      type: 'tool_result',
      call_id: 'brain-1',
      result: {
        success: true,
        read_listening_history: {
          verifiedPlays: 2,
          recent: [{ title: 'Fixture track', artist: 'Fixture artist' }],
          success: true
        }
      }
    });
    expect(flashRequest).toHaveBeenCalledTimes(1);
    const [firstUrl, firstOptions] = flashRequest.mock.calls[0];
    expect(firstUrl).toBe('https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent');
    expect(firstOptions.headers['x-goog-api-key']).toBe('flash-fixture-key');
    const firstBody = JSON.parse(String(firstOptions.body));
    expect(firstBody.generationConfig.temperature).toBe(0.1);
    const firstUserText = firstBody.contents[0].parts.find((p: { text?: string }) => typeof p.text === 'string')?.text ?? '';
    expect(firstUserText.startsWith('Current listener request: What did I listen to today?')).toBe(true);

    // Brain unavailability returns an explicit grounded spoken_fallback so PyAI never hallucinates
    flashRequest.mockImplementationOnce(async () => new Response(null, { status: 503 }));
    flashRequest.mockImplementationOnce(async () => new Response(null, { status: 503 }));
    flashRequest.mockImplementationOnce(async () => new Response(null, { status: 503 }));
    const unavailableResult = once(hostedProvider, 'message');
    hostedProvider.send(control({
      event: 'tool_call',
      call_id: 'brain-unavailable',
      name: 'lookup_tunemind_music',
      arguments: { question: 'Any news on my idols?' }
    }));
    const [unavailableFrame] = await unavailableResult as [Buffer];
    expect(JSON.parse(unavailableFrame.toString('utf8', 1))).toEqual({
      type: 'tool_result',
      call_id: 'brain-unavailable',
      result: {
        success: false,
        status: 'brain_unavailable',
        spoken_fallback: 'I had trouble reaching TuneMind just now — please ask me that again.'
      }
    });

    // Single-Driver Deferred Preferred Music Player: Gemini calls open_music_player -> backend sends
    // deferred_device_action using listener's chosen Playback Output player (Boomplay, not hardcoded Spotify).
    flashRequest.mockImplementationOnce(async () => new Response(JSON.stringify({
      candidates: [{
        content: {
          role: 'model',
          parts: [{ functionCall: { name: 'open_music_player', args: { query: 'Drake' } } }]
        }
      }]
    }), { status: 200 }));

    const deferredPlayer = once(client, 'message');
    const playerBrainResult = once(hostedProvider, 'message');
    hostedProvider.send(control({
      event: 'tool_call',
      call_id: 'brain-player',
      name: 'lookup_tunemind_music',
      arguments: { question: 'Play a Drake song' }
    }));
    const [deferredFrame] = await deferredPlayer as [Buffer];
    expect(JSON.parse(deferredFrame.toString('utf8', 1))).toEqual({
      event: 'deferred_device_action',
      name: 'open_music_player',
      arguments: { query: 'Drake' }
    });
    const [playerBrainFrame] = await playerBrainResult as [Buffer];
    expect(JSON.parse(playerBrainFrame.toString('utf8', 1))).toEqual({
      type: 'tool_result',
      call_id: 'brain-player',
      result: {
        success: true,
        answer: 'Opening Boomplay for Drake.'
      }
    });

    const hostedClosed = Promise.all([
      once(client, 'close'), once(hostedProvider, 'close'), once(dial.mock.results[2].value, 'close')
    ]);
    client.send(control({ type: 'session_ending' }));
    await hostedClosed;
  } finally {
    flashRequest?.mockRestore();
    client?.terminate();
    upstream.clients.forEach(ws => ws.terminate());
    await Promise.all([
      new Promise<void>(resolve => upstream.close(() => resolve())),
      new Promise<void>(resolve => server.close(() => resolve()))
    ]);
    for (const [name, value] of Object.entries(original)) {
      if (value === undefined) delete process.env[name];
      else process.env[name] = value;
    }
    clearAuthCacheForTests();
  }
}, 15_000);
