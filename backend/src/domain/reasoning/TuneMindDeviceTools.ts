const description = (name: string, text: string, properties: object = {}, required?: string[]) => ({
  name, description: text, execution: 'client' as const,
  parameters: { type: 'object', properties, ...(required ? { required } : {}), additionalProperties: false }
});

export const tuneMindDeviceTools = [
  description('read_device_context',
    'Read the preferred music player, installed provider labels, and present Phone Audio and tracking permission status on this Android device. Does not change settings.'),
  description('read_phone_playback',
    'Check the current native Phone Audio track, playback state, position and duration. Does not include external streaming playback.'),
  description('control_phone_audio',
    'For an explicit request, pause, resume, stop or seek within the current native Phone Audio song. Do not use on streaming apps.', {
      action: { type: 'string', enum: ['pause', 'resume', 'stop', 'seek'] },
      position_seconds: { type: 'integer', minimum: 0, maximum: 86400 }
    }, ['action']),
  description('read_archived_wrap',
    'List archived Wraps on this phone, or read one saved Wrap summary, highlights, or Musical DNA. Does not generate a new Wrap.', {
      type: { type: 'string', enum: ['mini', 'sunday', 'monthly', 'yearly'] },
      period: { type: 'string', maxLength: 60 },
      view: { type: 'string', enum: ['list', 'summary', 'insights', 'dna'] }
    })
];

const factFields = [
  'preferred_provider', 'phone_audio_permission', 'tracking_permission', 'state', 'title', 'artist',
  'position_seconds', 'duration_seconds', 'action', 'label', 'period', 'type', 'plays', 'minutes',
  'unique_songs', 'unique_artists', 'top_song', 'top_artist', 'headline', 'value', 'unit', 'name'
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
