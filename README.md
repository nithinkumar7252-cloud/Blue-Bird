# Blue Bird — Smartphone Controlled Drone (ESP32 + KK2.1.5)

**Blue Bird** is a Wi-Fi controlled Quad-X drone project pairing an **ESP32** flight-control bridge with a **KK2.1.5** flight controller and a native **Kotlin / Jetpack Compose Android controller app**.

> **Safety First:** Always **remove all propellers** for wiring checks, KK2.1.5 calibration, Receiver Test verification, and failsafe bench tests.

---

## Project Structure

```text
Blue Bird/
├── ESP32_verification/
│   └── ESP32_verification.ino         # Initial Wi-Fi AP & HTTP connection test sketch
├── Smartphone_Controlled_Drone/
│   ├── 01_Bill_of_Materials.xlsx      # Hardware parts list (BOM)
│   ├── 02_Circuit_Diagram.png         # ESP32 + KK2.1.5 + ESC + UBEC wiring diagram
│   ├── 03_ESP32_Drone_Control.ino     # Upgraded ESP32 Wi-Fi -> PWM bridge firmware
│   └── README.txt                     # Original bench-test & safety notes
└── BlueBirdDroneApp/                  # Native Android Studio project (Kotlin + Compose)
    ├── app/src/main/java/com/bluebird/drone/
    │   ├── MainActivity.kt            # Landscape, immersive, keep-screen-on activity
    │   ├── data/
    │   │   ├── DroneModels.kt         # Channels, PWM limits, UI & flight state models
    │   │   ├── DroneControllerClient.kt # 20 Hz OkHttp client (keep-alive, tight timeouts)
    │   │   └── WifiNetworkBinder.kt   # Binds HTTP sockets to ESP32 Wi-Fi (no internet)
    │   └── ui/
    │       ├── DroneViewModel.kt      # Control loop, failsafe lock/sync & safety actions
    │       ├── ControllerScreen.kt    # Top safety bar, failsafe banner & cockpit layout
    │       └── components/
    │           └── JoystickPad.kt     # Mode-2 dual multi-touch virtual joysticks
    └── README.md                      # Android build & setup instructions
```

---

## Hardware Architecture

![Blue Bird Circuit Diagram](Smartphone_Controlled_Drone/02_Circuit_Diagram.png)

| Component | Details |
| :--- | :--- |
| **Bridge MCU** | ESP32 (powered by 5 V UBEC via `VIN` / `GND`) |
| **Flight Controller** | KK2.1.5 (`QUADCOPTER X` layout, Self-Level enabled) |
| **ESCs & Motors** | 4× 30 A ESCs + brushless motors (M1 front-left CW, M2 front-right CCW, M3 rear-right CW, M4 rear-left CCW) |
| **Power** | 3S 11.1 V 2200 mAh LiPo (XT60) → F450 PDB → ESCs & 5 V UBEC |
| **Power Wiring Note** | Keep ESC 1's 5 V wire to power the KK2.1.5; remove/insulate the red 5 V wire on ESCs 2–4. Keep all grounds common. |

### ESP32 → KK2.1.5 Pin Mapping (50 Hz Servo PWM)

| ESP32 Pin | KK2.1.5 Channel | Function | Range |
| :--- | :--- | :--- | :--- |
| `GPIO 25` | `AIL` | Roll (Aileron) | `1100–1900 µs` (neutral `1500`) |
| `GPIO 26` | `ELE` | Pitch (Elevator) | `1100–1900 µs` (neutral `1500`) |
| `GPIO 27` | `THR` | Throttle | `1000–1800 µs` (idle `1000`) |
| `GPIO 14` | `RUD` | Yaw (Rudder) | `1100–1900 µs` (neutral `1500`) |
| `GND` | Receiver `GND (-)` | Common ground | — |

---

## ESP32 Firmware

### 1. Connection Verification (`ESP32_verification/ESP32_verification.ino`)
Minimal test sketch used to confirm phone ↔ ESP32 communication over the SoftAP **`DRONE_CONTROLLER`** (`http://192.168.4.1/control?cmd=TEST`).

### 2. Flight Bridge Firmware (`Smartphone_Controlled_Drone/03_ESP32_Drone_Control.ino`)
Upgraded Wi-Fi-to-PWM bridge using **`WiFi`**, **`WebServer`**, **`ESP32Servo`**, and built-in **`Preferences`** (persistent flash config).

