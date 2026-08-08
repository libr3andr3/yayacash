import { Router, json } from "express";
import crypto from "node:crypto";
import { db } from "./db.js";
import { generateId, generateApiKey, hashPassword, verifyPassword, signJwt, verifyJwt } from "./crypto.js";
import { authMiddleware, webAuth } from "./auth.js";
import { sendUnlock } from "./machine-ws.js";

const api = Router();
api.use(json());

/** Operator phones stay logged in for a year; they are dedicated devices. */
const LOGIN_TOKEN_TTL_SEC = 365 * 24 * 60 * 60;

/** Default play time granted by one payment. */
const DEFAULT_DURATION_SEC = 180;

// ────────── auth ──────────

api.post("/auth/register", (req, res) => {
  const { userId, password, email } = req.body as {
    userId?: string;
    password?: string;
    email?: string;
  };

  if (!userId?.trim() || !password?.trim()) {
    res.status(400).json({ error: { type: "invalid_request", message: "userId and password required" } });
    return;
  }

  if (password.length < 6) {
    res.status(400).json({ error: { type: "invalid_request", message: "Password must be at least 6 characters" } });
    return;
  }

  const existing = db.prepare("SELECT id FROM users WHERE user_id = ?").get(userId);
  if (existing) {
    res.status(409).json({ error: { type: "conflict", message: "User ID already taken" } });
    return;
  }

  const id = generateId("usr");
  const now = Date.now();
  const key = generateApiKey();
  const pwHash = hashPassword(password);

  db.prepare(`
    INSERT INTO users (id, user_id, password_hash, email, api_key_hash, api_key_prefix, created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
  `).run(id, userId, pwHash, email ?? null, key.hash, key.prefix, now, now);

  res.status(201).json({
    userId,
    apiKey: key.raw,
    message: "Cuenta creada. Guarda esta API key — no se mostrará de nuevo.",
  });
});

api.post("/auth/login", (req, res) => {
  const { userId, password } = req.body as { userId?: string; password?: string };

  if (!userId?.trim() || !password?.trim()) {
    res.status(400).json({ error: { type: "invalid_request", message: "userId and password required" } });
    return;
  }

  const user = db
    .prepare("SELECT id, user_id, password_hash, email FROM users WHERE user_id = ? AND active = 1")
    .get(userId) as { id: string; user_id: string; password_hash: string; email: string | null } | undefined;

  if (!user || !verifyPassword(password, user.password_hash)) {
    res.status(401).json({ error: { type: "authentication_error", message: "Invalid credentials" } });
    return;
  }

  // Login does NOT rotate the API key. It used to, which meant every trip
  // through the setup screen silently invalidated the key already stored on
  // this phone and on any other device or ESP32 using it — the app looked like
  // it was "resetting the API key" on launch. Rotation is now an explicit,
  // deliberate action: POST /api/account/rotate-key.
  //
  // We hand back a long-lived bearer token instead. authMiddleware accepts
  // either a raw API key or a JWT, so this drops into the existing `apiKey`
  // field without breaking APKs already in the field.
  //
  // CAVEAT, as deployed: authMiddleware only accepts a JWT that carries a
  // `phone` claim (the agente.ceo SSO path). This one does not, so the token
  // handed back here authenticates nothing. A phone that falls back from
  // register to login therefore cannot enroll or forward payments. See the
  // WARNING in auth.ts.
  const token = signJwt({ userId: user.user_id, email: user.email }, LOGIN_TOKEN_TTL_SEC);

  res.json({
    userId: user.user_id,
    apiKey: token,
    token,
    expiresIn: LOGIN_TOKEN_TTL_SEC,
    email: user.email,
  });
});

// ────────── tenant enrollment ──────────

