import { PGlite } from '@electric-sql/pglite';
import { readFileSync } from 'node:fs';
import path from 'node:path';
import { randomUUID, createHmac } from 'node:crypto';
import express from 'express';
import request from 'supertest';
import billingRouter from '../../api/v1/billing';
import { requireAuth } from '../../middleware/authMiddleware';
import { requirePremium } from '../../middleware/requirePremium';
import { getSupabaseAdminClient } from '../../config/supabase';
import { activePlaySubscription, readDurableBoostBalance } from './GooglePlaySubscriptions';
import { SubscriptionEntitlementStore as Store } from './SubscriptionEntitlementStore';
import { hasActivePremiumAccess } from '../../middleware/requirePremium';
import { validReviewerGrant } from './ReviewerAccess';

jest.mock('../../config/supabase', () => ({ getSupabaseAdminClient: jest.fn() }));
jest.mock('./GooglePlaySubscriptions', () => ({
  ...jest.requireActual('./GooglePlaySubscriptions'),
  activePlaySubscription: jest.fn(), readDurableBoostBalance: jest.fn(), playConfigured: () => true
}));

const admin = randomUUID(), owner = randomUUID(), other = randomUUID();
const now = Date.now();
const week = 604800000;
const grant = { id: randomUUID(), userId: owner, source: 'reviewer_grant' as const,
  tier: 'ULTRA' as const, issuedAtMs: now - 1000, expiresAtMs: now - 1000 + week };

test('exact boundary, future, malformed and mismatched owner fail closed', () => {
  expect(validReviewerGrant(owner,grant,grant.expiresAtMs-1)).toBe(true);
  expect(validReviewerGrant(owner,grant,grant.expiresAtMs)).toBe(false);
  expect(validReviewerGrant(owner,grant,grant.issuedAtMs-1)).toBe(false);
  expect(validReviewerGrant(owner,{...grant, expiresAtMs:grant.expiresAtMs+1})).toBe(false);
  expect(validReviewerGrant(other,grant)).toBe(false);
});

test('only explicitly allowlisted actors may issue and revoke, and debits require a current grant', async () => {
  const db = new PGlite();
  const migration = (name:string) => readFileSync(path.resolve(__dirname,'../../../supabase/migrations/'+name+'.sql'),'utf8');
  try {
    await db.exec(`create role anon; create role authenticated; create role service_role;
      create schema auth; create table auth.users(id uuid primary key);
      create function auth.uid() returns uuid language sql as $$ select current_setting('test.subject',true)::uuid $$;
      insert into auth.users values ('${admin}'),('${owner}'),('${other}');
      create table public.subscription_ai_usage(user_id uuid,usage_date date,feature text,units integer,
        primary key(user_id,usage_date,feature));`);
    await db.exec(migration('014_weekly_limits_and_boosts').split('create table if not exists public.play_boost_purchases')[0] + ' commit;');
    const sql = migration('018_reviewer_access');
    await db.exec(sql);
    await db.exec(sql);
    await db.query('insert into tunemind_review.admins values($1)',[admin]);
    const login = async (id:string) => {
      await db.exec('reset role; set role authenticated');
      await db.query("select set_config('test.subject',$1,false)",[id]);
    };
    const issue = (id:string) => db.query<{result:{id:string,issued_at:string,expires_at:string}}>(
      "select public.manage_reviewer_grant('issue',$1) as result",[id]);
    const revoke = (id:string, key:string) => db.query("select public.manage_reviewer_grant('revoke',$1,$2)",[id,key]);
    await db.exec('set role anon');
    await expect(issue(owner)).rejects.toThrow();
    await login(other);
    await expect(issue(owner)).rejects.toThrow();
    await expect(db.exec('select * from tunemind_review.grants')).rejects.toThrow();
    await expect(db.exec('insert into tunemind_review.admins values(gen_random_uuid())')).rejects.toThrow();
    await expect(db.query('select public.active_reviewer_grant($1)',[owner])).rejects.toThrow();
    await login(admin);
    await expect(issue(admin)).rejects.toThrow();
    await expect(issue(randomUUID())).rejects.toThrow();
    const first = (await issue(owner)).rows[0].result;
    expect(Date.parse(first.expires_at)-Date.parse(first.issued_at)).toBe(week);
    expect((await issue(owner)).rows[0].result).toEqual(first);
    await expect(revoke(other,first.id)).rejects.toThrow();
    await login(owner);
    await expect(revoke(owner,first.id)).rejects.toThrow();
    await db.exec('reset role; set role service_role');
    const lookup = async (id:string) => (await db.query('select public.active_reviewer_grant($1) as grant_info',[id])).rows[0];
    expect(await lookup(other)).toEqual({grant_info:null});
    expect(await lookup(owner)).toMatchObject({grant_info:{userId:owner,id:first.id}});
    const debit = async (id:string,key:string) => (await db.query<{ok:boolean}>(
      "select public.consume_reviewer_ai_usage($1,$2,'agent',1,1,2,3,true) as ok",[id,key])).rows[0].ok;
    expect(await debit(other,first.id)).toBe(false);
    expect(await debit(owner,first.id)).toBe(true);
    expect(await debit(owner,first.id)).toBe(false);
    await login(admin);
    await revoke(owner,first.id);
    await db.exec('reset role; set role service_role');
    expect(await lookup(owner)).toEqual({grant_info:null});
    expect(await debit(owner,first.id)).toBe(false);
    await login(admin);
    const second = (await issue(owner)).rows[0].result;
    expect(second.id).not.toBe(first.id);
    await expect(revoke(owner,first.id)).rejects.toThrow();
    await db.exec("reset role; update tunemind_review.grants set issued_at=now()-interval '169 hours', expires_at=now()-interval '1 hour' where revoked_at is null");
    expect(await lookup(owner)).toEqual({grant_info:null});
    expect((await db.query('select units from subscription_ai_usage')).rows).toEqual([{units:1}]);
  } finally { await db.close(); }
},60000);

