package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/*
 * v1.23 "Edit Anything" — the multi-clip editor's pure core (no Android types, unit-tested on the JVM):
 * frame features, scene cuts, per-segment scores, near-duplicate removal, beat detection, reference style profile,
 * edit recipes, the edit decision list (EDL) builder, auto recipe pick, time estimate and the Hinglish command parser.
 * The Android side (MultiEditAndroid.kt) only decodes frames/audio and renders the EDL with the existing Media3 path.
 */

object MultiEdit {
    const val MAX_CLIPS = 10
    const val FPS = 2f          // analysis frames per second (normal)
    const val FAST_FPS = 1f     // fast mode
    const val SIDE = 160        // analysis frame width (px)
    const val FAST_SIDE = 120
}

/** One imported clip (video or photo). */
data class MClip(val id: Int, val uri: String, val name: String, val durMs: Long, val photo: Boolean = false, val w: Int = 0, val h: Int = 0)

/** MFeatures of one downscaled analysis frame. [motion] etc. are against the previous frame of the same clip (0 for the first). */
class MFrame(
    val tMs: Long,
    val hist: FloatArray,            // 64-bin RGB histogram (normalised)
    val sharp: Float,                // Laplacian variance of luma
    val bright: Float,               // mean luma 0..255
    val sat: Float,                  // mean saturation 0..1
    val warmth: Float,               // (R-B)/255 mean, -1..1
    val dhash: Long,                 // 64-bit difference hash
    val motion: Float = 0f,          // mean abs luma diff vs previous frame
    val edgeMotion: Float = 0f,      // motion in the outer ring
    val centerMotion: Float = 0f,    // motion in the centre
    val shiftX: Float = 0f,          // global shift estimate (px of the analysis frame)
    val shiftY: Float = 0f,
    val textBands: FloatArray = FloatArray(0),   // 12 horizontal bands: text-like edge density
    val faces: Int = 0
)

object MFeatures {
    /** argb pixels of a w×h frame (+ the previous frame of the same clip) → features. Pure. */
    fun of(tMs: Long, w: Int, h: Int, argb: IntArray, prev: IntArray? = null, faces: Int = 0): MFrame {
        val n = w * h
        val y = FloatArray(n)
        val hist = FloatArray(64)
        var sb = 0.0; var ss = 0.0; var sw = 0.0
        for (i in 0 until n) {
            val c = argb[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            y[i] = 0.299f * r + 0.587f * g + 0.114f * b
            hist[(r shr 6) * 16 + (g shr 6) * 4 + (b shr 6)] += 1f
            sb += y[i]
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
            ss += if (mx == 0) 0.0 else (mx - mn).toDouble() / mx
            sw += (r - b) / 255.0
        }
        for (i in hist.indices) hist[i] /= max(1, n).toFloat()
        // Laplacian variance
        var lm = 0.0; var lv = 0.0; var k = 0
        for (yy in 1 until h - 1) for (xx in 1 until w - 1) {
            val i = yy * w + xx
            val l = (4 * y[i] - y[i - 1] - y[i + 1] - y[i - w] - y[i + w]).toDouble()
            lm += l; lv += l * l; k++
        }
        val sharp = if (k == 0) 0f else (lv / k - (lm / k) * (lm / k)).toFloat()
        // text-like bands: strong horizontal gradients
        val bands = FloatArray(12)
        val bandCount = IntArray(12)
        for (yy in 0 until h) { val bi = min(11, yy * 12 / max(1, h)); for (xx in 1 until w) { val d = abs(y[yy * w + xx] - y[yy * w + xx - 1]); if (d > 70f) bands[bi] += 1f; bandCount[bi]++ } }
        for (i in 0 until 12) bands[i] = if (bandCount[i] == 0) 0f else bands[i] / bandCount[i]
        var motion = 0f; var edgeM = 0f; var centerM = 0f; var sx = 0f; var sy = 0f
        if (prev != null && prev.size == n) {
            val py = FloatArray(n) { val c = prev[it]; 0.299f * (c shr 16 and 255) + 0.587f * (c shr 8 and 255) + 0.114f * (c and 255) }
            var s = 0.0; var se = 0.0; var sc = 0.0; var ne = 0; var nc = 0
            for (yy in 0 until h) for (xx in 0 until w) {
                val i = yy * w + xx; val d = abs(y[i] - py[i]).toDouble(); s += d
                val edge = xx < w / 6 || xx >= w - w / 6 || yy < h / 6 || yy >= h - h / 6
                if (edge) { se += d; ne++ } else { sc += d; nc++ }
            }
            motion = (s / max(1, n)).toFloat(); edgeM = (se / max(1, ne)).toFloat(); centerM = (sc / max(1, nc)).toFloat()
            val sh = shift(py, y, w, h); sx = sh.first; sy = sh.second
        }
        return MFrame(tMs, hist, sharp, (sb / max(1, n)).toFloat(), (ss / max(1, n)).toFloat(), (sw / max(1, n)).toFloat(), dhash(y, w, h),
            motion, edgeM, centerM, sx, sy, bands, faces)
    }

    /** Global translation a→b by block matching on a 4× decimated grid, ±4 cells. */
    fun shift(a: FloatArray, b: FloatArray, w: Int, h: Int): Pair<Float, Float> {
        val step = 4; val gw = w / step; val gh = h / step
        if (gw < 10 || gh < 10) return 0f to 0f
        fun g(arr: FloatArray, x: Int, y: Int) = arr[(y * step).coerceIn(0, h - 1) * w + (x * step).coerceIn(0, w - 1)]
        var best = Float.MAX_VALUE; var bx = 0; var by = 0
        for (dy in -3..3) for (dx in -3..3) {
            var s = 0f; var c = 0
            for (y in 3 until gh - 3 step 2) for (x in 3 until gw - 3 step 2) { s += abs(g(a, x, y) - g(b, x + dx, y + dy)); c++ }
            val v = s / max(1, c) + 0.02f * (abs(dx) + abs(dy))
            if (v < best) { best = v; bx = dx; by = dy }
        }
        return (bx * step).toFloat() to (by * step).toFloat()
    }

    /** 9×8 difference hash on block means (robust to noise). */
    fun dhash(y: FloatArray, w: Int, h: Int): Long {
        val cells = FloatArray(9 * 8)
        for (r in 0 until 8) for (c in 0 until 9) {
            val x0 = c * w / 9; val x1 = max(x0 + 1, (c + 1) * w / 9); val y0 = r * h / 8; val y1 = max(y0 + 1, (r + 1) * h / 8)
            var s = 0f; var n = 0
            for (yy in y0 until min(h, y1)) for (xx in x0 until min(w, x1)) { s += y[yy * w + xx]; n++ }
            cells[r * 9 + c] = s / max(1, n)
        }
        var hsh = 0L; var bit = 0
        for (r in 0 until 8) for (c in 0 until 8) { if (cells[r * 9 + c] > cells[r * 9 + c + 1] + 1.5f) hsh = hsh or (1L shl bit); bit++ }
        return hsh
    }

    fun hamming(a: Long, b: Long) = java.lang.Long.bitCount(a xor b)
    fun l1(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in 0 until min(a.size, b.size)) s += abs(a[i] - b[i]); return s }
}

/** Audio level track of one clip: dB per [frameMs] frame and a speech flag (energy + zero-crossing VAD). */
class MAudio(val frameMs: Int, val db: FloatArray, val speech: BooleanArray) {
    fun range(sMs: Long, eMs: Long): IntRange = (sMs / frameMs).toInt().coerceIn(0, db.size) until (eMs / frameMs).toInt().coerceIn(0, db.size)
    fun speechFrac(sMs: Long, eMs: Long): Float { val r = range(sMs, eMs); if (r.isEmpty()) return 0f; return r.count { speech[it] }.toFloat() / (r.last - r.first + 1) }
    fun meanDb(sMs: Long, eMs: Long): Float { val r = range(sMs, eMs); if (r.isEmpty()) return -70f; return r.map { db[it] }.average().toFloat() }
    /** Speech spans (ms) with short gaps bridged — used by the Tutorial recipe ("pauses hata"). */
    fun speechSpans(minGapMs: Long = 450, padMs: Long = 90, minLenMs: Long = 350): List<Span> {
        val out = ArrayList<Span>(); var i = 0
        while (i < speech.size) {
            if (!speech[i]) { i++; continue }
            var j = i; while (j < speech.size && speech[j]) j++
            val s = max(0L, i.toLong() * frameMs - padMs); val e = j.toLong() * frameMs + padMs
            if (out.isNotEmpty() && s - out.last().e <= minGapMs) out[out.size - 1] = Span(out.last().s, e) else out.add(Span(s, e))
            i = j
        }
        val total = speech.size.toLong() * frameMs
        return out.map { Span(it.s, min(total, it.e)) }.filter { it.len >= minLenMs }
    }

    companion object {
        /** 16 kHz (any rate) mono PCM → level + VAD. Pure. */
        fun of(pcm: ShortArray, rate: Int = 16000, frameMs: Int = 50): MAudio {
            val fl = max(1, rate * frameMs / 1000); val n = pcm.size / fl
            val db = FloatArray(n); val zcr = FloatArray(n)
            for (f in 0 until n) {
                var s = 0.0; var z = 0
                for (k in 0 until fl) { val v = pcm[f * fl + k].toDouble(); s += v * v; if (k > 0 && (pcm[f * fl + k] >= 0) != (pcm[f * fl + k - 1] >= 0)) z++ }
                db[f] = (10 * log10(s / fl / (32768.0 * 32768.0) + 1e-10)).toFloat(); zcr[f] = z.toFloat() / fl
            }
            val sorted = db.sorted()
            val floor = if (n == 0) -70f else sorted[(n * 0.15f).toInt().coerceIn(0, n - 1)]
            val thr = max(-45f, floor + 9f)
            val speech = BooleanArray(n) { db[it] > thr && zcr[it] in 0.01f..0.30f }
            // smooth: a frame is speech if most of a 5-frame window is
            val sm = BooleanArray(n) { i -> var c = 0; for (k in -2..2) { val j = i + k; if (j in 0 until n && speech[j]) c++ }; c >= 3 }
            return MAudio(frameMs, db, sm)
        }
    }
}

