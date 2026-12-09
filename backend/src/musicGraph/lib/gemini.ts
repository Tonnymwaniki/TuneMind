import { GoogleGenAI } from '@google/genai';
import { getGraphEnv } from './env';

let cachedClient: GoogleGenAI | null = null;
let cachedKey = '';

export function getGenAiClient(): GoogleGenAI {
  const env = getGraphEnv();
  if (!env.GEMINI_API_KEY) {
    throw new Error('GEMINI_API_KEY is required for Music Graph AI operations.');
  }
  if (!cachedClient || cachedKey !== env.GEMINI_API_KEY) {
    cachedClient = new GoogleGenAI({ apiKey: env.GEMINI_API_KEY });
    cachedKey = env.GEMINI_API_KEY;
  }
  return cachedClient;
}

function parseRetryDelayMs(msg: string): number | null {
  const match = msg.match(/retry in\s+(\d+(?:\.\d+)?)s|"retryDelay"\s*:\s*"(\d+)s"/i);
  if (!match) return null;
  const secs = Number(match[1] ?? match[2]);
  return Number.isFinite(secs) && secs > 0 ? Math.min(secs * 1000 + 1000, 65_000) : null;
}

async function callWithGeminiRetry<T>(fn: (attempt: number) => Promise<T>, maxAttempts = 5): Promise<T> {
  let lastErr: unknown;
  for (let attempt = 0; attempt < maxAttempts; attempt++) {
    try {
      return await fn(attempt);
    } catch (err: any) {
      lastErr = err;
      const msg = String(err?.message || err);
      const transient = err?.status === 503 || err?.status === 429 || /503|429|UNAVAILABLE|RESOURCE_EXHAUSTED/i.test(msg);
      if (!transient || attempt === maxAttempts - 1) throw err;
      const hintedMs = parseRetryDelayMs(msg);
      await new Promise((r) => setTimeout(r, hintedMs ?? 2500 * 2 ** attempt));
    }
  }
  throw lastErr;
}

export async function generateWithFallback(
  params: { contents: any; config?: any },
  preferredModel?: string,
) {
  const env = getGraphEnv();
  const ai = getGenAiClient();
  const models = [preferredModel || env.GEMINI_MODEL, 'gemini-3.5-flash', 'gemini-3.5-flash-lite']
    .filter((v, i, a) => Boolean(v) && a.indexOf(v) === i);

  return callWithGeminiRetry((attempt) => {
    const model = models[Math.min(attempt, models.length - 1)];
    return ai.models.generateContent({ model, contents: params.contents, config: params.config });
  });
}

export function normalizeVector(v: number[]): number[] {
  const norm = Math.sqrt(v.reduce((sum, x) => sum + x * x, 0)) || 1;
  return v.map((x) => x / norm);
}

// Truncated embeddings must be re-normalized. Same function for docs and queries.
export async function embed(
  texts: string[],
  task: 'RETRIEVAL_DOCUMENT' | 'RETRIEVAL_QUERY',
): Promise<number[][]> {
  if (!texts.length) return [];
  const env = getGraphEnv();
  const ai = getGenAiClient();
  const res = await callWithGeminiRetry(() =>
    ai.models.embedContent({
      model: env.GEMINI_EMBED_MODEL,
      contents: texts,
      config: {
        taskType: task,
        outputDimensionality: env.EMBED_DIM,
      },
    }),
  );
  return (res.embeddings ?? []).map((e) => normalizeVector(e.values ?? []));
}
