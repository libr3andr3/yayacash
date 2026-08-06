import { WebSocketServer, WebSocket } from "ws";
import type { Server } from "node:http";
import { db } from "./db.js";
import { verifyApiKey } from "./crypto.js";
import { WsRegisterThrottle } from "./ratelimit.js";

interface MachineMessage {
  type: "register" | "status" | "pong";
  machineId?: string;
  tenantId?: string;
  apiKey?: string;
  state?: "idle" | "playing" | "error";
}

const machines = new Map<string, WebSocket>();

const alive = new WeakSet<WebSocket>();

const STRICT_MACHINE_AUTH = process.env.MACHINE_AUTH_STRICT === "1";

function reject(ws: WebSocket, machineId: string | undefined, reason: string): void {
  console.warn(`[ws] register REJECTED machine=${machineId ?? "?"}: ${reason}`);
  ws.send(JSON.stringify({ type: "error", message: reason }));
}

export function attachWs(httpServer: Server): WebSocketServer {
  const wss = new WebSocketServer({ server: httpServer, path: "/ws/machine" });

  const cleared = db.prepare("UPDATE machines SET status = 'offline', updated_at = ? WHERE status != 'offline'").run(
    Date.now(),
  );
  if (cleared.changes > 0) console.log(`[ws] Reset ${cleared.changes} stale machine(s) to offline on boot`);

  wss.on("connection", (ws) => {
    let machineId: string | null = null;
    const registerThrottle = new WsRegisterThrottle();
    alive.add(ws);

    ws.on("message", (raw) => {
      alive.add(ws);

      // Bound frame size: a hostile or broken client can send megabyte
      // payloads and JSON.parse burns CPU on every one. 4KB is generous
      // for a protocol whose biggest frame is ~200 bytes.
      const rawStr = raw.toString();
      if (rawStr.length > 4096) {
        ws.send(JSON.stringify({ type: "error", message: "Frame too large" }));
        return;
      }

      let msg: MachineMessage;
      try {
        msg = JSON.parse(rawStr);
      } catch {
        ws.send(JSON.stringify({ type: "error", message: "Invalid JSON" }));
        return;
      }

      switch (msg.type) {
        case "register": {
          // Throttle register attempts per socket. A client that can't
          // register in 5 tries over 10s is misconfigured or hostile —
          // cut it before it can brute-force apiKeys.
          if (!registerThrottle.allow()) {
            console.warn(`[ws] register throttle exceeded — terminating ${msg.machineId ?? "unknown"}`);
            try { ws.terminate(); } catch {}
            return;
          }

          if (!msg.machineId || !msg.tenantId || !msg.apiKey) {
            reject(ws, msg.machineId, "machineId, tenantId, and apiKey required");
            return;
          }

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

          const previous = machines.get(msg.machineId);
          if (previous && previous !== ws) {
            // Socket-replacement guard: only the legitimate machine should
            // ever reconnect. If the old socket is still OPEN and answering
            // pings, a replacement attempt is likely an attacker holding a
            // leaked apiKey trying to hijack the unlock channel. Refuse it
            // and alert — the real machine keeps its session.
            if (previous.readyState === WebSocket.OPEN && alive.has(previous)) {
              console.error(
                `[ws] HIJACK ATTEMPT on ${msg.machineId}: live socket exists, ` +
                `replacement refused. Rotate this operator's apiKey.`,
              );
              reject(ws, msg.machineId, "Machine already connected");
              return;
            }
            console.log(`[ws] Replacing stale socket for ${msg.machineId}`);
            try {
              previous.terminate();
            } catch {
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

          if (state === "online") endActiveSessions(m.id, "completed");
          break;
        }

        case "pong": {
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
      if (!alive.has(ws)) {
        console.warn(`[ws] No pong from ${machineId ?? "unregistered client"} — terminating dead socket`);
        try {
          ws.terminate();
        } catch {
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

export function endActiveSessions(machineRowId: string, status: "completed" | "aborted" | "expired"): void {
  db.prepare("UPDATE sessions SET status = ?, ended_at = ? WHERE machine_id = ? AND status = 'active'").run(
    status,
    Date.now(),
    machineRowId,
  );
}

export function sendUnlock(machineId: string, sessionId: string, durationSec: number): boolean {
  const ws = machines.get(machineId);
  if (!ws || ws.readyState !== WebSocket.OPEN) {
    console.warn(`[unlock] machine=${machineId} not connected — cannot deliver session ${sessionId}`);
    return false;
  }

  ws.send(JSON.stringify({ type: "unlock", sessionId, durationSec }));
  console.log(`[unlock] machine=${machineId} session=${sessionId} duration=${durationSec}s delivered`);
  return true;
}

export function isMachineLive(machineId: string): boolean {
  const ws = machines.get(machineId);
  return !!ws && ws.readyState === WebSocket.OPEN;
}