/** A scene (shot) or a window of a long shot, with its scores. */
data class MSeg(
    val clip: Int, val s: Long, val e: Long,
    val sharp: Float = 0f, val motion: Float = 0f, val exposure: Float = 0f, val faces: Float = 0f,
    val loud: Float = 0f, val speech: Float = 0f, val shake: Float = 0f,
    val score: Float = 0f, val peakMs: Long = (s + e) / 2, val dhash: Long = 0L, val hist: FloatArray = FloatArray(0),
    val photo: Boolean = false
) {
    val len: Long get() = e - s
    val key: String get() = "$clip:$s"
    /** Short Hinglish reason shown on the Best scenes card. */
    fun why(): String {
        val r = ArrayList<String>()
        if (sharp > 0.65f) r.add("saaf") else if (sharp < 0.3f) r.add("dhundhla")
        if (motion > 0.55f) r.add("action") else if (motion < 0.15f && !photo) r.add("shant")
        if (faces > 0.3f) r.add("chehra")
        if (speech > 0.5f) r.add("baat") else if (loud > 0.6f) r.add("awaaz")
        if (shake > 0.5f) r.add("hilta")
        if (exposure < 0.4f) r.add("andhera/zyada roshni")
        if (photo) r.add("photo")
        return r.joinToString(" · ").ifBlank { "theek" }
    }
}

object MSceneCut {
    /** Indices i (cut between frame i-1 and i) where the histogram jumps. Adaptive threshold + local peak. */
    fun cuts(f: List<MFrame>, minGap: Int = 2): List<Int> {
        if (f.size < 2) return emptyList()
        val d = FloatArray(f.size) { if (it == 0) 0f else MFeatures.l1(f[it - 1].hist, f[it].hist) }
        val sorted = d.drop(1).sorted(); val med = sorted[sorted.size / 2]
        val thr = max(0.55f, med * 3f + 0.15f)
        val out = ArrayList<Int>()
        for (i in 1 until f.size) {
            val hashJump = MFeatures.hamming(f[i - 1].dhash, f[i].dhash) >= 22
            val big = d[i] > thr || (d[i] > thr * 0.6f && hashJump)
            val peak = (i + 1 >= f.size || d[i] >= d[i + 1])
            if (big && peak && (out.isEmpty() || i - out.last() >= minGap)) out.add(i)
        }
        return out
    }

    /** MShot boundaries in ms for one clip: [0, cut times…, dur]. */
    fun shots(f: List<MFrame>, durMs: Long): List<Span> {
        if (f.isEmpty()) return listOf(Span(0, durMs))
        val cs = cuts(f).map { (f[it - 1].tMs + f[it].tMs) / 2 }
        val pts = (listOf(0L) + cs + listOf(durMs)).distinct().sorted()
        return pts.zipWithNext { a, b -> Span(a, b) }.filter { it.len > 0 }
    }
}

object MScore {
    data class Weights(val sharp: Float = 1f, val motion: Float = 1f, val exposure: Float = 0.6f, val faces: Float = 0.8f, val audio: Float = 0.6f, val speech: Float = 0.4f, val shake: Float = 1f)

    fun sharpNorm(v: Float) = (log10(v + 1f) / 3.2f).coerceIn(0f, 1f)                // ~1500 var → 1
    fun motionNorm(m: Float) = (m / 22f).coerceIn(0f, 1f)
    fun exposureNorm(b: Float) = (1f - abs(b - 125f) / 125f).coerceIn(0f, 1f).let { min(1f, it * 1.35f) }
    fun loudNorm(db: Float) = ((db + 50f) / 38f).coerceIn(0f, 1f)

    /** Shake: jittery global shift direction + motion without a cut. 0..1 */
    fun shake(fs: List<MFrame>): Float {
        if (fs.size < 3) return 0f
        var flips = 0; var mag = 0f
        for (i in 2 until fs.size) {
            val a = fs[i - 1]; val b = fs[i]
            if ((a.shiftX * b.shiftX < 0) || (a.shiftY * b.shiftY < 0)) flips++
            mag += abs(b.shiftX) + abs(b.shiftY)
        }
        val flipRate = flips.toFloat() / (fs.size - 2)
        val m = mag / (fs.size - 2)
        return (flipRate * min(1f, m / 6f) * 1.6f).coerceIn(0f, 1f)
    }

    /** Splits shots into windows of ≤ [maxMs] and scores each. */
    fun segments(clip: Int, f: List<MFrame>, audio: MAudio?, durMs: Long, w: Weights = Weights(), maxMs: Long = 4_000, minMs: Long = 600, photo: Boolean = false): List<MSeg> {
        if (photo) {
            val ff = f.firstOrNull()
            val sh = ff?.let { sharpNorm(it.sharp) } ?: 0.5f; val ex = ff?.let { exposureNorm(it.bright) } ?: 0.5f; val fc = if ((ff?.faces ?: 0) > 0) 1f else 0f
            val sc = w.sharp * sh + w.exposure * ex + w.faces * fc + 0.15f
            return listOf(MSeg(clip, 0, max(durMs, 2500), sh, 0f, ex, fc, 0f, 0f, 0f, sc, 0, ff?.dhash ?: 0L, ff?.hist ?: FloatArray(0), true))
        }
        val out = ArrayList<MSeg>()
        for (shot in MSceneCut.shots(f, durMs)) {
            if (shot.len < minMs) continue
            val parts = max(1, ((shot.len + maxMs - 1) / maxMs).toInt())
            val step = shot.len / parts
            for (p in 0 until parts) {
                val s = shot.s + p * step; val e = if (p == parts - 1) shot.e else s + step
                val fs = f.filter { it.tMs in s until e }
                if (fs.isEmpty()) continue
                val inner = fs.drop(if (fs.size > 1 && fs.first().tMs == shot.s) 0 else 0)
                val sh = inner.map { sharpNorm(it.sharp) }.average().toFloat()
                val mo = inner.drop(1).ifEmpty { inner }.map { motionNorm(it.motion) }.average().toFloat()
                val ex = inner.map { exposureNorm(it.bright) }.average().toFloat()
                val fc = inner.count { it.faces > 0 }.toFloat() / inner.size
                val ld = audio?.let { loudNorm(it.meanDb(s, e)) } ?: 0f
                val sp = audio?.speechFrac(s, e) ?: 0f
                val shk = shake(inner)
                // moderate motion is good, frantic motion with shake is not
                val motionGood = if (mo < 0.75f) mo else 0.75f - (mo - 0.75f)
                val score = w.sharp * sh + w.motion * motionGood + w.exposure * ex + w.faces * fc + w.audio * ld + w.speech * sp - w.shake * shk
                val peak = inner.maxByOrNull { sharpNorm(it.sharp) + motionNorm(it.motion) * 0.5f }?.tMs ?: ((s + e) / 2)
                val rep = inner[inner.size / 2]
                out.add(MSeg(clip, s, e, sh, mo, ex, fc, ld, sp, shk, score, peak, rep.dhash, rep.hist))
            }
        }
        return out
    }

    /** Near-duplicate removal across all clips: keeps the better-scored one of any pair with a close hash + histogram. */
    fun dedupe(segs: List<MSeg>, maxHam: Int = 10, maxHist: Float = 0.35f): List<MSeg> {
        val kept = ArrayList<MSeg>()
        for (s in segs.sortedByDescending { it.score }) {
            val dup = kept.any { k -> MFeatures.hamming(k.dhash, s.dhash) <= maxHam && (k.hist.isEmpty() || s.hist.isEmpty() || MFeatures.l1(k.hist, s.hist) <= maxHist) }
            if (!dup) kept.add(s)
        }
        return segs.filter { s -> kept.any { it === s } }
    }
}

object MBeats {
    data class Result(val bpm: Float, val beats: List<Long>, val strength: Float)

    /** Onset strength envelope (positive log-energy flux of a high-passed signal), [hopMs] frames. */
    fun onsets(pcm: ShortArray, rate: Int, hopMs: Int = 5): FloatArray {
        val hop = max(1, rate * hopMs / 1000); val win = hop * 4
        val n = max(0, (pcm.size - win) / hop)
        val e = FloatArray(n)
        var prevX = 0f; var hp = 0f
        val hpBuf = FloatArray(pcm.size)
        for (i in pcm.indices) { val x = pcm[i] / 32768f; hp = 0.97f * (hp + x - prevX); prevX = x; hpBuf[i] = hp }
        for (f in 0 until n) { var s = 0.0; val o = f * hop; for (k in 0 until win) { val v = hpBuf[o + k].toDouble(); s += v * v }; e[f] = ln(1e-6 + s / win).toFloat() }
        val on = FloatArray(n)
        for (i in 1 until n) on[i] = max(0f, e[i] - e[i - 1])
        return on
    }

