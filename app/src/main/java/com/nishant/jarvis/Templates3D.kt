package com.nishant.jarvis

import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/**
 * v1.11 3D: built-in, real-world-accurate templates (cm) for common objects. Works fully offline (no key, no internet).
 * Gemini / the free text model may also answer {"template": "...", "params": {...}} to reuse one.
 */
object Templates3D {
    val NAMES = listOf("phone", "laptop", "car", "chair", "table", "cup", "bottle", "house", "robot", "tree", "rocket", "keyboard", "monitor", "headphones", "pen", "book")

    /** Prompt words (English + Hinglish) -> template. Longer phrases first. */
    private val WORDS: List<Pair<String, String>> = listOf(
        "gaming chair" to "chair", "office chair" to "chair", "kursi" to "chair", "chair" to "chair", "stool" to "chair",
        "iphone" to "phone", "smartphone" to "phone", "mobile" to "phone", "phone" to "phone", "samsung galaxy" to "phone", "galaxy" to "phone", "fon" to "phone",
        "macbook" to "laptop", "laptop" to "laptop", "notebook computer" to "laptop",
        "sports car" to "car", "supercar" to "car", "car" to "car", "gaadi" to "car", "gadi" to "car", "lamborghini" to "car", "ferrari" to "car", "porsche" to "car",
        "dining table" to "table", "desk" to "table", "table" to "table", "mez" to "table", "mej" to "table",
        "coffee mug" to "cup", "mug" to "cup", "cup" to "cup", "kap" to "cup", "chai" to "cup",
        "water bottle" to "bottle", "bottle" to "bottle", "botal" to "bottle", "botol" to "bottle",
        "house" to "house", "home" to "house", "ghar" to "house", "makaan" to "house", "makan" to "house", "hut" to "house", "cottage" to "house",
        "humanoid" to "robot", "human robot" to "robot", "robot" to "robot", "android robot" to "robot", "cyborg" to "robot",
        "pine tree" to "tree", "tree" to "tree", "ped" to "tree", "pedh" to "tree", "darakht" to "tree",
        "rocket" to "rocket", "spaceship" to "rocket", "missile" to "rocket",
        "keyboard" to "keyboard", "monitor" to "monitor", "screen" to "monitor", "tv" to "monitor", "television" to "monitor",
        "headphones" to "headphones", "headphone" to "headphones", "headset" to "headphones",
        "pen" to "pen", "pencil" to "pen", "kalam" to "pen", "book" to "book", "kitab" to "book", "kitaab" to "book", "notebook" to "book", "diary" to "book")

    private val COLORS = linkedMapOf("red" to "#c8102e", "laal" to "#c8102e", "lal" to "#c8102e", "blue" to "#1f5fbf", "neela" to "#1f5fbf", "nila" to "#1f5fbf",
        "black" to "#16181c", "kaala" to "#16181c", "kala" to "#16181c", "white" to "#f2f2f0", "safed" to "#f2f2f0", "sफेद" to "#f2f2f0",
        "green" to "#2e8b57", "hara" to "#2e8b57", "yellow" to "#f2c230", "peela" to "#f2c230", "pila" to "#f2c230", "orange" to "#f07c1e", "narangi" to "#f07c1e",
        "pink" to "#f2a7bb", "gulabi" to "#f2a7bb", "purple" to "#6b3fa0", "baingani" to "#6b3fa0", "grey" to "#8a9097", "gray" to "#8a9097", "silver" to "#c9ccd1",
        "gold" to "#d4af37", "sunehra" to "#d4af37", "brown" to "#7a4a2a", "bhura" to "#7a4a2a")

    data class Match(val template: String, val params: JSONObject, val word: String)

    fun match(prompt: String): Match? {
        val p = " " + prompt.lowercase().replace(Regex("[^a-z0-9\\u0900-\\u097F]+"), " ") + " "
        val hit = WORDS.firstOrNull { (w, _) -> p.contains(" $w ") || (w.length >= 5 && p.contains(w)) } ?: return null
        val params = JSONObject()
        COLORS.entries.firstOrNull { p.contains(" ${it.key} ") }?.let { params.put("color", it.value) }
        if (p.contains(" pro ") || p.contains(" pro max ")) params.put("pro", true)
        if (Regex(" (gaming|racing|office) ").containsMatchIn(p)) params.put("style", "gaming")
        if (p.contains(" pine ") || p.contains(" christmas ")) params.put("style", "pine")
        return Match(hit.second, params, hit.first)
    }

    fun build(name: String, params: JSONObject = JSONObject(), title: String = name): Spec3D.Spec? {
        val t = name.lowercase().trim()
        val color = params.optString("color", "").takeIf { it.isNotBlank() }?.let { Spec3D.normColor(it) }
        val s = when (t) {
            "phone" -> phone(color, params.optBoolean("pro", false))
            "laptop" -> laptop(color)
            "car" -> car(color ?: "#c8102e")
            "chair" -> if (params.optString("style") == "gaming" || title.lowercase().contains("gaming")) gamingChair(color ?: "#c8102e") else chair(color)
            "table" -> table(color)
            "cup", "mug" -> mug(color ?: "#f4f1ea")
            "bottle" -> bottle(color ?: "#1f5fbf")
            "house" -> house(color)
            "robot" -> robot(color)
            "tree" -> tree(params.optString("style") == "pine")
            "rocket" -> rocket(color)
            "keyboard" -> keyboard(color)
            "monitor" -> monitor()
            "headphones" -> headphones(color ?: "#16181c")
            "pen" -> pen(color ?: "#1f5fbf")
            "book" -> book(color ?: "#7a1f2b")
            else -> return null
        }
        s.name = title
        Spec3D.validateAndRepair(s)
        return s
    }

