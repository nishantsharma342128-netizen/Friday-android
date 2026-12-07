package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * v1.32 "Creator Reel" — the DEFAULT FRIDAY auto-edit style, ported from the server-side face-reel recipe that made his
 * Oct 29 reel (PIPELINE_NOTES.md / pipeline_funcs.py) after his Oct 30 words on JARVIS's edit: "kitni bekar edit ki hai …
 * mujhe chahiye bilkul same tere jaise video editor".
 *
 *  - Face first: his face is on screen the whole time. No full-screen keyword cards, no template cards ("STEP 1",
 *    "Problem", code cards), no subscribe end card, no internet stock. Only his own words or text he typed.
 *  - Cuts: v1.27 JumpCut (VAD) + SmartCut retakes (repeated / false-start lines: the last good take stays), speed 1.0x,
 *    a weak lead-in before the strongest opening line is cut.
 *  - Captions (CapStyle.REEL): Roman Hinglish, Montserrat ExtraBold 82 px at 1080 w, UPPERCASE, <= 3 words, white with a
 *    #0A343F stroke, keyword #FDE500, the word being spoken on an orange #FA963D pill, centred at 73 % and always below
 *    the chin (ProBuilder.layout + CaptionFit.safeY with the detected face box).
 *  - Camera: alternating wide / close framing on each jump cut with a slow push-in, smooth eased punch-ins (+10 %, i.e.
 *    1.0 -> ~1.12 with the push) on keywords every 2-4 s, no shake; the first frame lands zoomed and settles (hook).
 *  - Hook: the strongest line in the first 15 s (numbers + time units, questions, claims) gives the big hook text,
 *    low-middle, never on the face; captions keep running under it.
 *  - Sound: voice -14 LUFS, Mixkit "Hip Hop 02" ~-28 LUFS under the voice, quiet whoosh on jump cuts, pop on punch-ins.
 *  - Last 0.5 s = thumbnail frame with the title; export 1080x1920 H.264 High, 9 Mbps, AAC 192k.
 * Pure Kotlin (V132Test).
 */
object CreatorReel {
    const val ID = "reel"
    const val NAME = "Creator Reel"
    const val CAP_PX = 82f
    const val PUNCH = 0.10f
    const val HOOK_WINDOW_MS = 15_000L
    const val HOOK_SHOW_MS = 2200L
    /** Words too common in his videos to deserve an icon pop on their own (a YouTube logo on every "video" is noise). */
    val TOPIC_WORDS = setOf("video", "videos", "channel", "time", "din")

    fun isOn(o: ProOptions) = o.scenes == ID

    /** Face padding for overlays (fraction of the frame): every sticker / hook / caption stays outside this, in every frame. */
    const val PAD = 0.08f
    /** Icon pop size (fraction of width) — smaller than the classic 0.18 so it fits beside the shoulders / under the captions. */
    const val STICKER = 0.26f      // v1.52: ~2x (his v1.51 phone test: the bell / icon stickers were tiny)
    /** The face box (output coords) grown by [PAD] on every side plus a little more above for hair. */
    fun safeFace(f: NBox): NBox = NBox(f.l - PAD, f.t - PAD - 0.03f, f.r + PAD, f.b + PAD)

    /** The default look. Keeps the user's own text / trims / timeline edits from [base]. */
    fun options(base: ProOptions = ProOptions()): ProOptions = base.copy(
        scenes = ID, styleName = NAME, capStyle = CapStyle.REEL, capWords = 3, capCase = "upper", capY = 0.73f,
        accent = ProOptions.YELLOW, accent2 = ProOptions.ORANGE, hook = true, hookStyle = "pop", progressBar = false,
        zoom = 1f, shake = false, sfx = true, sfxDensity = 1f, music = base.music ?: "loop_hiphop", musicLevel = 1.26f,
        stickers = true, cards = false, transition = "none", broll = false, stockOptIn = false, brollMax = 0,
        grade = "clean", autoBalance = true, thumbnail = true, speed = 1.0f, cutPauses = true, removeRetakes = true,
        removeFillers = true, cutStrength = "normal", romanCaps = true, upscale1080 = true, viral = null,
    )

    // ------------------------------------------------------------------ hook picker
    data class HookPick(val s: Long, val e: Long, val words: List<Word>, val text: String, val score: Float)

