const description = (name: string, text: string, properties: Record<string, unknown> = {}, required?: string[]) => ({
  name, description: text, execution: 'client' as const,
  parameters: { type: 'object', properties, ...(required ? { required } : {}), additionalProperties: false }
});

export const tuneMindDeviceTools = [
  description('read_device_status',
    'Read current native Phone Audio playback (title, artist, state, position, duration), preferred music player, permissions, and current local time/date.'),
  description('read_now_playing',
    'Read whatever song is currently playing or paused on the phone across Phone Audio, Spotify, YouTube Music, or any active music app.'),
  description('control_phone_audio',
    'Pause, resume, stop, or seek within the current native Phone Audio song.', {
      action: { type: 'string', enum: ['pause', 'resume', 'stop', 'seek'] },
      position_seconds: { type: 'integer', minimum: 0, maximum: 86400 }
    }, ['action']),
  description('control_queue',
    'Skip to the next song, go to the previous song, or shuffle-play another song from the Phone Audio library.', {
      action: { type: 'string', enum: ['next', 'previous', 'shuffle'] }
    }, ['action']),
  description('open_spotify',
    'Open Spotify on the listener’s Android phone, or open Spotify search for a song, artist, or query when the listener wants Spotify.', {
      query: { type: 'string', maxLength: 180 }
    }),
  description('read_fresh_and_resting',
    'Read the listener’s real on-device Fresh and Resting Vault songs and counts from this phone.', {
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
  'query', 'opened', 'time', 'date', 'timeZone',
  'resting_count', 'fresh_count', 'streak_days', 'plays_today', 'minutes_today', 'unique_artists_today', 'plays_last_7_days'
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