describe('effective benefits and payment identity', () => {
  const env = process.env;
  const rpc = jest.fn();
  beforeEach(() => {
    process.env = {...env, NODE_ENV:'production',TUNEMIND_PREMIUM_AI_ENABLED:'true',TUNEMIND_AI_PUBLIC_TESTING:'false'};
    (activePlaySubscription as jest.Mock).mockResolvedValue(null);
    (readDurableBoostBalance as jest.Mock).mockResolvedValue({});
    rpc.mockReset().mockImplementation(async name => ({data:name==='active_reviewer_grant'?grant:true}));
    const chain = {select:()=>chain,eq:()=>chain,gte:()=>chain,lte:()=>({data:[]})};
    (getSupabaseAdminClient as jest.Mock).mockReturnValue({rpc,from:()=>chain});
  });
  afterEach(()=>{process.env=env;});
  test('complimentary Ultra does not invent purchases, switch off paywalls or affect other users',async()=>{
    const ent = await Store.getEntitlement(owner);
    expect(ent).toMatchObject({tier:'FREE',effectiveTier:'ULTRA',planId:null,autoRenewing:false,
      currentPeriodEndMs:null,billingSource:'none',verificationMode:'none',isTrial:false,
      paywallEnforced:true,aiOpenAccess:false,dailyAgentLimit:35,weeklyVoiceMinutesLimit:40,monthlyForYouLimit:62});
    expect(hasActivePremiumAccess(ent)).toBe(true);
    expect(hasActivePremiumAccess(await Store.getEntitlement(other))).toBe(false);
    rpc.mockResolvedValue({data:null});
    expect(hasActivePremiumAccess(await Store.getEntitlement(owner))).toBe(false);
    expect((await Store.checkAndConsumeAiQuota(owner,'agent')).allowed).toBe(false);
  });
  test.each(['agent','voice_sec','for_you'] as const)('uses paced limits for %s without boost or legacy fallback',async feature=>{
    expect((await Store.checkAndConsumeAiQuota(owner,feature)).allowed).toBe(true);
    expect(rpc).toHaveBeenCalledWith('consume_reviewer_ai_usage',expect.objectContaining({p_grant:grant.id,p_user:owner,p_feature:feature}));
    rpc.mockImplementation(async name=>name==='active_reviewer_grant'?{data:grant}:{data:false});
    expect((await Store.checkAndConsumeAiQuota(owner,feature)).allowed).toBe(false);
    expect(rpc.mock.calls.some(([name])=>name.includes('boost'))).toBe(false);
  });
  test('authenticated endpoint ignores a different requested owner and premium middleware rechecks revocation',async()=>{
    const secret = 'local-fixture-only-not-a-production-credential';
    process.env.SUPABASE_JWT_SECRET = secret;
    const bearer = (sub:string) => {
      const encode = (part:object)=>Buffer.from(JSON.stringify(part)).toString('base64url');
      const input = encode({alg:'HS256',typ:'JWT'})+'.'+encode({sub,role:'authenticated',exp:Math.floor(Date.now()/1000)+300});
      return 'Bearer '+input+'.'+createHmac('sha256',secret).update(input).digest('base64url');
    };
    const api = express().use('/billing',billingRouter);
    api.get('/premium',requireAuth,requirePremium,(_req,res)=>{res.sendStatus(204);});
    await request(api).get('/billing/entitlement').expect(401);
    const wrong = await request(api).get('/billing/entitlement?userId='+owner).set('Authorization',bearer(other)).expect(200);
    expect(wrong.body.entitlement).toMatchObject({userId:other,reviewerGrant:null,effectiveTier:'FREE'});
    await request(api).get('/premium').set('Authorization',bearer(other)).expect(402);
    await request(api).get('/premium').set('Authorization',bearer(owner)).expect(204);
    rpc.mockResolvedValue({data:null});
    await request(api).get('/premium').set('Authorization',bearer(owner)).expect(402);
  });
  test('paid Pro survives revocation and outage, paid Ultra takes precedence',async()=>{
    const play={product:'tunemind_pro',tier:'PRO',expiry:now+week*2,renew:true};
    (activePlaySubscription as jest.Mock).mockResolvedValue(play);
    expect(await Store.getEntitlement(owner)).toMatchObject({tier:'PRO',effectiveTier:'ULTRA',autoRenewing:true,
      planId:play.product,currentPeriodEndMs:play.expiry,billingSource:'google_play'});
    rpc.mockRejectedValue(new Error('offline'));
    const pro = await Store.getEntitlement(owner);
    expect(pro.effectiveTier).toBe('PRO');
    expect(hasActivePremiumAccess(pro)).toBe(true);
    (activePlaySubscription as jest.Mock).mockResolvedValue({...play,tier:'ULTRA',product:'tunemind_ultra'});
    expect(await Store.getEntitlement(owner)).toMatchObject({tier:'ULTRA',reviewerGrant:null});
  });
});
