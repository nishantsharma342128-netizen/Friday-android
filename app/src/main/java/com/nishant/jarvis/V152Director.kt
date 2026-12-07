package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * v1.52 "🧠 Smart Edit" — the AI Director (his 12:04 PM words: "editor ko aise smart bna ki wo khud samajh sake ki video
 * mai kya bola hai kya card lagana hai kon se overlay ka use karna hai kis type ka text use karna hai aur kaise bhi video
 * du wo khud samjh le kaise edit karni hai").
 *
 *  - [VideoType]: talking-head / screen recording / faceless from face samples + frame features (on-device, pure).
 *  - [Director]: one plan item per spoken line {intent, card, overlay, text style, emphasis, zoom, sfx, stock word}.
 *    Primary = his Gemini key (one text call on the timed transcript, strict JSON, validated, one retry); fallback = the
 *    rule engine below — the edit never fails because of the director.
 *  - The plan drives the card / stock slots, caption emphasis + per-line style, icon overlays, punches and the CTA word;
 *    every item still goes through the placement rules (never over the face, nothing above 15 %, cards ≥ 45 % wide, ≥ 3 s).
 * Pure Kotlin (V152Test).
 */
object VideoType {
    enum class Kind(val id: String, val label: String) { TALKING("talking", "talking-head"), SCREEN("screen", "screen recording"), FACELESS("faceless", "faceless / b-roll");
        companion object { fun of(id: String?) = values().firstOrNull { it.id == id } ?: TALKING } }
    data class Feat(val edge: Float, val flat: Float, val skin: Float)
    data class Result(val kind: Kind, val landscape: Boolean, val faceFrac: Float, val roi: NBox?, val why: String) {
        fun line() = "Video type: ${kind.label}${if (landscape) " (landscape)" else ""} — $why"
    }

    /** Edge density (sharp luminance steps), flat-area fraction (8x8 blocks with almost no variance) and skin-tone fraction. */
    fun features(px: IntArray, w: Int, h: Int): Feat {
        var edges = 0; var n = 0; var skin = 0
        fun lum(c: Int) = ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000
        for (y in 0 until h step 2) for (x in 1 until w step 2) {
            val c = px[y * w + x]; n++
            if (abs(lum(c) - lum(px[y * w + x - 1])) > 48) edges++
            val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            if (r > 95 && g > 40 && b > 20 && r > g && r > b && r - min(g, b) > 15 && abs(r - g) > 15) skin++
        }
        var flat = 0; var blocks = 0
        for (by in 0 until h - 8 step 8) for (bx in 0 until w - 8 step 8) {
            blocks++
            var lo = 255; var hi = 0
            for (y in by until by + 8 step 2) for (x in bx until bx + 8 step 2) { val l = lum(px[y * w + x]); lo = min(lo, l); hi = max(hi, l) }
            if (hi - lo <= 6) flat++
        }
        return Feat(if (n == 0) 0f else edges.toFloat() / n, if (blocks == 0) 0f else flat.toFloat() / blocks, if (n == 0) 0f else skin.toFloat() / n)
    }

    /** The edge-densest region (for screen recordings: where the code / UI is) as a normalised box, 2x2 cells of a 4x6 grid. */
    fun roi(px: IntArray, w: Int, h: Int): NBox {
        val gx = 4; val gy = 6
        val cell = Array(gy) { FloatArray(gx) }
        fun lum(c: Int) = ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 3
        for (y in 0 until h step 2) for (x in 1 until w step 2) if (abs(lum(px[y * w + x]) - lum(px[y * w + x - 1])) > 48) cell[min(gy - 1, y * gy / h)][min(gx - 1, x * gx / w)] += 1f
        var best = 0f; var bi = 0; var bj = 0
        for (i in 0 until gy - 1) for (j in 0 until gx - 1) { val s = cell[i][j] + cell[i + 1][j] + cell[i][j + 1] + cell[i + 1][j + 1]; if (s > best) { best = s; bi = i; bj = j } }
        return NBox(bj.toFloat() / gx, bi.toFloat() / gy, (bj + 2f) / gx, (bi + 2f) / gy)
    }

    /**
     * Face on screen ≥ 50 % of the samples → talking-head. Else flat UI areas + sharp text edges → screen recording.
     * Else faceless / b-roll.
     */
    fun classify(faceFrac: Float, feats: List<Feat>, w: Int, h: Int, roi: NBox? = null): Result {
        val land = w > h
        if (faceFrac >= 0.5f) return Result(Kind.TALKING, land, faceFrac, null, "face in ${(faceFrac * 100).toInt()}% of samples")
        val edge = feats.map { it.edge }.average().toFloat().takeIf { !it.isNaN() } ?: 0f
        val flat = feats.map { it.flat }.average().toFloat().takeIf { !it.isNaN() } ?: 0f
        if (feats.isNotEmpty() && flat >= 0.40f && edge >= 0.03f) return Result(Kind.SCREEN, land, faceFrac, roi, "flat UI ${(flat * 100).toInt()}%, text edges ${(edge * 100).toInt()}%")
        return Result(Kind.FACELESS, land, faceFrac, null, "no face (${(faceFrac * 100).toInt()}%), no UI screen")
    }

    fun roiString(b: NBox?) = b?.let { "%.3f,%.3f,%.3f,%.3f".format(java.util.Locale.US, it.l, it.t, it.r, it.b) }
    fun roiOf(s: String?): NBox? = s?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 4 }?.let { NBox(it[0], it[1], it[2], it[3]) }
}

