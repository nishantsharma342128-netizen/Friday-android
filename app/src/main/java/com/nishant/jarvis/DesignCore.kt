package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.*

// =============================================================================== v1.26 🤖 EDITH Robot/Gadget Designer (pure logic; screen in DesignActivity)
/**
 * His words (Oct 29): "jo 3d model wale features ke liye bola tha" · "Design ya 3d bhi aur real projects bhi" · "in dono features ko ek sath hi bna dena".
 * On-device TEMPLATE library of real, beginner-buildable projects (common Indian-market parts, approx ₹ ranges = estimates), customised by
 * rule-based modifiers ("isme ek servo aur jod", "ultrasonic jod", "Arduino Uno use kar", "MG996R laga"). From ONE wire list JARVIS makes the
 * wiring diagram AND the code's pin constants (so they always match; [DesignCheck] verifies), the power budget, the parts list, the Hinglish build
 * guide and a parametric 3D model (exploded → assembled) with a binary STL of the printable parts. Not a factory CAD / PCB tool.
 */
data class DPart(val id: String, val name: String, val qty: Int, val inrMin: Int, val inrMax: Int, val role: String,
                 val rail: String = "", val peakMa: Int = 0, val typMa: Int = 0, val buy: String = "", val printable: Boolean = false)
/** One wire. [a]/[b] = "partId:PIN". [code] = the code constant for a board signal pin (blank for power/ground). */
data class DWire(val a: String, val b: String, val color: String, val code: String = "", val note: String = "")
data class DRail(val id: String, val label: String, val capMa: Int, val source: String)
data class DSolid(val kind: String, val part: String, val x: Double, val y: Double, val z: Double, val w: Double, val h: Double, val d: Double,
                  val color: String, val ex: Double = 0.0, val ey: Double = 0.0, val ez: Double = 0.0, val rx: Double = 0.0, val ry: Double = 0.0, val rz: Double = 0.0,
                  val printable: Boolean = false, val label: String = "")
data class Design(val id: String, val template: String, val title: String, val emoji: String, val board: String, val parts: List<DPart>, val wires: List<DWire>,
                  val rails: List<DRail>, val codeTemplate: String, val guide: List<String>, val safety: List<String>, val notes: List<String>, val solids: List<DSolid>,
                  val mods: List<String> = emptyList(), val libs: List<String> = emptyList(), val spec: String = "") {
    val code: String get() = DesignCode.render(this)
    val totalMin: Int get() = parts.sumOf { it.inrMin * it.qty }
    val totalMax: Int get() = parts.sumOf { it.inrMax * it.qty }
}

object DesignBoards {
    /** Safe ESP32 DevKit GPIOs for outputs, in the order JARVIS hands them out (no flash 6–11, no strapping 0/2/12/15, no input-only 34–39). */
    val ESP32_OUT = listOf(13, 14, 27, 26, 25, 33, 32, 23, 22, 21, 19, 18, 17, 16, 4)
    val ESP32_INPUT_ONLY = setOf(34, 35, 36, 39)
    val ESP32_BAD = setOf(6, 7, 8, 9, 10, 11)
    val UNO_PWM = listOf(9, 10, 11, 6, 5, 3)
    fun boardPart(board: String) = if (board == "UNO") DPart("board", "Arduino Uno R3 (CH340 clone) + USB cable", 1, 400, 550, "Dimaag (controller)", "5V", 50, 45, "arduino uno r3")
        else DPart("board", "ESP32 DevKit V1 (30-pin, WiFi + Bluetooth)", 1, 350, 480, "Dimaag (controller) + WiFi", "5V", 240, 90, "esp32 devkit v1 30 pin")
    fun label(board: String, pin: Int) = if (board == "UNO") "D$pin" else "GPIO$pin"
    /** "GPIO13" → "13", "D9" → "9", "A0" → "A0" (the value the code must use). */
    fun codeValue(pinLabel: String): String = when { pinLabel.startsWith("GPIO") -> pinLabel.removePrefix("GPIO"); pinLabel.matches(Regex("D\\d+")) -> pinLabel.removePrefix("D"); else -> pinLabel }
}

object DesignTemplates {
    val IDS = listOf("arm", "car", "line", "plant", "home", "weather", "drone")
    fun title(id: String) = when (id) { "arm" -> "4-DOF Robotic Arm (WiFi control)"; "car" -> "2WD Smart Robot Car (WiFi + obstacle stop)"; "line" -> "Line Follower Robot"
        "plant" -> "Auto Plant Watering System"; "home" -> "Smart Home 4-Relay Switch (WiFi)"; "weather" -> "Mini Weather Station (OLED)"; "drone" -> "5-inch FPV Drone (build plan)"; else -> id }
    fun build(id: String, board: String? = null): Design = when (id) {
        "car" -> car(board ?: "ESP32", ultrasonic = true)
        "line" -> line(); "plant" -> plant(); "home" -> home(); "weather" -> weather(); "drone" -> drone()
        else -> arm(board ?: "ESP32", 4, heavy = false)
    }
    private val COLORS = listOf("#FF9F1C", "#FFD60A", "#3DDC97", "#4CC9F0", "#B388FF", "#FF6B9A")
    private val JOINTS = listOf("base", "shoulder", "elbow", "gripper", "wrist", "wrist2")

