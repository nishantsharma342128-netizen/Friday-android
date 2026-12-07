package com.nishant.jarvis

import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/** v1.15: every object a scene can hold — template or prop — with Hinglish/English words and labels. */
object SceneCatalog {
    /** canonical name -> kind ("template" = Templates3D, "prop" = SceneProps) */
    val KINDS: Map<String, String> = LinkedHashMap<String, String>().apply {
        Templates3D.NAMES.forEach { put(it, "template") }
        SceneProps.NAMES.forEach { if (it != "text" && it != "logo") put(it, "prop") }
        put("text", "text"); put("logo", "logo")
    }
    /** Words (longest first when matching) -> canonical name. */
    val WORDS: List<Pair<String, String>> = listOf(
        "desk lamp" to "lamp", "table lamp" to "lamp", "study lamp" to "lamp", "floor lamp" to "floor_lamp", "street lamp" to "streetlamp", "street light" to "streetlamp",
        "lamp" to "lamp", "batti" to "lamp", "bulb" to "lamp", "laimp" to "lamp",
        "gaming chair" to "chair", "office chair" to "chair", "kursi" to "chair", "chair" to "chair", "stool" to "chair",
        "computer table" to "desk", "study table" to "desk", "work desk" to "desk", "desk" to "desk", "mez" to "desk", "mej" to "desk", "table" to "table", "dining table" to "table",
        "macbook" to "laptop", "laptop" to "laptop", "computer" to "monitor", "monitor" to "monitor", "tv" to "monitor", "television" to "monitor", "screen" to "monitor",
        "keyboard" to "keyboard", "headphones" to "headphones", "headphone" to "headphones", "headset" to "headphones",
        "mobile" to "phone", "phone" to "phone", "iphone" to "phone", "smartphone" to "phone",
        "coffee mug" to "cup", "mug" to "cup", "cup" to "cup", "chai" to "cup", "coffee" to "cup", "bottle" to "bottle", "botal" to "bottle",
        "book" to "book", "kitab" to "book", "kitaab" to "book", "diary" to "book", "pen" to "pen", "kalam" to "pen",
        "money plant" to "plant", "big plant" to "big_plant", "plant" to "plant", "paudha" to "plant", "paudhe" to "plant", "pauda" to "plant", "gamla" to "plant", "flower" to "plant", "phool" to "plant",
        "bed" to "bed", "palang" to "bed", "bistar" to "bed", "sofa" to "sofa", "couch" to "sofa", "rug" to "rug", "carpet" to "rug", "kaleen" to "rug", "dari" to "rug",
        "bookshelf" to "bookshelf", "book shelf" to "bookshelf", "almari" to "bookshelf", "shelf" to "bookshelf", "window" to "window", "khidki" to "window", "poster" to "poster", "painting" to "poster", "photo frame" to "poster",
        "speaker" to "speaker", "clock" to "clock", "ghadi" to "clock",
        "sports car" to "car", "car" to "car", "gaadi" to "car", "gadi" to "car", "lamborghini" to "car", "ferrari" to "car",
        "palm tree" to "palm", "palm" to "palm", "nariyal" to "palm", "coconut tree" to "palm", "pine tree" to "tree", "tree" to "tree", "ped" to "tree", "pedh" to "tree", "trees" to "tree",
        "bush" to "bush", "jhaadi" to "bush", "jhadi" to "bush", "house" to "house", "ghar" to "house", "makaan" to "house", "makan" to "house", "hut" to "house",
        "mountain" to "mountain", "mountains" to "mountain", "pahad" to "mountain", "pahaad" to "mountain", "parvat" to "mountain", "hill" to "mountain",
        "rock" to "rock", "pathar" to "rock", "patthar" to "rock", "umbrella" to "umbrella", "chhata" to "umbrella", "chata" to "umbrella", "bench" to "bench",
        "robot" to "robot", "rocket" to "rocket", "spaceship" to "rocket",
        "cube" to "cube", "dabba" to "cube", "box" to "cube", "sphere" to "sphere", "ball" to "sphere", "gola" to "sphere", "gend" to "sphere",
        "cone" to "cone", "cylinder" to "cylinder", "torus" to "torus", "ring" to "torus", "donut" to "torus", "pyramid" to "pyramid",
        "planet" to "planet", "grah" to "planet", "saturn" to "planet", "moon" to "moon", "chand" to "moon", "chaand" to "moon", "sun" to "sun", "suraj" to "sun", "sooraj" to "sun",
        "asteroid" to "asteroid", "logo" to "logo", "text" to "text")
        .sortedByDescending { it.first.length }

