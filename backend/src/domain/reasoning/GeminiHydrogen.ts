import { getGeminiApiKey } from './GeminiAdapter';

const model = 'gemini-4-hydrogen';

interface InteractionResult {
  model?: string;
  status?: string;
  steps?: Array<{ type: string; content?: Array<{ type: string; text?: string }> }>;
}

export async function callGeminiHydrogen(input: string, maxOutputTokens: number, schema: object) {
  const apiKey = getGeminiApiKey();
  if (!apiKey) throw new Error('Gemini API key is unavailable');
  const response = await fetch('https://generativelanguage.googleapis.com/v1beta/interactions', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Api-Revision': '2026-05-20', 'x-goog-api-key': apiKey },
    body: JSON.stringify({
      model,
      input,
      store: false,
      generation_config: { thinking_level: 'low', max_output_tokens: maxOutputTokens },
      response_format: { type: 'text', mime_type: 'application/json', schema }
    }),
    signal: AbortSignal.timeout(12_000)
  });
  if (!response.ok) throw new Error(`Gemini Hydrogen HTTP ${response.status}`);
  const interaction = await response.json() as InteractionResult;
  if (interaction.status !== 'completed' || interaction.model !== model) {
    throw new Error('Gemini Hydrogen did not complete the interaction');
  }
  const content = (interaction.steps ?? []).filter(step => step.type === 'model_output')
    .flatMap(step => step.content ?? []).filter(part => part.type === 'text' && typeof part.text === 'string');
  if (!content.length) throw new Error('Gemini Hydrogen returned no text');
  return { model: interaction.model, content };
}