    fun arm(board: String, dof: Int, heavy: Boolean): Design {
        val n = dof.coerceIn(3, 6)
        val joints = JOINTS.take(n)
        val pins = if (board == "UNO") DesignBoards.UNO_PWM else DesignBoards.ESP32_OUT
        val parts = mutableListOf(DesignBoards.boardPart(board))
        joints.forEach { j ->
            parts += when {
                heavy -> DPart("servo_$j", "MG996R metal-gear servo ($j)", 1, 280, 380, "Joint motor: $j", "SERVO", 2500, 500, "mg996r servo")
                j == "base" || j == "shoulder" -> DPart("servo_$j", "MG90S metal-gear micro servo ($j)", 1, 170, 250, "Joint motor: $j", "SERVO", 700, 250, "mg90s servo")
                else -> DPart("servo_$j", "SG90 micro servo ($j)", 1, 85, 130, "Joint motor: $j", "SERVO", 650, 200, "sg90 servo")
            }
        }
        val supplyA = if (heavy) 10 else 3
        parts += DPart("psu", "5V ${supplyA}A DC adapter (servo power)", 1, if (heavy) 650 else 250, if (heavy) 950 else 380, "Servo ki bijli (alag supply)", buy = "5v ${supplyA}a adapter")
        parts += DPart("jack", "DC barrel jack (female) + screw terminal", 1, 20, 45, "Adapter jodne ke liye", buy = "dc jack female screw terminal")
        parts += DPart("cap", "1000µF 16V capacitor", 1, 8, 20, "Servo ke jhatke se voltage girne se bachaye", buy = "1000uf 16v capacitor")
        parts += DPart("bb", "Breadboard + 40 jumper wires (M-M, M-F)", 1, 120, 180, "Jod (bina solder)", buy = "breadboard jumper wire kit")
        parts += DPart("frame", "3D printed arm parts (STL) — ya 4-DOF acrylic arm kit", 1, 450, 800, "Haath ka dhaancha", printable = true, buy = "4dof acrylic robotic arm kit")
        parts += DPart("screws", "M2/M3 screw + nut set", 1, 80, 150, "Kasne ke liye", buy = "m3 screw nut kit")
        val wires = mutableListOf<DWire>()
        joints.forEachIndexed { i, j ->
            wires += DWire("board:${DesignBoards.label(board, pins[i])}", "servo_$j:SIG", COLORS[i % COLORS.size], "PIN_${j.uppercase()}", "Servo ka orange/peela taar")
            wires += DWire("psu:+5V", "servo_$j:V+", "#FF3B3B", note = "Servo ka laal taar → adapter +5V (board se NAHI)")
            wires += DWire("psu:GND", "servo_$j:GND", "#222222", note = "Servo ka bhura/kaala taar")
        }
        wires += DWire("psu:GND", "board:GND", "#222222", note = "COMMON GROUND zaroori, warna servo kaanpenge")
        wires += DWire("psu:+5V", "cap:+", "#FF3B3B", note = "Capacitor ka lamba pair (+)")
        wires += DWire("psu:GND", "cap:-", "#222222", note = "Patti wala pair (−)")
        wires += DWire("psu:+5V", "board:${if (board == "UNO") "5V" else "VIN"}", "#FF3B3B", note = "Board ko bhi adapter se (USB se chala rahe ho to ye taar mat lagao)")
        val rails = listOf(DRail("SERVO", "5V servo rail (adapter)", supplyA * 1000, "psu"), DRail("5V", "Board ka 5V/VIN", if (board == "UNO") 500 else 1000, "psu / USB"))
        val guide = listOf(
            "Pehle sirf board ko USB se laptop/phone (OTG) se jodo aur code upload karo (Arduino IDE → ${if (board == "UNO") "Board: Arduino Uno" else "Board: ESP32 Dev Module, Library: ESP32Servo"}).",
            "Har servo ko akela jod ke check karo: code chalte hi servo 90° (beech) pe aa jayega — isi position mein servo horn lagao.",
            "Frame print karo (STL) ya acrylic kit kholo. Base servo neeche, upar turntable, phir shoulder, elbow, aur aage gripper.",
            "Servo ke laal taar adapter ke +5V pe, bhure/kaale GND pe, signal (orange) diagram wale pin pe. Adapter GND ko board GND se zaroor jodo.",
            "Capacitor (+ lamba pair) adapter ke +5V/GND ke paas lagao — jhatke kam honge.",
            if (board == "UNO") "Uno: Serial Monitor (9600) kholo aur likho \"b 120\" (base 120°), \"s 60\", \"e 90\", \"g 30\"." else "Phone ka WiFi kholo → \"FRIDAY-ARM\" (password isha1234) → browser mein 192.168.4.1 → sliders se haath chalao.",
            "Dheere chalao, pehle chhote angle. Koi servo garam ho ya ghurr kare to code mein MIN/MAX angle kam karo.")
        val safety = listOf("Servo ko kabhi board ke 3.3V/5V pin se mat chalao — board reset ya kharaab ho sakta hai.", "Adapter ka + aur − ulta mat jodo; pehle multimeter se check karo.",
            "Chalte gripper mein ungli mat do.")
        val notes = mutableListOf("Prices approx (Robu.in/Amazon India, Oct 2026) — estimates hain, dukaan ke hisaab se badlenge.",
            "STL simple blocky parts hain (servo horn ke chhed/screw holes nahi) — starting point; 3D printer nahi hai to acrylic kit lo.")
        if (heavy) notes += "MG996R stall pe 2.5A tak kheench sakta hai — 5V 10A supply chahiye."
        return Design("arm", "arm", if (n == 4) title("arm") else "${n}-DOF Robotic Arm (WiFi control)", "🦾", board, parts, wires, rails,
            if (board == "UNO") DesignSrc.ARM_UNO else DesignSrc.ARM_ESP32, guide, safety, notes, DesignModel.arm(joints, board, heavy),
            libs = if (board == "UNO") listOf("Servo (built-in)") else listOf("ESP32Servo (Library Manager)"))
    }

    fun car(board: String, ultrasonic: Boolean): Design {
        val uno = board == "UNO"
        val parts = mutableListOf(DesignBoards.boardPart(board),
            DPart("drv", "L298N motor driver module", 1, 120, 180, "Motor ki speed/direction", buy = "l298n motor driver"),
            DPart("chassis", "2WD acrylic chassis kit (2 BO/TT gear motors + wheels + caster)", 1, 320, 480, "Body + pahiye", printable = true, buy = "2wd robot car chassis kit"),
            DPart("motor_l", "BO/TT gear motor 6V (left, kit mein)", 1, 0, 0, "Left pahiya", "BAT", 800, 200),
            DPart("motor_r", "BO/TT gear motor 6V (right, kit mein)", 1, 0, 0, "Right pahiya", "BAT", 800, 200),
            DPart("bat", "18650 Li-ion cell 2000mAh+ (asli, protected)", 2, 140, 220, "Bijli (7.4V)", buy = "18650 2600mah protected cell"),
            DPart("holder", "2×18650 battery holder with switch", 1, 60, 95, "Battery + ON/OFF", buy = "2 cell 18650 holder switch"),
            DPart("charger", "2-slot 18650 charger", 1, 250, 400, "Battery charge", buy = "18650 charger 2 slot"),
            DPart("wires", "Jumper wires (M-F, M-M) 40 pcs", 1, 70, 120, "Jod", buy = "jumper wire m-f"))
        if (ultrasonic) {
            parts += DPart("us", "HC-SR04 ultrasonic sensor", 1, 60, 95, "Saamne ki deewar naapne ke liye", "5V", 15, 15, "hc-sr04")
            if (!uno) parts += DPart("res", "1kΩ + 2kΩ resistors (ECHO 5V → 3.3V divider)", 1, 5, 10, "ESP32 ko 5V se bachaye", buy = "resistor kit")
        }
        val p = if (uno) listOf(9, 7, 8, 10, 12, 13).map { "D$it" } else listOf(25, 26, 27, 32, 33, 14).map { "GPIO$it" }
        val wires = mutableListOf(
            DWire("board:${p[0]}", "drv:ENA", COLORS[0], "PIN_ENA", "Left motor speed (PWM) — ENA ka jumper hatao"),
            DWire("board:${p[1]}", "drv:IN1", COLORS[1], "PIN_IN1"), DWire("board:${p[2]}", "drv:IN2", COLORS[2], "PIN_IN2"),
            DWire("board:${p[3]}", "drv:ENB", COLORS[3], "PIN_ENB", "Right motor speed (PWM) — ENB ka jumper hatao"),
            DWire("board:${p[4]}", "drv:IN3", COLORS[4], "PIN_IN3"), DWire("board:${p[5]}", "drv:IN4", COLORS[5], "PIN_IN4"),
            DWire("drv:OUT1", "motor_l:A", "#FF3B3B"), DWire("drv:OUT2", "motor_l:B", "#222222"),
            DWire("drv:OUT3", "motor_r:A", "#FF3B3B"), DWire("drv:OUT4", "motor_r:B", "#222222", note = "Motor ulta ghoome to iske 2 taar aapas mein badlo"),
            DWire("holder:+", "drv:12V", "#FF3B3B", note = "Battery + (switch ke baad) → L298N 12V terminal"),
            DWire("holder:-", "drv:GND", "#222222"),
            DWire("drv:5V", "board:${if (uno) "5V" else "VIN"}", "#FF3B3B", note = "L298N ka 5V regulator board ko chalayega (5V-EN jumper laga rahe)"),
            DWire("drv:GND", "board:GND", "#222222", note = "Common ground"))
        if (ultrasonic) {
            wires += DWire("board:${if (uno) "D4" else "GPIO18"}", "us:TRIG", COLORS[1], "PIN_TRIG")
            wires += DWire("board:${if (uno) "D2" else "GPIO19"}", "us:ECHO", COLORS[2], "PIN_ECHO", if (uno) "" else "ECHO → 1kΩ → GPIO19, aur GPIO19 → 2kΩ → GND (5V ko 3.3V banata hai)")
            wires += DWire("drv:5V", "us:VCC", "#FF3B3B"); wires += DWire("drv:GND", "us:GND", "#222222")
        }
        val rails = listOf(DRail("BAT", "Battery 7.4V (2×18650) → L298N", 3000, "holder"), DRail("5V", "L298N ka 5V regulator", 500, "drv"))
        val guide = listOf(
            "Chassis kit jodo: motors plate ke neeche, pahiye lagao, aage caster wheel. Battery holder upar chipkao (double tape).",
            "L298N ke ENA/ENB jumper nikaalo (speed board se control hogi). 5V-EN jumper laga rehne do.",
            "Motors ke taar L298N OUT1/OUT2 (left) aur OUT3/OUT4 (right) mein daal ke screw kaso.",
            "Battery + switch se L298N ke 12V terminal pe, − GND pe. L298N GND ko board GND se bhi jodo.",
            "Control pins diagram ke hisaab se jodo" + if (ultrasonic && !uno) "; HC-SR04 ka ECHO resistor divider se hi ESP32 pe." else ".",
            "Pahiye hawa mein utha ke test karo. Koi motor ulta ghoome to uske dono taar aapas mein badlo.",
            if (uno) "Uno: Serial (9600) se 'f' aage, 'b' peeche, 'l' left, 'r' right, 's' ruko." else "Phone WiFi → \"Friday-CAR\" (isha1234) → 192.168.4.1 → ▲ ◀ ■ ▶ ▼ buttons." + if (ultrasonic) " 20 cm se paas deewar = khud ruk jayegi." else "")
        val safety = listOf("18650 ko short mat karo; phooli/kati battery use mat karo, sirf proper charger.", "Charging pe battery akela mat chhodo.", "Pehli testing pahiye hawa mein utha ke.")
        val notes = listOf("Prices approx (Robu.in/Amazon India, Oct 2026) — estimates hain.", "L298N ~2V gira deta hai; zyada speed chahiye to TB6612FNG lo (logic same).",
            "STL: simple chassis plate (motor clamp/holes nahi) — kit ki acrylic plate bhi chalegi.")
        return Design("car", "car", if (ultrasonic) title("car") else "2WD Robot Car (WiFi)", "🚗", board, parts, wires, rails, if (uno) DesignSrc.CAR_UNO else DesignSrc.CAR_ESP32,
            guide, safety, notes, DesignShapes.car(board, if (ultrasonic) listOf(DesignShapes.inst("ultrasonic", "us")) else emptyList()), libs = if (uno) emptyList() else listOf("ESP32 board package (WiFi, WebServer built-in)"))
    }

