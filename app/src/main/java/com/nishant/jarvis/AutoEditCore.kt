package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * v1.4 FRIDAY Auto Edit — the pure decision layer (no Android imports, unit-tested, also run on the desktop
 * to produce the demo EDL). Times are milliseconds. "src" = position in the raw clip, "out" = position in the edit.
 */

data class Span(val s: Long, val e: Long) { val len: Long get() = e - s }

/** Normalised rectangle, 0..1, origin top-left. */
data class NBox(val l: Float, val t: Float, val r: Float, val b: Float) {
    val cx get() = (l + r) / 2f
    val cy get() = (t + b) / 2f
    fun intersects(o: NBox) = l < o.r && o.l < r && t < o.b && o.t < b
    fun grow(m: Float) = NBox(l - m, t - m, r + m, b + m)
    /** The same box after zooming the frame by [s] about ([fx],[fy]). */
    fun zoomed(s: Float, fx: Float, fy: Float) = NBox(fx + (l - fx) * s, fy + (t - fy) * s, fx + (r - fx) * s, fy + (b - fy) * s)
}

// ============================================================ silence detection
object Silence {
    data class Opts(
        val frameMs: Int = 20,
        /** pauses at least this long are cut */
        val minSilenceMs: Int = 300,
        /** kept on both sides of speech so words are not clipped */
        val padMs: Int = 120,
        /** voiced blobs shorter than this (clicks, taps) are ignored */
        val minSpeechMs: Int = 100,
        /** 0..1, higher = cuts more (threshold closer to speech level) */
        val strength: Float = 0.35f,
    )

    /** RMS level of each [frameMs] frame of mono 16-bit PCM, in dBFS (-100..0). */
    fun frameDb(pcm: ShortArray, sampleRate: Int, frameMs: Int = 20): FloatArray {
        val n = max(1, sampleRate * frameMs / 1000)
        val frames = pcm.size / n
        val out = FloatArray(frames)
        for (f in 0 until frames) {
            var acc = 0.0
            val o = f * n
            for (i in 0 until n) { val v = pcm[o + i] / 32768.0; acc += v * v }
            val rms = sqrt(acc / n)
            out[f] = max(-100f, (20 * log10(rms + 1e-10)).toFloat())
        }
        return out
    }

    fun percentile(v: FloatArray, p: Float): Float {
        if (v.isEmpty()) return -100f
        val s = v.copyOf(); s.sort()
        return s[min(s.size - 1, max(0, (p * (s.size - 1)).toInt()))]
    }

    /** Adaptive threshold: between the noise floor (10th pct) and the speech level (95th pct). */
    fun threshold(db: FloatArray, strength: Float = 0.35f): Float {
        val floor = percentile(db, 0.10f)
        val peak = percentile(db, 0.95f)
        return floor + max(6f, (peak - floor) * strength)
    }

    /** Speech spans (already padded and merged), or the whole clip when no real silence exists. */
    fun speech(db: FloatArray, opts: Opts = Opts(), totalMs: Long = db.size.toLong() * opts.frameMs): List<Span> {
        if (db.isEmpty()) return emptyList()
        val floor = percentile(db, 0.10f)
        val peak = percentile(db, 0.95f)
        if (peak - floor < 8f) return listOf(Span(0, totalMs))           // no usable contrast: keep everything
        val thr = threshold(db, opts.strength)
        val fm = opts.frameMs.toLong()
        // raw voiced runs
        val runs = ArrayList<Span>()
        var start = -1
        for (i in db.indices) {
            val v = db[i] >= thr
            if (v && start < 0) start = i
            if (!v && start >= 0) { runs.add(Span(start * fm, i * fm)); start = -1 }
        }
        if (start >= 0) runs.add(Span(start * fm, db.size * fm))
        // close short gaps (natural breathing inside a sentence is kept)
        val closed = ArrayList<Span>()
        for (r in runs) {
            val last = closed.lastOrNull()
            if (last != null && r.s - last.e < opts.minSilenceMs) closed[closed.size - 1] = Span(last.s, r.e) else closed.add(r)
        }
        // drop clicks
        val voiced = closed.filter { it.len >= opts.minSpeechMs }
        if (voiced.isEmpty()) return listOf(Span(0, totalMs))
        // pad + merge + clamp
        val out = ArrayList<Span>()
        for (r in voiced) {
            val p = Span(max(0, r.s - opts.padMs), min(totalMs, r.e + opts.padMs))
            val last = out.lastOrNull()
            if (last != null && p.s <= last.e + 40) out[out.size - 1] = Span(last.s, max(last.e, p.e)) else out.add(p)
        }
        return out
    }

