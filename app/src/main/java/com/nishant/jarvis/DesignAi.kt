package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

// =============================================================================== v1.29 🤖 EDITH AI Designer — parts library + spec → Design
/**
 * His words (Oct 29): "EDITH 3D feature se main 3D cheezein nahi bana pa raha, bas wahi ek 3D arm aa rahi hai".
 * Any gadget idea → a strict JSON spec (Gemini with HIS key, or the offline recipe book) that may only use parts from [DesignLib]. One builder
 * turns the spec into the same [Design] the templates use: pins handed out by rule (so [DesignCheck] passes), wires, power rails, generated
 * Arduino/ESP32 code (pins enter only through {{PINS}}), parts list with ₹ ranges, build guide and a parametric 3D assembly.
 * Honest limit: it assembles from a parts library — no free-form organic shapes.
 */
data class LibPin(val pin: String, val kind: String)   // PWM | OUT | IN | AIN | SDA | SCL | DATA | TX | RX
data class LibPart(val type: String, val name: String, val inrMin: Int, val inrMax: Int, val role: String, val cat: String, val pins: List<LibPin>, val rail: String,
                   val peakMa: Int, val typMa: Int, val buy: String, val aliases: List<String>, val shape: String, val w: Double, val h: Double, val d: Double, val color: String,
                   val printable: Boolean = false)

