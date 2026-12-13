import { createHmac, randomUUID } from 'node:crypto';
import fs from 'node:fs';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
import os from 'node:os';
import { PGlite } from '@electric-sql/pglite';
import { createClient } from '@supabase/supabase-js';
import request from 'supertest';
import { createApp } from '../../app';
import * as supabase from '../../config/supabase';
import { listeningObservations } from '../../domain/events/ListeningObservationStorage';
import { clearAuthCacheForTests } from '../../middleware/authMiddleware';

const apiPath = '/api/v1/events';
const origin = 'https://observations-fixture.invalid';
const signingSecret = 'listening-observation-test-signing-secret';
const owner = randomUUID();
const otherOwner = randomUUID();
const originalEnvironment = process.env;
const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'tunemind-observation-fixture-'));
const file = path.join(temp, 'unused.json');
let db: PGlite;
let unavailable = false;

function bearer(subject: string) {
  const encode = (data: object) => Buffer.from(JSON.stringify(data)).toString('base64url');
  const unsigned = encode({ alg: 'HS256' }) + '.' + encode({ sub: subject, exp: Math.floor(Date.now() / 1000) + 600 });
  return 'Bearer ' + unsigned + '.' + createHmac('sha256', signingSecret).update(unsigned).digest('base64url');
}

function event(eventId: string = randomUUID(), title = 'Fixture track') {
  return {
    eventId, userId: otherOwner, sessionId: 'fixture-session', deviceId: 'fixture-device',
    schemaVersion: '1.0', eventType: 'METADATA_CHANGED', occurredAt: '2026-12-13T15:00:00+03:00',
    mediaSource: 'com.spotify.music', track: { title, artist: 'Fixture artist' }, playback: { isPlaying: true }
  };
}

// Execute the SQL selected by the Supabase client's requests against local PostgreSQL.
const fixtureFetch: typeof fetch = async (input, options) => {
  const req = new Request(input, options);
  const url = new URL(req.url);
  if (url.origin !== origin) throw new Error('External network is disabled for the fixture');
  if (unavailable) return Response.json({ code: '57014', message: 'Fixture database unavailable' }, { status: 503 });
  const ownerId = url.searchParams.get('user_id')?.replace(/^eq\./, '');
  const relation = 'public.listening_observations';
  try {
    return await db.transaction(async tx => {
      await tx.exec('SET LOCAL ROLE service_role');
      if (req.method === 'POST' && url.pathname === '/rest/v1/rpc/merge_listening_track_snapshots') {
        const body = await req.json() as { p_user: string; p_rows: unknown[] };
        await tx.query('SELECT public.merge_listening_track_snapshots($1, $2)', [body.p_user, JSON.stringify(body.p_rows)]);
        return new Response(null, { status: 204 });
      }
      if (url.pathname !== '/rest/v1/listening_observations') throw new Error('Unexpected fixture table');
      if (req.method === 'POST') {
        expect(url.searchParams.get('on_conflict')).toBe('user_id,event_key');
        expect(req.headers.get('Prefer')).toContain('resolution=ignore-duplicates');
        const body = await req.json();
        await tx.query(`
          INSERT INTO ${relation} (event_id,user_id,session_id,device_id,schema_version,event_type,occurred_at,
            received_at,media_source,payload_json,ingested_at)
          SELECT r.event_id,r.user_id,r.session_id,r.device_id,r.schema_version,r.event_type,r.occurred_at,
            r.received_at,r.media_source,r.payload_json,coalesce(r.ingested_at,now())
          FROM jsonb_to_recordset($1) AS r(event_id text,user_id uuid,session_id text,device_id text,
            schema_version text,event_type text,occurred_at timestamptz,received_at timestamptz,
            media_source text,payload_json jsonb,ingested_at timestamptz)
          ON CONFLICT (user_id,event_key) DO NOTHING
        `, [JSON.stringify(body)]);
        return new Response(null, { status: 201 });
      }
      if (req.method === 'DELETE') {
        expect(ownerId).toBeTruthy();
        await tx.query(`DELETE FROM ${relation} WHERE user_id = $1`, [ownerId]);
        return new Response(null, { status: 204 });
      }
      if (!['GET', 'HEAD'].includes(req.method)) throw new Error('Unexpected fixture method');
      const where = '($1::uuid IS NULL OR user_id = $1)';
      const total = await tx.query<{ count: number }>(`SELECT count(*)::int AS count FROM ${relation} WHERE ${where}`, [ownerId ?? null]);
      const count = total.rows[0].count;
      if (req.method === 'HEAD') return new Response(null, { headers: { 'Content-Range': '*/' + count } });
      const offset = Number(url.searchParams.get('offset') ?? 0);
      const limit = Number(url.searchParams.get('limit') ?? 250);
      const order = url.searchParams.get('order');
      const ordering = {
        'ingested_at.desc,sequence.desc': 'ingested_at DESC, sequence DESC',
        'sequence.desc': 'sequence DESC',
        'sequence.asc': 'sequence ASC'
      }[order ?? ''];
      if (!ordering) throw new Error('Unexpected fixture ordering');
      const cursor = url.searchParams.get('sequence')?.match(/^(gt|lt)\.(\d+)$/);
      if (offset > 0 && offset >= count) return Response.json({ code: 'PGRST103' }, { status: 416 });
      const projection = 'sequence,user_id,event_id,session_id,device_id,schema_version,event_type,occurred_at,received_at,media_source,payload_json,ingested_at';
      const comparison = cursor?.[1] === 'lt' ? '<' : '>';
      const { rows } = await tx.query(`SELECT ${projection} FROM ${relation} WHERE ${where}
        AND ($2::bigint IS NULL OR sequence ${comparison} $2)
        ORDER BY ${ordering} LIMIT $3 OFFSET $4`, [ownerId ?? null, cursor?.[2] ?? null, limit, offset]);
      return Response.json(rows, { headers: { 'Content-Range': rows.length ? `${offset}-${offset + rows.length - 1}/${count}` : `*/${count}` } });
    });
  } catch (reason) {
    const code = (reason as { code?: string }).code;
    if (!code) throw reason;
    return Response.json({ code, message: 'Fixture SQL rejected the operation' }, { status: 400 });
  }
};