object Director {
    enum class Intent { HOOK, CLAIM, QUESTION, EXPLAIN, LIST, NUMBER, COMPARISON, WARNING, CTA }
    enum class CardT { NONE, CODE, BROWSER, API, CHIPS, DB, PROMPT, PROGRESS, VS, NUMBER, CHECKLIST, STOCK }
    enum class Style { HOOK_SLAM, KEYWORD, NUMBER_BOX, QUESTION_LABEL, NORMAL }

    data class Item(val s: Long, val e: Long, val text: String, val intent: Intent, val card: CardT, val overlay: String = "", val style: Style = Style.NORMAL,
                    val emph: List<String> = emptyList(), val zoom: Boolean = false, val sfx: String = "", val stock: String = "")
    data class Plan(val items: List<Item>, val source: String, val reason: String = "", val cta: String = "") {
        fun line() = "Director: " + (if (source == "gemini") "Gemini plan" else "rules ($reason)") + " — ${items.size} lines, ${items.count { it.card != CardT.NONE }} cards"
    }

    private fun tok(w: String) = Stopwords.norm(CaptionFit.roman(w))
    private val Q = setOf("kya", "kaise", "kyun", "kyon", "kitna", "kitni", "kitne", "kaun", "kab", "kahan", "why", "how", "what", "which")
    private val WARN = setOf("galti", "mistake", "never", "kabhi", "dead", "khatam", "ruko", "stop", "danger", "scam", "fraud", "loss", "nuksan", "mat", "avoid", "bachna")
    private val CTAW = setOf("follow", "subscribe", "comment", "like", "share", "save")
    private val LIST = setOf("pehla", "pehli", "doosra", "dusra", "teesra", "first", "second", "third", "step", "number", "point", "tip", "tips")
    private val STRONGW = setOf("sach", "truth", "secret", "sabse", "best", "only", "sirf", "guaranteed", "pakka", "bilkul", "future", "skill", "change")
    private val CMP = setOf("vs", "versus", "ya", "or", "compare", "difference", "fark", "better")

    /** Spoken lines from the words (CreatorReel.lines) with their source times. */
    fun lines(words: List<Word>): List<List<Word>> = CreatorReel.lines(words).filter { it.isNotEmpty() }

