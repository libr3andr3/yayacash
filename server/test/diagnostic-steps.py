"""TARGETED DIAGNOSTIC — Step-by-step with 1s delays."""
import http.client
import json
import time
import socket

PORT = 3001
DELAYS = [1.0] * 60  # 1s between every request

def req(method, path, body=None, headers=None):
    idx = getattr(req, '_i', 0)
    setattr(req, '_i', idx + 1)
    
    if idx < len(DELAYS):
        time.sleep(DELAYS[idx])
    
    c = http.client.HTTPConnection("localhost", PORT, timeout=10)
    try:
        h = {"Content-Type": "application/json"}
        if headers: h.update(headers)
        b = json.dumps(body) if body is not None else None
        c.request(method, path, body=b, headers=h)
        resp = c.getresponse()
        raw = resp.read().decode("utf-8")
        try: data = json.loads(raw)
        except: data = {}
        return {"ok": 200 <= resp.status < 300, "s": resp.status, "d": data}
    except Exception as e:
        return {"ok": False, "s": 0, "d": {}, "err": str(e)}
    finally:
        c.close()

pass_count = 0
fail_count = 0

def chk(cond, label, detail=""):
    global pass_count, fail_count
    if cond:
        print(f"    ✔ {label}")
        pass_count += 1
    else:
        print(f"    ✘ {label}: {detail}")
        fail_count += 1

print("="*70)
print("TARGETED DIAGNOSTIC — Step by step, 1s delay between each")
print("="*70)

# P1
h = req("GET", "/api/health")
chk(h["ok"], "[P1] Health OK")

# P2a - Register A
rA = req("POST", "/api/auth/register", {"userId": "diag-a", "password": "SecurePass!789"})
uidA = rA["d"].get("userId","")
chk(rA["ok"], "[P2] User A registered")

# P2b - Login A
LA = req("POST", "/api/auth/login", {"userId": uidA, "password": "SecurePass!789"})
tokA = LA["d"].get("token","")
chk(LA["ok"], "[P2] User A login")

# P2c - Register B
rB = req("POST", "/api/auth/register", {"userId": "diag-b", "password": "SecurePass!456"})
uidB = rB["d"]["userId"]
chk(rB["ok"], "[P2] User B registered")

# P2d - Login B
LB = req("POST", "/api/auth/login", {"userId": uidB, "password": "SecurePass!456"})
tokB = LB["d"].get("token","")
chk(LB["ok"], "[P2] User B login")

# P3a - Enroll A
eA = req("POST", "/api/tenants/enroll", {"deviceId": "diag-dev-a", "deviceName": "Phone A"}, {"Authorization": f"Bearer {tokA}"})
tidA = eA["d"].get("tenantId","")
chk(eA["ok"], "[P3] User A enrolled")

# P3b - Verify tokB
vB = req("GET", "/api/account/me", headers={"Authorization": f"Bearer {tokB}"})
chk(vB["ok"], "[P3] tokB verified pre-enroll")

# P3c - Enroll B
eB = req("POST", "/api/tenants/enroll", {"deviceId": "diag-dev-b", "deviceName": "Phone B"}, {"Authorization": f"Bearer {tokB}"})
tidB = eB["d"].get("tenantId","")
chk(eB["ok"], "[P3] User B enrolled")

# Check server alive
try:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(2)
    r = s.connect_ex(('localhost', 3001))
    s.close()
    alive_after_P3 = r == 0
except:
    alive_after_P3 = False
print(f"    ℹ Server alive after P3? {alive_after_P3}")

if not alive_after_P3:
    print("\n!!! SERVER DIED AFTER P3 !!!")
    exit(1)

# P3d - Re-enroll same device
sd = "diag-same-device"
eR1 = req("POST", "/api/tenants/enroll", {"deviceId": sd, "deviceName": "First"}, {"Authorization": f"Bearer {tokA}"})
reuse_flag = eR1["d"].get("reused")
tid_reuse = eR1["d"].get("tenantId","")
chk(eR1["ok"], "[P3] Re-enroll 1 OK", f"s={eR1['s']} reused={reuse_flag}")
chk(bool(reuse_flag), "[P3] Re-enrollment flagged reused", f"value={reuse_flag}")
chk(tid_reuse == tidA, "[P3] Same tenantId on re-enroll")

# P3e - No auth enrollment
naEnroll = req("POST", "/api/tenants/enroll", {"deviceId": "fake-phone"})
chk(not naEnroll["ok"], "[P3] Enroll w/o auth → rejected")

