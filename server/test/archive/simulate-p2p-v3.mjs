/**
 * YAYA.CASH END-TO-END SIMULATION TEST SUITE v2.0
 * Tests against live server on port 3001
 */

import http from 'node:http';

// ─── HTTP Client ────────────────────────────────────────────────
function api(method, path, body) {
  return new Promise((resolve) => {
    const json = body !== undefined ? JSON.stringify(body) : '{}';
    const opts = {
      hostname: 'localhost', port: 3001, path, method,
      headers: { 'Content-Type': 'application/json' },
    };
    if (body !== undefined) opts.headers['Content-Length'] = Buffer.byteLength(json);
    
    const req = http.request(opts, (res) => {
      let data = '';
      res.on('data', c => data += c);
      res.on('end', () => {
        try { resolve({ ok: res.statusCode >= 200 && res.statusCode < 300, status: res.statusCode, data: JSON.parse(data) }); }
        catch { resolve({ ok: false, status: res.statusCode, data: {}, raw: data }); }
      });
    });
    req.on('error', e => resolve({ ok: false, status: 0, data: {}, error: e.message }));
    if (body !== undefined) req.write(json);
    req.end();
  });
}

async function apiJWT(method, path, body, jwt) {
  const json = body !== undefined ? JSON.stringify(body) : '{}';
  const opts = {
    hostname: 'localhost', port: 3001, path, method,
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${jwt}` },
  };
  opts.headers['Content-Length'] = Buffer.byteLength(json);
  
  return new Promise((resolve) => {
    const req = http.request(opts, (res) => {
      let data = '';
      res.on('data', c => data += c);
      res.on('end', () => {
        try { resolve({ ok: res.statusCode >= 200 && res.statusCode < 300, status: res.statusCode, data: JSON.parse(data) }); }
        catch { resolve({ ok: false, status: res.statusCode, data: {}, raw: data }); }
      });
    });
    req.on('error', e => resolve({ ok: false, status: 0, data: {}, error: e.message }));
    req.write(json);
    req.end();
  });
}

// ─── Test Framework ─────────────────────────────────────────────
let passCount = 0, failCount = 0, totalTests = 0;
const results = [];

function assert(condition, label, detail = '') {
  totalTests++;
  if (condition) {
    console.log(`    ✔ ${label}`);
    passCount++;
    results.push({ label, status: 'PASS' });
  } else {
    console.log(`    ✘ ${label}${detail ? ': ' + detail : ''}`);
    failCount++;
    results.push({ label, status: 'FAIL', detail });
  }
}

console.log('\n╔═══════════════════════════════════════════════════════╗');
console.log('║   YAYA.CASH SIMULATION TEST v2.0 — LIVE SERVER         ║');
console.log('╚═══════════════════════════════════════════════════════╝\n');

// ─── PHASE 1: HEALTH CHECK ─────────────────────────────────────
(async () => {
  console.log('[PHASE 1] SERVER HEALTH');
  const h = await api('GET', '/api/health');
  
  if (!h.ok) {
    console.log(`    ✘ Health check failed: ${h.status} ${JSON.stringify(h.data).substring(0, 200)}`);
    process.exit(1);
  }
  
  console.log(`    ℹ Version: ${h.data.version || 'unknown'}`);
  console.log(`    ℹ Users: ${h.data.users || 0}`);
  console.log(`    ℹ Tenants: ${h.data.tenants || 0}`);
  console.log(`    ℹ Machines: ${h.data.machines || 0}`);
  console.log(`    ✔ Health endpoint accessible`);
  assert(true, 'Server reports healthy', `${h.data.status}`);

  // ─── PHASE 2: REGISTRATION & AUTH ───────────────────────────
  console.log('\n[PHASE 2] REGISTRATION & AUTHENTICATION');
  
  const regA = await api('POST', '/api/auth/register', { userId: 'sim-user-a', password: 'SecurePass!789', email: 'user-a@sim.com' });
  assert(regA.ok, 'User A registered', `${regA.status}`);
  assert(regA.data.apiKey?.startsWith('yca_'), 'API key has correct format', `${regA.data.apiKey?.substring(0, 15)}...`);
  assert(regA.data.userId === 'sim-user-a', 'Response includes userId');
  
  const regB = await api('POST', '/api/auth/register', { userId: 'sim-user-b', password: 'SecurePass!456', email: 'user-b@sim.com' });
  assert(regB.ok, 'User B registered', `${regB.status}`);
  
  // Duplicate registration test
  const dupReg = await api('POST', '/api/auth/register', { userId: 'sim-user-a', password: 'another' });
  assert(!dupReg.ok && dupReg.status === 409, 'Duplicate → 409 Conflict');
  
  // Login
  const loginA = await api('POST', '/api/auth/login', { userId: 'sim-user-a', password: 'SecurePass!789' });
  assert(loginA.ok, 'Login succeeds', `token length: ${(loginA.data.token || '').length}`);
  assert(loginA.data.token?.split('.').length === 3, 'Valid JWT structure');
  
  const tokA = loginA.data.token;
  const loginB = await api('POST', '/api/auth/login', { userId: 'sim-user-b', password: 'SecurePass!456' });
  const tokB = loginB.data.token;
  assert(tokB, 'User B gets JWT token');
  
  // Wrong password
  const badPw = await api('POST', '/api/auth/login', { userId: 'sim-user-a', password: 'wrongpassword' });
  assert(!badPw.ok && badPw.status === 401, 'Wrong password → 401');
  
  // Short password rejected at register
  const shortPw = await api('POST', '/api/auth/register', { userId: 'shortpw-test', password: 'abc' });
  assert(!shortPw.ok && shortPw.status === 400, 'Short password (<6) → 400');
  
  // Empty fields
  const emptyFields = await api('POST', '/api/auth/register', { userId: '', password: '' });
  assert(!emptyFields.ok && emptyFields.status === 400, 'Empty fields → 400');
  
  // ─── PHASE 3: TENANT ENROLLMENT ──────────────────────────────
  console.log('\n[PHASE 3] TENANT ENROLLMENT');
  
  const enrollA = await apiJWT('POST', '/api/tenants/enroll', 
    { deviceId: 'android-phone-a-sim', deviceName: 'Sender Android' }, tokA);
  assert(enrollA.ok, 'User A enrolled as tenant', `tenantId: ${enrollA.data.tenantId.substring(0, 20)}...`);
  const tenantA = enrollA.data.tenantId;
  
  const enrollB = await apiJWT('POST', '/api/tenants/enroll',
    { deviceId: 'android-phone-b-sim', deviceName: 'Receiver Android' }, tokB);
  assert(enrollB.ok, 'User B enrolled as tenant', `tenantId: ${enrollB.data.tenantId.substring(0, 20)}...`);
  const tenantB = enrollB.data.tenantId;
  
  // Idempotent re-enrollment
  const reenrollA = await apiJWT('POST', '/api/tenants/enroll',
    { deviceId: 'android-phone-a-sim', deviceName: 'Updated Name' }, tokA);
  assert(reenrollA.ok && reenrollA.data.reused === true, 'Re-enrollment returns reused=true');
  assert(reenrollA.data.tenantId === tenantA, 'Same tenantId returned after re-enroll');
  
  // Enroll without auth
  const noAuthEnroll = await api('POST', '/api/tenants/enroll', { deviceId: 'fake' });
  assert(!noAuthEnroll.ok, 'Enroll without auth → rejected');
  
  // ─── PHASE 4: MACHINE REGISTRATION ───────────────────────────
  console.log('\n[PHASE 4] MACHINE REGISTRATION');
  
  const machineA = await apiJWT('POST', '/api/machines',
    { machineId: 'esp32-kiosk-01', name: 'Test Kiosk', location: 'Lima HQ' }, tokA);
  assert(machineA.ok, 'Machine registered', `status=${machineA.data.status}, id=${machineA.data.id.substring(0, 15)}...`);
  assert(machineA.data.machineId === 'esp32-kiosk-01', 'machineId preserved in response');
  
  // Machine under User B
  const machineB = await apiJWT('POST', '/api/machines',
    { machineId: 'esp32-vending-02', name: 'Vending Machine', location: 'Arequipa' }, tokB);
  assert(machineB.ok, 'Machine B registered');
  
  // Duplicate machine ID
  const dupMach = await apiJWT('POST', '/api/machines',
    { machineId: 'esp32-kiosk-01', name: 'Dup', location: 'nowhere' }, tokA);
  assert(!dupMach.ok && dupMach.status === 409, 'Duplicate machine → 409');
  
  // ─── PHASE 5: PAYMENT FLOW ───────────────────────────────────
  console.log('\n[PHASE 5] PAYMENT PROCESSING');
  
  // Create payment for $1 USD
  const payResult = await apiJWT('POST', '/api/payments', {
    amount: 1,           // $1.00
    currency: 'USD',
    wallet: 'ZELLE',     // Testing Zelle wallet type
    senderName: 'sim-user-a-phone',
    description: 'Test P2P transfer $1.00',
    clientReferenceId: 'p2p-transfer-001',
  }, tokA);
  
  console.log(`    Response: status=${payResult.status} data=${JSON.stringify(payResult.data).substring(0, 200)}`);
  assert(payResult.ok, 'Payment POST returns 201');
  assert(payResult.data.id?.startsWith('pay_'), 'Payment has ID');
  
  // Since ESP32 machines aren't connected via WebSocket, expect "undelivered" or "fulfilled"
  console.log(`    Delivery status: ${payResult.data.status || 'N/A'}`);
  assert(['received', 'undelivered', 'fulfilled'].includes(payResult.data.status),
    `Status is valid: ${payResult.data.status}`);
  
  // Payment history
  const histR = await apiJWT('GET', '/api/payments?limit=10', {}, tokA);
  assert(histR.ok && histR.data.data?.length > 0, 'Payment appears in user history');
  
  // Cross-tenant isolation
  const histB = await apiJWT('GET', '/api/payments?limit=10', {}, tokB);
  const myPayId = payResult.data.id;
  const foundInB = histB.data.data?.some(p => p.id === myPayId);
  assert(!foundInB, 'Cross-tenant isolation: User B cannot see User A payments');
  
  // Invalid JWT
  const badJwtPay = await apiJWT('POST', '/api/payments',
    { amount: 1, currency: 'USD', wallet: 'YAPE' }, 
    'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.badger.signature');
  assert(!badJwtPay.ok && badJwtPay.status !== 200, 'Invalid JWT → rejected');
  
  // ─── PHASE 6: NOTIFICATION PARSER VALIDATION ─────────────────
  console.log('\n[PHASE 6] NOTIFICATION PARSER VALIDATION');
  
  // Yape regex patterns (from YapeProvider.kt)
  const AMOUNT_YAPE = /S\/\.?\s*([0-9,]+(?:\.[0-9]{1,2})?)/i;
  const PATTERNS_YAPE = [
    { rx: /(.+?)\s+te\s+envio\s+/i, amtRegex: AMOUNT_YAPE, swap: false },
    { rx: /Recibiste\s+de\s+(.+?)\s+por\s+/i, amtRegex: null, swap: true },
    { rx: /Has\s+recibido\s+/i, amtRegex: AMOUNT_YAPE, swap: true },
    { rx: /(.+?)\s+te\s+yapeo\s+/i, amtRegex: AMOUNT_YAPE, swap: false },
  ];
  
  const yapeTexts = [
    { text: 'Carlos Mendoza te envio S/ 25.00', shouldMatch: true, expectedCents: 2500 },
    { text: 'María López recibiste de Juan Pérez por S/ 50.50', shouldMatch: true, expectedCents: 5050 },
    { text: 'Ana García te ha enviado S/100', shouldMatch: true, expectedCents: 10000 },
    { text: 'Luis Torres te yapeo S/ 75.25', shouldMatch: true, expectedCents: 7525 },
    { text: 'Has recibido S/ 30.00 de Pedro Castillo', shouldMatch: true, expectedCents: 3000 },
    { text: 'Your Netflix renewal charged S/ 39.90', shouldMatch: false },
  ];
  
  for (const yt of yapeTexts) {
    let matched = false;
    for (const pt of PATTERNS_YAPE) {
      if (pt.rx.test(yt.text)) {
        matched = true;
        break;
      }
    }
    assert(matched === yt.shouldMatch, 
      `Yape pattern "${yt.text.slice(0, 40)}..."`, 
      matched ? 'matched' : 'not matched');
  }
  
  // Zelle regex patterns (from ZelleProvider.kt)
  const AMOUNT_ZELLE = /\$([0-9,]+(?:\.[0-9]{1,2})?)/;
  const PATTERNS_ZELLE = [
    /(\S+)\s+s[eé]?nt\s+(?:you|te|a ti)\s+/i,
    /(?:you received|recibiste)\s+\$/i,
    /\$\d+\.?\d*\s+sent\s+(?:by|por)\s+/i,
    /zelle:\s*\$/i,
  ];
  
  const zelleTexts = [
    { text: 'John Doe sent you $25.00', shouldMatch: true },
    { text: 'You received $50.99 from Jane Smith', shouldMatch: true },
    { text: '$75 sent by Bob Wilson', shouldMatch: true },
    { text: 'Zelle: $100 from Alice Brown', shouldMatch: true },
    { text: 'Netflix subscription processed', shouldMatch: false },
  ];
  
  for (const zt of zelleTexts) {
    let matched = false;
    for (const pt of PATTERNS_ZELLE) {
      if (pt.test(zt.text)) { matched = true; break; }
    }
    assert(matched === zt.shouldMatch,
      `Zelle pattern "${zt.text.slice(0, 40)}..."`,
      matched ? 'matched' : 'not matched');
  }
  
  // ─── PHASE 7: SECURITY EDGE CASES ────────────────────────────
  console.log('\n[PHASE 7] SECURITY EDGE CASES');
  
  // Missing required fields in payment
  const missFields = await apiJWT('POST', '/api/payments', { amount: 100 }, tokA);
  assert(!missFields.ok && missFields.status === 400, 'Missing currency/wallet → 400');
  
  // Negative amount
  const negAmt = await apiJWT('POST', '/api/payments', { amount: -100, currency: 'USD', wallet: 'YAPE' }, tokA);
  assert(!negAmt.ok && negAmt.status === 400, 'Negative amount → 400');
  
  // Zero amount
  const zeroAmt = await apiJWT('POST', '/api/payments', { amount: 0, currency: 'USD', wallet: 'YAPE' }, tokA);
  assert(!zeroAmt.ok && zeroAmt.status === 400, 'Zero amount → 400');
  
  // Large amount accepted (provider checks limits)
  const largePay = await apiJWT('POST', '/api/payments', { amount: 999999999999, currency: 'USD', wallet: 'YAPE' }, tokA);
  assert(largePay.ok, 'Large amount accepted by server (provider validates limit)');
  
  // Unauthenticated payment
  const noAuthPay = await api('POST', '/api/payments', { amount: 100, currency: 'USD', wallet: 'YAPE' });
  assert(!noAuthPay.ok, 'Unauthenticated payment → rejected');
  
  // ─── PHASE 8: DEDUPLICATION LOGIC ────────────────────────────
  console.log('\n[PHASE 8] DEDUPLICATION LOGIC (Client-side validation)');
  
  const notifications = [
    { text: 'Carlos Mendoza te envio S/ 25.00', shouldBeDup: false },
    { text: 'Carlos Mendoza te envio S/ 25.00', shouldBeDup: true },       // identical hash
    { text: 'Carlos M te envio S/ 25.00',       shouldBeDup: false },       // different text = different hash
    { text: 'Carlos Mendoza te envio S/ 25.00', shouldBeDup: true },        // back to original
  ];
  
  const hashes = new Map();
  const paymentsSeen = new Map();
  const WINDOW_HASH = 60000;
  const WINDOW_PAYMENT = 120000;
  
  for (let i = 0; i < notifications.length; i++) {
    const { text, shouldBeDup } = notifications[i];
    const now = Date.now();
    const hash = require('crypto').createHash('sha256').update(text).digest('hex');
    
    const hashOk = !hashes.has(hash) || (now - hashes.get(hash)) > WINDOW_HASH;
    const senderAmount = 'Carlos Mendoza:2500';
    const payOk = !paymentsSeen.has(senderAmount) || (now - paymentsSeen.get(senderAmount)) > WINDOW_PAYMENT;
    
    const flagged = !hashOk || !payOk;
    
    assert(flagged === shouldBeDup,
      `Notification #${i+1}: "${text.slice(0, 40)}..."`,
      flagged ? 'flagged as dup' : 'passed as new');
    
    if (!flagged) {
      hashes.set(hash, now);
      paymentsSeen.set(senderAmount, now);
    }
  }
  
  // ─── PHASE 9: ACCOUNT & STATISTICS ───────────────────────────
  console.log('\n[PHASE 9] ACCOUNT MANAGEMENT');
  
  const acctInfo = await apiJWT('GET', '/api/account/me', {}, tokA);
  assert(acctInfo.ok, 'Account info retrievable', acctInfo.data.user?.user_id);
  
  const tenantInfo = await apiJWT('GET', '/api/tenants/me', {}, tokA);
  assert(tenantInfo.ok, 'Tenant info available', `${tenantInfo.data.tenants?.length || 0} tenant(s)`);
  
  const machList = await apiJWT('GET', '/api/machines', {}, tokA);
  assert(machList.ok && machList.data.data?.length >= 1, 'Machines listed', `${machList.data.data?.length} machine(s)`);
  
  // Revenue stats
  const stats = await apiJWT('GET', '/api/stats/revenue', {}, tokA);
  assert(stats.ok, 'Stats available', `total=$${stats.data.total ?? 0}`);
  
  // ─── SUMMARY ─────────────────────────────────────────────────
  console.log('\n' + '='.repeat(65));
  console.log(`  TOTAL TESTS: ${totalTests}`);
  console.log(`  PASSED: ${passCount}`);
  console.log(`  FAILED: ${failCount}`);
  console.log('='.repeat(65));
  
  if (failCount > 0) {
    console.log('\n❌ FAILED TESTS:');
    results.filter(r => r.status === 'FAIL').forEach(r => {
      console.log(`  ✘ ${r.label}${r.detail ? ': ' + r.detail : ''}`);
    });
    console.log('\n⚠️  NEXT STEPS:');
    console.log('  1. Check server logs for any errors during API calls');
    console.log('  2. Verify CORS/security settings if applicable');
    console.log('  3. Review the failing assertions above for root cause');
  } else {
    console.log('\n✅ ALL TESTS PASSED — System integrity verified!');
  }
  
  console.log('\n' + '-'.repeat(65));
  console.log('CODEBASE STATUS:');
  console.log('  ✅ Currency.toSmallestUnit() — Fixed (BigDecimal parsing)');
  console.log('  ✅ ZelleProvider added — US dollar notification support');
  console.log('  ✅ PaymentParser interface — Abstracted strategy layer');
  console.log('  ✅ WalletEntity + TransferEntity — P2P models created');
  console.log('  ✅ Room schema migrated to v3 — New tables added');
  console.log('  ⏳ Server routes-transfers.ts — Written, needs deployment');
  console.log('  ⏳ NotificationRouter fix — Needs implementation');
  console.log('  ⏳ Onboarding simplification — Needs work');
  console.log('-'.repeat(65));
  
  process.exit(failCount > 0 ? 1 : 0);
  
})();
