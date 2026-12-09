import http from 'node:http';
import { createApp } from '../../app';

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

describe('Public Wrap Landing Pages & Growth Analytics', () => {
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

  const validPayload = {
    snapshotVersion: 1,
    periodType: 'sunday',
    periodLabel: 'Sunday Wrap',
    dateRangeLabel: 'Nov 29 – Dec 5, 2026',
    displayName: 'Alex',
    themeId: 'molten_amber',
    brandPhrase: 'Your music. Your story.',
    expiresInDays: 30,
    cards: [
      {
        templateId: 'song_obsession',
        category: 'song_relationships',
        visualType: 'hero_stat',
        eyebrow: 'SONG OBSESSION',
        headline: 'Suzanna',
        heroValue: '47',
        heroUnit: 'plays',
        narrative: "You couldn't let go. One song. Seven days. 47 plays.",
        accentHex: '#F59E0B',
        items: [],
      },
    ],
    dna: {
      exploration: 68,
      repetition: 74,
      artistLoyalty: 62,
      diversity: 71,
      rediscovery: 45,
      consistency: 88,
      archetypeId: 'the_repeater',
    },
  };

  it('rejects payloads containing disallowed private fields (PII guard)', async () => {
    const res = await request(baseUrl, '/api/v1/wraps/public', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ...validPayload, email: 'private@example.com', userId: 'u_123' }),
    });
    expect(res.status).toBe(400);
    expect(res.json?.error).toBe('INVALID_WRAP_PAYLOAD');
  });

  it('publishes sanitized Wrap, serves SSR HTML + OG SVG + Play Store redirect, and supports revocation', async () => {
    const pub = await request(baseUrl, '/api/v1/wraps/public', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(validPayload),
    });
    expect(pub.status).toBe(201);
    const { slug, revokeToken } = pub.json;
    expect(typeof slug).toBe('string');
    expect(slug.length).toBeGreaterThanOrEqual(16);

    const page = await request(baseUrl, `/w/${slug}`);
    expect(page.status).toBe(200);
    expect(page.text).toContain('og:title');
    expect(page.text).toContain('og:image');
    expect(page.text).toContain('Discover your own musical story.');
    expect(page.text).toContain('Suzanna');

    const og = await request(baseUrl, `/w/${slug}/og.svg`);
    expect(og.status).toBe(200);
    expect(og.headers.get('content-type')).toContain('image/svg+xml');
    expect(og.text).toContain('<svg');

    const install = await request(baseUrl, `/w/${slug}/install`);
    expect(install.status).toBe(302);
    expect(install.headers.get('location')).toContain('play.google.com/store/apps/details?id=com.tunemind.app');
    expect(install.headers.get('location')).toContain('utm_source%3Dwrap');

    // Wrong revoke token is rejected
    const badRevoke = await request(baseUrl, `/api/v1/wraps/public/${slug}`, {
      method: 'DELETE',
      headers: { 'X-Wrap-Revoke-Token': 'wrong-token' },
    });
    expect(badRevoke.status).toBe(403);

    // Valid revoke token deletes content and causes 404 on subsequent visits
    const okRevoke = await request(baseUrl, `/api/v1/wraps/public/${slug}`, {
      method: 'DELETE',
      headers: { 'X-Wrap-Revoke-Token': revokeToken },
    });
    expect(okRevoke.status).toBe(200);
    const afterRevoke = await request(baseUrl, `/w/${slug}`);
    expect(afterRevoke.status).toBe(404);
  });

  it('serves Android App Links assetlinks.json and aggregates privacy-preserving growth analytics', async () => {
    const links = await request(baseUrl, '/.well-known/assetlinks.json');
    expect(links.status).toBe(200);
    expect(links.json?.[0]?.target?.package_name).toBe('com.tunemind.app');

    const ev = await request(baseUrl, '/api/v1/analytics/wrap-events', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        eventType: 'image_export_completed',
        periodType: 'sunday',
        cardCategory: 'musical_dna',
      }),
    });
    expect(ev.status).toBe(202);

    const dashboard = await request(baseUrl, '/api/v1/analytics/wrap-growth');
    expect(dashboard.status).toBe(200);
    expect(dashboard.json?.measuredTotals?.image_export_completed).toBeGreaterThanOrEqual(1);
    expect(dashboard.json?.measurementNote).toContain('never fabricated');
  });
});
