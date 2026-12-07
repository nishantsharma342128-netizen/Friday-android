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
 * v1.15 3D Scene Studio: a whole scene ("jarvis-scene-1") = many objects + ground/room + sky + 1-4 lights + camera.
 * Every object is an existing single-object spec (Templates3D / SceneProps / an inline jarvis-spec-2 from Gemini) placed with
 * pos (cm, base centre on its support), rotY (degrees) and a uniform scale. Pure Kotlin + org.json → unit-tested on the JVM;
 * assets/scene3d.html only draws what [resolved] hands it.
 */
object Scene3D {
    const val FORMAT = "jarvis-scene-1"
    const val MAX_OBJECTS = 25
    const val MAX_LIGHTS = 4
    const val MAX_MESHES = 900          // budget-GPU cap: total meshes after repeat grids
    val LIGHT_TYPES = setOf("ambient", "hemi", "directional", "point", "spot")
    val SKY_TYPES = setOf("gradient", "color", "stars", "sunset", "day", "night", "space")
    val GROUND_TYPES = setOf("floor", "wood", "grass", "sand", "concrete", "water", "none")
    /** Objects other things can stand on, and where their usable top is (null = the object's top). */
    val SURFACES = mapOf("desk" to null, "table" to null, "bed" to 50.0, "sofa" to 54.0, "bookshelf" to null, "cube" to null, "rug" to null)

    class Obj(var id: String, var kind: String, var name: String, var label: String) {
        var pos = doubleArrayOf(0.0, 0.0, 0.0); var rotY = 0.0; var scale = 1.0
        var color: String? = null; var text: String? = null; var on: String? = null
        var floating = false; var spin = false; var spec: JSONObject? = null
        /** Size of the built object at scale 1 [w,h,d] and its local bounds; filled by [measure]. */
        var size = doubleArrayOf(0.0, 0.0, 0.0); var top: Double? = null
        fun copy(newId: String) = Obj(newId, kind, name, label).also { o -> o.pos = pos.clone(); o.rotY = rotY; o.scale = scale; o.color = color; o.text = text
            o.on = on; o.floating = floating; o.spin = spin; o.spec = spec?.let { JSONObject(it.toString()) }; o.size = size.clone(); o.top = top }
        fun json(): JSONObject = JSONObject().put("id", id).put("kind", kind).put("name", name).put("label", label)
            .put("pos", JSONArray().put(r1(pos[0])).put(r1(pos[1])).put(r1(pos[2]))).put("rotY", r1(rotY)).put("scale", r2(scale)).apply {
                color?.let { put("color", it) }; text?.let { put("text", it) }; on?.let { put("on", it) }
                if (floating) put("float", true); if (spin) put("spin", true); spec?.let { put("spec", it) } }
    }
    class Light(var type: String, var color: String = "#ffffff", var intensity: Double = 1.0, var pos: DoubleArray = doubleArrayOf(300.0, 500.0, 300.0), var shadow: Boolean = false) {
        fun json(): JSONObject = JSONObject().put("type", type).put("color", color).put("intensity", r2(intensity))
            .put("pos", JSONArray().put(r1(pos[0])).put(r1(pos[1])).put(r1(pos[2]))).apply { if (shadow) put("shadow", true) }
    }
    class Sky(var type: String = "gradient", var top: String = "#0b1a33", var bottom: String = "#33507a", var stars: Boolean = false, var fog: Double = 0.0) {
        fun json(): JSONObject = JSONObject().put("type", type).put("top", top).put("bottom", bottom).put("stars", stars).put("fog", r2(fog))
    }
    class Ground(var type: String = "floor", var color: String = "#6d5845", var size: Double = 1200.0) {
        fun json(): JSONObject = JSONObject().put("type", type).put("color", color).put("size", r1(size))
    }
    class Room(var walls: Boolean = false, var color: String = "#2a3140", var w: Double = 500.0, var d: Double = 420.0, var h: Double = 280.0) {
        fun json(): JSONObject = JSONObject().put("walls", walls).put("color", color).put("w", r1(w)).put("d", r1(d)).put("h", r1(h))
    }
    class Camera(var pos: DoubleArray = doubleArrayOf(0.0, 220.0, 600.0), var target: DoubleArray = doubleArrayOf(0.0, 60.0, 0.0), var fov: Double = 50.0,
                 var move: String = "orbit", var seconds: Double = 8.0) {
        fun json(): JSONObject = JSONObject().put("pos", arr(pos)).put("target", arr(target)).put("fov", r1(fov)).put("move", move).put("seconds", r1(seconds))
    }
    class Scene(var name: String = "Scene") {
        var mood = "day"; val objects = ArrayList<Obj>(); val lights = ArrayList<Light>()
        var sky = Sky(); var ground = Ground(); var room = Room(); var camera = Camera(); var source = "local"; var prompt = ""
        fun obj(id: String) = objects.firstOrNull { it.id == id }
        fun json(): JSONObject = JSONObject().put("format", FORMAT).put("name", name).put("mood", mood).put("source", source).put("prompt", prompt)
            .put("sky", sky.json()).put("ground", ground.json()).put("room", room.json()).put("camera", camera.json())
            .put("lights", JSONArray().apply { lights.forEach { put(it.json()) } })
            .put("objects", JSONArray().apply { objects.forEach { put(it.json()) } })
        fun copy(): Scene = parse(json().toString())
    }
    class Report { val fixes = ArrayList<String>(); override fun toString() = fixes.joinToString("; ") }

