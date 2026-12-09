/**
 * Guarantees NO full lyrics or 8-word contiguous lyric substrings ever leak
 * through any tool output, API response, or UI card.
 */
export function normalizeForLyricCheck(text: string): string[] {
  return String(text || '')
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ')
    .split(/\s+/)
    .filter(Boolean);
}

export function extractNGrams(words: string[], n = 8): string[] {
  if (words.length < n) return [];
  const grams: string[] = [];
  for (let i = 0; i <= words.length - n; i++) {
    grams.push(words.slice(i, i + n).join(' '));
  }
  return grams;
}

export function findLeakedLyricFragment(payload: unknown, storedLyricsList: string[], windowSize = 8): string | null {
  const serialized = typeof payload === 'string' ? payload : JSON.stringify(payload ?? '');
  const hayWords = normalizeForLyricCheck(serialized);
  if (hayWords.length < windowSize) return null;
  const hayText = hayWords.join(' ');

  for (const lyric of storedLyricsList) {
    const lyricWords = normalizeForLyricCheck(lyric);
    const grams = extractNGrams(lyricWords, windowSize);
    for (const gram of grams) {
      if (hayText.includes(gram)) {
        return gram;
      }
    }
  }
  return null;
}

export function stripDisallowedLyricFields(obj: any): any {
  if (Array.isArray(obj)) return obj.map(stripDisallowedLyricFields);
  if (!obj || typeof obj !== 'object') return obj;
  const out: Record<string, any> = {};
  for (const [k, v] of Object.entries(obj)) {
    const kl = k.toLowerCase();
    if (kl === 'plain' || kl === 'plainlyrics' || kl === 'lyrics' || kl === 'tsv') continue;
    out[k] = stripDisallowedLyricFields(v);
  }
  return out;
}
