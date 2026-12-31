import { Router, Request, Response } from 'express';
import { resolveCanonicalTrackIdentity } from '../../domain/identity/trackIdentity';
import { normalizeCacheKey, TtlCache } from '../../lib/ttlCache';
import { retryWithBackoff } from '../../utils/retryWithBackoff';
import { isSafeExternalHttpUrl } from '../../utils/ssrfGuard';

const router = Router();

// Bounded public caches (non-personal catalog/chart/artist data only) with stampede protection
const openChartsCache = new TtlCache<{ chartName: string; country: string; entries: OpenMusicChartEntry[] }>(
  'open-charts',
  20 * 60 * 1000, // 20 min
  150
);
const artistSearchCache = new TtlCache<Array<{ id: string; name: string; imageUrl: string | null; albumsCount: number; fansCount: number }>>(
  'artist-search',
  30 * 60 * 1000, // 30 min
  600
);
const artistRadarCache = new TtlCache<{
  artist: string;
  artistImageUrl: string | null;
  latestTitle: string;
  releaseDate: string;
  recordType: string;
  coverUrl: string | null;
  link: string | null;
  isRecentDrop: boolean;
  daysAgo: number;
} | null>(
  'artist-radar',
  45 * 60 * 1000, // 45 min
  500
);

export interface UniversalTrackProfile {
  trackId: string;
  trackKey: string;
  cleanTitle: string;
  cleanArtist: string;
  albumName: string | null;
  releaseDate: string | null;
  albumArtUrl: string | null;
  artistImageUrl: string | null;
  genres: string[];
  popularity: number;
  previewUrl: string | null;
  audiusTrackId: string | null;
  audiusStreamUrl: string | null;
  ytmVideoId: string | null;
  deezerUrl: string | null;
  spotifyUri: string | null;
  spotifyUrl: string | null;
  source: 'itunes' | 'audius' | 'lastfm' | 'mixed';
  resolvedAtMs: number;
}

export interface OpenCatalogTrackHit {
  trackId: string;
  title: string;
  artist: string;
  album: string;
  genre: string;
  popularity: number;
  explicit: boolean;
  durationMs: number;
  previewUrl: string | null;
  audiusStreamUrl: string | null;
  ytmVideoId: string | null;
  deezerUrl: string | null;
  itunesUrl?: string | null;
  spotifyUri?: string | null;
  spotifyUrl?: string | null;
  albumArtUrl: string | null;
  artistImageUrl: string | null;
  source: string;
}

export interface OpenCatalogSearchResult {
  search_type: string;
  tracks: OpenCatalogTrackHit[];
  artists?: Array<{ id: string; name: string; genres: string[]; popularity: number; imageUrl: string | null }>;
  albums?: Array<{ id: string; name: string; artist: string; release_date: string; albumArtUrl: string | null }>;
}

interface CachedEntry<T> {
  value: T;
  expiresAtMs: number;
}

const TRACK_CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const YTM_CACHE_TTL_MS = 14 * 24 * 60 * 60 * 1000;
const CATALOG_CACHE_TTL_MS = 5 * 60 * 1000;
const NEGATIVE_CACHE_TTL_MS = 20 * 60 * 1000;
const AUDIUS_HOST_TTL_MS = 30 * 60 * 1000;

const trackProfileCache = new Map<string, CachedEntry<UniversalTrackProfile | null>>();
const ytmVideoCache = new Map<string, CachedEntry<string | null>>();
const songlinkSpotifyCache = new Map<
  string,
  CachedEntry<{ spotifyUri: string | null; spotifyUrl: string | null; ytmVideoId: string | null; destinations: string[] }>
>();
const catalogSearchCache = new Map<string, CachedEntry<OpenCatalogSearchResult>>();
const lyricsSearchCache = new Map<string, CachedEntry<LrcLibSearchHit[]>>();
const musicBrainzCache = new Map<string, CachedEntry<MusicBrainzHit[]>>();
const lastFmTagsCache = new Map<string, CachedEntry<string[]>>();
let cachedAudiusHost: CachedEntry<string | null> | null = null;

export interface LrcLibSearchHit {
  trackName: string;
  artistName: string;
  albumName: string;
  durationSec: number;
  snippet: string;
}

export interface MusicBrainzHit {
  mbid: string;
  title: string;
  artist: string;
  album: string;
  durationMs: number;
  isrc: string | null;
}

export interface GlobalSongDetectiveHit {
  catalogUrls?: string[];
  trackId: string;
  title: string;
  artist: string;
  album: string;
  genre: string;
  durationMs: number;
  albumArtUrl: string | null;
  previewUrl: string | null;
  audiusStreamUrl: string | null;
  ytmVideoId: string | null;
  spotifyUri: string | null;
  spotifyUrl: string | null;
  isrc: string | null;
  lyricSnippet: string | null;
  matchSource: 'lyrics_lrclib' | 'musicbrainz' | 'open_catalog' | 'hybrid';
}

function trimMapIfNeeded<K, V>(map: Map<K, V>, maxSize: number): void {
  if (map.size <= maxSize) return;
  const excess = map.size - maxSize;
  let removed = 0;
  for (const key of map.keys()) {
    map.delete(key);
    removed++;
    if (removed >= excess) break;
  }
}

function getYoutubeApiKey(): string {
  return (process.env.YOUTUBE_API_KEY || '').trim();
}

function getLastFmApiKey(): string {
  return (process.env.LASTFM_API_KEY || '').trim();
}

export function cleanTrackAndArtistMetadata(rawTitle: string, rawArtist: string): {
  cleanTitle: string;
  cleanArtist: string;
} {
  let title = (rawTitle || '')
    .replace(/\.(mp3|m4a|flac|wav|ogg|aac|opus)$/i, '')
    .replace(/\((?:official\s*(?:music\s*)?video|official\s*audio|lyric\s*video|lyrics|visualizer|hd|4k|hq|live|clean|explicit)\)/gi, ' ')
    .replace(/\[(?:official\s*(?:music\s*)?video|official\s*audio|lyric\s*video|lyrics|visualizer|hd|4k|hq|live|clean|explicit)\]/gi, ' ')
    .replace(/\s+/g, ' ')
    .trim();

  let artist = (rawArtist || '')
    .replace(/\s*-\s*Topic$/i, '')
    .replace(/\s*VEVO$/i, '')
    .replace(/\s+/g, ' ')
    .trim();

  const lowerArtist = artist.toLowerCase();
  const isGenericArtist =
    !artist ||
    lowerArtist === 'unknown' ||
    lowerArtist === 'unknown artist' ||
    lowerArtist === '<unknown>' ||
    lowerArtist === 'youtube' ||
    lowerArtist === 'youtube music' ||
    lowerArtist === 'music player';

  if (isGenericArtist && title.includes(' - ')) {
    const parts = title.split(' - ');
    if (parts.length >= 2 && parts[0].trim().length >= 2) {
      artist = parts[0].trim();
      title = parts.slice(1).join(' - ').trim();
    }
  } else if (!isGenericArtist && title.toLowerCase().startsWith(`${lowerArtist} - `)) {
    title = title.substring(artist.length + 3).trim();
  }

  const primaryArtist =
    artist.split(/\s+(?:feat\.?|ft\.?|featuring|with|x)\s+|[,;&]/i)[0]?.trim() || artist;

  const cleanTitle = title
    .replace(/\s*[\(\[]\s*(?:feat\.?|ft\.?|featuring)\s+[^\)\]]+[\)\]]/gi, '')
    .replace(/\s+/g, ' ')
    .trim();

  return {
    cleanTitle: cleanTitle || title || rawTitle.trim(),
    cleanArtist: isGenericArtist ? '' : primaryArtist
  };
}

function normalizeForMatch(raw: string): string {
  return (raw || '')
    .toLowerCase()
    .replace(/\([^)]*\)|\[[^\]]*\]/g, ' ')
    .replace(/[^a-z0-9]+/g, ' ')
    .trim();
}

function buildCanonicalKey(title: string, artist: string): string {
  return `${normalizeForMatch(title)}|${normalizeForMatch(artist)}`;
}

