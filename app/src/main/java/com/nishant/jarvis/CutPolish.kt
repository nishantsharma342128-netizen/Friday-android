package com.nishant.jarvis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * v1.10 "cuts ache nahi hai" fix — pure, unit-tested on Nishant's real 64.5 s clip.
 *
 * His v1.9 phone export (55 s) kept: ~4 s of setup before his first word (he looks away at 1.0-2.0 s), the line
 * "mere dost ne apne chaar saal barbaad kar diye" TWICE (the no-transcript path cannot find retakes), and joins that
 * butt two loud frames together (clicky). What this file adds, all from the audio (+ an optional face track):
 *  - [Phrases]: speech = voiced cores (pitch-periodic + loud enough), not "anything above the noise floor". Taps,
 *    rustle, phone handling and room noise no longer count as speech.
 *  - [AudioRetakes]: MFCC + open-end DTW between neighbouring phrases; a strong match = a retake, the LAST take stays.
 *    Needs no transcript.
 *  - [FacingTrack]: frontal-face samples (~5 fps, android.media.FaceDetector on the phone). The edit starts on his
 *    first real phrase while he faces the camera; look-away stretches with no speech are cut.
 *  - [CutPolish]: every boundary lands in an energy valley, >= 80 ms before a word onset and >= 120 ms after its
 *    offset, on a zero crossing; a ~200-280 ms breath stays between sentences; fragments < 0.6 s merge or go.
 *  - The audio master crossfades every join ([AudioMaster.XFADE_MS]); the camera alternates framing at every jump cut.
 */

/** One face sample: [facing] = a frontal face was found (eyes visible = looking at the camera). */
data class FaceSample(val t: Long, val facing: Boolean)

class FacingTrack(samples: List<FaceSample>, val note: String = "") {
    val samples: List<FaceSample> = samples.sortedBy { it.t }
    val isEmpty get() = samples.isEmpty()

    /** Share of samples inside [s, e] that face the camera, or null when nothing was sampled there. */
    fun frac(s: Long, e: Long): Float? {
        var n = 0; var f = 0
        for (x in samples) { if (x.t < s) continue; if (x.t > e) break; n++; if (x.facing) f++ }
        return if (n == 0) null else f.toFloat() / n
    }

    /** Runs of consecutive non-facing samples at least [minMs] long (each sample stands for its half-step on both sides). */
    fun awayRuns(minMs: Long = 400): List<Span> {
        val out = ArrayList<Span>()
        var i = 0
        while (i < samples.size) {
            if (samples[i].facing) { i++; continue }
            var j = i
            while (j + 1 < samples.size && !samples[j + 1].facing && samples[j + 1].t - samples[j].t <= 450) j++
            val prevT = if (i > 0) samples[i - 1].t else samples[i].t - 100
            val nextT = if (j + 1 < samples.size) samples[j + 1].t else samples[j].t + 100
            val s = (samples[i].t + prevT) / 2; val e = (samples[j].t + nextT) / 2
            if (e - s >= minMs) out.add(Span(max(0, s), e))
            i = j + 1
        }
        return out
    }

    fun encode(): String = samples.joinToString(",") { "${it.t}${if (it.facing) "f" else "a"}" }

    companion object {
        fun decode(s: String?): FacingTrack? {
            if (s.isNullOrBlank()) return null
            val list = s.split(",").mapNotNull { p -> val t = p.dropLast(1).toLongOrNull() ?: return@mapNotNull null; FaceSample(t, p.endsWith("f")) }
            return if (list.isEmpty()) null else FacingTrack(list)
        }
    }
}

