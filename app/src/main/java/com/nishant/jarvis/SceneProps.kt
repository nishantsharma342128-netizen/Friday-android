package com.nishant.jarvis

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * v1.15 3D Scene Studio: extra low-poly props for scenes (cm, y up, standing on y = 0, front faces +z), built with the same
 * Templates3D builder DSL and the same jarvis-spec-2 format, so the existing procgen3d.js draws them. Kept cheap for budget GPUs:
 * few parts, repeat grids instead of copies.
 */
object SceneProps {
    val NAMES = listOf("desk", "lamp", "floor_lamp", "plant", "big_plant", "bed", "sofa", "rug", "bookshelf", "window", "poster",
        "mountain", "rock", "bush", "palm", "umbrella", "bench", "streetlamp", "cube", "sphere", "cone", "cylinder", "torus", "pyramid",
        "planet", "moon", "sun", "asteroid", "text", "logo", "speaker", "clock")

    fun build(name: String, color: String? = null, text: String? = null): Spec3D.Spec? {
        val s = when (name.lowercase().trim()) {
            "desk" -> desk(color)
            "lamp", "desk_lamp" -> lamp(color, false)
            "floor_lamp" -> lamp(color, true)
            "plant" -> plant(color, 1.0)
            "big_plant" -> plant(color, 3.2)
            "bed" -> bed(color)
            "sofa" -> sofa(color)
            "rug" -> rug(color)
            "bookshelf" -> bookshelf(color)
            "window" -> window(color)
            "poster" -> poster(color)
            "mountain" -> mountain(color)
            "rock" -> rock(color)
            "bush" -> bush(color)
            "palm" -> palm()
            "umbrella" -> umbrella(color)
            "bench" -> bench(color)
            "streetlamp" -> streetlamp()
            "cube", "box" -> prim("cube", color)
            "sphere", "ball" -> prim("sphere", color)
            "cone" -> prim("cone", color)
            "cylinder" -> prim("cylinder", color)
            "torus", "ring" -> prim("torus", color)
            "pyramid" -> pyramid(color)
            "planet" -> planet(color)
            "moon" -> moon()
            "sun" -> sun()
            "asteroid" -> rock(color ?: "#9a8f84").also { it.name = "asteroid" }
            "text" -> text3d(text ?: "Friday", color ?: "#22e5ff")
            "logo" -> logo(text ?: "Friday", color ?: "#22e5ff")
            "speaker" -> speaker(color)
            "clock" -> clock(color)
            else -> return null
        }
        groundCentre(s)
        return s
    }

    /** Lowest point on y = 0, centred on x/z (no part snapping: letters of a text must stay apart). */
    fun groundCentre(s: Spec3D.Spec) {
        if (s.parts.isEmpty()) return
        if (!s.mats.containsKey("default")) s.mats["default"] = Spec3D.Mat("default")
        val b = Spec3D.bounds(s); val dx = -(b[0] + b[3]) / 2; val dz = -(b[2] + b[5]) / 2; val dy = -b[1]
        s.parts.forEach { it.pos[0] += dx; it.pos[1] += dy; it.pos[2] += dz }
    }

    private fun B(n: String, c: String) = Templates3D.B(n, "scene_$c")

    fun desk(color: String?) = B("desk", "desk").apply {
        mat("wood", color ?: "#6b4a32", 0.55, cc = 0.2); mat("leg", "#1d1f23", 0.4, 0.7)
        box("top", "wood", 130.0, 4.0, 65.0, 0.0, 74.0, 0.0, cr = 0.8, label = "Desk top")
        for ((x, z, n) in listOf(Triple(60.0, 28.0, "front_L"), Triple(-60.0, 28.0, "front_R"), Triple(60.0, -28.0, "back_L"), Triple(-60.0, -28.0, "back_R")))
            box("leg_$n", "leg", 4.0, 72.0, 4.0, x, 36.0, z, "top", label = "Leg")
        box("drawer", "wood", 40.0, 14.0, 55.0, 42.0, 64.0, 0.0, "top", cr = 0.6, label = "Drawer")
    }.s