    /** Longest silent stretch of at least [len] ms outside [speech] (room tone for the thumbnail tail). */
    fun quietTail(speech: List<Span>, totalMs: Long, len: Long = 500): Span? {
        var best: Span? = null
        var cursor = 0L
        for (sp in speech + Span(totalMs, totalMs)) {
            if (sp.s - cursor >= len && (best == null || sp.s - cursor > best.len)) best = Span(cursor, sp.s)
            cursor = max(cursor, sp.e)
        }
        return best?.let { val mid = (it.s + it.e) / 2; Span(mid - len / 2, mid + len / 2) }
    }
}

// ============================================================ source <-> output time
class TimeMap(val keep: List<Span>) {
    private val outStarts = LongArray(keep.size)
    val outMs: Long

    init {
        var acc = 0L
        for ((i, k) in keep.withIndex()) { outStarts[i] = acc; acc += k.len }
        outMs = acc
    }

    fun outStartOf(i: Int) = outStarts[i]

    /** Output time of a source instant; a cut instant snaps to the start of the next kept span. */
    fun toOut(src: Long): Long {
        for ((i, k) in keep.withIndex()) {
            if (src < k.s) return outStarts[i]
            if (src <= k.e) return outStarts[i] + (src - k.s)
        }
        return outMs
    }

    fun isKept(src: Long) = keep.any { src >= it.s && src <= it.e }

    /** Index of the kept span playing at output time [out]. */
    fun segmentAt(out: Long): Int {
        for (i in keep.indices.reversed()) if (out >= outStarts[i]) return i
        return 0
    }
}

// ============================================================ AI plan (from Gemini) + transcript words
data class Word(val text: String, val s: Long, val e: Long, val phraseEnd: Boolean = false)
data class AiBeat(val tMs: Long, val word: String, val emoji: String)
data class AiPlan(
    val words: List<Word> = emptyList(),
    val hook: String = "",
    val emphasis: Set<String> = emptySet(),
    val beats: List<AiBeat> = emptyList(),
    val title: String = "",
    val description: String = "",
    val hashtags: List<String> = emptyList(),
)

object Transcript {
    /** Splits phrase segments ("t" with start/end) into words with times proportional to their length. */
    fun wordsFromPhrases(phrases: List<Triple<String, Long, Long>>): List<Word> {
        val out = ArrayList<Word>()
        for ((text, s, e0) in phrases) {
            val ws = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (ws.isEmpty()) continue
            val e = max(e0, s + 120L * ws.size)
            val weights = ws.map { it.length + 2 }
            val total = weights.sum().toDouble()
            var acc = 0.0
            for ((i, w) in ws.withIndex()) {
                val ws0 = s + ((e - s) * (acc / total)).toLong()
                acc += weights[i]
                val we = s + ((e - s) * (acc / total)).toLong()
                out.add(Word(w, ws0, we, i == ws.size - 1))
            }
        }
        out.sortBy { it.s }
        return out
    }

    fun norm(w: String) = w.lowercase().replace(Regex("[^a-z0-9\\u0900-\\u097F]"), "")
}

// ============================================================ retakes (he repeats a line -> keep the last take)
object Retakes {
    /** Source spans of earlier takes: a run of >= [minRun] words repeated within the next ~25 words. */
    fun find(words: List<Word>, minRun: Int = 4): List<Span> {
        val n = words.map { Transcript.norm(it.text) }
        val cuts = ArrayList<Span>()
        var i = 0
        while (i < n.size) {
            var found = -1
            var run = 0
            for (len in minOf(8, n.size - i) downTo minRun) {
                val seq = n.subList(i, i + len)
                if (seq.any { it.isEmpty() }) continue
                for (j in (i + len)..minOf(n.size - len, i + len + 25)) {
                    if (n.subList(j, j + len) == seq) { found = j; run = len; break }
                }
                if (found >= 0) break
            }
            if (found >= 0 && words[found].s - words[i].s < 20_000) {
                cuts.add(Span(max(0, words[i].s - 300), max(words[i].s, words[found].s - 60)))
                i = found
            } else i++
        }
        return cuts
    }

    fun subtract(keep: List<Span>, cuts: List<Span>): List<Span> {
        var out = keep
        for (c in cuts) {
            val next = ArrayList<Span>()
            for (k in out) {
                if (c.e <= k.s || c.s >= k.e) { next.add(k); continue }
                if (c.s > k.s) next.add(Span(k.s, c.s))
                if (c.e < k.e) next.add(Span(c.e, k.e))
            }
            out = next
        }
        return out.filter { it.len >= 80 }
    }
}