    fun line(): Design {
        val base = car("UNO", ultrasonic = false)
        val parts = base.parts + listOf(
            DPart("ir_l", "TCRT5000 IR line sensor module (left)", 1, 35, 60, "Kaali line dekhe", "5V", 20, 20, "tcrt5000 ir sensor module"),
            DPart("ir_r", "TCRT5000 IR line sensor module (right)", 1, 35, 60, "Kaali line dekhe", "5V", 20, 20, "tcrt5000 ir sensor module"))
        val wires = base.wires + listOf(DWire("board:A0", "ir_l:OUT", COLORS[1], "PIN_IR_L"), DWire("board:A1", "ir_r:OUT", COLORS[2], "PIN_IR_R"),
            DWire("drv:5V", "ir_l:VCC", "#FF3B3B"), DWire("drv:GND", "ir_l:GND", "#222222"), DWire("drv:5V", "ir_r:VCC", "#FF3B3B"), DWire("drv:GND", "ir_r:GND", "#222222"))
        return base.copy(id = "line", template = "line", title = title("line"), emoji = "〰️", parts = parts, wires = wires, codeTemplate = DesignSrc.LINE_UNO,
            guide = listOf("Car wala chassis + L298N same tareeke se jodo.", "Dono IR sensor aage neeche lagao, zameen se ~1 cm upar, beech mein line jitna (~2 cm) gap.",
                "Sensor ka potentiometer ghuma ke set karo: kaali line pe LED band, safed pe chalu (ya ulta — code mein ek line badlo).", "Safed floor pe 2 cm kaali tape ki line banao, robot rakho, switch ON."),
            solids = DesignShapes.car("UNO", emptyList(), 2), libs = emptyList())
    }
    fun plant(): Design {
        val parts = listOf(DesignBoards.boardPart("ESP32"),
            DPart("soil", "Capacitive soil moisture sensor v1.2", 1, 70, 120, "Mitti ki nami", "3V3", 5, 5, "capacitive soil moisture sensor"),
            DPart("relay", "1-channel 5V relay module", 1, 45, 80, "Pump ON/OFF", "5V", 70, 70, "5v relay module 1 channel"),
            DPart("pump", "Mini submersible pump 3-6V + 1 m pipe", 1, 90, 150, "Paani", "5V", 300, 220, "mini submersible pump 5v"),
            DPart("psu", "5V 2A adapter", 1, 180, 260, "Bijli", buy = "5v 2a adapter"),
            DPart("box", "Chhota plastic dibba (electronics ke liye)", 1, 60, 120, "Paani se bachao", printable = true),
            DPart("wires", "Jumper wires + DC jack", 1, 70, 120, "Jod"))
        val wires = listOf(DWire("board:GPIO34", "soil:AOUT", COLORS[1], "PIN_SOIL", "GPIO34 sirf input — sensor ke liye sahi"),
            DWire("board:GPIO26", "relay:IN", COLORS[2], "PIN_RELAY"), DWire("board:3V3", "soil:VCC", COLORS[0]), DWire("board:GND", "soil:GND", "#222222"),
            DWire("psu:+5V", "relay:VCC", "#FF3B3B"), DWire("psu:GND", "relay:GND", "#222222"), DWire("psu:+5V", "relay:COM", "#FF3B3B"),
            DWire("relay:NO", "pump:+", "#FF3B3B"), DWire("psu:GND", "pump:-", "#222222"), DWire("psu:+5V", "board:VIN", "#FF3B3B"), DWire("psu:GND", "board:GND", "#222222"))
        val rails = listOf(DRail("5V", "5V 2A adapter", 2000, "psu"), DRail("3V3", "ESP32 3.3V", 500, "board"))
        return Design("plant", "plant", title("plant"), "🪴", "ESP32", parts, wires, rails, DesignSrc.PLANT_ESP32,
            listOf("Sensor ko gamle mein line tak gaado (electronics wala hissa bahar).", "Pump balti/bottle ke paani mein, pipe gamle tak.",
                "Code upload karo, Serial (115200) mein sookhi/geeli mitti ki value dekh ke DRY_LEVEL set karo.", "Mitti sookhi → pump 3 sec chalega, phir 1 minute wait."),
            listOf("Relay pe 230V mat jodo — yahan sirf 5V pump.", "Electronics ko paani se door, dibbe mein rakho."),
            listOf("Prices approx — estimates hain.", "Capacitive sensor lo (resistive wala jaldi jang kha jata hai)."), DesignShapes.pot("ESP32", listOf("soil", "relay", "pump", "psu").map { DesignShapes.inst(it) }))
    }
    fun home(): Design {
        val parts = listOf(DesignBoards.boardPart("ESP32"),
            DPart("relay4", "4-channel 5V relay module (optocoupler)", 1, 140, 220, "4 switch", "5V", 280, 280, "4 channel relay module 5v"),
            DPart("psu", "5V 2A adapter", 1, 180, 300, "Bijli", buy = "5v 2a adapter"),
            DPart("box", "ABS project box (band dibba)", 1, 80, 150, "Safety cover", printable = true, buy = "abs project box"),
            DPart("wires", "Jumper wires", 1, 50, 90, "Jod"))
        val pins = listOf(26, 27, 14, 13)
        val wires = pins.mapIndexed { i, p -> DWire("board:GPIO$p", "relay4:IN${i + 1}", COLORS[i], "PIN_R${i + 1}") } +
            listOf(DWire("psu:+5V", "relay4:VCC", "#FF3B3B"), DWire("psu:GND", "relay4:GND", "#222222"), DWire("psu:+5V", "board:VIN", "#FF3B3B"), DWire("psu:GND", "board:GND", "#222222"))
        return Design("home", "home", title("home"), "🏠", "ESP32", parts, wires, listOf(DRail("5V", "5V 2A adapter", 2000, "psu")), DesignSrc.HOME_ESP32,
            listOf("Pehle bina bulb ke test: button dabane pe relay 'click' kare.", "Phone WiFi → \"Friday-HOME\" (isha1234) → 192.168.4.1 → 4 buttons.", "230V jodna ho to electrician ki madad lo, sab band dibbe mein."),
            listOf("⚠️ 230V AC jaan le sakta hai: MCB band karke hi kaam, AC side khuli mat chhodo, beginner ho to electrician ke saath.", "Heater/geyser/AC jaise bhaari load relay pe mat jodo."),
            listOf("Prices approx — estimates hain."), DesignShapes.home("ESP32"))
    }
    fun weather(): Design {
        val parts = listOf(DesignBoards.boardPart("ESP32"),
            DPart("dht", "DHT22 temperature + humidity sensor", 1, 180, 280, "Taapmaan + nami", "3V3", 2, 2, "dht22 sensor module"),
            DPart("oled", "0.96\" OLED I2C 128×64 (SSD1306)", 1, 160, 240, "Screen", "3V3", 20, 15, "0.96 oled i2c"),
            DPart("wires", "Breadboard + jumper wires", 1, 100, 160, "Jod"))
        val wires = listOf(DWire("board:GPIO4", "dht:DATA", COLORS[1], "PIN_DHT"), DWire("board:GPIO21", "oled:SDA", COLORS[2], "PIN_SDA"), DWire("board:GPIO22", "oled:SCL", COLORS[3], "PIN_SCL"),
            DWire("board:3V3", "dht:VCC", COLORS[0]), DWire("board:GND", "dht:GND", "#222222"), DWire("board:3V3", "oled:VCC", COLORS[0]), DWire("board:GND", "oled:GND", "#222222"))
        return Design("weather", "weather", title("weather"), "🌦️", "ESP32", parts, wires, listOf(DRail("3V3", "ESP32 3.3V", 500, "board")), DesignSrc.WEATHER_ESP32,
            listOf("Breadboard pe ESP32, DHT22 aur OLED lagao, diagram ke hisaab se 7 taar.", "Libraries: DHT sensor library (Adafruit), Adafruit SSD1306 + Adafruit GFX.", "Upload karo — OLED pe temperature/humidity har 2 sec."),
            listOf("Sensor ko dhoop/garmi se door rakho (galat reading)."), listOf("Prices approx — estimates hain."), DesignShapes.tower("ESP32", listOf("dht22", "oled").map { DesignShapes.inst(it) }, false))
    }
    fun drone(): Design {
        val parts = listOf(DPart("board", "F405 flight controller (Betaflight) — ready FC, DIY code nahi", 1, 2200, 3500, "Udaan ka dimaag"),
            DPart("esc", "4-in-1 ESC 45A (BLHeli_32/AM32)", 1, 2500, 4000, "Motor control", buy = "4 in 1 esc 45a"),
            DPart("motors", "2207 1950KV brushless motor", 4, 900, 1400, "Motor", "LIPO", 30000, 6000, "2207 brushless motor"),
            DPart("frame", "5-inch carbon frame", 1, 1200, 2200, "Dhaancha", printable = true, buy = "5 inch fpv frame"),
            DPart("props", "5-inch props (2 sets)", 1, 150, 300, "Pankhe"), DPart("rx", "ELRS 2.4GHz receiver", 1, 900, 1400, "Remote signal"),
            DPart("radio", "ELRS radio transmitter (remote)", 1, 5500, 9000, "Remote"), DPart("lipo", "4S 1300–1500mAh LiPo 100C", 2, 2200, 3200, "Battery"),
            DPart("charger", "LiPo balance charger", 1, 2500, 4500, "Charging"))
        val wires = listOf(DWire("board:UART2", "rx:TX/RX", COLORS[1], note = "Receiver → FC UART (Betaflight Ports mein Serial RX)"),
            DWire("board:ESC_PLUG", "esc:FC_PLUG", COLORS[3], note = "FC–ESC harness (8-pin)"), DWire("esc:M1-M4", "motors:3 wires each", "#FF3B3B", note = "Solder; direction Betaflight/ESC config se"),
            DWire("lipo:XT60", "esc:XT60", "#FF3B3B", note = "Battery XT60"))
        return Design("drone", "drone", title("drone"), "🚁", "FC", parts, wires, listOf(DRail("LIPO", "4S LiPo 1300mAh 100C", 130000, "lipo")), DesignSrc.DRONE_NOTES,
            listOf("Frame jodo, motors kaso, ESC beech mein stack.", "Motor ke taar ESC pe solder karo (achha soldering iron chahiye).", "FC ko ESC ke upar soft-mount, receiver UART pe.",
                "Betaflight Configurator (laptop) se setup: Ports, Receiver, Motors direction, Modes (ARM switch).", "Props ke BINA saari testing. Pehle simulator (Liftoff/Uncrashed) pe practice, phir khule maidan mein."),
            listOf("⚠️ Props ungli kaat sakte hain — test hamesha props hata ke.", "LiPo aag pakad sakti hai: fire-safe bag mein charge, kabhi akela nahi.", "India Drone Rules 2021: 250 g se upar ke drone ka registration (Digital Sky); airport/army area ke paas mat udao."),
            listOf("Honest: drone ka flight code khud likhna beginner ka kaam nahi — ready F405 FC + Betaflight hi use karo.", "Prices approx — estimates hain (FPV parts mehenge hain)."), DesignShapes.drone())
    }
}