    /** Tempo (60–180 BPM, mild preference near 120) + beat times (ms) by autocorrelation and phase search. */
    fun detect(pcm: ShortArray, rate: Int, hopMs: Int = 5): Result {
        val on = onsets(pcm, rate, hopMs)
        if (on.size < 400 / hopMs) return Result(0f, emptyList(), 0f)
        val minLag = (60_000f / 180f / hopMs).toInt(); val maxLag = (60_000f / 60f / hopMs).toInt()
        val mean = on.average().toFloat()
        val c = on.map { it - mean }.toFloatArray()
        val ac = FloatArray(maxLag + 2)
        for (lag in minLag..min(maxLag + 1, c.size - 1)) { var s = 0.0; for (i in lag until c.size) s += c[i] * c[i - lag]; ac[lag] = (s / (c.size - lag)).toFloat() }
        var best = minLag; var bestV = -Float.MAX_VALUE
        for (lag in minLag..maxLag) {
            val bpm = 60_000f / (lag * hopMs)
            val pref = exp(-0.5 * (ln(bpm / 120.0) / 0.55).let { it * it }).toFloat()
            // also reward the double-lag (bar-level consistency)
            val v = (ac[lag] + 0.5f * (if (2 * lag < ac.size) ac[2 * lag] else 0f)) * (0.6f + 0.4f * pref)
            if (v > bestV) { bestV = v; best = lag }
        }
        // parabolic refinement
        var lagF = best.toFloat()
        if (best in (minLag + 1) until maxLag) { val a = ac[best - 1]; val b = ac[best]; val cc = ac[best + 1]; val den = a - 2 * b + cc; if (den != 0f) lagF = best + 0.5f * (a - cc) / den }
        val period = lagF * hopMs
        val bpm = 60_000f / period
        // phase: offset maximising onset sum on the grid
        var bestOff = 0; var bestS = -1f
        for (off in 0 until best) { var s = 0f; var t = off.toFloat(); while (t < on.size) { val i = t.roundToInt(); if (i < on.size) s += on[i]; t += lagF }; if (s > bestS) { bestS = s; bestOff = off } }
        val beats = ArrayList<Long>(); var t = bestOff * hopMs.toFloat()
        val total = on.size.toLong() * hopMs
        while (t < total) { beats.add(t.roundToLong()); t += period }
        val strength = if (ac[best] <= 0f) 0f else (ac[best] / (c.map { it * it }.average().toFloat() + 1e-9f)).coerceIn(0f, 1f)
        return Result(bpm, beats, strength)
    }

    /** Beat grid of a loop of [loopMs] repeated to cover [totalMs]. */
    fun extend(beats: List<Long>, bpm: Float, totalMs: Long): List<Long> {
        if (beats.isEmpty() || bpm <= 0f) return emptyList()
        val p = 60_000f / bpm; val out = ArrayList<Long>(); var t = beats.first().toFloat()
        while (t <= totalMs) { out.add(t.roundToLong()); t += p }
        return out
    }
}

enum class MAspect(val label: String, val w: Int, val h: Int) {
    P9_16("9:16", 720, 1280), L16_9("16:9", 1280, 720), S1_1("1:1", 720, 720), P4_5("4:5", 720, 900);
    fun size(hd: Boolean): Pair<Int, Int> = if (!hd) w to h else (w * 3 / 2) to (h * 3 / 2)
    companion object {
        fun of(w: Int, h: Int): MAspect {
            if (w <= 0 || h <= 0) return P9_16
            val r = w.toFloat() / h
            return when { r < 0.68f -> P9_16; r < 0.9f -> P4_5; r < 1.25f -> S1_1; else -> L16_9 }
        }
    }
}

enum class MTrans(val label: String) { CUT("hard cut"), FADE("fade"), ZOOM("zoom"), WHIP("whip"), FLASH("flash"), WIPE("wipe") }
enum class MTone(val label: String) { NONE("normal"), WARM("warm"), COOL("cool"), VIVID("vivid"), BW("black & white"), MOODY("moody") }

/** What the reference video looks like (style only: its footage/audio are never used). */
data class MRefStyle(
    val totalMs: Long, val avgShotMs: Long, val medianShotMs: Long,
    val shortFrac: Float, val midFrac: Float, val longFrac: Float,     // <1 s, 1–3 s, >3 s
    val bpm: Float, val cutOnBeat: Float,                                 // 0..1 of cuts within 90 ms of a beat
    val aspect: MAspect,
    val transitions: Map<MTrans, Int>,
    val captions: Boolean, val captionBand: String, val captionConf: Float,   // "top" | "center" | "bottom"
    val sat: Float, val bright: Float, val warmth: Float, val tone: MTone,
    val speedRamp: Boolean, val music: Boolean, val speech: Boolean, val shots: Int
) {
    fun mainTransition(): MTrans = transitions.filterKeys { it != MTrans.CUT }.maxByOrNull { it.value }?.takeIf { it.value * 4 >= max(1, transitions.values.sum()) }?.key ?: MTrans.CUT
    /** "Reference style" card lines. */
    fun card(): List<String> = listOf(
        "✂️ Cut speed: avg ${fmtS(avgShotMs)} per shot (${(shortFrac * 100).roundToInt()}% <1s, ${(midFrac * 100).roundToInt()}% 1–3s, ${(longFrac * 100).roundToInt()}% >3s)",
        "🎵 Beat: " + (if (bpm > 0) "${bpm.roundToInt()} BPM, ${(cutOnBeat * 100).roundToInt()}% cuts beat pe" else "music beat nahi mila"),
        "📐 Size: ${aspect.label}",
        "🔀 Transitions: " + transitions.entries.filter { it.value > 0 }.sortedByDescending { it.value }.joinToString(", ") { "${it.key.label} ${it.value}" }.ifBlank { "hard cut" },
        "💬 Captions: " + (if (captions) "haan, ${band()} (andaza, ${(captionConf * 100).roundToInt()}%)" else "nahi dikhe (andaza)"),
        "🎨 Colour: ${tone.label} (saturation ${(sat * 100).roundToInt()}%, brightness ${(bright / 2.55f).roundToInt()}%)",
        "⏩ Speed ramp: " + (if (speedRamp) "shayad (andaza)" else "nahi mila"),
        "⏱ Length: ${fmtS(totalMs)}, $shots shots")
    private fun band() = when (captionBand) { "top" -> "upar (hum neeche safe jagah rakhenge)"; "center" -> "beech mein"; else -> "neeche" }
    companion object { fun fmtS(ms: Long) = if (ms < 10_000) String.format(java.util.Locale.US, "%.1fs", ms / 1000f) else "${ms / 1000}s" }
}

object MRefExtract {
    /** [f] frames of the reference at [fps]; [beats] from its audio (may be empty); [audio] its level track (may be null). */
    fun extract(f: List<MFrame>, fps: Float, w: Int, h: Int, durMs: Long, beats: List<Long>, bpm: Float, audio: MAudio?): MRefStyle {
        val cutIdx = MSceneCut.cuts(f, minGap = 1)
        val cutT = cutIdx.map { (f[it - 1].tMs + f[it].tMs) / 2 }
        val trans = HashMap<MTrans, Int>()
        // classify each detected cut; also look for gradual fades / zooms / whips / flashes between frames without a hard cut
        for (i in cutIdx) trans[classify(f, i)] = (trans[classify(f, i)] ?: 0) + 1
        // fades without a hard histogram jump: luma going to black/white over ≥2 frames then back
        var i = 1
        while (i < f.size - 1) {
            val b = f[i].bright
            if (b < 22f && f[i - 1].bright > 45f && i !in cutIdx) { trans[MTrans.FADE] = (trans[MTrans.FADE] ?: 0) + 1; i += 2; continue }
            if (b > 235f && f[i - 1].bright < 200f && f[i + 1].bright < 210f && i !in cutIdx) { trans[MTrans.FLASH] = (trans[MTrans.FLASH] ?: 0) + 1; i += 2; continue }
            i++
        }
        val pts = (listOf(0L) + cutT + listOf(durMs)).distinct().sorted()
        val shots = pts.zipWithNext { a, b -> b - a }.filter { it > 0 }
        val sortedShots = shots.sorted()
        val avg = if (shots.isEmpty()) durMs else shots.average().toLong()
        val med = if (shots.isEmpty()) durMs else sortedShots[sortedShots.size / 2]
        val n = max(1, shots.size).toFloat()
        val period = if (bpm > 0) 60_000f / bpm else 0f
        val tol = max(90f, if (period > 0) period * 0.12f else 90f) + 500f / fps / 2f   // frame sampling uncertainty
        val onBeat = if (beats.isEmpty() || cutT.isEmpty()) 0f else cutT.count { c -> beats.any { abs(it - c) <= tol } }.toFloat() / cutT.size
        // captions: a band that is text-like (dense horizontal edges) far more than the frame's median band, in many frames
        var capBand = "bottom"; var capConf = 0f; var caps = false
        val withBands = f.filter { it.textBands.size == 12 }
        if (withBands.isNotEmpty()) {
            val hits = IntArray(12)
            for (fr in withBands) {
                val med2 = fr.textBands.sorted()[6]
                for (b in 0 until 12) if (fr.textBands[b] > 0.06f && fr.textBands[b] > med2 * 2.2f + 0.02f) hits[b]++
            }
            val bestB = hits.indices.maxByOrNull { hits[it] } ?: 9
            capConf = hits[bestB].toFloat() / withBands.size
            caps = capConf >= 0.3f
            capBand = when { bestB <= 3 -> "top"; bestB <= 6 -> "center"; else -> "bottom" }
        }
        val sat = if (f.isEmpty()) 0.3f else f.map { it.sat }.average().toFloat()
        val bright = if (f.isEmpty()) 128f else f.map { it.bright }.average().toFloat()
        val warm = if (f.isEmpty()) 0f else f.map { it.warmth }.average().toFloat()
        val tone = when { sat < 0.06f -> MTone.BW; warm > 0.08f -> MTone.WARM; warm < -0.06f -> MTone.COOL; sat > 0.45f -> MTone.VIVID; bright < 85f -> MTone.MOODY; else -> MTone.NONE }
        // speed ramp (best effort): inside one shot motion jumps ×3 and returns
        var ramp = false
        val shotSpans = pts.zipWithNext { a, b -> Span(a, b) }
        for (sp in shotSpans) {
            val m = f.filter { it.tMs > sp.s && it.tMs < sp.e }.map { it.motion }
            if (m.size >= 5) { val base = m.sorted()[m.size / 2]; if (base > 1f && m.any { it > base * 3f } && m.any { it < base * 0.4f }) ramp = true }
        }
        val speech = audio?.let { a -> a.speech.count { it }.toFloat() / max(1, a.speech.size) > 0.25f } ?: false
        val music = bpm > 0 && (audio?.let { a -> a.db.average() > -40.0 } ?: true)
        if (trans.isEmpty() || trans.values.sum() == 0) trans[MTrans.CUT] = cutT.size
        return MRefStyle(durMs, avg, med, shots.count { it < 1000 } / n, shots.count { it in 1000..3000 } / n, shots.count { it > 3000 } / n,
            bpm, onBeat, MAspect.of(w, h), trans, caps, capBand, capConf, sat, bright, warm, tone, ramp, music, speech, shots.size)
    }

