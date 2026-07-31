# yaya.cash API

yaya.cash is the backend that connects **tenants** (Android phones running YayaPay) to **vending machines** (ESP32 devices). When a customer pays via a wallet app (Yape, Plin, etc.), the Android phone detects the payment and forwards it to yaya.cash. yaya.cash then sends an unlock command to the tenant's vending machine.

```
Customer pays via wallet app
        ↓
Android phone (YayaPay) detects notification
        ↓
YayaPay forwards payment → POST /api/payments (yaya.cash)
        ↓
yaya.cash finds an online machine → WS unlock command
        ↓
ESP32 machine unlocks → customer plays
```

## Base URL

```
https://yaya.cash/api
```

## Authentication

All endpoints except `/health`, `/auth/register`, and `/auth/login` require:

```
Authorization: Bearer ysk_...
```

The API key is returned when you register or login. It is SHA-256 hashed at rest — if you lose it, login again to get a new one.

---

## Auth

### `POST /auth/register` (no auth)

Create a user account. Returns an API key for subsequent calls.

```json
{
  "userId": "mi-negocio",
  "password": "secreto123",
  "email": "negocio@email.com"
}
```

| Field | Required | Notes |
|---|---|---|
| `userId` | yes | Unique username |
| `password` | yes | Min 6 characters |
| `email` | no | Contact email |

Response 201:

```json
{
  "userId": "mi-negocio",
  "apiKey": "ysk_abcdef0123456789...",
  "message": "Cuenta creada. Guarda esta API key — no se mostrará de nuevo."
}
```

### `POST /auth/login` (no auth)

Login to get a new API key (rotates the old one).

```json
{
  "userId": "mi-negocio",
  "password": "secreto123"
}
```

Response 200:

```json
{
  "userId": "mi-negocio",
  "apiKey": "ysk_newkey...",
  "email": "negocio@email.com"
}
```

---

## Tenant enrollment

### `POST /tenants/enroll` (auth required)

Link an Android phone as a tenant device under your user account.

```json
{
  "deviceId": "abc123def456",
  "deviceName": "Tienda Centro"
}
```

| Field | Required | Notes |
|---|---|---|
| `deviceId` | yes | Unique device ID (ANDROID_ID) |
| `deviceName` | no | Human-readable label |

Response 201:

```json
{
  "tenantId": "tnt_a1b2c3d4e5f6...",
  "userId": "mi-negocio",
  "deviceId": "abc123def456",
  "deviceName": "Tienda Centro",
  "message": "Teléfono vinculado como tenant."
}
```

A user can have multiple tenants (multiple phones). Enrolling a new device deactivates the previous active tenant for the user.

### `GET /tenants/me` (auth)

Returns your user info, active tenants, and registered machines.

```json
{
  "id": "tnt_...",
  "userId": "andretregear",
  "deviceId": "abc123def456",
  "deviceName": "YayaPay Android",
  "active": true,
  "createdAt": 1777684127710,
  "machines": [
    {
      "id": "mch_...",
      "machineId": "machine-001",
      "name": "Arcade Cabinet #1",
      "location": "Lima Centro",
      "status": "online",
      "lastSeenAt": 1777684284451
    }
  ]
}
```

---

## Payments

### `POST /payments` (auth)

Called by the YayaPay Android app when a wallet payment is detected and matched.

```json
{
  "amount": 2550,
  "currency": "PEN",
  "wallet": "YAPE",
  "senderName": "Carlos Mendoza",
  "description": "Arcade play",
  "clientReferenceId": null
}
```

| Field | Required | Notes |
|---|---|---|
| `amount` | yes | Smallest currency unit (centimos for PEN) |
| `currency` | yes | `PEN`, `COP`, `MXN`, `BRL`, `ARS`, `CLP` |
| `wallet` | yes | `YAPE`, `PLIN`, `NEQUI`, etc. |
| `senderName` | no | Name from the wallet notification |
| `description` | no | Free-text |
| `clientReferenceId` | no | Your reference |

Response 201:

```json
{
  "id": "pay_a1b2c3...",
  "amount": 2550,
  "currency": "PEN",
  "wallet": "YAPE",
  "status": "fulfilled",
  "session": {
    "id": "ses_d4e5f6...",
    "status": "active"
  },
  "createdAt": 1777684284451
}
```

- `status`: `"fulfilled"` if a machine was unlocked, `"received"` if no machine was online.
- `session`: present only when a machine was found and unlocked.

### `GET /payments` (auth)

List recent payments. Query params: `?limit=25&offset=0`.

---

## Machines

### `POST /machines` (auth)

Register a new vending machine.

```json
{
  "machineId": "machine-001",
  "name": "Arcade Cabinet #1",
  "location": "Lima Centro"
}
```

| Field | Required | Notes |
|---|---|---|
| `machineId` | yes | Unique ID matching the ESP32 firmware |
| `name` | no | Display name |
| `location` | no | Physical location |

Response 201:

```json
{
  "id": "mch_...",
  "machineId": "machine-001",
  "name": "Arcade Cabinet #1",
  "location": "Lima Centro",
  "status": "offline",
  "createdAt": 1777684127710
}
```