/** Fills the code template from the wire list — the ONLY place pin numbers enter the code. */
object DesignCode {
    fun pinLines(d: Design): List<Pair<String, String>> = d.wires.filter { it.code.isNotBlank() && it.a.startsWith("board:") }
        .map { it.code to DesignBoards.codeValue(it.a.substringAfter(':')) }
    fun render(d: Design): String {
        val pins = pinLines(d)
        var c = d.codeTemplate.replace("{{PINS}}", pins.joinToString("\n") { (n, v) -> "const int $n = $v;" })
        if (d.template == "arm") {
            val js = pins.map { it.first }
            c = c.replace("{{N}}", js.size.toString())
                .replace("{{SERVO_DECL}}", "const int JOINTS = ${js.size};\nconst int pins[JOINTS] = {${js.joinToString(", ")}};\nServo servos[JOINTS];")
                .replace("{{SLIDERS}}", js.mapIndexed { i, n -> "  h += \"<p>${n.removePrefix("PIN_").lowercase()}</p><input type=range min=10 max=170 value=90 oninput='s($i,this.value)'>\";" }.joinToString("\n"))
        }
        if (d.template == "car") {
            val us = pins.any { it.first == "PIN_TRIG" }
            c = c.replace("{{US_TITLE}}", if (us) " + HC-SR04" else "")
                .replace("{{US_FN}}", if (us) "\nlong distanceCm() {\n  digitalWrite(PIN_TRIG, LOW); delayMicroseconds(2);\n  digitalWrite(PIN_TRIG, HIGH); delayMicroseconds(10);\n  digitalWrite(PIN_TRIG, LOW);\n  long us = pulseIn(PIN_ECHO, HIGH, 30000);\n  return us == 0 ? 999 : us / 58;\n}\n" else "")
                .replace("{{US_SETUP}}", if (us) "  pinMode(PIN_TRIG, OUTPUT);\n  pinMode(PIN_ECHO, INPUT);" else "")
                .replace("{{US_LOOP}}", if (us) "  if (mode == 'f' && distanceCm() < STOP_CM) go('s');   // deewar paas = ruko\n  delay(30);" else "")
                .replace("const int STOP_CM = 20;         // itne paas deewar = ruk jao\n", if (us) "const int STOP_CM = 20;         // itne paas deewar = ruk jao\n" else "")
                .replace("const int STOP_CM = 20;\n", if (us) "const int STOP_CM = 20;\n" else "")
        }
        return c
    }
    /** `const int PIN_X = 13;` / `#define PIN_X 13` → name → value. */
    fun parsePins(code: String): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        Regex("const\\s+int\\s+(PIN_[A-Z0-9_]+)\\s*=\\s*([A-Z]?\\d+)\\s*;").findAll(code).forEach { val k = it.groupValues[1]; m[k] = if (m.containsKey(k)) "DUPLICATE" else it.groupValues[2] }
        Regex("#define\\s+(PIN_[A-Z0-9_]+)\\s+([A-Z]?\\d+)").findAll(code).forEach { m[it.groupValues[1]] = it.groupValues[2] }
        return m
    }
    /** Cheap syntax sanity for the box/unit tests: balanced braces/parens, setup() + loop(), every PIN_ used is declared. */
    fun lint(code: String): List<String> {
        val e = mutableListOf<String>()
        val body = code.replace(Regex("//[^\n]*"), "").replace(Regex("\"(?:\\\\.|[^\"\\\\])*\""), "\"\"").replace(Regex("'(?:\\\\.|[^'\\\\])'"), "' '")
        if (body.count { it == '{' } != body.count { it == '}' }) e += "braces"
        if (body.count { it == '(' } != body.count { it == ')' }) e += "parens"
        if (body.trim().isNotEmpty() && !body.contains("void setup()") ) e += "no setup()"
        if (body.trim().isNotEmpty() && !body.contains("void loop()")) e += "no loop()"
        val decl = parsePins(code).keys
        Regex("\\bPIN_[A-Z0-9_]+\\b").findAll(body).map { it.value }.toSet().filterNot { it in decl }.forEach { e += "undeclared $it" }
        return e
    }
}