    private val LABELS = mapOf("floor_lamp" to "Floor lamp", "big_plant" to "Big plant", "streetlamp" to "Street lamp", "palm" to "Palm tree", "cup" to "Mug",
        "lamp" to "Lamp", "desk" to "Desk", "monitor" to "Monitor")
    fun label(name: String) = LABELS[name] ?: Spec3D.pretty(name)

    /** name or word -> (kind, canonical name) */
    fun resolve(word: String): Pair<String, String>? {
        val w = word.lowercase().trim().replace('_', ' ')
        if (w.isBlank()) return null
        val canon = w.replace(' ', '_')
        KINDS[canon]?.let { return it to canon }
        WORDS.firstOrNull { it.first == w }?.let { return KINDS[it.second]!! to it.second }
        if (canon == "mug") return "template" to "cup"
        WORDS.firstOrNull { w.contains(it.first) && it.first.length >= 3 }?.let { return KINDS[it.second]!! to it.second }
        return null
    }

    /** All object mentions in a sentence, in order, with counts ("do ped", "3 trees"). */
    data class Mention(val name: String, val count: Int, val at: Int, val word: String)
    private val NUM = mapOf("ek" to 1, "one" to 1, "a" to 1, "do" to 2, "two" to 2, "teen" to 3, "three" to 3, "char" to 4, "chaar" to 4, "four" to 4,
        "paanch" to 5, "panch" to 5, "five" to 5, "chhe" to 6, "six" to 6, "kuch" to 3, "bahut" to 5, "many" to 5, "some" to 3)
    fun mentions(text: String): List<Mention> {
        val p = " " + norm(text) + " "
        val taken = BooleanArray(p.length); val out = ArrayList<Mention>()
        for ((w, n) in WORDS) {
            var i = p.indexOf(" $w ")
            while (i >= 0) {
                val s = i + 1; val e = s + w.length
                if ((s until e).none { taken[it] }) {
                    for (k in s until e) taken[k] = true
                    val before = p.substring(0, s).trim().split(' ').lastOrNull() ?: ""
                    val cnt = before.toIntOrNull()?.coerceIn(1, 8) ?: NUM[before] ?: if (w.endsWith("s") && w != "glass" && !w.endsWith("ss") && n != "headphones") 3 else 1
                    out.add(Mention(n, cnt, s, w))
                }
                i = p.indexOf(" $w ", i + 1)
            }
        }
        return out.sortedBy { it.at }
    }
    fun norm(t: String) = t.lowercase().replace(Regex("[^a-z0-9\\u0900-\\u097F ]+"), " ").replace(Regex("\\s+"), " ").trim()

    val COLORS = linkedMapOf("red" to "#c8102e", "laal" to "#c8102e", "lal" to "#c8102e", "blue" to "#1f6fd1", "neela" to "#1f6fd1", "nila" to "#1f6fd1", "neeli" to "#1f6fd1",
        "black" to "#16181c", "kaala" to "#16181c", "kala" to "#16181c", "kaali" to "#16181c", "white" to "#f2f2f0", "safed" to "#f2f2f0", "green" to "#2e9b57", "hara" to "#2e9b57", "hari" to "#2e9b57",
        "yellow" to "#f2c230", "peela" to "#f2c230", "peeli" to "#f2c230", "orange" to "#f07c1e", "pink" to "#f27aa6", "gulabi" to "#f27aa6", "purple" to "#7b3fd0", "baingani" to "#7b3fd0",
        "grey" to "#8a9097", "gray" to "#8a9097", "silver" to "#c9ccd1", "gold" to "#d4af37", "sunehra" to "#d4af37", "brown" to "#7a4a2a", "bhura" to "#7a4a2a",
        "cyan" to "#22e5ff", "teal" to "#14b8a6", "warm" to "#ffc27a", "cool" to "#9ad4ff", "neon" to "#39ff14")
}

