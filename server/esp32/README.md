# Firmware ESP32 de la máquina

Todo lo necesario para poner una placa a dispensar, y cómo modificar el sketch
sin romper el contrato del que depende el backend.

El sketch es [`machine.ino`](machine.ino).

---

## Qué hace realmente esta placa

Mantiene un WebSocket abierto contra yaya.cash, demuestra quién es, y espera a
que le ordenen abrir. Nada más. Nunca ve un pago, nunca habla con el teléfono y
nunca decide nada sobre dinero.

```
el cliente paga con Yape/Plin/Nequi/Pix
      ↓
el Android del operador lee la notificación de la billetera
      ↓  HTTPS  POST /api/payments
backend de yaya.cash
      ↓  WebSocket  {"type":"unlock","sessionId":"…","durationSec":180}
esta placa  →  el relé cierra durante durationSec  →  el cliente juega
```

La regla que explica casi todas las fallas: **el backend solo envía unlocks a
una máquina que se registró con éxito sobre un socket vivo.** Estar conectado no
alcanza. Una placa conectada pero sin registrar se ve perfectamente sana desde
afuera y no va a recibir nada nunca.

---

## 1. Configurar tres valores

Al inicio de `machine.ino`:

```cpp
#define MACHINE_ID    "machine-001"   // lo eliges tú
#define TENANT_ID     "tnt_xxxxxxxx"  // el tenant ACTIVO del operador
#define API_KEY       "ysk_xxxxxxxx"  // la API key del operador
```

Y el WiFi:

```cpp
#define WIFI_SSID     "TU_WIFI"
#define WIFI_PASS     "TU_PASSWORD"
```

### De dónde salen los valores

Primero necesitas la API key del operador (del setup de la app, o de
`POST /api/auth/login`).

```bash
export KEY=ysk_tu_key_aqui

# tenantId, más todas las máquinas ya registradas en la cuenta
curl -H "Authorization: Bearer $KEY" https://yaya.cash/api/tenants/me
```

El `tenants[0].id` de esa respuesta es tu `TENANT_ID`. **Tiene que ser el tenant
activo**: una máquina colgada de uno viejo es rechazada.

Si la máquina todavía no existe, créala:

```bash
curl -X POST https://yaya.cash/api/machines \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -d '{"machineId":"machine-002","name":"Arcade #2","location":"Tienda"}'
```

> Son dos ids distintos y es fácil confundirlos:
> `machineId` (`machine-002`) es el nombre que elegiste y lo que envía el firmware.
> `id` (`mch_a1b2…`) es la fila en la base de datos y lo que reciben las URLs
> REST. Ver §5.

---

## 2. Compilar y flashear

Toolchain verificado — usa estas versiones:

| Componente | Versión |
|---|---|
| `esp32` de Espressif Systems | 3.3.2 |
| `WebSockets` de Markus Sattler | 2.6.1 |
| `ArduinoJson` de Benoit Blanchon | **6.x** (6.21.5) |

ArduinoJson 6, no 7 — el sketch usa la API `StaticJsonDocument`.

**Arduino IDE:** placa "ESP32 Dev Module", monitor serial a **115200**.

**Por línea de comandos:**

```bash
arduino-cli core install esp32:esp32@3.3.2 \
  --additional-urls https://espressif.github.io/arduino-esp32/package_esp32_index.json
arduino-cli lib install "WebSockets@2.6.1" "ArduinoJson@6.21.5"

arduino-cli compile --fqbn esp32:esp32:esp32 server/esp32
arduino-cli upload  --fqbn esp32:esp32:esp32 -p /dev/ttyUSB0 server/esp32
```

Ocupa alrededor del 82% de la memoria de programa. Si agregas bastante código,
vas a tener que elegir un esquema de particiones más grande.

### Un solo código para muchas máquinas

No hace falta editar el archivo para cada unidad: todos los identificadores
pueden venir de flags de compilación.

```bash
arduino-cli compile --fqbn esp32:esp32:esp32 server/esp32 \
  --build-property "compiler.cpp.extra_flags=-DMACHINE_ID=\"machine-002\" -DTENANT_ID=\"tnt_abc\" -DAPI_KEY=\"ysk_xyz\""
```

