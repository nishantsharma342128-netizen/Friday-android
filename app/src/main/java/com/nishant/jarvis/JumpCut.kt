package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * v1.27 real jump cuts (pure, unit-tested on his Oct 29 take). The v1.10 planner kept 12 half-second pauses and his
 * fiddling noise because its detector was energy-only and its pads/bridges stacked up. This pass:
 *  1. [JumpVad]: 20 ms frames, adaptive floor/peak, a frame is *speech core* only when it is loud (peak-22 dB) AND voiced
 *     (normalised autocorrelation in the 80-400 Hz pitch range at 8 kHz) — handling noise, taps and rustle have no pitch.
 *     Cores grow into neighbouring frames above peak-34 dB (unvoiced consonants, word tails) for up to 240 ms.
 *  2. [JumpCut.plan]: every gap longer than the strength's max gap is removed, keeping a head/tail pad; leading and trailing
 *     non-speech is cut; isolated short blobs far from speech (a cough, a click) are dropped; filler words are cut;
 *     edges land on video frame boundaries; joins get a short audio crossfade ([XFADE_MS]).
 *  3. [JumpCut.tighten] intersects the planner's keep list with that, so retake/look-away cuts survive.
 */
enum class CutStrength(val id: String, val label: String, val maxGapMs: Long, val headPadMs: Long, val tailPadMs: Long, val helper: String) {
    LIGHT("light", "Light", 450, 140, 160, "Saans ke chhote ruk rehne do"),
    NORMAL("normal", "Normal", 250, 90, 120, "Har chup kategi (recommended)"),
    TIGHT("tight", "Tight", 160, 60, 80, "Ekdum fast, non-stop baat");
    companion object {
        fun of(s: String?): CutStrength = values().firstOrNull { it.id.equals(s?.trim(), true) || it.label.equals(s?.trim(), true) } ?: NORMAL
    }
}

object JumpVad {
    const val FRAME_MS = 20

    data class Result(val spans: List<Span>, val floorDb: Float, val peakDb: Float, val coreFrames: Int, val frames: Int, val ok: Boolean,
                      val db: FloatArray = FloatArray(0)) {
        val speechMs: Long get() = spans.sumOf { it.len }
    }

    fun frameDb(pcm: ShortArray, sr: Int): FloatArray = Silence.frameDb(pcm, sr, FRAME_MS)

    /** Pitch voicing (0..1) of the 40 ms window centred on frame [i]; [y] is 8 kHz mono. */
    fun voicing(y: FloatArray, i: Int): Float {
        val c = i * 160 + 80
        val a0 = c - 160; val a1 = c + 160
        if (a0 < 0 || a1 > y.size) return 0f
        var mean = 0f
        for (k in a0 until a1) mean += y[k]
        mean /= 320f
        val s = FloatArray(320) { y[a0 + it] - mean }
        var best = 0f
        for (lag in 20 until 100) {            // 400 .. 80 Hz
            var ab = 0.0; var aa = 0.0; var bb = 0.0
            val n = 320 - lag
            for (k in 0 until n) { val p = s[k]; val q = s[k + lag]; ab += p * q; aa += p * p; bb += q * q }
            val r = (ab / sqrt(aa * bb + 1e-12)).toFloat()
            if (r > best) best = r
        }
        return best
    }

    /** 8 kHz float copy (pair-averaged from 16 kHz, nearest-sample otherwise). */
    fun to8k(pcm: ShortArray, sr: Int): FloatArray {
        if (sr == 8000) return FloatArray(pcm.size) { pcm[it] / 32768f }
        if (sr == 16000) return FloatArray(pcm.size / 2) { (pcm[2 * it] + pcm[2 * it + 1]) / 65536f }
        val n = (pcm.size.toLong() * 8000 / sr).toInt()
        return FloatArray(n) { pcm[min(pcm.size - 1, (it.toLong() * sr / 8000).toInt())] / 32768f }
    }

