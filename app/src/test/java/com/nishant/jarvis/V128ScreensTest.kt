package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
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

/** v1.28 renders → /home/user/tab/files/jarvis_v1.28_screens/: chat with live score / news / link answers, Wake test, Self-check capability test. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V128ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.28_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens") }
    private fun fx(n: String) = File("src/test/resources/v128/$n").readText()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun texts(v: View, out: StringBuilder = StringBuilder()): String { if (v is TextView) out.append(v.text).append('\n'); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out.toString() }
    private fun scrolls(v: View): List<ScrollView> = if (v is ScrollView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList()

    private fun tall(root: View, name: String, w: Int = 720) {
        idle()
        val sv = scrolls(root).firstOrNull()
        val content = sv?.getChildAt(0) ?: root
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(600, 6000); content.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF06222A.toInt()); content.draw(Canvas(b))
        outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun window(a: android.app.Activity, name: String, w: Int = 720, h: Int = 1560) {
        idle(); val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(HomeLook.bg); v.draw(Canvas(b))
        outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = "test-key"
        Prefs.lookJson = ""; HomeLook.reload(); Prefs.serviceWanted = false; Prefs.persona = Persona.JARVIS; Prefs.greeting = false; Prefs.listenOnOpen = false
        File(app.filesDir, "home_chat/chat.json").delete(); ChatStore.reinit(app)
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test fun chatUsesTools() {
        val cb = CricketLive.parseCricbuzzJson(fx("cricbuzz_live.html"))
        ChatStore.add("YOU", "live score kya hai")
        ChatStore.add("JARVIS", CricketLive.answer("live score kya hai", cb, "Cricbuzz").text)
        ChatStore.add("YOU", "ISHA, India ka match kitne pe hai")
        ChatStore.add("ISHA", CricketLive.answer("India ka match kitne pe hai", cb, "Cricbuzz").text)
        val c0 = Robolectric.buildActivity(MainActivity::class.java).setup(); idle()
        window(c0.get(), "v128_chat_score.png"); c0.pause().stop().destroy()
        File(app.filesDir, "home_chat/chat.json").delete(); ChatStore.reinit(app)
        ChatStore.add("YOU", "FRIDAY, aaj ki news")
        val items = NewsLive.parseRss(fx("gnews_top.xml"), "Google News", 4)
        ChatStore.add("FRIDAY", "📰 Aaj ki top headlines:\n" + items.mapIndexed { i, it -> "${i + 1}. ${it.title} (${it.source})" }.joinToString("\n") + "\n— Google News")
        ChatStore.add("YOU", "https://youtu.be/dQw4w9WgXcQ iska summary bata")
        val m = LinkTools.fetch("https://youtu.be/dQw4w9WgXcQ", { u -> if (u.contains("/watch")) fx("yt_watch.html") else "" })
        ChatStore.add("JARVIS", LinkTools.header(m) + "\n\n(Transcript nahi mila — sirf title/description se) Gist: Rick Astley ka 1987 ka official music video, 4K remaster…")
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); idle()
        val t = texts(c.get().window.decorView)
        assertTrue(t, t.contains("Google News"))
        window(c.get(), "v128_chat_news_link.png")
        c.pause().stop().destroy()
    }

    @Test fun wakeTest() {
        WakeLog.clear(); WakeLog.sensitivity = 3
        val now = System.currentTimeMillis()
        listOf(
            WakeGate.Event(now - 50_000, "aur phir usne kaha ki iron man ka jarvis bahut smart hai", Persona.JARVIS, 0.70, WakeGate.Verdict.REJECT, "score 0.70 < 0.80: naam saaf: \"jarvis\", vaakya ke beech mein, lambi baat (12 shabd)", 0.4f, true, true),
            WakeGate.Event(now - 40_000, "customer service", Persona.JARVIS, 0.27, WakeGate.Verdict.REJECT, "score 0.27 < 0.80: kamzor shabd: \"service\", vaakya ke beech mein", 0.3f, false, false),
            WakeGate.Event(now - 30_000, "jarvis", Persona.JARVIS, 1.0, WakeGate.Verdict.CONFIRM, "confirm: kaam sunne ka intezaar (naam saaf: \"jarvis\", shuru mein bola)", 0.7f, false, true),
            WakeGate.Event(now - 27_000, "jarvis → torch on karo", Persona.JARVIS, 1.0, WakeGate.Verdict.ACCEPT, "confirm: naam ke baad kaam suna", 0f, false, true),
            WakeGate.Event(now - 10_000, "jarvis aaj ka mausam batao", Persona.JARVIS, 1.0, WakeGate.Verdict.ACCEPT, "naam + kaam ek saath: naam saaf: \"jarvis\", shuru mein bola", 0.8f, false, false)
        ).forEach { WakeLog.add(it) }
        val c = Robolectric.buildActivity(WakeTestActivity::class.java).setup(); idle()
        val t = texts(c.get().window.decorView)
        assertTrue(t, t.contains("SENSITIVITY") && t.contains("nahi jaga") && t.contains("2-step confirm"))
        tall(c.get().window.decorView, "v128_wake_test.png")
        c.pause().stop().destroy()
    }

    @Test fun selfCheckCapability() {
        val ctl = Robolectric.buildActivity(SelfCheckActivity::class.java); val a = ctl.get(); a.autoRun = false; ctl.setup(); idle()
        a.render(SelfCheck.local(a)); idle()
        val t = texts(a.window.decorView)
        assertTrue(t, t.contains("Capability test"))
        tall(a.window.decorView, "v128_selfcheck_capability.png")
        val rep = CapabilityTest.report()
        val tv = UiKit.text(a, rep, 13f); val col = UiKit.column(a); col.setBackgroundColor(0xFF06222A.toInt()); col.addView(UiKit.title(a, "🧠 Capability test")); col.addView(tv)
        tall(col, "v128_capability_report.png")
        ctl.pause().stop().destroy()
    }
}