    // ------------------------------------------------------------------ tiny builder DSL (cm)
    class B(name: String, cat: String) {
        val s = Spec3D.Spec(name, cat)
        fun mat(n: String, color: String, rough: Double = 0.5, metal: Double = 0.0, opacity: Double = 1.0, emissive: String? = null, ei: Double = 1.0, cc: Double = 0.0) {
            s.mats[n] = Spec3D.Mat(n, color, rough, metal, opacity, emissive, ei, cc) }
        private fun add(n: String, label: String?, shape: String, m: String, x: Double, y: Double, z: Double, parent: String?, rot: DoubleArray, vararg dims: Pair<String, Double>): Spec3D.Part {
            val p = Spec3D.Part(n, label ?: Spec3D.pretty(n), parent, shape, linkedMapOf(*dims), ArrayList(), doubleArrayOf(x, y, z), rot, m)
            s.parts.add(p); return p }
        private fun r(rx: Double, ry: Double, rz: Double) = doubleArrayOf(rx, ry, rz)
        fun box(n: String, m: String, w: Double, h: Double, d: Double, x: Double, y: Double, z: Double, p: String? = null, rx: Double = 0.0, ry: Double = 0.0, rz: Double = 0.0, cr: Double = 0.0, label: String? = null) =
            if (cr > 0) add(n, label, "rbox", m, x, y, z, p, r(rx, ry, rz), "w" to w, "h" to h, "d" to d, "cr" to cr) else add(n, label, "box", m, x, y, z, p, r(rx, ry, rz), "w" to w, "h" to h, "d" to d)
        fun cyl(n: String, m: String, rt: Double, rb: Double, h: Double, x: Double, y: Double, z: Double, p: String? = null, rx: Double = 0.0, ry: Double = 0.0, rz: Double = 0.0, label: String? = null) =
            add(n, label, "cylinder", m, x, y, z, p, r(rx, ry, rz), "rt" to rt, "rb" to rb, "h" to h)
        fun cone(n: String, m: String, rad: Double, h: Double, x: Double, y: Double, z: Double, p: String? = null, rx: Double = 0.0, ry: Double = 0.0, rz: Double = 0.0, label: String? = null) =
            add(n, label, "cone", m, x, y, z, p, r(rx, ry, rz), "r" to rad, "h" to h)
        fun sph(n: String, m: String, rad: Double, x: Double, y: Double, z: Double, p: String? = null, sx: Double = 1.0, sy: Double = 1.0, sz: Double = 1.0, label: String? = null) =
            add(n, label, "sphere", m, x, y, z, p, r(0.0, 0.0, 0.0), "r" to rad, "sx" to sx, "sy" to sy, "sz" to sz)
        fun cap(n: String, m: String, rad: Double, len: Double, x: Double, y: Double, z: Double, p: String? = null, rx: Double = 0.0, ry: Double = 0.0, rz: Double = 0.0, label: String? = null) =
            add(n, label, "capsule", m, x, y, z, p, r(rx, ry, rz), "r" to rad, "len" to len)
        fun tor(n: String, m: String, big: Double, t: Double, x: Double, y: Double, z: Double, p: String? = null, rx: Double = 0.0, ry: Double = 0.0, rz: Double = 0.0, arc: Double = 360.0, label: String? = null) =
            add(n, label, "torus", m, x, y, z, p, r(rx, ry, rz), "r" to big, "t" to t, "arc" to arc)
        fun lathe(n: String, m: String, pts: List<Pair<Double, Double>>, x: Double, y: Double, z: Double, p: String? = null, label: String? = null) =
            add(n, label, "lathe", m, x, y, z, p, r(0.0, 0.0, 0.0)).also { q -> pts.forEach { q.pts.add(doubleArrayOf(it.first, it.second)) } }
        fun ext(n: String, m: String, pts: List<Pair<Double, Double>>, depth: Double, x: Double, y: Double, z: Double, p: String? = null, rx: Double = 0.0, ry: Double = 0.0, rz: Double = 0.0, bevel: Double = 0.0, label: String? = null) =
            add(n, label, "extrude", m, x, y, z, p, r(rx, ry, rz), "d" to depth, "bevel" to bevel).also { q -> pts.forEach { q.pts.add(doubleArrayOf(it.first, it.second)) } }
        /** Left/right pair mirrored across x = 0 (or z = 0 when [zAxis]). */
        fun pair(make: (side: Double, suffix: String) -> Spec3D.Part) { make(1.0, "_L"); make(-1.0, "_R") }
        fun grid(p: Spec3D.Part, nx: Int, ny: Int, nz: Int, sx: Double, sy: Double, sz: Double) { p.repeat = intArrayOf(nx, ny, nz); p.step = doubleArrayOf(sx, sy, sz) }
    }
    private fun pts(vararg v: Double) = v.toList().chunked(2).map { it[0] to it[1] }

