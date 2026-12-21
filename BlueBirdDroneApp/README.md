# Blue Bird Drone Controller (Android)

Native **Kotlin + Jetpack Compose** Android controller app for the **ESP32 → KK2.1.5** Wi-Fi drone bridge (`Smartphone_Controlled_Drone/03_ESP32_Drone_Control.ino`).

## Features
- **Mode-2 Dual Multi-Touch Joysticks**:
  - **Left pad (Throttle / Yaw)**: sticky relative throttle drag (`1000–1800 µs`) with level rail so touching never jumps throttle; self-centering yaw (`1100–1900 µs`).
  - **Right pad (Pitch / Roll)**: self-centering pitch and roll (`1100–1900 µs`).
  - Independent per-pad pointer tracking for simultaneous two-thumb flight.
- **Safety Controls**:
  - **ARM** (enabled only when connected, disarmed, and throttle is at `1000 µs`).
  - **DISARM** (enabled only when throttle is at `1000 µs`).
  - **KILL** (immediately zeroes local sticks and sends `/kill`).
  - **Failsafe Banner**: highlights link loss while armed and ESP32 `LOCKED` ramp-down state, with throttle sync and explicit **CLEAR LOCK** button.
- **Automatic Wi-Fi Binding**:
  - Binds OkHttp sockets directly to the active Wi-Fi network even when it has no internet access (`DRONE_CONTROLLER`), so Android does not route control traffic over mobile data.
- **Verified Connection Compatibility**:
  - Landscape-locked, screen-always-on cockpit UI.
  - Gear icon lets you override the ESP32 URL (default `http://192.168.4.1`) and run the verified `/control?cmd=TEST` ping.
- **Background Safety**:
  - Leaving the app pauses the 20 Hz `/c` loop immediately so the ESP32 failsafe ramps throttle down (100 µs/s) and disarms if armed.

## How to Open & Build (Android Studio)
1. Install **Android Studio** (Ladybug or newer) with JDK 17 (bundled inside Android Studio) and Android SDK 35.
2. Open the folder `BlueBirdDroneApp` in Android Studio.
3. Let Gradle sync automatically (uses Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21).
4. Connect your Android phone via USB debugging and click **Run** (or **Build → Build Bundle(s) / APK(s) → Build APK(s)** to get a debug APK).

## ESP32 Firmware Upload
1. Open `../Smartphone_Controlled_Drone/03_ESP32_Drone_Control.ino` in Arduino IDE.
2. Ensure the **esp32** board package and **ESP32Servo** library are installed.
3. Upload to your ESP32. It starts the verified Wi-Fi AP:
   - **SSID**: `DRONE_CONTROLLER`
   - **Password**: `drone12345`
   - **IP**: `http://192.168.4.1`

## Flight Safety Checklist
- **Remove all propellers** for all bench tests, Receiver Test checks, and failsafe tests.
- Test the failsafe on the bench by turning off phone Wi-Fi while armed (with props OFF) and confirming the banner appears and KK2 ramps down to disarm.
- Confirm all 4 channels move in the right direction in the KK2.1.5 **Receiver Test** screen; toggle reverse flags via `http://192.168.4.1/config?ra=1` (etc.) if needed.
