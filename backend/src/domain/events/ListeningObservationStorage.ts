import { getSupabaseAdminClient } from '../../config/supabase';
import { EventStore, type StoredEvent } from './EventStore';
import {
  addObservedTrack, buildClientTrackSnapshots, type ClientTrackSnapshot, type ObservedTrack
} from './ListeningEventProjection';

type Driver = 'file' | 'supabase';
type ObservationRow = Omit<StoredEvent, 'payload_json'> & { payload_json: unknown };
type SequencedObservation = ObservationRow & { sequence: number };

const table = 'listening_observations';
const columns = 'sequence,user_id,event_id,session_id,device_id,schema_version,event_type,occurred_at,received_at,media_source,payload_json,ingested_at';
const pageSize = 250;
const requestTimeoutMs = 10_000;

function configuredDriver(): Driver {
  const value = process.env.TUNEMIND_OBSERVATION_STORE?.trim();
  if (value === 'file' || value === 'supabase') return value;
  if (value) throw new Error('Invalid TUNEMIND_OBSERVATION_STORE setting');
  return process.env.NODE_ENV === 'production' ? 'supabase' : 'file';
}

function adminDatabase() {
  const db = getSupabaseAdminClient();
  if (!db) throw new Error('Listening observation database requires SUPABASE_SERVICE_ROLE_KEY');
  return db;
}

function toStoredEvent({ sequence: _sequence, payload_json, ...event }: SequencedObservation): StoredEvent {
  return {
    ...event,
    occurred_at: new Date(event.occurred_at).toISOString(),
    received_at: new Date(event.received_at).toISOString(),
    ingested_at: new Date(event.ingested_at).toISOString(),
    payload_json: JSON.stringify(payload_json)
  };
}

export class ListeningObservationStorage {
  constructor(private readonly fileOverride?: EventStore, private readonly driverOverride?: Driver) {}

  usesSupabase(): boolean {
    return !this.fileOverride && (this.driverOverride ?? configuredDriver()) === 'supabase';
  }

  private file(): EventStore {
    return this.fileOverride ?? new EventStore();
  }

  async commitBatch(events: ReadonlyArray<Omit<StoredEvent, 'ingested_at'>>): Promise<void> {
    if (!events.length) return;
    if (!this.usesSupabase()) {
      this.file().insertBatch(events);
      return;
    }
    await this.upsertObservations(events);
  }

  /** Historical imports use the original intake timestamps and the same idempotency key as live sync. */
  async upsertObservations(events: ReadonlyArray<Omit<StoredEvent, 'ingested_at'>>): Promise<void> {
    if (!events.length) return;
    const rows = events.map(event => ({
      ...event,
      occurred_at: new Date(event.occurred_at).toISOString(),
      payload_json: JSON.parse(event.payload_json)
    }));
    const { error } = await adminDatabase().from(table)
      .upsert(rows, { onConflict: 'user_id,event_key', ignoreDuplicates: true })
      .abortSignal(AbortSignal.timeout(requestTimeoutMs));
    if (error) throw new Error(`Listening observation write failed (${error.code || 'database error'})`);
  }

  async page(owner: string | undefined, limit: number, offset: number): Promise<{ total: number; events: StoredEvent[] }> {
    if (!this.usesSupabase()) {
      const events = this.file().listAll(owner);
      const end = Math.max(0, events.length - offset);
      return { total: events.length, events: events.slice(Math.max(0, end - limit), end).reverse() };
    }
    if (!owner) throw new Error('An account is required to read listening observations');
    const db = adminDatabase();
    const result = await db.from(table).select(columns, { count: 'exact' }).eq('user_id', owner)
      .order('ingested_at', { ascending: false }).order('sequence', { ascending: false })
      .range(offset, offset + limit - 1).abortSignal(AbortSignal.timeout(requestTimeoutMs));
    if (result.error?.code === 'PGRST103') {
      // PostgREST can return 416 when a stale page is beyond the end.
      const { count, error } = await db.from(table).select('sequence', { head: true, count: 'exact' })
        .eq('user_id', owner).abortSignal(AbortSignal.timeout(requestTimeoutMs));
      if (error || count === null) throw new Error('Could not count listening observations');
      return { total: count, events: [] };
    }
    if (result.error || result.count === null) throw new Error('Could not read listening observations');
    return { total: result.count, events: (result.data as SequencedObservation[]).map(toStoredEvent) };
  }

