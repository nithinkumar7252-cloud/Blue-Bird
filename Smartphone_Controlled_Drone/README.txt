SMARTPHONE CONTROLLED DRONE (experimental, not flight tested)

SAFETY: Remove propellers for every step until step 7.

1. Wiring: follow 02_Circuit_Diagram.png. ESC 1 powers the KK2 through M1.
   ESC 2-4 red wires removed/insulated. ESP32 powered only by the UBEC.
2. Arduino IDE: install the "esp32" board package and the ESP32Servo library.
   Change PASS in the code, select your board, upload.
3. Phone: join Wi-Fi "Drone_Control", stay connected despite "no internet",
   turn off mobile data, open http://192.168.4.1
4. KK2 menu: load QUADCOPTER X layout; check "Show Motor Layout" matches the
   diagram; calibrate accelerometer (level surface); turn Self-Level on;
   calibrate ESC throttle range following the KK2 manual.
5. KK2 "Receiver Test": move each stick. If a direction is wrong, set that
   channel's REV to true. Sticks centred should read near zero; trim if not.
6. Arm with throttle at bottom (ARM). KK2 screen must show ARMED.
   If it auto-disarms while idle, press DISARM, then ARM.
7. Check motor spin direction without props; swap any 2 of 3 motor wires to
   reverse. Then fit props, restrain or tether, test low throttle first.

CONTROLS
Left pad: throttle (stays where left) and yaw. Right pad: pitch and roll.
KILL stops motors at once; in the air the drone will fall.

FAILSAFE
No command for 0.5 s: sticks centre and throttle ramps down (100 us/s).
This is not a safe landing: there is no altitude or position sensor.
Test it on the bench by turning the phone's Wi-Fi off.

Wi-Fi range is short and can lag. Use a normal RC transmitter for first flights.
In India, check current DGCA / Digital Sky drone rules before flying outdoors.
