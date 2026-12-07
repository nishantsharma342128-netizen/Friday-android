package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v1.12: the "studio voice" chain from Nishant's approved desktop edits, in plain Kotlin (no native code, ~0.3 s per
 * minute of audio on a budget phone): gentle denoise (downward expander under the room-noise floor), high-pass 80 Hz,
 * mud cut 300 Hz, presence +3 dB at 3.5 kHz, air shelf at 10 kHz, de-esser (5.5 kHz band), 3:1 compressor.
 * Then [Master] normalises the whole soundtrack to -14 LUFS with a look-ahead peak limiter (true peak <= -1 dBTP).
 */
class Biquad(private val b0: Double, private val b1: Double, private val b2: Double, private val a1: Double, private val a2: Double) {
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
    fun run(x: Double): Double { val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x; y2 = y1; y1 = y; return y }

    companion object {
        private fun norm(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) = Biquad(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        fun highpass(f: Double, rate: Int, q: Double = 0.7071): Biquad {
            val w = 2 * Math.PI * f / rate; val al = sin(w) / (2 * q); val c = cos(w)
            return norm((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al)
        }
        fun peaking(f: Double, rate: Int, db: Double, q: Double): Biquad {
            val a = 10.0.pow(db / 40); val w = 2 * Math.PI * f / rate; val al = sin(w) / (2 * q); val c = cos(w)
            return norm(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
        }
        fun highShelf(f: Double, rate: Int, db: Double): Biquad {
            val a = 10.0.pow(db / 40); val w = 2 * Math.PI * f / rate; val c = cos(w); val s = sin(w)
            val al = s / 2 * sqrt(2.0); val sa = 2 * sqrt(a) * al
            return norm(a * ((a + 1) + (a - 1) * c + sa), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - sa),
                (a + 1) - (a - 1) * c + sa, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - sa)
        }
    }
}

object VoiceChain {
    data class Report(val inLufs: Float, val noiseDb: Float, val maxGrDb: Float, val deEssDb: Float) {
        override fun toString() = "voice chain: in %.1f LUFS, noise floor %.0f dB, comp max -%.1f dB, de-ess max -%.1f dB, HPF 80 Hz, presence +3 dB".format(inLufs, noiseDb, maxGrDb, deEssDb)
    }

    private fun coef(ms: Double, rate: Int) = exp(-1.0 / (ms * 0.001 * rate))

    /**
     * Processes interleaved stereo float voice (any scale, e.g. 16-bit range) IN PLACE and returns a report.
     * The voice is a mono phone mic, so the mid signal is processed and written to both channels.
     */
    fun process(st: FloatArray, rate: Int = 48000): Report {
        val n = st.size / 2
        if (n < rate / 10) return Report(-70f, -70f, 0f, 0f)
        val x = DoubleArray(n) { (st[2 * it] + st[2 * it + 1]) / 2.0 / 32768.0 }
        // pre-gain to -20 LUFS so the absolute thresholds below mean the same on every clip
        val inL = lufsMono(x, rate)
        val pre = if (inL > -69) 10.0.pow((-20.0 - inL) / 20).coerceIn(0.05, 40.0) else 1.0
        for (i in 0 until n) x[i] *= pre
        // EQ
        val hp1 = Biquad.highpass(80.0, rate); val hp2 = Biquad.highpass(80.0, rate)
        val mud = Biquad.peaking(300.0, rate, -2.5, 1.0); val pres = Biquad.peaking(3500.0, rate, 3.0, 0.9); val air = Biquad.highShelf(10000.0, rate, 2.0)
        for (i in 0 until n) x[i] = air.run(pres.run(mud.run(hp2.run(hp1.run(x[i])))))
        // noise floor = 10th percentile of 20 ms RMS frames
        val fr = rate / 50
        val nf = n / fr
        val rms = DoubleArray(max(1, nf)) { f -> var a = 0.0; for (k in f * fr until min(n, (f + 1) * fr)) a += x[k] * x[k]; 10 * log10(a / fr + 1e-12) }
        val sorted = rms.sortedArray()
        val noiseDb = sorted[(sorted.size * 0.10).toInt().coerceIn(0, sorted.size - 1)]
        val speechDb = sorted[(sorted.size * 0.80).toInt().coerceIn(0, sorted.size - 1)]
        // downward expander: below (noise + 8 dB) attenuate up to 9 dB, only if the room is audibly noisy vs speech
        val gateOn = speechDb - noiseDb > 12
        val gateThr = noiseDb + 8
        // de-esser side chain
        val sib1 = Biquad.highpass(5500.0, rate); val sib2 = Biquad.highpass(5500.0, rate)
        val aFast = coef(2.0, rate); val rFast = coef(60.0, rate)
        val aComp = coef(5.0, rate); val rComp = coef(120.0, rate)
        val aGate = coef(10.0, rate); val rGate = coef(150.0, rate)
        var envF = 0.0; var envS = 0.0; var envC = 0.0; var envG = 0.0; var gGate = 1.0
        var maxGr = 0.0; var maxDe = 0.0
        val thrC = 10.0.pow(-16.0 / 20); val ratio = 3.0
        for (i in 0 until n) {
            val v = x[i]
            // de-ess
            val s = sib2.run(sib1.run(v))
            val as_ = abs(s); val av = abs(v)
            envS = if (as_ > envS) aFast * envS + (1 - aFast) * as_ else rFast * envS + (1 - rFast) * as_
            envF = if (av > envF) aFast * envF + (1 - aFast) * av else rFast * envF + (1 - rFast) * av
            var y = v
            if (envS > 0.02 && envS > 0.45 * envF) {
                val over = envS / (0.45 * envF + 1e-9)
                val g = (1.0 / over.pow(0.6)).coerceIn(0.35, 1.0)
                y = v - s * (1 - g)
                maxDe = max(maxDe, -20 * log10(g))
            }
            // compressor (peak-ish follower)
            val ay = abs(y)
            envC = if (ay > envC) aComp * envC + (1 - aComp) * ay else rComp * envC + (1 - rComp) * ay
            if (envC > thrC) {
                val overDb = 20 * log10(envC / thrC)
                val grDb = overDb * (1 - 1 / ratio)
                y *= 10.0.pow(-grDb / 20)
                if (grDb > maxGr) maxGr = grDb
            }
            // expander
            if (gateOn) {
                envG = if (ay > envG) aGate * envG + (1 - aGate) * ay else rGate * envG + (1 - rGate) * ay
                val lvl = 20 * log10(envG + 1e-9) + 3   // peak follower vs RMS frames
                val target = if (lvl >= gateThr) 1.0 else 10.0.pow(-min(9.0, (gateThr - lvl) * 1.5) / 20)
                gGate = if (target < gGate) gGate * 0.9995 + target * 0.0005 else gGate * 0.995 + target * 0.005
                y *= gGate
            }
            x[i] = y
        }
        for (i in 0 until n) { val v = (x[i] * 32768.0).toFloat(); st[2 * i] = v; st[2 * i + 1] = v }
        return Report(inL.toFloat(), (noiseDb).toFloat(), maxGr.toFloat(), maxDe.toFloat())
    }

    fun lufsMono(x: DoubleArray, rate: Int): Double {
        val y = Loud.kWeight(x, rate)
        val blk = (0.4 * rate).toInt(); val hop = (0.1 * rate).toInt()
        val ms = ArrayList<Double>()
        var i = 0
        while (i + blk <= y.size) { var a = 0.0; for (k in i until i + blk) a += y[k] * y[k]; ms.add(a / blk); i += hop }
        if (ms.isEmpty()) return -70.0
        fun l(m: Double) = -0.691 + 10 * log10(m + 1e-12)
        val absG = ms.filter { l(it) > -70 }
        if (absG.isEmpty()) return -70.0
        val rel = l(absG.average()) - 10
        val g = absG.filter { l(it) > rel }
        return l((if (g.isEmpty()) absG else g).average())
    }

    /** K-weighting filter pair (BS.1770 shelf + RLB high-pass), same formulas as Loud.kWeight, streaming. */
    private fun kPair(rate: Int): Pair<Biquad, Biquad> {
        val pi = Math.PI
        var f0 = 1681.974450955533; val g = 3.999843853973347; var q = 0.7071752369554196
        var k = Math.tan(pi * f0 / rate); val vh = 10.0.pow(g / 20); val vb = vh.pow(0.4996667741545416)
        var a0 = 1 + k / q + k * k
        val s1 = Biquad((vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
        f0 = 38.13547087602444; q = 0.5003270373238773
        k = Math.tan(pi * f0 / rate); a0 = 1 + k / q + k * k
        return s1 to Biquad(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
    }

    /** Integrated loudness of interleaved stereo float in 16-bit scale (BS.1770-4, both channels, gated). Streaming, no big copies. */
    fun lufsStereo(st: FloatArray, rate: Int = 48000): Double {
        val n = st.size / 2
        if (n == 0) return -70.0
        val (la, lb) = kPair(rate); val (ra, rb) = kPair(rate)
        val hop = (0.1 * rate).toInt()
        val nh = n / hop
        val e = DoubleArray(nh)
        for (h in 0 until nh) {
            var acc = 0.0
            for (i in h * hop until (h + 1) * hop) { val l = lb.run(la.run(st[2 * i] / 32768.0)); val r = rb.run(ra.run(st[2 * i + 1] / 32768.0)); acc += l * l + r * r }
            e[h] = acc
        }
        val ms = ArrayList<Double>()
        for (h in 0..nh - 4) ms.add((e[h] + e[h + 1] + e[h + 2] + e[h + 3]) / (4.0 * hop))
        if (ms.isEmpty()) return -70.0
        fun lv(v: Double) = -0.691 + 10 * log10(v + 1e-12)
        val absG = ms.filter { lv(it) > -70 }
        if (absG.isEmpty()) return -70.0
        val rel = lv(absG.average()) - 10
        val g = absG.filter { lv(it) > rel }
        return lv((if (g.isEmpty()) absG else g).average())
    }
}

object Master {
    const val TARGET_LUFS = -14.0
    /** Sample-peak ceiling. -2.0 leaves room for the AAC encoder's overshoot (measured: -1.5 dBTP WAV -> -0.9 dBTP AAC at -1.6),
     *  so the exported MP4 stays <= -1 dBTP. */
    const val CEIL_DB = -2.0

    data class Report(val beforeLufs: Double, val gainDb: Double, val limitDb: Double) {
        override fun toString() = "master: %.1f LUFS -> -14 LUFS (gain %+.1f dB), limiter max -%.1f dB, ceiling %.1f dBFS".format(beforeLufs, gainDb, limitDb, CEIL_DB)
    }

    /** Normalises interleaved stereo float (16-bit scale) to -14 LUFS and limits peaks, IN PLACE. */
    fun process(st: FloatArray, rate: Int = 48000, target: Double = TARGET_LUFS): Report {
        val before = VoiceChain.lufsStereo(st, rate)
        val g = if (before > -60) 10.0.pow((target - before) / 20).coerceIn(0.1, 12.0) else 1.0
        for (i in st.indices) st[i] = (st[i] * g).toFloat()
        var lim = limit(st, rate)
        // limiting lowers the integrated level a little: one make-up pass so the file really reads -14
        val after = VoiceChain.lufsStereo(st, rate)
        var gTot = 20 * log10(g)
        if (after > -60 && abs(after - target) > 0.15) {
            val g2 = 10.0.pow((target - after) / 20).coerceIn(0.5, 2.0)
            for (i in st.indices) st[i] = (st[i] * g2).toFloat()
            lim = max(lim, limit(st, rate)); gTot += 20 * log10(g2)
        }
        return Report(before, gTot, lim)
    }

    /** Look-ahead brickwall limiter (window-min + box smoothing never exceeds the ceiling; 80 ms release). Returns max GR dB. */
    fun limit(st: FloatArray, rate: Int = 48000, ceilDb: Double = CEIL_DB): Double {
        val n = st.size / 2
        if (n == 0) return 0.0
        val ceil = 32768.0 * 10.0.pow(ceilDb / 20)
        val w = max(1, (0.0015 * rate).toInt())
        val req = FloatArray(n) { val p = max(abs(st[2 * it]), abs(st[2 * it + 1])); if (p > ceil) (ceil / p).toFloat() else 1f }
        // m[i] = min(req[i-w .. i+w]) with a monotonic deque
        val m = FloatArray(n)
        val dq = IntArray(n + 2 * w + 2); var h = 0; var t = 0
        var j = 0
        for (i in 0 until n) {
            val hi = min(n - 1, i + w)
            while (j <= hi) { while (t > h && req[dq[t - 1]] >= req[j]) t--; dq[t++] = j; j++ }
            while (dq[h] < i - w) h++
            m[i] = req[dq[h]]
        }
        // box average over [i-w, i+w]
        val pre = DoubleArray(n + 1); for (i in 0 until n) pre[i + 1] = pre[i] + m[i]
        val rel = 1.0 / (0.08 * rate)
        var r = 1.0; var maxGr = 0.0
        for (i in 0 until n) {
            val a = max(0, i - w); val b = min(n, i + w + 1)
            val s = (pre[b] - pre[a]) / (b - a)
            r = min(s, r + (1 - r) * rel)
            if (r < 1.0) {
                st[2 * i] = (st[2 * i] * r).toFloat(); st[2 * i + 1] = (st[2 * i + 1] * r).toFloat()
                val gr = -20 * log10(r); if (gr > maxGr) maxGr = gr
            }
            // final safety clamp (should never trigger)
            if (st[2 * i] > ceil) st[2 * i] = ceil.toFloat(); if (st[2 * i] < -ceil) st[2 * i] = -ceil.toFloat()
            if (st[2 * i + 1] > ceil) st[2 * i + 1] = ceil.toFloat(); if (st[2 * i + 1] < -ceil) st[2 * i + 1] = -ceil.toFloat()
        }
        return maxGr
    }
}
