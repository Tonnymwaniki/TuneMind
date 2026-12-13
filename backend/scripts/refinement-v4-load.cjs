// Run from backend with node --import tsx scripts/refinement-v4-load.cjs.
// Only sends synthetic traffic to the ephemeral loopback server it creates.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const http = require('node:http');
const os = require('node:os');
const path = require('node:path');
const { createHmac, randomUUID } = require('node:crypto');
const { performance } = require('node:perf_hooks');
const { once } = require('node:events');

const originalDir = process.cwd();
const fixture = fs.mkdtempSync(path.join(os.tmpdir(), 'tunemind-v4-load-'));
const localJwt = 'loopback-refinement-fixture-only';
process.chdir(fixture);
Object.assign(process.env, {
  NODE_ENV: 'test', TUNEMIND_OBSERVATION_STORE: 'file', TUNEMIND_OBSERVATION_FILE: path.join(fixture, 'events.json'),
  DISABLE_RATE_LIMIT: 'false', SUPABASE_URL: 'https://placeholder.supabase.co',
  SUPABASE_SERVICE_ROLE_KEY: '', SUPABASE_ANON_KEY: '', SUPABASE_JWT_SECRET: localJwt,
  GEMINI_API_KEY: '', GOOGLE_API_KEY: '', ANTHROPIC_API_KEY: '', TUNEMIND_PAYHERO_MODE: 'off'
});
global.fetch = async () => { throw new Error('Provider calls are disabled in the V4 loopback fixture'); };
const log = console.log.bind(console);
console.log = () => {};
const { createApp } = require('../src/app.ts');
const { EventStore } = require('../src/domain/events/EventStore.ts');
const agent = new http.Agent({ keepAlive: true, maxSockets: 1000 });
const server = createApp().listen(0, '127.0.0.1');

function token(owner) {
  const encode = value => Buffer.from(JSON.stringify(value)).toString('base64url');
  const exp = Math.floor(Date.now() / 1000) + 600;
  const header = encode({ alg: 'HS256', typ: 'JWT' });
  const claims = encode({ sub: owner, exp, role: 'authenticated', aud: 'authenticated' });
  const input = header + '.' + claims;
  return input + '.' + createHmac('sha256', localJwt).update(input).digest('base64url');
}

function request({ route, body, auth }) {
  const started = performance.now();
  return new Promise(resolve => {
    const headers = auth ? { Authorization: 'Bearer ' + auth } : {};
    if (body) Object.assign(headers, { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(body) });
    const req = http.request({ hostname: '127.0.0.1', port: server.address().port, path: route,
      method: body ? 'POST' : 'GET', headers, agent }, res => {
      let text = '';
      res.setEncoding('utf8');
      res.on('data', data => { if (body) text += data; });
      res.on('end', () => {
        const accepted = body && res.statusCode === 200 ? JSON.parse(text).accepted.length : 0;
        resolve({ elapsed: performance.now() - started, status: res.statusCode, accepted });
      });
    });
    req.setTimeout(90000, () => req.destroy(new Error('local request deadline')));
    req.on('error', () => resolve({ elapsed: performance.now() - started, status: 0, accepted: 0 }));
    req.end(body);
  });
}

async function measure(name, clients, makeRequest, waves = 1) {
  const all = [];
  const cpu = process.cpuUsage();
  const start = performance.now();
  for (let wave = 0; wave < waves; wave++) {
    if (wave) await new Promise(resolve => setTimeout(resolve, 100));
    all.push(...await Promise.all(clients.map((client, i) => request(makeRequest(client, i, wave)))));
  }
  const wallMs = performance.now() - start;
  const used = process.cpuUsage(cpu);
  const durations = all.map(result => result.elapsed).sort((a, b) => a - b);
  const p = fraction => Math.round(durations[Math.ceil(fraction * all.length) - 1]);
  const accepted = all.reduce((n, item) => n + item.accepted, 0);
  const statuses = all.reduce((a, row) => ({ ...a, [row.status]: (a[row.status] || 0) + 1 }), {});
  log(JSON.stringify({ name, clients: clients.length, waves, requests: all.length, statuses,
    p50Ms: p(.5), p95Ms: p(.95), p99Ms: p(.99), wallMs: Math.round(wallMs),
    cpuMs: Math.round((used.user + used.system) / 1000), rssMiB: Math.round(process.memoryUsage().rss / 1024 ** 2),
    accepted, eventsPerSecond: Math.round(accepted / wallMs * 1000) }));
  return { statuses, accepted };
}

function events(clientId) {
  return JSON.stringify({ events: Array.from({ length: 12 }, () => ({
    eventId: randomUUID(), userId: clientId, sessionId: 'fixture', deviceId: 'fixture', schemaVersion: '1.0',
    eventType: 'PLAYBACK_STATE_CHANGED', occurredAt: '2026-12-01T00:00:00.000Z', mediaSource: 'fixture.player',
    track: { title: 'Fixture song', artist: 'Fixture artist' }, playback: { isPlaying: true, positionMs: 1000 }
  })) });
}

async function main() {
  await once(server, 'listening');
  for (const n of [20, 100]) {
    new EventStore().clear();
    const clients = Array.from({ length: n }, (_, i) => ({ auth: token('fixture-' + i), body: events('fixture-' + i) }));
    const result = await measure('listening replay burst', clients, client => ({ route: '/api/v1/events', ...client }));
    assert.equal(result.accepted, n * 12);
  }
  for (const n of [20, 100, 500, 1000]) {
    const clients = Array.from({ length: n }, (_, i) => token('fixture-' + i));
    await measure('public health burst', clients, () => ({ route: '/health' }));
    await measure('authenticated history waves', clients, auth => ({ route: '/api/v1/events?limit=10', auth }), 3);
  }
}

main().catch(error => { console.error(error); process.exitCode = 1; }).finally(async () => {
  agent.destroy();
  await new Promise(resolve => server.close(resolve));
  process.chdir(originalDir);
  const data = path.join(fixture, 'data');
  if (fs.existsSync(data)) {
    for (const entry of fs.readdirSync(data, { withFileTypes: true })) {
      if (entry.isFile()) fs.unlinkSync(path.join(data, entry.name));
    }
    try { fs.rmdirSync(data); } catch { /* Preserve unexpected entries for diagnosis. */ }
  }
  try { fs.rmdirSync(fixture); } catch { /* Preserve unexpected entries for diagnosis. */ }
});
