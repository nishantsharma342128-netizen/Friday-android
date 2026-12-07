package com.nishant.jarvis

import org.json.JSONObject
import java.util.Locale

/** v1.29: an EDITH spec → a full [Design] (parts, pins, wires, rails, generated code, guide, 3D). Deterministic, so the same spec = same design. */
object DesignBuild {
    private val COLORS = listOf("#FF9F1C", "#FFD60A", "#3DDC97", "#4CC9F0", "#B388FF", "#FF6B9A", "#F97316", "#22D3EE")
    private const val RED = "#FF3B3B"; private const val GND = "#222222"; private const val ORANGE = "#FF9F1C"
    private val ACTIVE_LOW = setOf("ir_obstacle", "ir_line", "flame", "button")
    private val ANALOG = setOf("ldr", "soil", "gas", "rain", "water", "flex", "pot")

    data class Inst(val id: String, val type: String, val idx: Int, val of: Int, val lib: LibPart, val label: String)
    fun base(type: String) = when (type) { "sg90", "mg996r" -> "SERVO"; "ultrasonic" -> "US"; "ir_obstacle" -> "IR"; "ir_line" -> "LINE"; "button" -> "BTN"; "dht22" -> "DHT"; "hc05" -> "BT"; "mpu6050" -> "MPU"
        else -> type.uppercase(Locale.ROOT) }
    /** PIN_SERVO1, PIN_US_TRIG, PIN_LED2, PIN_ENA (driver), PIN_SDA. */
    fun pinName(i: Inst, pin: String): String = when {
        i.type == "l298n" -> "PIN_$pin"
        pin == "SDA" || pin == "SCL" -> "PIN_$pin"
        i.lib.pins.size == 1 -> "PIN_${base(i.type)}${if (i.of > 1) i.idx.toString() else ""}"
        else -> "PIN_${base(i.type)}${if (i.of > 1) i.idx.toString() else ""}_$pin"
    }
    fun varName(i: Inst) = (if (i.type == "dht22") "tempC" else base(i.type).lowercase(Locale.ROOT)) + (if (i.of > 1) i.idx.toString() else "")   // "dht" is the sensor object

    /** Spec → instances; board-specific clean-up (ESP32 has Bluetooth built in; pump/fan need a relay; servos/relays need a supply). */
    fun normalize(s0: DSpec): DSpec {
        var s = s0
        val servos = s.count("sg90") + s.count("mg996r")
        if (s.board == "UNO" && servos > 6) s = s.copy(board = "ESP32")
        if (s.board == "ESP32" && s.count("hc05") > 0) s = s.copy(parts = s.parts.filter { it.type != "hc05" }, note = (s.note + " ESP32 mein Bluetooth already hai — HC-05 ki zaroorat nahi.").trim())
        var parts = s.parts
        if (parts.any { it.type == "pump" || it.type == "fan" } && parts.none { it.type == "relay" }) parts = parts + DSpecPart("relay", 1, "")
        if (s.body == "car" || parts.any { it.type == "motor" }) {
            for (t in listOf("chassis", "motor", "l298n", "battery")) if (parts.none { it.type == t }) parts = parts + DSpecPart(t, 1, "")
            parts = parts.map { if (it.type == "motor" || it.type == "l298n" || it.type == "chassis" || it.type == "battery") it.copy(qty = 1) else it }
        }
        if (parts.any { it.type in setOf("sg90", "mg996r", "pump", "relay", "fan") } && parts.none { it.type == "psu" }) parts = parts + DSpecPart("psu", 1, "")
        if (parts.any { it.type == "sg90" } && parts.any { it.type == "mg996r" }) { val n = s.count("sg90") + s.count("mg996r"); parts = parts.filter { it.type != "sg90" }.map { if (it.type == "mg996r") it.copy(qty = n.coerceAtMost(6)) else it } }
        val body = if (parts.any { it.type == "motor" }) "car" else s.body
        return s.copy(parts = parts, body = body)
    }