    /** Hard cut vs zoom vs whip, from the frames around the cut. */
    fun classify(f: List<MFrame>, i: Int): MTrans {
        val a = f[i - 1]; val b = f[i]
        if (b.bright > 235f || a.bright > 235f) return MTrans.FLASH
        if (b.bright < 22f || a.bright < 22f) return MTrans.FADE
        val blurred = b.sharp < a.sharp * 0.35f && (abs(b.shiftX) >= 8f || abs(b.shiftY) >= 8f || b.motion > 35f)
        if (blurred) return MTrans.WHIP
        if (b.edgeMotion > b.centerMotion * 1.8f && MFeatures.l1(a.hist, b.hist) < 0.9f) return MTrans.ZOOM
        return MTrans.CUT
    }
}

enum class MType(val label: String, val emoji: String, val help: String) {
    REEL("Reel", "📱", "9:16, hook pehle, 2–4s cuts, music + SFX"),
    VLOG("Vlog", "🎒", "kahani order mein, baat rakhe, halka music"),
    MONTAGE("Montage", "🎞️", "chhote fast shots, fades, music"),
    BEAT_SYNC("Beat-sync", "🥁", "har cut gaane ki beat pe"),
    TUTORIAL("Tutorial", "🧑‍🏫", "sirf bolne wale hisse, pauses hata, captions"),
    MEME("Meme", "😂", "punch zoom, upar-neeche text, SFX"),
    BEFORE_AFTER("Before/After", "↔️", "pehle vs baad, wipe + split"),
    HIGHLIGHTS("Highlights", "⭐", "sabse achhe scenes, best-of"),
    AUTO("Kuch bhi", "✨", "content dekh ke khud type chune");
}

/** Everything the user can change (by tap, voice or text). 0 / null = recipe default. */
data class MParams(
    val type: MType = MType.AUTO,
    val targetMs: Long = 0,
    val aspect: MAspect? = null,
    val maxScenes: Int = 0,
    val slowMo: Boolean = false,
    val pace: Float = 1f,                 // >1 = faster cuts
    val captions: Boolean? = null,
    val music: String? = null,            // asset id ("loop_upbeat"), content uri, "none"
    val musicIndex: Int = 0,              // "music badal" cycles
    val tone: MTone? = null,
    val hd: Boolean = true,               // 1080p (v1.48 default; 720 only when the phone's encoder fails at 1080)
    val useRef: Boolean = false,
    val hook: String? = null,
    val memeTop: String? = null, val memeBottom: String? = null,
    val sfx: Boolean? = null,
    val transitions: MTrans? = null,       // forced transition kind (CUT = "transitions hata")
    val fast: Boolean = false,            // fast analysis mode
    val chrono: Boolean? = null           // keep shooting order
)

/** One recipe = defaults for the engine. */
data class MRecipe(
    val type: MType, val aspect: MAspect, val targetMs: Long, val minShot: Long, val maxShot: Long,
    val trans: List<MTrans>, val transEvery: Int, val sourceAudio: Boolean, val music: String?, val musicDb: Float, val duck: Boolean,
    val captions: Boolean, val sfx: Boolean, val punch: Float, val chrono: Boolean, val hookFirst: Boolean, val beatSync: Boolean,
    val weights: MScore.Weights, val tone: MTone = MTone.NONE
)

object MRecipes {
    val MUSIC = listOf("loop_upbeat", "loop_hiphop", "loop_lofi")
    fun of(t: MType): MRecipe = when (t) {
        MType.REEL -> MRecipe(t, MAspect.P9_16, 30_000, 1_800, 3_600, listOf(MTrans.CUT, MTrans.ZOOM, MTrans.CUT, MTrans.WHIP), 1, true, "loop_upbeat", -20f, true, true, true, 1.12f, false, true, false, MScore.Weights(faces = 1.1f, speech = 0.6f))
        MType.VLOG -> MRecipe(t, MAspect.L16_9, 60_000, 3_000, 7_000, listOf(MTrans.CUT, MTrans.FADE), 3, true, "loop_lofi", -24f, true, true, false, 1.0f, true, false, false, MScore.Weights(speech = 0.8f, faces = 0.9f))
        MType.MONTAGE -> MRecipe(t, MAspect.P9_16, 20_000, 800, 2_000, listOf(MTrans.FADE, MTrans.FLASH, MTrans.CUT, MTrans.ZOOM), 1, false, "loop_upbeat", -14f, false, false, true, 1.06f, false, true, false, MScore.Weights(motion = 1.3f, audio = 0.1f, speech = 0f))
        MType.BEAT_SYNC -> MRecipe(t, MAspect.P9_16, 20_000, 400, 2_400, listOf(MTrans.CUT, MTrans.FLASH, MTrans.ZOOM), 2, false, "loop_hiphop", -12f, false, false, true, 1.08f, false, true, true, MScore.Weights(motion = 1.4f, audio = 0f, speech = 0f))
        MType.TUTORIAL -> MRecipe(t, MAspect.P9_16, 0, 600, 30_000, listOf(MTrans.CUT), 99, true, "loop_lofi", -28f, true, true, false, 1.0f, true, false, false, MScore.Weights(speech = 1.6f, audio = 0.8f, motion = 0.2f))
        MType.MEME -> MRecipe(t, MAspect.P9_16, 15_000, 1_000, 3_500, listOf(MTrans.ZOOM, MTrans.CUT, MTrans.FLASH), 1, true, "none", -20f, true, false, true, 1.25f, false, true, false, MScore.Weights(faces = 1.2f, audio = 1f, motion = 1.1f))
        MType.BEFORE_AFTER -> MRecipe(t, MAspect.P9_16, 12_000, 2_000, 6_000, listOf(MTrans.WIPE), 1, false, "loop_lofi", -16f, false, false, true, 1.0f, true, false, false, MScore.Weights())
        MType.HIGHLIGHTS -> MRecipe(t, MAspect.P9_16, 45_000, 2_000, 4_000, listOf(MTrans.CUT, MTrans.FADE, MTrans.CUT, MTrans.ZOOM), 1, true, "loop_upbeat", -18f, true, false, true, 1.08f, false, true, false, MScore.Weights(motion = 1.2f, faces = 1f))
        MType.AUTO -> of(MType.REEL)
    }

    data class Stats(val clips: Int, val photos: Int, val totalMs: Long, val speech: Float, val motion: Float, val faces: Float, val musicy: Float, val beforeAfterNames: Boolean = false)

    /** "Kuch bhi" mode: pick a recipe from the content. */
    fun auto(s: Stats): MType = when {
        s.beforeAfterNames && s.clips >= 2 -> MType.BEFORE_AFTER
        s.photos * 2 >= max(1, s.clips) -> MType.MONTAGE
        s.speech >= 0.5f && s.faces < 0.25f -> MType.TUTORIAL
        s.speech >= 0.35f && s.totalMs >= 120_000 -> MType.VLOG
        s.speech >= 0.35f -> MType.REEL
        s.motion >= 0.4f && s.musicy >= 0.4f -> MType.BEAT_SYNC
        s.motion >= 0.35f -> MType.MONTAGE
        else -> MType.HIGHLIGHTS
    }

    fun stats(clips: List<MClip>, segs: List<MSeg>): Stats {
        val total = clips.sumOf { it.durMs }
        val w = segs.sumOf { it.len }.toFloat().coerceAtLeast(1f)
        fun avg(f: (MSeg) -> Float) = segs.sumOf { (f(it) * it.len).toDouble() }.toFloat() / w
        val names = clips.joinToString(" ") { it.name.lowercase() }
        return Stats(clips.size, clips.count { it.photo }, total, avg { it.speech }, avg { it.motion }, avg { it.faces }, avg { if (it.speech < 0.3f) it.loud else 0f },
            names.contains("before") && names.contains("after"))
    }
}

/** One shot of the output. Times in ms; out times are on the output timeline. */
data class MShot(
    val clip: Int, val srcS: Long, val srcE: Long, val speed: Float, val outS: Long, val outE: Long,
    val transIn: MTrans = MTrans.CUT, val zoom: Float = 1f, val label: String? = null, val sourceAudio: Boolean = true, val photo: Boolean = false,
    val fixedOut: Long = 0     // beat-sync: exact output length (keeps cuts on the beat grid despite ms rounding)
) { val outLen: Long get() = outE - outS }

data class MText(val s: Long, val e: Long, val text: String, val y: Float, val big: Boolean = false, val kind: String = "hook")

