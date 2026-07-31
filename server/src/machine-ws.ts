import { WebSocketServer, WebSocket } from "ws";
import type { Server } from "node:http";
import { db } from "./db.js";

interface MachineMessage {
  type: "register" | "status" | "pong";
  machineId?: string;
  tenantId?: string;
  apiKey?: string;
  state?: "idle" | "playing" | "error";
}

const machines = new Map<string, WebSocket>(); // machineId → ws

export function attachWs(httpServer: Server): WebSocketServer {
  const wss = new WebSocketServer({ server: httpServer, path: "/ws/machine" });

  wss.on("connection", (ws) => {
    let machineId: string | null = null;

    ws.on("message", (raw) => {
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
            ws.send(JSON.stringify({ type: "error", message: "machineId, tenantId, and apiKey required" }));
            return;
          }

          // Verify machine belongs to an active tenant
          const machine = db
            .prepare(
              `SELECT m.id, m.tenant_id FROM machines m
               JOIN tenants t ON m.tenant_id = t.id
               WHERE m.machine_id = ? AND t.active = 1`,
            )
            .get(msg.machineId) as { id: string; tenant_id: string } | undefined;

          if (!machine || machine.tenant_id !== msg.tenantId) {
            ws.send(JSON.stringify({ type: "error", message: "Machine not found or tenant mismatch" }));
            return;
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

    ws.on("close", () => {
      if (machineId) {
        machines.delete(machineId);
        const m = db.prepare("SELECT id FROM machines WHERE machine_id = ?").get(machineId) as
          | { id: string }
          | undefined;
        if (m) {
          db.prepare("UPDATE machines SET status = 'offline', updated_at = ? WHERE id = ?").run(Date.now(), m.id);
        }
        console.log(`[ws] Machine disconnected: ${machineId}`);
      }
    });

    // Send ping every 30s
    const pingInterval = setInterval(() => {
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(JSON.stringify({ type: "ping" }));
      } else {
        clearInterval(pingInterval);
      }
    }, 30_000);

    ws.on("close", () => clearInterval(pingInterval));
  });

  console.log("[ws] Machine WebSocket server ready on /ws/machine");
  return wss;
}

export function sendUnlock(machineId: string, sessionId: string, durationSec: number): boolean {
  const ws = machines.get(machineId);
  if (!ws || ws.readyState !== WebSocket.OPEN) return false;

  ws.send(
    JSON.stringify({
      type: "unlock",
      sessionId,
      durationSec,
    }),
  );
  return true;
}