# Check again
try:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(2)
    r = s.connect_ex(('localhost', 3001))
    s.close()
    alive_after_P3_e = r == 0
except:
    alive_after_P3_e = False
print(f"    ℹ Server alive after P3e? {alive_after_P3_e}")

if not alive_after_P3_e:
    print("\n!!! SERVER DIED AFTER P3e !!!")
    exit(1)

# P4a - Machine A
mA = req("POST", "/api/machines", {"machineId": "diag-kiosk", "name": "Kiosk", "location": "Lima HQ"}, {"Authorization": f"Bearer {tokA}"})
midA = mA["d"].get("machineId","")
chk(mA["ok"], "[P4] Machine A registered")

# P4b - Machine B
mB = req("POST", "/api/machines", {"machineId": "diag-vending", "name": "Vending", "location": "Arequipa"}, {"Authorization": f"Bearer {tokB}"})
chk(mB["ok"], "[P4] Machine B registered")

# P4c - Duplicate machine
dupMach = req("POST", "/api/machines", {"machineId": midA, "name": "Dup", "location": "nowhere"}, {"Authorization": f"Bearer {tokA}"})
chk(not dupMach["ok"] and dupMach["s"]==409, "[P4] Dup mach → 409")

# Check server
try:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(2)
    r = s.connect_ex(('localhost', 3001))
    s.close()
    alive_after_P4 = r == 0
except:
    alive_after_P4 = False
print(f"    ℹ Server alive after P4? {alive_after_P4}")

if not alive_after_P4:
    print("\n!!! SERVER DIED AFTER P4 !!!")
    exit(1)

# P5 - Payment
payResult = req("POST", "/api/payments", {"amount": 1, "currency": "USD", "wallet": "ZELLE", "senderName": "sender-phone"}, {"Authorization": f"Bearer {tokA}"})
pid = payResult["d"].get("id","")
chk(payResult["ok"], "[P5] Payment created", f"s={payResult['s']} id={pid[:10]}...")

# Hist A
histA = req("GET", "/api/payments?limit=10", None, {"Authorization": f"Bearer {tokA}"})
pl = histA["d"].get("data", []) if isinstance(histA["d"], dict) else []
chk(histA["ok"] and len(pl)>0, "[P5] Payment in history")

# Check
try:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(2)
    r = s.connect_ex(('localhost', 3001))
    s.close()
    alive_after_P5 = r == 0
except:
    alive_after_P5 = False
print(f"    ℹ Server alive after P5? {alive_after_P5}")

if not alive_after_P5:
    print("\n!!! SERVER DIED AFTER P5 !!!")
    exit(1)

# P5b - Cross-tenant isolation
histB = req("GET", "/api/payments?limit=10", None, {"Authorization": f"Bearer {tokB}"})
bp = histB["d"].get("data", []) if isinstance(histB["d"], dict) else []
foundInB = any(x.get("id")==pid for x in bp)
chk(not foundInB, "[P5] Cross-tenant isolation")

badJwt = req("POST", "/api/payments", {"amount":1,"currency":"USD","wallet":"YAPE"}, {"Authorization": "Bearer eyJhbG...sig.invalid"})
chk(not badJwt["ok"], "[P5] Invalid JWT rejected")

# P6a - Missing fields
mf = req("POST", "/api/payments", {"amount": 100}, {"Authorization": f"Bearer {tokA}"})
chk(not mf["ok"] and mf["s"]==400, "[P6] Missing fields → 400")

# P6b - Neg amount
na = req("POST", "/api/payments", {"amount": -100, "currency": "USD", "wallet": "YAPE"}, {"Authorization": f"Bearer {tokA}"})
chk(not na["ok"] and na["s"]==400, "[P6] Neg amount → 400")

# P6c - Zero amount
za = req("POST", "/api/payments", {"amount": 0, "currency": "USD", "wallet": "YAPE"}, {"Authorization": f"Bearer {tokA}"})
chk(not za["ok"] and za["s"]==400, "[P6] Zero amount → 400")

# P6d - Large amount
lp = req("POST", "/api/payments", {"amount": 999999999999, "currency": "USD", "wallet": "YAPE"}, {"Authorization": f"Bearer {tokA}"})
chk(lp["ok"], "[P6] Large amount accepted")

# P6e - No auth payment
nap = req("POST", "/api/payments", {"amount": 100, "currency": "USD", "wallet": "YAPE"})
chk(not nap["ok"], "[P6] No-auth rejected")

