package com.nishant.jarvis

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.SingleColorLut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** v1.48 🎨 Color: settings JSON (old + new), per-clip lookup, words, export wiring (the effects handed to Media3), ladder, panel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V148EnhanceTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    private fun full() = V148Enhance.Settings(on = true, auto = false, brightness = 0.1f, contrast = 0.2f, saturation = -0.1f, warmth = 0.3f, sharpen = 0.4f, denoise = 0.2f,
        highlights = -0.3f, shadows = 0.25f, tint = 0.05f, hsl = List(24) { if (it == 4) 0.5f else 0f }, curves = mapOf("m" to listOf(0f, 0f, 0.3f, 0.25f, 1f, 1f), "b" to listOf(0f, 0.05f, 1f, 1f)),
        look = "teal_orange", lookAmount = 0.7f, lutPath = "/x/my.cube", lutName = "My LUT", lutAmount = 0.6f, analysed = true,
        clips = mapOf(12_340L to V148Enhance.Settings(on = true, auto = false, look = "moody", brightness = -0.1f)))

    @Test fun jsonRoundTripAndOldJson() {
        val f = full()
        assertEquals(f, V148Enhance.Settings.decode(f.encode()))
        // ProOptions carries it as "enh"
        val o = ProOptions(enhance = f.encode())
        assertEquals(f, V148Enhance.Settings.decode(ProOptionsJson.fromJson(ProOptionsJson.toJson(o)).enhance))
        // v1.48 skeleton JSON (no new keys) and garbage
        val old = V148Enhance.Settings.decode("""{"on":true,"auto":true,"b":0.06,"c":0.12,"s":0.12,"w":0.08,"sh":0.35,"dn":0.25,"stab":false}""")
        assertTrue(old.on); assertEquals(0.12f, old.contrast, 1e-6f); assertEquals(0f, old.highlights, 0f); assertNull(old.look); assertTrue(old.clips.isEmpty()); assertEquals(1f, old.lookAmount, 0f)
        assertFalse(V148Enhance.Settings.decode(null).on); assertFalse(V148Enhance.Settings.decode("").on); assertFalse(V148Enhance.Settings.decode("{oops").on)
        // old ProOptions JSON without "enh" → null → off
        assertNull(ProOptions().enhance)
        assertFalse(V148Enhance.Settings.decode(ProOptions().enhance).on)
        assertTrue(V148Enhance.AUTO.on && V148Enhance.AUTO.hasDetail)
    }

    @Test fun perClipLookup() {
        val f = full()
        assertEquals("moody", f.forSpan(12_000, 15_000).look)        // clip starting inside the span
        assertEquals("moody", f.forSpan(12_340, 13_000).look)
        assertEquals("teal_orange", f.forSpan(0, 12_000).look)       // other clips keep the whole-video look
        assertEquals("teal_orange", f.forSpan(15_000, 20_000).look)
        assertTrue(f.forSpan(12_000, 15_000).clips.isEmpty())
        val g = f.withClip(5_000, V148Enhance.Settings(on = true, look = "bw")).withClip(12_340, null)
        assertEquals(setOf(5_000L), g.clips.keys); assertEquals("bw", g.forSpan(4_000, 6_000).look)
    }

    @Test fun words() {
        assertEquals("Color off", V148Enhance.label(V148Enhance.Settings()))
        assertEquals("Teal-Orange + auto enhance", V148Enhance.label(V148Enhance.AUTO.copy(look = "teal_orange")))
        assertTrue(V148Enhance.label(full()), V148Enhance.label(full()).startsWith("Teal-Orange 70%"))
        assertTrue(V148Enhance.label(full()).contains("LUT My LUT")); assertTrue(V148Enhance.label(full()).contains("1 clip"))
        val st = ExportStage.ladder(1080)
        assertEquals(", color: Teal-Orange + auto enhance", V148Enhance.resultSuffix(V148Enhance.AUTO.copy(look = "teal_orange"), st[0]))
        assertEquals("", V148Enhance.resultSuffix(null, st[0]))
        assertTrue(V148Enhance.resultSuffix(V148Enhance.AUTO, st.first { !it.grade }).contains("off"))
    }

    private fun prepared(o: ProOptions, rgb: FloatArray = floatArrayOf(1f, 1f, 1f), frames: List<Bitmap> = emptyList()): ProEngine.Prepared {
        val edl = ProBuilder.build(listOf(Span(1_000, 6_000), Span(12_000, 16_000)), 20_000, null, null, o, null)
        return ProEngine.Prepared(edl, null, 0f, rgb, File(app.cacheDir, "b"), null, null, emptyList()).also { it.enhance = V148Enhance.resolve(o.enhance, frames) }
    }

    @Test fun exportWiringOffIsV147() {
        val ladder = ExportStage.ladder(1080)
        // colour off, grade none, neutral balance → nothing (as v1.47)
        val p0 = prepared(ProOptions(grade = "none"))
        assertNull(p0.enhance)
        assertTrue(ProEngine.colourFx(app, p0, ladder[0], null).isEmpty())
        assertTrue(ProEngine.colourFx(app, p0, ladder[0], Span(1_000, 6_000)).isEmpty())
        // v1.47 grade + white balance: exactly RgbAdjustment + Grade LUT, nothing per clip, ladder unchanged
        val p1 = prepared(ProOptions(grade = "cine"), floatArrayOf(1.05f, 1f, 0.95f))
        val fx = ProEngine.colourFx(app, p1, ladder[0], null)
        assertEquals(2, fx.size); assertTrue(fx[0] is RgbAdjustment); assertTrue(fx[1] is SingleColorLut)
        assertTrue(ProEngine.colourFx(app, p1, ladder[0], Span(1_000, 6_000)).isEmpty())
        assertEquals(ladder, V148Enhance.ladder(ladder, p1.enhance))
        // the skeleton default (Studio passes Settings() = off) is still off
        assertNull(prepared(ProOptions(grade = "none", enhance = V148Enhance.Settings().encode())).enhance)
    }

    @Test fun exportWiringOn() {
        val base = ExportStage.ladder(1080)
        val s = V148Enhance.Settings(on = true, auto = false, look = "teal_orange", contrast = 0.1f, sharpen = 0.4f, denoise = 0.2f)
        val p = prepared(ProOptions(grade = "cine", enhance = s.encode()), floatArrayOf(1.05f, 1f, 0.95f))
        assertNotNull(p.enhance)
        val ladder = V148Enhance.ladder(base, p.enhance)
        assertEquals(base.size + base.count { it.grade }, ladder.size)
        val extra = ladder.first { it.id.endsWith(V148Enhance.COLOR_ONLY) }
        assertTrue(extra.grade); assertFalse(V148Enhance.detailOn(extra))
        assertEquals(ladder[0].copy(id = extra.id), extra); assertEquals(1, ladder.indexOf(extra))   // same stage, right after it
        // the real v1.46 ladder: 1080 pro, 1080 colour-only, then 1080 nograde …
        val ae = V148Enhance.ladder(V146AE.ladder(1080, 1080), p.enhance).map { it.id }
        assertTrue(ae.toString(), ae.indexOf(ae[0] + V148Enhance.COLOR_ONLY) == 1)
        assertTrue(ae.toString(), ae.none { it.contains("nograde") && it.endsWith(V148Enhance.COLOR_ONLY) })
        val fx = ProEngine.colourFx(app, p, ladder[0], null)
        assertEquals(4, fx.size)
        assertTrue(fx[0] is RgbAdjustment); assertTrue(fx[1] is SingleColorLut); assertTrue(fx[2] is SingleColorLut); assertTrue(fx[3] is V148Enhance.DetailEffect)
        assertEquals(0.4f, (fx[3] as V148Enhance.DetailEffect).sharpen, 1e-6f)
        val fxColor = ProEngine.colourFx(app, p, extra, null)
        assertEquals(3, fxColor.size); assertTrue(fxColor.none { it is V148Enhance.DetailEffect })       // colour kept, only the shader dropped
        assertTrue(ProEngine.colourFx(app, p, ladder.first { !it.grade }, null).isEmpty())
        assertTrue(V148Enhance.missing(p.enhance, extra).contains("sharpen/denoise"))
        assertTrue(V148Enhance.resultSuffix(p.enhance, extra).contains("sharpen/denoise off"))
        // auto on with frames → measured at prepare
        val frame = BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("v146f/raw30.jpg"))
        val pa = prepared(ProOptions(grade = "none", enhance = V148Enhance.AUTO.encode()), frames = listOf(frame))
        assertTrue(pa.enhance!!.analysed)
        assertTrue(ProEngine.colourFx(app, pa, ladder[0], null).any { it is SingleColorLut })
    }

    @Test fun exportWiringPerClip() {
        val s = V148Enhance.Settings(on = true, auto = false, look = "teal_orange").withClip(12_000, V148Enhance.Settings(on = true, auto = false, look = "bw", sharpen = 0.5f))
        val p = prepared(ProOptions(grade = "cine", enhance = s.encode()), floatArrayOf(1.05f, 1f, 0.95f))
        val st = V148Enhance.ladder(ExportStage.ladder(1080), p.enhance)[0]
        assertTrue("composition carries no colour when clips differ", ProEngine.colourFx(app, p, st, null).isEmpty())
        val a = ProEngine.colourFx(app, p, st, Span(1_000, 6_000)); val b = ProEngine.colourFx(app, p, st, Span(12_000, 16_000))
        assertEquals(3, a.size); assertEquals(4, b.size)                                       // bw clip also has its sharpen
        assertTrue(a[0] is RgbAdjustment && a[1] is SingleColorLut && a[2] is SingleColorLut)
        assertTrue(b[3] is V148Enhance.DetailEffect)
        // the two clips really get different LUTs
        val ta = V148Enhance.table(p.enhance!!.forSpan(1_000, 6_000), 9); val tb = V148Enhance.table(p.enhance!!.forSpan(12_000, 16_000), 9)
        assertTrue(ta.indices.any { kotlin.math.abs(ta[it] - tb[it]) > 0.05f })
    }

    @Test fun bitmapAndMatrixFollowTheLut() {
        val frame = BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("v146f/raw30.jpg"))
        assertTrue(V148Enhance.applyBitmap(frame, V148Enhance.Settings()) === frame)
        val s = V148Enhance.Settings(on = true, auto = false, warmth = 0.6f)
        val out = V148Enhance.applyBitmap(frame, s)
        val x = frame.width / 2; val y = frame.height / 2
        val a = frame.getPixel(x, y); val b = out.getPixel(x, y)
        assertTrue(((b shr 16) and 255) - (b and 255) > ((a shr 16) and 255) - (a and 255))
        val m = V148Enhance.colorMatrix(s); assertTrue("warm matrix: red gain ${m[0]} > blue ${m[12]}", m[0] + m[4] / 255f > m[12] + m[14] / 255f)
        assertEquals(1f, V148Enhance.colorMatrix(V148Enhance.Settings())[0], 0f)
    }

    @Test fun lutImport() {
        val dir = File(app.cacheDir, "in").apply { mkdirs() }
        val good = File(dir, "Kodak 2383.cube").apply { writeText("TITLE \"Kodak\"\nLUT_3D_SIZE 2\n" + (0 until 8).joinToString("\n") { i -> "${i and 1} ${(i shr 1) and 1} ${(i shr 2) and 1}" }) }
        val (path, name) = V148Enhance.importLut(app, android.net.Uri.fromFile(good))
        assertEquals("Kodak", name); assertTrue(File(path).exists())
        assertNotNull(V148Enhance.loadCube(path))
        val s = V148Enhance.Settings(on = true, auto = false, lutPath = path, lutName = name, lutAmount = 1f)
        assertTrue(s.hasColour)
        val t = V148Enhance.table(s, 5); assertEquals(0.5f, t[((2 * 5 + 2) * 5 + 2) * 3], 1e-3f)     // identity cube → same colours
        val bad = File(dir, "bad.cube").apply { writeText("LUT_1D_SIZE 4\n") }
        try { V148Enhance.importLut(app, android.net.Uri.fromFile(bad)); org.junit.Assert.fail() } catch (e: V148Grade.CubeError) { assertTrue(e.message!!.contains("1D")) }
        // a LUT file that vanished later = no LUT (export never crashes)
        assertNull(V148Enhance.loadCube("/nope/x.cube"))
    }

    @Test fun panelOpensEditsAndReturnsSettings() {
        V148ColorUi.syncForTests = true
        try {
            val act = Robolectric.buildActivity(Activity::class.java).setup().get()
            val frame = BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("v146f/raw30.jpg"))
            var got: V148Enhance.Settings? = null
            V148ColorUi.open(act, V148Enhance.Settings(), frame, 12_000L) { got = it }
            val d = ShadowDialog.getLatestDialog(); assertTrue(d.isShowing)
            val p = V148ColorUi.lastPanel!!
            p.autoEnhance(); assertTrue(p.cur.analysed && p.cur.on)
            for (t in V148ColorUi.Tab.values()) p.selectTab(t)                    // every tab builds
            d.dismiss(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertNotNull(got); assertTrue(got!!.on && got!!.analysed)
            // "Sirf ye clip": whole video stays neutral, the clip gets the look
            V148ColorUi.open(act, V148Enhance.Settings(), frame, 12_000L) { got = it }
            val p2 = V148ColorUi.lastPanel!!
            assertNotNull(p2.root.findViewWithTag<android.view.View>("look:none"))       // looks row exists
            p2.setClipScope(true)
            p2.cur = p2.cur.copy(on = true, auto = false, look = "moody")
            ShadowDialog.getLatestDialog().dismiss(); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(got!!.on); assertNull(got!!.look); assertEquals("moody", got!!.clips[12_000L]?.look)
            assertFalse(V148Enhance.perClip(V148Enhance.Settings(on = true)))
            assertTrue(V148Enhance.perClip(got))
        } finally { V148ColorUi.syncForTests = false }
    }
}
