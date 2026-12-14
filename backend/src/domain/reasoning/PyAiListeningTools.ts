import { getSupabaseAdminClient } from '../../config/supabase';
import { isPlaybackAdvertisement } from '../events/playbackAdvertisement';
import { forYouDay } from '../recommendation/ForYouCalendar';

const PERIODS = ['today', 'yesterday', 'last_7_days', 'previous_7_days', 'last_30_days', 'previous_30_days', 'all_time'] as const;
const MAX_PLAYS = 500;
const TIMEOUT_MS = 3500;
const period = { type: 'string', enum: PERIODS };
const titleField = { type: 'string', maxLength: 180 };
const artistField = { type: 'string', maxLength: 120 };

const readTool = (name: string, description: string, properties: object, required?: string[]) => ({
  name, description, parameters: { type: 'object', properties, additionalProperties: false, ...(required ? { required } : {}) }
});

export const pyAiListeningTools = [
  {
    name: 'read_listening_history',
    description: 'Read recent verified plays and a listening summary from the signed-in TuneMind account. Use for questions about what the listener actually played. Defaults to the last seven local calendar days.',
    parameters: { type: 'object', properties: { period }, additionalProperties: false }
  },
  {
    name: 'read_top_artists',
    description: 'Rank the listener’s artists from synced verified play events. Defaults to the last thirty local calendar days.',
    parameters: { type: 'object', properties: { period }, additionalProperties: false }
  },
  {
    name: 'read_song_card',
    description: 'Find a synced personal Song Card by exact song title and optional artist. Ask which artist if multiple recordings match. Can report verified play count, listening minutes, and Resting status.',
    parameters: {
      type: 'object',
      properties: { title: { type: 'string', maxLength: 180 }, artist: { type: 'string', maxLength: 120 } },
      required: ['title'], additionalProperties: false
    }
  }
  ,
  readTool('read_top_songs', 'Rank songs by verified plays in the requested period (today, yesterday, last_7_days, last_30_days, or all_time). Defaults to all_time for overall most-listened/most-played songs.', { period }),
  readTool('compare_listening_periods', 'Compare verified plays, distinct tracks and listening minutes in two local calendar periods.',
    { period, compare_period: period }, ['period', 'compare_period']),
  readTool('read_listening_patterns', 'Summarize verified plays by local day and hour, optionally for one artist.', { period, artist: artistField }),
  readTool('read_artist_journey', 'Read the observed listening timeline and top songs for a named artist from synced history.',
    { artist: artistField, period }, ['artist']),
  readTool('search_personal_songs', 'Search synced Song Cards by partial title or artist. A card is a listening record, not proof of a local file.',
    { title: titleField, artist: artistField }),
  readTool('find_forgotten_songs', 'Find previously replayed songs with an older last verified play. Indicates past repetition, not explicitly liked tracks.',
    { older_than_days: { type: 'integer', minimum: 14, maximum: 365 } }),
  readTool('read_synced_vault', 'Read explicit synced Fresh or Resting states and recovery progress. An empty synced result does not mean the handset screen is empty.',
    { state: { type: 'string', enum: ['fresh', 'resting'] }, title: titleField, artist: artistField }, ['state']),
  readTool('read_existing_for_you', 'Read the signed-in listener’s already generated For You picks for the current local day. Does not refresh or generate.',
    { mode: { type: 'string', enum: ['familiar', 'balanced', 'explore'] } })
].map(tool => ({ ...tool, execution: 'client' as const }));

export async function readPyAiVoiceContext(owner: string, timeZone: string, signal: AbortSignal) {
  const deadline = AbortSignal.any([signal, AbortSignal.timeout(2500)]);
  const [history, artists] = await Promise.allSettled([
    runPyAiListeningTool(owner, timeZone, 'read_listening_history', {}, deadline),
    runPyAiListeningTool(owner, timeZone, 'read_top_artists', {}, deadline)
  ]);
  return {
    ...(history.status === 'fulfilled' ? { recentListening: history.value } : {}),
    ...(artists.status === 'fulfilled' ? { topArtists: artists.value } : {})
  };
}

function field(value: unknown, max: number): string {
  return typeof value === 'string' ? value.trim().slice(0, max) : '';
}

function normalized(value: string): string {
  return value.normalize('NFKC').trim().toLowerCase();
}

function dateOffset(day: string, delta: number): string {
  const value = new Date(day + 'T00:00:00Z');
  value.setUTCDate(value.getUTCDate() + delta);
  return value.toISOString().slice(0, 10);
}

function sqlPattern(value: string): string {
  return value.replace(/[\\%_*]/g, '\\$&');
}

