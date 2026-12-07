package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.widget.FrameLayout
import org.json.JSONArray
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

/** Box harness (no-op without $CHAR_DEMO): renders the REAL CharacterView + HUD frames driven by the Edge word timings of a Boss line. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class V114CharacterDemoTest {
    private fun setState(s: JState) { try { Assistant::class.java.getDeclaredField("state").apply { isAccessible = true }.set(Assistant, s) } catch (_: Exception) {} }
    @Test fun render() {
        val dir = System.getenv("CHAR_DEMO") ?: return
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx)
        val W = 720; val H = 1280; val fps = 25
        for ((persona, hud) in listOf(Persona.FRIDAY to "galaxy", Persona.EDITH to "hex", Persona.JARVIS to "reactor")) {
            val words = JSONArray(File(dir, "$persona.json").readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { EdgeTts.Word(it.getInt("o"), it.getInt("d"), it.getString("t")) } }
            val seq = LipSync.boundaryTimeline(words)
            val speechMs = seq.sumOf { it.second }
            Prefs.persona = persona; Prefs.hudStyle = hud
            val root = FrameLayout(ctx)
            val orb = OrbView(ctx).apply { styleOverride = hud; alpha = 0.6f }
            val cv = CharacterView(ctx).apply { this.persona = persona }
            var t = 0L
            cv.clock = { t }
            root.addView(orb, FrameLayout.LayoutParams(-1, -1)); root.addView(cv, FrameLayout.LayoutParams(-1, -1))
            root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, W, H)
            val out = File(dir, "frames_$persona").apply { deleteRecursively(); mkdirs() }
            val lead = 700L; val total = lead + speechMs + 700L
            val bg = Paint().apply { shader = RadialGradient(W / 2f, H * 0.45f, H * 0.7f, intArrayOf(Color.rgb(8, 24, 40), Color.rgb(2, 6, 12)), null, Shader.TileMode.CLAMP) }
            val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 38f; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
            var n = 0; var started = false; var ended = false
            setState(JState.THINKING); cv.jstate = JState.THINKING
            while (t <= total) {
                if (!started && t >= lead) { started = true; setState(JState.SPEAKING); cv.anim.onState(JState.SPEAKING, t - 30_000); cv.jstate = JState.SPEAKING; cv.anim.gesture(CharacterAnim.Pose.WAVE, t, 1700); cv.setTimeline(seq, lead) }
                if (started && !ended && t >= lead + speechMs) { ended = true; cv.stop(); setState(JState.IDLE); cv.jstate = JState.IDLE }
                if (persona == Persona.EDITH && started && t in (lead + 2600)..(lead + 2640)) cv.gesture(CharacterAnim.Pose.POINT)
                val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
                val c = Canvas(b)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)
                root.draw(c)
                c.drawText(when (persona) { Persona.FRIDAY -> "F.R.I.D.A.Y"; Persona.EDITH -> "E.D.I.T.H"; else -> "J.A.R.V.I.S" }, W / 2f, 80f, label)
                FileOutputStream(File(out, "f%04d.png".format(n++))).use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
                b.recycle()
                t += 1000L / fps
                ShadowSystemClock.advanceBy(Duration.ofMillis(1000L / fps))
            }
            File(dir, "$persona.lead").writeText(lead.toString())
            println("demo $persona frames=$n speechMs=$speechMs")
        }
    }
}
