import type { Request, Response, NextFunction } from "express";
import { db } from "./db.js";
import { hashApiKey, verifyJwt } from "./crypto.js";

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

/**
 * API-key lookup is O(1): the stored value IS sha256(raw key), so we hash the
 * presented key and SELECT by it directly. No user scan, no cache, no
 * staleness window — a key works the instant its account is created and dies
 * the instant it is rotated.
 */
function tryApiKey(raw: string): string | null {
  if (!raw.startsWith("ysk_") || raw.length < 20) return null;
  const row = db
    .prepare("SELECT user_id FROM users WHERE api_key_hash = ? AND active = 1")
    .get(hashApiKey(raw)) as { user_id: string } | undefined;
  return row?.user_id ?? null;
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