    // ------------------------------------------------------------------ templates
    /** iPhone 15: 147.6 x 71.6 x 7.8 mm, diagonal dual camera; "pro": triple camera, titanium. */
    fun phone(color: String?, pro: Boolean) = B("phone", "phone").apply {
        val back = color ?: if (pro) "#3b3d40" else "#b9cfe0"
        mat("back", back, 0.35, 0.05, cc = 0.6); mat("frame", if (pro) "#8d8a85" else back, 0.3, 0.85)
        mat("screen", "#06080c", 0.06, 0.0, emissive = "#10223f", ei = 0.6); mat("glass", "#0b0d10", 0.05, 0.2); mat("black", "#0a0a0b", 0.4)
        mat("metal", "#cfd2d6", 0.25, 1.0); mat("flash", "#fff4d6", 0.3, emissive = "#fff1c0", ei = 0.4)
        val w = 7.16; val h = 14.76; val d = 0.78
        box("body", "back", w, h, d, 0.0, h / 2, 0.0, cr = 0.9, label = "Body / back glass")
        box("frame", "frame", w + 0.04, h + 0.04, d * 0.7, 0.0, h / 2, 0.0, "body", cr = 0.92, label = "Side frame")
        box("screen", "screen", w - 0.22, h - 0.22, 0.05, 0.0, h / 2, d / 2 + 0.02, "body", cr = 0.8, label = "Display")
        cap("dynamic_island", "black", 0.17, 0.72, 0.0, h - 0.62, d / 2 + 0.06, "screen", rz = 90.0, label = "Dynamic Island")
        val bx = w / 2 - 0.35 - 1.5; val by = h - 0.35 - 1.5; val bz = -d / 2 - 0.06
        box("camera_bump", "back", 3.0, 3.0, 0.12, bx, by, bz, "body", cr = 0.65, label = "Camera bump")
        val lenses = if (pro) listOf(0.65 to 0.65, 0.65 to -0.65, -0.62 to 0.0) else listOf(0.6 to 0.6, -0.6 to -0.6)
        lenses.forEachIndexed { i, (lx, ly) ->
            cyl("lens_${i + 1}", "metal", 0.6, 0.6, 0.16, bx + lx, by + ly, bz - 0.14, "camera_bump", rx = 90.0, label = "Camera lens ${i + 1}")
            cyl("lens_glass_${i + 1}", "glass", 0.44, 0.44, 0.06, bx + lx, by + ly, bz - 0.24, "lens_${i + 1}", rx = 90.0, label = "Lens glass ${i + 1}")
        }
        cyl("flash", "flash", 0.2, 0.2, 0.05, bx + (if (pro) -0.62 else -0.65), by + (if (pro) 0.95 else 0.65), bz - 0.08, "camera_bump", rx = 90.0, label = "Flash")
        box("power_button", "frame", 0.1, 1.7, 0.32, w / 2 + 0.05, h - 4.4, 0.0, "frame", cr = 0.04, label = "Power button")
        box("volume_up", "frame", 0.1, 1.0, 0.32, -w / 2 - 0.05, h - 3.9, 0.0, "frame", cr = 0.04, label = "Volume up")
        box("volume_down", "frame", 0.1, 1.0, 0.32, -w / 2 - 0.05, h - 5.2, 0.0, "frame", cr = 0.04, label = "Volume down")
        box("action_button", "frame", 0.1, 0.6, 0.3, -w / 2 - 0.05, h - 2.6, 0.0, "frame", cr = 0.04, label = "Action button")
        box("usb_c_port", "black", 0.9, 0.06, 0.28, 0.0, 0.02, 0.0, "body", cr = 0.03, label = "USB-C port")
    }.s

    /** 14" laptop: 31.2 x 1.55 x 22.1 cm, lid open ~110°. */
    fun laptop(color: String?) = B("laptop", "laptop").apply {
        mat("alu", color ?: "#bfc3c8", 0.35, 0.9); mat("key", "#1b1c1f", 0.6); mat("deck", "#a9adb2", 0.4, 0.8); mat("screen", "#05070b", 0.05, emissive = "#16325c", ei = 0.7)
        mat("pad", "#b3b7bc", 0.25, 0.7); mat("bezel", "#0c0d0f", 0.3)
        val w = 31.2; val dd = 22.1; val bh = 1.0
        box("base", "alu", w, bh, dd, 0.0, bh / 2, 0.0, cr = 0.45, label = "Base")
        val keys = box("keys", "key", 1.55, 0.12, 1.45, -6.5 * 1.86, bh + 0.06, -2.2 - 2 * 1.86, "base", cr = 0.18, label = "Keyboard keys")
        grid(keys, 14, 1, 5, 1.86, 0.0, 1.86)
        box("space_bar", "key", 9.0, 0.12, 1.45, 0.0, bh + 0.06, -2.2 + 3 * 1.86, "base", cr = 0.18, label = "Space bar")
        box("trackpad", "pad", 12.5, 0.05, 7.6, 0.0, bh + 0.02, 6.6, "base", cr = 0.4, label = "Trackpad")
        // lid hinged on the back edge, tilted back 20°
        val tilt = -20.0; val lh = 21.3; val lt = 0.55
        val m = Spec3D.rotMatrix(doubleArrayOf(tilt, 0.0, 0.0))
        fun at(ly: Double, lz: Double) = doubleArrayOf(m[1][1] * ly + m[1][2] * lz + bh, m[2][1] * ly + m[2][2] * lz - dd / 2 + 0.3)
        val c = at(lh / 2, -lt / 2)
        box("lid", "alu", w, lh, lt, 0.0, c[0], c[1], "base", rx = tilt, cr = 0.45, label = "Lid")
        val sc = at(lh / 2 + 0.3, 0.03)
        box("screen", "screen", w - 1.4, lh - 2.4, 0.04, 0.0, sc[0], sc[1], "lid", rx = tilt, cr = 0.3, label = "Screen")
        val cc = at(lh - 0.6, 0.03)
        cyl("webcam", "bezel", 0.15, 0.15, 0.04, 0.0, cc[0], cc[1], "lid", rx = tilt + 90.0, label = "Webcam")
        box("hinge", "bezel", w * 0.8, 0.8, 0.8, 0.0, bh + 0.2, -dd / 2 + 0.3, "base", cr = 0.35, label = "Hinge")
    }.s

