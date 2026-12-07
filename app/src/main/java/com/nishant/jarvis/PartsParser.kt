package com.nishant.jarvis

/** v1.3: commands understood inside the 3D parts screen (voice or typed). target null = the selected part(s). */
sealed class PartCmd {
    object Explode : PartCmd()
    object Assemble : PartCmd()
    object ShowAll : PartCmd()
    object Unhide : PartCmd()
    object Undo : PartCmd()
    object Redo : PartCmd()
    object Save : PartCmd()
    object ResetView : PartCmd()
    data class Zoom(val zoomIn: Boolean) : PartCmd()
    data class Select(val target: String) : PartCmd()
    data class Color(val hex: String, val name: String, val target: String?) : PartCmd()
    data class Material(val kind: String, val target: String?) : PartCmd()
    data class Scale(val factor: Float, val target: String?) : PartCmd()
    /** dx/dy/dz in steps (1 step = 8% of the model size). */
    data class Move(val dx: Float, val dy: Float, val dz: Float, val target: String?) : PartCmd()
    data class Rotate(val axis: Char, val degrees: Float, val target: String?) : PartCmd()
    data class Hide(val target: String?) : PartCmd()
    data class Duplicate(val target: String?) : PartCmd()
    /** Free-form edit for Gemini: add a new part, or rebuild the target part(s). */
    data class AiEdit(val instruction: String, val target: String?, val add: Boolean) : PartCmd()
}

object PartsParser {
    val COLORS = linkedMapOf(
        "laal" to "#d81e1e", "lal" to "#d81e1e", "red" to "#d81e1e", "surkh" to "#d81e1e",
        "neela" to "#1e5bd8", "nila" to "#1e5bd8", "neeli" to "#1e5bd8", "neele" to "#1e5bd8", "blue" to "#1e5bd8",
        "aasmani" to "#4fb7ff", "asmani" to "#4fb7ff", "sky blue" to "#4fb7ff", "cyan" to "#00e5ff",
        "hara" to "#1fa64a", "hari" to "#1fa64a", "hare" to "#1fa64a", "green" to "#1fa64a",
        "peela" to "#f2c40f", "pila" to "#f2c40f", "peeli" to "#f2c40f", "peele" to "#f2c40f", "yellow" to "#f2c40f",
        "kaala" to "#111111", "kala" to "#111111", "kaali" to "#111111", "kali" to "#111111", "kaale" to "#111111", "black" to "#111111",
        "safed" to "#f4f4f4", "safaid" to "#f4f4f4", "white" to "#f4f4f4", "sufaid" to "#f4f4f4",
        "narangi" to "#ff7a12", "orange" to "#ff7a12", "santri" to "#ff7a12",
        "gulabi" to "#ff5fa8", "pink" to "#ff5fa8",
        "baingani" to "#7d3cc8", "jamuni" to "#7d3cc8", "purple" to "#7d3cc8", "violet" to "#7d3cc8",
        "bhura" to "#7a4a24", "bhoora" to "#7a4a24", "brown" to "#7a4a24",
        "grey" to "#8a8f96", "gray" to "#8a8f96", "sleti" to "#8a8f96", "silver" to "#c9ced6", "chandi" to "#c9ced6",
        "maroon" to "#7a0f1f", "navy" to "#14245c", "golden" to "#d4a017", "sunehra" to "#d4a017", "sunehri" to "#d4a017"
    )
    /** spoken word -> material kind understood by the viewer. */
    val MATERIALS = linkedMapOf(
        "chrome" to "chrome", "metal" to "metal", "metallic" to "metal", "steel" to "metal", "loha" to "metal", "lohe" to "metal",
        "shiny" to "chrome", "chamkila" to "chrome", "chamkeela" to "chrome",
        "glass" to "glass", "kaanch" to "glass", "kanch" to "glass", "transparent" to "glass", "sheeshe" to "glass",
        "matte" to "matte", "matt" to "matte", "mat" to "matte",
        "glow" to "glow", "glowing" to "glow", "neon" to "glow", "roshni" to "glow", "chamkao" to "glow", "light up" to "glow",
        "gold" to "gold", "sone" to "gold", "sona" to "gold",
        "wood" to "wood", "wooden" to "wood", "lakdi" to "wood", "lakadi" to "wood",
        "rubber" to "rubber", "plastic" to "plastic", "carbon fiber" to "carbon", "carbon fibre" to "carbon", "carbon" to "carbon"
    )

