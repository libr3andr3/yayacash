import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

export function generateId(prefix: string): string {
  return `${prefix}_${crypto.randomBytes(16).toString("hex")}`;
}

export function generateApiKey(): { raw: string; hash: string; prefix: string } {
  const raw = `ysk_${crypto.randomBytes(32).toString("hex")}`;
  const hash = crypto.createHash("sha256").update(raw).digest("hex");
  const prefix = raw.slice(0, 15) + "...";
  return { raw, hash, prefix };
}

export function hashApiKey(raw: string): string {
  return crypto.createHash("sha256").update(raw).digest("hex");
}

export function verifyApiKey(raw: string, hash: string): boolean {
  // timingSafeEqual throws on a length mismatch, and `hash` can be absent or
  // malformed for a row that was never issued a key — a throw here would 500
  // the auth path instead of returning "no".
  if (typeof raw !== "string" || typeof hash !== "string") return false;
  const a = Buffer.from(hashApiKey(raw));
  const b = Buffer.from(hash);
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

export function hashPassword(password: string): string {
  const salt = crypto.randomBytes(16).toString("hex");
  const hash = crypto.pbkdf2Sync(password, salt, 100_000, 64, "sha512").toString("hex");
  return `${salt}:${hash}`;
}

export function verifyPassword(password: string, stored: string): boolean {
  const [salt, hash] = stored.split(":");
  const verify = crypto.pbkdf2Sync(password, salt, 100_000, 64, "sha512").toString("hex");
  return crypto.timingSafeEqual(Buffer.from(hash), Buffer.from(verify));
}

// ── JWT for web sessions ──

/**
 * This used to be `process.env.JWT_SECRET || randomBytes(32)`, and JWT_SECRET
 * was never set in the deployment — so the secret changed on every restart and
 * silently invalidated every dashboard session and operator token. Now that
 * login hands back a long-lived JWT, that would log out every phone on each
 * deploy, so the secret has to outlive the process.
 *
 * Precedence: explicit env (R3: chmod-600 env file), else a secret persisted
 * once into the data volume.
 */
function loadJwtSecret(): string {
  if (process.env.JWT_SECRET) return process.env.JWT_SECRET;

  const dataDir = process.env.DATA_DIR || path.join(path.dirname(fileURLToPath(import.meta.url)), "..", "data");
  const secretPath = path.join(dataDir, "jwt-secret");

  try {
    const existing = fs.readFileSync(secretPath, "utf8").trim();
    if (existing) return existing;
  } catch {
    /* not created yet */
  }

  const generated = crypto.randomBytes(32).toString("hex");
  try {
    fs.writeFileSync(secretPath, generated, { mode: 0o600 });
    console.warn(`[crypto] JWT_SECRET was not set — generated and persisted one at ${secretPath}`);
  } catch (e) {
    console.error(
      `[crypto] JWT_SECRET is not set and ${secretPath} is not writable (${(e as Error).message}). ` +
        `Sessions will be invalidated on every restart.`,
    );
  }
  return generated;
}

const JWT_SECRET = loadJwtSecret();

export function signJwt(payload: Record<string, unknown>, expiresInSec = 86400): string {
  const header = Buffer.from(JSON.stringify({ alg: "HS256", typ: "JWT" })).toString("base64url");
  const now = Math.floor(Date.now() / 1000);
  const body = Buffer.from(JSON.stringify({ ...payload, iat: now, exp: now + expiresInSec })).toString("base64url");
  const sig = crypto.createHmac("sha256", JWT_SECRET).update(`${header}.${body}`).digest("base64url");
  return `${header}.${body}.${sig}`;
}

export function verifyJwt(token: string): Record<string, unknown> | null {
  try {
    const [header, body, sig] = token.split(".");
    const expected = crypto.createHmac("sha256", JWT_SECRET).update(`${header}.${body}`).digest("base64url");
    if (!crypto.timingSafeEqual(Buffer.from(sig), Buffer.from(expected))) return null;
    const payload = JSON.parse(Buffer.from(body, "base64url").toString());
    if (payload.exp && payload.exp < Math.floor(Date.now() / 1000)) return null;
    return payload;
  } catch {
    return null;
  }
}