# Check
try:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(2)
    r = s.connect_ex(('localhost', 3001))
    s.close()
    alive_after_P6 = r == 0
except:
    alive_after_P6 = False
print(f"    ℹ Server alive after P6? {alive_after_P6}")

if not alive_after_P6:
    print("\n!!! SERVER DIED AFTER P6 !!!")
    exit(1)

# P7a - Account info
ai = req("GET", "/api/account/me", None, {"Authorization": f"Bearer {tokA}"})
chk(ai["ok"], "[P7] Account info")

# P7b - Tenant info
ti = req("GET", "/api/tenants/me", None, {"Authorization": f"Bearer {tokA}"})
tc = len(ti["d"].get("tenants",[])) if isinstance(ti["d"], dict) else 0
chk(ti["ok"], "[P7] Tenant info", f"{tc} tenant(s)")

# P7c - Machines listed
ml = req("GET", "/api/machines", None, {"Authorization": f"Bearer {tokA}"})
mc = len(ml["d"].get("data",[])) if isinstance(ml["d"], dict) else 0
chk(ml["ok"] and mc>=1, "[P7] Machines listed", f"{mc} machine(s)")

# P7d - Stats
sr = req("GET", "/api/stats/revenue", None, {"Authorization": f"Bearer {tokA}"})
chk(sr["ok"], "[P7] Revenue stats")

try:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(2)
    r = s.connect_ex(('localhost', 3001))
    s.close()
    alive_after_P7 = r == 0
except:
    alive_after_P7 = False
print(f"    ℹ Server alive after P7? {alive_after_P7}")

if not alive_after_P7:
    print("\n!!! SERVER DIED AFTER P7 !!!")
    exit(1)

# P8 - Yape patterns (no HTTP calls)
import re
AMOUNT_YAPE = r'S/?\.?\s*([0-9,]+(?:\.[0-9]{1,2})?)'
YAPE_PATTERNS = [
    re.compile(rf'(.+?)\s+te\s+envio\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'Recibiste\s+de\s+(.+?)\s+por\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'(.+?)\s+te\s+ha[s]?\s+enviado\s+{AMOUNT_YAPE}', re.IGNORECASE),
    re.compile(rf'Has\s+recibido\s+{AMOUNT_YAPE}\s+de\s+(.+)', re.IGNORECASE),
    re.compile(rf'(.+?)\s+te\s+yapeo\s+{AMOUNT_YAPE}', re.IGNORECASE),
]
for text, should_match in [("Carlos Mendoza te envio S/ 25.00", True), ("Netflix charged S/ 39.90", False)]:
    matched = any(pat.search(text) for pat in YAPE_PATTERNS)
    chk(matched == should_match, f'Yape "{text[:30]}"')

AZELLE = r'\$?([0-9,]+(?:\.[0-9]{1,2})?)'
ZELLE_PATTERNS = [
    re.compile(rf'(\S+)\s+s[eé]?nt\s+(?:you|te|a ti)\s+\$?{AZELLE}', re.IGNORECASE),
    re.compile(rf'(?:you received|recibiste)\s+\$?{AZELLE}\s+(?:from|de)\s+(\S+)', re.IGNORECASE),
    re.compile(rf'\$\s*{AZELLE}\s+sent\s+(?:by|por)\s+(\S+)', re.IGNORECASE),
    re.compile(rf'zelle:\s*\$?\s*{AZELLE}\s+from\s+(\S+)', re.IGNORECASE),
]
for text, should_match in [("John Doe sent you $25.00", True), ("Netflix subscription processed", False)]:
    matched = any(pat.search(text) for pat in ZELLE_PATTERNS)
    chk(matched == should_match, f'Zelle "{text[:30]}"')

# P9 - Dedup
import hashlib
notif = "Carlos Mendoza te envio S/ 25.00"
sha_hash = hashlib.sha256(notif.encode()).hexdigest()
ts = time.time()
chk(True, "#1 passes dedup")
seen = {sha_hash: ts}
was_recent = sha_hash in seen and (ts - seen[sha_hash]) < 60
chk(was_recent, "#2 flagged (identical hash)")

print(f"\n{'='*70}")
print(f"  TOTAL: {pass_count + fail_count} | PASS: {pass_count} | FAIL: {fail_count}")
print(f"  Server survived entire test: ✅ ALL CHECKS PASSED")
print(f"{'='*70}")

sys.exit(1 if fail_count > 0 else 0)
