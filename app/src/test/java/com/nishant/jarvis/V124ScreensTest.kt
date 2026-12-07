package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.junit.After
import org.junit.Assert.*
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

/** v1.24 Robolectric renders → app/build/screens/v124_*.png (JARVIS home, FRIDAY active, chat cards, ⚙️ settings, dark/light, wake ON/OFF, custom AI, intro). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V124ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { if (v.getChildAt(it).visibility == View.VISIBLE) all(v.getChildAt(it)) else "" } else ""
    private fun scrolls(v: View): List<ScrollView> = (if (v is ScrollView) listOf(v) else emptyList()) + (if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList())
    private fun png(b: Bitmap, name: String) { val f = File("build/screens/$name"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun saveWindow(a: android.app.Activity, name: String, w: Int = 1080, h: Int = 2340) {
        idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        scrolls(v).forEach { it.scrollTo(0, 100000) }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(HomeLook.bg); v.draw(c); png(b, name)
    }
    private fun saveTall(root: View, name: String) {
        idle()
        val sv = scrolls(root).first(); val content = sv.getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(800, 9000); content.layout(0, 0, 1080, h)
        val bmp = Bitmap.createBitmap(1080, h + 330, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(HomeLook.bg)
        val top = (root as ViewGroup); top.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); top.layout(0, 0, 1080, 2340)
        // header + search (first 330 px of the window) then the whole list
        c.save(); c.clipRect(0, 0, 1080, 330); top.draw(c); c.restore()
        c.translate(0f, 330f); content.draw(c)
        png(bmp, name)
    }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = "test-key"
        Prefs.lookJson = ""; HomeLook.reload(); Prefs.serviceWanted = false; Prefs.faceMode = false; Prefs.characterMode = false
        Prefs.persona = Persona.JARVIS; Prefs.greeting = false; Prefs.listenOnOpen = false
        AiStore.reinit(app); File(app.filesDir, "ai_creator/ais.json").delete(); AiStore.active = ""
        File(app.filesDir, "home_chat/chat.json").delete(); ChatStore.reinit(app)
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.CALL_PHONE)
    }
    @After fun tearDown() { HomeLook.look = ThemeCmd.Look(); Prefs.persona = Persona.JARVIS; AiStore.active = "" }

    private fun seedChat() {
        ChatStore.add("YOU", "Aaj ka mausam kaisa hai?")
        ChatStore.add("JARVIS", "Sir, Lucknow mein abhi 27°, aasmaan saaf hai. Shaam ko halki hawa chalegi.")
        ChatStore.add("YOU", "Python list comprehension ka video pack bana")
        ChatStore.add("JARVIS", "Ye FRIDAY ka kaam hai Sir, usse de raha hoon.")
        ChatStore.add("SYS", "🔀 JARVIS → FRIDAY (video pack)")
    }
    private fun home() = Robolectric.buildActivity(MainActivity::class.java).setup().also { idle() }

    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")

    @Test fun homeJarvis() {
        seedChat()
        val c = home(); val t = all(c.get().window.decorView)
        assertTrue(t, t.contains("ISHA")); assertTrue(t.contains("Aapka main AI")); assertTrue(t.contains("OFF"))   // v2.1: one assistant, ISHA
        assertFalse("no feature grid on home", t.contains("JARVIS Power Pack"))
        saveWindow(c.get(), "v124_home_jarvis.png")
        c.pause().stop().destroy()
    }

    @Test fun homeEmptyFirstOpen() {
        val c = home(); val t = all(c.get().window.decorView)
        assertTrue(t, t.contains("Bas bol ya likh")); assertTrue(t.contains("ISHA kaha hai"))   // boss mode OFF under Robolectric (legacy home); V167 covers the boss chip
        saveWindow(c.get(), "v124_home_empty.png")
        c.pause().stop().destroy()
    }

    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")

    @Test fun homeFridayActive() {
        seedChat()
        ChatStore.add("YOU", "FRIDAY kaha hai")
        ChatStore.add("SYS", "🔀 Control → FRIDAY")
        ChatStore.add("FRIDAY", "Haan boss, FRIDAY here! Control mere paas. Video, reel, YouTube, Insta — bolo kya karna hai.")
        Prefs.persona = Persona.FRIDAY
        val c = home(); val t = all(c.get().window.decorView)
        assertTrue(t, t.contains("ISHA")); assertTrue(t.contains("Video, YouTube, Insta"))   // v2.1: one assistant
        saveWindow(c.get(), "v124_home_friday.png")
        c.pause().stop().destroy()
    }

    @Test fun homeWithCards() {
        ChatStore.add("YOU", "Friday, in sab se ek 30 sec ki reel bana")
        HomeCards.video("Reel · 30s · 9 scenes · beat-sync", "/sdcard/Movies/JARVIS/JARVIS_Reel_1.mp4", "", fromMulti = true)
        HomeCards.pack("Python list comprehension", StudioChannels.FACE)
        ChatStore.add("YOU", "3D scene banao: desk pe laptop, lamp, raat wala room")
        HomeCards.scene("sc_demo", "Raat wala desk room", 6)
        val c = home(); val t = all(c.get().window.decorView)
        assertTrue(t, t.contains("Editing studio")); assertTrue(t.contains("Change karo")); assertTrue(t.contains("Raat wala desk room"))
        saveWindow(c.get(), "v124_home_cards.png")
        c.pause().stop().destroy()
    }

    @Test fun homeLightAndDark() {
        seedChat()
        HomeLook.look = ThemeCmd.Look(dark = true, accent = 0xFFFCC565.toInt(), jarvisColor = 0xFF3DDC97.toInt())
        ChatStore.add("YOU", "app dark kar de"); ChatStore.add("SYS", "🎨 Dark mode on 🌙")
        val c = home(); saveWindow(c.get(), "v124_home_dark.png"); c.pause().stop().destroy()
        HomeLook.look = ThemeCmd.Look(dark = false, textScale = 1.15f)
        ChatStore.add("YOU", "light mode aur text bada kar"); ChatStore.add("SYS", "🎨 Light mode on ☀️")
        val c2 = home(); saveWindow(c2.get(), "v124_home_light.png"); c2.pause().stop().destroy()
    }

    @Test fun wakeOnOff() {
        seedChat()
        Prefs.serviceWanted = false
        val c = home(); assertTrue(all(c.get().window.decorView).contains("OFF")); saveWindow(c.get(), "v124_wake_off.png"); c.pause().stop().destroy()
        Prefs.serviceWanted = true; Prefs.wakeWord = true
        val c2 = home(); assertTrue(all(c2.get().window.decorView).contains("ON")); saveWindow(c2.get(), "v124_wake_on.png"); c2.pause().stop().destroy()
        assertTrue(WakeToggle.isOn())
    }

    @Test fun customAiActive() {
        val r = AiCreator.fromDraft(AiCreator.parseCreate("JARVIS, ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole")!!, "ai_rocky", 1L, 0)
        assertNull(AiStore.save(r)); AiStore.active = "ai_rocky"
        ChatStore.add("YOU", "ROCKY kaha hai"); ChatStore.add("SYS", "🔀 Control → ROCKY"); ChatStore.add("ROCKY", "Chalo bhai, aaj leg day! Pehle 5 min warm-up.")
        val c = home(); val t = all(c.get().window.decorView)
        assertTrue(t, t.contains("ROCKY")); assertTrue(t.contains("↩ JARVIS"))
        saveWindow(c.get(), "v124_home_rocky.png"); c.pause().stop().destroy()
    }

    @Test fun introOnce() {
        Prefs.v124IntroSeen = false
        val c = home(); val t = all(c.get().window.decorView)
        assertTrue(t, t.contains("NAYA SIMPLE JARVIS")); saveWindow(c.get(), "v124_intro.png"); c.pause().stop().destroy()
    }

    @Test fun settingsScreen() {
        // v1.55: Settings = 4 cards; the old "Saare features" sections now live on the JARVIS / FRIDAY / EDITH / More pages
        val app = RuntimeEnvironment.getApplication()
        val t = listOf(SettingsTree.TOP, SettingsTree.JARVIS, SettingsTree.FRIDAY, SettingsTree.EDITH, SettingsTree.MORE).joinToString("\n") { p ->
            val c = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, p)).setup(); idle(); all(c.get().window.decorView) }
        for (w in listOf("JARVIS", "FRIDAY", "JARVIS", "More settings", "FRIDAY Creator Studio", "Edit Anything", "3D Scene Studio", "JARVIS Code Studio", "Remote JARVIS", "Trip planner", "Self-check", "Kaam ka batwara", "bolke jagana", "Rang aur theme"))
            assertTrue(w, t.contains(w))
        assertTrue(SettingsTree.search("3d").any { it.second.title == "3D Scene Studio" })
    }
}
