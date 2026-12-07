package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * v1.5 FRIDAY PRO edit engine — pure decision layer (no Android graphics/media; org.json only in ProStyle).
 * Reuses v1.4 Silence / TimeMap / Transcript / Retakes. Times are ms. "src" = raw clip time, "out" = edit time
 * (after cuts AND speed). Unit-tested and run on the desktop for the proof render.
 */

enum class CapStyle(val id: String, val label: String) {
    CREATOR("creator", "Creator (desktop style)"), HORMOZI("hormozi", "Hormozi"), MRBEAST("mrbeast", "MrBeast"),
    MINIMAL("minimal", "Minimal"), NEON("neon", "Neon"), KEYWORD("keyword", "Keyword (Focused Trader)"),
    /** v1.32 default: the server face-reel captions (Montserrat ExtraBold, white + yellow keyword, orange pill on the spoken word). */
    REEL("reel", "Reel (bold + highlight)");
    companion object {
        fun of(s: String?): CapStyle {
            val k = s?.lowercase()?.replace(Regex("[^a-z]"), "") ?: return CREATOR
            return values().firstOrNull { k.contains(it.id) } ?: when {
                k.contains("beast") || k.contains("bold") || k.contains("comic") -> MRBEAST
                k.contains("alex") || k.contains("karaoke") || k.contains("box") -> HORMOZI
                k.contains("clean") || k.contains("simple") || k.contains("subtle") -> MINIMAL
                k.contains("glow") -> NEON
                k.contains("focus") || k.contains("trader") -> KEYWORD
                k.contains("highlight") || k.contains("pill") -> REEL
                else -> CREATOR
            }
        }
    }
}

object Grades {
    /** id -> label. Each id has assets/lut/<id>.lut (33^3 RGB) except none. */
    val ALL = linkedMapOf("cine" to "Cinematic", "clean" to "Clean bright", "moody" to "Moody teal-orange", "warm" to "Warm natural", "none" to "None")
    fun of(s: String?): String {
        val k = s?.lowercase() ?: return "cine"
        return when {
            ALL.containsKey(k) -> k
            k.contains("teal") || k.contains("orange") || k.contains("moody") || k.contains("dark") -> "moody"
            k.contains("bright") || k.contains("clean") || k.contains("natural") && !k.contains("warm") -> "clean"
            k.contains("warm") -> "warm"
            k.contains("none") || k.contains("raw") -> "none"
            else -> "cine"
        }
    }
}

data class ProOptions(
    val cutPauses: Boolean = true,
    val padMs: Int = 130,                     // v1.8: 120-180 ms so word onsets/tails survive phone AAC
    val minSilenceMs: Int = 300,
    val removeRetakes: Boolean = true,
    val removeFillers: Boolean = true,
    val speed: Float = 1.0f,                  // v1.8: his desktop style is 1.0x
    val captions: Boolean = true,
    val capStyle: CapStyle = CapStyle.CREATOR,
    val capWords: Int = 3,
    val capCase: String = "upper",            // upper | lower | sentence
    val capY: Float = 0.73f,                  // centre, fraction of height (chest level); clamped to the safe band
    val accent: Int = YELLOW,
    val accent2: Int = ORANGE,
    val hook: Boolean = true,
    val hookText: String? = null,
    val hookStyle: String = "pop",            // pop | slide | type
    val progressBar: Boolean = false,
    val zoom: Float = 1f,                     // 0 = static, 1 = normal, 2 = aggressive
    val shake: Boolean = true,
    val sfx: Boolean = true,
    val sfxDensity: Float = 1f,               // 0..2
    val music: String? = "loop_hiphop",          // v1.12: Mixkit "Hip Hop 02" (his approved Oct 26 bed)
    val musicLevel: Float = 1f,               // 0..2 relative
    val stickers: Boolean = true,
    val cards: Boolean = true,
    val transition: String = "leak",          // leak | glitch | flash | none
    val broll: Boolean = true,
    val brollMode: String = "full",           // full | pip
    val brollMax: Int = 3,
    val grade: String = "cine",
    val autoBalance: Boolean = true,
    val smoothSkin: Boolean = false,
    val thumbnail: Boolean = true,
    val thumbUri: String? = null,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    val styleName: String? = null,
    /** v1.8 timeline: source spans the user restored / removed (applied after the automatic plan, always win). */
    val forceKeep: List<Span> = emptyList(),
    val forceCut: List<Span> = emptyList(),
    /** v1.8: allow the planner below the 60 % speech safety floor (user confirmed "deep cut"). */
    val deepCut: Boolean = false,
    /** v1.9: scene director ("focused" = Focused Trader layout rotation), null = classic v1.8 PRO look. */
    val scenes: String? = null,
    /** v1.12 Studio: the user's timeline edits as JSON (StudioEdits), applied on top of the automatic plan. */
    val studio: String? = null,
    /** v1.27 jump cuts: light | normal | tight (CutStrength). */
    val cutStrength: String = "normal",
    /** v1.27: internet stock clips only with this explicit toggle (default OFF) — and only when relevant to the spoken words. */
    val stockOptIn: Boolean = false,
    /** v1.27: Devanagari from the phone recogniser shown as Roman Hinglish. */
    val romanCaps: Boolean = true,
    /** v1.27: export 1080x1920 even from a smaller source (default: the source's own size, never smaller). */
    val upscale1080: Boolean = false,
    /** v1.27: caption word fixes from "tap to fix" (word source start ms -> text; "" = remove). */
    val capFix: Map<Long, String> = emptyMap(),
    /** v1.32: his own B-roll (screen recordings / clips he picked, local file paths) — shown in a phone frame in the Creator Reel. */
    val myClips: List<String> = emptyList(),
    /** v1.32 Cartoon Short: his presenter image (local path); null = the bundled cartoon logo. */
    val presenter: String? = null,
    /** v1.48 Video Enhancer settings (V148Enhance.Settings JSON); null = off. */
    val enhance: String? = null,
    /** v1.51: Creator Reel without his own clips gets painted coding cards (no internet, nothing fetched). */
    val autoBroll: Boolean = true,
    /** v1.52: Creator Reel preset "bright" (Viral Bright) | "dark" (Viral Dark); null = the plain Creator Reel (ViralPreset). */
    val viral: String? = null,
    /** v1.52 🧠 Smart Edit (AI Director): the plan drives cards / overlays / text styles / punches (default ON). */
    val smartEdit: Boolean = true,
    /** v1.52: the director plan for THIS video (Director.toJson: Gemini or rules, plus his taps); null = make one. */
    val directorPlan: String? = null,
    /** v1.52: VideoType id (talking | screen | faceless), its region of interest ("l,t,r,b") and the reason (report). */
    val videoType: String? = null,
    val videoRoi: String? = null,
    val videoWhy: String? = null,
    /** v1.53: FRIDAY's own extra cuts (reel weak lead-in, repeated phrase, stutter) — labelled as retakes, never "tumne hataya". */
    val autoCut: List<Span> = emptyList(),
    /** v1.63: caption outline colour (0 = black); his reel's teal #0A343F via the reference look (V163Edit.refLook). */
    val capStroke: Int = 0,
    /** v1.64 🎬 Smart Edit (pro): Gemini watches the video and directs the edit ([V164Run]); the resolved plan (clips on the phone) as JSON. */
    val smartPro: Boolean = false,
    val smartPlan: String? = null,
    /** v1.65 timeline editor: path of the project JSON this export renders (null = a normal FRIDAY / Smart Edit job). */
    val timeline: String? = null,
) {
    companion object {
        const val YELLOW = 0xFFFDE500.toInt()
        const val ORANGE = 0xFFFA963D.toInt()
    }
}

// ============================================================ Gemini plan extras
data class AiIcon(val tMs: Long, val icon: String)
data class AiCard(val tMs: Long, val text: String, val sub: String)
data class AiBroll(val tMs: Long, val durMs: Long, val query: String)
data class ProPlan(val base: AiPlan, val icons: List<AiIcon> = emptyList(), val cards: List<AiCard> = emptyList(),
                   val broll: List<AiBroll> = emptyList(), val fillers: List<Span> = emptyList())

