# yaya.cash

Pagos que activan máquinas. YayaCash convierte cualquier Android en un punto de cobro. Tus clientes pagan con Yape, Plin, Nequi o Pix y tus máquinas expendedoras (ESP32) se activan al instante.

> **Scope:** this repo is payments only. The notification/messaging **agent**
> (inline reply across chat apps + automation hooks) was split out into
> [yaya-agent](https://github.com/libr3andr3/yaya-agent) (`tech.yaya.agent`). The
> two apps share no code and can run on the same handset — YayaCash binds port
> 8080, the agent binds 8081.

```
Customer pays via wallet app (Yape/Plin/Nequi/Pix)
        ↓
Android phone (YayaCash) detects notification
        ↓
YayaCash forwards payment → yaya.cash API
        ↓
yaya.cash sends unlock → ESP32 machine via WebSocket
        ↓
Machine unlocks → customer plays
```

## Structure

```
yayacash/
├── app/                    # Android app (Kotlin, Jetpack Compose)
│   └── src/main/java/com/yayacash/engine/
│       ├── yayacash/       # HTTP client for yaya.cash API
│       ├── engine/         # Payment matching engine
│       ├── notification/   # Wallet notification listener
│       ├── server/         # Embedded HTTP server (Ktor)
│       ├── wallet/         # Wallet providers (Yape, Plin, Pix, etc.)
│       ├── webhook/        # Webhook dispatcher
│       └── ui/             # Compose UI (setup, dashboard, settings)
├── server/                 # yaya.cash backend (Express + SQLite + WebSocket)
│   ├── src/
│   │   ├── index.ts        # Entry point
│   │   ├── routes.ts       # REST API routes
│   │   ├── auth.ts         # JWT + API key auth
│   │   ├── db.ts           # SQLite schema
│   │   ├── crypto.ts       # Hashing, JWT
│   │   └── machine-ws.ts   # ESP32 WebSocket handler
│   ├── esp32/              # ESP32 firmware (Arduino sketch)
│   ├── landing.html        # Public landing page
│   ├── dashboard.html      # Web dashboard (SPA)
│   └── API.md              # API documentation
├── sdk/typescript/         # TypeScript SDK for the HTTP API
└── docs/API.md             # YayaCash Android API docs
```

## Quickstart

### Backend

```bash
cd server
npm install
mkdir -p data
npm run dev
# → http://localhost:3000
```

### Android app

Open in Android Studio, build, install on a phone. Run through setup:
1. Grant notification access
2. Disable battery optimization
3. Generate API key
4. Connect to yaya.cash (register or login)
5. Start

### Release build (signed APK)

The app ships self-distributed, so every build must be signed with the **same**
key or installed apps cannot be upgraded in place.

Credentials are read from `keystore.properties` in the repo root, which is
gitignored and never committed:

```properties
storeFile=/path/to/yayacash-release.jks
storePassword=...
keyAlias=yayacash
keyPassword=...
```

```bash
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

Without that file the release build still works, it just comes out unsigned.
Bump `versionCode` in `app/build.gradle.kts` for every build you hand out —
Android refuses to install an equal or lower `versionCode` over an existing app.

## ESP32 firmware

**Guía completa en español para desarrollar la placa:
[`server/esp32/README.md`](server/esp32/README.md)** — configuración, flasheo,
cableado, pruebas sin hardware y diagnóstico.

Everything the machine needs to know is in `server/esp32/machine.ino`. This
section is the contract it has to honour — read it before changing the sketch.

### How the machine fits into the system

The ESP32 never talks to the phone and never sees a payment. It holds one
WebSocket to the backend and does exactly two things: prove who it is, then
wait to be told to unlock.

```
phone detects payment ──HTTP──> backend ──WebSocket──> ESP32 ──> relay
```

The backend only routes an unlock to a machine that is **registered** on a live
socket. A machine that is connected but not registered is invisible — it will
sit there looking fine and never receive anything.

### Connection

```cpp
const char* YAYACASH_HOST = "yaya.cash";
const int   YAYACASH_PORT = 443;
const char* YAYACASH_PATH = "/ws/machine";

ws.beginSSL(YAYACASH_HOST, YAYACASH_PORT, YAYACASH_PATH);
```

TLS on 443. The Node process listens on 3001 but only the edge proxy can reach
it, so plain WS to 3000 or 3001 from a device will not work.

### Protocol

Every frame is a JSON object with a `type`. Machine → server:

| Frame | When | Payload |
|---|---|---|
| `register` | immediately on connect | `machineId`, `tenantId`, `apiKey` |
| `status` | after registering, and on every state change | `state`: `online` \| `playing` \| `error` |
| `pong` | in reply to `ping` | — |

Server → machine:

| Frame | Meaning | Payload |
|---|---|---|
| `registered` | you are live and routable | `machineId` |
| `unlock` | **dispense now** | `sessionId`, `durationSec` |
| `ping` | keepalive, every 30s | — |
| `error` | something was refused | `message` |

A minimal, correct exchange:

```
→ {"type":"register","machineId":"machine-001","tenantId":"tnt_…","apiKey":"ysk_…"}
← {"type":"registered","machineId":"machine-001"}
→ {"type":"status","state":"online"}
← {"type":"ping"}
→ {"type":"pong"}
← {"type":"unlock","sessionId":"ses_…","durationSec":180}
→ {"type":"status","state":"playing"}
   …relay closed for durationSec…
→ {"type":"status","state":"online"}
```

### Rules the firmware must not break

**Answer every `ping` with a `pong`.** The server drops any socket that misses
one, because a silently dropped ESP32 is indistinguishable from a healthy one
otherwise. Miss pongs and you get disconnected mid-session.

**Handle the `error` frame.** A rejected `register` leaves the socket *open*.
If you ignore `error` you stay connected and permanently deaf, with no symptom
anyone can see. Set a `registered` flag on `registered`, clear it on `error`
and on disconnect, and retry registration while connected and unregistered.

**Re-register on every reconnect.** Registration is per-socket state on the
server. A new TCP connection means you are unregistered again.

**Never latch the relay on.** Track the deadline yourself and use subtraction,
`(long)(millis() - unlockEnd) >= 0`, so the 49-day `millis()` rollover cannot
leave a machine dispensing forever. Drop the relay on disconnect too.

**`durationSec` is authoritative.** Use what the server sends, defaulting to
180 only if the field is absent.

### Getting the three identifiers

`machineId` is yours to choose; the other two come from the account:

```bash
# tenantId + machines, using the operator's API key
curl -H "Authorization: Bearer ysk_…" https://yaya.cash/api/tenants/me

# register a new machine under the active tenant
curl -X POST https://yaya.cash/api/machines \
  -H "Authorization: Bearer ysk_…" -H "Content-Type: application/json" \
  -d '{"machineId":"machine-002","name":"Arcade #2"}'
```

The `apiKey` the firmware sends is the operator's key. Enabling
`MACHINE_AUTH_STRICT=1` on the backend makes a mismatch fatal instead of a
logged warning, so keep the flashed key current.

### Wiring

```
Relay IN  → GPIO 26
Status LED → GPIO 2   (built-in on most dev boards)
```

Drive the relay through a transistor or an opto-isolated module — do not pull a
coil straight off a GPIO.

### Build and flash

Board package and libraries — these exact versions are what the sketch is
verified against:

| Component | Version |
|---|---|
| `esp32` by Espressif Systems | 3.3.2 |
| `WebSockets` by Markus Sattler | 2.6.1 |
| `ArduinoJson` by Benoit Blanchon | 6.21.5 |

ArduinoJson **6.x**, not 7.x — the sketch uses the `StaticJsonDocument` API.

Arduino IDE: board "ESP32 Dev Module", monitor at 115200 baud. Or headless:

```bash
arduino-cli core install esp32:esp32@3.3.2 \
  --additional-urls https://espressif.github.io/arduino-esp32/package_esp32_index.json
arduino-cli lib install "WebSockets@2.6.1" "ArduinoJson@6.21.5"
arduino-cli compile --fqbn esp32:esp32:esp32 server/esp32
arduino-cli upload  --fqbn esp32:esp32:esp32 -p /dev/ttyUSB0 server/esp32
```

Current build: ~82% of program storage, 13% of dynamic memory.

Config can stay in the file or come from build flags, so one tree can serve
several machines:

```bash
arduino-cli compile --fqbn esp32:esp32:esp32 server/esp32 \
  --build-property "compiler.cpp.extra_flags=-DMACHINE_ID=\"machine-002\" -DTENANT_ID=\"tnt_…\""
```

### Check the relay polarity before wiring it to money

Most blue relay modules are **active-LOW** — the coil closes when IN is pulled
to ground. The sketch assumes active-HIGH:

```cpp
static const bool RELAY_ACTIVE_HIGH = true;
```

Get this backwards and the machine dispenses continuously while idle and locks
when it should open. Verify with a multimeter before connecting the load.

### Testing without hardware

The end-to-end test contains a simulated machine that speaks the same frames,
so you can verify the backend half of the contract before touching a board:

```bash
cd server && npm run build && node test/e2e.mjs
```

To watch a real unlock arrive, connect any WebSocket client to
`wss://yaya.cash/ws/machine`, send a `register` frame, then trigger a payment.

### When the machine does not respond

Work down this list; each step rules out one layer.

1. **Serial monitor at 115200.** `[ws] Connected` but no `[ws] Registered`
   means registration was refused — the reason is in the `error` frame.
2. **`curl https://yaya.cash/api/health`.** `machineWsConnections` counts open
   sockets, *including unregistered ones*. A connection count of 1 with the
   machine still not working is the classic "connected but refused" case.
3. **`GET /api/machines`.** If `status` is `offline` while the board says it is
   connected, the server does not consider it registered.
4. **Check `machineId` and `tenantId` match the account exactly.** A machine
   whose tenant is not the active one is refused.

## API

See [server/API.md](server/API.md) for the full yaya.cash API reference.

See [docs/API.md](docs/API.md) for the YayaCash Android HTTP API.

## Supported wallets

| Wallet | Country | Currency |
|---|---|---|
| Yape | Peru | PEN |
| Plin | Peru | PEN |
| Zelle | USA | USD |

Three, deliberately. The Colombian, Mexican and Brazilian parsers were written
against notification wording nobody here had seen on a real handset, and the
backend rejected half of their wallet names anyway. WhatsApp, Instagram and
Telegram were never wallets at all — they scanned chat messages for somebody
claiming to have paid. A payments terminal reads banking notifications and
nothing else.

Adding a new wallet parser: implement `PaymentParser`
(`app/.../wallet/PaymentParser.kt`) and register a provider in
`WalletModule.kt`.

## `server/` is a mirror of production, not an improvement on it

`server/src/` was rewritten on 2026-08-08 to be the TypeScript source of the
JavaScript actually running in the `yaya-yayacash-1` container. It had drifted
into a parallel branch — carrying rate limiting, an input-validation policy
plane and a P2P transfers feature that production has **never had**, while
missing the agente.ceo service-payment bridge, phone SSO and the brand routes
that production **does** have. Building that tree and shipping it would have
deleted live endpoints.

So this directory now reproduces the deployed build, **including its defects**.
Two you need to know about before touching anything:

- **A JWT authenticates nothing.** `/auth/login` and `/auth/web-login` hand back
  a token that no route accepts, because the auth layer only resolves JWTs
  carrying a `phone` claim. The web dashboard is dead, and any client that falls
  back from `register` to `login` is locked out. Full explanation in the warning
  block in `src/auth.ts`.
- **No rate limiting, no input allowlists, no payment idempotency.** These exist
  in git history, not in production.

The deleted work is recoverable — it is in the history of this file's parent
commit. Do not resurrect it by merging; reintroduce a piece at a time, with a
deploy behind each one.

`about.html` and `public/` are referenced by `src/index.ts` and served in
production but have never been committed here, so `/about` and the brand asset
routes 404 on a fresh clone. `landing.html` here is an older, much shorter page
than the deployed one.

## Testing

```bash
cd server && npm run build && node test/e2e.mjs   # 18 checks + 1 known defect
python3 server/test/diagnostic-steps.py           # staged API diagnostic
```

The suite reports production defects as `KNOWN` rather than `FAIL`, so a real
regression still turns the run red. Never convert a `KNOWN` into a passing test
by asserting the broken behaviour — that turns a defect into a specification.

## License

AGPL-3.0

---

_Built with Crap Comment Nuker from justcalljon.pro (comment hygiene)._