    private const val PRON = "(?:isko|isse|ise|iska|iski|iske|isku|isme|ismein|is|ye|yeh|ye wala|ye wali|yeh wala|this|it|selected|selected part|is part|is part ko|usko|use|uska|wo|woh)"
    private val PRON_RE = Regex("^$PRON$")
    private val DO = "(?:\\s+(?:karo|kar do|kardo|kar de|karna|kijiye|kariye|karke dikhao|do|de|please|na|jaldi))*"
    private val NOT_PARTS = Regex("(?:^|\\s)(?:3d|image|photo|pic|picture|tasveer|wallpaper|logo|drawing|youtube|whatsapp|email|mail|alarm|timer|weather|mausam|news|khabar|call|chehra|face|orb|gallery)(?:$|\\s)")

    private fun has(t: String, re: String) = Regex("(?:^|\\s)(?:$re)(?:$|\\s)").containsMatchIn(t)

    /** "isko parts mai convert kar do", "parts dikhao", "explode karo" (also used by the main parser to open parts mode). */
    fun isExplode(t: String): Boolean {
        if (has(t, "jodo|jod do|assemble|band karo|hatao")) return false
        if (Regex("^(?:$PRON\\s+)?(?:explode|explode karo|explode kar do|exploded view|exploded|alag alag karo|alag alag kar do|alag karo|break apart|khol ke dikhao|khol kar dikhao|tod ke dikhao|tod kar dikhao|split karo|split into parts)$").matches(t)) return true
        val p = Regex("(?:^|\\s)(?:parts|hisse|hisson|tukde|tukdon|pieces|components)(?:$|\\s)")
        if (!p.containsMatchIn(t)) return false
        if (Regex("(?:^|\\s)(?:part|parts)\\s+(?:number\\s+)?\\d").containsMatchIn(t)) return false
        return has(t, "convert|mai|mein|me|main|dikhao|dikha do|dikhaao|show|alag|break|split|todo|tod do|karo|kar do|explode|kholo|batao|view|mode|in")
    }

