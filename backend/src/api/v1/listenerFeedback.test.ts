import express from 'express';
import request from 'supertest';
import { PGlite } from '@electric-sql/pglite';
import { readFileSync } from 'node:fs';
import { randomUUID, createHmac } from 'node:crypto';
import path from 'node:path';
import router from './support';
import * as supabase from '../../config/supabase';

const owner = randomUUID();
const secret = 'only-a-local-test-fixture-for-feedback';
const original = process.env.SUPABASE_JWT_SECRET;
const app = express().use(express.json()).use(router);
const body = { id: randomUUID(), experience:'okay', category:'tracking', message:'', app_version:'1.0.6', follow_up:false };
function post(ttl = 600) {
  const encode = (v: object) => Buffer.from(JSON.stringify(v)).toString('base64url');
  const data = encode({alg:'HS256',typ:'JWT'})+'.'+encode({sub:owner,role:'authenticated',exp:Math.floor(Date.now()/1000)+ttl});
  const token = data+'.'+createHmac('sha256',secret).update(data).digest('base64url');
  return request(app).post('/experience').set('Authorization','Bearer '+token);
}
beforeAll(() => { process.env.SUPABASE_JWT_SECRET = secret; });
afterEach(() => jest.restoreAllMocks());
afterAll(() => {
  if (original === undefined) delete process.env.SUPABASE_JWT_SECRET;
  else process.env.SUPABASE_JWT_SECRET = original;
});
test('missing and expired sessions and invalid payloads never reach storage', async () => {
  await request(app).post('/experience').send(body).expect(401);
  await post(-60).send(body).expect(401);
  for (const invalid of [{user_id:owner},{category:'fake'},{message:'x'.repeat(2001)},{follow_up:1},{experience:''}]) {
    await post().send({...body,...invalid}).expect(400);
  }
});
test('no successful receipt on database errors, unconfirmed email or missing client', async () => {
  const spy = jest.spyOn(supabase,'getSupabaseAdminClient').mockReturnValue(null);
  await post().send(body).expect(503);
  const rpc = jest.fn().mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({error:{}})
    .mockResolvedValueOnce({data:'unverified'});
  spy.mockReturnValue({rpc} as never);
  await post().send(body).expect(503);
  await post().send(body).expect(503);
  await post().send({...body,follow_up:true}).expect(422);
});
test('real SQL through API, consent, isolation, duplicate retries and owner limits', async () => {
  const db = new PGlite();
  try {
    const schema = readFileSync(path.resolve(__dirname,'../../../../supabase/schema.sql'),'utf8');
    const table = schema.match(/CREATE TABLE IF NOT EXISTS public\.support_feedback [^;]+;/)![0];
    await db.exec(`CREATE ROLE anon; CREATE ROLE authenticated; CREATE ROLE service_role BYPASSRLS;
      CREATE SCHEMA auth; CREATE TABLE auth.users(id uuid primary key,email text,email_confirmed_at timestamptz);
      INSERT INTO auth.users VALUES ('${owner}','fixture@example.invalid',now()); `+table);
    const migration = readFileSync(path.resolve(__dirname,'../../../supabase/migrations/017_listener_feedback.sql'),'utf8');
    await db.exec(migration);
    await db.exec(migration);
    for (const role of ['authenticated','anon']) {
      const check = await db.query("select has_table_privilege($1,'support_feedback','select') as read,has_function_privilege($1,'submit_listener_feedback(uuid,uuid,text,text,text,text,boolean)','execute') as write",[role]);
      expect(check.rows).toEqual([{read:false,write:false}]);
    }
    await db.exec('SET ROLE service_role');
    const rpc = async (name:string,args:Record<string, unknown>) => {
      expect(name).toBe('submit_listener_feedback');
      const result = await db.query<{result:string}>('select public.submit_listener_feedback($1,$2,$3,$4,$5,$6,$7) as result',Object.values(args));
      return {data:result.rows[0].result};
    };
    jest.spyOn(supabase,'getSupabaseAdminClient').mockReturnValue({rpc} as never);
    await Promise.all([1,2].map(()=>post().send(body).expect(200,{persisted:true,id:body.id})));
    await post().send({...body,message:'changed'}).expect(409);
    expect((await db.query('select user_id,user_email from support_feedback')).rows).toEqual([{user_id:owner,user_email:''}]);
    await post().send({...body,id:randomUUID(),follow_up:true}).expect(200);
    expect((await db.query("select user_email from support_feedback where user_email<>''")).rows).toEqual([{user_email:'fixture@example.invalid'}]);
    for(let i=0;i<3;i++) await post().send({...body,id:randomUUID()}).expect(200);
    await post().send({...body,id:randomUUID()}).expect(429);
    await post().send(body).expect(200);
  } finally { await db.close(); }
},60000);