    fun instances(s: DSpec): List<Inst> = s.parts.flatMap { p ->
        val lib = DesignLib.get(p.type)!!
        val pinned = lib.pins.isNotEmpty() || p.type in setOf("pump", "fan")
        if (!pinned || p.type == "l298n") listOf(Inst(p.type, p.type, 1, 1, lib, p.label)) else (1..p.qty).map { i -> Inst(if (p.qty > 1) "${p.type}_$i" else p.type, p.type, i, p.qty, lib, p.label) }
    }

    // ------------------------------------------------------------------ pins
    class Pins(val board: String, i2c: Boolean, servo: Boolean) {
        private val used = HashSet<String>()
        private val esOut = DesignBoards.ESP32_OUT.filter { !(i2c && (it == 21 || it == 22)) }
        private fun take(c: List<String>): String = c.firstOrNull { it !in used }?.also { used += it } ?: throw IllegalStateException("pins khatam")
        private val unoPwmServo = listOf(9, 10, 11, 6, 5, 3).map { "D$it" }
        private val unoPwmOther = (if (servo) listOf(5, 6, 3, 11) else listOf(9, 10, 11, 6, 5, 3)).map { "D$it" }
        private val unoDig = listOf(2, 4, 7, 8, 12, 13, 3, 5, 6, 11, 9, 10).map { "D$it" }
        private val unoAn = (if (i2c) listOf(0, 1, 2, 3) else listOf(0, 1, 2, 3, 4, 5)).map { "A$it" }
        fun pwm(servoPin: Boolean) = if (board == "UNO") take(if (servoPin) unoPwmServo else unoPwmOther) else take(esOut.map { "GPIO$it" })
        fun out() = if (board == "UNO") take(unoDig) else take(esOut.map { "GPIO$it" })
        fun inp() = if (board == "UNO") take(unoDig + unoAn) else take(listOf(36, 39, 34, 35).map { "GPIO$it" } + esOut.map { "GPIO$it" })
        fun ain() = if (board == "UNO") take(unoAn) else take(listOf(34, 35, 36, 39, 32, 33).map { "GPIO$it" })
        fun data() = out()
        val sda get() = if (board == "UNO") "A4" else "GPIO21"
        val scl get() = if (board == "UNO") "A5" else "GPIO22"
    }

