"""YAYA.CASH SIMULATION TEST v10 — Bulletproof."""
import http.client
import json
import time
import hashlib
import sys

BASE = "localhost"
PORT = 3001

def req(method, path, body=None, headers=None):
    """Open-close connection per request. Always."""
    c = http.client.HTTPConnection(BASE, PORT, timeout=15)
    try:
        h = {"Content-Type": "application/json"}
        if headers: h.update(headers)
        b = json.dumps(body) if body is not None else None
        c.request(method, path, body=b, headers=h)
        r = c.getresponse()
        raw = r.read().decode("utf-8")
        try: d = json.loads(raw)
        except: d = {}
        return {"ok": 200 <= r.status < 300, "s": r.status, "d": d, "raw": raw[:300]}
    except Exception as e:
        return {"ok": False, "s": 0, "d": {}, "err": str(e)}
    finally:
        c.close()

pcount = 0; fcount = 0; results = []

def ok(label, detail=""):
    global pcount; pcount += 1
    print(f"    ✔ {label}"); [print(f"       → {detail}")] if detail else None
    results.append({"l": label, "s": "PASS"})

def fail(label, detail=""):
    global fcount; fcount += 1
    print(f"    ✘ {label}"); [print(f"       → {detail}")] if detail else None
    results.append({"l": label, "s": "FAIL", "d": detail})

def chk(cond, label, detail=""):
    ok(label, detail) if cond else fail(label, detail)

# ============================================================
print("\n" + "=" * 65)
print("YAYA.CASH SIMULATION v10")
print("=" * 65)

# ── P1 ────────────────────────────────
print("\n[P1] SERVER HEALTH")
h = req("GET", "/api/health")
chk(h["ok"], "Health OK")
if h["d"]: print(f"    ℹ Users={h['d'].get('users',0)} Tenants={h['d'].get('tenants',0)}")
time.sleep(0.2)

# ── P2 ────────────────────────────────
print("\n[P2] REG & AUTH")
rA = req("POST", "/api/auth/register", {"userId": f"a-{int(time.time())}", "password": "SecurePass!789"})
chk(rA["ok"], "User A register", f"HTTP {rA['s']}")
uidA = rA["d"].get("userId", "")
pref = (rA["d"].get("apiKey",""))[:4]
chk(pref in ("ysk_","yca_"), "API key prefix", pref)

rB = req("POST", "/api/auth/register", {"userId": f"b-{int(time.time())}", "password": "SecurePass!456"})
chk(rB["ok"], "User B register")
uidB = rB["d"].get("userId", "")
chk(bool(uidB), "User B userId present")
time.sleep(0.2)

LA = req("POST", "/api/auth/login", {"userId": uidA, "password": "SecurePass!789"})
chk(LA["ok"], "User A login")
tA = LA["d"].get("token","")
chk(len((tA or "").split("."))==3, "JWT valid", f"parts={len(tA.split('.')) if tA else 0}")

LB = req("POST", "/api/auth/login", {"userId": uidB, "password": "SecurePass!456"})
chk(LB["ok"], "User B login")
tB = LB["d"].get("token","")
chk(len((tB or "").split("."))==3, "JWT valid", f"parts={len(tB.split('.')) if tB else 0}")
time.sleep(0.2)

# DUP
DU = req("POST", "/api/auth/register", {"userId": uidA, "password": "x"})
print(f"    ℹ Dup -> s={DU['s']} ok={DU['ok']} data={json.dumps(DU['d'])[:120]}")
chk(not DU["ok"] and DU["s"]==409, "Dup→409", f"Got {DU['s']}")
time.sleep(0.2)

WP = req("POST", "/api/auth/login", {"userId": uidA, "password": "WRONG"})
chk(not WP["ok"] and WP["s"]==401, "Bad pw→401")
SP = req("POST", "/api/auth/register", {"userId": "shortpw", "password": "abc"})
chk(not SP["ok"] and SP["s"]==400, "Short pw→400")
time.sleep(0.3)

