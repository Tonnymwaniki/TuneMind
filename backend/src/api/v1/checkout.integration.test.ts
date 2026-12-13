import { createHmac, randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { createClient } from '@supabase/supabase-js';
import request from 'supertest';
import { createApp } from '../../app';
import * as supabase from '../../config/supabase';

jest.setTimeout(30_000);

const checkout = '/api/v1/checkout';
const entitlement = '/api/v1/billing/entitlement';
const voiceAdmission = '/api/v1/realtime/admission';
const signingSecret = 'local-checkout-fixture-signing-secret';
const callbackSecret = 'a'.repeat(64);
const databaseOrigin = 'https://checkout-database.invalid';
const merchantOrigin = 'https://checkout-merchant.invalid';
const paidAmount = 10;
const proAllowance = {
  version: 'test-fixture', dailyAgentLimit: 2, monthlyAgentLimit: 5, dailyVoiceMinutesLimit: 3,
  monthlyVoiceMinutesLimit: 10, maxContinuousVoiceMinutes: 2, monthlyDeepResearchLimit: 1,
  dailyForYouLimit: 2, monthlyForYouLimit: 5,
};

function bearer(userId: string) {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256' })).toString('base64url');
  const claims = Buffer.from(JSON.stringify({ sub: userId, exp: Math.floor(Date.now() / 1000) + 300 })).toString('base64url');
  const unsigned = `${header}.${claims}`;
  return 'Bearer ' + unsigned + '.' + createHmac('sha256', signingSecret).update(unsigned).digest('base64url');
}

function identifier(value: string) {
  if (!/^[a-z_]+$/.test(value)) throw new Error(`Unsupported fixture column ${value}`);
  return `"${value}"`;
}

// A small PostgREST fixture backed by PostgreSQL. It only implements the requests used by checkout.
function postgresFetch(db: PGlite): typeof fetch {
  return async (input, options) => {
    const req = new Request(input, options);
    const url = new URL(req.url);
    const table = url.pathname.split('/').at(-1) || '';
    if (url.origin !== databaseOrigin || !url.pathname.startsWith('/rest/v1/')) throw new Error('Unexpected database request');
    const values: unknown[] = [];
    const param = (value: unknown) => '$' + values.push(value);
    const select = url.searchParams.get('select');
    const projection = select ? select.split(',').map(identifier).join(', ') : '*';
    const returning = select ? ` returning ${projection}` : '';
    const predicates = [...url.searchParams.entries()].flatMap(([name, filter]) => {
      if (['select', 'order', 'limit'].includes(name)) return [];
      const separator = filter.indexOf('.');
      const operator = filter.slice(0, separator);
      const value = filter.slice(separator + 1);
      const column = identifier(name);
      if (operator === 'is' && value === 'null') return [`${column} is null`];
      if (operator === 'in' && /^\([a-z,]+\)$/.test(value)) {
        return [`${column} in (${value.slice(1, -1).split(',').map(param).join(', ')})`];
      }
      const comparison = { eq: '=', lte: '<=', gt: '>' }[operator];
      if (!comparison) throw new Error(`Unsupported fixture filter ${filter}`);
      return [`${column} ${comparison} ${param(value)}`];
    });
    const where = predicates.length ? ' where ' + predicates.join(' and ') : '';
    let sql: string;
    if (req.method === 'POST' && url.pathname.includes('/rpc/')) {
      if (!['activate_website_subscription', 'record_website_payment_reversal'].includes(table)) throw new Error('Unexpected fixture RPC');
      const args = Object.entries(await req.json() as Record<string, unknown>)
        .map(([key, value]) => `${identifier(key)} => ${param(value)}`);
      sql = `select public.${identifier(table)}(${args.join(', ')}) as result`;
    } else {
      if (!['website_payment_orders', 'website_subscription_periods'].includes(table)) throw new Error('Unexpected fixture table');
      const relation = `public.${identifier(table)}`;
      if (req.method === 'GET') {
        const order = url.searchParams.get('order');
        const limit = url.searchParams.get('limit');
        if (order && order !== 'expires_at.desc') throw new Error('Unexpected fixture ordering');
        if (limit && limit !== '1') throw new Error('Unexpected fixture limit');
        sql = `select ${projection} from ${relation}${where}${order ? ' order by expires_at desc' : ''}${limit ? ' limit 1' : ''}`;
      } else if (req.method === 'POST') {
        const body = await req.json() as Record<string, unknown>;
        sql = `insert into ${relation} (${Object.keys(body).map(identifier).join(', ')}) values (${Object.values(body).map(param).join(', ')})${returning}`;
      } else if (req.method === 'PATCH') {
        const fields = Object.entries(await req.json() as Record<string, unknown>)
          .map(([key, value]) => `${identifier(key)} = ${param(value)}`);
        sql = `update ${relation} set ${fields.join(', ')}${where}${returning}`;
      } else throw new Error(`Unsupported fixture method ${req.method}`);
    }
    try {
      const { rows } = await db.transaction(async tx => {
        await tx.exec('set local role service_role');
        return tx.query<{ result: unknown }>(sql, values);
      });
      if (url.pathname.includes('/rpc/')) return Response.json(rows[0].result);
      if (!select && req.method !== 'GET') return new Response(null, { status: 204 });
      return Response.json(req.headers.get('accept')?.includes('vnd.pgrst.object') ? rows[0] : rows);
    } catch (error) {
      if ((error as { code?: string }).code !== '23505') throw error;
      return Response.json({ code: '23505', message: 'Duplicate order or receipt' }, { status: 409 });
    }
  };
}

describe('website checkout using simulated provider responses only', () => {
  const env = process.env;
  const founder = randomUUID();
  const other = randomUUID();
  const reference = 'PAYHERO-FIXTURE';
  const receipt = 'MPESA-FIXTURE';
  let db: PGlite;
  let app: ReturnType<typeof createApp>;
  let providerStatus: 'QUEUED' | 'SUCCESS' | 'FAILED';
  let ledgerAmount: number;
  let dispatchFails: boolean;
  let dispatches: number;
  let sentOrderId: string;

  beforeAll(async () => {
    db = new PGlite();
    await db.exec(`
      create role anon; create role authenticated; create role service_role bypassrls;
      create schema auth; create table auth.users (id uuid primary key);
      create table public.user_subscriptions (user_id text, tier text, current_period_end timestamptz);
      grant select on public.user_subscriptions to service_role;
    `);
    await db.exec(await readFile(path.resolve(__dirname, '../../../supabase/migrations/009_website_checkout.sql'), 'utf8'));
    await db.query('insert into auth.users(id) values ($1), ($2)', [founder, other]);
  });

  afterAll(async () => { await db?.close(); });

  beforeEach(async () => {
    await db.exec('truncate public.website_payment_orders, public.website_subscription_periods');
    providerStatus = 'QUEUED';
    ledgerAmount = paidAmount;
    dispatchFails = false;
    dispatches = 0;
    sentOrderId = '';
    process.env = {
      ...env, NODE_ENV: 'production', SUPABASE_URL: databaseOrigin, SUPABASE_ANON_KEY: 'sb_publishable_fixture',
      SUPABASE_JWT_SECRET: signingSecret, PAYHERO_BASIC_AUTH_TOKEN: 'fake-payhero-token', PAYHERO_CHANNEL_ID: '3',
      PAYHERO_CALLBACK_SECRET: callbackSecret, TUNEMIND_CHECKOUT_PUBLIC_ORIGIN: merchantOrigin,
      TUNEMIND_PAYHERO_MODE: 'test', TUNEMIND_PAYHERO_TEST_USER_ID: founder, TUNEMIND_PAYHERO_LIVE_APPROVED: 'false',
      TUNEMIND_PLAY_PURCHASES_APPROVED: 'false', TUNEMIND_WEBSITE_PLANS_APPROVED: 'true', TUNEMIND_PREMIUM_AI_ENABLED: 'true',
      TUNEMIND_WEBSITE_PLANS_JSON: JSON.stringify({
        PRO: { amountKes: paidAmount, allowance: proAllowance },
        ULTRA: { amountKes: 20, allowance: { ...proAllowance, dailyAgentLimit: 3 } },
      }),
    };
    const client = createClient(databaseOrigin, 'local-test-key', { global: { fetch: postgresFetch(db) },
      auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false } });
    jest.spyOn(supabase, 'getSupabaseAdminClient').mockReturnValue(client);
    jest.spyOn(supabase, 'getLiveSupabaseClient').mockReturnValue(null);
    jest.spyOn(global, 'fetch').mockImplementation(async (input, init) => {
      const url = new URL(String(input));
      if (url.origin !== 'https://backend.payhero.co.ke') throw new Error('Network requests are disabled in this test');
      expect(init?.headers).toMatchObject({ Authorization: 'Basic fake-payhero-token' });
      switch (url.pathname) {
        case '/api/v2/payments':
          dispatches++;
          if (dispatchFails) throw new Error('Simulated STK timeout');
          const paymentRequest = JSON.parse(String(init?.body));
          sentOrderId = paymentRequest.external_reference;
          expect(paymentRequest).toMatchObject({
            amount: paidAmount, channel_id: 3, phone_number: '0712345678', provider: 'm-pesa',
            callback_url: `${merchantOrigin}${checkout}/payhero/callback/${callbackSecret}`,
          });
          return Response.json({ success: true, status: 'QUEUED', reference });
        case '/api/v2/transaction-status':
          expect(url.searchParams.get('reference')).toBe(reference);
          return Response.json({ success: providerStatus !== 'FAILED', status: providerStatus, provider: 'm-pesa',
            reference: providerStatus === 'SUCCESS' ? receipt : reference, provider_reference: receipt,
            external_reference: sentOrderId, amount: ledgerAmount });
        case '/api/v2/transactions':
          return Response.json({ transactions: [{ transaction_reference: reference, provider_reference: receipt, amount: ledgerAmount, currency: 'KES', channel_id: 3 }] });
        default: throw new Error(`Unexpected simulated PayHero request ${url.pathname}`);
      }
    });
    app = createApp();
  });

  afterEach(() => { process.env = env; jest.restoreAllMocks(); });

  const order = (user = founder, requestId = randomUUID()) => request(app).post(`${checkout}/orders`)
    .set('Authorization', bearer(user)).send({ tier: 'PRO', phone: '+254712345678', requestId, amountKes: 1 });

  const notify = (id: string, secret = callbackSecret) => request(app).post(`${checkout}/payhero/callback/${secret}`)
    .send({ status: true, response: { User_Reference: id, Amount: paidAmount, MPESA_Reference: receipt } });

  const readEntitlement = (user = founder) => request(app).get(entitlement).set('Authorization', bearer(user)).expect(200);

  it('creates one order and exposes Pro to Android only after independently verifying payment', async () => {
    const logger = jest.spyOn(console, 'log').mockImplementation(() => {});
    const key = randomUUID();
    await request(app).get(`${checkout}/config`).expect(200, {
      enabled: true, authUrl: databaseOrigin, publicKey: 'sb_publishable_fixture',
    });
    await request(app).get(`${checkout}/plans`).set('Authorization', bearer(founder)).expect(200, {
      enabled: true, plans: [{ tier: 'PRO', amountKes: paidAmount }, { tier: 'ULTRA', amountKes: 20 }],
    });
    await order(other).expect(503);
    const created = (await order(founder, key).expect(202)).body.order;
    expect(created).toMatchObject({ state: 'pending', amount_kes: paidAmount });
    expect((await order(founder, key).expect(200)).body.order.id).toBe(created.id);
    expect((await order().expect(409)).body.order.id).toBe(created.id);
    expect(dispatches).toBe(1);
    await request(app).get(`${checkout}/orders/${created.id}`).set('Authorization', bearer(other)).expect(404);
    await request(app).post(voiceAdmission).set('Authorization', bearer(founder)).send({}).expect(402);
    await notify(created.id, 'b'.repeat(64)).expect(404);
    await notify(created.id).expect(204);
    expect((await readEntitlement()).body.entitlement.tier).toBe('FREE');

    await db.query('update public.website_payment_orders set next_check_at = now() where id = $1', [created.id]);
    providerStatus = 'SUCCESS';
    await notify(created.id).expect(204);
    await notify(created.id).expect(204);
    const logs = logger.mock.calls.map(([line]) => line).join('\n');
    expect(logs).toContain(`${checkout}/payhero/callback/[redacted]`);
    expect(logs).not.toContain(callbackSecret);
    expect((await readEntitlement()).body.entitlement).toMatchObject({
      userId: founder, tier: 'PRO', hasProAccess: true, billingSource: 'payhero', autoRenewing: false,
      dailyAgentLimit: proAllowance.dailyAgentLimit, dailyVoiceMinutesLimit: proAllowance.dailyVoiceMinutesLimit,
      dailyForYouRefreshLimit: proAllowance.dailyForYouLimit, playPurchasesEnabled: false,
    });
    expect((await readEntitlement(other)).body.entitlement.tier).toBe('FREE');
    await request(app).post(voiceAdmission).set('Authorization', bearer(founder)).send({}).expect(200, { allowed: true });
    expect((await db.query('select order_id from public.website_subscription_periods')).rows).toEqual([{ order_id: created.id }]);
  });

  it.each([
    { status: 'FAILED', amount: paidAmount, expected: 'failed' },
    { status: 'SUCCESS', amount: paidAmount - 1, expected: 'review' },
  ] as const)('keeps Free when provider outcome is $expected', async ({ status, amount, expected }) => {
    const created = (await order().expect(202)).body.order;
    providerStatus = status;
    ledgerAmount = amount;
    const checked = await request(app).get(`${checkout}/orders/${created.id}`).set('Authorization', bearer(founder)).expect(200);
    expect(checked.body.order.state).toBe(expected);
    expect((await readEntitlement()).body.entitlement.tier).toBe('FREE');
  });

  it('recovers a payment by polling without a callback and removes access after reversal', async () => {
    const created = (await order().expect(202)).body.order;
    const reopened = await request(app).get(`${checkout}/orders/open`).set('Authorization', bearer(founder)).expect(200);
    expect(reopened.body.order.id).toBe(created.id);
    providerStatus = 'SUCCESS';
    const checked = await request(app).get(`${checkout}/orders/${created.id}`).set('Authorization', bearer(founder)).expect(200);
    expect(checked.body.order.state).toBe('paid');
    expect((await readEntitlement()).body.entitlement.tier).toBe('PRO');
    const client = supabase.getSupabaseAdminClient()!;
    const args = { p_order: created.id, p_receipt: receipt, p_reversal_reference: 'SIMULATED-REVERSAL' };
    expect(await client.rpc('record_website_payment_reversal', args)).toMatchObject({ data: true, error: null });
    expect(await client.rpc('record_website_payment_reversal', args)).toMatchObject({ data: true, error: null });
    await notify(created.id).expect(204);
    expect((await readEntitlement()).body.entitlement.tier).toBe('FREE');
    await request(app).post(voiceAdmission).set('Authorization', bearer(founder)).send({}).expect(402);
  });

  it('checks manual renewals, receipt uniqueness, and database permissions with migration 009', async () => {
    await db.exec(await readFile(path.resolve(__dirname, '../../../supabase/tests/website_checkout.sql'), 'utf8'));
  });

  it('keeps new live purchases closed while premium AI is coming soon', async () => {
    process.env.TUNEMIND_PAYHERO_MODE = 'live';
    process.env.TUNEMIND_PAYHERO_LIVE_APPROVED = 'true';
    process.env.TUNEMIND_PREMIUM_AI_ENABLED = 'false';
    await request(app).get(`${checkout}/config`).expect(200, { enabled: false });
    await request(app).get(`${checkout}/plans`).set('Authorization', bearer(founder))
      .expect(200, { enabled: false, plans: [] });
    await order().expect(503);
    expect(dispatches).toBe(0);
  });

  it('blocks checkout in off mode and avoids re-dispatch after an unknown result', async () => {
    process.env.TUNEMIND_PAYHERO_MODE = 'off';
    await request(app).get(`${checkout}/config`).expect(200, { enabled: false });
    await order().expect(503);
    expect(dispatches).toBe(0);

    process.env.TUNEMIND_PAYHERO_MODE = 'test';
    dispatchFails = true;
    const key = randomUUID();
    const created = (await order(founder, key).expect(202)).body.order;
    expect(created.state).toBe('unknown');
    expect((await order(founder, key).expect(200)).body.order.id).toBe(created.id);
    expect((await order().expect(409)).body.order.id).toBe(created.id);
    expect(dispatches).toBe(1);
    expect((await readEntitlement()).body.entitlement.tier).toBe('FREE');
  });
});