// ============================================================ word timing refinement
object WordAlign {
    /**
     * Gemini gives phrase timings; words inside a phrase are first spread by length (Transcript.wordsFromPhrases),
     * then each inner boundary snaps to the quietest 20 ms frame within +-[searchMs] (syllable gaps), keeping order.
     */
    fun refine(words0: List<Word>, db: FloatArray, frameMs: Int = 20, searchMs: Int = 110): List<Word> {
        if (words0.isEmpty() || db.isEmpty()) return words0
        val words = snapPhrases(words0, db, frameMs)
        if (words.size < 2) return words
        val out = words.toMutableList()
        for (i in 1 until out.size) {
            val a = out[i - 1]; val b = out[i]
            if (a.phraseEnd || b.s != a.e) continue           // only boundaries inside a phrase
            val lo = max(a.s + 60, b.s - searchMs); val hi = min(b.e - 60, b.s + searchMs)
            if (hi <= lo) continue
            var best = b.s; var bv = Float.MAX_VALUE
            var t = lo
            while (t <= hi) {
                val f = (t / frameMs).toInt().coerceIn(0, db.size - 1)
                val v = db[f] + abs(t - b.s) / searchMs.toFloat() * 3f   // prefer staying near the estimate
                if (v < bv) { bv = v; best = t }
                t += frameMs
            }
            out[i - 1] = a.copy(e = best); out[i] = b.copy(s = best)
        }
        return out
    }

    /**
     * Phrase timings from a transcript are often early/late by a few hundred ms. A phrase that starts in silence moves
     * its start to the next voiced frame (<= 800 ms), one that ends in silence pulls its end back; words are then
     * re-spread inside the corrected phrase.
     */
    fun snapPhrases(words: List<Word>, db: FloatArray, frameMs: Int = 20): List<Word> {
        val thr = Silence.threshold(db)
        fun voiced(t: Long) = db[(t / frameMs).toInt().coerceIn(0, db.size - 1)] >= thr
        val out = ArrayList<Word>(words.size)
        var i = 0
        var prevEnd = 0L
        while (i < words.size) {
            var j = i
            while (j < words.size - 1 && !words[j].phraseEnd) j++
            val ph = words.subList(i, j + 1)
            var s = ph.first().s; var e = ph.last().e
            if (!voiced(s)) { var t = s; while (t < s + 800 && t < e - 120 && !voiced(t)) t += frameMs; if (voiced(t)) s = t }
            if (!voiced(e - frameMs)) { var t = e; while (t > e - 800 && t > s + 120 && !voiced(t - frameMs)) t -= frameMs; if (voiced(t - frameMs)) e = t }
            s = max(s, prevEnd)
            if (e - s < 80L * ph.size) e = s + 80L * ph.size
            val w0 = ph.first().s; val span = max(1L, ph.last().e - w0)
            for (w in ph) {
                val ns = s + (w.s - w0) * (e - s) / span; val ne = s + (w.e - w0) * (e - s) / span
                out.add(w.copy(s = ns, e = max(ns + 40, ne)))
            }
            prevEnd = e
            i = j + 1
        }
        return out
    }
}

// ============================================================ fillers ("umm", "matlab" as a filler, false starts)
object Fillers {
    private val HARD = Regex("^(u+m+|u+h+m*|h+m+|a+h*|e+r+m*|um+h+|aa+)$")
    private val SOFT = setOf("matlab", "basically", "like", "actually", "toh", "haan")

    fun isFiller(w: String) = HARD.matches(Transcript.norm(w))

    /** Source spans to cut: hard fillers always; soft fillers only when they stand alone as their own phrase. */
    fun find(words: List<Word>, ai: List<Span> = emptyList()): List<Span> {
        val out = ArrayList<Span>(ai)
        for ((i, w) in words.withIndex()) {
            val n = Transcript.norm(w.text)
            val alone = w.phraseEnd && (i == 0 || words[i - 1].phraseEnd)
            if (HARD.matches(n) || (alone && n in SOFT)) out.add(Span(w.s - 20, w.e + 20))
        }
        return out.sortedBy { it.s }
    }
}

// ============================================================ time map with speed
class ProMap(val keep: List<Span>, val speed: Float) {
    val tm = TimeMap(keep)
    val mainMs: Long get() = (tm.outMs / speed).toLong()
    fun toOut(src: Long): Long = (tm.toOut(src) / speed).toLong()
    fun segStartOut(i: Int): Long = (tm.outStartOf(i) / speed).toLong()
    fun segEndOut(i: Int): Long = ((tm.outStartOf(i) + keep[i].len) / speed).toLong()
    fun segmentAt(out: Long): Int = tm.segmentAt((out * speed).toLong())
    /** Source time playing at output time [out]. */
    fun toSrc(out: Long): Long {
        val o = (out * speed).toLong()
        val i = tm.segmentAt(o)
        return (keep[i].s + (o - tm.outStartOf(i))).coerceAtMost(keep[i].e)
    }
    fun isKept(src: Long) = tm.isKept(src)
}

// ============================================================ captions (word-by-word pages)
data class CapWord(val text: String, val s: Long, val e: Long, val emph: Boolean)
data class CapPage(val s: Long, val e: Long, val words: List<CapWord>, val bigFrom: Int)

object ProCaptions {
    fun casing(t: String, c: String) = when (c) { "lower" -> t.lowercase(); "sentence" -> t; else -> t.uppercase() }

    fun plan(words: List<Word>, map: ProMap, emphasis: Set<String>, o: ProOptions): List<CapPage> {
        if (words.isEmpty()) return emptyList()
        val emph = emphasis.map { Transcript.norm(it) }.filter { it.isNotEmpty() }.toSet()
        data class W(val text: String, val s: Long, val e: Long, val punct: Boolean, val pe: Boolean, val em: Boolean)
        val ws = ArrayList<W>()
        var lastS = -1L
        for (w in words) {
            val clean = w.text.trim().trim('"', '“', '”')
            if (clean.isEmpty() || Fillers.isFiller(clean)) continue
            val mid = (w.s + w.e) / 2
            if (!map.isKept(mid) && map.keep.none { mid >= it.s - 150 && mid <= it.e + 150 }) continue
            var s = map.toOut(w.s); var e = max(s + 60, map.toOut(w.e))
            if (s < lastS) { s = lastS; e = max(e, s + 60) }
            lastS = s
            val n = Transcript.norm(clean)
            val text = casing(clean.trimEnd(',', '.', '!', '?', ';', ':'), o.capCase)
            // v1.32: a stopword is never a highlighted keyword
            ws.add(W(text, s, e, clean.last() in ",.!?;:", w.phraseEnd, (n in emph || n.any { it.isDigit() }) && Stopwords.isContent(clean)))
        }
        // v1.53: "YAANI YAANI" / "USKA USKA" — a stutter the cut kept the edge of is shown once
        val wsD = Stutter.dedupe(ws, { it.text }, { it.s }); ws.clear(); ws.addAll(wsD)
        val maxW = o.capWords.coerceIn(1, 5)
        val maxChars = when (o.capStyle) { CapStyle.MRBEAST -> 12; CapStyle.MINIMAL -> 26; else -> 20 }
        val groups = ArrayList<MutableList<W>>()
        var cur = ArrayList<W>()
        for (w in ws) {
            val chars = cur.sumOf { it.text.length + 1 } + w.text.length
            val gap = if (cur.isEmpty()) 0 else w.s - cur.last().e
            val emphBreak = o.capStyle == CapStyle.CREATOR && cur.any { it.em } && !w.em && cur.size >= 2
            if (cur.isNotEmpty() && (cur.size >= maxW || chars > maxChars || cur.last().punct || gap > 300 || emphBreak || (cur.last().pe && cur.size >= 2))) { groups.add(cur); cur = ArrayList() }
            cur.add(w)
        }
        if (cur.isNotEmpty()) groups.add(cur)
        val out = ArrayList<CapPage>()
        for ((gi, g) in groups.withIndex()) {
            val start = g.first().s
            val next = if (gi + 1 < groups.size) groups[gi + 1].first().s else Long.MAX_VALUE
            val end = min(next, max(g.last().e + 200, start + 300)).coerceAtMost(map.mainMs)
            if (end <= start) continue
            var hasEm = g.any { it.em }
            if (!hasEm && (o.capStyle == CapStyle.CREATOR || o.capStyle == CapStyle.REEL)) {
                // the longest real word carries the line, like the desktop edits (v1.32: never a stopword)
                val l = g.withIndex().filter { Stopwords.isContent(it.value.text) }.maxByOrNull { it.value.text.length }
                if (l != null && l.value.text.length >= 5) { g[l.index] = l.value.copy(em = true); hasEm = true }
            }
            val bigFrom = if (o.capStyle == CapStyle.CREATOR) g.indexOfFirst { it.em }.let { if (it < 0) 0 else it } else 0
            out.add(CapPage(start, end, g.map { CapWord(it.text, it.s, it.e, it.em) }, bigFrom))
        }
        return out
    }
}