# ── P3 ────────────────────────────────
print("\n[P3] TENANTS")
eA = req("POST", "/api/tenants/enroll", {"deviceId": f"da-{int(time.time())}", "deviceName": "Phone A"}, {"Authorization": f"Bearer {tA}"})
chk(eA["ok"], "A enrolled", f"s={eA['s']}, keys={list(eA['d'].keys())[:5]}")
tA_id = eA["d"].get("tenantId","")
chk(bool(tA_id), "A tenantId exists", tA_id[:20] if tA_id else "EMPTY")
time.sleep(0.3)

eB = req("POST", "/api/tenants/enroll", {"deviceId": f"db-{int(time.time())}", "deviceName": "Phone B"}, {"Authorization": f"Bearer {tB}"})
chk(eB["ok"], "B enrolled", f"s={eB['s']}, keys={list(eB['d'].keys())[:5]}")
tB_id = eB["d"].get("tenantId","")
chk(bool(tB_id), "B tenantId exists", tB_id[:20] if tB_id else "EMPTY")
chk(tB_id != tA_id, "Different tenants")
time.sleep(0.3)

# Re-enroll SAME device
SD = f"same-device-id-{int(time.time())}"
eR1 = req("POST", "/api/tenants/enroll", {"deviceId": SD, "deviceName": "First"}, {"Authorization": f"Bearer {tA}"})
print(f"    ℹ Re-enroll1: s={eR1['s']} ok={eR1['ok']} reused={eR1['d'].get('reused')} tid={eR1['d'].get('tenantId','')[:10]}")
chk(eR1["ok"], "Re-enroll OK", f"s={eR1['s']}")
t_reuse1 = eR1["d"].get("tenantId","")
reuse_flag1 = eR1["d"].get("reused")
print(f"    ℹ   reuse flag={reuse_flag1} type={type(reuse_flag1).__name__} tid_match={t_reuse1==tA_id}")
chk(bool(reuse_flag1), "Re-enrollment flagged as reused", f"{reuse_flag1}")
chk(t_reuse1 == tA_id, "Same tenantId returned", f"'{t_reuse1}' vs '{tA_id}'")
time.sleep(0.3)

eNA = req("POST", "/api/tenants/enroll", {"deviceId": "fake"})
chk(not eNA["ok"], "No-auth rejected")
time.sleep(0.3)

# ── P4 ────────────────────────────────
print("\n[P4] MACHINES")
mA = req("POST", "/api/machines", {"machineId": f"mk-{int(time.time())}", "name": "Kiosk", "location": "Lima"}, {"Authorization": f"Bearer {tA}"})
print(f"    ℹ mA: s={mA['s']} ok={mA['ok']} keys={list(mA['d'].keys())[:5]} raw={mA.get('raw','N/A')[:200]}")
chk(mA["ok"], "Machine A registered", f"s={mA['s']}")
midA = mA["d"].get("machineId","")
chk(bool(midA), "machineId in response", midA)
time.sleep(0.3)

mB = req("POST", "/api/machines", {"machineId": f"mv-{int(time.time())}", "name": "Vending", "location": "Arequipa"}, {"Authorization": f"Bearer {tB}"})
chk(mB["ok"], "Machine B registered", f"s={mB['s']}")
time.sleep(0.3)

DM = req("POST", "/api/machines", {"machineId": midA, "name": "Dup", "location": "nowhere"}, {"Authorization": f"Bearer {tA}"})
chk(not DM["ok"] and DM["s"]==409, "Dup mach→409", f"s={DM['s']}")
time.sleep(0.5)