    /** Sports coupe: 450 L x 190 W x 122 H cm, wheelbase 270, 68 cm wheels. Front faces +x. */
    fun car(paint: String) = B("car", "car").apply {
        mat("paint", paint, 0.28, 0.5, cc = 1.0); mat("glass", "#0d1620", 0.05, 0.3, opacity = 0.85); mat("tyre", "#141414", 0.9)
        mat("rim", "#c9ccd1", 0.18, 1.0); mat("black", "#0f1012", 0.55, 0.2); mat("head", "#ffffff", 0.2, emissive = "#eaf4ff", ei = 1.4)
        mat("tail", "#ff2030", 0.3, emissive = "#ff0018", ei = 1.5); mat("chrome", "#e0e0e0", 0.12, 1.0); mat("brake", "#d4202a", 0.4, 0.3)
        val body = pts(-226.0, 22.0, 224.0, 22.0, 229.0, 36.0, 226.0, 52.0, 212.0, 64.0, 150.0, 74.0, 95.0, 84.0, -150.0, 92.0, -205.0, 94.0, -223.0, 88.0, -229.0, 64.0, -228.0, 40.0)
        ext("body", "paint", body, 176.0, 0.0, 58.0, 0.0, bevel = 7.0, label = "Body")
        ext("cabin", "glass", pts(96.0, 84.0, 30.0, 117.0, -58.0, 120.0, -122.0, 104.0, -156.0, 91.0), 148.0, -4.0, 102.0, 0.0, "body", bevel = 3.0, label = "Windows (sheesha)")
        box("roof", "paint", 82.0, 3.0, 140.0, -14.0, 121.5, 0.0, "cabin", cr = 1.4, label = "Roof")
        box("side_skirt", "black", 250.0, 7.0, 192.0, 0.0, 25.0, 0.0, "body", cr = 2.5, label = "Side skirts")
        for ((fx, tag) in listOf(135.0 to "front", -135.0 to "rear")) {
            pair { sd, sfx ->
                tor("tyre_${tag}$sfx", "tyre", 25.0, 9.5, fx, 34.0, sd * 82.0, "body", label = "Tyre $tag ${if (sd > 0) "right" else "left"}")
                cyl("rim_${tag}$sfx", "rim", 23.0, 23.0, 17.0, fx, 34.0, sd * 82.0, "tyre_${tag}$sfx", rx = 90.0, label = "Rim $tag ${if (sd > 0) "right" else "left"}")
            }
        }
        pair { sd, sfx -> cyl("brake_caliper$sfx", "brake", 6.0, 6.0, 5.0, 147.0, 42.0, sd * 74.0, "rim_front$sfx", rx = 90.0, label = "Brake caliper") }
        pair { sd, sfx -> box("headlight$sfx", "head", 18.0, 5.0, 34.0, 214.0, 62.5, sd * 58.0, "body", rz = -14.0, cr = 2.0, label = "Headlight") }
        pair { sd, sfx -> box("taillight$sfx", "tail", 4.0, 6.0, 46.0, -230.0, 80.0, sd * 56.0, "body", cr = 1.5, label = "Tail light") }
        box("grille", "black", 5.0, 16.0, 84.0, 228.0, 38.0, 0.0, "body", cr = 2.0, label = "Grille")
        pair { sd, sfx -> box("mirror$sfx", "paint", 14.0, 8.0, 14.0, 72.0, 93.0, sd * 96.0, "body", cr = 3.0, label = "Side mirror") }
        box("spoiler", "black", 26.0, 3.0, 168.0, -210.0, 108.0, 0.0, "body", cr = 1.2, label = "Spoiler")
        pair { sd, sfx -> box("spoiler_post$sfx", "black", 4.0, 13.0, 4.0, -210.0, 100.0, sd * 60.0, "spoiler", label = "Spoiler post") }
        pair { sd, sfx -> cyl("exhaust$sfx", "chrome", 4.5, 4.5, 12.0, -230.0, 30.0, sd * 38.0, "body", rz = 90.0, label = "Exhaust") }
        pair { sd, sfx -> box("door_handle$sfx", "black", 16.0, 2.0, 2.0, -20.0, 84.0, sd * 96.5, "body", cr = 0.8, label = "Door handle") }
    }.s