/** Checks a design is buildable as drawn: pins match code, no clashes, safe pins, power budget. */
object DesignCheck {
    data class Power(val rail: DRail, val peakMa: Int, val typMa: Int) {
        val pct: Int get() = if (rail.capMa <= 0) 0 else (peakMa * 100.0 / rail.capMa).roundToInt()
        val level: String get() = when { pct <= 80 -> "OK"; pct <= 110 -> "WARN"; else -> "FAIL" }
    }
    fun pins(d: Design): List<String> {
        val errs = mutableListOf<String>()
        val code = DesignCode.parsePins(d.code)
        val signal = d.wires.filter { it.code.isNotBlank() && it.a.startsWith("board:") }
        signal.forEach { w ->
            val want = DesignBoards.codeValue(w.a.substringAfter(':'))
            val got = code[w.code]
            if (got == null) errs += "${w.code} code mein nahi hai" else if (got != want) errs += "${w.code}: wiring $want, code $got"
        }
        code.keys.filter { k -> signal.none { it.code == k } }.forEach { errs += "$it code mein hai par wiring mein nahi" }
        val used = signal.map { it.a.substringAfter(':') }
        used.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { errs += "$it do jagah juda hai" }
        if (d.board == "ESP32") signal.forEach { w ->
            val p = w.a.substringAfter(":GPIO").toIntOrNull() ?: return@forEach
            if (p in DesignBoards.ESP32_BAD) errs += "GPIO$p flash ka pin hai (use mat karo)"
            val isInput = listOf(":AOUT", ":OUT", ":ECHO", ":DATA").any { w.b.endsWith(it) }
            if (p in DesignBoards.ESP32_INPUT_ONLY && !isInput) errs += "GPIO$p sirf input hai, output ke liye nahi"
        }
        if (d.board == "UNO") signal.filter { listOf(":SIG", ":ENA", ":ENB").any { s -> it.b.endsWith(s) } }.forEach { w ->
            val p = w.a.substringAfter(":D").toIntOrNull(); if (p != null && p !in DesignBoards.UNO_PWM) errs += "D$p PWM pin nahi hai (${w.code})"
        }
        d.wires.filter { it.b.startsWith("servo_") && it.b.endsWith(":V+") && it.a.startsWith("board:") }.forEach { errs += "${it.b.substringBefore(':')} board se powered hai — alag 5V supply chahiye" }
        return errs
    }
    fun power(d: Design): List<Power> = d.rails.map { r ->
        val loads = d.parts.filter { it.rail == r.id }
        Power(r, loads.sumOf { it.peakMa * it.qty }, loads.sumOf { it.typMa * it.qty })
    }
    fun powerLines(d: Design): List<String> = power(d).filter { it.peakMa > 0 }.map { p ->
        val icon = when (p.level) { "OK" -> "✅"; "WARN" -> "⚠️"; else -> "❌" }
        "$icon ${p.rail.label}: peak ~${p.peakMa} mA / ${p.rail.capMa} mA (${p.pct}%), normal ~${p.typMa} mA" + when (p.level) {
            "WARN" -> " — sab ek saath full load pe mat chalao, ya badi supply lo"; "FAIL" -> " — supply chhoti hai, badi supply lo"; else -> "" }
    }
    fun ok(d: Design) = pins(d).isEmpty() && power(d).none { it.level == "FAIL" }
}

/** Rule-based changes ("isme ek servo aur jod", "Arduino use kar", "MG996R laga", "ultrasonic jod/hata", "ESP32 pe kar"). */
object DesignMods {
    fun apply(d: Design, text: String): Pair<Design, String>? {
        val t = HomeText.norm(text)
        val dof = d.parts.count { it.id.startsWith("servo_") }
        val heavy = d.parts.any { it.name.startsWith("MG996R") }
        val us = d.parts.any { it.id == "us" }
        return when {
            d.template == "arm" && Regex("\\b(?:servo|joint|motor)\\s+(?:aur\\s+)?(?:jod|jodo|add|laga|lagao|badha|badhao|daal|dalo)|\\b(?:servo|joint)\\s+(?:aur|zyada|extra)\\b|\\b(?:aur|extra)\\s+(?:ek\\s+)?(?:servo|joint)\\b").containsMatchIn(t) ->
                if (dof >= 6) d to "Is arm mein pehle se 6 servo hain — beginner ke liye itna kaafi hai."
                else DesignTemplates.arm(d.board, dof + 1, heavy).copy(mods = d.mods + "+1 servo") to "Ek servo aur jod diya: ab ${dof + 1}-DOF (${if (dof + 1 == 5) "wrist" else "wrist roll"} joint). Wiring, code, power, 3D sab update."
            d.template == "arm" && Regex("\\b(?:servo|joint)\\s+(?:hata|hatao|kam|nikal|nikalo)").containsMatchIn(t) ->
                if (dof <= 3) d to "3 se kam servo mein arm kaam ka nahi rahega." else DesignTemplates.arm(d.board, dof - 1, heavy).copy(mods = d.mods + "-1 servo") to "Ek servo hata diya: ab ${dof - 1}-DOF."
            d.template == "arm" && Regex("\\b(?:mg996r|mg 996r|heavy|bada servo|strong|taakatwar|metal servo|zyada wazan)\\b").containsMatchIn(t) ->
                DesignTemplates.arm(d.board, dof, true).copy(mods = d.mods + "MG996R") to "Saare servo MG996R (metal, zyada taakat) kar diye. Iske liye 5V 10A supply chahiye — parts aur power check update."
            d.template in setOf("arm", "car") && d.board != "UNO" && Regex("\\b(?:arduino|uno)\\b").containsMatchIn(t) ->
                (if (d.template == "arm") DesignTemplates.arm("UNO", dof, heavy) else DesignTemplates.car("UNO", us)).copy(mods = d.mods + "UNO") to "Arduino Uno pe badal diya: pins aur code Uno ke hisaab se (WiFi nahi, Serial se control)."
            d.template in setOf("arm", "car") && d.board == "UNO" && Regex("\\besp32\\b").containsMatchIn(t) ->
                (if (d.template == "arm") DesignTemplates.arm("ESP32", dof, heavy) else DesignTemplates.car("ESP32", us)).copy(mods = d.mods + "ESP32") to "ESP32 pe badal diya: ab phone WiFi se control."
            d.template == "car" && Regex("\\b(?:ultrasonic|hc sr04|hcsr04|distance sensor|obstacle sensor|sensor)\\b").containsMatchIn(t) && Regex("\\b(?:hata|hatao|nikal|nikalo|remove|bina)\\b").containsMatchIn(t) ->
                DesignTemplates.car(d.board, false).copy(mods = d.mods + "-HC-SR04") to "HC-SR04 hata diya."
            d.template == "car" && Regex("\\b(?:ultrasonic|hc sr04|hcsr04|distance sensor|obstacle sensor|sensor)\\b").containsMatchIn(t) ->
                DesignTemplates.car(d.board, true).copy(mods = d.mods + "+HC-SR04") to "HC-SR04 laga diya: 20 cm se paas deewar pe car khud rukegi."
            else -> null
        }
    }
}

