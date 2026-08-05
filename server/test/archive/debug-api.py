"""Debug: Test individual API calls to find what's broken."""
import http.client
import json
import time

BASE = "localhost"
PORT = 3001

def make_request(method, path, body=None, headers=None):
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

print("=" * 60)
print("DEBUGGING INDIVIDUAL API CALLS")
print("=" * 60)

# 1. Health check
print("\n1. Health check:")
h = make_request("GET", "/api/health")
print(f"   Status: {h['status']}, OK: {h['ok']}")
print(f"   Data: {json.dumps(h['data'], indent=4)[:200]}")

# 2. Register user A
print("\n2. Register user A:")
regA = make_request("POST", "/api/auth/register", 
    {"userId": f"debug-a-{int(time.time())}", "password": "pass123"})
print(f"   Status: {regA['status']}, OK: {regA['ok']}")
print(f"   Keys: {list(regA['data'].keys())}")
print(f"   First 200 chars: {str(regA['data'])[:200]}")

if regA["ok"]:
    # 3. Login user A  
    print("\n3. Login user A:")
    loginA = make_request("POST", "/api/auth/login",
        {"userId": regA["data"].get("userId", ""), "password": "pass123"})
    print(f"   Status: {loginA['status']}, OK: {loginA['ok']}")
    tokA = loginA["data"].get("token", "")
    print(f"   Token length: {len(tokA)}, First 30: {tokA[:30] if tokA else 'NONE'}")
    
    # 4. Enroll tenant
    print("\n4. Enroll tenant (User A):")
    enrollA = make_request("POST", "/api/tenants/enroll",
        {"deviceId": "debug-device-a", "deviceName": "Test Phone"},
        {"Authorization": f"Bearer {tokA}"})
    print(f"   Status: {enrollA['status']}, OK: {enrollA['ok']}")
    print(f"   Data keys: {list(enrollA['data'].keys())}")
    print(f"   tenantId present: {'tenantId' in enrollA['data']}")
    print(f"   reused present: {'reused' in enrollA['data']}")
    print(f"   Full response: {str(enrollA['data'])[:300]}")
    
    # 5. Register machine
    print("\n5. Register machine (User A):")
    machA = make_request("POST", "/api/machines",
        {"machineId": "debug-machine-01", "name": "Test Machine", "location": "Test City"},
        {"Authorization": f"Bearer {tokA}"})
    print(f"   Status: {machA['status']}, OK: {machA['ok']}")
    print(f"   Data keys: {list(machA['data'].keys())}")
    print(f"   fullId present: {'id' in machA['data']}")
    print(f"   machineId present: {'machineId' in machA['data']}")
    print(f"   status present: {'status' in machA['data']}")
    print(f"   Full response: {str(machA['data'])[:300]}")
    
    # 6. Create payment
    print("\n6. Create payment ($1 USD via Zelle):")
    payR = make_request("POST", "/api/payments",
        {"amount": 1, "currency": "USD", "wallet": "ZELLE", 
         "senderName": "sender-phone", "description": "Test P2P"},
        {"Authorization": f"Bearer {tokA}"})
    print(f"   Status: {payR['status']}, OK: {payR['ok']}")
    print(f"   Data keys: {list(payR['data'].keys())}")
    print(f"   id present: {'id' in payR['data']}")
    print(f"   amount: {payR['data'].get('amount')}")
    print(f"   currency: {payR['data'].get('currency')}")
    print(f"   wallet: {payR['data'].get('wallet')}")
    print(f"   status: {payR['data'].get('status')}")
    print(f"   session: {payR['data'].get('session')}")
    print(f"   Full response: {str(payR['data'])[:400]}")
    
    # 7. Payment history
    print("\n7. Payment history:")
    histR = make_request("GET", "/api/payments?limit=10", None,
        {"Authorization": f"Bearer {tokA}"})
    print(f"   Status: {histR['status']}, OK: {histR['ok']}")
    print(f"   Data type: {type(histR['data'])}")
    if isinstance(histR['data'], dict):
        print(f"   Keys: {list(histR['data'].keys())}")
        print(f"   'data' key present: {'data' in histR['data']}")
        print(f"   payments count: {len(histR['data'].get('data', []))}")
    elif isinstance(histR['data'], list):
        print(f"   Items: {len(histR['data'])}")
    print(f"   Response: {str(histR['data'])[:300]}")
    
    # 8. Account info
    print("\n8. Account info (/api/account/me):")
    acctR = make_request("GET", "/api/account/me", None,
        {"Authorization": f"Bearer {tokA}"})
    print(f"   Status: {acctR['status']}, OK: {acctR['ok']}")
    print(f"   Keys: {list(acctR['data'].keys())}")
    print(f"   user_id: {acctR['data'].get('user_id') or acctR['data'].get('user', {}).get('user_id', 'N/A')}")