// ============================================================ captions
data class Caption(val startMs: Long, val endMs: Long, val words: List<String>, val hi: Int)

object Captions {
    fun plan(words: List<Word>, map: TimeMap, emphasis: Set<String>, maxWords: Int = 4, maxChars: Int = 18): List<Caption> {
        if (words.isEmpty()) return emptyList()
        val emph = emphasis.map { Transcript.norm(it) }.filter { it.isNotEmpty() }.toSet()
        data class W(val text: String, val s: Long, val e: Long, val punct: Boolean, val pe: Boolean)
        val ws = ArrayList<W>()
        var lastS = -1L
        for (w in words) {
            val clean = w.text.trim().trim('"', '“', '”')
            if (clean.isEmpty()) continue
            // a word whose whole duration was cut away (cough, retake) is dropped
            val mid = (w.s + w.e) / 2
            if (map.keep.none { mid >= it.s - 400 && mid <= it.e + 400 }) continue
            var s = map.toOut(w.s)
            var e = max(s + 80, map.toOut(w.e))
            if (s < lastS) { s = lastS; e = max(e, s + 80) }
            lastS = s
            ws.add(W(clean.trimEnd(',', '.', '!', '?', ';', ':').uppercase(), s, e, clean.last() in ",.!?;:", w.phraseEnd))
        }
        val groups = ArrayList<MutableList<W>>()
        var cur = ArrayList<W>()
        for (w in ws) {
            val chars = cur.sumOf { it.text.length + 1 } + w.text.length
            val gap = if (cur.isEmpty()) 0 else w.s - cur.last().e
            if (cur.isNotEmpty() && (cur.size >= maxWords || chars > maxChars || cur.last().punct || gap > 350 || (cur.last().pe && cur.size >= 2))) { groups.add(cur); cur = ArrayList() }
            cur.add(w)
        }
        if (cur.isNotEmpty()) groups.add(cur)
        // fold a lonely single word into its neighbour when it still fits
        var i = 0
        while (i < groups.size) {
            val g = groups[i]
            if (g.size == 1 && i > 0 && groups[i - 1].size < maxWords && !groups[i - 1].last().punct &&
                g[0].s - groups[i - 1].last().e < 250 && groups[i - 1].sumOf { it.text.length + 1 } + g[0].text.length <= maxChars + 2) {
                groups[i - 1].add(g[0]); groups.removeAt(i)
            } else i++
        }
        val out = ArrayList<Caption>()
        for ((gi, g) in groups.withIndex()) {
            val start = g.first().s
            val next = if (gi + 1 < groups.size) groups[gi + 1].first().s else Long.MAX_VALUE
            val end = min(next, max(g.last().e + 250, start + 350)).coerceAtMost(map.outMs)
            if (end <= start) continue
            var hi = g.indexOfFirst { Transcript.norm(it.text) in emph }
            if (hi < 0) {
                val longest = g.withIndex().maxByOrNull { it.value.text.length }
                if (longest != null && longest.value.text.length >= 5) hi = longest.index
            }
            out.add(Caption(start, end, g.map { it.text }, hi))
        }
        return out
    }
}

// ============================================================ beats (zoom punches + emoji pops)
data class Beat(val tMs: Long, val emoji: String?, val zoom: Boolean = true)

object Beats {
    private val KEYWORD_EMOJI = listOf(
        "code|coding|program|developer|app|software|website|laptop" to "💻", "ai|chatgpt|gemini|robot|bot" to "🤖",
        "paisa|paise|money|rupay|rupees|earn|kamai|salary|free" to "💰", "secret|trick|hack|tip|tips" to "🤫",
        "fast|speed|jaldi|quick|tez" to "⚡", "phone|mobile|android" to "📱", "idea|samjho|samajh|logic" to "💡",
        "galti|mistake|wrong|error|bug|problem" to "❌", "sahi|correct|best|perfect|done" to "✅", "fire|mast|zabardast|amazing|op" to "🔥",
        "google|search|internet" to "🔍", "time|minute|second|din|days" to "⏰", "follow|subscribe|like" to "👉",
    )

    fun emojiFor(word: String): String? {
        val w = Transcript.norm(word)
        if (w.isEmpty()) return null
        for ((k, e) in KEYWORD_EMOJI) if (Regex("^(?:$k)$").matches(w)) return e
        return null
    }

