package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * v1.9 "Focused Trader" — the built-in default style, measured from the 9 @the.focused.trader reels
 * (ref_focused_trader/style_guide.md) and Nishant's own preferences (lighter 1.25x punch, his real background, warm grade).
 *
 * The SCENE DIRECTOR runs after ProBuilder (cuts / captions / camera are the v1.8 planner, untouched) and turns the edit
 * into a layout rotation: something visibly changes every 2-4 s —
 *   punch  : held 1.25x close-up, hard cut back to wide (frame 0 is a punch, snap wide at ~0.55 s)
 *   split  : B-roll on the top half, him on the bottom half (camera moves his face down), caption on the seam
 *   paper  : full-screen bright "paper" explainer card (grid, big word, context line)
 *   screen : bright screen card with a CIRCLE face-cam hole at his real face position
 *   cta    : "COMMENT <KEYWORD>" + Follow tap at the end, then his 0.5 s thumbnail
 * plus KEYWORD captions (1-2 big words + small italic context line, chest level, NOT karaoke), whoosh/pop SFX on graphics
 * and a low music bed. Pure Kotlin (unit-tested on the JVM); ProPainter draws it, ProEngine exports it.
 */
data class FocusScene(val s: Long, val e: Long, val kind: String, val text: String = "", val sub: String = "")
data class FocusPlan(val scenes: List<FocusScene>, val splits: List<Span>, val ctaWord: String, val notes: List<String>) {
    fun at(t: Long) = scenes.firstOrNull { t >= it.s && t < it.e }
    fun count(kind: String) = scenes.count { it.kind == kind }
    /** Gaps between visual changes (layout or framing), ms. */
    fun changeGaps(): List<Long> = scenes.zipWithNext { a, b -> b.s - a.s }
    fun summary(): String = "scenes ${scenes.size}: punch ${count("punch")}, split ${count("split")}, paper ${count("paper")}, screen ${count("screen")}, cta ${count("cta")}" +
        (if (scenes.size > 1) ", change every ~%.1fs".format(scenes.dropLast(1).map { it.e - it.s }.average() / 1000.0) else "")
}

object FocusedTrader {
    const val NAME = "Focused Trader"
    const val ID = "focused"
    const val LEMON = 0xFFFDFD03.toInt()

    // ---- numbers from the style guide (median shot 3.3 s, every change 2.2-4.1 s, first change 0.45-2.3 s)
    const val HOOK_PUNCH_MS = 550L
    const val TALK_MS = 3000L
    const val SCENE_MIN_MS = 2000L
    const val SCENE_MAX_MS = 4000L
    const val INSERT_MS = 2300L
    const val CTA_MS = 2600L
    /** Nishant: lighter zoom than the reference's 1.6-2.0x, keep his real background. */
    const val PUNCH_SCALE = 1.25f
    const val WIDE_SCALE = 1.0f
    const val CAP_Y = 0.73f
    /** Split-screen: where his face centre lands (bottom half). */
    const val SPLIT_FACE_Y = 0.75f

    /** v1.10: alternate framing at every jump cut inside a talking scene, so a cut on the same framing reads as a punch. */
    const val ALT_WIDE_SCALE = 1.15f
    const val ALT_PUNCH_SCALE = 1.12f

    /**
     * Talking scenes ("wide" 1.0x / "punch" 1.25x) are split at each jump cut [cuts] (out ms) and alternate
     * 1.0 <-> 1.15 (wide) or 1.25 <-> 1.12 (punch). A piece shorter than 0.6 s keeps the previous framing.
     */
    fun altShots(scenes: List<FocusScene>, cuts: List<Long>): List<Shot> {
        val out = ArrayList<Shot>()
        for (sc in scenes) {
            val base = if (sc.kind == "punch") PUNCH_SCALE else WIDE_SCALE
            if (sc.kind != "wide" && sc.kind != "punch") { out.add(Shot(sc.s, sc.e, base)); continue }
            val alt = if (sc.kind == "punch") ALT_PUNCH_SCALE else ALT_WIDE_SCALE
            val inner = cuts.filter { it > sc.s + 250 && it < sc.e - 250 }.sorted()
            var t = sc.s; var useAlt = false
            for (c in inner) {
                if (c - t < 600 || sc.e - c < 600) continue
                out.add(Shot(t, c, if (useAlt) alt else base)); t = c; useAlt = !useAlt
            }
            out.add(Shot(t, sc.e, if (useAlt) alt else base))
        }
        return out
    }