export function isStrictTitleArtistMatch(
  expectedTitle: string,
  expectedArtist: string,
  candidateTitle: string,
  candidateArtist: string
): boolean {
  const normExpTitle = normalizeForMatch(expectedTitle);
  const normCandTitle = normalizeForMatch(candidateTitle);
  if (!normExpTitle || !normCandTitle) return false;

  // Reject alternate-version mismatches (remix, cover, karaoke, sped up, slowed, instrumental) unless expected asked for them
  const versionTags = ['remix', 'karaoke', 'tribute', 'cover', 'instrumental', 'acapella', 'sped up', 'slowed'];
  const expLower = (expectedTitle || '').toLowerCase();
  const candLower = (candidateTitle || '').toLowerCase();
  for (const tag of versionTags) {
    if (candLower.includes(tag) && !expLower.includes(tag)) {
      return false;
    }
  }

  const titleMatched =
    normCandTitle === normExpTitle ||
    (normExpTitle.length >= 5 && (normCandTitle.includes(normExpTitle) || normExpTitle.includes(normCandTitle)));

  const expTitleWords = new Set(normExpTitle.split(/\s+/).filter(w => w.length >= 2));
  const candTitleWords = new Set(normCandTitle.split(/\s+/).filter(w => w.length >= 2));
  let overlap = 0;
  expTitleWords.forEach(w => {
    if (candTitleWords.has(w)) overlap++;
  });
  const wordRatio = expTitleWords.size > 0 && candTitleWords.size > 0
    ? overlap / Math.max(expTitleWords.size, candTitleWords.size)
    : 0;

  if (!titleMatched && wordRatio < 0.72) return false;

  const expPrimaryArtist = (expectedArtist || '')
    .split(/\s*(?:,|&|feat\.?|ft\.?|featuring|with|\bx\b)\s*/i)[0] || '';
  const normExpArtist = normalizeForMatch(expPrimaryArtist || expectedArtist);
  const normFullExpArtist = normalizeForMatch(expectedArtist);
  const normCandArtist = normalizeForMatch(candidateArtist);

  if (!normExpArtist) return titleMatched || wordRatio >= 0.8;
  if (!normCandArtist) return false;

  if (
    normCandArtist === normExpArtist ||
    normCandArtist === normFullExpArtist ||
    (normExpArtist.length >= 3 && (normCandArtist.includes(normExpArtist) || normExpArtist.includes(normCandArtist)))
  ) {
    return true;
  }

  const expArtistWords = new Set(normExpArtist.split(/\s+/).filter(w => w.length >= 2));
  const candArtistWords = new Set(normCandArtist.split(/\s+/).filter(w => w.length >= 2));
  if (expArtistWords.size === 0 || candArtistWords.size === 0) return false;
  let artistHits = 0;
  expArtistWords.forEach(w => {
    if (candArtistWords.has(w)) artistHits++;
  });
  return artistHits / Math.max(expArtistWords.size, candArtistWords.size) >= 0.75;
}

let songlinkBlockedUntil = 0;
async function fetchJsonWithTimeout(url: string, timeoutMs = 4000, headers?: Record<string, string>): Promise<any | null> {
  if (!isSafeExternalHttpUrl(url)) {
    return null;
  }
  try {
    return await retryWithBackoff(
      async () => {
        const resp = await fetch(url, {
          headers: { Accept: 'application/json', ...(headers || {}) },
          signal: AbortSignal.timeout(timeoutMs)
        });
        if (resp.status === 401 && url.startsWith('https://api.song.link/')) {
          songlinkBlockedUntil = Date.now() + 60 * 60 * 1000;
        }
        if (resp.status === 429 || resp.status >= 500) {
          const err: any = new Error(`HTTP ${resp.status}`);
          err.status = resp.status;
          throw err;
        }
        if (!resp.ok) return null;
        return await resp.json();
      },
      { maxAttempts: 2, baseDelayMs: 200, maxDelayMs: 1_500 }
    );
  } catch {
    return null;
  }
}

async function resolveAudiusHost(): Promise<string | null> {
  const now = Date.now();
  if (cachedAudiusHost && cachedAudiusHost.expiresAtMs > now) {
    return cachedAudiusHost.value;
  }
  const data = await fetchJsonWithTimeout('https://api.audius.co', 3000);
  const list: unknown[] = Array.isArray(data?.data) ? data.data : [];
  const host = typeof list[0] === 'string' && list[0].startsWith('http') ? list[0].replace(/\/+$/, '') : null;
  cachedAudiusHost = { value: host, expiresAtMs: now + AUDIUS_HOST_TTL_MS };
  return host;
}

async function searchDeezerTracks(
  query: string,
  limit = 10,
  excludeExplicit = false,
  distinguishVersions = false
): Promise<OpenCatalogTrackHit[]> {
  if (!query.trim()) return [];
  const boundedLimit = Math.min(20, Math.max(1, limit));
  const data = await fetchJsonWithTimeout(
    `https://api.deezer.com/search?q=${encodeURIComponent(query)}&limit=${boundedLimit}`,
    4500
  );
  const rows: any[] = Array.isArray(data?.data) ? data.data : [];
  return rows
    .filter(item => {
      if (!item || !item.title) return false;
      const isExp = Boolean(item.explicit_lyrics);
      return !excludeExplicit || !isExp;
    })
    .map(item => {
      const title = String((distinguishVersions && item.title) || item.title_short || item.title || '').trim();
      const artist = String(item.artist?.name || 'Unknown Artist').trim();
      const art =
        typeof item.album?.cover_xl === 'string'
          ? item.album.cover_xl
          : typeof item.album?.cover_big === 'string'
          ? item.album.cover_big
          : typeof item.album?.cover_medium === 'string'
          ? item.album.cover_medium
          : null;
      const artistImg =
        typeof item.artist?.picture_medium === 'string' ? item.artist.picture_medium : null;
      const canonical = resolveCanonicalTrackIdentity({
        trackId: item.id ? `deezer:${item.id}` : undefined,
        title,
        artist
      });
      return {
        trackId: canonical.trackId,
        title,
        artist,
        album: String(item.album?.title || '').trim(),
        genre: '',
        popularity: Math.min(95, Math.max(50, Math.round(Number(item.rank || 300_000) / 10_000))),
        explicit: Boolean(item.explicit_lyrics),
        durationMs: Number(item.duration || 0) * 1000,
        previewUrl: typeof item.preview === 'string' && item.preview.startsWith('http') ? item.preview : null,
        audiusStreamUrl: null,
        ytmVideoId: null,
        deezerUrl: typeof item.link === 'string' && item.link.startsWith('http') ? item.link : null,
        itunesUrl: null,
        albumArtUrl: art,
        artistImageUrl: artistImg,
        source: 'deezer'
      };
    });
}

async function searchItunesTracks(
  query: string,
  limit = 10,
  excludeExplicit = false,
  country = 'us'
): Promise<OpenCatalogTrackHit[]> {
  if (!query.trim()) return [];
  const boundedLimit = Math.min(20, Math.max(1, limit));
  const data = await fetchJsonWithTimeout(
    `https://itunes.apple.com/search?term=${encodeURIComponent(query)}&media=music&entity=song&country=${encodeURIComponent(country)}&limit=${boundedLimit}`,
    4000
  );
  const rows: any[] = Array.isArray(data?.results) ? data.results : [];
  return rows
    .filter(item => {
      if (!item || !item.trackName) return false;
      const isExp = String(item.trackExplicitness || '').toLowerCase() === 'explicit';
      return !excludeExplicit || !isExp;
    })
    .map(item => {
      const title = String(item.trackName || '').trim();
      const artist = String(item.artistName || 'Unknown Artist').trim();
      const highResArt =
        typeof item.artworkUrl100 === 'string' ? item.artworkUrl100.replace('100x100bb', '600x600bb') : null;
      const canonical = resolveCanonicalTrackIdentity({
        trackId: item.trackId ? `itunes:${item.trackId}` : undefined,
        title,
        artist
      });
      return {
        trackId: canonical.trackId,
        title,
        artist,
        album: String(item.collectionName || '').trim(),
        genre: String(item.primaryGenreName || '').trim(),
        popularity: 62,
        explicit: String(item.trackExplicitness || '').toLowerCase() === 'explicit',
        durationMs: Number(item.trackTimeMillis || 0),
        previewUrl: typeof item.previewUrl === 'string' && item.previewUrl.startsWith('http') ? item.previewUrl : null,
        audiusStreamUrl: null,
        ytmVideoId: null,
        deezerUrl: null,
        itunesUrl: typeof item.trackViewUrl === 'string' && item.trackViewUrl.startsWith('http') ? item.trackViewUrl : null,
        albumArtUrl: highResArt,
        artistImageUrl: null,
        source: 'itunes'
      };
    });
}

async function searchItunesMultiRegionTracks(
  query: string,
  limit = 10,
  excludeExplicit = false
): Promise<OpenCatalogTrackHit[]> {
  const [usHits, zaHits] = await Promise.all([
    searchItunesTracks(query, limit, excludeExplicit, 'us'),
    searchItunesTracks(query, Math.min(8, limit), excludeExplicit, 'za')
  ]);
  return [...usHits, ...zaHits];
}

function scoreCatalogMatchRelevance(
  hit: { title: string; artist: string },
  query: string,
  artistHint?: string
): number {
  const normQ = query.toLowerCase().trim();
  const normT = hit.title.toLowerCase().trim();
  const normA = hit.artist.toLowerCase().trim();
  const hay = `${normT} ${normA}`;
  const tokens = normQ.split(/\s+/).filter(w => w.length >= 2);
  let score = 0;
  if (normT && normQ.includes(normT)) score += 60;
  if (normA && normQ.includes(normA)) score += 50;
  if (artistHint && normA.includes(artistHint.toLowerCase())) score += 45;
  for (const tok of tokens) {
    if (normT.includes(tok)) score += 18;
    else if (hay.includes(tok)) score += 10;
  }
  return score;
}