  /** Keyset scan for internal consumers, never exposed as a cross-account API. */
  async *scan(owner?: string, descending = false, maxRows?: number): AsyncGenerator<StoredEvent> {
    if (!this.usesSupabase()) {
      const events = this.file().listAll(owner);
      const ordered = descending ? [...events].reverse() : events;
      let yielded = 0;
      for (const ev of ordered) {
        yield ev;
        yielded++;
        if (maxRows !== undefined && yielded >= maxRows) return;
      }
      return;
    }
    const db = adminDatabase();
    let cursor: number | undefined;
    let yielded = 0;
    for (;;) {
      const remaining = maxRows !== undefined ? Math.min(pageSize, maxRows - yielded) : pageSize;
      if (remaining <= 0) return;
      let page = db.from(table).select(columns).order('sequence', { ascending: !descending }).limit(remaining);
      if (owner) page = page.eq('user_id', owner);
      if (cursor !== undefined) page = descending ? page.lt('sequence', cursor) : page.gt('sequence', cursor);
      const { data, error } = await page.abortSignal(AbortSignal.timeout(requestTimeoutMs));
      if (error) throw new Error(`Listening observation scan failed (${error.code || 'database error'})`);
      const rows = data as SequencedObservation[];
      if (!rows.length) return;
      for (const row of rows) {
        yield toStoredEvent(row);
        yielded++;
        if (maxRows !== undefined && yielded >= maxRows) return;
      }
      cursor = rows[rows.length - 1].sequence;
    }
  }

  async getRecentObservedTracks(limit: number, owner: string): Promise<ObservedTrack[]> {
    if (!owner.trim()) return [];
    if (!this.usesSupabase()) return this.file().getRecentObservedTracks(limit, owner);
    const tracks = new Map<string, ObservedTrack>();
    for await (const event of this.scan(owner, true)) {
      addObservedTrack(tracks, event);
      if (tracks.size >= limit) break;
    }
    return [...tracks.values()];
  }

  async syncClientTracks(tracks: ClientTrackSnapshot[], owner: string): Promise<void> {
    if (!this.usesSupabase()) {
      this.file().syncClientTracks(tracks, owner);
      return;
    }
    const rows = buildClientTrackSnapshots(tracks, owner);
    if (!rows.length) return;
    const db = adminDatabase();
    for (let index = 0; index < rows.length; index += pageSize) {
      const p_rows = rows.slice(index, index + pageSize)
        .map(({ user_id: _owner, payload_json, ...event }) => ({ ...event, payload_json: JSON.parse(payload_json) }));
      const { error } = await db.rpc('merge_listening_track_snapshots', { p_user: owner, p_rows })
        .abortSignal(AbortSignal.timeout(requestTimeoutMs));
      if (error) throw new Error(`Listening track snapshot write failed (${error.code || 'database error'})`);
    }
  }

  async deleteForOwner(owner: string): Promise<void> {
    if (!owner.trim()) throw new Error('An account is required to delete listening observations');
    if (!this.usesSupabase()) {
      this.file().deleteByUserIds([owner]);
      return;
    }
    const { error } = await adminDatabase().from(table).delete().eq('user_id', owner)
      .abortSignal(AbortSignal.timeout(requestTimeoutMs));
    if (error) throw new Error('Could not delete listening observations');
  }

  clearDevelopmentFile(): void {
    if (process.env.NODE_ENV !== 'development' || this.usesSupabase()) {
      throw new Error('Only a development listening file can be cleared');
    }
    this.file().clear();
  }
}

export const listeningObservations = new ListeningObservationStorage();
