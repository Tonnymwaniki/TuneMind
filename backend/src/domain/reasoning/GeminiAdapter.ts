import { retryWithBackoff } from '../../utils/retryWithBackoff';

const GEMINI_BASE_URL = 'https://generativelanguage.googleapis.com/v1beta/models';

export function getGeminiApiKey(): string {
  const key = (
    process.env.GEMINI_API_KEY ||
    process.env.GOOGLE_AI_API_KEY ||
    process.env.GOOGLE_API_KEY ||
    ''
  ).trim();
  if (!key || key.startsWith('your_')) return '';
  return key;
}

export function isGeminiActive(): boolean {
  const explicitProvider = (process.env.AI_PROVIDER || '').trim().toLowerCase();
  if (explicitProvider === 'anthropic' || explicitProvider === 'claude') {
    return false;
  }
  return Boolean(getGeminiApiKey());
}

let cachedWorkingGeminiModel: string | null = null;
const missingModelsCache = new Map<string, number>();
const MISSING_MODEL_TTL_MS = 10 * 60_000;
type ThinkingConfigMode = 'level' | 'budget' | 'none';
const thinkingModeByModel = new Map<string, ThinkingConfigMode>();

function defaultThinkingModeForModel(modelId: string): ThinkingConfigMode {
  const lower = modelId.toLowerCase();
  if (lower.includes('flash-lite')) {
    return 'none';
  }
  if (lower.includes('flash') || lower.includes('2.5') || lower.includes('3.5') || lower.includes('3.8')) {
    return 'budget';
  }
  if (/^gemini-4/.test(lower)) {
    return 'level';
  }
  return 'none';
}

function buildThinkingConfig(
  mode: ThinkingConfigMode,
  options?: { thinkingBudget?: number; thinkingLevel?: 'minimal' | 'low' | 'medium' | 'high' }
): Record<string, any> | undefined {
  if (mode === 'none') return undefined;
  if (mode === 'level') {
    const level = options?.thinkingLevel || 'low';
    return { thinkingLevel: level };
  }
  const budget = typeof options?.thinkingBudget === 'number' ? Math.max(0, Math.floor(options.thinkingBudget)) : 0;
  return { thinkingBudget: budget };
}

export const DEFAULT_GEMINI_FLASH_MODEL = 'gemini-3.5-flash';

export function getCandidateGeminiModels(): string[] {
  const envModel = (process.env.GEMINI_MODEL || '').trim();
  return [
    ...(cachedWorkingGeminiModel ? [cachedWorkingGeminiModel] : []),
    ...(envModel ? [envModel] : []),
    'gemini-3.5-flash',
    'gemini-3.5-flash-lite',
    'gemini-flash-lite-latest'
  ].filter((v, idx, arr) => Boolean(v) && arr.indexOf(v) === idx);
}

function sanitizeSchemaForGemini(schema: any): any {
  if (!schema || typeof schema !== 'object') return schema;
  if (Array.isArray(schema)) return schema.map(sanitizeSchemaForGemini);
  const out: Record<string, any> = {};
  for (const [k, v] of Object.entries(schema)) {
    if (k === '$schema' || k === 'additionalProperties') continue;
    out[k] = sanitizeSchemaForGemini(v);
  }
  return out;
}

function convertAnthropicMessagesToGemini(messages: any[]): any[] {
  const contents: any[] = [];
  const toolUseNameById = new Map<string, string>();

  for (const msg of messages || []) {
    const role = msg?.role === 'assistant' ? 'model' : 'user';
    const rawContent = msg?.content;

    if (typeof rawContent === 'string') {
      contents.push({
        role,
        parts: [{ text: rawContent }]
      });
      continue;
    }

    if (Array.isArray(rawContent)) {
      // Register tool_use IDs -> tool names before replaying raw Gemini parts so subsequent tool_result turns resolve exact functionResponse.name
      for (const block of rawContent) {
        if (block && typeof block === 'object' && block.type === 'tool_use' && block.id) {
          toolUseNameById.set(String(block.id), String(block.name || 'tool'));
        }
      }
      // Preserve exact raw Gemini model parts (including thoughtSignature) when replaying tool_use turns
      const rawGeminiHolder = rawContent.find((b: any) => b && Array.isArray(b._rawGeminiParts));
      if (role === 'model' && rawGeminiHolder) {
        contents.push({ role: 'model', parts: rawGeminiHolder._rawGeminiParts });
        continue;
      }
      const parts: any[] = [];
      for (const block of rawContent) {
        if (!block || typeof block !== 'object') continue;
        if (block.type === 'text' && typeof block.text === 'string') {
          parts.push({ text: block.text });
        } else if (block.type === 'audio' && typeof block.data === 'string' && typeof block.mime_type === 'string') {
          parts.push({
            inlineData: {
              mimeType: block.mime_type,
              data: block.data
            }
          });
        } else if (block.type === 'tool_use') {
          const toolName = String(block.name || 'tool');
          if (block.id) {
            toolUseNameById.set(String(block.id), toolName);
          }
          parts.push({
            functionCall: {
              name: toolName,
              args: block.input && typeof block.input === 'object' ? block.input : {}
            }
          });
        } else if (block.type === 'tool_result') {
          const toolName = toolUseNameById.get(String(block.tool_use_id || '')) || String(block.name || 'tool');
          let resultPayload: any =
            typeof block.content === 'string'
              ? (() => {
                  try {
                    return JSON.parse(block.content);
                  } catch {
                    return { result: block.content };
                  }
                })()
              : block.content;

          if (Array.isArray(resultPayload)) {
            resultPayload = { items: resultPayload };
          } else if (!resultPayload || typeof resultPayload !== 'object') {
            resultPayload = { result: resultPayload ?? '' };
          }

          parts.push({
            functionResponse: {
              name: toolName,
              response: resultPayload
            }
          });
        }
      }
      if (parts.length > 0) {
        contents.push({ role, parts });
      }
    }
  }

  return contents;
}