    private fun r1(v: Double) = Math.round(v * 10.0) / 10.0
    private fun r2(v: Double) = Math.round(v * 100.0) / 100.0
    private fun arr(a: DoubleArray) = JSONArray().put(r1(a[0])).put(r1(a[1])).put(r1(a[2]))
    private fun vec(a: JSONArray?, def: DoubleArray, f: Double = 1.0) = DoubleArray(3) { i -> val v = a?.optDouble(i, Double.NaN) ?: Double.NaN; if (v.isNaN() || v.isInfinite()) def[i] else v * f }
    private fun num(o: JSONObject, k: String, def: Double): Double { val v = o.optDouble(k, def); return if (v.isNaN() || v.isInfinite()) def else v }
    fun color(c: String?, def: String): String = if (c.isNullOrBlank()) def else Spec3D.normColor(c)

    // ------------------------------------------------------------------ parsing
    /** Parses a model reply / saved file (fences and prose tolerated). Throws IllegalArgumentException when no scene is found. */
    fun parse(text: String): Scene {
        val raw = Spec3D.extractJson(text) ?: throw IllegalArgumentException("no JSON object in reply")
        val o = JSONObject(raw)
        val objsJ = o.optJSONArray("objects") ?: o.optJSONArray("items") ?: throw IllegalArgumentException("scene has no objects")
        val units = o.optString("units", "cm").lowercase()
        val uf = if (units.startsWith("m") && units != "mm") 100.0 else 1.0
        val s = Scene(o.optString("name", "Scene").ifBlank { "Scene" })
        s.mood = o.optString("mood", "day").lowercase(); s.source = o.optString("source", "ai"); s.prompt = o.optString("prompt", "")
        o.optJSONObject("sky")?.let { j -> s.sky = Sky(j.optString("type", "gradient").lowercase().let { if (it in SKY_TYPES) it else "gradient" },
            color(j.optString("top"), "#0b1a33"), color(j.optString("bottom"), "#33507a"), j.optBoolean("stars", false), num(j, "fog", 0.0).coerceIn(0.0, 1.0)) }
        (o.opt("background") as? String)?.let { if (o.optJSONObject("sky") == null) { val c = color(it, "#101820"); s.sky = Sky("color", c, c) } }
        o.optJSONObject("ground")?.let { j -> s.ground = Ground(j.optString("type", "floor").lowercase().let { if (it in GROUND_TYPES) it else "floor" },
            color(j.optString("color"), "#6d5845"), num(j, "size", 1200.0) * uf) }
        o.optJSONObject("room")?.let { j -> s.room = Room(j.optBoolean("walls", false), color(j.optString("color"), "#2a3140"),
            num(j, "w", 500.0) * uf, num(j, "d", 420.0) * uf, num(j, "h", 280.0) * uf) }
        o.optJSONObject("camera")?.let { j -> s.camera = Camera(vec(j.optJSONArray("pos"), doubleArrayOf(0.0, 220.0, 600.0), uf),
            vec(j.optJSONArray("target"), doubleArrayOf(0.0, 60.0, 0.0), uf), num(j, "fov", 50.0), j.optString("move", "orbit").lowercase(), num(j, "seconds", 8.0)) }
        o.optJSONArray("lights")?.let { a -> for (i in 0 until a.length()) { val j = a.optJSONObject(i) ?: continue
            s.lights.add(Light(j.optString("type", "point").lowercase().let { aliasLight(it) }, color(j.optString("color"), "#ffffff"),
                num(j, "intensity", 1.0), vec(j.optJSONArray("pos"), doubleArrayOf(200.0, 300.0, 200.0), uf), j.optBoolean("shadow", false))) } }
        val used = HashSet<String>()
        for (i in 0 until objsJ.length()) {
            val j = objsJ.optJSONObject(i) ?: continue
            val nameRaw = j.optString("name", j.optString("template", j.optString("type", j.optString("label", "cube"))))
            var kind = j.optString("kind", "").lowercase()
            var name = Spec3D.snake(nameRaw).lowercase().ifBlank { "cube" }
            if (j.optJSONObject("spec") != null && kind.isBlank()) kind = "spec"
            if (kind.isBlank() || kind == "template" || kind == "prop" || kind == "primitive") {
                val k = SceneCatalog.resolve(name) ?: SceneCatalog.resolve(j.optString("label", ""))
                if (k != null) { kind = k.first; name = k.second } else if (kind != "spec") { kind = "prop"; name = "cube" }
            }
            if (kind == "text" || kind == "logo") name = kind
            var id = Spec3D.snake(j.optString("id", name)).lowercase().ifBlank { name }
            while (!used.add(id)) id = id.replace(Regex("_\\d+$"), "") + "_" + (used.count { it.startsWith(id.replace(Regex("_\\d+$"), "")) } + 1)
            val ob = Obj(id, kind, name, j.optString("label", "").ifBlank { SceneCatalog.label(name) })
            ob.pos = vec(j.optJSONArray("pos") ?: j.optJSONArray("position"), doubleArrayOf(0.0, 0.0, 0.0), uf)
            ob.rotY = num(j, "rotY", j.optJSONArray("rot")?.optDouble(1, 0.0) ?: 0.0)
            ob.scale = num(j, "scale", 1.0)
            ob.color = j.optString("color", "").takeIf { it.isNotBlank() }?.let { Spec3D.normColor(it) }
            ob.text = j.optString("text", "").takeIf { it.isNotBlank() }
            ob.on = j.optString("on", "").takeIf { it.isNotBlank() && it != "ground" && it != "floor" && it != "null" }?.let { Spec3D.snake(it).lowercase() }
            ob.floating = j.optBoolean("float", false); ob.spin = j.optBoolean("spin", false)
            ob.spec = j.optJSONObject("spec")
            s.objects.add(ob)
        }
        if (s.objects.isEmpty()) throw IllegalArgumentException("scene has no objects")
        return s
    }
    private fun aliasLight(t: String) = when (t) { "sun", "dir", "directional_light", "sunlight" -> "directional"; "hemisphere", "sky" -> "hemi"
        "bulb", "lamp", "point_light" -> "point"; "spotlight", "spot_light" -> "spot"; "ambient_light" -> "ambient"; else -> if (t in LIGHT_TYPES) t else "point" }

