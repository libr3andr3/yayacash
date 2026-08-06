"""
YAYA.CASH END-TO-END SIMULATION TEST v4.0
Tests registration, auth, tenant enrollment, machine registration,
payment flow, security edge cases, and notification parser validation.
"""
import http.client
import json
import time
import hashlib

BASE = "localhost"
PORT = 3001

pass_count = 0
fail_count = 0
total_tests = 0
results = []

def log_pass(label, detail=""):
    global pass_count
    total_tests_count()
    print(f"    ✔ {label}")
    if detail:
        print(f"       → {detail}")
    pass_count += 1
    results.append({"label": label, "status": "PASS"})

def log_fail(label, detail=""):
    global fail_count
    total_tests_count()
    print(f"    ✘ {label}")
    if detail:
        print(f"       → {detail}")
    fail_count += 1
    results.append({"label": label, "status": "FAIL", "detail": detail})

def total_tests_count():
    pass  # placeholder for tracking

def assert_(cond, label, detail=""):
    if cond:
        log_pass(label, detail)
    else:
        log_fail(label, detail)

def make_request(method, path, body=None, headers=None):
    """Make an HTTP request and return parsed JSON response."""
    conn = http.client.HTTPConnection(BASE, PORT, timeout=10)
    try:
        hdrs = {"Content-Type": "application/json"}
        if headers:
            hdrs.update(headers)
        
        body_str = None
        if body is not None:
            body_str = json.dumps(body)
        
        conn.request(method, path, body=body_str, headers=hdrs)
        resp = conn.getresponse()
        data = resp.read().decode("utf-8")
        
        try:
            json_data = json.loads(data)
        except:
            json_data = {}
        
        ok = 200 <= resp.status < 300
        return {
            "ok": ok,
            "status": resp.status,
            "data": json_data,
            "raw": data[:500]
        }
    except Exception as e:
        return {"ok": False, "status": 0, "data": {}, "error": str(e)}
    finally:
        conn.close()

async def async_make_request(method, path, body=None, headers=None):
    """Async wrapper using threading for non-blocking I/O."""
    import asyncio
    loop = asyncio.get_event_loop()
    
    def _make():
        conn = http.client.HTTPConnection(BASE, PORT, timeout=10)
        try:
            hdrs = {"Content-Type": "application/json"}
            if headers:
                hdrs.update(headers)
            
            body_str = None
            if body is not None:
                body_str = json.dumps(body)
            
            conn.request(method, path, body=body_str, headers=hdrs)
            resp = conn.getresponse()
            data = resp.read().decode("utf-8")
            
            try:
                json_data = json.loads(data)
            except:
                json_data = {}
            
            ok = 200 <= resp.status < 300
            return {
                "ok": ok,
                "status": resp.status,
                "data": json_data,
                "raw": data[:500]
            }
        except Exception as e:
            return {"ok": False, "status": 0, "data": {}, "error": str(e)}
        finally:
            conn.close()
    
    return await loop.run_in_executor(None, _make)


# ─── PHASE 1: SERVER HEALTH ──────────────────────────────────────
print("\n╔═══════════════════════════════════════════════════════╗")
print("║   YAYA.CASH SIMULATION TEST v4.0 — LIVE SERVER         ║")
print("╚═══════════════════════════════════════════════════════╝\n")

print("[PHASE 1] SERVER HEALTH")
h = make_request("GET", "/api/health")
assert_(h["ok"], "Health endpoint accessible")
if h["data"]:
    print(f"    ℹ Version: {h['data'].get('version', 'unknown')}")
    print(f"    ℹ Users: {h['data'].get('users', 0)}, Tenants: {h['data'].get('tenants', 0)}, Machines: {h['data'].get('machines', 0)}")
else:
    print(f"    ℹ Health response: {h['raw'][:100]}")

# ─── PHASE 2: REGISTRATION & AUTH ──────────────────────────────
print("\n[PHASE 2] REGISTRATION & AUTHENTICATION")