    /** Gaming / racing chair: 130 cm tall, 5-star base. */
    fun gamingChair(accent: String) = B("gaming chair", "chair").apply {
        mat("leather", "#17181b", 0.55, cc = 0.2); mat("accent", accent, 0.5, cc = 0.2); mat("metal", "#2a2c30", 0.35, 0.8); mat("chrome", "#d6d8db", 0.15, 1.0); mat("wheel", "#0d0d0e", 0.6)
        cyl("hub", "metal", 6.0, 7.0, 6.0, 0.0, 10.0, 0.0, label = "Base hub")
        for (k in 0 until 5) { val a = Math.toRadians(90.0 + k * 72.0)
            box("leg_${k + 1}", "metal", 28.0, 4.0, 5.0, 17.0 * cos(a), 9.0, -17.0 * sin(a), "hub", ry = 90.0 + k * 72.0, cr = 1.2, label = "Base leg ${k + 1}")
            sph("caster_${k + 1}", "wheel", 3.6, 29.0 * cos(a), 3.6, -29.0 * sin(a), "leg_${k + 1}", sy = 1.0, sx = 0.75, label = "Caster wheel ${k + 1}") }
        cyl("gas_lift", "chrome", 2.6, 2.6, 30.0, 0.0, 28.0, 0.0, "hub", label = "Gas lift")
        box("mechanism", "metal", 22.0, 5.0, 24.0, 0.0, 45.0, 0.0, "gas_lift", cr = 1.0, label = "Tilt mechanism")
        box("seat", "leather", 54.0, 11.0, 52.0, 0.0, 53.0, 0.0, "mechanism", cr = 4.0, label = "Seat cushion")
        pair { sd, sfx -> box("seat_bolster$sfx", "accent", 8.0, 7.0, 48.0, sd * 25.0, 61.0, 1.0, "seat", cr = 3.0, label = "Seat bolster") }
        box("backrest", "leather", 52.0, 84.0, 11.0, 0.0, 101.0, -27.0, "seat", rx = -9.0, cr = 5.0, label = "Backrest")
        pair { sd, sfx -> box("back_wing$sfx", "accent", 9.0, 72.0, 13.0, sd * 25.0, 98.0, -26.5, "backrest", rx = -9.0, rz = -sd * 3.0, cr = 4.0, label = "Side wing") }
        box("headrest_pillow", "leather", 26.0, 13.0, 10.0, 0.0, 130.0, -22.0, "backrest", rx = -9.0, cr = 5.0, label = "Neck pillow")
        box("lumbar_pillow", "accent", 30.0, 15.0, 9.0, 0.0, 74.0, -17.5, "backrest", rx = -9.0, cr = 5.0, label = "Lumbar pillow")
        pair { sd, sfx -> box("arm_post$sfx", "metal", 4.0, 20.0, 6.0, sd * 31.0, 62.0, -6.0, "seat", label = "Armrest post") }
        pair { sd, sfx -> box("arm_pad$sfx", "leather", 9.0, 4.0, 27.0, sd * 31.0, 74.0, -3.0, "arm_post$sfx", cr = 1.8, label = "Armrest pad") }
    }.s

    /** Wooden dining chair: seat at 46 cm, back to 90 cm. */
    fun chair(color: String?) = B("chair", "chair").apply {
        mat("wood", color ?: "#8a5a35", 0.6)
        for ((x, z, n) in listOf(Triple(20.0, 19.0, "front_L"), Triple(-20.0, 19.0, "front_R"))) box("leg_$n", "wood", 4.0, 44.0, 4.0, x, 22.0, z, "seat")
        for ((x, n) in listOf(20.0 to "back_L", -20.0 to "back_R")) box("leg_$n", "wood", 4.0, 90.0, 4.0, x, 45.0, -19.0, "seat")
        box("seat", "wood", 46.0, 4.0, 44.0, 0.0, 46.0, 0.0, cr = 0.8, label = "Seat")
        s.parts.add(0, s.parts.removeAt(s.parts.size - 1))
        for (k in 0 until 3) box("back_slat_${k + 1}", "wood", 38.0, 6.0, 2.0, 0.0, 62.0 + k * 10.0, -19.0, "leg_back_L", cr = 0.6, label = "Back slat ${k + 1}")
        box("top_rail", "wood", 44.0, 8.0, 3.0, 0.0, 87.0, -19.0, "leg_back_L", cr = 1.0, label = "Top rail")
    }.s

    fun table(color: String?) = B("table", "table").apply {
        mat("wood", color ?: "#9b6a3e", 0.55, cc = 0.3); mat("leg", "#2b2b2e", 0.4, 0.7)
        box("top", "wood", 150.0, 4.0, 90.0, 0.0, 73.0, 0.0, cr = 1.0, label = "Table top")
        box("apron", "wood", 136.0, 8.0, 76.0, 0.0, 67.0, 0.0, "top", label = "Apron")
        for ((x, z, n) in listOf(Triple(66.0, 38.0, "front_L"), Triple(-66.0, 38.0, "front_R"), Triple(66.0, -38.0, "back_L"), Triple(-66.0, -38.0, "back_R")))
            box("leg_$n", "leg", 6.0, 71.0, 6.0, x, 35.5, z, "top", cr = 0.8, label = "Leg ${n.replace('_', ' ')}")
    }.s

