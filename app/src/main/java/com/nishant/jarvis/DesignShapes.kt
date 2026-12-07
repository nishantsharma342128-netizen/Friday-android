package com.nishant.jarvis

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** v1.29: proper parametric 3D (mm, y up) for every body type + all 7 templates. Library parts get small real details (servo horn, sensor eyes, PIR dome). */
object DesignShapes {
    private const val PRINT = "#1FB6C9"; private const val PCB = "#0F766E"; private const val DARK = "#334155"; private const val SILVER = "#CBD5E1"; private const val WHITE = "#F8FAFC"
    private fun box(part: String, x: Double, y: Double, z: Double, w: Double, h: Double, d: Double, c: String, label: String = "", pr: Boolean = false, rx: Double = 0.0, ry: Double = 0.0, rz: Double = 0.0) =
        DSolid("box", part, x, y, z, w, h, d, c, printable = pr, label = label, rx = rx, ry = ry, rz = rz)
    private fun cyl(part: String, x: Double, y: Double, z: Double, dia: Double, h: Double, c: String, label: String = "", pr: Boolean = false, rx: Double = 0.0, ry: Double = 0.0, rz: Double = 0.0) =
        DSolid("cyl", part, x, y, z, dia, h, dia, c, printable = pr, label = label, rx = rx, ry = ry, rz = rz)
    private fun sph(part: String, x: Double, y: Double, z: Double, dia: Double, c: String, label: String = "") = DSolid("sph", part, x, y, z, dia, dia, dia, c, label = label)
    private fun cone(part: String, x: Double, y: Double, z: Double, dia: Double, h: Double, c: String, label: String = "", rx: Double = 0.0, rz: Double = 0.0) = DSolid("cone", part, x, y, z, dia, h, dia, c, label = label, rx = rx, rz = rz)

    /** A stand-alone instance of a library part (templates use it to place real-looking parts). */
    fun inst(type: String, id: String = type) = DesignBuild.Inst(id, type, 1, 1, DesignLib.get(type)!!, "")

    /** Exploded view: every solid moves away from the model's centre (and up), so the parts separate cleanly. */
    fun explode(list: List<DSolid>, k: Double = 0.55): List<DSolid> {
        if (list.isEmpty()) return list
        val cx = list.map { it.x }.average(); val cz = list.map { it.z }.average(); val y0 = list.minOf { it.y }
        return list.map { s -> if (s.ex != 0.0 || s.ey != 0.0 || s.ez != 0.0) s else {
            val dx = s.x - cx; val dz = s.z - cz; val l = sqrt(dx * dx + dz * dz).coerceAtLeast(1.0)
            s.copy(ex = dx / l * (25 + l * k), ey = 18 + (s.y - y0) * 0.45, ez = dz / l * (25 + l * k)) } }
    }