async function searchAudiusTracks(
  query: string,
  limit = 6
): Promise<Array<OpenCatalogTrackHit & { audiusTrackId: string }>> {
  if (!query.trim()) return [];
  const host = await resolveAudiusHost();
  if (!host) return [];
  const data = await fetchJsonWithTimeout(
    `${host}/v1/tracks/search?query=${encodeURIComponent(query)}&limit=${Math.min(12, Math.max(1, limit))}&app_name=TuneMind`,
    3500
  );
  const rows: any[] = Array.isArray(data?.data) ? data.data : [];
  return rows
    .filter(item => item && item.id && item.title)
    .map(item => {
      const title = String(item.title || '').trim();
      const artist = String(item.user?.name || 'Independent Artist').trim();
      const audiusTrackId = String(item.id);
      const streamUrl = `${host}/v1/tracks/${encodeURIComponent(audiusTrackId)}/stream?app_name=TuneMind`;
      const canonical = resolveCanonicalTrackIdentity({
        trackId: `audius:${audiusTrackId}`,
        title,
        artist
      });
      return {
        trackId: canonical.trackId,
        audiusTrackId,
        title,
        artist,
        album: '',
        genre: String(item.genre || '').trim(),
        popularity: Math.min(90, Math.max(40, Math.round(Number(item.play_count || 1000) / 500))),
        explicit: false,
        durationMs: Number(item.duration || 0) * 1000,
        previewUrl: null,
        audiusStreamUrl: streamUrl,
        ytmVideoId: null,
        deezerUrl: null,
        albumArtUrl: item.artwork?.['480x480'] || item.artwork?.['150x150'] || null,
        artistImageUrl: item.user?.profile_picture?.['480x480'] || item.user?.profile_picture?.['150x150'] || null,
        source: 'audius'
      };
    });
}

async function fetchLastFmArtistTags(artistName: string): Promise<string[]> {
  const apiKey = getLastFmApiKey();
  const clean = artistName.trim();
  if (!apiKey || !clean) return [];

  const cacheKey = clean.toLowerCase();
  const now = Date.now();
  const cached = lastFmTagsCache.get(cacheKey);
  if (cached && cached.expiresAtMs > now) return cached.value;

  const data = await fetchJsonWithTimeout(
    `https://ws.audioscrobbler.com/2.0/?method=artist.gettoptags&artist=${encodeURIComponent(clean)}&api_key=${encodeURIComponent(apiKey)}&format=json`,
    3000
  );
  const rawTags: any[] = Array.isArray(data?.toptags?.tag) ? data.toptags.tag : [];
  const tags = rawTags
    .map(t => String(t?.name || '').trim())
    .filter(t => t.length >= 2 && t.length <= 32 && !/seen live|favorites|my favorite/i.test(t))
    .slice(0, 4);

  lastFmTagsCache.set(cacheKey, { value: tags, expiresAtMs: now + YTM_CACHE_TTL_MS });
  trimMapIfNeeded(lastFmTagsCache, 1000);
  return tags;
}

export function extractYouTubeVideoIdFromUrl(rawUrl: string | null | undefined): string | null {
  const clean = String(rawUrl || '').trim();
  if (!clean) return null;
  const watchMatch = /[?&]v=([A-Za-z0-9_-]{11})/i.exec(clean);
  if (watchMatch) return watchMatch[1];
  const shortMatch = /youtu\.be\/([A-Za-z0-9_-]{11})/i.exec(clean);
  if (shortMatch) return shortMatch[1];
  const embedMatch = /\/(?:embed|shorts)\/([A-Za-z0-9_-]{11})/i.exec(clean);
  if (embedMatch) return embedMatch[1];
  return null;
}

export async function resolveYouTubeMusicVideoId(rawTitle: string, rawArtist: string): Promise<string | null> {
  const apiKey = getYoutubeApiKey();
  if (!apiKey) return null;

  const { cleanTitle, cleanArtist } = cleanTrackAndArtistMetadata(rawTitle, rawArtist);
  if (!cleanTitle) return null;

  const key = buildCanonicalKey(cleanTitle, cleanArtist);
  const now = Date.now();
  const cached = ytmVideoCache.get(key);
  if (cached && cached.expiresAtMs > now) {
    return cached.value;
  }

  const query = cleanArtist ? `${cleanTitle} ${cleanArtist} official audio` : `${cleanTitle} official audio`;
  const data = await fetchJsonWithTimeout(
    `https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoEmbeddable=true&videoCategoryId=10&maxResults=3&q=${encodeURIComponent(query)}&key=${encodeURIComponent(apiKey)}`,
    3500
  );

  const items: any[] = Array.isArray(data?.items) ? data.items : [];
  const best = items.find(it => it?.id?.videoId) || null;
  const videoId: string | null = best?.id?.videoId ? String(best.id.videoId) : null;

  ytmVideoCache.set(key, {
    value: videoId,
    expiresAtMs: now + (videoId ? YTM_CACHE_TTL_MS : NEGATIVE_CACHE_TTL_MS)
  });
  trimMapIfNeeded(ytmVideoCache, 2500);
  return videoId;
}

export function cachedRecordingDestinations(source: string): string[] {
  const cached = songlinkSpotifyCache.get(source);
  return cached && cached.expiresAtMs > Date.now() ? cached.value.destinations : [];
}

export async function resolveSpotifyUriViaSonglink(
  sourceUrls: Array<string | null | undefined>
): Promise<{ spotifyUri: string | null; spotifyUrl: string | null; ytmVideoId: string | null }> {
  const candidates = sourceUrls
    .map(u => String(u || '').trim())
    .filter(u => u.startsWith('http'));
  if (candidates.length === 0) {
    return { spotifyUri: null, spotifyUrl: null, ytmVideoId: null };
  }

  const now = Date.now();
  let bestSpotifyUri: string | null = null;
  let bestSpotifyUrl: string | null = null;
  let bestYtmVideoId: string | null = null;

  for (const sourceUrl of candidates) {
    const cached = songlinkSpotifyCache.get(sourceUrl);
    if (cached && cached.expiresAtMs > now) {
      bestSpotifyUri = bestSpotifyUri || cached.value.spotifyUri;
      bestSpotifyUrl = bestSpotifyUrl || cached.value.spotifyUrl;
      bestYtmVideoId = bestYtmVideoId || cached.value.ytmVideoId;
      if ((bestSpotifyUri || bestSpotifyUrl) && bestYtmVideoId) {
        return { spotifyUri: bestSpotifyUri, spotifyUrl: bestSpotifyUrl, ytmVideoId: bestYtmVideoId };
      }
      continue;
    }

    if (songlinkBlockedUntil > Date.now()) continue;
    const data = await fetchJsonWithTimeout(
      `https://api.song.link/v1-alpha.1/links?url=${encodeURIComponent(sourceUrl)}`,
      3200
    );
    const platforms = data?.linksByPlatform;
    const spUrlRaw: string | null = platforms?.spotify?.url
      ? String(platforms.spotify.url).trim()
      : null;
    const match = spUrlRaw ? /\/track\/([A-Za-z0-9]{22})/i.exec(spUrlRaw) : null;
    const spotifyUri = match ? `spotify:track:${match[1]}` : null;
    const spotifyUrl = match ? `https://open.spotify.com/track/${match[1]}` : spUrlRaw;
    const ytmVideoId =
      extractYouTubeVideoIdFromUrl(platforms?.youtubeMusic?.url) ||
      extractYouTubeVideoIdFromUrl(platforms?.youtube?.url);
    const destinations = ['spotify','appleMusic','youtubeMusic','deezer','tidal','amazonMusic','soundcloud','audiomack','boomplay']
      .map(key => platforms?.[key]?.url).filter((u): u is string => typeof u === 'string' && u.startsWith('https://') && u.length <= 2048);
    const result = { spotifyUri, spotifyUrl, ytmVideoId, destinations };

    songlinkSpotifyCache.set(sourceUrl, {
      value: result,
      expiresAtMs: now + (spotifyUri || spotifyUrl || ytmVideoId ? YTM_CACHE_TTL_MS : NEGATIVE_CACHE_TTL_MS)
    });
    trimMapIfNeeded(songlinkSpotifyCache, 2500);
    bestSpotifyUri = bestSpotifyUri || spotifyUri;
    bestSpotifyUrl = bestSpotifyUrl || spotifyUrl;
    bestYtmVideoId = bestYtmVideoId || ytmVideoId;
    if ((bestSpotifyUri || bestSpotifyUrl) && bestYtmVideoId) {
      return { spotifyUri: bestSpotifyUri, spotifyUrl: bestSpotifyUrl, ytmVideoId: bestYtmVideoId };
    }
  }

  return { spotifyUri: bestSpotifyUri, spotifyUrl: bestSpotifyUrl, ytmVideoId: bestYtmVideoId };
}

