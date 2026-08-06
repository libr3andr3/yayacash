import type { Request, Response, NextFunction } from "express";
import { db } from "./db.js";
import { hashApiKey, verifyApiKey, verifyJwt } from "./crypto.js";

// ── User cache for HMAC-key API authentication fallback ─────
// Cached 60s TTL — rapid retries don't hammer DB on every call.
let _userCache: { user_id: string; api_key_hash: string }[] | null = null;
let _cacheTs = 0;
const CACHE_TTL_MS = 60_000;

function getCachedUsers(): { user_id: string; api_key_hash: string }[] {
  const now = Date.now();
  if (_userCache && (now - _cacheTs) < CACHE_TTL_MS) return _userCache!;
  _userCache = db.prepare("SELECT user_id, api_key_hash FROM users WHERE active = 1").all() as any[];
  _cacheTs = now;
  return _userCache!;
}

declare global {
  namespace Express {
    interface Request {
      userId?: string;
      tenantId?: string;
    }
  }
}

function resolveTenant(userId: string): string | undefined {
  const t = db.prepare("SELECT id FROM tenants WHERE user_id = ? AND active = 1 LIMIT 1").get(userId) as
    | { id: string }
    | undefined;
  return t?.id;
}

function tryJwt(token: string): string | null {
  const payload = verifyJwt(token);
  return payload?.userId ? (payload.userId as string) : null;
}

function tryApiKey(raw: string): string | null {
  const users = getCachedUsers();
  for (const u of users) {
    if (verifyApiKey(raw, u.api_key_hash)) return u.user_id;
  }
  return null;
}

export function apiKeyAuth(req: Request, res: Response, next: NextFunction): void {
  const header = req.headers.authorization;
  if (!header?.startsWith("Bearer ")) {
    res.status(401).json({ error: { type: "authentication_error", message: "Missing API key" } });
    return;
  }

  const raw = header.slice(7);
  const userId = tryJwt(raw) || tryApiKey(raw);
  if (!userId) {
    res.status(401).json({ error: { type: "authentication_error", message: "Invalid credentials" } });
    return;
  }

  req.userId = userId;
  req.tenantId = resolveTenant(userId);
  next();
}

export function webAuth(req: Request, res: Response, next: NextFunction): void {
  const cookieToken = req.cookies?.yaya_session;
  if (cookieToken) {
    const userId = tryJwt(cookieToken);
    if (userId) {
      req.userId = userId;
      req.tenantId = resolveTenant(userId);
      next();
      return;
    }
    res.clearCookie("yaya_session");
  }

  const header = req.headers.authorization;
  if (header?.startsWith("Bearer ")) {
    const raw = header.slice(7);
    const userId = tryJwt(raw) || tryApiKey(raw);
    if (userId) {
      req.userId = userId;
      req.tenantId = resolveTenant(userId);
      next();
      return;
    }
  }

  res.status(401).json({ error: { type: "authentication_error", message: "Not authenticated" } });
}

export { apiKeyAuth as authMiddleware };
