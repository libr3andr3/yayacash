import type { Request, Response, NextFunction } from "express";
import { db } from "./db.js";
import { verifyApiKey, verifyJwt, generateApiKey, hashPassword } from "./crypto.js";
import crypto from "node:crypto";

declare global {
  namespace Express {
    interface Request {
      userId?: string;
      tenantId?: string;
    }
  }
}

type JwtPayload = Record<string, unknown>;

function resolveTenant(userId: string): string | undefined {
  const t = db.prepare("SELECT id FROM tenants WHERE user_id = ? AND active = 1 LIMIT 1").get(userId) as
    | { id: string }
    | undefined;
  return t?.id;
}

/**
 * Returns the whole decoded payload, not a user id.
 *
 * It was changed to do this so `resolveOrProvisionSso` could read the `phone`
 * claim off an agente.ceo token. See the WARNING on `webAuth` — the cookie
 * branch was never updated to match and still treats this as a string.
 */
function tryJwt(token: string): JwtPayload | null {
  const payload = verifyJwt(token);
  return payload?.userId ? payload : null;
}

/**
 * Linear scan over every active user, hashing the presented key against each
 * row. O(users) per authenticated request.
 */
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

/**
 * SSO: an agente.ceo-issued JWT (phone + OTC over WhatsApp, shared JWT_SECRET)
 * maps to a yaya.cash account BY PHONE. Lazy-provisions on first use so one
 * yaya identity works across every app.
 *
 * A token WITHOUT a `phone` claim resolves to null. Every JWT this service
 * issues itself — from /auth/login and /auth/web-login — is exactly that, so
 * none of them can authenticate. See the WARNING on `webAuth`.
 */
function resolveOrProvisionSso(payload: JwtPayload): string | null {
  const phone = payload.phone as string | undefined;
  if (!phone) return null;

  const existing = db.prepare("SELECT user_id FROM users WHERE phone = ? LIMIT 1").get(phone) as
    | { user_id: string }
    | undefined;
  if (existing) return existing.user_id;

  const userId = `sso_${payload.userId ?? phone}`;
  const tenantId = (payload.tenantId as string | undefined) ?? `sso_t_${phone}`;
  const { hash, prefix } = generateApiKey();
  const now = Date.now();

  db.prepare(
    "INSERT INTO users (id, user_id, password_hash, email, api_key_hash, api_key_prefix, active, created_at, updated_at, phone) VALUES (?,?,?,?,?,?,1,?,?,?)",
  ).run(
    `usr_sso_${phone}`,
    userId,
    hashPassword(crypto.randomBytes(32).toString("hex")),
    null,
    hash,
    prefix,
    now,
    now,
    phone,
  );
  db.prepare(
    "INSERT INTO tenants (id, user_id, device_id, device_name, active, created_at, updated_at) VALUES (?,?,?,?,1,?,?)",
  ).run(tenantId, userId, `sso-${phone}`, "Yaya SSO (agente.ceo)", now, now);

  console.log(`[sso] provisioned yaya.cash account for ${phone} (${userId})`);
  return userId;
}

/** API key Bearer auth — for programmatic access (Android app, curl, SDK). */
export function apiKeyAuth(req: Request, res: Response, next: NextFunction): void {
  const header = req.headers.authorization;
  if (!header?.startsWith("Bearer ")) {
    res.status(401).json({ error: { type: "authentication_error", message: "Missing API key" } });
    return;
  }

  const raw = header.slice(7);
  const userId =
    tryApiKey(raw) ||
    (() => {
      const p = tryJwt(raw);
      return p ? resolveOrProvisionSso(p) : null;
    })();

  if (!userId) {
    res.status(401).json({ error: { type: "authentication_error", message: "Invalid credentials" } });
    return;
  }

  req.userId = userId;
  req.tenantId = resolveTenant(userId);
  next();
}

/**
 * Web auth — cookie first, then Bearer (JWT or API key).
 *
 * ┌─ WARNING — BOTH BRANCHES ARE BROKEN FOR A JWT, AS DEPLOYED ────────────┐
 * │                                                                        │
 * │ Cookie branch: `tryJwt` returns the decoded PAYLOAD OBJECT, and this   │
 * │ code treats it as a user id string. It gets assigned to req.userId and │
 * │ passed to resolveTenant(), where better-sqlite3 rejects an object as a │
 * │ bind parameter and throws — the request 500s.                          │
 * │                                                                        │
 * │ Bearer branch: a JWT this service issued has no `phone` claim, so      │
 * │ resolveOrProvisionSso() returns null and the request 401s.             │
 * │                                                                        │
 * │ Net effect on production: /auth/web-login hands the dashboard a token  │
 * │ that no route will accept, so every dashboard call fails (500 with the │
 * │ cookie, 401 without it). A raw `ysk_` API key works fine on both       │
 * │ branches — which is the only reason the Android app still works.       │
 * │                                                                        │
 * │ Reproduced 2026-08-08 by running this build against a scratch DB.      │
 * │ Left as-is so this source matches the deployed dist/ byte for byte in  │
 * │ behaviour. Fixing it means returning payload.userId in the cookie      │
 * │ branch — and redeploying.                                              │
 * └────────────────────────────────────────────────────────────────────────┘
 */
export function webAuth(req: Request, res: Response, next: NextFunction): void {
  // 1. Cookie
  const cookieToken = req.cookies?.yaya_session;
  if (cookieToken) {
    const userId = tryJwt(cookieToken);
    if (userId) {
      // Faithful to the deployed build: an object lands in both of these.
      req.userId = userId as unknown as string;
      req.tenantId = resolveTenant(userId as unknown as string);
      next();
      return;
    }
    res.clearCookie("yaya_session");
  }

  // 2. Bearer header (JWT or API key)
  const header = req.headers.authorization;
  if (header?.startsWith("Bearer ")) {
    const raw = header.slice(7);
    const userId =
      tryApiKey(raw) ||
      (() => {
        const p = tryJwt(raw);
        return p ? resolveOrProvisionSso(p) : null;
      })();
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
