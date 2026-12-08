import crypto from 'crypto';

export type RecordingVersion =
  | 'studio'
  | 'live'
  | 'remix'
  | 'acoustic'
  | 'remaster'
  | 'cover'
  | 'radio_edit'
  | 'deluxe'
  | 'instrumental'
  | 'sped_up'
  | 'slowed'
  | 'unknown';

export type SupportedPlatform =
  | 'spotify'
  | 'boomplay'
  | 'audiomack'
  | 'youtube_music'
  | 'apple_music'
  | 'deezer'
  | 'soundcloud'
  | 'tunemind_inapp'
  | 'other'
  | 'unknown';

export type IdentityStatus = 'verified' | 'provisional' | 'ambiguous';

export interface TrackIdentityInput {
  recordingId?: string | null;
  trackId?: string | null;
  spotifyUri?: string | null;
  isrc?: string | null;
  title?: string | null;
  artist?: string | null;
  album?: string | null;
  durationMs?: number | null;
  recordingVersion?: RecordingVersion | string | null;
  prefix?: string;
}

export interface CanonicalTrackIdentity {
  recordingId: string;
  trackId: string;
  spotifyUri?: string;
  canonicalTitle: string;
  primaryArtistName: string;
  recordingVersion: RecordingVersion;
  versionQualifier: string;
  versionAwareKey: string;
  normalizedMatchKey: string;
  identityConfidence: number;
  identityStatus: IdentityStatus;
}

const SPOTIFY_URI_RE = /^spotify:track:([A-Za-z0-9]+)$/i;
const SPOTIFY_OPEN_URL_RE = /^https?:\/\/open\.spotify\.com\/track\/([A-Za-z0-9]+)/i;
const SPOTIFY_BASE62_RE = /^[A-Za-z0-9]{22}$/;

export function isSpotifyTrackUri(raw?: string | null): boolean {
  if (!raw) return false;
  return SPOTIFY_URI_RE.test(raw.trim());
}

export function extractSpotifyBase62Id(raw?: string | null): string | undefined {
  if (!raw) return undefined;
  const trimmed = raw.trim();
  const uriMatch = trimmed.match(SPOTIFY_URI_RE);
  if (uriMatch?.[1]) return uriMatch[1];
  const urlMatch = trimmed.match(SPOTIFY_OPEN_URL_RE);
  if (urlMatch?.[1]) return urlMatch[1];
  if (SPOTIFY_BASE62_RE.test(trimmed)) return trimmed;
  return undefined;
}

export function normalizeSpotifyUri(raw?: string | null): string | undefined {
  const id = extractSpotifyBase62Id(raw);
  return id ? `spotify:track:${id}` : undefined;
}

export function slugifyPart(raw?: string | null, fallback = 'unknown'): string {
  const cleaned = (raw || '')
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '');
  return cleaned || fallback;
}

export function buildDeterministicTrackId(
  title?: string | null,
  artist?: string | null,
  prefix = 'trk'
): string {
  const titleSlug = slugifyPart(title, 'untitled').slice(0, 48);
  const artistSlug = slugifyPart(artist, 'unknown').slice(0, 36);
  return `${prefix}:${artistSlug}::${titleSlug}`;
}

const TM_RECORDING_RE = /^tm_recording_[a-z0-9]{12,32}$/i;

export function isTmRecordingId(raw?: string | null): boolean {
  if (!raw) return false;
  return TM_RECORDING_RE.test(raw.trim());
}

const PLATFORM_ALIAS_MAP: Record<string, SupportedPlatform> = {
  'com.spotify.music': 'spotify',
  'spotify': 'spotify',
  'com.afmobi.boomplay': 'boomplay',
  'com.boomplay.music': 'boomplay',
  'boomplay': 'boomplay',
  'com.audiomack': 'audiomack',
  'audiomack': 'audiomack',
  'com.google.android.apps.youtube.music': 'youtube_music',
  'com.google.android.youtube': 'youtube_music',
  'youtube_music': 'youtube_music',
  'youtubemusic': 'youtube_music',
  'ytm': 'youtube_music',
  'com.apple.android.music': 'apple_music',
  'apple_music': 'apple_music',
  'applemusic': 'apple_music',
  'deezer.android.app': 'deezer',
  'deezer': 'deezer',
  'com.soundcloud.android': 'soundcloud',
  'soundcloud': 'soundcloud',
  'tunemind_inapp': 'tunemind_inapp',
  'tunemind_preview': 'tunemind_inapp',
  'tunemind': 'tunemind_inapp',
  'com.tunemind.app': 'tunemind_inapp'
};

