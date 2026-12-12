import { PGlite } from '@electric-sql/pglite';
import { readFileSync } from 'node:fs';
import path from 'node:path';

test('private listening policies select and update only the signed-in account', async () => {
  const db = new PGlite();
  const schema = readFileSync(path.resolve(__dirname, '../../../../supabase/schema.sql'), 'utf8');
  const owners = ['00000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000002'];
  const tables = ['agent_interventions', 'listening_events', 'user_taste_genome', 'ml_user_taste_models',
    'discovery_recommendation_outcomes', 'cross_app_track_library', 'track_cards', 'track_play_events', 'user_playlists'];
  try {
    await db.exec(`create schema auth; create role authenticated; create role anon; create role service_role;
      create function auth.uid() returns uuid language sql as $$ select current_setting('test.subject')::uuid $$;
      create function auth.jwt() returns jsonb language sql as $$ select '{}'::jsonb $$;
      grant usage on schema auth to authenticated;`);
    for (const table of tables) {
      const policy = schema.match(new RegExp('CREATE POLICY "Users can manage own ' + table + '"[^;]+;'))?.[0];
      if (!policy) throw new Error('Missing policy for ' + table);
      await db.exec(`create table ${table}(user_id text, title text);
        alter table ${table} enable row level security; grant select, insert, update on ${table} to authenticated;` + policy);
      for (const owner of owners) await db.query(`insert into ${table} values ($1, $2)`, [owner, 'أغنية 🎵']);
      await db.query(`insert into ${table} values ('', 'unassigned')`);
      for (const owner of owners) {
        await db.query("select set_config('test.subject', $1, false)", [owner]);
        await db.exec('set role authenticated');
        expect((await db.query(`select user_id from ${table}`)).rows).toEqual([{ user_id: owner }]);
        expect((await db.query(`update ${table} set title='changed' where user_id <> $1 returning user_id`, [owner])).rows).toEqual([]);
        await expect(db.query(`update ${table} set user_id=$1`, [owners.find(id => id !== owner)])).rejects.toThrow();
        await db.exec('reset role');
      }
    }
    await db.exec('create table support_feedback(message text); grant insert on support_feedback to authenticated, anon;');
    await db.exec('alter table support_feedback add column user_id text; alter table user_playlists add column id uuid; create table user_playlist_items(playlist_id uuid);');
    await db.exec(readFileSync(path.resolve(__dirname, '../../../supabase/migrations/011_nonempty_legacy_owner.sql'), 'utf8'));
    await db.exec(readFileSync(path.resolve(__dirname, '../../../supabase/migrations/010_support_submission_access.sql'), 'utf8'));
    for (const role of ['anon', 'authenticated', 'service_role']) {
      const result = await db.query("select has_table_privilege($1, 'support_feedback', 'INSERT') as allowed", [role]);
      expect(result.rows).toEqual([{ allowed: role === 'service_role' }]);
    }
  } finally {
    await db.close();
  }
}, 60_000);