    /** The saved-preset form (same schema as references the user adds). */
    fun profile() = StyleProfile(
        name = NAME, source = "builtin", avgShotSec = 3.3f, speed = 1.0f, capStyle = CapStyle.KEYWORD, capWords = 4, capCase = "sentence",
        capY = CAP_Y, capColor = 0xFFFFFFFF.toInt(), accent = LEMON, capAnim = "pop", zoomPerMin = 10f, zoomIntensity = 0.25f, transition = "cut",
        sfxDensity = 1f, sfxTypes = listOf("whoosh", "pop"), musicEnergy = "low", brollPerMin = 6f, brollMode = "split", hookStyle = "pop",
        colorLook = "warm", stickers = false, cards = true, progressBar = false, energy = 0.6f,
        notes = "speech from 0 s; punch-in then snap wide; change every 2-4 s; keyword captions chest level; whoosh/pop; low music; Comment-KEYWORD CTA")

    /** ProOptions for this style. Cut settings stay the v1.8 planner's (keeps every spoken sentence). */
    fun options(base: ProOptions = ProOptions()): ProOptions = base.copy(
        speed = 1.0f, captions = true, capStyle = CapStyle.KEYWORD, capWords = 4, capCase = "sentence", capY = CAP_Y, accent = LEMON,
        hook = true, hookStyle = "pop", progressBar = false, zoom = 1f, shake = false, sfx = true, sfxDensity = 1f, music = base.music ?: "loop_hiphop", musicLevel = 1f,
        stickers = true, cards = true, transition = "none", broll = true, brollMode = "split", brollMax = 6, grade = "warm", thumbnail = true,
        styleName = NAME, scenes = ID)

    fun isDefault(name: String?) = name.isNullOrBlank() || StylePresets.key(name) == StylePresets.key(NAME)
}

object FocusDirector {
    private val STOP = setOf("hai", "hain", "ho", "ka", "ki", "ke", "ko", "se", "me", "mein", "aur", "toh", "to", "ye", "yeh", "woh", "wo", "is", "us",
        "ek", "kar", "karo", "karna", "na", "nahi", "bhi", "hi", "jo", "the", "a", "an", "and", "or", "of", "in", "on", "for", "it", "you", "i", "hum",
        "tum", "aap", "apne", "apni", "apna", "kya", "kaise", "tak", "par", "pe", "liye", "lena", "diye", "liya", "raha", "rahe", "hota", "hote", "sakte", "sakta",
        "sakti", "hoti", "diya", "kuch", "sirf", "uske", "baad", "aise", "aisa", "aisi", "kabhi", "aaj", "lag", "jayegi", "jayega", "zaroor", "iss", "isliye",
        "agar", "mere", "meri", "mera", "humne", "aapko", "aapki", "tumhare", "tumhara", "jisme", "kisi", "nayi", "naya", "wala", "wali", "dekhna", "dekho",
        "that", "this", "with", "have", "your", "will", "lekin", "matlab", "bas", "phir", "fir", "abhi", "yahi", "wahi", "unka", "unki", "inka")

    fun clean(w: String) = w.trim().trim('.', ',', '!', '?', '"', '\'', ':', ';', '…', '-')
    // v1.32: also the shared Hinglish/English/Devanagari stop list (checked after transliteration) — "MEIN" got its own card before
    fun isKey(w: String): Boolean { val c = clean(w); return c.length >= 3 && c.lowercase() !in STOP && !Fillers.isFiller(c) && Stopwords.isContent(c) }

    /** 1-2 big keywords + the small context line of a caption page. */
    fun split(pg: CapPage): Pair<List<Int>, List<Int>> {
        val n = pg.words.size
        if (n == 0) return emptyList<Int>() to emptyList()
        var key = pg.words.indices.filter { pg.words[it].emph && isKey(pg.words[it].text) }.take(2)
        if (key.isEmpty()) {
            // no meaningful word -> context-only card (the reference does this too); a lone filler word gets no caption
            val best = pg.words.indices.filter { isKey(pg.words[it].text) }.maxByOrNull { clean(pg.words[it].text).length }
            key = if (best != null) listOf(best) else emptyList()
        }
        // a 2-word key must be adjacent, else keep the first
        if (key.size == 2 && key[1] - key[0] != 1) key = key.take(1)
        val ctx = if (key.isEmpty() && n == 1) emptyList() else pg.words.indices.filter { it !in key }
        return key to ctx
    }

