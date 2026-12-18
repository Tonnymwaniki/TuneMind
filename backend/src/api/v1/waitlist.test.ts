import request from 'supertest';
import { createApp } from '../../app';

jest.mock('../../config/supabase', () => ({
  ...jest.requireActual('../../config/supabase'),
  getSupabaseAdminClient: () => null,
  getLiveSupabaseClient: () => null,
}));

const app = createApp();

describe('Waitlist routes & API', () => {
  it('serves the public website on GET / for HTML clients', async () => {
    const resp = await request(app).get('/').set('Accept', 'text/html');
    expect(resp.status).toBe(200);
    expect(resp.text).toContain('Music intelligence for Android');
    expect(resp.text).toContain('id="pricing"');
    expect(resp.text).not.toContain('id="waitlist-form"');
  });

  it('redirects historical waitlist links to the public site', async () => {
    const resp = await request(app).get('/waitlist');
    expect(resp.status).toBe(302);
    expect(resp.headers.location).toBe('/');
  });

  it('keeps checkout unavailable without configuration and blocks unsigned orders', async () => {
    const config = await request(app).get('/api/v1/checkout/config');
    expect(config.body).toEqual({ enabled: false });
    expect(config.headers['cache-control']).toContain('no-store');
    const order = await request(app).post('/api/v1/checkout/orders').send({ tier: 'PRO', amountKes: 1 });
    expect(order.status).toBe(401);
    const callback = await request(app).post('/api/v1/checkout/payhero/callback/wrong').send({});
    expect(callback.status).toBe(404);
  });

  it('exposes responsive and reduced-motion styles and isolates checkout scripts', async () => {
    const styles = await request(app).get('/launch.css');
    expect(styles.text).toContain('@media(max-width:540px)');
    expect(styles.text).toContain('@media(prefers-reduced-motion:reduce)');
    const checkout = await request(app).get('/subscribe');
    expect(checkout.text).toContain('role="status"');
    expect(checkout.headers['content-security-policy']).toContain("script-src 'self'");
    const js = await request(app).get('/checkout.js');
    expect(() => new (require('node:vm').Script)(js.text)).not.toThrow();
  });

  it('rejects invalid email addresses on POST /api/v1/waitlist', async () => {
    const resp = await request(app)
      .post('/api/v1/waitlist')
      .send({ email: 'not-an-email', preferred_player: 'Spotify' });
    expect(resp.status).toBe(400);
    expect(resp.body.ok).toBe(false);
  });

  it('accepts valid signup, returns closed beta links when opted in, and handles duplicates', async () => {
    const first = await request(app)
      .post('/api/v1/waitlist')
      .send({
        email: 'Listener@Example.com',
        preferred_player: 'Boomplay',
        wants_closed_beta: true,
        referral_source: 'tiktok'
      });
    expect(first.status).toBe(201);
    expect(first.body.ok).toBe(true);
    expect(first.body.already_registered).toBe(false);
    expect(first.body.closed_beta_links?.opt_in).toContain('play.google.com/apps/testing/com.tunemind.app');

    const dup = await request(app)
      .post('/api/v1/waitlist')
      .send({
        email: 'listener@example.com',
        preferred_player: 'Spotify',
        wants_closed_beta: false
      });
    expect(dup.status).toBe(200);
    expect(dup.body.ok).toBe(true);
    expect(dup.body.already_registered).toBe(true);

    const stats = await request(app).get('/api/v1/waitlist/stats');
    expect(stats.status).toBe(200);
    expect(stats.body.ok).toBe(true);
    expect(stats.body.count).toBeGreaterThanOrEqual(1);
  });
});