    /** The on-device rule engine (no key / quota / offline): intent + card + style + overlay per line. */
    fun rules(words: List<Word>, reason: String): Plan {
        val ls = lines(words)
        val items = ArrayList<Item>()
        var hookDone = false
        for ((i, l) in ls.withIndex()) {
            val toks = l.map { tok(it.text) }.filter { it.isNotEmpty() }
            if (toks.isEmpty()) continue
            val text = l.joinToString(" ") { it.text }
            val q = text.trim().endsWith("?") || toks.any { it in Q }
            val nums = NumberHighlighter.find(l.map { CaptionFit.roman(it.text) })
            val intent = when {
                !hookDone && i <= 2 && CreatorReel.score(l) >= 2f -> Intent.HOOK
                toks.any { it in CTAW } -> Intent.CTA
                nums.isNotEmpty() -> Intent.NUMBER
                toks.any { it in CMP } && toks.count { Stopwords.isContent(it) } >= 2 || ViralBuild.compare(listOf(CapPage(l.first().s, l.last().e, l.map { CapWord(it.text, it.s, it.e, false) }, 0)), 0, Long.MAX_VALUE) != null -> Intent.COMPARISON
                toks.any { it in WARN } -> Intent.WARNING
                q -> Intent.QUESTION
                toks.any { it in LIST } -> Intent.LIST
                toks.any { it in STRONGW } -> Intent.CLAIM
                else -> Intent.EXPLAIN
            }
            if (intent == Intent.HOOK) hookDone = true
            val kind = AutoBroll.kindFor(toks)
            val stock = toks.firstNotNullOfOrNull { StockKeywords.queryFor(it) } ?: ""
            val card = when (intent) {
                Intent.HOOK, Intent.CTA -> CardT.NONE
                Intent.COMPARISON -> CardT.VS
                Intent.NUMBER -> CardT.NUMBER
                Intent.LIST -> CardT.CHECKLIST
                else -> kind?.let { k -> when (k) { AutoBroll.Kind.BACKEND, AutoBroll.Kind.ALIVE -> CardT.CODE; else -> CardT.values().firstOrNull { it.name == k.name } } } ?: if (stock.isNotEmpty()) CardT.STOCK else CardT.NONE
            }
            val style = when (intent) {
                Intent.HOOK -> Style.HOOK_SLAM; Intent.NUMBER -> Style.NUMBER_BOX; Intent.QUESTION -> Style.QUESTION_LABEL
                Intent.CLAIM, Intent.WARNING, Intent.COMPARISON -> Style.KEYWORD; else -> Style.NORMAL
            }
            val overlay = Icons.forWord(toks.firstOrNull { Icons.forWord(it) != null } ?: "") ?: when (intent) { Intent.WARNING -> "warning"; Intent.QUESTION -> "idea"; Intent.CTA -> "bell"; else -> "" }
            val emph = l.filter { w -> val t = tok(w.text); Stopwords.isContent(t) && (KeywordPager.topic(t) || t in WARN || t in STRONGW || w.text.any { it.isDigit() } || (w.text.length > 2 && w.text.all { !it.isLetter() || it.isUpperCase() })) }.map { it.text }.take(3)
            items.add(Item(l.first().s, l.last().e, text.take(80), intent, card, overlay, style, emph, zoom = intent in setOf(Intent.HOOK, Intent.CLAIM, Intent.WARNING, Intent.NUMBER), sfx = if (intent == Intent.HOOK) "bass" else if (card != CardT.NONE) "pop" else "", stock = stock))
        }
        return Plan(items, "rules", reason, ViralBuild.ctaWord(listOf(CapPage(0, 0, words.map { CapWord(it.text, it.s, it.e, false) }, 0)), null))
    }