api.post("/tenants/enroll", authMiddleware, (req, res) => {
  const { deviceId, deviceName } = req.body as {
    deviceId?: string;
    deviceName?: string;
  };

  if (!deviceId?.trim()) {
    res.status(400).json({ error: { type: "invalid_request", message: "deviceId required" } });
    return;
  }

  if (!req.userId) {
    res.status(401).json({ error: { type: "authentication_error", message: "Not authenticated" } });
    return;
  }

  const now = Date.now();
  const userId = req.userId;

  // Enrolling is idempotent per (user, device).
  //
  // This route used to unconditionally deactivate the current tenant and mint a
  // brand new one. Machines are bound to tenant_id and nothing re-pointed them,
  // so re-running setup on the same phone orphaned every machine the operator
  // owned: the app stopped listing them and the ESP32 could never register
  // again. Re-enrolling the same device now returns the tenant it already has.
  const enrolled = db.transaction(() => {
    const existing = db
      .prepare("SELECT id FROM tenants WHERE user_id = ? AND device_id = ? ORDER BY created_at DESC LIMIT 1")
      .get(userId, deviceId) as { id: string } | undefined;

    if (existing) {
      // Same phone as before — reactivate it and stand every other one down.
      db.prepare("UPDATE tenants SET active = 0, updated_at = ? WHERE user_id = ? AND id != ?").run(
        now,
        userId,
        existing.id,
      );
      db.prepare("UPDATE tenants SET active = 1, device_name = ?, updated_at = ? WHERE id = ?").run(
        deviceName ?? null,
        now,
        existing.id,
      );
      return { tenantId: existing.id, reused: true, migrated: 0 };
    }

    // Genuinely a different device. Carry the operator's machines across to it
    // rather than stranding them on the tenant we are about to deactivate.
    const previous = db
      .prepare("SELECT id FROM tenants WHERE user_id = ? AND active = 1")
      .all(userId) as { id: string }[];

    const tenantId = generateId("tnt");
    db.prepare(`
      INSERT INTO tenants (id, user_id, device_id, device_name, created_at, updated_at)
      VALUES (?, ?, ?, ?, ?, ?)
    `).run(tenantId, userId, deviceId, deviceName ?? null, now, now);

    let migrated = 0;
    for (const p of previous) {
      migrated += db
        .prepare("UPDATE machines SET tenant_id = ?, updated_at = ? WHERE tenant_id = ?")
        .run(tenantId, now, p.id).changes;
    }

    db.prepare("UPDATE tenants SET active = 0, updated_at = ? WHERE user_id = ? AND id != ?").run(
      now,
      userId,
      tenantId,
    );

    return { tenantId, reused: false, migrated };
  })();

  // Set tenantId on request for downstream use
  req.tenantId = enrolled.tenantId;

  console.log(
    `[enroll] user=${userId} device=${deviceId} tenant=${enrolled.tenantId} ` +
      `${enrolled.reused ? "reused" : `new (migrated ${enrolled.migrated} machine(s))`}`,
  );

  res.status(201).json({
    tenantId: enrolled.tenantId,
    userId,
    deviceId,
    deviceName,
    message: enrolled.reused ? "Teléfono ya vinculado." : "Teléfono vinculado como tenant.",
  });
});

// ────────── tenant info ──────────

api.get("/tenants/me", authMiddleware, (req, res) => {
  if (!req.userId) {
    res.status(401).json({ error: { type: "authentication_error", message: "Not authenticated" } });
    return;
  }

  const user = db
    .prepare("SELECT id, user_id, email, active, created_at FROM users WHERE user_id = ?")
    .get(req.userId);

  const tenants = db
    .prepare("SELECT id, device_id, device_name, active, created_at FROM tenants WHERE user_id = ? AND active = 1")
    .all(req.userId);

  const machines = db
    .prepare("SELECT m.* FROM machines m JOIN tenants t ON m.tenant_id = t.id WHERE t.user_id = ? AND t.active = 1")
    .all(req.userId);

  res.json({ user, tenants, machines });
});

// ────────── payments ──────────

