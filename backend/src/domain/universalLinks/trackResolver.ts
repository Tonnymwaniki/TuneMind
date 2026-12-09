import crypto from 'node:crypto';

export type MatchState =
  | 'VERIFIED'
  | 'HIGH_CONFIDENCE'
  | 'AMBIGUOUS'
  | 'SEARCH_ONLY'
  | 'UNAVAILABLE'
  | 'NOT_CHECKED';

export type RecordingVersionType =
  | 'studio'
  | 'live'
  | 'remix'
  | 'acoustic'
  | 'remaster'
  | 'cover'
  | 'radio_edit'
  | 'instrumental'
  | 'sped_up'
  | 'slowed';

export type MusicProviderId =
  | 'spotify'
  | 'apple_music'
  | 'youtube_music'
  | 'audiomack'
  | 'boomplay'
  | 'amazon_music'
  | 'deezer'
  | 'soundcloud'
  | 'tidal';

export interface ResolvedProviderLink {
  providerId: MusicProviderId;
  providerName: string;
  matchState: MatchState;
  url: string;
  providerTrackId?: string | null;
  confidence: number;
  verificationMethod: string;
  verifiedAtIso: string;
  isDirectTrackLink: boolean;
  actionLabel: string;
  note?: string;
}

export interface TrackResolutionInput {
  recordingId?: string;
  title: string;
  artist: string;
  album?: string;
  durationMs?: number;
  isrc?: string;
  knownSpotifyTrackId?: string;
  knownYtmVideoId?: string;
  knownDeezerUrl?: string;
  knownAppleMusicUrl?: string;
  skipRemoteLookups?: boolean;
}

export interface ProviderAdapterSpec {
  id: MusicProviderId;
  name: string;
  allowedHosts: string[];
  supportsDirectApiResolution: boolean;
  supportsSearchFallback: boolean;
  requiresAuth: boolean;
  buildSearchUrl: (title: string, artist: string) => string;
}

/**
 * Strict HTTPS destination URL validator per provider.
 * Prevents open redirects, unsafe schemes (javascript:, data:), IP literals, and SSRF.
 */
export function validateProviderUrl(providerId: MusicProviderId, rawUrl: string): string | null {
  const spec = PROVIDER_ADAPTERS.find((p) => p.id === providerId);
  if (!spec) return null;
  try {
    const parsed = new URL(rawUrl.trim());
    if (parsed.protocol !== 'https:') return null;
    if (parsed.username || parsed.password) return null;
    const host = parsed.hostname.toLowerCase();
    if (/^\d+\.\d+\.\d+\.\d+$/.test(host) || host === 'localhost') return null;
    const hostAllowed = spec.allowedHosts.some(
      (allowed) => host === allowed || host.endsWith(`.${allowed}`)
    );
    if (!hostAllowed) return null;
    return parsed.toString();
  } catch {
    return null;
  }
}

