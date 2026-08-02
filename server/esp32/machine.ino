/*
 * yaya.cash Vending Machine — ESP32 firmware
 * ------------------------------------------
 * Holds one WebSocket to the yaya.cash backend, proves who it is, then waits
 * to be told to unlock. It never sees a payment and never talks to the phone.
 *
 *   phone detects payment --HTTP--> backend --WebSocket--> this board --> relay
 *
 * Protocol (every frame is JSON with a "type"):
 *
 *   out  register  {machineId, tenantId, apiKey}   immediately on connect
 *   out  status    {state: online|playing|error}   on every state change
 *   out  pong      {}                              in reply to ping
 *   in   registered{machineId}                     you are live and routable
 *   in   unlock    {sessionId, durationSec}        DISPENSE NOW
 *   in   ping      {}                              keepalive, every 30s
 *   in   error     {message}                       something was refused
 *
 * Things that are easy to get wrong and will bite you:
 *   - A rejected register leaves the socket OPEN. Ignore the error frame and
 *     you sit there connected and permanently deaf, looking perfectly healthy.
 *   - Registration is per-socket. Every reconnect means registering again.
 *   - Miss pongs and the server reaps you mid-session.
 *   - millis() rolls over after ~49 days. Compare with subtraction, never `>`,
 *     or a machine can latch its relay on forever.
 *
 * Libraries (Arduino IDE → Library Manager):
 *   WebSockets   by Markus Sattler   (>= 2.4)
 *   ArduinoJson  by Benoit Blanchon  (6.x — StaticJsonDocument API)
 * Board: "ESP32 Dev Module". Serial monitor: 115200.
 */

#include <WiFi.h>
#include <WebSocketsClient.h>
#include <ArduinoJson.h>

// ─────────────────────────── configuration ───────────────────────────
// Override any of these with -D build flags instead of editing the file.

#ifndef WIFI_SSID
#define WIFI_SSID     "YOUR_WIFI"
#endif
#ifndef WIFI_PASS
#define WIFI_PASS     "YOUR_PASSWORD"
#endif

// The machine's own name. Yours to choose; must match what you registered via
// POST /api/machines.
#ifndef MACHINE_ID
#define MACHINE_ID    "machine-001"
#endif

// From GET /api/tenants/me — must be the operator's ACTIVE tenant.
#ifndef TENANT_ID
#define TENANT_ID     "tnt_xxxxxxxx"
#endif

// The operator's API key. Keep this current: with MACHINE_AUTH_STRICT=1 on the
// backend a stale key is refused outright rather than warned about.
#ifndef API_KEY
#define API_KEY       "ysk_xxxxxxxx"
#endif

// yaya.cash terminates TLS at the edge proxy. The Node process listens on 3001
// but nothing outside the host can reach it — 443 is the only way in.
#ifndef YAYACASH_HOST
#define YAYACASH_HOST "yaya.cash"
#endif
#ifndef YAYACASH_PORT
#define YAYACASH_PORT 443
#endif
#ifndef YAYACASH_PATH
#define YAYACASH_PATH "/ws/machine"
#endif

// ─────────────────────────── pins ───────────────────────────
static const int RELAY_PIN  = 26;
static const int STATUS_LED = 2;   // built-in on most dev boards

/*
 * MOST BLUE RELAY BOARDS ARE ACTIVE-LOW: the coil closes when IN is pulled to
 * GND. If yours is one of those and this stays `true`, the machine dispenses
 * continuously while idle and locks when it should open. Check before wiring
 * it to anything that takes money.
 */
static const bool RELAY_ACTIVE_HIGH = true;

// Never leave the relay closed longer than this, whatever the server says.
static const unsigned long MAX_UNLOCK_MS = 15UL * 60UL * 1000UL;

// ─────────────────────────── timing ───────────────────────────
static const unsigned long REGISTER_RETRY_MS   = 15000;
static const unsigned long WIFI_RETRY_MS       = 5000;
static const unsigned long STATUS_HEARTBEAT_MS = 60000;
static const unsigned long WS_RECONNECT_MS     = 5000;

// ─────────────────────────── state ───────────────────────────
enum MachineState { IDLE, PLAYING };

static MachineState state = IDLE;
static bool  wsConnected  = false;
static bool  registered   = false;

