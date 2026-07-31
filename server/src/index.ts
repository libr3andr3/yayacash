import express from "express";
import cookieParser from "cookie-parser";
import http from "node:http";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { attachWs } from "./machine-ws.js";
import { setWss } from "./routes.js";
import api from "./routes.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const app = express();
const server = http.createServer(app);

// Cookies for web sessions
app.use(cookieParser());

// Machine WebSocket
const wss = attachWs(server);
setWss(wss);

// Landing page
app.get("/", (_req, res) => {
  res.sendFile(path.join(__dirname, "..", "landing.html"));
});

// API docs
app.get("/docs", (_req, res) => {
  res.sendFile(path.join(__dirname, "..", "API.md"), {
    headers: { "Content-Type": "text/markdown; charset=utf-8" },
  });
});

// Web dashboard
app.get("/dashboard", (_req, res) => {
  res.sendFile(path.join(__dirname, "..", "dashboard.html"));
});

// REST API
app.use("/api", api);

const PORT = Number(process.env.PORT) || 3000;
server.listen(PORT, () => {
  console.log(`yaya.cash listening on http://0.0.0.0:${PORT}`);
  console.log(`  Landing:    http://0.0.0.0:${PORT}/`);
  console.log(`  Dashboard:  http://0.0.0.0:${PORT}/dashboard`);
  console.log(`  Docs:       http://0.0.0.0:${PORT}/docs`);
  console.log(`  REST API:   http://0.0.0.0:${PORT}/api`);
  console.log(`  Machine WS: ws://0.0.0.0:${PORT}/ws/machine`);
});