/**
 * v1.15 LOCAL scene composer: no network, no quota. Reads the Hinglish prompt for a setting (night room, day room, space,
 * beach, outdoor, mountains, studio) and objects, adds what the setting implies (a desk scene gets a chair, a space scene gets
 * planets…) and lays everything out with simple rules (desk-top items spread across the desk, floor items around it, outdoor
 * things in rings). The result then goes through Scene3D.validateAndRepair like any Gemini scene.
 */
object SceneCompose {
    var lastReport: Scene3D.Report? = null
    enum class Setting { NIGHT_ROOM, DAY_ROOM, SPACE, BEACH, OUTDOOR, MOUNTAINS, CITY, STUDIO }
    private val DESK_TOP = setOf("laptop", "lamp", "monitor", "keyboard", "phone", "cup", "bottle", "book", "pen", "plant", "headphones", "speaker", "clock")
    private val INDOOR = setOf("desk", "table", "bed", "sofa", "bookshelf", "chair", "rug", "window", "poster", "floor_lamp", "laptop", "monitor", "keyboard", "lamp")
    private val OUTDOOR = setOf("tree", "palm", "house", "car", "mountain", "bush", "rock", "bench", "streetlamp", "umbrella")

    fun has(p: String, vararg w: String) = w.any { p.contains(" $it ") }

    fun setting(prompt: String, names: Set<String>): Setting {
        val p = " " + SceneCatalog.norm(prompt) + " "
        val night = has(p, "raat", "night", "andhera", "andhere", "dark", "neon", "moonlight", "chandni")
        return when {
            has(p, "space", "antariksh", "galaxy", "universe", "brahmand", "cosmos", "stars", "taare", "taron", "aasman", "orbit") || names.any { it in setOf("planet", "asteroid") } -> Setting.SPACE
            has(p, "beach", "samundar", "samudra", "sea", "ocean", "island", "kinara", "tapu") || "palm" in names || "umbrella" in names -> Setting.BEACH
            has(p, "room", "kamra", "kamre", "kamara", "bedroom", "office", "studio room", "ghar ke andar", "setup", "workspace") || names.any { it in INDOOR } ->
                if (night) Setting.NIGHT_ROOM else Setting.DAY_ROOM
            has(p, "pahad", "pahaad", "mountain", "mountains", "hills", "parvat", "himalaya") -> Setting.MOUNTAINS
            has(p, "park", "garden", "bagicha", "jungle", "forest") -> Setting.OUTDOOR
            has(p, "city", "sheher", "shahar", "street", "sadak", "road", "gali") && !has(p, "street lamp", "street light") || has(p, "city", "sheher", "shahar") -> Setting.CITY
            has(p, "outdoor", "bahar", "baahar", "park", "garden", "bagicha", "jungle", "forest", "van", "village", "gaon", "field", "khet") || names.any { it in OUTDOOR } -> Setting.OUTDOOR
            else -> Setting.STUDIO
        }
    }

