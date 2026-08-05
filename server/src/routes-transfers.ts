import { Router, json } from "express";
import { db } from "./db.js";
import { generateId } from "./crypto.js";
import { authMiddleware } from "./auth.js";
import { parseAmount, assertCurrency, assertIdentifier, sanitizeText } from "./validate.js";
import { moneyRateLimit } from "./ratelimit.js";

const transfers = Router();
transfers.use(json({ limit: "64kb" }));

transfers.post("", authMiddleware, moneyRateLimit, (req, res) => {
  if (!req.userId) {
    res.status(401).json({ error: { type: "unauthorized", message: "Not authenticated" } });
    return;
  }

  const { receiverId, amount, currency, description } = req.body as {
    receiverId?: string;
    amount?: number | string;
    currency?: string;
    description?: string;
  };

  const rid = assertIdentifier(receiverId, 32);
  if (!rid) {
    res.status(400).json({ error: { type: "invalid_request", message: "receiverId required" } });
    return;
  }
  if (rid.toLowerCase() === req.userId.trim().toLowerCase()) {
    res.status(400).json({ error: { type: "invalid_request", message: "Cannot transfer to yourself" } });
    return;
  }

  // Policy plane: strict amount parsing (no float sneaks), allowlisted currency.
  const parsed = parseAmount(amount);
  const curr = assertCurrency(currency);
  if (!parsed || !curr) {
    res.status(400).json({ error: { type: "invalid_request", message: "Invalid amount or currency" } });
    return;
  }

  const smallestUnits = parsed.units;

  let result: { txId: string; senderBalanceAfter: number };
  try {
    result = db.transaction(() => {
      const senderWallet = db
        .prepare("SELECT id, balance_cents FROM wallets WHERE user_id = ?")
        .get(req.userId) as { id: string; balance_cents: number } | undefined;

      if (!senderWallet) {
        throw new Error("NO_WALLET");
      }
      if (senderWallet.balance_cents < smallestUnits) {
        throw new Error("INSUFFICIENT_BALANCE");
      }

      const receiverUser = db
        .prepare("SELECT id FROM users WHERE user_id = ? AND active = 1")
        .get(rid) as { id: string } | undefined;

      if (!receiverUser) {
        throw new Error("RECEIVER_NOT_FOUND");
      }

      let receiverWalletId: string | undefined;
      const existingReceiverWallet = db
        .prepare("SELECT id FROM wallets WHERE user_id = ?")
        .get(rid) as { id: string } | undefined;

      if (!existingReceiverWallet) {
        const walletId = generateId("wal");
        db.prepare(`
          INSERT INTO wallets (id, user_id, balance_cents, currency_code, last_synced_at, created_at)
          VALUES (?, ?, 0, ?, ?, ?)
        `).run(walletId, rid, curr, Date.now(), Date.now());
        receiverWalletId = walletId;
      } else {
        receiverWalletId = existingReceiverWallet.id;
      }

      // Atomic guarded debit: the UPDATE itself checks the balance. If two
      // concurrent transfers race, one of them affects 0 rows and aborts —
      // the balance check above is a fast path, this is the guarantee.
      const debited = db
        .prepare(`UPDATE wallets SET balance_cents = balance_cents - ? WHERE id = ? AND balance_cents >= ?`)
        .run(smallestUnits, senderWallet.id, smallestUnits);
      if (debited.changes !== 1) {
        throw new Error("INSUFFICIENT_BALANCE");
      }

      db.prepare(`UPDATE wallets SET balance_cents = balance_cents + ? WHERE id = ?`)
        .run(smallestUnits, receiverWalletId!);

      const txId = generateId("txn");
      const now = Date.now();
      db.prepare(`
        INSERT INTO transfers (id, sender_user_id, receiver_user_id, amount_smallest_units, currency_code, description, status, created_at)
        VALUES (?, ?, ?, ?, ?, ?, 'COMPLETED', ?)
      `).run(txId, req.userId, rid, smallestUnits, curr, sanitizeText(description, 140), now);

      return { txId, senderBalanceAfter: senderWallet.balance_cents - smallestUnits };
    })();
  } catch (err: any) {
    if (err.message === "NO_WALLET") {
      return res.status(400).json({ error: { type: "wallet_not_found", message: "Sender wallet not found" } });
    }
    if (err.message === "INSUFFICIENT_BALANCE") {
      return res.status(400).json({ error: { type: "insufficient_balance", message: "Insufficient funds" } });
    }
    if (err.message === "RECEIVER_NOT_FOUND") {
      return res.status(404).json({ error: { type: "receiver_not_found", message: "Receiver account not found" } });
    }
    console.error("[transfers] Transaction failed:", err);
    return res.status(500).json({ error: { type: "internal_error", message: "Transfer failed" } });
  }

  res.status(201).json({
    id: result.txId,
    senderId: req.userId,
    receiverId: rid,
    amount: smallestUnits,
    currency: curr,
    status: "COMPLETED",
    createdAt: Date.now(),
  });
});

transfers.get("/history", authMiddleware, (req, res) => {
  if (!req.userId) {
    res.status(401).json({ error: { type: "unauthorized", message: "Not authenticated" } });
    return;
  }

  const limit = Math.min(Number(req.query.limit) || 50, 100);
  const offset = Number(req.query.offset) || 0;
  const type = req.query.type as "all" | "sent" | "received" | "pending";

  let query: string;
  const params: any[] = [];

  switch (type) {
    case "sent":
      query = `SELECT * FROM transfers WHERE sender_user_id = ? ORDER BY created_at DESC LIMIT ? OFFSET ?`;
      params.push(req.userId, limit, offset);
      break;
    case "received":
      query = `SELECT * FROM transfers WHERE receiver_user_id = ? ORDER BY created_at DESC LIMIT ? OFFSET ?`;
      params.push(req.userId, limit, offset);
      break;
    default:
      query = `SELECT * FROM transfers WHERE sender_user_id = ? OR receiver_user_id = ? ORDER BY created_at DESC LIMIT ? OFFSET ?`;
      params.push(req.userId, req.userId, limit, offset);
  }

  const transfers_data = db.prepare(query).all(...params);

  res.json({
    data: transfers_data,
    count: transfers_data.length,
    hasMore: transfers_data.length === limit,
  });
});

transfers.get("/:txId", authMiddleware, (req, res) => {
  if (!req.userId) {
    res.status(401).json({ error: { type: "unauthorized", message: "Not authenticated" } });
    return;
  }

  const tx = db
    .prepare("SELECT * FROM transfers WHERE id = ? AND (sender_user_id = ? OR receiver_user_id = ?)")
    .get(req.params.txId, req.userId, req.userId);

  if (!tx) {
    res.status(404).json({ error: { type: "not_found", message: "Transfer not found" } });
    return;
  }

  res.json(tx);
});

export default transfers;
