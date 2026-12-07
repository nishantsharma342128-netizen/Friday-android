package com.nishant.jarvis

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.48 🎨 Color renders → /tmp/v148/color_screens: his real frame before/after (auto + looks) and the Color panel tabs. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V148ColorScreensTest {
    private val outDir = File("/tmp/v148/color_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens148color") }
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private val frame: Bitmap get() = BitmapFactory.decodeStream(javaClass.classLoader!!.getResourceAsStream("v146f/raw30.jpg"))

    private fun sheet(tiles: List<Pair<String, Bitmap>>, cols: Int, name: String) {
        val tw = tiles[0].second.width; val th = tiles[0].second.height; val lab = 44
        val rows = (tiles.size + cols - 1) / cols
        val out = Bitmap.createBitmap(cols * tw + (cols + 1) * 8, rows * (th + lab) + (rows + 1) * 8, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(UiKit.BG)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f; isFakeBoldText = true }
        tiles.forEachIndexed { i, (t, b) ->
            val x = 8 + (i % cols) * (tw + 8); val y = 8 + (i / cols) * (th + lab + 8)
            c.drawText(t, x + 6f, y + 32f, p); c.drawBitmap(b, null, Rect(x, y + lab, x + tw, y + lab + th), null)
        }
        save(out, name)
    }

    @Test fun beforeAfterOnHisFrame() {
        val f = frame
        val auto = V148Enhance.autoFromBitmaps(V148Enhance.Settings(), listOf(f))
        val tiles = listOf("Original" to f, "✨ Auto enhance" to V148Enhance.applyBitmap(f, auto)) +
            listOf("teal_orange", "cinematic", "moody", "yt_clean").map { id -> V148Enhance.lookName(id)!! to V148Enhance.applyBitmap(f, V148Enhance.Settings(on = true, auto = false, look = id)) }
        sheet(tiles, 3, "color01_before_after.png")
        val all = listOf("Original" to f) + V148Grade.LOOKS.map { l -> l.name to V148Enhance.applyBitmap(f, V148Enhance.Settings(on = true, auto = false, look = l.id)) }
        sheet(all.map { (n, b) -> n to Bitmap.createScaledBitmap(b, 240, 427, true) }, 7, "color02_all_looks.png")
        // auto + look together, and a manual grade
        val combo = V148Enhance.applyBitmap(f, auto.copy(look = "teal_orange", lookAmount = 0.8f))
        val manual = V148Enhance.applyBitmap(f, V148Enhance.Settings(on = true, auto = false, brightness = 0.15f, contrast = 0.25f, highlights = -0.4f, shadows = 0.3f, saturation = 0.15f, warmth = 0.15f,
            curves = mapOf("m" to listOf(0f, 0.03f, 0.25f, 0.2f, 0.75f, 0.8f, 1f, 1f)), sharpen = 0.5f))
        sheet(listOf("Original" to f, "Auto + Teal-Orange 80%" to combo, "Manual (light+curve+sharp)" to manual), 3, "color03_combos.png")
        assertTrue(File(outDir, "color01_before_after.png").length() > 10_000)
    }

    private fun shot(p: V148ColorUi.Panel, name: String) {
        val w = 720; val h = 1472
        p.root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        p.root.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h + 128, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFF20262A.toInt())
        c.translate(0f, 128f); p.root.draw(c)
        save(b, name)
    }

    @Test fun colorPanel() {
        V148ColorUi.syncForTests = true
        try {
            val act = Robolectric.buildActivity(Activity::class.java).setup().get()
            val p = V148ColorUi.Panel(act, V148Enhance.Settings(), frame, 12_000L)
            p.autoEnhance()
            shot(p, "color10_light_auto.png")
            p.cur = p.cur.copy(look = "teal_orange", lookAmount = 0.8f); p.refreshAll(); p.selectTab(V148ColorUi.Tab.COLOUR)
            shot(p, "color11_colour_look.png")
            p.hslBand = 1
            p.cur = p.cur.copy(hsl = List(24) { if (it == 4) -0.2f else if (it == 5) 0.1f else 0f }); p.selectTab(V148ColorUi.Tab.HSL)
            shot(p, "color12_hsl.png")
            p.cur = p.cur.copy(curves = mapOf("m" to listOf(0f, 0.04f, 0.25f, 0.2f, 0.75f, 0.82f, 1f, 1f))); p.refreshAll(); p.selectTab(V148ColorUi.Tab.CURVES)
            shot(p, "color13_curves.png")
            p.selectTab(V148ColorUi.Tab.DETAIL); shot(p, "color14_detail.png")
            p.selectTab(V148ColorUi.Tab.LUT); shot(p, "color15_lut.png")
            p.setClipScope(true); p.cur = p.cur.copy(on = true, auto = false, look = "moody"); p.refreshAll(); p.selectTab(V148ColorUi.Tab.LIGHT)
            shot(p, "color16_this_clip.png")
            assertTrue(p.result.clips.containsKey(12_000L))
        } finally { V148ColorUi.syncForTests = false }
    }
}