    /** One library part as solids at (x, y, z) = centre of its body; detail pieces share its part id. */
    fun part(i: DesignBuild.Inst, x: Double, y: Double, z: Double, face: Double = 0.0): List<DSolid> {
        val p = i.lib; val id = i.id; val lbl = p.name.substringBefore(" (").take(22) + (if (i.of > 1) " ${i.idx}" else "")
        val out = ArrayList<DSolid>()
        when (i.type) {
            "sg90", "mg996r" -> { out += box(id, x, y, z, p.w, p.h, p.d, p.color, lbl, ry = face); out += cyl(id, x + p.w * 0.22, y + p.h / 2 + 3, z, 7.0, 6.0, WHITE); out += box(id, x + p.w * 0.22, y + p.h / 2 + 7, z, 30.0, 2.0, 6.0, WHITE, ry = face) }
            "ultrasonic" -> { out += box(id, x, y, z, p.d, p.h, p.w, p.color, lbl, ry = face); out += cyl(id, x + p.d / 2 + 4, y, z - 13, 16.0, 10.0, SILVER, rz = 90.0); out += cyl(id, x + p.d / 2 + 4, y, z + 13, 16.0, 10.0, SILVER, rz = 90.0) }
            "pir" -> { out += box(id, x, y, z, 32.0, 10.0, 24.0, PCB, lbl); out += sph(id, x, y + 10, z, 23.0, WHITE) }
            "oled" -> { out += box(id, x, y, z, p.w, p.h, p.d, PCB, lbl); out += box(id, x, y + 2.5, z - 1, 24.0, 1.0, 14.0, "#0EA5E9") }
            "dht22" -> { out += box(id, x, y, z, p.w, p.h, p.d, WHITE, lbl); for (k in 0..2) out += box(id, x, y + 6 - k * 6, z + p.d / 2 + 0.5, 11.0, 2.0, 1.0, DARK) }
            "buzzer" -> { out += cyl(id, x, y, z, 12.0, 9.5, "#111827", lbl); out += cyl(id, x, y + 5, z, 3.0, 1.0, WHITE) }
            "led" -> { out += cyl(id, x, y, z, 5.0, 6.0, "#F43F5E", lbl); out += sph(id, x, y + 3, z, 5.0, "#FB7185") }
            "gas" -> { out += box(id, x, y - 4, z, 32.0, 2.0, 22.0, PCB, lbl); out += cyl(id, x, y + 4, z, 20.0, 14.0, "#9CA3AF") }
            "pump" -> { out += cyl(id, x, y, z, p.w, p.h, p.color, lbl); out += cyl(id, x, y + p.h / 2 + 6, z, 6.0, 12.0, "#94A3B8") }
            "fan" -> { out += box(id, x, y, z, 40.0, 10.0, 40.0, "#111827", lbl); out += cyl(id, x, y + 5.5, z, 34.0, 1.5, "#475569"); out += cyl(id, x, y + 6.5, z, 12.0, 2.0, DARK) }
            "relay" -> { out += box(id, x, y, z, p.w, 2.0, p.d, "#1D4ED8", lbl); out += box(id, x - 6, y + 8, z, 19.0, 15.0, 15.0, "#2563EB"); out += box(id, x + 17, y + 5, z, 10.0, 9.0, 15.0, "#0EA5E9") }
            "l298n" -> { out += box(id, x, y, z, 43.0, 2.0, 43.0, "#B91C1C", lbl); out += box(id, x, y + 13, z - 8, 23.0, 24.0, 6.0, "#111827") }
            "battery" -> { out += box(id, x, y, z, 77.0, 4.0, 40.0, "#111827", lbl); out += cyl(id, x, y + 10, z - 10, 18.0, 65.0, "#16A34A", rz = 90.0); out += cyl(id, x, y + 10, z + 10, 18.0, 65.0, "#16A34A", rz = 90.0) }
            "hc05" -> { out += box(id, x, y, z, p.w, p.h, p.d, p.color, lbl); out += box(id, x + 12, y + 2.5, z, 10.0, 1.0, 12.0, SILVER) }
            "mpu6050" -> { out += box(id, x, y, z, p.w, p.h, p.d, p.color, lbl); out += box(id, x, y + 2, z, 4.0, 1.0, 4.0, "#111827") }
            "pot" -> { out += box(id, x, y - 6, z, 16.0, 7.0, 16.0, "#1E3A8A", lbl); out += cyl(id, x, y + 4, z, 6.0, 14.0, SILVER); out += cyl(id, x, y + 10, z, 14.0, 8.0, DARK) }
            "button" -> { out += box(id, x, y, z, 12.0, 4.0, 12.0, "#111827", lbl); out += cyl(id, x, y + 4, z, 8.0, 4.0, "#DC2626") }
            "soil" -> { out += box(id, x, y, z, 22.0, 90.0, 3.0, "#111827", lbl) }
            "psu" -> { out += box(id, x, y, z, 48.0, 22.0, 28.0, "#374151", lbl); out += box(id, x - 8, y + 12, z, 8.0, 3.0, 8.0, "#F59E0B") }
            else -> out += if (p.shape == "cyl") cyl(id, x, y, z, p.w, p.h, p.color, lbl) else box(id, x, y, z, p.w, p.h, p.d, p.color, lbl, p.printable)
        }
        return out
    }
    fun board(boardName: String, x: Double, y: Double, z: Double, ry: Double = 0.0): List<DSolid> {
        val uno = boardName == "UNO"
        val w = if (uno) 69.0 else 52.0; val d = if (uno) 53.0 else 28.0
        return listOf(box("board", x, y, z, w, 2.0, d, PCB, if (uno) "Arduino Uno" else "ESP32", ry = ry), box("board", x - w / 2 + 6, y + 5, z, 12.0, 8.0, 10.0, SILVER, ry = ry),
            box("board", x + (if (uno) 5.0 else 4.0), y + 3, z, if (uno) 34.0 else 18.0, 3.0, if (uno) 8.0 else 16.0, "#111827", ry = ry))
    }