---

## 3. Conexiones

```
Relé IN    → GPIO 26
LED estado → GPIO 2    (integrado en la mayoría de placas de desarrollo)
```

Maneja el relé con un transistor o un módulo opto-aislado. No cuelgues la bobina
directamente de un pin GPIO.

### Verifica la polaridad del relé antes de conectar nada que reciba dinero

La mayoría de los módulos de relé azules son **active-LOW**: la bobina cierra
cuando IN se lleva a tierra. El sketch asume active-HIGH:

```cpp
static const bool RELAY_ACTIVE_HIGH = true;   // ponlo en false si es active-LOW
```

Si esto queda al revés, la máquina **dispensa sin parar mientras está en reposo**
y cierra justo cuando debería abrir. Compruébalo con un multímetro en el banco
antes de conectar la carga.

---

## 4. Cómo se ve cuando funciona

Monitor serial, 115200 baudios:

```
[yaya.cash] machine=machine-001 tenant=tnt_a2ff…
[yaya.cash] endpoint=wss://yaya.cash:443/ws/machine
[wifi] Not connected — reconnecting
[ws] Connected to yaya.cash
[ws] -> register
[ws] <- registered
[ws] Registered as machine-001
```

Después, silencio, con un `<- ping` cada 30 segundos. Cuando entra un pago:

```
[ws] <- unlock
[ws] UNLOCK session=ses_9f3c… duration=180s
[state] Locking: session ended
```

### El LED de estado

Es el único diagnóstico disponible en una máquina ya instalada en la calle.

| LED | Significado |
|---|---|
| apagado | sin WiFi |
| parpadeo rápido | hay WiFi, pero no está conectado o no está registrado — **revisa el serial** |
| encendido fijo | registrado y en reposo, listo para cobrar |
| parpadeo lento | dispensando |

El parpadeo rápido es el importante: significa que la placa funciona bien y que
el backend la está rechazando.

---

## 5. Probar sin que nadie pague

Puedes disparar un unlock a mano. Ojo: esto usa el **id de fila** (`mch_…`), no
el machineId. Lo sacas de `GET /api/machines`:

```bash
export KEY=ysk_tu_key_aqui

# buscar el id de fila
curl -s -H "Authorization: Bearer $KEY" https://yaya.cash/api/machines

# abrir 10 segundos
curl -X POST https://yaya.cash/api/machines/mch_a1b2c3…/unlock \
  -H "Authorization: Bearer $KEY" \
  -H "Content-Type: application/json" \
  -d '{"duration":10}'
```

`201` significa que la trama se entregó de verdad a un socket vivo. `503
machine_unreachable` significa que el backend no tiene ningún socket registrado
para esa máquina — la placa no está registrada, se vea como se vea.

También puedes simular el flujo completo de pago:

```bash
curl -X POST https://yaya.cash/api/payments \
  -H "Authorization: Bearer $KEY" -H "Content-Type: application/json" \
  -d '{"amount":500,"currency":"PEN","wallet":"yape","senderName":"Prueba"}'
```

`"status":"fulfilled"` significa que una máquina lo recibió. `"received"`
significa que no había ninguna máquina disponible. `"undelivered"` significa que
una parecía en línea pero su socket estaba muerto.

### Sin hardware

Las pruebas del backend incluyen una máquina simulada que habla exactamente
estas mismas tramas, así que puedes desarrollar contra el protocolo antes de
tocar una placa:

```bash
cd server && npm install && npm run build && node test/e2e.mjs
```

---

## 6. Referencia del protocolo

Cada trama es un objeto JSON con un campo `type`.

**Placa → servidor**

| Trama | Cuándo | Campos |
|---|---|---|
| `register` | apenas se conecta, siempre | `machineId`, `tenantId`, `apiKey` |
| `status` | tras registrarse, y en cada cambio de estado | `state`: `online` \| `playing` \| `error` |
| `pong` | como respuesta a `ping` | — |

**Servidor → placa**

| Trama | Significado | Campos |
|---|---|---|
| `registered` | estás vivo y eres alcanzable | `machineId` |
| `unlock` | **dispensa ahora** | `sessionId`, `durationSec` |
| `ping` | keepalive, cada 30s | — |
| `error` | algo fue rechazado | `message` |

