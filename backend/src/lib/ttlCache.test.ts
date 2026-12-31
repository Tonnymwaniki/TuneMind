import { normalizeCacheKey, TtlCache } from './ttlCache';

describe('TtlCache', () => {
  test('returns cached values within TTL and expires afterwards', () => {
    const cache = new TtlCache<string>('test', 1000, 10);
    cache.set('k1', 'v1', 1000, 10_000);
    expect(cache.get('k1', 10_500)).toBe('v1');
    expect(cache.get('k1', 11_000)).toBeUndefined();
  });

  test('evicts least-recently-used entry when maxEntries is reached', () => {
    const cache = new TtlCache<string>('lru', 60_000, 2);
    cache.set('a', '1', 60_000, 1000);
    cache.set('b', '2', 60_000, 1001);
    // Touch 'a' so 'b' becomes least-recently-used
    expect(cache.get('a', 1002)).toBe('1');
    cache.set('c', '3', 60_000, 1003);
    expect(cache.get('b', 1004)).toBeUndefined();
    expect(cache.get('a', 1004)).toBe('1');
    expect(cache.get('c', 1004)).toBe('3');
  });

  test('deduplicates concurrent in-flight requests (stampede protection)', async () => {
    const cache = new TtlCache<string[]>('stampede', 60_000, 10);
    let calls = 0;
    const loader = async () => {
      calls++;
      await new Promise(resolve => setTimeout(resolve, 25));
      return ['track-1', 'track-2'];
    };

    const [r1, r2, r3] = await Promise.all([
      cache.getOrLoad('ke|afrobeats', loader),
      cache.getOrLoad('ke|afrobeats', loader),
      cache.getOrLoad('ke|afrobeats', loader)
    ]);

    expect(calls).toBe(1);
    expect(r1).toEqual(['track-1', 'track-2']);
    expect(r2).toEqual(['track-1', 'track-2']);
    expect(r3).toEqual(['track-1', 'track-2']);
    expect(cache.stats().deduped).toBe(2);

    // Next call hits cache directly
    const r4 = await cache.getOrLoad('ke|afrobeats', loader);
    expect(calls).toBe(1);
    expect(r4).toEqual(['track-1', 'track-2']);
    expect(cache.stats().hits).toBe(1);
  });

  test('respects shouldCache predicate and does not cache rejected promises', async () => {
    const cache = new TtlCache<string[]>('guard', 60_000, 10);
    let attempts = 0;

    // Empty result skipped by shouldCache
    const empty = await cache.getOrLoad(
      'empty',
      async () => {
        attempts++;
        return [];
      },
      { shouldCache: arr => arr.length > 0 }
    );
    expect(empty).toEqual([]);
    expect(cache.get('empty')).toBeUndefined();

    // Failing loader does not poison cache
    await expect(
      cache.getOrLoad('fail', async () => {
        attempts++;
        throw new Error('upstream 503');
      })
    ).rejects.toThrow('upstream 503');

    const recovered = await cache.getOrLoad('fail', async () => {
      attempts++;
      return ['ok'];
    });
    expect(recovered).toEqual(['ok']);
    expect(attempts).toBe(3);
  });

  test('normalizes cache keys consistently', () => {
    expect(normalizeCacheKey('  KE ', 'Afro  Beats', 5)).toBe('ke|afro beats|5');
  });
});