// ============================================================ camera (framing, punch-ins, shake)
/** Visible window of the source frame: left/top in 0..1 and zoom [scale] (window = 1/scale of the frame). */
data class Cam(val scale: Float, val left: Float, val top: Float)
data class Shot(val s: Long, val e: Long, val scale: Float)

class Camera(val shots: List<Shot>, val punches: List<Long>, val face: NBox?, val hook: Boolean, val shake: Boolean, val zoom: Float,
             /** v1.9 split-screen windows (out time): his face moves to the bottom half, B-roll covers the top half. */
             val splits: List<Span> = emptyList(),
             /** v1.32 Creator Reel: smooth eased punch-ins that hold, no shake, gentle settle on the first frame. */
             val smooth: Boolean = false,
             /** v1.63 camera-side transition moves (push / whip / zoom / bump), see [V163Edit.move]. */
             val moves: List<Transition> = emptyList()) {
    companion object {
        /** where the face centre should land in the output (fraction of width / height). */
        const val FACE_X = 0.5f
        const val FACE_Y = 0.36f

        fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return 1f - (1f - c).pow(3) }
        fun easeIo(x: Float): Float { val c = x.coerceIn(0f, 1f); return if (c < 0.5f) 4 * c * c * c else 1 - (-2 * c + 2).pow(3) / 2 }
        /** v1.32: gentle sine ease (half the peak speed of easeIo) for the reel's smooth punch-ins. */
        fun easeSine(x: Float): Float { val c = x.coerceIn(0f, 1f); return (0.5 - 0.5 * kotlin.math.cos(Math.PI * c)).toFloat() }

        /** Base (medium) shot: face height ~= 21% of the frame, never below 1.0 or above 1.45. */
        fun baseScale(face: NBox?, zoom: Float): Float {
            if (zoom <= 0f) return 1f
            val fh = face?.let { it.b - it.t } ?: 0.16f
            return (0.21f / max(0.05f, fh)).coerceIn(1.08f, 1.45f)
        }

        /** Alternating framing on every jump cut (medium / close), so cuts look intentional. */
        fun plan(map: ProMap, face: NBox?, zoom: Float): List<Shot> {
            val base = baseScale(face, zoom)
            val close = (base * (1f + 0.14f * zoom.coerceIn(0f, 2f))).coerceAtMost(1.85f)
            val out = ArrayList<Shot>()
            var alt = false
            for (i in map.keep.indices) {
                val s = map.segStartOut(i); val e = map.segEndOut(i)
                // a very short piece keeps the previous framing (a flicker would look like a mistake)
                if (e - s >= 700 || out.isEmpty()) alt = !alt
                out.add(Shot(s, e, if (alt) base else close))
            }
            return out
        }
    }

    private fun shotAt(t: Long): Shot? { for (sh in shots) if (t >= sh.s && t < sh.e) return sh; return shots.lastOrNull() }

    fun inSplit(t: Long) = splits.any { t >= it.s && t < it.e }

    fun at(t: Long): Cam { val c = base(t); return if (moves.isEmpty()) c else V163Edit.move(c, t, moves) }

    private fun base(t: Long): Cam {
        if (splits.isNotEmpty() && inSplit(t)) {
            // full-width wide shot shifted down so the face centre sits at 75 % (top half is covered by the B-roll panel)
            val fx = face?.cx ?: 0.5f; val fy = face?.cy ?: 0.40f
            return Cam(1f, (fx - FACE_X).coerceIn(0f, 0f), (fy - FocusedTrader.SPLIT_FACE_Y).coerceIn(-0.45f, 0f))
        }
        val sh = shotAt(t)
        var s = sh?.scale ?: 1f
        if (sh != null && zoom > 0f) {
            // slow push-in inside a shot (+3%; reel +4% eased, like the desktop ramps)
            val p = ((t - sh.s).toFloat() / max(1L, sh.e - sh.s)).coerceIn(0f, 1f)
            s *= if (smooth) 1f + 0.04f * easeSine(p) else 1f + 0.03f * p
        }
        var dx = 0f; var dy = 0f
        if (smooth) {
            if (hook && zoom > 0f && t < 650) s *= 1f + 0.12f * (1f - easeSine(t / 650f))
            for (p in punches) {
                val d = t - p
                if (d < -320 || d > 1600) continue
                val k = when { d < 0 -> easeSine((d + 320) / 320f); d < 1050 -> 1f; else -> 1f - easeSine((d - 1050) / 550f) }
                s *= 1f + CreatorReel.PUNCH * zoom.coerceAtMost(1.6f) * k
            }
            s = s.coerceIn(1f, 2.2f)
            val w = 1f / s
            val fx = face?.cx ?: 0.5f; val fy = face?.cy ?: 0.40f
            val left = (fx - FACE_X * w).coerceIn(0f, 1f - w)
            val top = min(fy - FACE_Y * w, (face?.t ?: 0.3f) - 0.035f).coerceIn(0f, 1f - w)
            return Cam(s, left, top)
        }
        if (hook && zoom > 0f && t < 600) s *= 1f + 0.22f * (1f - ease(t / 600f))      // hook: punch that settles
        for (p in punches) {
            val d = t - p
            if (d < -120 || d > 520) continue
            val k = when { d < 0 -> easeIo((d + 120) / 120f); d < 260 -> 1f; else -> 1f - easeIo((d - 260) / 260f) }
            s *= 1f + 0.075f * zoom.coerceAtMost(1.6f) * k
            if (shake && d in 0..280) {
                val a = 0.006f * (1f - d / 280f)
                dx += a * sin(d / 280f * 6.283f * 3f); dy += a * 0.6f * sin(d / 280f * 6.283f * 2f + 1f)
            }
        }
        s = s.coerceIn(1f, 2.2f)
        val w = 1f / s
        val fx = face?.cx ?: 0.5f; val fy = face?.cy ?: 0.40f
        val left = (fx - FACE_X * w + dx).coerceIn(0f, 1f - w)
        // keep the top of the head in frame even on the tightest punch-in
        val top = min(fy - FACE_Y * w + dy, (face?.t ?: 0.3f) - 0.035f).coerceIn(0f, 1f - w)
        return Cam(s, left, top)
    }

    /** The face box in OUTPUT coordinates at time [t] (for overlay safety). */
    fun faceOut(t: Long): NBox? {
        val f = face ?: return null
        val c = at(t)
        return NBox((f.l - c.left) * c.scale, (f.t - c.top) * c.scale, (f.r - c.left) * c.scale, (f.b - c.top) * c.scale)
    }

    /** Largest face box over the whole edit (sampled), used for static layout decisions. */
    fun faceEnvelope(endMs: Long): NBox? {
        face ?: return null
        var l = 1f; var tt = 1f; var r = 0f; var b = 0f
        var t = 0L
        while (t <= endMs) { faceOut(t)?.let { l = min(l, it.l); tt = min(tt, it.t); r = max(r, it.r); b = max(b, it.b) }; t += 100 }
        return NBox(l, tt, r, b)
    }
}