    fun parse(raw: String): PartCmd? {
        val hex = Regex("#?\\b([0-9a-fA-F]{6})\\b").find(raw)?.groupValues?.get(1)
        var t = CommandParser.clean(raw)
        if (t.isBlank()) return null
        if (NOT_PARTS.containsMatchIn(t) && !isExplode(t)) return null

        // ---- history
        if (Regex("^(?:undo|undo karo|undo kar do|wapas karo|wapas kar do|pichla wapas|pichla wapas karo|galti ho gayi|pehle jaisa karo|ctrl z|cancel last)$").matches(t)) return PartCmd.Undo
        if (Regex("^(?:redo|redo karo|redo kar do|phir se karo|dobara karo|wapas lagao)$").matches(t)) return PartCmd.Redo

        // ---- explode / assemble / views
        if (Regex("^(?:wapas jodo|wapas jod do|jodo|jod do|jod de|assemble|assemble karo|assemble kar do|parts jodo|parts jod do|sab jodo|sab jod do|join karo|combine karo|parts band karo|explode band karo|normal karo|wapas milao|ek kar do|ek karo)$").matches(t)) return PartCmd.Assemble
        if (isExplode(t)) return PartCmd.Explode
        if (Regex("^(?:sab dikhao|sabhi dikhao|sab kuch dikhao|show all|show everything|deselect|unselect|clear selection|selection hatao|selection clear karo|pura model dikhao|poora model dikhao|pura dikhao|poora dikhao|full model|full model dikhao|back to all|sab parts select karo)$").matches(t)) return PartCmd.ShowAll
        if (Regex("^(?:unhide|unhide all|sab wapas lao|hidden dikhao|hidden parts dikhao|chhupe hue dikhao|chupe hue dikhao|hataye hue wapas lao|hataya hua wapas lao|hidden wapas lao)$").matches(t)) return PartCmd.Unhide
        if (Regex("^(?:save|save karo|save kar do|save kardo|model save karo|glb save karo|export|export karo|export kar do|gallery mein save karo|gallery me save karo|edit save karo)$").matches(t)) return PartCmd.Save
        if (Regex("^(?:reset view|view reset karo|camera reset karo|camera reset|seedha dikhao|view seedha karo)$").matches(t)) return PartCmd.ResetView
        if (Regex("^(?:$PRON\\s+)?(?:zoom in|zoom karo|zoom kar do|paas lao|paas dikhao|kareeb lao|kareeb dikhao|aur paas|bada dikhao)$").matches(t)) return PartCmd.Zoom(true)
        if (Regex("^(?:$PRON\\s+)?(?:zoom out|door karo|door le jao|door dikhao|chhota dikhao)$").matches(t)) return PartCmd.Zoom(false)

        // ---- select
        Regex("^(?:part|hissa|piece)\\s+(?:number\\s+|no\\s+)?(\\w+)(?:\\s+(?:select karo|select kar do|select|dikhao|dikha do|chuno|pe zoom karo|par zoom karo|zoom karo|focus karo))?$").matchEntire(t)?.let {
            val n = it.groupValues[1].let { w -> TextUtil.wordsToDigits(w) }
            if (n.toIntOrNull() != null) return PartCmd.Select("part " + n)
        }
        Regex("^(?:select|choose|chuno|focus on|zoom on|zoom into|show me)\\s+(?:the\\s+)?(.+)$").matchEntire(t)?.let { return PartCmd.Select(it.groupValues[1].trim()) }
        Regex("^(.+?)\\s+(?:ko\\s+|ka\\s+|ki\\s+|pe\\s+|par\\s+)?(?:select karo|select kar do|select kardo|select|chuno|choose karo|pe focus karo|par focus karo|focus karo|pe zoom karo|par zoom karo|ko zoom karo|zoom karo|dikhao|dikha do|dikhaao|akela dikhao)$").matchEntire(t)?.let {
            val tg = it.groupValues[1].trim()
            if (!PRON_RE.matches(tg) && tg !in setOf("sab", "sabhi", "pura", "poora", "model", "parts", "part", "kuch", "mujhe")) return PartCmd.Select(tg)
        }

        // split "<target> ko <rest>" / "<target> ka color <rest>"
        var target: String? = null
        var rest = t
        Regex("^(.+?)\\s+(?:ka|ki|ke)\\s+(?:color|colour|rang|size|material)\\s+(.+)$").matchEntire(t)?.let { target = it.groupValues[1]; rest = it.groupValues[2] }
            ?: Regex("^(.+?)\\s+ko\\s+(.+)$").matchEntire(t)?.let { target = it.groupValues[1]; rest = it.groupValues[2] }
            ?: Regex("^(?:isme se|ismein se|is mein se|isme|ismein)\\s+(.+)$").matchEntire(t)?.let { rest = it.groupValues[1] }
        target = target?.trim()?.let { if (PRON_RE.matches(it)) null else it }
        val leadPron = Regex("^$PRON\\s+").find(rest)
        if (leadPron != null) rest = rest.substring(leadPron.range.last + 1)

        // ---- color (local)
        val colorWord = COLORS.keys.firstOrNull { has(rest, Regex.escape(it)) }
        val matWord = MATERIALS.keys.firstOrNull { has(rest, Regex.escape(it)) }
        val colorVerb = has(rest, "karo|kar do|kardo|kar de|bana do|banao|bana de|rang|rang do|color|colour|paint|paint karo|kar|ho jaye|make|turn|wala|wali|me|mein|chahiye") || rest.split(" ").size <= 2
        if ((colorWord != null || hex != null) && colorVerb && !(matWord != null && colorWord == null && hex == null)) {
            val tg = target ?: run {
                val cw = colorWord ?: hex!!
                val before = rest.substringBefore(cw).trim().replace(Regex("\\s+(?:ka|ki|ke|ko)$"), "").trim()
                if (before.isEmpty() || PRON_RE.matches(before) || before in setOf("color", "rang", "colour", "make it", "make", "paint", "isse", "isko")) null else before
            }
            val h = if (hex != null) "#" + hex.lowercase() else COLORS[colorWord]!!
            return PartCmd.Color(h, colorWord ?: ("#" + hex!!.lowercase()), tg?.let { cleanTarget(it) })
        }
        // ---- material (local)
        if (matWord != null && has(rest, "ka|ki|ke|bana do|banao|bana de|karo|kar do|kardo|material|finish|jaisa|jaisi|wala|wali|lagao|laga do|make|kar|chahiye") || (matWord != null && rest.split(" ").size <= 2)) {
            val tg = target ?: run {
                val before = rest.substringBefore(matWord!!).trim().replace(Regex("\\s+(?:ka|ki|ke|ko)$"), "").trim()
                if (before.isEmpty() || PRON_RE.matches(before) || before in setOf("make it", "make")) null else before
            }
            return PartCmd.Material(MATERIALS[matWord]!!, tg?.let { cleanTarget(it) })
        }
        // ---- scale
        val scale = scaleFactor(rest)
        if (scale != null) {
            val tg = target ?: targetBefore(rest, Regex("(?:bada|badi|bade|chhota|chhoti|chhote|chota|choti|chote|bigger|smaller|big|small|large|larger|double|half|aadha|scale|\\d+(?:\\.\\d+)?\\s?(?:x|guna|times))"))
            return PartCmd.Scale(scale, tg)
        }
        // ---- rotate
        if (has(rest, "ghumao|ghuma do|ghuma de|ghumaao|rotate|rotate karo|rotate kar do|turn|mod do|modo|ulta karo|ulta kar do|palat do|palto|flip|flip karo")) {
            val n = TextUtil.wordsToDigits(rest)
            var deg = Regex("(-?\\d{1,3})\\s?(?:degree|degrees|deg|digri|°)?").find(n)?.groupValues?.get(1)?.toFloatOrNull() ?: 90f
            var axis = 'y'
            if (has(rest, "ulta|ulta karo|ulta kar do|palat do|palto|flip|flip karo|upside down")) { axis = 'x'; if (!Regex("\\d").containsMatchIn(n)) deg = 180f }
            Regex("(?:^|\\s)([xyz])\\s*(?:axis|aksh)").find(rest)?.let { axis = it.groupValues[1][0] }
            if (has(rest, "left|baaye|baye|bayen|ulti taraf|anticlockwise|anti clockwise")) deg = -deg
            val tg = target ?: targetBefore(rest, Regex("(?:\\d|ghum|rotat|turn|mod|ulta|palat|flip|left|right)"))
            return PartCmd.Rotate(axis, deg, tg)
        }
        // ---- move
        if (has(rest, "karo|kar do|kardo|le jao|le jaao|move|move karo|khiskao|khiska do|sarkao|sarka do|shift|shift karo|chalao|jao|lao|kar")) {
            var dx = 0f; var dy = 0f; var dz = 0f
            if (has(rest, "upar|oopar|ooper|uppar|up|upwards")) dy = 1f
            if (has(rest, "neeche|niche|nichay|down|downwards")) dy = -1f
            if (has(rest, "left|baaye|baye|bayen|baen|ulte haath")) dx = -1f
            if (has(rest, "right|daaye|daye|dayen|daen|seedhe haath")) dx = 1f
            if (has(rest, "aage|forward|front|samne|saamne")) dz = 1f
            if (has(rest, "peeche|piche|back|backward|backwards|pichhe")) dz = -1f
            if (dx != 0f || dy != 0f || dz != 0f) {
                val k = when { has(rest, "thoda|thodasa|thoda sa|little|bit|zara|halka") -> 0.5f; has(rest, "bahut|zyada|jyada|kaafi|much|lot|aur zyada") -> 2.5f; else -> 1f }
                val tg = target ?: targetBefore(rest, Regex("(?:upar|oopar|ooper|uppar|up|neeche|niche|down|left|baaye|baye|right|daaye|daye|aage|forward|front|peeche|piche|back|thoda|bahut|zyada|move|shift)"))
                return PartCmd.Move(dx * k, dy * k, dz * k, tg)
            }
        }
        // ---- hide / delete
        if (has(rest, "hatao|hata do|hata de|hataa do|delete|delete karo|delete kar do|remove|remove karo|remove kar do|nikalo|nikal do|nikaal do|mita do|mitao|chhupao|chhupa do|chupao|chupa do|hide|hide karo|gayab karo|gayab kar do")) {
            val tg = target ?: targetBefore(rest, Regex("(?:hatao|hata|delete|remove|nikal|nikaal|mita|chhupa|chupa|hide|gayab)"))
            return PartCmd.Hide(tg)
        }
        // ---- duplicate
        if (has(rest, "copy karo|copy kar do|copy|duplicate|duplicate karo|duplicate kar do|ek aur banao|ek aur bana do|clone|clone karo|ek aur lagao")) {
            val tg = target ?: targetBefore(rest, Regex("(?:ki copy|ka copy|copy|duplicate|ek aur|clone)"))
            return PartCmd.Duplicate(tg)
        }
        // ---- free-form AI edit (Gemini)
        val addWords = "add|add karo|add kar do|lagao|laga do|laga de|lagaao|daalo|daal do|dalo|dal do|attach|attach karo|chahiye|jod do|extra|naya|nayi|naye|aur ek|ek aur"
        val changeWords = "bana do|banao|bana de|badlo|badal do|badal de|change|change karo|replace|replace karo|convert|convert karo|redesign|upgrade|modify|improve|sudhar do|jaisa bana do|jaise bana do|make"
        val isAdd = has(t, addWords)
        val isChange = has(t, changeWords)
        if (isAdd || isChange) {
            val add = isAdd && !(target != null && isChange && !has(t, "add|add karo|add kar do|daalo|daal do|attach"))
            return PartCmd.AiEdit(raw.trim(), target?.let { cleanTarget(it) }, add)
        }
        return null
    }