export async function resolveUniversalTrackProfile(
  rawTitle: string,
  rawArtist: string
): Promise<UniversalTrackProfile | null> {
  const { cleanTitle, cleanArtist } = cleanTrackAndArtistMetadata(rawTitle, rawArtist);
  if (!cleanTitle) return null;

  const key = buildCanonicalKey(cleanTitle, cleanArtist);
  const now = Date.now();
  const cached = trackProfileCache.get(key);
  if (cached && cached.expiresAtMs > now) {
    return cached.value;
  }

  const searchQuery = cleanArtist ? `${cleanTitle} ${cleanArtist}` : cleanTitle;
  const [itHits, dzHits, audiusHits, lastFmTags, ytmVideoId] = await Promise.all([
    searchItunesMultiRegionTracks(searchQuery, 4),
    searchDeezerTracks(searchQuery, 4),
    searchAudiusTracks(searchQuery, 3),
    cleanArtist ? fetchLastFmArtistTags(cleanArtist) : Promise.resolve([]),
    resolveYouTubeMusicVideoId(cleanTitle, cleanArtist)
  ]);

  const it = itHits.find(h => isStrictTitleArtistMatch(cleanTitle, cleanArtist, h.title, h.artist)) || null;
  const dz = dzHits.find(h => isStrictTitleArtistMatch(cleanTitle, cleanArtist, h.title, h.artist)) || null;
  const au = audiusHits.find(h => isStrictTitleArtistMatch(cleanTitle, cleanArtist, h.title, h.artist)) || null;

  if (!it && !dz && !au) {
    trackProfileCache.set(key, { value: null, expiresAtMs: now + NEGATIVE_CACHE_TTL_MS });
    trimMapIfNeeded(trackProfileCache, 2500);
    return null;
  }

  const resolvedTitle = it?.title || dz?.title || au?.title || cleanTitle;
  const resolvedArtist = it?.artist || dz?.artist || au?.artist || cleanArtist;
  const canonical = resolveCanonicalTrackIdentity({
    trackId: it?.trackId || dz?.trackId || au?.trackId,
    title: resolvedTitle,
    artist: resolvedArtist
  });

  const genreList = Array.from(
    new Set(
      [...(lastFmTags || []), it?.genre || '', au?.genre || '']
        .map(g => g.trim())
        .filter(Boolean)
    )
  ).slice(0, 4);

  const sourcesUsed = [it ? 'itunes' : '', dz ? 'deezer' : '', au ? 'audius' : ''].filter(Boolean);
  const { spotifyUri, spotifyUrl, ytmVideoId: songlinkYtmVideoId } = await resolveSpotifyUriViaSonglink([
    dz?.deezerUrl || null,
    it?.itunesUrl || null
  ]);
  const finalYtmVideoId = songlinkYtmVideoId || ytmVideoId || null;

  const profile: UniversalTrackProfile = {
    trackId: canonical.trackId,
    trackKey: key,
    cleanTitle: resolvedTitle,
    cleanArtist: resolvedArtist,
    albumName: it?.album || dz?.album || null,
    releaseDate: null,
    albumArtUrl: it?.albumArtUrl || dz?.albumArtUrl || au?.albumArtUrl || null,
    artistImageUrl: dz?.artistImageUrl || au?.artistImageUrl || null,
    genres: genreList,
    popularity: it?.popularity || dz?.popularity || au?.popularity || 55,
    previewUrl: it?.previewUrl || dz?.previewUrl || null,
    audiusTrackId: au?.audiusTrackId || null,
    audiusStreamUrl: au?.audiusStreamUrl || null,
    ytmVideoId: finalYtmVideoId,
    deezerUrl: dz?.deezerUrl || null,
    spotifyUri,
    spotifyUrl,
    source: sourcesUsed.length > 1 ? 'mixed' : ((sourcesUsed[0] as UniversalTrackProfile['source']) || 'itunes'),
    resolvedAtMs: now
  };

  trackProfileCache.set(key, { value: profile, expiresAtMs: now + TRACK_CACHE_TTL_MS });
  trimMapIfNeeded(trackProfileCache, 2500);
  return profile;
}

export async function searchOpenMusicCatalog(
  query: string,
  searchType: 'track' | 'artist' | 'album' | 'mood' = 'track',
  artist?: string,
  limit = 8,
  excludeExplicit = false,
  offset = 0,
  distinguishVersions = false
): Promise<OpenCatalogSearchResult> {
  const cleanQuery = (query || '').trim();
  const cleanArtist = (artist || '').trim();
  const fullQ = cleanArtist && !cleanQuery.toLowerCase().includes(cleanArtist.toLowerCase())
    ? `${cleanQuery} ${cleanArtist}`.trim()
    : cleanQuery;
  if (!fullQ) return { search_type: searchType, tracks: [] };

  const boundedLimit = Math.min(15, Math.max(1, Number(limit) || 8));
  const cacheKey = `${searchType}::${fullQ.toLowerCase()}::${boundedLimit}::${excludeExplicit}::${offset}::${distinguishVersions}`;
  const now = Date.now();
  const cached = catalogSearchCache.get(cacheKey);
  if (cached && cached.expiresAtMs > now) return cached.value;

  if (searchType === 'artist') {
    const [itHits, dzHits, auHits] = await Promise.all([
      searchItunesMultiRegionTracks(fullQ, boundedLimit, excludeExplicit),
      searchDeezerTracks(fullQ, boundedLimit, excludeExplicit),
      searchAudiusTracks(fullQ, Math.min(6, boundedLimit))
    ]);
    const tracks = [...dzHits, ...itHits, ...auHits].slice(0, boundedLimit);
    const artistImage = tracks.find(t => t.artistImageUrl || t.albumArtUrl)?.artistImageUrl || tracks[0]?.albumArtUrl || null;
    const artists = tracks[0]
      ? [{ id: tracks[0].trackId, name: tracks[0].artist, genres: [] as string[], popularity: 75, imageUrl: artistImage }]
      : [];
    const result: OpenCatalogSearchResult = { search_type: 'artist', artists, tracks };
    catalogSearchCache.set(cacheKey, { value: result, expiresAtMs: now + CATALOG_CACHE_TTL_MS });
    return result;
  }

  const [itHits, dzHits, auHits] = await Promise.all([
    searchItunesMultiRegionTracks(fullQ, boundedLimit, excludeExplicit),
    searchDeezerTracks(fullQ, boundedLimit, excludeExplicit, distinguishVersions),
    searchAudiusTracks(fullQ, 4)
  ]);

  const mergedMap = new Map<string, OpenCatalogTrackHit>();
  const addOrMerge = (hit: OpenCatalogTrackHit) => {
    // Song Detective must not merge live/remastered editions or collapse non-Latin titles.
    const k = distinguishVersions
      ? JSON.stringify([hit.title,hit.artist].map(s=>s.normalize('NFC').trim().toLowerCase()))
      : buildCanonicalKey(hit.title, hit.artist);
    const prev = mergedMap.get(k);
    if (!prev) {
      mergedMap.set(k, hit);
    } else {
      mergedMap.set(k, {
        ...prev,
        genre: prev.genre || hit.genre,
        previewUrl: prev.previewUrl || hit.previewUrl,
        audiusStreamUrl: prev.audiusStreamUrl || hit.audiusStreamUrl,
        deezerUrl: prev.deezerUrl || hit.deezerUrl,
        itunesUrl: prev.itunesUrl || hit.itunesUrl,
        albumArtUrl: prev.albumArtUrl || hit.albumArtUrl,
        artistImageUrl: prev.artistImageUrl || hit.artistImageUrl
      });
    }
  };

  for (const h of dzHits) addOrMerge(h);
  for (const h of itHits) addOrMerge(h);
  for (const h of auHits) addOrMerge(h);

  const ranked = Array.from(mergedMap.values())
    .sort((a, b) => scoreCatalogMatchRelevance(b, fullQ, cleanArtist || undefined) - scoreCatalogMatchRelevance(a, fullQ, cleanArtist || undefined));
  const tracks = ranked.slice(0, boundedLimit);

  // Hydrate lead hit with real Spotify URI & YouTube video ID quickly (skip blocking calls in unit test worker)
  if (tracks[0] && !distinguishVersions && !process.env.JEST_WORKER_ID) {
    const lead = tracks[0];
    const primaryLink = lead.deezerUrl || lead.itunesUrl || null;
    if (primaryLink && !lead.spotifyUri) {
      const songlink = await Promise.race([
        resolveSpotifyUriViaSonglink([primaryLink]),
        new Promise<{ spotifyUri: null; spotifyUrl: null; ytmVideoId: null }>((resolve) =>
          setTimeout(() => resolve({ spotifyUri: null, spotifyUrl: null, ytmVideoId: null }), 1_600)
        )
      ]);
      lead.spotifyUri = lead.spotifyUri || songlink.spotifyUri;
      lead.spotifyUrl = lead.spotifyUrl || songlink.spotifyUrl;
      lead.ytmVideoId = lead.ytmVideoId || songlink.ytmVideoId;
    }
    if (!lead.ytmVideoId && getYoutubeApiKey()) {
      lead.ytmVideoId = await resolveYouTubeMusicVideoId(lead.title, lead.artist);
    }
  }

  const result: OpenCatalogSearchResult = { search_type: searchType, tracks };
  catalogSearchCache.set(cacheKey, { value: result, expiresAtMs: now + CATALOG_CACHE_TTL_MS });
  trimMapIfNeeded(catalogSearchCache, 600);
  return result;
}

