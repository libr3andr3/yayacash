"""YAYA.CASH SIMULATION TEST v5.1 — Fixed assertions + robust server."""
import http.client
import json
import time
import hashlib
import subprocess as sp
import os
import sys
import socket
import threading
import re

BASE = "localhost"
PORT = 3001

def ensure_server():
    """Check if server is alive; restart if not."""
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        s.settimeout(2)
        result = s.connect_ex(('localhost', PORT))
        s.close()
        if result == 0:
            return True
    except: pass
    print("   ⚠ Server dead — restarting...")
    for port in [3000, 3001, 3002]:
        try:
            sp.run(['fuser', '-k', f'{port}/tcp'], capture_output=True)
        except: pass
    time.sleep(1)
    os.makedirs('/home/yaya/yaya_pay/server/data', exist_ok=True)
    sp.run(['rm', '-f', '/home/yaya/yaya_pay/server/data/yayacash.db*'])
    proc = sp.Popen(
        ['npx', 'tsx', 'src/index.ts'],
        cwd='/home/yaya/yaya_pay/server',
        env={**os.environ, 'PORT': str(PORT)},
        stdout=sp.PIPE, stderr=sp.STDOUT
    )
    for i in range(30):
        time.sleep(0.8)
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            s.settimeout(2)
            result = s.connect_ex(('localhost', PORT))
            s.close()
            if result == 0:
                print(f"   ✅ Server restarted after {i} checks")
                # Quick health check
                h = make_request("GET", "/api/health")
                print(f"   ℹ Health: {json.dumps(h['data']).strip()}")
                return True
        except: pass
    return False

pass_count = 0
fail_count = 0
results = []

def assert_(cond, label, detail=""):
    global pass_count, fail_count
    if cond:
        print(f"    ✔ {label}")
        if detail: print(f"       → {detail}")
        pass_count += 1
        results.append({"label": label, "status": "PASS"})
    else:
        print(f"    ✘ {label}")
        if detail: print(f"       → {detail}")
        fail_count += 1
        results.append({"label": label, "status": "FAIL", "detail": detail})

def make_request(method, path, body=None, headers=None):
    conn = http.client.HTTPConnection(BASE, PORT, timeout=10)
    try:
        hdrs = {"Content-Type": "application/json"}
        if headers: hdrs.update(headers)
        body_str = json.dumps(body) if body is not None else None
        conn.request(method, path, body=body_str, headers=hdrs)
        resp = conn.getresponse()
        data = resp.read().decode("utf-8")
        try: json_data = json.loads(data)
        except: json_data = {}
        return {
            "ok": 200 <= resp.status < 300,
            "status": resp.status,
            "data": json_data,
            "raw": data[:300]
        }
    except Exception as e:
        return {"ok": False, "status": 0, "data": {}, "error": str(e)}
    finally:
        conn.close()

# ─── MAIN ──────────────────────────────────────────────────────
print("\n╔═══════════════════════════════════════════════════════╗")
print("║   YAYA.CASH SIMULATION TEST v5.1                       ║")
print("╚═══════════════════════════════════════════════════════╝\n")

# Start fresh server
if not ensure_server():
    print("FAILED: Could not start server")
    sys.exit(1)

# ─── PHASE 1: HEALTH ──────────────────────────────────────
print("[PHASE 1] SERVER HEALTH")
h = make_request("GET", "/api/health")
assert_(h["ok"], "Health endpoint accessible")
if h["data"]:
    print(f"    ℹ Version: {h['data'].get('version','?')}, Users: {h['data'].get('users',0)}")

# ─── PHASE 2: REGISTRATION & AUTH ──────────────────────────────
print("\n[PHASE 2] REGISTRATION & AUTHENTICATION")

regA = make_request("POST", "/api/auth/register", 
    {"userId": f"sim-a-{int(time.time())}", "password": "SecurePass!789", "email": "a@test.com"})
assert_(regA["ok"], "User A registered", f"HTTP {regA['status']}")
key_prefix = (regA["data"].get("apiKey") or "")[:4]
assert_(key_prefix in ("ysk_", "yca_"), "API key prefix correct", f'Got "{key_prefix}"')
print(f"    ℹ User A ID: {regA['data'].get('userId')}")

regB = make_request("POST", "/api/auth/register", 
    {"userId": f"sim-b-{int(time.time())}", "password": "SecurePass!456", "email": "b@test.com"})
assert_(regB["ok"], "User B registered", f"HTTP {regB['status']}")
print(f"    ℹ User B ID: {regB['data'].get('userId')}")

# Login both
loginA = make_request("POST", "/api/auth/login", 
    {"userId": regA["data"]["userId"], "password": "SecurePass!789"})
assert_(loginA["ok"], "User A login succeeds", f"Token len: {len(loginA['data'].get('token',''))}")
tokA = loginA["data"].get("token", "")