function convertGeminiResponseToAnthropicShape(geminiJson: any, modelId: string): any {
  const candidate = geminiJson?.candidates?.[0];
  const parts = Array.isArray(candidate?.content?.parts) ? candidate.content.parts : [];
  const contentBlocks: any[] = [];
  let hasToolUse = false;
  let attachedRawParts = false;

  for (let i = 0; i < parts.length; i++) {
    const part = parts[i];
    if (part?.text && typeof part.text === 'string' && !part?.thought) {
      contentBlocks.push({ type: 'text', text: part.text });
    }
    if (part?.functionCall && typeof part.functionCall === 'object') {
      hasToolUse = true;
      const attachRaw = !attachedRawParts;
      attachedRawParts = true;
      contentBlocks.push({
        type: 'tool_use',
        id: `gemini_call_${Date.now()}_${i}`,
        name: String(part.functionCall.name || ''),
        input: part.functionCall.args && typeof part.functionCall.args === 'object' ? part.functionCall.args : {},
        ...(attachRaw ? { _rawGeminiParts: parts } : {})
      });
    }
  }

  if (contentBlocks.length === 0) {
    contentBlocks.push({ type: 'text', text: '' });
  }

  const usageMeta = geminiJson?.usageMetadata;
  const promptTokens = Number(usageMeta?.promptTokenCount || 0);
  const cachedTokens = Number(usageMeta?.cachedContentTokenCount || 0);
  const outputTokens = Number(usageMeta?.candidatesTokenCount || 0);
  if (cachedTokens > 0 && promptTokens > 0) {
    const pct = Math.round((cachedTokens / promptTokens) * 100);
    console.info(`[GeminiCache] model=${modelId} prompt=${promptTokens} cached=${cachedTokens} (${pct}%) out=${outputTokens}`);
  }

  return {
    id: `gemini_${Date.now()}`,
    type: 'message',
    role: 'assistant',
    model: modelId,
    stop_reason: hasToolUse ? 'tool_use' : 'end_turn',
    content: contentBlocks,
    ...(promptTokens > 0
      ? {
          usage: {
            input_tokens: promptTokens,
            cached_input_tokens: cachedTokens,
            output_tokens: outputTokens
          }
        }
      : {})
  };
}

export async function callGeminiSingleShot(
  systemPrompt: string | undefined,
  userContent: string,
  maxTokens: number = 1400,
  options?: { jsonMode?: boolean; responseSchema?: object }
): Promise<any> {
  return callGeminiMessagesWithTools(
    systemPrompt,
    [{ role: 'user', content: userContent }],
    undefined,
    maxTokens,
    options
  );
}

