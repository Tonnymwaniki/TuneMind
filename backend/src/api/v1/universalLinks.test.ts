import http from 'node:http';
import { createApp } from '../../app';
import {
  detectRecordingVersion,
  scoreCandidateMatch,
  validateProviderUrl,
} from '../../domain/universalLinks/trackResolver';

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

describe('Universal Music Links V1 (Resolver, URL Security, Public Webpage & Analytics)', () => {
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

  test('Track matcher distinguishes remixes/live/acoustic/sped-up and verifies exact ISRC matches', () => {
    expect(detectRecordingVersion('Anybody (Remix)')).toBe('remix');
    expect(detectRecordingVersion('Anybody - Live at O2')).toBe('live');
    expect(detectRecordingVersion('Anybody (Sped Up)')).toBe('sped_up');
    expect(detectRecordingVersion('Anybody')).toBe('studio');

    // Exact ISRC -> VERIFIED
    const isrcMatch = scoreCandidateMatch(
      { title: 'Anybody', artist: 'Burna Boy', isrc: 'USAT21903647' },
      { title: 'Anybody', artist: 'Burna Boy', isrc: 'USAT21903647' }
    );
    expect(isrcMatch.state).toBe('VERIFIED');
    expect(isrcMatch.confidence).toBeGreaterThanOrEqual(0.95);

    // Studio vs Remix -> MUST NOT merge (AMBIGUOUS)
    const versionMismatch = scoreCandidateMatch(
      { title: 'Anybody', artist: 'Burna Boy', durationMs: 188_000 },
      { title: 'Anybody (Remix)', artist: 'Burna Boy', durationMs: 210_000 }
    );
    expect(versionMismatch.state).toBe('AMBIGUOUS');

    // Different recordings with identical title & wrong artist -> AMBIGUOUS
    const diffArtist = scoreCandidateMatch(
      { title: 'Dreams', artist: 'Fleetwood Mac', durationMs: 257_000 },
      { title: 'Dreams', artist: 'Cranberries', durationMs: 271_000 }
    );
    expect(diffArtist.state).toBe('AMBIGUOUS');
  });

  test('validateProviderUrl blocks unsafe schemes, SSRF IPs, and spoofed open-redirect hosts', () => {
    expect(validateProviderUrl('spotify', 'https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT')).toBeTruthy();
    expect(validateProviderUrl('audiomack', 'https://audiomack.com/search?q=burna+boy')).toBeTruthy();
    expect(validateProviderUrl('boomplay', 'https://www.boomplay.com/search/default/burna')).toBeTruthy();

    // Unsafe URLs must be rejected
    expect(validateProviderUrl('spotify', 'javascript:alert(1)')).toBeNull();
    expect(validateProviderUrl('spotify', 'http://open.spotify.com/track/abc')).toBeNull();
    expect(validateProviderUrl('spotify', 'https://evil-spotify.com/track/abc')).toBeNull();
    expect(validateProviderUrl('spotify', 'https://127.0.0.1/track/abc')).toBeNull();
  });

  test('Full Universal Music Link lifecycle: create, deduplicate, render webpage + OG SVG, Play Store CTA, broken report & analytics', async () => {
    const create1 = await request(baseUrl, '/api/v1/universal-links', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        title: 'Anybody',
        artist: 'Burna Boy',
        album: 'African Giant',
        durationMs: 188_000,
        knownSpotifyTrackId: '4cOdK2wGLETKBW3PvgPWqT',
        skipRemoteLookups: true,
      }),
    });
    expect(create1.status).toBe(201);
    const slug = create1.json.slug as string;
    expect(slug).toBeTruthy();
    expect(create1.json.publicUrl).toContain(`/s/${slug}`);
    const spotifyLink = (create1.json.providers as Array<any>).find((p) => p.providerId === 'spotify');
    const boomplayLink = (create1.json.providers as Array<any>).find((p) => p.providerId === 'boomplay');
    expect(spotifyLink.matchState).toBe('VERIFIED');
    expect(spotifyLink.isDirectTrackLink).toBe(true);
    expect(boomplayLink.matchState).toBe('SEARCH_ONLY');
    expect(boomplayLink.isDirectTrackLink).toBe(false);

    // Duplicate creation reuses the exact same stable slug
    const create2 = await request(baseUrl, '/api/v1/universal-links', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        title: 'Anybody',
        artist: 'Burna Boy',
        skipRemoteLookups: true,
      }),
    });
    expect(create2.status).toBe(200);
    expect(create2.json.slug).toBe(slug);
    expect(create2.json.reused).toBe(true);

    // Public webpage renders mobile HTML with OG metadata, preferred platform JS, and zero auto-play
    const page = await request(baseUrl, `/s/${slug}`);
    expect(page.status).toBe(200);
    expect(page.text).toContain('TUNEMIND MUSIC LINK');
    expect(page.text).toContain('Anybody');
    expect(page.text).toContain('og:image');
    expect(page.text).toContain('tunemind_preferred_platform');

    // Social preview SVG
    const svg = await request(baseUrl, `/s/${slug}/og.svg`);
    expect(svg.status).toBe(200);
    expect(svg.text).toContain('<svg');
    expect(svg.text).toContain('Anybody');

    // Play Store CTA redirect
    const cta = await request(baseUrl, `/s/${slug}/install`);
    expect(cta.status).toBe(302);
    expect(cta.headers.get('location')).toContain('play.google.com/store/apps/details');

    // Broken link report
    const rep = await request(baseUrl, `/api/v1/universal-links/${slug}/report`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ providerId: 'spotify', reason: 'wrong_version' }),
    });
    expect(rep.status).toBe(202);

    // Analytics rejects unknown PII fields with 400
    const badAnalytics = await request(baseUrl, '/api/v1/analytics/universal-link-events', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ eventType: 'verified_provider_clicked', userEmail: 'leak@example.com' }),
    });
    expect(badAnalytics.status).toBe(400);

    const summary = await request(baseUrl, '/api/v1/analytics/universal-link-summary');
    expect(summary.status).toBe(200);
    expect(summary.json.measuredEvents.public_link_visited).toBeGreaterThanOrEqual(1);
  });
});