object DesignLib {
    private fun p(type: String, name: String, mn: Int, mx: Int, role: String, cat: String, pins: List<LibPin>, rail: String, peak: Int, typ: Int, buy: String, aliases: String,
                  shape: String, w: Double, h: Double, d: Double, color: String, printable: Boolean = false) =
        LibPart(type, name, mn, mx, role, cat, pins, rail, peak, typ, buy, aliases.split("|"), shape, w, h, d, color, printable)
    private fun pins(vararg s: String) = s.map { LibPin(it.substringBefore('/'), it.substringAfter('/')) }
    val PARTS: List<LibPart> = listOf(
        p("sg90", "SG90 micro servo (9g)", 90, 140, "Halka ghumne wala kaam", "actuator", pins("SIG/PWM"), "5V", 650, 150, "sg90 servo", "servo|sg90|micro servo|motor servo|dhakkan motor", "box", 23.0, 22.0, 12.0, "#1D4ED8"),
        p("mg996r", "MG996R metal servo (high torque)", 280, 380, "Bhaari ghumne wala kaam", "actuator", pins("SIG/PWM"), "5V", 2500, 500, "mg996r servo", "mg996r|metal servo|heavy servo|bada servo", "box", 40.0, 37.0, 20.0, "#1E3A8A"),
        p("ultrasonic", "HC-SR04 ultrasonic distance sensor", 60, 110, "Doori naape (2–400 cm)", "sensor", pins("TRIG/OUT", "ECHO/IN"), "5V", 15, 15, "hc-sr04 ultrasonic", "ultrasonic|hc sr04|hcsr04|distance sensor|doori|obstacle sensor", "box", 45.0, 20.0, 15.0, "#2563EB"),
        p("ir_obstacle", "IR obstacle sensor module (FC-51)", 30, 60, "Paas ki cheez dekhe", "sensor", pins("OUT/IN"), "5V", 20, 20, "ir obstacle sensor fc-51", "ir sensor|ir obstacle|infrared|fc 51", "box", 30.0, 6.0, 14.0, "#111827"),
        p("ir_line", "TCRT5000 IR line sensor module", 35, 60, "Kaali line dekhe", "sensor", pins("OUT/IN"), "5V", 20, 20, "tcrt5000 ir sensor module", "line sensor|tcrt5000", "box", 30.0, 6.0, 12.0, "#111827"),
        p("pir", "HC-SR501 PIR motion sensor", 70, 120, "Insaan ki movement", "sensor", pins("OUT/IN"), "5V", 1, 1, "hc-sr501 pir", "pir|motion sensor|movement sensor|insaan detect", "cyl", 32.0, 24.0, 32.0, "#F8FAFC"),
        p("ldr", "LDR light sensor module", 25, 50, "Roshni naape", "sensor", pins("AOUT/AIN"), "3V3", 2, 2, "ldr module", "ldr|light sensor|roshni sensor", "box", 30.0, 6.0, 14.0, "#1F2937"),
        p("soil", "Capacitive soil moisture sensor v1.2", 70, 120, "Mitti ki nami", "sensor", pins("AOUT/AIN"), "3V3", 5, 5, "capacitive soil moisture sensor", "soil|moisture|mitti", "box", 22.0, 90.0, 4.0, "#111827"),
        p("dht22", "DHT22 temperature + humidity sensor", 180, 280, "Taapmaan + nami", "sensor", pins("DATA/DATA"), "3V3", 2, 2, "dht22 sensor module", "dht|dht22|dht11|temperature|humidity|taapmaan|nami", "box", 15.0, 25.0, 8.0, "#F8FAFC"),
        p("gas", "MQ-2 gas/smoke sensor", 90, 150, "Gas/dhuan pakde", "sensor", pins("AOUT/AIN"), "5V", 160, 150, "mq2 gas sensor", "gas|smoke|mq2|mq 2|dhuan|lpg", "cyl", 20.0, 16.0, 20.0, "#9CA3AF"),
        p("flame", "IR flame sensor module", 30, 60, "Aag pakde", "sensor", pins("OUT/IN"), "5V", 15, 15, "flame sensor module", "flame|fire|aag", "box", 30.0, 6.0, 14.0, "#111827"),
        p("rain", "Rain drop sensor + board", 50, 90, "Baarish pakde", "sensor", pins("AOUT/AIN"), "3V3", 10, 10, "rain sensor module", "rain|baarish|barish", "box", 50.0, 3.0, 40.0, "#1E40AF"),
        p("water", "Water level sensor", 40, 80, "Paani ka level", "sensor", pins("AOUT/AIN"), "3V3", 20, 20, "water level sensor", "water level|tank|paani ka level", "box", 20.0, 62.0, 3.0, "#B91C1C"),
        p("flex", "Flex sensor 2.2\" + 10k resistor", 280, 420, "Ungli mudna naape (glove)", "sensor", pins("AOUT/AIN"), "3V3", 1, 1, "flex sensor 2.2", "flex|glove|dastana", "box", 7.0, 2.0, 60.0, "#F59E0B"),
        p("pot", "10k potentiometer (knob)", 15, 30, "Haath se control", "sensor", pins("AOUT/AIN"), "3V3", 1, 1, "10k potentiometer", "potentiometer|knob|pot", "cyl", 16.0, 18.0, 16.0, "#334155"),
        p("button", "Push button (12 mm)", 10, 25, "Dabane wala button", "sensor", pins("OUT/IN"), "", 0, 0, "12mm push button", "button|switch|push button", "box", 12.0, 8.0, 12.0, "#DC2626"),
        p("mpu6050", "MPU6050 gyro + accelerometer (I2C)", 140, 220, "Jhukaav/hilna naape", "sensor", pins("SDA/SDA", "SCL/SCL"), "3V3", 4, 4, "mpu6050", "mpu6050|gyro|accelerometer|tilt", "box", 21.0, 3.0, 16.0, "#1D4ED8"),
        p("oled", "0.96\" OLED I2C 128×64 (SSD1306)", 160, 240, "Screen", "display", pins("SDA/SDA", "SCL/SCL"), "3V3", 20, 15, "0.96 oled i2c", "oled|display|screen", "box", 27.0, 4.0, 27.0, "#0B1220"),
        p("buzzer", "Active buzzer 5V", 15, 30, "Awaaz/alarm", "actuator", pins("IN/OUT"), "5V", 30, 25, "active buzzer 5v", "buzzer|alarm|beep|siren|awaaz", "cyl", 12.0, 10.0, 12.0, "#111827"),
        p("led", "LED + 220Ω resistor", 5, 15, "Roshni/indicator", "actuator", pins("IN/OUT"), "", 20, 15, "5mm led", "led|light|batti|bulb led|indicator", "cyl", 5.0, 9.0, 5.0, "#F43F5E"),
        p("relay", "1-channel 5V relay module", 45, 80, "Bijli ka switch (pump/bulb/fan)", "actuator", pins("IN/OUT"), "5V", 70, 70, "5v relay module 1 channel", "relay|switch board|appliance|ac switch", "box", 50.0, 18.0, 26.0, "#1D4ED8"),
        p("pump", "Mini submersible pump 3-6V + pipe (via relay)", 90, 150, "Paani", "actuator", emptyList(), "5V", 300, 220, "mini submersible pump 5v", "pump|paani dalna|water pump", "cyl", 24.0, 35.0, 24.0, "#F8FAFC"),
        p("fan", "5V DC fan 40 mm (via relay)", 60, 110, "Hawa", "actuator", emptyList(), "5V", 200, 150, "5v dc fan 40mm", "fan|pankha|cooling", "box", 40.0, 10.0, 40.0, "#111827"),
        p("motor", "BO gear motor 6V + wheel (pair)", 120, 200, "Pahiye ghumaye", "drive", emptyList(), "BAT", 1600, 400, "bo motor with wheel", "motor|dc motor|bo motor|wheel|pahiya", "box", 64.0, 20.0, 19.0, "#F2C94C"),
        p("l298n", "L298N motor driver module", 120, 180, "Motor ki speed/direction", "driver", pins("ENA/PWM", "IN1/OUT", "IN2/OUT", "ENB/PWM", "IN3/OUT", "IN4/OUT"), "", 0, 0, "l298n motor driver", "l298n|motor driver", "box", 43.0, 26.0, 43.0, "#B91C1C"),
        p("hc05", "HC-05 Bluetooth module", 230, 330, "Phone se Bluetooth control", "comm", pins("TX/RX", "RX/TX"), "5V", 40, 30, "hc-05 bluetooth module", "hc05|hc 05|bluetooth module", "box", 37.0, 4.0, 16.0, "#1E40AF"),
        p("battery", "2×18650 cell holder + 2 cells (7.4V)", 350, 550, "Battery", "power", emptyList(), "", 0, 0, "2 x 18650 battery holder", "battery|18650|cell", "box", 77.0, 22.0, 40.0, "#111827"),
        p("psu", "5V 3A adapter / buck converter", 180, 300, "5V supply", "power", emptyList(), "", 0, 0, "5v 3a power supply", "adapter|power supply|5v supply|buck", "box", 50.0, 25.0, 30.0, "#374151"),
        p("chassis", "2WD acrylic chassis kit (caster + screws)", 250, 400, "Body", "mech", emptyList(), "", 0, 0, "2wd robot car chassis kit", "chassis|body|robot body", "box", 160.0, 4.0, 110.0, "#1FB6C9", true),
        p("box", "ABS project box / 3D-printed enclosure", 80, 150, "Dibba (cover)", "mech", emptyList(), "", 0, 0, "abs project box", "box|enclosure|dibba|case", "box", 110.0, 50.0, 70.0, "#1FB6C9", true),
        p("frame", "3D-printed / acrylic frame parts", 150, 400, "Dhaancha", "mech", emptyList(), "", 0, 0, "", "frame|bracket|plate", "box", 100.0, 4.0, 80.0, "#1FB6C9", true))
    private val byType = PARTS.associateBy { it.type }
    fun get(type: String) = byType[type]
    val TYPES: List<String> get() = PARTS.map { it.type }
    val BODIES = listOf("car", "arm", "hand", "bin", "plate", "tower", "lamp", "pot", "drone")