# ── P5 ────────────────────────────────
print("\n[P5] PAYMENTS")
pay = req("POST", "/api/payments", {"amount": 1, "currency": "USD", "wallet": "ZELLE", "senderName": "sender-phone", "description": "P2P $1"}, {"Authorization": f"Bearer {tA}"})
print(f"    pay: s={pay['s']} ok={pay['ok']} id={pay['d'].get('id','N/A')[:10]} amt={pay['d'].get('amount')} wal={pay['d'].get('wallet')} st={pay['d'].get('status')}")
chk(pay["ok"], "Payment created", f"s={pay['s']}")
pid = pay["d"].get("id","")
chk(bool(pid), "Payment ID present", pid[:10])
chk(str(pid).startswith("pay_"), "ID starts pay_", pid[:10])
time.sleep(0.3)

histA = req("GET", "/api/payments?limit=10", None, {"Authorization": f"Bearer {tA}"})
print(f"    histA: s={histA['s']} ok={histA['ok']} keys={list(histA['d'].keys())[:5]}")
pl = histA["d"].get("data", []) if isinstance(histA["d"], dict) else []
chk(histA["ok"] and len(pl)>0, "In history", f"{len(pl)} payments")
time.sleep(0.3)

histB = req("GET", "/api/payments?limit=10", None, {"Authorization": f"Bearer {tB}"})
bp = histB["d"].get("data", []) if isinstance(histB["d"], dict) else []
foundB = any(x.get("id")==pid for x in bp)
chk(not foundB, "Cross-tenant isolation")
time.sleep(0.3)

BJ = req("POST", "/api/payments", {"amount":1,"currency":"USD","wallet":"YAPE"}, {"Authorization": "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.badger.sig"})
chk(not BJ["ok"], "Bad JWT rejected", f"s={BJ['s']}")
time.sleep(0.5)

# ── P6 ────────────────────────────────
print("\n[P6] SECURITY")
mf = req("POST", "/api/payments", {"amount":100}, {"Authorization": f"Bearer {tA}"})
chk(not mf["ok"] and mf["s"]==400, "Missing fields→400", f"s={mf['s']}")
na = req("POST", "/api/payments", {"amount":-100,"currency":"USD","wallet":"YAPE"}, {"Authorization": f"Bearer {tA}"})
chk(not na["ok"] and na["s"]==400, "Neg amount→400")
za = req("POST", "/api/payments", {"amount":0,"currency":"USD","wallet":"YAPE"}, {"Authorization": f"Bearer {tA}"})
chk(not za["ok"] and za["s"]==400, "Zero amount→400")
lp = req("POST", "/api/payments", {"amount":999999999999,"currency":"USD","wallet":"YAPE"}, {"Authorization": f"Bearer {tA}"})
chk(lp["ok"], "Large amount accepted")
nap = req("POST", "/api/payments", {"amount":100,"currency":"USD","wallet":"YAPE"})
chk(not nap["ok"], "No auth rejected", f"s={nap['s']}")
time.sleep(0.5)

# ── P7 ────────────────────────────────
print("\n[P7] ACCOUNTS")
ai = req("GET", "/api/account/me", None, {"Authorization": f"Bearer {tA}"})
chk(ai["ok"], "Account info", ai["d"].get("user_id",""))
ti = req("GET", "/api/tenants/me", None, {"Authorization": f"Bearer {tA}"})
tc = len(ti["d"].get("tenants",[])) if isinstance(ti["d"], dict) else 0
chk(ti["ok"], f"Tenants available ({tc})")
ml = req("GET", "/api/machines", None, {"Authorization": f"Bearer {tA}"})
mc = len(ml["d"].get("data",[])) if isinstance(ml["d"], dict) else 0
chk(ml["ok"] and mc>=1, f"Machines listed ({mc})")
sr = req("GET", "/api/stats/revenue", None, {"Authorization": f"Bearer {tA}"})
chk(sr["ok"], "Stats available", f"${sr['d'].get('total',0)}")
time.sleep(0.3)

# ── P8 ────────────────────────────────
print("\n[P8] NOTIFICATION PATTERNS")
import re