export const PROVIDER_ADAPTERS: ProviderAdapterSpec[] = [
  {
    id: 'spotify',
    name: 'Spotify',
    allowedHosts: ['open.spotify.com'],
    supportsDirectApiResolution: false, // OAuth required for search; accepts verified track IDs directly
    supportsSearchFallback: true,
    requiresAuth: true,
    buildSearchUrl: (t, a) => `https://open.spotify.com/search/${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
  {
    id: 'apple_music',
    name: 'Apple Music',
    allowedHosts: ['music.apple.com', 'itunes.apple.com'],
    supportsDirectApiResolution: true, // Official public iTunes Search API
    supportsSearchFallback: true,
    requiresAuth: false,
    buildSearchUrl: (t, a) => `https://music.apple.com/us/search?term=${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
  {
    id: 'youtube_music',
    name: 'YouTube Music',
    allowedHosts: ['music.youtube.com', 'www.youtube.com', 'youtu.be'],
    supportsDirectApiResolution: false, // Accepts verified ytmVideoId directly; otherwise search fallback
    supportsSearchFallback: true,
    requiresAuth: true,
    buildSearchUrl: (t, a) => `https://music.youtube.com/search?q=${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
  {
    id: 'audiomack',
    name: 'Audiomack',
    allowedHosts: ['audiomack.com'],
    supportsDirectApiResolution: false,
    supportsSearchFallback: true,
    requiresAuth: true,
    buildSearchUrl: (t, a) => `https://audiomack.com/search?q=${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
  {
    id: 'boomplay',
    name: 'Boomplay',
    allowedHosts: ['www.boomplay.com', 'boomplay.com'],
    supportsDirectApiResolution: false,
    supportsSearchFallback: true,
    requiresAuth: true,
    buildSearchUrl: (t, a) => `https://www.boomplay.com/search/default/${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
  {
    id: 'deezer',
    name: 'Deezer',
    allowedHosts: ['www.deezer.com', 'deezer.com'],
    supportsDirectApiResolution: true, // Official public Deezer Search API
    supportsSearchFallback: true,
    requiresAuth: false,
    buildSearchUrl: (t, a) => `https://www.deezer.com/search/${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
  {
    id: 'amazon_music',
    name: 'Amazon Music',
    allowedHosts: ['music.amazon.com'],
    supportsDirectApiResolution: false,
    supportsSearchFallback: true,
    requiresAuth: true,
    buildSearchUrl: (t, a) => `https://music.amazon.com/search/${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
  {
    id: 'soundcloud',
    name: 'SoundCloud',
    allowedHosts: ['soundcloud.com'],
    supportsDirectApiResolution: false,
    supportsSearchFallback: true,
    requiresAuth: true,
    buildSearchUrl: (t, a) => `https://soundcloud.com/search?q=${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
  {
    id: 'tidal',
    name: 'Tidal',
    allowedHosts: ['listen.tidal.com', 'tidal.com'],
    supportsDirectApiResolution: false,
    supportsSearchFallback: true,
    requiresAuth: true,
    buildSearchUrl: (t, a) => `https://listen.tidal.com/search?q=${encodeURIComponent(`${t} ${a}`.trim())}`,
  },
];

export function detectRecordingVersion(title: string): RecordingVersionType {
  const s = title.toLowerCase();
  if (/\bsped[\s-]?up\b/.test(s)) return 'sped_up';
  if (/\bslowed\b/.test(s)) return 'slowed';
  if (/\bremix\b/.test(s)) return 'remix';
  if (/\blive\b/.test(s)) return 'live';
  if (/\bacoustic\b/.test(s)) return 'acoustic';
  if (/\binstrumental\b/.test(s)) return 'instrumental';
  if (/\bradio[\s-]?edit\b/.test(s)) return 'radio_edit';
  if (/\bremaster(ed)?\b/.test(s)) return 'remaster';
  if (/\bcover\b/.test(s)) return 'cover';
  return 'studio';
}

export function normalizeText(s: string): string {
  return s
    .toLowerCase()
    .replace(/\((feat\.?|ft\.?|featuring)[^)]*\)/gi, ' ')
    .replace(/\[(feat\.?|ft\.?|featuring)[^\]]*\]/gi, ' ')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function tokenSimilarity(a: string, b: string): number {
  const setA = new Set(normalizeText(a).split(' ').filter(Boolean));
  const setB = new Set(normalizeText(b).split(' ').filter(Boolean));
  if (!setA.size || !setB.size) return 0;
  let inter = 0;
  for (const t of setA) if (setB.has(t)) inter++;
  return inter / (setA.size + setB.size - inter);
}

/**
 * Computes version-aware confidence score [0..1] between a requested recording and a candidate.
 * Prevents silently merging remixes, live versions, covers, sped-up, or slowed edits with studio tracks.
 */
export function scoreCandidateMatch(
  req: { title: string; artist: string; durationMs?: number; isrc?: string },
  cand: { title: string; artist: string; durationMs?: number; isrc?: string }
): { confidence: number; state: MatchState; reason: string } {
  if (req.isrc && cand.isrc && req.isrc.trim().toUpperCase() === cand.isrc.trim().toUpperCase()) {
    return { confidence: 0.99, state: 'VERIFIED', reason: 'Exact ISRC match' };
  }

  const reqVer = detectRecordingVersion(req.title);
  const candVer = detectRecordingVersion(cand.title);
  if (reqVer !== candVer) {
    return {
      confidence: 0.25,
      state: 'AMBIGUOUS',
      reason: `Version mismatch (${reqVer} vs ${candVer})`,
    };
  }

  const titleSim = tokenSimilarity(req.title, cand.title);
  const artistSim = tokenSimilarity(req.artist, cand.artist);
  let score = titleSim * 0.55 + artistSim * 0.45;

  if (req.durationMs && req.durationMs > 15_000 && cand.durationMs && cand.durationMs > 15_000) {
    const diffMs = Math.abs(req.durationMs - cand.durationMs);
    if (diffMs <= 4_000) score = Math.min(1, score + 0.08);
    else if (diffMs > 25_000) score = Math.max(0, score - 0.35);
  }

  const rounded = Math.round(score * 100) / 100;
  if (rounded >= 0.90) return { confidence: rounded, state: 'VERIFIED', reason: 'Strong title, artist, version & duration match' };
  if (rounded >= 0.78) return { confidence: rounded, state: 'HIGH_CONFIDENCE', reason: 'High title, artist & version match' };
  return { confidence: rounded, state: 'AMBIGUOUS', reason: 'Below direct-link confidence threshold' };
}

export function buildCanonicalRecordingId(title: string, artist: string): string {
  const ver = detectRecordingVersion(title);
  const key = `${normalizeText(title)}|${normalizeText(artist)}|${ver}`;
  const hash = crypto.createHash('sha256').update(key).digest('hex').slice(0, 24);
  return `tm_recording_${hash}`;
}

async function resolveAppleMusicDirect(input: TrackResolutionInput): Promise<ResolvedProviderLink | null> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 3500);
  try {
    const term = encodeURIComponent(`${input.title} ${input.artist}`.trim());
    const res = await fetch(`https://itunes.apple.com/search?term=${term}&entity=song&limit=5`, {
      signal: controller.signal,
    });
    if (!res.ok) return null;
    const json = (await res.json()) as { results?: Array<Record<string, any>> };
    const candidates = json.results ?? [];
    let best: { item: Record<string, any>; evalRes: ReturnType<typeof scoreCandidateMatch> } | null = null;
    for (const item of candidates) {
      const evalRes = scoreCandidateMatch(input, {
        title: String(item.trackName || ''),
        artist: String(item.artistName || ''),
        durationMs: Number(item.trackTimeMillis || 0) || undefined,
      });
      if (!best || evalRes.confidence > best.evalRes.confidence) {
        best = { item, evalRes };
      }
    }
    if (!best || (best.evalRes.state !== 'VERIFIED' && best.evalRes.state !== 'HIGH_CONFIDENCE')) {
      return null;
    }
    const validUrl = validateProviderUrl('apple_music', String(best.item.trackViewUrl || ''));
    if (!validUrl) return null;
    return {
      providerId: 'apple_music',
      providerName: 'Apple Music',
      matchState: best.evalRes.state,
      url: validUrl,
      providerTrackId: best.item.trackId ? String(best.item.trackId) : null,
      confidence: best.evalRes.confidence,
      verificationMethod: 'itunes_search_api',
      verifiedAtIso: new Date().toISOString(),
      isDirectTrackLink: true,
      actionLabel: 'Open in Apple Music',
    };
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

async function resolveDeezerDirect(input: TrackResolutionInput): Promise<ResolvedProviderLink | null> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 3500);
  try {
    const q = encodeURIComponent(`${input.title} ${input.artist}`.trim());
    const res = await fetch(`https://api.deezer.com/search?q=${q}&limit=5`, {
      signal: controller.signal,
    });
    if (!res.ok) return null;
    const json = (await res.json()) as { data?: Array<Record<string, any>> };
    const candidates = json.data ?? [];
    let best: { item: Record<string, any>; evalRes: ReturnType<typeof scoreCandidateMatch> } | null = null;
    for (const item of candidates) {
      const evalRes = scoreCandidateMatch(input, {
        title: String(item.title || ''),
        artist: String(item.artist?.name || ''),
        durationMs: item.duration ? Number(item.duration) * 1000 : undefined,
      });
      if (!best || evalRes.confidence > best.evalRes.confidence) {
        best = { item, evalRes };
      }
    }
    if (!best || (best.evalRes.state !== 'VERIFIED' && best.evalRes.state !== 'HIGH_CONFIDENCE')) {
      return null;
    }
    const validUrl = validateProviderUrl('deezer', String(best.item.link || ''));
    if (!validUrl) return null;
    return {
      providerId: 'deezer',
      providerName: 'Deezer',
      matchState: best.evalRes.state,
      url: validUrl,
      providerTrackId: best.item.id ? String(best.item.id) : null,
      confidence: best.evalRes.confidence,
      verificationMethod: 'deezer_public_api',
      verifiedAtIso: new Date().toISOString(),
      isDirectTrackLink: true,
      actionLabel: 'Open in Deezer',
    };
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Resolves a recording across all 9 supported platforms.
 * Never fabricates track IDs; clearly labels unresolved platforms as SEARCH_ONLY.
 */
export async function resolveUniversalProviderLinks(
  input: TrackResolutionInput
): Promise<ResolvedProviderLink[]> {
  const nowIso = new Date().toISOString();
  const resolved = new Map<MusicProviderId, ResolvedProviderLink>();

  // 1. Reuse already-verified platform IDs/URLs if supplied and domain-validated
  if (input.knownSpotifyTrackId && /^[A-Za-z0-9]{22}$/.test(input.knownSpotifyTrackId.trim())) {
    const spUrl = validateProviderUrl('spotify', `https://open.spotify.com/track/${input.knownSpotifyTrackId.trim()}`);
    if (spUrl) {
      resolved.set('spotify', {
        providerId: 'spotify',
        providerName: 'Spotify',
        matchState: 'VERIFIED',
        url: spUrl,
        providerTrackId: input.knownSpotifyTrackId.trim(),
        confidence: 0.99,
        verificationMethod: 'verified_recording_reference',
        verifiedAtIso: nowIso,
        isDirectTrackLink: true,
        actionLabel: 'Open in Spotify',
      });
    }
  }

  if (input.knownYtmVideoId && /^[A-Za-z0-9_-]{11}$/.test(input.knownYtmVideoId.trim())) {
    const ytmUrl = validateProviderUrl('youtube_music', `https://music.youtube.com/watch?v=${input.knownYtmVideoId.trim()}`);
    if (ytmUrl) {
      resolved.set('youtube_music', {
        providerId: 'youtube_music',
        providerName: 'YouTube Music',
        matchState: 'VERIFIED',
        url: ytmUrl,
        providerTrackId: input.knownYtmVideoId.trim(),
        confidence: 0.96,
        verificationMethod: 'verified_recording_reference',
        verifiedAtIso: nowIso,
        isDirectTrackLink: true,
        actionLabel: 'Open in YouTube Music',
      });
    }
  }

  if (input.knownDeezerUrl) {
    const dzUrl = validateProviderUrl('deezer', input.knownDeezerUrl);
    if (dzUrl) {
      resolved.set('deezer', {
        providerId: 'deezer',
        providerName: 'Deezer',
        matchState: 'VERIFIED',
        url: dzUrl,
        confidence: 0.95,
        verificationMethod: 'verified_recording_reference',
        verifiedAtIso: nowIso,
        isDirectTrackLink: true,
        actionLabel: 'Open in Deezer',
      });
    }
  }

  if (input.knownAppleMusicUrl) {
    const amUrl = validateProviderUrl('apple_music', input.knownAppleMusicUrl);
    if (amUrl) {
      resolved.set('apple_music', {
        providerId: 'apple_music',
        providerName: 'Apple Music',
        matchState: 'VERIFIED',
        url: amUrl,
        confidence: 0.95,
        verificationMethod: 'verified_recording_reference',
        verifiedAtIso: nowIso,
        isDirectTrackLink: true,
        actionLabel: 'Open in Apple Music',
      });
    }
  }

  // 2. Run legitimate, free public API adapters in parallel (unless skipped in offline/unit tests)
  if (!input.skipRemoteLookups) {
    const lookups: Array<Promise<ResolvedProviderLink | null>> = [];
    if (!resolved.has('apple_music')) lookups.push(resolveAppleMusicDirect(input));
    if (!resolved.has('deezer')) lookups.push(resolveDeezerDirect(input));
    const results = await Promise.all(lookups);
    for (const r of results) {
      if (r) resolved.set(r.providerId, r);
    }
  }

  // 3. Fill remaining supported platforms honestly as SEARCH_ONLY (never misrepresented as verified)
  const output: ResolvedProviderLink[] = [];
  for (const adapter of PROVIDER_ADAPTERS) {
    const existing = resolved.get(adapter.id);
    if (existing) {
      output.push(existing);
    } else if (adapter.supportsSearchFallback) {
      const searchUrl = validateProviderUrl(adapter.id, adapter.buildSearchUrl(input.title, input.artist));
      if (searchUrl) {
        output.push({
          providerId: adapter.id,
          providerName: adapter.name,
          matchState: 'SEARCH_ONLY',
          url: searchUrl,
          providerTrackId: null,
          confidence: 0,
          verificationMethod: 'official_search_fallback',
          verifiedAtIso: nowIso,
          isDirectTrackLink: false,
          actionLabel: `Search on ${adapter.name}`,
          note: `Search for this song on ${adapter.name}`,
        });
      }
    }
  }

  return output;
}
