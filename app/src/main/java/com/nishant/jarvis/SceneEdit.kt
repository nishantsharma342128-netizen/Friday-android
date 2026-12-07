package com.nishant.jarvis

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** v1.15: one edit on a scene. target null = the selected object. */
sealed class SceneCmd {
    data class Move(val target: String?, val dx: Double, val dy: Double, val dz: Double, val amount: Double) : SceneCmd()
    data class Remove(val target: String?) : SceneCmd()
    data class Color(val target: String?, val color: String) : SceneCmd()
    data class Scale(val target: String?, val factor: Double) : SceneCmd()
    data class Rotate(val target: String?, val degrees: Double) : SceneCmd()
    data class Add(val name: String, val count: Int, val color: String?, val on: String?) : SceneCmd()
    data class Duplicate(val target: String?) : SceneCmd()
    data class Float(val target: String?, val on: Boolean) : SceneCmd()
    data class Spin(val target: String?, val on: Boolean) : SceneCmd()
    data class Text(val target: String?, val text: String) : SceneCmd()
    data class Mood(val mood: String) : SceneCmd()
    data class LightColor(val color: String) : SceneCmd()
    data class LightLevel(val factor: Double) : SceneCmd()
    data class CameraMove(val move: String) : SceneCmd()
    data class Select(val target: String) : SceneCmd()
}

/**
 * v1.15 LOCAL scene edit parser (Hinglish / English): "lamp ko left karo", "plant hata do", "light blue karo", "raat se din karo",
 * "chair ko thoda peeche karo aur laptop bada karo". Unknown phrasing returns empty → the caller asks Gemini (SceneGen.edit).
 */
object SceneEdit {
    private fun has(p: String, vararg w: String) = w.any { p.contains(" $it ") }
    private val SELF = listOf("isko", "isse", "ise", "iska", "iski", "is", "ye", "yeh", "this", "it", "selected", "wo", "woh", "usko", "use", "isey")
    private val LEFT = listOf("left", "baayen", "bayen", "baaye", "baye", "bayein", "baayein", "ulte", "left side")
    private val RIGHT = listOf("right", "daayen", "dayen", "daaye", "daye", "dayein", "daayein", "seedhe", "right side")
    private val FWD = listOf("aage", "age", "forward", "front", "saamne", "samne", "paas", "camera ke paas")
    private val BACK = listOf("peeche", "piche", "pichhe", "back", "door", "dur", "behind")
    private val UP = listOf("upar", "oopar", "uper", "up", "unchа", "uncha", "upper")
    private val DOWN = listOf("neeche", "niche", "nichhe", "down", "lower")
    private val REMOVE = listOf("hata", "hatao", "hatado", "hata do", "hataa", "delete", "remove", "nikaal", "nikal", "nikalo", "nikaalo", "mita", "mitao", "gayab", "hide")
    private val ADD = listOf("add", "daalo", "dalo", "daal", "dal", "lagao", "laga", "rakho", "rakh", "jodo", "jod", "put", "place", "chahiye", "insert")
    private val BIG = listOf("bada", "badaa", "badi", "bade", "big", "bigger", "large", "larger", "badhao", "enlarge")
    private val SMALL = listOf("chhota", "chota", "chhoti", "choti", "chhote", "chote", "small", "smaller", "ghatao", "shrink")
    private val ROT = listOf("ghumao", "ghuma", "ghumaa", "ghumado", "rotate", "turn", "mod", "modo", "palto", "palat")
    private val COLOR_VERB = listOf("karo", "kar", "kardo", "color", "colour", "rang", "paint", "banao", "bana", "ho", "kr")
    private val LIGHT = listOf("light", "lights", "lighting", "roshni", "roshani", "prakash", "ujala", "ujaala")

    fun moodWord(w: String): String? = when (w) {
        "din", "day", "subah", "morning", "dopahar", "noon", "daytime" -> "day"
        "raat", "rat", "night", "andhera", "andheri", "midnight" -> "night"
        "shaam", "sham", "sunset", "evening", "golden", "dusk" -> "sunset"
        "space", "antariksh", "galaxy" -> "space"
        "studio" -> "studio"
        else -> null
    }