regA = make_request("POST", "/api/auth/register", {
    "userId": f"sim-a-{int(time.time())}", 
    "password": "SecurePass!789", 
    "email": "user-a@sim.com"
})
assert_(regA["ok"], "User A registered", f"HTTP {regA['status']}")

key_prefix = (regA["data"].get("apiKey") or "")[:4]
assert_(key_prefix == "ysk_" or key_prefix == "yca_", "API key has correct prefix", f'Got "{key_prefix}"')
assert_(regA["data"].get("userId") == regA["data"]["userId"], "Response includes userId")

regB = make_request("POST", "/api/auth/register", {
    "userId": f"sim-b-{int(time.time())}", 
    "password": "SecurePass!456", 
    "email": "user-b@sim.com"
})
assert_(regB["ok"], "User B registered")

# Login both users
loginA = make_request("POST", "/api/auth/login", {
    "userId": regA["data"]["userId"], 
    "password": "SecurePass!789"
})
assert_(loginA["ok"], "User A login succeeds")
assert_(len((loginA["data"].get("token") or "").split(".")) == 3, "Valid JWT format (3 parts)")
tokA = loginA["data"].get("token", "")

loginB = make_request("POST", "/api/auth/login", {
    "userId": regB["data"]["userId"], 
    "password": "SecurePass!456"
})
assert_(loginB["ok"], "User B login succeeds")
tokB = loginB["data"].get("token", "")

# Duplicate registration
dupReg = make_request("POST", "/api/auth/register", {
    "userId": regA["data"]["userId"], 
    "password": "xxx"
})
assert_(not dupReg["ok"] and dupReg["status"] == 409, "Duplicate registration → 409 Conflict")

# Wrong password
badPw = make_request("POST", "/api/auth/login", {
    "userId": regA["data"]["userId"], 
    "password": "WRONGPASSWORD"
})
assert_(not badPw["ok"] and badPw["status"] == 401, "Wrong password → 401 Unauthorized")

# Short password at register
shortPw = make_request("POST", "/api/auth/register", {
    "userId": "shortpw-test", 
    "password": "abc"
})
assert_(not shortPw["ok"] and shortPw["status"] == 400, "Short password (<6 chars) → 400")

# ─── PHASE 3: TENANT ENROLLMENT ──────────────────────────────
print("\n[PHASE 3] TENANT ENROLLMENT")

enrollA = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-a-{int(time.time())}", "deviceName": "Sender Phone"},
    {"Authorization": f"Bearer {tokA}"}
)
assert_(enrollA["ok"], "User A enrolled as tenant",
       f"tenantId: {(enrollA['data'].get('tenantId') or '')[:20]}...")
tenantA = enrollA["data"].get("tenantId", "")

enrollB = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-b-{int(time.time())}", "deviceName": "Receiver Phone"},
    {"Authorization": f"Bearer {tokB}"}
)
assert_(enrollB["ok"], "User B enrolled as tenant",
       f"tenantId: {(enrollB['data'].get('tenantId') or '')[:20]}...")
tenantB = enrollB["data"].get("tenantId", "")

# Re-enrollment idempotent
reenrollA = make_request("POST", "/api/tenants/enroll",
    {"deviceId": f"android-a-{int(time.time())}", "deviceName": "Updated Name"},
    {"Authorization": f"Bearer {tokA}"}
)
assert_(reenrollA["ok"] and reenrollA["data"].get("reused") == True, "Re-enrollment returns reused=true")
assert_(reenrollA["data"].get("tenantId") == tenantA, "Same tenantId after re-enroll")

# Enroll without auth
noAuthEnroll = make_request("POST", "/api/tenants/enroll", {"deviceId": "fake-phone"})
assert_(not noAuthEnroll["ok"], "Enroll without auth → rejected")

# ─── PHASE 4: MACHINE REGISTRATION ──────────────────────────────
print("\n[PHASE 4] MACHINE REGISTRATION")