### `GET /machines` (auth)

List all machines belonging to the authenticated tenant.

### `GET /machines/{id}` (auth)

Get a single machine plus its active session (if any).

### `POST /machines/{id}/unlock` (auth)

Manually trigger an unlock. Used for testing or non-payment triggers.

```json
{
  "duration": 180
}
```

Response 201:

```json
{
  "id": "ses_...",
  "machineId": "machine-001",
  "durationSec": 180,
  "status": "active",
  "startedAt": 1777684284451
}
```

---

## Health

### `GET /health` (no auth)

```json
{
  "status": "ok",
  "version": "0.1.0",
  "uptime": 12345.6,
  "tenants": 5,
  "machines": 12,
  "machineWsConnections": 8
}
```

---

## Machine WebSocket protocol

ESP32 machines connect to:

```
ws://yaya.cash:3000/ws/machine
```

### Client → Server

#### Register

```json
{
  "type": "register",
  "machineId": "machine-001",
  "tenantId": "tnt_...",
  "apiKey": "ysk_..."
}
```

Server responds with `{"type": "registered", "machineId": "..."}`.

#### Status update

```json
{
  "type": "status",
  "state": "idle"
}
```

Valid states: `"online"`, `"playing"`, `"error"`.

#### Pong

```json
{"type": "pong"}
```

Sent in response to server pings. The server pings every 30s; if no pong is received within 60s, the connection is considered dead.

### Server → Client

#### Ping

```json
{"type": "ping"}
```

Keepalive — respond with `{"type": "pong"}`.

#### Unlock

```json
{
  "type": "unlock",
  "sessionId": "ses_...",
  "durationSec": 180
}
```

The machine should activate its relay for the given duration, then auto-lock.

#### Registered

```json
{
  "type": "registered",
  "machineId": "machine-001"
}
```

Confirmation after successful registration.

---

## Error responses

```json
{
  "error": {
    "type": "authentication_error",
    "message": "Invalid API key"
  }
}
```

| HTTP | `type` | Meaning |
|---|---|---|
| 400 | `invalid_request` | Missing or invalid fields |
| 401 | `authentication_error` | Missing or invalid API key |
| 404 | `not_found` | Resource not found |
| 409 | `conflict` | Machine already registered |
| 500 | (none) | Internal server error |

---

## End-to-end flow

### 1. Set up the server

```bash
cd server
npm install
npm run dev
# Listening on http://0.0.0.0:3000
```

### 2. Create account and enroll phone

Open YayaPay → Setup → enter yaya.cash URL, username, password → tap "Crear cuenta" or "Iniciar sesión".
Or via API:

```bash
# Register
curl -X POST https://yaya.cash/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"userId":"mi-negocio","password":"secreto123"}'
# → save apiKey

# Enroll device
curl -X POST https://yaya.cash/api/tenants/enroll \
  -H "Authorization: Bearer ysk_..." \
  -H "Content-Type: application/json" \
  -d '{"deviceId":"android-abc","deviceName":"Tienda Centro"}'
# → save tenantId
```

### 3. Register a machine

```bash
curl -X POST https://yaya.cash/api/machines \
  -H "Authorization: Bearer ysk_..." \
  -H "Content-Type: application/json" \
  -d '{"machineId":"machine-001","name":"Arcade #1","location":"Lima Centro"}'
```

### 4. Flash the ESP32

Edit `server/esp32/machine.ino` with your WiFi credentials, yaya.cash host, `machineId`, `tenantId`, and `apiKey`. Flash with Arduino IDE or PlatformIO.

The machine connects, registers, and waits for unlock commands.

### 5. Customer pays

Someone sends S/ 25.50 to your Yape number. YayaPay on the Android phone detects the notification, finds a matching payment intent (or creates an ad-hoc one), and forwards to yaya.cash. yaya.cash finds `machine-001` online and sends an unlock command. The ESP32 activates its relay for 180 seconds. The customer plays.

### 6. (Optional) Create a payment intent programmatically

If you want to drive this from your own server (e.g. a website where customers prepay):

```bash
# Create intent on the phone
curl -X POST http://phone:8080/v1/payment_intents \
  -H "Authorization: Bearer sk_..." \
  -d '{"walletType":"YAPE","amount":2550,"recipientId":"51999888777"}'

# Send payment link to customer → they pay → webhook fires → your handler calls:
curl -X POST https://yaya.cash/api/machines/mch_.../unlock \
  -H "Authorization: Bearer ysk_..." \
  -d '{"duration":180}'
```

---

## Operational notes

- The Android phone must have internet connectivity and notification access. If the phone dies or loses connectivity, payments won't be forwarded.
- ESP32 machines auto-reconnect on disconnect. The server detects dropped connections and marks machines as `offline`.
- Payments that arrive while no machine is online get status `received`. They are not queued for later unlocking — implement retry logic on your side if needed.
- Default unlock duration is 180 seconds (3 minutes). Adjust per machine use case.
- The database is SQLite (better-sqlite3) stored at `server/data/yayacash.db`. Back it up.
