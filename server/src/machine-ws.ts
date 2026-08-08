import { WebSocketServer, WebSocket } from "ws";
import type { Server } from "node:http";
import { db } from "./db.js";
import { verifyApiKey } from "./crypto.js";

interface MachineMessage {
  type: "register" | "status" | "pong";
  machineId?: string;
  tenantId?: string;
  apiKey?: string;
  state?: "idle" | "playing" | "error";
}

/** Payment context attached to an unlock, when the unlock came from a payment. */
export interface UnlockMeta {
  amount?: number;
  currency?: string;
  wallet?: string;
  senderName?: string | null;
}

/**
 * Machine registry. Keyed by machineId; the value is the ONE socket we consider
 * live for that machine. Anything not in here cannot receive an unlock.
 */
const machines = new Map<string, WebSocket>();

/** Sockets that have answered a ping since we last sent one. */
const alive = new WeakSet<WebSocket>();

/**
 * Verifying the machine's apiKey against the owning operator's key is the
 * correct behaviour, but it bricks any ESP32 that was flashed with a stale key.
 * Default is warn-only so a field unit is never locked out by a deploy; set
 * MACHINE_AUTH_STRICT=1 once every unit is flashed with a current key.
 *
 * It is NOT set in production, so a mismatched key logs a warning and registers
 * anyway.
 */
const STRICT_MACHINE_AUTH = process.env.MACHINE_AUTH_STRICT === "1";

function reject(ws: WebSocket, machineId: string | undefined, reason: string): void {
  // Registration failures used to be silent — the socket stayed open and
  // unregistered, which looks identical to "healthy" from the outside.
  console.warn(`[ws] register REJECTED machine=${machineId ?? "?"}: ${reason}`);
  ws.send(JSON.stringify({ type: "error", message: reason }));
}

export function attachWs(httpServer: Server): WebSocketServer {
  const wss = new WebSocketServer({ server: httpServer, path: "/ws/machine" });

  // Nothing is connected at boot, so any 'online' row is a leftover lie.
  const cleared = db.prepare("UPDATE machines SET status = 'offline', updated_at = ? WHERE status != 'offline'").run(
    Date.now(),
  );
  if (cleared.changes > 0) console.log(`[ws] Reset ${cleared.changes} stale machine(s) to offline on boot`);

  wss.on("connection", (ws) => {
    let machineId: string | null = null;
    alive.add(ws);

    ws.on("message", (raw) => {
      // Any inbound frame proves the peer is still there.
      alive.add(ws);

      let msg: MachineMessage;
      try {
        msg = JSON.parse(raw.toString());
      } catch {
        ws.send(JSON.stringify({ type: "error", message: "Invalid JSON" }));
        return;
      }

      switch (msg.type) {
        case "register": {
          if (!msg.machineId || !msg.tenantId || !msg.apiKey) {
            reject(ws, msg.machineId, "machineId, tenantId, and apiKey required");
            return;
          }

          // Resolve the machine and the operator who owns it, via the tenant.
          const machine = db
            .prepare(
              `SELECT m.id, m.tenant_id, t.active AS tenant_active, u.api_key_hash
                 FROM machines m
                 JOIN tenants t ON m.tenant_id = t.id
                 JOIN users u ON t.user_id = u.user_id
                WHERE m.machine_id = ?`,
            )
            .get(msg.machineId) as
            | { id: string; tenant_id: string; tenant_active: number; api_key_hash: string }
            | undefined;

          if (!machine) {
            reject(ws, msg.machineId, "Machine not found");
            return;
          }
          if (!machine.tenant_active) {
            // Should no longer happen: enroll now migrates machines instead of
            // orphaning them. Kept as a loud guard rather than a silent drop.
            reject(ws, msg.machineId, "Machine belongs to an inactive tenant — re-enroll the operator device");
            return;
          }
          if (machine.tenant_id !== msg.tenantId) {
            reject(ws, msg.machineId, "Tenant mismatch");
            return;
          }

          let keyOk = false;
          try {
            keyOk = verifyApiKey(msg.apiKey, machine.api_key_hash);
          } catch {
            keyOk = false;
          }
          if (!keyOk) {
            if (STRICT_MACHINE_AUTH) {
              reject(ws, msg.machineId, "Invalid apiKey");
              return;
            }
            console.warn(
              `[ws] machine=${msg.machineId} presented an apiKey that does not match its operator ` +
                `(accepted: MACHINE_AUTH_STRICT is off)`,
            );
          }

          // Evict a previous socket for this machine so two sockets never both
          // believe they own it.
          const previous = machines.get(msg.machineId);
          if (previous && previous !== ws) {
            console.log(`[ws] Replacing stale socket for ${msg.machineId}`);
            try {
              previous.terminate();
            } catch {
              /* already gone */
            }
          }

          machineId = msg.machineId;
          machines.set(machineId, ws);

          db.prepare("UPDATE machines SET status = 'online', last_seen_at = ?, updated_at = ? WHERE id = ?").run(
            Date.now(),
            Date.now(),
            machine.id,
          );

          console.log(`[ws] Machine registered: ${machineId} (tenant: ${msg.tenantId})`);
          ws.send(JSON.stringify({ type: "registered", machineId }));
          break;
        }

        case "status": {
          if (!machineId || !msg.state) return;
          const m = db.prepare("SELECT id FROM machines WHERE machine_id = ?").get(machineId) as
            | { id: string }
            | undefined;
          if (!m) return;

          const state = msg.state === "playing" ? "playing" : msg.state === "error" ? "error" : "online";
          db.prepare("UPDATE machines SET status = ?, last_seen_at = ?, updated_at = ? WHERE id = ?").run(
            state,
            Date.now(),
            Date.now(),
            m.id,
          );

          // The machine reporting it is done playing ends the session.
          if (state === "online") endActiveSessions(m.id, "completed");
          break;
        }

        case "pong": {
          // keepalive — machine is still there
          if (machineId) {
            const m = db.prepare("SELECT id FROM machines WHERE machine_id = ?").get(machineId) as
              | { id: string }
              | undefined;
            if (m) {
              db.prepare("UPDATE machines SET last_seen_at = ? WHERE id = ?").run(Date.now(), m.id);
            }
          }
          break;
        }
      }
    });

    const pingInterval = setInterval(() => {
      if (ws.readyState !== WebSocket.OPEN) {
        clearInterval(pingInterval);
        return;
      }
      // No reply since the last ping: the peer is gone but the socket never
      // saw a FIN (the normal ESP32 wifi-drop case). Kill it so the machine
      // stops looking online and unlocks stop being routed into the void.
      if (!alive.has(ws)) {
        console.warn(`[ws] No pong from ${machineId ?? "unregistered client"} — terminating dead socket`);
        try {
          ws.terminate();
        } catch {
          /* already gone */
        }
        clearInterval(pingInterval);
        return;
      }
      alive.delete(ws);
      ws.send(JSON.stringify({ type: "ping" }));
    }, 30_000);

    ws.on("close", () => {
      clearInterval(pingInterval);
      if (!machineId) return;

      // Only tear down state if THIS socket is still the live one. A late close
      // from a replaced socket must not unregister the machine that took over.
      if (machines.get(machineId) !== ws) {
        console.log(`[ws] Stale socket for ${machineId} closed (a newer one is live)`);
        return;
      }

      machines.delete(machineId);
      const m = db.prepare("SELECT id FROM machines WHERE machine_id = ?").get(machineId) as
        | { id: string }
        | undefined;
      if (m) {
        db.prepare("UPDATE machines SET status = 'offline', updated_at = ? WHERE id = ?").run(Date.now(), m.id);
        endActiveSessions(m.id, "aborted");
      }
      console.log(`[ws] Machine disconnected: ${machineId}`);
    });
  });

  console.log("[ws] Machine WebSocket server ready on /ws/machine");
  return wss;
}