    fun detect(pcm: ShortArray, sr: Int): Result {
        val db = frameDb(pcm, sr)
        val n = db.size
        if (n == 0) return Result(emptyList(), -100f, -100f, 0, 0, false)
        val floor = Silence.percentile(db, 0.10f)
        val peak = Silence.percentile(db, 0.95f)
        if (peak - floor < 10f) return Result(listOf(Span(0, n * 20L)), floor, peak, 0, n, false)
        val coreThr = max(floor + 10f, peak - 22f)
        val edgeThr = max(floor + 6f, peak - 34f)
        val y = to8k(pcm, sr)
        val core = BooleanArray(n)
        for (i in 0 until n) if (db[i] >= coreThr && voicing(y, i) >= 0.45f) core[i] = true
        val sp = core.copyOf()
        // grow into consonants/word tails: unvoiced frames above edgeThr for up to 240 ms; soft VOICED frames (sentence-final
        // syllables trailing off) for as long as they stay voiced and above edgeThr
        val vCache = HashMap<Int, Boolean>()
        fun softVoiced(j: Int) = vCache.getOrPut(j) { voicing(y, j) >= 0.45f }
        for (i in 0 until n) if (core[i]) {
            var j = i - 1; var k = 0
            while (j >= 0 && db[j] >= edgeThr && !sp[j] && (k < 12 || softVoiced(j))) { if (!softVoiced(j)) k++; sp[j] = true; j-- }
            j = i + 1; k = 0
            while (j < n && db[j] >= edgeThr && !sp[j] && (k < 12 || softVoiced(j))) { if (!softVoiced(j)) k++; sp[j] = true; j++ }
        }
        val spans = ArrayList<Span>()
        var st = -1
        fun close(e: Int) {
            var c = 0
            for (q in st until e) if (core[q]) c++
            if (c >= 4) spans.add(Span(st * 20L, e * 20L))      // >= 80 ms of voiced core
        }
        for (i in 0 until n) {
            if (sp[i] && st < 0) st = i
            if (!sp[i] && st >= 0) { close(i); st = -1 }
        }
        if (st >= 0) close(n)
        return Result(spans, floor, peak, core.count { it }, n, spans.isNotEmpty(), db)
    }
}

object JumpCut {
    const val XFADE_MS = 15
    const val ISOLATED_MS = 350L
    const val ISOLATED_GAP_MS = 1200L
    private val FILLER = Regex("^(u+m+|u+h+m*|a+h+|a{3,}|h+m+|e+r+m*|e+h+|अ+|उ+म+|हम्?म+|ह्म+|अम्+)$")

    data class Plan(val keep: List<Span>, val totalMs: Long, val speechMs: Long, val pausesRemoved: Int, val fillersRemoved: Int,
                    val leadCutMs: Long, val tailCutMs: Long, val strength: CutStrength, val vadOk: Boolean) {
        val outMs: Long get() = keep.sumOf { it.len }
        val savedMs: Long get() = totalMs - outMs
    }

    /** Result-card numbers for any keep list: pauses removed inside the talk, seconds saved, lead/tail trimmed. */
    data class Stats(val pausesRemoved: Int, val savedMs: Long, val leadCutMs: Long, val tailCutMs: Long, val outMs: Long, val totalMs: Long) {
        /** "Pauses removed: 9 · saved 38.8 s (shuru ke 19.8 s bhi)" */
        fun line(): String {
            val sb = StringBuilder("Pauses removed: $pausesRemoved · saved ${sec(savedMs)} s")
            if (leadCutMs >= 1000) sb.append(" (shuru ke ${sec(leadCutMs)} s bhi)")
            return sb.toString()
        }
    }

    fun sec(ms: Long) = String.format(java.util.Locale.US, "%.1f", ms / 1000.0)

    fun stats(keep: List<Span>, totalMs: Long): Stats {
        if (keep.isEmpty()) return Stats(0, 0, 0, 0, totalMs, totalMs)
        val out = keep.sumOf { it.len }
        var pauses = 0
        for (i in 1 until keep.size) if (keep[i].s - keep[i - 1].e >= 40) pauses++
        return Stats(pauses, max(0, totalMs - out), keep.first().s, max(0, totalMs - keep.last().e), out, totalMs)
    }

    fun isFiller(w: String): Boolean = FILLER.matches(w.trim().lowercase().trim { !it.isLetter() })

    /** Filler-word spans ("umm", "aaa", "hmm") from a trusted transcript; very long ones are left alone (timing doubt). */
    fun fillerSpans(words: List<Word>): List<Span> = words.filter { isFiller(it.text) && it.e - it.s in 80..1200 }.map { Span(it.s, it.e) }

    fun frameMs(fps: Float) = 1000.0 / (if (fps > 1f) fps else 30f)
    fun snapDown(ms: Long, fps: Float): Long { val f = frameMs(fps); return (Math.floor(ms / f) * f).toLong() }
    fun snapUp(ms: Long, fps: Float): Long { val f = frameMs(fps); return (Math.ceil(ms / f - 1e-9) * f).toLong() }

