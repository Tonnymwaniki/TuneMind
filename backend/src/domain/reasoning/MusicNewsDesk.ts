import { fetchOpenMusicCharts, searchOpenMusicCatalog } from '../../api/v1/musicProfiles';
import { normalizeCacheKey, TtlCache } from '../../lib/ttlCache';
import type { ChatRichTrackCard } from './GeminiChatAgentService';
import { extractSongMentionsFromText, sourceUrl } from './MusicResearch';

interface CachedIdolCatalogSnapshot {
  artistName: string;
  artistImageUrl: string | null;
  latestTitle: string | null;
  latestDate: string | null;
  latestCover: string | null;
  latestLink: string | null;
  latestPreview: string | null;
  recordType: string;
}

// Public-only Deezer artist avatar + latest release cache (never stores personal plays/hooks!)
const idolCatalogCache = new TtlCache<CachedIdolCatalogSnapshot | null>(
  'idol-catalog',
  45 * 60 * 1000, // 45 min
  500
);

export interface ChatVerifiedSource {
  title: string;
  domain: string;
  url: string;
}

export type NewsWireCategory = 'NEW DROP' | 'TOUR ALERT' | 'CHART MOVER' | 'COLLAB' | 'INDUSTRY';

export interface ChatNewsWireCard {
  id: string;
  category: NewsWireCategory;
  published_date: string;
  headline: string;
  takeaway: string;
  full_brief?: string;
  source_name: string;
  source_url?: string;
  source_count: number;
  sources?: ChatVerifiedSource[];
  related_track?: ChatRichTrackCard | null;
  personal_hook?: string | null;
}

export type IdolPulseBadge = 'NEW SINGLE' | 'NEW ALBUM' | 'ON TOUR' | 'TRENDING' | 'QUIET WEEK';

export interface ChatIdolPulseCard {
  artist: string;
  artist_image_url?: string | null;
  status_badge: IdolPulseBadge;
  headline: string;
  headline_date?: string | null;
  latest_drop_title?: string | null;
  latest_drop_date?: string | null;
  latest_drop_cover_url?: string | null;
  latest_drop_link?: string | null;
  latest_drop_preview_url?: string | null;
  personal_plays?: number;
  personal_hook?: string | null;
  source_name?: string | null;
  source_url?: string | null;
}

interface RssFeedSpec {
  name: string;
  url: string;
  regions: Array<'global' | 'ke' | 'ng' | 'africa' | 'us' | 'gb'>;
}

interface ParsedRssItem {
  title: string;
  link: string;
  pubDateMs: number;
  pubDateLabel: string;
  summary: string;
  sourceName: string;
  regions: RssFeedSpec['regions'];
}

const MUSIC_RSS_FEEDS: RssFeedSpec[] = [
  { name: 'Music In Africa', url: 'https://www.musicinafrica.net/rss.xml', regions: ['ke', 'ng', 'africa', 'global'] },
  { name: 'OkayAfrica', url: 'https://www.okayafrica.com/feeds/feed.rss', regions: ['ke', 'ng', 'africa', 'global'] },
  { name: 'Billboard', url: 'https://www.billboard.com/feed/', regions: ['global', 'us', 'gb'] },
  { name: 'Pitchfork', url: 'https://pitchfork.com/feed/feed-news/rss', regions: ['global', 'us', 'gb'] },
  { name: 'NME', url: 'https://www.nme.com/news/music/feed', regions: ['global', 'gb', 'us'] },
  { name: 'Rolling Stone', url: 'https://www.rollingstone.com/music/music-news/feed/', regions: ['global', 'us', 'gb'] }
];

const FEED_CACHE_TTL_MS = 10 * 60 * 1000;
let cachedWireItems: { fetchedAtMs: number; items: ParsedRssItem[] } | null = null;

