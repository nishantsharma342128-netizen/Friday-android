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

/** v1.26 renders → app/build/screens/v126_*.png (radar shell + HUD, chat cards, designer tabs, Music Doctor). The globe/3D themselves are WebView → rendered on the box with Chrome. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V126ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { if (v.getChildAt(it).visibility == View.VISIBLE) all(v.getChildAt(it)) else "" } else ""
    private fun scrolls(v: View): List<ScrollView> = (if (v is ScrollView) listOf(v) else emptyList()) + (if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList())
    private fun png(b: Bitmap, name: String) { val f = File("build/screens/$name"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun saveWindow(a: android.app.Activity, name: String, w: Int = 1080, h: Int = 2340, bottom: Boolean = false) {
        idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        if (bottom) scrolls(v).forEach { it.scrollTo(0, 100000) }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(HomeLook.bg); v.draw(c); png(b, name)
    }
    private fun fx(n: String) = File("src/test/resources/radar/$n").readText()

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = "test-key"
        Prefs.lookJson = ""; HomeLook.reload(); Prefs.serviceWanted = false; Prefs.faceMode = false; Prefs.characterMode = false
        Prefs.persona = Persona.JARVIS; Prefs.greeting = false; Prefs.listenOnOpen = false
        File(app.filesDir, "home_chat/chat.json").delete(); ChatStore.reinit(app)
        File(app.filesDir, "music/music.json").delete(); MusicStore.reinit(app); MusicPlayer.debugReset(); MusicDoctor.clear()
        RadarActivity.liveWeb = false; DesignActivity.liveWeb = false
        RadarNet.http = { u -> when { u == RadarNet.ISS -> fx("iss_wheretheiss.json"); u.contains("4.5_day") -> fx("usgs_day.json"); u.contains("4.5_week") -> fx("usgs_week.json"); else -> null } }
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.POST_NOTIFICATIONS)
    }
    @After fun tearDown() { RadarActivity.liveWeb = true; DesignActivity.liveWeb = true; RadarNet.http = { u -> RadarNet.get(u) }; HomeLook.look = ThemeCmd.Look() }

    @Test fun radarShellWithHud() {
        val c = Robolectric.buildActivity(RadarActivity::class.java).setup(); val a = c.get()
        a.showIss(RadarParse.wheretheiss(fx("iss_wheretheiss.json")), 28.6 to 77.2)
        a.showQuakes(RadarParse.usgs(fx("usgs_day.json"))); idle()
        val t = all(a.window.decorView)
        for (w in listOf("🌍 Orbital Radar", "24 ghante", "Lite", "🛰️ ISS", "Indian Ocean ke upar", "Bhukamp M4.5+ (24 ghante): 29", "Sabse bada: M6.4 Easter Island", "IST")) assertTrue(w, t.contains(w))
        saveWindow(a, "v126_radar_shell.png")
        c.pause().stop().destroy()
    }

    @Test fun chatWithRadarAndDesignCards() {
        ChatStore.add("YOU", "JARVIS, radar khol")
        ChatStore.card(ChatLog.Card(ChatLog.Kind.RADAR, "radar:1", "🌍 Orbital Radar", "Live ISS + duniya ke bhukamp", "radar", ""), "JARVIS")
        ChatStore.add("JARVIS", "🌍 " + RadarText.summary(RadarParse.wheretheiss(fx("iss_wheretheiss.json")), RadarParse.usgs(fx("usgs_day.json")), false))
        ChatStore.add("YOU", "ISHA, robotic arm design kar")
        val d = DesignTemplates.build("arm")
        ChatStore.card(ChatLog.Card(ChatLog.Kind.DESIGN, "design:1", "${d.emoji} ${d.title}", DesignText.sub(d), DesignStore.encode(d), ""), "ISHA")
        ChatStore.add("ISHA", DesignText.say(d))
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); idle(); val a = c.get()
        val t = all(a.window.decorView)
        for (w in listOf("🌍 Kholo", "Orbital Radar", "🧊 3D", "🔌 Wiring", "💻 Code", "4-DOF Robotic Arm")) assertTrue(w, t.contains(w))
        saveWindow(a, "v126_chat_cards.png", bottom = true)
        c.pause().stop().destroy()
    }

    @Test fun designerTabs() {
        DesignStore.save(app, DesignTemplates.build("arm"))
        val c = Robolectric.buildActivity(DesignActivity::class.java).setup(); val a = c.get(); idle()
        assertTrue(all(a.window.decorView).contains("4-DOF Robotic Arm"))
        saveWindow(a, "v126_design_3d_shell.png")
        a.show("code"); idle(); val code = all(a.window.decorView)
        assertTrue(code.contains("✅ Pin check")); assertTrue(code.contains("const int PIN_BASE = 13;")); assertTrue(code.contains("ESP32Servo"))
        saveWindow(a, "v126_design_code.png")
        a.show("parts"); idle(); val parts = all(a.window.decorView)
        assertTrue(parts.contains("MG90S")); assertTrue(parts.contains("Kul (approx, estimate)")); assertTrue(parts.contains("⚠️ 5V servo rail"))
        saveWindow(a, "v126_design_parts.png")
        a.show("wiring"); idle(); assertTrue(all(a.window.decorView).contains("COMMON GROUND"))
        saveWindow(a, "v126_design_wiring_list.png")
        a.show("guide"); idle(); assertTrue(all(a.window.decorView).contains("Safety"))
        a.show("stl"); idle(); assertTrue(all(a.window.decorView).contains("STL save ho gayi"))
        saveWindow(a, "v126_design_stl.png")
        val car = DesignTemplates.build("car"); a.refresh(car); a.show("parts"); idle()
        assertTrue(all(a.window.decorView).contains("L298N"))
        saveWindow(a, "v126_design_car_parts.png")
        c.pause().stop().destroy()
    }

    @Test fun musicDoctor() {
        MusicDoctor.lastMode = "embed"; MusicDoctor.lastTitle = "Lag Ja Gale Se Phir"; MusicDoctor.lastHttp = 403
        listOf(MusicDoctor.Try("IOS", false, "OK · test-read HTTP 403"), MusicDoctor.Try("ANDROID_VR", false, "LOGIN_REQUIRED (Sign in to confirm…)"),
            MusicDoctor.Try("NEWPIPE", false, "SignInConfirmNotBotException"), MusicDoctor.Try("INVIDIOUS", true, "yt.chocolatemoo53.com ✓")).forEach { MusicDoctor.log(it) }
        val c = Robolectric.buildActivity(MusicSettingsActivity::class.java).setup(); idle(); val a = c.get()
        val t = all(a.window.decorView)
        for (w in listOf("MUSIC DOCTOR", "YouTube player", "HTTP status: 403", "❌ IOS", "✅ INVIDIOUS", "Battery")) assertTrue(w, t.contains(w))
        saveWindow(a, "v126_music_doctor.png")
        c.pause().stop().destroy()
    }

    /** Data for the box-side Chrome renders of the 3D designer (build/screens/design_*.json). */
    @Test fun dumpDesignsForBoxRenders() {
        val arm = DesignTemplates.build("arm"); val car = DesignTemplates.build("car"); val arm5 = DesignMods.apply(arm, "isme ek servo aur jod")!!.first
        for ((n, d) in listOf("arm" to arm, "car" to car, "arm5" to arm5, "plant" to DesignTemplates.build("plant"))) {
            File("build/screens/design_$n.json").writeText(org.json.JSONObject().put("json", DesignModel.json(d)).put("title", d.title).toString())
            File("build/screens/design_$n.svg").writeText(DesignSvg.render(d))
            File("build/screens/design_$n.ino").writeText(d.code)
            File("build/screens/design_$n.stl").writeBytes(Stl.binary(d.solids, d.title))
        }
        assertTrue(File("build/screens/design_arm.json").length() > 500)
    }

    @Test fun toolsHasRadarAndDesigner() {
        val c = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, SettingsTree.JARVIS)).setup(); idle(); val a = c.get()
        assertTrue(all(a.window.decorView).contains("Orbital Radar")); assertTrue(SettingsTree.search("radar").isNotEmpty())   // v1.55
        saveWindow(a, "v126_settings_radar_row.png")
        assertNotNull(HomeNav.intent(app, "radar")); assertNotNull(HomeNav.intent(app, "designer"))
        c.pause().stop().destroy()
    }
}
