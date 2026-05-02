# YayaPay HTTP API

YayaPay turns an Android phone into a payment gateway. Wallet apps (Yape, Plin, Nequi, Pix, MercadoPago) push notifications when money lands; YayaPay parses them, matches against open intents you created via this API, and POSTs an HMAC-signed webhook to your server.

The shape mirrors Stripe: payment intents, idempotency keys, signed webhooks. If you've integrated Stripe, you can integrate this in 30 minutes.

Base URL is whatever exposes the phone — over USB it's `http://localhost:8080` after `adb forward tcp:8080 tcp:8080`. Over the internet it's whatever public host fronts the relay tunnel.

## Quickstart

```bash
PHONE=http://localhost:8080  # or your relay's public URL

# 1. Bootstrap the first API key (no auth, only works if zero keys exist).
KEY=$(curl -s -X POST $PHONE/bootstrap | jq -r .apiKey)

# 2. Register your webhook endpoint. The response includes a signing secret —
#    save it, you'll need it to verify webhooks. It is not retrievable later.
SECRET=$(curl -s -X POST $PHONE/v1/webhook_endpoints \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "url": "https://your-server.com/webhooks/yayapay",
    "enabledEvents": ["payment_intent.created","payment_intent.succeeded","payment_intent.expired"]
  }' | jq -r .secret)

# 3. Create a payment intent for S/ 25.50 (amount is in centimos).
curl -s -X POST $PHONE/v1/payment_intents \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "walletType": "YAPE",
    "amount": 2550,
    "recipientId": "51999888777",
    "description": "Order #4815",
    "idempotencyKey": "order-4815"
  }'
# → returns id, paymentLink (yape://...), qrData, status="created", expiresAt
```

When the customer pays via Yape and the receiving phone gets the notification, YayaPay matches by `(walletType, amount)` against open intents and fires `payment_intent.succeeded` to your webhook URL.

## Authentication

All `/v1/*` routes require:

```
Authorization: Bearer sk_live_<32-char-secret>
```

Keys are SHA-256 hashed at rest. The plaintext is shown only once at creation. If you lose it, generate a new one in the app or via your existing key.

`/health` and `/bootstrap` are open. `/bootstrap` 4xxs as soon as any key exists.

## Endpoints

### `POST /v1/payment_intents`

Create an intent the customer is expected to fulfill.

