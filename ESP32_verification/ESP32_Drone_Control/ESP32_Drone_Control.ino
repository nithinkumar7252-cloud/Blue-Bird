// ESP32 -> KK2.1.5 Wi-Fi Drone Controller Bridge (Upgraded)
// Libraries: ESP32 board package + ESP32Servo (Preferences is built-in)
// Wi-Fi AP: "DRONE_CONTROLLER" (verified with ESP32_verification.ino)
// Phone / App: connect to Wi-Fi "DRONE_CONTROLLER", target http://192.168.4.1
//
// Wiring (see 02_Circuit_Diagram.png):
//   GPIO 25 -> AIL (Roll)
//   GPIO 26 -> ELE (Pitch)
//   GPIO 27 -> THR (Throttle)
//   GPIO 14 -> RUD (Yaw)
//   GND     -> KK2.1.5 receiver GND (-)

#include <WiFi.h>
#include <WebServer.h>
#include <ESP32Servo.h>
#include <Preferences.h>

// Verified Wi-Fi credentials (matching ESP32_verification.ino)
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

WebServer server(80);
Servo ch[4];
Preferences prefs;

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
    // Apply trim except during throttle idle (1000) or arm/disarm gesture on yaw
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

void handleControl() {
  if (!(server.hasArg("t") && server.hasArg("a") && server.hasArg("e") && server.hasArg("r"))) {
    return replyText(400, "BAD");
  }
  lastCmd = millis();
  if (locked && server.arg("k") != "1") {
    return replyText(200, "LOCKED," + String(thr));
  }
  locked = false;
  ail = constrain(server.arg("a").toInt(), CH_MIN, CH_MAX);
  ele = constrain(server.arg("e").toInt(), CH_MIN, CH_MAX);
  rud = constrain(server.arg("r").toInt(), CH_MIN, CH_MAX);
  thr = armed ? constrain(server.arg("t").toInt(), THR_MIN, THR_MAX) : THR_MIN;
  output();
  replyText(200, String(armed ? "ARMED," : "DISARMED,") + String(thr));
}

void handleVerifyControl() {
  // Preserves compatibility with ESP32_verification.ino
  if (server.hasArg("cmd") && server.arg("cmd") == "TEST") {
    lastCmd = millis();
    Serial.println("Smartphone Connected Successfully");
    replyText(200, "ESP32 Communication Successful");
  } else {
    replyText(400, "Invalid Command");
  }
}

void handleArm() {
  if (thr > THR_MIN || locked) {
    return replyText(409, "Cannot arm now (lower throttle / clear lock)");
  }
  armed = true;
  lastCmd = millis();
  gesture(1900);
  output(true);
  Serial.println("CMD: ARM");
  replyText(200, "ARMING");
}

void handleDisarm() {
  if (thr > THR_MIN) {
    return replyText(409, "Lower throttle first");
  }
  armed = false;
  locked = false;
  ail = ele = rud = 1500;
  gesture(1100);
  output(true);
  Serial.println("CMD: DISARM");
  replyText(200, "DISARMING");
}

void handleKill() {
  thr = THR_MIN;
  ail = ele = rud = 1500;
  armed = false;
  locked = false;
  gesture(1100);
  output(true);
  Serial.println("CMD: KILL");
  replyText(200, "KILLED");
}

void handleStatus() {
  int out[4];
  computeOutputs(out);
  unsigned long now = millis();
  unsigned long age = (lastCmd == 0) ? 0 : (now - lastCmd);
  bool failsafeActive = locked;

  String json = "{";
  json += "\"state\":\"" + String(stateLabel()) + "\",";
  json += "\"armed\":" + String(armed ? "true" : "false") + ",";
  json += "\"locked\":" + String(locked ? "true" : "false") + ",";
  json += "\"failsafe\":" + String(failsafeActive ? "true" : "false") + ",";
  json += "\"uptimeMs\":" + String(now) + ",";
  json += "\"lastCmdAgeMs\":" + String(age) + ",";
  json += "\"hasCmd\":" + String(lastCmd > 0 ? "true" : "false") + ",";
  json += "\"clients\":" + String(WiFi.softAPgetStationNum()) + ",";
  json += "\"channels\":{\"ail\":" + String(ail) + ",\"ele\":" + String(ele) +
          ",\"thr\":" + String(thr) + ",\"rud\":" + String(rud) + "},";
  json += "\"out\":{\"ail\":" + String(out[0]) + ",\"ele\":" + String(out[1]) +
          ",\"thr\":" + String(out[2]) + ",\"rud\":" + String(out[3]) + "},";
  json += "\"trim\":{\"ail\":" + String(trimUs[0]) + ",\"ele\":" + String(trimUs[1]) +
          ",\"thr\":" + String(trimUs[2]) + ",\"rud\":" + String(trimUs[3]) + "},";
  json += "\"rev\":{\"ail\":" + String(revCh[0] ? "true" : "false") +
          ",\"ele\":" + String(revCh[1] ? "true" : "false") +
          ",\"thr\":" + String(revCh[2] ? "true" : "false") +
          ",\"rud\":" + String(revCh[3] ? "true" : "false") + "},";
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

void setup() {
  Serial.begin(115200);
  delay(200);

  loadConfig();

  // Attach PWM channels safely at neutral / idle before starting Wi-Fi
  for (int i = 0; i < 4; i++) {
    ch[i].setPeriodHertz(50);
    ch[i].attach(PINS[i], 900, 2100);
  }
  output(true);

  WiFi.mode(WIFI_AP);
  WiFi.setSleep(false);  // minimize Wi-Fi latency spikes for control loop
  WiFi.softAP(SSID, PASS, 1, 0, 1);  // channel 1, visible, 1 phone max

  Serial.println("=================================");
  Serial.println("Blue Bird Drone Controller Ready");
  Serial.print("SSID: "); Serial.println(SSID);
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
  Serial.println("HTTP Server Started on port 80");
}

void loop() {
  server.handleClient();
  unsigned long now = millis();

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