data class MEdl(
    val type: MType, val shots: List<MShot>, val outMs: Long, val aspect: MAspect, val hd: Boolean,
    val music: String?, val musicDb: Float, val duck: Boolean, val beats: List<Long>, val texts: List<MText>,
    val sfx: List<SfxCue>, val tone: MTone, val captions: Boolean, val notes: List<String>, val matched: List<String> = emptyList()
) {
    val size: Pair<Int, Int> get() = aspect.size(hd)
    fun shotAt(outMs: Long): Int = shots.indexOfLast { it.outS <= outMs }.coerceAtLeast(0)
    /** Source time (clip, ms) → output ms, or -1 when not in the edit. */
    fun toOut(clip: Int, srcMs: Long): Long {
        for (s in shots) if (s.clip == clip && srcMs >= s.srcS && srcMs < s.srcE) return s.outS + ((srcMs - s.srcS) / s.speed).toLong()
        return -1
    }
    fun summary(): String = "${type.emoji} ${type.label} · ${shots.size} shots · ${MRefStyle.fmtS(outMs)} · ${aspect.label}${if (hd) " 1080p" else " 720p"}"
}

object MPlan {
    const val CAPTION_Y = 0.73f      // his standing pref: captions ~72–74% height
    const val HOOK_Y = 0.64f         // chest level, never the top / face

    /** Effective recipe after params + reference. */
    fun recipe(p: MParams, type: MType, ref: MRefStyle?): MRecipe {
        var r = MRecipes.of(type)
        if (ref != null && p.useRef) {
            val avg = ref.avgShotMs.coerceIn(350, 8_000)
            r = r.copy(minShot = (avg * 0.6f).toLong().coerceAtLeast(350), maxShot = (avg * 1.5f).toLong().coerceAtLeast(700),
                aspect = ref.aspect, trans = listOf(ref.mainTransition(), MTrans.CUT).distinct(), transEvery = if (ref.mainTransition() == MTrans.CUT) 99 else 2,
                targetMs = if (ref.totalMs in 5_000..180_000) ref.totalMs else r.targetMs, beatSync = r.beatSync || ref.cutOnBeat >= 0.5f,
                captions = r.captions || ref.captions, tone = ref.tone)
        }
        val pace = p.pace.coerceIn(0.4f, 3f)
        if (pace != 1f) r = r.copy(minShot = (r.minShot / pace).toLong().coerceAtLeast(300), maxShot = (r.maxShot / pace).toLong().coerceAtLeast(500))
        if (p.aspect != null) r = r.copy(aspect = p.aspect)
        if (p.targetMs > 0) r = r.copy(targetMs = p.targetMs)
        if (p.captions != null) r = r.copy(captions = p.captions)
        if (p.sfx != null) r = r.copy(sfx = p.sfx)
        if (p.transitions != null) r = r.copy(trans = listOf(p.transitions), transEvery = if (p.transitions == MTrans.CUT) 99 else 1)
        if (p.tone != null) r = r.copy(tone = p.tone)
        if (p.chrono != null) r = r.copy(chrono = p.chrono)
        val music = when {
            p.music == "none" -> null
            p.music != null -> p.music
            p.musicIndex > 0 -> MRecipes.MUSIC[(MRecipes.MUSIC.indexOf(r.music ?: "loop_upbeat").coerceAtLeast(0) + p.musicIndex) % MRecipes.MUSIC.size]
            r.music == "none" -> null
            else -> r.music
        }
        return r.copy(music = music)
    }

    /**
     * Builds the EDL. [segs] = candidate scenes (already filtered for rejected / dupes; [order] keys = his manual order when he reordered).
     * [beats] = beat times of the chosen music in output time (looped), for beat-sync / cut snapping. [speech] = per clip speech spans (Tutorial).
     */
    fun build(clips: List<MClip>, segs: List<MSeg>, p: MParams, ref: MRefStyle? = null, beats: List<Long> = emptyList(),
              speech: Map<Int, List<Span>> = emptyMap(), order: List<String> = emptyList()): MEdl {
        val stats = MRecipes.stats(clips, segs)
        val type = if (p.type == MType.AUTO) MRecipes.auto(stats) else p.type
        val r = recipe(p, type, ref)
        val notes = ArrayList<String>()
        if (p.type == MType.AUTO) notes.add("Kuch bhi mode: content dekh ke ${type.label} chuna")
        val manual = order.isNotEmpty()
        // score with the recipe's weights
        val scored = segs.map { it.copy(score = rescore(it, r.weights)) }
        val shots = when {
            type == MType.TUTORIAL -> tutorial(clips, scored, speech, r, p, notes)
            type == MType.BEFORE_AFTER -> beforeAfter(clips, scored, r, notes)
            else -> pick(clips, scored, r, p, beats, manual, order, notes)
        }
        val timed = retime(shots)
        val outMs = timed.lastOrNull()?.outE ?: 0L
        val withTrans = assignTransitions(timed, r)
        val texts = ArrayList<MText>()
        val hook = p.hook?.trim()?.takeIf { it.isNotBlank() }
        if (hook != null && outMs > 0) texts.add(MText(0, min(outMs, 2_400), hook, HOOK_Y, big = true))
        if (type == MType.MEME) {
            val top = p.memeTop ?: "JAB CODE PEHLI BAAR"; val bottom = p.memeBottom ?: "CHAL JAAYE 😂"
            texts.add(MText(0, outMs, top.uppercase(), 0.08f, big = true, kind = "meme_top")); texts.add(MText(0, outMs, bottom.uppercase(), 0.90f, big = true, kind = "meme_bottom"))
        }
        if (type == MType.BEFORE_AFTER) withTrans.forEach { s -> if (s.label != null) texts.add(MText(s.outS, s.outE, s.label, 0.70f, big = true, kind = "label")) }
        val sfx = ArrayList<SfxCue>()
        if (r.sfx) {
            for (s in withTrans.drop(1)) when (s.transIn) {
                MTrans.WHIP, MTrans.WIPE -> sfx.add(SfxCue(max(0, s.outS - 150), "whoosh", -10f))
                MTrans.ZOOM -> sfx.add(SfxCue(max(0, s.outS - 60), "swoosh", -12f))
                MTrans.FLASH -> sfx.add(SfxCue(s.outS, "pop", -12f))
                else -> {}
            }
            if (type == MType.MEME) withTrans.filter { it.zoom > 1.15f }.forEach { sfx.add(SfxCue(it.outS, "bass", -8f)) }
            if (hook != null) sfx.add(SfxCue(0, "riser", -14f))
        }
        val musicBeats = if (r.music != null) beats.filter { it <= outMs } else emptyList()
        if (r.captions && type != MType.TUTORIAL && stats.speech < 0.15f) notes.add("Captions: koi bolne wali awaaz nahi mili, captions skip")
        val matched = if (ref != null && p.useRef) matched(ref, r, withTrans, beats) else emptyList()
        val totalAvail = segs.sumOf { it.len }
        if (r.targetMs > 0 && outMs + 500 < r.targetMs && type != MType.TUTORIAL) notes.add("Clips mein sirf ${MRefStyle.fmtS(outMs)} ka achha content mila (${MRefStyle.fmtS(r.targetMs)} maanga tha)")
        if (totalAvail == 0L) notes.add("Koi scene nahi bacha — sab reject/duplicate the")
        return MEdl(type, withTrans, outMs, r.aspect, p.hd, r.music, r.musicDb, r.duck && r.sourceAudio, musicBeats, texts, sfx.sortedBy { it.t }, r.tone,
            r.captions && (type == MType.TUTORIAL || stats.speech >= 0.15f), notes, matched)
    }

    fun rescore(s: MSeg, w: MScore.Weights): Float {
        val motionGood = if (s.motion < 0.75f) s.motion else 0.75f - (s.motion - 0.75f)
        return w.sharp * s.sharp + w.motion * motionGood + w.exposure * s.exposure + w.faces * s.faces + w.audio * s.loud + w.speech * s.speech - w.shake * s.shake + (if (s.photo) 0.1f else 0f)
    }

    /** Desired shot length sequence (deterministic, varied within [min,max]). */
    fun shotLen(i: Int, r: MRecipe): Long {
        val span = r.maxShot - r.minShot
        val f = floatArrayOf(0.55f, 0.2f, 0.85f, 0.4f, 0.7f, 0.1f, 0.95f, 0.3f)[i % 8]
        return r.minShot + (span * f).toLong()
    }

    private fun window(seg: MSeg, want: Long, speed: Float): Pair<Long, Long> {
        val srcWant = (want * speed).toLong()
        if (seg.photo) return 0L to want
        if (seg.len <= srcWant) return seg.s to seg.e
        val c = seg.peakMs.coerceIn(seg.s, seg.e)
        var s = c - srcWant / 2; var e = s + srcWant
        if (s < seg.s) { s = seg.s; e = s + srcWant }
        if (e > seg.e) { e = seg.e; s = e - srcWant }
        return s to e
    }

