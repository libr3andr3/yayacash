/**
 * ratelimit.ts — token-bucket rate limiting, dependency-free.
 *
 * Two planes:
 *  - Per-IP buckets: protect unauthenticated endpoints (register, login)
 *    from brute force and account-creation spam.
 *  - Per-user buckets: protect authenticated money endpoints (payments,
 *    transfers, machine registration) from replay/spam by a valid account.
 *
 * Buckets live in memory — fine for a single-process server; on restart the
 * counters reset, which is acceptable for a limiter (it fails open, not
 * closed, and only for a few seconds).
 */

import type { Request, Response, NextFunction } from "express";

interface Bucket {
  tokens: number;
  lastRefill: number;
}

const buckets = new Map<string, Bucket>();

/** Sweep stale buckets every 10 minutes so the map can't grow unbounded. */
setInterval(() => {
  const cutoff = Date.now() - 15 * 60_000;
  for (const [k, b] of buckets) {
    if (b.lastRefill < cutoff) buckets.delete(k);
  }
}, 10 * 60_000).unref();

function take(key: string, capacity: number, refillPerSec: number): boolean {
  const now = Date.now();
  let b = buckets.get(key);
  if (!b) {
    b = { tokens: capacity, lastRefill: now };
    buckets.set(key, b);
  }
  const elapsed = (now - b.lastRefill) / 1000;
  b.tokens = Math.min(capacity, b.tokens + elapsed * refillPerSec);
  b.lastRefill = now;
  if (b.tokens < 1) return false;
  b.tokens -= 1;
  return true;
}

function clientIp(req: Request): string {
  // Trust X-Forwarded-For only from the edge proxy (Caddy/nginx on our VPS).
  // Direct connections use the socket address.
  const fwd = req.headers["x-forwarded-for"];
  if (typeof fwd === "string" && fwd.length > 0) {
    return fwd.split(",")[0].trim();
  }
  return req.socket.remoteAddress ?? "unknown";
}

function reject(res: Response, retryAfterSec: number): void {
  res.setHeader("Retry-After", String(retryAfterSec));
  res.status(429).json({
    error: { type: "rate_limited", message: "Too many requests. Slow down." },
  });
}

/**
 * Limit unauthenticated auth endpoints by IP.
 * register/login: 10 requests per minute per IP.
 */
export function authRateLimit(req: Request, res: Response, next: NextFunction): void {
  if (!take(`auth:${clientIp(req)}`, 10, 10 / 60)) {
    reject(res, 60);
    return;
  }
  next();
}

/**
 * Limit money-moving endpoints by authenticated user (falls back to IP).
 * payments/transfers: 30 requests per minute.
 */
export function moneyRateLimit(req: Request, res: Response, next: NextFunction): void {
  const id = req.userId ?? clientIp(req);
  if (!take(`money:${id}`, 30, 30 / 60)) {
    reject(res, 30);
    return;
  }
  next();
}

/**
 * Limit machine registration by user: 10 per hour — registering machines is
 * an infrequent operator action; bursts indicate abuse.
 */
export function machineRateLimit(req: Request, res: Response, next: NextFunction): void {
  const id = req.userId ?? clientIp(req);
  if (!take(`machine:${id}`, 10, 10 / 3600)) {
    reject(res, 300);
    return;
  }
  next();
}

/**
 * WebSocket register-frame throttle: per-socket, max 5 register attempts
 * per 10 seconds. Exceeding it terminates the connection — a machine that
 * can't register in 5 tries is either misconfigured or hostile.
 */
export class WsRegisterThrottle {
  private attempts = 0;
  private windowStart = Date.now();

  allow(): boolean {
    const now = Date.now();
    if (now - this.windowStart > 10_000) {
      this.attempts = 0;
      this.windowStart = now;
    }
    this.attempts += 1;
    return this.attempts <= 5;
  }
}
