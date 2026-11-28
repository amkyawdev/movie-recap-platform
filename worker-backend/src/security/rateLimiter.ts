/**
 * Best-effort fixed-window rate limiter.
 *
 * Production deployments should ALSO enable Cloudflare Rate Limiting in front
 * of the Worker. This limiter gives us per-account/route protection that works
 * in tests and in `wrangler dev` (memory fallback) and across isolates when a
 * KV namespace is bound (fixed-window counter, not perfectly atomic).
 */

export interface RateResult {
  allowed: boolean;
  remaining: number;
  resetAt: number; // epoch ms
  retryAfterSeconds: number;
}

export interface RateLimiter {
  hit(key: string, limit: number, windowSeconds: number, now?: number): Promise<RateResult>;
}

interface WindowBucket {
  count: number;
  windowStart: number;
}

/** In-process limiter — used for tests and as a last resort. */
export class MemoryRateLimiter implements RateLimiter {
  private buckets = new Map<string, WindowBucket>();

  async hit(key: string, limit: number, windowSeconds: number, now = Date.now()): Promise<RateResult> {
    const windowStart = Math.floor(now / (windowSeconds * 1000)) * (windowSeconds * 1000);
    const resetAt = windowStart + windowSeconds * 1000;
    const cur = this.buckets.get(key);
    if (!cur || cur.windowStart !== windowStart) {
      this.buckets.set(key, { count: 1, windowStart });
      return { allowed: true, remaining: limit - 1, resetAt, retryAfterSeconds: 0 };
    }
    cur.count += 1;
    const allowed = cur.count <= limit;
    return {
      allowed,
      remaining: Math.max(0, limit - cur.count),
      resetAt,
      retryAfterSeconds: allowed ? 0 : Math.max(1, Math.ceil((resetAt - now) / 1000)),
    };
  }
}

/** KV-backed limiter. KV get/put is eventually consistent; good enough defensively. */
export class KVRateLimiter implements RateLimiter {
  constructor(private kv: KVNamespace, private prefix = 'rl:') {}

  async hit(key: string, limit: number, windowSeconds: number, now = Date.now()): Promise<RateResult> {
    const windowStart = Math.floor(now / (windowSeconds * 1000)) * (windowSeconds * 1000);
    const resetAt = windowStart + windowSeconds * 1000;
    const kvKey = `${this.prefix}${key}:${windowStart}`;
    const raw = await this.kv.get(kvKey);
    const count = raw ? Number(raw) + 1 : 1;
    await this.kv.put(kvKey, String(count), { expirationTtl: windowSeconds });
    const allowed = count <= limit;
    return {
      allowed,
      remaining: Math.max(0, limit - count),
      resetAt,
      retryAfterSeconds: allowed ? 0 : Math.max(1, Math.ceil((resetAt - now) / 1000)),
    };
  }
}

export function createRateLimiter(kv?: KVNamespace): RateLimiter {
  return kv ? new KVRateLimiter(kv) : new MemoryRateLimiter();
}