/** Parametric 3D (mm). y = up. [ex,ey,ez] = offset in the exploded view. */
object DesignModel {
    private const val PRINT = "#1FB6C9"; private const val SERVO = "#1D4ED8"; private const val PCB = "#0F766E"; private const val DARK = "#334155"
    fun arm(joints: List<String>, board: String, heavy: Boolean): List<DSolid> {
        val s = if (heavy) 1.6 else 1.0
        val sh = 62.0 * s; val el = sh + 115
        val out = mutableListOf(
            DSolid("cyl", "frame", 0.0, 10.0, 0.0, 90.0, 20.0, 90.0, PRINT, ey = -40.0, printable = true, label = "Base"),
            DSolid("box", "servo_base", 0.0, 20.0 + 11 * s, 0.0, 23 * s, 22 * s, 12 * s, SERVO, ey = 10.0, label = "Base servo"),
            DSolid("cyl", "frame", 0.0, 24.0 + 22 * s, 0.0, 76.0, 8.0, 76.0, PRINT, ey = 40.0, printable = true, label = "Turntable"),
            DSolid("box", "servo_shoulder", 0.0, sh, 0.0, 23 * s, 22 * s, 12 * s, SERVO, ex = -30.0, ey = 55.0, label = "Shoulder servo"),
            DSolid("box", "frame", 0.0, sh + 58, 0.0, 18.0, 100.0, 10.0, PRINT, ey = 95.0, printable = true, label = "Upper arm"),
            DSolid("box", "servo_elbow", 0.0, el, 0.0, 23.0, 22.0, 12.0, SERVO, ex = -30.0, ey = 130.0, label = "Elbow servo"),
            DSolid("box", "frame", 60.0, el, 0.0, 100.0, 16.0, 10.0, PRINT, ex = 40.0, ey = 150.0, printable = true, label = "Forearm"))
        var tip = 110.0
        if ("wrist" in joints) { out += DSolid("box", "servo_wrist", tip + 12, el, 0.0, 22.0, 12.0, 23.0, SERVO, ex = 70.0, ey = 160.0, label = "Wrist servo"); tip += 24 }
        if ("wrist2" in joints) { out += DSolid("cyl", "servo_wrist2", tip + 7, el, 0.0, 18.0, 14.0, 18.0, SERVO, ex = 85.0, ey = 165.0, rz = 90.0, label = "Wrist roll"); tip += 14 }
        if ("gripper" in joints) {
            out += DSolid("box", "servo_gripper", tip + 12, el, 0.0, 23.0, 12.0, 22.0, SERVO, ex = 100.0, ey = 170.0, label = "Gripper servo")
            out += DSolid("box", "frame", tip + 41, el, 9.0, 34.0, 8.0, 5.0, PRINT, ex = 130.0, ey = 170.0, ez = 25.0, printable = true, label = "Finger L")
            out += DSolid("box", "frame", tip + 41, el, -9.0, 34.0, 8.0, 5.0, PRINT, ex = 130.0, ey = 170.0, ez = -25.0, printable = true, label = "Finger R")
        }
        out += DSolid("box", "board", -90.0, 2.0, 0.0, if (board == "UNO") 69.0 else 52.0, 4.0, if (board == "UNO") 53.0 else 28.0, PCB, ex = -60.0, label = if (board == "UNO") "Arduino Uno" else "ESP32")
        out += DSolid("cyl", "cap", -90.0, 8.0, 34.0, 10.0, 16.0, 10.0, DARK, ex = -60.0, ez = 30.0, label = "1000µF")
        return out
    }
    fun car(ultrasonic: Boolean, uno: Boolean): List<DSolid> {
        val out = mutableListOf(
            DSolid("box", "chassis", 0.0, 34.0, 0.0, 160.0, 4.0, 110.0, PRINT, ey = 30.0, printable = true, label = "Chassis plate"),
            DSolid("box", "motor_l", -30.0, 22.0, 38.0, 64.0, 20.0, 19.0, "#F2C94C", ez = 40.0, ey = -20.0, label = "Motor L"),
            DSolid("box", "motor_r", -30.0, 22.0, -38.0, 64.0, 20.0, 19.0, "#F2C94C", ez = -40.0, ey = -20.0, label = "Motor R"),
            DSolid("cyl", "chassis", -30.0, 33.0, 62.0, 66.0, 26.0, 66.0, "#111827", ez = 90.0, ey = -20.0, rx = 90.0, label = "Wheel L"),
            DSolid("cyl", "chassis", -30.0, 33.0, -62.0, 66.0, 26.0, 66.0, "#111827", ez = -90.0, ey = -20.0, rx = 90.0, label = "Wheel R"),
            DSolid("cyl", "chassis", 60.0, 11.0, 0.0, 20.0, 20.0, 20.0, DARK, ey = -40.0, label = "Caster"),
            DSolid("box", "holder", -25.0, 47.0, 0.0, 77.0, 22.0, 40.0, "#111827", ey = 60.0, label = "2×18650"),
            DSolid("box", "drv", 35.0, 49.0, 27.0, 43.0, 26.0, 43.0, "#B91C1C", ey = 90.0, ez = 20.0, label = "L298N"),
            DSolid("box", "board", 35.0, 42.0, -28.0, if (uno) 69.0 else 52.0, 12.0, if (uno) 53.0 else 28.0, PCB, ey = 110.0, ez = -20.0, label = if (uno) "Arduino Uno" else "ESP32"))
        if (ultrasonic) out += DSolid("box", "us", 82.0, 47.0, 0.0, 15.0, 22.0, 45.0, "#2563EB", ex = 50.0, ey = 60.0, label = "HC-SR04")
        return out
    }
    /** Lighter templates: a printable base plate with the parts laid out on it. */
    fun generic(parts: List<DPart>): List<DSolid> {
        val out = mutableListOf(DSolid("box", parts.firstOrNull { it.printable }?.id ?: "plate", 0.0, 2.0, 0.0, 170.0, 4.0, 120.0, PRINT, ey = -40.0, printable = true, label = "Base plate"))
        val shown = parts.filter { !it.printable && it.inrMax > 0 && it.id !in setOf("wires", "charger", "radio", "props") }.take(9)
        shown.forEachIndexed { i, p ->
            val x = -55.0 + (i % 3) * 55; val z = -38.0 + (i / 3) * 38
            val h = when { p.id == "board" -> 6.0; p.id.contains("bat") || p.id.contains("lipo") -> 24.0; p.id.contains("pump") || p.id.contains("motor") -> 28.0; else -> 12.0 }
            out += DSolid(if (p.id.contains("motor") || p.id.contains("pump")) "cyl" else "box", p.id, x, 4 + h / 2, z, if (p.id.contains("motor") || p.id.contains("pump")) 28.0 else 40.0, h, 28.0,
                if (p.id == "board") PCB else listOf("#2563EB", "#B91C1C", "#F2C94C", "#7C3AED", DARK)[i % 5], ey = 40.0 + i * 14, label = p.name.substringBefore(" (").take(24))
        }
        return out
    }
    fun json(d: Design): String = JSONArray().apply {
        d.solids.forEach { s -> put(JSONObject().put("k", s.kind).put("p", s.part).put("x", s.x).put("y", s.y).put("z", s.z).put("w", s.w).put("h", s.h).put("d", s.d)
            .put("c", s.color).put("ex", s.ex).put("ey", s.ey).put("ez", s.ez).put("rx", s.rx).put("ry", s.ry).put("rz", s.rz).put("pr", s.printable).put("l", s.label)) }
    }.toString()
}