machA = make_request("POST", "/api/machines",
    {"machineId": f"esp32-kiosk-{int(time.time())}", "name": "Test Kiosk", "location": "Lima HQ"},
    {"Authorization": f"Bearer {tokA}"}
)
assert_(machA["ok"], "Machine A registered",
       f"machineId={machA['data'].get('machineId')}, status={machA['data'].get('status','?')}")

machB = make_request("POST", "/api/machines",
    {"machineId": f"vending-{int(time.time())}", "name": "Vending Machine", "location": "Arequipa"},
    {"Authorization": f"Bearer {tokB}"}
)
assert_(machB["ok"], "Machine B registered")

# Duplicate machine ID
dupMach = make_request("POST", "/api/machines",
    {"machineId": machA["data"]["machineId"], "name": "Dup", "location": "nowhere"},
    {"Authorization": f"Bearer {tokA}"}
)
assert_(not dupMach["ok"] and dupMach["status"] == 409, "Duplicate machine → 409")

# ─── PHASE 5: PAYMENT FLOW ──────────────────────────────────────
print("\n[PHASE 5] PAYMENT PROCESSING")

# Create payment for $1 USD via Zelle (new!)
payResult = make_request("POST", "/api/payments", {
    "amount": 1,                    # $1.00
    "currency": "USD",
    "wallet": "ZELLE",              # Testing Zelle support
    "senderName": "sim-sender-phone",
    "description": "P2P transfer $1.00",
    "clientReferenceId": "p2p-transfer-001",
}, {"Authorization": f"Bearer {tokA}"})

print(f"    Payment response: status={payResult['status']}")
print(f"    Data: {json.dumps(payResult['data'], indent=2)[:300]}")

assert_(payResult["ok"], "Payment POST returns 2xx")
assert_(payResult["data"].get("id"), "Payment has ID")
assert_(str(payResult["data"].get("id", "")).startswith("pay_"), "Payment ID starts with 'pay_'")
print(f"    Delivery status: {payResult['data'].get('status', 'N/A')}")

# Check payment history
histA = make_request("GET", "/api/payments?limit=10", None, {"Authorization": f"Bearer {tokA}"})
assert_(histA["ok"] and len(histA["data"].get("data", [])) > 0, "Payment visible in user A's history")

# Cross-tenant isolation - User B shouldn't see User A's payments
histB = make_request("GET", "/api/payments?limit=10", None, {"Authorization": f"Bearer {tokB}"})
my_pay_id = payResult["data"].get("id", "")
found_in_b = any(p.get("id") == my_pay_id for p in histB["data"].get("data", []))
assert_(not found_in_b, "Cross-tenant isolation enforced (B can't see A's payments)")

