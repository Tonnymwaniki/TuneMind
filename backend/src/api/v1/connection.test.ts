import http from 'node:http';
import { createApp } from '../../app';
import { computeMusicalCompatibility, type DerivedSummary } from './connection';

async function request(baseUrl: string, path: string, opts: RequestInit = {}) {
  const res = await fetch(`${baseUrl}${path}`, { redirect: 'manual', ...opts });
  const text = await res.text();
  return {
    status: res.status,
    headers: res.headers,
    text,
    json: (() => {
      try {
        return JSON.parse(text);
      } catch {
        return null;
      }
    })(),
  };
}

describe('Retention & Connection Engine V1 API (Compatibility, Private Circles & Retention Analytics)', () => {
  let server: http.Server;
  let baseUrl: string;

  beforeAll(async () => {
    const app = createApp();
    server = http.createServer(app);
    await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
    const addr = server.address() as { port: number };
    baseUrl = `http://127.0.0.1:${addr.port}`;
  });

  afterAll(async () => {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  });

  const userASummary: DerivedSummary = {
    totalPlays: 42,
    totalMinutes: 148,
    topArtists: [
      { key: 'sauti sol', label: 'Sauti Sol', weight: 18 },
      { key: 'burna boy', label: 'Burna Boy', weight: 12 },
      { key: 'tems', label: 'Tems', weight: 8 },
    ],
    topSongs: [
      { key: 'rec_suzanna', label: 'Suzanna — Sauti Sol', weight: 14 },
      { key: 'rec_last_last', label: 'Last Last — Burna Boy', weight: 9 },
      { key: 'rec_unique_a', label: 'Midnight Train — Sauti Sol', weight: 6 },
    ],
    topGenres: [
      { key: 'afropop', label: 'Afropop', weight: 30 },
      { key: 'r&b', label: 'R&B', weight: 12 },
    ],
    dna: {
      exploration: 64,
      repetition: 55,
      artistLoyalty: 72,
      diversity: 68,
      rediscovery: 40,
      consistency: 81,
    },
  };

  const userBSummary: DerivedSummary = {
    totalPlays: 35,
    totalMinutes: 120,
    topArtists: [
      { key: 'sauti sol', label: 'Sauti Sol', weight: 15 },
      { key: 'tems', label: 'Tems', weight: 10 },
      { key: 'wizkid', label: 'Wizkid', weight: 10 },
    ],
    topSongs: [
      { key: 'rec_suzanna', label: 'Suzanna — Sauti Sol', weight: 11 },
      { key: 'rec_essence', label: 'Essence — Wizkid', weight: 10 },
    ],
    topGenres: [
      { key: 'afropop', label: 'Afropop', weight: 25 },
      { key: 'amapiano', label: 'Amapiano', weight: 10 },
    ],
    dna: {
      exploration: 70,
      repetition: 48,
      artistLoyalty: 65,
      diversity: 74,
      rediscovery: 38,
      consistency: 79,
    },
  };

  test('computeMusicalCompatibility enforces minimum plays, renormalizes missing genres, and computes deterministic score', () => {
    const lowEvidence = computeMusicalCompatibility(
      { ...userASummary, totalPlays: 4 },
      userBSummary
    );
    expect(lowEvidence.sufficientData).toBe(false);
    expect(lowEvidence.score).toBeNull();

    const full = computeMusicalCompatibility(userASummary, userBSummary);
    expect(full.sufficientData).toBe(true);
    expect(full.score).toBeGreaterThan(0);
    expect(full.score).toBeLessThanOrEqual(100);
    expect(full.sharedArtists).toContain('Sauti Sol');
    expect(full.sharedSongs).toContain('Suzanna — Sauti Sol');
    expect(full.discoveriesForA.length).toBeGreaterThan(0);
    expect(full.discoveriesForB.length).toBeGreaterThan(0);

    // Renormalize when genres are omitted
    const noGenre = computeMusicalCompatibility(
      { ...userASummary, topGenres: [] },
      { ...userBSummary, topGenres: [] }
    );
    expect(noGenre.sufficientData).toBe(true);
    expect(noGenre.score).toBeGreaterThan(0);
    expect(noGenre.dimensions.genreSimilarityPct).toBeNull();
  });

  test('Compatibility invite -> consent-based accept -> participant-only access -> consent withdrawal deletion', async () => {
    // 1. User A creates invite with explicit consent
    const created = await request(baseUrl, '/api/v1/compatibility/invites', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'user_alice' },
      body: JSON.stringify({
        displayName: 'Alice',
        periodLabel: 'Last 30 Days',
        expiresInDays: 7,
        explicitConsent: true,
        summary: userASummary,
      }),
    });
    expect(created.status).toBe(201);
    const inviteCode = created.json.code as string;
    expect(inviteCode).toBeTruthy();

    // 2. Self-acceptance is blocked
    const selfAccept = await request(baseUrl, `/api/v1/compatibility/invites/${inviteCode}/accept`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'user_alice' },
      body: JSON.stringify({ displayName: 'Alice', explicitConsent: true, summary: userASummary }),
    });
    expect(selfAccept.status).toBe(400);

    // 3. User B accepts with explicit consent
    const accepted = await request(baseUrl, `/api/v1/compatibility/invites/${inviteCode}/accept`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'user_bob' },
      body: JSON.stringify({ displayName: 'Bob', explicitConsent: true, summary: userBSummary }),
    });
    expect(accepted.status).toBe(201);
    const comparisonId = accepted.json.comparisonId as string;
    expect(accepted.json.result.sufficientData).toBe(true);
    expect(accepted.json.result.score).toBeGreaterThan(0);

    // 4. Unauthorized third user cannot read the comparison (403)
    const outsider = await request(baseUrl, `/api/v1/compatibility/${comparisonId}`, {
      headers: { 'X-Dev-User-Id': 'user_mallory' },
    });
    expect(outsider.status).toBe(403);

    // 5. Participant withdraws consent & deletes comparison
    const deleted = await request(baseUrl, `/api/v1/compatibility/${comparisonId}`, {
      method: 'DELETE',
      headers: { 'X-Dev-User-Id': 'user_alice' },
    });
    expect(deleted.status).toBe(200);
    expect(deleted.json.deleted).toBe(true);

    // 6. Gone after deletion (404)
    const afterDelete = await request(baseUrl, `/api/v1/compatibility/${comparisonId}`, {
      headers: { 'X-Dev-User-Id': 'user_bob' },
    });
    expect(afterDelete.status).toBe(404);
  });

  test('Private Music Circles enforce >= 3 member privacy floor and >= 2 member overlap for aggregates', async () => {
    const createRes = await request(baseUrl, '/api/v1/circles', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'circle_owner' },
      body: JSON.stringify({
        name: 'Nairobi Late Night',
        displayName: 'Owner',
        explicitConsent: true,
        summary: userASummary,
      }),
    });
    expect(createRes.status).toBe(201);
    const { circleId } = createRes.json;

    // Owner generates an expiring circle invite code
    const inviteRes = await request(baseUrl, `/api/v1/circles/${circleId}/invites`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'circle_owner' },
    });
    expect(inviteRes.status).toBe(201);
    const inviteCode = inviteRes.json.code as string;
    expect(inviteCode).toBeTruthy();

    // With only 1 member, aggregate must NOT expose individual listening data
    const summary1 = await request(baseUrl, `/api/v1/circles/${circleId}/summary`, {
      headers: { 'X-Dev-User-Id': 'circle_owner' },
    });
    expect(summary1.status).toBe(200);
    expect(summary1.json.aggregateAvailable).toBe(false);

    // Member 2 & Member 3 join
    const join2 = await request(baseUrl, `/api/v1/circles/join/${inviteCode}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'circle_m2' },
      body: JSON.stringify({ displayName: 'M2', explicitConsent: true, summary: userBSummary }),
    });
    expect(join2.status).toBe(200);

    const join3 = await request(baseUrl, `/api/v1/circles/join/${inviteCode}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'circle_m3' },
      body: JSON.stringify({ displayName: 'M3', explicitConsent: true, summary: userASummary }),
    });
    expect(join3.status).toBe(200);

    // With 3 contributing members, aggregate is available and excludes single-member-only items
    const summary3 = await request(baseUrl, `/api/v1/circles/${circleId}/summary`, {
      headers: { 'X-Dev-User-Id': 'circle_m2' },
    });
    expect(summary3.status).toBe(200);
    expect(summary3.json.aggregateAvailable).toBe(true);
    const sharedArtists = (summary3.json.commonArtists as Array<{ label: string; memberCount: number }>).map((a) => a.label);
    expect(sharedArtists).toContain('Sauti Sol');
    expect(sharedArtists).not.toContain('Wizkid'); // only circle_m2 had Wizkid

    // Member 3 leaves cleanly
    const leaveRes = await request(baseUrl, `/api/v1/circles/${circleId}/members/me`, {
      method: 'DELETE',
      headers: { 'X-Dev-User-Id': 'circle_m3' },
    });
    expect(leaveRes.status).toBe(200);
    expect(leaveRes.json.removed).toBe(true);
  });

  test('Privacy-preserving retention analytics ingests allowed events and rejects unknown fields', async () => {
    const okEvent = await request(baseUrl, '/api/v1/analytics/retention-events', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'user_alice' },
      body: JSON.stringify({
        eventType: 'daily_insight_viewed',
        surface: 'flow_overview',
      }),
    });
    expect(okEvent.status).toBe(202);

    const badEvent = await request(baseUrl, '/api/v1/analytics/retention-events', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Dev-User-Id': 'user_alice' },
      body: JSON.stringify({
        eventType: 'daily_insight_viewed',
        rawSongTitle: 'PII_MUST_REJECT',
      }),
    });
    expect(badEvent.status).toBe(400);

    const summary = await request(baseUrl, '/api/v1/analytics/retention-summary', {
      headers: { 'X-Dev-User-Id': 'user_alice' },
    });
    expect(summary.status).toBe(200);
    expect(summary.json.measuredEvents.daily_insight_viewed).toBeGreaterThanOrEqual(1);
  });
});
