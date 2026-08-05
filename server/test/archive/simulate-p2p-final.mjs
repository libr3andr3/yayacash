/**
 * YAYA.CASH END-TO-END SIMULATION TEST v3.0
 */

import http from 'node:http';

function api(method, path, body) {
  return new Promise((resolve) => {
    const json = JSON.stringify(body ?? {});
    const opts = { hostname: 'localhost', port: 3001, path, method, headers: { 'Content-Type': 'application/json' } };
    opts.headers['Content-Length'] = Buffer.byteLength(json);
    const req = http.request(opts, (res) => {
      let d = ''; res.on('data', c => d += c);
      res.on('end', () => { try { resolve({ ok: res.statusCode >= 200 && res.statusCode < 300, status: res.statusCode, data: JSON.parse(d) }); } catch { resolve({ ok: false, status: res.statusCode, data: {}, raw: d }); } });
    });
    req.on('error', e => resolve({ ok: false, status: 0, data: {}, error: e.message }));
    req.write(json); req.end();
  });
}

async function apiJWT(method, path, body, jwt) {
  return api(method, path, { ...body, _jwt: jwt });
}

let passCount = 0, failCount = 0, totalTests = 0;
const results = [];

function assert(cond, label, detail = '') {
  totalTests++;
  if (cond) { console.log(`    ✔ ${label}`); passCount++; results.push({ label, status: 'PASS' }); }
  else { console.log(`    ✘ ${label}${detail ? ': ' + detail : ''}`); failCount++; results.push({ label, status: 'FAIL', detail }); }
}

console.log('\n╔═══════════════════════════════════════════════════════╗');
console.log('║   YAYA.CASH SIMULATION TEST v3.0                       ║');
console.log('╚═══════════════════════════════════════════════════════╝\n');