    fun build(spec0: DSpec): Design {
        val s = normalize(spec0)
        val inst = instances(s)
        val i2c = inst.any { it.lib.pins.any { p -> p.kind == "SDA" } }
        val servoUsed = inst.any { it.type == "sg90" || it.type == "mg996r" }
        val pins = Pins(s.board, i2c, servoUsed)
        val heavy = inst.any { it.type == "mg996r" }
        val car = s.body == "car"
        val hasPsu = inst.any { it.type == "psu" }
        val uno = s.board == "UNO"
        // power sources
        val src5 = when { hasPsu -> "psu:+5V"; car -> "drv:5V"; else -> "board:5V" }
        val gnd5 = when { hasPsu -> "psu:GND"; car -> "drv:GND"; else -> "board:GND" }
        val parts = ArrayList<DPart>()
        val b = DesignBoards.boardPart(s.board)
        parts += if (hasPsu || car) b else b.copy(rail = "")
        val wires = ArrayList<DWire>()
        var ci = 0
        fun color() = COLORS[ci++ % COLORS.size]
        var sdaDone = false
        for (i in inst) {
            val lib = i.lib
            val rail = when { lib.rail == "3V3" && uno -> "5V"; else -> lib.rail }
            val pid = when (i.type) { "l298n" -> "drv"; "battery" -> "bat"; "psu" -> "psu"; else -> i.id }
            val nm = lib.name + (if (i.of > 1) " #${i.idx}" else "") + (if (i.label.isNotBlank()) " — ${i.label}" else "")
            val qty = if (i.type == "motor") 2 else 1
            parts += DPart(pid, if (i.type == "motor") "BO gear motor 6V + wheel" else nm, qty, if (i.type == "motor") lib.inrMin / 2 else lib.inrMin, if (i.type == "motor") lib.inrMax / 2 else lib.inrMax,
                lib.role, rail, if (i.type == "motor") lib.peakMa / 2 else lib.peakMa, if (i.type == "motor") lib.typMa / 2 else lib.typMa, lib.buy, lib.printable)
            // signal wires
            for (p in lib.pins) {
                val label = when (p.kind) { "PWM" -> pins.pwm(i.type == "sg90" || i.type == "mg996r"); "OUT" -> pins.out(); "IN" -> pins.inp(); "AIN" -> pins.ain(); "DATA" -> pins.data()
                    "SDA" -> pins.sda; "SCL" -> pins.scl; "TX", "RX" -> pins.out(); else -> pins.out() }
                val isBus = p.kind == "SDA" || p.kind == "SCL"
                val code = if (isBus && sdaDone) "" else pinName(i, p.pin)
                wires += DWire("board:$label", "$pid:${p.pin}", color(), code, if (i.type == "hc05" && p.pin == "RX") "HC-05 RX 3.3V hai: 1k + 2k divider lagao" else if (isBus && sdaDone) "I2C bus (shared)" else "")
            }
            if (lib.pins.any { it.kind == "SCL" }) sdaDone = true
            // power wires
            when {
                i.type == "sg90" || i.type == "mg996r" -> { wires += DWire(if (hasPsu) "psu:+5V" else src5, "$pid:V+", RED); wires += DWire(if (hasPsu) "psu:GND" else gnd5, "$pid:GND", GND) }
                i.type == "l298n" -> { wires += DWire("bat:+", "drv:12V", RED, note = "Battery + (7.4V)"); wires += DWire("bat:-", "drv:GND", GND); wires += DWire("drv:GND", "board:GND", GND, note = "Common ground zaroori") }
                i.type == "motor" -> { wires += DWire("drv:OUT1", "motor:L+", "#F2C94C"); wires += DWire("drv:OUT2", "motor:L-", "#F2C94C"); wires += DWire("drv:OUT3", "motor:R+", "#F2C94C"); wires += DWire("drv:OUT4", "motor:R-", "#F2C94C") }
                i.type == "pump" || i.type == "fan" -> { val r = inst.firstOrNull { it.type == "relay" }?.id ?: "relay"; wires += DWire("psu:+5V", "$r:COM", RED); wires += DWire("$r:NO", "$pid:+", RED); wires += DWire("psu:GND", "$pid:-", GND) }
                i.type in setOf("psu", "battery", "chassis", "box", "frame", "led", "button") -> {}
                rail == "3V3" -> { wires += DWire("board:3V3", "$pid:VCC", ORANGE); wires += DWire("board:GND", "$pid:GND", GND) }
                rail == "5V" -> { wires += DWire(src5, "$pid:VCC", RED); wires += DWire(gnd5, "$pid:GND", GND) }
            }
            if (i.type == "led") wires += DWire("$pid:-", "board:GND", GND, note = "220Ω resistor LED ke saath series mein")
            if (i.type == "button") wires += DWire("$pid:2", "board:GND", GND, note = "INPUT_PULLUP — dabane pe LOW")
        }
        if (hasPsu) { wires += DWire("psu:+5V", if (uno) "board:5V" else "board:VIN", RED, note = "Board ko bhi isi supply se (USB nikaal ke)"); wires += DWire("psu:GND", "board:GND", GND) }
        if (car && !hasPsu) wires += DWire("drv:5V", if (uno) "board:5V" else "board:VIN", RED, note = "L298N ka 5V se board (jumper laga ho)")
        if (car && hasPsu) { wires += DWire("drv:GND", "psu:GND", GND); wires += DWire("bat:+", "psu:IN", RED, note = "Buck converter battery se (7.4V → 5V)") }
        // power rails, sized to the real peak load (a 5V supply big enough for every servo stalling at once, with 20% margin)
        val peak5 = parts.filter { it.rail == "5V" }.sumOf { it.peakMa * it.qty }
        val cap5 = if (hasPsu) listOf(3000, 5000, 10_000).firstOrNull { peak5 <= it * 0.8 } ?: 10_000 else if (car) 500 else 450
        if (hasPsu && cap5 > 3000) { val k = parts.indexOfFirst { it.id == "psu" }; if (k >= 0) parts[k] = parts[k].copy(name = "5V ${cap5 / 1000}A supply (adapter / buck converter)", inrMin = if (cap5 >= 10_000) 550 else 350, inrMax = if (cap5 >= 10_000) 900 else 600, buy = "5v ${cap5 / 1000}a power supply") }
        val rails = ArrayList<DRail>()
        rails += DRail("5V", when { hasPsu -> "5V ${cap5 / 1000}A supply"; car -> "L298N ka 5V regulator"; uno -> "Arduino 5V pin (USB)"; else -> "ESP32 5V/VIN (USB)" }, cap5, src5.substringBefore(':'))
        if (!uno) rails += DRail("3V3", "ESP32 3.3V", 500, "board")
        if (car) rails += DRail("BAT", "2×18650 (7.4V)", 3000, "bat")
        val code = DesignGen.code(s, inst, this)
        val libs = DesignGen.libs(s, inst)
        val guide = s.guide.ifEmpty { defaultGuide(s, inst) } + listOf("Arduino IDE: board \"${if (uno) "Arduino Uno" else "ESP32 Dev Module"}\"" + (if (libs.isNotEmpty()) ", libraries: ${libs.joinToString(", ")}" else "") + " → Upload.", "Serial Monitor (115200) pe sensor values dikhengi — threshold wahan se set karo.")
        val safety = ArrayList<String>()
        if (servoUsed) safety += "Servo ko kabhi board ke 5V se mat chalao — alag supply (board reset/jal sakta hai)."
        if (inst.any { it.type == "relay" }) safety += "Relay pe 230V AC jodna ho to MCB band karke, electrician ke saath — beginner ho to sirf 5V load."
        if (car) safety += "18650 cell ulta mat lagao, charge sirf proper charger se."
        if (inst.any { it.type == "pump" }) safety += "Electronics paani se door dibbe mein."
        if (safety.isEmpty()) safety += "USB se test karo, taar dhyan se jodo (VCC/GND ulta = sensor kharab)."
        val notes = ArrayList<String>(listOf("Prices approx — estimates hain.", "Friday ne library ke parts se assemble kiya — free-form shapes nahi, 3D model simple blocks hai."))
        if (s.note.isNotBlank()) notes += s.note
        if (uno && ANALOG.any { a -> inst.any { it.type == a } }) notes += "Uno pe analog 0-1023 hota hai — threshold Serial Monitor dekh ke set karo."
        val sj = s.json()
        return Design("ai", "ai", s.title, s.emoji, s.board, parts, wires, rails, code, guide, safety, notes, DesignShapes.forSpec(s, inst), spec = sj.toString(), libs = libs)
    }