    private fun pick(clips: List<MClip>, segs: List<MSeg>, r: MRecipe, p: MParams, beats: List<Long>, manual: Boolean, order: List<String>, notes: MutableList<String>): List<MShot> {
        if (segs.isEmpty()) return emptyList()
        val target = if (r.targetMs > 0) r.targetMs else 30_000
        var pool = if (manual) order.mapNotNull { k -> segs.firstOrNull { it.key == k } } else segs.sortedByDescending { it.score }
        val maxScenes = if (p.maxScenes > 0) p.maxScenes else 60
        if (p.maxScenes > 0) { pool = pool.take(p.maxScenes); notes.add("Sirf best ${p.maxScenes} scenes rakhe") }
        val beatGrid = if (r.beatSync && beats.size >= 2) beats else emptyList()
        if (r.beatSync && beatGrid.isEmpty()) notes.add("Music ki beat nahi mili — normal rhythm pe cut kiye")
        val period = if (beatGrid.size >= 2) (beatGrid.last() - beatGrid.first()).toFloat() / (beatGrid.size - 1) else 0f
        // beats per shot for beat-sync: as close to the recipe's shot length as possible
        val perShot = if (period > 0) max(1, (((r.minShot + r.maxShot) / 2f) / period).roundToInt()) else 1
        val chosen = ArrayList<Pair<MSeg, Long>>()   // segment, wanted OUT length
        var acc = 0L; var i = 0
        val perClip = HashMap<Int, Int>()
        val estShots = max(1L, target / max(1L, (r.minShot + r.maxShot) / 2)).toInt().coerceAtMost(maxScenes)
        val usable = pool.map { it.clip }.distinct().size.coerceAtLeast(1)
        val clipCap = max(1, (estShots + usable - 1) / usable)
        val used = HashSet<String>()
        // first pass respects a per-clip cap for variety; second pass fills
        for (pass in 0..1) {
            for (seg in pool) {
                if (acc >= target || chosen.size >= maxScenes) break
                if (seg.key in used) continue
                if (pass == 0 && !manual && (perClip[seg.clip] ?: 0) >= clipCap) continue
                var want = if (beatGrid.isNotEmpty()) {
                    val startBeat = beatGrid.indexOfFirst { it >= acc }.let { if (it < 0) beatGrid.size - 1 else it }
                    val k = if (p.pace > 1.2f) max(1, perShot / 2) else perShot
                    val endIdx = min(beatGrid.size - 1, startBeat + k)
                    if (endIdx > startBeat) beatGrid[endIdx] - acc else (period * k).toLong()
                } else shotLen(i, r)
                val speed = if (p.slowMo && seg.motion >= 0.3f && !seg.photo) 0.5f else 1f
                val avail = if (seg.photo) want else (seg.len / speed).toLong()
                if (avail < min(want, r.minShot) && beatGrid.isEmpty()) continue
                if (beatGrid.isNotEmpty() && avail < want) {
                    // shorten to a whole number of beats that fits
                    var k = perShot; while (k > 1 && (period * k) > avail) k--
                    want = (period * k).toLong(); if (avail < want) continue
                } else want = min(want, avail)
                if (acc + want > target) want = max(min(r.minShot, target - acc), target - acc)
                if (want < 250) break
                chosen.add(seg to want); used.add(seg.key); acc += want; i++
                perClip[seg.clip] = (perClip[seg.clip] ?: 0) + 1
            }
            if (manual) break
        }
        // few scenes but long ones: take a second, non-overlapping window from the far end of long scenes
        if (!manual && acc < target * 0.9f && chosen.size < maxScenes) {
            for ((seg, used0) in chosen.toList()) {
                if (acc >= target * 0.98f || chosen.size >= maxScenes || seg.photo) break
                var want = if (beatGrid.isNotEmpty()) (period * perShot).toLong() else shotLen(i, r)
                val sp = if (p.slowMo && seg.motion >= 0.3f) 0.5f else 1f
                val (ws, we) = window(seg, used0, sp)
                val left = Span(seg.s, ws); val right = Span(we, seg.e)
                val free = if (left.len >= right.len) left else right
                if (acc + want > target) want = max(min(r.minShot, target - acc), target - acc)
                if (want < 250) break
                if ((free.len / sp) < want) continue
                chosen.add(seg.copy(s = free.s, e = free.e, peakMs = (free.s + free.e) / 2) to want); acc += want; i++
            }
        }
        // order: hook first (best score), then shooting order unless manual
        val ordered = if (manual) chosen else {
            val first = if (r.hookFirst) chosen.maxByOrNull { it.first.score } else null
            val rest = chosen.filter { it !== first }.let { l -> if (r.chrono || true) l.sortedWith(compareBy({ it.first.clip }, { it.first.s })) else l }
            listOfNotNull(first) + rest
        }
        if (p.slowMo) notes.add("Slow motion: action wale shots 0.5x")
        val out = ArrayList<MShot>()
        for ((k, pair) in ordered.withIndex()) {
            val (seg, want) = pair
            val speed = if (p.slowMo && seg.motion >= 0.3f && !seg.photo) 0.5f else 1f
            val (s, e) = window(seg, want, speed)
            val punch = if (r.punch > 1f && k > 0 && (k % 3 == 1 || seg.motion > 0.6f)) r.punch else 1f
            out.add(MShot(seg.clip, s, e, speed, 0, 0, MTrans.CUT, punch, null, r.sourceAudio && speed == 1f, seg.photo))
        }
        // beat-sync re-order changes positions: re-snap lengths to the beat grid so every cut stays on a beat
        return if (beatGrid.isNotEmpty()) snapToBeats(out, beatGrid, perShot) else out
    }

    /** After ordering, lay shots end-to-end on the beat grid (each shot = a whole number of beats, trimmed in source). */
    fun snapToBeats(shots: List<MShot>, beats: List<Long>, perShot: Int): List<MShot> {
        val out = ArrayList<MShot>(); var t = 0L
        val period = if (beats.size >= 2) (beats.last() - beats.first()).toFloat() / (beats.size - 1) else 500f
        for (s in shots) {
            val len = ((s.srcE - s.srcS) / s.speed).toLong()
            // the furthest beat reachable with this shot's material
            // the furthest beat reachable with this shot's material (1 ms rounding slack); none reachable → drop the shot (keeps every cut on a beat)
            val next = beats.filter { it > t + 200 && it <= t + len + 1 }.lastOrNull() ?: continue
            val outLen = next - t
            val srcLen = min(s.srcE - s.srcS, (outLen * s.speed).toLong())
            out.add(s.copy(srcE = s.srcS + srcLen, fixedOut = outLen))
            t += outLen
        }
        return out
    }

    private fun tutorial(clips: List<MClip>, segs: List<MSeg>, speech: Map<Int, List<Span>>, r: MRecipe, p: MParams, notes: MutableList<String>): List<MShot> {
        val out = ArrayList<MShot>()
        val segKeys = segs.map { it.clip }.toSet()
        for (c in clips.filter { !it.photo && it.id in segKeys }) {
            val spans = speech[c.id].orEmpty()
            val allowed = segs.filter { it.clip == c.id }
            for (sp in spans) {
                // keep only the parts inside scenes he did not reject
                for (a in allowed) { val s = max(sp.s, a.s); val e = min(sp.e, a.e); if (e - s >= 300) out.add(MShot(c.id, s, e, 1f, 0, 0, MTrans.CUT, 1f, null, true)) }
            }
        }
        val merged = ArrayList<MShot>()
        for (s in out.sortedWith(compareBy({ it.clip }, { it.srcS }))) {
            val l = merged.lastOrNull()
            if (l != null && l.clip == s.clip && s.srcS <= l.srcE + 60) merged[merged.size - 1] = l.copy(srcE = max(l.srcE, s.srcE)) else merged.add(s)
        }
        if (merged.isEmpty()) { notes.add("Tutorial: bolne wala hissa nahi mila, best scenes se banaya"); return pick(clips, segs, r.copy(type = MType.HIGHLIGHTS), p, emptyList(), false, emptyList(), notes) }
        notes.add("Pauses hata diye: sirf bolne wale ${merged.size} hisse")
        var res: List<MShot> = merged
        if (p.targetMs > 0) {
            // keep the most speech-dense parts in order until the target is reached
            val total = merged.sumOf { it.srcE - it.srcS }
            if (total > p.targetMs) {
                var acc = 0L; val keep = HashSet<MShot>()
                for (s in merged.sortedByDescending { sh -> segs.filter { it.clip == sh.clip && it.s < sh.srcE && it.e > sh.srcS }.maxOfOrNull { it.score } ?: 0f }) {
                    if (acc >= p.targetMs) break
                    val len = min(s.srcE - s.srcS, p.targetMs - acc); keep.add(s.copy(srcE = s.srcS + len)); acc += len
                }
                res = keep.sortedWith(compareBy({ it.clip }, { it.srcS }))
            }
        }
        if (p.maxScenes > 0) res = res.take(p.maxScenes)
        return res
    }

    private fun beforeAfter(clips: List<MClip>, segs: List<MSeg>, r: MRecipe, notes: MutableList<String>): List<MShot> {
        val usable = clips.filter { c -> segs.any { it.clip == c.id } }
        if (usable.size < 2) { notes.add("Before/After ke liye kam se kam 2 clip chahiye"); return emptyList() }
        val names = usable.map { it.name.lowercase() }
        val before = usable.firstOrNull { it.name.lowercase().contains("before") } ?: usable.first()
        val after = usable.firstOrNull { it !== before && it.name.lowercase().contains("after") } ?: usable.last { it !== before }
        if (!names.any { it.contains("before") }) notes.add("Pehli clip = BEFORE, aakhri = AFTER (naam se pata nahi chala)")
        val half = (if (r.targetMs > 0) r.targetMs else 12_000) / 2
        fun best(c: MClip): MShot {
            val sg = segs.filter { it.clip == c.id }.maxByOrNull { it.score }!!
            val (s, e) = window(sg, half, 1f)
            return MShot(c.id, s, e, 1f, 0, 0, MTrans.CUT, 1f, null, false, sg.photo)
        }
        return listOf(best(before).copy(label = "BEFORE"), best(after).copy(label = "AFTER", transIn = MTrans.WIPE))
    }

    fun retime(shots: List<MShot>): List<MShot> {
        var t = 0L
        return shots.map { s ->
            val len = if (s.fixedOut > 0) s.fixedOut else if (s.photo) (s.srcE - s.srcS) else ((s.srcE - s.srcS) / s.speed).toLong()
            val x = s.copy(outS = t, outE = t + len); t += len; x
        }
    }

    private fun assignTransitions(shots: List<MShot>, r: MRecipe): List<MShot> = shots.mapIndexed { i, s ->
        if (i == 0) s.copy(transIn = MTrans.CUT)
        else if (s.transIn != MTrans.CUT) s
        else if (r.transEvery >= 99) s
        else if (i % max(1, r.transEvery) == 0) s.copy(transIn = r.trans[(i / max(1, r.transEvery)) % r.trans.size])
        else s
    }

