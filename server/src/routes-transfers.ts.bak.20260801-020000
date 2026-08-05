import { Router, json } from "express";
import { db } from "./db.js";
import { generateId } from "./crypto.js";
import { authMiddleware } from "./auth.js";

const transfers = Router();
transfers.use(json());

/**
 * Create a P2P transfer between two users on the yaya.cash platform.
 */
transfers.post("", authMiddleware, (req, res) => {
  if (!req.userId) {
    res.status(401).json({ error: { type: "unauthorized", message: "Not authenticated" } });
    return;
  }

  const { receiverId, amount, currency, description } = req.body as {
    receiverId?: string;
    amount?: number;
    currency?: string;
    description?: string;
  };

  // ── Validation ──────────────────────────────────────────────
  if (!receiverId?.trim()) {
    res.status(400).json({ error: { type: "invalid_request", message: "receiverId required" } });
    return;
  }
  if (receiverId.trim().toLowerCase() === req.userId.trim().toLowerCase()) {
    res.status(400).json({ error: { type: "invalid_request", message: "Cannot transfer to yourself" } });
    return;
  }
  if (!amount || amount <= 0) {
    res.status(400).json({ error: { type: "invalid_request", message: "amount must be > 0" } });
    return;
  }
  if (!currency) {
    res.status(400).json({ error: { type: "invalid_request", message: "currency required (e.g. USD)" } });
    return;
  }

  // Convert dollars to cents if needed (user sends $1 meaning 100 cents)
  const smallestUnits = Math.round(amount * 100);

  // Use a single transaction for atomicity
  let result: { txId: string; senderBalanceAfter: number };
  try {
    result = db.transaction(() => {
      // 1. Validate sender has enough balance
      const senderWallet = db
        .prepare("SELECT id, balance_cents FROM wallets WHERE user_id = ?")
        .get(req.userId) as { id: string; balance_cents: number } | undefined;

      if (!senderWallet) {
        throw new Error("NO_WALLET");
      }
      if (senderWallet.balance_cents < smallestUnits) {
        throw new Error("INSUFFICIENT_BALANCE");
      }

      // 2. Validate receiver exists
      const receiverUser = db
        .prepare("SELECT id FROM users WHERE user_id = ? AND active = 1")
        .get(receiverId) as { id: string } | undefined;

      if (!receiverUser) {
        throw new Error("RECEIVER_NOT_FOUND");
      }

      // 3. Create or get receiver wallet
      let receiverWalletId: string | undefined;
      const existingReceiverWallet = db
        .prepare("SELECT id FROM wallets WHERE user_id = ?")
        .get(receiverId) as { id: string } | undefined;

      if (!existingReceiverWallet) {
        const walletId = generateId("wal");
        db.prepare(`
          INSERT INTO wallets (id, user_id, balance_cents, currency_code, last_synced_at, created_at)
          VALUES (?, ?, 0, ?, ?, ?)
        `).run(walletId, receiverId, currency.toUpperCase(), Date.now(), Date.now());
        receiverWalletId = walletId;
      } else {
        receiverWalletId = existingReceiverWallet.id;
      }

      // 4. Deduct sender
      db.prepare(`UPDATE wallets SET balance_cents = balance_cents - ? WHERE id = ?`)
        .run(smallestUnits, senderWallet.id);

      // 5. Credit receiver
      db.prepare(`UPDATE wallets SET balance_cents = balance_cents + ? WHERE id = ?`)
        .run(smallestUnits, receiverWalletId!);

      // 6. Create transfer record
      const txId = generateId("txn");
      const now = Date.now();
      db.prepare(`
        INSERT INTO transfers (id, sender_user_id, receiver_user_id, amount_smallest_units, currency_code, description, status, created_at)
        VALUES (?, ?, ?, ?, ?, ?, 'COMPLETED', ?)
      `).run(txId, req.userId, receiverId, smallestUnits, currency.toUpperCase(), description ?? null, now);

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
    receiverId,
    amount: smallestUnits, // in smallest units
    currency: currency.toUpperCase(),
    status: "COMPLETED",
    createdAt: Date.now(),
  });
});

/**
 * Get transfer history for the authenticated user.
 */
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

/**
 * Get a specific transfer by ID.
 */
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