    fun parse(text: String, s: Scene3D.Scene, selected: String?): List<SceneCmd> {
        val parts = (" " + SceneCatalog.norm(text) + " ").split(Regex(" (aur|phir|fir|and|then|uske baad|tab) ")).map { it.trim() }.filter { it.isNotBlank() }
        val out = ArrayList<SceneCmd>()
        var last: String? = selected
        for (part in parts) {
            val c = parseOne(part, s, last) ?: continue
            out.add(c)
            when (c) { is SceneCmd.Move -> c.target?.let { last = it }; is SceneCmd.Color -> c.target?.let { last = it }; is SceneCmd.Scale -> c.target?.let { last = it }
                is SceneCmd.Rotate -> c.target?.let { last = it }; is SceneCmd.Select -> last = c.target; else -> {} }
        }
        return out
    }

    /** Finds which object a phrase talks about: by name/word (+ ordinal), by label, or "isko" = selected. */
    fun target(p: String, s: Scene3D.Scene, selected: String?): String? {
        val pp = " $p "
        for (m in SceneCatalog.mentions(p)) {
            val list = s.objects.filter { it.name == m.name || (m.name == "tree" && it.name == "palm") || (m.name == "plant" && it.name == "big_plant") || (m.name == "lamp" && it.name == "floor_lamp") }
            if (list.isEmpty()) continue
            val ord = when { has(pp, "dusra", "dusri", "doosra", "second", "2nd") -> 1; has(pp, "teesra", "teesri", "third", "3rd") -> 2; has(pp, "last", "aakhri", "akhri") -> list.size - 1; else -> 0 }
            return (list.getOrNull(ord) ?: list[0]).id
        }
        s.objects.firstOrNull { pp.contains(" " + it.label.lowercase() + " ") || pp.contains(" " + it.id.replace('_', ' ') + " ") }?.let { return it.id }
        if (SELF.any { pp.contains(" $it ") } || selected != null) return selected
        return null
    }

    private fun amount(p: String): Double = when {
        Regex("(\\d+) ?(cm|centimeter|inch)").containsMatchIn(p) -> Regex("(\\d+) ?(cm|centimeter|inch)").find(p)!!.let { it.groupValues[1].toDouble() * (if (it.groupValues[2] == "inch") 2.54 else 1.0) }
        Regex("(\\d+(?:\\.\\d+)?) ?(m|meter|metre)\\b").containsMatchIn(p) -> Regex("(\\d+(?:\\.\\d+)?) ?(m|meter|metre)\\b").find(p)!!.groupValues[1].toDouble() * 100
        has(" $p ", "thoda", "thodi", "little", "bit", "zara", "slightly", "halka") -> -0.5
        has(" $p ", "bahut", "zyada", "jyada", "kaafi", "much", "lot", "far", "poora") -> -2.0
        else -> -1.0   // negative = multiples of the default step
    }

    private fun colorIn(p: String): String? { val w = p.split(' ')
        for (x in w) SceneCatalog.COLORS[x]?.let { return it }
        Regex("#([0-9a-f]{6})").find(p)?.let { return "#" + it.groupValues[1] }
        return null }