    /** Library parts named in free text ("isme buzzer jod", "ultrasonic hata"). Longest alias wins, one hit per type. */
    fun mentions(t0: String): List<String> {
        val t = " " + t0.lowercase(Locale.ROOT) + " "
        return PARTS.filter { p -> p.aliases.any { a -> Regex("\\b" + Regex.escape(a) + "s?\\b").containsMatchIn(t) } }.map { it.type }
            .let { l -> if ("mg996r" in l) l - "sg90" else l }.let { l -> if ("ir_line" in l) l - "ir_obstacle" else l }.let { l -> if ("pump" in l || "fan" in l) l - "led" else l }
    }
}

/** The JSON spec EDITH (or Gemini) writes. rules = "when sensor < value → actuator on/off (or angle)". */
data class DSpecPart(val type: String, val qty: Int, val label: String)
data class DRule(val sensor: String, val op: String, val value: Int, val actuator: String, val on: Int, val off: Int)
data class DSpec(val title: String, val emoji: String, val board: String, val body: String, val parts: List<DSpecPart>, val rules: List<DRule>,
                 val idea: String = "", val source: String = "offline", val guide: List<String> = emptyList(), val note: String = "") {
    fun json(): JSONObject = JSONObject().put("title", title).put("emoji", emoji).put("board", board).put("body", body).put("idea", idea).put("source", source).put("note", note)
        .put("parts", JSONArray(parts.map { JSONObject().put("type", it.type).put("qty", it.qty).put("label", it.label) }))
        .put("rules", JSONArray(rules.map { JSONObject().put("sensor", it.sensor).put("op", it.op).put("value", it.value).put("actuator", it.actuator).put("on", it.on).put("off", it.off) }))
        .put("guide", JSONArray(guide))
    fun count(type: String) = parts.filter { it.type == type }.sumOf { it.qty }
    companion object {
        /** Lenient read + strict validation: unknown part types dropped, quantities clamped, rules must name parts in the spec. Null = unusable. */
        fun parse(s: String, idea: String = "", source: String = "ai"): DSpec? = try {
            val o = JSONObject(s.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
            val parts = o.optJSONArray("parts")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { p ->
                val t = p.optString("type").lowercase(Locale.ROOT).trim().let { DesignAi.alias(it) }
                if (DesignLib.get(t) == null) null else DSpecPart(t, p.optInt("qty", 1).coerceIn(1, if (t in setOf("sg90", "mg996r")) 6 else 4), p.optString("label").take(40)) } } } ?: emptyList()
            val merged = parts.groupBy { it.type }.map { (t, l) -> DSpecPart(t, l.sumOf { it.qty }.coerceAtMost(if (t in setOf("sg90", "mg996r")) 6 else 4), l.first().label) }
            val types = merged.map { it.type }.toSet()
            val rules = o.optJSONArray("rules")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { r ->
                val se = DesignAi.alias(r.optString("sensor").lowercase(Locale.ROOT)); val ac = DesignAi.alias(r.optString("actuator").lowercase(Locale.ROOT))
                if (se in types && ac in types && DesignLib.get(se)?.cat == "sensor") DRule(se, if (r.optString("op") == ">") ">" else "<", r.optInt("value", 20), ac, r.optInt("on", 1), r.optInt("off", 0)) else null } } } ?: emptyList()
            val body = o.optString("body").lowercase(Locale.ROOT).takeIf { it in DesignLib.BODIES } ?: "plate"
            val board = if (o.optString("board").uppercase(Locale.ROOT).contains("UNO") || o.optString("board").contains("arduino", true)) "UNO" else "ESP32"
            val sp = DSpec(o.optString("title").take(60).ifBlank { idea.take(40).replaceFirstChar { it.uppercase() } }, o.optString("emoji").take(4).ifBlank { "🤖" }, board, body,
                merged, rules.take(8), o.optString("idea", idea), o.optString("source", source),
                o.optJSONArray("guide")?.let { a -> (0 until a.length()).map { a.optString(it).take(200) }.filter { it.isNotBlank() } }?.take(8) ?: emptyList(), o.optString("note").take(200))
            if (sp.parts.none { DesignLib.get(it.type)!!.cat in setOf("sensor", "actuator", "drive", "display", "comm") }) null else sp
        } catch (_: Exception) { null }
    }
}