    /** The cut list from VAD speech spans. */
    fun plan(speech: List<Span>, totalMs: Long, st: CutStrength = CutStrength.NORMAL, fillers: List<Span> = emptyList(),
             fps: Float = 30f, vadOk: Boolean = true): Plan {
        val sorted = speech.filter { it.len > 0 }.sortedBy { it.s }
        if (sorted.isEmpty()) return Plan(listOf(Span(0, totalMs)), totalMs, totalMs, 0, 0, 0, 0, st, false)
        // 1. close natural gaps (<= max gap) so a breath inside a sentence stays
        val merged = ArrayList<Span>()
        for (r in sorted) {
            val l = merged.lastOrNull()
            if (l != null && r.s - l.e <= st.maxGapMs) merged[merged.size - 1] = Span(l.s, max(l.e, r.e)) else merged.add(r)
        }
        // 2. isolated short blobs (a click, a cough, a word to someone off camera) are noise
        val kept = merged.filterIndexed { i, m ->
            val prev = if (i > 0) merged[i - 1].e else Long.MIN_VALUE / 4
            val next = if (i + 1 < merged.size) merged[i + 1].s else Long.MAX_VALUE / 4
            !(m.len < ISOLATED_MS && m.s - prev > ISOLATED_GAP_MS && next - m.e > ISOLATED_GAP_MS && merged.size > 1)
        }.ifEmpty { merged }
        // 3. pads on frame boundaries, merge overlaps
        var keep = ArrayList<Span>()
        for (m in kept) {
            val s = snapDown(max(0L, m.s - st.headPadMs), fps)
            val e = min(totalMs, snapUp(m.e + st.tailPadMs, fps))
            val l = keep.lastOrNull()
            if (l != null && s <= l.e) keep[keep.size - 1] = Span(l.s, max(l.e, e)) else keep.add(Span(s, e))
        }
        // 4. filler words out
        var nFill = 0
        if (fillers.isNotEmpty()) {
            val before = keep.sumOf { it.len }
            val f = fillers.filter { fl -> keep.any { it.s < fl.e && fl.s < it.e } }
            nFill = f.size
            keep = ArrayList(subtract(keep, f.map { Span(snapDown(it.s, fps), snapUp(it.e, fps)) }).filter { it.len >= 120 })
            if (keep.sumOf { it.len } < before / 2) { keep = ArrayList(kept.map { Span(max(0, it.s - st.headPadMs), min(totalMs, it.e + st.tailPadMs)) }); nFill = 0 }
        }
        val pauses = max(0, keep.size - 1)
        return Plan(keep, totalMs, sorted.sumOf { it.len }, pauses, nFill, keep.first().s, max(0, totalMs - keep.last().e), st, vadOk)
    }

    fun fromPcm(pcm: ShortArray, sr: Int, totalMs: Long, st: CutStrength = CutStrength.NORMAL, words: List<Word> = emptyList(), fps: Float = 30f): Plan {
        val v = JumpVad.detect(pcm, sr)
        if (!v.ok) return Plan(listOf(Span(0, totalMs)), totalMs, totalMs, 0, 0, 0, 0, st, false)
        return plan(extendToWords(v.spans, words, v.db, v.floorDb), totalMs, st, fillerSpans(words), fps, true)
    }

    /**
     * A trusted transcript word that runs past a speech span's end (a soft sentence-final syllable) extends the span to the
     * word's end — at most [maxMs] and only while the audio is above the room floor (+8 dB): words are never cut, silence still is.
     */
    fun extendToWords(spans: List<Span>, words: List<Word>, db: FloatArray, floorDb: Float, maxMs: Long = 600): List<Span> {
        if (words.isEmpty() || spans.isEmpty() || db.isEmpty()) return spans
        val out = spans.toMutableList()
        for (w in words) {
            if (isFiller(w.text)) continue
            val i = out.indexOfLast { it.s <= w.s + 60 && it.e >= w.s }
            if (i < 0 || w.e <= out[i].e) continue
            if (w.e <= out[i].e + 40) continue
            // grow until the audio is quiet again (so the new end never lands inside a sound); give up past maxMs
            // grow to the word's end while there is sound (above the room floor); settle() later moves the edge out of any word
            var e = out[i].e
            val lim = min(w.e, out[i].e + maxMs)
            while (e + 20 <= lim) { val f = (e / 20).toInt(); if (f !in db.indices || db[f] < floorDb + 8f) break; e += 20 }
            if (e > out[i].e) out[i] = Span(out[i].s, e)
        }
        out.sortBy { it.s }
        val merged = ArrayList<Span>()
        for (r in out) { val l = merged.lastOrNull(); if (l != null && r.s <= l.e) merged[merged.size - 1] = Span(l.s, max(l.e, r.e)) else merged.add(r) }
        return merged
    }

