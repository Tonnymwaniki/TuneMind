import { getGeminiApiKey } from './GeminiAdapter';

export const HYDROGEN_MODEL = 'gemini-4-hydrogen';

export class GeminiProviderError extends Error {
  constructor(readonly httpStatus: number) {
    super(`Gemini Hydrogen HTTP ${httpStatus}`);
  }
}

interface InteractionResult {
  model?: string;
  status?: string;
  steps?: Array<{
    type: string;
    id?: string;
    name?: string;
    arguments?: Record<string, unknown>;
    content?: Array<{ type: string; text?: string }>;
  }>;
}

async function requestHydrogen(body: Record<string, unknown>, signal?: AbortSignal) {
  const apiKey = getGeminiApiKey();
  if (!apiKey) throw new GeminiProviderError(503);
  const timeout = AbortSignal.timeout(20_000);
  const response = await fetch('https://generativelanguage.googleapis.com/v1beta/interactions', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Api-Revision': '2026-05-20', 'x-goog-api-key': apiKey },
    body: JSON.stringify({
      model: HYDROGEN_MODEL,
      store: false,
      ...body
    }),
    signal: signal ? AbortSignal.any([signal, timeout]) : timeout
  });
  if (!response.ok) {
    await response.body?.cancel().catch(() => {});
    throw new GeminiProviderError(response.status);
  }
  return await response.json() as InteractionResult;
}

export async function callGeminiHydrogen(input: string, maxOutputTokens: number, schema: object) {
  const interaction = await requestHydrogen({
    input,
    generation_config: { thinking_level: 'low', max_output_tokens: maxOutputTokens },
    response_format: { type: 'text', mime_type: 'application/json', schema }
  });
  if (interaction.status !== 'completed' || interaction.model !== HYDROGEN_MODEL) {
    throw new Error('Gemini Hydrogen did not complete the interaction');
  }
  const content = (interaction.steps ?? []).filter(step => step.type === 'model_output')
    .flatMap(step => step.content ?? []).filter(part => part.type === 'text' && typeof part.text === 'string');
  if (!content.length) throw new Error('Gemini Hydrogen returned no text');
  return { model: interaction.model, content };
}

interface ChatTool {
  name: string;
  description: string;
  input_schema: object;
}

interface ChatBlock {
  type: string;
  text?: string;
  name?: string;
  tool_use_id?: string;
  content?: string;
  hydrogenSteps?: InteractionResult['steps'];
}

export async function callGeminiHydrogenWithTools(
  systemInstruction: string,
  messages: Array<{ role: string; content: string | ChatBlock[] }>,
  tools: ChatTool[],
  maxOutputTokens: number,
  options?: { signal?: AbortSignal }
) {
  const input = messages.flatMap<Record<string, unknown>>(message => {
    if (typeof message.content === 'string') {
      return [{
        type: message.role === 'assistant' ? 'model_output' : 'user_input',
        content: [{ type: 'text', text: message.content }]
      }];
    }
    const previousSteps = message.content.find(block => block.hydrogenSteps)?.hydrogenSteps;
    if (previousSteps) return previousSteps;
    return message.content.filter(block => block.type === 'tool_result').map(block => ({
      type: 'function_result',
      name: block.name,
      call_id: block.tool_use_id,
      result: [{ type: 'text', text: block.content }]
    }));
  });
  const interaction = await requestHydrogen({
    input,
    system_instruction: systemInstruction,
    tools: tools.map(tool => ({
      type: 'function', name: tool.name, description: tool.description, parameters: tool.input_schema
    })),
    generation_config: { thinking_level: 'low', max_output_tokens: maxOutputTokens }
  }, options?.signal);
  if (interaction.model !== HYDROGEN_MODEL || !Array.isArray(interaction.steps)) {
    throw new Error('Unexpected Gemini Hydrogen response');
  }
  const content = interaction.steps.flatMap<Record<string, unknown>>(step => {
    if (step.type === 'function_call' && step.id && step.name) {
      return [{ type: 'tool_use', id: step.id, name: step.name, input: step.arguments ?? {} }];
    }
    if (step.type !== 'model_output') return [];
    return (step.content ?? []).filter(part => part.type === 'text' && typeof part.text === 'string');
  });
  if (!content.length) throw new Error('Gemini Hydrogen returned no answer');
  // Only provider-returned steps are replayed so thought signatures survive tool calls.
  content.push({ type: 'hydrogen_context', hydrogenSteps: interaction.steps });
  return { model: HYDROGEN_MODEL, content };
}