    // ------------------------------------------------------------------ Gemini (one text call, strict JSON)
    const val SYS = """You are the DIRECTOR of FRIDAY, Nishant's Shorts video editor. Nishant makes Hinglish (Roman Hindi + English) coding / tech / money Shorts.
You get his spoken lines with times in seconds. For EACH line decide how the editor shows it. Reply with ONLY one JSON object, no markdown:
{"items":[{"t":4.5,"e":6.7,"intent":"hook","card":"none","overlay":"","style":"hook_slam","emph":["DEAD"],"zoom":true,"sfx":"bass","stock":""}],"cta":"BACKEND"}
Allowed values:
intent: hook | claim | question | explain | list | number | comparison | warning | cta
card: none | code | browser | api | chips | db | prompt | progress | vs | number | checklist | stock
style: hook_slam | keyword | number_box | question_label | normal
overlay: one icon word or "" (code, ai, web, laptop, phone, money, time, idea, check, cross, warning, fire, chart, rocket, brain, bell, bug, star)
sfx: "" | pop | whoosh | bass | ding
stock: an English stock-video search word when card is "stock" (e.g. "laptop", "money", "server room"), else ""
Rules: the first strong question/claim is the hook (style hook_slam, card none). backend/server talk → card code or api; website/web → browser; frontend/UI → chips; database → db; AI prompt → prompt; skill/career/future → progress; "X vs Y" or two options → vs; ₹ amounts / % → number with style number_box; "follow/subscribe/comment" → cta (card none, overlay bell). At most one card per ~6 seconds; explain lines may have card none. emph = 1-3 key words exactly as spoken. cta = one topic keyword in CAPS for "Comment KEYWORD".
Example lines: [4.5-6.7] Web Development ab DEAD ho chuka hai? → hook, hook_slam, emph ["DEAD"]. [27.7-30.9] But uska backend to aapko hi banana padega. → claim, card api, emph ["backend"]. [19.4-22.2] AI kya karta hai? Aapko bas wo Front End bana kar de sakta hai. → question, card chips, style question_label."""

    fun userPrompt(words: List<Word>): String = "Lines:\n" + lines(words).joinToString("\n") { l -> "[%.1f-%.1f] %s".format(java.util.Locale.US, l.first().s / 1000.0, l.last().e / 1000.0, l.joinToString(" ") { it.text }) }

    private fun <E : Enum<E>> enumOf(values: Array<E>, s: String?): E? = values.firstOrNull { it.name.equals(s?.trim(), ignoreCase = true) }

