package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Locale
import kotlin.math.abs

/** v1.48 🎨 Color engine (pure JVM): neutral = identity, sliders monotonic, HSL stays in its band, curves, .cube parser, looks safe on skin, auto. */
class V148GradeTest {
    private fun g(p: V148Grade.Params, r: Float, gg: Float, b: Float) = FloatArray(3).also { V148Grade.Grader(p).apply(r, gg, b, it) }
    private val grid = (0..8).map { it / 8f }

    @Test fun neutralIsIdentity() {
        val p = V148Grade.Params()
        assertTrue(p.neutral)
        val t = V148Grade.Grader(p).table(17)
        for (b in 0 until 17) for (gg in 0 until 17) for (r in 0 until 17) {
            val i = ((b * 17 + gg) * 17 + r) * 3
            assertEquals(r / 16f, t[i], 1e-5f); assertEquals(gg / 16f, t[i + 1], 1e-5f); assertEquals(b / 16f, t[i + 2], 1e-5f)
        }
        // straight curves and zero HSL are still neutral
        assertTrue(V148Grade.Params(hsl = List(24) { 0f }, curves = mapOf("m" to listOf(0f, 0f, 0.5f, 0.5f, 1f, 1f))).neutral)
        val m = V148Grade.fitMatrix(t, 17)
        val id = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
        for (i in 0 until 20) assertEquals("matrix[$i]", id[i], m[i], 1e-3f)
    }

    @Test fun exposureAndContrastMonotonic() {
        for (v in grid) {
            var last = -1f
            for (e in listOf(-1f, -0.5f, 0f, 0.5f, 1f)) {
                val o = g(V148Grade.Params(exp = e), v, v, v)[1]
                assertTrue("exposure $e at $v", o >= last - 1e-5f); last = o
            }
        }
        // input order kept for any exposure / contrast (no tone reversal)
        for (p in listOf(V148Grade.Params(exp = 0.8f), V148Grade.Params(exp = -0.8f), V148Grade.Params(con = 1f), V148Grade.Params(con = -1f), V148Grade.Params(hi = -1f, sh = 1f))) {
            var last = -1f
            for (k in 0..64) { val o = g(p, k / 64f, k / 64f, k / 64f)[0]; assertTrue("$p at $k", o >= last - 1e-4f); last = o }
        }
        // contrast: darks darker, lights lighter; exposure +: highlights roll off, never a hard clip below white
        assertTrue(g(V148Grade.Params(con = 0.6f), 0.2f, 0.2f, 0.2f)[0] < 0.2f)
        assertTrue(g(V148Grade.Params(con = 0.6f), 0.8f, 0.8f, 0.8f)[0] > 0.8f)
        val a = g(V148Grade.Params(exp = 1f), 0.85f, 0.85f, 0.85f)[0]; val b = g(V148Grade.Params(exp = 1f), 0.95f, 0.95f, 0.95f)[0]
        assertTrue("shoulder keeps separation ($a < $b)", b > a + 0.005f && b <= 1f)
        assertEquals(1f, g(V148Grade.Params(exp = 1f), 1f, 1f, 1f)[0], 1e-4f)            // white stays white
    }

    @Test fun temperatureTintHighlightsShadows() {
        val warm = g(V148Grade.Params(temp = 0.6f), 0.5f, 0.5f, 0.5f); val cool = g(V148Grade.Params(temp = -0.6f), 0.5f, 0.5f, 0.5f)
        assertTrue(warm[0] > warm[2] && cool[2] > cool[0])
        val mag = g(V148Grade.Params(tint = 0.6f), 0.5f, 0.5f, 0.5f); assertTrue(mag[1] < mag[0])
        assertTrue(g(V148Grade.Params(hi = -0.8f), 0.9f, 0.9f, 0.9f)[0] < 0.9f)
        assertEquals(0.1f, g(V148Grade.Params(hi = -0.8f), 0.1f, 0.1f, 0.1f)[0], 0.01f)       // highlights leave the shadows
        assertTrue(g(V148Grade.Params(sh = 0.8f), 0.15f, 0.15f, 0.15f)[0] > 0.17f)
        assertEquals(0.9f, g(V148Grade.Params(sh = 0.8f), 0.9f, 0.9f, 0.9f)[0], 0.01f)        // shadows leave the highlights
        // saturation: + more colour, - toward grey, greys untouched
        val s = g(V148Grade.Params(sat = 0.5f), 0.3f, 0.5f, 0.8f); assertTrue(s[2] - s[0] > 0.5f)
        val d = g(V148Grade.Params(sat = -1f), 0.3f, 0.5f, 0.8f); assertEquals(d[0], d[2], 0.01f)
        val grey = g(V148Grade.Params(sat = 0.8f), 0.4f, 0.4f, 0.4f); assertEquals(0.4f, grey[0], 1e-4f); assertEquals(0.4f, grey[2], 1e-4f)
    }