    fun keyText(pg: CapPage): String = split(pg).first.joinToString(" ") { clean(pg.words[it].text) }
    fun ctxText(pg: CapPage): String = split(pg).second.joinToString(" ") { clean(pg.words[it].text) }.lowercase()

    /** ~1 caption card in 3 is lemon yellow (the most important words). */
    fun isLemon(@Suppress("UNUSED_PARAMETER") pg: CapPage, index: Int): Boolean = index % 3 == 0

    /** The CTA keyword: the most repeated meaningful word of the talk. */
    fun ctaWord(pages: List<CapPage>): String {
        val cnt = HashMap<String, Int>()
        for (p in pages) for (w in p.words) { val c = clean(w.text); if (isKey(c) && c.length >= 4) cnt[c.uppercase()] = (cnt[c.uppercase()] ?: 0) + (if (w.emph) 2 else 1) }
        return cnt.entries.sortedWith(compareBy({ -it.value }, { it.key })).firstOrNull()?.key ?: "Friday"
    }

    /**
     * Rewrites [e] into the Focused Trader scene rotation. [brollQueries] are the B-roll search words in order (keyword slots
     * from the transcript when there is no Gemini plan). Never touches keep / speed / captions timing.
     */
    fun apply(e: ProEdl, brollQueries: List<String> = emptyList()): ProEdl {
        val hints = e.cards     // Gemini keyword cards (out time) — preferred words for paper / screen cards
        val main = e.mainMs
        val notes = ArrayList<String>()
        if (main < 4000) {
            notes.add("clip too short for scenes; punch-in only")
            val shots = listOf(Shot(0, min(main, FocusedTrader.HOOK_PUNCH_MS), FocusedTrader.PUNCH_SCALE), Shot(min(main, FocusedTrader.HOOK_PUNCH_MS), e.outMs, FocusedTrader.WIDE_SCALE))
            val fp = FocusPlan(listOf(FocusScene(0, min(main, FocusedTrader.HOOK_PUNCH_MS), "punch"), FocusScene(min(main, FocusedTrader.HOOK_PUNCH_MS), main, "wide")), emptyList(), ctaWord(e.pages), notes)
            return e.copy(hook = if (e.opt.hook) e.hook else null, shots = shots, punches = emptyList(), stickers = emptyList(), transitions = emptyList(), focus = fp,
                sfx = sfx(fp, e.pages, main, e.tail != null))
        }
        // candidate cut points: caption page starts and jump cuts (a layout change on a word boundary looks intentional)
        val bounds = (e.pages.map { it.s } + e.keep.indices.map { e.map.segStartOut(it) }).filter { it in 300 until main }.distinct().sorted()
        fun snap(target: Long, lo: Long, hi: Long): Long {
            val c = bounds.filter { it in lo..hi }.minByOrNull { abs(it - target) }
            return c ?: target.coerceIn(lo, hi)
        }
        val ctaWord = ctaWord(e.pages)
        val ctaStart = max(main - FocusedTrader.CTA_MS, main / 2)
        val scenes = ArrayList<FocusScene>()
        val hookEnd = snap(FocusedTrader.HOOK_PUNCH_MS, 420, 900)
        scenes.add(FocusScene(0, hookEnd, "punch"))
        // rotation after the hook: talk(wide) -> split -> talk(punch) -> paper -> talk(wide) -> split -> talk(punch) -> screen -> ...
        val inserts = listOf("split", "paper", "split", "screen")
        var ins = 0; var talkWide = true; var talkNext = true
        var t = hookEnd
        var q = 0
        while (t < ctaStart - 1200) {
            val kind: String; val target: Long
            if (talkNext) { kind = if (talkWide) "wide" else "punch"; talkWide = !talkWide; target = FocusedTrader.TALK_MS }
            else { kind = inserts[ins % inserts.size]; ins++; target = if (kind == "paper") 2000L else FocusedTrader.INSERT_MS }
            val lo = t + (if (talkNext) FocusedTrader.SCENE_MIN_MS else 1600L)
            val hi = t + (if (talkNext) FocusedTrader.SCENE_MAX_MS else 3000L)
            var end = if (lo >= ctaStart) ctaStart else snap(t + target, lo, min(hi, ctaStart))
            if (ctaStart - end < 1500) end = ctaStart
            var text = ""; var sub = ""
            if (kind != "wide" && kind != "punch") {
                val pg = e.pages.filter { it.s < end && it.e > t }.maxByOrNull { p -> p.words.count { it.emph } * 10 + keyText(p).length }
                text = pg?.let { keyText(it) } ?: ctaWord
                sub = pg?.let { ctxText(it) } ?: ""
                if (kind == "split") { text = brollQueries.getOrNull(q) ?: ""; q++ }
                else hints.firstOrNull { it.t in (t - 1500)..(end + 1500) }?.let { h -> text = h.text; sub = h.sub }
            }
            scenes.add(FocusScene(t, end, kind, text, sub))
            talkNext = !talkNext
            t = end
        }
        if (t < ctaStart) { val last = scenes.removeAt(scenes.size - 1); scenes.add(last.copy(e = ctaStart)); t = ctaStart }
        scenes.add(FocusScene(t, main, "cta", ctaWord, "follow karo"))
        // a split scene with no B-roll query becomes a paper card (graceful: no blank top half)
        val fixed = scenes.map { if (it.kind == "split" && it.text.isBlank()) it.copy(kind = "paper") else it }
        val fp0 = FocusPlan(fixed, fixed.filter { it.kind == "split" }.map { Span(it.s, it.e) }, ctaWord, notes)

        val shots = FocusedTrader.altShots(fixed, e.keep.indices.drop(1).map { e.map.segStartOut(it) }) +
            listOfNotNull(e.tail?.let { Shot(main, e.outMs, FocusedTrader.WIDE_SCALE) })
        val cards = fixed.filter { it.kind == "paper" || it.kind == "screen" || it.kind == "cta" }.map { Card(it.s, it.e - it.s, it.text.uppercase().take(18), it.sub.take(30), it.kind) }
        val broll = fixed.filter { it.kind == "split" }.map { BrollSlot(it.s, it.e - it.s, it.text, "split") }
        // captions sit at chest level below the face on talking-head frames (split frames put them on the seam)
        val camNoSplit = Camera(shots, emptyList(), e.face, false, false, e.opt.zoom)
        val layout = ProBuilder.layout(camNoSplit.faceEnvelope(main), e.opt)
        notes.add(fp0.summary())
        val fp = fp0.copy(notes = notes)
        // v1.11: the hook title is shown in this style too when "Shuru ka title" is on (it was dropped -> "hook (text nahi mila)")
        return e.copy(hook = if (e.opt.hook) e.hook else null, shots = shots, punches = emptyList(), stickers = emptyList(), cards = cards, broll = broll,
            transitions = emptyList(), layout = layout, focus = fp, sfx = if (e.opt.sfx) sfx(fp, e.pages, main, e.tail != null) else emptyList())
    }