beforeAll(async () => {
  db = new PGlite();
  await db.exec(`
    CREATE ROLE anon;
    CREATE ROLE authenticated;
    CREATE ROLE service_role BYPASSRLS;
    CREATE SCHEMA auth;
    CREATE TABLE auth.users(id uuid PRIMARY KEY);
  `);
  const migration = await readFile(path.resolve(__dirname, '../../../supabase/migrations/012_listening_observations.sql'), 'utf8');
  await db.exec(migration);
  await db.exec(migration);
  await db.query('INSERT INTO auth.users(id) VALUES ($1), ($2)', [owner, otherOwner]);
}, 30_000);

beforeEach(async () => {
  process.env = {
    ...originalEnvironment, NODE_ENV: 'production', TUNEMIND_OBSERVATION_STORE: 'supabase',
    TUNEMIND_OBSERVATION_FILE: file, SUPABASE_JWT_SECRET: signingSecret
  };
  unavailable = false;
  await db.exec('TRUNCATE public.listening_observations');
  clearAuthCacheForTests();
  jest.spyOn(supabase, 'getSupabaseAdminClient')
    .mockReturnValue(createClient(origin, 'fixture-only', {
      auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
      global: { fetch: fixtureFetch }
    }));
});

afterEach(() => {
  jest.restoreAllMocks();
  process.env = originalEnvironment;
  clearAuthCacheForTests();
});

afterAll(async () => {
  await db?.close();
  fs.rmSync(file, { force: true });
  fs.rmdirSync(temp);
});

test('the server role can write, while public and authenticated roles cannot read or modify observations', async () => {
  const { rows } = await db.query(`SELECT
    has_table_privilege('anon', 'public.listening_observations', 'SELECT') AS anon_read,
    has_table_privilege('authenticated', 'public.listening_observations', 'INSERT') AS user_insert,
    has_function_privilege('authenticated', 'public.merge_listening_track_snapshots(uuid,jsonb)', 'EXECUTE') AS user_merge,
    has_table_privilege('service_role', 'public.listening_observations', 'INSERT') AS service_insert
  `);
  expect(rows[0]).toEqual({ anon_read: false, user_insert: false, user_merge: false, service_insert: true });
});