/** Binary STL of the printable solids (boxes + 24-segment cylinders), mm, Z up. */
object Stl {
    data class V(val x: Double, val y: Double, val z: Double) {
        operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
        fun cross(o: V) = V(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
        fun norm(): V { val l = sqrt(x * x + y * y + z * z); return if (l == 0.0) V(0.0, 0.0, 0.0) else V(x / l, y / l, z / l) }
    }
    /** Model space (y up) → STL (z up): (x, y, z) → (x, −z, y). A proper rotation, so face winding/normals stay outward. */
    private fun place(p: V, s: DSolid): V {
        var x = p.x; var y = p.y; var z = p.z
        if (s.rx != 0.0) { val a = Math.toRadians(s.rx); val ny = y * cos(a) - z * sin(a); val nz = y * sin(a) + z * cos(a); y = ny; z = nz }
        if (s.ry != 0.0) { val a = Math.toRadians(s.ry); val nx = x * cos(a) + z * sin(a); val nz = -x * sin(a) + z * cos(a); x = nx; z = nz }
        if (s.rz != 0.0) { val a = Math.toRadians(s.rz); val nx = x * cos(a) - y * sin(a); val ny = x * sin(a) + y * cos(a); x = nx; y = ny }
        return V(x + s.x, -(z + s.z), y + s.y)
    }
    fun triangles(s: DSolid): List<Triple<V, V, V>> {
        val t = mutableListOf<Triple<V, V, V>>()
        if (s.kind == "box") {
            val hx = s.w / 2; val hy = s.h / 2; val hz = s.d / 2
            val c = listOf(V(-hx, -hy, -hz), V(hx, -hy, -hz), V(hx, hy, -hz), V(-hx, hy, -hz), V(-hx, -hy, hz), V(hx, -hy, hz), V(hx, hy, hz), V(-hx, hy, hz)).map { place(it, s) }
            // outward CCW faces: −z, +z, −y, +y, +x, −x
            listOf(intArrayOf(0, 3, 2, 1), intArrayOf(4, 5, 6, 7), intArrayOf(0, 1, 5, 4), intArrayOf(3, 7, 6, 2), intArrayOf(1, 2, 6, 5), intArrayOf(0, 4, 7, 3))
                .forEach { q -> t += Triple(c[q[0]], c[q[1]], c[q[2]]); t += Triple(c[q[0]], c[q[2]], c[q[3]]) }
        } else {
            val n = 24; val r = s.w / 2; val hy = s.h / 2
            val bc = place(V(0.0, -hy, 0.0), s); val uc = place(V(0.0, hy, 0.0), s)
            for (i in 0 until n) {
                val a0 = 2 * PI * i / n; val a1 = 2 * PI * (i + 1) / n
                val b0 = place(V(r * cos(a0), -hy, r * sin(a0)), s); val b1 = place(V(r * cos(a1), -hy, r * sin(a1)), s)
                val u0 = place(V(r * cos(a0), hy, r * sin(a0)), s); val u1 = place(V(r * cos(a1), hy, r * sin(a1)), s)
                t += Triple(b0, u0, u1); t += Triple(b0, u1, b1); t += Triple(bc, b0, b1); t += Triple(uc, u1, u0)
            }
        }
        return t
    }
    fun binary(solids: List<DSolid>, name: String): ByteArray {
        val tris = solids.filter { it.printable }.flatMap { triangles(it) }
        val bb = ByteBuffer.allocate(84 + 50 * tris.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("Friday Designer: $name".toByteArray().copyOf(80)); bb.putInt(tris.size)
        tris.forEach { (a, b, c) ->
            val n = (b - a).cross(c - a).norm()
            listOf(n, a, b, c).forEach { v -> bb.putFloat(v.x.toFloat()); bb.putFloat(v.y.toFloat()); bb.putFloat(v.z.toFloat()) }
            bb.putShort(0)
        }
        return bb.array()
    }
}

/** Wiring diagram as SVG (board on the left, parts on the right, coloured wires; dashed grey = ground). */
object DesignSvg {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    fun render(d: Design): String {
        val names = d.parts.associate { it.id to it.name.substringBefore(" (").substringBefore(" —").take(28) }
        val ends = d.wires.flatMap { listOf(it.a, it.b) }
        val boardPins = ends.filter { it.startsWith("board:") }.map { it.substringAfter(':') }.distinct()
        val others = ends.map { it.substringBefore(':') }.filter { it != "board" }.distinct()
        val pinsOf = others.associateWith { id -> ends.filter { it.startsWith("$id:") }.map { it.substringAfter(':') }.distinct() }
        val rowH = 22; val bx = 16; val bw = 160; val px = 440; val pw = 210
        val ys = HashMap<String, Int>(); boardPins.forEachIndexed { i, p -> ys["board:$p"] = 56 + i * rowH }
        val bh = 50 + boardPins.size * rowH
        var y = 20; val boxes = mutableListOf<Triple<String, Int, Int>>()
        others.forEach { id -> val n = pinsOf[id]!!.size; boxes += Triple(id, y, 32 + n * rowH); pinsOf[id]!!.forEachIndexed { i, p -> ys["$id:$p"] = y + 42 + i * rowH }; y += 44 + n * rowH }
        val h = maxOf(bh + 40, y + 10)
        val sb = StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 670 $h' width='670' height='$h' font-family='sans-serif' font-size='12'>")
        sb.append("<rect width='670' height='$h' fill='#051B21'/>")
        sb.append("<rect x='$bx' y='20' width='$bw' height='$bh' rx='8' fill='#0F766E' stroke='#33E0FF'/><text x='${bx + 8}' y='40' fill='#FCC565' font-weight='bold'>${esc((names["board"] ?: d.board).take(22))}</text>")
        boardPins.forEach { p -> sb.append("<text x='${bx + bw - 10}' y='${ys["board:$p"]!! + 4}' fill='#E6FFFF' text-anchor='end'>${esc(p)}</text><circle cx='${bx + bw}' cy='${ys["board:$p"]}' r='3.5' fill='#FCC565'/>") }
        boxes.forEach { (id, by, bhh) ->
            sb.append("<rect x='$px' y='$by' width='$pw' height='$bhh' rx='8' fill='#0A343F' stroke='#04717F'/><text x='${px + 8}' y='${by + 19}' fill='#FCC565' font-weight='bold'>${esc(names[id] ?: id)}</text>")
            pinsOf[id]!!.forEach { p -> sb.append("<circle cx='$px' cy='${ys["$id:$p"]}' r='3.5' fill='#FCC565'/><text x='${px + 8}' y='${ys["$id:$p"]!! + 4}' fill='#E6FFFF'>${esc(p)}</text>") }
        }
        d.wires.forEachIndexed { i, w ->
            val ya = ys[w.a] ?: return@forEachIndexed; val yb = ys[w.b] ?: return@forEachIndexed
            val aB = w.a.startsWith("board:"); val bB = w.b.startsWith("board:")
            val xa = if (aB) bx + bw else px; val xb = if (bB) bx + bw else px
            val gnd = w.color == "#222222"
            val stroke = if (gnd) "#8FA3B0" else w.color
            val path = if (!aB && !bB) { val m = px - 18 - (i % 8) * 9; "M$xa $ya H$m V$yb H$xb" } else { val m = 200 + (i % 12) * 19; "M$xa $ya H$m V$yb H$xb" }
            sb.append("<path d='$path' fill='none' stroke='$stroke' stroke-width='2.2'${if (gnd) " stroke-dasharray='5 3'" else ""}/>")
            if (w.code.isNotBlank()) sb.append("<text x='${(if (aB) xa else xb) + 8}' y='${(if (aB) ya else yb) - 4}' fill='$stroke' font-size='9'>${esc(w.code)}</text>")
        }
        sb.append("</svg>")
        return sb.toString()
    }
}

/** Text for the chat card / parts / guide / speech. */
object DesignText {
    fun rupees(v: Int) = "₹" + String.format(Locale.ENGLISH, "%,d", v)
    fun partsList(d: Design): String = d.parts.joinToString("\n") { p ->
        "• ${p.name}${if (p.qty > 1) " ×${p.qty}" else ""} — " + (if (p.inrMax == 0) "kit mein" else "${rupees(p.inrMin * p.qty)}–${rupees(p.inrMax * p.qty)}") + " · ${p.role}"
    } + "\n\nKul (approx, estimate): ${rupees(d.totalMin)}–${rupees(d.totalMax)}"
    fun buyLinks(p: DPart): List<Pair<String, String>> = if (p.buy.isBlank()) emptyList() else {
        val q = java.net.URLEncoder.encode(p.buy, "UTF-8")
        listOf("Robu.in" to "https://robu.in/?s=$q&post_type=product", "Amazon.in" to "https://www.amazon.in/s?k=$q")
    }
    fun wiringList(d: Design): String = d.wires.joinToString("\n") { w ->
        fun n(e: String) = e.substringBefore(':').let { id -> if (id == "board") d.board else id } + " " + e.substringAfter(':')
        "• ${n(w.a)} → ${n(w.b)}" + (if (w.code.isNotBlank()) "  [${w.code}]" else "") + (if (w.note.isNotBlank()) " — ${w.note}" else "")
    }
    fun guide(d: Design): String = d.guide.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n") + "\n\n⚠️ Safety\n" + d.safety.joinToString("\n") { "• $it" } + "\n\nℹ️ " + d.notes.joinToString("\nℹ️ ")
    fun sub(d: Design) = "${d.board} · ${d.parts.size} parts · ${rupees(d.totalMin)}–${rupees(d.totalMax)} (approx)"
    fun say(d: Design): String {
        val p = DesignCheck.power(d).filter { it.peakMa > 0 }.maxByOrNull { it.pct }
        return "Friday ne ${d.title} design kar diya: ${d.parts.size} parts, lagbhag ${rupees(d.totalMin)} se ${rupees(d.totalMax)}. 3D model, wiring, code aur STL taiyaar." +
            (if (p != null && p.level != "OK") " Dhyan do: ${p.rail.label} pe peak load ${p.pct}% hai." else "") + (if (d.template == "drone") " Drone ke liye ready flight controller hi lagega, uska code khud nahi likhte." else "")
    }
}

/** Voice/chat: "EDITH robotic arm design kar", "robot car bana", "isme ek servo aur jod", "wiring dikha", "code de", "parts list", "STL bana". */
object DesignCmd {
    sealed class Cmd {
        data class Create(val template: String, val board: String? = null) : Cmd()
        data class Modify(val text: String) : Cmd()
        data class Show(val tab: String) : Cmd()     // 3d | wiring | code | parts | guide | stl | assemble
    }
    private val TEMPLATE = listOf(
        "arm" to Regex("\\b(?:robotic arm|robot arm|mechanical arm|arm robot|4 dof|4dof|servo arm|robotic arm wala)\\b"),
        "line" to Regex("\\b(?:line follower|line following|line follow)\\b"),
        "car" to Regex("\\b(?:robot car|robotic car|rc car|smart car|bluetooth car|wifi car|obstacle avoid\\w*|2wd|4wd|robot gaadi|robot gadi|robot ki gaadi)\\b"),
        "plant" to Regex("\\b(?:plant watering|auto watering|automatic watering|paudhe ko paani|paudho ko paani|plant ko paani|smart garden|watering system)\\b"),
        "home" to Regex("\\b(?:smart home|home automation|relay switch|smart switch|ghar ki light|smart board)\\b"),
        "weather" to Regex("\\b(?:weather station|mausam station|temperature monitor|humidity monitor)\\b"),
        "drone" to Regex("\\b(?:drone|quadcopter|fpv)\\b"))
    private val DESIGN_VERB = Regex("\\b(?:design|designer|bana|banao|bana do|bana de|banana|banade|banado|banaa|create|make|project|plan|kaise banaye|kaise banau|kaise banta|build|taiyar kar)\\b")
    private val NOT_HW = Regex("\\b(?:3d scene|scene|image|photo|picture|pic|video|reel|website|web app|app|animation|cartoon|logo|wallpaper|thumbnail|drawing|sketch|story|song|gaana|ai bana|ai banao|edit)\\b")
    fun template(t: String): String? = TEMPLATE.firstOrNull { it.second.containsMatchIn(t) }?.first
    fun parse(text: String, designOpen: Boolean = false): Cmd? {
        val text = IshaAlias.toEdith(text)   // v1.65.1: "Friday" = the coder persona
        val t = HomeText.norm(text).replace(Regex("^(?:jarvis|friday|edith)\\s+"), "")
        if (t.isBlank()) return null
        val tpl = template(t)
        if (tpl != null && DESIGN_VERB.containsMatchIn(t) && !NOT_HW.containsMatchIn(t)) {
            val board = when { Regex("\\b(?:arduino|uno)\\b").containsMatchIn(t) -> "UNO"; Regex("\\besp32\\b").containsMatchIn(t) -> "ESP32"; else -> null }
            return Cmd.Create(tpl, board)
        }
        if (Regex("\\b(?:saare|sare|sab|all)\\s+(?:designs?|templates?|projects?)\\b|\\bdesigns?\\s+(?:list|dikha|dikhao)\\b").containsMatchIn(t)) return Cmd.Show("pick")
        if (Regex("^(?:robot|gadget|electronics|hardware)\\s+(?:designer|design studio)(?:\\s+(?:khol|kholo|dikha|open))?$|^edith designer(?:\\s+(?:khol|kholo|open))?$").matches(t)) return Cmd.Show("3d")
        if (!designOpen) return null
        if (Regex("\\b(?:wiring|wire|taar|circuit|connection|diagram)\\b").containsMatchIn(t) && Regex("\\b(?:dikha|dikhao|de|do|batao|bata|show|kaise)\\b").containsMatchIn(t)) return Cmd.Show("wiring")
        if (Regex("^(?:(?:iska|uska|arduino|esp32)\\s+)?code\\s+(?:de|do|dikha|dikhao|bata|batao|chahiye|copy|share)\\b|^(?:program|sketch)\\s+(?:de|do|dikha)").containsMatchIn(t)) return Cmd.Show("code")
        if (Regex("\\b(?:parts list|parts|saman|samaan|components|kharcha|price|kitne ka|kitna kharcha|kahan se le|kahan milega)\\b").containsMatchIn(t)) return Cmd.Show("parts")
        if (Regex("\\b(?:stl|3d print|print file)\\b").containsMatchIn(t)) return Cmd.Show("stl")
        if (Regex("\\b(?:guide|steps|kaise banau|kaise banaye|kaise jodu|build guide)\\b").containsMatchIn(t)) return Cmd.Show("guide")
        if (Regex("\\b(?:assemble|jod ke dikha|explode|exploded|khol ke dikha|alag alag)\\b").containsMatchIn(t)) return Cmd.Show("assemble")
        if ((Regex("\\b(?:servo|sensor|ultrasonic|hc sr04|arduino|uno|esp32|mg996r|joint|motor)\\b").containsMatchIn(t) || DesignLib.mentions(t).isNotEmpty()) &&
            Regex("\\b(?:jod|jodo|jod do|jod de|add|laga|lagao|laga do|hata|hatao|hata do|use|badal|kar|karo|daal|dalo|nikal|nikalo|aur|remove)\\b").containsMatchIn(t)) return Cmd.Modify(text)
        return null
    }
}