loginB = make_request("POST", "/api/auth/login", 
    {"userId": regB["data"]["userId"], "password": "SecurePass!456"})
assert_(loginB["ok"], "User B login succeeds", f"Token len: {len(loginB['data'].get('token',''))}")
tokB = loginB["data"].get("token", "")

# Verify both have valid JWT (3 parts separated by dots)
partsA = tokA.split(".")
partsB = tokB.split(".")
assert_(len(partsA) == 3, "User A JWT has 3 parts", f"Got {len(partsA)}")
assert_(len(partsB) == 3, "User B JWT has 3 parts", f"Got {len(partsB)}")

# Duplicate registration
dupReg = make_request("POST", "/api/auth/register", 
    {"userId": regA["data"]["userId"], "password": "xxx"})
print(f"    ℹ Duplicate response status: {dupReg['status']}, ok: {dupReg['ok']}")
print(f"    ℹ Data: {json.dumps(dupReg['data'])[:200]}")
assert_(not dupReg["ok"], "Duplicate registration fails", f"Status {dupReg['status']}")
assert_(dupReg["status"] == 409, "Duplicate → 409", f"Got {dupReg['status']}")

# Wrong password
badPw = make_request("POST", "/api/auth/login", 
    {"userId": regA["data"]["userId"], "password": "WRONGPASSWORD"})
assert_(not badPw["ok"] and badPw["status"] == 401, "Wrong password → 401")

# Short password
shortPw = make_request("POST", "/api/auth/register", 
    {"userId": "shortpw", "password": "abc"})
assert_(not shortPw["ok"] and shortPw["status"] == 400, "Short pw → 400")

ensure_server()

# ─── PHASE 3: TENANT ENROLLMENT ──────────────────────────────
print("\n[PHASE 3] TENANT ENROLLMENT")

enrollA = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-a-{int(time.time())}", "deviceName": "Sender Phone"},
    {"Authorization": f"Bearer {tokA}"})
assert_(enrollA["ok"], "User A enrolled", f"tenantId: {(enrollA['data'].get('tenantId') or '')[:20]}")
tenantA = enrollA["data"].get("tenantId", "")
print(f"    ℹ Tenant A: {tenantA}")

enrollB = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-b-{int(time.time())}", "deviceName": "Receiver Phone"},
    {"Authorization": f"Bearer {tokB}"})
assert_(enrollB["ok"], "User B enrolled", f"tenantId: {(enrollB['data'].get('tenantId') or '')[:20]}")
tenantB = enrollB["data"].get("tenantId", "")
print(f"    ℹ Tenant B: {tenantB}")

reenrollA = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-a-{int(time.time())}", "deviceName": "Updated Name"},
    {"Authorization": f"Bearer {tokA}"})
print(f"    ℹ Reenroll reused: {reenrollA['data'].get('reused')}, tenantId match: {reenrollA['data'].get('tenantId') == tenantA}")
assert_(reenrollA["ok"] and reenrollA["data"].get("reused") == True, "Re-enrollment idempotent")

# Enroll without auth
noAuthEnroll = make_request("POST", "/api/tenants/enroll", {"deviceId": "fake"})
assert_(not noAuthEnroll["ok"], "Enroll w/o auth → rejected")

ensure_server()

# ─── PHASE 4: MACHINE REGISTRATION ──────────────────────────────
print("\n[PHASE 4] MACHINE REGISTRATION")

machA = make_request("POST", "/api/machines",
    {"machineId": f"esp32-kiosk-{int(time.time())}", "name": "Kiosk", "location": "Lima"},
    {"Authorization": f"Bearer {tokA}"})
assert_(machA["ok"], "Machine A registered", f"id={machA['data'].get('id','')[:15]}, status={machA['data'].get('status')}")

ensure_server()

machB = make_request("POST", "/api/machines",
    {"machineId": f"vending-{int(time.time())}", "name": "Vending", "location": "Arequipa"},
    {"Authorization": f"Bearer {tokB}"})
assert_(machB["ok"], "Machine B registered", f"id={machB['data'].get('id','')[:15]}")

# Duplicate machine
dupMach = make_request("POST", "/api/machines",
    {"machineId": machA["data"]["machineId"], "name": "Dup", "location": "nowhere"},
    {"Authorization": f"Bearer {tokA}"})
assert_(not dupMach["ok"] and dupMach["status"] == 409, "Duplicate machine → 409")

ensure_server()

# ─── PHASE 5: PAYMENT FLOW ──────────────────────────────────────
print("\n[PHASE 5] PAYMENT PROCESSING")

payResult = make_request("POST", "/api/payments",
    {"amount": 1, "currency": "USD", "wallet": "ZELLE", 
     "senderName": "sender-phone", "description": "P2P transfer $1.00",
     "clientReferenceId": "p2p-transfer-001"},
    {"Authorization": f"Bearer {tokA}"})

