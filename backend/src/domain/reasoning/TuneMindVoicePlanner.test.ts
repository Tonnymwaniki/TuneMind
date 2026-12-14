import { planMusicRequest, readVoiceLocalTime } from './TuneMindVoicePlanner';

const tools = [
  { name: 'read_listening_history', description: 'Verified recent listening' },
  { name: 'read_top_artists', description: 'Ranked artists' }
];

test('uses the session time zone to ground clock responses', () => {
  expect(readVoiceLocalTime('Africa/Nairobi', new Date('2026-12-14T09:22:00Z'))).toEqual({
    time: '12:22 PM', date: 'Monday, December 14, 2026', timeZone: 'Africa/Nairobi'
  });
});

test('Flash receives only permitted tools and returns a bounded read-only plan', async () => {
  const previousKey = process.env.GEMINI_API_KEY;
  process.env.GEMINI_API_KEY = 'fixture-key';
  const provider = jest.spyOn(global, 'fetch').mockResolvedValue(new Response(JSON.stringify({
    candidates: [{ content: { parts: [{ text: JSON.stringify({
      steps: [{ tool: 'read_top_artists', goal: 'Check the leading artists' }]
    }) }] } }]
  }), { status: 200 }));
  try {
    const signal = new AbortController().signal;
    expect(await planMusicRequest('Compare my listening with my ranked artists', tools, signal)).toEqual({
      status: 'plan_ready',
      steps: [{ tool: 'read_top_artists', goal: 'Check the leading artists' }]
    });
    expect(provider).toHaveBeenCalledTimes(1);
    const [url, options] = provider.mock.calls[0];
    expect(url).toBe('https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent');
    expect(options?.headers).toMatchObject({ 'x-goog-api-key': 'fixture-key' });
    expect(JSON.parse(String(options?.body)).generationConfig.responseJsonSchema.properties.steps.items.properties.tool.enum)
      .toEqual(tools.map(tool => tool.name));

    provider.mockResolvedValueOnce(new Response(JSON.stringify({
      candidates: [{ content: { parts: [{ text: '{"steps":[{"tool":"play_phone_audio","goal":"play"}]}' }] } }]
    }), { status: 200 }));
    expect(await planMusicRequest('Compare two music sources', tools, signal)).toEqual({ status: 'use_direct_tools' });

    provider.mockResolvedValueOnce(new Response(null, { status: 429 }));
    expect(await planMusicRequest('Compare two music sources', tools, signal))
      .toEqual({ status: 'planner_unavailable' });
  } finally {
    provider.mockRestore();
    if (previousKey === undefined) delete process.env.GEMINI_API_KEY;
    else process.env.GEMINI_API_KEY = previousKey;
  }
});
