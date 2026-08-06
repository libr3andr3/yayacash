#!/usr/bin/env node
/**
 * fake-machine.mjs — the ESP32 firmware, in software.
 * Speaks the exact machine.ino protocol against the LIVE yaya.cash backend:
 *   register {machineId, tenantId, apiKey} → registered / unlock / ping / error
 * Usage: node fake-machine.mjs <machineId> <tenantId> <apiKey>
 */
import { WebSocket } from "ws";

const [machineId, tenantId, apiKey] = process.argv.slice(2);
if (!machineId || !tenantId || !apiKey) {
  console.error("usage: node fake-machine.mjs <machineId> <tenantId> <apiKey>");
  process.exit(1);
}

const URL = process.env.YAYACASH_WS || "wss://yaya.cash/ws/machine";
const ws = new WebSocket(URL, { rejectUnauthorized: true });

let registered = false;
let unlockCount = 0;
const relay = { closed: true };

function closeRelay() {
  if (!relay.closed) {
    relay.closed = true;
    console.log(`[relay] OPEN -> CLOSED (fail-safe engaged)`);
    ws.send(JSON.stringify({ type: "status", state: "online" }));
  }
}

ws.on("open", () => {
  console.log(`[ws] connected ${URL}`);
  console.log(`[ws] -> register {machineId:${machineId}, tenantId:${tenantId}}`);
  ws.send(JSON.stringify({ type: "register", machineId, tenantId, apiKey }));
});

ws.on("message", (raw) => {
  const m = JSON.parse(raw.toString());
  switch (m.type) {
    case "registered":
      registered = true;
      console.log(`[ws] <- registered as ${m.machineId} — LIVE AND ROUTABLE`);
      ws.send(JSON.stringify({ type: "status", state: "online" }));
      break;
    case "unlock":
      unlockCount++;
      console.log(`[ws] <- UNLOCK session=${m.sessionId} duration=${m.durationSec}s`);
      relay.closed = false;
      console.log(`[relay] CLOSED — dispensing for ${m.durationSec}s (GPIO26 HIGH)`);
      ws.send(JSON.stringify({ type: "status", state: "playing" }));
      setTimeout(closeRelay, m.durationSec * 1000);
      break;
    case "ping":
      ws.send(JSON.stringify({ type: "pong" }));
      break;
    case "error":
      console.log(`[ws] <- ERROR: ${m.message} (socket stays OPEN — must re-register)`);
      registered = false;
      ws.send(JSON.stringify({ type: "register", machineId, tenantId, apiKey }));
      break;
    default:
      console.log(`[ws] <- ${raw}`);
  }
});

ws.on("close", () => {
  console.log(`[ws] closed (registered=${registered}, unlocks=${unlockCount})`);
  closeRelay();
});
ws.on("error", (e) => console.error("[ws] error:", e.message));