    private val NUM_DIGIT = mapOf("ek" to "1", "do" to "2", "teen" to "3", "char" to "4", "chaar" to "4", "paanch" to "5", "panch" to "5", "chhe" to "6",
        "saat" to "7", "aath" to "8", "nau" to "9", "das" to "10", "bees" to "20", "pachas" to "50", "sau" to "100", "hundred" to "100", "hazaar" to "1000",
        "hazar" to "1000", "thousand" to "1000", "lakh" to "1 LAKH", "two" to "2", "three" to "3", "four" to "4", "five" to "5", "ten" to "10")
    private val NUM_SOFT = setOf("aadha", "adha", "half", "dedh", "dhai", "double", "zero")
    private val UNITS = setOf("minute", "minutes", "min", "second", "seconds", "sec", "ghanta", "ghante", "ghanton", "hour", "hours", "din", "days", "day",
        "mahine", "mahina", "month", "months", "saal", "year", "years", "rupay", "rupaye", "rupees", "rs", "percent", "k", "lakh", "crore", "log", "logon", "logo", "followers", "views", "subscribers")
    private val QUESTION = setOf("kya", "kaise", "kyun", "kyon", "kitna", "kitni", "kitne", "kaun", "kab", "why", "how", "what", "kahan")
    private val STRONG = setOf("bas", "sirf", "only", "free", "best", "secret", "galti", "mistake", "never", "kabhi", "sabse", "puri", "poori", "pura", "guaranteed",
        "pakka", "viral", "paisa", "paise", "ruko", "stop", "literally", "khatam", "over", "shocking", "sach", "truth", "easy", "aasan", "fast", "jaldi", "automatic", "ai")
    private val WEAK = setOf("hello", "hi", "namaste", "namaskar", "doston", "dosto", "guys", "welcome", "swagat", "channel", "subscribe", "like", "share")

    private fun tok(w: Word) = Stopwords.norm(CaptionFit.roman(w.text))

