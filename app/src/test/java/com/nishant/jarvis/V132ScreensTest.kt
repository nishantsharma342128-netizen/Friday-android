package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import java.io.FileOutputStream

/** v1.32 renders: Creator Reel style picker + options, painted reel frames on his take, and the overlay-vs-face rule on every frame. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V132ScreensTest {
    private val outDir = File("/home/user/tab/files/jarvis_v1.32_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens") }

    private fun shot(a: android.app.Activity, name: String, h: Int = 1600) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 720, h)
        val b = Bitmap.createBitmap(720, h, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF0A343F.toInt())
        v.draw(Canvas(b))
        save(b, name)
    }
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, "$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> {
        if (v is TextView) out.add(v.text.toString())
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }
    private fun setJob(a: AutoEditActivity, j: AutoEditJob) { val f = AutoEditActivity::class.java.getDeclaredField("job"); f.isAccessible = true; f.set(a, j) }
    private fun call(a: AutoEditActivity, name: String) { val m = AutoEditActivity::class.java.getDeclaredMethod(name); m.isAccessible = true; m.invoke(a) }

    private fun plan() = ProAi.parse(javaClass.getResourceAsStream("/v132/nishant_oct30_plan.json")!!.readBytes().toString(Charsets.UTF_8))
    private val face = NBox(0.32f, 0.333f, 0.73f, 0.562f)
    private fun edl(o: ProOptions): ProEdl {
        val p = plan()
        val sp = ArrayList<Span>(); for (w in p.base.words) { if (sp.isNotEmpty() && w.s - sp.last().e < 120) sp[sp.size - 1] = Span(sp.last().s, w.e) else sp.add(Span(w.s, w.e)) }
        return Studio.apply(ProBuilder.build(sp, 69_500, p, face, o), StudioEdits.decode(o.studio))
    }
    private fun fonts(): ProFonts {
        val d = File("src/main/assets/fonts"); fun tf(n: String) = Typeface.createFromFile(File(d, n))
        return ProFonts(tf("Anton-Regular.ttf"), tf("Poppins-Black.ttf"), tf("Bangers-Regular.ttf"), tf("Poppins-SemiBoldItalic.ttf"), tf("MontserratAlternates-ExtraBold.ttf"), tf("Montserrat-ExtraBold.ttf"))
    }
    /** a stand-in "screen recording" frame for his clip slots */
    private fun clipFrame(): Bitmap = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); c.drawColor(0xFFF4F1EA.toInt()); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF0A343F.toInt(); c.drawRect(0f, 0f, 540f, 140f, p); p.color = 0xFFFA963D.toInt(); c.drawRoundRect(40f, 700f, 500f, 790f, 30f, 30f, p)
        p.color = Color.WHITE; p.textSize = 54f; p.isFakeBoldText = true; c.drawText("BolCut", 40f, 95f, p)
        p.color = 0xFF0A343F.toInt(); p.textSize = 40f; c.drawText("Raw video daalo,", 40f, 300f, p); c.drawText("bas bolo.", 40f, 360f, p)
    }

    @Test fun stylePickerDefaultsToCreatorReel() {
        Prefs.onboarded = true
        // he had the old Focused Trader default saved: it moves onto Creator Reel once
        Prefs.reelMigrated = false
        Prefs.proDefaults = ProOptionsJson.toJson(FocusedTrader.options(ProOptions())).toString()
        assertEquals(CreatorReel.ID, AutoEditActivity.defaultPro().scenes)
        assertTrue(Prefs.reelMigrated)
        // after that, a style he picks himself is respected
        Prefs.proDefaults = ProOptionsJson.toJson(FocusedTrader.options(ProOptions())).toString()
        assertEquals(FocusedTrader.ID, AutoEditActivity.defaultPro().scenes)
        Prefs.proDefaults = ""
        assertEquals(CreatorReel.ID, AutoEditActivity.defaultPro().scenes)
        assertTrue(AutoEditActivity.defaultPro().myClips.isEmpty())

        val dir = File("build/tmp/v132shot").apply { mkdirs() }
        val src = File(dir, "source.mp4").apply { writeBytes(ByteArray(10)) }
        val j = AutoEditJob(src.absolutePath, pro = CreatorReel.options())
        j.durationMs = 69_500
        val a = Robolectric.buildActivity(AutoEditActivity::class.java).setup().get()
        setJob(a, j)
        call(a, "showStep2")
        val t1 = texts(a.window.decorView)
        shot(a, "v132_style_picker")
        // v1.64.1: the old quick-edit tiles left step 2 (his ask); Smart Edit is the one editor, Cartoon Short stays for faceless
        assertTrue("smart card: $t1", t1.any { it.contains("Smart Edit (pro)") })
        assertTrue("cartoon tile: $t1", t1.any { it.contains("Cartoon Short") })
        assertTrue(t1.none { it.contains("Creator Reel") || it.contains(FocusedTrader.NAME) })
        call(a, "showAdvanced")
        val t2 = texts(a.window.decorView)
        shot(a, "v132_options_myclips", 2600)
        assertTrue("clips row: $t2", t2.any { it.contains("Meri clips") })
    }

    @Test fun paintedReelFramesOnHisTake() {
        val o = CreatorReel.options().copy(myClips = listOf("/clip0.mp4"))
        val e = edl(o)
        val bg = File("/home/user/tab/work/v132proof/frames2").takeIf { it.exists() }
        val clip = clipFrame()
        val painter = ProPainter(e, fonts(), null, null) { _, _ -> clip }
        val cam = e.camera()
        val pick = linkedMapOf("v132_frame_hook" to 300L, "v132_frame_caption" to e.pages[6].words.last().s + 40, "v132_frame_sticker" to (e.stickers.firstOrNull()?.t?.plus(400) ?: 9000L),
            "v132_frame_myclip" to e.broll.first().t + 900, "v132_frame_punch" to e.punches[3] + 500)
        for ((name, t) in pick) {
            val out = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            // his frame (desktop stand-in for the decoder) through the app's camera framing
            val src = e.map.toSrc(t)
            val still = bg?.let { BitmapFactory.decodeFile(File(it, "f%04d.jpg".format((src / 500 + 1).toInt())).path) }
            if (still != null) {
                val k = cam.at(t)
                val m = android.graphics.Matrix(); m.setScale(1080f * k.scale / still.width, 1920f * k.scale / still.height); m.postTranslate(-k.left * 1080f * k.scale, -k.top * 1920f * k.scale)
                c.drawBitmap(still, m, Paint(Paint.FILTER_BITMAP_FLAG))
            } else c.drawColor(0xFF444444.toInt())
            val ov = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
            painter.draw(Canvas(ov), t)
            c.drawBitmap(ov, 0f, 0f, null)
            save(Bitmap.createScaledBitmap(out, 540, 960, true), name)
        }
    }

    /** His Oct 30 note on the server promo ("elements face ke uper overlap kar rahe"): no overlay pixel inside the padded face box, ever. */
    @Test fun noOverlayEverTouchesTheFace() {
        for (o in listOf(CreatorReel.options(), CreatorReel.options().copy(myClips = listOf("/a.mp4", "/b.mp4")))) {
            val e = edl(o)
            val painter = ProPainter(e, fonts(), null, null) { _, _ -> null }
            val cam = e.camera()
            val bmp = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888)
            var checked = 0
            var t = 0L
            while (t < e.mainMs) {
                val inClip = e.broll.any { it.mode != AutoBroll.MODE && t >= it.t - 20 && t < it.t + it.dur + 20 }   // full-screen cutaway of HIS clip: his face is not on screen (v1.51 painted cards ARE checked)
                if (t >= 140 && !inClip) {
                    painter.draw(Canvas(bmp), t)
                    val f = CreatorReel.safeFace(cam.faceOut(t)!!)
                    val x0 = (f.l * 1080).toInt().coerceIn(0, 1079); val x1 = (f.r * 1080).toInt().coerceIn(0, 1079)
                    val y0 = (f.t * 1920).toInt().coerceIn(0, 1919); val y1 = (f.b * 1920).toInt().coerceIn(0, 1919)
                    var hits = 0
                    var y = y0; while (y <= y1) { var x = x0; while (x <= x1) { if (Color.alpha(bmp.getPixel(x, y)) > 10) hits++; x += 6 }; y += 6 }
                    assertEquals("overlay on the face at t=$t (face $f)", 0, hits)
                    checked++
                }
                t += 100
            }
            assertTrue(checked > 300)
        }
    }

    // ------------------------------------------------------------------ Cartoon Short (faceless)
    private fun presenterBmp(): Bitmap = BitmapFactory.decodeFile("src/main/assets/presenter/nishant_cartoon.jpg")
    private fun cartoonEdl(o: ProOptions = CartoonShort.options()): ProEdl {
        val p = plan()
        val sp = ArrayList<Span>(); for (w in p.base.words) { if (sp.isNotEmpty() && w.s - sp.last().e < 120) sp[sp.size - 1] = Span(sp.last().s, w.e) else sp.add(Span(w.s, w.e)) }
        val db = FloatArray(69_500 / 20) { k -> if (p.base.words.any { w -> k * 20L in w.s..w.e }) -14f - (k % 5) * 6f else -60f }
        return Studio.apply(ProBuilder.build(sp, 69_500, p, face, o, db), StudioEdits.decode(o.studio))
    }

    /** His real picture never shows (every pixel of every frame is painted opaque) and captions never cover the presenter's face. */
    @Test fun cartoonNeverShowsHisFaceAndCaptionsMissThePresenter() {
        val e = cartoonEdl(CartoonShort.options().copy(myClips = listOf("/clip.mp4")))
        val clip = clipFrame()
        val withCaps = ProPainter(e, fonts(), null, null) { _, _ -> clip }.also { it.presenter = presenterBmp() }
        val noCaps = ProPainter(e.copy(pages = emptyList()), fonts(), null, null) { _, _ -> clip }.also { it.presenter = presenterBmp() }
        val a = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888)
        val b = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888)
        val f = CreatorReel.safeFace(CartoonShort.faceOut(CartoonShort.CLOSE * 1.06f))
        var checked = 0
        var t = 0L
        while (t < e.mainMs) {
            withCaps.draw(Canvas(a), t)
            var y = 0; while (y < 1920) { var x = 0; while (x < 1080) { assertEquals("see-through pixel at t=$t ($x,$y)", 255, Color.alpha(a.getPixel(x, y))); x += 27 }; y += 24 }
            if (e.brollAt(t) == null) {
                noCaps.draw(Canvas(b), t)
                var diff = 0
                var yy = (f.t * 1920).toInt().coerceAtLeast(0); while (yy < (f.b * 1920).toInt()) { var x = (f.l * 1080).toInt().coerceAtLeast(0); while (x < (f.r * 1080).toInt().coerceAtMost(1079)) { if (a.getPixel(x, yy) != b.getPixel(x, yy)) diff++; x += 6 }; yy += 6 }
                assertEquals("caption pixels on the presenter's face at t=$t", 0, diff)
            }
            checked++; t += 250
        }
        assertTrue(checked > 150)
    }

    @Test fun presenterMouthMovesWithHisVoice() {
        val e0 = cartoonEdl().let { it.copy(pages = emptyList(), broll = emptyList()) }
        val n = e0.voiceDb!!.size
        val quiet = ProPainter(e0.copy(voiceDb = FloatArray(n) { -60f }), fonts(), null, null) { _, _ -> null }.also { it.presenter = presenterBmp() }
        val loud = ProPainter(e0.copy(voiceDb = FloatArray(n) { -12f }), fonts(), null, null) { _, _ -> null }.also { it.presenter = presenterBmp() }
        val q = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888); val l = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        val t = 6000L
        quiet.draw(Canvas(q), t); loud.draw(Canvas(l), t)
        save(Bitmap.createScaledBitmap(l, 540, 960, true), "v132_frame_cartoon_talking")
        save(Bitmap.createScaledBitmap(q, 540, 960, true), "v132_frame_cartoon_quiet")
        fun diff(y0f: Float, y1f: Float): Float {
            val fo = CartoonShort.faceOut(); var d = 0; var n2 = 0
            var y = ((fo.t + (fo.b - fo.t) * y0f) * 1920).toInt(); while (y < ((fo.t + (fo.b - fo.t) * y1f) * 1920).toInt()) {
                var x = ((fo.l + fo.r) / 2 * 1080 - 120).toInt(); while (x < ((fo.l + fo.r) / 2 * 1080 + 120).toInt()) {
                    val a = q.getPixel(x, y); val b = l.getPixel(x, y)
                    d += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)); n2++; x += 3 }; y += 3 }
            return d / n2.toFloat()
        }
        val jaw = diff(0.72f, 0.98f)
        assertTrue("talking frame differs from the quiet one: $jaw", jaw > 8f)
        // the mesh only moves the lower lip / chin, never the eyes or the neck
        assertEquals(0f, CartoonShort.jaw(CartoonShort.MOUTH_X, 0.30f), 0f)
        assertEquals(0f, CartoonShort.jaw(CartoonShort.MOUTH_X, 0.85f), 0f)
        assertTrue(CartoonShort.jaw(CartoonShort.MOUTH_X, CartoonShort.MOUTH_Y + 0.06f) > 0.8f)
        assertEquals(0f, CartoonShort.jaw(0.15f, CartoonShort.MOUTH_Y + 0.06f), 0f)
    }
}
