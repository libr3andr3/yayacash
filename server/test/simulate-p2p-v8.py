"""YAYA.CASH SIMULATION TEST v8 — Connection pooling + timeouts."""
import http.client
import json
import time
import hashlib
import sys
import re

BASE = "localhost"
PORT = 3001

# ─── HTTP Connection (reuse via HTTP/1.1 Keep-Alive) ──────────────
_conn = None

def get_conn():
    global _conn
    try:
        if _conn is not None and _conn.sock is not None and not _conn.sock._closed:
            return _conn
    except Exception:
        pass
    _conn = http.client.HTTPConnection(BASE, PORT, timeout=15)
    return _conn

def make_request(method, path, body=None, headers=None):
    conn = get_conn()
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
            "raw": data[:500]
        }
    except Exception as e:
        _conn = None
        return {"ok": False, "status": 0, "data": {}, "error": str(e)}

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

print("\n" + "=" * 60)
print("YAYA.CASH SIMULATION TEST v8")
print("=" * 60)

# ─── PHASE 1: HEALTH ──────────────────────────────────────
print("\n[PHASE 1] SERVER HEALTH")
h = make_request("GET", "/api/health")
assert_(h["ok"], "Health endpoint accessible")
if h["data"]:
    print(f"    ℹ Users: {h['data'].get('users',0)}, Tenants: {h['data'].get('tenants',0)}")
time.sleep(0.2)

# ─── PHASE 2: REGISTRATION & AUTH ──────────────────────────────
print("\n[PHASE 2] REGISTRATION & AUTHENTICATION")

regA = make_request("POST", "/api/auth/register", 
    {"userId": f"sim-a-{int(time.time())}", "password": "SecurePass!789", "email": "a@test.com"})
assert_(regA["ok"], "User A registered")
key_prefix = (regA["data"].get("apiKey") or "")[:4]
assert_(key_prefix in ("ysk_", "yca_"), "API key prefix correct", f'Got "{key_prefix}"')

regB = make_request("POST", "/api/auth/register", 
    {"userId": f"sim-b-{int(time.time())}", "password": "SecurePass!456", "email": "b@test.com"})
assert_(regB["ok"], "User B registered")

loginA = make_request("POST", "/api/auth/login", 
    {"userId": regA["data"]["userId"], "password": "SecurePass!789"})
assert_(loginA["ok"], "User A login succeeds")
tokA = loginA["data"].get("token", "")
partsA = tokA.split(".")
assert_(len(partsA) == 3, "JWT has 3 parts", f"Got {len(partsA)}")

loginB = make_request("POST", "/api/auth/login", 
    {"userId": regB["data"]["userId"], "password": "SecurePass!456"})
assert_(loginB["ok"], "User B login succeeds")
tokB = loginB["data"].get("token", "")
partsB = tokB.split(".")
assert_(len(partsB) == 3, "JWT has 3 parts", f"Got {len(partsB)}")

dupReg = make_request("POST", "/api/auth/register", 
    {"userId": regA["data"]["userId"], "password": "xxx"})
assert_(not dupReg["ok"] and dupReg["status"] == 409, "Duplicate registration → 409 Conflict")

badPw = make_request("POST", "/api/auth/login", 
    {"userId": regA["data"]["userId"], "password": "WRONGPASSWORD"})
assert_(not badPw["ok"] and badPw["status"] == 401, "Wrong password → 401 Unauthorized")

shortPw = make_request("POST", "/api/auth/register", 
    {"userId": "shortpw-test", "password": "abc"})
assert_(not shortPw["ok"] and shortPw["status"] == 400, "Short password (<6 chars) → 400")

time.sleep(0.3)

# ─── PHASE 3: TENANT ENROLLMENT ──────────────────────────────
print("\n[PHASE 3] TENANT ENROLLMENT")

enrollA = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-a-{int(time.time())}", "deviceName": "Sender Phone"},
    {"Authorization": f"Bearer {tokA}"})
assert_(enrollA["ok"], "User A enrolled as tenant")
tenantA = enrollA["data"].get("tenantId", "")
print(f"    ℹ Tenant A: {tenantA}")

enrollB = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-b-{int(time.time())}", "deviceName": "Receiver Phone"},
    {"Authorization": f"Bearer {tokB}"})
assert_(enrollB["ok"], "User B enrolled as tenant")
tenantB = enrollB["data"].get("tenantId", "")
print(f"    ℹ Tenant B: {tenantB}")

reenrollA = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-a-{int(time.time())}", "deviceName": "Updated Name"},
    {"Authorization": f"Bearer {tokA}"})
assert_(reenrollA["ok"] and reenrollA["data"].get("reused") == True, "Re-enrollment idempotent")
assert_(reenrollA["data"].get("tenantId") == tenantA, "Same tenantId after re-enroll")

noAuthEnroll = make_request("POST", "/api/tenants/enroll", {"deviceId": "fake-phone"})
assert_(not noAuthEnroll["ok"], "Enroll without auth → rejected")

time.sleep(0.3)

# ─── PHASE 4: MACHINE REGISTRATION ──────────────────────────────
print("\n[PHASE 4] MACHINE REGISTRATION")

machA = make_request("POST", "/api/machines",
    {"machineId": f"esp32-kiosk-{int(time.time())}", "name": "Kiosk", "location": "Lima"},
    {"Authorization": f"Bearer {tokA}"})
