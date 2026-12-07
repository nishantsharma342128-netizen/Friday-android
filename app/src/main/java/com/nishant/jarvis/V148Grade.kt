package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v1.48 "🎨 Color" engine — pure Kotlin (no Android types), so every number is unit-tested on the JVM.
 *
 * ALL colour settings (one-tap look, exposure, contrast, highlights, shadows, saturation, temperature, tint,
 * HSL per colour, RGB curves, his own .cube LUT with strength) are baked into ONE 3D LUT ([V148Grade.Grader.cube]).
 * The export applies that LUT through Media3's SingleColorLut (the same path the v1.x Grades use), the Color panel
 * applies the SAME LUT to a still frame for exact before/after, and the live video preview uses the best-fit 4x5
 * colour matrix of the same LUT ([V148Grade.Grader.matrix]).
 *
 * Pipeline per pixel (sRGB 0..1): exposure + white balance (linear light, soft highlight shoulder so skin never clips)
 * → contrast (S-curve) → highlights / shadows (luma, hue-preserving) → HSL bands (gated by saturation so greys and
 * other colours stay put) → saturation (skin protected) → curves (master, then R/G/B) → look (mixed by strength)
 * → user LUT (trilinear, mixed by strength).
 */
object V148Grade {
    // ------------------------------------------------------------------ looks
    /** One-tap look = a small grade of its own. [to] = teal & orange hue push, [st] = split tone (shadow rgb, highlight rgb, amount). */
    class Look(
        val id: String, val name: String, val emoji: String,
        val exp: Float = 0f, val con: Float = 0f, val hi: Float = 0f, val sh: Float = 0f, val sat: Float = 0f,
        val temp: Float = 0f, val tint: Float = 0f, val to: Float = 0f, val fade: Float = 0f, val bw: Boolean = false,
        val stShadow: FloatArray? = null, val stHigh: FloatArray? = null, val stAmt: Float = 0f,
    )

    private fun fa(vararg v: Float) = v
    val LOOKS: List<Look> = listOf(
        Look("yt_clean", "YouTube Clean", "▶️", exp = 0.06f, con = 0.18f, sat = 0.12f, temp = 0.05f, sh = 0.1f, hi = -0.1f),
        Look("teal_orange", "Teal-Orange", "🧡", to = 1f, con = 0.22f, sat = 0.06f, stShadow = fa(0.30f, 0.55f, 0.62f), stHigh = fa(0.64f, 0.52f, 0.40f), stAmt = 0.5f),
        Look("cinematic", "Cinematic", "🎬", to = 0.6f, con = 0.25f, sat = -0.12f, hi = -0.2f, fade = 0.04f, stShadow = fa(0.36f, 0.52f, 0.60f), stHigh = fa(0.60f, 0.52f, 0.42f), stAmt = 0.4f),
        Look("moody", "Moody", "🌑", exp = -0.12f, con = 0.2f, sat = -0.25f, hi = -0.3f, temp = -0.05f, fade = 0.03f, stShadow = fa(0.38f, 0.48f, 0.58f), stHigh = fa(0.55f, 0.50f, 0.45f), stAmt = 0.4f),
        Look("golden", "Golden Hour", "🌅", temp = 0.38f, tint = 0.06f, sat = 0.08f, con = 0.1f, hi = -0.1f, stShadow = fa(0.50f, 0.45f, 0.40f), stHigh = fa(0.66f, 0.56f, 0.38f), stAmt = 0.3f),
        Look("cool", "Cool Blue", "🧊", temp = -0.32f, sat = -0.02f, con = 0.12f, stShadow = fa(0.42f, 0.50f, 0.60f), stHigh = fa(0.50f, 0.52f, 0.56f), stAmt = 0.25f),
        Look("vintage", "Vintage", "📼", temp = 0.2f, sat = -0.22f, con = -0.1f, fade = 0.09f, stShadow = fa(0.45f, 0.50f, 0.55f), stHigh = fa(0.60f, 0.55f, 0.42f), stAmt = 0.35f),
        Look("bw", "B&W", "⚫", bw = true, con = 0.3f),
        Look("vivid", "Vivid", "🌈", sat = 0.35f, con = 0.25f, exp = 0.03f),
        Look("matte", "Matte", "🌫️", con = -0.25f, fade = 0.07f, sat = -0.08f, hi = -0.15f),
        Look("neon", "Neon Night", "🌃", con = 0.2f, sat = 0.12f, tint = 0.04f, stShadow = fa(0.32f, 0.50f, 0.72f), stHigh = fa(0.66f, 0.47f, 0.60f), stAmt = 0.45f),
        Look("soft", "Soft Glow", "☁️", exp = 0.12f, con = -0.12f, sat = -0.05f, temp = 0.1f, hi = -0.2f, sh = 0.15f),
    )
    fun look(id: String?): Look? = if (id.isNullOrBlank()) null else LOOKS.firstOrNull { it.id == id }