    fun parseOne(part: String, s: Scene3D.Scene, selected: String?): SceneCmd? {
        val p = " $part "
        val color = colorIn(part)
        // mood / time of day: "raat se din karo" -> the word after "se"
        val seTo = Regex(" se ([a-z]+) (karo|kar|kardo|kar do|bana|banao|ho|me|mein|wala)? ").find(p)?.groupValues?.get(1)?.let { moodWord(it) }
        val moodWords = part.split(' ').mapNotNull { moodWord(it) }
        val isLightCmd = LIGHT.any { p.contains(" $it ") } && SceneCatalog.mentions(part).none { it.name in setOf("lamp", "floor_lamp", "streetlamp") && !p.contains(" light ") }
        if (seTo != null) return SceneCmd.Mood(seTo)
        if (moodWords.isNotEmpty() && (has(p, "karo", "kar", "kardo", "bana", "banao", "mode", "wala", "time", "kr", "ho", "make", "set", "jao", "lao") || part.split(' ').size <= 2) && SceneCatalog.mentions(part).none { it.name in setOf("moon", "sun") })
            return SceneCmd.Mood(moodWords.last())
        // camera move
        if (has(p, "camera", "video", "shot")) { when { has(p, "orbit", "360", "gol", "chakkar") -> return SceneCmd.CameraMove("orbit"); has(p, "push", "zoom") -> return SceneCmd.CameraMove("push")
            has(p, "fly", "udte", "udta", "fly through") -> return SceneCmd.CameraMove("fly"); has(p, "top", "upar se", "top down") -> return SceneCmd.CameraMove("top") } }
        // lights
        if (isLightCmd) {
            if (color != null) return SceneCmd.LightColor(color)
            if (has(p, "tez", "bright", "zyada", "jyada", "badhao", "full", "brighter", "increase", "high")) return SceneCmd.LightLevel(1.4)
            if (has(p, "kam", "dim", "halki", "halka", "dheemi", "dheere", "low", "decrease", "ghatao", "band", "off")) return SceneCmd.LightLevel(if (has(p, "band", "off")) 0.25 else 0.7)
        }
        // add
        val addVerb = ADD.any { p.contains(" $it ") } || has(p, "aur ek", "one more", "ek aur") || Regex("^ ?(ek|a|an|one|do|two|teen|three|\\d+) [a-z ]+ (bhi )?(chahiye|lagao|daalo|dalo|add|rakho)").containsMatchIn(part)
        val ms = SceneCatalog.mentions(part)
        if (addVerb && !REMOVE.any { p.contains(" $it ") }) {
            // "desk pe lamp rakho": the object is the mention that is NOT followed by pe/par/upar
            val onWord = Regex(" ([a-z]+) (pe|par|ke upar|pr|on) ").find(p)?.groupValues?.get(1)
            val onObj = onWord?.let { w -> SceneCatalog.resolve(w)?.second }?.let { n -> s.objects.firstOrNull { it.name == n }?.id }
            val m = ms.firstOrNull { onObj == null || SceneCatalog.resolve(it.word)?.second != s.obj(onObj)?.name } ?: ms.firstOrNull()
            if (m != null && !(has(p, "copy", "duplicate") )) return SceneCmd.Add(m.name, m.count.coerceIn(1, 5), color, onObj)
        }
        val tgt = target(part, s, selected)
        if (has(p, "copy", "duplicate", "clone", "ek aur aisa", "same ek aur")) return SceneCmd.Duplicate(tgt)
        if (REMOVE.any { p.contains(" $it ") }) return SceneCmd.Remove(tgt)
        // text
        Regex("(?:likho|likh do|likhdo|write|naam|text) ?['\"]?([a-z0-9 ]{1,14})['\"]? ?(?:likho|likh do|kar do|karo)?").let { r ->
            val m1 = Regex(" (?:pe|par|mein|me) ([a-z0-9 ]{1,14}) (?:likho|likh do|likhdo|likh)").find(p)
            val m2 = Regex(" (?:naam|text|likho) ([a-z0-9]{1,14}) (?:karo|kar do|rakho|likho)").find(p)
            val t = (m1 ?: m2)?.groupValues?.get(1)?.trim()?.removePrefix("logo ")?.removePrefix("text ")
            if (t != null && t.isNotBlank() && r.pattern.isNotEmpty()) { val logoT = s.objects.firstOrNull { it.kind == "logo" || it.kind == "text" }?.id
                return SceneCmd.Text(if (tgt != null && s.obj(tgt)?.kind in setOf("logo", "text")) tgt else logoT, t.uppercase()) }
        }
        if (has(p, "hawa mein", "hawa me", "float", "floating", "udao", "uda do", "levitate")) return SceneCmd.Float(tgt, !has(p, "mat", "nahi", "band", "stop", "neeche rakho"))
        if (has(p, "ghumta", "ghoomta", "spin", "spinning", "ghumte", "ghoomte", "rotate karta")) return SceneCmd.Spin(tgt, !has(p, "mat", "nahi", "band", "stop", "roko"))
        if (BIG.any { p.contains(" $it ") }) return SceneCmd.Scale(tgt, if (has(p, "double", "do guna", "2 guna", "dugna")) 2.0 else if (has(p, "thoda", "thodi", "zara")) 1.15 else if (has(p, "bahut", "zyada", "kaafi")) 1.7 else 1.3)
        if (SMALL.any { p.contains(" $it ") }) return SceneCmd.Scale(tgt, if (has(p, "aadha", "half")) 0.5 else if (has(p, "thoda", "thodi", "zara")) 0.87 else if (has(p, "bahut", "zyada", "kaafi")) 0.55 else 0.75)
        if (has(p, "double", "do guna", "dugna")) return SceneCmd.Scale(tgt, 2.0)
        if (has(p, "aadha", "half")) return SceneCmd.Scale(tgt, 0.5)
        if (ROT.any { p.contains(" $it ") }) {
            val deg = Regex("(\\d{1,3}) ?(degree|deg|digri)?").find(part)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: if (has(p, "ulta", "ulti", "peeche ki taraf", "piche ki taraf", "back side", "around")) 180.0 else 45.0
            return SceneCmd.Rotate(tgt, if (LEFT.any { p.contains(" $it ") }) deg else -deg)
        }
        // move
        val amt = amount(part)
        var dx = 0.0; var dy = 0.0; var dz = 0.0
        if (LEFT.any { p.contains(" $it ") }) dx = -1.0
        if (RIGHT.any { p.contains(" $it ") }) dx = 1.0
        if (FWD.any { p.contains(" $it ") }) dz = 1.0
        if (BACK.any { p.contains(" $it ") }) dz = -1.0
        if (UP.any { p.contains(" $it ") }) dy = 1.0
        if (DOWN.any { p.contains(" $it ") }) dy = -1.0
        if (dx != 0.0 || dy != 0.0 || dz != 0.0) return SceneCmd.Move(tgt, dx, dy, dz, amt)
        if (color != null && (COLOR_VERB.any { p.contains(" $it ") } || part.split(' ').size <= 3)) return SceneCmd.Color(tgt, color)
        if (has(p, "select", "chuno", "dikhao", "focus") && tgt != null) return SceneCmd.Select(tgt)
        return null
    }