object DesignAi {
    private val ALIAS = mapOf("servo" to "sg90", "micro servo" to "sg90", "hc-sr04" to "ultrasonic", "hcsr04" to "ultrasonic", "ir" to "ir_obstacle", "dht" to "dht22", "dht11" to "dht22",
        "mq2" to "gas", "relay_module" to "relay", "bluetooth" to "hc05", "hc-05" to "hc05", "dc_motor" to "motor", "bo_motor" to "motor", "wheel" to "motor", "led_strip" to "led",
        "lcd" to "oled", "display" to "oled", "18650" to "battery", "power" to "psu", "enclosure" to "box", "potentiometer" to "pot", "moisture" to "soil", "ldr_module" to "ldr")
    fun alias(t: String): String = DesignLib.get(t)?.type ?: ALIAS[t] ?: ALIAS[t.replace('_', ' ')] ?: t

    // ------------------------------------------------------------------ offline recipe book (also the "no key / quota khatam" path)
    data class Recipe(val id: String, val words: Regex, val spec: DSpec)
    private fun sp(title: String, emoji: String, board: String, body: String, parts: List<Pair<String, Int>>, rules: List<DRule>, guide: List<String> = emptyList()) =
        DSpec(title, emoji, board, body, parts.map { DSpecPart(it.first, it.second, "") }, rules, source = "recipe", guide = guide)
    val RECIPES: List<Recipe> = listOf(
        Recipe("dustbin", Regex("\\b(?:dustbin|dust bin|kooda ?dan|kachra ?dan|kudedan|kooda|kachra|trash ?can|garbage|smart bin)\\b"),
            sp("Smart Dustbin (haath dikhao, dhakkan khule)", "🗑️", "UNO", "bin", listOf("ultrasonic" to 1, "sg90" to 1, "buzzer" to 1, "psu" to 1), listOf(DRule("ultrasonic", "<", 20, "sg90", 100, 0), DRule("ultrasonic", "<", 20, "buzzer", 1, 0)),
                listOf("Dibbe ke dhakkan pe SG90 servo glue/screw karo, servo horn dhakkan se jodo.", "HC-SR04 ko dibbe ke aage, dhakkan ke neeche lagao (aankhein bahar).", "Upload karo: haath 20 cm se paas → dhakkan 100° khulega, 3 sec baad band."))),
        Recipe("hand", Regex("\\b(?:robotic hand|robot hand|robo hand|robotic haath|robot ka haath|robot haath|humanoid hand|bionic hand|prosthetic hand|haath robot|finger)\\b"),
            sp("5-Finger Robotic Hand (servo + string tendons)", "🖐️", "ESP32", "hand", listOf("sg90" to 5, "psu" to 1, "frame" to 1), emptyList(),
                listOf("Har ungli 3 tukde (3D print ya gatta/straw), joints pe chhota hinge.", "Har ungli ke andar se fishing line (tendon) → forearm mein servo horn tak.", "5 servo forearm box mein line mein, 5V 3A alag supply se.",
                    "Upload: Serial (115200) mein 'o' = khula, 'f' = mutthi, 'p' = peace ✌️, '1' = pointing.", "Glove control chahiye to bolo \"isme flex sensor jod\" — har ungli ka flex sensor us ungli ka servo chalayega."))),
        Recipe("obstacle", Regex("\\b(?:obstacle avoid\\w*|obstacle avoiding|takkar se bach\\w*|deewar se bach\\w*|self driving|autonomous car|obstacle car)\\b"),
            sp("Obstacle Avoiding Robot (servo scan)", "🚙", "UNO", "car", listOf("chassis" to 1, "motor" to 1, "l298n" to 1, "battery" to 1, "ultrasonic" to 1, "sg90" to 1), emptyList(),
                listOf("Chassis pe motors + L298N, 2×18650 holder neeche.", "SG90 aage, uske upar HC-SR04 (aankhein) — servo left/right dekhega.", "Upload: aage chalegi, 25 cm pe rukegi, dono taraf dekh ke khuli side mudegi."))),
        Recipe("btcar", Regex("\\b(?:bluetooth car|bluetooth gaadi|bt car|phone se chalne wali car|mobile controlled car|bluetooth robot)\\b"),
            sp("Bluetooth Car (phone se chalao)", "📱", "UNO", "car", listOf("chassis" to 1, "motor" to 1, "l298n" to 1, "battery" to 1, "hc05" to 1, "led" to 2), emptyList(),
                listOf("Chassis + motors + L298N jodo.", "HC-05: TX → D2, RX → D3 (RX pe 1k/2k divider lagao — 3.3V).", "Phone pe \"Arduino Bluetooth RC Car\" (free) app → HC-05 pair (PIN 1234).", "Buttons bhejenge F/B/L/R/S — car chalegi; W/w = headlights."))),
        Recipe("lamp", Regex("\\b(?:desk lamp|smart lamp|auto light|automatic light|street light|night lamp|smart light|auto lamp)\\b"),
            sp("Smart Desk Lamp (andhera + koi aaye to ON)", "💡", "ESP32", "lamp", listOf("ldr" to 1, "pir" to 1, "relay" to 1, "psu" to 1, "box" to 1), listOf(DRule("ldr", "<", 1200, "relay", 1, 0)))),
        Recipe("parking", Regex("\\b(?:parking sensor|parking assist|reverse sensor|parking alarm)\\b"),
            sp("Parking Sensor (paas aaye to beep tez)", "🅿️", "UNO", "plate", listOf("ultrasonic" to 1, "buzzer" to 1, "led" to 3), listOf(DRule("ultrasonic", "<", 30, "buzzer", 1, 0), DRule("ultrasonic", "<", 60, "led", 1, 0)))),
        Recipe("security", Regex("\\b(?:security alarm|chor alarm|thief alarm|door alarm|burglar|intruder|motion alarm|room alarm)\\b"),
            sp("Security Alarm (movement pe siren)", "🚨", "ESP32", "plate", listOf("pir" to 1, "buzzer" to 1, "led" to 1, "box" to 1), listOf(DRule("pir", ">", 0, "buzzer", 1, 0), DRule("pir", ">", 0, "led", 1, 0)))),
        Recipe("gas", Regex("\\b(?:gas leak|gas alarm|smoke alarm|lpg|gas detector|smoke detector)\\b"),
            sp("Gas / Smoke Alarm", "🔥", "ESP32", "plate", listOf("gas" to 1, "buzzer" to 1, "led" to 1, "fan" to 1, "relay" to 1, "psu" to 1), listOf(DRule("gas", ">", 1800, "buzzer", 1, 0), DRule("gas", ">", 1800, "relay", 1, 0)))),
        Recipe("fire", Regex("\\b(?:fire alarm|fire detector|aag alarm|flame alarm|fire fighting)\\b"),
            sp("Fire Alarm (aag dikhe to siren)", "🧯", "UNO", "plate", listOf("flame" to 1, "buzzer" to 1, "led" to 1), listOf(DRule("flame", "<", 1, "buzzer", 1, 0), DRule("flame", "<", 1, "led", 1, 0)))),
        Recipe("fan", Regex("\\b(?:smart fan|auto fan|temperature fan|garmi pe fan|automatic fan)\\b"),
            sp("Smart Fan (garmi pe khud chale)", "🌀", "ESP32", "plate", listOf("dht22" to 1, "relay" to 1, "fan" to 1, "oled" to 1, "psu" to 1), listOf(DRule("dht22", ">", 30, "relay", 1, 0)))),
        Recipe("radar", Regex("\\b(?:ultrasonic radar|radar project|arduino radar|sonar)\\b"),
            sp("Ultrasonic Radar (servo pe ghoomta sensor)", "📡", "UNO", "tower", listOf("ultrasonic" to 1, "sg90" to 1, "buzzer" to 1), listOf(DRule("ultrasonic", "<", 25, "buzzer", 1, 0)))),
        Recipe("rain", Regex("\\b(?:rain alarm|rain detector|baarish alarm|barish alarm|auto roof|cloth saver)\\b"),
            sp("Rain Alarm (baarish pe beep + chhat band)", "🌧️", "ESP32", "plate", listOf("rain" to 1, "buzzer" to 1, "sg90" to 1, "psu" to 1), listOf(DRule("rain", "<", 2000, "buzzer", 1, 0), DRule("rain", "<", 2000, "sg90", 90, 0)))),
        Recipe("tank", Regex("\\b(?:water tank|tank level|water level indicator|overflow alarm|tank alarm)\\b"),
            sp("Water Tank Level Alarm", "🚰", "ESP32", "plate", listOf("water" to 1, "buzzer" to 1, "led" to 2, "box" to 1), listOf(DRule("water", ">", 2500, "buzzer", 1, 0), DRule("water", ">", 1200, "led", 1, 0)))),
        Recipe("pet", Regex("\\b(?:pet feeder|fish feeder|auto feeder|dog feeder|cat feeder)\\b"),
            sp("Auto Pet Feeder (button / time pe khana)", "🐟", "ESP32", "bin", listOf("sg90" to 1, "button" to 1, "oled" to 1, "psu" to 1), listOf(DRule("button", "<", 1, "sg90", 90, 0)))),
        Recipe("glove", Regex("\\b(?:gesture glove|glove control|gesture control|hand gesture car)\\b"),
            sp("Gesture Glove (haath jhukao → servo/LED)", "🧤", "ESP32", "plate", listOf("mpu6050" to 1, "sg90" to 2, "led" to 2, "psu" to 1), emptyList())))

