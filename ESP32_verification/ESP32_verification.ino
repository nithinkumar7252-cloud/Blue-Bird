#include <WiFi.h>
#include <WebServer.h>

const char* ssid = "DRONE_CONTROLLER";
const char* password = "drone12345";

WebServer server(80);

unsigned long lastCommand = 0;

const char webpage[] PROGMEM = R"rawliteral(
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Drone Controller</title>
<style>
body {
  background: #151515;
  color: white;
  font-family: Arial;
  text-align: center;
}
button {
  padding: 15px 25px;
  margin: 10px;
  background: #00a86b;
  border: none;
  color: white;
  border-radius: 8px;
}
</style>
</head>

<body>
<h2>ESP32 DRONE CONTROLLER</h2>

<p id="status">Disconnected</p>

<button onclick="sendCommand('TEST')">
TEST CONNECTION
</button>

<script>
async function sendCommand(cmd) {
  try {
    const response = await fetch('/control?cmd=' + cmd);
    document.getElementById('status').innerText =
      await response.text();
  }
  catch(e) {
    document.getElementById('status').innerText =
      'Connection Error';
  }
}
</script>
</body>
</html>
)rawliteral";

void setup() {

  Serial.begin(115200);

  WiFi.softAP(ssid, password);

  Serial.println("Drone Controller Started");

  Serial.print("IP Address: ");
  Serial.println(WiFi.softAPIP());

  server.on("/", []() {
    server.send(200, "text/html", webpage);
  });

  server.on("/control", []() {

    if (server.hasArg("cmd") &&
        server.arg("cmd") == "TEST") {

      lastCommand = millis();

      Serial.println("Smartphone Connected Successfully");

      server.send(200, "text/plain",
                  "ESP32 Communication Successful");

    } else {

      server.send(400, "text/plain", "Invalid Command");

    }

  });

  server.begin();

  Serial.println("Web Server Started");
}

void loop() {

  server.handleClient();

}