    private fun grid(items: List<DesignBuild.Inst>, x0: Double, y: Double, z0: Double, cols: Int = 3, step: Double = 55.0): List<DSolid> =
        items.flatMapIndexed { k, i -> part(i, x0 + (k % cols) * step, y + i.lib.h / 2, z0 + (k / cols) * step * 0.8) }

    // ------------------------------------------------------------------ bodies
    fun car(boardName: String, extra: List<DesignBuild.Inst>, lineSensors: Int = 0): List<DSolid> {
        val o = ArrayList<DSolid>()
        o += box("chassis", 0.0, 34.0, 0.0, 160.0, 4.0, 110.0, PRINT, "Chassis plate", true)
        o += box("chassis", 0.0, 64.0, 0.0, 130.0, 3.0, 90.0, PRINT, "Top deck", true)
        for (sx in listOf(-55.0, 55.0)) for (sz in listOf(-38.0, 38.0)) o += cyl("chassis", sx, 49.0, sz, 4.0, 28.0, SILVER)
        for (side in listOf(1.0, -1.0)) {
            o += box("motor", -30.0, 22.0, 34.0 * side, 64.0, 20.0, 19.0, "#F2C94C", if (side > 0) "Motor L" else "Motor R")
            o += cyl("motor", -30.0, 33.0, 62.0 * side, 66.0, 26.0, "#111827", if (side > 0) "Wheel L" else "Wheel R", rx = 90.0)
            o += cyl("motor", -30.0, 33.0, 62.0 * side, 36.0, 27.0, "#F59E0B", rx = 90.0)
        }
        o += sph("chassis", 62.0, 12.0, 0.0, 20.0, DARK, "Caster")
        o += box("bat", -25.0, 27.0, 0.0, 77.0, 14.0, 40.0, "#111827", "2×18650")
        o += cyl("bat", -25.0, 27.0, -10.0, 18.0, 65.0, "#16A34A", rz = 90.0); o += cyl("bat", -25.0, 27.0, 10.0, 18.0, 65.0, "#16A34A", rz = 90.0)
        o += box("drv", 30.0, 37.0, 0.0, 43.0, 2.0, 43.0, "#B91C1C", "L298N"); o += box("drv", 30.0, 50.0, -8.0, 23.0, 24.0, 6.0, "#111827")
        o += board(boardName, -20.0, 67.0, -10.0)
        repeat(lineSensors) { k -> o += box("ir_line${if (lineSensors > 1) "_${k + 1}" else ""}", 76.0, 14.0, if (k == 0) 14.0 else -14.0, 12.0, 4.0, 30.0, "#111827", "IR line ${if (k == 0) "L" else "R"}") }
        var topK = 0
        for (i in extra) when (i.type) {
            "ultrasonic" -> { val servoUnder = extra.any { it.type == "sg90" || it.type == "mg996r" }
                o += part(i, 74.0, if (servoUnder) 92.0 else 78.0, 0.0) }
            "sg90", "mg996r" -> o += part(i, 70.0, 74.0, 0.0)
            "ir_obstacle" -> o += part(i, 80.0, 40.0, if (topK++ % 2 == 0) 30.0 else -30.0)
            "led" -> o += part(i, 82.0, 40.0, if (i.idx % 2 == 1) 42.0 else -42.0)
            "ir_line" -> {}
            else -> { o += part(i, 35.0 - (topK % 2) * 30, 72.0 + i.lib.h / 2, 28.0 + (topK / 2) * 12); topK++ }
        }
        return explode(o)
    }