    // ------------------------------------------------------------------ apply
    class Result(val ok: Boolean, val say: String, val selected: String?)

    /** Applies [c]; [camYawDeg] = viewer camera azimuth so "left" means left on screen. Repairs the scene afterwards. */
    fun apply(s: Scene3D.Scene, c: SceneCmd, selected: String?, camYawDeg: Double = 0.0): Result {
        fun need(t: String?): Scene3D.Obj? = t?.let { s.obj(it) }
        val r: Result = when (c) {
            is SceneCmd.Move -> { val o = need(c.target) ?: return noTarget()
                val step = if (c.amount > 0) c.amount else -c.amount * max(15.0, 0.3 * max(o.size[0], o.size[2]) * o.scale).coerceAtMost(150.0)
                val a = Math.toRadians(camYawDeg)
                // screen-right = (cos a, -sin a), towards camera = (sin a, cos a) for a camera at azimuth a around the y axis
                val wx = c.dx * cos(a) + c.dz * sin(a); val wz = -c.dx * sin(a) + c.dz * cos(a)
                o.pos[0] += wx * step; o.pos[2] += wz * step
                s.objects.filter { it.on == o.id }.forEach { ch -> ch.pos[0] += wx * step; ch.pos[2] += wz * step }
                if (c.dy > 0) { o.floating = true; o.pos[1] += step; o.on = null }
                if (c.dy < 0) { o.pos[1] = max(0.0, o.pos[1] - step); if (o.pos[1] < 5 || o.on != null) o.floating = false }
                Result(true, "${o.label} ${dirWord(c)} kar diya", o.id) }
            is SceneCmd.Remove -> { val o = need(c.target) ?: return noTarget(); s.objects.remove(o)
                s.objects.filter { it.on == o.id }.forEach { it.on = null }
                Result(true, "${o.label} hata diya", null) }
            is SceneCmd.Color -> { val o = need(c.target) ?: return noTarget(); o.color = c.color; Result(true, "${o.label} ka colour badal diya", o.id) }
            is SceneCmd.Scale -> { val o = need(c.target) ?: return noTarget(); o.scale = (o.scale * c.factor).coerceIn(0.05, 20.0)
                Result(true, "${o.label} ${if (c.factor > 1) "bada" else "chhota"} kar diya", o.id) }
            is SceneCmd.Rotate -> { val o = need(c.target) ?: return noTarget(); o.rotY = ((o.rotY + c.degrees) % 360 + 360) % 360; Result(true, "${o.label} ghuma diya", o.id) }
            is SceneCmd.Duplicate -> { val o = need(c.target) ?: return noTarget()
                if (s.objects.size >= Scene3D.MAX_OBJECTS) return Result(false, "Phone ke liye ${Scene3D.MAX_OBJECTS} cheezon tak hi rakhta hoon", selected)
                val n = o.copy(newId(s, o.name)); n.label = SceneCatalog.label(o.name) + " " + (s.objects.count { it.name == o.name } + 1)
                n.pos[0] += o.size[0] * o.scale + 10; s.objects.add(n); Result(true, "${o.label} ki copy bana di", n.id) }
            is SceneCmd.Add -> {
                val room = Scene3D.MAX_OBJECTS - s.objects.size
                if (room <= 0) return Result(false, "Phone ke liye ${Scene3D.MAX_OBJECTS} cheezon tak hi rakhta hoon, pehle kuch hatao", selected)
                val (kind, canon) = SceneCatalog.resolve(c.name) ?: return Result(false, "Ye cheez abhi nahi bana sakta", selected)
                var lastId: String? = null
                val support = c.on?.let { s.obj(it) } ?: if (canon in setOf("laptop", "lamp", "monitor", "keyboard", "phone", "cup", "bottle", "book", "pen", "headphones", "speaker", "clock"))
                    s.objects.firstOrNull { it.name == "desk" || it.name == "table" } else null
                repeat(c.count.coerceAtMost(room)) { k ->
                    val o = Scene3D.Obj(newId(s, canon), kind, canon, SceneCatalog.label(canon)); o.color = c.color
                    if (kind == "logo" || kind == "text") o.text = "Friday"
                    Scene3D.measure(o)
                    if (support != null) { o.on = support.id; o.pos = doubleArrayOf(support.pos[0] + (k - 0.5) * 20, 0.0, support.pos[2]) }
                    else { val b = Scene3D.bounds(s, true); o.pos = doubleArrayOf((b[0] + b[3]) / 2 + (k * 1.3 - 0.5) * o.size[0], 0.0, b[5] + o.size[2] / 2 + 15) }
                    if (canon in setOf("planet", "moon", "asteroid", "sun")) { o.floating = true; o.pos[1] = 120.0 }
                    s.objects.add(o); lastId = o.id }
                Result(true, "${SceneCatalog.label(canon)}${if (c.count > 1) " x${c.count}" else ""} add kar diya", lastId) }
            is SceneCmd.Float -> { val o = need(c.target) ?: return noTarget(); o.floating = c.on; if (c.on) { o.on = null; o.pos[1] = max(o.pos[1], 60.0) }
                Result(true, if (c.on) "${o.label} hawa mein" else "${o.label} wapas neeche", o.id) }
            is SceneCmd.Spin -> { val o = need(c.target) ?: return noTarget(); o.spin = c.on; Result(true, if (c.on) "${o.label} ab ghoomega" else "${o.label} ruk gaya", o.id) }
            is SceneCmd.Text -> { val o = need(c.target) ?: return Result(false, "Scene mein koi logo/text nahi hai", selected); o.text = c.text; Result(true, "Text ab \"${c.text}\"", o.id) }
            is SceneCmd.Mood -> { applyMood(s, c.mood); Result(true, when (c.mood) { "day" -> "Din kar diya ☀️"; "night" -> "Raat kar di 🌙"; "sunset" -> "Shaam wala look"; "space" -> "Space mein le aaya"; else -> "Studio look" }, selected) }
            is SceneCmd.LightColor -> { s.lights.filter { it.type != "ambient" && it.type != "hemi" }.ifEmpty { s.lights }.forEach { it.color = c.color }; Result(true, "Light ka colour badal diya", selected) }
            is SceneCmd.LightLevel -> { s.lights.forEach { it.intensity = (it.intensity * c.factor).coerceIn(0.05, 8.0) }; Result(true, if (c.factor > 1) "Light tez kar di" else "Light kam kar di", selected) }
            is SceneCmd.CameraMove -> { s.camera.move = c.move; Result(true, "Camera move: ${SceneCamera.LABELS[c.move] ?: c.move}", selected) }
            is SceneCmd.Select -> { val o = need(c.target) ?: return noTarget(); Result(true, "${o.label} select kiya", o.id) }
        }
        val keepCam = s.camera.move
        Scene3D.validateAndRepair(s); s.camera.move = keepCam
        return Result(r.ok, r.say, r.selected?.takeIf { s.obj(it) != null })
    }
    private fun noTarget() = Result(false, "Kis cheez ko? Pehle us pe tap karo ya naam bolo", null)
    private fun dirWord(c: SceneCmd.Move) = when { c.dx < 0 -> "left"; c.dx > 0 -> "right"; c.dz > 0 -> "aage"; c.dz < 0 -> "peeche"; c.dy > 0 -> "upar"; else -> "neeche" }
    fun newId(s: Scene3D.Scene, base: String): String { if (s.obj(base) == null) return base; var i = 2; while (s.obj("${base}_$i") != null) i++; return "${base}_$i" }

