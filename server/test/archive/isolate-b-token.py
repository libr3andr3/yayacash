#!/usr/bin/env python3
"""Isolate the B-token failure."""
import http.client
import json
import time

BASE = "localhost"
PORT = 3001

def req(method, path, body=None, headers=None):
    time.sleep(1.0)  # generous delay like isolate-crash
    c = http.client.HTTPConnection(BASE, PORT, timeout=10)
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

print("=" * 60)
print("B-TOKEN FAILURE ISOLATION")
print("=" * 60)

# Register A + Login A
print("\n1. Register A")
rA = req("POST", "/api/auth/register", {"userId": "iso-a", "password": "pass123"})
print(f"   uidA={rA['d'].get('userId')}")

print("\n2. Login A")
LA = req("POST", "/api/auth/login", {"userId": rA['d']['userId'], "password": "pass123"})
tokA = LA["d"].get("token","")
print(f"   tokA len={len(tokA)}, first char='{tokA[0] if tokA else 'EMPTY'}'")

# Register B + Login B  
print("\n3. Register B")
rB = req("POST", "/api/auth/register", {"userId": "iso-b", "password": "pass456"})
print(f"   uidB={rB['d'].get('userId')}")

print("\n4. Login B")
LB = req("POST", "/api/auth/login", {"userId": rB['d']['userId'], "password": "pass456"})
tokB = LB["d"].get("token","")
print(f"   tokB len={len(tokB)}, first char='{tokB[0] if tokB else 'EMPTY'}'")
print(f"   tokB repr={repr(tokB[:60])}")
print(f"   tokB == tokA: {tokB == tokA}")

# Now try GET /api/account/me with tokB — THIS IS THE PROBLEMATIC STEP
print("\n5. GET /api/account/me with tokB")
checkB = req("GET", "/api/account/me", headers={"Authorization": f"Bearer {tokB}"})
print(f"   Result: s={checkB['s']} ok={checkB['ok']}")
if checkB["ok"]:
    print(f"   user_id: {checkB['d'].get('user_id','?')}")
else:
    print(f"   Response: {json.dumps(checkB['d'])[:300]}")

# Also try with tokA
print("\n6. GET /api/account/me with tokA")
checkA = req("GET", "/api/account/me", headers={"Authorization": f"Bearer {tokA}"})
print(f"   Result: s={checkA['s']} ok={checkA['ok']}")
if checkA["ok"]:
    print(f"   user_id: {checkA['d'].get('user_id','?')}")

# Now try to register a machine with tokA
print("\n7. POST /api/machines with tokA")
mach = req("POST", "/api/machines",
           {"machineId": "test-machine", "name": "Test", "location": "Nowhere"},
           {"Authorization": f"Bearer {tokA}"})
print(f"   Result: s={mach['s']} ok={mach['ok']} mid={mach['d'].get('machineId','N/A')}")

# Now try enroll B with tokB
print("\n8. POST /api/tenants/enroll with tokB")
enrollB = req("POST", "/api/tenants/enroll",
              {"deviceId": "test-device-b", "deviceName": "Phone B"},
              {"Authorization": f"Bearer {tokB}"})
print(f"   Result: s={enrollB['s']} ok={enrollB['ok']}")
print(f"   Data keys: {list(enrollB['d'].keys()) if isinstance(enrollB['d'], dict) else type(enrollB['d'])}")
tidB = enrollB["d"].get("tenantId","")
print(f"   Tenant ID: {tidB[:30]+'...' if tidB else 'EMPTY'}")

# Create payment with tokA
print("\n9. POST /api/payments with tokA")
pay = req("POST", "/api/payments",
          {"amount": 1, "currency": "USD", "wallet": "ZELLE", "senderName": "test"},
          {"Authorization": f"Bearer {tokA}"})
print(f"   Result: s={pay['s']} ok={pay['ok']} id={pay['d'].get('id','N/A')[:10]}")

print("\n" + "=" * 60)
print("DONE")
print("=" * 60)