    fun hand(boardName: String, servos: List<DesignBuild.Inst>, rest: List<DesignBuild.Inst>): List<DSolid> {
        val o = ArrayList<DSolid>()
        o += box("frame", -110.0, 30.0, 0.0, 170.0, 50.0, 80.0, PRINT, "Forearm (servo box)", true)
        o += box("frame", 10.0, 30.0, 0.0, 70.0, 22.0, 86.0, PRINT, "Palm", true)
        o += cyl("frame", -22.0, 30.0, 0.0, 30.0, 70.0, PRINT, "Wrist", true, rx = 90.0)
        val fz = listOf(-30.0, -10.0, 10.0, 30.0)
        val lens = listOf(listOf(26.0, 20.0, 16.0), listOf(30.0, 24.0, 18.0), listOf(28.0, 22.0, 17.0), listOf(22.0, 17.0, 14.0))
        for ((k, z) in fz.withIndex()) { var x = 45.0
            lens[k].forEachIndexed { s, l -> o += box("frame", x + l / 2, 30.0, z, l, 14.0 - s * 1.5, 15.0 - s * 1.5, if (s % 2 == 0) PRINT else "#22D3EE", if (s == 0) listOf("Index", "Middle", "Ring", "Little")[k] + " finger" else "", true); x += l + 3 }
            o += cyl("frame", x - 2, 30.0, z, 4.0, 14.0, WHITE, rx = 90.0) }
        o += box("frame", 18.0, 30.0, 52.0, 24.0, 14.0, 16.0, PRINT, "Thumb", true, ry = -35.0); o += box("frame", 34.0, 30.0, 66.0, 22.0, 12.0, 14.0, "#22D3EE", "", true, ry = -35.0)
        servos.forEachIndexed { k, s -> o += part(s, -170.0 + k * 30.0, 30.0, 0.0, 90.0) }
        for (z in fz) o += box("frame", -60.0, 44.0, z * 0.6, 180.0, 0.8, 0.8, "#E5E7EB")   // tendons
        o += board(boardName, -110.0, 2.0, 70.0)
        rest.filter { it.type !in setOf("frame") }.forEachIndexed { k, i -> o += part(i, -160.0 + k * 50.0, i.lib.h / 2 + 1, -75.0) }
        return explode(o, 0.35)
    }

    fun bin(boardName: String, inst: List<DesignBuild.Inst>, title: String): List<DSolid> {
        val o = ArrayList<DSolid>()
        val feeder = title.contains("feeder", true)
        val dia = if (feeder) 90.0 else 180.0; val h = if (feeder) 120.0 else 240.0
        o += cyl("box", 0.0, h / 2, 0.0, dia, h, if (feeder) "#93C5FD" else "#64748B", if (feeder) "Food container" else "Dustbin", true)
        o += cyl("box", 0.0, h + 5, 0.0, dia + 6, 6.0, PRINT, "Lid (dhakkan)", true)
        o += box("box", -dia / 2 - 6, h + 4, 0.0, 10.0, 10.0, 40.0, SILVER, "Hinge")
        var k = 0
        for (i in inst) when (i.type) {
            "sg90", "mg996r" -> o += part(i, -dia / 2 - 14, h - 14, 0.0)
            "ultrasonic" -> o += part(i, dia / 2 + 10, h - 40, 0.0)
            "psu", "frame", "box" -> {}
            else -> { o += part(i, -dia / 2 - 10 - (k % 2) * 30, 20.0 + (k / 2) * 30, 60.0); k++ }
        }
        o += board(boardName, -dia / 2 - 45, 6.0, -30.0)
        inst.firstOrNull { it.type == "psu" }?.let { o += part(it, -dia / 2 - 45, 14.0, 30.0) }
        return explode(o, 0.4)
    }

    fun lamp(boardName: String, inst: List<DesignBuild.Inst>): List<DSolid> {
        val o = ArrayList<DSolid>()
        o += box("box", 0.0, 25.0, 0.0, 140.0, 50.0, 100.0, PRINT, "Base (dibba)", true)
        o += cyl("frame", -40.0, 140.0, 0.0, 12.0, 180.0, SILVER, "Pole")
        o += box("frame", 10.0, 232.0, 0.0, 110.0, 10.0, 12.0, SILVER, "Arm", rz = -12.0)
        o += cone("frame", 66.0, 205.0, 0.0, 80.0, 50.0, "#FCD34D", "Lamp shade")
        o += sph("frame", 66.0, 192.0, 0.0, 30.0, "#FEF3C7", "Bulb (LED)")
        var k = 0
        for (i in inst) when (i.type) {
            "ldr" -> o += part(i, 66.0, 236.0, 0.0)
            "pir" -> o += part(i, 72.0, 30.0, 0.0)
            "frame", "box" -> {}
            else -> { o += part(i, -30.0 + (k % 3) * 35, 55.0 + i.lib.h / 2, -20.0 + (k / 3) * 30); k++ }
        }
        o += board(boardName, 10.0, 52.0, 25.0)
        return explode(o, 0.3)
    }