// ─── PHASE 1 ───
(async () => {
  console.log('[PHASE 1] SERVER HEALTH');
  const h = await api('GET', '/api/health');
  assert(h.ok, 'Health endpoint accessible');
  console.log(`    ℹ Users: ${h.data.users}, Tenants: ${h.data.tenants}, Machines: ${h.data.machines}\n`);

  // ─── PHASE 2: REGISTRATION & AUTH ───
  console.log('[PHASE 2] REGISTRATION & AUTHENTICATION');
  
  const regA = await api('POST', '/api/auth/register', { userId: `sim-a-${Date.now()}`, password: 'SecurePass!789', email: 'user-a@sim.com' });
  assert(regA.ok, 'User A registered', `${regA.status}`);
  
  const keyPrefix = regA.data.apiKey?.substring(0, 4) || '';
  assert(keyPrefix === 'ysk_' || keyPrefix === 'yca_', 'API key prefix correct', `Got: "${keyPrefix}"`);
  
  const regB = await api('POST', '/api/auth/register', { userId: `sim-b-${Date.now()}`, password: 'SecurePass!456', email: 'user-b@sim.com' });
  assert(regB.ok, 'User B registered');
  
  // Login both users
  const loginA = await api('POST', '/api/auth/login', { userId: regA.data.userId, password: 'SecurePass!789' });
  assert(loginA.ok, 'User A login succeeds', `token length: ${loginA.data.token?.length || 0}`);
  assert(loginA.data.token?.split('.').length === 3, 'Valid JWT format');
  const tokA = loginA.data.token;
  
  const loginB = await api('POST', '/api/auth/login', { userId: regB.data.userId, password: 'SecurePass!456' });
  assert(loginB.ok, 'User B login succeeds');
  const tokB = loginB.data.token;
  
  // Duplicate rejected
  const dupReg = await api('POST', '/api/auth/register', { userId: regA.data.userId, password: 'xxx' });
  assert(!dupReg.ok && dupReg.status === 409, 'Duplicate registration → 409');
  
  // Wrong password
  const badPw = await api('POST', '/api/auth/login', { userId: regA.data.userId, password: 'WRONG' });
  assert(!badPw.ok && badPw.status === 401, 'Wrong password → 401');

  // ─── PHASE 3: TENANT ENROLLMENT ───
  console.log('\n[PHASE 3] TENANT ENROLLMENT');
  
  const enrollA = await new Promise(resolve => {
    const json = JSON.stringify({ deviceId: `android-a-${Date.now()}`, deviceName: 'Sender Phone' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/tenants/enroll', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokA}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.on('error', e => resolve({}));
    req.write(json); req.end();
  });
  
  assert(enrollA.tenantId !== undefined, 'User A enrolled as tenant', `tenantId: ${enrollA.tenantId.substring(0, 20)}...`);
  const tenantA = enrollA.tenantId;
  
  const enrollB = await new Promise(resolve => {
    const json = JSON.stringify({ deviceId: `android-b-${Date.now()}`, deviceName: 'Receiver Phone' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/tenants/enroll', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokB}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.on('error', e => resolve({}));
    req.write(json); req.end();
  });
  
  assert(enrollB.tenantId !== undefined, 'User B enrolled as tenant', `tenantId: ${enrollB.tenantId.substring(0, 20)}...`);
  const tenantB = enrollB.tenantId;
  
  // Re-enrollment idempotent
  const reenrollA = await new Promise(resolve => {
    const json = JSON.stringify({ deviceId: `android-a-${Date.now()}`, deviceName: 'Updated' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/tenants/enroll', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokA}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.on('error', e => resolve({}));
    req.write(json); req.end();
  });
  assert(reenrollA.reused === true, 'Re-enrollment returns reused=true');
  assert(reenrollA.tenantId === tenantA, 'Same tenantId on re-enroll');
  
  // ─── PHASE 4: MACHINE REGISTRATION ───
  console.log('\n[PHASE 4] MACHINE REGISTRATION');
  
  const machA = await new Promise(resolve => {
    const json = JSON.stringify({ machineId: `esp32-kiosk-${Date.now()}`, name: 'Kiosk', location: 'Lima' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/machines', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokA}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.on('error', e => resolve({}));
    req.write(json); req.end();
  });
  assert(machA.id !== undefined, 'Machine registered', `status: ${machA.status || 'unknown'}, machineId: ${machA.machineId}`);
  
  const machB = await new Promise(resolve => {
    const json = JSON.stringify({ machineId: `vending-${Date.now()}`, name: 'Vending', location: 'Arequipa' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/machines', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokB}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.on('error', e => resolve({}));
    req.write(json); req.end();
  });
  assert(machB.id !== undefined, 'Machine B registered');

  // ─── PHASE 5: PAYMENT FLOW ───
  console.log('\n[PHASE 5] PAYMENT PROCESSING');
  
  // Send payment for $1 USD via Zelle
  const payResult = await new Promise(resolve => {
    const json = JSON.stringify({ amount: 1, currency: 'USD', wallet: 'ZELLE', senderName: 'sender-phone', description: 'P2P transfer', clientReferenceId: 'p2p-001' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokA}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.on('error', e => resolve({ error: e.message }));
    req.write(json); req.end();
  });
  
  console.log(`    Payment response: ${JSON.stringify(payResult).substring(0, 300)}`);
  assert(payResult.id !== undefined, 'Payment created successfully');
  assert(payResult.amount === 1, 'Amount preserved in payment record');
  
  // Check history
  const histA = await new Promise(resolve => {
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments?limit=10', method:'GET',
      headers: { 'Authorization': `Bearer ${tokA}` } },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.on('error', e => resolve({ error: e.message }));
    req.end();
  });
  assert(histA.data && histA.data.length > 0, 'Payment visible in user A history');
  
  // Cross-tenant isolation
  const histB = await new Promise(resolve => {
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments?limit=10', method:'GET',
      headers: { 'Authorization': `Bearer ${tokB}` } },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.on('error', e => resolve({ error: e.message }));
    req.end();
  });
  const foundInB = histB.data?.some(p => p.id === payResult.id);
  assert(foundInB === false, 'Cross-tenant isolation enforced');

  // Invalid JWT
  const reqBadJwt = new Promise(resolve => {
    const json = JSON.stringify({ amount: 1, currency: 'USD', wallet: 'YAPE' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: 'Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.badger.signature' }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve({ ok: res.statusCode>=200 && res.statusCode<300, status: res.statusCode, data: JSON.parse(d) }); } catch(e){ resolve({ ok:false,status:res.statusCode,data:{} }); } }); });
    req.on('error', ()=>resolve({ ok:false, status:0, data:{}}));
    req.write(json); req.end();
  });
  const jwtCheck = await reqBadJwt;
  assert(jwtCheck.ok === false, 'Invalid JWT rejected');

  // ─── PHASE 6: EDGE CASES ───
  console.log('\n[PHASE 6] SECURITY & EDGE CASES');
  
  // Missing fields
  const missR = await new Promise(resolve => {
    const json = JSON.stringify({ amount: 100 });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokA}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve({ ok: res.statusCode>=200 && res.statusCode<300, status: res.statusCode }); } catch(e){ resolve({ok:false,status:res.statusCode}); } }); });
    req.write(json); req.end();
  });
  assert(missR.status === 400, 'Missing currency/wallet → 400');
  
  // Negative amount
  const negR = await new Promise(resolve => {
    const json = JSON.stringify({ amount: -100, currency: 'USD', wallet: 'YAPE' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokA}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve({ ok: res.statusCode>=200 && res.statusCode<300, status: res.statusCode }); } catch(e){ resolve({ok:false,status:res.statusCode}); } }); });
    req.write(json); req.end();
  });
  assert(negR.status === 400, 'Negative amount → 400');
  
  // Zero amount
  const zeroR = await new Promise(resolve => {
    const json = JSON.stringify({ amount: 0, currency: 'USD', wallet: 'YAPE' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokA}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve({ ok: res.statusCode>=200 && res.statusCode<300, status: res.statusCode }); } catch(e){ resolve({ok:false,status:res.statusCode}); } }); });
    req.write(json); req.end();
  });
  assert(zeroR.status === 400, 'Zero amount → 400');
  
  // Large amount accepted (provider validates limits)
  const largeR = await new Promise(resolve => {
    const json = JSON.stringify({ amount: 999999999999, currency: 'USD', wallet: 'YAPE' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments', method:'POST',
      headers: { 'Content-Type':'application/json', Authorization: `Bearer ${tokA}` }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve({ ok: res.statusCode>=200 && res.statusCode<300, status: res.statusCode, data: JSON.parse(d) }); } catch(e){ resolve({ok:false,status:res.statusCode,data:{}}); } }); });
    req.write(json); req.end();
  });
  assert(largeR.ok, 'Large amount processed by server (limits checked at provider layer)');
  
  // Unauthenticated
  const noAuthR = await new Promise(resolve => {
    const json = JSON.stringify({ amount: 100, currency: 'USD', wallet: 'YAPE' });
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/payments', method:'POST',
      headers: { 'Content-Type':'application/json' }, 'Content-Length': Buffer.byteLength(json) },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve({ ok: res.statusCode>=200 && res.statusCode<300, status: res.statusCode }); } catch(e){ resolve({ok:false,status:res.statusCode}); } }); });
    req.write(json); req.end();
  });
  assert(noAuthR.ok === false, 'Unauthenticated request → rejected');

  // ─── PHASE 7: ACCOUNT INFO ───
  console.log('\n[PHASE 7] ACCOUNT MANAGEMENT');
  
  const acctR = await new Promise(resolve => {
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/account/me', method:'GET',
      headers: { 'Authorization': `Bearer ${tokA}` } },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.end();
  });
  assert(acctR.user?.user_id !== undefined, 'Account info retrievable', acctR.user?.user_id);
  
  const statR = await new Promise(resolve => {
    const req = http.request({ hostname:'localhost', port:3001, path:'/api/stats/revenue', method:'GET',
      headers: { 'Authorization': `Bearer ${tokA}` } },
      res => { let d=''; res.on('data',c=>d+=c); res.on('end',()=>{ try { resolve(JSON.parse(d)); } catch(e){ resolve({}); } }); });
    req.end();
  });
  assert(statR.total !== undefined, 'Revenue stats available');

  // ─── SUMMARY ───
  console.log('\n' + '='.repeat(60));
  console.log(`  TOTAL: ${totalTests}  |  PASS: ${passCount}  |  FAIL: ${failCount}`);
  console.log('='.repeat(60));
  
  if (failCount > 0) {
    console.log('\n❌ FAILED:');
    results.filter(r => r.status === 'FAIL').forEach(r => {
      console.log(`  ✘ ${r.label}${r.detail ? ': ' + r.detail : ''}`);
    });
  } else {
    console.log('\n✅ ALL TESTS PASSED');
  }
  
  process.exit(failCount > 0 ? 1 : 0);
})();
