import { callGeminiHydrogen } from './GeminiHydrogen';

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