export function normalizePlatform(raw?: string | null): SupportedPlatform {
  const clean = (raw || '').trim().toLowerCase();
  if (!clean || clean === 'unknown' || clean === 'unknown_player' || clean === 'music_player' || clean === 'music app') {
    return 'unknown';
  }
  if (PLATFORM_ALIAS_MAP[clean]) return PLATFORM_ALIAS_MAP[clean];
  if (clean.includes('spotify')) return 'spotify';
  if (clean.includes('boomplay')) return 'boomplay';
  if (clean.includes('audiomack')) return 'audiomack';
  if (clean.includes('youtube')) return 'youtube_music';
  if (clean.includes('apple')) return 'apple_music';
  if (clean.includes('deezer')) return 'deezer';
  if (clean.includes('soundcloud')) return 'soundcloud';
  if (clean.includes('tunemind')) return 'tunemind_inapp';
  return 'other';
}

export function getPlatformDisplayName(raw?: string | null): string | null {
  switch (normalizePlatform(raw)) {
    case 'spotify': return 'Spotify';
    case 'boomplay': return 'Boomplay';
    case 'audiomack': return 'Audiomack';
    case 'youtube_music': return 'YouTube Music';
    case 'apple_music': return 'Apple Music';
    case 'deezer': return 'Deezer';
    case 'soundcloud': return 'SoundCloud';
    case 'tunemind_inapp': return 'TuneMind';
    case 'other':
    case 'unknown':
    default:
      return null;
  }
}

export interface RecordingVersionInfo {
  version: RecordingVersion;
  qualifier: string;
}

const VERSION_TAG_PATTERNS: Array<{ version: RecordingVersion; regex: RegExp }> = [
  { version: 'live', regex: /\b(live(\s+at\b|\s+in\b|\s+from\b|\s+version|\s+session)?|unplugged)\b/i },
  { version: 'acoustic', regex: /\b(acoustic|stripped(\s+version)?)\b/i },
  { version: 'remix', regex: /\b(remix|rmx|vip\s*mix|club\s*mix|dub\s*mix|bootleg|rework)\b/i },
  { version: 'cover', regex: /\b(cover|tribute\s+to)\b/i },
  { version: 'instrumental', regex: /\b(instrumental|karaoke)\b/i },
  { version: 'sped_up', regex: /\b(sped\s*up|nightcore)\b/i },
  { version: 'slowed', regex: /\b(slowed(\s*\+?\s*reverb)?)\b/i },
  { version: 'remaster', regex: /\b((\d{4}\s+)?remaster(ed)?)\b/i },
  { version: 'radio_edit', regex: /\b(radio\s+edit|single\s+version)\b/i },
  { version: 'deluxe', regex: /\b(deluxe(\s+edition)?)\b/i }
];

function normalizeVersionLiteral(raw?: string | null): RecordingVersion | null {
  const clean = (raw || '').trim().toLowerCase().replace(/[\s-]+/g, '_');
  const allowed: RecordingVersion[] = [
    'studio', 'live', 'remix', 'acoustic', 'remaster', 'cover',
    'radio_edit', 'deluxe', 'instrumental', 'sped_up', 'slowed', 'unknown'
  ];
  return (allowed as string[]).includes(clean) ? (clean as RecordingVersion) : null;
}