Un intercambio completo:

```
→ {"type":"register","machineId":"machine-001","tenantId":"tnt_…","apiKey":"ysk_…"}
← {"type":"registered","machineId":"machine-001"}
→ {"type":"status","state":"online"}
← {"type":"ping"}
→ {"type":"pong"}
← {"type":"unlock","sessionId":"ses_…","durationSec":180}
→ {"type":"status","state":"playing"}
   …el relé queda cerrado durante durationSec…
→ {"type":"status","state":"online"}
```

---

## 7. Si modificas el sketch

Cinco cosas de las que dependen el backend y el hardware. Si rompes una, la
falla es silenciosa, no ruidosa.

**Responde cada `ping` con un `pong`.** El servidor corta cualquier socket que
falle uno, porque una placa que se cayó en silencio es indistinguible de una
sana. Por eso, en el sketch, `ping` se atiende *antes* que cualquier otra cosa.

**Maneja la trama `error`.** Un `register` rechazado deja el socket **abierto**.
Si ignoras el error te quedas conectado y permanentemente sordo, sin ningún
síntoma visible desde ninguno de los dos lados. Limpia tu bandera `registered` y
sigue reintentando.

**Regístrate de nuevo en cada reconexión.** El registro es estado por socket en
el servidor. Una conexión TCP nueva significa que estás sin registrar otra vez,
aunque haya pasado un segundo.

**Usa resta para los vencimientos, nunca `>`.**

```cpp
if ((long)(millis() - unlockEnd) >= 0) { … }   // correcto
if (millis() > unlockEnd) { … }                // se traba después de ~49 días
```

`millis()` da la vuelta cada ~49 días. Una máquina encendida tanto tiempo se
quedaría con el relé cerrado para siempre.

**Falla siempre cerrado.** El relé se pone en bajo en `setup()` antes de que algo
pueda fallar, y se suelta al desconectarse. Una máquina a la que no se le puede
ordenar que pare no debe seguir dispensando. Cualquier código nuevo tiene que
mantener eso.

---

## 8. Diagnóstico

Baja por la lista: cada paso descarta una capa.

| Síntoma | Qué significa | Qué hacer |
|---|---|---|
| LED apagado | sin WiFi | Revisa SSID y password. El ESP32 es solo 2.4 GHz: no ve una red de 5 GHz. |
| `[ws] Connected` y después nada | problema de TLS o de endpoint | Confirma `beginSSL` y el puerto 443. `begin()` plano contra 3000/3001 no puede funcionar desde afuera del host. |
| `SERVER ERROR: Machine not found` | el `machineId` no está registrado | `POST /api/machines` con ese id exacto. |
| `SERVER ERROR: Tenant mismatch` | el `TENANT_ID` no es el de la máquina | Vuelve a leer `GET /api/tenants/me`. |
| `SERVER ERROR: …inactive tenant` | la máquina quedó en un tenant reemplazado | Debería arreglarse solo cuando el operador vuelva a vincular el teléfono; si no, pide una reparación. |
| `SERVER ERROR: Invalid apiKey` | se flasheó una key vieja | Vuelve a flashear con una key vigente. |
| Se registra, pero no llega el unlock al pagar | el problema está del lado del teléfono | Revisa `GET /api/payments`: `received` significa que el backend nunca encontró una máquina en línea. |
| El relé queda cerrado en reposo | polaridad invertida | Pon `RELAY_ACTIVE_HIGH = false`. |

Dos comandos que vale la pena conocer:

```bash
# machineWsConnections cuenta sockets ABIERTOS, incluidos los no registrados.
# 1 conexión con una máquina que igual no funciona es el caso clásico de
# "conectado pero rechazado". Busca la trama de error en el log serial.
curl -s https://yaya.cash/api/health

# Qué cree el backend sobre tu máquina en este momento
curl -s -H "Authorization: Bearer $KEY" https://yaya.cash/api/machines
```

Si `status` dice `offline` mientras la placa dice que está conectada, el servidor
no la considera registrada — vuelve al log serial.
