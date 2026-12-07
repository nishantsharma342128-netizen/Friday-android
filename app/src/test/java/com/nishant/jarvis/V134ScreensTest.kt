package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import org.junit.Assert.*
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
 * v1.34 JARVIS HUD renders at his M06 width (720 px): every overlay state over a phone home screen → /home/user/tab/files/jarvis_v1.34_screens/,
 * plus the offscreen demo frames (→ jarvis_v134_overlay_demo.mp4 via ffmpeg on the box). The real overlay window + mic need his phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class V134ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val W = 720; private val H = 1280
    private val dir: File get() = File("/home/user/tab/files/jarvis_v1.34_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens134") }

    private fun home(c: Canvas, t: Float = 0f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), intArrayOf(0xFF0B1E2A.toInt(), 0xFF0A343F.toInt(), 0xFF2A1A3F.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p); p.shader = null
        p.shader = RadialGradient(W * 0.75f, H * 0.25f, 420f, 0x5504717F, 0x0004717F, Shader.TileMode.CLAMP); c.drawCircle(W * 0.75f, H * 0.25f, 420f, p); p.shader = null
        p.color = Color.WHITE; p.textSize = 120f; p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL); c.drawText("7:42", 60f, 230f, p)
        p.textSize = 30f; p.color = 0xCCFFFFFF.toInt(); c.drawText("Friday, 30 October", 66f, 280f, p)
        val cols = intArrayOf(0xFF25D366.toInt(), 0xFFFF0033.toInt(), 0xFFE1306C.toInt(), 0xFF2D8CFF.toInt(), 0xFFFA963D.toInt(), 0xFF04717F.toInt(), 0xFF7C3AED.toInt(), 0xFFFDE500.toInt())
        val labels = arrayOf("WhatsApp", "YouTube", "Instagram", "Messages", "BolCut", "JARVIS", "Gallery", "Notes")
        for (i in 0 until 8) {
            val x = 70f + (i % 4) * 160f; val y = 860f + (i / 4) * 180f
            p.color = cols[i]; c.drawRoundRect(x, y, x + 104f, y + 104f, 30f, 30f, p)
            p.color = Color.WHITE; p.textSize = 22f; val tw = p.measureText(labels[i]); c.drawText(labels[i], x + 52f - tw / 2, y + 136f, p)
        }
        p.color = 0x33FFFFFF; c.drawRoundRect(60f, 1190f, 660f, 1250f, 30f, 30f, p)
    }

    private fun hud(): HudView = HudView(app).also { v -> v.orb.animate = false; v.dotOrb.animate = false }

    /** Lay out the HUD as the overlay window would (expanded panel near the bottom / dot on the right edge) and draw it over the home screen. */
    private fun frame(v: HudView, now: Long, caption: String? = null, dotY: Float = 0.42f, panelLift: Float = 0f): Bitmap {
        v.clock = { now }; v.orb.clock = { now }; v.dotOrb.clock = { now }
        v.tick(now)
        val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val c = Canvas(b); home(c)
        if (v.dotMode) {
            val s = 112
            v.measure(View.MeasureSpec.makeMeasureSpec(s, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(s, View.MeasureSpec.EXACTLY)); v.layout(0, 0, s, s)
            c.save(); c.translate((W - s + s / 4).toFloat(), H * dotY); v.draw(c); c.restore()
        } else {
            val w = W - 40
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, w, v.measuredHeight)
            c.save(); c.translate(20f, H - 110f - v.measuredHeight + panelLift); v.draw(c); c.restore()
        }
        if (caption != null) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG); p.color = 0xCC000000.toInt(); c.drawRoundRect(24f, 330f, W - 24f, 420f, 22f, 22f, p)
            p.color = HudCore.YELLOW; p.textSize = 30f; p.typeface = Typeface.DEFAULT_BOLD
            val tw = p.measureText(caption); c.drawText(caption, (W - tw) / 2, 386f, p)
        }
        return b
    }
    private fun png(b: Bitmap, name: String) { val f = File(dir, "$name.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    private fun setup(v: HudView, persona: String, state: JState, rms: Float = 0f) {
        v.applyPersona(persona); v.stateSource = { state }; v.rmsSource = { rms }
        v.setChips(HudCore.chips(HudCore.ChipCtx(19, persona, recent = listOf("whatsapp kholo"))))
    }

    @Test fun everyOverlayState() {
        Prefs.init(app)
        val t0 = 1_000_000L
        // 1 sleeping dot (not listening to anything but "Jarvis")
        val dot = hud(); dot.setDot(true); setup(dot, Persona.JARVIS, JState.WAKE); png(frame(dot, t0, "So raha hai · sirf \"Jarvis\" pe jaagega"), "01_sleep_dot")
        assertEquals(HudCore.Mode.SLEEP, dot.mode)
        // 2 wake flash + greeting
        val v = hud(); setup(v, Persona.JARVIS, JState.LISTENING, 0.3f); v.clearTexts(); v.wakeFlash(t0); v.greet(HudCore.greeting(19, "Nishant"), t0)
        png(frame(v, t0 + 200), "02_wake_flash_greeting"); assertEquals(HudCore.Mode.WAKE, v.mode); assertTrue(v.status.text.contains("Good evening, Nishant sir"))
        // 3 listening, live transcript, orb follows the mic
        v.heard("aaj ka plan bata"); png(frame(v, t0 + 1500), "03_listening_live_transcript"); assertEquals(HudCore.Mode.LISTENING, v.mode)
        v.rmsSource = { 0.95f }; repeat(6) { v.tick(t0 + 1600 + it * 16) }; png(frame(v, t0 + 1700), "03b_listening_loud")
        // 4 thinking
        v.stateSource = { JState.THINKING }; v.heard("aaj ka plan batao"); png(frame(v, t0 + 2600), "04_thinking"); assertEquals("Processing…", v.status.text.toString())
        // 5 speaking, reply word by word, waveform synced to the lip timeline
        v.stateSource = { JState.SPEAKING }
        val reply = "Good evening sir. Aaj 3 kaam hain: 6 baje gym, 8 baje BolCut ka edit, aur 10 baje YouTube upload."
        v.replyText(reply, t0 + 3000); v.lipWords(LipSync.toJson(LipSync.textTimeline(reply)), t0 + 3000)
        png(frame(v, t0 + 3700), "05_speaking_word_by_word"); assertTrue(v.reply.text.length in 1 until reply.length)
        png(frame(v, t0 + 9000), "05b_speaking_full_reply"); assertEquals(reply, v.reply.text.toString())
        // 6 done
        v.stateSource = { JState.IDLE }; v.done(t0 + 9100); png(frame(v, t0 + 9300), "06_done_tick"); assertEquals(HudCore.Mode.DONE, v.mode)
        // 7 FRIDAY tint (routed to FRIDAY)
        val f = hud(); setup(f, Persona.FRIDAY, JState.SPEAKING); f.heard("Jarvis, Friday ko bolo hashtags bana de")
        val fr = "Ho gaya Boss! 15 hashtags ready, best 5 Instagram ke liye upar."; f.replyText(fr, t0); f.lipWords(LipSync.toJson(LipSync.textTimeline(fr)), t0)
        png(frame(f, t0 + 4000), "07_friday_orange"); assertEquals("F.R.I.D.A.Y", f.title.text.toString())
        // 8 EDITH tint (coding)
        val e = hud(); setup(e, Persona.EDITH, JState.THINKING); e.heard("Jarvis, Edith ko bolo quiz app bana"); png(frame(e, t0 + 1234), "08_edith_purple")
        // 9 compact pill (no text yet)
        val pill = hud(); setup(pill, Persona.JARVIS, JState.LISTENING, 0.5f); pill.clearTexts(); pill.setChips(emptyList()); png(frame(pill, t0 + 777), "09_compact_pill")
        // 10 new settings
        val w = Robolectric.buildActivity(WakeTestActivity::class.java).setup().get()
        val all = V133Shots.all(w.window.decorView)
        assertTrue(all.contains("Sirf \"JARVIS\" naam se jaago")); assertTrue(all.contains("Follow-up mode")); assertTrue(all.contains("Naya JARVIS HUD overlay"))
        val old = V133Shots.dir; V133Shots.tall(w, "10_wake_settings_tmp")
        File(old, "10_wake_settings_tmp.png").let { if (it.exists()) { it.copyTo(File(dir, "10_wake_settings.png"), overwrite = true); it.delete() } }
    }

    /** ~15 s demo at 30 fps, rendered offscreen frame by frame (JPEG frames; the box stitches them with ffmpeg). */
    @Test fun demoFrames() {
        val out = File(System.getProperty("jarvis.demoDir") ?: "/home/user/tab/work/v134_demo_frames")
        if (!File("/home/user/tab").exists()) return
        out.mkdirs(); out.listFiles()?.forEach { it.delete() }
        Prefs.init(app)
        val fps = 30; val total = 15 * fps
        val v = hud(); var state = JState.WAKE; var rms = 0f
        v.stateSource = { state }; v.rmsSource = { rms }
        v.setDot(true); v.applyPersona(Persona.JARVIS)
        val base = 5_000_000L
        val reply = "Good evening sir. Aaj 3 kaam hain: 6 baje gym, 8 baje BolCut ka edit, aur 10 baje YouTube upload."
        val fr = "Ho gaya Boss! 15 hashtags ready, best 5 Instagram ke liye upar."
        var lastCaption: String? = null
        for (i in 0 until total) {
            val ms = i * 1000L / fps; val now = base + ms
            var caption: String? = null
            when {
                ms < 2200 -> { state = JState.WAKE; caption = if (ms > 600) "\"aaj mausam kaisa hai\" → ignore (Jarvis nahi bola)" else "So raha hai · sirf \"Jarvis\" pe jaagega" }
                ms < 2250 -> { if (v.dotMode) { v.setDot(false); v.clearTexts(); v.setChips(HudCore.chips(HudCore.ChipCtx(19, Persona.JARVIS, recent = listOf("whatsapp kholo")))); v.wakeFlash(now); v.greet(HudCore.greeting(19, "Nishant"), now) }; state = JState.LISTENING; caption = "\"Jarvis\" → chime + vibration" }
                ms < 4600 -> { state = JState.LISTENING; rms = (0.35f + 0.6f * kotlin.math.abs(kotlin.math.sin(ms / 140.0)).toFloat()) * (if (ms in 2900..4300) 1f else 0.25f)
                    val words = listOf("aaj", "ka", "plan", "batao"); val n = ((ms - 2900) / 330).toInt().coerceIn(0, 4); if (n > 0) v.heard(words.take(n).joinToString(" "))
                    caption = if (ms < 2900) "\"Jarvis\" → chime + vibration" else "Orb teri awaaz pe react karta hai" }
                ms < 5800 -> { state = JState.THINKING; rms = 0f; caption = "Soch raha hai" }
                ms < 10200 -> { if (state != JState.SPEAKING) { state = JState.SPEAKING; v.replyText(reply, now); v.lipWords(LipSync.toJson(LipSync.textTimeline(reply)), now) }; caption = "Jawab word-by-word + waveform awaaz ke saath" }
                ms < 11000 -> { if (state != JState.IDLE) { state = JState.IDLE; v.done(now) }; caption = "Ho gaya ✓ (tick)" }
                ms < 13800 -> { if (v.persona != Persona.FRIDAY) { v.applyPersona(Persona.FRIDAY); v.clearTexts(); v.heard("Jarvis, Friday ko bolo hashtags bana de"); v.setChips(HudCore.chips(HudCore.ChipCtx(19, Persona.FRIDAY))); state = JState.SPEAKING; v.replyText(fr, now); v.lipWords(LipSync.toJson(LipSync.textTimeline(fr)), now) }; caption = "FRIDAY ko gaya → orange" }
                else -> { if (!v.dotMode) { state = JState.WAKE; v.applyPersona(Persona.JARVIS); v.setDot(true) }; caption = "Kaam khatam → wapas chhota dot" }
            }
            lastCaption = caption
            val b = frame(v, now, caption)
            FileOutputStream(File(out, String.format("f%04d.jpg", i))).use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            b.recycle()
        }
        assertEquals(total, out.listFiles()!!.count { it.name.endsWith(".jpg") }); assertNotNull(lastCaption)
    }
}