    fun lamp(color: String?, floor: Boolean) = if (floor) floorLamp(color) else B("desk lamp", "lamp").apply {
        mat("body", color ?: "#2a2d33", 0.35, 0.6); mat("bulb", "#fff3c4", 0.3, emissive = "#ffd27a", ei = 2.2)
        cyl("base", "body", 6.5, 7.5, 1.6, 0.0, 0.8, 0.0, label = "Base")
        val h1 = 24.0; val ang = 15.0; val a = Math.toRadians(ang)
        cyl("arm", "body", 0.7, 0.7, h1, -sin(a) * h1 / 2, 1.6 + cos(a) * h1 / 2, 0.0, "base", rz = ang, label = "Arm")
        val topX = -sin(a) * h1; val topY = 1.6 + cos(a) * h1
        val h2 = 15.0; val b2 = Math.toRadians(-62.0)
        cyl("arm2", "body", 0.6, 0.6, h2, topX - sin(b2) * h2 / 2, topY + cos(b2) * h2 / 2, 0.0, "arm", rz = -62.0, label = "Upper arm")
        val hx = topX - sin(b2) * h2; val hy = topY + cos(b2) * h2
        cone("shade", "body", 6.0, 8.0, hx, hy - 3.0, 0.0, "arm2", label = "Shade")
        sph("bulb", "bulb", 2.4, hx, hy - 6.6, 0.0, "shade", label = "Bulb")
    }.s

    fun floorLamp(color: String?) = B("floor lamp", "lamp").apply {
        mat("body", color ?: "#1f2226", 0.35, 0.6); mat("shade", "#f1e3c2", 0.7, emissive = "#ffcf7a", ei = 0.9); mat("bulb", "#fff3c4", 0.3, emissive = "#ffd27a", ei = 2.0)
        cyl("base", "body", 16.0, 18.0, 3.0, 0.0, 1.5, 0.0, label = "Base")
        cyl("pole", "body", 1.4, 1.4, 145.0, 0.0, 75.5, 0.0, "base", label = "Pole")
        cyl("shade", "shade", 16.0, 24.0, 30.0, 0.0, 160.0, 0.0, "pole", label = "Shade")
        sph("bulb", "bulb", 4.0, 0.0, 150.0, 0.0, "shade", label = "Bulb")
    }.s

    fun plant(potColor: String?, k: Double) = B(if (k > 2) "big plant" else "plant", "plant").apply {
        mat("pot", potColor ?: "#c8643c", 0.7); mat("soil", "#3a2a1c", 0.95); mat("leaf", "#2f8f46", 0.7); mat("leaf2", "#46a85a", 0.7)
        lathe("pot", "pot", listOf(0.0 to 0.0, 5.0 * k to 0.0, 6.5 * k to 11.0 * k, 7.0 * k to 12.0 * k, 0.0 to 12.0 * k), 0.0, 6.0 * k, 0.0, label = "Pot")
        cyl("soil", "soil", 6.3 * k, 6.3 * k, 0.6 * k, 0.0, 11.6 * k, 0.0, "pot", label = "Soil")
        sph("leaves", "leaf", 8.5 * k, 0.0, 20.0 * k, 0.0, "soil", sy = 1.15, label = "Leaves")
        sph("leaves_2", "leaf2", 6.0 * k, 4.5 * k, 25.0 * k, 2.0 * k, "leaves", label = "Leaves top")
        sph("leaves_3", "leaf2", 5.5 * k, -4.5 * k, 23.0 * k, -2.0 * k, "leaves", label = "Leaves side")
    }.s

    fun bed(color: String?) = B("bed", "bed").apply {
        mat("frame", "#5a3d2b", 0.6); mat("mattress", "#eeeeea", 0.8); mat("sheet", color ?: "#3a4f8f", 0.85); mat("pillow", "#f7f5ef", 0.9)
        box("frame", "frame", 165.0, 28.0, 210.0, 0.0, 14.0, 0.0, cr = 2.0, label = "Bed frame")
        box("mattress", "mattress", 155.0, 20.0, 200.0, 0.0, 38.0, 2.0, "frame", cr = 4.0, label = "Mattress")
        box("blanket", "sheet", 157.0, 4.0, 130.0, 0.0, 49.0, 37.0, "mattress", cr = 1.5, label = "Blanket")
        box("headboard", "frame", 165.0, 70.0, 8.0, 0.0, 63.0, -101.0, "frame", cr = 2.0, label = "Headboard")
        pair { sd, sfx -> box("pillow$sfx", "pillow", 60.0, 12.0, 38.0, sd * 36.0, 53.0, -72.0, "mattress", cr = 5.0, label = "Pillow") }
    }.s