    /** Coffee mug: 9.5 cm tall, 8.3 cm wide, handle on the right. */
    fun mug(color: String) = B("coffee mug", "cup").apply {
        mat("ceramic", color, 0.25, cc = 0.8); mat("coffee", "#3b2416", 0.12, cc = 1.0); mat("inner", "#f4f1ea", 0.3, cc = 0.6)
        lathe("body", "ceramic", pts(0.0, 0.0, 3.6, 0.0, 3.95, 0.25, 4.1, 0.9, 4.15, 9.2, 4.05, 9.5, 3.8, 9.5, 3.72, 9.2, 3.65, 1.0, 0.0, 0.9), 0.0, 4.75, 0.0, label = "Mug body")
        cyl("coffee", "coffee", 3.66, 3.66, 0.2, 0.0, 8.2, 0.0, "body", label = "Coffee")
        tor("handle", "ceramic", 2.55, 0.55, 5.85, 4.9, 0.0, "body", rz = -90.0, arc = 180.0, label = "Handle")
    }.s

    fun bottle(color: String) = B("water bottle", "bottle").apply {
        mat("plastic", color, 0.18, 0.1, opacity = 0.9, cc = 0.6); mat("cap", "#16181c", 0.5); mat("label", "#f2f2f0", 0.5)
        lathe("body", "plastic", pts(0.0, 0.0, 3.0, 0.0, 3.4, 0.4, 3.5, 1.2, 3.5, 16.5, 3.3, 18.0, 2.0, 20.0, 1.55, 21.0, 1.55, 22.0, 0.0, 22.0), 0.0, 11.0, 0.0, label = "Bottle")
        cyl("cap", "cap", 1.7, 1.7, 2.2, 0.0, 23.0, 0.0, "body", label = "Cap")
        cyl("label", "label", 3.56, 3.56, 7.0, 0.0, 9.0, 0.0, "body", label = "Label")
    }.s

    /** Small house: 8 x 6 m footprint, 3 m walls, gable roof. */
    fun house(color: String?) = B("house", "house").apply {
        mat("wall", color ?: "#e8dcc8", 0.85); mat("roof", "#8e3b2e", 0.7); mat("door", "#6b4226", 0.6); mat("glass", "#9fc4e0", 0.1, 0.2, opacity = 0.8)
        mat("frame", "#f5f5f5", 0.5); mat("brick", "#7d3a2a", 0.9); mat("step", "#9a9a9a", 0.9)
        box("walls", "wall", 800.0, 300.0, 600.0, 0.0, 150.0, 0.0, label = "Walls")
        ext("roof", "roof", pts(-440.0, 0.0, 440.0, 0.0, 0.0, 220.0), 680.0, 0.0, 410.0, 0.0, "walls", label = "Roof")
        box("door", "door", 100.0, 210.0, 8.0, 0.0, 105.0, 302.0, "walls", cr = 2.0, label = "Door")
        sph("door_knob", "frame", 4.0, 35.0, 100.0, 308.0, "door", label = "Door knob")
        pair { sd, sfx -> box("window_front$sfx", "glass", 120.0, 110.0, 6.0, sd * 250.0, 175.0, 302.0, "walls", label = "Front window") }
        pair { sd, sfx -> box("window_frame$sfx", "frame", 130.0, 120.0, 4.0, sd * 250.0, 175.0, 300.5, "walls", label = "Window frame") }
        pair { sd, sfx -> box("window_side$sfx", "glass", 6.0, 110.0, 140.0, sd * 402.0, 175.0, 0.0, "walls", label = "Side window") }
        box("chimney", "brick", 60.0, 170.0, 60.0, 200.0, 465.0, -120.0, "roof", label = "Chimney")
        box("step", "step", 160.0, 20.0, 60.0, 0.0, 10.0, 330.0, "walls", label = "Front step")
    }.s

