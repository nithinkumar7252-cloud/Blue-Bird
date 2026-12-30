// ESP32 -> KK2.1.5 Drone Controller Bridge (Wi-Fi HTTP + 433 MHz Telemetry)
// Required Libraries: ESP32 board package + ESP32Servo (Wire & Preferences are built-in)
// Optional Sensor Libraries (auto-enabled when installed in Arduino IDE):
//   - Adafruit BMP085 Library      (for BMP180 barometer altitude)
//   - Adafruit_VL53L0X             (for VL53L0X 0-2m ToF ground height)
//   - QMC5883LCompass              (for M100-5883 compass heading)
//
// Radio Link (3DR Single TTL MINI 433 MHz 500 mW Kit):
//   Air Radio VCC (5V) -> 5V UBEC
//   Air Radio GND      -> GND
//   Air Radio TX       -> GPIO 16 (RX2)  [use 1k/2k divider if TX is 5V]
//   Air Radio RX       -> GPIO 17 (TX2)
//   Default baud: 57600 (8N1)
//   IMPORTANT: Always attach the 433 MHz antenna BEFORE powering the radio!
//
// KK2.1.5 PWM Wiring:
//   GPIO 25 -> AIL (Roll)
//   GPIO 26 -> ELE (Pitch)
//   GPIO 27 -> THR (Throttle)
//   GPIO 14 -> RUD (Yaw)
//   GND     -> KK2.1.5 receiver GND (-)
//
// Telemetry Sensors (optional, gracefully skipped if unconnected):
//   I2C SDA -> GPIO 21, SCL -> GPIO 22  (BMP180 0x77, VL53L0X 0x29, QMC5883 0x0D)
//   GPS TX  -> GPIO 32 (RX1), GPS RX -> GPIO 33 (TX1) @ 9600 baud (M100-5883 / TS100)
//   0-25V Voltage Sensor 'S' -> GPIO 34 (ADC1, 5:1 divider -> max 2.52V @ 12.6V)

#include <WiFi.h>
#include <WebServer.h>
#include <ESP32Servo.h>
#include <Preferences.h>
#include <Wire.h>

#if __has_include(<Adafruit_BMP085.h>)
  #include <Adafruit_BMP085.h>
  #define HAS_BMP180_LIB 1
#else
  #define HAS_BMP180_LIB 0
#endif

#if __has_include(<Adafruit_VL53L0X.h>)
  #include <Adafruit_VL53L0X.h>
  #define HAS_VL53L0X_LIB 1
#else
  #define HAS_VL53L0X_LIB 0
#endif

#if __has_include(<QMC5883LCompass.h>)
  #include <QMC5883LCompass.h>
  #define HAS_COMPASS_LIB 1
#else
  #define HAS_COMPASS_LIB 0
#endif

// Verified Wi-Fi fallback credentials (matching ESP32_verification.ino)
const char* SSID = "DRONE_CONTROLLER";
const char* PASS = "drone12345";

// KK2.1.5 PWM channel mapping: AIL, ELE, THR, RUD
const int PINS[4] = {25, 26, 27, 14};
const int CH_MIN = 1100;
const int CH_MAX = 1900;
const int THR_MIN = 1000;
const int THR_MAX = 1800;
const int TRIM_LIMIT = 100;
const unsigned long FAILSAFE_TIMEOUT_MS = 500;
const unsigned long GESTURE_DURATION_MS = 1500;

// 433 MHz Telemetry Radio (UART2)
const int RADIO_RX_PIN = 16;
const int RADIO_TX_PIN = 17;
const unsigned long RADIO_BAUD = 57600;

// GPS (UART1) - M100-5883 / Radiolink TS100
const int GPS_RX_PIN = 32;
const int GPS_TX_PIN = 33;
const unsigned long GPS_BAUD = 9600;

// I2C & Battery Voltage Divider
const int I2C_SDA_PIN = 21;
const int I2C_SCL_PIN = 22;
const int BAT_ADC_PIN = 34;
const float BAT_DIVIDER_RATIO = 5.0f;  // Standard 0-25V sensor (30k / 7.5k = 5:1)
const float BAT_CAL_FACTOR = 1.0f;     // Fine-tune against multimeter if needed

WebServer server(80);
Servo ch[4];
Preferences prefs;
HardwareSerial RadioSerial(2);
HardwareSerial GpsSerial(1);