    fun sofa(color: String?) = B("sofa", "sofa").apply {
        mat("fabric", color ?: "#3c4a5c", 0.9); mat("leg", "#222222", 0.5)
        box("base", "fabric", 200.0, 30.0, 88.0, 0.0, 25.0, 0.0, cr = 4.0, label = "Base")
        box("seat", "fabric", 168.0, 14.0, 70.0, 0.0, 47.0, 6.0, "base", cr = 5.0, label = "Seat cushion")
        box("back", "fabric", 200.0, 50.0, 20.0, 0.0, 60.0, -34.0, "base", cr = 5.0, label = "Back")
        pair { sd, sfx -> box("arm$sfx", "fabric", 18.0, 30.0, 88.0, sd * 91.0, 50.0, 0.0, "base", cr = 5.0, label = "Arm rest") }
        val legs = box("legs", "leg", 4.0, 10.0, 4.0, -90.0, 5.0, -36.0, "base", label = "Legs"); grid(legs, 2, 1, 2, 180.0, 0.0, 72.0)
    }.s

    fun rug(color: String?) = B("rug", "rug").apply { mat("rug", color ?: "#7a3b4a", 0.95); box("rug", "rug", 200.0, 1.0, 140.0, 0.0, 0.5, 0.0, cr = 0.4, label = "Rug") }.s

    fun bookshelf(color: String?) = B("bookshelf", "bookshelf").apply {
        mat("wood", color ?: "#8a5d3b", 0.6); mat("b1", "#b23a48", 0.7); mat("b2", "#2f6db5", 0.7); mat("b3", "#e0b13a", 0.7)
        box("back", "wood", 90.0, 180.0, 2.0, 0.0, 90.0, -14.0, label = "Back panel")
        pair { sd, sfx -> box("side$sfx", "wood", 3.0, 180.0, 30.0, sd * 43.5, 90.0, 0.0, "back", label = "Side") }
        val sh = box("shelves", "wood", 84.0, 2.5, 28.0, 0.0, 1.25, 0.0, "back", label = "Shelves"); grid(sh, 1, 5, 1, 0.0, 44.4, 0.0)
        val r1 = box("books_1", "b1", 3.0, 26.0, 20.0, -38.0, 15.5, 2.0, "shelves", label = "Books"); grid(r1, 9, 1, 1, 4.2, 0.0, 0.0)
        val r2 = box("books_2", "b2", 3.0, 24.0, 20.0, -36.0, 59.0, 2.0, "shelves", label = "Books"); grid(r2, 11, 1, 1, 4.0, 0.0, 0.0)
        val r3 = box("books_3", "b3", 3.5, 28.0, 20.0, 2.0, 105.0, 2.0, "shelves", label = "Books"); grid(r3, 8, 1, 1, 4.4, 0.0, 0.0)
    }.s

    fun window(color: String?) = B("window", "window").apply {
        mat("frame", "#e8e4dc", 0.6); mat("glass", color ?: "#1b2f5a", 0.1, emissive = color ?: "#2a4f8f", ei = 0.9)
        box("glass", "glass", 110.0, 120.0, 2.0, 0.0, 60.0, 0.0, label = "Window glass")
        pair { sd, sfx -> box("frame_v$sfx", "frame", 6.0, 126.0, 6.0, sd * 58.0, 60.0, 0.0, "glass", label = "Frame") }
        pair { sd, sfx -> box("frame_h$sfx", "frame", 122.0, 6.0, 6.0, 0.0, if (sd > 0) 123.0 else -3.0, 0.0, "glass", label = "Frame") }
        box("mullion", "frame", 4.0, 120.0, 4.0, 0.0, 60.0, 0.0, "glass", label = "Mullion")
    }.s

