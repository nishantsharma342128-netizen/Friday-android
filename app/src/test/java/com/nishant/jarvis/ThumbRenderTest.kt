package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Typeface
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * v1.47 Thumbnail Studio Pro renders with real Android graphics (Robolectric NATIVE): his own frames (480p fixtures
 * from a video he sent) → picker → cutout → A/B/C in 3 sizes + feed preview + the studio screen
 * → /home/user/tab/files/v147_thumb_peek/. Face boxes come from the fixture (FaceDetector runs on the phone).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ThumbRenderTest {
    private val peek = File(System.getProperty("thumb.peek") ?: "/home/user/tab/files/v147_thumb_peek")
    private fun res(n: String): File = File(javaClass.classLoader!!.getResource("thumb/$n")?.file ?: "src/test/resources/thumb/$n")
    private val faces: JSONObject by lazy { JSONObject(res("faces.json").readText()) }
    private fun face(n: String): TBox? = faces.optJSONObject(n)?.getJSONArray("box")?.let { TBox(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getDouble(3).toFloat()) }
    private val FRAMES = listOf("f001.jpg", "f020.jpg", "f022.jpg", "f028.jpg", "f038.jpg", "f063.jpg", "f066.jpg", "f070.jpg", "f075.jpg", "f081.jpg")
    private fun save(b: Bitmap, n: String) { peek.mkdirs(); FileOutputStream(File(peek, n)).use { b.compress(if (n.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 93, it) } }
    private fun fonts() = ThumbPainter.Fonts(Typeface.createFromFile(File("src/main/assets/fonts/Anton-Regular.ttf")), Typeface.MONOSPACE)
    private fun emojiFixtures() { ThumbPainter.emoji = { e, px -> res("emoji_" + e.codePoints().toArray().joinToString("-") { Integer.toHexString(it) } + ".png").takeIf { it.exists() }
        ?.let { Bitmap.createScaledBitmap(BitmapFactory.decodeFile(it.path), px, px, true) } } }
    /** Fixture sampler: each frame measured exactly like the phone, face box from the fixture instead of FaceDetector. */
    private fun sampler(): (android.content.Context, Uri) -> List<Pair<Bitmap, FrameStats>> = { _, _ ->
        FRAMES.map { n ->
            val b = BitmapFactory.decodeFile(res(n).path)
            val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); val y = Pix.lumaOf(px)
            val f = face(n); val box = f?.scale(b.width.toFloat(), b.height.toFloat())
            val eyes = box?.let { val (mx, my, e) = FaceGeom.eyes(it); EyeCheck.openness(y, b.width, b.height, mx, my, e) } ?: 0.5f
            b to FrameStats((n.substring(1, 4).toLong() - 1) * 500, f, if (f != null) 0.6f else 0f, Pix.laplacianVar(y, b.width, b.height, box), eyes, Pix.meanStd(y, b.width, b.height, box).first, Pix.meanStd(y, b.width, b.height).second)
        }
    }

    @After fun tearDown() { ThumbStudio.sampler = null; ThumbStudio.syncForTests = false; HandsFree.syncForTests = false }

    @Test fun threeVariantsInThreeSizesLookLikeThumbnails() {
        emojiFixtures()
        val ctx = RuntimeEnvironment.getApplication()
        val frames = sampler()(ctx, Uri.EMPTY)
        val top = FrameScore.top(frames.map { it.second }, 3)
        val maxSharp = frames.maxOf { it.second.sharp }
        val hook = HookWords.pick("2027 me coding start?")
        val code = listOf("# 2027 roadmap", "lang = \"python\"", "print(\"start now\")")
        val lines = StringBuilder()
        for (size in ThumbSize.values()) for (v in ThumbVariant.values()) {
            val pick = top[if (v.ordinal < top.size && top[v.ordinal].score >= top[0].score * 0.85f) v.ordinal else 0]
            val (bm, st) = frames.first { it.second === pick.stats }
            val mask = ThumbStudio.cutout(bm, st.face)
            val r = ThumbPainter.render(bm, st.face, mask, hook, size, v, fonts(), code, st.sharp / maxSharp, st.bright)
            assertEquals(size.w, r.bitmap.width); assertEquals(size.h, r.bitmap.height)
            r.plan.faceSafe?.let { fs -> assertTrue("$size $v text on face", !r.plan.textBox.intersects(fs)) }
            assertTrue("$size $v checklist ${r.check.line()}", r.check.score >= 80)
            save(r.bitmap, "${size.id}_${v.id}.jpg")
            lines.append("${size.id} ${v.id}: frame ${pick.stats.ms}ms cutout=${r.cutout} text=${"%.0f".format(r.plan.fit.size)}px ${r.check.line()}\n")
            if (size == ThumbSize.YOUTUBE && v == ThumbVariant.A) save(ThumbPainter.feedPreview(r.bitmap, "2027 me coding start karun? Sach bataunga | JARVIS"), "feed_preview.png")
        }
        File(peek, "report.txt").writeText(lines.toString())
        // without a cutout (odd background) the photo-panel fallback still renders cleanly
        val (bm, st) = frames.first { it.second === top[0].stats }
        save(ThumbPainter.render(bm, st.face, null, hook, ThumbSize.YOUTUBE, ThumbVariant.A, fonts(), code).bitmap, "fallback_panel_A.jpg")
    }

    @Test fun voiceMakeTextAndOptionsThroughTheStudio() {
        emojiFixtures()
        val ctx = RuntimeEnvironment.getApplication()
        ThumbStudio.sampler = sampler(); ThumbStudio.syncForTests = true; HandsFree.syncForTests = true
        val r = ThumbExec.run(ctx, "thumb_make", mapOf("video" to "content://media/external/video/media/1", "text" to "2027 me coding start?"), "is video ka thumbnail bana")
        assertTrue(r.text, r.text.startsWith("✅ Thumbnail ready") && r.text.contains("A/B/C"))
        assertTrue(File(ThumbStudio.dir(ctx), "thumb_youtube_A.jpg").exists() && File(ThumbStudio.dir(ctx), "thumb_youtube_C.jpg").exists())
        val t = ThumbExec.run(ctx, "thumb_text", emptyMap(), "thumbnail me text badal: phone se app")
        assertTrue(t.text, t.text.contains("PHONE SE APP"))
        val o = ThumbExec.run(ctx, "thumb_options", mapOf("size" to "short"), "shorts ke liye teen thumbnail options do")
        assertTrue(o.text, o.text.contains("Shorts") && File(ThumbStudio.dir(ctx), "thumb_short_B.jpg").exists())
        ThumbExec.run(ctx, "thumb_options", mapOf("size" to "youtube"), "teen thumbnail options do")
        // the studio screen at his phone width
        val a = Robolectric.buildActivity(ThumbStudioActivity::class.java).setup().get()
        val body = ((a.window.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup).getChildAt(0) as ViewGroup).getChildAt(0)
        body.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        body.layout(0, 0, 720, body.measuredHeight)
        val shot = Bitmap.createBitmap(720, body.measuredHeight.coerceAtMost(4200), Bitmap.Config.ARGB_8888)
        Canvas(shot).apply { drawColor(0xFF0B1418.toInt()); body.draw(this) }
        save(shot, "studio_screen.png")
        assertTrue(body.measuredHeight > 1000)
    }
}