/** Close out any session still marked active for a machine. */
export function endActiveSessions(machineRowId: string, status: "completed" | "aborted" | "expired"): void {
  db.prepare("UPDATE sessions SET status = ?, ended_at = ? WHERE machine_id = ? AND status = 'active'").run(
    status,
    Date.now(),
    machineRowId,
  );
}

/** True only if a live, registered socket actually accepted the frame. */
export function sendUnlock(
  machineId: string,
  sessionId: string,
  durationSec: number,
  meta: UnlockMeta = {},
): boolean {
  const ws = machines.get(machineId);
  if (!ws || ws.readyState !== WebSocket.OPEN) {
    console.warn(`[unlock] machine=${machineId} not connected — cannot deliver session ${sessionId}`);
    return false;
  }

  // The machine's only view of a sale is this frame. Without the payment
  // metadata the display can say that something was bought but never what
  // or by whom. Only keys with a real value are sent, so the firmware can
  // treat "absent" as "manual unlock, no payer" instead of printing blanks.
  //
  // NOTE: server/esp32/machine.ino reads sessionId and durationSec only. These
  // extra fields are sent and currently ignored by the firmware.
  const payload: Record<string, unknown> = { type: "unlock", sessionId, durationSec };
  if (typeof meta.amount === "number" && Number.isFinite(meta.amount)) payload.amount = meta.amount;
  if (meta.currency) payload.currency = meta.currency;
  if (meta.wallet) payload.wallet = meta.wallet;
  if (meta.senderName) payload.senderName = String(meta.senderName).slice(0, 64);

  ws.send(JSON.stringify(payload));
  console.log(
    `[unlock] machine=${machineId} session=${sessionId} duration=${durationSec}s` +
      (payload.amount !== undefined ? ` amount=${payload.currency ?? ""}${payload.amount}` : "") +
      (payload.senderName ? ` from="${payload.senderName}"` : "") +
      " delivered",
  );
  return true;
}

/** Is this machine currently registered and writable? */
export function isMachineLive(machineId: string): boolean {
  const ws = machines.get(machineId);
  return !!ws && ws.readyState === WebSocket.OPEN;
}