export async function discoverOpenMusicRecommendations(params: {
  seedArtists: string[];
  moodQuery?: string;
  excludeExplicit?: boolean;
  offset?: number;
  excludeNormalizedTitles?: Set<string>;
}): Promise<Array<OpenCatalogTrackHit & { source_reason: string }>> {
  const {
    seedArtists,
    moodQuery = '',
    excludeExplicit = false,
    offset = 0,
    excludeNormalizedTitles = new Set<string>()
  } = params;

  const discovered: Array<OpenCatalogTrackHit & { source_reason: string }> = [];
  const seenKeys = new Set<string>();

  const isNovel = (title: string, artist: string, explicit: boolean): boolean => {
    if (excludeExplicit && explicit) return false;
    const normTitle = normalizeForMatch(title);
    if (!normTitle || excludeNormalizedTitles.has(normTitle)) return false;
    const key = buildCanonicalKey(title, artist);
    if (seenKeys.has(key)) return false;
    seenKeys.add(key);
    return true;
  };

  const cleanMood = moodQuery.trim();
  const isKikuyuQuery = /\b(kikuyu|gikuyu|mugithi)\b/i.test(cleanMood);
  const isKidsQuery =
    excludeExplicit ||
    /\b(kids?|children|nursery|lullab(?:y|ies)|toddler|baby|cocomelon|disney|akili|ubongo|bedtime)\b/i.test(cleanMood);

  // 1. Mood / Cultural / Kids targeted open catalog queries first
  if (cleanMood || isKidsQuery) {
    const moodQueries: Array<{ q: string; reason: string }> = isKikuyuQuery
      ? [
          { q: 'Samidoh', reason: 'Authentic Kikuyu / Mugithi discovery matching your request' },
          { q: 'Jose Gatutura', reason: 'Fresh Kikuyu Mugithi track matching your mood' },
          { q: 'Kikuyu Gospel Grace Mwai', reason: 'Kikuyu / Gikuyu catalog discovery matching your request' }
        ]
      : isKidsQuery
      ? [
          { q: cleanMood ? `${cleanMood} kids` : 'Super Simple Songs', reason: 'Kid-safe family music matching your request' },
          { q: 'Cocomelon nursery rhymes', reason: 'Popular kid-friendly song' },
          { q: 'kids bedtime lullaby', reason: 'Gentle family-safe track for children' }
        ]
      : [{ q: cleanMood, reason: `Matches requested vibe: "${cleanMood}"` }];

    for (const mq of moodQueries) {
      const res = await searchOpenMusicCatalog(mq.q, 'track', undefined, 8, excludeExplicit, 0);
      for (const hit of res.tracks) {
        if (isNovel(hit.title, hit.artist, hit.explicit)) {
          discovered.push({ ...hit, source_reason: mq.reason });
        }
        if (discovered.length >= 8) break;
      }
      if (discovered.length >= 8) break;
    }
  }

  // 2. Last.fm artist.getSimilar graph -> Open Catalog (iTunes/Audius)
  const seeds = seedArtists.map(s => s.trim()).filter(Boolean).slice(0, 3);
  const lastFmKey = getLastFmApiKey();

  for (const seedName of seeds) {
    if (discovered.length >= 10) break;

    const relatedCandidates: Array<{ name: string }> = [];
    if (lastFmKey) {
      const lfmRel = await fetchJsonWithTimeout(
        `https://ws.audioscrobbler.com/2.0/?method=artist.getsimilar&artist=${encodeURIComponent(seedName)}&limit=4&api_key=${encodeURIComponent(lastFmKey)}&format=json`,
        3000
      );
      for (const rel of lfmRel?.similarartists?.artist || []) {
        if (rel?.name && !relatedCandidates.some(r => r.name.toLowerCase() === String(rel.name).toLowerCase())) {
          relatedCandidates.push({ name: String(rel.name) });
        }
      }
    }

    for (const rel of relatedCandidates.slice(0, 3)) {
      if (discovered.length >= 10) break;
      const res = await searchOpenMusicCatalog(rel.name, 'artist', undefined, 5, excludeExplicit, 0);
      for (const hit of res.tracks) {
        if (isNovel(hit.title, hit.artist, hit.explicit)) {
          discovered.push({ ...hit, source_reason: `Similar artist to ${seedName} (${rel.name})` });
        }
      }
    }
  }

  // 3. Fallback curated search rotation across Afro / Soul / R&B / Indie
  if (discovered.length < 4) {
    const fallbackPool = cleanMood
      ? [cleanMood]
      : ['afrobeats chill', 'amapiano groove', 'neo soul r&b', 'east african acoustic'];
    const pickQ = fallbackPool[offset % fallbackPool.length];
    const extra = await searchOpenMusicCatalog(pickQ, 'track', undefined, 8, excludeExplicit, (offset % 3) * 5);
    for (const hit of extra.tracks) {
      if (isNovel(hit.title, hit.artist, hit.explicit)) {
        discovered.push({ ...hit, source_reason: cleanMood ? `Matches "${cleanMood}"` : 'Fresh catalog rotation outside daily repeats' });
      }
      if (discovered.length >= 10) break;
    }
  }

  return discovered.slice(0, 10);
}

/**
 * POST /api/v1/music/resolve-profile
 * Resolves a single track played from ANY music player into Deezer/iTunes/Audius/Last.fm/YouTube profile.
 */
export async function searchLyricsLrcLib(query: string, limit = 5): Promise<LrcLibSearchHit[]> {
  const clean = (query || '').trim();
  if (clean.length < 3) return [];

  const bounded = Math.min(8, Math.max(1, Number(limit) || 5));
  const cacheKey = `${clean.toLowerCase()}::${bounded}`;
  const now = Date.now();
  const cached = lyricsSearchCache.get(cacheKey);
  if (cached && cached.expiresAtMs > now) return cached.value;

  const url = `https://lrclib.net/api/search?q=${encodeURIComponent(clean)}`;
  if (!isSafeExternalHttpUrl(url)) return [];

  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 3800);
    const resp = await fetch(url, {
      signal: controller.signal,
      headers: { 'User-Agent': 'TuneMind/1.0 (https://tunemind.app)' }
    }).finally(() => clearTimeout(timer));
    if (!resp.ok) return [];
    const rows = (await resp.json()) as any[];
    if (!Array.isArray(rows)) return [];

    const needleTokens = clean.toLowerCase().split(/\s+/).filter(w => w.length >= 3);
    const hits: LrcLibSearchHit[] = [];
    for (const row of rows.slice(0, bounded * 2)) {
      const trackName = String(row?.trackName || row?.name || '').trim();
      const artistName = String(row?.artistName || '').trim();
      if (!trackName || !artistName) continue;
      const plain = String(row?.plainLyrics || row?.syncedLyrics || '').replace(/\[[0-9:.]+\]/g, ' ');
      const lines = plain
        .split(/\r?\n/)
        .map(l => l.trim())
        .filter(Boolean);
      // An indexed title alone doesn't establish a match to a remembered lyric.
      const matchingLine = lines.find(line => {
        const words = new Set(line.toLowerCase().split(/[^\p{L}\p{N}]+/u));
        const tokens = [...new Set(needleTokens)];
        return tokens.length >= 2 &&
          tokens.filter(token => words.has(token)).length >= Math.ceil(tokens.length * 0.75);
      }) || '';

      hits.push({
        trackName,
        artistName,
        albumName: String(row?.albumName || '').trim(),
        durationSec: Math.max(0, Number(row?.duration || 0)),
        snippet: matchingLine.slice(0, 140)
      });
      if (hits.length >= bounded) break;
    }

    lyricsSearchCache.set(cacheKey, { value: hits, expiresAtMs: now + CATALOG_CACHE_TTL_MS });
    trimMapIfNeeded(lyricsSearchCache, 400);
    return hits;
  } catch {
    return [];
  }
}

export async function searchMusicBrainzRecordings(query: string, limit = 5): Promise<MusicBrainzHit[]> {
  const clean = (query || '').trim();
  if (clean.length < 2) return [];

  const bounded = Math.min(8, Math.max(1, Number(limit) || 5));
  const cacheKey = `${clean.toLowerCase()}::${bounded}`;
  const now = Date.now();
  const cached = musicBrainzCache.get(cacheKey);
  if (cached && cached.expiresAtMs > now) return cached.value;

  const url = `https://musicbrainz.org/ws/2/recording/?query=${encodeURIComponent(clean)}&limit=${bounded}&fmt=json`;
  if (!isSafeExternalHttpUrl(url)) return [];

  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 3800);
    const resp = await fetch(url, {
      signal: controller.signal,
      headers: {
        'User-Agent': 'TuneMind/1.0 (https://tunemind.app)',
        Accept: 'application/json'
      }
    }).finally(() => clearTimeout(timer));
    if (!resp.ok) return [];
    const data = (await resp.json()) as any;
    const recordings = Array.isArray(data?.recordings) ? data.recordings : [];

    const hits: MusicBrainzHit[] = [];
    for (const rec of recordings) {
      const title = String(rec?.title || '').trim();
      const artistCredit = Array.isArray(rec?.['artist-credit']) ? rec['artist-credit'] : [];
      const artist = artistCredit
        .map((c: any) => String(c?.name || c?.artist?.name || '').trim())
        .filter(Boolean)
        .join(', ');
      if (!title || !artist) continue;
      const releases = Array.isArray(rec?.releases) ? rec.releases : [];
      const album = String(releases[0]?.title || '').trim();
      const isrcs = Array.isArray(rec?.isrcs) ? rec.isrcs : [];
      hits.push({
        mbid: String(rec?.id || '').trim(),
        title,
        artist,
        album,
        durationMs: Math.max(0, Number(rec?.length || 0)),
        isrc: isrcs[0] ? String(isrcs[0]).trim() : null
      });
      if (hits.length >= bounded) break;
    }

    musicBrainzCache.set(cacheKey, { value: hits, expiresAtMs: now + CATALOG_CACHE_TTL_MS });
    trimMapIfNeeded(musicBrainzCache, 400);
    return hits;
  } catch {
    return [];
  }
}