static unsigned long unlockEnd          = 0;
static unsigned long lastRegisterTry    = 0;
static unsigned long lastWifiTry        = 0;
static unsigned long lastStatusSent     = 0;
static unsigned long lastLedToggle      = 0;
static bool          ledOn              = false;

static String currentSessionId;

WebSocketsClient ws;

// Rollover-safe "has this deadline passed?".
static inline bool due(unsigned long deadline) {
  return (long)(millis() - deadline) >= 0;
}

// ─────────────────────────── outputs ───────────────────────────

static void setRelay(bool closed) {
  digitalWrite(RELAY_PIN, (closed == RELAY_ACTIVE_HIGH) ? HIGH : LOW);
}

static void setLed(bool on) {
  ledOn = on;
  digitalWrite(STATUS_LED, on ? HIGH : LOW);
}

/*
 * The LED is the only diagnostic on a deployed machine, so each state gets a
 * distinct pattern:
 *   off            no wifi
 *   fast blink     wifi up, not connected / not registered  (check serial)
 *   solid          registered and idle — ready to take money
 *   slow blink     dispensing
 */
static void updateLed() {
  unsigned long interval;

  if (WiFi.status() != WL_CONNECTED) { setLed(false); return; }
  if (!registered)                   interval = 150;
  else if (state == PLAYING)         interval = 500;
  else                               { setLed(true); return; }

  if (millis() - lastLedToggle >= interval) {
    lastLedToggle = millis();
    setLed(!ledOn);
  }
}

/** Drop the relay and go back to idle. Safe to call from anywhere. */
static void lockDown(const char* why) {
  if (state == PLAYING) Serial.printf("[state] Locking: %s\n", why);
  state = IDLE;
  currentSessionId = "";
  setRelay(false);
}

// ─────────────────────────── protocol ───────────────────────────

static void sendStatus(const char* st) {
  if (!wsConnected) return;
  StaticJsonDocument<128> doc;
  doc["type"]  = "status";
  doc["state"] = st;
  String out;
  serializeJson(doc, out);
  ws.sendTXT(out);
  lastStatusSent = millis();
}

static void sendRegister() {
  if (!wsConnected) return;
  StaticJsonDocument<256> doc;
  doc["type"]      = "register";
  doc["machineId"] = MACHINE_ID;
  doc["tenantId"]  = TENANT_ID;
  doc["apiKey"]    = API_KEY;
  String out;
  serializeJson(doc, out);
  ws.sendTXT(out);
  lastRegisterTry = millis();
  Serial.println("[ws] -> register");
}

static void handleUnlock(const JsonDocument& doc) {
  const char* sid = doc["sessionId"] | "";
  long duration   = doc["durationSec"] | 180L;

  if (duration <= 0) {
    Serial.printf("[ws] Ignoring unlock with duration %ld\n", duration);
    return;
  }

  unsigned long durationMs = (unsigned long)duration * 1000UL;
  if (durationMs > MAX_UNLOCK_MS) {
    Serial.printf("[ws] Clamping %lus unlock to the %lus ceiling\n",
                  (unsigned long)duration, MAX_UNLOCK_MS / 1000UL);
    durationMs = MAX_UNLOCK_MS;
  }

  // A second unlock while already playing extends rather than restarts, so a
  // duplicate frame cannot cut a customer's time short.
  unsigned long newEnd = millis() + durationMs;
  if (state == PLAYING && (long)(newEnd - unlockEnd) < 0) newEnd = unlockEnd;

  currentSessionId = String(sid);
  unlockEnd = newEnd;
  state = PLAYING;
  setRelay(true);

  Serial.printf("[ws] UNLOCK session=%s duration=%lds\n", sid, duration);
  sendStatus("playing");
}