    private fun defaultGuide(s: DSpec, inst: List<Inst>): List<String> {
        val g = ArrayList<String>()
        when (s.body) {
            "car" -> g += "Chassis pe motors screw karo, L298N + battery holder upar, board sabse upar."
            "bin" -> g += "Dibbe ke dhakkan pe servo lagao (horn dhakkan se), sensor aage."
            "lamp" -> g += "Lamp ke base (dibbe) mein board + relay, sensor bahar ki taraf."
            "pot" -> g += "Sensor gamle mein, pump paani ki bottle mein, pipe gamle tak."
            "tower" -> g += "Pole/stand pe sensor upar, board neeche dibbe mein."
            else -> g += "Breadboard pe board + parts, diagram ke hisaab se taar."
        }
        g += "Wiring tab ke hisaab se ${inst.sumOf { it.lib.pins.size }} signal taar + power taar jodo (laal = +, kaala dotted = GND)."
        return g
    }
}

/** Arduino/ESP32 sketch for a spec. Pin numbers enter ONLY via {{PINS}} (filled from the wires by DesignCode). */
object DesignGen {
    fun libs(s: DSpec, inst: List<DesignBuild.Inst>): List<String> {
        val l = ArrayList<String>()
        if (inst.any { it.type == "sg90" || it.type == "mg996r" }) l += if (s.board == "UNO") "Servo (built-in)" else "ESP32Servo"
        if (inst.any { it.type == "dht22" }) l += "DHT sensor library (Adafruit)"
        if (inst.any { it.type == "oled" }) l += "Adafruit SSD1306 + Adafruit GFX"
        return l
    }
    private fun cmp(op: String) = if (op == ">") ">" else "<"