    @Test fun hslOnlyTouchesItsBand() {
        val hsv = FloatArray(3)
        fun hue(c: FloatArray) = hsv.also { V148Grade.toHsv(c[0], c[1], c[2], it) }[0]
        val green = floatArrayOf(0.2f, 0.7f, 0.25f); val skin = floatArrayOf(0.78f, 0.55f, 0.42f); val blue = floatArrayOf(0.15f, 0.3f, 0.8f); val grey = floatArrayOf(0.5f, 0.5f, 0.5f)
        val h = MutableList(24) { 0f }; h[3 * 3] = 1f; h[3 * 3 + 1] = -1f; h[3 * 3 + 2] = 0.5f           // Green: hue +, sat -, lum +
        val p = V148Grade.Params(hsl = h)
        val gOut = g(p, green[0], green[1], green[2])
        assertTrue("green moved", abs(hue(gOut) - hue(green)) > 5f || abs(gOut[1] - green[1]) > 0.02f)
        for (c in listOf(skin, blue, grey)) { val o = g(p, c[0], c[1], c[2]); for (k in 0..2) assertEquals("untouched $k of ${c.toList()}", c[k], o[k], 0.004f) }
        // Orange (skin) band: saturation down only changes skin, not blue
        val h2 = MutableList(24) { 0f }; h2[1 * 3 + 1] = -0.6f
        val sk = g(V148Grade.Params(hsl = h2), skin[0], skin[1], skin[2]); assertTrue(sk[0] - sk[2] < skin[0] - skin[2])
        val bl = g(V148Grade.Params(hsl = h2), blue[0], blue[1], blue[2]); for (k in 0..2) assertEquals(blue[k], bl[k], 0.004f)
        // band weights: 1 at centre, 0 at the neighbours, smooth between
        for (k in 0..7) { assertEquals(1f, V148Grade.bandWeight(V148Grade.BAND_HUES[k], k), 1e-5f); assertEquals(0f, V148Grade.bandWeight(V148Grade.BAND_HUES[(k + 1) % 8], k), 1e-5f) }
        assertEquals(0f, V148Grade.bandWeight(345f, 3), 1e-6f)
    }

    @Test fun curvesInterpolate() {
        val t = V148Grade.curveTable(listOf(0f, 0f, 0.25f, 0.15f, 0.75f, 0.85f, 1f, 1f), 1001)
        assertEquals(0.15f, t[250], 2e-3f); assertEquals(0.85f, t[750], 2e-3f); assertEquals(0.5f, t[500], 0.02f)
        for (i in 1 until t.size) assertTrue("monotone at $i", t[i] >= t[i - 1] - 1e-6f)
        assertTrue(t.all { it in 0f..1f })
        // unsorted points, missing end points → (0,0) and (1,1) added
        val u = V148Grade.curveTable(listOf(0.5f, 0.7f), 101); assertEquals(0f, u[0], 1e-6f); assertEquals(0.7f, u[50], 2e-3f); assertEquals(1f, u[100], 1e-6f)
        // straight = identity; per-channel curve only moves that channel
        val r = g(V148Grade.Params(curves = mapOf("r" to listOf(0f, 0f, 0.5f, 0.7f, 1f, 1f))), 0.5f, 0.5f, 0.5f)
        assertEquals(0.7f, r[0], 0.01f); assertEquals(0.5f, r[1], 1e-4f); assertEquals(0.5f, r[2], 1e-4f)
        assertTrue(V148Grade.isIdentityCurve(listOf(0f, 0f, 1f, 1f))); assertFalse(V148Grade.isIdentityCurve(listOf(0f, 0f, 0.5f, 0.6f, 1f, 1f)))
    }

