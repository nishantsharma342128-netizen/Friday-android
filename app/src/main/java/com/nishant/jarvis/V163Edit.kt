package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * v1.63 "real editor" pass (his "Sab dal" to all 7 ideas; quality target = his Nov 2 B.Tech reel, files/reel_nov2b/render.py).
 * ONE pure post-pass on the ONE project builder ([V148Project.edl] → preview AND export), so the Studio shows what the export renders:
 *  1. B-roll: keywords he SAID (transcript words, output time) → Pixabay video query ([BrollKeywords] + [EXTRA]); 1–2.5 s full-frame inserts,
 *     his voice keeps playing under them; ≥ 3.5 s apart; never in the hook / last second / over his clips, cards or the CTA.
 *     Only with his Pixabay key (Settings › AI Brain): FRIDAY's painted "coding" filler cards are replaced; no key → each card kind at most once.
 *  2. Transitions (not on every cut): B-roll in = zoom / push / whip in turn (like his reel), B-roll out = a small face "bump";
 *     jump cuts get a zoom or whip only every ≥ 4 s. Camera-side moves are a Media3 MatrixTransformation (GPU), streaks/flash are overlay.
 *  3. SFX: whoosh on every transition in, swoosh on jump-cut zooms, pop on every emoji / sticker / text pop (bundled wavs, see assets/sfx/LICENSES.txt).
 *  4. Face punch-in on emphasis words (1.10× reel, up to 1.16×), face-centred by the camera (android.media.FaceDetector box; no ML Kit download).
 *  5. Tight cuts: pauses ≥ 250 ms cut (was 300), head/tail pad 110 ms; fillers / retakes / stutters stay SmartCut's.
 *  6. 1080x1920 export stays V146AE's ladder (1080 → 720 only on failure, never 480), 8–9 Mbps.
 *  7. Reference style ("is video jaisa edit karo"): [refLook] = his reel's captions (73 %, big bold, yellow #FDE500 / orange #FA963D, teal stroke).
 *  + his bottom shadow (multiply, under captions) on every edit, toggle; the generic auto "code card" (for i in range(10)…) is gone.
 */
object V163Edit {
    data class Cfg(val broll: Boolean = true, val pixabay: Boolean = false, val transitions: Boolean = true, val shadow: Boolean = true,
                   val tight: Boolean = true, val dropAutoCode: Boolean = true)
    /** JVM / Prefs not ready → everything off (old behaviour, old tests). */
    val OFF = Cfg(broll = false, pixabay = false, transitions = false, shadow = false, tight = false, dropAutoCode = false)

    /** Tests that pin an older builder set this (null = Prefs). */
    @Volatile var force: Cfg? = null

    fun cfg(): Cfg = force ?: try { Cfg(Prefs.v163Broll, Prefs.pixabayKey.isNotBlank(), Prefs.v163Trans, Prefs.v163Shadow, Prefs.v163Tight) } catch (_: Throwable) { OFF }

    const val PREFIX = "b63:"
    const val MIN_INSERT = 1000L
    const val MAX_INSERT = 2500L
    const val INSERT_GAP = 3500L
    const val CUT_TR_GAP = 4000L
    const val TIGHT_PAD_MS = 110
    const val TIGHT_SILENCE_MS = 250
    val IN_KINDS = listOf("zoom", "push", "whip")
    val CAM_KINDS = setOf("push", "whip", "zoom", "bump")
    const val TEAL = 0xFF0A343F.toInt()
    const val TEAL2 = 0xFF04717F.toInt()
    const val ORANGE = 0xFFFA963D.toInt()
    const val YELLOW = 0xFFFDE500.toInt()
    const val GOLD = 0xFFFCC565.toInt()

    fun isOurs(b: BrollSlot) = b.query.startsWith(PREFIX)
    fun queryOf(b: BrollSlot) = b.query.removePrefix(PREFIX)