#if HAS_BMP180_LIB
Adafruit_BMP085 bmp;
#endif
#if HAS_VL53L0X_LIB
Adafruit_VL53L0X lox;
#endif
#if HAS_COMPASS_LIB
QMC5883LCompass compass;
#endif

// Sensor availability flags
bool bmpOk = false;
bool tofOk = false;
bool compassOk = false;
float bmpBaseAltM = 0.0f;

// Live telemetry values
bool altValid = false;
float relAltM = 0.0f;
int tofMm = -1;
float batVoltageV = 0.0f;
int gpsSats = 0;
double gpsLat = 0.0;
double gpsLon = 0.0;
bool gpsFix = false;
bool hdgValid = false;
float headingDeg = 0.0f;

// Serial input buffers
String radioBuf;
String gpsBuf;
unsigned long lastSensorPoll = 0;
unsigned long lastRadioTelem = 0;

// Configurable per-channel trims (us) and reverse flags (saved to flash)
int trimUs[4] = {0, 0, 0, 0};            // AIL, ELE, THR, RUD
bool revCh[4] = {false, false, false, false};

// Live stick targets (us)
int ail = 1500, ele = 1500, thr = THR_MIN, rud = 1500;
int lastOut[4] = {0, 0, 0, 0};

// Flight state
bool armed = false;
bool locked = false;
unsigned long lastCmd = 0;
unsigned long gestureEnd = 0;
unsigned long lastRamp = 0;
int gestureRud = 1500;