    /**
     * One beat every [minGap]..[maxGap] ms after the hook: Gemini's beats first, then emphasis words in the
     * captions, then plain zoom punches on cuts / at the gap middle so no stretch is longer than [maxGap].
     */
    fun plan(ai: List<AiBeat>, captions: List<Caption>, map: TimeMap, durMs: Long, hookEndMs: Long = 2800,
             minGap: Long = 2000, maxGap: Long = 4000): List<Beat> {
        val end = durMs - 600
        // 1) Gemini's beats (they carry the emoji), spaced >= minGap
        val chosen = ArrayList<Beat>()
        var last = hookEndMs - minGap
        for (b in ai.filter { map.isKept(it.tMs) }.map { Beat(map.toOut(it.tMs), it.emoji.takeIf { e -> e.isNotBlank() } ?: emojiFor(it.word)) }.sortedBy { it.tMs }) {
            if (b.tMs < hookEndMs || b.tMs > end || b.tMs - last < minGap) continue
            chosen.add(b); last = b.tMs
        }
        // 2) fill every hole longer than maxGap: emphasis words in the captions first, else a punch on a jump cut
        val fill = captions.filter { it.hi >= 0 }.map { Beat(it.startMs, emojiFor(it.words[it.hi])) }
        val out = ArrayList<Beat>()
        var prev = hookEndMs - minGap / 2
        for (b in chosen + Beat(end + maxGap, null)) {
            while (b.tMs - prev > maxGap) {
                val target = prev + (minGap + maxGap) / 2
                val f = fill.filter { it.tMs >= prev + minGap && it.tMs <= prev + maxGap && b.tMs - it.tMs >= minGap }.minByOrNull { abs(it.tMs - target) }
                val nb = f ?: Beat(snapToCut(target, map).coerceIn(prev + minGap, prev + maxGap), null)
                if (nb.tMs > end) break
                out.add(nb); prev = nb.tMs
            }
            if (b.tMs <= end) { out.add(b); prev = b.tMs }
        }
        // emoji pops are rarer than zooms: at most one every 3 s
        var lastEmoji = -10_000L
        return out.map { x -> if (x.emoji != null && x.tMs - lastEmoji >= 3000) { lastEmoji = x.tMs; x } else x.copy(emoji = null) }
    }

    /** Prefer a jump-cut within 700 ms (a punch on the cut hides it). */
    private fun snapToCut(t: Long, map: TimeMap): Long {
        var best = t
        var bd = 701L
        for (i in 1 until map.keep.size) { val c = map.outStartOf(i); val d = abs(c - t); if (d < bd) { bd = d; best = c } }
        return best
    }
}

// ============================================================ zoom curve
class ZoomCurve(private val beats: List<Beat>, private val map: TimeMap, private val hook: Boolean, private val altCuts: Boolean = true) {
    fun scaleAt(out: Long): Float {
        var s = 1f
        // jump cuts: alternate a slight punch-in per kept segment (hides the cut)
        if (altCuts) { val seg = map.segmentAt(out); if (seg % 2 == 1 && map.keep[seg].len >= 900) s = 1.06f }
        // hook: big punch that settles in 450 ms
        if (hook && out < 450) s = max(s, 1.18f - 0.18f * ease(out / 450f))
        for (b in beats) {
            if (!b.zoom) continue
            val d = out - b.tMs
            if (d < 0 || d > 700) continue
            val bump = when {
                d < 90 -> 0.08f * ease(d / 90f)
                d < 340 -> 0.08f
                else -> 0.08f * (1f - ease((d - 340) / 360f))
            }
            s = max(s, s + bump)
        }
        return s.coerceIn(1f, 1.3f)
    }

    private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return 1f - (1f - c) * (1f - c) }
    companion object { const val MAX = 1.3f }
}

// ============================================================ face-safe layout
data class Layout(val captionY: Float, val hookY: Float, val emojiY: Float, val emojiX: Float, val focusX: Float, val focusY: Float) {
    companion object {
        const val TOP_LIMIT = 0.40f
        const val CAPTION_H = 0.075f
        const val HOOK_H = 0.15f
        const val EMOJI_H = 0.07f
        fun captionBox(y: Float) = NBox(0.06f, y - CAPTION_H / 2, 0.94f, y + CAPTION_H / 2)
        fun hookBox(y: Float) = NBox(0.05f, y - HOOK_H / 2, 0.95f, y + HOOK_H / 2)
        fun emojiBox(x: Float, y: Float) = NBox(x - 0.07f, y - EMOJI_H / 2, x + 0.07f, y + EMOJI_H / 2)
    }

