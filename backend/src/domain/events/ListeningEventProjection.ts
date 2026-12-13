import { createHash } from 'node:crypto';
import { isPlaybackAdvertisement } from './playbackAdvertisement';
import { buildNormalizedMatchKey, coerceNonNegativePlayCount, resolveCanonicalTrackIdentity } from '../identity/trackIdentity';
import type { StoredEvent } from './EventStore';

export interface ObservedTrack {
  title: string;
  artist: string;
  album?: string;
  trackId: string;
  spotifyUri?: string;
  source: string;
  playCount: number;
}

export interface ClientTrackSnapshot {
  title: string;
  artist: string;
  source?: string;
  trackId?: string;
  spotifyUri?: string;
  playCount?: number;
}

export function buildClientTrackSnapshots(tracks: ClientTrackSnapshot[], userId: string): StoredEvent[] {
  const owner = userId.trim() || 'tunemind-default-user';
  const userSlug = owner.toLowerCase().replace(/[^a-z0-9]/g, '_').slice(0, 32) || 'default';
  const now = new Date().toISOString();
  return tracks.flatMap(track => {
    if (!track.title || isPlaybackAdvertisement(track) || ['Standing By', 'Active Session', 'Deep Flow State'].includes(track.title)) return [];
    const title = track.title.trim();
    const artist = (track.artist || 'Unknown Artist').trim();
    const identity = resolveCanonicalTrackIdentity({ trackId: track.trackId, spotifyUri: track.spotifyUri, title, artist });
    const match = buildNormalizedMatchKey(title, artist) || title.toLowerCase() + '-' + artist.toLowerCase();
    const safeKey = match.replace(/[^a-z0-9-]/g, '_');
    const eventKey = safeKey.length <= 400 ? safeKey : createHash('sha256').update(safeKey).digest('hex');
    return [{
      event_id: 'client-sync-' + userSlug + '-' + eventKey,
      user_id: owner,
      session_id: 'live-phone-sync',
      device_id: 'android-client',
      schema_version: '1.0',
      event_type: 'METADATA_CHANGED',
      occurred_at: now,
      received_at: now,
      media_source: track.source || 'com.spotify.music',
      payload_json: JSON.stringify({
        track: {
          trackId: identity.trackId, spotifyUri: identity.spotifyUri, title, artist,
          playCount: coerceNonNegativePlayCount(track.playCount)
        }
      }),
      ingested_at: now
    }];
  });
}

export function addObservedTrack(tracksMap: Map<string, ObservedTrack>, evt: StoredEvent): void {
  if (['evt-play-', 'evt-meta-', 'evt-sc-', 'evt-stop-'].some(prefix => evt.event_id.startsWith(prefix))) return;
  try {
    const payload = JSON.parse(evt.payload_json);
    const trk = payload.track || payload.current_track || payload.nowPlaying;
    if (isPlaybackAdvertisement(payload) || isPlaybackAdvertisement(trk, evt.media_source)) return;
    if (trk?.title && trk.title !== 'Active Session' && trk.title !== 'Standing By' && trk.title !== 'Deep Flow State') {
      const cleanTitle = String(trk.title).trim();
      const cleanArtist = String(trk.artist || 'Unknown Artist').trim();
      const art = cleanArtist.toLowerCase();
      if (
        art.includes('neon hearts') ||
        art.includes('solar pulse') ||
        art.includes('vektor drift') ||
        art.includes('luna rivers') ||
        art.includes('komorebi')
      ) {
        return;
      }
      const identity = resolveCanonicalTrackIdentity({
        trackId: trk.trackId,
        spotifyUri: trk.spotifyUri || trk.spotify_uri,
        title: cleanTitle,
        artist: cleanArtist
      });
      const isClientSync = evt.event_id.startsWith('client-sync-');
      const hasExplicitPlayCount = trk.playCount !== undefined && trk.playCount !== null;
      const eventPlayCount = hasExplicitPlayCount
        ? coerceNonNegativePlayCount(trk.playCount)
        : isClientSync
        ? 0
        : evt.event_type === 'PLAYBACK_STATE_CHANGED' || evt.event_type === 'METADATA_CHANGED'
        ? 1
        : 0;

      const key = buildNormalizedMatchKey(cleanTitle, cleanArtist) || `${cleanTitle.toLowerCase()} - ${cleanArtist.toLowerCase()}`;
      const existing = tracksMap.get(key);
      if (existing) {
        if (isClientSync || hasExplicitPlayCount) {
          existing.playCount = Math.max(existing.playCount, eventPlayCount);
        } else {
          existing.playCount += eventPlayCount;
        }
        if (!existing.spotifyUri && identity.spotifyUri) {
          existing.spotifyUri = identity.spotifyUri;
        }
        if ((!existing.trackId || existing.trackId.startsWith('trk:')) && identity.trackId && !identity.trackId.startsWith('trk:')) {
          existing.trackId = identity.trackId;
        }
      } else {
        tracksMap.set(key, {
          title: cleanTitle,
          artist: cleanArtist,
          album: trk.album,
          trackId: identity.trackId,
          spotifyUri: identity.spotifyUri,
          source: evt.media_source || 'com.spotify.music',
          playCount: eventPlayCount
        });
      }
    }
  } catch {
    // Historical rows can have malformed JSON.
  }
}

export function sanitizeStoredEvent(event: StoredEvent): StoredEvent | null {
  try {
    const payload = JSON.parse(event.payload_json);
    if (isPlaybackAdvertisement(payload) || isPlaybackAdvertisement(payload?.track || payload?.current_track || payload?.nowPlaying, event.media_source) ||
        isPlaybackAdvertisement(payload?.playback, event.media_source)) return null;
    if (isPlaybackAdvertisement(payload?.previousTrack, event.media_source)) {
      delete payload.previousTrack;
      return { ...event, payload_json: JSON.stringify(payload) };
    }
  } catch {
    // Invalid historical JSON was already tolerated by readers.
  }
  return event;
}
