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

All endpoints except `/health`, `/auth/register`, `/auth/login`, `/auth/web-login`,
`/auth/web-logout` and `/auth/web-session` require:

```
Authorization: Bearer ysk_...
```

The API key is returned by **`/auth/register`**. It is SHA-256 hashed at rest.

> ### ⚠ Only a raw `ysk_` key authenticates
>
> `/auth/login` and `/auth/web-login` return a JWT in the `apiKey`/`token` field,
> and **that JWT is not accepted by anything.** The auth layer only resolves a JWT
> that carries a `phone` claim — the agente.ceo SSO path — and tokens this service
> issues do not have one.
>
> Consequences, as deployed:
>
> - The web dashboard logs in and then fails every call (500 with the session
>   cookie, 401 with the bearer token).
> - A client that falls back from `register` to `login` — because the account
>   already exists — receives a credential that 401s on enrollment and on every
>   payment. It cannot recover without server-side intervention.
>
> **If you lose an API key, rotate it via `POST /account/rotate-key`. Do not rely
> on logging in again.** See the warning block in `src/auth.ts`.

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
| `amount` | yes | Smallest currency unit (céntimos for PEN). Must be truthy and > 0 — that is the whole check |
| `currency` | yes | Stored as sent. In practice `PEN` or `USD` |
| `wallet` | yes | Stored as sent. In practice `YAPE`, `PLIN` or `ZELLE` |
| `senderName` | no | Name from the wallet notification |
| `description` | no | **Accepted and discarded** — not stored, not returned |
| `clientReferenceId` | no | **Accepted and discarded** — there is no idempotency on this route |

> `currency` and `wallet` are **not** validated against an allowlist: any
> non-empty string is stored verbatim. And because `clientReferenceId` is
> ignored, a retried forward creates a **second payment row** rather than
> returning the first. The Android client does not retry, which is the only
> reason this has not caused duplicates.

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

## Service payments (agente.ceo bridge)

A separate rail from `/payments`. `/payments` is a **customer paying a merchant**,
and unlocks a machine. These three are a **merchant paying Yaya Tech** for a
subscription, and unlock nothing — they exist so agente.ceo can open a charge
here and be told when it is settled.

The money lands on Yaya Tech's own phone, and a Yape notification carries only a
sender name and an amount. Every merchant owes the same headline price, so the
caller allocates a **unique centavo tag** per charge (4901, 4902, 4903 …) and
matching is done on that exact amount. The decimals are load-bearing.

### `POST /payments/service` (auth)

```json
{
  "amount": 4901,
  "currency": "PEN",
  "method": "yape",
  "reference": "sub-tenant-123-aug",
  "meta": { "anything": "json" }
}
```

`amount` must be a number > 0 and `reference` a string of at least 3 characters,
or the response is **422**. Creates a payment with status `pending_service`.

Response **201**: `{ "paymentId", "status": "pending_service", "reference", "amount" }`

> The caller must have an enrolled tenant. Without one this returns **500**, not
> a 4xx — there is no tenant guard on this route.

### `POST /payments/notify` (auth)

```json
{ "amount": 4901, "senderName": "Ana Torres" }
```

Finds the **oldest** `pending_service` payment for the caller's tenant with that
exact amount, flips it to `confirmed_service`, records the sender name, and fires
an HMAC-signed webhook.

- Matched: `{ "matched": true, "paymentId", "reference" }`
- No match: `{ "matched": false }` (still **200**)

The webhook goes to `$WEBHOOK_BASE/api/v1/payments/webhook` with an
`x-yaya-signature` header holding `HMAC-SHA256(body, $WEBHOOK_HMAC_SECRET)`.
If either env var is unset the webhook is silently skipped. Delivery is
fire-and-forget: failures are logged, never retried.

### `GET /payments/service/{reference}` (auth)

Most recent payment for that reference, scoped to the caller's tenant. Returns
`{ "status": "not_found" }` with a **200** when there is no match.

---

## Dashboard endpoints

Used by `/dashboard`. These accept a session cookie or a bearer credential — but
see the authentication warning: only a raw `ysk_` key actually works.

| Endpoint | Returns |
|---|---|
| `GET /stats/revenue` | `today`, `week`, `month`, `total`, `count` — sums of `payments.amount` in smallest units |
| `GET /stats/daily` | Up to 30 day-buckets: `day`, `total`, `count` |
| `GET /account/me` | User, active tenants, machines |
| `POST /account/rotate-key` | Issues a new `ysk_` key and invalidates the old one |
| `POST /auth/web-login` | Sets a `yaya_session` cookie and returns a JWT |
| `POST /auth/web-logout` | Clears the cookie |
| `GET /auth/web-session` | `{ authenticated, userId, email }` |

---

## Health

### `GET /health` (no auth)

```json
{
  "status": "ok",
  "version": "0.1.0",
  "uptime": 12345.6,
  "users": 5,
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
  "durationSec": 180,
  "amount": 2550,
  "currency": "PEN",
  "wallet": "YAPE",
  "senderName": "Carlos Mendoza"
}
```

The machine should activate its relay for the given duration, then auto-lock.

`sessionId` and `durationSec` are always present. The four payment fields are
attached only when the unlock came from a payment — a manual
`POST /machines/{id}/unlock` has no payer, so they are omitted rather than sent
blank. `senderName` is truncated to 64 characters.

The reference firmware in `esp32/machine.ino` reads `sessionId` and
`durationSec` and ignores the rest; the payment fields are there for a machine
with a display.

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
