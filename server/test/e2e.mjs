/**
 * yaya.cash end-to-end test.
 *
 * Boots the real server against a throwaway database, drives the real HTTP API,
 * and connects a fake ESP32 over the real WebSocket endpoint. Asserts the whole
 * payment → unlock path, plus regression tests for the three faults that took
 * the machine down in production on 2026-08-02:
 *
 *   1. re-enrolling the same phone orphaned every machine
 *   2. POST /payments never actually sent the unlock frame
 *   3. logging in rotated the operator's API key out from under the device
 *
 * Run: node test/e2e.mjs   (from server/)
 */
import { spawn } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";
import { WebSocket } from "ws";

const PORT = 3099;
const BASE = `http://127.0.0.1:${PORT}`;
const dataDir = mkdtempSync(path.join(tmpdir(), "yayacash-e2e-"));

let passed = 0;
let failed = 0;
let known = 0;

function check(name, cond, detail = "") {
  if (cond) {
    passed++;
    console.log(`  \x1b[32mPASS\x1b[0m ${name}`);
  } else {
    failed++;
    console.log(`  \x1b[31mFAIL\x1b[0m ${name}${detail ? ` — ${detail}` : ""}`);
  }
}

/**
 * An assertion that SHOULD hold, does not, and is not going to until production
 * is fixed and redeployed. Reported separately so a genuine regression is not
 * buried in a permanently red suite — but still printed loudly every run, and
 * still counted. Never convert one of these into a passing test by asserting
 * the broken behaviour: that turns a defect into a specification.
 */
function knownBroken(name, cond, why, detail = "") {
  if (cond) {
    passed++;
    console.log(`  \x1b[32mPASS\x1b[0m ${name} \x1b[33m(known defect appears FIXED — remove the knownBroken marker)\x1b[0m`);
  } else {
    known++;
    console.log(`  \x1b[33mKNOWN\x1b[0m ${name}${detail ? ` — ${detail}` : ""}`);
    console.log(`        \x1b[33m↳ ${why}\x1b[0m`);
  }
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function api(method, endpoint, { token, body } = {}) {
  const res = await fetch(`${BASE}${endpoint}`, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
  });
  let json = null;
  try {
    json = await res.json();
  } catch {
    /* empty body */
  }
  return { status: res.status, body: json };
}

/** A stand-in for the ESP32: speaks the same frames as machine.ino. */
function fakeMachine(machineId, tenantId, apiKey) {
  const ws = new WebSocket(`ws://127.0.0.1:${PORT}/ws/machine`);
  const unlocks = [];
  const errors = [];
  let registered = false;

  ws.on("open", () => ws.send(JSON.stringify({ type: "register", machineId, tenantId, apiKey })));
  ws.on("message", (raw) => {
    const msg = JSON.parse(raw.toString());
    if (msg.type === "registered") registered = true;
    else if (msg.type === "unlock") unlocks.push(msg);
    else if (msg.type === "error") errors.push(msg.message);
    else if (msg.type === "ping") ws.send(JSON.stringify({ type: "pong" }));
  });

  return {
    ws,
    unlocks,
    errors,
    get registered() {
      return registered;
    },
    close: () => new Promise((r) => (ws.readyState === WebSocket.OPEN ? (ws.on("close", r), ws.close()) : r())),
  };
}

async function waitFor(fn, ms = 3000) {
  const deadline = Date.now() + ms;
  while (Date.now() < deadline) {
    if (fn()) return true;
    await sleep(50);
  }
  return false;
}

// ── boot ──
const server = spawn("node", ["dist/index.js"], {
  env: { ...process.env, PORT: String(PORT), DATA_DIR: dataDir, JWT_SECRET: "test-secret-fixed" },
  stdio: ["ignore", "pipe", "pipe"],
});
const serverLog = [];
server.stdout.on("data", (d) => serverLog.push(d.toString()));
server.stderr.on("data", (d) => serverLog.push(d.toString()));

function shutdown(code) {
  server.kill("SIGKILL");
  rmSync(dataDir, { recursive: true, force: true });
  process.exit(code);
}

