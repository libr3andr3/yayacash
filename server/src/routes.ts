import { Router, json } from "express";
import { db } from "./db.js";
import { generateId, generateApiKey, hashPassword, verifyPassword, signJwt, verifyJwt } from "./crypto.js";
import { authMiddleware, webAuth } from "./auth.js";

const api = Router();
api.use(json());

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

  const user = db.prepare("SELECT id, user_id, password_hash, email FROM users WHERE user_id = ? AND active = 1").get(
    userId,
  ) as { id: string; user_id: string; password_hash: string; email: string | null } | undefined;

  if (!user || !verifyPassword(password, user.password_hash)) {
    res.status(401).json({ error: { type: "authentication_error", message: "Invalid credentials" } });
    return;
  }

  // Issue a new API key on login (rotates old)
  const key = generateApiKey();
  db.prepare("UPDATE users SET api_key_hash = ?, api_key_prefix = ?, updated_at = ? WHERE id = ?").run(
    key.hash,
    key.prefix,
    Date.now(),
    user.id,
  );

  res.json({
    userId: user.user_id,
    apiKey: key.raw,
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

  // Deactivate any existing tenant for this user
  db.prepare("UPDATE tenants SET active = 0, updated_at = ? WHERE user_id = ? AND active = 1").run(now, req.userId);

  // Create new tenant
  const tenantId = generateId("tnt");
  db.prepare(`
    INSERT INTO tenants (id, user_id, device_id, device_name, created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?)
  `).run(tenantId, req.userId, deviceId, deviceName ?? null, now, now);

  // Set tenantId on request for downstream use
  req.tenantId = tenantId;

  res.status(201).json({
    tenantId,
    userId: req.userId,
    deviceId,
    deviceName,
    message: "Teléfono vinculado como tenant.",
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
    .get(req.userId) as Record<string, unknown> | undefined;

  const tenants = db
    .prepare("SELECT id, device_id, device_name, active, created_at FROM tenants WHERE user_id = ? AND active = 1")
    .all(req.userId);

  const machines = db
    .prepare(
      "SELECT m.* FROM machines m JOIN tenants t ON m.tenant_id = t.id WHERE t.user_id = ? AND t.active = 1",
    )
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

  const { amount, currency, wallet, senderName, description, clientReferenceId } = req.body as {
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

  db.prepare(`
    INSERT INTO payments (id, tenant_id, amount, currency, wallet, sender_name, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(paymentId, req.tenantId, amount, currency, wallet, senderName ?? null, now);

  // Find an available machine to unlock
  const machine = db
    .prepare("SELECT id, machine_id, status FROM machines WHERE tenant_id = ? AND status = 'online' LIMIT 1")
    .get(req.tenantId) as { id: string; machine_id: string; status: string } | undefined;

  let session: { id: string; status: string } | null = null;
  if (machine) {
    const sessionId = generateId("ses");
    db.prepare(`
      INSERT INTO sessions (id, machine_id, payment_id, duration_sec, started_at, status)
      VALUES (?, ?, ?, ?, ?, 'active')
    `).run(sessionId, machine.id, paymentId, 180, now);

    db.prepare("UPDATE payments SET status = 'fulfilled', machine_id = ? WHERE id = ?").run(machine.id, paymentId);

    session = { id: sessionId, status: "active" };
  }

  res.status(201).json({
    id: paymentId,
    amount,
    currency,
    wallet,
    status: session ? "fulfilled" : "received",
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
  const durationSec = duration ?? 180;

  db.prepare(`
    INSERT INTO sessions (id, machine_id, duration_sec, started_at, status)
    VALUES (?, ?, ?, ?, 'active')
  `).run(sessionId, machine.id, durationSec, now);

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

  const user = db.prepare("SELECT id, user_id, password_hash, email FROM users WHERE user_id = ? AND active = 1").get(userId) as
    | { id: string; user_id: string; password_hash: string; email: string | null }
    | undefined;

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

  // Return token in body for localStorage-based auth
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
    .prepare(
      "SELECT m.* FROM machines m JOIN tenants t ON m.tenant_id = t.id WHERE t.user_id = ? AND t.active = 1",
    )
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

export let wss: import("ws").WebSocketServer | null = null;
export function setWss(server: import("ws").WebSocketServer) {
  wss = server;
}

export default api;