// ============================================================ graphics / sound events
data class Sticker(val t: Long, val dur: Long, val icon: String, val x: Float, val y: Float, val size: Float)
data class Card(val t: Long, val dur: Long, val text: String, val sub: String, val kind: String = "keyword")
data class BrollSlot(val t: Long, val dur: Long, val query: String, val mode: String)
data class Transition(val t: Long, val kind: String)
data class SfxCue(val t: Long, val name: String, val gainDb: Float)
data class ProHook(val text: String, val s: Long, val e: Long, val style: String)

data class ProLayout(val capY: Float, val hookY: Float, val pipTop: Float, val pipBottom: Float) {
    companion object {
        const val TOP_LIMIT = 0.40f
        const val CAP_H = 0.11f
        const val HOOK_H = 0.17f
    }
}

data class ProEdl(
    val sourceMs: Long,
    val keep: List<Span>,
    val speed: Float,
    val mainMs: Long,
    val tail: Span?,
    val outMs: Long,
    val pages: List<CapPage>,
    val hook: ProHook?,
    val shots: List<Shot>,
    val punches: List<Long>,
    val stickers: List<Sticker>,
    val cards: List<Card>,
    val broll: List<BrollSlot>,
    val transitions: List<Transition>,
    val sfx: List<SfxCue>,
    val layout: ProLayout,
    val face: NBox?,
    val opt: ProOptions,
    val plan: ProPlan?,
    /** v1.8 cut plan: timeline segments + stats (report / editor). */
    val cut: CutPlan? = null,
    /** v1.52 🧠 Smart Edit plan used for this EDL (null = off / no transcript). */
    val director: Director.Plan? = null,
    /** v1.9 Focused Trader scene plan (null = classic look). */
    val focus: FocusPlan? = null,
    /** v1.12 Studio: user text / emoji layers (edit time) and per-kept-span voice gain (dB, aligned to [keep]). */
    val layers: List<TextLayer> = emptyList(),
    val keepGainDb: FloatArray? = null,
    /** v1.12: YouTube subscribe end card (avatar + handle) in the last seconds; null = none. */
    val endCard: EndCard? = null,
    /** v1.32 Cartoon Short: voice loudness per 20 ms frame of the SOURCE (drives the presenter's mouth / bob). */
    val voiceDb: FloatArray? = null,
    /** v1.63: his bottom shadow (reel_nov1/bottom_shadow.jpg, multiply) under the captions; Settings toggle. */
    val shadow: Boolean = false,
    /** v1.64 Smart Edit (pro): 3D titles behind his head, code windows, strips, emoji pops, thumbnail ([V164Smart.apply]). */
    val smart: V164Smart.Edit? = null,
    /** v1.64.1: why the director's plan could not become [smart] (null = it did, or none was asked) — the export fails loud on it. */
    val smartError: String? = null,
) {
    val map: ProMap get() = ProMap(keep, speed)
    fun camera() = Camera(shots, punches, face, hook != null, opt.shake, opt.zoom, focus?.splits ?: emptyList(), CreatorReel.isOn(opt),
        moves = transitions.filter { it.kind in V163Edit.CAM_KINDS })      // v1.63 push / whip / zoom / return bump ride the camera (GPU matrix)
    fun page(t: Long) = pages.firstOrNull { t >= it.s && t < it.e }
    fun cardAt(t: Long) = cards.firstOrNull { t >= it.t && t < it.t + it.dur }
    fun brollAt(t: Long) = broll.firstOrNull { t >= it.t && t < it.t + it.dur }
}

object ProBuilder {
    const val THUMB_MS = 500L
    const val HOOK_MS = 2200L
    const val CARD_MS = 1150L
    const val STICKER_MS = 1500L

