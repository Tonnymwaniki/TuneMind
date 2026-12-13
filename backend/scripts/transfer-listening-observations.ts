import '../src/bootstrap';
import { open, readFile, unlink } from 'node:fs/promises';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { ListeningObservationStorage } from '../src/domain/events/ListeningObservationStorage';
import { sanitizeStoredEvent } from '../src/domain/events/ListeningEventProjection';
import type { StoredEvent } from '../src/domain/events/EventStore';

const storage = new ListeningObservationStorage(undefined, 'supabase');
const uuid = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const fields = [
  'event_id', 'user_id', 'session_id', 'device_id', 'schema_version', 'event_type',
  'occurred_at', 'received_at', 'media_source', 'payload_json', 'ingested_at'
] as const;

async function readJson(filename: string, description: string): Promise<unknown> {
  const contents = await readFile(filename, 'utf8');
  try {
    return JSON.parse(contents);
  } catch {
    throw new Error(`Invalid JSON in ${description}`);
  }
}

async function importFile(filename: string, ownerMapFile?: string): Promise<void> {
  const input = await readJson(filename, 'the observation file');
  if (!Array.isArray(input)) throw new Error('Expected an array of stored observations');
  const owners = ownerMapFile ? await readJson(ownerMapFile, 'the owner map') : {};
  if (!owners || typeof owners !== 'object' || Array.isArray(owners) ||
      Object.values(owners).some(value => typeof value !== 'string' || !uuid.test(value))) {
    throw new Error('Expected an object mapping old owners to Supabase Auth UUIDs');
  }
  const ownerMap = new Map(Object.entries(owners) as [string, string][]);
  const events: StoredEvent[] = [];
  let skipped = 0;
  for (const [index, row] of input.entries()) {
    if (!row || fields.some(field => typeof row[field] !== 'string')) {
      throw new Error(`Missing stored fields in row ${index + 1}`);
    }
    // Early development seeds were never real listening observations.
    if (['evt-play-', 'evt-meta-', 'evt-sc-', 'evt-stop-'].some(prefix => row.event_id.startsWith(prefix))) {
      skipped++;
      continue;
    }
    const stored = sanitizeStoredEvent(row);
    if (!stored) { skipped++; continue; }
    const originalOwner = stored.user_id.trim();
    const owner = ownerMap.get(originalOwner) ?? originalOwner;
    if (!uuid.test(owner)) throw new Error(`Row ${index + 1} needs an explicit owner mapping`);
    if (!stored.event_id || stored.event_id.length > 512 ||
        [stored.occurred_at, stored.received_at, stored.ingested_at].some(value => !Number.isFinite(Date.parse(value)))) {
      throw new Error(`Invalid event ID or timestamp in row ${index + 1}`);
    }
    let payload: Record<string, unknown>;
    try {
      payload = JSON.parse(stored.payload_json);
      if (!payload || typeof payload !== 'object' || Array.isArray(payload)) throw new Error();
    } catch {
      throw new Error(`Invalid event payload in row ${index + 1}`);
    }
    if ('userId' in payload) payload.userId = owner;
    const event = Object.fromEntries(fields.map(field => [field, stored[field]])) as unknown as StoredEvent;
    events.push({ ...event, user_id: owner, payload_json: JSON.stringify(payload) });
  }
  events.sort((a, b) => Date.parse(a.ingested_at) - Date.parse(b.ingested_at));
  let processed = 0;
  for (let start = 0; start < events.length; start += 100) {
    const batch = events.slice(start, start + 100);
    try {
      await storage.upsertObservations(batch);
      processed += batch.length;
    } catch (error) {
      throw new Error(`Import stopped after ${processed} rows. ${(error as Error).message}`);
    }
  }
  console.log(`Processed ${processed} observations, retaining existing matches. Skipped ${skipped} ads or fixture events.`);
}

async function exportFile(filename: string): Promise<void> {
  let count = 0;
  async function* rows() {
    yield '[\n';
    for await (const event of storage.scan()) {
      yield (count++ === 0 ? '' : ',\n') + JSON.stringify(event);
    }
    yield '\n]\n';
  }
  const file = await open(filename, 'wx', 0o600);
  try {
    await pipeline(Readable.from(rows()), file.createWriteStream());
    console.log(`Exported ${count} observations.`);
  } catch {
    await file.close().catch(() => {});
    try {
      await unlink(filename);
    } catch {
      throw new Error('Export failed and the partial file could not be removed');
    }
    throw new Error('Export failed and the partial file was removed');
  }
}

async function main() {
  const [command, filename, ownerMap, ...extra] = process.argv.slice(2);
  if (!filename || extra.length || (command !== 'import' && command !== 'export') || (command === 'export' && ownerMap)) {
    throw new Error('Usage: npx tsx scripts/transfer-listening-observations.ts import <json> [owner-map.json] | export <json>');
  }
  if (command === 'import') await importFile(filename, ownerMap);
  else await exportFile(filename);
}

void main().catch((error: unknown) => {
  console.error(error instanceof Error ? error.message : 'Listening observation transfer failed');
  process.exitCode = 1;
});