    /** Exact template names stay on the hand-made templates (they have WiFi pages + tuned code). "robotic hand" is NOT the arm. */
    fun templateFor(idea: String): String? {
        val t = HomeText.norm(idea)
        if (RECIPES.first { it.id == "hand" }.words.containsMatchIn(t)) return null
        if (RECIPES.any { it.id in setOf("obstacle", "btcar") && it.words.containsMatchIn(t) }) return null
        return DesignCmd.template(t)
    }
    fun recipe(idea: String): DSpec? { val t = HomeText.norm(idea); return RECIPES.firstOrNull { it.words.containsMatchIn(t) }?.spec?.copy(idea = idea) }

    /** Nearest ready design by word overlap — used only when nothing else fits (no key, quota over). */
    fun nearest(idea: String): String {
        val t = HomeText.norm(idea)
        val score = mapOf("car" to "car gaadi wheel pahiya chal drive rover", "arm" to "arm uthao pick crane lift", "line" to "line track follow", "plant" to "plant paudha paani water garden mitti soil",
            "home" to "home ghar light bulb switch fan relay", "weather" to "weather mausam temperature humidity garmi", "drone" to "drone udne fly quadcopter hawa")
        return score.maxByOrNull { (_, w) -> w.split(' ').count { Regex("\\b$it\\b").containsMatchIn(t) } }?.takeIf { (_, w) -> w.split(' ').any { Regex("\\b$it\\b").containsMatchIn(t) } }?.key ?: "car"
    }