    // ------------------------------------------------------------------ building objects
    /** Builds the object's jarvis-spec-2 (scale 1, base centred on y = 0); null if it cannot be built. */
    fun build(o: Obj): Spec3D.Spec? = try {
        when (o.kind) {
            "template" -> Templates3D.build(o.name, JSONObject().apply { o.color?.let { put("color", it) } }, o.label)
            "spec" -> o.spec?.let { Spec3D.parse(it.toString()).also { s -> Spec3D.validateAndRepair(s) } }
            "text" -> SceneProps.build("text", o.color, o.text ?: o.label)
            "logo" -> SceneProps.build("logo", o.color, o.text ?: "Friday")
            else -> SceneProps.build(o.name, o.color, o.text)
        }?.also { SceneProps.groundCentre(it) }   // footprints assume a base centred on x/z, standing on y = 0
    } catch (_: Exception) { null }

    fun meshCount(s: Spec3D.Spec) = s.parts.sumOf { p -> p.repeat?.let { it[0].coerceAtLeast(1) * it[1].coerceAtLeast(1) * it[2].coerceAtLeast(1) } ?: 1 }

    /** Fills size/top from the built spec. Returns the spec (cached by the caller). */
    fun measure(o: Obj, cache: MutableMap<String, Spec3D.Spec?> = HashMap()): Spec3D.Spec? {
        val key = o.kind + ":" + o.name + ":" + o.color + ":" + o.text + ":" + (o.spec?.toString()?.hashCode() ?: 0)
        val s = cache.getOrPut(key) { build(o) } ?: return null
        val b = Spec3D.bounds(s)
        o.size = doubleArrayOf(b[3] - b[0], b[4] - b[1], b[5] - b[2])
        o.top = SURFACES[o.name]?.let { it } ?: if (o.name in SURFACES) o.size[1] else null
        return s
    }

