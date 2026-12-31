/**
 * Bounded, LRU-evicting in-memory TTL cache with in-flight request deduplication
 * (cache-stampede protection).
 *
 * SECURITY RULE: Use ONLY for public, non-personal music catalog/charts/lyrics/news data.
 * Never store user-scoped listening history, auth tokens, or private chat transcripts here.
 */

export interface TtlCacheStats {
  name: string;
  size: number;
  maxEntries: number;
  hits: number;
  misses: number;
  deduped: number;
  hitRate: number;
}

interface CacheEntry<V> {
  value: V;
  expiresAtMs: number;
}

export class TtlCache<V> {
  private readonly store = new Map<string, CacheEntry<V>>();
  private readonly inFlight = new Map<string, Promise<V>>();
  private hits = 0;
  private misses = 0;
  private deduped = 0;

  constructor(
    private readonly name: string,
    private readonly defaultTtlMs: number,
    private readonly maxEntries: number = 500
  ) {}

  get(key: string, nowMs: number = Date.now()): V | undefined {
    const entry = this.store.get(key);
    if (!entry) return undefined;
    if (nowMs >= entry.expiresAtMs) {
      this.store.delete(key);
      return undefined;
    }
    // Refresh LRU order
    this.store.delete(key);
    this.store.set(key, entry);
    this.hits++;
    return entry.value;
  }

  set(key: string, value: V, ttlMs: number = this.defaultTtlMs, nowMs: number = Date.now()): void {
    if (ttlMs <= 0 || this.maxEntries <= 0) return;
    if (this.store.has(key)) {
      this.store.delete(key);
    } else if (this.store.size >= this.maxEntries) {
      const oldestKey = this.store.keys().next().value;
      if (oldestKey !== undefined) {
        this.store.delete(oldestKey);
      }
    }
    this.store.set(key, { value, expiresAtMs: nowMs + ttlMs });
  }

  delete(key: string): void {
    this.store.delete(key);
  }

  clear(): void {
    this.store.clear();
    this.inFlight.clear();
  }

  /**
   * Returns a cached value if fresh, deduplicates concurrent loads for the same key,
   * and caches only when `shouldCache(value)` returns true. Never caches thrown errors.
   */
  async getOrLoad(
    key: string,
    loader: () => Promise<V>,
    options?: {
      ttlMs?: number;
      shouldCache?: (value: V) => boolean;
      bypass?: boolean;
    }
  ): Promise<V> {
    if (options?.bypass) {
      return loader();
    }

    const cached = this.get(key);
    if (cached !== undefined) {
      return cached;
    }

    const pending = this.inFlight.get(key);
    if (pending) {
      this.deduped++;
      return pending;
    }

    this.misses++;
    const promise = (async () => {
      try {
        const value = await loader();
        const allowCache = options?.shouldCache ? options.shouldCache(value) : true;
        if (allowCache) {
          this.set(key, value, options?.ttlMs ?? this.defaultTtlMs);
        }
        return value;
      } finally {
        this.inFlight.delete(key);
      }
    })();

    this.inFlight.set(key, promise);
    return promise;
  }

  stats(): TtlCacheStats {
    const total = this.hits + this.misses;
    return {
      name: this.name,
      size: this.store.size,
      maxEntries: this.maxEntries,
      hits: this.hits,
      misses: this.misses,
      deduped: this.deduped,
      hitRate: total > 0 ? Number((this.hits / total).toFixed(3)) : 0
    };
  }
}

export function normalizeCacheKey(...parts: Array<string | number | boolean | null | undefined>): string {
  return parts
    .map(part => String(part ?? '').trim().toLowerCase().replace(/\s+/g, ' '))
    .join('|');
}