/**
 * Multi-signal Global Song Detective combining:
 * 1. LRCLIB open lyrics index (fragment / remembered words)
 * 2. MusicBrainz global CC0 recording encyclopedia (ISRCs, canonical versions)
 * 3. Global open catalog (iTunes metadata + Audius streams + YouTube + Songlink cross-app URIs)
 */
export async function detectGlobalSongsByMemory(params: {
  query: string;
  lyricsHint?: string;
  artistHint?: string;
  candidates?: Array<{ title: string; artist?: string }>;
  kidsSafeOnly?: boolean;
  limit?: number;
}): Promise<GlobalSongDetectiveHit[]> {
  const cleanQuery = (params.query || '').trim();
  const lyricsHint = (params.lyricsHint || '').trim();
  const artistHint = (params.artistHint || '').trim();
  const limit = Math.min(8, Math.max(1, Number(params.limit) || 5));

  const primarySearch = artistHint && !cleanQuery.toLowerCase().includes(artistHint.toLowerCase())
    ? `${cleanQuery} ${artistHint}`.trim()
    : cleanQuery;

  const [lrcHits, mbHits, openSearch] = await Promise.all([
    searchLyricsLrcLib(lyricsHint || cleanQuery, 4),
    searchMusicBrainzRecordings(primarySearch, 4),
    primarySearch ? searchOpenMusicCatalog(primarySearch, 'track', artistHint || undefined, limit, Boolean(params.kidsSafeOnly), 0) : Promise.resolve({ search_type: 'track', tracks: [] })
  ]);

  // Also verify any explicit (title, artist) candidate hypotheses via Open Catalog
  const hypothesisCandidates = [
    ...(Array.isArray(params.candidates) ? params.candidates.slice(0, 4) : []),
    ...lrcHits.slice(0, 3).map(h => ({ title: h.trackName, artist: h.artistName, snippet: h.snippet }))
  ];

  const verifiedProfiles = await Promise.all(
    hypothesisCandidates
      .filter(c => c.title && c.title.trim().length >= 2)
      .slice(0, 5)
      .map(async (cand: any) => {
        const profile = await resolveUniversalTrackProfile(cand.title, cand.artist || artistHint || '');
        return { profile, snippet: cand.snippet || null, fromLyrics: Boolean(cand.snippet) };
      })
  );

  const byKey = new Map<string, GlobalSongDetectiveHit>();
  const upsert = (item: GlobalSongDetectiveHit) => {
    const k = buildCanonicalKey(item.title, item.artist);
    const prev = byKey.get(k);
    if (!prev) {
      byKey.set(k, item);
      return;
    }
    byKey.set(k, {
      ...prev,
      album: prev.album || item.album,
      genre: prev.genre || item.genre,
      durationMs: prev.durationMs || item.durationMs,
      albumArtUrl: prev.albumArtUrl || item.albumArtUrl,
      previewUrl: prev.previewUrl || item.previewUrl,
      audiusStreamUrl: prev.audiusStreamUrl || item.audiusStreamUrl,
      ytmVideoId: prev.ytmVideoId || item.ytmVideoId,
      spotifyUri: prev.spotifyUri || item.spotifyUri,
      spotifyUrl: prev.spotifyUrl || item.spotifyUrl,
      isrc: prev.isrc || item.isrc,
      lyricSnippet: prev.lyricSnippet || item.lyricSnippet,
      matchSource: prev.matchSource !== item.matchSource ? 'hybrid' : prev.matchSource
    });
  };

  for (const v of verifiedProfiles) {
    if (!v.profile) continue;
    upsert({
      trackId: v.profile.trackId,
      catalogUrls: v.profile.deezerUrl ? [v.profile.deezerUrl] : [],
      title: v.profile.cleanTitle,
      artist: v.profile.cleanArtist,
      album: v.profile.albumName || '',
      genre: v.profile.genres[0] || '',
      durationMs: 0,
      albumArtUrl: v.profile.albumArtUrl,
      previewUrl: v.profile.previewUrl,
      audiusStreamUrl: v.profile.audiusStreamUrl,
      ytmVideoId: v.profile.ytmVideoId,
      spotifyUri: v.profile.spotifyUri,
      spotifyUrl: v.profile.spotifyUrl,
      isrc: null,
      lyricSnippet: v.snippet,
      matchSource: v.fromLyrics ? 'lyrics_lrclib' : 'open_catalog'
    });
  }

  for (const hit of openSearch.tracks || []) {
    const canonical = resolveCanonicalTrackIdentity({
      trackId: hit.trackId,
      title: hit.title,
      artist: hit.artist
    });
    upsert({
      trackId: canonical.trackId,
      title: hit.title,
      artist: hit.artist,
      album: hit.album || '',
      genre: hit.genre || '',
      durationMs: hit.durationMs || 0,
      albumArtUrl: hit.albumArtUrl,
      previewUrl: hit.previewUrl,
      audiusStreamUrl: hit.audiusStreamUrl,
      ytmVideoId: hit.ytmVideoId,
      spotifyUri: hit.spotifyUri || null,
      catalogUrls: [hit.deezerUrl, hit.itunesUrl].filter((u): u is string => !!u),
      spotifyUrl: hit.spotifyUrl || null,
      isrc: null,
      lyricSnippet: null,
      matchSource: 'open_catalog'
    });
  }

  for (const mb of mbHits) {
    const canonical = resolveCanonicalTrackIdentity({
      title: mb.title,
      artist: mb.artist
    });
    upsert({
      trackId: canonical.trackId,
      title: mb.title,
      artist: mb.artist,
      album: mb.album || '',
      genre: '',
      durationMs: mb.durationMs || 0,
      albumArtUrl: null,
      previewUrl: null,
      audiusStreamUrl: null,
      ytmVideoId: null,
      spotifyUri: null,
      spotifyUrl: null,
      isrc: mb.isrc,
      lyricSnippet: null,
      matchSource: 'musicbrainz'
    });
  }

  return Array.from(byKey.values())
    .sort((a, b) => scoreCatalogMatchRelevance(b, primarySearch, artistHint || undefined) - scoreCatalogMatchRelevance(a, primarySearch, artistHint || undefined))
    .slice(0, limit);
}

router.post('/resolve-profile', async (req: Request, res: Response) => {
  try {
    const title = String(req.body?.title || '').trim();
    const artist = String(req.body?.artist || '').trim();
    if (!title) {
      return res.status(400).json({ error: 'Missing track title' });
    }
    const profile = await resolveUniversalTrackProfile(title, artist);
    res.setHeader('Cache-Control', 'public, max-age=300, stale-while-revalidate=600');
    return res.json({ found: Boolean(profile), profile });
  } catch (err: any) {
    console.error('[MusicProfiles] /resolve-profile error:', err?.message || err);
    return res.status(500).json({ error: 'Failed to resolve track profile' });
  }
});

/**
 * POST /api/v1/music/resolve-batch
 * Resolves up to 20 cross-app tracks concurrently using zero-approval open catalogs.
 */
router.post('/resolve-batch', async (req: Request, res: Response) => {
  try {
    const rawTracks = Array.isArray(req.body?.tracks) ? req.body.tracks.slice(0, 20) : [];
    if (rawTracks.length === 0) {
      return res.json({ profiles: [] });
    }

    const results: Array<{
      query_title: string;
      query_artist: string;
      profile: UniversalTrackProfile | null;
    }> = [];

    for (let i = 0; i < rawTracks.length; i += 5) {
      const wave = rawTracks.slice(i, i + 5);
      const settled = await Promise.all(
        wave.map(async (item: any) => {
          const title = String(item?.title || '').trim();
          const artist = String(item?.artist || '').trim();
          const profile = await resolveUniversalTrackProfile(title, artist);
          return { query_title: title, query_artist: artist, profile };
        })
      );
      results.push(...settled);
    }

    return res.json({ profiles: results });
  } catch (err: any) {
    console.error('[MusicProfiles] /resolve-batch error:', err?.message || err);
    return res.status(500).json({ error: 'Failed to batch resolve track profiles' });
  }
});

/**
 * GET /api/v1/music/search?q=...&type=track|artist&limit=8&offset=0
 */
router.get('/search', async (req: Request, res: Response) => {
  try {
    const q = String(req.query.q || '').trim();
    if (!q) return res.status(400).json({ error: 'Missing search query parameter q' });
    const rawType = String(req.query.type || 'track').trim().toLowerCase();
    const searchType = rawType === 'artist' ? 'artist' : 'track';
    const limit = Math.min(15, Math.max(1, parseInt(String(req.query.limit || '8'), 10) || 8));
    const offset = Math.max(0, parseInt(String(req.query.offset || '0'), 10) || 0);
    const excludeExplicit = String(req.query.kids_safe || 'false') === 'true';

    const result = await searchOpenMusicCatalog(q, searchType, undefined, limit, excludeExplicit, offset);
    res.setHeader('Cache-Control', 'public, max-age=300, stale-while-revalidate=600');
    return res.json(result);
  } catch (err: any) {
    console.error('[MusicProfiles] /search error:', err?.message || err);
    return res.status(500).json({ error: 'Catalog search failed' });
  }
});

/**
 * GET /api/v1/music/detect?q=...&lyrics=...&artist=...
 * Multi-signal Song Detective endpoint (LRCLIB + MusicBrainz + iTunes/Audius + YouTube + Songlink).
 */