    /** Planner keep ∩ jump-cut keep (pieces < 120 ms dropped). Falls back to [keep] when the VAD failed or would leave < 1 s. */
    fun tighten(keep: List<Span>, p: Plan): List<Span> {
        if (!p.vadOk || keep.isEmpty()) return keep
        val out = ArrayList<Span>()
        for (a in keep) for (b in p.keep) {
            val s = max(a.s, b.s); val e = min(a.e, b.e)
            if (e - s >= 120) out.add(Span(s, e))
        }
        out.sortBy { it.s }
        val merged = ArrayList<Span>()
        for (r in out) { val l = merged.lastOrNull(); if (l != null && r.s <= l.e) merged[merged.size - 1] = Span(l.s, max(l.e, r.e)) else merged.add(r) }
        return if (merged.sumOf { it.len } < 1000) keep else merged
    }

    /**
     * Edges the jump cut moved (not the planner's own) are slid out of any sound the planner calls a word ([thrDb], 20 ms
     * frames): ends forward up to [maxEndMs], starts back up to [maxStartMs], never past the planner's piece. A cut never
     * lands inside a soft syllable.
     */
    fun settle(tight: List<Span>, planner: List<Span>, db: FloatArray, thrDb: Float, maxEndMs: Long = 260, maxStartMs: Long = 160): List<Span> {
        if (db.isEmpty()) return tight
        fun loud(ms: Long) = (ms / 20).toInt().let { it in db.indices && db[it] >= thrDb }
        val out = ArrayList<Span>()
        for ((i, k) in tight.withIndex()) {
            val p = planner.firstOrNull { it.s <= k.s && it.e >= k.e } ?: run { out.add(k); null } ?: continue
            var s = k.s; var e = k.e
            val nextS = tight.getOrNull(i + 1)?.s ?: Long.MAX_VALUE
            val prevE = out.lastOrNull()?.e ?: Long.MIN_VALUE
            if (e < p.e) { val lim = minOf(p.e, e + maxEndMs, nextS - 40); while (e < lim && (1..6).any { loud(e - it * 20L) }) e += 20; e = min(e, p.e) }
            if (s > p.s) { val lim = maxOf(p.s, s - maxStartMs, prevE + 40); while (s > lim && (0 until 4).any { loud(s + it * 20L) }) s -= 20; s = max(s, p.s) }
            out.add(Span(s, e))
        }
        val merged = ArrayList<Span>()
        for (r in out) { val l = merged.lastOrNull(); if (l != null && r.s <= l.e) merged[merged.size - 1] = Span(l.s, max(l.e, r.e)) else merged.add(r) }
        return merged
    }

    fun subtract(keep: List<Span>, cuts: List<Span>): List<Span> {
        var cur = keep
        for (c in cuts) {
            val nx = ArrayList<Span>()
            for (k in cur) {
                if (c.e <= k.s || c.s >= k.e) { nx.add(k); continue }
                if (c.s > k.s) nx.add(Span(k.s, c.s))
                if (c.e < k.e) nx.add(Span(c.e, k.e))
            }
            cur = nx
        }
        return cur
    }

    /** Longest stretch of output time (after the cuts) whose frames are all below [thrDb]; joins count across pieces. */
    fun longestSilenceInOutput(db: FloatArray, keep: List<Span>, thrDb: Float): Long {
        var best = 0L; var run = 0L
        for (k in keep) {
            var t = k.s
            while (t + 20 <= k.e) {
                val i = (t / 20).toInt()
                if (i in db.indices && db[i] < thrDb) { run += 20; if (run > best) best = run } else run = 0
                t += 20
            }
        }
        return best
    }