/** 16 kHz mono PCM of the source + the per-frame features the cut planner needs (computed once, lazily). */
class CutAudio(val pcm: ShortArray, val rate: Int = 16000) {
    companion object {
        @Volatile private var last: CutAudio? = null
        /** The same PCM array gets the same (already analysed) instance: the voicing pass runs once per clip. */
        fun of(pcm: ShortArray): CutAudio = last?.takeIf { it.pcm === pcm } ?: CutAudio(pcm).also { last = it }
    }
    val db20: FloatArray by lazy { Silence.frameDb(pcm, rate, 20) }
    val voice20: FloatArray by lazy { AudioFeat.voicing(pcm, rate, 20) }
    val phrases: List<Phrases.Phrase> by lazy { Phrases.detect(db20, voice20) }
    val ms: Long get() = pcm.size * 1000L / rate
}

object AudioFeat {
    /** Normalised autocorrelation peak (pitch 80-400 Hz) of each [frameMs] frame, 0..1; quiet frames are 0. */
    fun voicing(pcm: ShortArray, rate: Int = 16000, frameMs: Int = 20): FloatArray {
        val hop = rate * frameMs / 1000
        val win = hop * 2
        val n = pcm.size / hop
        val out = FloatArray(n)
        val minLag = rate / 400; val maxLag = rate / 80
        val x = DoubleArray(win)
        val quiet = 32768.0 * 0.0056     // -45 dBFS
        for (f in 0 until n) {
            val o = f * hop
            if (o + win > pcm.size) break
            var mean = 0.0
            for (i in 0 until win) mean += pcm[o + i]
            mean /= win
            var e = 0.0
            for (i in 0 until win) { val v = pcm[o + i] - mean; x[i] = v; e += v * v }
            if (sqrt(e / win) < quiet) continue
            var best = 0.0
            var lag = minLag
            while (lag <= maxLag) {
                var num = 0.0; var e1 = 0.0; var e2 = 0.0
                val m = win - lag
                for (i in 0 until m) { val a = x[i]; val b = x[i + lag]; num += a * b; e1 += a * a; e2 += b * b }
                val r = num / (sqrt(e1 * e2) + 1e-9)
                if (r > best) best = r
                lag += 1
            }
            out[f] = best.toFloat()
        }
        return out
    }