    /** World footprint [minx, minz, maxx, maxz] after scale and rotY. */
    fun footprint(o: Obj): DoubleArray {
        val hw = o.size[0] * o.scale / 2; val hd = o.size[2] * o.scale / 2
        val a = Math.toRadians(o.rotY); val c = abs(cos(a)); val s = abs(sin(a))
        val ex = hw * c + hd * s; val ez = hw * s + hd * c
        return doubleArrayOf(o.pos[0] - ex, o.pos[2] - ez, o.pos[0] + ex, o.pos[2] + ez)
    }
    fun height(o: Obj) = o.size[1] * o.scale
    fun topY(o: Obj) = o.pos[1] + (o.top ?: o.size[1]) * o.scale

    private fun overlap(a: DoubleArray, b: DoubleArray, gap: Double = 0.0): DoubleArray? {
        val ox = min(a[2], b[2]) - max(a[0], b[0]) + gap; val oz = min(a[3], b[3]) - max(a[1], b[1]) + gap
        return if (ox > 0 && oz > 0) doubleArrayOf(ox, oz) else null
    }

    // ------------------------------------------------------------------ validate + repair
    /**
     * Makes any scene safe and sensible: unique ids, counts clamped (25 objects, 1-4 lights, mesh budget), sane numbers,
     * unknown objects dropped, gravity (each object drops onto the highest support under it: its "on" object, a desk/table/bed
     * under its centre, else the ground; floating objects keep their height), overlaps pushed apart on the same support,
     * inside the room walls, and a camera that sees everything. Returns what it changed.
     */
    fun validateAndRepair(s: Scene, cache: MutableMap<String, Spec3D.Spec?> = HashMap()): Report {
        val rep = Report()
        if (s.objects.size > MAX_OBJECTS) { rep.fixes.add("objects ${s.objects.size} → $MAX_OBJECTS"); while (s.objects.size > MAX_OBJECTS) s.objects.removeAt(s.objects.size - 1) }
        // numbers
        for (o in s.objects) {
            for (i in 0..2) if (o.pos[i].isNaN() || o.pos[i].isInfinite()) o.pos[i] = 0.0
            if (o.scale.isNaN() || o.scale <= 0) o.scale = 1.0
            o.scale = o.scale.coerceIn(0.05, 20.0); o.rotY = ((o.rotY % 360) + 360) % 360
            for (i in listOf(0, 2)) o.pos[i] = o.pos[i].coerceIn(-5000.0, 5000.0)
            o.pos[1] = o.pos[1].coerceIn(0.0, 3000.0)
            if (o.on == o.id) o.on = null
        }
        // build + mesh budget
        var meshes = 0
        val it = s.objects.iterator()
        while (it.hasNext()) { val o = it.next(); val sp = measure(o, cache)
            if (sp == null) { rep.fixes.add("${o.id} dropped (could not build)"); it.remove(); continue }
            val m = meshCount(sp)
            if (meshes + m > MAX_MESHES) { rep.fixes.add("${o.id} dropped (GPU budget)"); it.remove(); continue }
            meshes += m }
        if (s.objects.isEmpty()) { s.objects.add(Obj("cube", "prop", "cube", "Cube")); measure(s.objects[0], cache); rep.fixes.add("empty scene → cube") }
        for (o in s.objects) if (o.on != null && s.obj(o.on!!) == null) { rep.fixes.add("${o.id}: support ${o.on} missing"); o.on = null }
        // break support cycles
        for (o in s.objects) { var cur: Obj? = o; val seen = HashSet<String>()
            while (cur?.on != null) { if (!seen.add(cur.id)) { o.on = null; rep.fixes.add("${o.id}: support loop cleared"); break }; cur = s.obj(cur.on!!) } }
        // order: supports before what stands on them
        val ordered = ArrayList<Obj>(); val done = HashSet<String>()
        fun visit(o: Obj) { if (o.id in done) return; done.add(o.id); o.on?.let { s.obj(it) }?.let { visit(it) }; ordered.add(o) }
        s.objects.sortedBy { if (it.name in SURFACES) 0 else 1 }.forEach { visit(it) }
        // gravity + overlaps
        val placed = ArrayList<Obj>()
        for (o in ordered) {
            if (o.floating) { val minY = if (s.ground.type == "none") 0.0 else 0.0; if (o.pos[1] < minY) o.pos[1] = minY; placed.add(o); continue }
            var sup: Obj? = o.on?.let { s.obj(it) }
            if (sup == null) {
                val fp = footprint(o)
                sup = placed.filter { p -> p !== o && !p.floating && p.top != null && p.name in SURFACES && contains(footprint(p), o.pos[0], o.pos[2])
                        && p.size[0] * p.scale >= o.size[0] * o.scale * 0.6 && height(o) < height(p) * 3 + 60 }
                    .maxByOrNull { topY(it) }
                if (sup != null && overlap(footprint(sup), fp) == null) sup = null
            }
            if (sup != null) {
                o.on = sup.id
                // keep it on the support's top
                val sf = footprint(sup); val fp = footprint(o); val hx = (fp[2] - fp[0]) / 2; val hz = (fp[3] - fp[1]) / 2
                val nx = if (sf[2] - sf[0] > 2 * hx) o.pos[0].coerceIn(sf[0] + hx, sf[2] - hx) else (sf[0] + sf[2]) / 2
                val nz = if (sf[3] - sf[1] > 2 * hz) o.pos[2].coerceIn(sf[1] + hz, sf[3] - hz) else (sf[1] + sf[3]) / 2
                if (abs(nx - o.pos[0]) > 0.5 || abs(nz - o.pos[2]) > 0.5) rep.fixes.add("${o.id} kept on ${sup.id}")
                o.pos[0] = nx; o.pos[2] = nz
                val y = topY(sup); if (abs(o.pos[1] - y) > 0.5) rep.fixes.add("${o.id} placed on ${sup.id}"); o.pos[1] = y
            } else {
                o.on = null
                if (o.pos[1] > 0.5) rep.fixes.add("${o.id} dropped to the ground")
                o.pos[1] = 0.0
            }
            // push apart from things already on the same support (rugs are flat: anything may stand on them)
            if (o.name != "rug") {
                fun blockers() = placed.filter { p -> p !== o && !p.floating && p.name != "rug" && p.on == o.on && p.id != o.on && overlap(footprint(o), footprint(p), -0.5) != null }
                for (round in 0 until 6) {
                    val bl = blockers(); if (bl.isEmpty()) break
                    for (p in bl) { val ov = overlap(footprint(o), footprint(p), -0.5) ?: continue
                        val dx = o.pos[0] - p.pos[0]; val dz = o.pos[2] - p.pos[2]
                        if (ov[0] < ov[1]) o.pos[0] += (if (dx >= 0) 1 else -1) * (ov[0] + 2.0) else o.pos[2] += (if (dz >= 0) 1 else -1) * (ov[1] + 2.0) }
                    if (round == 0) rep.fixes.add("${o.id} moved apart")
                }
                if (blockers().isNotEmpty()) { // still stuck between neighbours: spiral out to the nearest free spot
                    val x0 = o.pos[0]; val z0 = o.pos[2]; val step = max(6.0, 0.35 * max(o.size[0], o.size[2]) * o.scale)
                    val supF = o.on?.let { s.obj(it) }?.let { footprint(it) }
                    fun inside(): Boolean { if (supF == null) return true; val f = footprint(o); return f[0] >= supF[0] && f[2] <= supF[2] && f[1] >= supF[1] && f[3] <= supF[3] }
                    var found = false
                    search@ for (ring in 1..20) for (k in 0 until 16) { val a = Math.PI * 2 * k / 16
                        o.pos[0] = x0 + cos(a) * step * ring; o.pos[2] = z0 + sin(a) * step * ring
                        if (inside() && blockers().isEmpty()) { found = true; break@search } }
                    if (!found) { o.pos[0] = x0; o.pos[2] = z0; rep.fixes.add("${o.id}: no free spot") }
                }
            }
            // a desk item pushed off the edge comes back on (it may then touch a neighbour slightly — better than falling)
            o.on?.let { s.obj(it) }?.let { sup2 -> val sf = footprint(sup2); val fp = footprint(o); val hx = (fp[2] - fp[0]) / 2; val hz = (fp[3] - fp[1]) / 2
                if (sf[2] - sf[0] > 2 * hx) o.pos[0] = o.pos[0].coerceIn(sf[0] + hx, sf[2] - hx); if (sf[3] - sf[1] > 2 * hz) o.pos[2] = o.pos[2].coerceIn(sf[1] + hz, sf[3] - hz) }
            placed.add(o)
        }
        // things standing on a support move with it: recompute y in order (a support may have dropped)
        for (o in ordered) o.on?.let { s.obj(it) }?.let { o.pos[1] = topY(it) }
        // room walls
        if (s.room.walls) {
            s.room.w = s.room.w.coerceIn(250.0, 2000.0); s.room.d = s.room.d.coerceIn(250.0, 2000.0); s.room.h = s.room.h.coerceIn(220.0, 800.0)
            for (o in s.objects) { if (o.floating && o.pos[1] > s.room.h) o.pos[1] = s.room.h * 0.6
                if (o.on != null) continue
                val fp = footprint(o); val hx = (fp[2] - fp[0]) / 2; val hz = (fp[3] - fp[1]) / 2
                val nx = if (s.room.w / 2 > hx) o.pos[0].coerceIn(-s.room.w / 2 + hx, s.room.w / 2 - hx) else 0.0
                val nz = if (s.room.d / 2 > hz) o.pos[2].coerceIn(-s.room.d / 2 + hz, s.room.d / 2 - hz) else 0.0
                if (abs(nx - o.pos[0]) > 1 || abs(nz - o.pos[2]) > 1) { rep.fixes.add("${o.id} kept inside the room"); val ddx = nx - o.pos[0]; val ddz = nz - o.pos[2]
                    o.pos[0] = nx; o.pos[2] = nz; s.objects.filter { it.on == o.id }.forEach { c -> c.pos[0] += ddx; c.pos[2] += ddz } } }
        }
        // lights: 1-4, at least one that casts light on the scene
        s.lights.removeAll { it.intensity.isNaN() }
        s.lights.forEach { l -> l.intensity = l.intensity.coerceIn(0.0, 8.0); l.color = color(l.color, "#ffffff"); for (i in 0..2) if (l.pos[i].isNaN()) l.pos[i] = 300.0 }
        if (s.lights.size > MAX_LIGHTS) { rep.fixes.add("lights ${s.lights.size} → $MAX_LIGHTS"); while (s.lights.size > MAX_LIGHTS) s.lights.removeAt(s.lights.size - 1) }
        if (s.lights.none { it.type != "ambient" && it.intensity > 0.05 }) {
            if (s.lights.size >= MAX_LIGHTS) s.lights.removeAt(s.lights.size - 1)
            s.lights.add(Light("directional", "#ffffff", 1.6, doubleArrayOf(300.0, 600.0, 400.0), true)); rep.fixes.add("added a key light") }
        if (s.lights.count { it.shadow } > 1) { var first = true; s.lights.forEach { if (it.shadow) { if (!first) it.shadow = false; first = false } } }
        // camera: frame everything
        fitCamera(s)
        s.camera.fov = s.camera.fov.coerceIn(30.0, 75.0); s.camera.seconds = s.camera.seconds.coerceIn(6.0, 12.0)
        if (s.camera.move !in SceneCamera.MOVES) s.camera.move = "orbit"
        return rep
    }
    private fun contains(f: DoubleArray, x: Double, z: Double) = x >= f[0] && x <= f[2] && z >= f[1] && z <= f[3]

