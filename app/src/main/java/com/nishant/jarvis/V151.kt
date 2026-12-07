package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * v1.51 — FRIDAY auto-edit fixes from his Nov 1 real-phone export (Galaxy M06, Android 16, v1.50 report + the
 * FRIDAY_…_clean.mp4 he shared):
 *  1. [Abandoned]: an abandoned / restarted sentence ("aur us website ka backend banane ke liye … bahut saari website ka
 *     use…" then the clean "us website ka backend aapko hi banana padega") is cut, only the last take stays.
 *  2. [HookBuilder]: the reel hook is never empty — strongest opening question / claim, ≤ 5 words, caps
 *     ("Web Development ab DEAD ho chuka hai?" → "WEB DEV IS DEAD?"). v1.50 picked the short phrase "AI kya karta hai?"
 *     whose hook text came out EMPTY and the elvis never fell through, so the edit had no hook.
 *  3. [AutoBroll]: no B-roll clips → painted coding cards (code editor typing real code, browser, HTML/CSS/JS chips,
 *     API → DB, prompt box, progress ✅) in his palette, beside / above him, never over the face. Pure planner here,
 *     drawn by ProPainter.drawAutoBroll.
 *  4. [FinalCheck]: pure helpers for the post-export verifier (caption pixels really burned into the saved file) and
 *     the loudness of the FINAL muxed file (−14 LUFS ± 1). Android side: [V151Export].
 * Pure Kotlin (V151Test).
 */
object V151 {
    const val VERSION_CODE = 57
    const val VERSION_NAME = "1.51"
    // his palette
    const val TEAL_DARK = 0xFF0A343F.toInt()
    const val TEAL = 0xFF04717F.toInt()
    const val ORANGE = 0xFFFA963D.toInt()
    const val YELLOW_SOFT = 0xFFFCC565.toInt()
    const val YELLOW = 0xFFFDE500.toInt()
}

// ====================================================================== 1. abandoned / restarted sentences
object Abandoned {
    data class Sent(val i0: Int, val i1: Int, val s: Long, val e: Long, val toks: List<String>, val lastRaw: String)

    /** Words a finished Hinglish / English sentence usually ends on (verb / auxiliary / answer words). */
    val FINAL = setOf("hai", "hain", "he", "tha", "thi", "the", "ho", "hoga", "hogi", "honge", "hua", "hui", "hue", "gaya", "gayi", "gaye", "diya", "diye",
        "dega", "degi", "denge", "dena", "do", "lena", "lo", "lega", "legi", "padega", "padegi", "padta", "sakta", "sakti", "sakte", "hun", "hoon", "hu",
        "raha", "rahi", "rahe", "karo", "karna", "karega", "karegi", "karunga", "karenge", "dunga", "dungi", "jayega", "jayegi", "jaoge", "mila", "milega",
        "milegi", "banega", "banegi", "chahiye", "nahi", "nahin", "kya", "ok", "okay", "yes", "no", "haan", "bas", "dekho", "suno", "chalo", "karte", "karti",
        "jaate", "jate", "rehna", "rakhna", "lagega", "lagta", "lagti", "aata", "aati", "batata", "bataunga", "bata", "samjhe", "thanks", "done", "is", "are",
        "was", "it", "now", "dead", "alive", "skill", "time", "mein", "me")
    /** A sentence that stops on one of these is hanging (postposition / conjunction / article). */
    val DANGLING = setOf("ke", "ki", "ka", "ko", "se", "liye", "aur", "ya", "jo", "ki", "to", "toh", "but", "lekin", "magar", "matlab", "yaani", "yani",
        "ek", "us", "is", "wo", "woh", "ye", "yeh", "the", "a", "an", "and", "or", "of", "for", "with", "use", "jaise", "kyunki", "agar", "par", "pe")

    fun tok(w: Word): String = Stopwords.norm(CaptionFit.roman(w.text))

    /** Sentences: sentence punctuation (. ? ! । …) or a pause of [gapMs] ends one. Gemini's 1-6 word phrases are merged. */
    fun sentences(words: List<Word>, gapMs: Long = 600): List<Sent> {
        val out = ArrayList<Sent>()
        var start = 0
        for (i in words.indices) {
            val raw = words[i].text.trimEnd()
            val punct = raw.lastOrNull()?.let { it in ".?!।…" } == true
            val gap = if (i + 1 < words.size) words[i + 1].s - words[i].e else Long.MAX_VALUE
            if (punct || gap >= gapMs || i == words.size - 1) {
                val toks = (start..i).map { tok(words[it]) }.filter { it.isNotEmpty() }
                if (toks.isNotEmpty()) out.add(Sent(start, i, words[start].s, words[i].e, toks, raw))
                start = i + 1
            }
        }
        return out
    }

    /** True when the sentence trails off: ends on "…", on a dangling word, or on a non-verb word (questions count as finished). */
    fun unfinished(s: Sent): Boolean {
        val raw = s.lastRaw.trim()
        if (raw.endsWith("…") || raw.endsWith("...") || raw.endsWith("-")) return true
        if (raw.lastOrNull()?.let { it in "?.!।" } == true) return false      // the transcriber closed the sentence
        val last = s.toks.last()
        if (last in DANGLING) return true
        return last !in FINAL
    }

    private fun content(t: String) = Stopwords.isContent(t)

    /** The longest shared run of >= 3 tokens with >= 2 content words ("us website ka backend") that B RESTARTS with
     *  (starts within B's first [restartWithin] tokens), or null. */
    fun keyPhrase(a: List<String>, b: List<String>, restartWithin: Int = 3): List<String>? {
        var best: List<String>? = null
        for (i in a.indices) for (j in 0 until minOf(b.size, restartWithin)) {
            var k = 0
            while (i + k < a.size && j + k < b.size && a[i + k] == b[j + k]) k++
            if (k >= 3) {
                val run = a.subList(i, i + k)
                if (run.count(::content) >= 2 && (best == null || run.size > best.size)) best = run
            }
        }
        return best
    }

    /**
     * SOURCE spans to cut: an unfinished sentence A followed within [windowMs] (A end → B start) by a finished sentence B
     * that repeats a key phrase of A. Cut from A's start to B's start (keeps only the last take). Each cut <= [maxCutMs].
     */
    fun find(words: List<Word>, windowMs: Long = 10_000, maxCutMs: Long = 9_000): List<Span> {
        if (words.size < 6) return emptyList()
        val ss = sentences(words)
        val cuts = ArrayList<Span>()
        for (i in ss.indices) {
            val a = ss[i]
            if (a.toks.size < 3 || !unfinished(a)) continue
            for (j in i + 1 until ss.size) {
                val b = ss[j]
                if (b.s - a.e > windowMs) break
                if (b.toks.size < 3 || unfinished(b)) continue
                keyPhrase(a.toks, b.toks) ?: continue
                val s = max(0L, a.s - 150); val e = b.s - 60
                if (e > s && e - s <= maxCutMs) cuts.add(Span(s, e))
                break
            }
        }
        return cuts
    }
}

// ====================================================================== 2. hook builder
object HookBuilder {
    private val CLAIM = setOf("dead", "khatam", "secret", "mistake", "galti", "never", "kabhi", "sach", "sachchai", "truth", "over", "band", "end",
        "scam", "fake", "jhooth", "jhoot", "warning", "stop", "ruko", "danger", "replace")
    private val ABBR = mapOf("development" to "DEV", "developer" to "DEV", "developers" to "DEVS", "application" to "APP", "programming" to "CODING",
        "artificial" to "AI", "javascript" to "JS", "devlopment" to "DEV", "developement" to "DEV")
    const val MAX_WORDS = 5

    private fun line(s: Abandoned.Sent, words: List<Word>) = words.subList(s.i0, s.i1 + 1)

    /** Score of an opening line as a hook: the reel's own line score (numbers + units, questions, strong words) + claim words. */
    fun score(line: List<Word>, toks: List<String>, index: Int): Float {
        if (toks.none { Stopwords.isContent(it) }) return -10f
        var sc = CreatorReel.score(line)
        sc += 2.5f * min(2, toks.count { it in CLAIM })
        if (index == 0) sc += 0.5f
        return sc
    }

    /** "<topic> ab dead ho chuka hai?" → "<TOPIC> IS DEAD?" ; khatam → "<TOPIC> KHATAM?". Null when no such claim. */
    fun claimRewrite(toks: List<String>, question: Boolean): String? {
        val at = toks.indexOfFirst { it == "dead" || it == "khatam" }
        if (at <= 0) return null
        val topic = toks.subList(0, at).filter { Stopwords.isContent(it) && it !in setOf("ab", "abhi", "kya", "sach", "mein") }.takeLast(2)
        if (topic.isEmpty()) return null
        val t = topic.joinToString(" ") { ABBR[it] ?: it.uppercase() }
        val neg = toks.subList(at, toks.size).any { it == "nahi" || it == "nahin" } || toks.subList(0, at).any { it == "nahi" }
        return when {
            neg -> "$t IS NOT DEAD!"
            toks[at] == "dead" -> "$t IS DEAD" + if (question) "?" else "!"
            else -> "$t KHATAM" + if (question) "?" else "!"
        }
    }

    /** ≤ 5 caps words from the line, his words only (abbreviations allowed). */
    fun shorten(line: List<Word>): String {
        val toks = line.map { Abandoned.tok(it) }.filter { it.isNotEmpty() }
        val q = line.last().text.trim().endsWith("?")
        claimRewrite(toks, q)?.let { return it }
        var t = CreatorReel.hookText(line)
        if (t.isBlank()) t = toks.filter { Stopwords.isContent(it) }.take(MAX_WORDS).joinToString(" ").uppercase() + if (q) "?" else ""
        val ws = t.split(Regex("\\s+")).filter { it.isNotBlank() }.map { w -> ABBR[w.lowercase().trimEnd('?', '!')]?.let { a -> a + w.takeLastWhile { it == '?' || it == '!' } } ?: w }
        val cut = ws.take(MAX_WORDS).joinToString(" ")
        return if (q && !cut.endsWith("?")) "$cut?" else cut
    }

    data class Pick(val text: String, val s: Long, val e: Long, val score: Float)

    /** The hook from the transcript: strongest opening question / claim whose OUTPUT start is in the first [windowMs]. */
    fun pick(words: List<Word>, map: ProMap?, windowMs: Long = CreatorReel.HOOK_WINDOW_MS): Pick? {
        if (words.isEmpty()) return null
        val first = words.first().s
        var best: Pick? = null
        for ((k, s) in Abandoned.sentences(words).withIndex()) {
            val l = line(s, words)
            val outS = if (map == null) s.s - first else {
                if (!map.isKept((l.first().s + l.first().e) / 2) && map.keep.none { abs(it.s - l.first().s) < 300 }) continue
                map.toOut(l.first().s)
            }
            if (outS < 0 || outS > windowMs) continue
            val sc = score(l, s.toks, k) - 0.06f * outS / 1000f
            val txt = shorten(l)
            if (txt.replace("?", "").replace("!", "").isBlank()) continue
            if (best == null || sc > best.score) best = Pick(txt, s.s, s.e, sc)
        }
        return best
    }

    /** Never empty when there are words: transcript pick → v1.11 opening-sentence hook. */
    fun build(words: List<Word>, map: ProMap?): String? =
        pick(words, map)?.text?.takeIf { it.isNotBlank() } ?: HookText.fromWords(words)?.takeIf { it.isNotBlank() }
}

// ====================================================================== 3. painted B-roll cards (no clips needed)
object AutoBroll {
    const val PREFIX = "auto:"
    const val MODE = "auto"
    const val CARD_MS = BigCard.CARD_MS   // v1.52: 3.6 s (≥ 3 s fully visible; his 11:58 AM "cards jayada der screen par nahi ruk rahe")
    const val GAP_MS = BigCard.GAP_REEL_MS
    enum class Kind { CODE, BACKEND, BROWSER, CHIPS, API, DB, PROMPT, PROGRESS, ALIVE }

    private val KEYS: List<Pair<Set<String>, Kind>> = listOf(
        setOf("backend", "server", "node", "express") to Kind.BACKEND,
        setOf("api", "request", "response") to Kind.API,
        setOf("database", "db", "data", "sql", "mongodb") to Kind.DB,
        setOf("frontend", "front", "ui", "design", "button", "buttons") to Kind.CHIPS,
        setOf("website", "web", "site", "page", "browser") to Kind.BROWSER,
        setOf("ai", "prompt", "chatgpt", "gpt", "gemini", "batana") to Kind.PROMPT,
        setOf("code", "coding", "html", "css", "javascript", "js", "python", "programming") to Kind.CODE,
        setOf("dead", "alive", "zinda", "khatam") to Kind.ALIVE,
        setOf("skill", "seekhna", "seekho", "future", "time", "career", "job") to Kind.PROGRESS,
    )
    private val ROTATE = listOf(Kind.CODE, Kind.BROWSER, Kind.CHIPS, Kind.PROGRESS)

    fun kindFor(tokens: List<String>): Kind? {
        for (t in tokens) for ((keys, k) in KEYS) if (t in keys) return k
        return null
    }

    fun parse(query: String): Kind? = if (!query.startsWith(PREFIX)) null else query.removePrefix(PREFIX).substringBefore(':').let { n -> Kind.values().firstOrNull { it.name == n } }

    /**
     * Card slots after the hook, one every ~3.3 s (CARD_MS + GAP_MS), never in the last 1.5 s, never over [busy] spans.
     * The card's kind comes from what he says during it (backend → Express code, API → flow, website → browser …); no
     * keyword → a rotating default, never the same kind twice in a row. Pure.
     */
    fun plan(pages: List<CapPage>, hookEnd: Long, main: Long, busy: (Long, Long) -> Boolean = { _, _ -> false }, gapMs: Long = GAP_MS): List<BrollSlot> {
        val out = ArrayList<BrollSlot>()
        if (main < 6000) return out
        var t = hookEnd + 300
        var prev: Kind? = null
        var rot = 0
        val allWords = pages.flatMap { it.words }
        while (t + CARD_MS <= main - 1500) {
            // v1.52: fewer, longer cards → start each one on the next topic word he says (backend, API, website …) when it comes soon
            allWords.firstOrNull { w -> w.s >= t + 300 && w.s <= t + gapMs * 0.6f && kindFor(listOf(Stopwords.norm(CaptionFit.roman(w.text)))) != null }
                ?.let { w -> val s0 = w.s - 300; if (s0 + CARD_MS <= main - 1500 && !busy(s0, CARD_MS)) t = s0 }
            if (busy(t, CARD_MS)) { t += 500; continue }
            val toks = pages.flatMap { it.words }.filter { it.s >= t - 400 && it.s < t + CARD_MS }.map { Stopwords.norm(CaptionFit.roman(it.text)) }
            var k = kindFor(toks)
            if (k == null || k == prev) { k = ROTATE[rot % ROTATE.size]; rot++; if (k == prev) { k = ROTATE[rot % ROTATE.size]; rot++ } }
            val kw = toks.firstOrNull { tk -> KEYS.any { tk in it.first } } ?: ""
            val kind = k ?: Kind.CODE
            out.add(BrollSlot(t, CARD_MS, "$PREFIX${kind.name}:$kw", MODE))
            prev = kind
            t += CARD_MS + gapMs
        }
        return out
    }

    /** Why an edit has no B-roll at all, in words the report keeps (no slashes: the report strips path-like text). */
    fun whyNone(e: ProEdl, clips: Int): String = when {
        e.pages.isEmpty() && e.plan?.broll.isNullOrEmpty() -> "no transcript, no B-roll slots (Gemini key chahiye)"
        e.mainMs < 6000 -> "video ${e.mainMs / 1000}s, too short for B-roll"
        CartoonShort.isOn(e.opt) -> "cartoon short uses its own scenes"
        clips > 0 -> "no slot fit for $clips clip(s): hook end ${e.hook?.e ?: 0}ms, edit ${e.mainMs}ms"
        else -> "no slot fit: hook end ${e.hook?.e ?: 0}ms, cards ${e.cards.size}, edit ${e.mainMs}ms"
    }

    /** Real, readable code per kind (shown typing). */
    fun code(k: Kind): List<String> = when (k) {
        Kind.BACKEND -> listOf("app.post(\"/order\", (req, res) => {", "  db.save(req.body);", "  res.json({ ok: true });", "});")
        Kind.DB -> listOf("SELECT name, total", "FROM orders", "WHERE status = 'paid'", "ORDER BY total DESC;")
        Kind.ALIVE -> listOf("const web = { status: \"alive\" };", "console.log(web.status);", "// → \"alive\" ✅")
        Kind.PROMPT -> listOf("Prompt: \"Coffee shop ki website", "banao: menu, order button\"", "AI → Frontend ready ✅")
        Kind.CHIPS -> listOf("<button class=\"order\">", "  Order now", "</button>")
        else -> listOf("function hello(name) {", "  return \"Hello, \" + name;", "}", "hello(\"Nishant\");")
    }

    /**
     * Where a card may sit: the biggest usable free box (16:10 at most tall) above his head, below the caption block,
     * or beside the face — inside 15 %..97.5 % of the height, never over the face (+ hair / shoulder margin) and never
     * over the caption block around [capY].
     */
    fun region(face: NBox?, capY: Float): NBox? {
        val top = 0.155f; val bottom = 0.975f
        val capTop = capY - 0.115f; val capBot = capY + 0.115f
        val f = face?.let { CreatorReel.safeFace(it) }      // the same face padding every reel overlay keeps
        val cands = ArrayList<NBox>()
        cands.add(NBox(0.05f, max(capBot, f?.b ?: 0f), 0.95f, bottom))                                       // below the captions
        if (f != null) {
            cands.add(NBox(0.05f, top, 0.95f, min(f.t, capTop)))                                              // above his head
            cands.add(NBox(0.03f, max(top, f.t), f.l, capTop))                                                // left of the face
            cands.add(NBox(f.r, max(top, f.t), 0.97f, capTop))                                                // right of the face
        } else cands.add(NBox(0.05f, top, 0.95f, min(0.32f, capTop)))
        return cands.filter { it.r - it.l >= 0.30f && it.b - it.t >= 0.085f }.maxByOrNull { (it.r - it.l) * min(it.b - it.t, (it.r - it.l) * 0.5625f * 1080f / 1920f * 1.6f) }
    }
}

// ====================================================================== 4. post-export checks (pure parts)
object FinalCheck {
    const val TARGET_LUFS = -14.0
    const val TOL_LU = 1.0

    /** Gain (dB) that brings the measured file to −14 LUFS, or 0 when it is already within ±1 LU (or unmeasurable). */
    fun gainFor(lufs: Double?, target: Double = TARGET_LUFS, tol: Double = TOL_LU): Double {
        if (lufs == null || lufs.isNaN() || lufs < -60.0) return 0.0
        val d = target - lufs
        return if (abs(d) <= tol) 0.0 else d.coerceIn(-12.0, 12.0)
    }

    /**
     * Fraction of pixels in the caption band [y0,y1) (rows of an ARGB frame) that look like burned caption text: bright
     * white or yellow/accent with a dark outline pixel within 3 px on the same row.
     */
    fun textScore(px: IntArray, w: Int, h: Int, y0f: Float, y1f: Float): Float {
        val y0 = (y0f * h).toInt().coerceIn(0, h - 1); val y1 = (y1f * h).toInt().coerceIn(y0 + 1, h)
        var hit = 0; var n = 0
        for (y in y0 until y1) {
            val row = y * w
            for (x in 3 until w - 3) {
                n++
                val c = px[row + x]
                val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                val bright = (r > 225 && g > 225 && b > 225) || (r > 200 && g > 170 && b < 120)
                if (!bright) continue
                var dark = false
                for (dx in -3..3) { val d = px[row + x + dx]; if (((d shr 16) and 255) + ((d shr 8) and 255) + (d and 255) < 120) { dark = true; break } }
                if (dark) hit++
            }
        }
        return if (n == 0) 0f else hit.toFloat() / n
    }

    /**
     * v1.53: caption-like pixels = bright white / yellow with a ≥ 100-level darker pixel within 4 px (left/right/up/down). v1.52's
     * [textScore] wanted a near-black outline pixel; his Creator Reel captions have a soft shadow, so real captions scored
     * 0.0038–0.0069 against a 0.004 pass line → "1/4 frames" FAIL while the captions were on screen (false negative, measured on his
     * 12:33 export). This score is 0.021–0.038 on his caption frames and 0.003–0.005 on his raw take (same room, same sweater).
     */
    fun textScore2(px: IntArray, w: Int, h: Int, y0f: Float, y1f: Float): Float {
        val y0 = (y0f * h).toInt().coerceIn(0, h - 1); val y1 = (y1f * h).toInt().coerceIn(y0 + 1, h)
        fun lum(c: Int) = (((c shr 16) and 255) * 299 + ((c shr 8) and 255) * 587 + (c and 255) * 114) / 1000
        var hit = 0; var n = 0
        for (y in y0 until y1) {
            val row = y * w
            for (x in 4 until w - 4) {
                n++
                val c = px[row + x]
                val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                val bright = (r > 225 && g > 225 && b > 225) || (r > 200 && g > 160 && b < 110)
                if (!bright) continue
                val l = lum(c); var edge = false
                for (d in -4..4) { if (d == 0) continue
                    if (l - lum(px[row + x + d]) >= 100) { edge = true; break }
                    val yy = y + d; if (yy in 0 until h && l - lum(px[yy * w + x]) >= 100) { edge = true; break } }
                if (edge) hit++
            }
        }
        return if (n == 0) 0f else hit.toFloat() / n
    }

    /** One sample passes when the saved frame has clearly more caption-like pixels than the source frame. */
    fun samplePass(outScore: Float, srcScore: Float): Boolean = outScore >= 0.004f && outScore >= srcScore * 1.6f + 0.002f
    /** v1.53 pass line for [textScore2]. */
    fun samplePass2(outScore: Float, srcScore: Float): Boolean = outScore >= 0.010f && outScore >= srcScore * 1.8f

    data class Verdict(val ok: Boolean, val passed: Int, val total: Int, val failedAt: List<Long> = emptyList()) {
        fun line() = if (total == 0) "skip (no caption frames)" else "captions/overlays in $passed/$total frames" +
            (if (failedAt.isNotEmpty()) " (no text found at " + failedAt.take(6).joinToString(", ") { "%.1fs".format(it / 1000f) } + ")" else "") +
            if (ok) "" else " — NOT burned into the saved file"
    }

    fun verdict(passes: List<Boolean>, times: List<Long> = emptyList()): Verdict = Verdict(passes.isNotEmpty() && passes.count { it } * 2 >= passes.size, passes.count { it }, passes.size,
        passes.indices.filter { !passes[it] }.mapNotNull { times.getOrNull(it) })

    /** Output times to sample: up to [n] caption page midpoints after the hook, spread over the edit. */
    fun sampleTimes(pages: List<CapPage>, hookEnd: Long, n: Int = 4): List<Long> {
        val ps = pages.filter { it.s >= hookEnd && it.e - it.s >= 300 }
        if (ps.isEmpty()) return emptyList()
        if (ps.size <= n) return ps.map { (it.s + it.e) / 2 }
        return (0 until n).map { k -> ps[(k * (ps.size - 1)) / (n - 1)] }.map { it.s + min(500L, (it.e - it.s) / 2) }
    }

    /** "FRIDAY_20261101_105936.mp4" → the clean twin's clear name. */
    fun cleanName(base: String) = "${base}_NO_TEXT_InShot.mp4"
}