    fun boxes() = listOf(captionBox(captionY), hookBox(hookY), emojiBox(emojiX, emojiY))
}

object SafeLayout {
    /**
     * Captions at chest level (~73%), hook in the lower middle, emoji just above the captions, nothing in the top
     * 40% and nothing over the face — the face box is grown by the strongest zoom first.
     */
    fun plan(face: NBox?): Layout {
        val fx = face?.cx?.coerceIn(0.3f, 0.7f) ?: 0.5f
        val fy = face?.cy?.coerceIn(0.2f, 0.6f) ?: 0.42f
        val f = face?.zoomed(ZoomCurve.MAX, fx, fy)?.grow(0.02f)
        val floor = Layout.TOP_LIMIT
        var cap = 0.73f
        if (f != null && Layout.captionBox(cap).intersects(f)) cap = min(0.90f, f.b + Layout.CAPTION_H / 2 + 0.01f)
        var hook = 0.585f
        val hb = { y: Float -> Layout.hookBox(y) }
        val fitsAbove = { y: Float -> hb(y).t >= floor && (f == null || !hb(y).intersects(f)) && hb(y).b <= Layout.captionBox(cap).t - 0.005f }
        if (!fitsAbove(hook)) {
            hook = if (f != null) max(hook, f.b + Layout.HOOK_H / 2 + 0.01f) else hook
            if (!fitsAbove(hook)) hook = min(0.92f, Layout.captionBox(cap).b + Layout.HOOK_H / 2 + 0.01f)   // below the captions
        }
        hook = max(hook, floor + Layout.HOOK_H / 2)
        var ey = Layout.captionBox(cap).t - Layout.EMOJI_H / 2 - 0.012f
        var ex = 0.5f
        if (ey - Layout.EMOJI_H / 2 < floor || (f != null && Layout.emojiBox(ex, ey).intersects(f))) {
            // beside the captions instead (right edge)
            ex = 0.86f; ey = cap - Layout.CAPTION_H - 0.01f
            if (f != null && Layout.emojiBox(ex, ey).intersects(f)) ey = Layout.captionBox(cap).b + Layout.EMOJI_H / 2 + 0.01f
        }
        return Layout(cap, hook, ey.coerceAtMost(0.95f), ex, fx, fy)
    }

    /** True when no overlay box enters the top 40% or the (zoom-grown) face box. */
    fun isSafe(l: Layout, face: NBox?): Boolean {
        val f = face?.zoomed(ZoomCurve.MAX, l.focusX, l.focusY)
        return l.boxes().all { b -> b.t >= Layout.TOP_LIMIT - 1e-4f && (f == null || !b.intersects(f)) }
    }
}

// ============================================================ options + EDL
data class EditOptions(
    val cutPauses: Boolean = true,
    val captions: Boolean = true,
    val grade: String = "cine",            // cine | warm | none
    val hook: Boolean = true,
    val hookText: String? = null,          // override
    val beats: Boolean = true,
    val music: String? = "loop_lofi",      // asset id, content uri, or null
    val musicVolume: Float = 0.12f,
    val thumbnail: Boolean = true,
    val thumbUri: String? = null,          // null = auto frame with the hook text
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 0,
    val minSilenceMs: Int = 300,
    val padMs: Int = 120,
    val removeRetakes: Boolean = true,
)

data class Hook(val text: String, val startMs: Long, val endMs: Long)

data class Edl(
    val sourceMs: Long,
    val keep: List<Span>,
    val tail: Span?,              // 0.5 s of room tone under the thumbnail frame
    val outMs: Long,
    val captions: List<Caption>,
    val hook: Hook?,
    val beats: List<Beat>,
    val layout: Layout,
    val face: NBox?,
    val grade: String,
    val music: String?,
    val musicVolume: Float,
    val thumbnail: Boolean,
    val thumbStartMs: Long,
) {
    val map: TimeMap get() = TimeMap(keep)
    fun zoom() = ZoomCurve(beats, map, hook != null)
}

object EdlBuilder {
    const val THUMB_MS = 500L
    const val HOOK_MS = 2800L