static void onWsMessage(uint8_t* payload, size_t length) {
  StaticJsonDocument<512> doc;
  DeserializationError err = deserializeJson(doc, payload, length);
  if (err) {
    Serial.printf("[ws] JSON parse error: %s\n", err.c_str());
    return;
  }

  const char* type = doc["type"];
  if (type == nullptr) {
    Serial.println("[ws] Frame with no type — ignoring");
    return;
  }

  if (strcmp(type, "ping") == 0) {
    // Answer immediately. The server reaps sockets that miss a pong.
    ws.sendTXT("{\"type\":\"pong\"}");
    return;
  }

  Serial.printf("[ws] <- %s\n", type);

  if (strcmp(type, "registered") == 0) {
    registered = true;
    Serial.printf("[ws] Registered as %s\n", MACHINE_ID);
    sendStatus(state == PLAYING ? "playing" : "online");
  }
  else if (strcmp(type, "unlock") == 0) {
    if (!registered) {
      // Shouldn't happen; the server only routes to registered machines.
      Serial.println("[ws] Unlock while unregistered — ignoring");
      return;
    }
    handleUnlock(doc);
  }
  else if (strcmp(type, "error") == 0) {
    const char* msg = doc["message"] | "unknown";
    Serial.printf("[ws] SERVER ERROR: %s\n", msg);
    // Almost always a refused registration. Stay unregistered so the retry in
    // loop() keeps trying instead of us sitting here connected and deaf.
    registered = false;
    lastRegisterTry = millis();
  }
  else {
    Serial.printf("[ws] Unknown frame type '%s' — ignoring\n", type);
  }
}

static void onWsEvent(WStype_t type, uint8_t* payload, size_t length) {
  switch (type) {
    case WStype_CONNECTED:
      wsConnected = true;
      registered  = false;
      Serial.println("[ws] Connected to yaya.cash");
      sendRegister();
      break;

    case WStype_DISCONNECTED:
      wsConnected = false;
      registered  = false;
      Serial.println("[ws] Disconnected — will retry");
      // Fail safe: a machine that cannot be told to stop must not be dispensing.
      lockDown("connection lost");
      break;

    case WStype_TEXT:
      onWsMessage(payload, length);
      break;

    case WStype_ERROR:
      Serial.println("[ws] Socket error");
      break;

    default:
      break;
  }
}

// ─────────────────────────── wifi ───────────────────────────

/*
 * Non-blocking. The original sketch spun in `while (WiFi.status() != ...)`
 * inside setup(), so a board that powered up before its access point never
 * booted at all.
 */
static void serviceWifi() {
  if (WiFi.status() == WL_CONNECTED) return;

  if (millis() - lastWifiTry < WIFI_RETRY_MS) return;
  lastWifiTry = millis();

  Serial.println("[wifi] Not connected — reconnecting");
  WiFi.disconnect();
  WiFi.begin(WIFI_SSID, WIFI_PASS);
}

// ─────────────────────────── lifecycle ───────────────────────────

void setup() {
  Serial.begin(115200);
  delay(100);

  // Relay first, before anything can go wrong, so a crash loop cannot leave a
  // machine dispensing.
  pinMode(RELAY_PIN, OUTPUT);
  setRelay(false);
  pinMode(STATUS_LED, OUTPUT);
  setLed(false);

  Serial.printf("\n[yaya.cash] machine=%s tenant=%s\n", MACHINE_ID, TENANT_ID);
  Serial.printf("[yaya.cash] endpoint=wss://%s:%d%s\n",
                YAYACASH_HOST, YAYACASH_PORT, YAYACASH_PATH);

  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.setSleep(false);   // wifi power save adds seconds of latency to unlocks
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  lastWifiTry = millis();

  ws.beginSSL(YAYACASH_HOST, YAYACASH_PORT, YAYACASH_PATH);
  ws.onEvent(onWsEvent);
  ws.setReconnectInterval(WS_RECONNECT_MS);
  // Drop a half-open link rather than sitting on it: ping every 15s, expect a
  // reply within 3s, give up after 2 misses.
  ws.enableHeartbeat(15000, 3000, 2);
}

void loop() {
  serviceWifi();
  ws.loop();

  // End of play. The server expires the session on its side too, but this board
  // owns the relay and must not depend on the network to close it.
  if (state == PLAYING && due(unlockEnd)) {
    lockDown("session ended");
    sendStatus("online");
  }

  // Connected but the server refused us — keep asking.
  if (wsConnected && !registered && millis() - lastRegisterTry >= REGISTER_RETRY_MS) {
    Serial.println("[ws] Still unregistered — retrying");
    sendRegister();
  }

  // Periodic status so last_seen_at stays fresh even through quiet spells.
  if (registered && millis() - lastStatusSent >= STATUS_HEARTBEAT_MS) {
    sendStatus(state == PLAYING ? "playing" : "online");
  }

  updateLed();
}