    private fun matched(ref: MRefStyle, r: MRecipe, shots: List<MShot>, beats: List<Long>): List<String> {
        val avg = if (shots.isEmpty()) 0L else shots.sumOf { it.outLen } / shots.size
        val cuts = shots.drop(1).map { it.outS }
        val onBeat = if (beats.isEmpty() || cuts.isEmpty()) 0f else cuts.count { c -> beats.any { abs(it - c) <= 60 } }.toFloat() / cuts.size
        return listOf(
            "✂️ Cut speed: reference ${MRefStyle.fmtS(ref.avgShotMs)} → tumhari edit ${MRefStyle.fmtS(avg)}",
            "📐 Size: ${r.aspect.label}" + if (r.aspect != ref.aspect) " (tumne badla)" else "",
            "🔀 Transition: ${ref.mainTransition().label}",
            "🎵 Beat: " + if (ref.cutOnBeat >= 0.5f) "cuts beat pe (${(onBeat * 100).roundToInt()}%)" else "beat pe zaroori nahi (reference mein bhi nahi)",
            "💬 Captions: " + if (r.captions) "haan, ${(CAPTION_Y * 100).roundToInt()}% height (face/top pe nahi)" else "nahi",
            "🎨 Colour: ${r.tone.label}",
            "⏱ Length: ${MRefStyle.fmtS(shots.lastOrNull()?.outE ?: 0)} (reference ${MRefStyle.fmtS(ref.totalMs)})")
    }
}

/** Analysis time estimate on a budget phone (Galaxy M06 class), to offer fast mode first. */
object MultiEstimate {
    const val MS_PER_FRAME = 120L        // seek + decode + scale + features at 160 px, budget SoC
    const val MS_PER_FRAME_FAST = 70L    // nearest key frame, 120 px
    const val AUDIO_MS_PER_MIN = 2_500L  // decoding audio to 16 kHz mono
    fun seconds(totalVideoMs: Long, clips: Int, fast: Boolean): Int {
        val fps = if (fast) MultiEdit.FAST_FPS else MultiEdit.FPS
        val frames = totalVideoMs / 1000f * fps
        val capped = if (fast) min(frames, clips * 90f) else frames
        val ms = capped * (if (fast) MS_PER_FRAME_FAST else MS_PER_FRAME) + totalVideoMs / 60_000f * AUDIO_MS_PER_MIN + clips * 800
        return (ms / 1000f).roundToInt().coerceAtLeast(3)
    }
    fun shouldOfferFast(totalVideoMs: Long, clips: Int) = seconds(totalVideoMs, clips, false) > 150
    fun hinglish(sec: Int) = if (sec < 90) "~$sec second" else "~${(sec + 30) / 60} minute"
}

/** Hinglish edit commands → parameter changes. */
object MCommands {
    sealed class Op {
        data class Type(val t: MType) : Op()
        data class Length(val ms: Long) : Op()
        data class Scenes(val n: Int) : Op()
        data class SlowMo(val on: Boolean) : Op()
        data class Pace(val faster: Boolean) : Op()
        data class Captions(val on: Boolean) : Op()
        data class Music(val mode: String) : Op()          // next | none | own | on
        data class Color(val tone: MTone) : Op()
        data class Ratio(val a: MAspect) : Op()
        data class Quality(val hd: Boolean) : Op()
        data class UseRef(val on: Boolean) : Op()
        data class Sfx(val on: Boolean) : Op()
        data class Transitions(val t: MTrans) : Op()
        data class Hook(val text: String) : Op()
        object Chrono : Op()
        object Fast : Op()
        object Render : Op()
        object Share : Op()
        object PickClips : Op()
    }
    data class Parsed(val ops: List<Op>, val isNew: Boolean, val multi: Boolean)

    private fun norm(s: String) = " " + s.lowercase().replace(Regex("[,.!?।\"“”]"), " ").replace(Regex("\\s+"), " ").trim() + " "
    private val NUM = mapOf("ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "che" to 6, "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10, "dus" to 10,
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "pandrah" to 15, "bees" to 20, "tees" to 30, "chalis" to 40, "pachas" to 50, "saath" to 60, "aadha" to 0)

    private fun num(w: String): Int? = w.toIntOrNull() ?: NUM[w]

    val MULTI = Regex(" (?:in |un |is |)(?:sab|sabhi|saari|saare|sare|sari|sabko|sab ko) | (?:\\d+|do|teen|char|paanch|das|dus|ten|multiple|kai|bahut|saari|saare|sab) (?:videos?|clips?|vdos?|reels?|photos?) | videos? se | clips? se | videos? (?:ko )?(?:jod|mila|combine)|(?:videos|clips) (?:mila|jod|combine)|multi ?(?:clip|video)|montage|vlog|highlights?|best of|beat ?sync|before ?(?:and |\\& |)after|meme (?:video|reel|bana)|kuch bhi (?:edit|bana)|edit anything")
    private val MAKE = Regex(" (?:bana|banao|bana do|bana de|banade|banado|banana|banake|edit kar|edit karo|edit kar do|edit kar de|kar de edit|bnade|bna de|bna|bnao|ready kar|taiyar kar|make|create|edit) ")

