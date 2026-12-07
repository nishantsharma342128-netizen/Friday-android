package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
 * v1.47 ✨ AI Photo Edit end-to-end on his own frame (Thumbnail Studio fixture f038): voice → router → AiEditExec →
 * (offline) grade + honest message, or (mock HF Space returning the REAL FLUX Kontext output fetched from the box) →
 * Thumbnail Studio A/B/C re-rendered with the edited photo → before/after + undo. Peeks → /home/user/tab/files/v147_aiedit_peek/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AiEditFlowTest {
    private val peek = File(System.getProperty("aiedit.peek") ?: "/home/user/tab/files/v147_aiedit_peek")
    private fun res(n: String): File = File(javaClass.classLoader!!.getResource(n)?.file ?: "src/test/resources/$n")
    private val faces: JSONObject by lazy { JSONObject(res("thumb/faces.json").readText()) }
    private fun face(n: String): TBox? = faces.optJSONObject(n)?.getJSONArray("box")?.let { TBox(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getDouble(3).toFloat()) }
    private fun save(b: Bitmap, n: String) { peek.mkdirs(); FileOutputStream(File(peek, n)).use { b.compress(if (n.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it) } }

    /** One-frame sampler (his frame f038, face box from the fixture) so Thumbnail Studio has a session to edit. */
    private fun thumbSession(ctx: android.content.Context) {
        ThumbPainter.emoji = { e, px -> res("thumb/emoji_" + e.codePoints().toArray().joinToString("-") { Integer.toHexString(it) } + ".png").takeIf { it.exists() }?.let { Bitmap.createScaledBitmap(BitmapFactory.decodeFile(it.path), px, px, true) } }
        ThumbStudio.sampler = { _, _ -> listOf("f038.jpg", "f028.jpg", "f066.jpg").map { n ->
            val b = BitmapFactory.decodeFile(res("thumb/$n").path)
            val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); val y = Pix.lumaOf(px)
            val f = face(n); val box = f?.scale(b.width.toFloat(), b.height.toFloat())
            b to FrameStats(n.substring(1, 4).toLong() * 500, f, 0.6f, Pix.laplacianVar(y, b.width, b.height, box) * (if (n == "f038.jpg") 3f else 1f), 0.8f, Pix.meanStd(y, b.width, b.height, box).first, Pix.meanStd(y, b.width, b.height).second)
        } }
        ThumbStudio.syncForTests = true; HandsFree.syncForTests = true; AiEdit.syncForTests = true
        val r = ThumbExec.run(ctx, "thumb_make", mapOf("video" to "content://media/external/video/media/7", "text" to "AI SE APP"), "is video ka thumbnail bana")
        assertTrue(r.text, r.text.startsWith("✅"))
    }

    @After fun tearDown() { ThumbStudio.sampler = null; ThumbStudio.syncForTests = false; HandsFree.syncForTests = false; AiEdit.syncForTests = false; AiEdit.online = null; Prefs.apiKey = ""; Prefs.hfToken = ""
        AiEditNet.hfBase = { GradioEditApi.base(it) }; AiEditNet.geminiBase = GeminiEditApi.BASE }

    @Test fun offlineFallbackGradesAndSaysWhatNeedsInternet() {
        val ctx = RuntimeEnvironment.getApplication()
        thumbSession(ctx)
        AiEdit.online = { false }; Prefs.apiKey = "AIzaWOULDNOTBEUSED_OFFLINE_1234567"
        val heard = "photo me expression shocked kar"
        val route = HfRouter.route(heard)!!
        assertEquals("thumb_ai_edit", route.tool); assertEquals("shocked", route.args["look"])
        val r = AiEditExec.run(ctx, route.args, heard)
        assertTrue(r.text, r.text.contains("offline") && r.text.contains(AiEditSay.OFFLINE_NEEDS))
        val s = ThumbStudio.Session.load(ctx)!!
        assertEquals(1, s.frames.size); assertTrue(s.frames[0].name.startsWith("after_"))
        assertTrue(File(ThumbStudio.dir(ctx), "thumb_youtube_A.jpg").exists())
        val before = BitmapFactory.decodeFile(File(AiEdit.dir(ctx), "before.jpg").path); val after = BitmapFactory.decodeFile(s.frames[0].path)
        assertEquals(before.width, after.width); assertEquals(before.height, after.height)
        save(sideBySide(before, after, "BEFORE", "OFFLINE PRO LIGHT"), "offline_prolight_before_after.jpg")
        // undo → the Thumbnail Studio session from before the edit (3 frames again)
        assertTrue(AiEdit.undo(ctx)); assertEquals(3, ThumbStudio.Session.load(ctx)!!.frames.size)
        // light-only works fully offline, with no internet message
        val l = AiEditExec.run(ctx, HfRouter.route("photo ki lighting pro kar do")!!.args, "photo ki lighting pro kar do")
        assertTrue(l.text, l.text.startsWith("✅") && !l.text.contains("📴"))
    }

    @Test fun hfSpaceResultFeedsThumbnailStudioWithBeforeAfter() {
        val ctx = RuntimeEnvironment.getApplication()
        thumbSession(ctx)
        val real = res("aiedit/kontext_shocked_f038.webp").readBytes()   // the REAL FLUX.1 Kontext output for f038, fetched from the box Oct 31 2026
        val sub = GradioEditApi.SPACES[0].sub; var prompt = ""
        lateinit var srv: AiMockServer
        srv = AiMockServer { q ->
            val p = q.path
            val (type, out) = when {
                p.endsWith("/gradio_api/upload") -> "application/json" to "[\"/tmp/gradio/a/photo.jpg\"]".toByteArray()
                p.endsWith("/gradio_api/call/infer") -> { prompt = JSONObject(q.text).getJSONArray("data").getString(1); "application/json" to "{\"event_id\":\"e1\"}".toByteArray() }
                p.contains("/gradio_api/call/infer/") -> "text/event-stream" to "event: complete\ndata: [{\"url\": \"${srv.base}/$sub/gradio_api/file=/o.webp\"}, 1]\n\n".toByteArray()
                p.contains("/gradio_api/file=") -> "image/webp" to real
                else -> "text/plain" to "x".toByteArray()
            }
            AiMockServer.Resp(200, type, out)
        }
        try {
            AiEditNet.hfBase = { sp -> "${srv.base}/${sp.sub}" }
            AiEdit.online = { true }; Prefs.apiKey = ""   // no Gemini key → free HF Space
            val heard = "photo me expression shocked kar"
            val r = AiEditExec.run(ctx, HfRouter.route(heard)!!.args, heard)
            assertTrue(r.text, r.text.startsWith("✅") && r.text.contains("free HF AI"))
            assertTrue(prompt, prompt.contains("shocked") && prompt.contains("same face"))
            val s = ThumbStudio.Session.load(ctx)!!
            val after = BitmapFactory.decodeFile(s.frames[0].path); val before = BitmapFactory.decodeFile(File(AiEdit.dir(ctx), "before.jpg").path)
            assertEquals(before.width, after.width); assertEquals(before.height, after.height)
            assertNotNull(s.stats[0].face)
            save(sideBySide(before, after, "BEFORE", "AI: 😲 SHOCKED"), "hf_shocked_before_after.jpg")
            for (v in listOf("A", "B", "C")) save(BitmapFactory.decodeFile(File(ThumbStudio.dir(ctx), "thumb_youtube_$v.jpg").path), "thumb_with_ai_shocked_$v.jpg")
            ThumbExec.run(ctx, "thumb_options", mapOf("size" to "short"), "shorts ke liye teen thumbnail options do")
            save(BitmapFactory.decodeFile(File(ThumbStudio.dir(ctx), "thumb_short_A.jpg").path), "thumb_with_ai_shocked_short_A.jpg")
            // the AI Photo Edit screen (after), then the before toggle
            val a = Robolectric.buildActivity(AiEditActivity::class.java).setup().get()
            shot(a, "aiedit_screen_after.png")
            val f = AiEditActivity::class.java.getDeclaredField("showBefore"); f.isAccessible = true; f.setBoolean(a, true); a.fill()
            shot(a, "aiedit_screen_before.png")
        } finally { srv.stop() }
    }

    private fun shot(a: android.app.Activity, n: String) {
        val body = ((a.window.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup).getChildAt(0) as ViewGroup).getChildAt(0)
        body.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        body.layout(0, 0, 720, body.measuredHeight)
        val b = Bitmap.createBitmap(720, body.measuredHeight.coerceIn(400, 4200), Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(0xFF0B1418.toInt()); body.draw(this) }
        save(b, n); assertTrue(body.measuredHeight > 600)
    }

    private fun sideBySide(a: Bitmap, b: Bitmap, la: String, lb: String): Bitmap {
        val h = 854; val wa = a.width * h / a.height; val wb = b.width * h / b.height
        val out = Bitmap.createBitmap(wa + wb + 12, h + 70, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(0xFF0A343F.toInt())
            drawBitmap(Bitmap.createScaledBitmap(a, wa, h, true), 0f, 70f, null); drawBitmap(Bitmap.createScaledBitmap(b, wb, h, true), wa + 12f, 70f, null)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFDE500.toInt(); textSize = 40f; isFakeBoldText = true }
            drawText(la, 16f, 50f, p); drawText(lb, wa + 28f, 50f, p)
        }
        return out
    }
}