    fun build(speech: List<Span>, totalMs: Long, plan0: ProPlan?, face0: NBox?, o0: ProOptions, db: FloatArray? = null,
              audio: CutAudio? = null, facing: FacingTrack? = null): ProEdl {
        // v1.52 Smart Edit video type: screen recording → zoom / keep overlays off the busy region (ROI) + captions low;
        // faceless → no face anchor (full-frame cards, bigger captions); talking-head → his face as before
        val vtype = VideoType.Kind.of(o0.videoType)
        val face = when (vtype) { VideoType.Kind.SCREEN -> VideoType.roiOf(o0.videoRoi) ?: face0; VideoType.Kind.FACELESS -> null; else -> face0 }
        val o = if (vtype == VideoType.Kind.SCREEN) o0.copy(capY = max(o0.capY, 0.80f)) else o0
        // v1.11: Gemini times that disagree with the audio (e.g. 1.6x stretched) are rescaled / re-anchored, not ignored
        val raw = plan0?.base?.words ?: emptyList()
        val runs = audio?.phrases?.map { it.core }?.takeIf { it.isNotEmpty() } ?: speech
        val fit = TranscriptFit.fix(raw, runs, totalMs, if (raw.isEmpty()) null else SmartCut.transcriptProblem(raw, speech, totalMs))
        val plan = plan0?.let { TranscriptFit.warpPlan(it, fit) }
        val words00 = plan?.base?.words ?: emptyList()
        // v1.53 caption sync: the transcript's timeline is warped onto the real audio first (Gemini phrase times ran up to ~1.5 s early)
        val aligned = if (db != null && db.isNotEmpty()) SpeechAlign.align(words00, db, totalMs).also { SpeechAlign.last = it } else null
        val words0 = aligned?.words ?: words00
        val wordsR = (if (db != null) WordAlign.refine(words0, db) else words0)
            .let { ws -> if (o.romanCaps) ws.map { w -> if (TextUtil.hasDevanagari(w.text)) w.copy(text = CaptionFit.roman(w.text)) else w } else ws }
        // v1.8: SmartCut keeps every spoken sentence (undecoded audio kept, transcript sanity, confident retakes, 60 % floor)
        val audioMs = if (db != null && db.isNotEmpty()) db.size * 20L else totalMs
        // v1.32 Creator Reel: a weak lead-in (greeting / filler) before the strongest opening line is cut, so it opens on the hook
        val reel = CreatorReel.isOn(o) || CartoonShort.isOn(o)      // the cartoon short shares the reel's cuts + captions
        val reelCuts = if (!reel) emptyList() else
            (if (o.hookText.isNullOrBlank()) listOfNotNull(CreatorReel.weakLead(wordsR, CreatorReel.pickHook(wordsR, null))) else emptyList()) +
            (if (o.removeRetakes) CreatorReel.repeats(wordsR).filter { c -> o.forceKeep.none { it.s < c.e && c.s < it.e } } else emptyList())
        // v1.53: stutters ("yaani yaani ke", "uska uska", "us website us website") → keep the last take
        val stut = if (o.removeRetakes) Stutter.cuts(wordsR).filter { c -> o.forceKeep.none { it.s < c.e && c.s < it.e } } else emptyList()
        // v1.53: these are FRIDAY's own cuts → autoCut (v1.52 put them in forceCut, so the report called them "tumne hataya" / "user -3")
        val oc = if (reelCuts.isEmpty() && stut.isEmpty()) o else o.copy(autoCut = o.autoCut + reelCuts + stut)
        val cut = SmartCut.plan(speech, totalMs, audioMs, wordsR, plan?.fillers ?: emptyList(), oc, audio, facing, fit)
        val words = CaptionFix.apply(cut.words, o.capFix)
        // v1.52: final cut-quality pass — no join inside a word (his 11:58 AM "kuch cuts acche nahi hai")
        val keep = if (db != null && db.isNotEmpty()) CutGuard.fix(cut.keep, db, totalMs) else cut.keep
        val speed = o.speed.coerceIn(0.8f, 1.5f)
        val map = ProMap(keep, speed)
        val main = map.mainMs
        val dir = Director.resolve(o, words)       // v1.52 🧠 Smart Edit plan (stored Gemini / his edits, else rules)
        val pages = if (o.captions) ProCaptions.plan(words, map, (plan?.base?.emphasis ?: emptySet()) + (dir?.items?.flatMap { it.emph }?.toSet() ?: emptySet()), o) else emptyList()
        // v1.11: never empty: his text > Gemini hook > opening sentence of the transcript > title > generic
        // v1.32 reel: his typed hook > the strongest line he SAID in the first 15 s (never a template / Gemini headline)
        // v1.51: v1.50 took CreatorReel.pickHook(...)?.text even when it was "" (Gemini's short phrase "AI kya karta hai?"
        // has no content word) -> no hook on his Nov 1 reel. HookBuilder: strongest opening question/claim, <= 5 caps words.
        val hookText = (if (reel) (o.hookText?.trim()?.takeIf { it.isNotEmpty() } ?: HookBuilder.build(words, map)
                ?: CreatorReel.pickHook(words, map)?.text?.takeIf { it.isNotBlank() } ?: "")
            else HookText.pick(o.hookText, plan?.base?.hook, words, plan?.base?.emphasis ?: emptySet(), plan?.base?.title))
            .trim().split(Regex("\\s+")).filter { it.isNotBlank() }.take(6).joinToString(" ")
        val hook = if (o.hook && hookText.isNotBlank()) ProHook(hookText.uppercase(), 0, min(if (reel) CreatorReel.HOOK_SHOW_MS else HOOK_MS, main), o.hookStyle) else null
        val viral = ViralPreset.isOn(o)     // v1.52: beat every ~3 s + 1.2x punch on 1 in 5 cuts
        val shots = if (viral) ViralBeats.shots(map, face, ViralPreset.params(o)) else if (reel) CreatorReel.shots(map, face) else Camera.plan(map, face, o.zoom)

        // punches on emphasis pages after the hook, >= 2.4 s apart (scaled by zoom intensity)
        val punchGap = (2400 / max(0.5f, o.zoom)).toLong()
        val punches = ArrayList<Long>()
        val dirPunch = dir?.items?.filter { it.zoom && map.isKept(it.s + 200) }?.map { map.toOut(it.s + 200) }?.filter { it > (hook?.e ?: 0L) && it < main - 700 } ?: emptyList()
        if (viral && o.zoom > 0f) punches.addAll(ViralBeats.punches((CreatorReel.punches(pages, hook?.e ?: 0L, main) + dirPunch).distinct(), shots))
        else if (reel && o.zoom > 0f) punches.addAll(CreatorReel.punches(pages, hook?.e ?: 0L, main).let { base -> (base + dirPunch.filter { p -> base.none { abs(it - p) < 2200 } }).sorted() })
        else if (o.zoom > 0f) {
            var last = (hook?.e ?: 0L) - punchGap / 2
            for (p in pages) for (w in p.words) if (w.emph && w.s - last >= punchGap && w.s < main - 500) { punches.add(w.s); last = w.s }
            // v1.8: no emphasis words (offline captions / no transcript) -> punch every ~3 s on a caption page or a jump cut
            if (punches.size < main / 6000) {
                val gap = (3000 / max(0.5f, o.zoom)).toLong()
                val starts = (if (pages.isNotEmpty()) pages.map { it.s } else keep.indices.map { map.segStartOut(it) }).sorted()
                last = (hook?.e ?: 0L) - gap / 2
                val extra = ArrayList<Long>()
                for (t in starts) if (t - last >= gap && t < main - 500 && punches.none { abs(it - t) < gap / 2 }) { extra.add(t); last = t }
                punches.addAll(extra); punches.sort()
            }
        }
        val cam = Camera(shots, punches, face, hook != null, o.shake, o.zoom, smooth = reel)
        val env = cam.faceEnvelope(main)
        val layout = layout(env?.let { if (reel) NBox(it.l, it.t, it.r, it.b + CreatorReel.PAD - 0.015f) else it }, o)

        // keyword cards
        val cards = ArrayList<Card>()
        if (o.cards && plan != null && !reel) {
            var last = -10_000L
            for (c in plan.cards.sortedBy { it.tMs }) {
                if (!map.isKept(c.tMs) && map.keep.none { abs(it.s - c.tMs) < 600 }) continue
                val t = map.toOut(c.tMs)
                if (t < (hook?.e ?: 0) + 300 || t > main - CARD_MS - 300 || t - last < 5000) continue
                cards.add(Card(t, CARD_MS, c.text.uppercase().take(18), c.sub.take(28))); last = t
            }
        }
        fun busy(t: Long, d: Long) = cards.any { t < it.t + it.dur + 250 && it.t < t + d + 250 }
        // B-roll cutaways (never over the hook or a card), max o.brollMax, 1.2..2.5 s
        val broll = ArrayList<BrollSlot>()
        // v1.8: no Gemini B-roll plan -> keyword slots from the transcript
        val brollSrc = plan?.broll?.takeIf { it.isNotEmpty() } ?: BrollKeywords.slots(words, o.brollMax + 1)
        if (reel) broll.addAll(CreatorReel.clipSlots(pages, hook?.e ?: 0L, main, o.myClips.size, speed))
        // v1.51: no clips of his -> painted coding cards from his words (beside / above him, never over the face)
        if (reel && !CartoonShort.isOn(o) && o.autoBroll && o.myClips.isEmpty()) {
            // v1.52: the director's cards first (on the lines that need them), then painted cards fill the long face-only stretches
            val gapMs = if (viral) BigCard.GAP_VIRAL_MS else AutoBroll.GAP_MS
            if (dir != null) broll.addAll(Director.slots(dir, map, hook?.e ?: 0L, main, gapMs / 2, viral && o.stockOptIn, 6) { t, d -> busy(t, d) })
            val taken = broll.toList()
            val margin = if (viral) 600L else gapMs      // viral: graphics 40–65 % of the time (his liked creators), ≥ 0.6 s of face between cards
            broll.addAll(AutoBroll.plan(pages, hook?.e ?: 0L, main, { t, d -> busy(t, d) || taken.any { t < it.t + it.dur + margin && it.t < t + d + margin } }, gapMs))
            broll.sortBy { it.t }
        }
        else if (BrollPolicy.stockAllowed(o)) {
            var last = -10_000L
            for (b in brollSrc.sortedBy { it.tMs }.filter { BrollPolicy.relevant(it.query, it.tMs, words) }) {
                if (broll.size >= o.brollMax) break
                val t = map.toOut(b.tMs)
                val d = (b.durMs.coerceIn(1200, 2500) / speed).toLong()
                if (t < (hook?.e ?: 0) + 400 || t + d > main - 400 || busy(t, d) || t - last < 4000 || b.query.isBlank()) continue
                broll.add(BrollSlot(t, d, b.query.trim(), o.brollMode)); last = t
            }
        }
        fun covered(t: Long, d: Long) = busy(t, d) || broll.any { t < it.t + it.dur + 150 && it.t < t + d + 150 }
        // icon stickers beside the face (never over it), >= 2.5 s apart
        val stickers = ArrayList<Sticker>()
        if (o.stickers) {
            // v1.32: an icon pops only on a real keyword he said (never a stopword); reel = his words only, >= 5 s apart
            val src = (if (reel) emptyList() else (plan?.icons ?: emptyList()).map { map.toOut(it.tMs) to it.icon }).toMutableList()
            // v1.52 Smart Edit: the director's overlay icon per line (his words decide the icon, not every noun)
            dir?.items?.filter { it.overlay.isNotEmpty() && map.isKept(it.s + 300) }?.forEach { src.add(map.toOut(it.s + 300) to it.overlay) }
            if (src.isEmpty()) for (p in pages) for (w in p.words) if ((w.emph || reel) && Stopwords.isContent(w.text) && !(reel && Transcript.norm(w.text) in CreatorReel.TOPIC_WORDS))
                Icons.forWord(w.text)?.let { src.add(w.s to it) }
            var last = -10_000L
            var side = 1
            val gapMin = if (reel) 5000L else 2500L
            for ((t, icon) in src.sortedBy { it.first }) {
                if (t < (hook?.e ?: 0) || t > main - 800 || t - last < gapMin || covered(t, STICKER_MS)) continue
                val pos = stickerSpot(cam, t, side, layout, reel) ?: continue
                stickers.add(Sticker(t, STICKER_MS, Icons.norm(icon), pos.first, pos.second, if (reel) CreatorReel.STICKER else STICKER_SIZE)); last = t; side = -side
            }
        }
        // transitions: into/out of cards and B-roll
        val tr = ArrayList<Transition>()
        if (o.transition != "none") {
            for (c in cards) { tr.add(Transition(c.t, o.transition)); tr.add(Transition(c.t + c.dur, "flash")) }
            for (b in broll) if (b.mode != AutoBroll.MODE) { tr.add(Transition(b.t, o.transition)); tr.add(Transition(b.t + b.dur, "flash")) }
        }
        val tail = if (o.thumbnail) (Silence.quietTail(speech, totalMs) ?: Span(max(0, totalMs - THUMB_MS), totalMs)) else null
        val out = main + (tail?.len ?: 0)
        val sfx = if (!o.sfx) emptyList() else if (reel) CreatorReel.sfx(hook, map, punches, stickers, main, tail != null, broll)
            else Sfx.plan(hook, pages, cards, broll, stickers, tr, punches, main, tail != null, o.sfxDensity)
        val edl = ProEdl(totalMs, keep, speed, main, tail, out, pages, hook, shots, punches.toList(), stickers, cards, broll, tr.sortedBy { it.t },
            sfx, layout, face, o, plan, cut, director = dir)
        if (CartoonShort.isOn(o)) return CartoonShort.finish(edl, db)
        if (viral) return ViralBuild.finish(edl, o.stockOptIn, dir?.cta)      // v1.52 Viral Bright / Dark
        if (o.scenes != FocusedTrader.ID) return edl
        // v1.9 Focused Trader: same cuts/captions, scene rotation on top. B-roll words: Gemini plan, else transcript keywords.
        val queries = ((plan?.broll ?: emptyList()).sortedBy { it.tMs }.map { it.query } + BrollKeywords.slots(words, 8).map { it.query })
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
        // v1.27: no random stock by default — the split/B-roll beats use his own footage (punch-ins) unless stock is opted in
        return if (BrollPolicy.stockAllowed(o)) FocusDirector.apply(edl, queries) else FocusDirector.apply(edl, emptyList())
    }