    // ------------------------------------------------------------------ HSL bands
    val BAND_HUES = floatArrayOf(0f, 30f, 60f, 120f, 180f, 225f, 270f, 315f)
    val BAND_NAMES = listOf("Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta")
    val BAND_COLORS = intArrayOf(0xFFE53935.toInt(), 0xFFFA963D.toInt(), 0xFFFDE500.toInt(), 0xFF43A047.toInt(), 0xFF26C6DA.toInt(), 0xFF1E63E9.toInt(), 0xFF8E44D9.toInt(), 0xFFE040A0.toInt())

    /** Weight of hue [h] (degrees) in band [k]: 1 at the band centre, smooth 0 at the neighbouring centres. */
    fun bandWeight(h: Float, k: Int): Float {
        val c = BAND_HUES[k]
        val prev = if (k > 0) BAND_HUES[k - 1] else BAND_HUES[7] - 360f
        val next = if (k < 7) BAND_HUES[k + 1] else 360f
        val d = ((h - c + 540f) % 360f) - 180f
        val w = if (d < 0) 1f - (-d / (c - prev)).coerceIn(0f, 1f) else 1f - (d / (next - c)).coerceIn(0f, 1f)
        return w * w * (3 - 2 * w)
    }

    // ------------------------------------------------------------------ small math
    fun smooth(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    fun luma(r: Float, g: Float, b: Float) = 0.299f * r + 0.587f * g + 0.114f * b
    private fun hdist(a: Float, b: Float): Float { val d = abs(a - b) % 360f; return min(d, 360f - d) }
    private fun towards(h: Float, target: Float): Float = ((target - h + 540f) % 360f) - 180f

    /** rgb (0..1) -> hsv into [o] (h degrees). */
    fun toHsv(r: Float, g: Float, b: Float, o: FloatArray) {
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        var h = 0f
        if (d > 1e-6f) {
            h = when (mx) { r -> ((g - b) / d) % 6f; g -> (b - r) / d + 2f; else -> (r - g) / d + 4f } * 60f
            if (h < 0) h += 360f
        }
        o[0] = h % 360f; o[1] = if (mx > 1e-6f) d / mx else 0f; o[2] = mx
    }
    fun fromHsv(h0: Float, s: Float, v: Float, o: FloatArray) {
        val h = (((h0 % 360f) + 360f) % 360f) / 60f
        val i = floor(h).toInt() % 6; val f = h - floor(h)
        val p = v * (1 - s); val q = v * (1 - s * f); val t = v * (1 - s * (1 - f))
        when (i) { 0 -> { o[0] = v; o[1] = t; o[2] = p }; 1 -> { o[0] = q; o[1] = v; o[2] = p }; 2 -> { o[0] = p; o[1] = v; o[2] = t }
            3 -> { o[0] = p; o[1] = q; o[2] = v }; 4 -> { o[0] = t; o[1] = p; o[2] = v }; else -> { o[0] = v; o[1] = p; o[2] = q } }
    }

    // ------------------------------------------------------------------ curves
    /** Monotone cubic (Fritsch–Carlson) through [pts] (x0,y0,x1,y1,… in 0..1, any order) sampled to [n] entries. No overshoot. */
    fun curveTable(pts: List<Float>, n: Int = 256): FloatArray {
        val pairs = pts.chunked(2).filter { it.size == 2 }.map { it[0].coerceIn(0f, 1f) to it[1].coerceIn(0f, 1f) }.sortedBy { it.first }
            .fold(ArrayList<Pair<Float, Float>>()) { acc, p -> if (acc.isEmpty() || p.first - acc.last().first > 1e-4f) acc.add(p); acc }
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        if (pairs.isEmpty() || pairs.first().first > 1e-4f) { xs.add(0f); ys.add(0f) }
        pairs.forEach { xs.add(it.first); ys.add(it.second) }
        if (xs.last() < 1f - 1e-4f) { xs.add(1f); ys.add(1f) }
        val m = xs.size
        val dx = FloatArray(m - 1) { xs[it + 1] - xs[it] }; val sl = FloatArray(m - 1) { (ys[it + 1] - ys[it]) / dx[it] }
        val t = FloatArray(m)
        t[0] = sl[0]; t[m - 1] = sl[m - 2]
        for (i in 1 until m - 1) t[i] = if (sl[i - 1] * sl[i] <= 0) 0f else (sl[i - 1] + sl[i]) / 2
        for (i in 0 until m - 1) {
            if (sl[i] == 0f) { t[i] = 0f; t[i + 1] = 0f } else {
                val a = t[i] / sl[i]; val b = t[i + 1] / sl[i]; val s2 = a * a + b * b
                if (s2 > 9f) { val tau = 3f / sqrt(s2); t[i] = tau * a * sl[i]; t[i + 1] = tau * b * sl[i] }
            }
        }
        return FloatArray(n) { k ->
            val x = k / (n - 1f)
            var i = 0; while (i < m - 2 && x > xs[i + 1]) i++
            val h = dx[i]; val u = ((x - xs[i]) / h).coerceIn(0f, 1f)
            val h00 = 2 * u * u * u - 3 * u * u + 1; val h10 = u * u * u - 2 * u * u + u; val h01 = -2 * u * u * u + 3 * u * u; val h11 = u * u * u - u * u
            (h00 * ys[i] + h10 * h * t[i] + h01 * ys[i + 1] + h11 * h * t[i + 1]).coerceIn(0f, 1f)
        }
    }
    private fun lookup(t: FloatArray, v: Float): Float {
        val x = v.coerceIn(0f, 1f) * (t.size - 1); val i = x.toInt().coerceAtMost(t.size - 2); val f = x - i
        return t[i] + (t[i + 1] - t[i]) * f
    }
    fun isIdentityCurve(pts: List<Float>?): Boolean = pts.isNullOrEmpty() || pts.chunked(2).all { it.size < 2 || abs(it[0] - it[1]) < 1e-3f }

    // ------------------------------------------------------------------ .cube LUT
    class CubeLut(val n: Int, val data: FloatArray, val title: String) {
        /** Trilinear lookup, red fastest (the .cube order). */
        fun sample(r: Float, g: Float, b: Float, o: FloatArray) = trilinear(data, n, r, g, b, o)
    }
    class CubeError(msg: String) : IllegalArgumentException(msg)

    /** Adobe/Resolve .cube 3D LUT (sizes 2..65; TITLE, DOMAIN_MIN/MAX, comments). 1D LUTs and broken files → [CubeError] with a Hinglish reason. */
    fun parseCube(text: String): CubeLut {
        var n = 0; var title = ""
        val dmin = floatArrayOf(0f, 0f, 0f); val dmax = floatArrayOf(1f, 1f, 1f)
        val vals = ArrayList<Float>()
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val up = line.uppercase()
            when {
                up.startsWith("TITLE") -> title = line.substringAfter("TITLE").trim().trim('"').take(40)
                up.startsWith("LUT_1D_SIZE") -> throw CubeError("Ye 1D LUT hai, 3D .cube LUT chahiye")
                up.startsWith("LUT_3D_SIZE") -> n = line.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull() ?: throw CubeError("LUT size padh nahi paya")
                up.startsWith("DOMAIN_MIN") -> line.split(Regex("\\s+")).drop(1).mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 3 }?.forEachIndexed { i, v -> dmin[i] = v }
                up.startsWith("DOMAIN_MAX") -> line.split(Regex("\\s+")).drop(1).mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 3 }?.forEachIndexed { i, v -> dmax[i] = v }
                up.startsWith("LUT_3D_INPUT_RANGE") -> line.split(Regex("\\s+")).drop(1).mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 2 }?.let { for (i in 0..2) { dmin[i] = it[0]; dmax[i] = it[1] } }
                up[0].isLetter() -> {}   // other keywords (e.g. LUT_IN_VIDEO_RANGE) ignored
                else -> {
                    val p = line.split(Regex("\\s+"))
                    if (p.size < 3) throw CubeError("LUT file kharab hai (line: ${line.take(20)})")
                    for (k in 0..2) vals.add(p[k].toFloatOrNull() ?: throw CubeError("LUT file kharab hai (number nahi: ${p[k].take(12)})"))
                }
            }
        }
        if (n == 0) throw CubeError("Ye .cube LUT nahi lagta (LUT_3D_SIZE nahi mila)")
        if (n < 2 || n > 65) throw CubeError("LUT size $n support nahi (2 se 65 tak)")
        if (vals.size != n * n * n * 3) throw CubeError("LUT adhoori hai: ${vals.size / 3} rows, chahiye ${n * n * n}")
        val data = FloatArray(vals.size) { i -> val c = i % 3; ((vals[i] - dmin[c]) / (dmax[c] - dmin[c]).let { if (abs(it) < 1e-6f) 1f else it }).coerceIn(0f, 1f) }
        return CubeLut(n, data, title)
    }

    /** Write a CubeLut back as .cube text (used by tests / export of a baked look). */
    fun cubeText(c: CubeLut): String = buildString {
        append("TITLE \"").append(c.title).append("\"\nLUT_3D_SIZE ").append(c.n).append('\n')
        for (i in 0 until c.n * c.n * c.n) append(String.format(java.util.Locale.ROOT, "%.6f %.6f %.6f\n", c.data[i * 3], c.data[i * 3 + 1], c.data[i * 3 + 2]))
    }

    /** Trilinear lookup into a red-fastest table of size n^3*3. */
    fun trilinear(t: FloatArray, n: Int, r: Float, g: Float, b: Float, o: FloatArray) {
        val m = n - 1
        val x = r.coerceIn(0f, 1f) * m; val y = g.coerceIn(0f, 1f) * m; val z = b.coerceIn(0f, 1f) * m
        val x0 = min(x.toInt(), m - 1); val y0 = min(y.toInt(), m - 1); val z0 = min(z.toInt(), m - 1)
        val fx = x - x0; val fy = y - y0; val fz = z - z0
        for (c in 0..2) {
            fun v(i: Int, j: Int, k: Int) = t[(((z0 + k) * n + (y0 + j)) * n + (x0 + i)) * 3 + c]
            val c00 = v(0, 0, 0) + (v(1, 0, 0) - v(0, 0, 0)) * fx; val c10 = v(0, 1, 0) + (v(1, 1, 0) - v(0, 1, 0)) * fx
            val c01 = v(0, 0, 1) + (v(1, 0, 1) - v(0, 0, 1)) * fx; val c11 = v(0, 1, 1) + (v(1, 1, 1) - v(0, 1, 1)) * fx
            val c0 = c00 + (c10 - c00) * fy; val c1 = c01 + (c11 - c01) * fy
            o[c] = c0 + (c1 - c0) * fz
        }
    }

    // ------------------------------------------------------------------ grader
    /** The colour part of the settings, as plain numbers (V148Enhance.Settings maps onto this). */
    data class Params(
        val exp: Float = 0f, val con: Float = 0f, val hi: Float = 0f, val sh: Float = 0f, val sat: Float = 0f,
        val temp: Float = 0f, val tint: Float = 0f,
        val hsl: List<Float> = emptyList(),                 // 8 bands x (hue, sat, lum), each -1..1
        val curves: Map<String, List<Float>> = emptyMap(),  // "m","r","g","b" -> x0,y0,x1,y1,…
        val look: String? = null, val lookAmt: Float = 1f,
        val user: CubeLut? = null, val userAmt: Float = 1f,
    ) {
        val neutral: Boolean get() = abs(exp) < 1e-4f && abs(con) < 1e-4f && abs(hi) < 1e-4f && abs(sh) < 1e-4f && abs(sat) < 1e-4f &&
            abs(temp) < 1e-4f && abs(tint) < 1e-4f && hsl.all { abs(it) < 1e-4f } && curves.values.all { isIdentityCurve(it) } &&
            (look(look) == null || lookAmt <= 0f) && (user == null || userAmt <= 0f)
    }

    class Grader(val p: Params) {
        private val lk = look(p.look)
        private val hsl = FloatArray(24) { p.hsl.getOrNull(it)?.coerceIn(-1f, 1f) ?: 0f }
        private val hslOn = hsl.any { abs(it) > 1e-4f }
        private val cm = p.curves["m"]?.takeUnless { isIdentityCurve(it) }?.let { curveTable(it) }
        private val cr = p.curves["r"]?.takeUnless { isIdentityCurve(it) }?.let { curveTable(it) }
        private val cg = p.curves["g"]?.takeUnless { isIdentityCurve(it) }?.let { curveTable(it) }
        private val cb = p.curves["b"]?.takeUnless { isIdentityCurve(it) }?.let { curveTable(it) }
        private val hsv = FloatArray(3); private val tmp = FloatArray(3)

        /** Grade one pixel (0..1 each) into [o]. */
        fun apply(r0: Float, g0: Float, b0: Float, o: FloatArray) {
            o[0] = r0; o[1] = g0; o[2] = b0
            basic(o, p.exp, p.con, p.hi, p.sh, p.sat, p.temp, p.tint)
            if (hslOn) hslBands(o)
            if (cm != null) for (c in 0..2) o[c] = lookup(cm, o[c])
            if (cr != null) o[0] = lookup(cr, o[0]); if (cg != null) o[1] = lookup(cg, o[1]); if (cb != null) o[2] = lookup(cb, o[2])
            if (lk != null && p.lookAmt > 0f) {
                val a = p.lookAmt.coerceIn(0f, 1f); val r = o[0]; val g = o[1]; val b = o[2]
                lookApply(o, lk)
                o[0] = r + (o[0] - r) * a; o[1] = g + (o[1] - g) * a; o[2] = b + (o[2] - b) * a
            }
            val u = p.user
            if (u != null && p.userAmt > 0f) {
                val a = p.userAmt.coerceIn(0f, 1f); u.sample(o[0], o[1], o[2], tmp)
                for (c in 0..2) o[c] = o[c] + (tmp[c] - o[c]) * a
            }
            for (c in 0..2) o[c] = o[c].coerceIn(0f, 1f)
        }

        private fun hslBands(o: FloatArray) {
            toHsv(o[0], o[1], o[2], hsv)
            val gate = smooth(0.04f, 0.25f, hsv[1])
            if (gate <= 0f) return
            var dh = 0f; var sm = 1f; var lm = 1f
            for (k in 0..7) {
                val hh = hsl[k * 3]; val ss = hsl[k * 3 + 1]; val ll = hsl[k * 3 + 2]
                if (hh == 0f && ss == 0f && ll == 0f) continue
                val w = bandWeight(hsv[0], k) * gate
                if (w <= 0f) continue
                dh += w * hh * 30f; sm *= 1f + w * ss; lm *= 1f + w * ll * 0.35f
            }
            fromHsv(hsv[0] + dh, (hsv[1] * sm).coerceIn(0f, 1f), (hsv[2] * lm).coerceIn(0f, 1f), o)
        }

        private fun lookApply(o: FloatArray, l: Look) {
            if (l.bw) { val y = luma(o[0] * 1.1f, o[1], o[2] * 0.9f).coerceIn(0f, 1f); o[0] = y; o[1] = y; o[2] = y }
            if (l.to > 0f) {
                toHsv(o[0], o[1], o[2], hsv)
                val h = hsv[0]; val wc = (1f - hdist(h, 195f) / 70f).coerceIn(0f, 1f); val wsk = (1f - hdist(h, 28f) / 35f).coerceIn(0f, 1f)
                val dh = towards(h, 195f) * wc * 0.5f * l.to + towards(h, 28f) * wsk * 0.35f * l.to
                val s = (hsv[1] * (1f + 0.12f * l.to * wsk + 0.15f * l.to * wc)).coerceIn(0f, 1f)
                fromHsv(h + dh, s, hsv[2], o)
            }
            basic(o, l.exp, l.con, l.hi, l.sh, l.sat, l.temp, l.tint)
            if (l.stAmt > 0f && l.stShadow != null && l.stHigh != null) {
                // split tone, halved on skin so faces never go green / purple
                toHsv(o[0], o[1], o[2], hsv)
                val skin = (1f - hdist(hsv[0], 25f) / 30f).coerceIn(0f, 1f) * smooth(0.1f, 0.3f, hsv[1])
                val y = luma(o[0], o[1], o[2]); val a = l.stAmt * (1f - 0.5f * skin)
                val ws = (1f - smooth(0f, 0.6f, y)) * a; val wh = smooth(0.45f, 1f, y) * a
                for (c in 0..2) o[c] = (o[c] + ws * (l.stShadow[c] - 0.5f) * 0.5f + wh * (l.stHigh[c] - 0.5f) * 0.5f).coerceIn(0f, 1f)
            }
            if (l.fade > 0f) for (c in 0..2) o[c] = l.fade + o[c] * (1f - l.fade * 1.3f)
        }

        private fun basic(o: FloatArray, exp: Float, con: Float, hi: Float, sh: Float, sat: Float, temp: Float, tint: Float) {
            val g = 2f.pow(exp.coerceIn(-1f, 1f) * 1.5f)
            val t = temp.coerceIn(-1f, 1f); val ti = tint.coerceIn(-1f, 1f)
            val gr = g * (1 + 0.12f * t + 0.03f * ti); val gg = g * (1 + 0.02f * t - 0.08f * ti); val gb = g * (1 - 0.12f * t + 0.03f * ti)
            if (abs(gr - 1) + abs(gg - 1) + abs(gb - 1) > 1e-6f) {
                // linear-light gain; above 0.8 a shoulder that lands the brightest input exactly on white (no hard clip, white stays white)
                val xMax = max(gr, max(gg, gb)).pow(1f / 2.2f)
                val uMax = (xMax - 0.8f) / 0.2f
                val gains = floatArrayOf(gr, gg, gb)
                for (c in 0..2) {
                    var x = (o[c].coerceIn(0f, 1f).pow(2.2f) * gains[c]).pow(1f / 2.2f)
                    if (xMax > 1f && x > 0.8f) { val u = (x - 0.8f) / 0.2f; x = 0.8f + 0.2f * u * (1f + u / (uMax * uMax)) / (1f + u) }   // extended Reinhard: slope 1 at 0.8, brightest → 1
                    o[c] = x.coerceIn(0f, 1f)
                }
            }
            val cc = con.coerceIn(-1f, 1f)
            if (cc > 0f) for (c in 0..2) { val v = o[c]; o[c] = v + (v * v * (3 - 2 * v) - v) * 0.8f * cc }
            else if (cc < 0f) for (c in 0..2) o[c] = 0.5f + (o[c] - 0.5f) * (1 + 0.5f * cc)
            if (hi != 0f || sh != 0f) {
                val y = luma(o[0], o[1], o[2])
                val dl = hi.coerceIn(-1f, 1f) * 0.22f * smooth(0.45f, 1f, y) * y + sh.coerceIn(-1f, 1f) * 0.25f * (1 - smooth(0f, 0.55f, y)) * min(1f, y / 0.06f + 0.15f)
                val yn = (y + dl).coerceIn(0f, 1f)
                if (y > 0.02f) { val ratio = yn / y; for (c in 0..2) o[c] = (o[c] * ratio).coerceIn(0f, 1f) }
                else for (c in 0..2) o[c] = (o[c] + dl).coerceIn(0f, 1f)
            }
            if (sat != 0f) {
                val y = luma(o[0], o[1], o[2])
                val amt = if (sat > 0f) {
                    toHsv(o[0], o[1], o[2], hsv)
                    val skin = 1f - smooth(0f, 1f, (hdist(hsv[0], 25f) / 30f).coerceIn(0f, 1f))
                    sat * (1 - 0.55f * skin) * (1 - 0.4f * hsv[1])
                } else sat.coerceAtLeast(-1f)
                for (c in 0..2) o[c] = (y + (o[c] - y) * (1 + amt)).coerceIn(0f, 1f)
            }
        }

        /** The whole grade baked as an n^3 table, red fastest (index ((b*n+g)*n+r)*3). */
        fun table(n: Int = 33): FloatArray {
            val t = FloatArray(n * n * n * 3); val o = FloatArray(3); val m = (n - 1).toFloat()
            for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
                apply(r / m, g / m, b / m, o)
                val i = ((b * n + g) * n + r) * 3
                t[i] = o[0]; t[i + 1] = o[1]; t[i + 2] = o[2]
            }
            return t
        }

        /** ARGB cube indexed [r][g][b] — exactly what Media3 SingleColorLut.createFromCube takes (same layout as AutoEditEngine.lut). */
        fun cube(n: Int = 33): Array<Array<IntArray>> = cubeOf(table(n), n)

        /** Best-fit 4x5 Android ColorMatrix (least squares over a 9^3 grid) — the live preview approximation of the LUT. */
        fun matrix(): FloatArray = fitMatrix(table(9), 9)
    }

    fun cubeOf(t: FloatArray, n: Int): Array<Array<IntArray>> = Array(n) { r -> Array(n) { g -> IntArray(n) { b ->
        val i = ((b * n + g) * n + r) * 3
        (0xFF shl 24) or (to8(t[i]) shl 16) or (to8(t[i + 1]) shl 8) or to8(t[i + 2])
    } } }
    fun to8(v: Float) = (v.coerceIn(0f, 1f) * 255f).roundToInt()

    /** Least-squares affine fit out_c = a r + b g + c b + d over the n^3 table; returned as Android ColorMatrix (offsets in 0..255). */
    fun fitMatrix(t: FloatArray, n: Int): FloatArray {
        val ata = Array(4) { DoubleArray(4) }; val atb = Array(3) { DoubleArray(4) }
        val m = (n - 1).toDouble()
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val x = doubleArrayOf(r / m, g / m, b / m, 1.0); val i = ((b * n + g) * n + r) * 3
            for (p in 0..3) { for (q in 0..3) ata[p][q] += x[p] * x[q]; for (c in 0..2) atb[c][p] += x[p] * t[i + c] }
        }
        val out = FloatArray(20)
        for (c in 0..2) {
            val sol = solve4(ata, atb[c])
            out[c * 5] = sol[0].toFloat(); out[c * 5 + 1] = sol[1].toFloat(); out[c * 5 + 2] = sol[2].toFloat(); out[c * 5 + 4] = (sol[3] * 255.0).toFloat()
        }
        out[18] = 1f
        return out
    }
    private fun solve4(a0: Array<DoubleArray>, b0: DoubleArray): DoubleArray {
        val a = Array(4) { a0[it].copyOf() }; val b = b0.copyOf()
        for (i in 0..3) {
            var p = i; for (k in i + 1..3) if (abs(a[k][i]) > abs(a[p][i])) p = k
            val ta = a[i]; a[i] = a[p]; a[p] = ta; val tb = b[i]; b[i] = b[p]; b[p] = tb
            if (abs(a[i][i]) < 1e-12) continue
            for (k in i + 1..3) { val f = a[k][i] / a[i][i]; for (j in i..3) a[k][j] -= f * a[i][j]; b[k] -= f * b[i] }
        }
        val x = DoubleArray(4)
        for (i in 3 downTo 0) { var s = b[i]; for (j in i + 1..3) s -= a[i][j] * x[j]; x[i] = if (abs(a[i][i]) < 1e-12) 0.0 else s / a[i][i] }
        return x
    }

    // ------------------------------------------------------------------ images (ARGB IntArray, no Android types)
    /** Apply a baked table to ARGB pixels in place (alpha kept). */
    fun applyTable(px: IntArray, t: FloatArray, n: Int) {
        val o = FloatArray(3)
        for (i in px.indices) {
            val c = px[i]
            trilinear(t, n, ((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f, o)
            px[i] = (c and 0xFF000000.toInt()) or (to8(o[0]) shl 16) or (to8(o[1]) shl 8) or to8(o[2])
        }
    }

    /** CPU twin of the export detail shader: edge-aware 3x3 denoise, then unsharp mask. */
    fun detail(px: IntArray, w: Int, h: Int, sharpen: Float, denoise: Float): IntArray {
        if (sharpen <= 0f && denoise <= 0f || w < 3 || h < 3) return px
        val out = px.copyOf()
        val sw = sharpen.coerceIn(0f, 1f) * 1.5f; val dn = denoise.coerceIn(0f, 1f)
        val acc = FloatArray(3); val blur = FloatArray(3); val cen = FloatArray(3)
        for (y in 0 until h) for (x in 0 until w) {
            val c0 = px[y * w + x]
            cen[0] = ((c0 shr 16) and 255) / 255f; cen[1] = ((c0 shr 8) and 255) / 255f; cen[2] = (c0 and 255) / 255f
            acc[0] = cen[0]; acc[1] = cen[1]; acc[2] = cen[2]; var ws = 1f
            blur[0] = 0f; blur[1] = 0f; blur[2] = 0f
            for (dy in -1..1) for (dx in -1..1) {
                val c = px[(y + dy).coerceIn(0, h - 1) * w + (x + dx).coerceIn(0, w - 1)]
                val r = ((c shr 16) and 255) / 255f; val g = ((c shr 8) and 255) / 255f; val b = (c and 255) / 255f
                val k = (if (dx == 0) 2f else 1f) * (if (dy == 0) 2f else 1f) / 16f
                blur[0] += r * k; blur[1] += g * k; blur[2] += b * k
                if (dx != 0 || dy != 0) {
                    val d = (r - cen[0]) * (r - cen[0]) + (g - cen[1]) * (g - cen[1]) + (b - cen[2]) * (b - cen[2])
                    val wgt = kotlin.math.exp(-d * 400f); acc[0] += r * wgt; acc[1] += g * wgt; acc[2] += b * wgt; ws += wgt
                }
            }
            var rgb = 0
            for (c in 0..2) {
                val d = cen[c] + (acc[c] / ws - cen[c]) * dn
                val s = d + (d - blur[c]) * sw
                rgb = (rgb shl 8) or to8(s)
            }
            out[y * w + x] = (c0 and 0xFF000000.toInt()) or rgb
        }
        return out
    }

    // ------------------------------------------------------------------ auto enhance
    data class Auto(val exp: Float, val con: Float, val hi: Float, val sh: Float, val sat: Float, val temp: Float, val tint: Float, val sharpen: Float, val denoise: Float)

    /**
     * "✨ Auto enhance" from a few frames (ARGB): exposure to a ~0.45 median, contrast from the 2–98 % spread, highlight
     * recovery when the top clips, shadow lift when the bottom crushes, saturation toward a natural level, neutral greys
     * for white balance plus a small warm skin bias, light sharpen, denoise stronger on dark (noisy) phone footage.
     */
    fun autoFrom(frames: List<IntArray>): Auto {
        val hist = IntArray(256); var n = 0L; var satSum = 0.0; var rb = 0.0; var gm = 0.0; var greys = 0L
        val hsv = FloatArray(3)
        for (px in frames) {
            val step = max(1, px.size / 40_000)
            var i = 0
            while (i < px.size) {
                val c = px[i]; val r = ((c shr 16) and 255) / 255f; val g = ((c shr 8) and 255) / 255f; val b = (c and 255) / 255f
                val y = luma(r, g, b); hist[(y * 255).roundToInt().coerceIn(0, 255)]++; n++
                toHsv(r, g, b, hsv); satSum += hsv[1]
                if (hsv[1] < 0.18f && y > 0.15f && y < 0.9f) { rb += (r - b); gm += (g - (r + b) / 2); greys++ }
                i += step
            }
        }
        if (n == 0L) return Auto(0.06f, 0.12f, 0f, 0f, 0.12f, 0.08f, 0f, 0.35f, 0.25f)
        fun pct(p: Double): Float { val target = (n * p).toLong(); var acc = 0L; for (k in 0..255) { acc += hist[k]; if (acc >= target) return k / 255f }; return 1f }
        val p2 = pct(0.02); val p50 = pct(0.5); val p98 = pct(0.98)
        val exp = ((0.45f - p50) * 1.6f).coerceIn(-0.3f, 0.4f)
        val spread = p98 - p2
        val con = if (spread < 0.8f) ((0.85f - spread) * 0.8f).coerceIn(0.05f, 0.35f) else 0.08f
        val hi = if (p98 > 0.95f) -0.25f else if (p98 > 0.9f) -0.12f else 0f
        val sh = if (p2 < 0.03f && p50 < 0.4f) 0.18f else if (p2 < 0.05f) 0.08f else 0f
        val meanSat = (satSum / n).toFloat()
        val sat = ((0.34f - meanSat) * 1.2f).coerceIn(-0.1f, 0.3f)
        val castRB = if (greys > n / 50) (rb / greys).toFloat() else 0f
        val castG = if (greys > n / 50) (gm / greys).toFloat() else 0f
        val temp = (-castRB * 2.5f + 0.06f).coerceIn(-0.3f, 0.3f)
        val tint = (castG * 3f).coerceIn(-0.2f, 0.2f)
        val dark = p50 < 0.3f
        return Auto(exp, con, hi, sh, sat, temp, tint, 0.35f, if (dark) 0.4f else 0.2f)
    }
}