    private val FILL = setOf("bahut", "thoda", "thodasa", "aur", "zyada", "jyada", "ek", "zara", "jara", "kaafi", "very", "more", "little", "bit", "a", "it", "isko", "ise")

    private fun cleanTarget(s: String) = s.replace(Regex("^(?:$PRON)\\s+"), "").replace(Regex("^(?:sare|saare|sab|sabhi|all|the)\\s+"), "").trim().ifBlank { null }

    /** Words before the verb, if they name a part ("wheel bada karo" -> "wheel"); pronouns -> null. */
    private fun targetBefore(rest: String, verb: Regex): String? {
        val m = verb.find(rest) ?: return null
        val before = rest.substring(0, m.range.first).trim().replace(Regex("\\s+(?:ka|ki|ke|ko|ek|aur|ko thoda|thoda)$"), "").trim()
        if (before.isEmpty() || PRON_RE.matches(before)) return null
        if (before.split(" ").all { it in FILL }) return null
        return cleanTarget(before)
    }

    fun scaleFactor(t: String): Float? {
        val n = TextUtil.wordsToDigits(t)
        Regex("(\\d+(?:\\.\\d+)?)\\s?(?:x|guna|gunaa|times)(?:$|\\s)").find(n)?.let { return it.groupValues[1].toFloatOrNull()?.coerceIn(0.1f, 10f) }
        val verb = has(t, "karo|kar do|kardo|kar de|bana do|banao|bana de|ho jaye|make|scale|kar") || t.split(" ").size <= 2
        if (!verb) return null
        if (has(t, "double|dugna|do guna|dogna")) return 2f
        if (has(t, "half|aadha|adha")) return 0.5f
        val strong = has(t, "bahut|zyada|jyada|kaafi|much|aur zyada")
        if (has(t, "bada|badi|bade|bigger|big|large|larger|scale up|enlarge|lamba|lambi")) return if (strong) 1.6f else 1.25f
        if (has(t, "chhota|chhoti|chhote|chota|choti|chote|smaller|small|scale down|shrink")) return if (strong) 0.6f else 0.8f
        return null
    }
}