    /** Offline spec: a recipe, else the parts he named on a sensible body. Null = nothing usable (→ nearest template). */
    fun offline(idea: String): DSpec? {
        recipe(idea)?.let { return it }
        val t = HomeText.norm(idea)
        val named = DesignLib.mentions(t).filter { DesignLib.get(it)!!.cat in setOf("sensor", "actuator", "display", "comm", "drive") }
        if (named.isEmpty()) return null
        val body = when { Regex("\\b(?:car|gaadi|rover|robot)\\b").containsMatchIn(t) || "motor" in named -> "car"; Regex("\\b(?:lamp|light)\\b").containsMatchIn(t) -> "lamp"; else -> "plate" }
        val parts = (named.map { it to 1 } + (if (body == "car") listOf("chassis" to 1, "motor" to 1, "l298n" to 1, "battery" to 1) else emptyList()) +
            (if (named.any { it in setOf("sg90", "mg996r", "pump", "relay", "fan") }) listOf("psu" to 1) else emptyList())).distinctBy { it.first }
        val sensors = named.filter { DesignLib.get(it)!!.cat == "sensor" }; val acts = named.filter { DesignLib.get(it)!!.cat == "actuator" && it !in setOf("pump", "fan") }
        val rules = if (sensors.isNotEmpty() && acts.isNotEmpty()) acts.map { DRule(sensors.first(), if (sensors.first() == "ultrasonic") "<" else ">", defaultThreshold(sensors.first()), it, if (it.startsWith("sg") || it == "mg996r") 90 else 1, 0) } else emptyList()
        return DSpec(idea.trim().take(40).replaceFirstChar { it.uppercase() }, "🛠️", if (Regex("\\b(?:arduino|uno)\\b").containsMatchIn(t)) "UNO" else "ESP32", body, parts.map { DSpecPart(it.first, it.second, "") }, rules, idea, "parts")
    }
    fun defaultThreshold(sensor: String) = when (sensor) { "ultrasonic" -> 20; "dht22" -> 30; "ldr" -> 1200; "soil" -> 2500; "gas" -> 1800; "rain" -> 2000; "water" -> 1500; "flame", "ir_obstacle", "ir_line", "button" -> 1; else -> 0 }

