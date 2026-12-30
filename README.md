<div align="center">

<img src="assets/bluebird_banner.jpg" alt="Blue Bird Drone — Graffiti Banner" width="100%" />

# 🛸 BLUE BIRD — Smartphone Controlled Drone

**Fly a Quad-X drone entirely from your Android phone — powered by an ESP32 bridge, KK2.1.5 flight controller, 3DR 433 MHz 500 mW telemetry radio, and live sensor HUD.**

[![Release v1.1.0](https://img.shields.io/badge/Release-v1.1.0_(433_MHz)-38bdf8?style=for-the-badge&logo=github)](https://github.com/nithinkumar7252-cloud/Blue-Bird/releases/tag/v1.1.0)
[![Legacy v1.0.0](https://img.shields.io/badge/Legacy-v1.0.0_(Wi--Fi)-64748b?style=for-the-badge&logo=github)](https://github.com/nithinkumar7252-cloud/Blue-Bird/releases/tag/v1.0.0)
[![Android](https://img.shields.io/badge/Android-Kotlin_%2B_Compose-4ade80?style=for-the-badge&logo=android&logoColor=0b0f17)](BlueBirdDroneApp/)
[![ESP32](https://img.shields.io/badge/MCU-ESP32_30--Pin-fbbf24?style=for-the-badge&logo=espressif&logoColor=0b0f17)](Smartphone_Controlled_Drone/03_ESP32_Drone_Control.ino)
[![Radio](https://img.shields.io/badge/Link-433_MHz_500_mW-fb7185?style=for-the-badge)](https://github.com/nithinkumar7252-cloud/Blue-Bird/releases)

> **⚠️ Safety First:** Always **remove all propellers** for wiring checks, KK2.1.5 calibration, Receiver Test verification, and failsafe tests. Always **screw both 433 MHz antennas on BEFORE powering up the radios** (500 mW transmitters can be damaged without an antenna).

</div>

---

## 📦 Download Prebuilt APKs

| Version | Control Link | Status | Download |
| :--- | :--- | :---: | :--- |
| **`v1.1.0`** | **USB-C OTG 433 MHz Telemetry** + Wi-Fi fallback + Sensor HUD | **Latest** | [**Download APK**](https://github.com/nithinkumar7252-cloud/Blue-Bird/releases/tag/v1.1.0) |
| **`v1.0.0`** | Direct Wi-Fi HTTP (`DRONE_CONTROLLER` SoftAP) | Previous | [**Download APK**](https://github.com/nithinkumar7252-cloud/Blue-Bird/releases/tag/v1.0.0) |

All releases: [github.com/nithinkumar7252-cloud/Blue-Bird/releases](https://github.com/nithinkumar7252-cloud/Blue-Bird/releases)

---

## ⚡ Complete Wiring & Circuit Diagram (v1.1.0)

<p align="center">
  <img src="Smartphone_Controlled_Drone/02_Circuit_Diagram.png" alt="Blue Bird v1.1 Complete Circuit Diagram" width="100%" />
</p>

---

## 🏗️ System Architecture

```mermaid
flowchart LR
  P["Android Phone\nBlueBirdDroneApp v1.1.0"] -->|"USB-C OTG\n57600 baud"| G["3DR 433 MHz\nGround Radio"]
  G -.->|"433 MHz RF\n~1.6 km LOS"| A["3DR 433 MHz\nAir Radio"]
  A -->|"UART2\nGPIO 16/17"| E["ESP32 30-Pin\nBridge MCU"]
  S["BMP180 • VL53L0X\nQMC5883 • OLED"] <-->|"I2C (3V3)\nGPIO 21/22"| E
  GPS["M100-5883 / TS100\nGPS (9600 baud)"] -->|"UART1\nGPIO 32/33"| E
  VS["0–25V Volt Sensor\n(5:1 Divider)"] -->|"ADC1\nGPIO 34"| E
  E -->|"50 Hz PWM\nGPIO 25/26/27/14"| K["KK2.1.5\nQUADCOPTER X"]
  K -->|"M1–M4"| M["4× 30A ESCs +\nA2212 1000KV"]
```

---

## 📂 Project Structure

```text
Blue Bird/
├── assets/
│   └── bluebird_banner.jpg            # Graffiti README hero banner
├── .github/workflows/
│   └── build-apk.yml                  # Automated Android debug APK CI workflow
├── Smartphone_Controlled_Drone/
│   ├── 01_Bill_of_Materials.xlsx      # Original hardware BOM
│   ├── 02_Circuit_Diagram.png         # Graffiti-styled v1.1 wiring & telemetry schematic
│   ├── 03_ESP32_Drone_Control.ino     # Dual-mode firmware (433 MHz UART2 + Wi-Fi HTTP + sensors)
│   └── README.txt                     # Original bench-test & safety notes
└── BlueBirdDroneApp/                  # Native Android Studio project (Kotlin + Compose)
    └── app/src/main/java/com/bluebird/drone/
        ├── MainActivity.kt            # Landscape, immersive, keep-screen-on activity
        ├── data/
        │   ├── DroneModels.kt         # LinkMode, TelemetryData, TelemetryParser, thresholds
        │   ├── UsbSerialClient.kt     # 433 MHz USB-C OTG serial client (57600 baud, 8N1)
        │   ├── DroneControllerClient.kt # Wi-Fi HTTP fallback client (OkHttp, 20 Hz)
        │   └── WifiNetworkBinder.kt   # Binds Wi-Fi sockets to no-internet ESP32 SoftAP
        └── ui/
            ├── DroneViewModel.kt      # Dual-transport control loop, GPS home dist & failsafe
            ├── ControllerScreen.kt    # Safety bar, live telemetry strip & scrollable settings
            └── components/
                └── JoystickPad.kt     # Mode-2 dual multi-touch virtual joysticks
```

---

## 🔌 Complete Pin-by-Pin Connections

### 1. Power & ESC Wiring
| Source | Destination | Important Note |
| :--- | :--- | :--- |
| **3S 11.1 V LiPo (`XT60`)** | F450 PDB `+` / `−` | 2200 mAh, 25C–40C (`12.6 V` full charge) |
| **3S Balance Plug** | 1–8S LiPo Voltage Alarm | Match black wire to `−` pin (hardware backup buzzer) |
| **ESC 1 (3-pin servo lead)** | KK2.1.5 `M1` (FL · **CW**) | **Keep red `+5V` wire** — powers the KK2.1.5 |
| **ESCs 2, 3, 4 (3-pin leads)** | KK2.1.5 `M2–M4` | **Remove / insulate red `+5V` wire** (Signal + GND only) |
| **5V UBEC (2A+)** | ESP32 `VIN`, Air Radio `5V`, GPS `5V` | Clean 5 V rail (`~0.5–0.7 A` peak total) |
| **All `GND` rails** | Common Ground | Tie PDB `GND`, UBEC `GND`, ESP32 `GND`, and KK2.1.5 `GND` |

### 2. ESP32 → KK2.1.5 (50 Hz Servo PWM)
| ESP32 Pin | KK2.1.5 Channel | Function | Range |
| :--- | :--- | :--- | :--- |
| **`GPIO 25`** | `AIL` | Roll (Aileron) | `1100–1900 µs` (neutral `1500`) |
| **`GPIO 26`** | `ELE` | Pitch (Elevator) | `1100–1900 µs` (neutral `1500`) |
| **`GPIO 27`** | `THR` | Throttle | `1000–1800 µs` (idle `1000`) |
| **`GPIO 14`** | `RUD` | Yaw (Rudder) | `1100–1900 µs` (neutral `1500`) |
| **`GND`** | Receiver `GND (−)` | Common reference | — |

### 3. 433 MHz Telemetry Radio (`UART2` · `57600 baud`, 8N1)
| 3DR 433 MHz Air Radio Pin | ESP32 / Power Pin | Notes |
| :--- | :--- | :--- |
| **`VCC` (5V, red)** | **5V UBEC `+5V`** | Attach antenna **before** powering on |
| **`GND` (black)** | Common `GND` | — |
| **`TX`** | **`GPIO 16` (`RX2`)** | Verify TX voltage (use `1 kΩ / 2 kΩ` divider if 5 V) |
| **`RX`** | **`GPIO 17` (`TX2`)** | ESP32 3.3 V TX |

**Ground Side:** `Android Phone (USB-C)` → `USB-C OTG Cable` → `3DR 433 MHz Ground Radio (Micro-USB)`.

### 4. Telemetry Sensors (Optional — Gracefully Skipped if Unconnected)
| Module | Power | ESP32 Pins | Bus / Address | Role |
| :--- | :--- | :--- | :--- | :--- |
| **BMP180 Barometer** | `3V3` | `GPIO 21 (SDA)` / `22 (SCL)` | I2C **`0x77`** | Relative altitude (`ALT`) — cover vent with dark foam |
| **VL53L0X ToF Sensor** | `3V3` | `GPIO 21 (SDA)` / `22 (SCL)` | I2C **`0x29`** | `0–2 m` ground clearance (`GND`) — face straight down |
| **M100-5883 Compass** (`QMC5883`) | *(shared)* | `GPIO 21 (SDA)` / `22 (SCL)` | I2C **`0x0D`** | Magnetic heading (`HDG`) — away from PDB wires |
| **0.96" OLED (`SSD1306`)** *(opt)* | `3V3` | `GPIO 21 (SDA)` / `22 (SCL)` | I2C **`0x3C`** | Pre-flight status screen |
| **M100-5883 / TS100 GPS** | `5V UBEC` | `TX → GPIO 32 (RX1)`, `RX ← 33` | UART1 `9600` | Live sats, coords, distance from home (`DIST`) |
| **0–25V Voltage Sensor** | PDB `+` / `−` | `S → GPIO 34` (`+` pin **NC**) | ADC1 (5:1) | Live 3S voltage (`BAT`), max `2.52 V @ 12.6 V` |

---

## 🧠 ESP32 Firmware (`03_ESP32_Drone_Control.ino`)

- **Required libraries:** `esp32` board package + `ESP32Servo` (`WiFi`, `WebServer`, `Wire`, and `Preferences` are built in).
- **Optional sensor libraries (auto-enabled via `__has_include`):** `Adafruit BMP085 Library`, `Adafruit_VL53L0X`, and `QMC5883LCompass`. *(GPS NMEA `$GxGGA` parsing and battery voltage reading require zero external libraries.)*

### 433 MHz Serial Protocol (`57600 baud`, newline-terminated)
| Direction | Format | Meaning |
| :--- | :--- | :--- |
| Phone → Drone | `C,<thr>,<ail>,<ele>,<rud>,<k>` | 20 Hz stick control packet (`k=1` clears failsafe lock) |
| Phone → Drone | `A` / `D` / `K` / `P` | `ARM` / `DISARM` / `KILL` / Link test (`OK,433MHZ_READY`) |
| Drone → Phone | `T,<state>,<thr>,<altM>,<tofMm>,<batV>,<sats>,<lat>,<lon>,<hdg>` | Live telemetry frame (`NA` / `-1` if sensor absent) |

### Wi-Fi HTTP Fallback (`DRONE_CONTROLLER` / `drone12345` · `http://192.168.4.1`)
| Endpoint | Description |
| :--- | :--- |
| `GET /` | Minimal browser-based fallback controller |
| `GET /control?cmd=TEST` | Verified connectivity check (`ESP32 Communication Successful`) |
| `GET /c?t=&a=&e=&r=&k=` | 20 Hz control packet; returns `T,...` telemetry line |
| `GET /arm`, `/disarm`, `/kill` | Flight-state commands |
| `GET /status` | Full JSON status including channels, sensors, telemetry, and `radioBaud` |
| `GET /config` | Persistent channel trims (`ta/te/tt/tr`, `±100 µs`) and reverse flags (`ra/re/rt/rr`) |
| `GET /ping` | Latency check (`PONG,<millis>`) |

---

## 📱 Android Controller App (`BlueBirdDroneApp`)

- **Dual Link Modes:** Switch between **`USB 433 MHz`** *(default, via `usb-serial-for-android 3.8.0`)* and **`Wi-Fi HTTP`** *(fallback)* inside the gear **Settings** dialog.
- **Mode-2 Dual Multi-Touch Joysticks:** Sticky relative throttle drag (`1000–1800 µs`) + self-centering yaw/pitch/roll (`1100–1900 µs`).
- **Live Telemetry Strip:** Real-time **`ALT`**, **`GND`**, **`DIST`**, **`SATS`**, **`HDG`**, and **`BAT`**.
- **Safety Alerts & Failsafe:**
  - Low-battery banner at **`≤ 10.5 V`** (amber) and critical **`≤ 9.9 V`** (red) for 3S LiPo.
  - Prominent failsafe banner on link loss or USB unplug while armed, automatic throttle sync, and explicit **`CLEAR LOCK`**.
  - Scrollable landscape **Drone Link Settings** dialog with baud rate, **`RECONNECT USB`**, and **`TEST LINK`**.
- **Building from source:** Open `BlueBirdDroneApp/` in **Android Studio** (JDK 17, Android SDK 35, Gradle 8.9), or push changes to trigger `.github/workflows/build-apk.yml`.

---

## 🛡️ Failsafe, Bench Test & Regulatory Disclaimer

- **500 ms link-loss failsafe:** If no command arrives for **500 ms** while armed (via 433 MHz or Wi-Fi), sticks center to `1500 µs` and throttle ramps down at **`100 µs/s`** until disarm at `1000 µs`. Because the KK2.1.5 has no built-in barometer or GPS hold, this is a ramp-down failsafe — **not** an autonomous safe landing.
- **Recommended bench check (props OFF):**
  1. Screw on **both 433 MHz antennas** before powering up.
  2. Upload `03_ESP32_Drone_Control.ino` and verify boot messages at `115200 baud`.
  3. Install **`BlueBirdDroneApp v1.1.0`**, plug in the ground radio via USB-C OTG, accept USB permission, and verify **`433MHz · XXms`** (or **`TEST LINK` → `433MHZ_READY`**).
  4. Verify all 4 stick directions in the KK2.1.5 **Receiver Test** screen.
  5. Test `ARM`, `DISARM`, `KILL`, and **unplugging the USB dongle while armed** to confirm failsafe ramp-down.
- **Regulatory note (India):** Check current **DGCA / Digital Sky** airspace rules (standard Green Zone max height **120 m / 400 ft AGL**, **60 m / 200 ft** within 8–12 km of an airport), drone UIN registration, and local 433 MHz spectrum rules before flying outdoors. This project is experimental and intended for educational/hobby testing.