test('acknowledged events survive API recreation and replay, with signed-owner reads, pages and deletion', async () => {
  delete process.env.TUNEMIND_OBSERVATION_STORE;
  const api = request(createApp());
  const id = randomUUID();
  const second = randomUUID();
  const post = (subject: string, events: ReturnType<typeof event>[]) => api.post(apiPath).set('Authorization', bearer(subject)).send({ events });
  const first = await post(owner, [event(id), event(second), event(randomUUID(), 'bad\u0000data')]).expect(200);
  expect(first.body.accepted).toEqual([id, second]);
  expect(first.body.rejected).toEqual([expect.objectContaining({ retryable: false })]);
  await post(owner, [event(id.toUpperCase(), 'Replay should not replace original')]).expect(200);
  await post(otherOwner, [event(id, 'Other account track')]).expect(200);

  const restartedApi = request(createApp());
  const read = (subject: string) => restartedApi.get(apiPath).set('Authorization', bearer(subject));
  const firstPage = await read(owner).query({ userId: otherOwner, limit: 1 }).expect(200);
  expect(firstPage.body).toMatchObject({ total: 2, returned: 1, has_more: true, next_offset: 1 });
  expect(firstPage.body.events[0].user_id).toBe(owner);
  const olderPage = await read(owner).query({ offset: 1, limit: 1 }).expect(200);
  expect(olderPage.body).toMatchObject({ total: 2, returned: 1, has_more: false });
  expect(olderPage.body.events[0]).toMatchObject({ event_id: id, occurred_at: '2026-12-13T12:00:00.000Z' });
  expect(JSON.parse(olderPage.body.events[0].payload_json).track.title).toBe('Fixture track');
  await read(owner).query({ offset: 10 }).expect(200, {
    total: 2, returned: 0, has_more: false, next_offset: 10, events: []
  });
  await restartedApi.delete(apiPath).set('Authorization', bearer(owner)).expect(200);
  expect((await read(owner).expect(200)).body.total).toBe(0);
  expect((await read(otherOwner).expect(200)).body.total).toBe(1);
  expect(fs.existsSync(file)).toBe(false);
});

test('a database outage leaves observations retryable and cannot fall back to the Render file', async () => {
  const api = request(createApp());
  const observation = event();
  const post = () => api.post(apiPath).set('Authorization', bearer(owner)).send({ events: [observation] });
  unavailable = true;
  const failed = await post().expect(200);
  expect(failed.body.accepted).toEqual([]);
  expect(failed.body.rejected).toEqual([expect.objectContaining({ eventId: observation.eventId, retryable: true })]);
  await api.get(apiPath).set('Authorization', bearer(owner)).expect(503);
  expect(fs.existsSync(file)).toBe(false);
  unavailable = false;
  expect((await post().expect(200)).body.accepted).toEqual([observation.eventId]);
});

test('recommendation history looks past one database page when plays repeatedly name the same track', async () => {
  const observations = [
    event(randomUUID(), 'Older distinct track'),
    ...Array.from({ length: 251 }, () => event(randomUUID(), 'Repeated recent track'))
  ];
  const response = await request(createApp()).post(apiPath).set('Authorization', bearer(owner))
    .send({ events: observations }).expect(200);
  expect(response.body.accepted).toHaveLength(252);
  const tracks = await listeningObservations.getRecentObservedTracks(2, owner);
  expect(tracks.map(track => [track.title, track.playCount])).toEqual([
    ['Repeated recent track', 251], ['Older distinct track', 1]
  ]);
});

test('snapshots preserve the highest play count and Auth deletion removes observations', async () => {
  const snapshot = { title: 'Snapshot', artist: 'Artist', playCount: 7 };
  await listeningObservations.syncClientTracks([snapshot], owner);
  await listeningObservations.syncClientTracks([{ ...snapshot, playCount: 2, spotifyUri: 'spotify:track:0000000000000000000001' }], owner);
  expect(await listeningObservations.getRecentObservedTracks(5, owner)).toEqual([
    expect.objectContaining({ title: 'Snapshot', playCount: 7, spotifyUri: 'spotify:track:0000000000000000000001' })
  ]);
  expect(await listeningObservations.getRecentObservedTracks(5, otherOwner)).toEqual([]);
  try {
    await db.query('DELETE FROM auth.users WHERE id = $1', [owner]);
    expect((await listeningObservations.page(owner, 5, 0)).total).toBe(0);
  } finally {
    await db.query('INSERT INTO auth.users(id) VALUES ($1) ON CONFLICT DO NOTHING', [owner]);
  }
});