    /** Whoosh on every layout change / graphic, pop on keyword captions, ~1 SFX every 2.5-4 s (style guide 1.7). */
    fun sfx(fp: FocusPlan, pages: List<CapPage>, main: Long, thumb: Boolean): List<SfxCue> {
        val cues = ArrayList<SfxCue>()
        for ((i, sc) in fp.scenes.withIndex()) {
            if (i == 0) { cues.add(SfxCue(0, "bass", -12f)); continue }
            when (sc.kind) {
                "split", "paper", "screen", "cta" -> cues.add(SfxCue(max(0, sc.s - 90), "whoosh", -11f))
                "punch" -> if (i == 1 || sc.s < 2500) cues.add(SfxCue(sc.s, "whoosh", -14f))
            }
            if (i == 1) cues.add(SfxCue(sc.s, "whoosh", -12f))       // the snap wide after the hook punch
            if (sc.kind == "cta") cues.add(SfxCue(sc.s + (sc.e - sc.s) * 55 / 100, "click", -9f))
        }
        val busy = cues.map { it.t }.toMutableList()
        for (p in pages) {
            if (p.s >= main) break
            val sc = fp.at(p.s)
            if (sc != null && (sc.kind == "paper" || sc.kind == "screen" || sc.kind == "cta")) continue
            if (busy.any { abs(it - p.s) < 2200 }) continue
            cues.add(SfxCue(p.s, "pop", -18f)); busy.add(p.s)
        }
        if (thumb) cues.add(SfxCue(main, "click", -10f))
        return cues.distinctBy { it.t to it.name }.sortedBy { it.t }
    }
}
