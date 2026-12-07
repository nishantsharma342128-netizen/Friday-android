package com.nishant.jarvis

/** v1.26 Arduino/ESP32 code templates for the EDITH Designer. {{PINS}} etc. are filled from the wire list by [DesignCode]. */
object DesignSrc {
    val ARM_ESP32 = """// JARVIS Robotic Arm — ESP32 + {{N}} servos, WiFi slider control
// Library: ESP32Servo (Arduino IDE > Library Manager). Board: ESP32 Dev Module.
#include <WiFi.h>
#include <WebServer.h>
#include <ESP32Servo.h>

{{PINS}}
const int MIN_ANGLE = 10;   // apne arm ke hisaab se limit
const int MAX_ANGLE = 170;

{{SERVO_DECL}}
WebServer server(80);

String page() {
  String h = "<html><head><meta name=viewport content='width=device-width'><style>body{background:#051B21;color:#9ff3ff;font-family:sans-serif}input{width:90%}</style></head><body><h3>Friday ARM</h3>";
{{SLIDERS}}
  h += "<script>function s(j,v){fetch('/set?j='+j+'&a='+v)}</script></body></html>";
  return h;
}

void handleSet() {
  int j = server.arg("j").toInt();
  int a = constrain(server.arg("a").toInt(), MIN_ANGLE, MAX_ANGLE);
  if (j >= 0 && j < JOINTS) servos[j].write(a);
  server.send(200, "text/plain", "ok");
}

void setup() {
  Serial.begin(115200);
  for (int i = 0; i < JOINTS; i++) {
    servos[i].setPeriodHertz(50);
    servos[i].attach(pins[i], 500, 2400);
    servos[i].write(90);
    delay(200);   // ek-ek karke, taaki adapter pe jhatka na pade
  }
  WiFi.softAP("Friday-ARM", "isha1234");
  Serial.println(WiFi.softAPIP());   // 192.168.4.1
  server.on("/", []() { server.send(200, "text/html", page()); });
  server.on("/set", handleSet);
  server.begin();
}

void loop() {
  server.handleClient();
}
"""
    val ARM_UNO = """// Friday Robotic Arm — Arduino Uno + {{N}} servos, Serial control ("b 120", "s 60", "e 90", "g 30")
#include <Servo.h>

{{PINS}}
const int MIN_ANGLE = 10;
const int MAX_ANGLE = 170;

{{SERVO_DECL}}

void setup() {
  Serial.begin(9600);
  for (int i = 0; i < JOINTS; i++) {
    servos[i].attach(pins[i]);
    servos[i].write(90);
    delay(200);
  }
  Serial.println("Friday ARM ready: b/s/e/g/w/r <angle>");
}

void loop() {
  if (Serial.available()) {
    char c = Serial.read();
    int a = constrain(Serial.parseInt(), MIN_ANGLE, MAX_ANGLE);
    int j = String("bsegwr").indexOf(c);
    if (j >= 0 && j < JOINTS) { servos[j].write(a); Serial.println(a); }
  }
}
"""
    val CAR_ESP32 = """// JARVIS Robot Car — ESP32 + L298N{{US_TITLE}}, WiFi buttons
#include <WiFi.h>
#include <WebServer.h>

{{PINS}}
const int SPEED = 200;          // 0-255
const int STOP_CM = 20;         // itne paas deewar = ruk jao

WebServer server(80);
char mode = 's';

void drive(int l, int r) {      // -255..255
  digitalWrite(PIN_IN1, l > 0); digitalWrite(PIN_IN2, l < 0);
  digitalWrite(PIN_IN3, r > 0); digitalWrite(PIN_IN4, r < 0);
  analogWrite(PIN_ENA, abs(l)); analogWrite(PIN_ENB, abs(r));
}
{{US_FN}}
void go(char m) {
  mode = m;
  if (m == 'f') drive(SPEED, SPEED);
  else if (m == 'b') drive(-SPEED, -SPEED);
  else if (m == 'l') drive(-SPEED, SPEED);
  else if (m == 'r') drive(SPEED, -SPEED);
  else drive(0, 0);
}

const char PAGE[] PROGMEM = "<html><head><meta name=viewport content='width=device-width'><style>body{background:#051B21;text-align:center}button{width:28%;height:80px;font-size:32px;margin:4px}</style></head><body>"
  "<button onclick=\"c('f')\">&#9650;</button><br><button onclick=\"c('l')\">&#9664;</button><button onclick=\"c('s')\">&#9632;</button><button onclick=\"c('r')\">&#9654;</button><br><button onclick=\"c('b')\">&#9660;</button>"
  "<script>function c(m){fetch('/go?m='+m)}</script></body></html>";

void setup() {
  Serial.begin(115200);
  int outs[] = {PIN_ENA, PIN_IN1, PIN_IN2, PIN_ENB, PIN_IN3, PIN_IN4};
  for (int p : outs) pinMode(p, OUTPUT);
{{US_SETUP}}
  go('s');
  WiFi.softAP("Friday-CAR", "isha1234");
  server.on("/", []() { server.send_P(200, "text/html", PAGE); });
  server.on("/go", []() { go(server.arg("m").charAt(0)); server.send(200, "text/plain", "ok"); });
  server.begin();
}

void loop() {
  server.handleClient();
{{US_LOOP}}
}
"""
    val CAR_UNO = """// JARVIS Robot Car — Arduino Uno + L298N{{US_TITLE}}, Serial control (f/b/l/r/s)
{{PINS}}
const int SPEED = 200;
const int STOP_CM = 20;
char mode = 's';

void drive(int l, int r) {
  digitalWrite(PIN_IN1, l > 0); digitalWrite(PIN_IN2, l < 0);
  digitalWrite(PIN_IN3, r > 0); digitalWrite(PIN_IN4, r < 0);
  analogWrite(PIN_ENA, abs(l)); analogWrite(PIN_ENB, abs(r));
}
{{US_FN}}
void go(char m) {
  mode = m;
  if (m == 'f') drive(SPEED, SPEED);
  else if (m == 'b') drive(-SPEED, -SPEED);
  else if (m == 'l') drive(-SPEED, SPEED);
  else if (m == 'r') drive(SPEED, -SPEED);
  else drive(0, 0);
}

void setup() {
  Serial.begin(9600);
  int outs[] = {PIN_ENA, PIN_IN1, PIN_IN2, PIN_ENB, PIN_IN3, PIN_IN4};
  for (int i = 0; i < 6; i++) pinMode(outs[i], OUTPUT);
{{US_SETUP}}
  go('s');
}

void loop() {
  if (Serial.available()) go(Serial.read());
{{US_LOOP}}
}
"""
    val LINE_UNO = """// JARVIS Line Follower — Arduino Uno + 2 IR sensors + L298N
{{PINS}}
const int SPEED = 150;

void drive(int l, int r) {
  digitalWrite(PIN_IN1, l > 0); digitalWrite(PIN_IN2, l < 0);
  digitalWrite(PIN_IN3, r > 0); digitalWrite(PIN_IN4, r < 0);
  analogWrite(PIN_ENA, abs(l)); analogWrite(PIN_ENB, abs(r));
}

void setup() {
  int outs[] = {PIN_ENA, PIN_IN1, PIN_IN2, PIN_ENB, PIN_IN3, PIN_IN4};
  for (int i = 0; i < 6; i++) pinMode(outs[i], OUTPUT);
  pinMode(PIN_IR_L, INPUT);
  pinMode(PIN_IR_R, INPUT);
}

void loop() {
  bool l = digitalRead(PIN_IR_L);   // HIGH = kaali line (kuch module mein ulta hota hai)
  bool r = digitalRead(PIN_IR_R);
  if (!l && !r) drive(SPEED, SPEED);
  else if (l && !r) drive(-SPEED / 2, SPEED);
  else if (!l && r) drive(SPEED, -SPEED / 2);
  else drive(0, 0);
}
"""
    val PLANT_ESP32 = """// JARVIS Plant Watering — ESP32 + capacitive soil sensor + relay + pump
{{PINS}}
int DRY_LEVEL = 2600;   // Serial Monitor mein sookhi/geeli value dekh ke set karo
const unsigned long PUMP_MS = 3000;

void setup() {
  Serial.begin(115200);
  pinMode(PIN_RELAY, OUTPUT);
  digitalWrite(PIN_RELAY, LOW);
}

void loop() {
  int v = analogRead(PIN_SOIL);   // zyada = sookha
  Serial.println(v);
  if (v > DRY_LEVEL) {
    digitalWrite(PIN_RELAY, HIGH);
    delay(PUMP_MS);
    digitalWrite(PIN_RELAY, LOW);
    delay(60000);                 // paani faile, phir check
  }
  delay(2000);
}
"""
    val HOME_ESP32 = """// JARVIS Smart Home — ESP32 + 4-channel relay, WiFi buttons
#include <WiFi.h>
#include <WebServer.h>

{{PINS}}
const int relays[] = {PIN_R1, PIN_R2, PIN_R3, PIN_R4};
bool on[4] = {false, false, false, false};
const bool ACTIVE_LOW = true;   // zyadatar relay module LOW pe ON hote hain
WebServer server(80);

void setRelay(int i, bool v) { on[i] = v; digitalWrite(relays[i], (v ^ ACTIVE_LOW) ? HIGH : LOW); }

String page() {
  String h = "<html><head><meta name=viewport content='width=device-width'><style>body{background:#051B21;color:#fff;font-family:sans-serif}a{display:block;margin:10px;padding:22px;background:#04717F;color:#fff;font-size:22px;text-decoration:none;border-radius:12px}</style></head><body>";
  for (int i = 0; i < 4; i++) h += "<a href='/t?i=" + String(i) + "'>Switch " + String(i + 1) + (on[i] ? " : ON" : " : OFF") + "</a>";
  return h + "</body></html>";
}

void setup() {
  for (int i = 0; i < 4; i++) { pinMode(relays[i], OUTPUT); setRelay(i, false); }
  WiFi.softAP("Friday-HOME", "isha1234");
  server.on("/", []() { server.send(200, "text/html", page()); });
  server.on("/t", []() { int i = server.arg("i").toInt(); if (i >= 0 && i < 4) setRelay(i, !on[i]); server.sendHeader("Location", "/"); server.send(303); });
  server.begin();
}

void loop() { server.handleClient(); }
"""
    val WEATHER_ESP32 = """// Friday Weather Station — ESP32 + DHT22 + 0.96" OLED
// Libraries: DHT sensor library (Adafruit), Adafruit SSD1306, Adafruit GFX
#include <Wire.h>
#include <DHT.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>

{{PINS}}
DHT dht(PIN_DHT, DHT22);
Adafruit_SSD1306 oled(128, 64, &Wire, -1);

void setup() {
  Serial.begin(115200);
  Wire.begin(PIN_SDA, PIN_SCL);
  oled.begin(SSD1306_SWITCHCAPVCC, 0x3C);
  dht.begin();
}

void loop() {
  float t = dht.readTemperature();
  float h = dht.readHumidity();
  oled.clearDisplay();
  oled.setTextColor(SSD1306_WHITE);
  oled.setTextSize(2);
  oled.setCursor(0, 8);
  oled.print(t, 1); oled.println(" C");
  oled.print(h, 0); oled.println(" %");
  oled.display();
  delay(2000);
}
"""
    val DRONE_NOTES = """// JARVIS Drone — no DIY flight code (honest)
// Use a ready F405 flight controller with Betaflight firmware.
// Betaflight Configurator checklist:
// 1. Ports: UART2 = Serial RX (ELRS receiver)
// 2. Configuration: Receiver = CRSF, ESC protocol = DSHOT600
// 3. Motors tab (PROPS OFF!): check order 1-4 and direction
// 4. Modes: ARM on a switch, ANGLE mode for beginners
// 5. Failsafe: Drop (or GPS rescue if GPS fitted)
"""
}
