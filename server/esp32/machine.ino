/*
 * yaya.cash Vending Machine — ESP32 firmware
 *
 * Connects to yaya.cash via WebSocket, registers as a machine,
 * listens for unlock commands, toggles a relay to enable play.
 *
 * Wiring (example):
 *   Relay IN → GPIO 26
 *   Status LED → GPIO 2 (built-in on most dev boards)
 *
 * Configure below or via build flags:
 *   WIFI_SSID, WIFI_PASS, YAYACASH_HOST, MACHINE_ID, TENANT_ID, API_KEY
 */

#include <WiFi.h>
#include <WebSocketsClient.h>
#include <ArduinoJson.h>

// ---------- configuration ----------
const char* WIFI_SSID     = "YOUR_WIFI";
const char* WIFI_PASS     = "YOUR_PASSWORD";
const char* YAYACASH_HOST = "yaya.cash";
const int   YAYACASH_PORT = 3000;
const char* YAYACASH_PATH = "/ws/machine";
const char* MACHINE_ID    = "machine-001";
const char* TENANT_ID     = "tnt_xxxxxxxx";
const char* API_KEY       = "ysk_xxxxxxxx";

// ---------- pins ----------
const int RELAY_PIN   = 26;  // relay control
const int STATUS_LED  = 2;   // built-in LED

// ---------- state ----------
enum State { IDLE, UNLOCKED, PLAYING };
State state = IDLE;
unsigned long unlockEnd = 0;
String currentSessionId;

WebSocketsClient ws;
unsigned long lastPing = 0;

// ---------- helpers ----------
void setRelay(bool on) {
  digitalWrite(RELAY_PIN, on ? HIGH : LOW);
}

void setLed(bool on) {
  digitalWrite(STATUS_LED, on ? HIGH : LOW);
}

void sendStatus(const char* st) {
  StaticJsonDocument<128> doc;
  doc["type"]  = "status";
  doc["state"] = st;
  String out;
  serializeJson(doc, out);
  ws.sendTXT(out);
}

// ---------- WebSocket events ----------
void onWsEvent(WStype_t type, uint8_t* payload, size_t length) {
  switch (type) {
    case WStype_CONNECTED:
      Serial.println("[ws] Connected to yaya.cash");
      // Register
      {
        StaticJsonDocument<256> doc;
        doc["type"]      = "register";
        doc["machineId"] = MACHINE_ID;
        doc["tenantId"]  = TENANT_ID;
        doc["apiKey"]    = API_KEY;
        String out;
        serializeJson(doc, out);
        ws.sendTXT(out);
      }
      break;

    case WStype_DISCONNECTED:
      Serial.println("[ws] Disconnected — will retry");
      state = IDLE;
      setRelay(false);
      break;

    case WStype_TEXT: {
      StaticJsonDocument<256> doc;
      DeserializationError err = deserializeJson(doc, payload, length);
      if (err) {
        Serial.printf("[ws] JSON parse error: %s\n", err.c_str());
        return;
      }

      const char* msgType = doc["type"];
      Serial.printf("[ws] <- %s\n", msgType);

      if (strcmp(msgType, "registered") == 0) {
        Serial.printf("[ws] Registered as %s\n", MACHINE_ID);
        sendStatus("online");
        setLed(true); // solid = online
      }
      else if (strcmp(msgType, "unlock") == 0) {
        const char* sId = doc["sessionId"];
        int duration = doc["durationSec"] | 180;
        Serial.printf("[ws] UNLOCK session=%s duration=%ds\n", sId, duration);

        currentSessionId = String(sId);
        state = UNLOCKED;
        unlockEnd = millis() + duration * 1000;
        setRelay(true);
        sendStatus("playing");

        // Blink LED while playing
        setLed(false);
      }
      else if (strcmp(msgType, "ping") == 0) {
        ws.sendTXT("{\"type\":\"pong\"}");
      }
      break;
    }

    case WStype_ERROR:
      Serial.printf("[ws] Error: %s\n", payload);
      break;

    default:
      break;
  }
}

// ---------- setup ----------
void setup() {
  Serial.begin(115200);
  pinMode(RELAY_PIN, OUTPUT);
  pinMode(STATUS_LED, OUTPUT);
  setRelay(false);
  setLed(false);

  Serial.printf("\n[yaya.cash] Machine: %s\n", MACHINE_ID);

  WiFi.begin(WIFI_SSID, WIFI_PASS);
  Serial.print("[wifi] Connecting");
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
  }
  Serial.printf("\n[wifi] Connected: %s\n", WiFi.localIP().toString().c_str());

  ws.begin(YAYACASH_HOST, YAYACASH_PORT, YAYACASH_PATH);
  ws.onEvent(onWsEvent);
  ws.setReconnectInterval(5000);
}

// ---------- loop ----------
void loop() {
  ws.loop();

  // Session timeout
  if (state == UNLOCKED || state == PLAYING) {
    if (millis() > unlockEnd) {
      Serial.println("[state] Session ended — locking");
      state = IDLE;
      setRelay(false);
      sendStatus("online");
      setLed(true); // solid = back to online
    }
  }

  // Blink LED while playing
  if (state == PLAYING) {
    static unsigned long lastBlink = 0;
    if (millis() - lastBlink > 500) {
      lastBlink = millis();
      setLed(!digitalRead(STATUS_LED));
    }
  }

  // Periodic ping (server also pings us)
  if (millis() - lastPing > 60_000) {
    lastPing = millis();
    if (ws.isConnected()) {
      ws.sendTXT("{\"type\":\"pong\"}");
    }
  }
}