    fun poster(color: String?) = B("poster", "poster").apply {
        mat("frame", "#15171b", 0.4); mat("art", color ?: "#ff4da6", 0.6, emissive = color ?: "#ff4da6", ei = 0.35)
        box("frame", "frame", 64.0, 88.0, 3.0, 0.0, 44.0, 0.0, label = "Frame"); box("art", "art", 56.0, 80.0, 1.0, 0.0, 44.0, 1.6, "frame", label = "Poster art")
    }.s

    fun mountain(color: String?) = B("mountain", "mountain").apply {
        mat("rock", color ?: "#5d6a73", 0.95); mat("snow", "#f4f7fa", 0.7); mat("rock2", "#4c5860", 0.95)
        cone("peak", "rock", 650.0, 900.0, 0.0, 450.0, 0.0, label = "Peak")
        cone("snow", "snow", 190.0, 262.0, 0.0, 769.0, 0.0, "peak", label = "Snow cap")
        cone("ridge_L", "rock2", 420.0, 560.0, 480.0, 280.0, 80.0, "peak", label = "Ridge left")
        cone("ridge_R", "rock2", 380.0, 480.0, -470.0, 240.0, -60.0, "peak", label = "Ridge right")
    }.s

    fun rock(color: String?) = B("rock", "rock").apply {
        mat("rock", color ?: "#7d7a74", 0.95)
        sph("rock", "rock", 30.0, 0.0, 18.0, 0.0, sx = 1.3, sy = 0.62, sz = 1.0, label = "Rock")
        sph("rock_2", "rock", 16.0, 30.0, 10.0, 12.0, "rock", sy = 0.7, label = "Small rock")
    }.s

    fun bush(color: String?) = B("bush", "bush").apply {
        mat("leaf", color ?: "#3e8a3a", 0.85); mat("leaf2", "#4f9e44", 0.85)
        sph("bush", "leaf", 45.0, 0.0, 38.0, 0.0, sy = 0.85, label = "Bush")
        sph("bush_2", "leaf2", 32.0, 40.0, 28.0, 10.0, "bush", label = "Bush side")
        sph("bush_3", "leaf2", 30.0, -38.0, 26.0, -8.0, "bush", label = "Bush side")
    }.s

    fun palm() = B("palm tree", "palm").apply {
        mat("bark", "#8a6a45", 0.9); mat("frond", "#2f8a3e", 0.75); mat("coco", "#5a3b1e", 0.8)
        val pts = listOf(doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(20.0, 150.0, 0.0), doubleArrayOf(60.0, 300.0, 0.0), doubleArrayOf(110.0, 420.0, 0.0))
        val tr = box("trunk", "bark", 1.0, 1.0, 1.0, 55.0, 210.0, 0.0, label = "Trunk"); tr.shape = "tube"; tr.d.clear(); tr.d["r"] = 13.0; tr.pts = pts.toMutableList()
        for (k in 0 until 6) { val a = k * 60.0; val ra = Math.toRadians(a)
            box("frond_${k + 1}", "frond", 150.0, 3.0, 34.0, 110.0 + cos(ra) * 70.0, 410.0, -sin(ra) * 70.0, "trunk", ry = a, rz = -22.0, cr = 1.0, label = "Leaf ${k + 1}") }
        val c = sph("coconuts", "coco", 9.0, 104.0, 408.0, 10.0, "trunk", label = "Coconuts"); grid(c, 2, 1, 1, 14.0, 0.0, 0.0)
    }.s

    fun umbrella(color: String?) = B("beach umbrella", "umbrella").apply {
        mat("pole", "#e9e4da", 0.5); mat("cloth", color ?: "#ff5a4f", 0.7)
        cyl("pole", "pole", 2.0, 2.0, 220.0, 0.0, 110.0, 0.0, label = "Pole")
        cone("canopy", "cloth", 130.0, 45.0, 0.0, 222.0, 0.0, "pole", label = "Canopy")
    }.s

