package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.48 FRIDAY Edit Studio screens (real Robolectric renders of StudioActivity with his raw30 frame + the auto-edit project) → /tmp/v148/studio_screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class V148StudioScreensTest {
    private fun fx(n: String) = (javaClass.classLoader!!.getResourceAsStream("v146f/$n") ?: File("src/test/resources/v146f/$n").inputStream()).readBytes()
    private val out = File(System.getenv("V148_SCREENS") ?: "/tmp/v148/studio_screens")
    private fun shot(a: android.app.Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 2400)
        val b = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); out.mkdirs(); FileOutputStream(File(out, "$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun project(o: ProOptions): ProEdl {
        val ws = V146FEdit.wordsOf(String(fx("face_words.json"))).map { Word(it.w, (it.s * 1000).toLong(), (it.e * 1000).toLong()) }
        val sp = ArrayList<Span>(); for (w in ws) { val l = sp.lastOrNull(); if (l != null && w.s - l.e < 300) sp[sp.size - 1] = Span(l.s, w.e) else sp.add(Span(w.s, w.e)) }
        return V148Project.edl(sp, ws.last().e + 1200, ProPlan(AiPlan(words = ws, hook = "PHONE SE APP?!")), NBox(0.42f, 0.37f, 0.74f, 0.66f), o, null, null, null)
    }

    @Test fun editStudioScreens() {
        Prefs.onboarded = true; Prefs.introSeen = true
        val raw = BitmapFactory.decodeByteArray(fx("raw30.jpg"), 0, fx("raw30.jpg").size)
        val still = Bitmap.createScaledBitmap(raw, 540, 960, true)
        val th = Bitmap.createScaledBitmap(raw, 54, 96, true)
        val thumbs = { _: Long -> th }
        val o = ProOptions(broll = false)
        val e = project(o)
        val m = TimelineModel(e)
        val st = e.stickers.first()
        val capI = e.pages.indices.first { e.pages[it].s > 3000 }
        val stI = m.over.indexOfFirst { it.key == Studio.stickerKey(e.map, st) }
        val clipI = minOf(1, m.clips.size - 1)
        fun open(sel: TSel?, at: Long, cat: String): StudioActivity {
            val a = Robolectric.buildActivity(StudioActivity::class.java).setup().get()
            a.demo(e, still, null, thumbs, sel, at); if (sel == null) a.demoSheet(cat) else a.demoSheet(cat).also { a.demo(e, still, null, thumbs, sel, at) }
            return a
        }
        val shots = listOf(
            Triple("v148_studio_main", null as TSel?, 4200L) to "edit",
            Triple("v148_studio_text_caption", TSel(TimelineModel.CAPS, capI), e.pages[capI].s + 200) to "text",
            Triple("v148_studio_sticker_sheet", null, st.t + 300) to "sticker",
            Triple("v148_studio_sticker_selected", TSel(TimelineModel.OVER, stI), st.t + 300) to "sticker",
            Triple("v148_studio_audio", null, 6000L) to "audio",
            Triple("v148_studio_codecard_selected", m.over.indexOfFirst { it.key.startsWith("v2l:") }.takeIf { it >= 0 }?.let { TSel(TimelineModel.OVER, it) },
                e.layers.firstOrNull { V148Project.isV2Layer(it) }?.let { it.t + 300 } ?: 9000L) to "sticker",
            Triple("v148_studio_edit_clip", TSel(TimelineModel.VIDEO, clipI), m.clips[clipI].s + 300) to "edit",
            Triple("v148_studio_export", null, 6000L) to "export",
        )
        for ((t, cat) in shots) { val a = open(t.second, t.third, cat); shot(a, t.first)
            if (t.second == null) assertTrue("${t.first}: 3-6+ chips", a.demoChips.size in 3..7) }
        // 🎨 Color with Auto enhance on (preview shows the same colour matrix the export uses) + before
        val ec = project(o.copy(enhance = V148Enhance.AUTO.encode()))
        val c = Robolectric.buildActivity(StudioActivity::class.java).setup().get()
        c.demo(ec, still, null, thumbs, null, 4200); c.demoSheet("color"); shot(c, "v148_studio_color_after")
        c.demoBefore(true); shot(c, "v148_studio_color_before")
        // export result card
        val r = Robolectric.buildActivity(StudioActivity::class.java).setup().get()
        r.demo(e, still, null, thumbs, null, 4200); r.demoSheet("export"); r.showResult(null, "1080p, overlays: ${e.stickers.size + e.layers.size}, zooms: ${e.punches.size}, captions: ${e.pages.size}")
        shot(r, "v148_studio_export_result")
        assertTrue(File(out, "v148_studio_main.png").length() > 50_000)
    }
}
