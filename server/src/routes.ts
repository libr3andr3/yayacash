import { Router, json } from "express";
import { db } from "./db.js";
import { generateId, generateApiKey, hashPassword, verifyPassword, signJwt, verifyJwt } from "./crypto.js";
import { authMiddleware, webAuth } from "./auth.js";
import { sendUnlock } from "./machine-ws.js";
import transfersRouter from "./routes-transfers.js";
import { parseAmount, assertCurrency, assertWallet, assertIdentifier, sanitizeText, MAX_AMOUNT_UNITS } from "./validate.js";
import { authRateLimit, moneyRateLimit, machineRateLimit } from "./ratelimit.js";

const api = Router();
api.use(json({ limit: "64kb" }));

// P2P transfer endpoints — mounted at /api/transfers/*
api.use("/transfers", transfersRouter);

/** Operator phones stay logged in for a year; they are dedicated devices. */
const LOGIN_TOKEN_TTL_SEC = 365 * 24 * 60 * 60;

/** Default play time granted by one payment. */
const DEFAULT_DURATION_SEC = 180;

// ────────── auth ──────────

api.post("/auth/register", authRateLimit, (req, res) => {
  const { userId, password, email } = req.body as {
    userId?: string;
    password?: string;
    email?: string;
  };

  const uid = assertIdentifier(userId, 32);
  if (!uid || typeof password !== "string" || password.length === 0) {
    res.status(400).json({ error: { type: "invalid_request", message: "userId and password required" } });
    return;
  }

  if (password.length < 8 || password.length > 128) {
    res.status(400).json({ error: { type: "invalid_request", message: "Password must be 8-128 characters" } });
    return;
  }

  const existing = db.prepare("SELECT id FROM users WHERE user_id = ?").get(uid);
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
  `).run(id, uid, pwHash, sanitizeText(email, 128), key.hash, key.prefix, now, now);

  res.status(201).json({
    userId: uid,
    apiKey: key.raw,
    message: "Cuenta creada. Guarda esta API key — no se mostrará de nuevo.",
  });
});

api.post("/auth/login", authRateLimit, (req, res) => {
  const { userId, password } = req.body as { userId?: string; password?: string };

  if (typeof userId !== "string" || typeof password !== "string" || !userId.trim() || !password) {
    res.status(400).json({ error: { type: "invalid_request", message: "userId and password required" } });
    return;
  }

  const uid = userId.trim();
  const now = Date.now();

  // Lockout check: 5 failed attempts locks the account for 5 minutes.
  // This is per-account (not per-IP) so an attacker can't lock out a victim
  // from another network — the lock only triggers on *failed* attempts.
  const attempt = db
    .prepare("SELECT attempts, locked_until FROM login_attempts WHERE user_id = ?")
    .get(uid) as { attempts: number; locked_until: number | null } | undefined;

  if (attempt?.locked_until && attempt.locked_until > now) {
    res.status(429).json({
      error: { type: "rate_limited", message: "Cuenta bloqueada temporalmente. Intenta en unos minutos." },
    });
    return;
  }

  const user = db.prepare("SELECT id, user_id, password_hash, email FROM users WHERE user_id = ? AND active = 1").get(
    uid,
  ) as { id: string; user_id: string; password_hash: string; email: string | null } | undefined;

  const passwordOk = user ? verifyPassword(password, user.password_hash) : false;

  if (!user || !passwordOk) {
    // Record the failure. Constant-shape response: same error whether the
    // user exists or not — no account enumeration.
    db.prepare(`
      INSERT INTO login_attempts (user_id, attempts, updated_at) VALUES (?, 1, ?)
      ON CONFLICT(user_id) DO UPDATE SET
        attempts = CASE WHEN locked_until IS NOT NULL AND locked_until > ? THEN attempts ELSE attempts + 1 END,
        locked_until = CASE WHEN attempts + 1 >= 5 THEN ? + 300000 ELSE locked_until END,
        updated_at = ?
    `).run(uid, now, now, now, now);
    res.status(401).json({ error: { type: "authentication_error", message: "Invalid credentials" } });
    return;
  }

  // Success: clear the failure counter.
  db.prepare("DELETE FROM login_attempts WHERE user_id = ?").run(uid);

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
  let enrolled: { tenantId: string; reused: boolean; migrated: number };
  try {
    enrolled = db.transaction(() => {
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

      db.prepare("UPDATE tenants SET active = 0, updated_at = ? WHERE user_id = ? AND id != ?").run(now, userId, tenantId);

      return { tenantId, reused: false, migrated };
    })();
  } catch (err: any) {
    console.error(`[enroll] Transaction FAILED: ${err?.message || err}`, err?.stack);
    res.status(500).json({ error: { type: "internal_error", message: "Enrollment failed" } });
    return;
  }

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

// ────────── device capabilities ──────────

/** The permission whose absence makes a terminal useless, whatever else it has. */
const REQUIRED_CAPABILITY = "NOTIFICATION_LISTENER";

/**
 * What a phone can currently do.
 *
 * Sent unprompted on every provisioning run and every service start, so the
 * fleet view reflects revocations rather than only the state at enrollment. One
 * row per tenant, overwritten each time — the useful question is "can this
 * terminal take a payment right now", not "what did it look like in March".
 */
api.post("/devices/capabilities", authMiddleware, (req, res) => {
  if (!req.tenantId) {
    res.status(400).json({
      error: { type: "invalid_request", message: "No active tenant. Enroll a device first." },
    });
    return;
  }

  const { deviceId, deviceName, appVersion, versionCode, flavor, androidSdk, permissions } =
    req.body as {
      deviceId?: string;
      deviceName?: string;
      appVersion?: string;
      versionCode?: number;
      flavor?: string;
      androidSdk?: number;
      permissions?: Record<string, unknown>;
    };

  if (!permissions || typeof permissions !== "object" || Array.isArray(permissions)) {
    res.status(400).json({ error: { type: "invalid_request", message: "permissions object required" } });
    return;
  }

  // Coerce to a flat name → boolean map and bound it. A phone reporting a
  // thousand keys is broken or hostile; either way it does not get to decide
  // how much of our disk one row uses.
  const clean: Record<string, boolean> = {};
  for (const [name, granted] of Object.entries(permissions).slice(0, 64)) {
    const key = assertIdentifier(name, 64);
    if (key) clean[key] = granted === true;
  }

  const missing = Object.entries(clean)
    .filter(([, granted]) => !granted)
    .map(([name]) => name)
    .sort();

  // Explicitly false, not "not missing": a report that never mentions the
  // listener is a report we cannot read as healthy.
  const operational = clean[REQUIRED_CAPABILITY] === true;

  db.prepare(
    `INSERT INTO device_capabilities
       (tenant_id, device_id, device_name, app_version, version_code, flavor,
        android_sdk, operational, permissions, missing, reported_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(tenant_id) DO UPDATE SET
       device_id = excluded.device_id,
       device_name = excluded.device_name,
       app_version = excluded.app_version,
       version_code = excluded.version_code,
       flavor = excluded.flavor,
       android_sdk = excluded.android_sdk,
       operational = excluded.operational,
       permissions = excluded.permissions,
       missing = excluded.missing,
       reported_at = excluded.reported_at`,
  ).run(
    req.tenantId,
    assertIdentifier(deviceId, 64),
    sanitizeText(deviceName, 64),
    sanitizeText(appVersion, 32),
    Number.isInteger(versionCode) ? versionCode : null,
    sanitizeText(flavor, 32),
    Number.isInteger(androidSdk) ? androidSdk : null,
    operational ? 1 : 0,
    JSON.stringify(clean),
    missing.join(","),
    Date.now(),
  );

  if (!operational) {
    console.warn(
      `[capabilities] tenant=${req.tenantId} is NOT operational — missing ${missing.join(", ") || "unknown"}`,
    );
  }

  res.json({ ok: true, tenantId: req.tenantId, operational, missing });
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

  const capabilities = req.tenantId
    ? (db
        .prepare("SELECT * FROM device_capabilities WHERE tenant_id = ?")
        .get(req.tenantId) as Record<string, unknown> | undefined)
    : undefined;

  res.json({
    user,
    tenants,
    machines,
    device: capabilities
      ? {
          ...capabilities,
          operational: capabilities.operational === 1,
          permissions: JSON.parse(String(capabilities.permissions)),
          missing: String(capabilities.missing).split(",").filter(Boolean),
        }
      : null,
  });
});

// ────────── payments ──────────

api.post("/payments", authMiddleware, moneyRateLimit, (req, res) => {
  if (!req.tenantId) {
    res.status(400).json({
      error: { type: "invalid_request", message: "No active tenant. Enroll a device first." },
    });
    return;
  }

  const { amount, currency, wallet, senderName, description, clientReferenceId } = req.body as {
    amount?: number | string;
    currency?: string;
    wallet?: string;
    senderName?: string;
    description?: string;
    clientReferenceId?: string;
  };

  // Policy plane: allowlisted currency + wallet, strict amount parsing.
  // Anything outside the policy is a uniform 400 — no hints about which
  // field failed.
  const parsed = parseAmount(amount);
  const curr = assertCurrency(currency);
  const wal = assertWallet(wallet);
  if (!parsed || !curr || !wal) {
    res.status(400).json({ error: { type: "invalid_request", message: "Invalid amount, currency, or wallet" } });
    return;
  }

  const clientRef = clientReferenceId ? assertIdentifier(clientReferenceId, 64) : null;
  const now = Date.now();

  // Idempotency: if this tenant already sent this client_ref, return the
  // ORIGINAL payment instead of creating a duplicate. Retry-safe by design —
  // double-taps, flaky networks, and malicious replays all collapse to one.
  if (clientRef) {
    const existing = db
      .prepare("SELECT * FROM payments WHERE tenant_id = ? AND client_ref = ?")
      .get(req.tenantId, clientRef) as Record<string, unknown> | undefined;
    if (existing) {
      res.status(200).json({
        id: existing.id,
        amount: existing.amount,
        currency: existing.currency,
        wallet: existing.wallet,
        status: existing.status,
        session: null,
        createdAt: existing.created_at,
        idempotent: true,
      });
      return;
    }
  }

  const paymentId = generateId("pay");

  // Amount is stored in display units (the app's historical contract: 1 = $1),
  // but the policy check above already verified it parses cleanly.
  const displayAmount = typeof amount === "string" ? Number(amount) : (amount as number);

  try {
    db.prepare(`
      INSERT INTO payments (id, tenant_id, amount, currency, wallet, sender_name, client_ref, created_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?)
    `).run(paymentId, req.tenantId, displayAmount, curr, wal, sanitizeText(senderName, 64), clientRef, now);
  } catch (err: any) {
    // CHECK constraint or unique index fired — the DB itself refused bad data.
    if (String(err?.message).includes("UNIQUE") && clientRef) {
      const raced = db
        .prepare("SELECT * FROM payments WHERE tenant_id = ? AND client_ref = ?")
        .get(req.tenantId, clientRef) as Record<string, unknown> | undefined;
      if (raced) {
        res.status(200).json({
          id: raced.id, amount: raced.amount, currency: raced.currency,
          wallet: raced.wallet, status: raced.status, session: null,
          createdAt: raced.created_at, idempotent: true,
        });
        return;
      }
    }
    console.error(`[payments] insert refused: ${err?.message}`);
    res.status(400).json({ error: { type: "invalid_request", message: "Payment rejected" } });
    return;
  }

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
    const delivered = sendUnlock(machine.machine_id, sessionId, DEFAULT_DURATION_SEC);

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

api.post("/machines", authMiddleware, machineRateLimit, (req, res) => {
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

  const mid = assertIdentifier(machineId, 64);
  if (!mid) {
    res.status(400).json({ error: { type: "invalid_request", message: "machineId required" } });
    return;
  }

  const existing = db.prepare("SELECT id FROM machines WHERE machine_id = ?").get(mid);
  if (existing) {
    res.status(409).json({ error: { type: "conflict", message: "Máquina ya registrada" } });
    return;
  }

  const id = generateId("mch");
  const now = Date.now();

  db.prepare(`
    INSERT INTO machines (id, tenant_id, machine_id, name, location, created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(id, req.tenantId, mid, sanitizeText(name, 64), sanitizeText(location, 64), now, now);

  res.status(201).json({
    id,
    machineId: mid,
    name: sanitizeText(name, 64),
    location: sanitizeText(location, 64),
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

api.post("/machines/:id/unlock", authMiddleware, moneyRateLimit, (req, res) => {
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

  // Duration is capped: a manual unlock can never exceed 10 minutes. Without
  // a cap, a compromised token could hold a machine open indefinitely.
  const requested = typeof duration === "number" && Number.isFinite(duration) ? duration : DEFAULT_DURATION_SEC;
  const durationSec = Math.min(Math.max(Math.floor(requested), 1), 600);

  const sessionId = generateId("ses");
  const now = Date.now();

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
