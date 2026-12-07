package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v1.11 3D: a structured, validated part list ("PART SPEC v2") that the viewer builds into three.js meshes.
 * Units are centimetres, y is up, the object stands on y = 0, front faces +z (cars: front faces +x).
 * Every part's pos is the CENTRE of its own shape; rot is degrees (XYZ order).
 * Pure Kotlin + org.json so it is unit-tested on the JVM; the viewer (assets/procgen3d.js) only draws it.
 */
object Spec3D {
    val SHAPES = setOf("box", "rbox", "cylinder", "cone", "sphere", "capsule", "torus", "lathe", "extrude", "tube")

    class Mat(var name: String, var color: String = "#9aa4ad", var roughness: Double = 0.5, var metalness: Double = 0.0,
              var opacity: Double = 1.0, var emissive: String? = null, var emissiveIntensity: Double = 1.0, var clearcoat: Double = 0.0) {
        fun json(): JSONObject = JSONObject().put("color", color).put("roughness", roughness).put("metalness", metalness).apply {
            if (opacity < 1.0) put("opacity", opacity)
            if (emissive != null) put("emissive", emissive).put("emissiveIntensity", emissiveIntensity)
            if (clearcoat > 0) put("clearcoat", clearcoat)
        }
    }

    class Part(var name: String, var label: String, var parent: String?, var shape: String,
               val d: MutableMap<String, Double> = LinkedHashMap(), var pts: MutableList<DoubleArray> = ArrayList(),
               var pos: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0), var rot: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0),
               var mat: String = "default", var repeat: IntArray? = null, var step: DoubleArray? = null) {
        fun g(k: String, def: Double) = d[k] ?: def
        fun copy(newName: String) = Part(newName, label, parent, shape, LinkedHashMap(d), pts.map { it.clone() }.toMutableList(), pos.clone(), rot.clone(), mat, repeat?.clone(), step?.clone())
        fun json(): JSONObject {
            val o = JSONObject().put("name", name).put("label", label).put("shape", shape).put("material", mat)
                .put("pos", JSONArray().put(r2(pos[0])).put(r2(pos[1])).put(r2(pos[2])))
            if (parent != null) o.put("parent", parent)
            if (rot.any { abs(it) > 1e-9 }) o.put("rot", JSONArray().put(r2(rot[0])).put(r2(rot[1])).put(r2(rot[2])))
            if (d.isNotEmpty()) { val dj = JSONObject(); d.forEach { (k, v) -> dj.put(k, r2(v)) }; o.put("dims", dj) }
            if (pts.isNotEmpty()) o.put("points", JSONArray().apply { pts.forEach { p -> put(JSONArray().apply { p.forEach { put(r2(it)) } }) } })
            repeat?.let { r -> o.put("repeat", JSONArray().put(r[0]).put(r[1]).put(r[2])); o.put("step", JSONArray().put(step!![0]).put(step!![1]).put(step!![2])) }
            return o
        }
    }

    class Spec(var name: String, var category: String, val parts: MutableList<Part> = ArrayList(), val mats: LinkedHashMap<String, Mat> = LinkedHashMap(),
               var source: String = "template") {
        fun part(n: String) = parts.firstOrNull { it.name == n }
        fun json(): JSONObject = JSONObject().put("format", "jarvis-spec-2").put("name", name).put("category", category).put("units", "cm").put("source", source)
            .put("materials", JSONObject().apply { mats.forEach { (k, m) -> put(k, m.json()) } })
            .put("parts", JSONArray().apply { parts.forEach { put(it.json()) } })
    }

    class Report { val issues = ArrayList<String>(); val fixes = ArrayList<String>()
        fun ok() = issues.isEmpty()
        fun json(): JSONObject = JSONObject().put("issues", JSONArray(issues)).put("fixes", JSONArray(fixes))
        override fun toString() = "issues=${issues.size} fixes=${fixes.size}: " + fixes.joinToString("; ")
    }

    private fun r2(v: Double) = Math.round(v * 100.0) / 100.0

    // ------------------------------------------------------------------ parsing
    /** Parses model output (may be wrapped in ``` fences or prose). Throws IllegalArgumentException when no spec is found. */
    fun parse(text: String): Spec {
        val raw = extractJson(text) ?: throw IllegalArgumentException("no JSON object in reply")
        val o = JSONObject(raw)
        if (o.has("template")) {
            val t = Templates3D.build(o.optString("template"), o.optJSONObject("params") ?: JSONObject(), o.optString("name", o.optString("template")))
                ?: throw IllegalArgumentException("unknown template " + o.optString("template"))
            t.source = "ai-template"; return t
        }
        val s = Spec(o.optString("name", "model"), o.optString("category", "").lowercase().trim(), source = "ai")
        val units = o.optString("units", "cm").lowercase()
        val uf = when (units) { "m", "meter", "meters", "metre", "metres" -> 100.0; "mm" -> 0.1; "in", "inch", "inches" -> 2.54; else -> 1.0 }
        o.optJSONObject("materials")?.let { mj -> mj.keys().forEach { k -> val m = mj.optJSONObject(k) ?: return@forEach
            s.mats[k] = Mat(k, normColor(m.optString("color", "#9aa4ad")), m.optDouble("roughness", 0.5).coerceIn(0.0, 1.0), m.optDouble("metalness", 0.0).coerceIn(0.0, 1.0),
                m.optDouble("opacity", 1.0).coerceIn(0.05, 1.0), m.optString("emissive", "").takeIf { it.isNotBlank() }?.let { normColor(it) }, m.optDouble("emissiveIntensity", 1.0).coerceIn(0.0, 5.0),
                m.optDouble("clearcoat", 0.0).coerceIn(0.0, 1.0)) } }
        val arr = o.optJSONArray("parts") ?: throw IllegalArgumentException("spec has no parts")
        val used = HashSet<String>()
        for (i in 0 until arr.length()) {
            val pj = arr.optJSONObject(i) ?: continue
            var name = snake(pj.optString("name", "part_${i + 1}")).ifBlank { "part_${i + 1}" }
            while (!used.add(name)) name += "_${i + 1}"
            val shape = pj.optString("shape", pj.optString("type", "box")).lowercase().let { aliasShape(it) }
            val p = Part(name, pj.optString("label", pretty(name)), pj.optString("parent", "").takeIf { it.isNotBlank() && it != "null" }?.let { snake(it) }, shape)
            (pj.optJSONObject("dims") ?: pj.optJSONObject("size") ?: pj.optJSONObject("params"))?.let { dj -> dj.keys().forEach { k -> val v = dj.optDouble(k); if (!v.isNaN()) p.d[aliasDim(k)] = v * (if (k in NON_LENGTH) 1.0 else uf) } }
            // models often put the dims straight on the part ("r":3,"len":2)
            for (k in TOP_DIMS) if (pj.has(k) && !p.d.containsKey(aliasDim(k))) { val v = pj.optDouble(k); if (!v.isNaN()) p.d[aliasDim(k)] = v * (if (k in NON_LENGTH) 1.0 else uf) }
            pj.optJSONArray("points")?.let { pa -> for (j in 0 until pa.length()) pa.optJSONArray(j)?.let { q -> p.pts.add(DoubleArray(q.length()) { q.optDouble(it, 0.0) * uf }) } }
            p.pos = vec(pj.optJSONArray("pos") ?: pj.optJSONArray("position"), uf)
            p.rot = vec(pj.optJSONArray("rot") ?: pj.optJSONArray("rotation"), 1.0)
            p.mat = pj.optString("material", pj.optString("mat", "default")).ifBlank { "default" }
            pj.optJSONArray("repeat")?.let { r -> p.repeat = IntArray(3) { r.optInt(it, 1).coerceIn(1, 40) }; p.step = vec(pj.optJSONArray("step"), uf) }
            val mirror = pj.optString("mirror", "")
            if (mirror.equals("x", true) || pj.optBoolean("mirror", false)) {
                val base = name.removeSuffix("_l").removeSuffix("_r").removeSuffix("_L").removeSuffix("_R")
                val l = p.copy(base + "_L").also { it.label = p.label + " (left)" }
                val r = p.copy(base + "_R").also { it.label = p.label + " (right)"; it.pos[0] = -abs(p.pos[0]); it.rot[1] = -p.rot[1]; it.rot[2] = -p.rot[2] }
                l.pos[0] = abs(p.pos[0]); used.add(l.name); used.add(r.name)
                s.parts.add(l); s.parts.add(r)
            } else s.parts.add(p)
        }
        if (s.parts.isEmpty()) throw IllegalArgumentException("spec has no usable parts")
        return s
    }

    private val TOP_DIMS = listOf("w", "h", "d", "r", "rt", "rb", "len", "t", "arc", "cr", "sx", "sy", "sz", "bevel", "width", "height", "depth", "radius", "length", "thickness")
    private val NON_LENGTH = setOf("arc", "segments", "bevel_segments", "sides", "sx", "sy", "sz")
    private fun aliasShape(s: String) = when (s) {
        "roundedbox", "rounded_box", "roundbox", "rounded-box" -> "rbox"; "cube", "cuboid" -> "box"; "cyl", "cylinder" -> "cylinder"
        "ball", "ellipsoid", "sphere", "icosphere" -> "sphere"; "pill" -> "capsule"; "ring", "donut", "torus" -> "torus"
        "lathe", "revolve" -> "lathe"; "extrude", "extrusion", "prism" -> "extrude"; "tube", "pipe" -> "tube"; "cone", "pyramid" -> "cone"
        else -> if (s in SHAPES) s else "box" }
    private fun aliasDim(k: String) = when (k.lowercase()) {
        "width", "w", "x" -> "w"; "height", "h", "y", "length_y" -> "h"; "depth", "d", "z" -> "d"
        "radius", "r" -> "r"; "radius_top", "rt", "top_radius" -> "rt"; "radius_bottom", "rb", "bottom_radius" -> "rb"
        "length", "len", "l" -> "len"; "tube", "thickness", "tube_radius" -> "t"; "corner", "corner_radius", "round", "radius_corner" -> "cr"
        else -> k.lowercase() }

    fun extractJson(t: String): String? {
        var s = t.trim()
        Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE).find(s)?.let { s = it.groupValues[1].trim() }
        val a = s.indexOf('{'); if (a < 0) return null
        val stack = ArrayList<Char>(); var inStr = false; var esc = false
        var lastClose = -1; var lastStack: List<Char> = emptyList()
        for (i in a until s.length) { val ch = s[i]
            if (inStr) { if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') inStr = false; continue }
            when (ch) {
                '"' -> inStr = true
                '{', '[' -> stack.add(ch)
                '}', ']' -> { if (stack.isEmpty()) return null; stack.removeAt(stack.size - 1)
                    if (stack.isEmpty()) return s.substring(a, i + 1)
                    lastClose = i; lastStack = ArrayList(stack) }
            } }
        // truncated reply (token limit): keep everything up to the last complete element and close what is still open
        if (lastClose < 0) return null
        val tail = lastStack.reversed().joinToString("") { if (it == '{') "}" else "]" }
        return s.substring(a, lastClose + 1) + tail
    }
    private fun vec(a: JSONArray?, f: Double) = DoubleArray(3) { i -> (a?.optDouble(i, 0.0) ?: 0.0).let { if (it.isNaN()) 0.0 else it * f } }
    fun snake(s: String) = s.trim().replace(Regex("([a-z])([A-Z])"), "$1_$2").replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
        .let { n -> n.replace(Regex("(?i)_(l|left)$"), "_L").replace(Regex("(?i)_(r|right)$"), "_R").replace(Regex("^(?i)left_(.+)"), "$1_L").replace(Regex("^(?i)right_(.+)"), "$1_R") }
        .let { if (it.endsWith("_L") || it.endsWith("_R")) it.dropLast(2).lowercase() + it.takeLast(2) else it.lowercase() }
    fun pretty(n: String) = n.replace(Regex("_L$"), " left").replace(Regex("_R$"), " right").replace('_', ' ').replaceFirstChar { it.uppercase() }
    fun normColor(c: String): String { val t = c.trim().removePrefix("0x").removePrefix("#")
        return if (Regex("^[0-9a-fA-F]{6}$").matches(t)) "#" + t.lowercase() else if (Regex("^[0-9a-fA-F]{3}$").matches(t)) "#" + t.map { "$it$it" }.joinToString("").lowercase() else NAMED[c.trim().lowercase()] ?: "#9aa4ad" }
    val NAMED = mapOf("red" to "#c8102e", "black" to "#16181c", "white" to "#f2f2f0", "blue" to "#1f5fbf", "green" to "#2e8b57", "yellow" to "#f2c230",
        "orange" to "#f07c1e", "pink" to "#f2b8c6", "purple" to "#6b3fa0", "grey" to "#8a9097", "gray" to "#8a9097", "silver" to "#c9ccd1", "gold" to "#d4af37", "brown" to "#7a4a2a")

    // ------------------------------------------------------------------ geometry
    /** Half extents of the part's shape in its own frame (before rotation), and the extra offset of a repeat grid. */
    fun halfExtents(p: Part): DoubleArray {
        val h = when (p.shape) {
            "box", "rbox" -> doubleArrayOf(p.g("w", 10.0) / 2, p.g("h", 10.0) / 2, p.g("d", 10.0) / 2)
            "cylinder", "cone" -> { val r = if (p.shape == "cone") p.g("r", p.g("rb", 5.0)) else max(p.g("rt", p.g("r", 5.0)), p.g("rb", p.g("r", 5.0))); doubleArrayOf(r, p.g("h", 10.0) / 2, r) }
            "sphere" -> { val r = p.g("r", 5.0); doubleArrayOf(r * p.g("sx", 1.0), r * p.g("sy", 1.0), r * p.g("sz", 1.0)) }
            "capsule" -> { val r = p.g("r", 2.0); doubleArrayOf(r, p.g("len", 6.0) / 2 + r, r) }
            "torus" -> { val big = p.g("r", 5.0); val t = p.g("t", 1.0); doubleArrayOf(big + t, big + t, t) }
            "lathe" -> { if (p.pts.size < 2) doubleArrayOf(5.0, 5.0, 5.0) else { val r = p.pts.maxOf { abs(it[0]) }; val ys = p.pts.map { it.getOrElse(1) { 0.0 } }; doubleArrayOf(r, (ys.max() - ys.min()) / 2, r) } }
            "extrude" -> { if (p.pts.size < 3) doubleArrayOf(5.0, 5.0, p.g("d", 2.0) / 2) else { val xs = p.pts.map { it[0] }; val ys = p.pts.map { it.getOrElse(1) { 0.0 } }; val b = p.g("bevel", 0.0)
                doubleArrayOf((xs.max() - xs.min()) / 2 + b, (ys.max() - ys.min()) / 2 + b, p.g("d", 2.0) / 2 + b) } }
            "tube" -> { if (p.pts.size < 2) doubleArrayOf(5.0, 5.0, 5.0) else { val t = p.g("r", 0.5); DoubleArray(3) { a -> val v = p.pts.map { it.getOrElse(a) { 0.0 } }; (v.max() - v.min()) / 2 + t } } }
            else -> doubleArrayOf(5.0, 5.0, 5.0)
        }
        return h
    }

    /** Local bounds [minx,miny,minz,maxx,maxy,maxz] of the shape around its pos (partial torus arcs are exact). */
    fun localBox(p: Part): DoubleArray {
        if (p.shape == "torus" && p.g("arc", 360.0) < 359.0) {
            val big = p.g("r", 5.0); val t = p.g("t", 1.0); val arc = Math.toRadians(p.g("arc", 360.0))
            var x0 = 1e18; var x1 = -1e18; var y0 = 1e18; var y1 = -1e18
            for (i in 0..48) { val a = arc * i / 48; val x = big * cos(a); val y = big * sin(a); x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
            return doubleArrayOf(x0 - t, y0 - t, -t, x1 + t, y1 + t, t)
        }
        val h = halfExtents(p); return doubleArrayOf(-h[0], -h[1], -h[2], h[0], h[1], h[2])
    }

    /** World axis-aligned box [minx,miny,minz,maxx,maxy,maxz] of a part (rotation and repeat grid included). */
    fun aabb(p: Part): DoubleArray {
        val lb = localBox(p)
        val m = rotMatrix(p.rot)
        val out = doubleArrayOf(1e18, 1e18, 1e18, -1e18, -1e18, -1e18)
        for (cx in 0..1) for (cy in 0..1) for (cz in 0..1) {
            val l = doubleArrayOf(lb[cx * 3], lb[1 + cy * 3], lb[2 + cz * 3])
            for (i in 0..2) { val w = p.pos[i] + m[i][0] * l[0] + m[i][1] * l[1] + m[i][2] * l[2]; out[i] = min(out[i], w); out[i + 3] = max(out[i + 3], w) }
        }
        val r = p.repeat; val st = p.step
        if (r != null && st != null) for (a in 0..2) { val span = (r[a] - 1) * st[a]; if (span >= 0) out[a + 3] += span else out[a] += span }
        return out
    }
    fun rotMatrix(deg: DoubleArray): Array<DoubleArray> {
        val (x, y, z) = Triple(Math.toRadians(deg[0]), Math.toRadians(deg[1]), Math.toRadians(deg[2]))
        val (a, b) = cos(x) to sin(x); val (c, d) = cos(y) to sin(y); val (e, f) = cos(z) to sin(z)
        // three.js Euler 'XYZ': R = Rx * Ry * Rz
        return arrayOf(
            doubleArrayOf(c * e, -c * f, d),
            doubleArrayOf(a * f + b * e * d, a * e - b * f * d, -b * c),
            doubleArrayOf(b * f - a * e * d, b * e + a * f * d, a * c))
    }
    fun bounds(s: Spec): DoubleArray { val o = doubleArrayOf(1e18, 1e18, 1e18, -1e18, -1e18, -1e18)
        s.parts.forEach { p -> val b = aabb(p); for (i in 0..2) { o[i] = min(o[i], b[i]); o[i + 3] = max(o[i + 3], b[i + 3]) } }; return o }
    fun size(s: Spec) = bounds(s).let { b -> doubleArrayOf(b[3] - b[0], b[4] - b[1], b[5] - b[2]) }
    /** Separation between two boxes per axis (0 when overlapping on that axis). */
    fun gap(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { i -> max(0.0, max(a[i] - b[i + 3], b[i] - a[i + 3])) }
    fun gapLen(a: DoubleArray, b: DoubleArray) = gap(a, b).let { sqrt(it[0] * it[0] + it[1] * it[1] + it[2] * it[2]) }

    // ------------------------------------------------------------------ validation + auto-repair
    /** Expected largest dimension (cm) per category, for scale sanity. */
    val TYPICAL_CM = mapOf("phone" to 15.0, "laptop" to 32.0, "car" to 450.0, "chair" to 120.0, "table" to 150.0, "cup" to 11.0, "bottle" to 25.0,
        "house" to 900.0, "robot" to 180.0, "tree" to 500.0, "keyboard" to 44.0, "monitor" to 62.0, "headphones" to 20.0,
        "pen" to 14.0, "book" to 24.0, "bike" to 180.0, "motorcycle" to 210.0, "watch" to 5.0, "sofa" to 210.0, "bed" to 210.0, "lamp" to 50.0, "tv" to 125.0)

    fun validateAndRepair(s: Spec, repair: Boolean = true): Report {
        val rep = Report()
        // 1. sanity of numbers
        if (s.parts.size > 160) { rep.issues.add("too many parts (${s.parts.size})"); if (repair) { while (s.parts.size > 160) s.parts.removeAt(s.parts.size - 1); rep.fixes.add("kept first 160 parts") } }
        for (p in s.parts) {
            for (k in p.d.keys.toList()) { val v = p.d[k]!!
                if (v.isNaN() || v.isInfinite()) { rep.issues.add("${p.name}: $k is not a number"); if (repair) { p.d[k] = 1.0; rep.fixes.add("${p.name}: $k set to 1") } }
                else if (k !in NON_LENGTH && v <= 0 && !(k == "rt" || k == "rb")) { rep.issues.add("${p.name}: $k <= 0"); if (repair) { p.d[k] = max(abs(v), 0.1); rep.fixes.add("${p.name}: $k made positive") } } }
            for (i in 0..2) { if (p.pos[i].isNaN()) { p.pos[i] = 0.0; rep.issues.add("${p.name}: bad position") }; if (p.rot[i].isNaN()) p.rot[i] = 0.0 }
            if (p.shape in setOf("lathe", "extrude", "tube") && p.pts.size < (if (p.shape == "extrude") 3 else 2)) {
                rep.issues.add("${p.name}: ${p.shape} without enough points")
                if (repair) { p.shape = if (p.shape == "lathe") "cylinder" else "box"; rep.fixes.add("${p.name}: replaced by ${p.shape}") } }
            if (p.mat !in s.mats) { if (repair) s.mats.getOrPut(p.mat) { Mat(p.mat, NAMED[p.mat.lowercase()] ?: "#9aa4ad") } }
            if (p.parent != null && s.part(p.parent!!) == null) { rep.issues.add("${p.name}: parent ${p.parent} missing"); if (repair) { p.parent = null; rep.fixes.add("${p.name}: parent cleared") } }
            if (p.parent == p.name) p.parent = null
        }
        if (!s.mats.containsKey("default")) s.mats["default"] = Mat("default")
        // 2. scale sanity: per-part unit slips (a part 30x bigger than the rest), then the whole object vs its category
        if (s.parts.size >= 3) for (p in s.parts.toList()) {
            val others = s.parts.filter { it !== p }
            val ob = others.fold(doubleArrayOf(1e18, 1e18, 1e18, -1e18, -1e18, -1e18)) { o, q -> val b = aabb(q); for (i in 0..2) { o[i] = min(o[i], b[i]); o[i + 3] = max(o[i + 3], b[i + 3]) }; o }
            val rest = max(ob[3] - ob[0], max(ob[4] - ob[1], ob[5] - ob[2]))
            val own = halfExtents(p).max() * 2
            if (rest > 0 && own > rest * 3) {
                rep.issues.add("${p.name}: ${fmt(own)} cm is far bigger than the rest of the model (${fmt(rest)} cm) - unit slip?")
                if (repair) { var f = 0.1; while (own * f > rest * 1.5 && f > 1e-4) f *= 0.1; scalePart(p, f, false); rep.fixes.add("${p.name}: scaled ×$f") } }
        }
        val typ = TYPICAL_CM[s.category]
        val big = size(s).max()
        if (typ != null && big > 0) {
            val ratio = big / typ
            if (ratio > 4 || ratio < 0.25) {
                rep.issues.add("overall size ${fmt(big)} cm vs ~${fmt(typ)} cm expected for ${s.category}")
                if (repair) { val f = nice(typ / big); s.parts.forEach { scalePart(it, f, true) }; rep.fixes.add("whole model scaled ×${fmt(f)}") }
            }
        }
        // 3. symmetry: _L / _R pairs mirror each other across x = 0 (cars: across z = 0)
        val axis = if (s.category == "car" || s.category == "motorcycle" || s.category == "bike") 2 else 0
        for (l in s.parts.filter { it.name.endsWith("_L") }) {
            val r = s.part(l.name.dropLast(2) + "_R") ?: continue
            val want = (abs(l.pos[axis]) + abs(r.pos[axis])) / 2
            val other = if (axis == 0) 2 else 0
            val asym = abs(abs(l.pos[axis]) - abs(r.pos[axis])) + abs(l.pos[1] - r.pos[1]) + abs(l.pos[other] - r.pos[other])
            val tol = max(0.3, 0.02 * big)
            if (asym > tol || sign(l.pos[axis]) == sign(r.pos[axis]) && want > tol) {
                rep.issues.add("${l.name}/${r.name} not symmetric")
                if (repair) { val sl = 1.0
                    val y = (l.pos[1] + r.pos[1]) / 2; val o = (l.pos[other] + r.pos[other]) / 2
                    val lp = if (sign(l.pos[axis]) != 0.0) sign(l.pos[axis]) else sl
                    l.pos[axis] = lp * want; r.pos[axis] = -lp * want; l.pos[1] = y; r.pos[1] = y; l.pos[other] = o; r.pos[other] = o
                    rep.fixes.add("${l.name}/${r.name} mirrored") }
            }
            if (l.shape == r.shape && l.d != r.d) { if (repair) { r.d.clear(); r.d.putAll(l.d) }; rep.issues.add("${l.name}/${r.name} different sizes"); if (repair) rep.fixes.add("${r.name} sized like ${l.name}") }
        }
        // 4. attachment: every part touches its parent (or, without a parent, some earlier part); floating parts are snapped on
        val tol = max(0.15, 0.006 * big)
        val placed = ArrayList<Part>()
        for (p in s.parts) {
            if (placed.isEmpty()) { placed.add(p); continue }
            val pb = aabb(p)
            val target = p.parent?.let { s.part(it) } ?: placed.minByOrNull { gapLen(pb, aabb(it)) }!!
            val tb = aabb(target)
            val g = gapLen(pb, tb)
            if (g > tol) {
                // a part may legitimately touch a sibling instead of its parent (e.g. a lens on the camera bump)
                val any = placed.any { gapLen(pb, aabb(it)) <= tol }
                if (!any || p.parent != null && g > 0.25 * big) {
                    rep.issues.add("${p.name} floats ${fmt(g)} cm away from ${target.name}")
                    if (repair) { snapTo(p, tb); rep.fixes.add("${p.name} moved onto ${target.name}") }
                }
            }
            placed.add(p)
        }
        // 5. ground: the lowest point sits on y = 0, centred on x/z
        val b = bounds(s)
        if (abs(b[1]) > 0.01 || abs((b[0] + b[3]) / 2) > 0.05 * big || abs((b[2] + b[5]) / 2) > 0.05 * big) {
            if (abs(b[1]) > tol) rep.issues.add("model not standing on the ground (min y ${fmt(b[1])})")
            if (repair) { val dx = -(b[0] + b[3]) / 2; val dz = -(b[2] + b[5]) / 2; val dy = -b[1]; s.parts.forEach { it.pos[0] += dx; it.pos[1] += dy; it.pos[2] += dz }
                if (abs(b[1]) > tol) rep.fixes.add("placed on the ground") }
        }
        return rep
    }

    private fun sign(v: Double) = if (v > 1e-9) 1.0 else if (v < -1e-9) -1.0 else 0.0
    private fun fmt(v: Double) = if (v >= 10) "%.0f".format(v) else "%.1f".format(v)
    private fun nice(f: Double): Double { for (c in listOf(100.0, 10.0, 2.54, 0.1, 0.01, 1000.0, 0.001)) if (abs(f / c - 1) < 0.35) return c; return f }

    fun scalePart(p: Part, f: Double, positions: Boolean) {
        for (k in p.d.keys.toList()) if (k !in NON_LENGTH) p.d[k] = p.d[k]!! * f
        p.pts.forEach { q -> for (i in q.indices) q[i] *= f }
        p.step?.let { for (i in it.indices) it[i] *= f }
        if (positions) for (i in 0..2) p.pos[i] *= f
    }

    /** Moves [p] along each separated axis until its box just touches [tb] (2% overlap). */
    fun snapTo(p: Part, tb: DoubleArray) {
        val pb = aabb(p)
        for (i in 0..2) {
            val ov = 0.02 * min(pb[i + 3] - pb[i], tb[i + 3] - tb[i])
            if (pb[i] > tb[i + 3]) p.pos[i] -= pb[i] - tb[i + 3] + ov
            else if (pb[i + 3] < tb[i]) p.pos[i] += tb[i] - pb[i + 3] + ov
        }
    }

    /** One-line Hinglish summary of what validation did, for the status line. */
    fun summary(rep: Report): String = if (rep.fixes.isEmpty()) "Check: sab parts sahi jude hain ✓" else "Auto-fix: ${rep.fixes.size} cheezein theek ki (${rep.fixes.take(2).joinToString(", ")})"
}