api.post("/payments", authMiddleware, (req, res) => {
  if (!req.tenantId) {
    res.status(400).json({
      error: { type: "invalid_request", message: "No active tenant. Enroll a device first." },
    });
    return;
  }

  const { amount, currency, wallet, senderName } = req.body as {
    amount?: number;
    currency?: string;
    wallet?: string;
    senderName?: string;
    description?: string;
    clientReferenceId?: string;
  };

  if (!amount || amount <= 0 || !currency || !wallet) {
    res.status(400).json({ error: { type: "invalid_request", message: "amount, currency, and wallet required" } });
    return;
  }

  const paymentId = generateId("pay");
  const now = Date.now();

  // `amount` is in smallest units — céntimos for PEN, cents for USD. That is
  // what the Android parsers emit, what API.md documents, and what the
  // dashboard divides by 100 to display.
  db.prepare(`
    INSERT INTO payments (id, tenant_id, amount, currency, wallet, sender_name, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(paymentId, req.tenantId, amount, currency, wallet, senderName ?? null, now);

  // Find an available machine to unlock. Skip any machine that is mid-session
  // so one unit cannot be double-booked by two payments arriving together.
  const machine = db
    .prepare(
      `SELECT m.id, m.machine_id, m.status FROM machines m
        WHERE m.tenant_id = ? AND m.status = 'online'
          AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.machine_id = m.id AND s.status = 'active')
        LIMIT 1`,
    )
    .get(req.tenantId) as { id: string; machine_id: string; status: string } | undefined;

  let session: { id: string; status: string } | null = null;
  let paymentStatus = "received";

  if (machine) {
    const sessionId = generateId("ses");
    db.prepare(`
      INSERT INTO sessions (id, machine_id, payment_id, duration_sec, started_at, status)
      VALUES (?, ?, ?, ?, ?, 'active')
    `).run(sessionId, machine.id, paymentId, DEFAULT_DURATION_SEC, now);

    // Actually tell the machine to unlock. This call was missing entirely: the
    // server recorded a session, marked the payment fulfilled and returned 201
    // while the ESP32 was never sent anything, so nothing ever dispensed.
    const delivered = sendUnlock(machine.machine_id, sessionId, DEFAULT_DURATION_SEC, {
      amount,
      currency,
      wallet,
      senderName: senderName ?? null,
    });

    if (delivered) {
      paymentStatus = "fulfilled";
      db.prepare("UPDATE payments SET status = 'fulfilled', machine_id = ? WHERE id = ?").run(machine.id, paymentId);
      session = { id: sessionId, status: "active" };
    } else {
      // Machine looked online in the DB but its socket is gone. Do not claim
      // fulfilment for a payment that never dispensed.
      paymentStatus = "undelivered";
      db.prepare("UPDATE payments SET status = 'undelivered', machine_id = ? WHERE id = ?").run(machine.id, paymentId);
      db.prepare("UPDATE sessions SET status = 'aborted', ended_at = ? WHERE id = ?").run(Date.now(), sessionId);
      db.prepare("UPDATE machines SET status = 'offline', updated_at = ? WHERE id = ?").run(Date.now(), machine.id);
      console.error(`[payments] ${paymentId} could not be delivered to ${machine.machine_id}`);
      session = { id: sessionId, status: "aborted" };
    }
  } else {
    console.warn(`[payments] ${paymentId} recorded but no available online machine for tenant ${req.tenantId}`);
  }

  res.status(201).json({
    id: paymentId,
    amount,
    currency,
    wallet,
    status: paymentStatus,
    session,
    createdAt: now,
  });
});

api.get("/payments", authMiddleware, (req, res) => {
  if (!req.tenantId) {
    res.json({ data: [], hasMore: false });
    return;
  }

  const limit = Math.min(Number(req.query.limit) || 25, 100);
  const offset = Number(req.query.offset) || 0;

  const payments = db
    .prepare("SELECT * FROM payments WHERE tenant_id = ? ORDER BY created_at DESC LIMIT ? OFFSET ?")
    .all(req.tenantId, limit, offset);

  res.json({ data: payments, hasMore: payments.length === limit });
});

// ────────── machines ──────────

api.post("/machines", authMiddleware, (req, res) => {
  if (!req.tenantId) {
    res.status(400).json({
      error: { type: "invalid_request", message: "No active tenant. Enroll a device first." },
    });
    return;
  }

  const { machineId, name, location } = req.body as {
    machineId?: string;
    name?: string;
    location?: string;
  };

  if (!machineId?.trim()) {
    res.status(400).json({ error: { type: "invalid_request", message: "machineId required" } });
    return;
  }

  const existing = db.prepare("SELECT id FROM machines WHERE machine_id = ?").get(machineId);
  if (existing) {
    res.status(409).json({ error: { type: "conflict", message: "Máquina ya registrada" } });
    return;
  }

  const id = generateId("mch");
  const now = Date.now();

  db.prepare(`
    INSERT INTO machines (id, tenant_id, machine_id, name, location, created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(id, req.tenantId, machineId, name ?? null, location ?? null, now, now);

  res.status(201).json({
    id,
    machineId,
    name,
    location,
    status: "offline",
    createdAt: now,
  });
});

api.get("/machines", authMiddleware, (req, res) => {
  if (!req.tenantId) {
    res.json({ data: [] });
    return;
  }

  const machines = db
    .prepare("SELECT id, machine_id, name, location, status, last_seen_at FROM machines WHERE tenant_id = ?")
    .all(req.tenantId);

  res.json({ data: machines });
});

api.get("/machines/:id", authMiddleware, (req, res) => {
  if (!req.tenantId) {
    res.status(400).json({ error: { type: "invalid_request", message: "No active tenant" } });
    return;
  }

  const machine = db
    .prepare("SELECT * FROM machines WHERE id = ? AND tenant_id = ?")
    .get(req.params.id, req.tenantId) as Record<string, unknown> | undefined;

  if (!machine) {
    res.status(404).json({ error: { type: "not_found", message: "Máquina no encontrada" } });
    return;
  }

  const activeSession = db
    .prepare("SELECT * FROM sessions WHERE machine_id = ? AND status = 'active' LIMIT 1")
    .get(req.params.id);

  res.json({ ...machine, activeSession: activeSession ?? null });
});

// ────────── session / unlock ──────────

api.post("/machines/:id/unlock", authMiddleware, (req, res) => {
  if (!req.tenantId) {
    res.status(400).json({ error: { type: "invalid_request", message: "No active tenant" } });
    return;
  }

  const { duration } = req.body as { duration?: number };

  const machine = db
    .prepare("SELECT * FROM machines WHERE id = ? AND tenant_id = ?")
    .get(req.params.id, req.tenantId) as Record<string, unknown> | undefined;

  if (!machine) {
    res.status(404).json({ error: { type: "not_found", message: "Máquina no encontrada" } });
    return;
  }

  if (machine.status !== "online") {
    res.status(400).json({ error: { type: "invalid_state", message: "Máquina no está en línea" } });
    return;
  }

  const sessionId = generateId("ses");
  const now = Date.now();
  const durationSec = duration ?? DEFAULT_DURATION_SEC;

  db.prepare(`
    INSERT INTO sessions (id, machine_id, duration_sec, started_at, status)
    VALUES (?, ?, ?, ?, 'active')
  `).run(sessionId, machine.id as string, durationSec, now);

  // Same missing call as /payments — the session existed only in the database.
  const delivered = sendUnlock(machine.machine_id as string, sessionId, durationSec);
  if (!delivered) {
    db.prepare("UPDATE sessions SET status = 'aborted', ended_at = ? WHERE id = ?").run(Date.now(), sessionId);
    db.prepare("UPDATE machines SET status = 'offline', updated_at = ? WHERE id = ?").run(
      Date.now(),
      machine.id as string,
    );
    res.status(503).json({
      error: { type: "machine_unreachable", message: "La máquina no está conectada" },
    });
    return;
  }

  res.status(201).json({
    id: sessionId,
    machineId: machine.machine_id,
    durationSec,
    status: "active",
    startedAt: now,
  });
});

// ────────── health ──────────

api.get("/health", (_req, res) => {
  const userCount = (db.prepare("SELECT COUNT(*) as c FROM users WHERE active = 1").get() as { c: number }).c;
  const tenantCount = (db.prepare("SELECT COUNT(*) as c FROM tenants WHERE active = 1").get() as { c: number }).c;
  const machineCount = (db.prepare("SELECT COUNT(*) as c FROM machines").get() as { c: number }).c;

  res.json({
    status: "ok",
    version: "0.1.0",
    uptime: process.uptime(),
    users: userCount,
    tenants: tenantCount,
    machines: machineCount,
    machineWsConnections: wss ? [...wss.clients].filter((c) => c.readyState === 1).length : 0,
  });
});

// ────────── web auth (cookie-based) ──────────

api.post("/auth/web-login", (req, res) => {
  const { userId, password, rememberMe } = req.body as { userId?: string; password?: string; rememberMe?: boolean };

  if (!userId?.trim() || !password?.trim()) {
    res.status(400).json({ error: "userId and password required" });
    return;
  }

  const user = db
    .prepare("SELECT id, user_id, password_hash, email FROM users WHERE user_id = ? AND active = 1")
    .get(userId) as { id: string; user_id: string; password_hash: string; email: string | null } | undefined;

  if (!user || !verifyPassword(password, user.password_hash)) {
    res.status(401).json({ error: "Credenciales inválidas" });
    return;
  }

  const expiresInSec = rememberMe ? 2592000 : 86400; // 30 days or 24 hours
  const token = signJwt({ userId: user.user_id, email: user.email }, expiresInSec);

  // Also set cookie for browsers that support it
  res.cookie("yaya_session", token, {
    httpOnly: true,
    secure: true,
    sameSite: "strict",
    maxAge: expiresInSec * 1000,
  });

  // Return token in body for localStorage-based auth.
  //
  // As deployed this token is inert: webAuth 500s on the cookie and 401s on the
  // Bearer header for any JWT without a `phone` claim. The dashboard therefore
  // logs in successfully and then fails every subsequent call. See auth.ts.
  res.json({
    ok: true,
    userId: user.user_id,
    email: user.email,
    token,
    expiresIn: expiresInSec,
  });
});

api.post("/auth/web-logout", (_req, res) => {
  res.clearCookie("yaya_session");
  res.json({ ok: true });
});

api.get("/auth/web-session", (req, res) => {
  // Check cookie
  let token = req.cookies?.yaya_session;
  // Or Bearer header
  if (!token) {
    const auth = req.headers.authorization;
    if (auth?.startsWith("Bearer ")) token = auth.slice(7);
  }
  if (!token) {
    res.json({ authenticated: false });
    return;
  }
  const payload = verifyJwt(token);
  if (!payload?.userId) {
    res.json({ authenticated: false });
    return;
  }
  res.json({ authenticated: true, userId: payload.userId, email: payload.email });
});

// ────────── stats (web auth) ──────────

api.get("/stats/revenue", webAuth, (req, res) => {
  if (!req.tenantId) {
    res.json({ today: 0, week: 0, month: 0, total: 0 });
    return;
  }

  const now = Date.now();
  const dayMs = 86400000;
  const todayStart = now - (now % dayMs);
  const weekStart = todayStart - 7 * dayMs;
  const monthStart = todayStart - 30 * dayMs;

  const sum = (since: number) =>
    (
      db
        .prepare("SELECT COALESCE(SUM(amount), 0) as s FROM payments WHERE tenant_id = ? AND created_at >= ?")
        .get(req.tenantId!, since) as { s: number }
    ).s;

  const total = (
    db.prepare("SELECT COALESCE(SUM(amount), 0) as s FROM payments WHERE tenant_id = ?").get(req.tenantId!) as {
      s: number;
    }
  ).s;

  const count = (
    db.prepare("SELECT COUNT(*) as c FROM payments WHERE tenant_id = ?").get(req.tenantId!) as { c: number }
  ).c;

  res.json({
    today: sum(todayStart),
    week: sum(weekStart),
    month: sum(monthStart),
    total,
    count,
  });
});

api.get("/stats/daily", webAuth, (req, res) => {
  if (!req.tenantId) {
    res.json({ days: [] });
    return;
  }

  const days = db
    .prepare(
      `SELECT
        (created_at / 86400000) * 86400000 as day,
        SUM(amount) as total,
        COUNT(*) as count
       FROM payments
       WHERE tenant_id = ? AND created_at >= ?
       GROUP BY day
       ORDER BY day DESC
       LIMIT 30`,
    )
    .all(req.tenantId, Date.now() - 30 * 86400000);

  res.json({ days });
});

// ────────── account (web auth) ──────────

api.get("/account/me", webAuth, (req, res) => {
  if (!req.userId) {
    res.status(401).json({ error: "Not authenticated" });
    return;
  }

  const user = db
    .prepare("SELECT user_id, email, api_key_prefix, created_at FROM users WHERE user_id = ? AND active = 1")
    .get(req.userId) as Record<string, unknown> | undefined;

  if (!user) {
    res.status(404).json({ error: "User not found" });
    return;
  }

  const tenants = db
    .prepare("SELECT id, device_id, device_name, active, created_at FROM tenants WHERE user_id = ? AND active = 1")
    .all(req.userId);

  const machines = db
    .prepare("SELECT m.* FROM machines m JOIN tenants t ON m.tenant_id = t.id WHERE t.user_id = ? AND t.active = 1")
    .all(req.userId);

  res.json({ user, tenants, machines });
});

api.post("/account/rotate-key", webAuth, (req, res) => {
  if (!req.userId) {
    res.status(401).json({ error: "Not authenticated" });
    return;
  }

  const key = generateApiKey();
  db.prepare("UPDATE users SET api_key_hash = ?, api_key_prefix = ?, updated_at = ? WHERE user_id = ? AND active = 1").run(
    key.hash,
    key.prefix,
    Date.now(),
    req.userId,
  );

  res.json({
    apiKey: key.raw,
    message: "New API key generated. Old key deactivated.",
  });
});

// ────────── service payments (agente.ceo bridge) ──────────
//
// Merchants paying Yaya Tech for a subscription, as opposed to customers paying
// a merchant. agente.ceo opens a charge here with a unique reference, the money
// lands on Yaya Tech's own phone, and /payments/notify matches it back by exact
// amount — which is why the caller allocates a unique centavo tag per charge.

api.post("/payments/service", authMiddleware, (req, res) => {
  const { amount, currency = "PEN", method = "yape", reference, meta } = (req.body ?? {}) as {
    amount?: number;
    currency?: string;
    method?: string;
    reference?: string;
    meta?: unknown;
  };

  if (typeof amount !== "number" || amount <= 0 || typeof reference !== "string" || reference.length < 3) {
    return res.status(422).json({ error: "amount (number>0) and reference (string) required" });
  }

  const id = generateId("pay");
  db.prepare(
    "INSERT INTO payments (id, tenant_id, amount, currency, wallet, sender_name, status, reference, meta, created_at) VALUES (?,?,?,?,?,NULL,'pending_service',?,?,?)",
  ).run(id, req.tenantId, amount, currency, method, reference, JSON.stringify(meta ?? {}), Date.now());

  res.status(201).json({ paymentId: id, status: "pending_service", reference, amount });
});

function hmacHex(payload: string, secret: string): string {
  return crypto.createHmac("sha256", secret).update(payload).digest("hex");
}

function fireWebhook(body: Record<string, unknown>): void {
  const base = process.env.WEBHOOK_BASE;
  const secret = process.env.WEBHOOK_HMAC_SECRET;
  if (!base || !secret) return;
  const payload = JSON.stringify(body);
  fetch(base + "/api/v1/payments/webhook", {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-yaya-signature": hmacHex(payload, secret) },
    body: payload,
  }).catch(() => console.error("[webhook] delivery failed"));
}

api.post("/payments/notify", authMiddleware, (req, res) => {
  const { senderName, amount } = (req.body ?? {}) as { senderName?: string; amount?: number };
  if (typeof amount !== "number" || amount <= 0) return res.status(422).json({ error: "amount required" });

  // Exact-amount match. The decimals are load-bearing: the caller allocates a
  // unique centavo tag per charge (49.01, 49.02, …) precisely because every
  // merchant owes the same headline price and a Yape notification carries only
  // a sender name and an amount.
  const row = db
    .prepare(
      "SELECT * FROM payments WHERE tenant_id = ? AND status = 'pending_service' AND amount = ? ORDER BY created_at ASC LIMIT 1",
    )
    .get(req.tenantId, amount) as { id: string; amount: number; reference: string; meta: string | null } | undefined;

  if (!row) return res.json({ matched: false });

  db.prepare("UPDATE payments SET status = 'confirmed_service', sender_name = ? WHERE id = ?").run(
    String(senderName ?? ""),
    row.id,
  );

  let meta: unknown = {};
  try {
    meta = JSON.parse(row.meta ?? "{}");
  } catch {
    /* ignore */
  }

  fireWebhook({ paymentId: row.id, reference: row.reference, amount: row.amount, status: "confirmed", meta });
  res.json({ matched: true, paymentId: row.id, reference: row.reference });
});

api.get("/payments/service/:reference", authMiddleware, (req, res) => {
  const row = db
    .prepare(
      "SELECT id, amount, currency, status, reference FROM payments WHERE tenant_id = ? AND reference = ? ORDER BY created_at DESC LIMIT 1",
    )
    .get(req.tenantId, req.params.reference);

  res.json(row ?? { status: "not_found" });
});

export let wss: import("ws").WebSocketServer | null = null;
export function setWss(server: import("ws").WebSocketServer) {
  wss = server;
}

export default api;