    /** Captions at chest level below the face, hook just above the captions, PiP band between face and captions. */
    fun layout(env: NBox?, o: ProOptions): ProLayout {
        val faceB = env?.b ?: 0.5f
        var cap = CaptionFit.safeY(env, o.capY.coerceIn(0.62f, 0.82f))      // v1.27: 70-86 %, never over the face
        if (cap - ProLayout.CAP_H / 2 < faceB + 0.015f) cap = min(0.84f, faceB + 0.015f + ProLayout.CAP_H / 2)
        cap = max(cap, ProLayout.TOP_LIMIT + ProLayout.CAP_H / 2)
        var hook = cap - 0.01f
        if (hook - ProLayout.HOOK_H / 2 < faceB + 0.01f) hook = faceB + 0.01f + ProLayout.HOOK_H / 2
        val pipTop = max(ProLayout.TOP_LIMIT, faceB + 0.02f)
        val pipBottom = max(pipTop + 0.10f, cap - ProLayout.CAP_H / 2 - 0.015f)
        return ProLayout(cap, hook.coerceAtMost(0.84f), pipTop, pipBottom)
    }

    /** Beside the face at shoulder height near the frame edge, on [side] (1 right / -1 left); falls back to the other side. */
    fun stickerSpot(cam: Camera, t: Long, side: Int, l: ProLayout, reel: Boolean = false): Pair<Float, Float>? {
        val size = if (reel) CreatorReel.STICKER else STICKER_SIZE
        val half = size / 2 * 1.12f
        val hH = half * 1080f / 1920f
        // v1.32 reel: the face box is padded (chin, hair, ~8 %) and checked through every zoom of the sticker's life
        fun faceAt(tt: Long): NBox? = cam.faceOut(tt)?.let { if (reel) CreatorReel.safeFace(it) else it }
        // reel: + tilt / wobble / shadow margin of the drawn icon
        fun clear(box0: NBox): Boolean { val box = if (reel) box0.grow(0.025f) else box0; var tt = t; while (tt < t + STICKER_MS) { val f = faceAt(tt); if (f != null && f.intersects(box)) return false; tt += 66 }; return true }
        val fo = cam.faceOut(t)
        val y = max(ProLayout.TOP_LIMIT + hH, (fo?.let { it.t + (it.b - it.t) * 0.62f } ?: 0.5f)).coerceAtMost(l.capY - ProLayout.CAP_H / 2 - hH - 0.01f)
        val ys = if (reel) listOf(y, l.capY - ProLayout.CAP_H / 2 - hH - 0.01f) else listOf(y)
        for (yy in ys) for (sd in listOf(side, -side)) {
            val x = if (sd > 0) 1f - size / 2 - 0.035f else size / 2 + 0.035f
            val box = NBox(x - half, yy - hH, x + half, yy + hH)
            if (clear(box)) return x to yy
        }
        if (reel) {
            // below the caption band, beside the centre (Shorts UI keeps the bottom ~12 % for its buttons)
            val by = (l.capY + ProLayout.CAP_H / 2 + hH + 0.008f).coerceAtMost(0.885f - hH)
            for (sd in listOf(side, -side)) {
                val x = if (sd > 0) 0.70f else 0.30f
                val box = NBox(x - half, by - hH, x + half, by + hH)
                if (box.t >= l.capY + ProLayout.CAP_H / 2 && clear(box)) return x to by
            }
            return null
        }
        // last resort: centred just above the captions
        val cy = l.capY - ProLayout.CAP_H / 2 - hH - 0.012f
        val cbox = NBox(0.5f - half, cy - hH, 0.5f + half, cy + hH)
        if (cbox.t < ProLayout.TOP_LIMIT) return null
        var tt = t
        while (tt < t + STICKER_MS) { val f = cam.faceOut(tt); if (f != null && f.intersects(cbox)) return null; tt += 100 }
        return 0.5f to cy
    }
    const val STICKER_SIZE = 0.18f
}

// ============================================================ SFX auto placement
object Sfx {
    val NAMES = listOf("whoosh", "swoosh", "pop", "ding", "click", "bass", "typing", "glitch", "riser", "whip")   // v1.63 + whip (CC0, assets/sfx/LICENSES.txt)

    fun plan(hook: ProHook?, pages: List<CapPage>, cards: List<Card>, broll: List<BrollSlot>, stickers: List<Sticker>,
             tr: List<Transition>, punches: List<Long>, main: Long, thumb: Boolean, density: Float): List<SfxCue> {
        if (density <= 0f) return emptyList()
        val cues = ArrayList<SfxCue>()
        val dg = 20 * log10(density.coerceIn(0.3f, 2f)) * 0.5f      // denser = slightly louder too
        if (hook != null) { cues.add(SfxCue(0, "whoosh", -11f + dg)); cues.add(SfxCue(140, "bass", -10f + dg)) }
        for (c in cards) { cues.add(SfxCue(max(0, c.t - 120), "whoosh", -11f + dg)); cues.add(SfxCue(c.t + 180, "ding", -13f + dg)) }
        for (b in broll) cues.add(SfxCue(max(0, b.t - 90), "swoosh", -10f + dg))
        for (t in tr) if (t.kind == "glitch") cues.add(SfxCue(t.t, "glitch", -14f + dg))
        for (s in stickers) cues.add(SfxCue(s.t, if (s.icon in Icons.TECH && density >= 1f) "typing" else "pop", -12f + dg))
        if (density >= 1.2f) for (p in punches) cues.add(SfxCue(p, "click", -17f + dg))
        var lastPop = -10_000L
        val popGap = (3200 / density.coerceIn(0.3f, 2f)).toLong()
        for (p in pages) { val w = p.words.firstOrNull { it.emph } ?: continue; if (w.s - lastPop >= popGap && w.s > (hook?.e ?: 0)) { cues.add(SfxCue(w.s, "pop", -19f + dg)); lastPop = w.s } }
        if (thumb) cues.add(SfxCue(main, "click", -10f + dg))
        // spacing: lower density keeps fewer cues; priority = order of importance
        val prio = mapOf("bass" to 0, "whoosh" to 1, "ding" to 2, "swoosh" to 3, "glitch" to 4, "typing" to 5, "pop" to 6, "click" to 7, "riser" to 8)
        val minGap = (650 / density.coerceIn(0.3f, 2f)).toLong()
        val kept = ArrayList<SfxCue>()
        for (c in cues.sortedWith(compareBy({ prio[it.name] ?: 9 }, { it.t }))) {
            val same = kept.any { abs(it.t - c.t) < minGap && !(it.name == "whoosh" && c.name == "bass") && !(it.name == "whoosh" && c.name == "ding") && !(it.name == "bass" && c.name == "whoosh") && !(it.name == "ding" && c.name == "whoosh") }
            if (!same && c.t <= main + 400) kept.add(c)
        }
        return kept.sortedBy { it.t }
    }
}