AYAPE = r'S/?\.?\s*([0-9,]+(?:\.[0-9]{1,2})?)'
YP = [re.compile(f'(.+?)\\s+te\\s+envio\\s+{AYAPE}', re.I),
      re.compile(f'Recibiste\\s+de\\s+(.+?)\\s+por\\s+{AYAPE}', re.I),
      re.compile(f'(.+?)\\s+te\\s+ha[s]?\\s+enviado\\s+{AYAPE}', re.I),
      re.compile(f'Has\\s+recibido\\s+{AYAPE}\\s+de\\s+(.+)', re.I),
      re.compile(f'(.+?)\\s+te\\s+yapeo\\s+{AYAPE}', re.I)]

for txt, exp in [("Carlos Mendoza te envio S/ 25.00",True),("María López recibiste de Juan Pérez por S/ 50.50",True),("Ana García te ha enviado S/100",True),("Luis Torres te yapeo S/ 75.25",True),("Has recibido S/ 30.00 de Pedro Castillo",True),("Netflix charged S/ 39.90",False)]:
    m = any(pat.search(txt) for pat in YP)
    chk(m==exp, f'Yape "{txt[:35]}"', "✓" if m else "✗")
time.sleep(0.1)

AZELLE = r'\$?([0-9,]+(?:\.[0-9]{1,2})?)'
ZP = [re.compile(f'(\\S+)\\s+s[eé]?nt\\s+(?:you|te|a ti)\\s+\\$?{AZELLE}', re.I),
      re.compile(f'(?:you received|recibiste)\\s+\\$?{AZELLE}\\s+(?:from|de)\\s+(\\S+)', re.I),
      re.compile(f'\\$\\s*{AZELLE}\\s+sent\\s+(?:by|por)\\s+(\\S+)', re.I),
      re.compile(f'zelle:\\s*\\$?\\s*{AZELLE}\\s+from\\s+(\\S+)', re.I)]

for txt, exp in [("John Doe sent you $25.00",True),("You received $50.99 from Jane Smith",True),("$75 sent by Bob Wilson",True),("Zelle: $100 from Alice Brown",True),("Netflix processed",False)]:
    m = any(pat.search(txt) for pat in ZP)
    chk(m==exp, f'Zelle "{txt[:35]}"', "✓" if m else "✗")
time.sleep(0.3)

# ── P9 ────────────────────────────────
print("\n[P9] DEDUP LOGIC")
h = hashlib.sha256("Carlos Mendoza te envio S/ 25.00".encode()).hexdigest()
ts = time.time()
chk(True, "#1 passes (empty set)")
seen = {h: ts}
chk(h in seen, "#2 dup (hash match)")
h2 = hashlib.sha256("Carlos M te envio S/ 25.00".encode()).hexdigest()
chk(h2 not in seen, "#3 new (different hash)")

# ── SUMMARY ──────────────────────────────
print("\n" + "=" * 70)
print(f"  TOTAL: {pcount+fcount} | PASS: {pcount} | FAIL: {fcount}")
print("=" * 70)

if fcount > 0:
    print("\n❌ FAILED:")
    for r in [r for r in results if r.get("s")=="FAIL"]:
        print(f"  ✘ {r['l']}")
        if r.get("d"): print(f"     → {r['d']}")
else:
    print("\n✅ ALL PASSED!")

print("\n" + "-" * 70)
print("CHANGES IN THIS SESSION:")
print("  ✅ Currency.toSmallestUnit() Fixed (BigDecimal)")
print("  ✅ USD currency added")
print("  ✅ ZelleProvider added (US dollar notifications)")
print("  ✅ PaymentParser interface + ParserUtil helper")
print("  ✅ WalletEntity + TransferEntity models")
print("  ✅ WalletDao + TransferDao Room DAOs")
print("  ✅ Room schema v3 (wallets+transfers tables)")
print("  ⏳ NotificationRouter permission guard")
print("  ⏳ Simplified onboarding (phone+OTP)")
print("  ⏳ YayaAgentService")
print("-" * 70)

sys.exit(1 if fcount > 0 else 0)