router.get('/detect', async (req: Request, res: Response) => {
  try {
    const q = String(req.query.q || '').trim();
    const lyrics = String(req.query.lyrics || '').trim();
    const artist = String(req.query.artist || '').trim();
    if (!q && !lyrics) {
      return res.status(400).json({ error: 'Missing query (q or lyrics)' });
    }
    const limit = Math.min(8, Math.max(1, parseInt(String(req.query.limit || '5'), 10) || 5));
    const kidsSafeOnly = String(req.query.kids_safe || 'false') === 'true';
    const matches = await detectGlobalSongsByMemory({
      query: q || lyrics,
      lyricsHint: lyrics || undefined,
      artistHint: artist || undefined,
      kidsSafeOnly,
      limit
    });
    res.setHeader('Cache-Control', 'public, max-age=300, stale-while-revalidate=600');
    return res.json({ status: 'ok', count: matches.length, matches });
  } catch (err: any) {
    console.error('[MusicProfiles] /detect error:', err?.message || err);
    return res.status(500).json({ error: 'Song detection failed' });
  }
});

export interface OpenMusicChartEntry {
  rank: number;
  trackId: string;
  title: string;
  artist: string;
  album: string;
  genre: string;
  durationMs: number;
  albumArtUrl: string | null;
  previewUrl: string | null;
  url: string | null;
  country: string;
  chartName: string;
}

const CHART_COUNTRY_NAMES: Record<string, string> = {
  global: 'Global',
  us: 'United States',
  gb: 'United Kingdom',
  uk: 'United Kingdom',
  ke: 'Kenya',
  ng: 'Nigeria',
  za: 'South Africa',
  gh: 'Ghana',
  tz: 'Tanzania',
  ug: 'Uganda',
  ca: 'Canada',
  de: 'Germany',
  fr: 'France',
  br: 'Brazil',
  jp: 'Japan',
  kr: 'South Korea'
};

/**
 * Fetches live real-world music chart rankings from open chart feeds
 * (Deezer Global Chart + Apple Music RSS Top Songs by country) with zero static fakes.
 */
export async function fetchOpenMusicCharts(params?: {
  country?: string;
  genre?: string;
  limit?: number;
}): Promise<{ chartName: string; country: string; entries: OpenMusicChartEntry[] }> {
  const rawCountry = String(params?.country || 'global').trim().toLowerCase();
  const normalizedCountry = rawCountry === 'uk' ? 'gb' : rawCountry.replace(/[^a-z]/g, '').slice(0, 6) || 'global';
  const appleCountry = normalizedCountry === 'global' || normalizedCountry === 'world' ? 'us' : normalizedCountry.slice(0, 2);
  const genreFilter = String(params?.genre || '').trim().toLowerCase();
  const limit = Math.min(20, Math.max(1, Number(params?.limit || 10)));
  const fetchLimit = genreFilter ? 25 : limit;
  const chartCacheKey = normalizeCacheKey(normalizedCountry, genreFilter, limit);

  return openChartsCache.getOrLoad(
    chartCacheKey,
    async () => {
      const entries: OpenMusicChartEntry[] = [];
      let resolvedChartName =
        normalizedCountry === 'global' || normalizedCountry === 'world'
          ? 'Global Top Songs'
          : `${CHART_COUNTRY_NAMES[normalizedCountry] || appleCountry.toUpperCase()} Top Songs`;

      if (normalizedCountry === 'global' || normalizedCountry === 'world') {
        try {
          const resp = await fetch(`https://api.deezer.com/chart/0/tracks?limit=${fetchLimit}`, {
            signal: AbortSignal.timeout(7000)
          });
          if (resp.ok) {
            const json: any = await resp.json();
            const rows = Array.isArray(json?.data) ? json.data : [];
            rows.forEach((item: any, idx: number) => {
              const title = String(item?.title_short || item?.title || '').trim();
              const artist = String(item?.artist?.name || '').trim();
              if (!title || !artist) return;
              const canon = resolveCanonicalTrackIdentity({ title, artist });
              entries.push({
                rank: Number(item?.position || idx + 1),
                trackId: canon.trackId,
                title,
                artist,
                album: String(item?.album?.title || '').trim(),
                genre: '',
                durationMs: Number(item?.duration || 0) * 1000,
                albumArtUrl:
                  typeof item?.album?.cover_big === 'string'
                    ? item.album.cover_big
                    : typeof item?.album?.cover_medium === 'string'
                    ? item.album.cover_medium
                    : null,
                previewUrl: typeof item?.preview === 'string' ? item.preview : null,
                url: typeof item?.link === 'string' ? item.link : null,
                country: 'global',
                chartName: 'Global Top Songs · Deezer Charts'
              });
            });
            if (entries.length > 0) {
              resolvedChartName = 'Global Top Songs · Deezer Charts';
            }
          }
        } catch {
          // Fallback below
        }
      }

      // Never relabel the US fallback as global.
      if (entries.length === 0 && normalizedCountry !== 'global' && normalizedCountry !== 'world') {
        try {
          const rssUrl = `https://rss.marketingtools.apple.com/api/v2/${encodeURIComponent(appleCountry)}/music/most-played/${Math.min(25, fetchLimit)}/songs.json`;
          const resp = await fetch(rssUrl, { signal: AbortSignal.timeout(7000) });
          if (resp.ok) {
            const json: any = await resp.json();
            const rows = Array.isArray(json?.feed?.results) ? json.feed.results : [];
            const feedTitle = String(json?.feed?.title || resolvedChartName).trim();
            resolvedChartName = `${feedTitle} · ${CHART_COUNTRY_NAMES[appleCountry] || appleCountry.toUpperCase()}`;
            rows.forEach((item: any, idx: number) => {
              const title = String(item?.name || '').trim();
              const artist = String(item?.artistName || '').trim();
              if (!title || !artist) return;
              const genres = Array.isArray(item?.genres)
                ? item.genres.map((g: any) => String(g?.name || '').trim()).filter((g: string) => g && g.toLowerCase() !== 'music')
                : [];
              const canon = resolveCanonicalTrackIdentity({ title, artist });
              entries.push({
                rank: idx + 1,
                trackId: canon.trackId,
                title,
                artist,
                album: '',
                genre: genres[0] || '',
                durationMs: 0,
                albumArtUrl: typeof item?.artworkUrl100 === 'string' ? item.artworkUrl100.replace('100x100bb', '400x400bb') : null,
                previewUrl: null,
                url: typeof item?.url === 'string' ? item.url : null,
                country: appleCountry,
                chartName: resolvedChartName
              });
            });
          }
        } catch {
          // Try legacy iTunes RSS JSON feed
        }
      }

      if (entries.length === 0 && normalizedCountry !== 'global' && normalizedCountry !== 'world') {
        try {
          const itunesRss = `https://itunes.apple.com/${encodeURIComponent(appleCountry)}/rss/topsongs/limit=${Math.min(25, fetchLimit)}/json`;
          const resp = await fetch(itunesRss, { signal: AbortSignal.timeout(7000) });
          if (resp.ok) {
            const json: any = await resp.json();
            const rawEntries = Array.isArray(json?.feed?.entry) ? json.feed.entry : [];
            rawEntries.forEach((item: any, idx: number) => {
              const title = String(item?.['im:name']?.label || '').trim();
              const artist = String(item?.['im:artist']?.label || '').trim();
              if (!title || !artist) return;
              const imgs = Array.isArray(item?.['im:image']) ? item['im:image'] : [];
              const art = imgs.length > 0 ? String(imgs[imgs.length - 1]?.label || '').trim() : null;
              const genre = String(item?.category?.attributes?.label || '').trim();
              const canon = resolveCanonicalTrackIdentity({ title, artist });
              entries.push({
                rank: idx + 1,
                trackId: canon.trackId,
                title,
                artist,
                album: String(item?.['im:collection']?.['im:name']?.label || '').trim(),
                genre,
                durationMs: 0,
                albumArtUrl: art || null,
                previewUrl: null,
                url: String(item?.id?.label || '').trim() || null,
                country: appleCountry,
                chartName: `${CHART_COUNTRY_NAMES[appleCountry] || appleCountry.toUpperCase()} Top Songs`
              });
            });
          }
        } catch {
          // Handled by empty return
        }
      }

      const filtered = genreFilter
        ? entries.filter(e => e.genre.toLowerCase().includes(genreFilter))
        : entries;

      const finalList = filtered.slice(0, limit);

      return {
        chartName: genreFilter ? `${resolvedChartName} · ${params?.genre}` : resolvedChartName,
        country: normalizedCountry,
        entries: finalList
      };
    },
    {
      shouldCache: res => res.entries.length > 0,
      bypass: Boolean(process.env.JEST_WORKER_ID)
    }
  );
}

/**
 * GET /api/v1/music/charts?country=global|ke|ng|us|gb&genre=...&limit=10
 */
router.get('/charts', async (req: Request, res: Response) => {
  try {
    const country = typeof req.query.country === 'string' ? req.query.country : 'global';
    const genre = typeof req.query.genre === 'string' ? req.query.genre : undefined;
    const limit = Math.min(20, Math.max(1, parseInt(String(req.query.limit || '10'), 10) || 10));
    const chart = await fetchOpenMusicCharts({ country, genre, limit });
    res.setHeader('Cache-Control', 'public, max-age=300, stale-while-revalidate=600');
    return res.json({ status: 'ok', ...chart });
  } catch (err: any) {
    console.error('[MusicProfiles] /charts error:', err?.message || err);
    return res.status(500).json({ error: 'Failed to load charts' });
  }
});