- **Default Wi-Fi AP:** `DRONE_CONTROLLER` (password: `drone12345` — change before outdoor flight)
- **IP Address:** `http://192.168.4.1` (1 client max, Wi-Fi power-save disabled for low latency)
- **CORS Enabled:** `Access-Control-Allow-Origin: *` with `OPTIONS` preflight support
- **Browser Fallback:** Minimal dark-mode dual-pad controller served at `/`

#### HTTP API Endpoints

| Endpoint | Description |
| :--- | :--- |
| `GET /` | Minimal browser-based fallback controller |
| `GET /control?cmd=TEST` | Verified connectivity check (`ESP32 Communication Successful`) |
| `GET /c?t=&a=&e=&r=&k=` | 20 Hz control packet; returns `ARMED,<thr>`, `DISARMED,<thr>`, or `LOCKED,<thr>` |
| `GET /arm` | Arms KK2.1.5 via yaw-right stick gesture (requires throttle at `1000 µs` and unlocked) |
| `GET /disarm` | Disarms KK2.1.5 via yaw-left stick gesture (requires throttle at `1000 µs`) |
| `GET /kill` | Immediate motor cutoff (`thr=1000`, disarms, clears lock) |
| `GET /status` | JSON telemetry (flight state, uptime, command age, clients, channels, outputs, trims, reverse) |
| `GET /config` | Reads or updates persistent channel trims (`ta/te/tt/tr`, `±100 µs`) and reverse flags (`ra/re/rt/rr`, `0/1`) |
| `GET /ping` | Lightweight latency check (`PONG,<millis>`) |

---

## Native Android App (`BlueBirdDroneApp`)

Built with **Kotlin**, **Jetpack Compose (Material 3)**, and **OkHttp**.

### Key Features
- **Mode-2 Dual Multi-Touch Joysticks**
  - **Left pad (Throttle / Yaw):** sticky relative throttle drag (`1000–1800 µs`) with level rail so touching the pad never causes a sudden throttle jump; self-centering yaw (`1100–1900 µs`).
  - **Right pad (Pitch / Roll):** self-centering pitch and roll (`1100–1900 µs`).
  - True independent per-pad pointer tracking for simultaneous two-thumb control.
- **Safety Controls & Failsafe Banner**
  - Top bar with live link status, round-trip latency (`ms`), **ARM**, **DISARM**, and **KILL**.
  - Prominent animated **failsafe banner** if link drops while armed or ESP32 enters `LOCKED` ramp-down, with automatic throttle sync and explicit **CLEAR LOCK** action.
  - Backgrounding the app stops the 20 Hz control loop immediately so the ESP32 failsafe triggers if armed.
- **Wi-Fi Socket Binding (No-Internet AP Fix)**
  - Automatically binds OkHttp sockets to the active Wi-Fi `Network` without requiring internet access so Android does not route drone traffic over mobile data.
- **Settings & Link Test**
  - Gear icon dialog allows changing the controller URL and running the `/control?cmd=TEST` check.

### Building & Running
1. Open **`BlueBirdDroneApp/`** in **Android Studio** (Ladybug or newer, JDK 17, Android SDK 35).
2. Let Gradle sync automatically (Gradle `8.9`, AGP `8.7.3`, Kotlin `2.0.21`).
3. Connect your Android phone via USB debugging and click **Run** (or **Build → Build APK(s)**).

---

## Failsafe Behavior & Bench Testing
- If the ESP32 receives **no `/c` command for 500 ms** while armed:
  - Sticks (`AIL`, `ELE`, `RUD`) immediately center to `1500 µs`.
  - Throttle ramps down at **`100 µs/s`** (`5 µs` every `50 ms`) and disarms at `1000 µs`.
- *Note:* Because there is no barometer, LiDAR, or GPS, this is a ramp-down failsafe — **not** an autonomous safe landing.
- **Recommended bench steps (props OFF):**
  1. Confirm all 4 channels move in the correct direction in the KK2.1.5 **Receiver Test** screen (set channel reverse via `/config?ra=1`, etc., if needed).
  2. Test `ARM`, `DISARM`, and `KILL`.
  3. Test failsafe by turning off phone Wi-Fi while armed and confirming the KK2 ramps down to disarm.

---

## Regulatory & Safety Disclaimer
This project is experimental and intended for educational/hobby bench testing and controlled environments. Wi-Fi range is limited and subject to interference — use a dedicated RC transmitter for initial test flights. Before flying outdoors in India, check current **DGCA / Digital Sky** drone regulations.