// ============================================================ icons (vector-drawn in ProPainter)
object Icons {
    val ALL = listOf("code", "ai", "python", "app", "web", "phone", "laptop", "money", "time", "calendar", "target", "brain", "rocket",
        "idea", "check", "cross", "warning", "fire", "chart", "book", "youtube", "bell", "lock", "bug", "star")
    val TECH = setOf("code", "python", "app", "web", "laptop", "bug")
    private val WORDS = listOf(
        "code|coding|program|programming|developer|coder|dsa" to "code", "python" to "python", "ai|aiml|ml|chatgpt|gemini|robot|bot" to "ai",
        "app|apps|android" to "app", "website|web|html|css|javascript|js|react" to "web", "phone|mobile" to "phone", "laptop|computer|pc" to "laptop",
        "paisa|paise|money|rupay|rupees|earn|kamai|salary|job|naukri|package" to "money", "time|saal|minute|second|din|days|mahine|years" to "time",
        "target|goal|focus" to "target", "dimag|brain|smart|logic" to "brain", "growth|grow|badho|level" to "chart", "idea|tip|tips|trick|secret|samjho" to "idea",
        "sahi|correct|best|perfect|done|guaranteed|pakka" to "check", "galti|mistake|wrong|error|fail|unsuccessful|barbaad" to "cross",
        "warning|dhyan|careful|problem" to "warning", "fire|mast|zabardast|amazing|op" to "fire", "book|padhai|study|seekhna|course" to "book",
        "youtube|video|channel" to "youtube", "subscribe|follow|bell" to "bell", "bug|debug" to "bug", "fast|rocket|launch" to "rocket", "secure|password|hack|hacker" to "lock",
    )
    fun norm(s: String): String { val k = s.lowercase().trim(); return if (k in ALL) k else forWord(k) ?: "star" }
    fun forWord(w: String): String? {
        val n = Transcript.norm(w)
        if (n.isEmpty()) return null
        for ((k, v) in WORDS) if (Regex("^(?:$k)$").matches(n)) return v
        return null
    }
}

// ============================================================ audio: loudness, ducking, bed mix
object Loud {
    /** ITU-R BS.1770 K-weighted, gated integrated loudness of mono PCM (any rate), LUFS. */
    fun lufs(pcm: ShortArray, rate: Int): Float {
        if (pcm.isEmpty()) return -70f
        val x = DoubleArray(pcm.size) { pcm[it] / 32768.0 }
        val y = kWeight(x, rate)
        val blk = (0.4 * rate).toInt(); val hop = (0.1 * rate).toInt()
        val ms = ArrayList<Double>()
        var i = 0
        while (i + blk <= y.size) { var a = 0.0; for (k in i until i + blk) a += y[k] * y[k]; ms.add(a / blk); i += hop }
        if (ms.isEmpty()) { var a = 0.0; for (v in y) a += v * v; ms.add(a / y.size) }
        fun l(m: Double) = -0.691 + 10 * log10(m + 1e-12)
        val abs = ms.filter { l(it) > -70 }
        if (abs.isEmpty()) return -70f
        val rel = l(abs.average()) - 10
        val g = abs.filter { l(it) > rel }
        return l((if (g.isEmpty()) abs else g).average()).toFloat()
    }

    private fun biquad(x: DoubleArray, b0: Double, b1: Double, b2: Double, a1: Double, a2: Double): DoubleArray {
        val y = DoubleArray(x.size); var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (n in x.indices) { val v = b0 * x[n] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x[n]; y2 = y1; y1 = v; y[n] = v }
        return y
    }