    private fun quoted(prompt: String): String? = Regex("[\"“'‘]([^\"”'’]{1,16})[\"”'’]").find(prompt)?.groupValues?.get(1)?.trim()
    private fun logoText(prompt: String): String {
        quoted(prompt)?.let { return it }
        val p = SceneCatalog.norm(prompt)
        Regex("([a-z0-9]+) (?:ka |ki |wala |wali )?(?:logo|naam|name|text)").find(p)?.groupValues?.get(1)?.let { w ->
            if (w !in setOf("ek", "a", "floating", "3d", "bada", "chhota", "glowing", "mera", "apna", "the", "my")) return w.uppercase() }
        Regex("(?:logo|naam|name|text) ([a-z0-9]+)").find(p)?.groupValues?.get(1)?.let { w -> if (w !in setOf("ka", "ki", "ke", "banao", "bana", "wala", "do", "hai", "mein", "me")) return w.uppercase() }
        return "Friday"
    }
    private fun colorNear(prompt: String, word: String): String? {
        val p = SceneCatalog.norm(prompt).split(' '); val i = p.indexOfFirst { it == word.split(' ').first() }
        if (i < 0) return null
        for (k in listOf(i - 1, i - 2, i + 1, i + 2)) { val c = p.getOrNull(k)?.let { SceneCatalog.COLORS[it] }; if (c != null) return c }
        return null
    }

    fun compose(prompt: String): Scene3D.Scene {
        val ms = SceneCatalog.mentions(prompt)
        val names = ms.map { it.name }.toMutableSet()
        val st = setting(prompt, names)
        val p = " " + SceneCatalog.norm(prompt) + " "
        val s = Scene3D.Scene(title(prompt, st)); s.prompt = prompt.trim(); s.source = "local"
        dress(s, st, p)
        // wanted objects with counts
        val want = ArrayList<Triple<String, Int, String?>>()   // name, count, color
        for (m in ms) { val ex = want.indexOfFirst { it.first == m.name }
            val col = colorNear(prompt, m.word)
            if (ex >= 0) want[ex] = Triple(m.name, maxOf(want[ex].second, m.count), want[ex].third ?: col) else want.add(Triple(m.name, m.count, col)) }
        fun add(n: String, c: Int = 1) { if (want.none { it.first == n }) want.add(Triple(n, c, null)) }
        // what a setting implies
        val anyDeskThing = want.any { it.first in DESK_TOP && it.first != "plant" }
        if ((st == Setting.NIGHT_ROOM || st == Setting.DAY_ROOM) && (anyDeskThing || has(p, "setup", "workspace", "office", "study", "padhai", "gaming")) && want.none { it.first == "desk" || it.first == "table" || it.first == "bed" }) want.add(0, Triple("desk", 1, null))
        if (has(p, "setup", "workspace", "gaming", "office", "study", "padhai") && want.any { it.first == "desk" }) { add("laptop"); add("lamp"); add("plant"); add("chair") }
        if (want.any { it.first == "monitor" }) want.removeAll { it.first == "laptop" && ms.none { m -> m.name == "laptop" } }
        if (want.any { it.first == "desk" || it.first == "table" } && want.none { it.first == "chair" } && (st == Setting.NIGHT_ROOM || st == Setting.DAY_ROOM)) add("chair")
        if (st == Setting.NIGHT_ROOM) { add("window"); if (want.none { it.first == "lamp" || it.first == "floor_lamp" }) add("lamp") }
        if (st == Setting.DAY_ROOM && want.size <= 3) add("window")
        if ((st == Setting.NIGHT_ROOM || st == Setting.DAY_ROOM) && want.size < 6) add("rug")
        if (st == Setting.SPACE) { if (want.none { it.first == "planet" }) add("planet"); add("moon"); if (want.size < 4) add("asteroid", 3)
            if (has(p, "logo", "naam", "name", "text", "jarvis") && want.none { it.first == "logo" || it.first == "text" }) want.add(0, Triple("logo", 1, null)) }
        if (st == Setting.BEACH) { if (want.none { it.first == "palm" }) add("palm", 2); add("umbrella"); add("rock") }
        if (st == Setting.OUTDOOR) { if (want.none { it.first == "tree" || it.first == "palm" }) add("tree", 3); add("bush", 2); if (want.size < 5) add("rock") }
        if (st == Setting.MOUNTAINS) { want.removeAll { it.first == "mountain" }; want.add(Triple("mountain", 3, null)); if (want.none { it.first == "tree" }) add("tree", 4) }
        if (st == Setting.CITY) { add("house", 2); add("streetlamp", 2); if (want.none { it.first == "car" }) add("car") }
        if (want.isEmpty()) want.add(Triple(if (has(p, "logo", "naam", "text")) "logo" else "cube", 1, null))
        val text = logoText(prompt)
        place(s, st, want, text)
        // the warm point light sits in the lamp's shade
        s.objects.firstOrNull { it.name == "lamp" || it.name == "floor_lamp" || it.name == "streetlamp" }?.let { l -> s.lights.firstOrNull { it.type == "point" }?.let { pl ->
            Scene3D.validateAndRepair(s); pl.pos = doubleArrayOf(l.pos[0], l.pos[1] + Scene3D.height(l) * 0.5, l.pos[2] + 22) } }
        if (st == Setting.SPACE || has(p, "floating", "hawa", "udta", "udte", "float")) s.objects.filter { it.name in setOf("logo", "text", "planet", "moon", "asteroid", "sun", "rocket", "cube", "sphere", "torus") }
            .forEach { it.floating = true; if (it.pos[1] < 40) it.pos[1] = if (it.name == "logo" || it.name == "text") 70.0 else 40.0 + (it.pos[2] % 60).let { v -> if (v < 0) -v else v } }
        if (has(p, "ghoom", "ghumta", "ghoomta", "spin", "rotating", "ghumte")) s.objects.filter { it.floating || it.name == "logo" }.forEach { it.spin = true }
        s.camera.move = when { has(p, "push", "zoom in", "paas") -> "push"; has(p, "fly", "udte hue", "fly through") -> "fly"; has(p, "top", "upar se") -> "top"; else -> "orbit" }
        lastReport = Scene3D.validateAndRepair(s)
        return s
    }