    // ---------------------------------------------------------------- MFCC (25 ms window, [hopMs] hop, 26 mel, c1..c12)
    private const val NFFT = 512
    private val melBank: Array<FloatArray> by lazy {
        val sr = 16000.0; val nmel = 26
        fun mel(f: Double) = 2595 * log10(1 + f / 700)
        fun imel(m: Double) = 700 * (Math.pow(10.0, m / 2595) - 1)
        val lo = mel(80.0); val hi = mel(7600.0)
        val bins = IntArray(nmel + 2) { kotlin.math.floor((NFFT + 1) * imel(lo + (hi - lo) * it / (nmel + 1)) / sr).toInt() }
        Array(nmel) { m0 ->
            val m = m0 + 1
            FloatArray(NFFT / 2 + 1).also { fb ->
                for (k in bins[m - 1] until bins[m]) fb[k] = ((k - bins[m - 1]).toFloat() / max(1, bins[m] - bins[m - 1]))
                for (k in bins[m] until bins[m + 1]) fb[k] = ((bins[m + 1] - k).toFloat() / max(1, bins[m + 1] - bins[m]))
            }
        }
    }
    private val hamming = DoubleArray(400) { 0.54 - 0.46 * cos(2 * PI * it / 399) }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k + len / 2] = re[i + k] - ar; im[i + k + len / 2] = im[i + k] - ai
                    re[i + k] += ar; im[i + k] += ai
                    val nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }

    /** MFCC c1..c12 of [s, e) ms, mean-normalised over the span (removes mic/room colour). */
    fun mfcc(pcm: ShortArray, s: Long, e: Long, hopMs: Int = 20, rate: Int = 16000): Array<FloatArray> {
        val win = 400; val hop = rate * hopMs / 1000
        val a = (s * rate / 1000).toInt().coerceIn(0, pcm.size); val b = (e * rate / 1000).toInt().coerceIn(a, pcm.size)
        val n = if (b - a < win) 0 else 1 + (b - a - win) / hop
        val nmel = 26
        val out = Array(n) { FloatArray(12) }
        val re = DoubleArray(NFFT); val im = DoubleArray(NFFT)
        val logE = DoubleArray(nmel)
        for (f in 0 until n) {
            java.util.Arrays.fill(re, 0.0); java.util.Arrays.fill(im, 0.0)
            val o = a + f * hop
            for (i in 0 until win) re[i] = pcm[o + i] / 32768.0 * hamming[i]
            fft(re, im)
            for (m in 0 until nmel) {
                val fb = melBank[m]; var acc = 0.0
                for (k in 0..NFFT / 2) { val w = fb[k]; if (w != 0f) acc += w * (re[k] * re[k] + im[k] * im[k]) }
                logE[m] = ln(acc + 1e-8)
            }
            for (c in 1..12) { var acc = 0.0; for (m in 0 until nmel) acc += logE[m] * cos(PI * c * (2 * m + 1) / (2 * nmel)); out[f][c - 1] = acc.toFloat() }
        }
        if (n > 0) for (c in 0 until 12) { var mu = 0.0; for (f in 0 until n) mu += out[f][c]; mu /= n; for (f in 0 until n) out[f][c] -= mu.toFloat() }
        return out
    }

    /**
     * DTW of all of [a] against a PREFIX of [b] (open end, 0.7-1.4x the length of [a]): mean frame distance on the
     * best path. A retake restarts the sentence, so take 1 matches the start of take 2. Lower = more alike.
     */
    fun dtwPrefix(a: Array<FloatArray>, b: Array<FloatArray>): Float {
        val n = a.size; val m = b.size
        if (n < 5 || m < 5) return Float.POSITIVE_INFINITY
        val inf = Double.POSITIVE_INFINITY
        var prevC = DoubleArray(m + 1) { inf }; var prevL = IntArray(m + 1)
        prevC[0] = 0.0
        var curC = DoubleArray(m + 1); var curL = IntArray(m + 1)
        for (i in 1..n) {
            curC[0] = inf; curL[0] = 0
            for (j in 1..m) {
                var d = 0.0
                val x = a[i - 1]; val y = b[j - 1]
                for (k in x.indices) { val t = x[k] - y[k]; d += t * t }
                d = sqrt(d)
                var c = prevC[j - 1]; var l = prevL[j - 1]
                if (prevC[j] < c) { c = prevC[j]; l = prevL[j] }
                if (curC[j - 1] < c) { c = curC[j - 1]; l = curL[j - 1] }
                curC[j] = c + d; curL[j] = l + 1
            }
            val tc = prevC; prevC = curC; curC = tc
            val tl = prevL; prevL = curL; curL = tl
        }
        var best = inf
        for (j in max(1, (n * 0.7).toInt())..min(m, (n * 1.4).toInt())) if (prevL[j] > 0) best = min(best, prevC[j] / prevL[j])
        return best.toFloat()
    }
}

object Phrases {
    /** [core] = first..last voiced-loud frame; [ext] = core widened over the soft consonants either side. */
    data class Phrase(val core: Span, val ext: Span, val coreMs: Long)

    const val GAP_MS = 340L

    fun coreThreshold(db: FloatArray): Float = max(Silence.threshold(db), Silence.percentile(db, 0.95f) - 28f)

    fun detect(db: FloatArray, voice: FloatArray, frameMs: Int = 20): List<Phrase> {
        val n = min(db.size, voice.size)
        if (n == 0) return emptyList()
        if (Silence.percentile(db, 0.95f) - Silence.percentile(db, 0.10f) < 8f) return emptyList()
        val thr = Silence.threshold(db)
        val cthr = coreThreshold(db)
        val fm = frameMs.toLong()
        val out = ArrayList<Phrase>()
        var st = -1; var last = -1; var cnt = 0
        fun flush() {
            if (st < 0) return
            val core = Span(st * fm, (last + 1) * fm)
            if (core.len >= 150) {
                var a = st; var k = 0
                while (a > 0 && db[a - 1] >= thr && k < 12) { a--; k++ }
                var b = last; k = 0
                while (b + 1 < n && db[b + 1] >= thr && k < 15) { b++; k++ }
                out.add(Phrase(core, Span(a * fm, (b + 1) * fm), cnt * fm))
            }
        }
        for (i in 0 until n) {
            if (db[i] >= cthr && voice[i] >= 0.5f) {
                if (st < 0) { st = i; cnt = 0 } else if ((i - last) * fm > GAP_MS) { flush(); st = i; cnt = 0 }
                last = i; cnt++
            }
        }
        flush()
        return out
    }
}

