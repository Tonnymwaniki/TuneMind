const lastCall: Record<string, number> = {};
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

export async function getJson(
  url: string,
  opts: { minGapMs?: number; headers?: Record<string, string>; retries?: number; timeoutMs?: number } = {},
): Promise<any | null> {
  const { minGapMs = 0, headers = {}, retries = 4, timeoutMs = 15_000 } = opts;
  const host = new URL(url).host;
  for (let attempt = 0; attempt <= retries; attempt++) {
    const wait = (lastCall[host] ?? 0) + minGapMs - Date.now();
    if (wait > 0) await sleep(wait);
    lastCall[host] = Date.now();

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const res = await fetch(url, { headers, signal: controller.signal });
      clearTimeout(timer);
      if (res.status === 404) return null;
      if (res.status === 429 || res.status === 503 || res.status >= 500) {
        const retryAfter = Number(res.headers.get('retry-after') || 0);
        const backoff = retryAfter > 0 ? retryAfter * 1000 : 1500 * 2 ** attempt;
        await sleep(backoff);
        continue;
      }
      if (!res.ok) throw new Error(`${res.status} ${url}`);
      return await res.json();
    } catch (err: any) {
      clearTimeout(timer);
      if (attempt === retries) {
        throw err instanceof Error ? err : new Error(String(err));
      }
      await sleep(1500 * 2 ** attempt);
    }
  }
  throw new Error(`Gave up after retries: ${url}`);
}
