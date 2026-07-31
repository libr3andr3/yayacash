import type { Request, Response, NextFunction } from "express";
import { db } from "./db.js";
import { verifyApiKey, verifyJwt } from "./crypto.js";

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
  const users = db.prepare("SELECT user_id, api_key_hash FROM users WHERE active = 1").all() as {
    user_id: string;
    api_key_hash: string;
  }[];
  for (const u of users) {
    if (verifyApiKey(raw, u.api_key_hash)) return u.user_id;
  }
  return null;
}

/** API key Bearer auth — for programmatic access (Android app, curl, SDK). */
export function apiKeyAuth(req: Request, res: Response, next: NextFunction): void {
  const header = req.headers.authorization;
  if (!header?.startsWith("Bearer ")) {
    res.status(401).json({ error: { type: "authentication_error", message: "Missing API key" } });
    return;
  }

  const raw = header.slice(7);
  const userId = tryApiKey(raw) || tryJwt(raw);
  if (!userId) {
    res.status(401).json({ error: { type: "authentication_error", message: "Invalid credentials" } });
    return;
  }

  req.userId = userId;
  req.tenantId = resolveTenant(userId);
  next();
}

/** Web auth — cookie first, then Bearer (JWT or API key). */
export function webAuth(req: Request, res: Response, next: NextFunction): void {
  // 1. Cookie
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

  // 2. Bearer header (JWT or API key)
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

// Re-export with old name for backward compat
export { apiKeyAuth as authMiddleware };
