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
 * Returns the whole decoded payload, not a user id — `resolveJwtUser` needs the
 * `phone` claim, not just the subject. Always run the result through
 * `resolveJwtUser`; never treat it as a string.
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
 * Turn a verified JWT into a user id.
 *
 * Two kinds of token reach this function and they are NOT interchangeable:
 *
 *   - agente.ceo SSO tokens carry a `phone` claim and MAY provision a new
 *     yaya.cash account, so one yaya identity works across every app.
 *   - Tokens this service issues itself (/auth/login, /auth/web-login) carry a
 *     `userId` and no phone. They must resolve to an account that ALREADY
 *     exists and must never provision one.
 *
 * Both are signed with the same JWT_SECRET, so the claim is what separates
 * them, not the signature.
 *
 * History: this used to be phone-only, and returned null for everything else —
 * which meant every token this service handed out authenticated nothing. The
 * dashboard logged in and then failed every call, and any client that fell back
 * from register to login was locked out. Fixed 2026-08-08.
 */
function resolveJwtUser(payload: JwtPayload): string | null {
  if (payload.phone) return resolveOrProvisionSso(payload);

  const uid = payload.userId;
  if (typeof uid !== "string" || !uid) return null;

  // Existing, active accounts only. A self-issued token is proof of a past
  // login, not authority to create an account.
  const row = db.prepare("SELECT user_id FROM users WHERE user_id = ? AND active = 1").get(uid) as
    | { user_id: string }
    | undefined;
  return row?.user_id ?? null;
}

/**
 * SSO: an agente.ceo-issued JWT (phone + OTC over WhatsApp, shared JWT_SECRET)
 * maps to a yaya.cash account BY PHONE. Lazy-provisions on first use so one
 * yaya identity works across every app.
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

  // Raw API key first. A `ysk_` key short-circuits here and never reaches the
  // JWT branch — which is why every phone in the field is unaffected by
  // anything below it.
  const raw = header.slice(7);
  const userId =
    tryApiKey(raw) ||
    (() => {
      const p = tryJwt(raw);
      return p ? resolveJwtUser(p) : null;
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
 * The cookie branch used to pass the decoded payload OBJECT where a user id
 * string was expected. better-sqlite3 rejects an object as a bind parameter, so
 * resolveTenant() threw and every dashboard request 500'd. Both branches now go
 * through resolveJwtUser(), which always returns a string or null.
 */
export function webAuth(req: Request, res: Response, next: NextFunction): void {
  // 1. Cookie
  const cookieToken = req.cookies?.yaya_session;
  if (cookieToken) {
    const payload = tryJwt(cookieToken);
    const userId = payload ? resolveJwtUser(payload) : null;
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
    const userId =
      tryApiKey(raw) ||
      (() => {
        const p = tryJwt(raw);
        return p ? resolveJwtUser(p) : null;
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