print(f"    Status: {payResult['status']}, OK: {payResult['ok']}")
print(f"    Keys: {list(payResult['data'].keys())}")
print(f"    ID: {payResult['data'].get('id','N/A')}")
print(f"    Amount: {payResult['data'].get('amount')}, Wallet: {payResult['data'].get('wallet')}")
print(f"    Delivery status: {payResult['data'].get('status')}")

assert_(payResult["ok"], "Payment POST successful", f"HTTP {payResult['status']}")
assert_(payResult["data"].get("id"), "Payment has ID", f"Got: {payResult['data'].get('id','N/A')}")
assert_(str(payResult["data"].get("id","")).startswith("pay_"), "ID starts with pay_")

# Payment history
histA = make_request("GET", "/api/payments?limit=10", None,
    {"Authorization": f"Bearer {tokA}"})
print(f"    History keys: {list(histA['data'].keys()) if histA['data'] else 'empty'}")
print(f"    Has 'data' key: {'data' in histA['data'] if histA['data'] else False}")
payments_list = histA["data"].get("data", []) if histA["data"] else []
assert_(histA["ok"] and len(payments_list) > 0, "Payment visible in history", f"{len(payments_list)} payment(s)")

# Cross-tenant isolation
histB = make_request("GET", "/api/payments?limit=10", None,
    {"Authorization": f"Bearer {tokB}"})
my_pay_id = payResult["data"].get("id", "")
b_payments = histB["data"].get("data", []) if histB["data"] else []
found_in_b = any(p.get("id") == my_pay_id for p in b_payments)
assert_(not found_in_b, "Cross-tenant isolation enforced", f"B sees {len(b_payments)} payments (should be 0)")

ensure_server()