| Field | Required | Notes |
|---|---|---|
| `walletType` | yes | One of the values in [Wallet Types](#wallet-types) |
| `amount` | yes | Smallest unit (centimos for PEN/COP/MXN/BRL/ARS, whole pesos for CLP) |
| `recipientId` | no | Phone number / handle to embed in `paymentLink` and QR |
| `description` | no | Free-form, echoed back |
| `metadata` | no | String blob, echoed back, opaque to YayaPay |
| `clientReferenceId` | no | Your order ID, surfaced in webhook payloads |
| `expirationMinutes` | no | Defaults to 30 |
| `idempotencyKey` | no | Same key + same body → same intent |

Response 201:

```json
{
  "id": "pi_FEDKMZAeS3N8Q4JDrDIft2b4",
  "object": "payment_intent",
  "amount": 2550,
  "currency": "PEN",
  "wallet": "YAPE",
  "status": "created",
  "paymentLink": "yape://pay?phone=51999888777&amount=25.50",
  "qrData": "yape:51999888777:25.50",
  "createdAt": 1777684127710,
  "expiresAt": 1777685927710,
  "livemode": true
}
```

Hand `paymentLink` or `qrData` to the customer. `paymentLink` opens Yape directly on Android.

### `GET /v1/payment_intents/{id}`

Fetch current state. Useful for polling instead of webhooks during development.

### `POST /v1/payment_intents/{id}/cancel`

Marks an intent canceled. Fires `payment_intent.canceled`.

### `GET /v1/payment_intents`

Lists recent intents. Supports `?status=succeeded`, `?walletType=YAPE`, `?limit=`, `?offset=`.

### `POST /v1/webhook_endpoints`

```json
{
  "url": "https://you/webhooks/yayapay",
  "enabledEvents": ["payment_intent.succeeded"],
  "description": "Production webhook"
}
```

Response includes `secret: "whsec_..."`. **Save it now**, it's only returned on creation.

### `GET /v1/webhook_endpoints` / `DELETE /v1/webhook_endpoints/{id}`

List and delete endpoints.

### `GET /v1/wallets`

Returns each supported wallet plus an `installed` flag indicating whether that wallet's app is currently on the phone. Tells you which payment methods you can actually receive *right now*.

### `GET /health`

No auth. Returns version, uptime, listener status, local IP.

### Internal / dev

- `POST /v1/test/simulate_notification` — inject a synthetic wallet notification end-to-end through the matching engine. Body: `{walletType, senderName, amount, currency}`. Use during integration to drive `succeeded` webhooks without a real customer.
- `GET /v1/settings`, `POST /v1/settings/relay`, `POST /v1/settings/heartbeat` — operator-side config for the relay tunnel and heartbeat monitor.

## Webhooks

### Events

| Event | Fires when |
|---|---|
| `payment_intent.created` | Intent created |
| `payment_intent.succeeded` | Wallet notification matched the intent |
| `payment_intent.failed` | Reserved for future use |
| `payment_intent.canceled` | You canceled the intent |
| `payment_intent.expired` | TTL elapsed without a match |

### Headers

```
YayaPay-Signature: t=<unix_ts>,v1=<hex_hmac>
YayaPay-Event:     payment_intent.succeeded
Content-Type:      application/json
```

### Body

```json
{
  "id": "evt_qqFZgaa8KeJiw60r2iqDIqL9",
  "object": "event",
  "type": "payment_intent.succeeded",
  "createdAt": 1777684284451,
  "data": {
    "id": "pi_sY9xeel0VGLWEc6zkyh4iK3w",
    "amount": 1234,
    "currency": "PEN",
    "wallet": "YAPE",
    "status": "succeeded",
    "senderName": "Bob Test",
    "succeededAt": 1777684284437,
    "clientReferenceId": null,
    "...": "..."
  }
}
```

### Signature verification

Stripe-compatible scheme. The signed payload is `{timestamp}.{raw_body}`, signed with HMAC-SHA256 using your endpoint's `secret`.

```python
import hmac, hashlib

def verify(body: bytes, header: str, secret: str, tolerance_s: int = 300) -> bool:
    parts = dict(p.split("=", 1) for p in header.split(","))
    ts = int(parts["t"])
    if abs(time.time() - ts) > tolerance_s:
        return False  # replay window
    expected = hmac.new(
        secret.encode(),
        f"{ts}.".encode() + body,
        hashlib.sha256,
    ).hexdigest()
    return hmac.compare_digest(expected, parts["v1"])
```

```typescript
import { createHmac, timingSafeEqual } from "node:crypto";

export function verify(body: string, header: string, secret: string, toleranceSec = 300): boolean {
  const parts = Object.fromEntries(header.split(",").map(p => p.split("=", 2)));
  const ts = Number(parts.t);
  if (Math.abs(Date.now() / 1000 - ts) > toleranceSec) return false;
  const expected = createHmac("sha256", secret).update(`${ts}.${body}`).digest("hex");
  const a = Buffer.from(expected); const b = Buffer.from(parts.v1);
  return a.length === b.length && timingSafeEqual(a, b);
}
```

Hash the **raw bytes** of the request body, not a re-serialized JSON. If your framework parses the body before you can verify, you'll get the signature wrong.

### Delivery & retries

- Each delivery runs through Android `WorkManager` with `NetworkType.CONNECTED` constraint.
- On 2xx → marked delivered.
- On non-2xx or network error → retried with exponential backoff (5s, 25s, 125s, 625s).
- Returns 2xx and queue persistent across app restarts and reboots.
- **Treat your handler as idempotent.** Retries are possible if your endpoint times out or your response is lost.

## Error responses

```json
{ "error": { "type": "authentication_error", "message": "Invalid API key" } }
```

| HTTP | `type` | Meaning |
|---|---|---|
| 400 | `invalid_request_error` | Validation failure |
| 401 | `authentication_error` | Missing or invalid bearer |
| 404 | `invalid_request_error` | Resource not found |
| 429 | `rate_limit_error` | Per-key sliding window exceeded |
| 500 | `api_error` | Unhandled — check logcat on the phone |

## Wallet types

| Value | Wallet | Country |
|---|---|---|
| `YAPE` | Yape | Peru |
| `PLIN` | Plin | Peru |
| `NEQUI` | Nequi | Colombia |
| `DAVIPLATA` | Daviplata | Colombia |
| `MERCADOPAGO_MX` | MercadoPago | Mexico |
| `CODI_DIMO` | CoDi/DiMo | Mexico |
| `PIX_NUBANK` `PIX_ITAU` `PIX_BRADESCO` `PIX_INTER` | Pix (per bank) | Brazil |
| `MERCADOPAGO_AR` | MercadoPago | Argentina |
| `MERCADOPAGO_CL` | MercadoPago | Chile |

Currency is fixed per wallet (PEN for Peru, COP for Colombia, etc). All amounts are in the smallest unit (`smallestUnitFactor=100` for everything except CLP which is whole pesos).

## Worked example: WhatsApp access for agente.ceo

End-to-end, the loop you'd run for "user pays S/ X for one month of WhatsApp access":

```typescript
// 1. User in WhatsApp asks for access. Mint an intent with their phone in clientReferenceId.
const intent = await fetch(`${PHONE}/v1/payment_intents`, {
  method: "POST",
  headers: { Authorization: `Bearer ${YAYAPAY_KEY}`, "Content-Type": "application/json" },
  body: JSON.stringify({
    walletType: "YAPE",
    amount: 2900,                              // S/ 29.00
    recipientId: MY_YAPE_PHONE,                // your receiving Yape number
    clientReferenceId: customerWhatsappJid,    // e.g. "51999888777@s.whatsapp.net"
    description: "agente.ceo - 1 mes",
    idempotencyKey: `agente-${customerWhatsappJid}-${monthIso}`,
  }),
}).then(r => r.json());

// 2. Send the customer the deep link or QR.
await whatsapp.send(customerJid, `Paga aqui: ${intent.paymentLink}`);

// 3. Your webhook handler grants access on `payment_intent.succeeded`.
app.post("/webhooks/yayapay", express.raw({ type: "application/json" }), (req, res) => {
  if (!verify(req.body.toString(), req.headers["yayapay-signature"], WEBHOOK_SECRET)) {
    return res.status(401).end();
  }
  const event = JSON.parse(req.body.toString());
  if (event.type === "payment_intent.succeeded") {
    grantAccess(event.data.clientReferenceId, "1 month");
    // also: emit Nubefact boleta here, since the legal RUC is yours
  }
  res.json({ received: true });
});
```

`clientReferenceId` is the linchpin — embed your domain identifier there and your webhook handler doesn't need any other lookup.

## Operational caveats

- The phone is the gateway. If it dies, sleeps, or loses notification access, no `succeeded` events fire. Configure the heartbeat URL (`POST /v1/settings/heartbeat`) and alert when 2 consecutive heartbeats miss.
- Webhook delivery requires the phone to have internet. With no network, deliveries queue indefinitely (WorkManager constraint), then flush in order when connectivity returns. Customers may see paid-but-unactivated until you receive the queued webhook.
- Matching is by `(walletType, amount)` only. If two customers happen to send the same amount at the same time on the same wallet, the older intent wins. For high-volume merchants, jitter the amounts (`2900` → `2901, 2902, 2903...`) per intent so each is unique.
- Notification scraping for merchant payments is plausibly against Yape's ToS. The receiving Yape account is at risk of termination if abused at scale; keep volumes natural, don't advertise the integration.
- All "internal" routes (`/v1/test/*`, `/v1/settings/*`) are protected by the same Bearer auth as paying routes — there is no separate admin scope. Don't share your API key.