export function extractRecordingVersionInfo(
  title?: string | null,
  album?: string | null,
  explicitVersion?: RecordingVersion | string | null
): RecordingVersionInfo {
  const explicit = normalizeVersionLiteral(explicitVersion);
  const rawTitle = (title || '').trim();
  if (!rawTitle && (!explicit || explicit === 'unknown')) {
    return { version: 'unknown', qualifier: '' };
  }

  // Extract modifier clauses inside (), [], or after " - " while ignoring pure featuring clauses
  const modifierSegments: string[] = [];
  const bracketMatches = rawTitle.matchAll(/[\(\[]([^\)\]]+)[\)\]]/g);
  for (const m of bracketMatches) {
    const inner = (m[1] || '').trim();
    if (inner && !/^(feat\.?|ft\.?|featuring|with|explicit|clean|official\s+(audio|video|lyric.*)|audio|video)\b/i.test(inner)) {
      modifierSegments.push(inner);
    }
  }
  const dashMatch = rawTitle.match(/\s+-\s+(.+)$/);
  if (dashMatch?.[1]) {
    const seg = dashMatch[1].trim();
    if (seg && !/^(explicit|clean|official\s+(audio|video|lyric.*)|audio|video)\b/i.test(seg)) {
      modifierSegments.push(seg);
    }
  }

  for (const seg of modifierSegments) {
    for (const rule of VERSION_TAG_PATTERNS) {
      if (rule.regex.test(seg)) {
        const qualifier = slugifyPart(seg, rule.version).slice(0, 48);
        return { version: explicit && explicit !== 'unknown' ? explicit : rule.version, qualifier };
      }
    }
  }

  if (album && /\blive\b/i.test(album) && !/\balive\b/i.test(album)) {
    return { version: explicit && explicit !== 'unknown' ? explicit : 'live', qualifier: 'live_album' };
  }

  if (explicit && explicit !== 'unknown') {
    return { version: explicit, qualifier: explicit === 'studio' ? '' : explicit };
  }

  return { version: 'studio', qualifier: '' };
}

/**
 * Strips featuring tags & bracket/dash modifiers for base title matching,
 * keeping existing callers backwards-compatible.
 */
export function buildNormalizedMatchKey(
  title?: string | null,
  artist?: string | null
): string {
  const cleanTitle = (title || '')
    .trim()
    .toLowerCase()
    .replace(/\s*\([^)]*\)/g, '')
    .replace(/\s*\[[^\]]*\]/g, '')
    .replace(/\s+(feat\.?|ft\.?|featuring|with)\s+.*$/i, '')
    .replace(/\s+-\s+((\d{4}\s+)?remaster(ed)?|radio edit|single version|live|deluxe|acoustic|explicit|clean|remix|instrumental).*$/i, '')
    .replace(/[^a-z0-9]+/g, ' ')
    .trim();
  const rawPrimary = (artist || '')
    .trim()
    .toLowerCase()
    .split(/\s*(?:,|&|;|\/|feat\.?|ft\.?|featuring|\bx\b|\bwith\b)\s*/)[0] || '';
  const cleanArtist = rawPrimary.replace(/[^a-z0-9]+/g, ' ').trim();
  const finalArtist = cleanArtist && cleanArtist !== 'unknown artist' && cleanArtist !== 'unknown' ? cleanArtist : '';
  return `${cleanTitle}|${finalArtist}`;
}

/**
 * Version-aware match key: separates Studio vs Live vs Remix vs Acoustic vs Cover vs Remaster
 * so different versions of the same composition are never accidentally merged.
 */
export function buildVersionAwareMatchKey(
  title?: string | null,
  artist?: string | null,
  album?: string | null,
  explicitVersion?: RecordingVersion | string | null
): { key: string; version: RecordingVersion; qualifier: string } {
  const baseKey = buildNormalizedMatchKey(title, artist);
  const { version, qualifier } = extractRecordingVersionInfo(title, album, explicitVersion);
  if (version === 'studio' || version === 'unknown') {
    return { key: `${baseKey}|v=${version}`, version, qualifier: '' };
  }
  const qualPart = qualifier ? `|q=${qualifier}` : '';
  return { key: `${baseKey}|v=${version}${qualPart}`, version, qualifier };
}

export function buildTmRecordingIdFromKey(seedKey: string): string {
  const hash = crypto.createHash('sha256').update(`tm_rec_v1|${seedKey}`).digest('hex').slice(0, 24);
  return `tm_recording_${hash}`;
}

const UI_LIST_KEY_PREFIXES = [
  'hist_',
  'sp_like_',
  'sp_pl_',
  'sp_seed_',
  'vault_',
  'cap_',
  'fy_',
  'np_',
  'search_',
  'rec_'
];

function isEphemeralUiListKey(rawId: string): boolean {
  const lower = rawId.trim().toLowerCase();
  return UI_LIST_KEY_PREFIXES.some(prefix => lower.startsWith(prefix));
}

/**
 * Resolves a deterministic canonical recording identity (tm_recording_...) alongside
 * legacy `trackId` and optional `spotifyUri`.
 * - Never overloads spotifyUri with non-Spotify IDs or arbitrary slugs.
 * - Never merges distinct recording versions (Live, Remix, Acoustic, Remaster, Cover).
 * - Rejects ephemeral UI Compose list keys (`hist_...`, `sp_like_...`, `vault_...`, etc.).
 */
