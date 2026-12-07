package com.nishant.jarvis

import android.app.AlarmManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.assertEquals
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

/** v1.29 renders → /home/user/tab/files/jarvis_v1.29_screens/ + alarm restore + voice → queue. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V129ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.29_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun texts(v: View, out: StringBuilder = StringBuilder()): String { if (v is TextView) out.append(v.text).append('\n'); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out.toString() }
    private fun scrolls(v: View): List<ScrollView> = if (v is ScrollView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList()
    fun tall(root: View, name: String, w: Int = 720) {
        idle()
        val sv = scrolls(root).firstOrNull()
        val content = sv?.getChildAt(0) ?: root
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(600, 6000); content.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF051B21.toInt()); content.draw(Canvas(b))
        outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = ""
        Prefs.persona = Persona.FRIDAY; Prefs.greeting = false; Prefs.listenOnOpen = false; Prefs.serviceWanted = false
        File(app.filesDir, "friday_posts").deleteRecursively()
        app.getSharedPreferences("friday_autopilot", 0).edit().clear().commit()
    }

    private fun vid(name: String) = File(PostScheduler.mediaDir(app), name).apply { writeBytes(ByteArray(2048)) }

    @Test fun postSchedulerScreenAndRestore() {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val a = PostScheduler.add(app, PostItem("a1", vid("a.mp4").absolutePath, "Phone se JARVIS kaise banaya", "Budget phone pe apna JARVIS 🤖 #coding #shorts", "", PostPlatform.ALL, now + 3 * 3_600_000L, emptyMap(), createdAt = now, videoName = "a.mp4"))
        PostScheduler.add(app, PostItem("a2", vid("b.mp4").absolutePath, "Wake word fix", "Ab galti se nahi jagega #jarvis", "", listOf(PostPlatform.IG), now + day, emptyMap(), "autopilot", createdAt = now, videoName = "b.mp4"))
        PostScheduler.add(app, PostItem("a3", vid("c.mp4").absolutePath, "JARVIS 3D designer", "", "", listOf(PostPlatform.YT), now + day + 3_600_000L, mapOf(PostPlatform.YT to PostStatus.APPROVAL), "autopilot", createdAt = now, videoName = "c.mp4"))
        PostScheduler.store(app).addLog(PostLogEntry(now - 2 * 3_600_000L, "z1", PostPlatform.IG, PostStatus.POSTED, "app ne upload shuru kar diya", "Cricket score in JARVIS"))
        PostScheduler.store(app).addLog(PostLogEntry(now - 3_600_000L, "z2", PostPlatform.YT, PostStatus.TAP, "Auto-tap atka (time khatam — atka: title). Screen ready hai — 1 tap kar de.", "Music fix"))
        // alarm armed for the soonest item; a reboot re-arms every open item
        val am = shadowOf(app.getSystemService(AlarmManager::class.java))
        assertTrue(am.scheduledAlarms.isNotEmpty())
        am.scheduledAlarms.toList().forEach { app.getSystemService(AlarmManager::class.java).cancel(it.operation as android.app.PendingIntent) }
        assertEquals(0, am.scheduledAlarms.size)
        BootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(3, am.scheduledAlarms.size)
        assertTrue(am.scheduledAlarms.any { it.triggerAtTime == a.at })
        val c = Robolectric.buildActivity(PostSchedulerActivity::class.java).setup(); idle()
        val t = texts(c.get().window.decorView)
        assertTrue(t, t.contains("Phone se JARVIS kaise banaya") && t.contains("Tera OK chahiye") && t.contains("1 tap baaki") && t.contains("Accessibility"))
        tall(c.get().window.decorView, "v129_post_scheduler.png")
        c.pause().stop().destroy()
    }

    @Test fun voiceQueuesLatestEdit() {
        val last = File(File(app.filesDir, "autoedit").apply { mkdirs() }, "last_edit.mp4"); last.writeBytes(ByteArray(4096))
        val call = ToolRouter.early("FRIDAY, kal 6 baje ye video Instagram pe daal", ToolRouter.Ctx(persona = Persona.FRIDAY))!!
        assertEquals("post_schedule", call.tool)
        ToolExec.run(app, call)
        var tries = 0
        while (PostScheduler.store(app).upcoming().isEmpty() && tries++ < 100) { Thread.sleep(50); idle() }
        val q = PostScheduler.store(app).upcoming()
        assertEquals(1, q.size); assertEquals(listOf(PostPlatform.IG), q[0].platforms)
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = q[0].at }
        assertEquals(18, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertTrue(File(q[0].video).isFile && q[0].video != last.absolutePath)
        // the queue tool answers from the real queue
        assertTrue(PostScheduler.summary(app).contains("Post queue (1)"))
    }

    @Test fun autoPilotScreen() {
        AutoPilot.save(app, AutoPilotConfig("https://drive.google.com/drive/folders/1wK8j3f4HNi-fvD7lYqSUfJq7MIQrSsMF?usp=sharing", "1wK8j3f4HNi-fvD7lYqSUfJq7MIQrSsMF", 18 * 60, PostPlatform.ALL, approve = true, enabled = true))
        val now = System.currentTimeMillis()
        AutoPilot.addDay(app, AutoPilotDay("2026-10-28", now - 2 * 86_400_000L, "day1_jarvis_intro.mp4", true, "✅ Edit + caption ready. 6:00 PM pe Instagram Reels + YouTube Shorts pe post hogi."))
        AutoPilot.addDay(app, AutoPilotDay("2026-10-29", now - 86_400_000L, "day2_wake_word.mp4", false, "❌ " + AutoPilotErr.QUOTA))
        AutoPilot.addDone(app, "x1"); AutoPilot.addDone(app, "x2")
        val am = shadowOf(app.getSystemService(AlarmManager::class.java))
        assertTrue(am.scheduledAlarms.isNotEmpty())
        val c = Robolectric.buildActivity(AutoPilotActivity::class.java).setup(); idle()
        val t = texts(c.get().window.decorView)
        assertTrue(t, t.contains("Agla run") && t.contains("rok diya") && t.contains("Pehle mujhe dikha"))
        tall(c.get().window.decorView, "v129_autopilot.png")
        c.pause().stop().destroy()
    }

    @Test fun designerPickerAndAiDesign() {
        DesignActivity.liveWeb = false
        try {
            DesignStore.save(app, DesignAi.create("smart dustbin", key = "").design)
            val c = Robolectric.buildActivity(DesignActivity::class.java, Intent(app, DesignActivity::class.java).putExtra(DesignActivity.EXTRA_TAB, "pick")).setup(); idle()
            val t = texts(c.get().window.decorView)
            assertTrue(t, t.contains("Ready designs (7)") && t.contains("Robotic Hand") && t.contains("JARVIS, bana"))
            tall(c.get().window.decorView, "v129_designer_picker.png")
            c.get().show("parts"); idle(); tall(c.get().window.decorView, "v129_designer_dustbin_parts.png")
            c.get().show("code"); idle(); tall(c.get().window.decorView, "v129_designer_dustbin_code.png")
            c.pause().stop().destroy()
        } finally { DesignActivity.liveWeb = true }
    }

    @Test fun radarUpgradeShell() {
        val fx = { n: String -> java.io.File("src/test/resources/v129/$n").readText() }
        val old = RadarNet.http
        RadarActivity.liveWeb = false
        app.getSharedPreferences("radar", android.content.Context.MODE_PRIVATE).edit().clear().apply()
        Prefs.init(app); Prefs.city = "Delhi"
        RadarNet.http = { u -> when { u.contains("celestrak") -> fx("iss_tle.txt"); u.contains("open-meteo") -> fx("openmeteo_multi.json"); u.contains("adsb.lol") -> fx("adsblol_delhi.json"); else -> null } }
        try {
            val c = Robolectric.buildActivity(RadarActivity::class.java).setup(); val a = c.get()
            for (k in 0 until 40) { idle(); Thread.sleep(50); if (a.nextPass != null) break }
            idle()
            assertTrue("guide on first open", a.guideShowing)
            org.junit.Assert.assertNotNull("pass computed", a.nextPass)
            a.guideDone(); a.setLayer("weather", true, speak = false); for (k in 0 until 20) { idle(); Thread.sleep(50) }
            a.setLayer("cams", true, speak = false); idle()
            val t = texts(a.window.decorView)
            for (w in listOf("🌦️ Mausam", "✈️ Flights", "📷 Live cams", "🇮🇳 India", "📍 Mera shahar", "Agla pass (Delhi)", "Delhi ")) assertTrue(w + " in " + t, t.contains(w))
            a.setLayer("flights", true, speak = false); for (k in 0 until 20) { idle(); Thread.sleep(50) }
            tall(a.window.decorView, "v129_radar_hud.png")
            a.tapped("cam:ttd"); idle()
            assertEquals("ttd", a.playing?.id)
            assertTrue(texts(a.window.decorView).contains("YouTube mein kholo"))
            tall(a.window.decorView, "v129_radar_shell.png")
            a.closeCam(true); a.tapped("iss:iss"); assertTrue(a.explainText().contains("International Space Station"))
            c.pause().stop().destroy()
        } finally { RadarActivity.liveWeb = true; RadarNet.http = old }
    }
}
