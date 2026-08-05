/**
 * validate.ts — the single policy plane for the yaya.cash API.
 *
 * Every route that touches money, identity, or machine control goes through
 * these functions. Nothing validates ad-hoc inside a route handler — if a
 * check is missing here, it does not exist anywhere.
 *
 * Design rules:
 *  - Amounts are smallest-unit integers (cents). Floats from clients are
 *    rejected, never rounded — a client sending 0.009 is an attack, not a
 *    rounding case.
 *  - Allowlists, not denylists: currencies, wallets, and statuses must be on
 *    the explicit list or the request dies.
 *  - Errors are uniform: the attacker learns "invalid_request", never which
 *    field was right (no resource enumeration via error text).
 */

/** Max charge: 1,000,000.00 in any currency (100M smallest units). */
export const MAX_AMOUNT_UNITS = 100_000_000;

export const CURRENCIES = new Set([
  "USD", "PEN", "COP", "MXN", "BRL", "ARS", "CLP",
]);

export const WALLETS = new Set([
  "YAPE", "PLIN", "NEQUI", "DAVIPLATA",
  "PIX", "MERCADOPAGO", "CODI", "DIMO", "ZELLE",
]);

export interface ParsedAmount {
  /** Smallest units (cents). Always a safe integer. */
  units: number;
}

/**
 * Parse a client-supplied amount into smallest units.
 * Accepts: integer units directly, or a string/number with at most 2
 * decimal places. Rejects floats with more precision (attack or bug),
 * negatives, zero, NaN, Infinity, and anything above MAX_AMOUNT_UNITS.
 * Returns null on any rejection — the caller responds 400 uniformly.
 */
export function parseAmount(raw: unknown): ParsedAmount | null {
  if (raw === null || raw === undefined) return null;

  let units: number;

  if (typeof raw === "number") {
    if (!Number.isFinite(raw)) return null;
    // Integers are treated as display units (dollars) by the app contract —
    // amount: 1 means $1.00. Convert, guarding against fractional sneaks.
    const scaled = raw * 100;
    if (!Number.isInteger(scaled)) return null; // 0.009 → 0.9 cents → reject
    units = scaled;
  } else if (typeof raw === "string") {
    const m = raw.trim().match(/^(\d{1,9})(?:\.(\d{1,2}))?$/);
    if (!m) return null;
    units = parseInt(m[1], 10) * 100 + (m[2] ? parseInt(m[2].padEnd(2, "0"), 10) : 0);
  } else {
    return null;
  }

  if (units <= 0) return null;
  if (units > MAX_AMOUNT_UNITS) return null;
  if (!Number.isSafeInteger(units)) return null;

  return { units };
}

/** Normalize + validate a currency code against the allowlist. */
export function assertCurrency(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  const code = raw.trim().toUpperCase();
  return CURRENCIES.has(code) ? code : null;
}

/** Normalize + validate a wallet type against the allowlist. */
export function assertWallet(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  const w = raw.trim().toUpperCase();
  return WALLETS.has(w) ? w : null;
}

/** userId/deviceId/machineId: printable ASCII, bounded length. */
export function assertIdentifier(raw: unknown, maxLen = 64): string | null {
  if (typeof raw !== "string") return null;
  const s = raw.trim();
  if (s.length === 0 || s.length > maxLen) return null;
  if (!/^[A-Za-z0-9._@-]+$/.test(s)) return null;
  return s;
}

/** Free-text fields (description, senderName): bounded, control chars stripped. */
export function sanitizeText(raw: unknown, maxLen = 140): string | null {
  if (raw === null || raw === undefined) return null;
  if (typeof raw !== "string") return null;
  // Strip control characters except space; cap length.
  const clean = raw.replace(/[\x00-\x1F\x7F]/g, "").trim().slice(0, maxLen);
  return clean.length > 0 ? clean : null;
}
