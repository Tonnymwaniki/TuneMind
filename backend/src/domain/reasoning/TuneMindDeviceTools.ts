const description = (name: string, text: string, properties: Record<string, unknown> = {}, required?: string[]) => ({
  name, description: text, execution: 'client' as const,
  parameters: { type: 'object', properties, ...(required ? { required } : {}), additionalProperties: false }
});

const playlistTrackItem = {
  type: 'object',
  properties: {
    title: { type: 'string', maxLength: 180 },
    artist: { type: 'string', maxLength: 120 }
  },
  required: ['title']
};

export const tuneMindDeviceTools = [
  description('read_device_status',
    'Read current native Phone Audio playback (title, artist, state, position, duration), preferred music player, permissions, and current local time/date.'),
  description('read_now_playing',
    'Read whatever song is currently playing or paused on the phone across Phone Audio, Spotify, YouTube Music, or any active music app.'),
  description('read_local_listening_stats',
    'Read the listener’s complete on-device listening records directly from this phone’s TuneMind database: all-time or recent most-played songs, top artists, total verified plays, and listening minutes across Spotify, YouTube Music, Phone Audio, Boomplay, and Audiomack.', {
      scope: { type: 'string', enum: ['all_time', 'today', 'last_7_days', 'last_30_days'] }
    }),
  description('read_playlists',
    'List all TuneMind playlists saved on this phone, or pass name to inspect the tracks inside a specific playlist.', {
      name: { type: 'string', maxLength: 120 }
    }),
  description('create_playlist',
    'Create a new TuneMind playlist on this phone with a name, optional description, optional explicit tracks ([{title, artist}]), and/or optional populate_from to auto-fill from the listener’s live on-device top songs or Fresh/Resting Vault in one step.', {
      name: { type: 'string', maxLength: 120 },
      description: { type: 'string', maxLength: 240 },
      tracks: { type: 'array', items: playlistTrackItem, maxItems: 25 },
      populate_from: { type: 'string', enum: ['top_songs_all_time', 'top_songs_today', 'top_songs_7d', 'top_songs_30d', 'fresh', 'resting'] },
      limit: { type: 'integer', minimum: 1, maximum: 25 }
    }, ['name']),
  description('add_to_playlist',
    'Add songs to an existing TuneMind playlist by name (creates the playlist if it does not exist) using explicit tracks ([{title, artist}]) and/or populate_from.', {
      playlist_name: { type: 'string', maxLength: 120 },
      tracks: { type: 'array', items: playlistTrackItem, maxItems: 25 },
      populate_from: { type: 'string', enum: ['top_songs_all_time', 'top_songs_today', 'top_songs_7d', 'top_songs_30d', 'fresh', 'resting'] },
      limit: { type: 'integer', minimum: 1, maximum: 25 }
    }, ['playlist_name']),
  description('play_playlist',
    'Play a saved TuneMind playlist by name. Plays local Phone Audio tracks back-to-back in-app, or returns the playlist tracks if they are streaming tracks.', {
      name: { type: 'string', maxLength: 120 }
    }, ['name']),
  description('play_local_mix',
    'Queue and play 2 to 10 songs from the listener’s local Phone Audio library one after the other automatically inside TuneMind (ideal for crafted local mood/genre mixes like love songs, sad songs, or chill mixes).', {
      tracks: { type: 'array', items: playlistTrackItem, maxItems: 10 }
    }, ['tracks']),
  description('manage_vault_song',
    'Place an overplayed song into the Resting Vault (action="rest") or restore a resting song back to Fresh (action="restore") directly on the phone.', {
      action: { type: 'string', enum: ['rest', 'restore'] },
      title: { type: 'string', maxLength: 180 },
      artist: { type: 'string', maxLength: 120 }
    }, ['action', 'title']),
  description('read_local_song_card',
    'Read the live on-device Song Card for any song from this phone’s TuneMind database: exact play count, total listening minutes, last played date, source app, and Fresh/Resting state.', {
      title: { type: 'string', maxLength: 180 },
      artist: { type: 'string', maxLength: 120 }
    }, ['title']),
  description('control_phone_audio',
    'Pause, resume, stop, or seek within the current native Phone Audio song.', {
      action: { type: 'string', enum: ['pause', 'resume', 'stop', 'seek'] },
      position_seconds: { type: 'integer', minimum: 0, maximum: 86400 }
    }, ['action']),
  description('control_queue',
    'Skip to the next song, go to the previous song, or shuffle-play another song from the Phone Audio library.', {
      action: { type: 'string', enum: ['next', 'previous', 'shuffle'] }
    }, ['action']),
  description('open_music_player',
    'Open the listener’s chosen default music player (from Playback Output) — or a specific installed player if the listener explicitly names one (e.g. Spotify, YouTube Music, Boomplay, Audiomack, Deezer, Apple Music) — to play or search a requested song, artist, or album. ALWAYS set query to the exact song title and/or artist name (including a track or artist discussed in recent turns). Only set player when the listener explicitly named a specific app; leave player empty to use their default player.', {
      query: { type: 'string', maxLength: 180 },
      player: { type: 'string', maxLength: 80 }
    }),
  description('read_fresh_and_resting',
    'Authoritative live source for the listener’s Resting Vault (Dopamine Vault) and Fresh songs on this phone, including exact counts, song titles, artists, freshness, and recovery percentages.', {
      filter: { type: 'string', enum: ['all', 'fresh', 'resting'] }
    }),
  description('read_daily_insights_and_streaks',
    'Read the listener’s current daily listening streak, today’s plays and minutes, unique artists today, and recent 7-day activity from this phone.'),
  description('read_archived_wrap',
    'List archived Wraps on this phone, or read one saved Wrap summary, highlights, or Musical DNA.', {
      type: { type: 'string', enum: ['mini', 'sunday', 'monthly', 'yearly'] },
      period: { type: 'string', maxLength: 60 },
      view: { type: 'string', enum: ['list', 'summary', 'insights', 'dna'] }
    })
];