    /** Spoken lines: sentence punctuation, a phrase end, or a gap > 350 ms ends a line (max 16 words). */
    fun lines(words: List<Word>): List<List<Word>> {
        val out = ArrayList<List<Word>>(); var cur = ArrayList<Word>()
        for ((i, w) in words.withIndex()) {
            cur.add(w)
            val end = w.text.trimEnd().lastOrNull()?.let { it in ".!?।" } == true
            val gap = if (i + 1 < words.size) words[i + 1].s - w.e else Long.MAX_VALUE
            if (end || w.phraseEnd || gap > 350 || cur.size >= 16) { out.add(cur); cur = ArrayList() }
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }

    fun score(line: List<Word>): Float {
        val t = line.map { tok(it) }.filter { it.isNotEmpty() }
        if (t.isEmpty()) return -10f
        var s = 0f
        // "ek" / "do" alone are too ambiguous (one / give) to count without a unit after them
        val numAt = t.indexOfFirst { it.any(Char::isDigit) || (it in NUM_DIGIT && it != "ek" && it != "do") }
        val hard = t.indices.any { i -> (t[i].any(Char::isDigit) || (t[i] in NUM_DIGIT && t[i] != "ek")) && t.getOrNull(i + 1)?.let { it in UNITS || it.any(Char::isDigit) } == true }
        val soft = t.indices.any { i -> t[i] in NUM_SOFT && t.getOrNull(i + 1)?.let { it in UNITS } == true }
        if (hard) s += 3f else if (numAt >= 0) s += 1.5f else if (soft) s += 2f
        if (line.last().text.trim().endsWith("?") || t.any { it in QUESTION }) s += 2f
        s += min(2, t.count { it in STRONG }).toFloat()
        val content = t.count { Stopwords.isContent(it) }
        s += when { t.size < 4 -> -2f; t.size <= 14 -> 1f; else -> 0f }
        if (content == 0) s -= 2f
        if (t.count { it in WEAK } >= 1 && !hard) s -= 3f
        return s
    }

    /** The strongest line whose OUTPUT start is inside the first [windowMs] of the edit (null = no words). */
    fun pickHook(words: List<Word>, map: ProMap?, windowMs: Long = HOOK_WINDOW_MS): HookPick? {
        if (words.isEmpty()) return null
        val first = words.first().s
        var best: HookPick? = null
        for (l in lines(words)) {
            val outS = map?.let { if (!it.isKept((l.first().s + l.first().e) / 2) && it.keep.none { k -> abs(k.s - l.first().s) < 300 }) return@let -1L; it.toOut(l.first().s) } ?: (l.first().s - first)
            if (outS < 0 || outS > windowMs) continue
            val sc = score(l) - 0.05f * outS / 1000f
            if (best == null || sc > best.score) best = HookPick(l.first().s, l.last().e, l, hookText(l), sc)
        }
        return best
    }

    /** "do minute mein apni puri video edit kar deta hun" -> "2 MINUTE MEIN PURI VIDEO EDIT". Max 6 words, his words only. */
    fun hookText(line: List<Word>): String {
        val raw = line.map { Stopwords.norm(CaptionFit.roman(it.text)) }.filter { it.isNotEmpty() }
        if (raw.isEmpty()) return ""
        val isQ = line.last().text.trim().endsWith("?")
        val numAt = raw.indices.firstOrNull { i -> (raw[i].any(Char::isDigit) || raw[i] in NUM_DIGIT || raw[i] in NUM_SOFT) && raw.getOrNull(i + 1)?.let { it in UNITS } == true }
            ?: raw.indexOfFirst { it.any(Char::isDigit) }.takeIf { it >= 0 }
        val glue = setOf("mein", "me", "se", "ka", "ki", "ke", "ko")
        val out = ArrayList<String>()
        val from = numAt ?: 0
        for (i in from until raw.size) {
            if (out.size >= 6) break
            val w = raw[i]
            val shown = if (i == numAt) NUM_DIGIT[w] ?: w else w
            if (i == numAt || Stopwords.isContent(w) || (w in glue && out.isNotEmpty() && i + 1 < raw.size && Stopwords.isContent(raw[i + 1]))) out.add(shown)
        }
        if (numAt != null && out.size < 3) {
            // number at the end of the line: take the content words before it
            out.clear(); out.addAll(raw.filter { Stopwords.isContent(it) }.take(5).map { NUM_DIGIT[it] ?: it })
        }
        if (out.isEmpty()) out.addAll(raw.filter { Stopwords.isContent(it) }.take(5))
        while (out.isNotEmpty() && out.last() in glue) out.removeAt(out.size - 1)
        var txt = out.joinToString(" ").uppercase()
        if (isQ && txt.isNotEmpty()) txt += "?"
        return txt
    }

    /**
     * A weak lead-in (greeting / filler, no strong line) before the hook line is cut when the hook line would otherwise
     * start after 3 s. Returns the SOURCE span to cut, or null. Never cuts more than 8 s.
     */
    fun weakLead(words: List<Word>, hook: HookPick?): Span? {
        if (hook == null || words.isEmpty()) return null
        val before = lines(words).filter { it.last().e <= hook.s }
        if (before.isEmpty()) return null
        val lead = hook.s - before.first().first().s
        if (lead < 3000 || lead > 8000) return null
        if (before.any { score(it) > 1f }) return null
        return Span(max(0L, before.first().first().s - 200), hook.s - 60)
    }

    // ------------------------------------------------------------------ repeats / false starts
    private val INTENS = setOf("bahut", "bohot", "jaldi", "dheere", "haan", "nahi", "bilkul", "sach", "very", "no", "yes", "aur")

    /**
     * Immediately repeated words / phrases ("wahan par jakar, wahan par jakar", "main, main"): the FIRST take is cut
     * (source span, from its first word to the start of the repeat), so the last good take stays. Pure.
     */
    fun repeats(words: List<Word>, maxGapMs: Long = 2500): List<Span> {
        val t = words.map { Stopwords.norm(CaptionFit.roman(it.text)) }
        val out = ArrayList<Span>()
        var i = 0
        while (i < t.size) {
            var hit = 0
            for (n in 5 downTo 1) {
                if (i + 2 * n > t.size) continue
                if ((0 until n).any { t[i + it].isEmpty() || t[i + it] != t[i + n + it] }) continue
                if (n == 1 && t[i] in INTENS) continue
                if (words[i + n].s - words[i + n - 1].e > maxGapMs) continue
                hit = n; break
            }
            if (hit > 0) { out.add(Span(max(0L, words[i].s - 40), min(words[i + hit].s - 10, max(words[i + hit - 1].e, words[i + hit].s - 50)))); i += hit } else i++
        }
        return out.filter { it.e > it.s }
    }

    // ------------------------------------------------------------------ camera beats
    /** Wide (1.0, or the base framing for a small face) / close (+14 %) alternating on every jump cut >= 0.7 s. */
    fun shots(map: ProMap, face: NBox?): List<Shot> {
        val fh = face?.let { it.b - it.t } ?: 0.16f
        val base = if (fh >= 0.17f) 1f else Camera.baseScale(face, 1f)
        val close = (base * 1.14f).coerceAtMost(1.6f)
        val out = ArrayList<Shot>(); var alt = false
        for (i in map.keep.indices) {
            val s = map.segStartOut(i); val e = map.segEndOut(i)
            if (e - s >= 700 || out.isEmpty()) alt = !alt
            out.add(Shot(s, e, if (alt) base else close))
        }
        return out
    }

    /** Punch-ins on keywords (content words, numbers) 2.2-4 s apart; gaps longer than 4 s get one on a caption page. */
    fun punches(pages: List<CapPage>, hookEnd: Long, main: Long): List<Long> {
        val cand = ArrayList<Long>()
        for (p in pages) for (w in p.words) if ((w.emph || w.text.any { it.isDigit() }) && Stopwords.isContent(w.text)) cand.add(w.s)
        val out = ArrayList<Long>()
        var last = hookEnd - 1200
        for (t in cand.sorted()) if (t - last >= 2200 && t < main - 700) { out.add(t); last = t }
        // fill holes: never more than ~4 s without a visual beat
        val all = (listOf(hookEnd - 1200) + out + listOf(main)).sorted()
        val extra = ArrayList<Long>()
        for (i in 0 until all.size - 1) {
            var a = all[i]; val b = all[i + 1]
            while (b - a > 4200) {
                val want = a + 3000
                val pick = pages.map { it.s }.filter { it in (a + 2200)..(b - 2200) }.minByOrNull { abs(it - want) } ?: break
                extra.add(pick); a = pick
            }
        }
        return (out + extra).filter { it in 0 until main - 600 }.distinct().sorted()
    }

    const val MYCLIP = "myclip:"
    const val CLIP_MS = 3000L

    /**
     * His own clips (screen recordings / B-roll he picked) as phone-frame cutaways: one ~3 s slot per clip, spread evenly
     * after the hook, starting on a caption page, >= 5 s apart, never in the last 2.5 s. Never internet stock. Pure.
     */
    fun clipSlots(pages: List<CapPage>, hookEnd: Long, main: Long, n: Int, speed: Float = 1f): List<BrollSlot> {
        if (n <= 0 || main < 8000) return emptyList()
        val d = (CLIP_MS / speed).toLong()
        val lo = hookEnd + 1000; val hi = main - 2500 - d
        if (hi <= lo) return emptyList()
        val starts = pages.map { it.s }.filter { it in lo..hi }
        val out = ArrayList<BrollSlot>()
        for (k in 0 until n) {
            val want = lo + (hi - lo) * (k + 1) / (n + 1)
            val t = starts.filter { s -> out.none { abs(it.t - s) < d + 5000 } }.minByOrNull { abs(it - want) } ?: continue
            out.add(BrollSlot(t, d, MYCLIP + k, "phone"))
        }
        return out.sortedBy { it.t }
    }

    /** Low-level event SFX: hook impact, quiet whoosh on jump cuts (>= 2.5 s apart), pop on punch-ins and icon pops, click on the thumbnail. */
    fun sfx(hook: ProHook?, map: ProMap, punches: List<Long>, stickers: List<Sticker>, main: Long, thumb: Boolean, broll: List<BrollSlot> = emptyList()): List<SfxCue> {
        val cues = ArrayList<SfxCue>()
        for (b in broll) { if (b.mode == AutoBroll.MODE) { cues.add(SfxCue(b.t, "pop", -21f)); continue }; cues.add(SfxCue(max(0, b.t - 80), "whoosh", -14f)); cues.add(SfxCue(b.t + b.dur - 60, "swoosh", -17f)) }
        if (hook != null) { cues.add(SfxCue(0, "whoosh", -13f)); cues.add(SfxCue(120, "bass", -12f)) }
        var lastCut = 0L
        for (i in 1 until map.keep.size) {
            val t = map.segStartOut(i)
            if (t - lastCut >= 2500 && t < main - 500 && t > (hook?.e ?: 0)) { cues.add(SfxCue(max(0, t - 60), "whoosh", -18f)); lastCut = t }
        }
        for (p in punches) if (broll.none { it.mode != AutoBroll.MODE && p >= it.t - 300 && p < it.t + it.dur + 200 }) cues.add(SfxCue(p, "pop", -19f))
        for (s in stickers) cues.add(SfxCue(s.t, "pop", -15f))
        if (thumb) cues.add(SfxCue(main, "click", -12f))
        val kept = ArrayList<SfxCue>()
        for (c in cues.sortedBy { it.t }) if (kept.none { abs(it.t - c.t) < 450 && !(it.name == "whoosh" && c.name == "bass") }) kept.add(c)
        return kept
    }

    /** Hook text centre (fraction of height): between the chin and the captions, never over the face. */
    fun hookY(faceBottomOut: Float?, capY: Float): Float {
        val minY = (faceBottomOut ?: 0.55f) + 0.045f
        return max(minY, capY - 0.105f).coerceAtMost(capY - 0.07f)
    }
}