// Minimal fallback web UI hosted directly on the ESP32
const char PAGE[] PROGMEM = R"HTML(
<!doctype html>
<html>
<head>
<meta name="viewport" content="width=device-width,initial-scale=1,user-scalable=no">
<title>Blue Bird Drone</title>
<style>
  body{margin:0;background:#0d1117;color:#e6edf3;font:14px system-ui,sans-serif;text-align:center;touch-action:none;user-select:none}
  .bar{padding:10px;display:flex;justify-content:center;gap:8px;flex-wrap:wrap}
  button{padding:10px 18px;border:0;border-radius:8px;font-weight:700;font-size:14px;cursor:pointer;color:#fff;background:#1f6feb}
  #arm{background:#238636} #dis{background:#9e6a03} #k{background:#da3633}
  #s{margin:6px 0 12px;color:#8b949e;font-family:monospace}
  .row{display:flex;justify-content:space-evenly;align-items:center;padding:0 8px}
  .pad{width:42vw;height:42vw;max-width:250px;max-height:250px;border:2px solid #30363d;border-radius:16px;background:#161b22;position:relative;touch-action:none}
  .dot{width:34px;height:34px;border-radius:50%;background:#58a6ff;position:absolute;transform:translate(-50%,-50%);pointer-events:none;box-shadow:0 0 12px #58a6ff88}
</style>
</head>
<body>
<div class="bar">
  <button id="arm" onclick="cmd('arm')">ARM</button>
  <button id="dis" onclick="cmd('disarm')">DISARM</button>
  <button id="k" onclick="t=1000;cmd('kill')">KILL</button>
</div>
<p id="s">connecting...</p>
<div class="row">
  <div>Throttle / Yaw<div class="pad" id="L"><div class="dot"></div></div></div>
  <div>Pitch / Roll<div class="pad" id="R"><div class="dot"></div></div></div>
</div>
<script>
let t=1000,a=1500,e=1500,r=1500,k=0,busy=false;
const $=i=>document.getElementById(i);
function draw(){
  const p=(id,x,y)=>{const d=$(id).firstChild;d.style.left=x*100+'%';d.style.top=y*100+'%'};
  p('L',(r-1100)/800,1-(t-1000)/800);p('R',(a-1100)/800,1-(e-1100)/800);
}
function pad(id,move,release){
  const el=$(id);let pid=null;
  const at=v=>{if(v.pointerId!==pid)return;const b=el.getBoundingClientRect();
    const c=n=>Math.min(1,Math.max(0,n));
    move(c((v.clientX-b.left)/b.width),c((v.clientY-b.top)/b.height));draw()};
  el.onpointerdown=v=>{if(pid!==null)return;pid=v.pointerId;el.setPointerCapture(pid);at(v)};
  el.onpointermove=at;
  el.onpointerup=el.onpointercancel=v=>{if(v.pointerId!==pid)return;pid=null;release();draw()};
}
let startY=null,startT=0;
pad('L',(x,y)=>{r=Math.round(1100+x*800);
  if(startY===null){startY=y;startT=t}
  t=Math.round(Math.min(1800,Math.max(1000,startT+(startY-y)*800)))},()=>{r=1500;startY=null});
pad('R',(x,y)=>{a=Math.round(1100+x*800);e=Math.round(1900-y*800)},()=>{a=e=1500});
function cmd(c){fetch('/'+c,{cache:'no-store'}).then(x=>x.text()).then(m=>$('s').textContent=m).catch(()=>{});draw()}
setInterval(async()=>{
  if(busy||document.hidden)return;busy=true;
  const ac=new AbortController(),to=setTimeout(()=>ac.abort(),400);
  const t0=performance.now();
  try{
    const m=await(await fetch(`/c?t=${t}&a=${a}&e=${e}&r=${r}&k=${k}`,{signal:ac.signal,cache:'no-store'})).text();
    const ms=Math.round(performance.now()-t0);
    const [st,v]=m.split(',');
    if(st==='LOCKED'){t=+v;startY=null;k=1;draw()}else k=0;
    $('s').textContent=`${st}  THR:${v}  RTT:${ms}ms`;
  }catch(x){$('s').textContent='LINK LOST'}
  clearTimeout(to);busy=false;
},50);
draw();
</script>
</body>
</html>
)HTML";

void addCors() {
  server.sendHeader("Access-Control-Allow-Origin", "*");
  server.sendHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
  server.sendHeader("Access-Control-Allow-Headers", "Content-Type");
  server.sendHeader("Cache-Control", "no-store");
}

void replyText(int code, const String& s) {
  addCors();
  server.send(code, "text/plain", s);
}

void replyJson(int code, const String& json) {
  addCors();
  server.send(code, "application/json", json);
}

const char* stateLabel() {
  if (locked) return "LOCKED";
  if (armed) return "ARMED";
  return "DISARMED";
}

void loadConfig() {
  prefs.begin("dronecfg", true);
  trimUs[0] = constrain(prefs.getInt("ta", 0), -TRIM_LIMIT, TRIM_LIMIT);
  trimUs[1] = constrain(prefs.getInt("te", 0), -TRIM_LIMIT, TRIM_LIMIT);
  trimUs[2] = constrain(prefs.getInt("tt", 0), -TRIM_LIMIT, TRIM_LIMIT);
  trimUs[3] = constrain(prefs.getInt("tr", 0), -TRIM_LIMIT, TRIM_LIMIT);
  revCh[0] = prefs.getBool("ra", false);
  revCh[1] = prefs.getBool("re", false);
  revCh[2] = prefs.getBool("rt", false);
  revCh[3] = prefs.getBool("rr", false);
  prefs.end();
}

void saveConfig() {
  prefs.begin("dronecfg", false);
  prefs.putInt("ta", trimUs[0]);
  prefs.putInt("te", trimUs[1]);
  prefs.putInt("tt", trimUs[2]);
  prefs.putInt("tr", trimUs[3]);
  prefs.putBool("ra", revCh[0]);
  prefs.putBool("re", revCh[1]);
  prefs.putBool("rt", revCh[2]);
  prefs.putBool("rr", revCh[3]);
  prefs.end();
}

String buildConfigJson() {
  String json = "{";
  json += "\"trim\":{\"ail\":" + String(trimUs[0]) + ",\"ele\":" + String(trimUs[1]) +
          ",\"thr\":" + String(trimUs[2]) + ",\"rud\":" + String(trimUs[3]) + "},";
  json += "\"rev\":{\"ail\":" + String(revCh[0] ? "true" : "false") +
          ",\"ele\":" + String(revCh[1] ? "true" : "false") +
          ",\"thr\":" + String(revCh[2] ? "true" : "false") +
          ",\"rud\":" + String(revCh[3] ? "true" : "false") + "},";
  json += "\"trimLimit\":" + String(TRIM_LIMIT);
  json += "}";
  return json;
}

void computeOutputs(int out[4]) {
  int raw[4] = {ail, ele, thr, rud};
  bool inGesture = (millis() < gestureEnd);

  if (inGesture) {
    raw[3] = gestureRud;           // KK2 arm/disarm stick gesture
  } else if (!armed) {
    raw[3] = 1500;                 // prevent accidental arming from yaw stick
  }

  for (int i = 0; i < 4; i++) {
    int v = raw[i];
    if (i == 2) {
      if (armed && v > THR_MIN) v += trimUs[i];
    } else if (!(i == 3 && inGesture)) {
      v += trimUs[i];
    }
    v = constrain(v, 1000, 2000);
    if (revCh[i]) v = 3000 - v;
    out[i] = constrain(v, 1000, 2000);
  }
}

void output(bool force = false) {
  int out[4];
  computeOutputs(out);
  for (int i = 0; i < 4; i++) {
    if (force || out[i] != lastOut[i]) {
      ch[i].writeMicroseconds(out[i]);
      lastOut[i] = out[i];
    }
  }
}

void gesture(int value) {
  gestureRud = value;
  gestureEnd = millis() + GESTURE_DURATION_MS;
}

// Compact telemetry line:
// T,<state>,<thr>,<altM>,<tofMm>,<batV>,<sats>,<lat>,<lon>,<hdg>
String buildTelemetryLine() {
  String line = "T,";
  line += stateLabel();
  line += "," + String(thr);
  line += "," + (altValid ? String(relAltM, 1) : String("NA"));
  line += "," + String(tofMm);
  line += "," + String(batVoltageV, 2);
  line += "," + String(gpsSats);
  line += "," + (gpsFix ? String(gpsLat, 6) : String("0"));
  line += "," + (gpsFix ? String(gpsLon, 6) : String("0"));
  line += "," + (hdgValid ? String(headingDeg, 0) : String("NA"));
  return line;
}

// Shared flight-state actions (used by both HTTP and 433 MHz UART2)
bool doArm(String& msg) {
  if (thr > THR_MIN || locked) {
    msg = "Cannot arm now (lower throttle / clear lock)";
    return false;
  }
  armed = true;
  lastCmd = millis();
  gesture(1900);
  output(true);
#if HAS_BMP180_LIB
  if (bmpOk) {
    bmpBaseAltM = bmp.readAltitude();
  }
#endif
  Serial.println("CMD: ARM");
  msg = "ARMING";
  return true;
}

bool doDisarm(String& msg) {
  if (thr > THR_MIN) {
    msg = "Lower throttle first";
    return false;
  }
  armed = false;
  locked = false;
  ail = ele = rud = 1500;
  gesture(1100);
  output(true);
  Serial.println("CMD: DISARM");
  msg = "DISARMING";
  return true;
}

void doKill() {
  thr = THR_MIN;
  ail = ele = rud = 1500;
  armed = false;
  locked = false;
  gesture(1100);
  output(true);
  Serial.println("CMD: KILL");
}

void applyControlValues(int inThr, int inAil, int inEle, int inRud, bool ackUnlock) {
  lastCmd = millis();
  if (locked && !ackUnlock) {
    return;
  }
  locked = false;
  ail = constrain(inAil, CH_MIN, CH_MAX);
  ele = constrain(inEle, CH_MIN, CH_MAX);
  rud = constrain(inRud, CH_MIN, CH_MAX);
  thr = armed ? constrain(inThr, THR_MIN, THR_MAX) : THR_MIN;
  output();
}

// --- HTTP Handlers (Wi-Fi fallback) ---
void handleControl() {
  if (!(server.hasArg("t") && server.hasArg("a") && server.hasArg("e") && server.hasArg("r"))) {
    return replyText(400, "BAD");
  }
  applyControlValues(
    server.arg("t").toInt(),
    server.arg("a").toInt(),
    server.arg("e").toInt(),
    server.arg("r").toInt(),
    server.arg("k") == "1"
  );
  replyText(200, buildTelemetryLine());
}

void handleVerifyControl() {
  if (server.hasArg("cmd") && server.arg("cmd") == "TEST") {
    lastCmd = millis();
    Serial.println("Smartphone Connected Successfully");
    replyText(200, "ESP32 Communication Successful");
  } else {
    replyText(400, "Invalid Command");
  }
}

void handleArm() {
  String msg;
  bool ok = doArm(msg);
  replyText(ok ? 200 : 409, msg);
}

void handleDisarm() {
  String msg;
  bool ok = doDisarm(msg);
  replyText(ok ? 200 : 409, msg);
}

void handleKill() {
  doKill();
  replyText(200, "KILLED");
}

void handleStatus() {
  int out[4];
  computeOutputs(out);
  unsigned long now = millis();
  unsigned long age = (lastCmd == 0) ? 0 : (now - lastCmd);

  String json = "{";
  json += "\"state\":\"" + String(stateLabel()) + "\",";
  json += "\"armed\":" + String(armed ? "true" : "false") + ",";
  json += "\"locked\":" + String(locked ? "true" : "false") + ",";
  json += "\"uptimeMs\":" + String(now) + ",";
  json += "\"lastCmdAgeMs\":" + String(age) + ",";
  json += "\"clients\":" + String(WiFi.softAPgetStationNum()) + ",";
  json += "\"channels\":{\"ail\":" + String(ail) + ",\"ele\":" + String(ele) +
          ",\"thr\":" + String(thr) + ",\"rud\":" + String(rud) + "},";
  json += "\"out\":{\"ail\":" + String(out[0]) + ",\"ele\":" + String(out[1]) +
          ",\"thr\":" + String(out[2]) + ",\"rud\":" + String(out[3]) + "},";
  json += "\"telemetry\":{";
  json += "\"altM\":" + (altValid ? String(relAltM, 1) : String("null")) + ",";
  json += "\"tofMm\":" + String(tofMm) + ",";
  json += "\"batV\":" + String(batVoltageV, 2) + ",";
  json += "\"sats\":" + String(gpsSats) + ",";
  json += "\"gpsFix\":" + String(gpsFix ? "true" : "false") + ",";
  json += "\"lat\":" + String(gpsLat, 6) + ",";
  json += "\"lon\":" + String(gpsLon, 6) + ",";
  json += "\"hdg\":" + (hdgValid ? String(headingDeg, 0) : String("null"));
  json += "},";
  json += "\"sensors\":{\"bmp180\":" + String(bmpOk ? "true" : "false") +
          ",\"vl53l0x\":" + String(tofOk ? "true" : "false") +
          ",\"compass\":" + String(compassOk ? "true" : "false") + "},";
  json += "\"radioBaud\":" + String(RADIO_BAUD) + ",";
  json += "\"thrMax\":" + String(THR_MAX) + ",";
  json += "\"failsafeTimeoutMs\":" + String(FAILSAFE_TIMEOUT_MS) + ",";
  json += "\"ssid\":\"" + String(SSID) + "\",";
  json += "\"ip\":\"" + WiFi.softAPIP().toString() + "\"";
  json += "}";
  replyJson(200, json);
}

void handleConfig() {
  bool changed = false;
  if (server.hasArg("reset") && server.arg("reset") == "1") {
    for (int i = 0; i < 4; i++) {
      trimUs[i] = 0;
      revCh[i] = false;
    }
    changed = true;
  }

  const char* trimKeys[4] = {"ta", "te", "tt", "tr"};
  const char* revKeys[4]  = {"ra", "re", "rt", "rr"};
  for (int i = 0; i < 4; i++) {
    if (server.hasArg(trimKeys[i])) {
      trimUs[i] = constrain(server.arg(trimKeys[i]).toInt(), -TRIM_LIMIT, TRIM_LIMIT);
      changed = true;
    }
    if (server.hasArg(revKeys[i])) {
      String val = server.arg(revKeys[i]);
      revCh[i] = (val == "1" || val == "true");
      changed = true;
    }
  }

  if (changed) {
    saveConfig();
    output(true);
    Serial.println("Config updated & saved");
  }
  replyJson(200, buildConfigJson());
}

void handlePing() {
  replyText(200, "PONG," + String(millis()));
}

void handleNotFound() {
  if (server.method() == HTTP_OPTIONS) {
    addCors();
    server.send(204);
    return;
  }
  replyText(404, "Not found");
}

// --- 433 MHz UART2 Command Parser ---
void handleRadioLine(const String& raw) {
  String line = raw;
  line.trim();
  if (line.length() == 0) return;

  char cmd = line.charAt(0);
  if (cmd == 'C' && line.length() > 2 && line.charAt(1) == ',') {
    // Format: C,<thr>,<ail>,<ele>,<rud>,<k>
    int p1 = line.indexOf(',', 2);
    int p2 = (p1 > 0) ? line.indexOf(',', p1 + 1) : -1;
    int p3 = (p2 > 0) ? line.indexOf(',', p2 + 1) : -1;
    int p4 = (p3 > 0) ? line.indexOf(',', p3 + 1) : -1;
    if (p1 > 0 && p2 > 0 && p3 > 0) {
      int inThr = line.substring(2, p1).toInt();
      int inAil = line.substring(p1 + 1, p2).toInt();
      int inEle = line.substring(p2 + 1, p3).toInt();
      int inRud = (p4 > 0) ? line.substring(p3 + 1, p4).toInt() : line.substring(p3 + 1).toInt();
      bool ack = (p4 > 0) && (line.substring(p4 + 1).toInt() == 1);
      applyControlValues(inThr, inAil, inEle, inRud, ack);
      RadioSerial.println(buildTelemetryLine());
    }
  } else if (cmd == 'A') {
    String msg;
    bool ok = doArm(msg);
    RadioSerial.println(ok ? "OK,ARMING" : ("ERR," + msg));
  } else if (cmd == 'D') {
    String msg;
    bool ok = doDisarm(msg);
    RadioSerial.println(ok ? "OK,DISARMING" : ("ERR," + msg));
  } else if (cmd == 'K') {
    doKill();
    RadioSerial.println("OK,KILLED");
  } else if (cmd == 'P') {
    lastCmd = millis();
    RadioSerial.println("OK,433MHZ_READY");
  }
}

void pollRadio() {
  while (RadioSerial.available()) {
    char c = (char)RadioSerial.read();
    if (c == '\n') {
      handleRadioLine(radioBuf);
      radioBuf = "";
    } else if (c != '\r' && radioBuf.length() < 96) {
      radioBuf += c;
    }
  }
}

// --- Lightweight NMEA $GxGGA parser (no external library needed) ---
double nmeaToDecimal(const String& coord, const String& hemi) {
  if (coord.length() < 4) return 0.0;
  int dot = coord.indexOf('.');
  if (dot < 3) return 0.0;
  int degLen = dot - 2;
  double deg = coord.substring(0, degLen).toDouble();
  double mins = coord.substring(degLen).toDouble();
  double val = deg + (mins / 60.0);
  if (hemi == "S" || hemi == "W") val = -val;
  return val;
}

void parseGgaSentence(const String& s) {
  // Split up to 10 comma-separated fields
  String fields[10];
  int start = 0;
  int idx = 0;
  while (idx < 10) {
    int comma = s.indexOf(',', start);
    if (comma < 0) {
      fields[idx++] = s.substring(start);
      break;
    }
    fields[idx++] = s.substring(start, comma);
    start = comma + 1;
  }
  if (idx < 8) return;
  int fixQuality = fields[6].toInt();
  gpsSats = fields[7].toInt();
  gpsFix = (fixQuality > 0);
  if (gpsFix && fields[2].length() > 0 && fields[4].length() > 0) {
    gpsLat = nmeaToDecimal(fields[2], fields[3]);
    gpsLon = nmeaToDecimal(fields[4], fields[5]);
  }
}

void pollGps() {
  while (GpsSerial.available()) {
    char c = (char)GpsSerial.read();
    if (c == '\n') {
      gpsBuf.trim();
      if (gpsBuf.startsWith("$GPGGA") || gpsBuf.startsWith("$GNGGA")) {
        parseGgaSentence(gpsBuf);
      }
      gpsBuf = "";
    } else if (c != '\r' && gpsBuf.length() < 120) {
      gpsBuf += c;
    }
  }
}

// --- Battery + I2C Sensors ---
void initSensors() {
  Wire.begin(I2C_SDA_PIN, I2C_SCL_PIN);
  pinMode(BAT_ADC_PIN, INPUT);

#if HAS_BMP180_LIB
  bmpOk = bmp.begin();
  if (bmpOk) {
    bmpBaseAltM = bmp.readAltitude();
    altValid = true;
    Serial.println("Sensor OK: BMP180");
  } else {
    Serial.println("Sensor not detected: BMP180");
  }
#endif

#if HAS_VL53L0X_LIB
  tofOk = lox.begin(0x29, false, &Wire);
  if (tofOk) {
    Serial.println("Sensor OK: VL53L0X");
  } else {
    Serial.println("Sensor not detected: VL53L0X");
  }
#endif

#if HAS_COMPASS_LIB
  Wire.beginTransmission(0x0D);
  compassOk = (Wire.endTransmission() == 0);
  if (compassOk) {
    compass.init();
    Serial.println("Sensor OK: QMC5883 Compass");
  } else {
    Serial.println("Sensor not detected: QMC5883 Compass");
  }
#endif
}

void pollSensors() {
  // 0-25V resistor divider on GPIO 34 (input-only ADC1, Wi-Fi safe)
  uint32_t mv = analogReadMilliVolts(BAT_ADC_PIN);
  float rawV = (mv / 1000.0f) * BAT_DIVIDER_RATIO * BAT_CAL_FACTOR;
  if (batVoltageV < 0.1f) {
    batVoltageV = rawV;
  } else {
    batVoltageV = batVoltageV * 0.8f + rawV * 0.2f;  // smooth jitter
  }

#if HAS_BMP180_LIB
  if (bmpOk) {
    relAltM = bmp.readAltitude() - bmpBaseAltM;
    altValid = true;
  }
#endif

#if HAS_VL53L0X_LIB
  if (tofOk) {
    VL53L0X_RangingMeasurementData_t measure;
    lox.rangingTest(&measure, false);
    if (measure.RangeStatus != 4 && measure.RangeMilliMeter <= 2000) {
      tofMm = measure.RangeMilliMeter;
    } else {
      tofMm = -1;
    }
  }
#endif

#if HAS_COMPASS_LIB
  if (compassOk) {
    compass.read();
    int az = compass.getAzimuth();
    headingDeg = (az < 0) ? (az + 360.0f) : (float)az;
    hdgValid = true;
  }
#endif
}

void setup() {
  Serial.begin(115200);
  delay(200);

  loadConfig();

  // Attach PWM channels safely at neutral / idle before starting radios
  for (int i = 0; i < 4; i++) {
    ch[i].setPeriodHertz(50);
    ch[i].attach(PINS[i], 900, 2100);
  }
  output(true);

  // Start 433 MHz Telemetry Radio (UART2) & GPS (UART1)
  RadioSerial.begin(RADIO_BAUD, SERIAL_8N1, RADIO_RX_PIN, RADIO_TX_PIN);
  GpsSerial.begin(GPS_BAUD, SERIAL_8N1, GPS_RX_PIN, GPS_TX_PIN);

  initSensors();

  // Keep Wi-Fi AP alive as bench-test fallback
  WiFi.mode(WIFI_AP);
  WiFi.setSleep(false);
  WiFi.softAP(SSID, PASS, 1, 0, 1);

  Serial.println("=================================");
  Serial.println("Blue Bird Drone Controller Ready");
  Serial.print("433 MHz UART2: "); Serial.print(RADIO_BAUD); Serial.println(" baud");
  Serial.print("Wi-Fi Fallback SSID: "); Serial.println(SSID);
  Serial.print("IP Address: "); Serial.println(WiFi.softAPIP());
  Serial.println("=================================");

  server.on("/", HTTP_GET, [] {
    addCors();
    server.send_P(200, "text/html", PAGE);
  });
  server.on("/control", HTTP_GET, handleVerifyControl);
  server.on("/c", HTTP_GET, handleControl);
  server.on("/arm", HTTP_GET, handleArm);
  server.on("/disarm", HTTP_GET, handleDisarm);
  server.on("/kill", HTTP_GET, handleKill);
  server.on("/status", HTTP_GET, handleStatus);
  server.on("/config", HTTP_GET, handleConfig);
  server.on("/config", HTTP_POST, handleConfig);
  server.on("/ping", HTTP_GET, handlePing);
  server.onNotFound(handleNotFound);

  server.begin();
}

void loop() {
  server.handleClient();
  pollRadio();
  pollGps();

  unsigned long now = millis();

  if (now - lastSensorPoll >= 100) {
    lastSensorPoll = now;
    pollSensors();
  }

  // Push heartbeat telemetry at 2 Hz when idle so app sees live sensors before arming
  if (now - lastRadioTelem >= 500) {
    lastRadioTelem = now;
    if (now - lastCmd > 250) {
      RadioSerial.println(buildTelemetryLine());
    }
  }

  // Link-loss failsafe: center sticks and ramp throttle down 100 us/s
  if (armed && (now - lastCmd > FAILSAFE_TIMEOUT_MS)) {
    if (!locked) {
      locked = true;
      Serial.println("FAILSAFE: Link lost! Ramping throttle down...");
    }
    ail = ele = rud = 1500;
    if (now - lastRamp >= 50) {
      lastRamp = now;
      if (thr > THR_MIN) {
        thr = max(THR_MIN, thr - 5);
      } else {
        armed = false;
        locked = false;
        gesture(1100);
        Serial.println("FAILSAFE: Disarmed at idle throttle.");
      }
    }
  }

  output();
}
