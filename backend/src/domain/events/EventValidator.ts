/**
 * EventValidator — validates incoming ListeningEvent payloads.
 *
 * Phase 2: Full validation against the contract in schema/listening-event.schema.json.
 * Missing observations remain unknown. The validator never manufactures playback.
 */

import { z } from 'zod';
import { isPlaybackAdvertisement } from './playbackAdvertisement';

const eventTypes = [
  'PLAYBACK_STATE_CHANGED',
  'METADATA_CHANGED',
  'SESSION_CREATED',
  'SESSION_DESTROYED',
  'OBSERVATION_STARTED',
  'OBSERVATION_STOPPED',
] as const;

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export type ListeningEventType = (typeof eventTypes)[number];

export interface TrackData {
  trackId?: string | null;
  title?: string | null;
  artist?: string | null;
  album?: string | null;
  durationMs?: number | null;
}

export interface PlaybackData {
  positionMs?: number | null;
  elapsedRealtimeMs?: number | null;
  isPlaying: boolean;
  playbackSpeed?: number | null;
  playbackStateCode?: number | null;
}

export interface PreviousTrackData {
  title?: string | null;
  artist?: string | null;
  durationMs?: number | null;
  positionMs?: number;
  elapsedRealtimeMs?: number;
}

/** Shape of a single raw ListeningEvent as received from the Android client. */
export interface ListeningEvent {
  eventId: string;
  userId: string;
  sessionId: string;
  deviceId: string;
  schemaVersion: '1.0';
  eventType: ListeningEventType;
  occurredAt: string;
  receivedAt?: string | null;
  mediaSource: string;
  track?: TrackData | null;
  playback: PlaybackData;
  previousTrack?: PreviousTrackData | null;
}

export interface ValidationResult {
  valid: boolean;
  errors: string[];
  clockSkewDetected: boolean;
  skewMs?: number;
  event?: ListeningEvent;
}

const measurement = z.number().int().nonnegative().nullable().optional();
const observationText = z.string().refine(value => !/[\u0000\uD800-\uDFFF]/u.test(value), 'Invalid Unicode text');
const optionalText = observationText.nullable().optional();
const requiredText = observationText.refine(value => value.trim().length > 0, 'Required non-empty string');
const observationDate = z.iso.datetime({ offset: true }).refine(value => {
  const date = new Date(value);
  return Number.isFinite(date.getTime()) && date.getUTCFullYear() > 0 && date.getUTCFullYear() < 10_000;
}, 'Date is outside the storage range');
const eventSchema = z.object({
  eventId: z.string().regex(UUID_RE, 'Must be a UUID'),
  userId: requiredText,
  sessionId: requiredText,
  deviceId: requiredText,
  schemaVersion: z.literal('1.0'),
  eventType: z.enum(eventTypes),
  occurredAt: observationDate,
  receivedAt: observationDate.nullable().optional(),
  mediaSource: requiredText,
  track: z.object({
    trackId: optionalText,
    title: optionalText,
    artist: optionalText,
    album: optionalText,
    durationMs: measurement
  }).nullable().optional(),
  playback: z.object({
    positionMs: measurement,
    elapsedRealtimeMs: measurement,
    isPlaying: z.boolean(),
    playbackSpeed: z.number().nonnegative().nullable().optional(),
    playbackStateCode: measurement
  }),
  previousTrack: z.object({
    title: optionalText,
    artist: optionalText,
    durationMs: measurement,
    positionMs: z.number().int().nonnegative().optional(),
    elapsedRealtimeMs: z.number().int().nonnegative().optional()
  }).nullable().optional()
});

const excludedSourceTerms = [
  'chrome', 'chromium', 'browser', 'webview', 'firefox', 'fenix', 'opera',
  'edge', 'brave', 'duckduckgo', 'googlequicksearchbox'
];

export function validateEvent(event: unknown): ValidationResult {
  const parsed = eventSchema.safeParse(event);
  if (!parsed.success) {
    return {
      valid: false,
      errors: parsed.error.issues.map(issue => `${issue.path.join('.') || 'event'}: ${issue.message}`),
      clockSkewDetected: false
    };
  }

  const source = parsed.data.mediaSource.toLowerCase();
  const raw = event as Record<string, unknown>;
  if (isPlaybackAdvertisement(raw) || isPlaybackAdvertisement(raw.track, source) || isPlaybackAdvertisement(raw.playback, source)) {
    return {
      valid: false,
      errors: ['Advertisements are excluded from TuneMind listening events'],
      clockSkewDetected: false
    };
  }
  if (excludedSourceTerms.some(term => source.includes(term))) {
    return {
      valid: false,
      errors: ['Browser and web media sessions are excluded from TuneMind music intelligence'],
      clockSkewDetected: false
    };
  }

  return { valid: true, errors: [], clockSkewDetected: false, event: parsed.data };
}
