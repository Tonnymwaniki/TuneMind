import { EventStore } from './EventStore';
import { validateEvent, ListeningEvent } from './EventValidator';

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
  private store: EventStore;

  constructor(store?: EventStore) {
    this.store = store ?? new EventStore();
  }

  /**
   * Ingest a batch of raw ListeningEvents from the Android client.
   *
   * @param events Array of events from a single batch POST request.
   * @returns Summary of accepted and rejected events.
   */
  async ingestBatch(events: unknown[], ownerId?: string): Promise<IngestResult> {
    const accepted: string[] = [];
    const rejected: RejectedEvent[] = [];

    for (const input of events) {
      const event = input && typeof input === 'object' && !Array.isArray(input)
        ? { ...input } as Record<string, unknown>
        : null;
      if (event) {
        if (ownerId) event.userId = ownerId;
        delete event.receivedAt;
        // Older Android builds send an empty source for listener lifecycle events.
        if ((event.eventType === 'OBSERVATION_STARTED' || event.eventType === 'OBSERVATION_STOPPED') &&
          event.mediaSource === '') {
          event.mediaSource = 'unknown';
        }
      }
      const validation = validateEvent(event);

      if (!validation.valid) {
        const eventId = typeof event?.eventId === 'string' ? event.eventId : '(unknown)';
        rejected.push({ eventId, errors: validation.errors, retryable: false });
        continue;
      }

      const typed = event as unknown as ListeningEvent;
      const receivedAt = new Date().toISOString();

      try {
        this.store.insert(
          typed.eventId,
          typed.userId,
          typed.sessionId,
          typed.deviceId,
          typed.schemaVersion,
          typed.eventType,
          typed.occurredAt,
          receivedAt,
          typed.mediaSource,
          JSON.stringify({ ...typed, receivedAt }),
        );

        // Every valid event is acknowledged by eventId, whether newly inserted
        // or already stored (idempotent duplicate). This lets the Android client
        // mark the event synced once this store has saved it for the verified owner.
        accepted.push(typed.eventId);
      } catch (err) {
        console.error(`[EventIngestionService] Persistence failure for event ${typed.eventId}:`, err);
        rejected.push({ eventId: typed.eventId, errors: ['Internal persistence error'], retryable: true });
      }
    }

    return { accepted, rejected };
  }

  /** Expose the store for testing / debug inspection. */
  getStore(): EventStore {
    return this.store;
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