    // ------------------------------------------------------------------ 5. tight cuts (options before the builder)
    fun options(o: ProOptions, c: Cfg): ProOptions = if (!c.tight) o else o.copy(padMs = min(o.padMs, TIGHT_PAD_MS), minSilenceMs = min(o.minSilenceMs, TIGHT_SILENCE_MS))

    // ------------------------------------------------------------------ 7. reference look (his reel)
    fun refLook(o: ProOptions): ProOptions = o.copy(capY = 0.73f, capStyle = CapStyle.CREATOR, accent = YELLOW, accent2 = ORANGE, capStroke = TEAL, broll = true)
    /** A learned / saved reference keeps ITS caption style + highlight colour; his reel's position, teal outline, orange 2nd colour and B-roll are added. */
    fun refLookSoft(o: ProOptions): ProOptions = o.copy(capY = 0.73f, accent2 = ORANGE, capStroke = TEAL, broll = true)

    // ------------------------------------------------------------------ 1. B-roll keyword matching
    /** Words the stock-video table does not know yet (Hinglish + Devanagari), checked after [BrollKeywords]. */
    val EXTRA: List<Pair<Regex, String>> = listOf(
        "phone|mobile|फोन|मोबाइल|smartphone" to "smartphone hand",
        "laptop|computer|कंप्यूटर|लैपटॉप|\\bpc\\b" to "laptop typing",
        "exam|padhai|पढ़ाई|study|parhai|book|kitaab" to "student studying books",
        "interview|इंटरव्यू|hr\\b" to "job interview office",
        "company|कंपनी|office|ऑफिस|startup" to "modern office team",
        "youtube|यूट्यूब|video|वीडियो|camera|कैमरा" to "video camera creator",
        "instagram|insta|reel|social" to "social media phone",
        "google|search|internet|इंटरनेट" to "internet search screen",
        "data|डेटा|report|research|survey" to "data analytics screen",
        "duniya|दुनिया|world|country|india|भारत" to "world globe earth",
        "dimaag|दिमाग|brain|soch|idea|आइडिया" to "idea brain light bulb",
        "mehnat|मेहनत|hard work|struggle|grind" to "hard work night desk",
        "ghar|घर|family|parents|mummy|papa" to "indian family home",
        "dost|दोस्त|friends|friend" to "friends talking",
        "sapna|सपना|dream|future|भविष्य" to "dream future sky",
        "game|gaming|गेम" to "gaming setup",
        "car|gaadi|गाड़ी|bike" to "car driving road",
        "khana|खाना|food|chai|चाय|coffee" to "chai cup",
    ).map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }

    fun queryFor(word: String): String? {
        val w = word.trim().trim('.', ',', '!', '?', '"', '\'')
        if (w.length < 2) return null
        return BrollKeywords.queryFor(w) ?: EXTRA.firstOrNull { it.first.containsMatchIn(w) }?.second
    }

    /** One insert: starts ~120 ms before the word, runs to the end of the phrase, 1–2.5 s. */
    data class Pick(val t: Long, val dur: Long, val query: String, val word: String)

    /**
     * Inserts from the words he said (OUTPUT time). [busy] = spans that must stay visible (hook, cards, his clips, CTA, end card).
     * Inserts that hide a jump cut win ties (a cut under B-roll is invisible, like his reel).
     */
    fun pickBroll(words: List<CapWord>, busy: List<Span>, hookEnd: Long, main: Long, cuts: List<Long> = emptyList(), max: Int = maxInserts(main)): List<Pick> {
        if (max <= 0) return emptyList()
        val ws = words.sortedBy { it.s }
        val cands = ArrayList<Pick>()
        for ((i, w) in ws.withIndex()) {
            val q = queryFor(w.text) ?: continue
            val t = max(0L, w.s - 120)
            // to the end of the phrase: next gap > 250 ms or a sentence mark
            var end = w.e
            var k = i
            while (k + 1 < ws.size && ws[k + 1].s - ws[k].e < 250 && ws[k + 1].s - t < MAX_INSERT && !ws[k].text.trimEnd().let { it.endsWith('.') || it.endsWith('?') || it.endsWith('!') }) { k++; end = ws[k].e }
            val d = (end - t).coerceIn(MIN_INSERT, MAX_INSERT)
            cands.add(Pick(t, d, q, w.text))
        }
        fun free(p: Pick) = p.t >= hookEnd + 300 && p.t + p.dur <= main - 1000 && busy.none { p.t < it.e + 150 && it.s < p.t + p.dur + 150 }
        val out = ArrayList<Pick>()
        val used = HashSet<String>()
        // emphasis first (the word he stressed), then the ones that hide a cut, then time order
        val ranked = cands.filter(::free).sortedWith(compareBy({ c -> if (words.any { it.s == c.t + 120 && it.emph }) 0 else 1 }, { c -> if (cuts.any { it > c.t + 150 && it < c.t + c.dur - 150 }) 0 else 1 }, { it.t }))
        for (c in ranked) {
            if (out.size >= max) break
            if (c.query in used || out.any { abs(it.t - c.t) < INSERT_GAP + it.dur.coerceAtMost(c.dur) || (c.t < it.t + it.dur + INSERT_GAP && it.t < c.t + c.dur + INSERT_GAP) }) continue
            out.add(c); used.add(c.query)
        }
        return out.sortedBy { it.t }
    }

    /** ~1 insert per 6 s of video, 1..6. */
    fun maxInserts(main: Long) = (main / 6000L).toInt().coerceIn(1, 6)

    // ------------------------------------------------------------------ 2. transition schedule
    /**
     * In-transitions for each insert (zoom → push → whip, in turn), a face bump when it ends, and jump-cut moves only where the
     * last transition was ≥ [CUT_TR_GAP] ago and no insert is near (so NOT on every cut).
     */
    fun schedule(inserts: List<BrollSlot>, cuts: List<Long>, hookEnd: Long, main: Long, prior: List<Transition> = emptyList()): List<Transition> {
        val out = ArrayList<Transition>()
        for ((i, b) in inserts.sortedBy { it.t }.withIndex()) {
            out.add(Transition(b.t, IN_KINDS[i % IN_KINDS.size]))
            if (b.t + b.dur < main - 200) out.add(Transition(b.t + b.dur, "bump"))
        }
        var last = -100_000L
        var alt = 0
        val busy = (out + prior).map { it.t }
        for (c in cuts.sorted()) {
            if (c < hookEnd + 600 || c > main - 900) continue
            if (busy.any { abs(it - c) < 1500 } || inserts.any { c > it.t - 800 && c < it.t + it.dur + 800 }) continue
            if (c - last < CUT_TR_GAP) continue
            out.add(Transition(c, if (alt++ % 2 == 0) "zoom" else "whip")); last = c
        }
        return out.sortedBy { it.t }
    }

    // ------------------------------------------------------------------ camera side of the moves (GPU matrix; pure)
    private fun ss(x: Float): Float { val c = x.coerceIn(0f, 1f); return c * c * (3 - 2 * c) }

    /** [c] = the base framing at [t]; returns it with any transition move applied (scale about the window centre, clamped in frame). */
    fun move(c: Cam, t: Long, moves: List<Transition>): Cam {
        var mul = 1f; var pan = 0f
        for (m in moves) {
            val d = t - m.t
            if (d < -200 || d > 400) continue
            when (m.kind) {
                "bump" -> if (d in 0..250) mul *= 1f + 0.07f * (1f - ss(d / 250f))
                "zoom" -> if (d in -160..-1) mul *= 1f + 0.10f * ss((d + 160) / 160f) else if (d in 0..220) mul *= 1f + 0.12f * (1f - ss(d / 220f))
                "push" -> if (d in 0..200) { mul *= 1.10f; pan += ss(d / 200f) }                       // his face slides out left as the insert pushes in
                "whip" -> if (d in -140..-1) { mul *= 1.12f; pan += ss((d + 140) / 140f) } else if (d in 0..180) { mul *= 1.12f; pan -= 1f - ss(d / 180f) }
            }
        }
        if (mul == 1f && pan == 0f) return c
        val s = (c.scale * mul).coerceIn(1f, 2.4f)
        val w0 = 1f / c.scale; val w = 1f / s
        val cx = c.left + w0 / 2; val cy = c.top + w0 / 2
        val travel = (1f - w) / 2
        val left = (cx - w / 2 + pan * travel).coerceIn(0f, 1f - w)
        val top = (cy - w / 2).coerceIn(0f, 1f - w)
        return Cam(s, left, top)
    }

    // ------------------------------------------------------------------ 3. SFX
    fun sfx(base: List<SfxCue>, tr: List<Transition>, stickers: List<Sticker>, layers: List<TextLayer>, main: Long): List<SfxCue> {
        val cues = base.toMutableList()
        for (x in tr) when (x.kind) {
            "push" -> cues.add(SfxCue(max(0L, x.t - 90), "whoosh", -11f))
            "whip" -> cues.add(SfxCue(max(0L, x.t - 120), "whip", -10f))
            "zoom" -> cues.add(SfxCue(max(0L, x.t - 60), "whoosh", -13f))
        }
        for (s in stickers) if (cues.none { (it.name == "pop" || it.name == "typing") && abs(it.t - s.t) < 200 }) cues.add(SfxCue(s.t, "pop", -12f))
        for (l in layers) if (l.t in 0..main && cues.none { it.name == "pop" && abs(it.t - l.t) < 200 }) cues.add(SfxCue(l.t, "pop", -13f))
        // same sound twice within 150 ms = one
        val kept = ArrayList<SfxCue>()
        for (c in cues.sortedBy { it.t }) if (kept.none { it.name == c.name && abs(it.t - c.t) < 150 } && c.t <= main + 400) kept.add(c)
        return kept
    }

    // ------------------------------------------------------------------ 4. emphasis punch-ins
    fun punches(base: List<Long>, words: List<CapWord>, covered: List<Span>, hookEnd: Long, main: Long, gap: Long = 2500): List<Long> {
        val out = base.toMutableList()
        for (w in words.filter { it.emph }.sortedBy { it.s }) {
            if (w.s < hookEnd + 300 || w.s > main - 800) continue
            if (out.any { abs(it - w.s) < gap } || covered.any { w.s >= it.s - 300 && w.s < it.e + 300 }) continue
            out.add(w.s)
        }
        return out.distinct().sorted()
    }

    // ------------------------------------------------------------------ the pass
    fun cuts(e: ProEdl): List<Long> { val m = e.map; return (1 until e.keep.size).map { m.segStartOut(it) } }

    fun apply(e: ProEdl, c: Cfg): ProEdl {
        if (c == OFF) return e
        val cartoon = CartoonShort.isOn(e.opt)
        val viral = try { ViralPreset.isOn(e.opt) } catch (_: Throwable) { false }
        var layers = e.layers
        var broll = e.broll
        var sfx = e.sfx
        var stickers = e.stickers
        // the generic auto code window ("for i in range(10)…") he hated; his own code cards (UCODE) stay
        if (c.dropAutoCode && !cartoon) {
            val drop = layers.filter { V148CodeCard.isCode(it) && it.id < V148Project.UCODE0 }
            if (drop.isNotEmpty()) {
                layers = layers - drop.toSet()
                sfx = sfx.filterNot { s -> s.name == "typing" && drop.any { s.t >= it.t - 200 && s.t < it.t + it.dur } }
            }
        }
        val words = e.pages.flatMap { it.words }
        val hookEnd = e.hook?.e ?: 0L
        val cuts = cuts(e)
        var ours = emptyList<BrollSlot>()
        if (c.broll && !cartoon && !viral && e.opt.broll) {
            val painted = broll.filter { it.mode == AutoBroll.MODE }
            if (c.pixabay) {
                // real B-roll replaces FRIDAY's painted filler cards
                val rest = broll - painted.toSet()
                sfx = sfx.filterNot { s -> painted.any { b -> s.t >= b.t - 250 && s.t <= b.t + 300 && s.name in setOf("whoosh", "swoosh", "ding", "pop") } }
                val busy = rest.map { Span(it.t, it.t + it.dur) } + e.cards.map { Span(it.t, it.t + it.dur) } +
                    layers.filter { !V148CodeCard.isCode(it) && it.id >= V146AE.LAYER_ID0 }.map { Span(it.t, it.t + it.dur) } +
                    listOfNotNull(e.endCard?.let { Span(it.s, it.e) })
                ours = pickBroll(words, busy, hookEnd, e.mainMs, cuts).map { BrollSlot(it.t, it.dur, PREFIX + it.query, "full") }
                broll = (rest + ours).sortedBy { it.t }
                stickers = stickers.filterNot { s -> ours.any { s.t < it.t + it.dur && it.t < s.t + s.dur } }
            } else if (painted.size > 1) {
                // no key: each painted card kind at most once (no repeated cards)
                val seen = HashSet<String>()
                val dup = painted.filterNot { seen.add(AutoBroll.parse(it.query)?.name ?: it.query) }.toSet()
                broll = broll - dup
                sfx = sfx.filterNot { s -> dup.any { b -> s.t >= b.t - 250 && s.t <= b.t + 300 } }
            }
        }
        var tr = e.transitions
        if (c.transitions && !cartoon) {
            val add = schedule(ours, cuts, hookEnd, e.mainMs, tr)
            tr = (tr + add).sortedBy { it.t }
            sfx = sfx(sfx, add, stickers, layers, e.mainMs)
        }
        val covered = broll.filter { it.mode != "pip" }.map { Span(it.t, it.t + it.dur) } + e.cards.map { Span(it.t, it.t + it.dur) }
        val punches = if (!cartoon && e.opt.zoom > 0f) punches(e.punches, words, covered, hookEnd, e.mainMs) else e.punches
        return e.copy(layers = layers, broll = broll, sfx = sfx, stickers = stickers, transitions = tr, punches = punches, shadow = c.shadow)
    }

    /** Inserts whose clip could not be fetched leave the edit (with their transitions / whoosh) — never a filler card. Indices of [e].broll. */
    fun dropInserts(e: ProEdl, idx: Set<Int>): ProEdl {
        if (idx.isEmpty()) return e
        val gone = e.broll.filterIndexed { i, _ -> i in idx }
        val tr = e.transitions.filterNot { x -> gone.any { (x.t == it.t && x.kind in IN_KINDS) || (x.t == it.t + it.dur && x.kind == "bump") } }
        val sfx = e.sfx.filterNot { s -> gone.any { s.t >= it.t - 120 && s.t <= it.t && s.name in setOf("whoosh", "swoosh") } }
        return e.copy(broll = e.broll.filterIndexed { i, _ -> i !in idx }, transitions = tr, sfx = sfx)
    }

    // ------------------------------------------------------------------ bottom shadow (multiply) — pure maths, tested
    /** Multiply by a grey g (0..255) == black drawn with alpha 255 − g: exact for his shadow (a pure grey image). */
    fun shadowAlpha(grey: Int): Int = 255 - grey.coerceIn(0, 255)
    fun multiply(v: Int, grey: Int): Int = v * grey.coerceIn(0, 255) / 255
    /** The same pixel through the overlay path (black, alpha = [shadowAlpha]). */
    fun overBlack(v: Int, grey: Int): Int { val a = shadowAlpha(grey); return v * (255 - a) / 255 }
}
