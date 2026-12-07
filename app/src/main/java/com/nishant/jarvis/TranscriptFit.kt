package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * v1.11 transcript timing repair.
 *
 * His 12:11 IST phone report (v1.10 era): "transcript 154w 11.1s-103.5s IGNORED: times past clip end" on a 64.5 s
 * clip. Gemini's phrase times ran ~1.6x long, SmartCut refused the whole transcript and captions/cuts lost word timing.
 * Instead of ignoring such a transcript we:
 *  1. RESCALE: fit t' = a*t + b, first/last word onto first/last voiced speech, then refine (a, b) on a small grid so
 *     the words' on/off pattern correlates best with the voice envelope (pauses line up with pauses). Accept on a good fit.
 *  2. ALIGN: otherwise re-anchor each phrase to the nearest voiced run (piecewise, monotone) and re-check the fit.
 *  3. else IGNORED with the reason (captions are then re-spread over speech, cuts use audio only — the v1.8 behaviour).
 * Every Gemini time (beats, cards, B-roll, icons, fillers) goes through the same warp so graphics stay on their words.
 * Pure Kotlin, unit-tested (V111TranscriptFitTest).
 */
object TranscriptFit {
    const val FRAME = 20L
    const val MIN_FIT_RESCALE = 0.55f
    const val MIN_ON_RESCALE = 0.75f
    const val MIN_FIT_ALIGN = 0.45f
    const val MIN_ON_ALIGN = 0.65f

    enum class Mode { OK, RESCALED, ALIGNED, IGNORED, NONE }

    data class Result(val words: List<Word>, val mode: Mode, val scale: Double = 1.0, val offsetMs: Long = 0, val fit: Float = 0f,
                      val onSpeech: Float = 0f, val reason: String = "", val rawFrom: Long = 0, val rawTo: Long = 0,
                      /** original time -> fixed time (anchors: original word start -> fixed word start) */
                      val warp: (Long) -> Long = { it }) {
        val usable get() = mode == Mode.OK || mode == Mode.RESCALED || mode == Mode.ALIGNED
        /** Report fragment, e.g. "rescaled x0.62 +0.3s fit 0.90" / "aligned fit 0.71" / "ignored: times past clip end". */
        fun note(): String = when (mode) {
            Mode.OK, Mode.NONE -> ""
            Mode.RESCALED -> "rescaled x%.2f %+.1fs fit %.2f".format(java.util.Locale.US, scale, offsetMs / 1000.0, fit)
            Mode.ALIGNED -> "aligned (per sentence) fit %.2f".format(java.util.Locale.US, fit)
            Mode.IGNORED -> "ignored: $reason"
        }
    }

    // ------------------------------------------------------------------ scoring
    private fun frames(total: Long) = (total / FRAME + 1).toInt()

    private fun mask(spans: List<Span>, n: Int): BooleanArray {
        val m = BooleanArray(n)
        for (s in spans) { val a = (s.s / FRAME).toInt().coerceIn(0, n); val b = (s.e / FRAME).toInt().coerceIn(0, n); for (i in a until b) m[i] = true }
        return m
    }

    /** Pearson correlation of two on/off masks (1 = identical pattern, 0 = unrelated). */
    fun corr(a: BooleanArray, b: BooleanArray): Float {
        val n = min(a.size, b.size); if (n == 0) return 0f
        var sa = 0.0; var sb = 0.0; var sab = 0.0
        for (i in 0 until n) { val x = if (a[i]) 1.0 else 0.0; val y = if (b[i]) 1.0 else 0.0; sa += x; sb += y; sab += x * y }
        val ma = sa / n; val mb = sb / n
        val cov = sab / n - ma * mb
        val va = ma - ma * ma; val vb = mb - mb * mb
        if (va <= 1e-9 || vb <= 1e-9) return 0f
        return (cov / sqrt(va * vb)).toFloat()
    }

    /** Phrase spans of a transcript (consecutive words joined; a phraseEnd or a > 250 ms gap ends a phrase). */
    fun phrases(words: List<Word>): List<IntRange> {
        val out = ArrayList<IntRange>(); var st = 0
        for (i in words.indices) {
            val end = i == words.size - 1 || words[i].phraseEnd || words[i + 1].s - words[i].e > 250
            if (end) { out.add(st..i); st = i + 1 }
        }
        return out
    }

    private fun wordSpans(words: List<Word>) = phrases(words).map { r -> Span(words[r.first].s, words[r.last].e) }