    /** Mono PCM of the edit with [XFADE_MS] crossfades at every join (what the export's audio does). */
    fun render(pcm: ShortArray, sr: Int, keep: List<Span>, xfadeMs: Int = XFADE_MS): ShortArray {
        val x = sr * xfadeMs / 1000
        val out = ArrayList<Short>(pcm.size)
        for ((ki, k) in keep.withIndex()) {
            val a = (k.s * sr / 1000).toInt().coerceIn(0, pcm.size); val b = (k.e * sr / 1000).toInt().coerceIn(a, pcm.size)
            for (i in a until b) {
                var v = pcm[i].toFloat()
                val fromStart = i - a; val toEnd = b - 1 - i
                if (ki > 0 && fromStart < x) v *= fromStart.toFloat() / x
                if (ki < keep.size - 1 && toEnd < x) v *= toEnd.toFloat() / x
                out.add(v.toInt().toShort())
            }
        }
        return out.toShortArray()
    }
}

/** v1.27 caption layout: 2-4 words per line, big bold, at ~73 % height and never over the face. Pure. */
object CaptionFit {
    const val Y = 0.73f
    const val MIN_Y = 0.70f
    const val MAX_Y = 0.86f
    const val LINE_H = 0.07f
    /** caption text height as a share of frame width (bold): 720 px -> ~61 px */
    const val SIZE_OF_W = 0.085f

    data class Line(val text: String, val s: Long, val e: Long, val words: List<Word>)

    fun fontPx(frameW: Int): Float = max(40f, frameW * SIZE_OF_W)
    /** v1.28: the small context words above/below the key line: 0.064 × width (≈46 px at 720). */
    fun ctxPx(frameW: Int): Float = max(32f, frameW * 0.064f)
    /** v1.28: two balanced lines for a key phrase too wide at the minimum size. */
    fun split2(text: String): List<String> {
        val w = text.trim().split(Regex("\\s+")); if (w.size < 2) return listOf(text)
        var best = 1; var bestD = Int.MAX_VALUE
        for (i in 1 until w.size) { val d = Math.abs(w.take(i).joinToString(" ").length - w.drop(i).joinToString(" ").length); if (d < bestD) { bestD = d; best = i } }
        return listOf(w.take(best).joinToString(" "), w.drop(best).joinToString(" "))
    }

    /** Roman Hinglish for the caption (Devanagari from the phone's hi-IN recogniser is transliterated). */
    fun roman(text: String): String = if (TextUtil.hasDevanagari(text)) TextUtil.transliterate(text) else text

    fun lines(words: List<Word>, minWords: Int = 2, maxWords: Int = 4, maxChars: Int = 20, gapBreakMs: Long = 350): List<Line> {
        val out = ArrayList<Line>()
        var cur = ArrayList<Word>()
        fun flush() { if (cur.isNotEmpty()) { out.add(Line(cur.joinToString(" ") { roman(it.text).trim() }, cur.first().s, cur.last().e, cur)); cur = ArrayList() } }
        for (w in words) {
            if (w.text.isBlank()) continue
            val chars = cur.sumOf { roman(it.text).length + 1 } + roman(w.text).length
            val gap = cur.lastOrNull()?.let { w.s - it.e } ?: 0L
            if (cur.isNotEmpty() && (cur.size >= maxWords || (chars > maxChars && cur.size >= minWords) || (gap > gapBreakMs && cur.size >= minWords))) flush()
            cur.add(w)
            if (w.phraseEnd && cur.size >= minWords) flush()
        }
        flush()
        // a lone word joins its neighbour when that stays <= maxWords
        val fixed = ArrayList<Line>()
        for (l in out) {
            val p = fixed.lastOrNull()
            if (l.words.size < minWords && p != null && p.words.size + l.words.size <= maxWords) {
                val ws = p.words + l.words
                fixed[fixed.size - 1] = Line(ws.joinToString(" ") { roman(it.text).trim() }, p.s, l.e, ws)
            } else fixed.add(l)
        }
        return fixed
    }

    /** Caption centre (fraction of height): [want] (default 73 %), pushed below the face box, kept in 70-86 %. */
    fun safeY(face: NBox?, want: Float = Y, lines: Int = 2): Float {
        val half = LINE_H * lines / 2
        var y = want.coerceIn(MIN_Y, MAX_Y)
        if (face != null && y - half < face.b + 0.02f) y = face.b + 0.02f + half
        return y.coerceIn(MIN_Y, MAX_Y)
    }

    fun overlapsFace(face: NBox?, y: Float, lines: Int = 2): Boolean {
        if (face == null) return false
        val half = LINE_H * lines / 2
        return y - half < face.b && y + half > face.t
    }
}

/** v1.27 export rule: never below the source; optional 1080x1920 upscale; H.264 High + bitrate by size; AAC 48 kHz. Pure. */
object ExportPolicy {
    const val AUDIO_RATE = 48000
    const val AUDIO_BITRATE = 192_000