object AudioRetakes {
    data class Hit(val first: Span, val second: Span, val score: Float, val ratio: Float)

    /**
     * Retakes from the audio alone: phrase A (1.2-8 s) followed within 6 s by phrase B whose start sounds like A.
     * Confident only: the match must be far better than this clip's typical neighbour match (<= 0.80x the median,
     * z <= -1.5, at least 5 neighbour pairs to compare). Returns at most [maxHits], never overlapping.
     */
    fun find(audio: CutAudio, maxHits: Int = 3): List<Hit> {
        val ph = audio.phrases
        data class P(val a: Int, val b: Int, val score: Float)
        val pairs = ArrayList<P>()
        val cache = HashMap<Int, Array<FloatArray>>()
        for (i in ph.indices) {
            val A = ph[i].core
            if (A.len < 1200 || A.len > 8000) continue
            val fa = cache.getOrPut(i) { AudioFeat.mfcc(audio.pcm, A.s, A.e) }
            for (j in i + 1 until ph.size) {
                val B = ph[j].core
                if (B.s - A.e > 6000) break
                if (B.len < 900) continue
                val fb = AudioFeat.mfcc(audio.pcm, B.s, min(B.e, B.s + (A.len * 1.4).toLong()))
                val sc = AudioFeat.dtwPrefix(fa, fb)
                if (sc.isFinite()) pairs.add(P(i, j, sc))
            }
        }
        if (pairs.size < 5) return emptyList()
        val scores = pairs.map { it.score }.sorted()
        val med = scores[scores.size / 2]
        val mean = scores.average(); val sd = sqrt(scores.sumOf { (it - mean) * (it - mean) } / scores.size).coerceAtLeast(1e-6)
        val hits = ArrayList<Hit>()
        for (p in pairs.sortedBy { it.score }) {
            val ratio = p.score / med
            val z = (p.score - mean) / sd
            if (ratio > 0.80f || z > -1.5) break
            val a = ph[p.a]; val b = ph[p.b]
            if (b.core.s - a.core.s > SmartCut.MAX_RETAKE_MS) continue
            if (hits.any { it.first.s < b.core.e && a.core.s < it.second.e }) continue
            hits.add(Hit(a.core, b.core, p.score, ratio))
            if (hits.size >= maxHits) break
        }
        return hits.sortedBy { it.first.s }
    }
}

object CutPolish {
    const val HEAD_PAD_MIN = 80L
    const val TAIL_PAD_MIN = 120L
    const val MIN_PIECE_MS = 600L

    /** "A word is sounding": above the noise threshold AND within 34 dB of his speech level (breaths/clicks are below). */
    fun wordThreshold(db: FloatArray): Float = max(Silence.threshold(db), Silence.percentile(db, 0.95f) - 34f)

    /** Lowest-energy 10 ms window in [a, b] ms (2 ms steps), returned as its centre; then snapped to a zero crossing. */
    fun quietest(pcm: ShortArray, a: Long, b: Long, rate: Int = 16000): Long {
        val lo = max(0L, min(a, b)); val hi = max(lo, max(a, b))
        val w = rate / 100; val step = rate / 500
        var best = lo; var bestE = Double.MAX_VALUE
        var t = lo * rate / 1000
        val end = hi * rate / 1000
        while (t <= end) {
            val s0 = (t - w / 2).toInt(); val s1 = s0 + w
            if (s0 >= 0 && s1 <= pcm.size) {
                var e = 0.0
                for (i in s0 until s1) { val v = pcm[i].toDouble(); e += v * v }
                // prefer the window nearest the middle when energies tie (flat silence)
                if (e < bestE - 1.0) { bestE = e; best = t * 1000 / rate }
            }
            t += step
        }
        return zeroCross(pcm, best, rate)
    }

