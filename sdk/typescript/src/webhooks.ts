import { createHmac, timingSafeEqual } from "node:crypto";
import type { WebhookEvent } from "./types.js";

export class WebhookSignatureError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "WebhookSignatureError";
  }
}

/**
 * Verify a YayaPay webhook signature.
 *
 * IMPORTANT: pass the **raw request body bytes (or the exact original string)**.
 * If you re-serialize parsed JSON, key ordering or whitespace differences will
 * make the HMAC mismatch — even though the JSON is "the same".
 *
 * @returns the parsed event on success
 * @throws WebhookSignatureError on any failure (missing header, bad timestamp,
 *         outside tolerance window, or HMAC mismatch)
 */
export function verifyWebhook<T extends WebhookEvent = WebhookEvent>(
  rawBody: string | Buffer,
  signatureHeader: string | undefined,
  secret: string,
  toleranceSeconds = 300,
): T {
  if (!signatureHeader) {
    throw new WebhookSignatureError("Missing YayaPay-Signature header");
  }
  const parts: Record<string, string> = {};
  for (const piece of signatureHeader.split(",")) {
    const idx = piece.indexOf("=");
    if (idx === -1) continue;
    parts[piece.slice(0, idx).trim()] = piece.slice(idx + 1).trim();
  }
  const tStr = parts["t"];
  const v1 = parts["v1"];
  if (!tStr || !v1) throw new WebhookSignatureError("Malformed signature header");

  const ts = Number(tStr);
  if (!Number.isFinite(ts)) throw new WebhookSignatureError("Invalid timestamp");
  if (Math.abs(Date.now() / 1000 - ts) > toleranceSeconds) {
    throw new WebhookSignatureError("Signature outside tolerance window");
  }

  const bodyBuf = typeof rawBody === "string" ? Buffer.from(rawBody, "utf8") : rawBody;
  const signedPayload = Buffer.concat([Buffer.from(`${ts}.`, "utf8"), bodyBuf]);
  const expected = createHmac("sha256", secret).update(signedPayload).digest("hex");

  const a = Buffer.from(expected, "utf8");
  const b = Buffer.from(v1, "utf8");
  if (a.length !== b.length || !timingSafeEqual(a, b)) {
    throw new WebhookSignatureError("Signature mismatch");
  }

  return JSON.parse(bodyBuf.toString("utf8")) as T;
}

/**
 * Express middleware factory. Mount BEFORE any JSON body parser, and feed it
 * `express.raw({ type: 'application/json' })` so the raw bytes survive.
 *
 *   app.post(
 *     "/webhooks/yayapay",
 *     express.raw({ type: "application/json" }),
 *     yayapayWebhook(SECRET, async (event) => { ... })
 *   );
 *
 * The handler receives the parsed event. Throwing aborts with 500 (which will
 * cause YayaPay to retry — make handlers idempotent). Returning normally → 200.
 */
export function yayapayWebhook<T extends WebhookEvent = WebhookEvent>(
  secret: string,
  handler: (event: T) => Promise<void> | void,
  opts: { toleranceSeconds?: number } = {},
) {
  // Loosely typed to avoid a hard dep on @types/express.
  return async (req: any, res: any, _next: any): Promise<void> => {
    const sig = req.headers["yayapay-signature"];
    const sigStr = Array.isArray(sig) ? sig[0] : sig;
    let event: T;
    try {
      // express.raw leaves req.body as a Buffer
      event = verifyWebhook<T>(req.body, sigStr, secret, opts.toleranceSeconds);
    } catch (e) {
      res.status(401).json({ error: (e as Error).message });
      return;
    }
    try {
      await handler(event);
      res.status(200).json({ received: true });
    } catch (e) {
      // 5xx → YayaPay retries with backoff
      res.status(500).json({ error: (e as Error).message });
    }
  };
}