    fun onSpeech(words: List<Word>, runs: List<Span>): Float {
        if (words.isEmpty()) return 0f
        val padded = runs.map { Span(it.s - 300, it.e + 300) }
        return words.count { w -> val m = (w.s + w.e) / 2; padded.any { m >= it.s && m <= it.e } }.toFloat() / words.size
    }

    fun fitOf(words: List<Word>, runs: List<Span>, total: Long): Float {
        val n = frames(total)
        return corr(mask(wordSpans(words), n), mask(runs, n))
    }

    private fun mapLinear(words: List<Word>, a: Double, b: Double) = words.map { w ->
        val s = (w.s * a + b).toLong(); val e = (w.e * a + b).toLong(); w.copy(s = s, e = max(e, s + 40))
    }

    // ------------------------------------------------------------------ the repair
    /**
     * [runs] = voiced speech runs (CutAudio phrases' cores when available, else detected speech spans).
     * [problem] = SmartCut.transcriptProblem(...) for the raw words; null means they already agree with the audio.
     */
    fun fix(words0: List<Word>, runs: List<Span>, total: Long, problem: String?): Result {
        if (words0.isEmpty()) return Result(words0, Mode.NONE)
        val words = words0.sortedBy { it.s }
        val raw0 = words.first().s; val raw1 = words.maxOf { it.e }
        if (runs.isEmpty() || words.size < 3 || total <= 0)
            return if (problem == null) Result(words, Mode.OK, rawFrom = raw0, rawTo = raw1) else Result(words, Mode.IGNORED, reason = problem, rawFrom = raw0, rawTo = raw1)
        val n = frames(total)
        val voice = mask(runs, n)
        val r0 = runs.first().s; val r1 = runs.last().e
        val wDur = max(1L, raw1 - raw0)
        val a0 = (r1 - r0).toDouble() / wDur
        val b0 = r0 - a0 * raw0
        // phrase-level spans in raw time (cheap to map many times)
        val ph = phrases(words)
        val rawSp = ph.map { r -> Span(words[r.first].s, words[r.last].e) }
        fun score(a: Double, b: Double): Float {
            val m = BooleanArray(n)
            for (s in rawSp) {
                val x = ((s.s * a + b) / FRAME).toInt().coerceIn(0, n); val y = ((s.e * a + b) / FRAME).toInt().coerceIn(0, n)
                for (i in x until y) m[i] = true
            }
            return corr(m, voice)
        }
        var bestA = a0; var bestB = b0; var best = score(a0, b0)
        // coarse grid around the endpoint fit, then a fine pass around the winner
        for ((spanA, stepA, spanB, stepB) in listOf(Quad(0.10, 0.01, 1500.0, 60.0), Quad(0.012, 0.002, 120.0, 20.0))) {
            val ca = bestA; val cb = bestB
            var da = -spanA
            while (da <= spanA + 1e-9) {
                val a = ca * (1 + da)
                var db = -spanB
                while (db <= spanB + 1e-9) {
                    val v = score(a, cb + db)
                    if (v > best + 1e-4f) { best = v; bestA = a; bestB = cb + db }
                    db += stepB
                }
                da += stepA
            }
        }
        val lin = mapLinear(words, bestA, bestB)
        val linOn = onSpeech(lin, runs)
        val inRange = lin.first().s >= -500 && lin.maxOf { it.e } <= total + 1500
        val linWarp = { t: Long -> (t * bestA + bestB).toLong() }
        if (problem == null) {
            // times already pass the sanity check: only a clearly better fit (a constant offset, slight drift) is applied
            val rawFit = score(1.0, 0.0)
            val better = best - rawFit >= 0.08f && (abs(bestA - 1) > 0.02 || abs(bestB) > 300)
            if (!(better && best >= MIN_FIT_RESCALE && linOn >= MIN_ON_RESCALE && inRange)) return Result(words, Mode.OK, fit = rawFit, rawFrom = raw0, rawTo = raw1)
        }
        if (best >= MIN_FIT_RESCALE && linOn >= MIN_ON_RESCALE && inRange) {
            val clamped = lin.map { it.copy(s = it.s.coerceIn(0, total), e = it.e.coerceIn(0, total)) }
            return Result(clamped, Mode.RESCALED, bestA, bestB.toLong(), best, linOn, rawFrom = raw0, rawTo = raw1, warp = { linWarp(it).coerceIn(0, total) })
        }
        // piecewise: each phrase snaps to the nearest voiced run start (monotone), words re-spread inside
        val al = alignPhrases(lin, runs, total)
        val alFit = fitOf(al, runs, total); val alOn = onSpeech(al, runs)
        if (alFit >= MIN_FIT_ALIGN && alOn >= MIN_ON_ALIGN) {
            val anchorsX = words.map { it.s }.toLongArray(); val anchorsY = al.map { it.s }.toLongArray()
            return Result(al, Mode.ALIGNED, bestA, bestB.toLong(), alFit, alOn, rawFrom = raw0, rawTo = raw1,
                warp = { t -> interp(anchorsX, anchorsY, t, bestA).coerceIn(0, total) })
        }
        val why = "${problem ?: "fit"} (rescale fit %.2f, align fit %.2f)".format(java.util.Locale.US, best, alFit)
        return Result(words, Mode.IGNORED, bestA, bestB.toLong(), max(best, alFit), linOn, why, raw0, raw1)
    }

