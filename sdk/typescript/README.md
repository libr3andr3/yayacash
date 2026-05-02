# @yayapay/sdk

TypeScript client for the [YayaPay HTTP API](../../docs/API.md). Zero runtime dependencies — uses `node:crypto` and global `fetch` (Node ≥ 18).

## Install

For now, link locally:

```bash
cd sdk/typescript && npm install
# in your app:
npm install /path/to/yayapay/sdk/typescript
```

## Usage

```ts
import { YayaPay, yayapayWebhook } from "@yayapay/sdk";

const yp = new YayaPay({
  baseUrl: process.env.YAYAPAY_URL!,   // e.g. http://phone.local:8080 or your relay public URL
  apiKey: process.env.YAYAPAY_KEY!,
});

// Create an intent
const intent = await yp.paymentIntents.create({
  walletType: "YAPE",
  amount: 2900,                         // S/ 29.00 in centimos
  recipientId: process.env.MY_YAPE_PHONE!,
  clientReferenceId: customerJid,       // your domain ID — comes back on the webhook
  description: "agente.ceo - 1 mes",
  idempotencyKey: `agente-${customerJid}-${monthIso}`,
});

await whatsapp.send(customerJid, `Paga aqui: ${intent.paymentLink}`);
```

## Webhook handler (Express)

```ts
import express from "express";
import { yayapayWebhook } from "@yayapay/sdk";

const app = express();

// IMPORTANT: raw body parser BEFORE the JSON one, so the SDK can verify HMAC.
app.post(
  "/webhooks/yayapay",
  express.raw({ type: "application/json" }),
  yayapayWebhook(process.env.YAYAPAY_WEBHOOK_SECRET!, async (event) => {
    if (event.type === "payment_intent.succeeded") {
      const customerJid = event.data.clientReferenceId;
      await grantAccess(customerJid!, "1 month");
      // emit Nubefact boleta here too
    }
  })
);
```

The handler is the place to do work. Throwing returns 500 → YayaPay retries with exponential backoff (5s, 25s, 125s, 625s). Make your handler idempotent — duplicate deliveries are possible.

## Manual signature verification

If you're not on Express:

```ts
import { verifyWebhook } from "@yayapay/sdk";

// rawBody must be the unparsed Buffer or string — not a re-serialized JSON object.
try {
  const event = verifyWebhook(rawBody, headers["yayapay-signature"], SECRET);
  // ...
} catch (e) {
  // WebhookSignatureError — return 401
}
```

## API surface

```ts
yp.paymentIntents.create(params)
yp.paymentIntents.retrieve(id)
yp.paymentIntents.cancel(id)
yp.paymentIntents.list({ status?, walletType?, limit?, offset? })

yp.webhookEndpoints.create({ url, enabledEvents, description? })
yp.webhookEndpoints.list()
yp.webhookEndpoints.delete(id)

yp.wallets.list()
yp.health()

yp.test.simulateNotification({ walletType, senderName, amount, currency? })  // dev only
```

All methods reject with `YayaPayError` on non-2xx (`error.status`, `error.type`, `error.message`).
