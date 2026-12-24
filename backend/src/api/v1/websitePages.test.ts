import request from 'supertest';
import { createApp } from '../../app';

const app = createApp();

describe('Public product site', () => {
  test.each(['*/*', 'text/html', 'text/html,application/xhtml+xml,*/*;q=0.8'])('public HTML for %s', async accept => {
    const page = await request(app).get('/').set('Accept', accept).set('User-Agent', 'Googlebot/2.1').expect(200);
    expect(page.type).toBe('text/html');
    expect(page.headers.vary).toContain('Accept');
    expect(page.text).toContain('Your music apps play your music');
    expect(page.text).toContain('Download on Google Play');
    expect(page.text).toContain('/product/flow.jpg');
    expect(page.text).toContain('/product/voice.jpg');
  });
  test('explicit API compatibility and honest unknown URLs', async () => {
    await request(app).get('/').set('Accept', 'application/json').expect('Content-Type', /json/).expect(200);
    await request(app).get('/no-such-page').expect(404);
    await request(app).get('/robots.txt').expect('Content-Type', /text\/plain/).expect(/Sitemap: https:\/\/tunemind.co\/sitemap.xml/);
  });
  test('sitemap entries, metadata and navigation targets resolve anonymously', async () => {
    const xml = await request(app).get('/sitemap.xml').expect(200);
    const paths = [...xml.text.matchAll(/<loc>([^<]+)<\/loc>/g)].map(match => new URL(match[1]).pathname);
    expect(paths).toEqual(expect.arrayContaining(['/', '/ai', '/about', '/contact', '/technology', '/privacy', '/terms']));
    const links = new Set<string>();
    for (const route of paths) {
      const response = await request(app).get(route).expect('Content-Type', /html/).expect(200);
      expect(response.text).toContain('rel="canonical" href="https://tunemind.co' + route + '"');
      expect(response.text).toContain('name="description"');
      expect(response.text).not.toContain('noindex');
      expect(response.text).not.toContain('TuneMind Labs');
      expect(response.text).not.toContain('previously synced Spotify');
      expect(response.text).not.toContain('Linked music services can provide tokens');
      const body = response.text.split('<body>')[1];
      expect(body).toContain('TuneMind is operated by Tunemind Technologies, registered in Kenya under business registration number BN-DLSZVBDE.');
      expect(body).toContain('mailto:support@tunemind.co');
      const zendeskMatches = response.text.match(/id="ze-snippet" src="https:\/\/static\.zdassets\.com\/ekr\/snippet\.js\?key=7a86e0dc-1aea-4bb7-bc02-2ef0b75bc321"/g) || [];
      expect(zendeskMatches).toHaveLength(1);
      expect(response.headers['content-security-policy']).toContain('https://static.zdassets.com');
      const json = response.text.match(/<script type="application\/ld\+json">([^<]+)<\/script>/);
      expect(JSON.parse(json![1])).toMatchObject({
        '@type': 'Organization', legalName: 'Tunemind Technologies', url: 'https://tunemind.co/',
        identifier: { value: 'BN-DLSZVBDE' }, address: { addressCountry: 'KE' },
        brand: { name: 'TuneMind' }, email: 'support@tunemind.co',
      });
      for (const match of response.text.matchAll(/(?:href|src)="(\/[^"]*)"/g)) links.add(match[1].split('#')[0]);
    }
    for (const link of links) await request(app).get(link).expect(200);
    await request(app).get('/product/preview.jpg').expect('Content-Type', /image\/jpeg/).expect(200);
  });
});