    /** Output short side: the source's (even), or 1080 when [upscale1080]; never below the source, max 1080 unless the source is bigger and upscale is off (then 1080 cap for the phone encoder). */
    fun shortSide(srcW: Int, srcH: Int, upscale1080: Boolean = false): Int {
        val s = if (srcW <= 0 || srcH <= 0) 1080 else min(srcW, srcH)
        val n = if (upscale1080) max(1080, min(s, 1080)) else s.coerceAtMost(1080)
        return (n / 2) * 2
    }

    fun size(srcW: Int, srcH: Int, upscale1080: Boolean = false): Pair<Int, Int> {
        val w = shortSide(srcW, srcH, upscale1080)
        return w to ((w * 16 / 9) / 2) * 2
    }

    /** ~9 Mbps at 1080p, ~6 Mbps at 720p, scaled by pixel count in between, never below 3.5 Mbps. */
    fun bitrate(shortSide: Int): Int = when {
        shortSide >= 1000 -> 9_000_000
        shortSide >= 700 -> 6_000_000
        shortSide >= 540 -> 4_500_000
        else -> 3_500_000
    }

    /** True when an output of [outShort] would be softer than the source. */
    fun downscales(srcW: Int, srcH: Int, outShort: Int): Boolean = outShort < min(min(srcW, srcH), 1080)
}

/** v1.27 B-roll rule: no random internet stock by default; only when he turns it on AND the clip's words were spoken there. Pure. */
object BrollPolicy {
    /** Stock is used only with the explicit toggle. */
    fun stockAllowed(o: ProOptions): Boolean = o.broll && o.stockOptIn

    /** A stock query is relevant when one of its words (or a known Hinglish synonym) is spoken within +-2 s of the slot. */
    fun relevant(query: String, slotMs: Long, words: List<Word>, windowMs: Long = 2000): Boolean {
        val q = query.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 2 }.toSet()
        if (q.isEmpty()) return false
        val near = words.filter { it.e >= slotMs - windowMs && it.s <= slotMs + windowMs }.map { Transcript.norm(CaptionFit.roman(it.text)) }
        val nearRaw = words.filter { it.e >= slotMs - windowMs && it.s <= slotMs + windowMs }
        if (nearRaw.any { BrollKeywords.queryFor(it.text) == query.trim() }) return true
        return near.any { w -> q.any { k -> w.contains(k) || k.contains(w) && w.length > 3 } || (SYN[w]?.any { it in q } == true) }
    }

    private val SYN = mapOf(
        "naukri" to setOf("job", "office", "work"), "kaam" to setOf("work", "office"), "paisa" to setOf("money", "cash"), "paise" to setOf("money", "cash"),
        "coding" to setOf("code", "programmer", "computer"), "code" to setOf("code", "programmer", "computer"), "phone" to setOf("phone", "smartphone", "mobile"),
        "mobile" to setOf("phone", "smartphone", "mobile"), "video" to setOf("video", "camera", "editing"), "editing" to setOf("video", "editing"),
    )
}

/** v1.27 "tap a caption to fix a word": fixes keyed by the word's source start (ms). Pure. */
object CaptionFix {
    fun apply(words: List<Word>, fix: Map<Long, String>): List<Word> {
        if (fix.isEmpty()) return words
        return words.map { w -> fix[w.s]?.let { w.copy(text = it) } ?: w }.filter { it.text.isNotBlank() }
    }

    /** New fixes after the user retyped a caption line made of [lineWords] as [text]. */
    fun edit(fix: Map<Long, String>, lineWords: List<Word>, text: String): Map<Long, String> {
        if (lineWords.isEmpty()) return fix
        val toks = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val out = HashMap(fix)
        if (toks.size == lineWords.size) {
            for ((i, w) in lineWords.withIndex()) out[w.s] = toks[i]
        } else {
            out[lineWords.first().s] = toks.joinToString(" ")
            for (w in lineWords.drop(1)) out[w.s] = ""
        }
        return out
    }

    fun toJson(fix: Map<Long, String>) = org.json.JSONObject().apply { fix.forEach { (k, v) -> put(k.toString(), v) } }
    fun fromJson(o: org.json.JSONObject?): Map<Long, String> {
        if (o == null) return emptyMap()
        val m = HashMap<Long, String>()
        o.keys().forEach { k -> k.toLongOrNull()?.let { m[it] = o.optString(k) } }
        return m
    }
}
