#!/usr/bin/env python3
"""Isolate the crash point between Step 9 (enroll A) and Step 10 (enroll B)."""
import http.client
import json
import time

BASE = "localhost"
PORT = 3001

def req(method, path, body=None, headers=None):
    time.sleep(1.0)  # generous delay
    c = http.client.HTTPConnection(BASE, PORT, timeout=10)
    try:
        h = {"Content-Type": "application/json"}
        if headers:
            h.update(headers)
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

# Start fresh
print("=" * 60)
print("CRASH ISOLATION TEST")
print("=" * 60)

# Steps 1-9 all pass (verified from previous runs)
print("\n[Step 1] Register A")
rA = req("POST", "/api/auth/register", {"userId": "crash-test-a", "password": "SecurePass!789"})
print(f"    Result: s={rA['s']} ok={rA['ok']} uid={rA['d'].get('userId')}")
uidA = rA["d"]["userId"]

print("\n[Step 2] Login A")
LA = req("POST", "/api/auth/login", {"userId": uidA, "password": "SecurePass!789"})
tokA = LA["d"].get("token","")
print(f"    Result: s={LA['s']} ok={LA['ok']} tok_len={len(tokA)}")

print("\n[Step 3] Register B")
rB = req("POST", "/api/auth/register", {"userId": "crash-test-b", "password": "SecurePass!456"})
print(f"    Result: s={rB['s']} ok={rB['ok']} uid={rB['d'].get('userId')}")
uidB = rB["d"]["userId"]

print("\n[Step 4] Login B")
LB = req("POST", "/api/auth/login", {"userId": uidB, "password": "SecurePass!456"})
tokB = LB["d"].get("token","")
print(f"    Result: s={LB['s']} ok={LB['ok']} tok_len={len(tokB)}")
print(f"    tokA[:40]: {tokA[:40]}")
print(f"    tokB[:40]: {tokB[:40]}")
print(f"    tokA == tokB: {tokA == tokB}")

print("\n[Step 5] Register machine A (with tokA)")
mA = req("POST", "/api/machines",
         {"machineId": "crash-mach-a", "name": "Kiosk", "location": "Lima"},
         {"Authorization": f"Bearer {tokA}"})
print(f"    Result: s={mA['s']} ok={mA['ok']} mid={mA['d'].get('machineId','N/A')}")

print("\n[Step 6] Check process alive (server-side check)")
# Can't do this from Python, but we continue...

print("\n[Step 7] Enroll A (with tokA)")
eA = req("POST", "/api/tenants/enroll",
         {"deviceId": "crash-device-a", "deviceName": "Phone A"},
         {"Authorization": f"Bearer {tokA}"})
print(f"    Result: s={eA['s']} ok={eA['ok']}")
print(f"    Keys present: {list(eA['d'].keys())}")
tidA = eA["d"].get("tenantId","")
print(f"    Tenant ID: {tidA[:30]+'...' if len(tidA)>30 else tidA}")

print("\n[Step 8] Try simple GET with tokA (diagnostic)")
diagGet = req("GET", "/api/account/me", headers={"Authorization": f"Bearer {tokA}"})
print(f"    Result: s={diagGet['s']} ok={diagGet['ok']}")
if diagGet["ok"]:
    print(f"    user_id: {diagGet['d'].get('user_id','N/A')}")

print("\n[Step 9] Re-enroll SAME device with tokA (diagnostic)")
same_dev = "crash-same-device"
reenroll = req("POST", "/api/tenants/enroll",
               {"deviceId": same_dev, "deviceName": "First"},
               {"Authorization": f"Bearer {tokA}"})
print(f"    Result: s={reenroll['s']} ok={reenroll['ok']}")
print(f"    reused: {reenroll['d'].get('reused')}")
print(f"    tid: {reenroll['d'].get('tenantId','')[:30]}")

print("\n[Step 10] Enroll B (with tokB) — THE CRASH POINT")
eB = req("POST", "/api/tenants/enroll",
         {"deviceId": "crash-device-b", "deviceName": "Phone B"},
         {"Authorization": f"Bearer {tokB}"})
print(f"    Result: s={eB['s']} ok={eB['ok']}")
print(f"    Data keys: {list(eB['d'].keys()) if isinstance(eB['d'], dict) else type(eB['d'])}")
print(f"    Raw response length: {str(eB['d']).__len__() if isinstance(eB['d'], dict) else 'N/A'}")
tidB = eB["d"].get("tenantId","")
print(f"    Tenant ID: {tidB[:30]+'...' if len(tidB)>30 else tidB}")

if not eB["ok"]:
    print(f"\n!!! CRASH OCCURRED DURING ENROLL B !!!")
    print(f"Status code: {eB['s']}")
    print(f"Response: {json.dumps(eB['d'])[:500]}")

print("\n[Step 11] Test payment with tokA (post-crash diagnostic)")
pay = req("POST", "/api/payments",
          {"amount": 1, "currency": "USD", "wallet": "ZELLE", "senderName": "test"},
          {"Authorization": f"Bearer {tokA}"})
print(f"    Result: s={pay['s']} ok={pay['ok']} id={pay['d'].get('id','N/A')[:10]}")