    fun pot(boardName: String, inst: List<DesignBuild.Inst>): List<DSolid> {
        val o = ArrayList<DSolid>()
        o += cyl("frame", 0.0, 55.0, 0.0, 130.0, 110.0, "#B45309", "Gamla (pot)")
        o += cyl("frame", 0.0, 108.0, 0.0, 120.0, 6.0, "#3F2A14", "Mitti")
        o += cyl("frame", 0.0, 150.0, 0.0, 8.0, 80.0, "#15803D", "Paudha")
        o += sph("frame", 0.0, 200.0, 0.0, 70.0, "#22C55E"); o += sph("frame", -25.0, 180.0, 18.0, 45.0, "#16A34A"); o += sph("frame", 24.0, 186.0, -16.0, 40.0, "#4ADE80")
        o += DSolid("cyl", "frame", 170.0, 70.0, 0.0, 80.0, 140.0, 80.0, "#93C5FD", label = "Paani ki bottle")
        o += box("frame", 85.0, 150.0, 0.0, 170.0, 5.0, 5.0, "#E2E8F0", "Pipe")
        for (i in inst) when (i.type) {
            "soil" -> o += part(i, 30.0, 120.0, 20.0)
            "pump" -> o += part(i, 170.0, 30.0, 0.0)
            "relay" -> o += part(i, -40.0, 12.0, -110.0)
            "psu" -> o += part(i, 40.0, 12.0, -110.0)
            "frame", "box" -> {}
            else -> o += part(i, -120.0, 20.0, 0.0)
        }
        o += box("box", 0.0, 22.0, -110.0, 150.0, 44.0, 70.0, PRINT, "Electronics dibba", true)
        o += board(boardName, 0.0, 48.0, -110.0)
        return explode(o, 0.3)
    }

    fun tower(boardName: String, inst: List<DesignBuild.Inst>, radar: Boolean): List<DSolid> {
        val o = ArrayList<DSolid>()
        o += box("box", 0.0, 20.0, 0.0, 120.0, 40.0, 90.0, PRINT, "Base dibba", true)
        if (radar) {
            o += box("frame", 0.0, 46.0, 0.0, 50.0, 12.0, 40.0, PRINT, "Servo stand", true)
            for (i in inst) when (i.type) { "sg90", "mg996r" -> o += part(i, 0.0, 62.0, 0.0); "ultrasonic" -> o += part(i, 4.0, 88.0, 0.0); else -> {} }
            inst.filter { it.type !in setOf("sg90", "mg996r", "ultrasonic", "frame", "box") }.forEachIndexed { k, i -> o += part(i, -40.0 + k * 30, 45.0, 32.0) }
            o += board(boardName, 30.0, 42.0, -25.0)
            return explode(o, 0.3)
        }
        o += cyl("frame", 0.0, 120.0, 0.0, 14.0, 160.0, SILVER, "Pole")
        for (k in 0..4) o += cyl("frame", 0.0, 205.0 + k * 9, 0.0, 70.0 - k * 4, 4.0, WHITE, if (k == 0) "Radiation shield (sensor cover)" else "", true)
        var k = 0
        for (i in inst) when (i.type) {
            "dht22", "rain", "ldr" -> { o += part(i, if (i.type == "dht22") 0.0 else 40.0 + k * 25.0, if (i.type == "dht22") 222.0 else 260.0, 0.0); if (i.type != "dht22") k++ }
            "oled" -> o += part(i, 0.0, 42.0, 46.0)
            "frame", "box" -> {}
            else -> { o += part(i, -40.0 + k * 30.0, 45.0 + i.lib.h / 2, -25.0); k++ }
        }
        o += board(boardName, 25.0, 42.0, 10.0)
        return explode(o, 0.3)
    }

    fun plate(boardName: String, inst: List<DesignBuild.Inst>, enclosure: Boolean): List<DSolid> {
        val o = ArrayList<DSolid>()
        val items = inst.filter { it.type !in setOf("box", "frame", "chassis") }
        val rows = (items.size + 2) / 3
        val w = 190.0; val d = 60.0 + rows * 46.0
        o += box("frame", 0.0, 2.0, 0.0, w, 4.0, d, PRINT, "Base plate", true)
        o += box("frame", -60.0, 9.0, -d / 2 + 30, 82.0, 10.0, 55.0, WHITE, "Breadboard")
        o += board(boardName, -60.0, 16.0, -d / 2 + 30)
        o += grid(items, -10.0, 5.0, -d / 2 + 30, 3, 55.0).map { it.copy(x = it.x + 10) }
        if (enclosure) o += DSolid("box", "box", 0.0, 32.0, 0.0, w + 10, 60.0, d + 10, "#93C5FD", label = "Enclosure (cover)", printable = true)
        return explode(o, 0.45)
    }