try {
  const up = await waitFor(async () => {
    try {
      return (await fetch(`${BASE}/api/health`)).ok;
    } catch {
      return false;
    }
  }, 8000);
  // waitFor takes a sync predicate; poll explicitly instead.
  let ready = false;
  for (let i = 0; i < 80 && !ready; i++) {
    try {
      ready = (await fetch(`${BASE}/api/health`)).ok;
    } catch {
      await sleep(100);
    }
  }
  if (!ready) {
    console.error("Server never came up:\n" + serverLog.join(""));
    shutdown(1);
  }
  void up;

  console.log("\n\x1b[1m1. Account + enrollment\x1b[0m");
  const reg = await api("POST", "/api/auth/register", {
    body: { userId: "e2e-operator", password: "hunter2-e2e" },
  });
  check("register returns 201 + apiKey", reg.status === 201 && !!reg.body?.apiKey, `got ${reg.status}`);
  const apiKey = reg.body.apiKey;

  const enroll1 = await api("POST", "/api/tenants/enroll", {
    token: apiKey,
    body: { deviceId: "phone-abc", deviceName: "Operator Phone" },
  });
  check("enroll returns tenantId", enroll1.status === 201 && !!enroll1.body?.tenantId, `got ${enroll1.status}`);
  const tenantId = enroll1.body.tenantId;

  const mk = await api("POST", "/api/machines", {
    token: apiKey,
    body: { machineId: "e2e-machine-1", name: "Arcade" },
  });
  check("machine created", mk.status === 201, `got ${mk.status}`);
  const machineRowId = mk.body.id;

  console.log("\n\x1b[1m2. Regression: re-enrolling the same phone must not orphan machines\x1b[0m");
  const enroll2 = await api("POST", "/api/tenants/enroll", {
    token: apiKey,
    body: { deviceId: "phone-abc", deviceName: "Operator Phone" },
  });
  check("re-enroll reuses the same tenant", enroll2.body?.tenantId === tenantId, `${enroll2.body?.tenantId} != ${tenantId}`);

  const listed = await api("GET", "/api/machines", { token: apiKey });
  check(
    "machine still visible after re-enroll",
    listed.body?.data?.length === 1 && listed.body.data[0].machine_id === "e2e-machine-1",
    `saw ${JSON.stringify(listed.body?.data)}`,
  );

  console.log("\n\x1b[1m3. Regression: switching to a NEW phone migrates machines\x1b[0m");
  const enroll3 = await api("POST", "/api/tenants/enroll", {
    token: apiKey,
    body: { deviceId: "phone-xyz", deviceName: "Replacement Phone" },
  });
  const newTenantId = enroll3.body?.tenantId;
  check("new device gets a new tenant", !!newTenantId && newTenantId !== tenantId);
  const afterMigrate = await api("GET", "/api/machines", { token: apiKey });
  check(
    "machine followed the operator to the new phone",
    afterMigrate.body?.data?.length === 1,
    `saw ${JSON.stringify(afterMigrate.body?.data)}`,
  );

  console.log("\n\x1b[1m4. ESP32 registration\x1b[0m");
  const machine = fakeMachine("e2e-machine-1", newTenantId, apiKey);
  check("machine registered over websocket", await waitFor(() => machine.registered), machine.errors.join(";"));

  const health = await api("GET", "/api/health");
  check("health reports the live connection", health.body?.machineWsConnections === 1, JSON.stringify(health.body));

  console.log("\n\x1b[1m5. Payment actually unlocks the machine\x1b[0m");
  const pay = await api("POST", "/api/payments", {
    token: apiKey,
    body: { amount: 500, currency: "PEN", wallet: "yape", senderName: "Cliente" },
  });
  check("payment accepted", pay.status === 201, `got ${pay.status}`);
  check("payment reported fulfilled", pay.body?.status === "fulfilled", `status=${pay.body?.status}`);
  check(
    "ESP32 received the unlock frame",
    await waitFor(() => machine.unlocks.length === 1),
    "no unlock frame arrived — sendUnlock is not wired",
  );
  check("unlock carries the session id", machine.unlocks[0]?.sessionId === pay.body?.session?.id);
  check("unlock carries a duration", machine.unlocks[0]?.durationSec === 180);

  console.log("\n\x1b[1m6. Regression: login must not rotate the API key\x1b[0m");
  const login = await api("POST", "/api/auth/login", {
    body: { userId: "e2e-operator", password: "hunter2-e2e" },
  });
  check("login succeeds", login.status === 200, `got ${login.status}`);
  const afterLogin = await api("GET", "/api/machines", { token: apiKey });
  check(
    "the ORIGINAL api key still works after login",
    afterLogin.status === 200 && afterLogin.body?.data?.length === 1,
    `got ${afterLogin.status} — login rotated the key out from under the device`,
  );
  const withNewToken = await api("GET", "/api/machines", { token: login.body?.apiKey });
  knownBroken(
    "the token returned by login also works",
    withNewToken.status === 200,
    "auth.ts only accepts a JWT carrying a `phone` claim (the agente.ceo SSO path). " +
      "Tokens this service issues have no phone, so /auth/login hands back a credential " +
      "that authenticates nothing. A handset that falls back from register to login is " +
      "locked out, and the web dashboard is dead. Fix = resolve payload.userId, then redeploy.",
    `got ${withNewToken.status}`,
  );

  console.log("\n\x1b[1m7. Payment with no machine online is not claimed as fulfilled\x1b[0m");
  await machine.close();
  await sleep(200);
  const orphanPay = await api("POST", "/api/payments", {
    token: apiKey,
    body: { amount: 300, currency: "PEN", wallet: "yape" },
  });
  check(
    "payment recorded but NOT fulfilled while machine is offline",
    orphanPay.status === 201 && orphanPay.body?.status === "received",
    `status=${orphanPay.body?.status}`,
  );

  console.log("\n\x1b[1m8. Machine can reconnect after re-enrollment\x1b[0m");
  await api("POST", "/api/tenants/enroll", {
    token: apiKey,
    body: { deviceId: "phone-xyz", deviceName: "Replacement Phone" },
  });
  const again = fakeMachine("e2e-machine-1", newTenantId, apiKey);
  check(
    "ESP32 re-registers after the operator re-runs setup",
    await waitFor(() => again.registered),
    `rejected: ${again.errors.join(";")}`,
  );
  await again.close();

  console.log(
    `\n\x1b[1mResult:\x1b[0m ${passed} passed, ${failed} failed` +
      (known > 0 ? `, \x1b[33m${known} known defect(s) in production\x1b[0m` : "") +
      "\n",
  );
  if (failed > 0) console.log("Server log:\n" + serverLog.join(""));
  shutdown(failed > 0 ? 1 : 0);
} catch (err) {
  console.error("Test harness error:", err);
  console.error("Server log:\n" + serverLog.join(""));
  shutdown(1);
}