    /** Humanoid robot, 192 cm. */
    fun robot(color: String?) = B("humanoid robot", "robot").apply {
        mat("shell", color ?: "#e9ecef", 0.32, 0.1, cc = 0.6); mat("joint", "#2a2d33", 0.45, 0.7); mat("glow", "#36e3ff", 0.2, emissive = "#22d8ff", ei = 1.8); mat("visor", "#0a0f16", 0.05, 0.3)
        box("pelvis", "joint", 32.0, 14.0, 20.0, 0.0, 95.0, 0.0, cr = 4.0, label = "Pelvis")
        box("torso", "shell", 42.0, 50.0, 24.0, 0.0, 128.0, 0.0, "pelvis", cr = 7.0, label = "Torso")
        cyl("chest_core", "glow", 5.0, 5.0, 2.0, 0.0, 136.0, 12.6, "torso", rx = 90.0, label = "Chest core light")
        cyl("neck", "joint", 5.0, 6.0, 9.0, 0.0, 157.5, 0.0, "torso", label = "Neck")
        box("head", "shell", 25.0, 27.0, 26.0, 0.0, 175.5, 0.0, "neck", cr = 8.0, label = "Head")
        box("visor", "visor", 20.0, 8.0, 2.0, 0.0, 178.0, 13.0, "head", cr = 2.0, label = "Face visor")
        pair { sd, sfx -> sph("eye$sfx", "glow", 1.6, sd * 5.0, 178.5, 14.1, "visor", label = "Eye") }
        cyl("antenna", "joint", 0.7, 0.7, 9.0, 0.0, 193.0, 0.0, "head", label = "Antenna")
        sph("antenna_tip", "glow", 1.8, 0.0, 198.5, 0.0, "antenna", label = "Antenna light")
        pair { sd, sfx ->
            sph("shoulder$sfx", "joint", 7.5, sd * 27.0, 147.0, 0.0, "torso", label = "Shoulder")
            cap("upper_arm$sfx", "shell", 5.5, 20.0, sd * 29.0, 127.0, 0.0, "shoulder$sfx", rz = sd * 4.0, label = "Upper arm")
            sph("elbow$sfx", "joint", 5.2, sd * 30.0, 108.5, 0.0, "upper_arm$sfx", label = "Elbow")
            cap("forearm$sfx", "shell", 5.0, 19.0, sd * 30.5, 90.0, 1.0, "elbow$sfx", label = "Forearm")
            box("hand$sfx", "joint", 7.0, 13.0, 8.0, sd * 30.5, 69.5, 1.0, "forearm$sfx", cr = 2.5, label = "Hand")
            sph("hip$sfx", "joint", 7.0, sd * 11.0, 88.0, 0.0, "pelvis", label = "Hip joint")
            cap("thigh$sfx", "shell", 7.5, 25.0, sd * 11.0, 67.5, 0.0, "hip$sfx", label = "Thigh")
            sph("knee$sfx", "joint", 6.8, sd * 11.0, 46.5, 0.5, "thigh$sfx", label = "Knee")
            cap("shin$sfx", "shell", 6.5, 26.0, sd * 11.0, 26.5, 0.0, "knee$sfx", label = "Shin")
            box("foot$sfx", "joint", 13.0, 7.0, 26.0, sd * 11.0, 3.5, 4.0, "shin$sfx", cr = 2.5, label = "Foot")
        }
    }.s

    fun tree(pine: Boolean) = B(if (pine) "pine tree" else "tree", "tree").apply {
        mat("bark", "#5a3b24", 0.95); mat("leaf", if (pine) "#1f5f3a" else "#3f8f3a", 0.85); mat("leaf2", if (pine) "#24704a" else "#4ea446", 0.85)
        cyl("trunk", "bark", 16.0, 26.0, if (pine) 120.0 else 250.0, 0.0, if (pine) 60.0 else 125.0, 0.0, label = "Trunk")
        if (pine) for (k in 0 until 4) cone("needles_${k + 1}", if (k % 2 == 0) "leaf" else "leaf2", 150.0 - k * 30.0, 170.0 - k * 15.0, 0.0, 170.0 + k * 95.0, 0.0, "trunk", label = "Branches ${k + 1}")
        else {
            sph("canopy", "leaf", 130.0, 0.0, 330.0, 0.0, "trunk", sy = 0.9, label = "Canopy")
            sph("canopy_2", "leaf2", 95.0, 95.0, 290.0, 40.0, "canopy", label = "Leaves right")
            sph("canopy_3", "leaf2", 90.0, -90.0, 300.0, -30.0, "canopy", label = "Leaves left")
            sph("canopy_top", "leaf", 80.0, 15.0, 420.0, 10.0, "canopy", label = "Leaves top")
            pair { sd, sfx -> cyl("branch$sfx", "bark", 5.0, 8.0, 80.0, sd * 30.0, 230.0, 0.0, "trunk", rz = -sd * 40.0, label = "Branch") }
        }
    }.s

    /** Classic rocket, 4.1 m. */
    fun rocket(color: String?) = B("rocket", "rocket").apply {
        mat("hull", "#eef0f2", 0.35, 0.3, cc = 0.5); mat("fin", color ?: "#c8102e", 0.4, 0.2); mat("metal", "#5c6168", 0.3, 0.9); mat("glass", "#7fc8ff", 0.05, 0.2, emissive = "#1a4f7a", ei = 0.4)
        lathe("body", "hull", pts(0.0, 60.0, 45.0, 60.0, 45.0, 300.0, 41.0, 335.0, 30.0, 370.0, 15.0, 397.0, 0.0, 410.0), 0.0, 235.0, 0.0, label = "Body")
        cyl("stripe", "fin", 45.6, 45.6, 14.0, 0.0, 210.0, 0.0, "body", label = "Stripe")
        cyl("nozzle", "metal", 26.0, 36.0, 36.0, 0.0, 42.0, 0.0, "body", label = "Engine nozzle")
        for (k in 0 until 4) { val a = k * 90.0; val ra = Math.toRadians(a)
            ext("fin_${k + 1}", "fin", pts(0.0, 0.0, 70.0, 0.0, 0.0, 120.0), 6.0, 80.0 * cos(ra), 80.0, -80.0 * sin(ra), "body", ry = a, label = "Fin ${k + 1}") }
        tor("window_ring", "metal", 15.0, 3.0, 0.0, 255.0, 44.5, "body", label = "Window ring")
        cyl("window", "glass", 15.0, 15.0, 2.0, 0.0, 255.0, 44.0, "window_ring", rx = 90.0, label = "Window")
    }.s