const factFields = [
  'preferred_provider', 'phone_audio_permission', 'tracking_permission', 'state', 'title', 'artist', 'album', 'source',
  'position_seconds', 'duration_seconds', 'action', 'label', 'period', 'type', 'plays', 'minutes',
  'unique_songs', 'unique_artists', 'top_song', 'top_artist', 'headline', 'value', 'unit', 'name',
  'query', 'player_name', 'opened', 'time', 'date', 'timeZone',
  'resting_count', 'fresh_count', 'freshness_percent', 'recovery_percent', 'status_label',
  'streak_days', 'plays_today', 'minutes_today', 'unique_artists_today', 'plays_last_7_days',
  'playlist_name', 'track_count', 'playlist_count', 'description',
  'queued_count', 'first_song', 'first_artist', 'last_played', 'vault_action'
] as const;

export function projectDeviceFacts(input: unknown): object {
  if (!input || typeof input !== 'object' || Array.isArray(input)) return {};
  const fields = input as Record<string, unknown>;
  function project(data: Record<string, unknown>): Record<string, string | number | boolean> {
    const result: Record<string, string | number | boolean> = {};
    for (const key of factFields) {
      const value = data[key];
      if (typeof value === 'string') result[key] = value.replace(/[\u0000-\u001f\u007f]/g, ' ').slice(0, 180);
      else if (typeof value === 'boolean' || (typeof value === 'number' && Number.isFinite(value))) result[key] = value;
    }
    return result;
  }
  const items = Array.isArray(fields.items) ? fields.items.slice(0, 8).flatMap((entry: unknown) =>
    entry && typeof entry === 'object' && !Array.isArray(entry) ? [project(entry as Record<string, unknown>)] : []) : [];
  return { ...project(fields), ...(items.length ? { items } : {}) };
}
