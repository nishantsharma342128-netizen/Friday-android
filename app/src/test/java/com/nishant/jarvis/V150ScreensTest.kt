package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.50 overlay chat card renders at his M06 width (720 px): working / done + 3D button / image preview / follow-up → /tmp/v150 (or build/screens150). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class V150ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val W = 720; private val H = 1280
    private val dir: File get() = File("/tmp/v150").let { it.mkdirs(); if (it.exists()) it else File("build/screens150") }

    private fun frame(v: HudView, now: Long, state: JState): Bitmap {
        v.stateSource = { state }; v.rmsSource = { 0.4f }
        v.clock = { now }; v.orb.clock = { now }; v.dotOrb.clock = { now }; v.orb.animate = false; v.dotOrb.animate = false
        v.tick(now)
        val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), intArrayOf(0xFF0B1E2A.toInt(), 0xFF0A343F.toInt(), 0xFF2A1A3F.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
        val w = W - 40
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, w, v.measuredHeight)
        c.save(); c.translate(20f, (H - 60f - v.measuredHeight).coerceAtLeast(20f)); v.draw(c); c.restore()
        return b
    }
    private fun png(b: Bitmap, name: String): File { val f = File(dir, "$name.png"); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; return f }

    @Test fun chatCardStates() {
        val m = OverlaySession.Machine(); m.open()
        m.heard("aaj ka weather batao", 0); m.reply("Aaj Dehradun mein 24 degree, halki dhoop.")
        m.heard("car ka 3d model bana de", 1000); m.reply("3D model bana raha hoon sir, 20 se 40 second.")
        val v = HudView(app)
        v.setChips(emptyList())
        v.setHistory(m.turns); v.heard("car ka 3d model bana de"); v.replyText("3D model bana raha hoon sir, 20 se 40 second.", 0)
        v.statusOverride = { "⚙️ 3D model: car…" }; v.workingSource = { true }
        val a = png(frame(v, 60_000, JState.IDLE), "hud150_working")
        org.junit.Assert.assertEquals(HudCore.Mode.THINKING, v.mode)
        v.statusOverride = { null }; v.workingSource = { false }
        v.replyText("Sir, task done. Car ka 3D model ready hai, 18 parts. Ghuma ke dekhne ke liye 3D dekho dabao.", 0)
        v.setChips(listOf(HudCore.Chip("🧊 3D dekho", OverlayJobs.OPEN_3D + "x")))
        val b = png(frame(v, 60_000, JState.SPEAKING), "hud150_done_3d")
        val img = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawColor(0xFFFA963D.toInt()) }
        v.showPreview(img) {}
        v.heard("ek sunset wali photo bana"); v.replyText("Sir, task done. Image ready hai, overlay pe dekh lo. WhatsApp pe bheju ya email karu?", 0)
        v.setChips(listOf(HudCore.Chip("🖼️ Bada dekho", OverlayJobs.OPEN_IMAGE + "x")))
        val c = png(frame(v, 60_000, JState.SPEAKING), "hud150_image")
        v.showPreview(null, null); v.setChips(emptyList())
        v.statusOverride = { "Aur kuch, sir?" }
        val d = png(frame(v, 60_000, JState.LISTENING), "hud150_followup")
        for (f in listOf(a, b, c, d)) assertTrue(f.path, f.length() > 20_000)
    }
}