    private fun identityCube(n: Int, title: String = "id", domain: Boolean = false): String = buildString {
        append("# made by test\nTITLE \"").append(title).append("\"\nLUT_3D_SIZE ").append(n).append('\n')
        if (domain) append("DOMAIN_MIN 0 0 0\nDOMAIN_MAX 2 2 2\n")
        val k = if (domain) 2f else 1f
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) append(String.format(Locale.ROOT, "%.6f %.6f %.6f\n", k * r / (n - 1f), k * g / (n - 1f), k * b / (n - 1f)))
    }

    @Test fun cubeParserSizes() {
        for (n in listOf(17, 33, 65)) {
            val c = V148Grade.parseCube(identityCube(n))
            assertEquals(n, c.n); assertEquals("id", c.title)
            val o = FloatArray(3); c.sample(0.31f, 0.62f, 0.93f, o)
            assertEquals(0.31f, o[0], 1e-4f); assertEquals(0.62f, o[1], 1e-4f); assertEquals(0.93f, o[2], 1e-4f)
        }
        val d = V148Grade.parseCube("\uFEFF" + identityCube(5, domain = true).replace("\n", "\r\n"))
        val o = FloatArray(3); d.sample(0.5f, 0.25f, 1f, o); assertEquals(0.5f, o[0], 1e-4f); assertEquals(0.25f, o[1], 1e-4f)
        // red-fastest order: a LUT that swaps red and blue
        val n = 3
        val swap = buildString { append("LUT_3D_SIZE 3\n"); for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) append("${b / 2f} ${g / 2f} ${r / 2f}\n") }
        V148Grade.parseCube(swap).sample(1f, 0f, 0f, o); assertEquals(0f, o[0], 1e-5f); assertEquals(1f, o[2], 1e-5f)
        // round trip
        val rt = V148Grade.parseCube(V148Grade.cubeText(V148Grade.parseCube(identityCube(9, "rt")))); assertEquals(9, rt.n); assertEquals("rt", rt.title)
    }

    @Test fun cubeParserRejectsBadFiles() {
        fun bad(t: String, word: String) = try { V148Grade.parseCube(t); fail("parsed: ${t.take(30)}") } catch (e: V148Grade.CubeError) { assertTrue("${e.message} has $word", e.message!!.contains(word, ignoreCase = true)) }
        bad("LUT_1D_SIZE 1024\n0 0 0\n", "1D")
        bad("hello world\n", "LUT_3D_SIZE")
        bad("", "LUT_3D_SIZE")
        bad("LUT_3D_SIZE 2\n0 0 0\n1 1 1\n", "adhoori")
        bad("LUT_3D_SIZE 2\n" + "0 0 x\n".repeat(8), "number")
        bad("LUT_3D_SIZE 70\n", "70")
        bad("LUT_3D_SIZE 1\n0 0 0\n", "1")
        bad("LUT_3D_SIZE 2\n0 0\n", "kharab")
    }

    @Test fun userLutMixesByStrength() {
        val inv = V148Grade.parseCube(buildString { append("LUT_3D_SIZE 2\n"); for (b in 0..1) for (g in 0..1) for (r in 0..1) append("${1 - r} ${1 - g} ${1 - b}\n") })
        assertEquals(0.8f, g(V148Grade.Params(user = inv, userAmt = 1f), 0.2f, 0.2f, 0.2f)[0], 1e-4f)
        assertEquals(0.5f, g(V148Grade.Params(user = inv, userAmt = 0.5f), 0.2f, 0.2f, 0.2f)[0], 1e-4f)
        assertTrue(V148Grade.Params(user = inv, userAmt = 0f).neutral)
    }

    @Test fun looksAreSafeOnSkin() {
        assertEquals(12, V148Grade.LOOKS.size); assertEquals(12, V148Grade.LOOKS.map { it.id }.toSet().size)
        val hsv = FloatArray(3)
        // his skin under phone light (lit / mid / shadow side)
        val skins = listOf(floatArrayOf(0.86f, 0.66f, 0.54f), floatArrayOf(0.72f, 0.52f, 0.41f), floatArrayOf(0.45f, 0.3f, 0.24f))
        for (l in V148Grade.LOOKS) for (s in skins) {
            val o = g(V148Grade.Params(look = l.id), s[0], s[1], s[2])
            assertFalse("${l.id} changed nothing", V148Grade.Params(look = l.id).neutral)
            assertTrue("${l.id} clipped skin ${o.toList()}", o.all { it < 0.985f })
            if (l.bw) continue
            V148Grade.toHsv(o[0], o[1], o[2], hsv)
            assertTrue("${l.id} skin hue ${hsv[0]} (green/purple face?)", hsv[0] < 50f || hsv[0] > 345f)
        }
        // teal-orange really is teal: a grey-blue wall goes toward cyan
        val wall = g(V148Grade.Params(look = "teal_orange"), 0.35f, 0.4f, 0.5f); V148Grade.toHsv(wall[0], wall[1], wall[2], hsv)
        assertTrue("wall hue ${hsv[0]}", hsv[0] in 170f..215f)
        // look strength 0 = no look
        assertTrue(V148Grade.Params(look = "moody", lookAmt = 0f).neutral)
    }

    private fun img(r: Int, gg: Int, b: Int, spread: Int = 40): IntArray = IntArray(4000) { i ->
        val d = (i % 81) - 40; val k = d * spread / 40
        (0xFF shl 24) or ((r + k).coerceIn(0, 255) shl 16) or ((gg + k).coerceIn(0, 255) shl 8) or (b + k).coerceIn(0, 255)
    }

    @Test fun autoEnhanceReadsTheFrame() {
        val dark = V148Grade.autoFrom(listOf(img(50, 45, 42)))
        assertTrue("dark → brighter (${dark.exp})", dark.exp > 0.2f); assertTrue(dark.denoise > 0.3f)
        val bright = V148Grade.autoFrom(listOf(img(220, 215, 212)))
        assertTrue("bright → darker (${bright.exp})", bright.exp < -0.1f)
        val flat = V148Grade.autoFrom(listOf(img(120, 118, 116, 10))); assertTrue("flat → contrast", flat.con > 0.25f)
        val blueCast = V148Grade.autoFrom(listOf(img(120, 122, 138, 30))); assertTrue("blue cast → warmer (${blueCast.temp})", blueCast.temp > 0.1f)
        val ok = V148Grade.autoFrom(listOf(img(118, 112, 106, 60))); assertTrue(abs(ok.exp) < 0.12f)
        val none = V148Grade.autoFrom(emptyList()); assertTrue(none.sharpen > 0f)
    }

    @Test fun detailSharpensEdgesAndSmoothsNoise() {
        val w = 8; val h = 8
        val edge = IntArray(w * h) { i -> if (i % w < 4) 0xFF404040.toInt() else 0xFFC0C0C0.toInt() }
        val s = V148Grade.detail(edge, w, h, 1f, 0f)
        assertTrue((s[3] and 255) < 0x40); assertTrue((s[4] and 255) > 0xC0)
        val noisy = IntArray(w * h) { i -> val v = 128 + (if ((i * 7919) % 3 == 0) 6 else -3); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val dn = V148Grade.detail(noisy, w, h, 0f, 1f)
        fun spread(a: IntArray) = a.maxOf { it and 255 } - a.minOf { it and 255 }
        assertTrue(spread(dn) < spread(noisy))
        assertTrue(V148Grade.detail(noisy, w, h, 0f, 0f) === noisy)
    }
}