    /** Nearest sign change within +-3 ms. */
    fun zeroCross(pcm: ShortArray, ms: Long, rate: Int = 16000): Long {
        val c = (ms * rate / 1000).toInt()
        if (c <= 0 || c >= pcm.size - 1) return ms
        val r = rate * 3 / 1000
        for (d in 0..r) {
            for (k in intArrayOf(c - d, c + d)) {
                if (k <= 0 || k >= pcm.size) continue
                val p = pcm[k - 1].toInt(); val q = pcm[k].toInt()
                if (p == 0 || (p < 0) != (q < 0)) return k * 1000L / rate
            }
        }
        return ms
    }

    /** Speech pieces from the phrases: head pad 80-[padMs-10] ms, tail pad 120-[padMs+30] ms, breathing gaps < minSilence kept. */
    fun speechPieces(audio: CutAudio, totalMs: Long, padMs: Int, minSilenceMs: Int, phrases: List<Phrases.Phrase> = audio.phrases): List<Span> {
        if (phrases.isEmpty()) return emptyList()
        val headHi = max(HEAD_PAD_MIN + 50, padMs.toLong()); val tailHi = max(TAIL_PAD_MIN + 80, padMs + 70L)
        val groups = ArrayList<Span>()
        for (p in phrases) {
            val l = groups.lastOrNull()
            if (l != null && p.ext.s - l.e < minSilenceMs) groups[groups.size - 1] = Span(l.s, max(l.e, p.ext.e)) else groups.add(p.ext)
        }
        val out = ArrayList<Span>()
        for (g in groups) {
            val s = quietest(audio.pcm, g.s - headHi, g.s - HEAD_PAD_MIN - 10).coerceAtLeast(0)
            val e = quietest(audio.pcm, g.e + TAIL_PAD_MIN + 20, g.e + tailHi).coerceAtMost(totalMs)
            val l = out.lastOrNull()
            if (l != null && s <= l.e + MIN_CUT_MS) out[out.size - 1] = Span(l.s, max(l.e, e)) else out.add(Span(s, e))
        }
        return out
    }

    /** A cut that would remove less than this is not worth a jump cut (it only adds a visible join): keep the gap. */
    const val MIN_CUT_MS = 250L

    fun bridgeSmallGaps(keep: List<Span>): List<Span> {
        val out = ArrayList<Span>()
        for (k in keep) { val l = out.lastOrNull(); if (l != null && k.s - l.e < MIN_CUT_MS) out[out.size - 1] = Span(l.s, max(l.e, k.e)) else out.add(k) }
        return out
    }

    /**
     * Moves every inner boundary of [keep] into a valley that respects the word-safety pads: a start lands
     * >= 80 ms before the first loud frame after it, an end >= 120 ms after the last loud frame before it.
     */
    fun snapBoundaries(keep: List<Span>, audio: CutAudio, totalMs: Long): List<Span> {
        val db = audio.db20; val thr = wordThreshold(db)
        fun loud(ms: Long): Boolean { val i = (ms / 20).toInt(); return i in db.indices && db[i] >= thr }
        val out = keep.map { k ->
            var s = k.s; var e = k.e
            if (s > 0) {
                var on = -1L; var t = s - 60
                while (t <= s + 200) { if (loud(t)) { on = t; break }; t += 20 }
                s = if (on >= 0) quietest(audio.pcm, on - 150, on - HEAD_PAD_MIN - 10) else quietest(audio.pcm, s - 30, s + 30)
                s = min(s, k.s + 60).coerceAtLeast(0)
            }
            if (e < totalMs) {
                var off = -1L; var t = e + 40
                while (t >= e - 220) { if (loud(t)) { off = t + 20; break }; t -= 20 }
                e = if (off >= 0) quietest(audio.pcm, off + TAIL_PAD_MIN + 20, off + 220) else quietest(audio.pcm, e - 30, e + 30)
                e = max(e, k.e - 60).coerceAtMost(totalMs)
            }
            Span(s, max(e, s + 1))
        }
        return SmartCut.union(out)
    }

