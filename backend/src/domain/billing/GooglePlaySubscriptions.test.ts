import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { PGlite } from '@electric-sql/pglite';
import { interpretPlayPurchase, playAccount } from './GooglePlaySubscriptions';

const pro = {
  productId: 'tunemind_pro', offerDetails: { basePlanId: 'pro-monthly' },
  expiryTime: '2030-02-01T00:00:00Z', autoRenewingPlan: { autoRenewEnabled: true },
};

describe('Play subscription state', () => {
  test.each([
    ['ACTIVE', true], ['IN_GRACE_PERIOD', true], ['CANCELED', true],
    ['ON_HOLD', false], ['PAUSED', false], ['PENDING', false], ['EXPIRED', false],
  ])('interprets %s and checks expiry', (state, entitled) => {
    const purchase = { subscriptionState: 'SUBSCRIPTION_STATE_' + state, lineItems: [pro] };
    expect(interpretPlayPurchase(purchase, Date.parse('2030-01-10'))?.entitled).toBe(entitled);
    expect(interpretPlayPurchase(purchase, Date.parse('2030-02-01'))?.entitled).toBe(false);
  });

  test('selects the current line through a deferred plan change and rejects unrelated products', () => {
    const deferred = { productId: 'tunemind_ultra', offerDetails: { basePlanId: 'ultra-monthly' } };
    expect(interpretPlayPurchase({ lineItems: [deferred, pro] })?.product).toBe('tunemind_pro');
    expect(interpretPlayPurchase({ lineItems: [{ ...pro, productId: 'unknown' }] })).toBeNull();
    expect(interpretPlayPurchase({ lineItems: [{ ...pro, offerDetails: { basePlanId: 'annual' } }] })).toBeNull();
    expect(playAccount('account-one')).toMatch(/^[0-9a-f]{64}$/);
    expect(playAccount('account-two')).not.toBe(playAccount('account-one'));
  });
});

describe('Play entitlement storage migration', () => {
  const first = 'f8fab834-84a3-4663-800e-ff04c226d102';
  const second = 'ac70bc95-389b-41ef-9617-5182b63c2b89';
  let db: PGlite;
  beforeAll(async () => {
    db = new PGlite();
    await db.exec(`
      create role anon; create role authenticated; create role service_role;
      create function public.commit_for_you_drop(p_user uuid,p_day text,p_payload jsonb)
        returns jsonb language sql as $$ select p_payload || '{"_newDrop":true}'::jsonb $$;
    `);
    await db.exec(readFileSync(resolve(__dirname, '../../../supabase/migrations/013_google_play_billing.sql'), 'utf8'));
  }, 30_000);
  afterAll(async () => { await db?.close(); });

  test('keeps token ownership across duplicate updates and plan replacements', async () => {
    const record = (user: string, token: string, linked: string | null) => db.query<{ recorded: boolean }>(
      `select public.record_play_subscription($1,$2,'protected','tunemind_pro','pro-monthly',
       'SUBSCRIPTION_STATE_ACTIVE',now()+interval '1 month',true,true,now(),$3) as recorded`,
      [user, token, linked],
    );
    expect((await record(first, 'original', null)).rows[0].recorded).toBe(true);
    expect((await record(second, 'original', null)).rows[0].recorded).toBe(false);
    expect((await record(second, 'replacement', 'original')).rows[0].recorded).toBe(false);
    expect((await record(first, 'replacement', 'original')).rows[0].recorded).toBe(true);
    expect((await record(first, 'original', null)).rows[0].recorded).toBe(true);
    expect((await db.query("select token_hash from public.play_subscription_purchases where not superseded")).rows)
      .toEqual([{ token_hash: 'replacement' }]);
  });

  test('charges persistent usage once and retains previously consumed units when tier changes', async () => {
    const debit = (units: number, cap: number, consume = true) => db.query<{ allowed: boolean }>(
      "select public.consume_subscription_ai_usage($1,'voice',$2,$3,$3,$4) as allowed", [first, units, cap, consume],
    );
    expect((await debit(15, 15, false)).rows[0].allowed).toBe(true);
    expect((await debit(15, 15)).rows[0].allowed).toBe(true);
    expect((await debit(3, 15)).rows[0].allowed).toBe(false);
    expect((await debit(21, 36)).rows[0].allowed).toBe(true);
    expect((await debit(1, 36)).rows[0].allowed).toBe(false);
  });

  test('pins the local For You calendar and rejects a request for a different day', async () => {
    const zone = (input: string) => db.query<{ zone: string }>(
      'select public.for_you_billing_zone($1,$2) as zone', [first,input],
    );
    expect((await zone('Africa/Nairobi')).rows[0].zone).toBe('Africa/Nairobi');
    expect((await zone('Pacific/Honolulu')).rows[0].zone).toBe('Africa/Nairobi');
    await expect(db.query(
      "select public.commit_metered_for_you_drop($1,'1900-01-01@12AM','{}'::jsonb,31)", [first],
    )).rejects.toMatchObject({ code: 'P0003' });
  });
});