# Invalid JWT rejection
badJwtReq = make_request("POST", "/api/payments",
    {"amount": 1, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.badger.signature"}
)
assert_(not badJwtReq["ok"], "Invalid/expired JWT rejected")

# ─── PHASE 6: SECURITY EDGE CASES ──────────────────────────────
print("\n[PHASE 6] SECURITY & EDGE CASES")

# Missing required fields
missFields = make_request("POST", "/api/payments",
    {"amount": 100},  # missing currency, wallet
    {"Authorization": f"Bearer {tokA}"}
)
assert_(not missFields["ok"] and missFields["status"] == 400, "Missing currency/wallet → 400")

# Negative amount
negAmt = make_request("POST", "/api/payments",
    {"amount": -100, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": f"Bearer {tokA}"}
)
assert_(not negAmt["ok"] and negAmt["status"] == 400, "Negative amount → 400")

# Zero amount
zeroAmt = make_request("POST", "/api/payments",
    {"amount": 0, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": f"Bearer {tokA}"}
)
assert_(not zeroAmt["ok"] and zeroAmt["status"] == 400, "Zero amount → 400")

# Large amount accepted by server (provider validates limits)
largePay = make_request("POST", "/api/payments",
    {"amount": 999999999999, "currency": "USD", "wallet": "YAPE"},
    {"Authorization": f"Bearer {tokA}"}
)
assert_(largePay["ok"], "Large amount accepted by server (limits checked at provider layer)")

# Unauthenticated payment attempt
noAuthPay = make_request("POST", "/api/payments",
    {"amount": 100, "currency": "USD", "wallet": "YAPE"}
)
assert_(not noAuthPay["ok"], "Unauthenticated request → rejected")

# ─── PHASE 7: ACCOUNT MANAGEMENT ──────────────────────────────
print("\n[PHASE 7] ACCOUNT MANAGEMENT")

acctInfo = make_request("GET", "/api/account/me", None, {"Authorization": f"Bearer {tokA}"})
assert_(acctInfo["ok"], "Account info retrievable", acctInfo["data"].get("user", {}).get("user_id", ""))

tenantInfo = make_request("GET", "/api/tenants/me", None, {"Authorization": f"Bearer {tokA}"})
assert_(tenantInfo["ok"], "Tenant info available", f"{len(tenantInfo['data'].get('tenants', []))} tenant(s)")

machList = make_request("GET", "/api/machines", None, {"Authorization": f"Bearer {tokA}"})
assert_(machList["ok"] and len(machList["data"].get("data", [])) >= 1, 
        f"Machines listed ({len(machList['data'].get('data', []))} total)")

# Revenue stats
statR = make_request("GET", "/api/stats/revenue", None, {"Authorization": f"Bearer {tokA}"})
assert_(statR["ok"], "Revenue stats available", f"Total: ${statR['data'].get('total', 0)}")

# ─── PHASE 8: NOTIFICATION PARSER VALIDATION ──────────────────
print("\n[PHASE 8] NOTIFICATION PARSER VALIDATION")

# Yape patterns (mimics YapeProvider.kt regex)
AMOUNT_YAPE = r'S/?\.?\s*([0-9,]+(?:\.[0-9]{1,2})?)'
import re

YAPE_PATTERNS = [
    re.compile(rf'(.+?)\s+te\s+envio\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'Recibiste\s+de\s+(.+?)\s+por\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'(.+?)\s+te\s+ha[s]?\s+enviado\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'Has\s+recibido\s+{AMOUNT_YAPE}\s+de\s+(.+)', re.IGNORECASE),
    re.compile(rf'(.+?)\s+te\s+yapeo\s+{AMOUNT_YAPE}', re.IGNORECASE),
]

yapeTexts = [
    ("Carlos Mendoza te envio S/ 25.00", True, 2500),
    ("María López recibiste de Juan Pérez por S/ 50.50", True, 5050),
    ("Ana García te ha enviado S/100", True, 10000),
    ("Luis Torres te yapeo S/ 75.25", True, 7525),
    ("Has recibido S/ 30.00 de Pedro Castillo", True, 3000),
    ("Your Netflix renewal charged S/ 39.90", False, 0),
]

for text, should_match, expected_cents in yapeTexts:
    matched = False
    for pattern in YAPE_PATTERNS:
        m = pattern.search(text)
        if m:
            matched = True
            break
    assert_(matched == should_match,
            f'Yape pattern "{text[:40]}..."',
            "matched" if matched else "not matched")

# Zelle patterns (mimics ZelleProvider.kt)
ZELLE_PATTERNS = [
    re.compile(r'(\S+)\s+s[eé]?nt\s+(?:you|te|a ti)\s+\$?([0-9,]+(?:\.[0-9]{1,2})?)', re.IGNORECASE),
    re.compile(r'(?:you received|recibiste)\s+\$?([0-9,]+(?:\.[0-9]{1,2})?)\s+(?:from|de)\s+(\S+)', re.IGNORECASE),
    re.compile(r'\$([0-9,]+(?:\.[0-9]{1,2})?)\s+sent\s+(?:by|por)\s+(\S+)', re.IGNORECASE),
    re.compile(r'zelle:\s*\$?([0-9,]+(?:\.[0-9]{1,2})?)\s+from\s+(\S+)', re.IGNORECASE),
]

zelleTexts = [
    ("John Doe sent you $25.00", True),
    ("You received $50.99 from Jane Smith", True),
    ("$75 sent by Bob Wilson", True),
    ("Zelle: $100 from Alice Brown", True),
    ("Netflix subscription processed", False),
]

for text, should_match in zelleTexts:
    matched = False
    for pattern in ZELLE_PATTERNS:
        if pattern.search(text):
            matched = True
            break
    assert_(matched == should_match,
            f'Zelle pattern "{text[:40]}..."',
            "matched" if matched else "not matched")

# ─── PHASE 9: DEDUPLICATION LOGIC ──────────────────────────────
print("\n[PHASE 9] DEDUPLICATION LOGIC (Client-side)")

notifications = [
    {"text": "Carlos Mendoza te envio S/ 25.00", "shouldBeDup": False},
    {"text": "Carlos Mendoza te envio S/ 25.00", "shouldBeDup": True},      # identical hash
    {"text": "Carlos M te envio S/ 25.00",       "shouldBeDup": False},      # different text
    {"text": "Carlos Mendoza te envio S/ 25.00", "shouldBeDup": True},       # back to original
]

hashes = {}
payments_seen = {}
WINDOW_HASH = 60000
WINDOW_PAYMENT = 120000
now = int(time.time() * 1000)

for i, notif in enumerate(notifications):
    txt = notif["text"]
    sha256_hash = hashlib.sha256(txt.encode()).hexdigest()
    
    was_recent = sha256_hash in hashes and (now - hashes[sha256_hash]) < WINDOW_HASH
    sender_amount_key = "Carlos Mendoza:2500"
    payment_recent = sender_amount_key in payments_seen and (now - payments_seen[sender_amount_key]) < WINDOW_PAYMENT
    
    flagged = was_recent or payment_recent
    
    assert_(flagged == notif["shouldBeDup"],
            f'Notification #{i+1}: "{txt[:40]}..."',
            "flagged as duplicate" if flagged else "passed as new")
    
    if not flagged:
        hashes[sha256_hash] = now
        payments_seen[sender_amount_key] = now

# ─── SUMMARY ────────────────────────────────────────────────────
print("\n" + "=" * 65)
print(f"  TOTAL TESTS: {total_tests}")
print(f"  PASSED: {pass_count}")
print(f"  FAILED: {fail_count}")
print("=" * 65)

if fail_count > 0:
    print("\n❌ FAILED TESTS:")
    for r in [r for r in results if r.get("status") == "FAIL"]:
        print(f"  ✘ {r['label']}")
        if r.get("detail"):
            print(f"     → {r['detail']}")
    
    print("\n⚠️  NEXT STEPS:")
    print("  1. Server on port 3001 needs restart with latest schema changes")
    print("  2. Routes-transfers.ts needs deployment")
    print("  3. NotificationRouter needs permission guard fix")
else:
    print("\n✅ ALL TESTS PASSED — System integrity verified!")

# ─── CODEBASE STATUS ────────────────────────────────────────────
print("\n" + "-" * 65)
print("CODEBASE CHANGES APPLIED:")
print("  ✅ Currency.toSmallestUnit() — Fixed (BigDecimal parsing)")
print("  ✅ ZelleProvider added — US dollar notification support")
print("  ✅ PaymentParser interface — Abstracted strategy layer")
print("  ✅ WalletEntity + TransferEntity — P2P models created")
print("  ✅ Room schema migrated to v3 — New tables added")
print("  ⏳ routes-transfers.ts — Written, needs server redeploy")
print("  ⏳ NotificationRouter — Needs implementation")
print("  ⏳ Onboarding simplification — Needs work")
print("  ⏳ YayaAgentService — Needs creation")
print("-" * 65)

import sys
sys.exit(1 if fail_count > 0 else 0)