    private fun title(prompt: String, st: Setting): String {
        val t = prompt.trim().replace(Regex("(?i)^(jarvis[, ]*)?(ek |a )?(3d )?(scene )?(banao|bana do|create karo)?"), "").trim()
        return t.take(36).ifBlank { st.name.lowercase().replace('_', ' ') }.replaceFirstChar { it.uppercase() }
    }

    /** Sky, ground, room and lights for a setting (+ day/night/sunset overrides). */
    fun dress(s: Scene3D.Scene, st: Setting, p: String) {
        val sunset = has(p, "sunset", "shaam", "sham", "dusk", "golden")
        s.lights.clear()
        when (st) {
            Setting.NIGHT_ROOM -> { s.mood = "night"; s.sky = Scene3D.Sky("night", "#050914", "#131c33", true); s.ground = Scene3D.Ground("wood", "#4a3526", 600.0)
                s.room = Scene3D.Room(true, "#1c2333", 520.0, 440.0, 280.0)
                s.lights += Scene3D.Light("hemi", "#5a6fa8", 0.35); s.lights += Scene3D.Light("point", "#ffc46b", 2.2, doubleArrayOf(-40.0, 120.0, 0.0))
                s.lights += Scene3D.Light("directional", "#7d9cff", 0.5, doubleArrayOf(150.0, 320.0, 300.0), true) }
            Setting.DAY_ROOM -> { s.mood = "day"; s.sky = Scene3D.Sky("day", "#8ec5ff", "#e8f3ff"); s.ground = Scene3D.Ground("wood", "#a77b55", 600.0)
                s.room = Scene3D.Room(true, "#e9e2d6", 520.0, 440.0, 280.0)
                s.lights += Scene3D.Light("hemi", "#ffffff", 0.9); s.lights += Scene3D.Light("directional", "#fff2dc", 1.8, doubleArrayOf(250.0, 400.0, 300.0), true) }
            Setting.SPACE -> { s.mood = "space"; s.sky = Scene3D.Sky("space", "#02030a", "#1c1452", true); s.ground = Scene3D.Ground("none", "#000000", 0.0); s.room = Scene3D.Room(false)
                s.lights += Scene3D.Light("ambient", "#3a4a7a", 0.5); s.lights += Scene3D.Light("directional", "#ffffff", 2.4, doubleArrayOf(400.0, 200.0, 300.0), true)
                s.lights += Scene3D.Light("point", "#22e5ff", 1.6, doubleArrayOf(0.0, 120.0, 120.0)) }
            Setting.BEACH -> { s.mood = if (sunset) "sunset" else "day"; s.sky = if (sunset) Scene3D.Sky("sunset", "#3b2a6b", "#ff9a5a") else Scene3D.Sky("day", "#4aa3ff", "#d9f0ff")
                s.ground = Scene3D.Ground("sand", "#e9d29a", 3000.0); s.room = Scene3D.Room(false)
                s.lights += Scene3D.Light("hemi", "#ffffff", 0.8); s.lights += Scene3D.Light("directional", if (sunset) "#ffb070" else "#fff6e0", 2.0, doubleArrayOf(500.0, if (sunset) 200.0 else 700.0, -300.0), true) }
            Setting.OUTDOOR, Setting.MOUNTAINS, Setting.CITY -> { s.mood = if (sunset) "sunset" else "day"
                s.sky = if (sunset) Scene3D.Sky("sunset", "#3b2a6b", "#ff9a5a", fog = 0.3) else Scene3D.Sky("day", "#5aa8ff", "#dff1ff", fog = 0.25)
                s.ground = Scene3D.Ground(if (st == Setting.CITY) "concrete" else "grass", if (st == Setting.CITY) "#6b6f75" else "#5f9c45", 6000.0); s.room = Scene3D.Room(false)
                s.lights += Scene3D.Light("hemi", "#dfefff", 0.8); s.lights += Scene3D.Light("directional", if (sunset) "#ffb070" else "#fff4dc", 2.0, doubleArrayOf(600.0, if (sunset) 250.0 else 900.0, 400.0), true) }
            Setting.STUDIO -> { s.mood = "studio"; s.sky = Scene3D.Sky("gradient", "#0b1220", "#26344d"); s.ground = Scene3D.Ground("concrete", "#2a2f38", 1200.0); s.room = Scene3D.Room(false)
                s.lights += Scene3D.Light("hemi", "#bcd0ff", 0.7); s.lights += Scene3D.Light("directional", "#ffffff", 1.8, doubleArrayOf(300.0, 500.0, 400.0), true)
                s.lights += Scene3D.Light("point", "#22e5ff", 1.0, doubleArrayOf(-200.0, 150.0, -150.0)) }
        }
        if (has(p, "raat", "night") && st !in setOf(Setting.NIGHT_ROOM, Setting.SPACE)) SceneEdit.applyMood(s, "night")
    }

