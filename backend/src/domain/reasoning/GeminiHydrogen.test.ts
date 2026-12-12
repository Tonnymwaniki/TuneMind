import { callGeminiHydrogen, callGeminiHydrogenWithTools } from './GeminiHydrogen';

const originalKey = process.env.GEMINI_API_KEY;
const schema = { type: 'array', items: { type: 'string' } };

beforeEach(() => { process.env.GEMINI_API_KEY = 'unit-test-key'; });
afterEach(() => {
  if (originalKey === undefined) delete process.env.GEMINI_API_KEY;
  else process.env.GEMINI_API_KEY = originalKey;
  jest.restoreAllMocks();
});

it('requests Hydrogen using the Interactions API and reads only model output', async () => {
  const fetchSpy = jest.spyOn(global, 'fetch').mockResolvedValue(Response.json({
    model: 'gemini-4-hydrogen', status: 'completed', steps: [
      { type: 'thought', content: [{ type: 'text', text: 'private' }] },
      { type: 'model_output', content: [{ type: 'text', text: '["OK"]' }] }
    ]
  }));
  await expect(callGeminiHydrogen('fixture', 512, schema)).resolves.toEqual({
    model: 'gemini-4-hydrogen', content: [{ type: 'text', text: '["OK"]' }]
  });
  expect(fetchSpy).toHaveBeenCalledWith('https://generativelanguage.googleapis.com/v1beta/interactions', expect.objectContaining({
    headers: expect.objectContaining({ 'Api-Revision': '2026-05-20', 'x-goog-api-key': 'unit-test-key' })
  }));
  expect(JSON.parse(fetchSpy.mock.calls[0][1]?.body as string)).toMatchObject({
    model: 'gemini-4-hydrogen', store: false, response_format: { mime_type: 'application/json', schema }
  });
});

it('reports an upstream 503 without retrying against a different Gemini model', async () => {
  const fetchSpy = jest.spyOn(global, 'fetch').mockResolvedValue(new Response(null, { status: 503 }));
  await expect(callGeminiHydrogen('fixture', 512, schema)).rejects.toThrow('HTTP 503');
  expect(fetchSpy).toHaveBeenCalledTimes(1);
});

it('runs a stateless Hydrogen tool loop and preserves provider signatures on replay', async () => {
  const providerSteps = [
    { type: 'thought', signature: 'provider-fixture-signature' },
    { type: 'function_call', id: 'call-1', name: 'search', arguments: { song: 'Malaika' } }
  ];
  const fetchSpy = jest.spyOn(global, 'fetch')
    .mockResolvedValueOnce(Response.json({ model: 'gemini-4-hydrogen', status: 'requires_action', steps: providerSteps }))
    .mockResolvedValueOnce(Response.json({
      model: 'gemini-4-hydrogen', status: 'completed',
      steps: [{ type: 'model_output', content: [{ type: 'text', text: 'I found one match.' }] }]
    }));
  const input = [{ role: 'user', content: 'Find Malaika' }];
  const tools = [{ name: 'search', description: 'Search recordings', input_schema: { type: 'object' } }];
  const first = await callGeminiHydrogenWithTools('Use evidence', input, tools, 1000);
  expect(first.content[0]).toEqual({ type: 'tool_use', id: 'call-1', name: 'search', input: { song: 'Malaika' } });
  await expect(callGeminiHydrogenWithTools('Use evidence', [
    ...input, { role: 'assistant', content: first.content as any },
    { role: 'user', content: [{ type: 'tool_result', tool_use_id: 'call-1', name: 'search', content: '{"count":1}' }] }
  ], tools, 1000)).resolves.toMatchObject({ content: [{ type: 'text', text: 'I found one match.' }, expect.anything()] });
  expect(JSON.parse(String(fetchSpy.mock.calls[1][1]?.body))).toMatchObject({
    model: 'gemini-4-hydrogen', store: false,
    tools: [{ type: 'function', name: 'search' }],
    input: [
      { type: 'user_input' }, ...providerSteps,
      { type: 'function_result', name: 'search', call_id: 'call-1', result: [{ type: 'text', text: '{"count":1}' }] }
    ]
  });
});