export function resolveCanonicalTrackIdentity(input: TrackIdentityInput): CanonicalTrackIdentity {
  const rawRecId = (input.recordingId || '').trim();
  const rawTrackId = (input.trackId || '').trim();
  const rawSpotifyUri = (input.spotifyUri || '').trim();
  const rawTitle = (input.title || '').trim();
  const rawArtist = (input.artist || '').trim();
  const rawIsrc = (input.isrc || '').trim().toUpperCase();

  const resolvedSpotifyUri =
    normalizeSpotifyUri(rawSpotifyUri) ||
    normalizeSpotifyUri(rawTrackId);

  let resolvedTrackId = '';
  if (rawTrackId && !isEphemeralUiListKey(rawTrackId)) {
    const asSpotifyId = extractSpotifyBase62Id(rawTrackId);
    if (rawTrackId.startsWith('spotify:track:') && asSpotifyId) {
      resolvedTrackId = asSpotifyId;
    } else if (rawTrackId.startsWith('http://') || rawTrackId.startsWith('https://')) {
      resolvedTrackId = asSpotifyId || buildDeterministicTrackId(rawTitle, rawArtist, input.prefix || 'trk');
    } else {
      resolvedTrackId = rawTrackId;
    }
  } else if (resolvedSpotifyUri) {
    resolvedTrackId = extractSpotifyBase62Id(resolvedSpotifyUri) || resolvedSpotifyUri;
  } else {
    resolvedTrackId = buildDeterministicTrackId(rawTitle, rawArtist, input.prefix || 'trk');
  }

  const normalizedMatchKey = buildNormalizedMatchKey(rawTitle, rawArtist);
  const versionInfo = buildVersionAwareMatchKey(rawTitle, rawArtist, input.album, input.recordingVersion);

  const hasTitle = Boolean(rawTitle);
  const hasRealArtist = Boolean(rawArtist && !/^unknown(\s+artist)?$/i.test(rawArtist));
  let canonicalRecordingId: string;
  let identityConfidence: number;
  let identityStatus: IdentityStatus;

  if (isTmRecordingId(rawRecId)) {
    canonicalRecordingId = rawRecId.toLowerCase();
    identityConfidence = rawIsrc ? 0.98 : hasTitle && hasRealArtist ? 0.90 : 0.78;
    identityStatus = identityConfidence >= 0.9 ? 'verified' : 'provisional';
  } else if (isTmRecordingId(rawTrackId)) {
    canonicalRecordingId = rawTrackId.toLowerCase();
    identityConfidence = rawIsrc ? 0.98 : hasTitle && hasRealArtist ? 0.90 : 0.78;
    identityStatus = identityConfidence >= 0.9 ? 'verified' : 'provisional';
  } else if (rawIsrc) {
    canonicalRecordingId = buildTmRecordingIdFromKey(`isrc:${rawIsrc}|v=${versionInfo.version}`);
    identityConfidence = 0.97;
    identityStatus = 'verified';
  } else if (hasTitle) {
    canonicalRecordingId = buildTmRecordingIdFromKey(versionInfo.key);
    identityConfidence = hasRealArtist && resolvedSpotifyUri ? 0.93 : hasRealArtist ? 0.84 : 0.62;
    identityStatus = identityConfidence >= 0.88 ? 'verified' : hasRealArtist ? 'provisional' : 'ambiguous';
  } else if (resolvedSpotifyUri) {
    canonicalRecordingId = buildTmRecordingIdFromKey(`spotify:${resolvedSpotifyUri}`);
    identityConfidence = 0.80;
    identityStatus = 'provisional';
  } else {
    canonicalRecordingId = buildTmRecordingIdFromKey(`ext:${resolvedTrackId}`);
    identityConfidence = 0.50;
    identityStatus = 'ambiguous';
  }

  return {
    recordingId: canonicalRecordingId,
    trackId: resolvedTrackId,
    spotifyUri: resolvedSpotifyUri,
    canonicalTitle: rawTitle || 'Unknown Track',
    primaryArtistName: rawArtist || 'Unknown Artist',
    recordingVersion: versionInfo.version,
    versionQualifier: versionInfo.qualifier,
    versionAwareKey: versionInfo.key,
    normalizedMatchKey,
    identityConfidence,
    identityStatus
  };
}

export function coerceNonNegativePlayCount(value: unknown): number {
  const n = Number(value ?? 0);
  if (!Number.isFinite(n) || n <= 0) return 0;
  return Math.floor(n);
}
