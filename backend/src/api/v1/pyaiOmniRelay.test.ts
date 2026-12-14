import { createHmac, randomUUID } from 'node:crypto';
import { once } from 'node:events';
import { createServer } from 'node:http';
import type { AddressInfo } from 'node:net';
import { WebSocket, WebSocketServer } from 'ws';
import { clearAuthCacheForTests } from '../../middleware/authMiddleware';
import { classifyPhoneAudioPlayback, createPyAiOmniUpgrade } from './pyaiOmniRelay';

const founder = randomUUID();
const signingSecret = 'omni-relay-test-secret';
const upstreamKey = 'fixture-key';
const prefix = [
  'PYAI_OMNI_TEST_ENABLED', 'PYAI_OMNI_TEST_USER_ID', 'PYAI_API_KEY', 'SUPABASE_JWT_SECRET',
  'PYAI_OMNI_ENABLED', 'PYAI_OMNI_USER_IDS', 'TUNEMIND_AI_PUBLIC_TESTING', 'TUNEMIND_PREMIUM_AI_ENABLED', 'NODE_ENV',
  'TUNEMIND_VOICE_REASONING_MODEL', 'GEMINI_API_KEY'
];
const original = Object.fromEntries(prefix.map(name => [name, process.env[name]]));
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

test.each([
  'I too. Play for me a song called. Glass Avenue for my local files.',
  'I too play Harbor Lights from my files.',
  'I, I, uh. Play, play Harbor Lights from my phone.',
  'Hey TuneMind, could you put on Glass Avenue from my downloads?',
  'I want you to play Harbor Lights from my phone.',
  'I’d like to hear Glass Avenue from my files.',
  'Play Don’t Stop Believin’ from my local files.'
])('recognizes a spoken playback request: %s', text => {
  expect(classifyPhoneAudioPlayback(text)).toMatchObject({ requested: true, local: true });
});

test.each([
  'Which songs can you play from my local files?',
  'If I say, play Harbor Lights from my files, what do you do?',
  'I said “play Harbor Lights from my local files” as an example.',
  'Don’t play Harbor Lights from my files.',
  'Play Harbor Lights from my files. Wait, don’t play it.',
  'Play Harbor Lights on Spotify from my phone.'
])('does not authorize Phone Audio playback: %s', text => {
  expect(classifyPhoneAudioPlayback(text).requested).toBe(false);
});

test('allows a random local track only for an unspecified play request', () => {
  expect(classifyPhoneAudioPlayback('Play me any song from my local files.').allowsUnspecified).toBe(true);
  expect(classifyPhoneAudioPlayback('Play for me a song from a local files.'))
    .toMatchObject({ requested: true, local: true, allowsUnspecified: true });
  expect(classifyPhoneAudioPlayback('Play me a song called Harbor Lights from my files.').allowsUnspecified).toBe(false);
  expect(classifyPhoneAudioPlayback('Play me a song by Harbor Lights from a local files.').allowsUnspecified).toBe(false);
});