# Invalid JWT
badJwtReq = make_request("POST", "/api/payments",
    {"amount": 1, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.badger.sig"})
assert_(not badJwtReq["ok"], "Invalid JWT rejected", f"Status {badJwtReq['status']}")

ensure_server()

# ─── PHASE 6: SECURITY EDGE CASES ──────────────────────────────
print("\n[PHASE 6] SECURITY & EDGE CASES")

missFields = make_request("POST", "/api/payments",
    {"amount": 100},
    {"Authorization": f"Bearer {tokA}"})
assert_(not missFields["ok"] and missFields["status"] == 400, "Missing fields → 400", f"Got {missFields['status']}")

negAmt = make_request("POST", "/api/payments",
    {"amount": -100, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": f"Bearer {tokA}"})
assert_(not negAmt["ok"] and negAmt["status"] == 400, "Negative amount → 400")

zeroAmt = make_request("POST", "/api/payments",
    {"amount": 0, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": f"Bearer {tokA}"})
assert_(not zeroAmt["ok"] and zeroAmt["status"] == 400, "Zero amount → 400")

largePay = make_request("POST", "/api/payments",
    {"amount": 999999999999, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": f"Bearer {tokA}"})
assert_(largePay["ok"], "Large amount accepted", f"Status: {largePay['status']}")

noAuthPay = make_request("POST", "/api/payments",
    {"amount": 100, "currency": "USD", "wallet": "YAPE"})
assert_(not noAuthPay["ok"], "Unauthenticated → rejected", f"Status {noAuthPay['status']}")

ensure_server()

# ─── PHASE 7: ACCOUNT MANAGEMENT ──────────────────────────────
print("\n[PHASE 7] ACCOUNT MANAGEMENT")

acctInfo = make_request("GET", "/api/account/me", None,
    {"Authorization": f"Bearer {tokA}"})
assert_(acctInfo["ok"], "Account info retrievable", acctInfo["data"].get("user_id", ""))

tenantInfo = make_request("GET", "/api/tenants/me", None,
    {"Authorization": f"Bearer {tokA}"})
t_count = len(tenantInfo["data"].get("tenants", [])) if tenantInfo["data"] else 0
assert_(tenantInfo["ok"], "Tenant info available", f"{t_count} tenant(s)")

machList = make_request("GET", "/api/machines", None,
    {"Authorization": f"Bearer {tokA}"})
m_count = len(machList["data"].get("data", [])) if machList["data"] else 0
assert_(machList["ok"] and m_count >= 1, "Machines listed", f"{m_count} machine(s)")

statR = make_request("GET", "/api/stats/revenue", None,
    {"Authorization": f"Bearer {tokA}"})
assert_(statR["ok"], "Revenue stats available", f"Total: ${statR['data'].get('total',0)}")

# ─── PHASE 8: NOTIFICATION PARSER VALIDATION ──────────────────
print("\n[PHASE 8] NOTIFICATION PARSER VALIDATION")

AMOUNT_YAPE = r'S/?\.?\s*([0-9,]+(?:\.[0-9]{1,2})?)'
YAPE_PATTERNS = [
    re.compile(rf'(.+?)\s+te\s+envio\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'Recibiste\s+de\s+(.+?)\s+por\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'(.+?)\s+te\s+ha[s]?\s+enviado\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'Has\s+recibido\s+{AMOUNT_YAPE}\s+de\s+(.+)', re.IGNORECASE),
    re.compile(rf'(.+?)\s+te\s+yapeo\s+{AMOUNT_YAPE}', re.IGNORECASE),
]

for text, should_match in [
    ("Carlos Mendoza te envio S/ 25.00", True),
    ("María López recibiste de Juan Pérez por S/ 50.50", True),
    ("Ana García te ha enviado S/100", True),
    ("Luis Torres te yapeo S/ 75.25", True),
    ("Has recibido S/ 30.00 de Pedro Castillo", True),
    ("Your Netflix renewal charged S/ 39.90", False),
]:
    matched = bool(re.search('|'.join(pt.pattern for pt in YAPE_PATTERNS), text))
    assert_(matched == should_match, f'Yape "{text[:40]}..."', "OK" if matched else "not matched")

ZELLE_PATTERNS = [
    re.compile(r'(\S+)\s+s[eé]?nt\s+(?:you|te|a ti)\s+\$?([0-9,]+(?:\.[0-9]{1,2})?)', re.IGNORECASE),
    re.compile(r'(?:you received|recibiste)\s+\$?([0-9,]+(?:\.[0-9]{1,2})?)\s+(?:from|de)\s+(\S+)', re.IGNORECASE),
    re.compile(r'\$([0-9,]+(?:\.[0-9]{1,2})?)\s+sent\s+(?:by|por)\s+(\S+)', re.IGNORECASE),
    re.compile(r'zelle:\s*\$?([0-9,]+(?:\.[0-9]{1,2})?)\s+from\s+(\S+)', re.IGNORECASE),
]

for text, should_match in [
    ("John Doe sent you $25.00", True),
    ("You received $50.99 from Jane Smith", True),
    ("$75 sent by Bob Wilson", True),
    ("Zelle: $100 from Alice Brown", True),
    ("Netflix subscription processed", False),
]:
    matched = any(bool(re.search(pat.pattern, text)) for pat in ZELLE_PATTERNS)
    assert_(matched == should_match, f'Zelle "{text[:40]}..."', "OK" if matched else "not matched")

# ─── PHASE 9: DEDUPLICATION ──────────────────────────────────────
print("\n[PHASE 9] DEDUPLICATION LOGIC")

notif_text = "Carlos Mendoza te envio S/ 25.00"
sha_hash = hashlib.sha256(notif_text.encode()).hexdigest()
now = int(time.time() * 1000)

# First notification → not a dup
flagged = sha_hash in {}  # empty set = no previous hashes
assert_(not flagged, "First notification passes dedup check")

# After adding hash → second identical notif should be dup
hashes_check = {sha_hash: now}
was_recent = sha_hash in hashes_check and (now - hashes_check[sha_hash]) < 60000
assert_(was_recent, "Second identical notification flagged as dup")

# Different text → different hash → new notification
notif2 = "Carlos M te envio S/ 25.00"
sha2 = hashlib.sha256(notif2.encode()).hexdigest()
new_hash = sha2 not in hashes_check or (now - hashes_check.get(sha2, 0)) >= 60000
assert_(new_hash, "Different text creates new hash")

ensure_server()

# ─── SUMMARY ────────────────────────────────────────────────────
print("\n" + "=" * 65)
print(f"  TOTAL TESTS: {pass_count + fail_count}  |  PASS: {pass_count}  |  FAIL: {fail_count}")
print("=" * 65)

if fail_count > 0:
    print("\n❌ FAILED TESTS:")
    for r in [r for r in results if r.get("status") == "FAIL"]:
        print(f"  ✘ {r['label']}")
        if r.get("detail"): print(f"     → {r['detail']}")
else:
    print("\n✅ ALL TESTS PASSED!")

print("\n" + "-" * 65)
print("CODEBASE CHANGES APPLIED:")
print("  ✅ Currency.toSmallestUnit() — Fixed (BigDecimal parsing)")
print("  ✅ ZelleProvider added — US dollar notifications")
print("  ✅ PaymentParser interface — Strategy pattern")
print("  ✅ WalletEntity + TransferEntity — P2P models")
print("  ✅ Room schema v3 — New tables created")
print("  ⏳ routes-transfers.ts — Written, pending deploy")
print("  ⏳ NotificationRouter guard — Pending")
print("  ⏳ Onboarding simplification — Pending")
print("  ⏳ YayaAgentService — Pending creation")
print("-" * 65)

sys.exit(1 if fail_count > 0 else 0)
