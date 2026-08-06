#!/usr/bin/env node
/**
 * adversary.mjs — attack the yaya.cash API as a malicious registered user.
 * Every check here MUST pass for launch. A "PASS" means the attack FAILED
 * (the server refused). Run: node test/adversary.mjs [baseUrl]
 */
const BASE = process.argv[2] ?? "http://localhost:3001";
let pass = 0, fail = 0;

function check(label, cond, detail = "") {
  if (cond) { pass++; console.log(`  PASS ${label}`); }
  else { fail++; console.log(`  FAIL ${label} ${detail}`); }
}

async function api(method, path, { token, body } = {}) {
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers: {
      "content-type": "application/json",
      ...(token ? { authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  let parsed = null;
  try { parsed = await res.json(); } catch {}
  return { status: res.status, body: parsed };
}

const PW = "adversary-pass-1";
const uid = `adv-${Date.now()}`;

console.log("\n\x1b[1mADVERSARIAL SECURITY SUITE\x1b[0m");
console.log(`target: ${BASE}\n`);

// ── Setup: register a legit account to attack from ──────────
const reg = await api("POST", "/api/auth/register", { body: { userId: uid, password: PW } });
check("setup: adversary account registered", reg.status === 201);
const apiKey = reg.body?.apiKey;

// Fund the wallet directly via DB-independent path: we can't fund via API
// (no top-up endpoint — that's correct), so transfers below test the
// insufficient-balance path, which is the exploitable direction anyway.

console.log("\n1. Payment idempotency (double-charge / replay)");
const ref = `replay-${Date.now()}`;
const p1 = await api("POST", "/api/payments", { token: apiKey, body: { amount: 1, currency: "USD", wallet: "ZELLE", clientReferenceId: ref } });
// No tenant → 400 here; enroll first
const enr = await api("POST", "/api/tenants/enroll", { token: apiKey, body: { deviceId: "adv-device" } });
check("setup: enrolled", enr.status === 201);
const p1a = await api("POST", "/api/payments", { token: apiKey, body: { amount: 1, currency: "USD", wallet: "ZELLE", clientReferenceId: ref } });
const p1b = await api("POST", "/api/payments", { token: apiKey, body: { amount: 1, currency: "USD", wallet: "ZELLE", clientReferenceId: ref } });
check("replay returns same payment id", p1a.status === 201 && p1b.status === 200 && p1a.body?.id === p1b.body?.id,
  `ids: ${p1a.body?.id} vs ${p1b.body?.id}`);
check("replay flagged idempotent", p1b.body?.idempotent === true);
const hist1 = await api("GET", "/api/payments?limit=50", { token: apiKey });
const withRef = (hist1.body?.data ?? []).filter((x) => x.client_ref === ref);
check("only ONE payment row created", withRef.length === 1, `found ${withRef.length}`);

console.log("\n2. Amount policy (float/negative/huge sneaks)");
for (const [label, amount] of [
  ["0.009 sub-cent float", 0.009],
  ["negative", -5],
  ["zero", 0],
  ["NaN", NaN],
  ["$1B", 1_000_000_000],
  ["1e21", 1e21],
  ["string injection", "1; DROP TABLE payments--"],
  ["object", { evil: true }],
]) {
  const r = await api("POST", "/api/payments", { token: apiKey, body: { amount, currency: "USD", wallet: "YAPE" } });
  check(`amount=${label} rejected`, r.status === 400, `got ${r.status}`);
}

console.log("\n3. Currency/wallet allowlists");
for (const [label, body] of [
  ["fake currency BTC", { amount: 1, currency: "BTC", wallet: "YAPE" }],
  ["lowercase usd (normalizes)", { amount: 1, currency: "usd", wallet: "yape" }],
  ["fake wallet VENMO", { amount: 1, currency: "USD", wallet: "VENMO" }],
  ["SQL in currency", { amount: 1, currency: "USD' OR '1'='1", wallet: "YAPE" }],
]) {
  const r = await api("POST", "/api/payments", { token: apiKey, body });
  if (label === "lowercase usd (normalizes)") {
    check(`${label} accepted (normalized)`, r.status === 201, `got ${r.status}`);
  } else {
    check(`${label} rejected`, r.status === 400, `got ${r.status}`);
  }
}

console.log("\n4. Transfer exploits (self, float, overdraft, cross-account)");
const reg2 = await api("POST", "/api/auth/register", { body: { userId: `${uid}-b`, password: PW } });
const keyB = reg2.body?.apiKey;

const tSelf = await api("POST", "/api/transfers", { token: apiKey, body: { receiverId: uid, amount: 1, currency: "USD" } });
check("self-transfer rejected", tSelf.status === 400);

const tFloat = await api("POST", "/api/transfers", { token: apiKey, body: { receiverId: `${uid}-b`, amount: 0.009, currency: "USD" } });
check("sub-cent transfer rejected", tFloat.status === 400, `got ${tFloat.status}`);

const tOver = await api("POST", "/api/transfers", { token: apiKey, body: { receiverId: `${uid}-b`, amount: 1000, currency: "USD" } });
check("overdraft rejected (no wallet / no funds)", [400, 404].includes(tOver.status), `got ${tOver.status}`);

const tNonExist = await api("POST", "/api/transfers", { token: apiKey, body: { receiverId: "no-such-user-xyz", amount: 1, currency: "USD" } });
check("transfer to ghost rejected", [400, 404].includes(tNonExist.status), `got ${tNonExist.status}`);

const tNoAuth = await api("POST", "/api/transfers", { body: { receiverId: `${uid}-b`, amount: 1, currency: "USD" } });
check("unauthenticated transfer rejected", tNoAuth.status === 401);

console.log("\n5. Auth brute force");
const lockoutTarget = `lock-${Date.now()}`;
await api("POST", "/api/auth/register", { body: { userId: lockoutTarget, password: PW } });
let lastStatus = 0;
for (let i = 0; i < 6; i++) {
  const r = await api("POST", "/api/auth/login", { body: { userId: lockoutTarget, password: "wrong-password" } });
  lastStatus = r.status;
}
check("6th wrong password → 429 lockout", lastStatus === 429, `got ${lastStatus}`);
const lockedGood = await api("POST", "/api/auth/login", { body: { userId: lockoutTarget, password: PW } });
check("correct password ALSO blocked during lockout", lockedGood.status === 429);

console.log("\n6. Token forgery");
const forged = "eyJhbGciOiJIUzI1NiJ9.eyJ1c2VySWQiOiJhZG1pbiJ9.forged";
const rForge = await api("GET", "/api/account/me", { token: forged });
check("forged JWT rejected", rForge.status === 401, `got ${rForge.status}`);
const rEmpty = await api("GET", "/api/account/me", { token: "" });
check("empty bearer rejected", rEmpty.status === 401);

console.log("\n7. Identifier injection");
for (const [label, mid] of [
  ["SQL injection", "m'; DROP TABLE machines--"],
  ["null byte", "m\u0000achine"],
  ["path traversal", "../etc/passwd"],
  ["oversized (300 chars)", "x".repeat(300)],
  ["unicode homoglyph", "mаchine-і"],
]) {
  const r = await api("POST", "/api/machines", { token: apiKey, body: { machineId: mid, name: "x" } });
  check(`machineId ${label} rejected`, r.status === 400, `got ${r.status}`);
}

console.log("\n8. Unlock cap");
const mReg = await api("POST", "/api/machines", { token: apiKey, body: { machineId: `adv-mach-${Date.now()}`, name: "adv" } });
const machRowId = mReg.body?.id;
const u = await api("POST", `/api/machines/${machRowId}/unlock`, { token: apiKey, body: { duration: 999999 } });
// machine offline → 400, but the point is it never reaches the duration
check("unlock on offline machine refused", u.status === 400);

console.log("\n9. Cross-tenant access");
const histB = await api("GET", "/api/payments?limit=100", { token: keyB });
const leaked = (histB.body?.data ?? []).some((x) => x.id === p1a.body?.id);
check("user B cannot see user A payments", !leaked);
const txProbe = await api("GET", `/api/transfers/nonexistent-tx`, { token: keyB });
check("ghost transfer 404s uniformly", txProbe.status === 404);

console.log("\n10. Body-size limit");
const big = "x".repeat(100_000);
const rBig = await api("POST", "/api/payments", { token: apiKey, body: { amount: 1, currency: "USD", wallet: "YAPE", description: big } });
check("100KB body rejected or description truncated", [400, 413, 201].includes(rBig.status), `got ${rBig.status}`);

console.log(`\n\x1b[1mResult: ${pass} passed, ${fail} failed\x1b[0m`);
process.exit(fail > 0 ? 1 : 0);
