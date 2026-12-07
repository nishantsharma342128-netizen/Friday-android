package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.48.1 screens with real Android graphics: the "ChatGPT se banwao" sheet, the Kaggle overlay, the fixed auto thumbnail → /tmp/v1481/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class GptThumbScreensTest {
    private val out = File("/tmp/v1481").let { if (it.parentFile?.exists() == true) it else File("build/v1481") }.apply { mkdirs() }
    private val app get() = RuntimeEnvironment.getApplication()
    private fun save(b: Bitmap, n: String) = FileOutputStream(File(out, n)).use { b.compress(if (n.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it) }
    private fun texts(v: View): String = when (v) { is TextView -> v.text.toString() + "\n"; is ViewGroup -> (0 until v.childCount).joinToString("") { texts(v.getChildAt(it)) }; else -> "" }
    private fun face(): Bitmap = File("/home/user/tab/files/v149_plan/nishant_face.jpg").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        ?: Bitmap.createBitmap(960, 1280, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF8899AA.toInt()) }
    @After fun tearDown() { GptThumb.syncForTests = false; ThumbStudio.sampler = null; ThumbStudio.maxUpOverride = null; ThumbStudio.syncForTests = false; HandsFree.syncForTests = false }

    @Test fun sheetAtHisPhoneWidth() {
        Prefs.init(app)
        app.getSharedPreferences("jarvis_gptthumb", 0).edit().clear().putString("title", "how to choose first coding language").commit()
        GptThumb.setFace(app, face(), "gallery")
        val a = Robolectric.buildActivity(GptThumbActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val root = a.window.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val all = texts(root)
        for (w in listOf("ChatGPT se banwao", "Educational", "Curiosity", "Cinematic", "Reel cover 9:16", "YouTube thumbnail 16:9", "Haan (Yes)", "Gallery se", "Video ka best frame",
            "Preview prompt", "Copy prompt", "Kaggle se banao", "ChatGPT kholo", GptPrompt.DEFAULT_AUDIENCE)) assertTrue("sheet shows '$w'\n$all", all.contains(w))
        // full scroll height + the pinned footer, like the phone shows it when scrolled
        val scroll = (root as ViewGroup).getChildAt(0) as ViewGroup; val body = scroll.getChildAt(0); val footer = root.getChildAt(1)
        body.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); body.layout(0, 0, 720, body.measuredHeight)
        footer.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); footer.layout(0, 0, 720, footer.measuredHeight)
        val h = body.measuredHeight + footer.measuredHeight
        val shot = Bitmap.createBitmap(720, h, Bitmap.Config.ARGB_8888)
        Canvas(shot).apply { drawColor(UiKit.BG); body.draw(this); save(); translate(0f, body.measuredHeight.toFloat()); footer.draw(this); restore() }
        save(shot, "sheet.png")
        // chips really toggle the prompt
        a.req = a.req.copy(format = GFormat.YOUTUBE); a.drawChips()
        assertTrue(GptPrompt.build(a.req).contains("16:9 YouTube thumbnail"))
    }

    @Test fun autoThumbnailAsksForWordsInsteadOfGarbage() {
        fun res(n: String) = File(javaClass.classLoader!!.getResource("thumb/$n")?.file ?: "src/test/resources/thumb/$n")
        val faces = org.json.JSONObject(res("faces.json").readText())
        ThumbStudio.sampler = { _, _ -> listOf("f020.jpg", "f038.jpg", "f063.jpg").map { n ->
            val b = BitmapFactory.decodeFile(res(n).path)
            val f = faces.optJSONObject(n)?.getJSONArray("box")?.let { TBox(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getDouble(3).toFloat()) }
            b to FrameStats(n.substring(1, 4).toLong() * 500, f, 0.6f, 50f, 0.8f, 0.55f, 0.3f) } }
        ThumbStudio.syncForTests = true; HandsFree.syncForTests = true; ThumbStudio.maxUpOverride = 1.5f   // phone behaviour
        File(app.filesDir, "autoedit").deleteRecursively()
        val r = ThumbExec.run(app, "thumb_make", mapOf("video" to "content://media/external/video/media/9"), "thumbnail bana")
        assertTrue(r.toString(), r.toString().contains("Thumbnail pe kya likhna hai"))
        assertTrue(ThumbStudio.Session.load(app)!!.hook.isBlank())
        // he types the words → A/B/C render with exactly those words
        val t = ThumbExec.run(app, "thumb_text", mapOf("text" to "FIRST CODING LANGUAGE?"), "thumbnail me text badal")
        assertTrue(t.toString(), t.toString().contains("FIRST CODING LANGUAGE?"))
        HandsFree.syncForTests = false
        for (v in listOf("A", "B", "C")) save(BitmapFactory.decodeFile(File(ThumbStudio.dir(app), "thumb_youtube_$v.jpg").path), "auto_thumb_fixed_$v.jpg")
    }

    @Test fun kaggleOverlayLooksLikeHisReference() {
        val fonts = GptOverlay.Fonts(Typeface.createFromFile(File("src/main/assets/fonts/Anton-Regular.ttf")), Typeface.createFromFile(File("src/main/assets/fonts/Poppins-Black.ttf")))
        val words = GptPrompt.localHeadline("how to choose first coding language")
        for (f in GFormat.values()) {
            val b = GptOverlay.render(face(), words, GptPrompt.points("Beginner friendly, Easy to learn, Huge community"), f, fonts)
            assertEquals(f.w, b.width); assertEquals(f.h, b.height)
            save(b, "kaggle_overlay_${f.name.lowercase()}.jpg")
        }
    }
}