    /** Scene bounds [minx,miny,minz,maxx,maxy,maxz] of all objects (needs measure()). Very large backdrop objects (mountains) are included. */
    fun bounds(s: Scene, skipBackdrop: Boolean = false): DoubleArray {
        val b = doubleArrayOf(1e18, 1e18, 1e18, -1e18, -1e18, -1e18)
        val hero = skipBackdrop && s.objects.any { it.kind == "logo" || it.kind == "text" }
        for (o in s.objects) { if (skipBackdrop && o.name in BACKDROP) continue
            if (hero && o.name in HERO_BACKDROP) continue
            val f = footprint(o); b[0] = min(b[0], f[0]); b[2] = min(b[2], f[1]); b[3] = max(b[3], f[2]); b[5] = max(b[5], f[3])
            b[1] = min(b[1], o.pos[1]); b[4] = max(b[4], o.pos[1] + height(o)) }
        if (b[0] > b[3]) return doubleArrayOf(-50.0, 0.0, -50.0, 50.0, 100.0, 50.0)
        return b
    }
    val BACKDROP = setOf("mountain", "sun", "moon")
    /** With a logo/text in the scene, these frame around it instead of being framed. */
    val HERO_BACKDROP = setOf("planet", "asteroid")

    /** Camera target = centre of the main (non-backdrop) objects, distance so their bounding sphere fits the vertical 9:16 frame. */
    fun fitCamera(s: Scene) {
        val b = bounds(s, skipBackdrop = s.objects.any { it.name !in BACKDROP })
        val c = doubleArrayOf((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2)
        val r = 0.5 * sqrt((b[3] - b[0]).let { it * it } + (b[4] - b[1]).let { it * it } + (b[5] - b[2]).let { it * it })
        val d = SceneCamera.fitDistance(max(r, 20.0), s.camera.fov, 9.0 / 16.0)
        s.camera.target = doubleArrayOf(c[0], c[1] * 0.9, c[2])
        val elev = Math.toRadians(22.0)
        s.camera.pos = doubleArrayOf(c[0] + d * 0.35 * cos(elev), c[1] + d * sin(elev), c[2] + d * 0.94 * cos(elev))
        if (s.room.walls) { // stay inside the room: pull the camera in, widen instead
            val lim = s.room.d / 2 - 20; if (s.camera.pos[2] > lim) { s.camera.pos[2] = lim; s.camera.fov = max(s.camera.fov, 60.0) }
            s.camera.pos[0] = s.camera.pos[0].coerceIn(-s.room.w / 2 + 20, s.room.w / 2 - 20); s.camera.pos[1] = s.camera.pos[1].coerceIn(60.0, s.room.h - 20) }
    }

    /** The scene for the viewer: the same JSON plus each object's built spec (+ derived world bounds for the camera paths). */
    fun resolved(s: Scene, cache: MutableMap<String, Spec3D.Spec?> = HashMap()): JSONObject {
        val j = s.json()
        val arr = j.getJSONArray("objects")
        for (i in 0 until s.objects.size) { val o = s.objects[i]; val sp = measure(o, cache) ?: continue
            arr.getJSONObject(i).put("built", sp.json()).put("size", arr(o.size)) }
        val b = bounds(s, skipBackdrop = s.objects.any { it.name !in BACKDROP })
        j.put("bounds", JSONArray().apply { b.forEach { put(r1(it)) } })
        return j
    }

    /** Short Hinglish line for the status bar. */
    fun summary(s: Scene, rep: Report?): String {
        val names = s.objects.groupingBy { it.label }.eachCount().entries.take(6).joinToString(", ") { (k, v) -> if (v > 1) "$v $k" else k }
        return "${s.objects.size} cheezein: $names" + if (rep != null && rep.fixes.isNotEmpty()) " · auto-fix ${rep.fixes.size}" else ""
    }
}