    fun bench(color: String?) = B("bench", "bench").apply {
        mat("wood", color ?: "#9a6b3f", 0.7); mat("iron", "#25282c", 0.4, 0.8)
        val sl = box("seat", "wood", 150.0, 3.0, 9.0, 0.0, 44.0, -15.0, cr = 0.5, label = "Seat slats"); grid(sl, 1, 1, 4, 0.0, 0.0, 10.0)
        val bk = box("back", "wood", 150.0, 9.0, 3.0, 0.0, 60.0, -24.0, "seat", cr = 0.5, label = "Back slats"); grid(bk, 1, 3, 1, 0.0, 11.0, 0.0)
        pair { sd, sfx -> box("frame$sfx", "iron", 5.0, 44.0, 44.0, sd * 68.0, 22.0, 0.0, "seat", label = "Frame") }
    }.s

    fun streetlamp() = B("street lamp", "streetlamp").apply {
        mat("iron", "#2a2e33", 0.4, 0.8); mat("light", "#fff4d0", 0.3, emissive = "#ffdc8a", ei = 2.4)
        cyl("pole", "iron", 5.0, 7.0, 380.0, 0.0, 190.0, 0.0, label = "Pole")
        box("arm", "iron", 70.0, 5.0, 5.0, 33.0, 378.0, 0.0, "pole", label = "Arm")
        cone("head", "iron", 22.0, 20.0, 64.0, 372.0, 0.0, "arm", label = "Lamp head")
        sph("light", "light", 9.0, 64.0, 360.0, 0.0, "head", label = "Light")
    }.s

    fun prim(kind: String, color: String?) = B(kind, kind).apply {
        mat("m", color ?: "#22a6f2", 0.35, 0.2, cc = 0.5)
        when (kind) {
            "cube" -> box("cube", "m", 50.0, 50.0, 50.0, 0.0, 25.0, 0.0, cr = 2.0, label = "Cube")
            "sphere" -> sph("sphere", "m", 28.0, 0.0, 28.0, 0.0, label = "Sphere")
            "cone" -> cone("cone", "m", 25.0, 55.0, 0.0, 27.5, 0.0, label = "Cone")
            "cylinder" -> cyl("cylinder", "m", 22.0, 22.0, 55.0, 0.0, 27.5, 0.0, label = "Cylinder")
            else -> tor("torus", "m", 26.0, 8.0, 0.0, 34.0, 0.0, label = "Ring")
        }
    }.s

    fun pyramid(color: String?) = B("pyramid", "pyramid").apply {
        mat("m", color ?: "#d9b26a", 0.6)
        val p = cone("pyramid", "m", 50.0, 60.0, 0.0, 30.0, 0.0, label = "Pyramid"); p.d["seg"] = 4.0
    }.s

    fun planet(color: String?) = B("planet", "planet").apply {
        mat("planet", color ?: "#d98a4a", 0.8); mat("ring", "#e8d3a8", 0.6, opacity = 0.75)
        sph("planet", "planet", 80.0, 0.0, 80.0, 0.0, label = "Planet")
        tor("ring", "ring", 125.0, 9.0, 0.0, 80.0, 0.0, "planet", rx = 72.0, label = "Ring")
    }.s

    fun moon() = B("moon", "moon").apply { mat("moon", "#e6e6dc", 0.9, emissive = "#bfc6d6", ei = 0.55); sph("moon", "moon", 60.0, 0.0, 60.0, 0.0, label = "Moon") }.s
    fun sun() = B("sun", "sun").apply { mat("sun", "#ffd25a", 0.5, emissive = "#ffb300", ei = 2.5); sph("sun", "sun", 90.0, 0.0, 90.0, 0.0, label = "Sun") }.s

    fun speaker(color: String?) = B("speaker", "speaker").apply {
        mat("body", color ?: "#1b1d22", 0.5); mat("cone", "#3a3d44", 0.4, 0.3)
        box("body", "body", 14.0, 24.0, 14.0, 0.0, 12.0, 0.0, cr = 1.2, label = "Speaker")
        cyl("woofer", "cone", 5.0, 5.0, 0.6, 0.0, 9.0, 7.1, "body", rx = 90.0, label = "Woofer")
        cyl("tweeter", "cone", 2.2, 2.2, 0.6, 0.0, 18.5, 7.1, "body", rx = 90.0, label = "Tweeter")
    }.s