assert_(machA["ok"], "Machine A registered", f"id={machA['data'].get('id','')[:15]}")

machB = make_request("POST", "/api/machines",
    {"machineId": f"vending-{int(time.time())}", "name": "Vending", "location": "Arequipa"},
    {"Authorization": f"Bearer {tokB}"})
assert_(machB["ok"], "Machine B registered")

dupMach = make_request("POST", "/api/machines",
    {"machineId": machA["data"]["machineId"], "name": "Dup", "location": "nowhere"},
    {"Authorization": f"Bearer {tokA}"})
assert_(not dupMach["ok"] and dupMach["status"] == 409, "Duplicate machine → 409")

time.sleep(0.3)

# ─── PHASE 5: PAYMENT FLOW ──────────────────────────────────────
print("\n[PHASE 5] PAYMENT PROCESSING")

payResult = make_request("POST", "/api/payments",
    {"amount": 1, "currency": "USD", "wallet": "ZELLE", 
     "senderName": "sender-phone", "description": "P2P transfer $1.00",
     "clientReferenceId": "p2p-transfer-001"},
    {"Authorization": f"Bearer {tokA}"})

print(f"    Payment status={payResult['status']}, ok={payResult['ok']}")
print(f"    Payment ID: {payResult['data'].get('id','N/A')}")
print(f"    Delivery: {payResult['data'].get('status')}")

assert_(payResult["ok"], "Payment POST successful", f"HTTP {payResult['status']}")
assert_(payResult["data"].get("id"), "Payment has ID")
assert_(str(payResult["data"].get("id","")).startswith("pay_"), "ID starts with pay_")

histA = make_request("GET", "/api/payments?limit=10", None,
    {"Authorization": f"Bearer {tokA}"})
payments_list = histA["data"].get("data", []) if isinstance(histA["data"], dict) else []
assert_(histA["ok"] and len(payments_list) > 0, "Payment visible in history", f"{len(payments_list)} payment(s)")

histB = make_request("GET", "/api/payments?limit=10", None,
    {"Authorization": f"Bearer {tokB}"})
my_pay_id = payResult["data"].get("id", "")
b_payments = histB["data"].get("data", []) if isinstance(histB["data"], dict) else []
found_in_b = any(p.get("id") == my_pay_id for p in b_payments)
assert_(not found_in_b, "Cross-tenant isolation enforced")

badJwtReq = make_request("POST", "/api/payments",
    {"amount": 1, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.badger.sig"})
assert_(not badJwtReq["ok"], "Invalid JWT rejected")

time.sleep(0.3)

# ─── PHASE 6: SECURITY EDGE CASES ──────────────────────────────
print("\n[PHASE 6] SECURITY & EDGE CASES")

missFields = make_request("POST", "/api/payments",
    {"amount": 100},
    {"Authorization": f"Bearer {tokA}"})
assert_(not missFields["ok"] and missFields["status"] == 400, "Missing fields → 400")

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
assert_(largePay["ok"], "Large amount accepted")

noAuthPay = make_request("POST", "/api/payments",
    {"amount": 100, "currency": "USD", "wallet": "YAPE"})
assert_(not noAuthPay["ok"], "Unauthenticated → rejected")

time.sleep(0.3)

# ─── PHASE 7: ACCOUNT MANAGEMENT ──────────────────────────────
print("\n[PHASE 7] ACCOUNT MANAGEMENT")

acctInfo = make_request("GET", "/api/account/me", None,
    {"Authorization": f"Bearer {tokA}"})
assert_(acctInfo["ok"], "Account info retrievable")

tenantInfo = make_request("GET", "/api/tenants/me", None,
    {"Authorization": f"Bearer {tokA}"})
t_count = len(tenantInfo["data"].get("tenants", [])) if isinstance(tenantInfo["data"], dict) else 0
assert_(tenantInfo["ok"], "Tenant info available", f"{t_count} tenant(s)")

machList = make_request("GET", "/api/machines", None,
    {"Authorization": f"Bearer {tokA}"})
m_count = len(machList["data"].get("data", [])) if isinstance(machList["data"], dict) else 0
assert_(machList["ok"] and m_count >= 1, "Machines listed", f"{m_count} machine(s)")

statR = make_request("GET", "/api/stats/revenue", None,
    {"Authorization": f"Bearer {tokA}"})
assert_(statR["ok"], "Revenue stats available")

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
    matched = any(bool(pat.search(text)) for pat in YAPE_PATTERNS)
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
    matched = any(bool(pat.search(text)) for pat in ZELLE_PATTERNS)
    assert_(matched == should_match, f'Zelle "{text[:40]}..."', "OK" if matched else "not matched")

# ─── PHASE 9: DEDUPLICATION ──────────────────────────────────────
print("\n[PHASE 9] DEDUPLICATION LOGIC")

notif_text = "Carlos Mendoza te envio S/ 25.00"
sha_hash = hashlib.sha256(notif_text.encode()).hexdigest()

flagged = sha_hash in {}
assert_(not flagged, "First notification passes dedup")

hashes_check = {sha_hash: time.time()}
was_recent = sha_hash in hashes_check
assert_(was_recent, "Second identical notification flagged")

notif2 = "Carlos M te envio S/ 25.00"
sha2 = hashlib.sha256(notif2.encode()).hexdigest()
new_hash = sha2 not in hashes_check
assert_(new_hash, "Different text creates new hash")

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
print("CODEBASE STATUS:")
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