    /** Fragments shorter than 0.6 s: bridged to a neighbour <= 450 ms away, else kept if they hold a real phrase, else dropped. */
    fun mergeFragments(keep: List<Span>, phrases: List<Phrases.Phrase>): Pair<List<Span>, List<Span>> {
        if (keep.size < 2) return keep to emptyList()
        val k = keep.toMutableList()
        val dropped = ArrayList<Span>()
        var i = 0
        while (i < k.size) {
            val x = k[i]
            if (x.len >= MIN_PIECE_MS) { i++; continue }
            val gp = if (i > 0) x.s - k[i - 1].e else Long.MAX_VALUE
            val gn = if (i + 1 < k.size) k[i + 1].s - x.e else Long.MAX_VALUE
            when {
                min(gp, gn) <= 450 && gp <= gn -> { k[i - 1] = Span(k[i - 1].s, x.e); k.removeAt(i) }
                min(gp, gn) <= 450 -> { k[i + 1] = Span(x.s, k[i + 1].e); k.removeAt(i) }
                phrases.any { it.coreMs >= 200 && it.core.s < x.e && x.s < it.core.e } -> i++
                else -> { dropped.add(x); k.removeAt(i) }
            }
        }
        return k to dropped
    }

    /**
     * Where the edit may start: the first phrase with >= 400 ms of voiced speech while he faces the camera
     * (>= 60 % frontal samples, or no face data). Earlier phrases (setup noise, "ek sec", turning to the phone) go.
     */
    fun firstRealPhrase(phrases: List<Phrases.Phrase>, facing: FacingTrack?): Int {
        for ((i, p) in phrases.withIndex()) {
            if (p.coreMs < 400 || p.core.len < 700) continue
            val f = facing?.frac(p.core.s, p.core.e)
            if (f == null || f >= 0.6f) return i
        }
        return 0
    }

    /** Last phrase worth keeping (the closing line), mirror of [firstRealPhrase]. */
    fun lastRealPhrase(phrases: List<Phrases.Phrase>, facing: FacingTrack?): Int {
        for (i in phrases.indices.reversed()) {
            val p = phrases[i]
            if (p.coreMs < 300) continue
            val f = facing?.frac(p.core.s, p.core.e)
            if (f == null || f >= 0.5f) return i
        }
        return phrases.size - 1
    }

    /** Look-away stretches (>= 400 ms, no voiced speech inside) to cut, plus short stray phrases said while turned away. */
    fun lookAwayCuts(facing: FacingTrack?, phrases: List<Phrases.Phrase>): List<Span> {
        if (facing == null || facing.isEmpty) return emptyList()
        val out = ArrayList<Span>()
        for (r in facing.awayRuns(400)) {
            val speechInside = phrases.any { it.core.s < r.e + 60 && r.s - 60 < it.core.e }
            if (!speechInside) out.add(r)
        }
        for ((i, p) in phrases.withIndex()) {
            if (p.coreMs >= 300) continue
            val gp = if (i > 0) p.core.s - phrases[i - 1].core.e else 9999
            val gn = if (i + 1 < phrases.size) phrases[i + 1].core.s - p.core.e else 9999
            val f = facing.frac(p.core.s - 200, p.core.e + 200) ?: continue
            if (gp >= 1000 && gn >= 1000 && f < 0.5f) out.add(Span(p.ext.s - 80, p.ext.e + 120))
        }
        return SmartCut.union(out)
    }
}