    fun code(s: DSpec, inst: List<DesignBuild.Inst>, b: DesignBuild): String {
        val uno = s.board == "UNO"
        val sb = StringBuilder()
        val servos = inst.filter { it.type == "sg90" || it.type == "mg996r" }
        val car = s.body == "car"
        val btUno = inst.any { it.type == "hc05" }
        val btEsp = !uno && car && (Regex("(?i)bluetooth|phone|mobile").containsMatchIn(s.idea + " " + s.title))
        sb.append("// Friday custom design: ${s.title}\n// Board: ${if (uno) "Arduino Uno" else "ESP32 Dev Module"} · bana: Friday (Friday v1.29)\n")
        if (servos.isNotEmpty()) sb.append(if (uno) "#include <Servo.h>\n" else "#include <ESP32Servo.h>\n")
        if (inst.any { it.type == "dht22" }) sb.append("#include <DHT.h>\n")
        if (inst.any { it.type == "oled" || it.type == "mpu6050" }) sb.append("#include <Wire.h>\n")
        if (inst.any { it.type == "oled" }) sb.append("#include <Adafruit_GFX.h>\n#include <Adafruit_SSD1306.h>\n")
        if (btUno) sb.append("#include <SoftwareSerial.h>\n")
        if (btEsp) sb.append("#include <BluetoothSerial.h>\n")
        sb.append("\n{{PINS}}\n\n")
        if (inst.any { it.type == "relay" }) sb.append("const bool RELAY_ACTIVE_LOW = true;   // zyaadatar relay module LOW pe ON hote hain\n")
        servos.forEach { sb.append("Servo ${DesignBuild.varName(it)};\n") }
        inst.firstOrNull { it.type == "dht22" }?.let { sb.append("DHT dht(${b.pinName(it, "DATA")}, DHT22);\n") }
        if (inst.any { it.type == "oled" }) sb.append("Adafruit_SSD1306 display(128, 64, &Wire, -1);\n")
        inst.firstOrNull { it.type == "hc05" }?.let { sb.append("SoftwareSerial bt(${b.pinName(it, "TX")}, ${b.pinName(it, "RX")});   // (board RX, board TX)\n") }
        if (btEsp) sb.append("BluetoothSerial bt;\n")
        // helpers
        if (inst.any { it.type == "ultrasonic" }) sb.append("\nlong readCm(int trig, int echo) {\n  digitalWrite(trig, LOW); delayMicroseconds(2);\n  digitalWrite(trig, HIGH); delayMicroseconds(10);\n  digitalWrite(trig, LOW);\n  long us = pulseIn(echo, HIGH, 30000);\n  return us == 0 ? 999 : us / 58;\n}\n")
        if (inst.any { it.type == "relay" }) sb.append("\nvoid relaySet(int pin, bool on) { digitalWrite(pin, RELAY_ACTIVE_LOW ? !on : on); }\n")
        if (inst.any { it.type == "mpu6050" }) sb.append("\nint tiltX() {   // -90..90 (approx)\n  Wire.beginTransmission(0x68); Wire.write(0x3B); Wire.endTransmission(false);\n  Wire.requestFrom(0x68, 6);\n  int16_t ax = (Wire.read() << 8) | Wire.read(); int16_t ay = (Wire.read() << 8) | Wire.read(); int16_t az = (Wire.read() << 8) | Wire.read();\n  return (int)(atan2((float)ax, (float)az) * 57.3);\n}\n")
        if (car) sb.append("\nconst int SPEED = 180;   // 0-255\nvoid drive(int l, int r) {   // -255..255\n  digitalWrite(PIN_IN1, l > 0); digitalWrite(PIN_IN2, l < 0);\n  digitalWrite(PIN_IN3, r > 0); digitalWrite(PIN_IN4, r < 0);\n  analogWrite(PIN_ENA, abs(l)); analogWrite(PIN_ENB, abs(r));\n}\n")
        if (s.body == "hand" && servos.size >= 3) sb.append("\n// 0 = khuli ungli, 180 = band (apne hisaab se badlo)\nvoid pose(int a, int b, int c, int d, int e) {\n  int v[5] = {a, b, c, d, e};\n" +
            servos.take(5).mapIndexed { k, sv -> "  ${DesignBuild.varName(sv)}.write(v[$k]);\n" }.joinToString("") + "}\n")
        // setup
        sb.append("\nvoid setup() {\n  Serial.begin(115200);\n")
        for (i in inst) for (p in i.lib.pins) {
            if (p.kind == "SDA" || p.kind == "SCL" || i.type == "hc05" || i.type == "dht22") continue
            val n = b.pinName(i, p.pin)
            when {
i.type == "sg90" || i.type == "mg996r" -> { val home = s.rules.firstOrNull { it.actuator == i.type }?.off ?: if (car || s.body == "tower" || s.body == "arm") 90 else 0
                    sb.append(if (uno) "  ${DesignBuild.varName(i)}.attach($n);\n  ${DesignBuild.varName(i)}.write($home);\n" else "  ${DesignBuild.varName(i)}.setPeriodHertz(50);\n  ${DesignBuild.varName(i)}.attach($n, 500, 2400);\n  ${DesignBuild.varName(i)}.write($home);\n") }
                i.type == "button" -> sb.append("  pinMode($n, INPUT_PULLUP);\n")
                p.kind == "IN" || p.kind == "AIN" -> sb.append("  pinMode($n, INPUT);\n")
                i.type == "relay" -> sb.append("  pinMode($n, OUTPUT);\n  relaySet($n, false);\n")
                else -> sb.append("  pinMode($n, OUTPUT);\n")
            }
        }
        if (inst.any { it.type == "dht22" }) sb.append("  dht.begin();\n")
        if (inst.any { it.type == "oled" || it.type == "mpu6050" }) sb.append(if (uno) "  Wire.begin();\n" else "  Wire.begin(PIN_SDA, PIN_SCL);\n")
        if (inst.any { it.type == "mpu6050" }) sb.append("  Wire.beginTransmission(0x68); Wire.write(0x6B); Wire.write(0); Wire.endTransmission();   // MPU6050 jagao\n")
        if (inst.any { it.type == "oled" }) sb.append("  display.begin(SSD1306_SWITCHCAPVCC, 0x3C);\n  display.setTextColor(SSD1306_WHITE);\n")
        if (btUno) sb.append("  bt.begin(9600);\n")
        if (btEsp) sb.append("  bt.begin(\"Friday-CAR\");   // phone ke Bluetooth mein \"Friday-CAR\" pair karo\n")
        sb.append("  Serial.println(\"Friday: ${s.title.replace("\"", "'")} ready\");\n}\n")
        // loop
        sb.append("\nvoid loop() {\n")
        val reads = ArrayList<Pair<String, String>>()   // var → serial label
        for (i in inst) {
            val v = DesignBuild.varName(i)
            when (i.type) {
                "ultrasonic" -> { sb.append("  long $v = readCm(${b.pinName(i, "TRIG")}, ${b.pinName(i, "ECHO")});   // cm\n"); reads += v to "doori cm" }
                "ir_obstacle", "ir_line", "flame", "button" -> { sb.append("  int $v = !digitalRead(${b.pinName(i, "OUT")});   // 1 = mila/dabaya\n"); reads += v to i.type }
                "pir" -> { sb.append("  int $v = digitalRead(${b.pinName(i, "OUT")});   // 1 = movement\n"); reads += v to "pir" }
                "dht22" -> { sb.append("  float $v = dht.readTemperature();   // °C\n  float humidity = dht.readHumidity();\n"); reads += v to "temp C"; reads += "humidity" to "nami %" }
                "mpu6050" -> { sb.append("  int $v = tiltX();   // jhukaav (degree)\n"); reads += v to "tilt" }
                in setOf("ldr", "soil", "gas", "rain", "water", "flex", "pot") -> { sb.append("  int $v = analogRead(${b.pinName(i, "AOUT")});\n"); reads += v to i.type }
            }
        }
        if (reads.isNotEmpty()) sb.append("  " + reads.joinToString(" ") { (v, l) -> "Serial.print(\"$l=\"); Serial.print($v); Serial.print(\" \");" } + " Serial.println();\n")
        // rules → actuators (OR of every rule per actuator type)
        val byAct = s.rules.groupBy { it.actuator }
        for ((act, rs) in byAct) {
            val sensors = rs.mapNotNull { r -> inst.firstOrNull { it.type == r.sensor }?.let { DesignBuild.varName(it) to r } }
            if (sensors.isEmpty()) continue
            val cond = sensors.joinToString(" || ") { (v, r) -> "$v ${cmp(r.op)} ${r.value}" }
            val r0 = rs.first()
            sb.append("  bool ${act}On = ($cond);\n")
            inst.filter { it.type == act }.forEach { a ->
                when (act) {
                    "sg90", "mg996r" -> sb.append("  ${DesignBuild.varName(a)}.write(${act}On ? ${r0.on.coerceIn(0, 180)} : ${r0.off.coerceIn(0, 180)});\n")
                    "relay" -> sb.append("  relaySet(${b.pinName(a, "IN")}, ${act}On);\n")
                    "led", "buzzer" -> sb.append("  digitalWrite(${b.pinName(a, "IN")}, ${act}On ? HIGH : LOW);\n")
                }
            }
        }
        // body behaviour
        when {
            car && (btUno || btEsp) -> sb.append("  if (bt.available()) {\n    char c = bt.read();\n    if (c == 'F') drive(SPEED, SPEED);\n    else if (c == 'B') drive(-SPEED, -SPEED);\n    else if (c == 'L') drive(-SPEED, SPEED);\n    else if (c == 'R') drive(SPEED, -SPEED);\n    else if (c == 'S') drive(0, 0);\n" +
                (inst.filter { it.type == "led" }.joinToString("") { "    else if (c == 'W') digitalWrite(${b.pinName(it, "IN")}, HIGH);\n    else if (c == 'w') digitalWrite(${b.pinName(it, "IN")}, LOW);\n" }) + "  }\n")
            car && inst.count { it.type == "ir_line" } >= 2 -> { val l = inst.filter { it.type == "ir_line" }
                sb.append("  int left = ${DesignBuild.varName(l[0])}, right = ${DesignBuild.varName(l[1])};   // 1 = kaali line\n  if (left && !right) drive(0, SPEED);\n  else if (right && !left) drive(SPEED, 0);\n  else if (left && right) drive(0, 0);\n  else drive(SPEED, SPEED);\n") }
            car && inst.any { it.type == "ultrasonic" } -> { val u = DesignBuild.varName(inst.first { it.type == "ultrasonic" }); val sv = servos.firstOrNull()
                if (sv != null) { val n = DesignBuild.varName(sv); val tr = b.pinName(inst.first { it.type == "ultrasonic" }, "TRIG"); val ec = b.pinName(inst.first { it.type == "ultrasonic" }, "ECHO")
                    sb.append("  if ($u < 25) {\n    drive(0, 0); delay(200); drive(-SPEED, -SPEED); delay(300); drive(0, 0);\n    $n.write(30); delay(400); long r = readCm($tr, $ec);\n    $n.write(150); delay(400); long l = readCm($tr, $ec);\n    $n.write(90); delay(200);\n    if (l > r) drive(-SPEED, SPEED); else drive(SPEED, -SPEED);\n    delay(350);\n  } else drive(SPEED, SPEED);\n") }
                else sb.append("  if ($u < 25) { drive(-SPEED, -SPEED); delay(300); drive(SPEED, -SPEED); delay(350); } else drive(SPEED, SPEED);\n") }
            car -> sb.append("  drive(SPEED, SPEED); delay(2000); drive(0, 0); delay(2000);   // demo: aage chalo, ruko\n")
            s.body == "hand" && servos.size >= 3 -> {
                val flex = inst.filter { it.type == "flex" }
                if (flex.isNotEmpty()) flex.take(servos.size).forEachIndexed { k, f -> sb.append("  ${DesignBuild.varName(servos[k])}.write(map(constrain(${DesignBuild.varName(f)}, ${if (uno) "300, 700" else "1200, 2800"}), ${if (uno) "300, 700" else "1200, 2800"}, 0, 180));   // glove → ungli\n") }
                sb.append("  if (Serial.available()) {\n    char c = Serial.read();\n    if (c == 'o') pose(0, 0, 0, 0, 0);          // khula haath\n    else if (c == 'f') pose(180, 180, 180, 180, 180);   // mutthi\n    else if (c == 'p') pose(180, 0, 0, 180, 180);   // peace ✌️\n    else if (c == '1') pose(180, 0, 180, 180, 180);   // ek ungli\n  }\n")
            }
            s.body == "arm" && servos.isNotEmpty() -> {
                val pots = inst.filter { it.type == "pot" }
                if (pots.size >= servos.size) servos.forEachIndexed { k, sv -> sb.append("  ${DesignBuild.varName(sv)}.write(map(${DesignBuild.varName(pots[k])}, 0, ${if (uno) 1023 else 4095}, 10, 170));\n") }
                else sb.append("  // Serial: \"1 90\" = servo 1 ko 90°\n  if (Serial.available()) {\n    int j = Serial.parseInt(); int a = Serial.parseInt();\n" + servos.mapIndexed { k, sv -> "    if (j == ${k + 1}) ${DesignBuild.varName(sv)}.write(constrain(a, 10, 170));\n" }.joinToString("") + "  }\n")
            }
            s.body == "tower" && servos.isNotEmpty() && inst.any { it.type == "ultrasonic" } -> { val sv = DesignBuild.varName(servos.first())
                sb.append("  static int ang = 15, dir = 1;\n  ang += dir * 5; if (ang >= 165 || ang <= 15) dir = -dir;\n  $sv.write(ang);\n  Serial.print(\"angle=\"); Serial.println(ang);   // Processing/Serial Plotter radar\n") }
        }
        if (inst.any { it.type == "oled" }) sb.append("  display.clearDisplay(); display.setTextSize(1); display.setCursor(0, 0);\n  display.println(\"${s.title.take(20).replace("\"", "'")}\");\n" +
            reads.take(4).joinToString("") { (v, l) -> "  display.print(\"$l: \"); display.println($v);\n" } + "  display.display();\n")
        if (inst.none { it.type == "ultrasonic" } || !car) sb.append("  delay(${if (car) 20 else 200});\n")
        sb.append("}\n")
        return sb.toString()
    }
}