    /** Strict validation: enums, times inside the video, sorted; invalid items dropped; null when < half the items are valid. */
    fun parse(json: String, durMs: Long, words: List<Word>): Plan? {
        val o = try { JSONObject(json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()) } catch (_: Exception) { return null }
        val arr = o.optJSONArray("items") ?: return null
        if (arr.length() == 0) return null
        val out = ArrayList<Item>(); var bad = 0
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i); if (it == null) { bad++; continue }
            val s = (it.optDouble("t", -1.0) * 1000).toLong(); val e = (it.optDouble("e", it.optDouble("t", -1.0) + 1.5) * 1000).toLong()
            val intent = enumOf(Intent.values(), it.optString("intent")); val card = enumOf(CardT.values(), it.optString("card", "none"))
            val style = enumOf(Style.values(), it.optString("style", "normal"))
            if (s < 0 || s > durMs + 500 || e < s || intent == null || card == null || style == null) { bad++; continue }
            val emph = it.optJSONArray("emph")?.let { a -> (0 until a.length()).mapNotNull { k -> a.optString(k).trim().ifBlank { null } } }?.take(3) ?: emptyList()
            val ov = it.optString("overlay").trim().lowercase().let { v -> if (v in Icons.ALL) v else "" }
            val sfx = it.optString("sfx").trim().lowercase().let { v -> if (v in Sfx.NAMES) v else "" }
            val st = it.optString("stock").trim().lowercase().take(30).filter { c -> c.isLetter() || c == ' ' }
            val text = words.filter { w -> w.s >= s - 200 && w.s < e }.joinToString(" ") { w -> w.text }.take(80)
            out.add(Item(s, e, text, intent, if (card == CardT.STOCK && st.isBlank()) CardT.NONE else card, ov, style, emph, it.optBoolean("zoom", false), sfx, st))
        }
        if (out.isEmpty() || bad * 2 > arr.length()) return null
        val cta = o.optString("cta").uppercase().filter { it.isLetterOrDigit() }.take(16)
        return Plan(out.sortedBy { it.s }, "gemini", "", cta)
    }

    // ------------------------------------------------------------------ stored plan (ProOptions.directorPlan) + his edits
    fun toJson(p: Plan): String = JSONObject().put("source", p.source).put("reason", p.reason).put("cta", p.cta).put("items", JSONArray().apply {
        for (i in p.items) put(JSONObject().put("s", i.s).put("e", i.e).put("x", i.text).put("intent", i.intent.name).put("card", i.card.name).put("ov", i.overlay)
            .put("style", i.style.name).put("emph", JSONArray(i.emph)).put("zoom", i.zoom).put("sfx", i.sfx).put("stock", i.stock))
    }).toString()

    fun fromJson(s: String?): Plan? = try {
        val o = JSONObject(s ?: return null)
        val a = o.getJSONArray("items")
        Plan((0 until a.length()).map { k -> val j = a.getJSONObject(k)
            Item(j.getLong("s"), j.getLong("e"), j.optString("x"), Intent.valueOf(j.getString("intent")), CardT.valueOf(j.getString("card")), j.optString("ov"),
                Style.valueOf(j.optString("style", "NORMAL")), j.optJSONArray("emph")?.let { e -> (0 until e.length()).map { e.getString(it) } } ?: emptyList(),
                j.optBoolean("zoom"), j.optString("sfx"), j.optString("stock")) }, o.optString("source", "rules"), o.optString("reason"), o.optString("cta"))
    } catch (_: Exception) { null }

    /** Tap on a plan row: the next card type for that line (cycle); remove = card none + normal style. */
    fun cycle(p: Plan, idx: Int): Plan {
        val order = listOf(CardT.NONE, CardT.CODE, CardT.BROWSER, CardT.API, CardT.CHIPS, CardT.DB, CardT.PROMPT, CardT.PROGRESS, CardT.VS, CardT.NUMBER, CardT.CHECKLIST, CardT.STOCK)
        val it = p.items.getOrNull(idx) ?: return p
        var next = order[(order.indexOf(it.card) + 1) % order.size]
        if (next == CardT.STOCK && it.stock.isBlank()) next = CardT.NONE
        return p.copy(items = p.items.toMutableList().also { l -> l[idx] = it.copy(card = next) })
    }
    fun remove(p: Plan, idx: Int): Plan = p.items.getOrNull(idx)?.let { it -> p.copy(items = p.items.toMutableList().also { l -> l[idx] = it.copy(card = CardT.NONE, style = Style.NORMAL, overlay = "", zoom = false) }) } ?: p

    /** "0:03 claim → 'WEB DEV IS DEAD?' slam", "0:08 explain → code card". */
    fun row(i: Item, hook: String? = null): String {
        val t = "%d:%02d".format(i.s / 60000, (i.s / 1000) % 60)
        val what = when {
            i.style == Style.HOOK_SLAM -> "'${hook ?: i.text.take(24).uppercase()}' slam"
            i.card == CardT.STOCK -> "stock clip \"${i.stock}\""
            i.card == CardT.VS -> "A vs B card"
            i.card == CardT.NUMBER || i.style == Style.NUMBER_BOX -> "number box"
            i.card != CardT.NONE -> "${i.card.name.lowercase()} card"
            i.style == Style.QUESTION_LABEL -> "question label"
            i.style == Style.KEYWORD -> "keyword " + (i.emph.firstOrNull()?.uppercase() ?: "")
            else -> "captions"
        }
        return "$t ${i.intent.name.lowercase()} → $what" + if (i.overlay.isNotEmpty()) " + ${i.overlay}" else ""
    }

    /** The plan for an edit: his stored / edited plan, else the rule engine on the transcript. */
    fun resolve(o: ProOptions, words: List<Word>): Plan? {
        if (!o.smartEdit || words.isEmpty()) return null
        return fromJson(o.directorPlan) ?: rules(words, "no Gemini plan")
    }

    /** Painted-card kind for a plan card (VS / NUMBER / CHECKLIST / STOCK fall back to the nearest painted card). */
    fun autoKind(c: CardT, toks: List<String>): AutoBroll.Kind? = when (c) {
        CardT.NONE, CardT.VS -> null
        CardT.CODE -> AutoBroll.kindFor(toks)?.takeIf { it == AutoBroll.Kind.BACKEND || it == AutoBroll.Kind.ALIVE } ?: AutoBroll.Kind.CODE; CardT.BROWSER -> AutoBroll.Kind.BROWSER; CardT.API -> AutoBroll.Kind.API; CardT.CHIPS -> AutoBroll.Kind.CHIPS
        CardT.DB -> AutoBroll.Kind.DB; CardT.PROMPT -> AutoBroll.Kind.PROMPT; CardT.PROGRESS, CardT.CHECKLIST, CardT.NUMBER -> AutoBroll.Kind.PROGRESS
        CardT.STOCK -> AutoBroll.kindFor(toks) ?: AutoBroll.Kind.CODE
    }

    /**
     * Plan → card slots (output time): each plan card starts ~0.3 s before its line, 3.6 s long, ≥ [gap] apart, after the
     * hook, never in the last 1.5 s, never over [busy]. STOCK lines become stock slots (painted fallback inside) when
     * [stockOn]. Lines with no card leave the face alone.
     */
    fun slots(p: Plan, map: ProMap, hookEnd: Long, main: Long, gap: Long, stockOn: Boolean, maxStock: Int, busy: (Long, Long) -> Boolean): List<BrollSlot> {
        val out = ArrayList<BrollSlot>(); var last = -100_000L; var nStock = 0; var prevKind: AutoBroll.Kind? = null
        val drop = LinkedHashMap<String, Int>(); fun dropped(why: String) { drop[why] = (drop[why] ?: 0) + 1 }
        for (it in p.items) {
            if (it.card == CardT.NONE) continue
            if (it.card == CardT.VS) { dropped("A-vs-B drawn as its own card"); continue }
            val src = it.s
            if (!map.isKept(src) && map.keep.none { k -> k.s >= src && k.s < it.e }) { dropped("line was cut"); continue }
            val t0 = max(hookEnd + 300, map.toOut(src) - 300)
            val d = BigCard.CARD_MS
            if (t0 - last < d + gap) { dropped("too close to the previous card (each stays ${d / 1000.0} s)"); continue }
            if (t0 + d > main - 1500) { dropped("too near the end"); continue }
            if (busy(t0, d)) { dropped("overlaps a text card"); continue }
            val toks = it.text.split(' ').map { w -> tok(w) }
            var kind = autoKind(it.card, toks) ?: run { dropped("no card type for the words"); null } ?: continue
            if (kind == prevKind) kind = listOf(AutoBroll.Kind.CODE, AutoBroll.Kind.BROWSER, AutoBroll.Kind.PROGRESS).first { k -> k != prevKind }
            val fall = "${AutoBroll.PREFIX}${kind.name}:${toks.firstOrNull { w -> AutoBroll.kindFor(listOf(w)) != null } ?: ""}"
            out.add(if (it.card == CardT.STOCK && stockOn && nStock < maxStock && it.stock.isNotBlank()) { nStock++; BrollSlot(t0, 3000, V152.stockQuery(it.stock, fall), V152.STOCK_MODE) }
                    else BrollSlot(t0, d, fall, AutoBroll.MODE))
            last = t0; prevKind = kind
        }
        lastSlots = "${p.items.count { it.card != CardT.NONE }} planned → ${out.size} placed" + if (drop.isEmpty()) "" else " (" + drop.entries.joinToString(", ") { "${it.value} ${it.key}" } + ")"
        return out
    }
    /** v1.53 report: why fewer cards were drawn than the plan asked for ("8 planned → 4 placed (3 too close…, 1 line was cut)"). */
    @Volatile var lastSlots: String = ""
}