function decodeHtmlEntities(raw: string): string {
  return raw
    .replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1')
    .replace(/<[^>]+>/g, ' ')
    .replace(/&amp;/gi, '&')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;|&#x27;/gi, "'")
    .replace(/&rsquo;|&#8217;/gi, '’')
    .replace(/&lsquo;|&#8216;/gi, '‘')
    .replace(/&rdquo;|&#8221;/gi, '”')
    .replace(/&ldquo;|&#8220;/gi, '“')
    .replace(/&mdash;|&#8212;/gi, '—')
    .replace(/&ndash;|&#8211;/gi, '–')
    .replace(/&nbsp;|&#160;/gi, ' ')
    .replace(/&#(\d+);/g, (_m, n) => {
      const code = Number(n);
      return Number.isFinite(code) && code > 31 && code < 0x10ffff ? String.fromCodePoint(code) : '';
    })
    .replace(/\s+/g, ' ')
    .trim();
}

function extractTag(block: string, tag: string): string {
  const re = new RegExp(`<${tag}(?:\\s[^>]*)?>([\\s\\S]*?)<\\/${tag}>`, 'i');
  const m = re.exec(block);
  return m ? decodeHtmlEntities(m[1]) : '';
}

function extractAtomLink(block: string): string {
  const direct = extractTag(block, 'link');
  if (direct && /^https:\/\//i.test(direct)) return direct;
  const hrefMatch = /<link\b[^>]*href=["'](https:\/\/[^"']+)["'][^>]*>/i.exec(block);
  return hrefMatch ? hrefMatch[1].trim() : '';
}

export function formatShortNewsDate(ms: number): string {
  if (!Number.isFinite(ms) || ms <= 0) return 'Recent';
  const d = new Date(ms);
  const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  return `${months[d.getUTCMonth()]} ${d.getUTCDate()}`;
}

export function parseRssXmlItems(xml: string, feed: RssFeedSpec, maxItems = 12): ParsedRssItem[] {
  if (!xml || xml.length < 40) return [];
  const items: ParsedRssItem[] = [];
  const blocks = xml.match(/<(?:item|entry)\b[\s\S]*?<\/(?:item|entry)>/gi) || [];
  for (const block of blocks) {
    if (items.length >= maxItems) break;
    const title = extractTag(block, 'title');
    const rawLink = extractAtomLink(block);
    const link = sourceUrl(rawLink);
    if (!title || title.length < 8 || !link) continue;

    const rawDate =
      extractTag(block, 'pubDate') ||
      extractTag(block, 'published') ||
      extractTag(block, 'updated') ||
      extractTag(block, 'dc:date');
    const parsedMs = rawDate ? Date.parse(rawDate) : NaN;
    const pubDateMs = Number.isFinite(parsedMs) ? parsedMs : Date.now();
    const rawDesc =
      extractTag(block, 'description') ||
      extractTag(block, 'summary') ||
      extractTag(block, 'content:encoded') ||
      '';
    const summary = rawDesc.replace(/The post .*? appeared first on .*?\.?$/i, '').trim();

    items.push({
      title: title.slice(0, 150),
      link,
      pubDateMs,
      pubDateLabel: formatShortNewsDate(pubDateMs),
      summary: summary.slice(0, 420),
      sourceName: feed.name,
      regions: feed.regions
    });
  }
  return items;
}

export function classifyNewsCategory(title: string, summary: string): NewsWireCategory {
  const hay = `${title} ${summary}`.toLowerCase();
  if (/\b(tour|concert|festival|coachella|live dates|stadium|tickets|headline set|residency|show in|world tour)\b/.test(hay)) {
    return 'TOUR ALERT';
  }
  if (/\b(chart|hot 100|billboard 200|no\.?\s*1|number one|top 10|debuts at|breaks record|milestone|streams)\b/.test(hay)) {
    return 'CHART MOVER';
  }
  if (/\b(collab|feat\.|featuring|teams up|joins forces|duet|remix|reunite)\b/.test(hay)) {
    return 'COLLAB';
  }
  if (/\b(new song|new single|new album|drops|releases|unveils|video|ep|lp|tracklist|debut single|listen to|shares)\b/.test(hay)) {
    return 'NEW DROP';
  }
  return 'INDUSTRY';
}

function buildCrispTakeaway(title: string, summary: string, sourceName: string): string {
  const clean = summary.trim();
  if (!clean || clean.toLowerCase() === title.toLowerCase()) {
    return `Reported by ${sourceName}. Tap Read full brief for context.`;
  }
  const firstSentence = clean.split(/(?<=[.!?])\s+/)[0] || clean;
  if (firstSentence.length <= 145) return firstSentence;
  return `${firstSentence.slice(0, 140).trimEnd()}…`;
}

export function extractDomainLabel(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\./i, '');
  } catch {
    return 'source';
  }
}

export function toVerifiedSourcesFromUrls(urls: string[]): ChatVerifiedSource[] {
  const seen = new Set<string>();
  const out: ChatVerifiedSource[] = [];
  for (const raw of urls) {
    const safe = sourceUrl(raw);
    if (!safe) continue;
    const domain = extractDomainLabel(safe);
    if (seen.has(safe)) continue;
    seen.add(safe);
    out.push({ title: domain, domain, url: safe });
  }
  return out;
}

async function fetchAllMusicRssItems(signal?: AbortSignal): Promise<ParsedRssItem[]> {
  if (process.env.JEST_WORKER_ID && !process.env.TUNEMIND_ALLOW_RSS_IN_TEST) {
    return [];
  }
  const now = Date.now();
  if (cachedWireItems && now - cachedWireItems.fetchedAtMs < FEED_CACHE_TTL_MS && cachedWireItems.items.length > 0) {
    return cachedWireItems.items;
  }

  const settled = await Promise.all(
    MUSIC_RSS_FEEDS.map(async (feed) => {
      try {
        const timeout = AbortSignal.timeout(3_400);
        const combined = signal ? AbortSignal.any([signal, timeout]) : timeout;
        const resp = await fetch(feed.url, {
          signal: combined,
          headers: {
            'User-Agent': 'TuneMindMusicDesk/1.0 (+https://tunemind.co)',
            Accept: 'application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8'
          }
        });
        if (!resp.ok) return [] as ParsedRssItem[];
        const xml = await resp.text();
        return parseRssXmlItems(xml, feed, 10);
      } catch {
        return [] as ParsedRssItem[];
      }
    })
  );

  const merged = settled
    .flat()
    .sort((a, b) => b.pubDateMs - a.pubDateMs);

  // Deduplicate near-identical headlines across outlets
  const seenTitles = new Set<string>();
  const unique: ParsedRssItem[] = [];
  for (const item of merged) {
    const key = item.title.toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim().slice(0, 60);
    if (!key || seenTitles.has(key)) continue;
    seenTitles.add(key);
    unique.push(item);
  }

  if (unique.length > 0) {
    cachedWireItems = { fetchedAtMs: now, items: unique };
  }
  return unique;
}

function normalizeRegion(raw?: string): 'global' | 'ke' | 'ng' | 'us' | 'gb' {
  const s = String(raw || 'global').trim().toLowerCase();
  if (s === 'ke' || s === 'kenya' || s === 'east africa') return 'ke';
  if (s === 'ng' || s === 'nigeria' || s === 'west africa') return 'ng';
  if (s === 'gb' || s === 'uk' || s === 'united kingdom') return 'gb';
  if (s === 'us' || s === 'usa' || s === 'united states') return 'us';
  return 'global';
}

export async function fetchBreakingMusicWire(params: {
  region?: string;
  query?: string;
  artists?: string[];
  userPlaysByArtist?: Map<string, number>;
  limit?: number;
  hydrateTracks?: boolean;
  signal?: AbortSignal;
}): Promise<ChatNewsWireCard[]> {
  const region = normalizeRegion(params.region);
  const limit = Math.min(8, Math.max(1, params.limit ?? 5));
  const items = await fetchAllMusicRssItems(params.signal);
  const queryTerms = String(params.query || '')
    .toLowerCase()
    .split(/[^a-z0-9]+/)
    .filter((w) => w.length >= 3 && !['music', 'news', 'today', 'latest', 'trending', 'breaking', 'update', 'updates', 'brief', 'briefing'].includes(w));
  const artistNames = (params.artists || []).map((a) => a.trim()).filter(Boolean);

  const scored = items.map((item) => {
    const hay = `${item.title} ${item.summary}`.toLowerCase();
    let score = 0;
    if (region === 'ke' || region === 'ng') {
      if (item.regions.includes(region) || item.regions.includes('africa')) score += 4;
      if (/\b(kenya|nairobi|east africa|sauti sol|bien|nyashinski|wakadinali|bongo|gengetone|afrobeats|burna boy|wizkid|davido|tems|rema|ayra starr|asake|diamond platnumz)\b/.test(hay)) {
        score += 6;
      }
    } else if (item.regions.includes(region)) {
      score += 2;
    }

    let matchedArtist: string | null = null;
    for (const artist of artistNames) {
      if (hay.includes(artist.toLowerCase())) {
        score += 10;
        matchedArtist = artist;
        break;
      }
    }
    for (const term of queryTerms) {
      if (hay.includes(term)) score += 5;
    }

    const ageHours = Math.max(0, (Date.now() - item.pubDateMs) / 3_600_000);
    score += Math.max(0, 5 - ageHours / 24);
    return { item, score, matchedArtist };
  });

  scored.sort((a, b) => b.score - a.score || b.item.pubDateMs - a.item.pubDateMs);

  // Pick diverse outlets when building general breaking wire
  const chosen: typeof scored = [];
  const perOutlet = new Map<string, number>();
  for (const row of scored) {
    if (chosen.length >= limit) break;
    const used = perOutlet.get(row.item.sourceName) || 0;
    if (used >= 2 && queryTerms.length === 0 && artistNames.length === 0) continue;
    perOutlet.set(row.item.sourceName, used + 1);
    chosen.push(row);
  }
  if (chosen.length < limit) {
    for (const row of scored) {
      if (chosen.length >= limit) break;
      if (!chosen.includes(row)) chosen.push(row);
    }
  }

  const cards = await Promise.all(
    chosen.map(async ({ item, matchedArtist }, idx): Promise<ChatNewsWireCard> => {
      const category = classifyNewsCategory(item.title, item.summary);
      let personalHook: string | null = null;
      if (params.userPlaysByArtist && params.userPlaysByArtist.size > 0) {
        if (matchedArtist) {
          const plays = params.userPlaysByArtist.get(matchedArtist.toLowerCase());
          if (plays && plays > 0) personalHook = `You played ${matchedArtist} ${plays}× in TuneMind`;
        } else {
          const hay = `${item.title} ${item.summary}`.toLowerCase();
          for (const [artistKey, plays] of params.userPlaysByArtist.entries()) {
            if (artistKey.length >= 3 && plays >= 2 && hay.includes(artistKey)) {
              const display = artistKey.replace(/\b\w/g, (c) => c.toUpperCase());
              personalHook = `You played ${display} ${plays}× in TuneMind`;
              break;
            }
          }
        }
      }

      let relatedTrack: ChatRichTrackCard | null = null;
      if (params.hydrateTracks && idx < 2 && (category === 'NEW DROP' || category === 'COLLAB' || category === 'CHART MOVER')) {
        const mentions = extractSongMentionsFromText(`${item.title}. ${item.summary}`, 1);
        if (mentions[0]) {
          try {
            const cat = await Promise.race([
              searchOpenMusicCatalog(mentions[0].title, 'track', mentions[0].artist, 3, false, 0, false),
              new Promise<null>((resolve) => setTimeout(() => resolve(null), 1_600))
            ]);
            const hit = cat?.tracks?.[0];
            if (hit) {
              relatedTrack = {
                title: hit.title,
                artist: hit.artist,
                album: hit.album || undefined,
                album_art_url: hit.albumArtUrl || undefined,
                genre: hit.genre || undefined,
                track_id: hit.trackId || undefined,
                spotify_uri: hit.spotifyUri || undefined,
                ytm_video_id: hit.ytmVideoId || undefined,
                preview_url: hit.previewUrl || undefined,
                duration_ms: hit.durationMs || undefined,
                provider_links: [hit.deezerUrl, hit.itunesUrl, hit.spotifyUrl].filter((u): u is string => Boolean(u))
              };
            }
          } catch {
            // Non-fatal
          }
        }
      }

      const sourceObj: ChatVerifiedSource = {
        title: `${item.sourceName} — ${item.title.slice(0, 64)}`,
        domain: extractDomainLabel(item.link),
        url: item.link
      };

      return {
        id: `wire_${idx}_${Math.abs(hashString(item.link))}`,
        category,
        published_date: item.pubDateLabel,
        headline: item.title,
        takeaway: buildCrispTakeaway(item.title, item.summary, item.sourceName),
        full_brief: item.summary || item.title,
        source_name: item.sourceName,
        source_url: item.link,
        source_count: 1,
        sources: [sourceObj],
        related_track: relatedTrack,
        personal_hook: personalHook
      };
    })
  );

  return cards;
}

export async function buildIdolPulseCards(params: {
  artists: string[];
  userPlaysByArtist?: Map<string, number>;
  signal?: AbortSignal;
}): Promise<ChatIdolPulseCard[]> {
  const uniqueNames = Array.from(
    new Set(
      params.artists
        .map((a) => String(a || '').replace(/\s+/g, ' ').trim())
        .filter((a) => a.length >= 2 && a.length <= 60)
    )
  ).slice(0, 5);
  if (uniqueNames.length === 0) return [];

  const rssItems = await fetchAllMusicRssItems(params.signal).catch(() => [] as ParsedRssItem[]);
  const nowMs = Date.now();

  const cards = await Promise.all(
    uniqueNames.map(async (name): Promise<ChatIdolPulseCard> => {
      const lowerName = name.toLowerCase();
      const personalPlays = params.userPlaysByArtist?.get(lowerName) || 0;
      const personalHook = personalPlays > 0 ? `You played ${name} ${personalPlays}× in TuneMind` : null;

      // Match live RSS wire story for this artist
      const newsHit = rssItems.find((item) =>
        `${item.title} ${item.summary}`.toLowerCase().includes(lowerName)
      );

      // Fetch artist avatar + latest Deezer release (public catalog cached 45m with stampede protection;
      // user-specific personalPlays & personalHook stay 100% live and uncached)
      let artistName = name;
      let artistImageUrl: string | null = null;
      let latestTitle: string | null = null;
      let latestDate: string | null = null;
      let latestCover: string | null = null;
      let latestLink: string | null = null;
      let latestPreview: string | null = null;
      let recordType = '';
      let daysAgo = 999;

      if (!process.env.JEST_WORKER_ID || process.env.TUNEMIND_ALLOW_RSS_IN_TEST) {
        const snapshot = await idolCatalogCache.getOrLoad(
          normalizeCacheKey(lowerName),
          async (): Promise<CachedIdolCatalogSnapshot | null> => {
            try {
              const timeout = AbortSignal.timeout(3_500);
              const sig = params.signal ? AbortSignal.any([params.signal, timeout]) : timeout;
              const lookupResp = await fetch(
                `https://api.deezer.com/search/artist?q=${encodeURIComponent(name)}&limit=5`,
                { signal: sig, redirect: 'error' }
              );
              if (!lookupResp.ok) return null;
              const lookupJson: any = await lookupResp.json();
              const cands: any[] = Array.isArray(lookupJson?.data) ? lookupJson.data : [];
              const exact = cands.find((c) => String(c?.name || '').trim().toLowerCase() === lowerName) || cands[0];
              if (!exact?.id) return null;

              let snapTitle: string | null = null;
              let snapDate: string | null = null;
              let snapCover: string | null = null;
              let snapLink: string | null = null;
              let snapPreview: string | null = null;
              let snapRecordType = '';

              const [albumsResp, topResp] = await Promise.all([
                fetch(`https://api.deezer.com/artist/${encodeURIComponent(String(exact.id))}/albums?limit=10`, {
                  signal: AbortSignal.timeout(3_000),
                  redirect: 'error'
                }).catch(() => null),
                fetch(`https://api.deezer.com/artist/${encodeURIComponent(String(exact.id))}/top?limit=1`, {
                  signal: AbortSignal.timeout(3_000),
                  redirect: 'error'
                }).catch(() => null)
              ]);

              if (albumsResp?.ok) {
                const albumsJson: any = await albumsResp.json();
                const albums: any[] = (Array.isArray(albumsJson?.data) ? albumsJson.data : [])
                  .filter((a: any) => typeof a?.release_date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(a.release_date))
                  .sort((a: any, b: any) => String(b.release_date).localeCompare(String(a.release_date)));
                const latest = albums[0];
                if (latest) {
                  snapTitle = String(latest.title || '');
                  snapDate = String(latest.release_date || '');
                  snapCover = typeof latest.cover_medium === 'string' ? latest.cover_medium : null;
                  snapLink = typeof latest.link === 'string' ? latest.link : null;
                  snapRecordType = String(latest.record_type || '').toLowerCase();
                }
              }
              if (topResp?.ok) {
                const topJson: any = await topResp.json();
                const topTrack = Array.isArray(topJson?.data) ? topJson.data[0] : null;
                if (typeof topTrack?.preview === 'string' && topTrack.preview.startsWith('https://')) {
                  snapPreview = topTrack.preview;
                }
              }

              return {
                artistName: String(exact.name || name),
                artistImageUrl: typeof exact.picture_medium === 'string' ? exact.picture_medium : null,
                latestTitle: snapTitle,
                latestDate: snapDate,
                latestCover: snapCover,
                latestLink: snapLink,
                latestPreview: snapPreview,
                recordType: snapRecordType
              };
            } catch {
              return null;
            }
          },
          {
            shouldCache: snap => snap !== null,
            bypass: Boolean(process.env.JEST_WORKER_ID)
          }
        );

        if (snapshot) {
          artistName = snapshot.artistName;
          artistImageUrl = snapshot.artistImageUrl;
          latestTitle = snapshot.latestTitle;
          latestDate = snapshot.latestDate;
          latestCover = snapshot.latestCover;
          latestLink = snapshot.latestLink;
          latestPreview = snapshot.latestPreview;
          recordType = snapshot.recordType;
          if (latestDate) {
            const relMs = Date.parse(latestDate);
            if (Number.isFinite(relMs)) {
              daysAgo = Math.max(0, Math.floor((nowMs - relMs) / 86_400_000));
            }
          }
        }
      }

      let statusBadge: IdolPulseBadge = 'QUIET WEEK';
      if (newsHit && classifyNewsCategory(newsHit.title, newsHit.summary) === 'TOUR ALERT') {
        statusBadge = 'ON TOUR';
      } else if (daysAgo <= 45) {
        statusBadge = recordType === 'album' || recordType === 'ep' ? 'NEW ALBUM' : 'NEW SINGLE';
      } else if (newsHit) {
        statusBadge = 'TRENDING';
      }

      const headline = newsHit
        ? newsHit.title
        : latestTitle
          ? `Latest catalog drop: "${latestTitle}" (${latestDate || 'recent'})`
          : `No breaking headlines on the music wire for ${artistName} this week.`;

      return {
        artist: artistName,
        artist_image_url: artistImageUrl,
        status_badge: statusBadge,
        headline,
        headline_date: newsHit ? newsHit.pubDateLabel : latestDate,
        latest_drop_title: latestTitle,
        latest_drop_date: latestDate,
        latest_drop_cover_url: latestCover,
        latest_drop_link: latestLink,
        latest_drop_preview_url: latestPreview,
        personal_plays: personalPlays > 0 ? personalPlays : undefined,
        personal_hook: personalHook,
        source_name: newsHit ? newsHit.sourceName : latestTitle ? 'Deezer Catalog' : null,
        source_url: newsHit ? newsHit.link : latestLink
      };
    })
  );

  return cards;
}

export async function buildSixtySecondMusicBrief(params: {
  region?: string;
  followedArtists?: string[];
  userPlaysByArtist?: Map<string, number>;
  signal?: AbortSignal;
}): Promise<{
  wireCards: ChatNewsWireCard[];
  idolCards: ChatIdolPulseCard[];
  chartMover: ChatRichTrackCard | null;
  sources: ChatVerifiedSource[];
}> {
  const region = normalizeRegion(params.region);
  const topPersonalArtists = params.userPlaysByArtist
    ? [...params.userPlaysByArtist.entries()]
        .sort((a, b) => b[1] - a[1])
        .slice(0, 3)
        .map(([name]) => name.replace(/\b\w/g, (c) => c.toUpperCase()))
    : [];
  const idolTargets = (params.followedArtists && params.followedArtists.length > 0)
    ? params.followedArtists.slice(0, 3)
    : topPersonalArtists;

  const [wireCards, chart, idolCards] = await Promise.all([
    fetchBreakingMusicWire({
      region,
      artists: idolTargets,
      userPlaysByArtist: params.userPlaysByArtist,
      limit: 3,
      hydrateTracks: true,
      signal: params.signal
    }),
    fetchOpenMusicCharts({ country: region === 'global' ? 'global' : region, limit: 3 }).catch(() => ({
      chartName: 'Live Charts',
      country: region,
      entries: []
    })),
    idolTargets.length > 0
      ? buildIdolPulseCards({
          artists: idolTargets,
          userPlaysByArtist: params.userPlaysByArtist,
          signal: params.signal
        })
      : Promise.resolve([] as ChatIdolPulseCard[])
  ]);

  const topEntry = chart.entries[0];
  let chartMover: ChatRichTrackCard | null = null;
  if (topEntry) {
    chartMover = {
      title: topEntry.title,
      artist: topEntry.artist,
      album: topEntry.album || undefined,
      album_art_url: topEntry.albumArtUrl || undefined,
      genre: topEntry.genre || undefined,
      track_id: topEntry.trackId || undefined,
      preview_url: topEntry.previewUrl || undefined,
      duration_ms: topEntry.durationMs ? Number(topEntry.durationMs) : undefined,
      provider_links: topEntry.url ? [topEntry.url] : undefined,
      reason: `#1 on ${chart.chartName}`
    };
  }

  const allCards = [...wireCards];
  if (topEntry) {
    allCards.splice(Math.min(1, allCards.length), 0, {
      id: `wire_chart_${topEntry.rank}_${Math.abs(hashString(topEntry.title + topEntry.artist))}`,
      category: 'CHART MOVER',
      published_date: formatShortNewsDate(Date.now()),
      headline: `"${topEntry.title}" by ${topEntry.artist} holds #1 on ${chart.chartName}`,
      takeaway: `Verified live chart leader right now in ${chart.country.toUpperCase()} · tap Play to hear it.`,
      full_brief: `${topEntry.title} by ${topEntry.artist}${topEntry.album ? ` (from ${topEntry.album})` : ''} currently ranks #1 on ${chart.chartName}.`,
      source_name: chart.chartName,
      source_url: topEntry.url || undefined,
      source_count: 1,
      sources: topEntry.url
        ? [{ title: chart.chartName, domain: extractDomainLabel(topEntry.url), url: topEntry.url }]
        : [],
      related_track: chartMover,
      personal_hook: null
    });
  }

  const sources: ChatVerifiedSource[] = [];
  const seen = new Set<string>();
  for (const c of allCards) {
    for (const s of c.sources || []) {
      if (!seen.has(s.url)) {
        seen.add(s.url);
        sources.push(s);
      }
    }
  }
  for (const idol of idolCards) {
    if (idol.source_url && !seen.has(idol.source_url)) {
      seen.add(idol.source_url);
      sources.push({
        title: `${idol.artist} · ${idol.source_name || 'Source'}`,
        domain: extractDomainLabel(idol.source_url),
        url: idol.source_url
      });
    }
  }

  return {
    wireCards: allCards.slice(0, 4),
    idolCards,
    chartMover,
    sources
  };
}

function hashString(input: string): number {
  let h = 0;
  for (let i = 0; i < input.length; i++) {
    h = ((h << 5) - h + input.charCodeAt(i)) | 0;
  }
  return h;
}
