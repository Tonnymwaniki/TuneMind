import * as db from './lib/db';
import { get_era_snapshot, get_life_timeline } from './tools/chatContext';
import type { GraphCtx } from './tools/common';

function context(userId?: string): GraphCtx {
  return { state: { candidateIds: [] }, rankedLists: [], trace: [], turns: 1, userId };
}

afterEach(() => jest.restoreAllMocks());

test('an empty year remains explicitly uncovered in the rendered era snapshot', async () => {
  const builder = {
    select: jest.fn().mockReturnThis(),
    eq: jest.fn().mockReturnThis(),
    order: jest.fn().mockReturnThis(),
    limit: jest.fn().mockResolvedValue({ data: [], error: null }),
  };
  jest.spyOn(db, 'getGraphDb').mockReturnValue({
    from: () => builder,
  } as unknown as ReturnType<typeof db.getGraphDb>);
  const ctx = context();
  const snapshot = await get_era_snapshot.run({ year: 2012, region: 'KE' }, ctx);
  expect(snapshot).toEqual({ year: 2012, region: 'KE', coverage: 'none', charts: [] });
  expect(ctx.eraSnapshots).toEqual([snapshot]);
});

test('private timeline reads refuse anonymous turns and use only the authenticated context', async () => {
  const builder = {
    select: jest.fn().mockReturnThis(),
    eq: jest.fn().mockReturnThis(),
    order: jest.fn().mockReturnThis(),
    limit: jest.fn().mockResolvedValue({ data: [], error: null }),
  };
  const access = jest.spyOn(db, 'getGraphDb').mockReturnValue({
    from: () => builder,
  } as unknown as ReturnType<typeof db.getGraphDb>);
  await expect(get_life_timeline.run({}, context())).resolves.toHaveProperty('error');
  expect(access).not.toHaveBeenCalled();
  await get_life_timeline.run({ user_id: 'client-hint' }, context('verified-owner'));
  expect(builder.eq).toHaveBeenCalledWith('user_id', 'verified-owner');
});