/** v1.3: maps a spoken part name ("pahiya", "front left wheel", "part 3") to part indices. Pure Kotlin. */
object PartMatcher {
    private val SYN = mapOf(
        "pahiya" to "wheel", "pahiye" to "wheel", "pahiyon" to "wheel", "pahia" to "wheel", "chakka" to "wheel", "chakke" to "wheel",
        "tyre" to "wheel", "tyres" to "wheel", "tire" to "wheel", "tires" to "wheel", "wheels" to "wheel", "rims" to "rim",
        "sheesha" to "glass", "shisha" to "glass", "kaanch" to "glass", "khidki" to "window", "khidkiyan" to "window", "windows" to "window",
        "batti" to "light", "lights" to "light", "headlights" to "headlight", "taillights" to "taillight",
        "darwaza" to "door", "darwaze" to "door", "gate" to "door", "doors" to "door",
        "chhat" to "roof", "chat" to "roof", "chhath" to "roof",
        "pankh" to "wing", "pankhe" to "wing", "wings" to "wing", "par" to "wing",
        "pooch" to "tail", "poonch" to "tail", "punch" to "tail", "dum" to "tail",
        "sir" to "head", "sar" to "head", "aankh" to "eye", "aankhen" to "eye", "ankh" to "eye", "eyes" to "eye",
        "kaan" to "ear", "ears" to "ear", "naak" to "nose", "munh" to "mouth", "muh" to "mouth", "gardan" to "neck",
        "taang" to "leg", "taangen" to "leg", "pair" to "leg", "paon" to "leg", "legs" to "leg", "paer" to "leg",
        "haath" to "arm", "hath" to "arm", "arms" to "arm", "hands" to "hand", "pet" to "body", "dhancha" to "body",
        "kursi" to "seat", "seats" to "seat", "patta" to "leaf", "patte" to "leaf", "leaves" to "leaf", "tana" to "trunk",
        "deewar" to "wall", "diwar" to "wall", "walls" to "wall", "seedhi" to "stairs", "chimni" to "chimney",
        "parts" to "part", "front" to "front", "aage" to "front", "aagey" to "front", "peeche" to "rear", "piche" to "rear", "back" to "rear",
        "baaya" to "left", "baye" to "left", "bayan" to "left", "daaya" to "right", "daye" to "right", "dayan" to "right",
        "upar" to "top", "neeche" to "bottom", "propellers" to "propeller", "blades" to "blade", "mirrors" to "mirror"
    )
    private val ABBR = mapOf("fl" to "front left", "fr" to "front right", "rl" to "rear left", "rr" to "rear right",
        "bl" to "rear left", "br" to "rear right", "l" to "left", "r" to "right", "lf" to "front left", "rf" to "front right",
        "lr" to "rear left", "rear" to "rear", "back" to "rear")