    fun build(speech: List<Span>, totalMs: Long, plan: AiPlan?, face: NBox?, o: EditOptions): Edl {
        var keep = if (o.cutPauses && speech.isNotEmpty()) speech else listOf(Span(0, totalMs))
        if (o.removeRetakes && plan != null) keep = Retakes.subtract(keep, Retakes.find(plan.words))
        // noise before his first word / after his last word is dead air too
        if (o.cutPauses && plan != null && plan.words.isNotEmpty()) {
            val a = plan.words.first().s - 250; val b = plan.words.last().e + 400
            keep = keep.mapNotNull { k -> val s = max(k.s, a); val e = min(k.e, b); if (e - s >= 80) Span(s, e) else null }
        }
        keep = trimOut(keep, o.trimStartMs, o.trimEndMs)
        if (keep.isEmpty()) keep = listOf(Span(0, min(totalMs, 1000)))
        val map = TimeMap(keep)
        val words = plan?.words ?: emptyList()
        val captions = if (o.captions) Captions.plan(words, map, plan?.emphasis ?: emptySet()) else emptyList()
        val hookText = (o.hookText ?: plan?.hook ?: "").trim().let { if (it.split(" ").size > 6) it.split(" ").take(6).joinToString(" ") else it }
        val hook = if (o.hook && hookText.isNotBlank()) Hook(hookText.uppercase(), 0, min(HOOK_MS, map.outMs)) else null
        val beats = if (o.beats) Beats.plan(plan?.beats ?: emptyList(), captions, map, map.outMs, if (hook != null) HOOK_MS else 1500) else emptyList()
        val tail = if (o.thumbnail) (Silence.quietTail(speech, totalMs) ?: Span(max(0, totalMs - THUMB_MS), totalMs)) else null
        val out = map.outMs + (tail?.len ?: 0)
        return Edl(totalMs, keep, tail, out, captions, hook, beats, SafeLayout.plan(face), face,
            o.grade, o.music, o.musicVolume, o.thumbnail, map.outMs)
    }

    /** Removes [startMs] / [endMs] of OUTPUT time from the front / back of the kept spans. */
    fun trimOut(keep: List<Span>, startMs: Long, endMs: Long): List<Span> {
        var k = keep.toMutableList()
        var cut = startMs
        while (cut > 0 && k.isNotEmpty()) {
            val f = k[0]
            if (f.len <= cut) { cut -= f.len; k.removeAt(0) } else { k[0] = Span(f.s + cut, f.e); cut = 0 }
        }
        cut = endMs
        while (cut > 0 && k.isNotEmpty()) {
            val l = k.last()
            if (l.len <= cut) { cut -= l.len; k.removeAt(k.size - 1) } else { k[k.size - 1] = Span(l.s, l.e - cut); cut = 0 }
        }
        k = k.filter { it.len >= 80 }.toMutableList()
        return k
    }

    // ---- JSON for the desktop proof renderer and the job file (hand-written: no org.json needed)
    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    fun toJson(e: Edl): String = buildString {
        append("{\"sourceMs\":").append(e.sourceMs).append(",\"outMs\":").append(e.outMs)
        append(",\"keep\":[").append(e.keep.joinToString(",") { "[${it.s},${it.e}]" }).append("]")
        append(",\"tail\":").append(e.tail?.let { "[${it.s},${it.e}]" } ?: "null")
        append(",\"captions\":[").append(e.captions.joinToString(",") { c ->
            "{\"s\":${c.startMs},\"e\":${c.endMs},\"hi\":${c.hi},\"words\":[${c.words.joinToString(",") { q(it) }}]}" }).append("]")
        append(",\"hook\":").append(e.hook?.let { "{\"text\":${q(it.text)},\"s\":${it.startMs},\"e\":${it.endMs}}" } ?: "null")
        append(",\"beats\":[").append(e.beats.joinToString(",") { "{\"t\":${it.tMs},\"emoji\":${it.emoji?.let(::q) ?: "null"}}" }).append("]")
        val l = e.layout
        append(",\"layout\":{\"captionY\":${l.captionY},\"hookY\":${l.hookY},\"emojiY\":${l.emojiY},\"emojiX\":${l.emojiX},\"focusX\":${l.focusX},\"focusY\":${l.focusY}}")
        append(",\"face\":").append(e.face?.let { "[${it.l},${it.t},${it.r},${it.b}]" } ?: "null")
        append(",\"grade\":").append(q(e.grade)).append(",\"music\":").append(e.music?.let(::q) ?: "null")
        append(",\"musicVolume\":").append(e.musicVolume).append(",\"thumbnail\":").append(e.thumbnail).append(",\"thumbStartMs\":").append(e.thumbStartMs)
        append("}")
    }
}