    // ------------------------------------------------------------------ Gemini (his own key) → strict JSON spec
    fun prompt(idea: String): String = """You are Friday, a hardware project designer for an Indian beginner (budget, parts from Robu/Amazon India).
Design: "$idea".
You may ONLY use these part types (exact strings): ${DesignLib.PARTS.joinToString(", ") { "${it.type} (${it.name})" }}.
Body (3D layout) must be one of: ${DesignLib.BODIES.joinToString(", ")}. Board: "ESP32" (WiFi/Bluetooth) or "UNO".
Rules make the behaviour: when a sensor reading crosses a value, an actuator turns on (servo: angle) else off. Sensor units: ultrasonic = cm,
dht22 = °C, analog sensors (ldr, soil, gas, rain, water, flex, pot) = raw 0-4095 on ESP32 / 0-1023 on UNO, digital sensors (pir, ir_obstacle, ir_line, flame, button) = 0/1.
A car body needs motor (qty 1 = pair), l298n, battery, chassis. Servos/pump/relay/fan need psu.
Return ONLY JSON: {"title": short Hinglish/English title, "emoji": one emoji, "board": "ESP32"|"UNO", "body": one body,
"parts": [{"type": part type, "qty": 1-6, "label": what it does (Hinglish, short)}],
"rules": [{"sensor": part type, "op": "<"|">", "value": number, "actuator": part type, "on": number, "off": number}],
"guide": [3-6 short Hinglish build steps], "note": one honest limitation}. If the idea is impossible with these parts, pick the closest buildable version and say so in note."""