    fun parse(text: String): Parsed {
        val t = norm(text)
        val ops = ArrayList<Op>()
        // type
        val type = when {
            Regex(" beat ?sync| beat pe| beats? pe| gaane ki beat| music ki beat").containsMatchIn(t) -> MType.BEAT_SYNC
            Regex(" before ?(?:and |\\& |)after| pehle (?:aur|vs) baad").containsMatchIn(t) -> MType.BEFORE_AFTER
            Regex(" tutorial| sikhane wala| explain wala").containsMatchIn(t) -> MType.TUTORIAL
            Regex(" meme| funny video| comedy").containsMatchIn(t) -> MType.MEME
            Regex(" montage").containsMatchIn(t) -> MType.MONTAGE
            Regex(" vlog").containsMatchIn(t) -> MType.VLOG
            Regex(" highlights?| best of| best-of").containsMatchIn(t) -> MType.HIGHLIGHTS
            Regex(" kuch bhi| koi bhi type| apne hisaab se| auto mode").containsMatchIn(t) -> MType.AUTO
            Regex(" reels?| shorts?").containsMatchIn(t) && MAKE.containsMatchIn(t) -> MType.REEL
            else -> null
        }
        if (type != null) ops.add(Op.Type(type))
        // length: "30 sec", "1 minute ka", "aadha minute", "45 second ka"
        for (m in Regex(" (\\d+(?:\\.\\d+)?|[a-z]+) ?(seconds|second|secs|sec|s|minutes|minute|mins|min|minat|mint)(?: ka| ki| ke)? ").findAll(t)) {
            val w = m.groupValues[1]; val unit = m.groupValues[2]
            if (unit == "s" && w.toFloatOrNull() == null) continue
            val v = if (w == "aadha") 0.5f else w.toFloatOrNull() ?: num(w)?.toFloat()
            if (v != null && v > 0) { ops.add(Op.Length(((if (unit.startsWith("m")) v * 60_000 else v * 1000)).toLong())); break }
        }
        if (Regex(" aadha minute| half minute").containsMatchIn(t)) ops.add(Op.Length(30_000))
        // scenes: "sirf best 5 scenes rakh", "top 8 clips"
        Regex(" (?:sirf |only |bas |top |best )*(?:best |top )?(\\d+|[a-z]+) (?:best |achhe |acche |aache )?(?:scenes?|seen|shots?|clips?|parts?|hisse)(?: hi)? (?:rakh|rakho|rakhna|rakhe|lo|le|chahiye|use kar|daal)").find(t)?.let { m -> num(m.groupValues[1])?.let { if (it in 1..60) ops.add(Op.Scenes(it)) } }
        // slow motion
        if (Regex(" slow ?(?:mo|motion|mow)").containsMatchIn(t)) ops.add(Op.SlowMo(!Regex(" slow ?(?:mo|motion) (?:hata|hatao|band|nikal|mat|remove|off)").containsMatchIn(t)))
        // pace
        if (Regex(" (?:zyada|jyada|aur|thoda|bahut|more|much) fast| fast cuts?| cuts? (?:aur |zyada |jaldi )?fast| jaldi jaldi| quick cuts| fast kar| tez").containsMatchIn(t) && !Regex(" fast mode").containsMatchIn(t)) ops.add(Op.Pace(true))
        else if (Regex(" slow cuts?| (?:thoda |aur )?dheere| cuts? (?:kam|slow|lambe)| lambe shots?| slow kar| aaram se").containsMatchIn(t) && !Regex(" slow ?(?:mo|motion)").containsMatchIn(t)) ops.add(Op.Pace(false))
        // captions
        if (Regex(" (?:captions?|subtitles?|caption|text) (?:hata|hatao|hata do|hata de|nikal|nikalo|band|remove|off|mat)| (?:no|bina|without) captions?").containsMatchIn(t)) ops.add(Op.Captions(false))
        else if (Regex(" (?:captions?|subtitles?) (?:daal|daalo|laga|lagao|chalu|on|add|chahiye|de|do)").containsMatchIn(t)) ops.add(Op.Captions(true))
        // music
        when {
            Regex(" (?:music|gaana|gana|song|bgm) (?:hata|hatao|band|nikal|remove|off|mat)| bina music| no music").containsMatchIn(t) -> ops.add(Op.Music("none"))
            Regex(" (?:mera|meri|apna|apni|khud ka|my) (?:gaana|gana|song|music|audio)| is gaane| is song| is music| (?:gaana|song|music) (?:chun|choose|pick)").containsMatchIn(t) -> ops.add(Op.Music("own"))
            Regex(" (?:music|gaana|gana|song|bgm) (?:badal|badlo|change|dusra|doosra|next)| (?:dusra|doosra|naya) (?:music|gaana|gana|song)").containsMatchIn(t) -> ops.add(Op.Music("next"))
            Regex(" (?:music|gaana|bgm) (?:laga|lagao|daal|daalo|on|chahiye)").containsMatchIn(t) -> ops.add(Op.Music("on"))
        }
        // colour
        val tone = when {
            Regex(" (?:black (?:and|&|n) white|b ?& ?w|blackwhite|kala safed|grey|gray)").containsMatchIn(t) -> MTone.BW
            Regex(" (?:colou?r|rang|look|tone)? ?(?:warm|garam|sunehra|golden)").containsMatchIn(t) && Regex(" warm| garam| sunehra| golden").containsMatchIn(t) -> MTone.WARM
            Regex(" (?:cool|thanda|blue tone|neela)").containsMatchIn(t) && Regex(" colou?r| rang| look| tone| kar").containsMatchIn(t) -> MTone.COOL
            Regex(" (?:vivid|bright colou?r|chatkila|colou?rful|rangeen)").containsMatchIn(t) -> MTone.VIVID
            Regex(" (?:moody|dark look|cinematic)").containsMatchIn(t) -> MTone.MOODY
            Regex(" (?:colou?r|rang|filter) (?:normal|hata|hatao|original)").containsMatchIn(t) -> MTone.NONE
            else -> null
        }
        if (tone != null) ops.add(Op.Color(tone))
        // aspect
        when {
            Regex(" 16 ?: ?9| 16 by 9| landscape| youtube (?:size|wala size)| horizontal| aada| leta").containsMatchIn(t) -> ops.add(Op.Ratio(MAspect.L16_9))
            Regex(" 9 ?: ?16| 9 by 16| vertical| portrait| khada| reel size| shorts size").containsMatchIn(t) -> ops.add(Op.Ratio(MAspect.P9_16))
            Regex(" 1 ?: ?1| square| chaukor").containsMatchIn(t) -> ops.add(Op.Ratio(MAspect.S1_1))
            Regex(" 4 ?: ?5| insta post size| post size").containsMatchIn(t) -> ops.add(Op.Ratio(MAspect.P4_5))
        }
        if (Regex(" 1080| full hd| fhd| hd quality| high quality").containsMatchIn(t)) ops.add(Op.Quality(true))
        else if (Regex(" 720| normal quality| kam quality| chhota size").containsMatchIn(t)) ops.add(Op.Quality(false))
        // reference
        if (Regex(" (?:is|iss|us|ye|yeh|is wale|uss|reference|ref) (?:video |reel |wale |wali )?(?:jaisa|jaisi|jaise|jesa|jesi|ki tarah|ke jaisa|ke jaisi|style|wala style)| reference (?:ke )?(?:according|hisaab|jaisa|jaisi|wala|style|se)| reference de| ref (?:ke )?(?:according|jaisa|jaisi)").containsMatchIn(t)) ops.add(Op.UseRef(true))
        if (Regex(" reference (?:hata|hatao|mat|nahi|band|off)| bina reference").containsMatchIn(t)) { ops.removeAll { it is Op.UseRef }; ops.add(Op.UseRef(false)) }
        // sfx
        if (Regex(" (?:sfx|sound effects?|effects? sound) (?:hata|hatao|band|nikal|remove|off|mat)").containsMatchIn(t)) ops.add(Op.Sfx(false))
        else if (Regex(" (?:sfx|sound effects?) (?:daal|daalo|laga|lagao|on|add)").containsMatchIn(t)) ops.add(Op.Sfx(true))
        // transitions
        when {
            Regex(" transitions? (?:hata|hatao|band|nikal|remove|off|mat)| sirf (?:hard )?cuts?| no transitions?").containsMatchIn(t) -> ops.add(Op.Transitions(MTrans.CUT))
            Regex(" fade| fades").containsMatchIn(t) -> ops.add(Op.Transitions(MTrans.FADE))
            Regex(" whip| swipe transition").containsMatchIn(t) -> ops.add(Op.Transitions(MTrans.WHIP))
            Regex(" zoom transition| zoom wale transition").containsMatchIn(t) -> ops.add(Op.Transitions(MTrans.ZOOM))
            Regex(" flash transition| flash wale").containsMatchIn(t) -> ops.add(Op.Transitions(MTrans.FLASH))
        }
        Regex(" (?:hook|title|heading)(?: text)? (?:likh|likho|daal|daalo|rakh|rakho|laga|lagao)?\\s*[:\\-]?\\s*['‘’]?([^'‘’]{2,40})['‘’]? ").find(norm(text.replace(Regex("[“”\"]"), "'")))?.let { m ->
            val v = m.groupValues[1].trim()
            if (v.isNotBlank() && !Regex("^(?:likh|likho|daal|daalo|laga|lagao|rakh|rakho|hata|hatao)$").matches(v)) ops.add(Op.Hook(v.replace(Regex("^(?:likh|likho|daal|daalo|laga|lagao|rakh|rakho) "), "").trim()))
        }
        if (Regex(" order (?:mein|me|se)| jis order| sequence (?:mein|me)| time ke hisaab").containsMatchIn(t)) ops.add(Op.Chrono)
        if (Regex(" fast mode| jaldi analy[sz]e| kam frames").containsMatchIn(t)) ops.add(Op.Fast)
        if (Regex(" (?:export|render|save) (?:kar|karo|kar do|kar de)| video (?:bana do|nikal do) ab| final (?:bana|kar)").containsMatchIn(t)) ops.add(Op.Render)
        if (Regex(" share (?:kar|karo|kar do)| bhej do| whatsapp pe bhej").containsMatchIn(t)) ops.add(Op.Share)
        if (Regex(" (?:videos?|clips?) (?:chun|chuno|choose|select|pick|add)| aur (?:videos?|clips?) (?:daal|add)").containsMatchIn(t)) ops.add(Op.PickClips)
        val multi = MULTI.containsMatchIn(t) || (type != null && type != MType.REEL && MAKE.containsMatchIn(t))
        val isNew = MAKE.containsMatchIn(t) && (type != null || multi || ops.any { it is Op.UseRef })
        return Parsed(ops.distinct(), isNew, multi)
    }

    /** True when this text should open / drive the multi-clip editor from anywhere in the app. */
    fun isMultiStart(text: String): Boolean {
        val p = parse(text)
        if (!p.isNew) return false
        val t = norm(text)
        // single-video "is video jaisa edit karo" stays with the v1.5 reference editor
        if (!p.multi && !Regex(" montage| vlog| beat ?sync| meme| highlights?| before ?(?:and |\\& |)after| tutorial| kuch bhi").containsMatchIn(t)) return false
        return true
    }

    fun apply(p: MParams, ops: List<Op>, isNew: Boolean): MParams {
        var q = if (isNew) MParams(fast = p.fast, hd = p.hd, music = p.music?.takeIf { it.startsWith("content:") || it.startsWith("file:") }) else p
        for (o in ops) q = when (o) {
            is Op.Type -> q.copy(type = o.t)
            is Op.Length -> q.copy(targetMs = o.ms.coerceIn(3_000, 600_000))
            is Op.Scenes -> q.copy(maxScenes = o.n)
            is Op.SlowMo -> q.copy(slowMo = o.on)
            is Op.Pace -> q.copy(pace = (if (o.faster) q.pace * 1.5f else q.pace / 1.5f).coerceIn(0.4f, 3f))
            is Op.Captions -> q.copy(captions = o.on)
            is Op.Music -> when (o.mode) { "none" -> q.copy(music = "none"); "next" -> q.copy(music = null, musicIndex = q.musicIndex + 1); "on" -> q.copy(music = if (q.music == "none") null else q.music); else -> q }
            is Op.Color -> q.copy(tone = o.tone)
            is Op.Ratio -> q.copy(aspect = o.a)
            is Op.Quality -> q.copy(hd = o.hd)
            is Op.UseRef -> q.copy(useRef = o.on)
            is Op.Sfx -> q.copy(sfx = o.on)
            is Op.Transitions -> q.copy(transitions = o.t)
            is Op.Hook -> q.copy(hook = o.text)
            is Op.Chrono -> q.copy(chrono = true)
            is Op.Fast -> q.copy(fast = true)
            else -> q
        }
        return q
    }

    /** One-line Hinglish confirmation of what changed. */
    fun describe(ops: List<Op>): String = ops.mapNotNull { o ->
        when (o) {
            is Op.Type -> "${o.t.emoji} ${o.t.label}"
            is Op.Length -> "⏱ ${MRefStyle.fmtS(o.ms)}"
            is Op.Scenes -> "sirf best ${o.n} scenes"
            is Op.SlowMo -> if (o.on) "slow motion" else "slow motion band"
            is Op.Pace -> if (o.faster) "fast cuts" else "lambe shots"
            is Op.Captions -> if (o.on) "captions on" else "captions hata diye"
            is Op.Music -> when (o.mode) { "none" -> "music hata"; "next" -> "dusra music"; "own" -> "tumhara gaana"; else -> "music on" }
            is Op.Color -> "colour ${o.tone.label}"
            is Op.Ratio -> o.a.label
            is Op.Quality -> if (o.hd) "1080p" else "720p"
            is Op.UseRef -> if (o.on) "reference jaisa" else "reference hata"
            is Op.Sfx -> if (o.on) "SFX on" else "SFX off"
            is Op.Transitions -> if (o.t == MTrans.CUT) "sirf hard cuts" else "${o.t.label} transitions"
            is Op.Hook -> "hook: \"${o.text}\""
            is Op.Chrono -> "shooting order"
            is Op.Fast -> "fast mode"
            else -> null
        }
    }.joinToString(", ")
}