export async function runPyAiListeningTool(
  owner: string, timeZone: string, name: string, args: Record<string, unknown>, signal: AbortSignal
): Promise<object> {
  if (!owner || !pyAiListeningTools.some(tool => tool.name === name)) throw new Error('Tool unavailable');
  const db = getSupabaseAdminClient();
  if (!db) throw new Error('Listening library unavailable');
  const deadline = AbortSignal.any([signal, AbortSignal.timeout(TIMEOUT_MS)]);
  const suppliedTitle = field(args.title, 180);
  const suppliedArtist = field(args.artist, 120);
  if (name === 'read_synced_vault') {
    const state = args.state === 'fresh' ? 'FRESH' : args.state === 'resting' ? 'RESTING' : null;
    if (!state) return { status: 'state_required' };
    let query = db.from('user_song_vault_states')
      .select('title,artist,freshness_score,recovery_progress,status_label')
      .eq('user_id', owner).eq('current_state', state);
    if (suppliedTitle) query = query.ilike('title', `%${sqlPattern(suppliedTitle)}%`);
    if (suppliedArtist) query = query.ilike('artist', `%${sqlPattern(suppliedArtist)}%`);
    const { data, error } = await query.order('freshness_score', { ascending: false }).limit(6).abortSignal(deadline);
    if (error) throw new Error('Synced Vault lookup failed');
    const tracks = (data ?? []).filter(row => !isPlaybackAdvertisement(row)).map(row => ({
      title: field(row.title, 180), artist: field(row.artist, 120), freshnessPercent: row.freshness_score,
      recoveryPercent: Math.round(Number(row.recovery_progress) * 100), label: field(row.status_label, 80)
    }));
    return { source: 'synced_vault_only', state, status: tracks.length ? 'found' : 'no_synced_entries', tracks };
  }

  if (name === 'read_existing_for_you') {
    const day = forYouDay(timeZone, new Date());
    const { data, error } = await db.from('for_you_daily_drops').select('payload')
      .eq('user_id', owner).eq('drop_date', day + '@12AM').abortSignal(deadline).maybeSingle();
    if (error) throw new Error('Existing For You lookup failed');
    const rows: Record<string, unknown>[] = Array.isArray(data?.payload?.recommendations) ? data.payload.recommendations : [];
    const mode = field(args.mode, 20).toLowerCase();
    const tracks = rows.filter(row => row && typeof row === 'object' && !isPlaybackAdvertisement(row)).flatMap(row => {
      const subTier = field(row.subTier ?? row.sub_tier, 30).toLowerCase();
      const title = field(row.title, 180);
      return title && (!mode || mode === subTier) ? [{
        title, artist: field(row.artist, 120), mode: subTier, reason: field(row.reason ?? row.explanation, 240)
      }] : [];
    }).slice(0, mode ? 5 : 6);
    return { source: 'existing_for_you_drop', day, mode: mode || null,
      status: !data ? 'drop_not_generated' : tracks.length ? 'found' : 'no_picks_in_mode', tracks };
  }

  if (name === 'search_personal_songs' || name === 'find_forgotten_songs') {
    const olderDays = Number.isInteger(args.older_than_days) ? Math.min(365, Math.max(14, Number(args.older_than_days))) : 90;
    let query = db.from('track_cards').select('title,artist,verified_play_count,last_played_at,is_in_vault')
      .eq('user_id', owner);
    if (suppliedTitle) query = query.ilike('title', `%${sqlPattern(suppliedTitle)}%`);
    if (suppliedArtist) query = query.ilike('artist', `%${sqlPattern(suppliedArtist)}%`);
    if (name === 'find_forgotten_songs') {
      query = query.gte('verified_play_count', 2)
        .lt('last_played_at', dateOffset(forYouDay(timeZone, new Date()), -olderDays) + 'T00:00:00Z');
    }
    const { data, error } = await query.order('verified_play_count', { ascending: false })
      .order('last_played_at', { ascending: false, nullsFirst: false }).limit(8).abortSignal(deadline);
    if (error) throw new Error('Personal song search failed');
    return {
      source: 'synced_song_cards', ...(name === 'find_forgotten_songs' ? { olderThanDays: olderDays } : {}),
      tracks: (data ?? []).filter(row => !isPlaybackAdvertisement(row)).slice(0, 5).map(row => ({
        title: field(row.title, 180), artist: field(row.artist, 120), verifiedPlays: row.verified_play_count,
        lastPlayedDay: row.last_played_at ? forYouDay(timeZone, new Date(row.last_played_at)) : null, restingInVault: row.is_in_vault
      }))
    };
  }
  if (name === 'read_song_card') {
    const title = field(args.title, 180);
    const artist = field(args.artist, 120);
    if (!title) return { found: false, reason: 'title_required' };
    let query = db.from('track_cards')
      .select('title,artist,album,verified_play_count,total_listened_ms,last_played_at,is_in_vault')
      .eq('user_id', owner).ilike('title', sqlPattern(title));
    if (artist) query = query.ilike('artist', sqlPattern(artist));
    const { data, error } = await query.limit(12).abortSignal(deadline);
    if (error) throw new Error('Song Card lookup failed');
    const matches = (data ?? []).filter(row => !isPlaybackAdvertisement(row) &&
      normalized(row.title) === normalized(title) && (!artist || normalized(row.artist) === normalized(artist)));
    if (!matches.length) return { found: false, reason: 'no_synced_song_card' };
    if (matches.length > 1) return {
      found: false, reason: 'multiple_recordings',
      choices: matches.slice(0, 4).map(row => ({ title: field(row.title, 180), artist: field(row.artist, 120), album: field(row.album, 120) }))
    };
    const row = matches[0];
    return {
      found: true, source: 'synced_song_card', title: field(row.title, 180), artist: field(row.artist, 120),
      album: field(row.album, 120), verifiedPlays: row.verified_play_count,
      listenedMinutes: Math.round(row.total_listened_ms / 6000) / 10,
      lastPlayedDay: row.last_played_at ? forYouDay(timeZone, new Date(row.last_played_at)) : null,
      restingInVault: row.is_in_vault
    };
  }

  const requested = PERIODS.find(value => value === args.period);
  const window = requested ?? (name === 'read_top_songs' ? 'all_time' : ['read_top_artists', 'read_artist_journey'].includes(name) ? 'last_30_days' : 'last_7_days');
  if (window === 'all_time' && (name === 'read_top_songs' || name === 'read_top_artists')) {
    const { data, error } = await db.from('track_cards')
      .select('title,artist,verified_play_count,total_listened_ms,last_played_at')
      .eq('user_id', owner)
      .gt('verified_play_count', 0)
      .order('verified_play_count', { ascending: false })
      .limit(120)
      .abortSignal(deadline);
    if (error) throw new Error('All-time top lookup failed');
    const cleanRows = (data ?? []).filter(row => !isPlaybackAdvertisement(row));
    if (name === 'read_top_songs') {
      return {
        source: 'synced_song_cards_all_time',
        period: 'all_time',
        songs: cleanRows.slice(0, 8).map(row => ({
          title: field(row.title, 180),
          artist: field(row.artist, 120),
          verifiedPlays: Number(row.verified_play_count) || 0,
          minutes: Math.round((Number(row.total_listened_ms) || 0) / 6000) / 10
        }))
      };
    }
    const artistTotals = new Map<string, { artist: string; verifiedPlays: number; minutes: number }>();
    for (const row of cleanRows) {
      const a = field(row.artist, 120);
      if (!a) continue;
      const key = normalized(a);
      const cur = artistTotals.get(key) ?? { artist: a, verifiedPlays: 0, minutes: 0 };
      cur.verifiedPlays += Number(row.verified_play_count) || 0;
      cur.minutes += (Number(row.total_listened_ms) || 0) / 60000;
      artistTotals.set(key, cur);
    }
    const artists = [...artistTotals.values()]
      .sort((x, y) => y.verifiedPlays - x.verifiedPlays)
      .slice(0, 8)
      .map(a => ({ artist: a.artist, verifiedPlays: a.verifiedPlays, minutes: Math.round(a.minutes * 10) / 10 }));
    return { source: 'synced_song_cards_all_time', period: 'all_time', artists };
  }
  const effectiveWindow = window === 'all_time' ? 'last_30_days' : window;
  const now = new Date();
  const today = forYouDay(timeZone, now);
  const range = {
    today: [0, 0], yesterday: [-1, -1], last_7_days: [-6, 0], previous_7_days: [-13, -7],
    last_30_days: [-29, 0], previous_30_days: [-59, -30]
  } as const;
  async function readWindow(period: Exclude<typeof PERIODS[number], 'all_time'>, artist = '') {
  const [from, through] = range[period];
  const startDay = dateOffset(today, from);
  const endDay = dateOffset(today, through);
  // Read a UTC margin, then apply the handset's calendar to each row. This also covers DST days.
  let query = db!.from('track_play_events')
    .select('played_at,listened_ms,track_cards!inner(title,artist)')
    .eq('user_id', owner).eq('track_cards.user_id', owner).eq('was_skipped', false)
    .gte('played_at', dateOffset(startDay, -1) + 'T00:00:00Z')
    .lt('played_at', dateOffset(endDay, 2) + 'T00:00:00Z').lte('played_at', now.toISOString());
  if (artist) query = query.ilike('track_cards.artist', `%${sqlPattern(artist)}%`);
  const { data, error } = await query
    .order('played_at', { ascending: false }).order('play_event_id', { ascending: false })
    .limit(MAX_PLAYS + 1).abortSignal(deadline);
  if (error) throw new Error('Listening history lookup failed');
  const rows = data ?? [];
  const plays = rows.slice(0, MAX_PLAYS).flatMap(row => {
    const card = (Array.isArray(row.track_cards) ? row.track_cards[0] : row.track_cards) as
      { title: string; artist: string } | undefined;
    const day = forYouDay(timeZone, new Date(row.played_at));
    if (!card || day < startDay || day > endDay || isPlaybackAdvertisement(card)) return [];
    const title = field(card.title, 180);
    const artist = field(card.artist, 120);
    return title ? [{ title, artist, day, playedAt: row.played_at, listenedMs: Math.max(0, Number(row.listened_ms) || 0) }] : [];
  });
  const coverage = {
    source: 'synced_verified_plays', startDay, endDay, verifiedPlays: plays.length,
    limitedToMostRecent: rows.length > MAX_PLAYS
  };
  return { plays, coverage };
  }

  if (name === 'read_artist_journey' && !suppliedArtist) return { status: 'artist_required' };
  if (name === 'compare_listening_periods') {
    const secondRaw = PERIODS.find(value => value === args.compare_period);
    const second = secondRaw === 'all_time' ? undefined : secondRaw;
    if (!second || second === effectiveWindow) return { status: 'two_distinct_periods_required' };
    const slices = await Promise.all([readWindow(effectiveWindow), readWindow(second)]);
    return { periods: slices.map(({ plays, coverage }, index) => ({
      period: index === 0 ? effectiveWindow : second, ...coverage,
      distinctSongs: new Set(plays.map(play => JSON.stringify([normalized(play.title), normalized(play.artist)]))).size,
      listenedMinutes: Math.round(plays.reduce((sum, play) => sum + play.listenedMs, 0) / 6000) / 10
    })) };
  }
  const { plays, coverage } = await readWindow(effectiveWindow, suppliedArtist);
  if (name === 'read_listening_history') return {
    ...coverage,
    listenedMinutes: Math.round(plays.reduce((sum, play) => sum + play.listenedMs, 0) / 6000) / 10,
    recent: plays.slice(0, 6).map(({ title, artist, day }) => ({ title, artist, day }))
  };
  if (name === 'read_listening_patterns') {
    const hourFormat = new Intl.DateTimeFormat('en', { timeZone, hour: '2-digit', hourCycle: 'h23' });
    const byDay: Record<string, number> = {};
    const byHour: Record<string, number> = {};
    for (const play of plays) {
      byDay[play.day] = (byDay[play.day] ?? 0) + 1;
      const hour = hourFormat.format(new Date(play.playedAt));
      byHour[hour] = (byHour[hour] ?? 0) + 1;
    }
    return { ...coverage, days: byDay, busiestHours: Object.entries(byHour)
      .sort((a, b) => b[1] - a[1]).slice(0, 4).map(([hour, verifiedPlays]) => ({ hour, verifiedPlays })) };
  }
  if (name === 'read_top_songs' || name === 'read_artist_journey') {
    const songs = new Map<string, { title: string; artist: string; verifiedPlays: number }>();
    for (const { title, artist } of plays) {
      const key = JSON.stringify([normalized(title), normalized(artist)]);
      const entry = songs.get(key);
      if (entry) entry.verifiedPlays++;
      else songs.set(key, { title, artist, verifiedPlays: 1 });
    }
    return { ...coverage, songs: [...songs.values()].sort((a, b) => b.verifiedPlays - a.verifiedPlays).slice(0, 5),
      ...(name === 'read_artist_journey' ? {
        artistQuery: suppliedArtist,
        earliestObservedDayInPeriod: plays.at(-1)?.day ?? null, latestObservedDayInPeriod: plays[0]?.day ?? null
      } : {})
    };
  }
  const artists = new Map<string, { artist: string; verifiedPlays: number }>();
  for (const play of plays) {
    if (!play.artist || normalized(play.artist) === 'unknown artist') continue;
    const key = normalized(play.artist);
    const entry = artists.get(key);
    if (entry) entry.verifiedPlays++;
    else artists.set(key, { artist: play.artist, verifiedPlays: 1 });
  }
  return {
    ...coverage, artists: [...artists.values()]
      .sort((a, b) => b.verifiedPlays - a.verifiedPlays || a.artist.localeCompare(b.artist)).slice(0, 5)
  };
}