    fun keyboard(color: String?) = B("keyboard", "keyboard").apply {
        mat("case", color ?: "#2a2c31", 0.45, 0.3); mat("key", "#e8e9eb", 0.5); mat("accent", "#f07c1e", 0.5)
        box("case", "case", 44.0, 2.6, 14.0, 0.0, 1.3, 0.0, cr = 0.8, label = "Case")
        val k = box("keys", "key", 1.75, 0.9, 1.75, -7 * 1.9, 3.05, -2 * 1.9 - 0.8, "case", cr = 0.25, label = "Keys"); grid(k, 15, 1, 4, 1.9, 0.0, 1.9)
        box("space_bar", "key", 11.2, 0.9, 1.75, 0.0, 3.05, 2.9 * 1.9 - 0.6, "case", cr = 0.25, label = "Space bar")
        box("enter_key", "accent", 3.6, 0.9, 1.75, 16.0, 3.05, 1.9 * 1.9 - 0.8, "case", cr = 0.25, label = "Enter key")
    }.s

    /** 24" monitor: 54 x 32 cm panel. */
    fun monitor() = B("monitor", "monitor").apply {
        mat("plastic", "#1d1f23", 0.45, 0.2); mat("screen", "#05070b", 0.05, emissive = "#1b3d6e", ei = 0.8); mat("stand", "#b9bdc2", 0.3, 0.9)
        box("stand_base", "stand", 22.0, 1.2, 18.0, 0.0, 0.6, 0.0, cr = 0.6, label = "Stand base")
        box("stand_neck", "stand", 4.5, 27.0, 2.5, 0.0, 14.0, -2.3, "stand_base", cr = 0.6, label = "Stand neck")
        box("panel", "plastic", 54.5, 32.5, 2.2, 0.0, 28.0, 0.0, "stand_neck", cr = 0.6, label = "Panel")
        box("screen", "screen", 52.8, 29.7, 0.08, 0.0, 28.7, 1.12, "panel", cr = 0.2, label = "Screen")
        box("power_led", "screen", 0.4, 0.2, 0.1, 24.0, 12.3, 1.12, "panel", label = "Power light")
    }.s

    fun headphones(color: String) = B("headphones", "headphones").apply {
        mat("plastic", color, 0.4, 0.2); mat("cushion", "#202124", 0.85); mat("metal", "#c9ccd1", 0.2, 1.0)
        tor("headband", "plastic", 9.0, 1.2, 0.0, 6.5, 0.0, arc = 180.0, label = "Headband")
        tor("band_pad", "cushion", 8.0, 0.9, 0.0, 6.5, 0.0, "headband", arc = 180.0, label = "Head pad")
        pair { sd, sfx ->
            box("slider$sfx", "metal", 0.8, 3.6, 1.4, sd * 9.0, 5.0, 0.0, "headband", label = "Slider")
            cyl("earcup$sfx", "plastic", 4.6, 4.6, 3.2, sd * 9.4, 4.6, 0.0, "slider$sfx", rz = 90.0, label = "Ear cup")
            tor("ear_cushion$sfx", "cushion", 3.4, 1.15, sd * 7.3, 4.6, 0.0, "earcup$sfx", ry = 90.0, label = "Ear cushion")
        }
    }.s

    /** Ballpoint pen, 14 cm, lying on the table. */
    fun pen(color: String) = B("pen", "pen").apply {
        mat("barrel", color, 0.3, 0.2, cc = 0.5); mat("metal", "#d0d3d7", 0.15, 1.0); mat("grip", "#1b1c1f", 0.8)
        cyl("barrel", "barrel", 0.55, 0.55, 9.0, -0.5, 0.6, 0.0, rz = 90.0, label = "Barrel")
        cyl("grip", "grip", 0.6, 0.6, 2.6, 5.3, 0.6, 0.0, "barrel", rz = 90.0, label = "Grip")
        cone("tip", "metal", 0.55, 1.6, 7.4, 0.6, 0.0, "grip", rz = -90.0, label = "Tip")
        cyl("end_cap", "metal", 0.58, 0.58, 1.2, -5.6, 0.6, 0.0, "barrel", rz = 90.0, label = "End cap")
        box("clip", "metal", 4.2, 0.18, 0.35, -3.6, 1.25, 0.0, "barrel", cr = 0.05, label = "Clip")
    }.s

    fun book(color: String) = B("book", "book").apply {
        mat("cover", color, 0.6, cc = 0.2); mat("pages", "#f3ecd9", 0.9); mat("gold", "#d4af37", 0.3, 0.9)
        box("back_cover", "cover", 17.0, 0.25, 24.0, 0.0, 0.125, 0.0, cr = 0.1, label = "Back cover")
        box("pages", "pages", 16.4, 2.2, 23.4, 0.25, 1.35, 0.0, "back_cover", label = "Pages")
        box("front_cover", "cover", 17.0, 0.25, 24.0, 0.0, 2.575, 0.0, "pages", cr = 0.1, label = "Front cover")
        box("spine", "cover", 0.5, 2.7, 24.0, -8.6, 1.35, 0.0, "back_cover", cr = 0.2, label = "Spine")
        box("title_band", "gold", 10.0, 0.04, 2.0, 0.0, 2.72, -6.0, "front_cover", label = "Title")
    }.s
}
