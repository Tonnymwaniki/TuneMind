import { EventStore, StoredEvent } from './EventStore';
import { ListeningObservationStorage, listeningObservations } from './ListeningObservationStorage';
import { validateEvent } from './EventValidator';
import { isPlaybackAdvertisement } from './playbackAdvertisement';

/**
 * EventIngestionService — receives validated events and persists them.
 *
 * Validates each raw event, persists it, and returns per-event acknowledgements.
 *
 * Responsibility boundaries:
 * - Validates each event via EventValidator
 * - Sets receivedAt server-side timestamp per event
 * - Writes raw events to storage
 * - Does NOT compute analytics — that is AnalyticsService's role
 * - Does NOT call the AI reasoning layer
 */
export class EventIngestionService {
  private readonly storage: ListeningObservationStorage;

  constructor(store?: EventStore) {
    this.storage = store ? new ListeningObservationStorage(store) : listeningObservations;
  }

  /**
   * Ingest a batch of raw ListeningEvents from the Android client.
   *
   * @param events Array of events from a single batch POST request.
   * @returns Summary of accepted and rejected events.
   */
  async ingestBatch(events: unknown[], ownerId?: string): Promise<IngestResult> {
    const rejected: RejectedEvent[] = [];
    const pending: Array<Omit<StoredEvent, 'ingested_at'>> = [];

    for (const input of events) {
      const event = input && typeof input === 'object' && !Array.isArray(input)
        ? { ...input } as Record<string, unknown>
        : null;
      if (event) {
        if (ownerId) event.userId = ownerId;
        delete event.receivedAt;
        if (isPlaybackAdvertisement(event.previousTrack, event.mediaSource)) delete event.previousTrack;
        // Older Android builds send an empty source for listener lifecycle events.
        if ((event.eventType === 'OBSERVATION_STARTED' || event.eventType === 'OBSERVATION_STOPPED') &&
          event.mediaSource === '') {
          event.mediaSource = 'unknown';
        }
      }
      const validation = validateEvent(event);

      if (!validation.event) {
        const eventId = typeof event?.eventId === 'string' ? event.eventId : '(unknown)';
        rejected.push({ eventId, errors: validation.errors, retryable: false });
        continue;
      }

      const typed = validation.event;
      const receivedAt = new Date().toISOString();
      pending.push({
        event_id: typed.eventId, user_id: typed.userId, session_id: typed.sessionId, device_id: typed.deviceId,
        schema_version: typed.schemaVersion, event_type: typed.eventType, occurred_at: typed.occurredAt,
        received_at: receivedAt, media_source: typed.mediaSource, payload_json: JSON.stringify({ ...typed, receivedAt })
      });
    }

    try {
      await this.storage.commitBatch(pending);
      return { accepted: pending.map(event => event.event_id), rejected };
    } catch {
      console.error('[EventIngestionService] Could not commit the validated event batch');
      for (const event of pending) {
        rejected.push({ eventId: event.event_id, errors: ['Internal persistence error'], retryable: true });
      }
      return { accepted: [], rejected };
    }
  }

}

export interface RejectedEvent {
  eventId: string;
  errors: string[];
  retryable: boolean;
}

export interface IngestResult {
  accepted: string[];
  rejected: RejectedEvent[];
}