test('relays Omni for the signed-in founder only and preserves audio and interruption frames', async () => {
  const upstream = new WebSocketServer({ host: '127.0.0.1', port: 0 });
  await once(upstream, 'listening');
  const dial = jest.fn((_url: string, _protocols: string[]) => new WebSocket(listeningUrl(upstream)));
  const server = createServer();
  const runTool = jest.fn(async (_owner: string, _timeZone: string, name: string, _args: object, _signal: AbortSignal) =>
    name === 'read_song_card' ? { found: true, title: 'Fixture track', artist: 'Fixture artist', verifiedPlays: 4 }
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
    const token = signedToken(founder);
    process.env.NODE_ENV = 'production';
    expect(await rejection(url, token)).toBe(404);
    process.env.NODE_ENV = 'test';
    expect(await rejection(url)).toBe(401);
    expect(await rejection(url, signedToken(randomUUID()))).toBe(403);
    expect(dial).not.toHaveBeenCalled();

    const connect = once(upstream, 'connection');
    client = new WebSocket(url, { headers: {
      Authorization: `Bearer ${token}`, 'X-TuneMind-Time-Zone': 'Africa/Nairobi', 'X-TuneMind-Phone-Audio': '3'
    } });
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
      type: 'configure', language: 'en', endpointing_ms: 2000, idle_check_in: 'off'
    });
    const advertised = new Map(configuration.tools.map(({ name, execution }: { name: string; execution: string }) =>
      [name, execution]));
    for (const name of ['read_listening_history', 'read_top_artists', 'read_song_card', 'play_phone_audio',
      'search_phone_audio', 'read_archived_wrap', 'read_top_songs', 'describe_tunemind_capabilities', 'read_local_time']) {
      expect(advertised.get(name)).toBe('client');
    }
    expect(configuration.persona).toContain('Your name is TuneMind.');
    expect(configuration.persona).not.toContain('Fixture artist');
    expect(configuration).not.toHaveProperty('greeting');
    expect(readContext).toHaveBeenCalledWith(founder, 'Africa/Nairobi', expect.any(AbortSignal));
    const ready = once(client, 'message');
    provider.send(control({
      event: 'configured', endpointing_ms: 1800, conversation_controls: { endpointing_ms: true }
    }));
    expect((await ready)[0]).toEqual(control({ event: 'configured', phone_audio: true, endpointing_ms: 1800 }));

    const clockAnswer = once(provider, 'message');
    provider.send(control({ event: 'tool_call', call_id: 'clock', name: 'read_local_time' }));
    const [clockFrame] = await clockAnswer as [Buffer];
    expect(JSON.parse(clockFrame.toString('utf8', 1))).toMatchObject({
      type: 'tool_result', call_id: 'clock',
      result: { success: true, time: expect.any(String), timeZone: 'Africa/Nairobi' }
    });

    const mic = Buffer.alloc(961);
    mic[0] = 1;
    mic.writeInt16LE(1, 1); // A quiet first sample still reaches Omni unchanged.
    mic.writeInt16LE(-922, 959);
    const sent = once(provider, 'message');
    client.send(control({ type: 'configure', kb_endpoint: 'https://example.invalid' }));
    client.send(mic);
    expect((await sent)[0]).toEqual(mic);
    releaseContext(accountContext);

    // Caller pauses still reach Omni as PCM silence so its turn detector sees real timing.
    const silence = Buffer.alloc(961);
    silence[0] = 1;
    const paused = once(provider, 'message');
    client.send(silence);
    expect((await paused)[0]).toEqual(silence);

    const transcript = control({
      event: 'caller_transcript', role: 'user', text: 'Who did I, I listen to yesterday?', final: true, turn: 1
    });
    const transcribed = once(client, 'message');
    provider.send(transcript);
    expect((await transcribed)[0]).toEqual(transcript);

    const voice = once(client, 'message');
    provider.send(mic);
    expect((await voice)[0]).toEqual(mic);
    const interrupt = control({ event: 'flush' });
    const received = once(client, 'message');
    provider.send(interrupt);
    expect((await received)[0]).toEqual(interrupt);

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

    const deniedTool = once(provider, 'message');
    provider.send(control({ event: 'tool_call', call_id: 'call-play', name: 'play_track' }));
    expect((await deniedTool)[0]).toEqual(control({
      type: 'tool_result', call_id: 'call-play', error: 'This tool is unavailable.'
    }));
    expect(runTool).toHaveBeenCalledTimes(1);

    const artistsResult = once(provider, 'message');
    provider.send(control({ event: 'tool_call', call_id: 'top-artists', name: 'read_top_artists' }));
    expect((await artistsResult)[0]).toEqual(control({
      type: 'tool_result', call_id: 'top-artists', result: { ...accountContext.topArtists, success: true }
    }));
    expect(runTool).toHaveBeenCalledTimes(1);

    const cardResult = once(provider, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'song-card', name: 'read_song_card',
      arguments: JSON.stringify({ title: 'Fixture track', artist: 'Fixture artist' })
    }));
    expect((await cardResult)[0]).toEqual(control({
      type: 'tool_result', call_id: 'song-card',
      result: { found: true, title: 'Fixture track', artist: 'Fixture artist', verifiedPlays: 4, success: true }
    }));
    expect(runTool).toHaveBeenCalledWith(founder, 'Africa/Nairobi', 'read_song_card',
      { title: 'Fixture track', artist: 'Fixture artist' }, expect.any(AbortSignal));
    const answerAudio = once(client, 'message');
    provider.send(mic);
    expect((await answerAudio)[0]).toEqual(mic);

    const browseTurn = once(client, 'message');
    provider.send(control({
      event: 'caller_transcript', role: 'user', text: 'Which songs are in my local files?', final: true, turn: 2
    }));
    await browseTurn;
    const browseRequest = once(client, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'browse-local', name: 'search_phone_audio', arguments: { artist: 'Device artist' }
    }));
    expect((await browseRequest)[0]).toEqual(control({
      event: 'phone_audio_request', call_id: 'browse-local', title: '', artist: 'Device artist', search: true
    }));
    const browseResult = once(provider, 'message');
    client.send(control({
      type: 'phone_audio_result', call_id: 'browse-local', status: 'matches',
      matches: [{ title: 'Device file', artist: 'Device artist', match: 'exact' }]
    }));
    expect((await browseResult)[0]).toEqual(control({
      type: 'tool_result', call_id: 'browse-local',
      result: { success: true, status: 'matches', matches: [{ title: 'Device file', artist: 'Device artist', match: 'exact' }] }
    }));

    const unexpectedPlayback = once(provider, 'message');
    provider.send(control({ event: 'tool_call', call_id: 'browse-play', name: 'play_phone_audio', arguments: { title: 'Device file' } }));
    expect((await unexpectedPlayback)[0]).toEqual(control({
      type: 'tool_result', call_id: 'browse-play', result: { success: true, status: 'awaiting_play_request' }
    }));

    const phoneTurn = once(client, 'message');
    provider.send(control({
      event: 'caller_transcript', role: 'user', text: 'I too. Play for me a song called. Device file for my local files.',
      final: true, turn: 3
    }));
    await phoneTurn;
    const searchRequest = once(client, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'search-local', name: 'search_phone_audio',
      arguments: { title: 'Device file', artist: 'Device artist' }
    }));
    expect((await searchRequest)[0]).toEqual(control({
      event: 'phone_audio_request', call_id: 'search-local', title: 'Device file', artist: 'Device artist', search: true
    }));
    const phoneRequest = once(client, 'message');
    client.send(control({
      type: 'phone_audio_result', call_id: 'search-local', status: 'matches',
      matches: [{ title: 'Device file', artist: 'Device artist', match: 'exact', uri: 'content://private' }]
    }));
    const [playbackFrame] = await phoneRequest as [Buffer];
    expect(JSON.parse(playbackFrame.toString('utf8', 1))).toEqual({
      event: 'phone_audio_request', call_id: 'search-local', title: 'Device file', artist: 'Device artist',
      deadline_ms: expect.any(Number)
    });
    const phoneAcknowledgement = once(provider, 'message');
    client.send(control({ type: 'phone_audio_result', call_id: 'unrelated', status: 'playing', title: 'Unrelated' }));
    client.send(control({
      type: 'phone_audio_result', call_id: 'search-local', status: 'playing',
      title: 'Device file', artist: 'Device artist', uri: 'content://private'
    }));
    expect((await phoneAcknowledgement)[0]).toEqual(control({
      type: 'tool_result', call_id: 'search-local',
      result: { success: true, status: 'playing', title: 'Device file', artist: 'Device artist' }
    }));
    const duplicate = once(provider, 'message');
    provider.send(control({ event: 'tool_call', call_id: 'again', name: 'play_phone_audio' }));
    expect((await duplicate)[0]).toEqual(control({
      type: 'tool_result', call_id: 'again', result: { success: true, status: 'needs_new_request' }
    }));

    const missingTurn = once(client, 'message');
    provider.send(control({
      event: 'caller_transcript', role: 'user', text: 'Play Missing Track from my files', final: true, turn: 4
    }));
    await missingTurn;
    const missingRequest = once(client, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'missing', name: 'play_phone_audio', arguments: { title: 'Missing Track' }
    }));
    expect((await missingRequest)[0]).toEqual(control({
      event: 'phone_audio_request', call_id: 'missing', title: 'Missing Track', artist: ''
    }));
    const missingAcknowledgement = once(provider, 'message');
    client.send(control({ type: 'phone_audio_result', call_id: 'missing', status: 'no_match' }));
    expect((await missingAcknowledgement)[0]).toEqual(control({
      type: 'tool_result', call_id: 'missing', result: { success: true, status: 'no_match' }
    }));

    const wrapRequest = once(client, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'wrap', name: 'read_archived_wrap', arguments: { view: 'summary', userId: 'foreign' }
    }));
    expect((await wrapRequest)[0]).toEqual(control({
      event: 'device_tool_request', call_id: 'wrap', name: 'read_archived_wrap', arguments: { view: 'summary' }
    }));
    const wrapAcknowledgement = once(provider, 'message');
    client.send(control({
      type: 'device_tool_result', call_id: 'wrap', status: 'found',
      facts: { label: 'Fixture Wrap', plays: 24, secret: 'internal', items: [{ name: 'Fixture artist', uri: 'private' }] }
    }));
    expect((await wrapAcknowledgement)[0]).toEqual(control({
      type: 'tool_result', call_id: 'wrap',
      result: { success: true, status: 'found', facts: { label: 'Fixture Wrap', plays: 24, items: [{ name: 'Fixture artist' }] } }
    }));

    const unclearTurn = once(client, 'message');
    provider.send(control({
      event: 'caller_transcript', role: 'user', text: 'Play Velvet Dawn from my files', final: true, turn: 5
    }));
    await unclearTurn;
    const unclearSearch = once(client, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'unclear-title', name: 'search_phone_audio', arguments: { title: 'Velvet Dawn' }
    }));
    expect((await unclearSearch)[0]).toEqual(control({
      event: 'phone_audio_request', call_id: 'unclear-title', title: 'Velvet Dawn', artist: '', search: true
    }));
    const unclearResult = once(provider, 'message');
    client.send(control({
      type: 'phone_audio_result', call_id: 'unclear-title', status: 'matches',
      matches: [{ title: 'Velvet Down', artist: 'Device artist', match: 'suggestion' }]
    }));
    expect((await unclearResult)[0]).toEqual(control({
      type: 'tool_result', call_id: 'unclear-title',
      result: { success: true, status: 'awaiting_song_choice', matches: [{ title: 'Velvet Down', artist: 'Device artist', match: 'suggestion' }] }
    }));
    const awaitChoice = once(provider, 'message');
    provider.send(control({
      event: 'tool_call', call_id: 'guessed-title', name: 'play_phone_audio', arguments: { title: 'Velvet Down' }
    }));
    expect((await awaitChoice)[0]).toEqual(control({
      type: 'tool_result', call_id: 'guessed-title', result: { success: true, status: 'awaiting_song_choice' }
    }));

    const ended = once(provider, 'message');
    const closed = Promise.all([once(client, 'close'), once(provider, 'close'), once(dial.mock.results[0].value, 'close')]);
    client.send(control({ type: 'session_ending' }));
    expect((await ended)[0]).toEqual(control({ type: 'session_ending' }));
    await closed;

    const privateConnect = once(upstream, 'connection');
    client = new WebSocket(url, { headers: {
      Authorization: `Bearer ${token}`, 'X-TuneMind-Private-Session': 'true', 'X-TuneMind-Phone-Audio': '2'
    } });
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
    expect(runTool).toHaveBeenCalledTimes(2);
    expect(readContext).toHaveBeenCalledTimes(1);

    const privateClosed = Promise.all([
      once(client, 'close'), once(privateProvider, 'close'), once(dial.mock.results[1].value, 'close')
    ]);
    client.send(control({ type: 'session_ending' }));
    await privateClosed;

    process.env.NODE_ENV = 'production';
    process.env.PYAI_OMNI_ENABLED = 'true';
    process.env.TUNEMIND_PREMIUM_AI_ENABLED = 'false';
    process.env.PYAI_OMNI_USER_IDS = founder;
    const regularAccount = signedToken(randomUUID());
    expect(await rejection(url, regularAccount)).toBe(403);
    delete process.env.PYAI_OMNI_USER_IDS;
    process.env.TUNEMIND_AI_PUBLIC_TESTING = 'true';
    process.env.TUNEMIND_VOICE_REASONING_MODEL = 'gemini-3.8-flash';
    process.env.GEMINI_API_KEY = 'flash-fixture-key';
    expect(await rejection(url)).toBe(401);
    const hostedConnect = once(upstream, 'connection');
    client = new WebSocket(url, { headers: {
      Authorization: `Bearer ${regularAccount}`, 'X-TuneMind-Phone-Audio': '3', 'X-TuneMind-Voice-Lifecycle': '1'
    } });
    const [[hostedProvider]] = await Promise.all([hostedConnect as Promise<[WebSocket]>, once(client, 'open')]);
    expect(dial).toHaveBeenCalledTimes(3);
    const hostedConfig = once(hostedProvider, 'message');
    hostedProvider.send(control({ event: 'hello', audio_out: 'pcm16@24000' }));
    const [hostedConfiguration] = await hostedConfig as [Buffer];
    expect(JSON.parse(hostedConfiguration.toString('utf8', 1)).tools)
      .toEqual(expect.arrayContaining([expect.objectContaining({ name: 'plan_music_request' })]));
    const hostedReady = once(client, 'message');
    hostedProvider.send(control({ event: 'configured' }));
    await hostedReady;

    const sentTurn = once(client, 'message');
    hostedProvider.send(control({
      event: 'caller_transcript', final: true, turn: 1, text: 'Play a song called Evening Radio from my phone.'
    }));
    await sentTurn;
    const missingTitle = once(hostedProvider, 'message');
    const waitingForTitle = once(client, 'message');
    hostedProvider.send(control({ event: 'tool_call', call_id: 'lost-title', name: 'play_phone_audio', arguments: {} }));
    expect((await missingTitle)[0]).toEqual(control({
      type: 'tool_result', call_id: 'lost-title', result: { success: true, status: 'needs_song_details' }
    }));
    expect((await waitingForTitle)[0]).toEqual(control({ event: 'waiting_for_song_choice' }));

    const initialRequest = once(client, 'message');
    hostedProvider.send(control({
      event: 'tool_call', call_id: 'mistaken-title', name: 'play_phone_audio', arguments: { title: 'Evening Radio' }
    }));
    expect((await initialRequest)[0]).toEqual(control({
      event: 'phone_audio_request', call_id: 'mistaken-title', title: 'Evening Radio', artist: ''
    }));
    const suggestion = once(hostedProvider, 'message');
    const waitingForSelection = once(client, 'message');
    client.send(control({
      type: 'phone_audio_result', call_id: 'mistaken-title', status: 'ambiguous',
      matches: [{ title: 'Evening Radiant', artist: 'Indigo Street', match: 'suggestion' }]
    }));
    expect((await suggestion)[0]).toEqual(control({
      type: 'tool_result', call_id: 'mistaken-title', result: { success: true, status: 'ambiguous',
        matches: [{ title: 'Evening Radiant', artist: 'Indigo Street', match: 'suggestion' }] }
    }));
    expect((await waitingForSelection)[0]).toEqual(control({ event: 'waiting_for_song_choice' }));

    const selectionTurn = once(client, 'message');
    hostedProvider.send(control({
      event: 'caller_transcript', final: true, turn: 2, text: 'Yes, please.'
    }));
    await selectionTurn;
    const selected = once(client, 'message');
    hostedProvider.send(control({
      event: 'tool_call', call_id: 'confirmed-choice', name: 'play_phone_audio',
      arguments: { title: 'Evening Radiant', artist: 'Indigo Street' }
    }));
    expect((await selected)[0]).toEqual(control({
      event: 'phone_audio_request', call_id: 'confirmed-choice', title: 'Evening Radiant', artist: 'Indigo Street'
    }));
    const confirmedPlayback = once(hostedProvider, 'message');
    client.send(control({
      type: 'phone_audio_result', call_id: 'confirmed-choice', status: 'playing',
      title: 'Evening Radiant', artist: 'Indigo Street'
    }));
    expect((await confirmedPlayback)[0]).toEqual(control({
      type: 'tool_result', call_id: 'confirmed-choice',
      result: { success: true, status: 'playing', title: 'Evening Radiant', artist: 'Indigo Street' }
    }));

    const anySongTools = ['play_phone_audio', 'search_phone_audio'];
    for (const [index, name] of anySongTools.entries()) {
      const anySongTurn = once(client, 'message');
      hostedProvider.send(control({
        event: 'caller_transcript', final: true, turn: 3 + index,
        text: 'Play for me a song from a local files.'
      }));
      await anySongTurn;
      const pickRequest = once(client, 'message');
      const callId = `any-song-${index}`;
      hostedProvider.send(control({
        event: 'tool_call', call_id: callId, name, arguments: index ? { title: 'a local files' } : {}
      }));
      expect((await pickRequest)[0]).toEqual(control({
        event: 'phone_audio_request', call_id: callId, title: '', artist: ''
      }));
      const picked = once(hostedProvider, 'message');
      client.send(control({
        type: 'phone_audio_result', call_id: callId, status: 'playing',
        title: 'Glass Avenue', artist: 'Device artist'
      }));
      expect((await picked)[0]).toEqual(control({
        type: 'tool_result', call_id: callId,
        result: { success: true, status: 'playing', title: 'Glass Avenue', artist: 'Device artist' }
      }));
    }

    flashRequest = jest.spyOn(global, 'fetch').mockImplementation(async (_url, _options) =>
      new Response(JSON.stringify({
        candidates: [{ content: { parts: [{ text: JSON.stringify({
          steps: [
            { tool: 'read_top_artists', goal: 'Find the leading artists' },
            { tool: 'read_listening_history', goal: 'Compare with the recent listening window' }
          ]
        }) }] } }]
      }), { status: 200 }));
    const direct = once(hostedProvider, 'message');
    hostedProvider.send(control({ event: 'tool_call', call_id: 'simple-play-plan', name: 'plan_music_request' }));
    expect((await direct)[0]).toEqual(control({
      type: 'tool_result', call_id: 'simple-play-plan', result: { success: true, status: 'use_direct_tools' }
    }));
    expect(flashRequest).not.toHaveBeenCalled();

    const compareTurn = once(client, 'message');
    hostedProvider.send(control({
      event: 'caller_transcript', final: true, turn: 5, text: 'Compare today’s listening with my top artists this month.'
    }));
    await compareTurn;
    const plan = once(hostedProvider, 'message');
    hostedProvider.send(control({ event: 'tool_call', call_id: 'ask-flash', name: 'plan_music_request', arguments: {} }));
    const [planFrame] = await plan as [Buffer];
    expect(JSON.parse(planFrame.toString('utf8', 1))).toMatchObject({
      type: 'tool_result', call_id: 'ask-flash', result: { success: true, status: 'plan_ready' }
    });
    expect(flashRequest).toHaveBeenCalledTimes(1);
    const [, flashOptions] = flashRequest.mock.calls[0];
    expect(flashOptions.headers['x-goog-api-key']).toBe('flash-fixture-key');
    expect(flashOptions.body).not.toContain('"tool":"play_phone_audio"');
    expect(flashOptions.body).not.toContain('Fixture track');

    const externalTurn = once(client, 'message');
    hostedProvider.send(control({
      event: 'caller_transcript', final: true, turn: 6,
      text: 'Play for me a song by Harbor Lights called. Blue Sky in Spotify.'
    }));
    await externalTurn;
    const wrongSource = once(hostedProvider, 'message');
    hostedProvider.send(control({
      event: 'tool_call', call_id: 'wrong-source', name: 'search_phone_audio', arguments: { title: 'Blue Sky' }
    }));
    expect((await wrongSource)[0]).toEqual(control({
      type: 'tool_result', call_id: 'wrong-source', result: { success: true, status: 'different_player_requested' }
    }));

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