    /** "wheel_FL" / "wheelFrontLeft" / "Headlight L" -> "wheel front left" */
    fun normalizeName(n: String): String {
        val spaced = n.replace(Regex("([a-z])([A-Z])"), "$1 $2").replace(Regex("[_\\-.:/]+"), " ").lowercase()
        return spaced.split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ") { w ->
            ABBR[w] ?: singular(w)
        }.replace(Regex("\\s+"), " ").trim()
    }

    fun normalizeQuery(q: String): String =
        TextUtil.plain(q).split(" ").filter { it.isNotBlank() && it !in setOf("ka", "ki", "ke", "wala", "wali", "wale", "the", "sare", "saare", "sab", "sabhi", "all", "dono", "both", "part", "hissa") }
            .joinToString(" ") { SYN[it] ?: singular(it) }

    private fun singular(w: String) = if (w.length > 3 && w.endsWith("s") && !w.endsWith("ss")) w.dropLast(1) else w

    /** Matches against both the part's code name and its label; best of the two per part. */
    fun resolve(query: String, names: List<String>, labels: List<String>): List<Int> {
        val a = scores(query, names); val b = scores(query, labels)
        if (a == null) return resolve(query, names)
        val s = a.indices.map { maxOf(a[it], b?.getOrNull(it) ?: 0.0) }
        val max = s.maxOrNull() ?: return emptyList()
        if (max < 0.7) return emptyList()
        return s.indices.filter { s[it] >= max - 0.06 }
    }

    /** Indices of the parts the words name (all equally good matches, e.g. every wheel for "wheels"). */
    fun resolve(query: String, names: List<String>): List<Int> {
        val raw = TextUtil.plain(query)
        Regex("^(?:part|hissa|piece)?\\s*(?:number\\s+|no\\s+)?(\\w+)$").matchEntire(raw)?.let { m ->
            val n = TextUtil.wordsToDigits(m.groupValues[1]).toIntOrNull()
            if (n != null && raw.startsWith("part") || (n != null && raw == m.groupValues[1] && Regex("\\d+").matches(raw))) {
                return if (n != null && n in 1..names.size) listOf(n - 1) else emptyList()
            }
        }
        val scores = scores(query, names) ?: return emptyList()
        val max = scores.maxOrNull() ?: return emptyList()
        if (max < 0.7) return emptyList()
        return scores.indices.filter { scores[it] >= max - 0.06 }
    }

    /** Per-name match score 0..1, or null when the query is a part number ("part 3"). */
    fun scores(query: String, names: List<String>): List<Double>? {
        val raw = TextUtil.plain(query)
        if (Regex("^(?:part|hissa|piece)\\s+(?:number\\s+|no\\s+)?\\w+$").matches(raw) || Regex("^\\d+$").matches(raw)) return null
        val q = normalizeQuery(query)
        if (q.isBlank()) return names.map { 0.0 }
        val qWords = q.split(" ")
        return names.map { name ->
            val nn = normalizeName(name)
            val nWords = nn.split(" ")
            if (nn == q) 1.0 else {
                // every query word must be found (fuzzily) in the name; the head noun counts most
                var sum = 0.0
                var allFound = true
                for (w in qWords) {
                    val best = nWords.maxOfOrNull { nw ->
                        when {
                            nw == w -> 1.0
                            nw.startsWith(w) && w.length >= 3 -> 0.92
                            w.startsWith(nw) && nw.length >= 4 -> 0.85
                            nw.contains(w) && w.length >= 4 -> 0.85
                            else -> TextUtil.ratio(w, nw)
                        }
                    } ?: 0.0
                    if (best < 0.72) allFound = false
                    sum += best
                }
                val base = sum / qWords.size
                if (!allFound) base * 0.6 else base - 0.01 * (nWords.size - qWords.size).coerceAtLeast(0)
            }
        }
    }
}