    fun drone(): List<DSolid> {
        val o = ArrayList<DSolid>()
        o += box("frame", 0.0, 20.0, 0.0, 70.0, 4.0, 70.0, "#111827", "Carbon frame (centre)", true)
        for (k in 0..3) { val a = Math.toRadians(45.0 + 90.0 * k); val x = cos(a) * 110; val z = sin(a) * 110
            o += box("frame", x / 2, 20.0, z / 2, 160.0, 5.0, 16.0, "#1F2937", if (k == 0) "Arms ×4" else "", true, ry = -(45.0 + 90.0 * k))
            o += cyl("motors", x, 32.0, z, 28.0, 18.0, "#64748B", if (k == 0) "2207 motor ×4" else "")
            o += box("props", x, 44.0, z, 127.0, 2.0, 12.0, if (k % 2 == 0) "#F97316" else "#FB923C", if (k == 0) "5\" props" else "", ry = 30.0 + 40 * k)
            o += cyl("props", x, 45.0, z, 10.0, 6.0, SILVER) }
        o += box("esc", 0.0, 28.0, 0.0, 36.0, 6.0, 36.0, "#B91C1C", "4-in-1 ESC"); o += box("board", 0.0, 37.0, 0.0, 36.0, 4.0, 36.0, PCB, "F405 FC")
        o += box("rx", -10.0, 44.0, 0.0, 12.0, 3.0, 18.0, "#1E40AF", "ELRS RX"); o += box("lipo", 0.0, 58.0, 0.0, 72.0, 30.0, 36.0, "#FACC15", "4S LiPo")
        o += box("frame", 0.0, 13.0, 0.0, 22.0, 8.0, 16.0, "#111827", "Camera", rx = -20.0)
        return explode(o, 0.35)
    }

    fun home(boardName: String): List<DSolid> {
        val o = ArrayList<DSolid>()
        o += box("box", 0.0, 35.0, 0.0, 160.0, 70.0, 100.0, "#93C5FD", "ABS project box", true)
        o += box("relay4", 10.0, 12.0, 10.0, 75.0, 2.0, 55.0, "#1D4ED8", "4-channel relay")
        for (k in 0..3) { o += box("relay4", -16.0 + k * 18, 22.0, 15.0, 15.0, 16.0, 19.0, "#2563EB"); o += box("relay4", -16.0 + k * 18, 16.0, -12.0, 15.0, 9.0, 10.0, "#0EA5E9") }
        o += board(boardName, -40.0, 10.0, -30.0)
        o += box("psu", 55.0, 22.0, -30.0, 48.0, 22.0, 28.0, "#374151", "5V 2A adapter")
        for (k in 0..3) { o += box("box", -60.0 + k * 40, 90.0, 60.0, 24.0, 40.0, 6.0, WHITE, if (k == 0) "Switch board ke switch" else ""); o += box("box", -60.0 + k * 40, 96.0, 64.0, 12.0, 14.0, 4.0, "#E2E8F0") }
        o += sph("box", 110.0, 150.0, 40.0, 50.0, "#FEF08A", "Bulb (230V — electrician)"); o += cyl("box", 110.0, 118.0, 40.0, 24.0, 20.0, SILVER)
        return explode(o, 0.4)
    }

    // ------------------------------------------------------------------ spec → solids
    fun forSpec(s: DSpec, inst: List<DesignBuild.Inst>): List<DSolid> {
        val servos = inst.filter { it.type == "sg90" || it.type == "mg996r" }
        return when (s.body) {
            "car" -> car(s.board, inst.filter { it.type !in setOf("chassis", "motor", "l298n", "battery", "box", "frame") }, inst.count { it.type == "ir_line" }).let { base ->
                if (inst.count { it.type == "ir_line" } > 0) base else base }
            "hand" -> hand(s.board, servos, inst.filter { it.type !in setOf("sg90", "mg996r") })
            "arm" -> explode(DesignModel.arm(listOf("base", "shoulder", "elbow", "gripper", "wrist", "wrist2").take(servos.size.coerceIn(3, 6)), s.board, servos.any { it.type == "mg996r" }))
                .let { a -> a + inst.filter { it.type !in setOf("sg90", "mg996r", "frame", "psu") }.flatMapIndexed { k, i -> part(i, -150.0 + k * 40, i.lib.h / 2, 60.0) } }
            "bin" -> bin(s.board, inst, s.title)
            "lamp" -> lamp(s.board, inst)
            "pot" -> pot(s.board, inst)
            "tower" -> tower(s.board, inst, servos.isNotEmpty() && inst.any { it.type == "ultrasonic" })
            "drone" -> drone()
            else -> plate(s.board, inst, inst.any { it.type == "box" })
        }
    }
}
