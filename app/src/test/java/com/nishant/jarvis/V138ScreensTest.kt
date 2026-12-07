package com.nishant.jarvis

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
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

/**
 * v1.38 camera vision screens at his M06 size (720x1600) → /home/user/tab/files/jarvis_v1.38_screens/. The "camera" picture is a real photo
 * (Wikimedia Commons, Holy Basil by Diamante Phi, CC BY-SA 4.0) placed where the live preview goes; the Gemini answer is EXAMPLE data (banner on it),
 * the offline answer is the real CameraEngine output for example labels.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V138ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.38_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens138") }
    private val photo = File("/home/user/tab/work/v138/example_tulsi.jpg")
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    @Before fun clean() { CameraCtx.reset() }

    private fun hud(): CameraHud {
        val h = CameraHud(app); h.reticle.animate = false; h.reticle.clock = { 900L }
        val iv = ImageView(app).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        if (photo.exists()) iv.setImageBitmap(BitmapFactory.decodeFile(photo.path)) else iv.setBackgroundColor(0xFF335533.toInt())
        h.previewSlot.addView(iv, FrameLayout.LayoutParams(-1, -1))
        return h
    }
    private fun render(h: CameraHud, name: String, banner: String?) {
        idle(); val w = 720; val hh = 1600
        h.root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY)); h.root.layout(0, 0, w, hh)
        val b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888); val c = Canvas(b); h.root.draw(c)
        if (banner != null) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FDE500.toInt() }
            c.drawRect(0f, 236f, w.toFloat(), 282f, p)
            p.color = Color.BLACK; p.textSize = 26f; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
            c.drawText(banner, w / 2f, 268f, p)
        }
        outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val exampleJson = """{"naam":"Tulsi ka paudha (Holy Basil)","brand":"","kaam":"Ghar mein pooja, chai/kadha mein patte, hawa ke liye accha paudha",
        "khaas":["Roz 3-4 ghante dhoop chahiye","Mitti sookhne par hi paani do","Manjari (beej) tod dene se paudha ghana hota hai"],
        "daam":"Nursery mein ₹50 - ₹150, gamle ke saath ₹150 - ₹300","savdhani":"Patte chai mein thik hain, par dawai ki jagah mat lo; pregnancy ya dawai chal rahi ho to doctor se poocho",
        "label":"","bol":"Ye Tulsi ka paudha hai, Holy Basil. Nursery mein 50 se 150 rupaye ka milta hai. Roz thodi dhoop aur kam paani chahiye."}"""
    private val look = CameraVisionParser.Ask(CameraVisionParser.Kind.LOOK, "Jarvis mere samne kya hai")

    @Test fun cameraScreens() {
        // 1. scanning
        render(hud(), "c01_camera_scanning.png", null)
        // 2. Gemini answer (EXAMPLE data through the real engine + card)
        val g = CameraEngine.answer(CameraEngine.Input(look, true, true), null, null, { exampleJson })
        assertEquals(CameraEngine.Source.GEMINI, g.source)
        hud().apply { card.text = g.card; showChips(true); status.text = "✅ Gemini · bolo \"aur batao\""; reticle.scanning = false }.let { render(it, "c02_camera_gemini_answer_EXAMPLE.png", "EXAMPLE ANSWER (sample data, not a live Gemini reply)") }
        // 3. follow-up "ye kitne ka hai" (EXAMPLE)
        val f = CameraEngine.answer(CameraEngine.Input(CameraVisionParser.Ask(CameraVisionParser.Kind.PRICE, "ye kitne ka hai"), true, true, previous = g.card), null, null,
            { "Chhota Tulsi paudha nursery mein ₹50-₹80, bada ₹120-₹150. Online (Amazon/nursery sites) gamle ke saath ₹199-₹349, delivery alag." })
        hud().apply { card.text = f.card + "\n\n— pehle —\n" + g.card; showChips(true); status.text = "✅ Follow-up: ye kitne ka hai"; reticle.scanning = false }.let { render(it, "c03_camera_followup_price_EXAMPLE.png", "EXAMPLE FOLLOW-UP (sample data)") }
        // 4. offline (real engine output for example labels; no key / no net)
        val o = CameraEngine.answer(CameraEngine.Input(look, false, false), { CameraEngine.Seen(listOf("Plant" to 0.93f, "Flowerpot" to 0.81f, "Herb" to 0.66f)) }, { "" }, null)
        assertEquals(CameraEngine.Source.OFFLINE, o.source); assertTrue(o.spoken, o.spoken.startsWith("Mujhe lagta hai ye paudha hai."))
        hud().apply { card.text = o.card; showChips(false); status.text = "✅ Offline andaza · 📸 dobara ya \"ab ye?\""; reticle.scanning = false }.let { render(it, "c04_camera_offline_answer.png", "OFFLINE (example on-device labels)") }
        // 5. live mode
        hud().apply { setLive(true); status.text = "🔴 Live: nayi cheez dikhao, main batata rahunga"; card.text = "🔴 Ab: " + g.card.lines().take(3).joinToString("\n"); showChips(true) }.let { render(it, "c05_camera_live_mode_EXAMPLE.png", "EXAMPLE (live mode)") }
        assertTrue(File(outDir, "c02_camera_gemini_answer_EXAMPLE.png").length() > 10_000)
    }

    @Test fun activityAsksPermissionAndReleases() {
        // no CAMERA permission → the Hinglish reason is shown, nothing crashes
        val c = Robolectric.buildActivity(CameraVisionActivity::class.java).create().start().resume()
        idle()
        val a = c.get()
        assertTrue(CameraCtx.screenOpen)
        assertTrue(a.hud.card.text.toString().contains("kahin save nahi hoti"))
        render(a.hud, "c00_camera_permission.png", null)
        c.pause(); assertFalse("camera context ends with the screen", CameraCtx.screenOpen)
        c.stop().destroy(); assertEquals(null, CameraVisionActivity.instance)
    }

    @Test fun activityWithPermissionSurvivesNoCamera() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA)
        val c = Robolectric.buildActivity(CameraVisionActivity::class.java).create().start().resume()
        idle()
        assertTrue(CameraVisionActivity.instance != null)
        c.get().onAsk(CameraVisionParser.Ask(CameraVisionParser.Kind.CLOSE, "camera band karo")); idle()
        assertTrue(c.get().isFinishing)
        c.pause().stop().destroy()
    }
}