    /** Lays objects out by rules. */
    fun place(s: Scene3D.Scene, st: Setting, want: List<Triple<String, Int, String?>>, text: String) {
        val counts = HashMap<String, Int>()
        fun mk(name: String, color: String?): Scene3D.Obj {
            val (kind, canon) = SceneCatalog.resolve(name) ?: ("prop" to "cube")
            val n = (counts[canon] ?: 0) + 1; counts[canon] = n
            val o = Scene3D.Obj(if (n == 1) canon else "${canon}_$n", kind, canon, SceneCatalog.label(canon) + if (n > 1) " $n" else "")
            o.color = color; if (kind == "logo" || kind == "text") o.text = text
            s.objects.add(o); Scene3D.measure(o); return o
        }
        val room = st == Setting.NIGHT_ROOM || st == Setting.DAY_ROOM
        val desk = want.firstOrNull { it.first == "desk" || it.first == "table" }?.let { mk(it.first, it.third).apply { pos = doubleArrayOf(0.0, 0.0, if (room) -120.0 else 0.0) } }
        val bed = if (desk == null) want.firstOrNull { it.first == "bed" }?.let { mk("bed", it.third).apply { pos = doubleArrayOf(0.0, 0.0, -100.0) } } else null
        val top = desk ?: bed
        // desk-top items: spread along the desk, big things in the middle
        val onTop = if (top != null) want.filter { it.first in DESK_TOP } else emptyList()
        if (top != null && onTop.isNotEmpty()) {
            val items = ArrayList<Scene3D.Obj>()
            onTop.forEach { (n, c, col) -> repeat(c.coerceAtMost(3)) { items.add(mk(n, col)) } }
            val order = items.sortedByDescending { if (it.name == "laptop" || it.name == "monitor") 1e4 else it.size[0] }
            val w = top.size[0] * top.scale * 0.86; val d = top.size[2] * top.scale
            val slots = listOf(0.0, -0.36, 0.36, -0.2, 0.2, -0.42, 0.42, -0.1, 0.1, 0.3)
            order.forEachIndexed { i, o -> val sx = slots.getOrElse(i) { 0.0 }
                o.on = top.id
                val z = when (o.name) { "laptop", "keyboard" -> 0.08; "monitor", "lamp", "plant", "speaker", "clock" -> -0.25; "phone", "cup", "pen", "book" -> 0.25; else -> 0.0 } * d
                o.pos = doubleArrayOf(top.pos[0] + sx * w, 0.0, top.pos[2] + z)
                if (o.name == "lamp") { o.pos[0] = top.pos[0] - 0.4 * w; o.rotY = 30.0 }
                if (o.name == "plant") o.pos[0] = top.pos[0] + 0.4 * w }
        }
        // floor items
        val floorWant = want.filter { (n, _, _) -> !((n == "desk" || n == "table") && desk != null && n == desk.name) && !(n == "bed" && bed != null) && !(top != null && n in DESK_TOP) }
        var ring = 0
        for ((n, c, col) in floorWant) repeat(c.coerceAtMost(if (n == "mountain") 3 else 6)) { k ->
            val o = mk(n, col)
            when {
                n == "chair" && desk != null -> { o.pos = doubleArrayOf(desk.pos[0] - 10.0 + k * 70.0, 0.0, desk.pos[2] + 70.0); o.rotY = 180.0 }
                n == "window" && room -> { o.floating = true; o.pos = doubleArrayOf(110.0 - k * 230.0, 95.0, -s.room.d / 2 + 4.0) }
                n == "poster" && room -> { o.floating = true; o.pos = doubleArrayOf(-150.0 + k * 90.0, 120.0, -s.room.d / 2 + 3.0) }
                n == "clock" && room -> { o.floating = true; o.pos = doubleArrayOf(-60.0, 170.0, -s.room.d / 2 + 3.0) }
                n == "rug" -> o.pos = doubleArrayOf(0.0, 0.0, (desk?.pos?.get(2) ?: 0.0) + 70.0)
                n == "bed" && room -> { o.pos = doubleArrayOf(-s.room.w / 2 + 95.0, 0.0, -60.0); o.rotY = 90.0 }
                n == "sofa" && room -> { o.pos = doubleArrayOf(s.room.w / 2 - 70.0, 0.0, 30.0); o.rotY = -90.0 }
                n == "bookshelf" && room -> o.pos = doubleArrayOf(s.room.w / 2 - 60.0 - k * 95.0, 0.0, -s.room.d / 2 + 18.0)
                (n == "floor_lamp" || n == "big_plant" || n == "plant") && room -> o.pos = doubleArrayOf(if (k % 2 == 0) s.room.w / 2 - 50.0 else -s.room.w / 2 + 50.0, 0.0, -s.room.d / 2 + 50.0 + k * 40.0)
                n == "mountain" -> { o.pos = doubleArrayOf(-1400.0 + k * 1400.0, 0.0, -2600.0 - (k % 2) * 500.0); o.scale = 1.4 + (k % 2) * 0.5 }
                n == "sun" -> { o.floating = true; o.pos = doubleArrayOf(900.0, 900.0, -2500.0) }
                n == "moon" -> { o.floating = true; o.pos = if (st == Setting.SPACE) doubleArrayOf(240.0, 300.0, -520.0) else doubleArrayOf(-700.0, 900.0, -2400.0) }
                n == "planet" -> { o.floating = true; o.pos = doubleArrayOf(-210.0 + k * 470.0, 230.0 - k * 60.0, -420.0 - k * 120.0) }
                n == "asteroid" -> { o.floating = true; val a = 0.9 + k * 2.1; o.pos = doubleArrayOf(cos(a) * 230.0, 40.0 + k * 60.0, sin(a) * 150.0 - 40.0); o.scale = 0.45 + 0.2 * (k % 3) }
                n == "logo" || n == "text" -> { o.pos = doubleArrayOf(0.0, if (st == Setting.SPACE) 70.0 else 0.0, 0.0); o.scale = if (st == Setting.SPACE) 2.0 else 1.2 }
                n == "house" -> o.pos = doubleArrayOf(-40.0 + k * 1000.0, 0.0, -330.0 - k * 120.0)
                n == "car" -> { o.pos = doubleArrayOf(200.0 + k * 520.0, 0.0, 140.0); o.rotY = -25.0 }
                n == "streetlamp" -> o.pos = doubleArrayOf(-330.0 + k * 660.0, 0.0, 380.0)
                n == "palm" -> { o.pos = doubleArrayOf(-280.0 + k * 480.0, 0.0, -220.0 + (k % 2) * 140.0); o.rotY = k * 70.0 }
                n == "umbrella" -> o.pos = doubleArrayOf(60.0, 0.0, 110.0)
                n == "tree" -> { val ang = listOf(150.0, 30.0, 170.0, 10.0, 120.0, 60.0)[ring % 6]; val a = Math.toRadians(ang); val r = 400.0 + (ring / 6) * 220.0; ring++
                    o.pos = doubleArrayOf(cos(a) * r, 0.0, -sin(a) * r * 0.6 - 200.0); o.scale = 0.85 + (ring % 3) * 0.12 }
                n == "bush" || n == "rock" -> { val ang = listOf(200.0, -20.0, 160.0, 20.0, 250.0, -70.0)[ring % 6]; val a = Math.toRadians(ang); ring++; o.pos = doubleArrayOf(cos(a) * 380.0, 0.0, -sin(a) * 200.0 + 60.0) }
                else -> { // generic: arc in front of the centre
                    val idx = s.objects.size; val a = Math.toRadians(-60.0 + (idx % 7) * 20.0)
                    val r = if (room) 120.0 else 90.0 + o.size[0] * 0.6
                    o.pos = doubleArrayOf(sin(a) * r, 0.0, if (room) 40.0 + cos(a) * 30.0 else cos(a) * r * 0.4) }
            }
        }
    }
}