export async function callGeminiMessagesWithTools(
  systemPrompt: string | undefined,
  messages: any[],
  tools?: any[],
  maxTokens: number = 1400,
  options?: {
    jsonMode?: boolean;
    responseSchema?: object;
    signal?: AbortSignal;
    preferredModel?: string;
    thinkingBudget?: number;
    thinkingLevel?: 'minimal' | 'low' | 'medium' | 'high';
    timeoutMs?: number;
  }
): Promise<any> {
  const apiKey = getGeminiApiKey();
  if (!apiKey) {
    throw new Error('GEMINI_API_KEY is not configured');
  }

  const now = Date.now();
  const rawCandidates = options?.preferredModel
    ? [...new Set([options.preferredModel, ...getCandidateGeminiModels()])]
    : getCandidateGeminiModels();
  const filteredCandidates = rawCandidates.filter((m) => {
    const failedAt = missingModelsCache.get(m);
    if (!failedAt) return true;
    if (now - failedAt > MISSING_MODEL_TTL_MS) {
      missingModelsCache.delete(m);
      return true;
    }
    return false;
  });
  const candidateModels = filteredCandidates.length > 0 ? filteredCandidates : rawCandidates;
  const contents = convertAnthropicMessagesToGemini(messages);
  const functionDeclarations = Array.isArray(tools) && tools.length > 0
    ? tools.map((t) => ({
        name: String(t.name || ''),
        description: String(t.description || ''),
        parameters: sanitizeSchemaForGemini(t.input_schema || { type: 'object', properties: {} })
      }))
    : undefined;
  const requestTimeoutMs = Math.max(5_000, Math.min(30_000, options?.timeoutMs ?? 18_000));

  let lastErr: any = null;
  for (const modelId of candidateModels) {
    options?.signal?.throwIfAborted();
    const url = `${GEMINI_BASE_URL}/${encodeURIComponent(modelId)}:generateContent?key=${encodeURIComponent(apiKey)}`;
    const initialThinkingMode = thinkingModeByModel.get(modelId) ?? defaultThinkingModeForModel(modelId);
    const thinkingModesToTry: ThinkingConfigMode[] =
      initialThinkingMode === 'budget'
        ? ['budget', 'level', 'none']
        : initialThinkingMode === 'level'
        ? ['level', 'budget', 'none']
        : ['none'];

    for (const thinkingMode of thinkingModesToTry) {
      options?.signal?.throwIfAborted();
      try {
        const thinkingConfig = buildThinkingConfig(thinkingMode, options);
        const bodyPayload: Record<string, any> = {
          contents,
          generationConfig: {
            maxOutputTokens: maxTokens,
            temperature: 0.3,
            ...(thinkingConfig ? { thinkingConfig } : {}),
            ...(options?.jsonMode ? { responseMimeType: 'application/json' } : {}),
            ...(options?.responseSchema ? { responseSchema: sanitizeSchemaForGemini(options.responseSchema) } : {})
          }
        };

        if (systemPrompt && systemPrompt.trim()) {
          bodyPayload.systemInstruction = {
            parts: [{ text: systemPrompt }]
          };
        }
        if (functionDeclarations && functionDeclarations.length > 0) {
          bodyPayload.tools = [{ functionDeclarations }];
          bodyPayload.toolConfig = {
            functionCallingConfig: {
              mode: 'AUTO'
            }
          };
        }

        const json: any = await retryWithBackoff(
          async () => {
            const resp = await fetch(url, {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              body: JSON.stringify(bodyPayload),
              signal: options?.signal
                ? AbortSignal.any([options.signal, AbortSignal.timeout(requestTimeoutMs)])
                : AbortSignal.timeout(requestTimeoutMs)
            });
            if (!resp.ok) {
              const errText = await resp.text().catch(() => '');
              if (resp.status === 404 || resp.status === 400 || resp.status === 401 || resp.status === 403 || resp.status === 503 || resp.status === 429) {
                return { __nonRetryableError: true, status: resp.status, errText };
              }
              const err: any = new Error(`Gemini HTTP ${resp.status}: ${errText.slice(0, 300)}`);
              err.status = resp.status;
              throw err;
            }
            return resp.json();
          },
          {
            maxAttempts: 1,
            baseDelayMs: 200,
            maxDelayMs: 500,
            shouldRetry: () => false
          }
        );

        if (json?.__nonRetryableError) {
          const errText = String(json.errText || '');
          if (json.status === 400 && thinkingMode !== 'none' && /thinking/i.test(errText)) {
            // Try the next compatible thinkingConfig mode on this same model
            continue;
          }
          if (json.status === 404) {
            missingModelsCache.set(modelId, Date.now());
          }
          const err: any = new Error(`Gemini HTTP ${json.status}: ${errText.slice(0, 300)}`);
          err.status = json.status;
          throw err;
        }

        thinkingModeByModel.set(modelId, thinkingMode);
        cachedWorkingGeminiModel = modelId;
        return convertGeminiResponseToAnthropicShape(json, modelId);
      } catch (err: any) {
        options?.signal?.throwIfAborted();
        lastErr = err;
        if (cachedWorkingGeminiModel === modelId) {
          cachedWorkingGeminiModel = null;
        }
        const status = Number(err?.status || 0);
        if (status === 401 || status === 403) {
          throw err;
        }
        break;
      }
    }
  }

  throw lastErr || new Error('All Gemini models failed');
}