    private data class Quad(val a: Double, val b: Double, val c: Double, val d: Double)

    /** Monotone phrase -> voiced-run anchoring of linearly pre-mapped words. */
    fun alignPhrases(words: List<Word>, runs: List<Span>, total: Long): List<Word> {
        val ph = phrases(words)
        val starts = runs.map { it.s }
        val out = ArrayList<Word>(words.size)
        var floor = 0L
        val newSpans = ArrayList<Span>()
        for (r in ph) {
            val s0 = words[r.first].s; val e0 = words[r.last].e; val len = max(200L, e0 - s0)
            // candidate starts: run starts and points inside a run (a phrase may begin mid-run), nearest to the estimate
            var bestS = max(floor, s0); var bestD = Long.MAX_VALUE
            for (st in starts) if (st >= floor - 40) { val d = abs(st - s0); if (d < bestD && d <= max(1500L, len)) { bestD = d; bestS = st } }
            // inside a long run: a phrase that starts mid-run keeps its estimate if that is on voice
            val inside = runs.firstOrNull { s0 >= it.s && s0 < it.e }
            if (inside != null && s0 >= floor && abs(s0 - bestS) > 250) bestS = s0
            bestS = bestS.coerceIn(floor, max(floor, total - 100))
            newSpans.add(Span(bestS, min(total, bestS + len)))
            floor = bestS + len / 2
        }
        // no overlaps: a phrase ends before the next one starts
        for (i in newSpans.indices) {
            val nx = newSpans.getOrNull(i + 1)
            val sp = newSpans[i]
            val e = if (nx != null) min(sp.e, max(sp.s + 120, nx.s - 40)) else sp.e
            newSpans[i] = Span(sp.s, max(e, sp.s + 120))
        }
        for ((k, r) in ph.withIndex()) {
            val sp = newSpans[k]
            val ws = words.subList(r.first, r.last + 1)
            val weights = ws.map { it.text.length + 2.0 }; val tot = weights.sum()
            var acc = 0.0
            for ((i, w) in ws.withIndex()) {
                val a = sp.s + (sp.len * (acc / tot)).toLong(); acc += weights[i]; val b = sp.s + (sp.len * (acc / tot)).toLong()
                out.add(w.copy(s = a, e = max(b, a + 40), phraseEnd = i == ws.size - 1))
            }
        }
        return out
    }

    private fun interp(x: LongArray, y: LongArray, t: Long, slope: Double): Long {
        if (x.isEmpty()) return t
        if (t <= x[0]) return y[0] - ((x[0] - t) * slope).toLong()
        if (t >= x[x.size - 1]) return y[y.size - 1] + ((t - x[x.size - 1]) * slope).toLong()
        var i = 1; while (i < x.size && x[i] < t) i++
        val x0 = x[i - 1]; val x1 = x[i]; val y0 = y[i - 1]; val y1 = y[i]
        if (x1 == x0) return y0
        return y0 + ((t - x0).toDouble() / (x1 - x0) * (y1 - y0)).toLong()
    }

    /** The same warp applied to every Gemini time in the plan (beats, cards, B-roll, icons, fillers). */
    fun warpPlan(p: ProPlan, r: Result): ProPlan {
        if (r.mode != Mode.RESCALED && r.mode != Mode.ALIGNED) return p
        val w = r.warp; val k = if (r.mode == Mode.RESCALED) r.scale else r.scale
        return ProPlan(
            p.base.copy(words = r.words, beats = p.base.beats.map { it.copy(tMs = w(it.tMs)) }),
            p.icons.map { it.copy(tMs = w(it.tMs)) },
            p.cards.map { it.copy(tMs = w(it.tMs)) },
            p.broll.map { it.copy(tMs = w(it.tMs), durMs = (it.durMs * k).toLong().coerceIn(800, 3000)) },
            p.fillers.mapNotNull { f -> val s = w(f.s); val e = w(f.e); if (e > s) Span(s, e) else null })
    }
}