/** v1.15 voice/text intents for scenes (pure, unit-tested). */
object SceneIntent {
    /** "3D scene banao <x>" / "scene banao <x>" / "<x> ka 3d scene" -> x (null when it is not a scene request). */
    fun sceneRequest(text: String): String? {
        val t = SceneCatalog.norm(text)
        if (!Regex("\\b(3d )?(scene|seen|drishya)\\b").containsMatchIn(t)) return null
        if (Regex("\\b(video|reel|clip)\\b").containsMatchIn(t)) return null
        val m = Regex("^(?:jarvis )?(?:ek |a )?(?:3d )?(?:scene|seen) (?:banao|bana do|banado|create karo|create|bana|bnao|make)\\s*(.*)$").find(t)
        val body = m?.groupValues?.get(1) ?: t.replace(Regex("\\b(jarvis|ek|3d|scene|seen|banao|bana do|banado|bana|bnao|create karo|create|karo|ka|ki|ke|wala|wali|make)\\b"), " ")
        return body.replace(Regex("\\s+"), " ").trim()
    }
    /** "scene ka video banao" / "is scene ki reel banao". */
    fun isVideoRequest(text: String): Boolean { val t = " " + SceneCatalog.norm(text) + " "
        return Regex(" (scene|seen) ").containsMatchIn(t) && Regex(" (video|reel|clip|export) ").containsMatchIn(t) }
}
