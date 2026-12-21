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

  it('removes the website checkout and keeps the website subscription page informational', async () => {
    await request(app).get('/api/v1/checkout/config').expect(404);
    await request(app).post('/api/v1/checkout/orders').send({ tier: 'PRO' }).expect(404);
    await request(app).get('/checkout.js').expect(404);
    const page = await request(app).get('/subscribe').expect(200);
    expect(page.text).toContain('From KSh 249/month in Kenya');
    expect(page.text).toContain('From KSh 499/month in Kenya');
    expect(page.text).toContain('play.google.com/store/apps/details?id=com.tunemind.app');
    expect(page.text).not.toContain('<form');
    const styles = await request(app).get('/launch.css');
    expect(styles.text).toContain('@media(max-width:540px)');
    expect(styles.text).toContain('@media(prefers-reduced-motion:reduce)');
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