    fun kWeight(x: DoubleArray, rate: Int): DoubleArray {
        // pre-filter (high shelf) and RLB high-pass, designed for any rate (same formulas as pyloudnorm)
        val pi = Math.PI
        var f0 = 1681.974450955533; var g = 3.999843853973347; var q = 0.7071752369554196
        var k = Math.tan(pi * f0 / rate); val vh = 10.0.pow(g / 20); val vb = vh.pow(0.4996667741545416)
        var a0 = 1 + k / q + k * k
        val s1 = biquad(x, (vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
        f0 = 38.13547087602444; q = 0.5003270373238773
        k = Math.tan(pi * f0 / rate)
        a0 = 1 + k / q + k * k
        return biquad(s1, 1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
    }

    /** Gain (dB) that brings the voice to [target] LUFS, leaving ~0.4 dB for the music/SFX bed. */
    fun voiceGainDb(voiceLufs: Float, target: Float = -14f, outChannels: Int = 2) =
        (target - 0.4f - (voiceLufs + 10f * log10(outChannels.coerceAtLeast(1).toFloat()))).coerceIn(-12f, 20f)

    /** Soft limiter used on the final mix (device: LimiterProcessor; desktop: the same curve). */
    fun limit(x: Float, knee: Float = 0.80f, ceil: Float = 0.966f): Float {
        val a = abs(x)
        if (a <= knee) return x
        val y = knee + (ceil - knee) * kotlin.math.tanh(((a - knee) / (ceil - knee)).toDouble()).toFloat()
        return if (x < 0) -y else y
    }
}

object Ducking {
    /**
     * Music gain (linear) per [frameMs] frame of OUTPUT time from the voice level: open between phrases,
     * ducked under speech (attack 60 ms, release 350 ms), fade in 0.8 s, fade out 1.2 s at the end.
     */
    fun envelope(voiceDbOut: FloatArray, frameMs: Int, openDb: Float, duckDb: Float, totalMs: Long): FloatArray {
        val n = max(1, (totalMs / frameMs).toInt())
        val thr = if (voiceDbOut.isEmpty()) -40f else Silence.threshold(voiceDbOut)
        val out = FloatArray(n)
        var g = duckDb
        val att = frameMs / 60f; val rel = frameMs / 350f
        for (i in 0 until n) {
            // look ahead 40 ms so the duck lands before the word
            val la = min(voiceDbOut.size - 1, i + 2)
            val speaking = voiceDbOut.isNotEmpty() && i < voiceDbOut.size && (voiceDbOut[i] >= thr || (la >= 0 && voiceDbOut[la] >= thr))
            val target = if (speaking) duckDb else openDb
            g += (target - g) * (if (target < g) min(1f, att) else min(1f, rel))
            var lin = 10f.pow(g / 20f)
            val t = i * frameMs
            if (t < 800) lin *= t / 800f
            val tail = totalMs - t
            if (tail < 1200) lin *= max(0f, tail / 1200f)
            out[i] = lin
        }
        return out
    }
}

object AudioBed {
    const val RATE = 48000

    /**
     * Renders the music + SFX bed (stereo interleaved 16-bit, 48 kHz) in output time. [music] is stereo interleaved
     * 48 kHz (looped), [sfx] mono 48 kHz per name. [musicEnv] = Ducking.envelope (20 ms frames).
     */
    fun render(outMs: Long, music: ShortArray?, musicGain: Float, musicEnv: FloatArray, sfx: Map<String, ShortArray>, cues: List<SfxCue>): ShortArray {
        val frames = (outMs * RATE / 1000).toInt()
        val mix = FloatArray(frames * 2)
        if (music != null && music.size >= 4) {
            val mf = music.size / 2
            for (i in 0 until frames) {
                val e = musicEnv[min(musicEnv.size - 1, i / (RATE / 50))] * musicGain
                val j = (i % mf) * 2
                mix[2 * i] += music[j] / 32768f * e; mix[2 * i + 1] += music[j + 1] / 32768f * e
            }
        }
        for (c in cues) {
            val s = sfx[c.name] ?: continue
            val g = 10f.pow(c.gainDb / 20f)
            val o = (c.t * RATE / 1000).toInt()
            for (k in s.indices) { val i = o + k; if (i < 0 || i >= frames) continue; val v = s[k] / 32768f * g; mix[2 * i] += v; mix[2 * i + 1] += v }
        }
        return ShortArray(mix.size) { (mix[it].coerceIn(-1f, 1f) * 32767).roundToInt().toShort() }
    }

    /** v1.12 (his approved desktop mix): music ~-30 LUFS under his voice (-14), ducked 9 dB while he talks, opens +9 dB in gaps. */
    const val MUSIC_UNDER_LUFS = -30f
    const val MUSIC_OPEN_DB = 9f
    fun musicGain(musicLufs: Float, level: Float): Float = 10f.pow((MUSIC_UNDER_LUFS - musicLufs) / 20f) * level.coerceIn(0f, 2f)

    /** Voice level in OUTPUT time (20 ms frames) from the source level track. */
    fun voiceDbOut(srcDb: FloatArray, map: ProMap, frameMs: Int = 20): FloatArray {
        val n = (map.mainMs / frameMs).toInt()
        return FloatArray(n) { val src = map.toSrc(it.toLong() * frameMs); srcDb[(src / frameMs).toInt().coerceIn(0, max(0, srcDb.size - 1))] }
    }

    /** Loudness of what is kept (the voice as heard). */
    fun keptLufs(pcm16k: ShortArray, keep: List<Span>): Float {
        val total = keep.sumOf { it.len }.toInt() * 16
        val buf = ShortArray(max(1, total))
        var o = 0
        for (k in keep) { val a = (k.s * 16).toInt().coerceIn(0, pcm16k.size); val b = (k.e * 16).toInt().coerceIn(a, pcm16k.size); System.arraycopy(pcm16k, a, buf, o, min(b - a, buf.size - o)); o += b - a }
        return Loud.lufs(buf.copyOf(min(o, buf.size)), 16000)
    }

    fun wav(stereo: ShortArray, rate: Int = RATE): ByteArray {
        val data = stereo.size * 2
        val out = java.io.ByteArrayOutputStream(44 + data)
        fun i32(v: Int) { out.write(v and 255); out.write(v shr 8 and 255); out.write(v shr 16 and 255); out.write(v shr 24 and 255) }
        fun i16(v: Int) { out.write(v and 255); out.write(v shr 8 and 255) }
        out.write("RIFF".toByteArray()); i32(36 + data); out.write("WAVEfmt ".toByteArray()); i32(16); i16(1); i16(2); i32(rate); i32(rate * 4); i16(4); i16(16)
        out.write("data".toByteArray()); i32(data)
        val buf = ByteArray(data)
        for (i in stereo.indices) { buf[2 * i] = (stereo[i].toInt() and 255).toByte(); buf[2 * i + 1] = (stereo[i].toInt() shr 8 and 255).toByte() }
        out.write(buf)
        return out.toByteArray()
    }

    /** Minimal WAV reader: 16-bit PCM, returns (rate, channels, samples interleaved). */
    fun readWav(b: ByteArray): Triple<Int, Int, ShortArray> {
        fun u16(o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)
        fun u32(o: Int) = u16(o) or (u16(o + 2) shl 16)
        var p = 12; var rate = 48000; var ch = 1
        while (p + 8 <= b.size) {
            val id = String(b, p, 4); val len = u32(p + 4)
            if (id == "fmt ") { ch = u16(p + 10); rate = u32(p + 12) }
            if (id == "data") {
                val n = min(len, b.size - p - 8) / 2
                return Triple(rate, ch, ShortArray(n) { u16(p + 8 + 2 * it).toShort() })
            }
            p += 8 + len + (len and 1)
        }
        return Triple(rate, ch, ShortArray(0))
    }

    /** Linear resample of interleaved PCM to 48 kHz stereo. */
    fun toStereo48k(pcm: ShortArray, rate: Int, ch: Int): ShortArray {
        val frames = pcm.size / max(1, ch)
        if (frames == 0) return ShortArray(0)
        val n = (frames.toLong() * RATE / rate).toInt()
        val out = ShortArray(n * 2)
        for (i in 0 until n) {
            val src = i.toDouble() * rate / RATE
            val a = min(frames - 1, src.toInt()); val b2 = min(frames - 1, a + 1); val f = (src - a).toFloat()
            for (c in 0..1) {
                val cc = min(c, ch - 1)
                out[2 * i + c] = (pcm[a * ch + cc] * (1 - f) + pcm[b2 * ch + cc] * f).toInt().toShort()
            }
        }
        return out
    }
}

/** Hand-written JSON (job file + desktop proof). */
object ProJson {
    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    fun edl(e: ProEdl, voiceGainDb: Float, rgb: FloatArray = floatArrayOf(1f, 1f, 1f)): String = buildString {
        append("{\"sourceMs\":").append(e.sourceMs).append(",\"speed\":").append(e.speed).append(",\"mainMs\":").append(e.mainMs).append(",\"outMs\":").append(e.outMs)
        append(",\"keep\":[").append(e.keep.joinToString(",") { "[${it.s},${it.e}]" }).append("]")
        append(",\"tail\":").append(e.tail?.let { "[${it.s},${it.e}]" } ?: "null")
        append(",\"grade\":").append(q(e.opt.grade)).append(",\"autoBalance\":").append(e.opt.autoBalance)
        append(",\"voiceGainDb\":").append(voiceGainDb).append(",\"rgb\":[").append(rgb.joinToString(",")).append("]")
        append(",\"capStyle\":").append(q(e.opt.capStyle.id)).append(",\"hook\":").append(e.hook?.let { q(it.text) } ?: "null")
        append(",\"layout\":{\"capY\":${e.layout.capY},\"hookY\":${e.layout.hookY}}")
        append(",\"sfx\":[").append(e.sfx.joinToString(",") { "{\"t\":${it.t},\"n\":${q(it.name)},\"g\":${it.gainDb}}" }).append("]")
        append(",\"broll\":[").append(e.broll.joinToString(",") { "{\"t\":${it.t},\"d\":${it.dur},\"q\":${q(it.query)}}" }).append("]")
        append(",\"cards\":[").append(e.cards.joinToString(",") { "{\"t\":${it.t},\"text\":${q(it.text)}}" }).append("]")
        append("}")
    }
}

/** Auto exposure / white balance: partial grey-world on mid-tone pixels of a few frames -> per-channel gains. */
object ColorNorm {
    fun gains(frames: List<IntArray>): FloatArray {
        var r = 0.0; var g = 0.0; var b = 0.0; var n = 0
        for (px in frames) { var i = 0; while (i < px.size) { val c = px[i]; val rr = c shr 16 and 255; val gg = c shr 8 and 255; val bb = c and 255
            val l = (rr + gg + bb) / 3; if (l in 40..215) { r += rr; g += gg; b += bb; n++ }; i += 7 } }
        if (n < 100) return floatArrayOf(1f, 1f, 1f)
        r /= n; g /= n; b /= n
        val m = (r + g + b) / 3
        // half-way to neutral, keep skin warmth (red never pulled below 0.97)
        var gr = (1 + 0.5 * (m / r - 1)).toFloat().coerceIn(0.97f, 1.10f)
        var gg = (1 + 0.5 * (m / g - 1)).toFloat().coerceIn(0.92f, 1.10f)
        var gb = (1 + 0.5 * (m / b - 1)).toFloat().coerceIn(0.90f, 1.12f)
        // exposure: lift dark clips toward a 0.45 mean, never darken
        val exp = (0.45 * 255 / m).toFloat().coerceIn(1f, 1.18f).let { 1f + (it - 1f) * 0.7f }
        gr *= exp; gg *= exp; gb *= exp
        return floatArrayOf(gr, gg, gb)
    }
}