    fun ai(idea: String, key: String, post: (String, JSONObject) -> String = { u, b -> Net.postJson(u, b, mapOf("x-goog-api-key" to key), timeoutMs = 40_000) }): DSpec? {
        if (key.isBlank()) return null
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt(idea))))))
            .put("generationConfig", JSONObject().put("temperature", 0.3).put("responseMimeType", "application/json"))
        for (model in GeminiJson.models()) try {
            val resp = post("https://generativelanguage.googleapis.com/v1beta/models/${Net.enc(model)}:generateContent", body)
            DSpec.parse(GeminiJson.text(resp), idea, "ai")?.let { return it }
        } catch (e: NetError) { if (e.code == 401) return null } catch (_: Exception) {}
        return null
    }

    data class Result(val design: Design, val how: String)
    /** Template → AI (his key) → offline recipe/parts → nearest template (with an honest line). Blocking (network). */
    fun create(idea: String, key: String = try { Prefs.apiKey } catch (_: Throwable) { "" }, post: ((String, JSONObject) -> String)? = null): Result {
        templateFor(idea)?.let { return Result(DesignTemplates.build(it), "ready design") }
        recipe(idea)?.let { r -> return Result(DesignBuild.build(r), "Friday ki recipe book") }
        val a = if (post != null) ai(idea, key, post) else ai(idea, key)
        if (a != null) return Result(DesignBuild.build(a), "AI (Gemini, tumhari key)")
        offline(idea)?.let { return Result(DesignBuild.build(it), if (key.isBlank()) "offline (Gemini key nahi — tumhare bataye parts se)" else "offline (AI abhi nahi chala — tumhare bataye parts se)") }
        val n = nearest(idea)
        return Result(DesignTemplates.build(n), "sabse paas wala ready design (${DesignTemplates.title(n)}) — " + if (key.isBlank()) "AI ke liye Settings mein free Gemini key daalo" else "AI abhi nahi chala, thodi der baad dobara bolo")
    }

    // ------------------------------------------------------------------ "isme X jod / hata" on ANY design
    fun edit(d: Design, text: String): Pair<Design, String>? {
        val t = HomeText.norm(text)
        val types = DesignLib.mentions(t).filter { it !in setOf("frame", "chassis") }
        if (types.isEmpty()) return null
        val remove = Regex("\\b(?:hata|hatao|hata do|hata de|nikal|nikalo|remove|bina|delete|mat)\\b").containsMatchIn(t)
        val spec = specOf(d) ?: return null
        val n = Regex("\\b(\\d)\\b").find(t)?.groupValues?.get(1)?.toIntOrNull()
        var parts = spec.parts
        val done = ArrayList<String>()
        for (ty in types) {
            val lp = DesignLib.get(ty) ?: continue
            if (remove) { if (parts.any { it.type == ty }) { parts = parts.filter { it.type != ty }; done += "${lp.name.substringBefore(" (")} hata diya" } }
            else { val cur = parts.firstOrNull { it.type == ty }; val q = (n ?: ((cur?.qty ?: 0) + 1)).coerceIn(1, 6)
                parts = if (cur != null) parts.map { if (it.type == ty) it.copy(qty = q) else it } else parts + DSpecPart(ty, n ?: 1, ""); done += "${lp.name.substringBefore(" (")} ${if (cur != null) "ab $q" else "jod diya"}" }
        }
        if (done.isEmpty()) return d to "Ye part is design mein pehle se ${if (remove) "nahi" else "hai"}."
        if (!remove && parts.any { it.type in setOf("sg90", "mg996r", "pump", "relay", "fan") } && parts.none { it.type == "psu" || it.type == "battery" }) parts = parts + DSpecPart("psu", 1, "")
        var rules = spec.rules.filter { r -> parts.any { it.type == r.sensor } && parts.any { it.type == r.actuator } }
        if (!remove) { val s = parts.map { it.type }.firstOrNull { DesignLib.get(it)?.cat == "sensor" }
            types.filter { DesignLib.get(it)?.cat == "actuator" && it !in setOf("pump", "fan") && rules.none { r -> r.actuator == it } }.forEach { a -> if (s != null) rules = rules + DRule(s, if (s == "ultrasonic") "<" else ">", defaultThreshold(s), a, if (a.startsWith("sg") || a == "mg996r") 90 else 1, 0) } }
        val ns = spec.copy(parts = parts, rules = rules, source = if (spec.source == "template") "template+edit" else spec.source)
        if (ns.parts.none { DesignLib.get(it.type)!!.cat in setOf("sensor", "actuator", "drive", "display", "comm") }) return d to "Itna hatane ke baad design mein kuch kaam ka nahi bachega — nahi hataya."
        val nd = DesignBuild.build(ns).copy(mods = d.mods + done)
        val p = DesignCheck.power(nd).filter { it.level != "OK" }.maxByOrNull { it.pct }
        return nd to (done.joinToString(", ") + ". Wiring, code, parts aur 3D update." + (if (p != null) " Dhyan: ${p.rail.label} ${p.pct}% load." else ""))
    }

    /** The editable spec behind a design (templates get their equivalent so "isme buzzer jod" works on all 7). */
    fun specOf(d: Design): DSpec? {
        if (d.spec.isNotBlank()) return DSpec.parse(d.spec, d.title, "ai")?.let { s -> try { s.copy(source = JSONObject(d.spec).optString("source", s.source)) } catch (_: Exception) { s } }
        val board = d.board.takeIf { it == "UNO" } ?: "ESP32"
        fun s(body: String, vararg p: Pair<String, Int>, rules: List<DRule> = emptyList()) = DSpec(d.title, d.emoji, board, body, p.map { DSpecPart(it.first, it.second, "") }, rules, d.title, "template")
        return when (d.template) {
            "arm" -> s("arm", (if (d.parts.any { it.name.startsWith("MG996R") }) "mg996r" else "sg90") to d.parts.count { it.id.startsWith("servo_") }.coerceAtLeast(3), "psu" to 1)
            "car" -> s("car", "chassis" to 1, "motor" to 1, "l298n" to 1, "battery" to 1, *(if (d.parts.any { it.id == "us" }) arrayOf("ultrasonic" to 1) else emptyArray()))
            "line" -> s("car", "chassis" to 1, "motor" to 1, "l298n" to 1, "battery" to 1, "ir_line" to 2)
            "plant" -> s("pot", "soil" to 1, "relay" to 1, "pump" to 1, "psu" to 1, rules = listOf(DRule("soil", ">", 2500, "relay", 1, 0)))
            "home" -> s("plate", "relay" to 4, "psu" to 1, "box" to 1)
            "weather" -> s("tower", "dht22" to 1, "oled" to 1)
            else -> null   // drone: FC + Betaflight, not a library build
        }
    }
}