/**
 * GET /api/v1/music/artist-search?q=burna
 * Live autocomplete artist lookup for Artist Radar (portrait photo, album count, verified name).
 */
router.get('/artist-search', async (req: Request, res: Response) => {
  try {
    const q = String(req.query.q || '').replace(/\s+/g, ' ').trim().slice(0, 60);
    if (q.length < 2) {
      return res.json({ status: 'ok', artists: [] });
    }
    const artists = await artistSearchCache.getOrLoad(
      normalizeCacheKey(q),
      async () => {
        const resp = await fetch(
          `https://api.deezer.com/search/artist?q=${encodeURIComponent(q)}&limit=6`,
          { signal: AbortSignal.timeout(3500), redirect: 'error' }
        );
        if (!resp.ok) return [];
        const json: any = await resp.json();
        const raw: any[] = Array.isArray(json?.data) ? json.data : [];
        const seen = new Set<string>();
        return raw
          .map((a: any) => {
            const name = String(a?.name || '').trim();
            if (!name || seen.has(name.toLowerCase())) return null;
            seen.add(name.toLowerCase());
            return {
              id: String(a?.id || name),
              name,
              imageUrl: typeof a?.picture_medium === 'string' ? a.picture_medium : null,
              albumsCount: Number(a?.nb_album || 0) || 0,
              fansCount: Number(a?.nb_fan || 0) || 0
            };
          })
          .filter((x): x is { id: string; name: string; imageUrl: string | null; albumsCount: number; fansCount: number } => Boolean(x))
          .slice(0, 6);
      },
      {
        shouldCache: list => list.length > 0,
        bypass: Boolean(process.env.JEST_WORKER_ID)
      }
    );

    res.setHeader('Cache-Control', 'public, max-age=300, stale-while-revalidate=600');
    return res.json({ status: 'ok', artists });
  } catch (err: any) {
    console.error('[MusicProfiles] /artist-search error:', err?.message || err);
    return res.status(500).json({ error: 'Failed to search artists' });
  }
});

/**
 * GET /api/v1/music/artist-radar?artists=Burna%20Boy,Sauti%20Sol
 * Checks latest public catalog releases for up to 5 followed artists in parallel.
 * Used by Artist Radar in News Mode and opt-in release notifications.
 */
router.get('/artist-radar', async (req: Request, res: Response) => {
  try {
    const raw = String(req.query.artists || '').trim();
    const names = raw
      .split(',')
      .map((s) => s.replace(/\s+/g, ' ').trim())
      .filter((s) => s.length >= 2 && s.length <= 60)
      .slice(0, 5);
    if (names.length === 0) {
      return res.json({ status: 'ok', updates: [] });
    }
    const updates = (
      await Promise.all(
        names.map((name) =>
          artistRadarCache.getOrLoad(
            normalizeCacheKey(name),
            async () => {
              try {
                const lookupResp = await fetch(
                  `https://api.deezer.com/search/artist?q=${encodeURIComponent(name)}&limit=5`,
                  { signal: AbortSignal.timeout(4500), redirect: 'error' }
                );
                if (!lookupResp.ok) return null;
                const lookupJson: any = await lookupResp.json();
                const candidates: any[] = Array.isArray(lookupJson?.data) ? lookupJson.data : [];
                const exact =
                  candidates.find((c) => String(c?.name || '').trim().toLowerCase() === name.toLowerCase()) ||
                  candidates[0];
                if (!exact?.id) return null;
                const albumsResp = await fetch(
                  `https://api.deezer.com/artist/${encodeURIComponent(String(exact.id))}/albums?limit=12`,
                  { signal: AbortSignal.timeout(4500), redirect: 'error' }
                );
                if (!albumsResp.ok) return null;
                const albumsJson: any = await albumsResp.json();
                const albums: any[] = (Array.isArray(albumsJson?.data) ? albumsJson.data : [])
                  .filter((a: any) => typeof a?.release_date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(a.release_date))
                  .sort((a: any, b: any) => String(b.release_date).localeCompare(String(a.release_date)));
                const latest = albums[0];
                if (!latest) return null;
                const relMs = Date.parse(latest.release_date);
                const daysAgo = Number.isFinite(relMs) ? Math.max(0, Math.floor((Date.now() - relMs) / 86_400_000)) : 999;
                return {
                  artist: String(exact.name || name),
                  artistImageUrl: typeof exact.picture_medium === 'string' ? exact.picture_medium : null,
                  latestTitle: String(latest.title || ''),
                  releaseDate: String(latest.release_date),
                  recordType: String(latest.record_type || 'release'),
                  coverUrl: typeof latest.cover_medium === 'string' ? latest.cover_medium : null,
                  link: typeof latest.link === 'string' ? latest.link : null,
                  isRecentDrop: daysAgo <= 30,
                  daysAgo
                };
              } catch {
                return null;
              }
            },
            {
              shouldCache: item => item !== null,
              bypass: Boolean(process.env.JEST_WORKER_ID)
            }
          )
        )
      )
    ).filter(Boolean);

    res.setHeader('Cache-Control', 'public, max-age=600, stale-while-revalidate=1200');
    return res.json({ status: 'ok', checkedAt: new Date().toISOString(), updates });
  } catch (err: any) {
    console.error('[MusicProfiles] /artist-radar error:', err?.message || err);
    return res.status(500).json({ error: 'Failed to check Artist Radar' });
  }
});

/**
 * GET /api/v1/music/news-wire?region=global|ke|ng|us|gb&q=...&limit=6
 * Live Music News Desk RSS wire converted into structured TuneMind Breaking Wire Cards.
 */
router.get('/news-wire', async (req: Request, res: Response) => {
  try {
    const region = typeof req.query.region === 'string' ? req.query.region : 'global';
    const query = typeof req.query.q === 'string' ? req.query.q.slice(0, 120) : undefined;
    const limit = Math.min(8, Math.max(1, parseInt(String(req.query.limit || '5'), 10) || 5));
    const artistsRaw = typeof req.query.artists === 'string' ? req.query.artists : '';
    const artists = artistsRaw
      .split(',')
      .map((s) => s.replace(/\s+/g, ' ').trim())
      .filter((s) => s.length >= 2 && s.length <= 60)
      .slice(0, 5);
    const { fetchBreakingMusicWire } = await import('../../domain/reasoning/MusicNewsDesk');
    const cards = await fetchBreakingMusicWire({
      region,
      query,
      artists,
      limit,
      hydrateTracks: false
    });
    res.setHeader('Cache-Control', 'public, max-age=300, stale-while-revalidate=600');
    return res.json({ status: 'ok', updatedAt: new Date().toISOString(), cards });
  } catch (err: any) {
    console.error('[MusicProfiles] /news-wire error:', err?.message || err);
    return res.status(500).json({ error: 'Failed to load music news wire' });
  }
});

/**
 * GET /api/v1/music/idol-pulse?artists=Bien,Burna%20Boy,SZA
 * Structured Idol Pulse Cards combining Deezer latest drops, avatars, previews, and live RSS wire headlines.
 */
router.get('/idol-pulse', async (req: Request, res: Response) => {
  try {
    const raw = String(req.query.artists || '').trim();
    const artists = raw
      .split(',')
      .map((s) => s.replace(/\s+/g, ' ').trim())
      .filter((s) => s.length >= 2 && s.length <= 60)
      .slice(0, 5);
    if (artists.length === 0) {
      return res.json({ status: 'ok', checkedAt: new Date().toISOString(), cards: [] });
    }
    const { buildIdolPulseCards } = await import('../../domain/reasoning/MusicNewsDesk');
    const cards = await buildIdolPulseCards({ artists });
    res.setHeader('Cache-Control', 'public, max-age=300, stale-while-revalidate=600');
    return res.json({ status: 'ok', checkedAt: new Date().toISOString(), cards });
  } catch (err: any) {
    console.error('[MusicProfiles] /idol-pulse error:', err?.message || err);
    return res.status(500).json({ error: 'Failed to load Idol Pulse' });
  }
});

/**
 * GET /api/v1/music/resolve-playable?title=...&artist=...
 * Resolves exact playable endpoints for Hybrid Mode:
 * - audiusStreamUrl (full song in-app)
 * - previewUrl (30s iTunes/Deezer hook in-app)
 * - ytmVideoId (exact song inside YouTube Music app)
 * - deezerUrl (exact track page in Deezer)
 */
router.get('/resolve-playable', async (req: Request, res: Response) => {
  try {
    const title = String(req.query.title || '').trim();
    const artist = String(req.query.artist || '').trim();
    if (!title) return res.status(400).json({ error: 'Missing title query parameter' });
    const profile = await resolveUniversalTrackProfile(title, artist);
    res.setHeader('Cache-Control', 'public, max-age=300, stale-while-revalidate=600');
    return res.json({ found: Boolean(profile), profile });
  } catch (err: any) {
    console.error('[MusicProfiles] /resolve-playable error:', err?.message || err);
    return res.status(500).json({ error: 'Failed to resolve playable sources' });
  }
});

export default router;