    fun clock(color: String?) = B("wall clock", "clock").apply {
        mat("rim", color ?: "#1b1d22", 0.4, 0.4); mat("face", "#f4f2ea", 0.6); mat("hand", "#111111", 0.5)
        cyl("face", "face", 18.0, 18.0, 2.0, 0.0, 18.0, 0.0, rx = 90.0, label = "Clock face")
        tor("rim", "rim", 18.0, 1.6, 0.0, 18.0, 0.0, "face", label = "Rim")
        box("hour", "hand", 1.2, 9.0, 0.5, 0.0, 22.0, 1.3, "face", label = "Hour hand")
        box("minute", "hand", 13.0, 0.9, 0.5, 5.5, 18.0, 1.6, "face", label = "Minute hand")
    }.s

    // ------------------------------------------------------------------ 3D text (stroke font on a 4 x 6 grid)
    private val GLYPHS: Map<Char, String> = mapOf(
        'A' to "0,0 1,6|1,6 3,6|3,6 4,0|0.5,3 3.5,3", 'B' to "0,0 0,6|0,6 3,6|3,6 3.6,4.8|3.6,4.8 3,3|0,3 3,3|3,3 4,1.5|4,1.5 3,0|3,0 0,0",
        'C' to "4,6 0,6|0,6 0,0|0,0 4,0", 'D' to "0,0 0,6|0,6 2.6,6|2.6,6 4,4.2|4,4.2 4,1.8|4,1.8 2.6,0|2.6,0 0,0",
        'E' to "4,6 0,6|0,6 0,0|0,0 4,0|0,3 3,3", 'F' to "4,6 0,6|0,6 0,0|0,3 3,3", 'G' to "4,6 0,6|0,6 0,0|0,0 4,0|4,0 4,3|4,3 2,3",
        'H' to "0,0 0,6|4,0 4,6|0,3 4,3", 'I' to "2,0 2,6|0.8,6 3.2,6|0.8,0 3.2,0", 'J' to "4,6 4,0|4,0 0,0|0,0 0,2",
        'K' to "0,0 0,6|4,6 0,3|0,3 4,0", 'L' to "0,6 0,0|0,0 4,0", 'M' to "0,0 0,6|0,6 2,3|2,3 4,6|4,6 4,0",
        'N' to "0,0 0,6|0,6 4,0|4,0 4,6", 'O' to "0,0 0,6|0,6 4,6|4,6 4,0|4,0 0,0", 'P' to "0,0 0,6|0,6 4,6|4,6 4,3|4,3 0,3",
        'Q' to "0,0 0,6|0,6 4,6|4,6 4,0|4,0 0,0|2.5,1.5 4.3,-0.5", 'R' to "0,0 0,6|0,6 4,6|4,6 4,3|4,3 0,3|1.5,3 4,0",
        'S' to "4,6 0,6|0,6 0,3|0,3 4,3|4,3 4,0|4,0 0,0", 'T' to "0,6 4,6|2,6 2,0", 'U' to "0,6 0,0|0,0 4,0|4,0 4,6",
        'V' to "0,6 2,0|2,0 4,6", 'W' to "0,6 1,0|1,0 2,3|2,3 3,0|3,0 4,6", 'X' to "0,0 4,6|0,6 4,0", 'Y' to "0,6 2,3|4,6 2,3|2,3 2,0",
        'Z' to "0,6 4,6|4,6 0,0|0,0 4,0", '0' to "0,0 0,6|0,6 4,6|4,6 4,0|4,0 0,0|0,0 4,6", '1' to "1,5 2,6|2,6 2,0|1,0 3,0",
        '2' to "0,6 4,6|4,6 4,3|4,3 0,3|0,3 0,0|0,0 4,0", '3' to "0,6 4,6|4,6 4,0|4,0 0,0|1,3 4,3", '4' to "0,6 0,3|0,3 4,3|4,6 4,0",
        '5' to "4,6 0,6|0,6 0,3|0,3 4,3|4,3 4,0|4,0 0,0", '6' to "4,6 0,6|0,6 0,0|0,0 4,0|4,0 4,3|4,3 0,3", '7' to "0,6 4,6|4,6 1.5,0",
        '8' to "0,0 0,6|0,6 4,6|4,6 4,0|4,0 0,0|0,3 4,3", '9' to "4,3 0,3|0,3 0,6|0,6 4,6|4,6 4,0|4,0 0,0",
        '-' to "0.8,3 3.2,3", '!' to "2,6 2,1.6|2,0.3 2,0", '.' to "2,0.3 2,0", '?' to "0,6 4,6|4,6 4,3|4,3 2,3|2,3 2,1.6|2,0.3 2,0",
        '&' to "4,0 0,4.5|0,4.5 1.5,6|1.5,6 3,4.5|3,4.5 0,1.5|0,1.5 1,0|1,0 3,0|3,0 4,2", '+' to "0.5,3 3.5,3|2,1.5 2,4.5")