    /** Day / night / sunset / space / studio: sky + lights (room and objects stay). */
    fun applyMood(s: Scene3D.Scene, mood: String) {
        val room = s.room.walls
        val keepPoint = s.lights.firstOrNull { it.type == "point" }
        s.lights.clear(); s.mood = mood
        when (mood) {
            "night" -> { s.sky = Scene3D.Sky("night", "#050914", "#131c33", true, fog = if (room) 0.0 else 0.2)
                s.lights += Scene3D.Light("hemi", "#4a5f98", 0.35); s.lights += Scene3D.Light("directional", "#8aa6ff", 0.6, doubleArrayOf(150.0, 400.0, 300.0), true)
                s.lights += keepPoint?.apply { intensity = max(intensity, 2.0); shadow = false } ?: Scene3D.Light("point", "#ffc46b", 2.0, lampPos(s)) }
            "sunset" -> { s.sky = Scene3D.Sky("sunset", "#3b2a6b", "#ff9a5a", fog = if (room) 0.0 else 0.3)
                s.lights += Scene3D.Light("hemi", "#ffd2b0", 0.6); s.lights += Scene3D.Light("directional", "#ffaa66", 2.0, doubleArrayOf(600.0, 220.0, 300.0), true) }
            "space" -> { s.sky = Scene3D.Sky("space", "#02030a", "#1c1452", true); if (!room) s.ground = Scene3D.Ground("none", "#000000", 0.0)
                s.lights += Scene3D.Light("ambient", "#3a4a7a", 0.5); s.lights += Scene3D.Light("directional", "#ffffff", 2.4, doubleArrayOf(400.0, 200.0, 300.0), true)
                s.lights += Scene3D.Light("point", "#22e5ff", 1.4, doubleArrayOf(0.0, 150.0, 150.0)) }
            "studio" -> { s.sky = Scene3D.Sky("gradient", "#0b1220", "#26344d")
                s.lights += Scene3D.Light("hemi", "#bcd0ff", 0.7); s.lights += Scene3D.Light("directional", "#ffffff", 1.8, doubleArrayOf(300.0, 500.0, 400.0), true) }
            else -> { s.mood = "day"; s.sky = if (room) Scene3D.Sky("day", "#8ec5ff", "#e8f3ff") else Scene3D.Sky("day", "#5aa8ff", "#dff1ff", fog = 0.25)
                if (s.ground.type == "none") s.ground = Scene3D.Ground("grass", "#5f9c45", 6000.0)
                s.lights += Scene3D.Light("hemi", "#ffffff", 0.9); s.lights += Scene3D.Light("directional", "#fff2dc", 1.9, doubleArrayOf(400.0, 700.0, 300.0), true) }
        }
        if (room) s.room.color = when (mood) { "night" -> "#1c2333"; "sunset" -> "#5a4250"; "space" -> "#141a2e"; "studio" -> "#2a3140"; else -> "#e9e2d6" }
        s.objects.filter { it.name == "window" }.forEach { it.color = when (mood) { "night" -> "#1b2f5a"; "sunset" -> "#ff9a5a"; else -> "#bfe3ff" } }
    }
    private fun lampPos(s: Scene3D.Scene): DoubleArray = s.objects.firstOrNull { it.name == "lamp" || it.name == "floor_lamp" }
        ?.let { doubleArrayOf(it.pos[0], it.pos[1] + Scene3D.height(it) * 0.9, it.pos[2] + 10) } ?: doubleArrayOf(0.0, 220.0, 100.0)
}
