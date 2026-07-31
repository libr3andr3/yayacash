# yaya.cash

Pagos que activan máquinas. YayaPay convierte cualquier Android en un punto de cobro. Tus clientes pagan con Yape, Plin, Nequi o Pix y tus máquinas expendedoras (ESP32) se activan al instante.

```
Customer pays via wallet app (Yape/Plin/Nequi/Pix)
        ↓
Android phone (YayaPay) detects notification
        ↓
YayaPay forwards payment → yaya.cash API
        ↓
yaya.cash sends unlock → ESP32 machine via WebSocket
        ↓
Machine unlocks → customer plays
```

## Structure

```
yayacash/
├── app/                    # Android app (Kotlin, Jetpack Compose)
│   └── src/main/java/com/yayapay/engine/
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
└── docs/API.md             # YayaPay Android API docs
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

### ESP32 machine

Edit `server/esp32/machine.ino` with your WiFi, machine ID, tenant ID, and API key. Flash with Arduino IDE.

## API

See [server/API.md](server/API.md) for the full yaya.cash API reference.

See [docs/API.md](docs/API.md) for the YayaPay Android HTTP API.

## Supported wallets

| Wallet | Country |
|---|---|
| Yape | Peru |
| Plin | Peru |
| Nequi | Colombia |
| Daviplata | Colombia |
| Pix (Nubank, Itau, Bradesco, Inter) | Brazil |
| MercadoPago | Mexico, Argentina, Chile |
| CoDi / DiMo | Mexico |

## License

AGPL-3.0