    /** Text as glowing block letters [h] cm tall, standing on y = 0, reading along +x, facing +z. Unknown characters are skipped. */
    fun text3d(text: String, color: String, h: Double = 40.0) = B(text.take(16), "text").apply {
        mat("glow", color, 0.3, 0.2, emissive = color, ei = 1.3)
        val u = h / 6.0; val th = u * 0.85; val depth = u * 1.6
        val clean = Hinglish3D.latin(text).uppercase().take(14)
        var x = 0.0; var n = 0
        for (ch in clean) {
            if (ch == ' ') { x += 3.0 * u; continue }
            val g = GLYPHS[ch] ?: continue
            for (seg in g.split('|')) {
                val (a, b) = seg.trim().split(' ').map { p -> p.split(',').map { it.toDouble() } }
                val x0 = x + a[0] * u; val y0 = a[1] * u; val x1 = x + b[0] * u; val y1 = b[1] * u
                val len = hypot(x1 - x0, y1 - y0); val ang = Math.toDegrees(atan2(y1 - y0, x1 - x0))
                n++; box("s$n", "glow", len + th, th, depth, (x0 + x1) / 2, (y0 + y1) / 2 + th / 2, 0.0, rz = ang, label = "Letter $ch")
            }
            x += 5.6 * u
        }
        if (n == 0) box("s1", "glow", h, h, depth, 0.0, h / 2, 0.0, label = "Block")
    }.s

    /** Arc-reactor style emblem with the text under it (the "JARVIS logo" of the app). */
    fun logo(text: String, color: String) = B("$text logo", "logo").apply {
        mat("glow", color, 0.3, 0.2, emissive = color, ei = 1.6); mat("metal", "#9aa6b2", 0.25, 0.9); mat("core", "#e8fdff", 0.2, emissive = "#bff8ff", ei = 2.6)
        val t = text3d(text, color, 22.0); groundCentre(t)
        val cy = 22.0 + 12.0 + 34.0
        tor("ring_outer", "metal", 34.0, 3.0, 0.0, cy, 0.0, label = "Outer ring")
        tor("ring_glow", "glow", 26.0, 2.2, 0.0, cy, 0.0, "ring_outer", label = "Glow ring")
        cyl("core", "core", 10.0, 10.0, 4.0, 0.0, cy, 0.0, "ring_glow", rx = 90.0, label = "Core")
        for (k in 0 until 8) { val a = k * 45.0; val ra = Math.toRadians(a)
            box("spoke_${k + 1}", "glow", 12.0, 2.4, 2.4, cos(ra) * 18.0, cy + sin(ra) * 18.0, 0.0, "core", rz = a, label = "Spoke") }
        t.parts.forEach { p -> p.mat = "glow"; s.parts.add(p) }
    }.s
}

/** Devanagari / Hinglish to plain Latin for 3D text ("जार्विस" -> "JARVIS" is out of scope; unknown letters are dropped). */
object Hinglish3D {
    fun latin(t: String): String = t.replace(Regex("[\"'“”‘’]"), "").replace(Regex("[^A-Za-z0-9 \\-!.?&+]"), "").trim()
}
