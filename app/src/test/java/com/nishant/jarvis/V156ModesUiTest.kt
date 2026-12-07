package com.nishant.jarvis

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.56 Modes on the phone side: screen, editor, picker, settings tree (one place), notification, the real device restore, restart. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V156ModesUiTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun texts(a: Activity) = all(a.window.decorView).filterIsInstance<TextView>().filter { it !is EditText }.map { it.text.toString() }
    private fun idle() = Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun shot(a: Activity, name: String, h: Int = 2300) {
        idle()
        val v: View = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, h)
        val b = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); b.eraseColor(UiKit.BG); v.draw(Canvas(b))
        val f = File("build/v156/$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Before fun init() { Prefs.init(app); JarvisApp.ctx = app; AppCtx.ctx = app; ModesAndroid.kvOverride = null; ModesAndroid.deviceOverride = null
        app.getSharedPreferences("jarvis_v156", 0).edit().clear().commit() }
    @After fun done() { ModesAndroid.kvOverride = null; ModesAndroid.deviceOverride = null }

    @Test fun a_version() {
        assertTrue(AppVersion.CODE >= 62)   // v1.57 moved on; V157GeminiVoiceTest pins the exact version
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
    }

    @Test fun b_modesLiveInExactlyOnePlace_JarvisOwnsThem() {
        assertEquals(FeatureHub.Section.JARVIS, FeatureHub.byId("modes")!!.section)
        assertEquals(SettingsTree.JARVIS, SettingsTree.locate("modes")!!.first.id)
        assertEquals(1, SettingsTree.PAGES.sumOf { p -> p.rows.count { it.target == "modes" } })
        assertEquals(Persona.JARVIS, PersonaOwner.ownerOf("modes"))
        assertEquals(ModesActivity::class.java.name, HomeNav.intent(app, "modes")!!.component!!.className)
        assertNotNull(HomeRegistry.byId("modes"))
        // the JARVIS settings page shows the row and opens the Modes screen
        val a = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, SettingsTree.JARVIS)).setup().get(); idle()
        assertTrue(texts(a).contains("Modes"))
        all(a.window.decorView).first { it.contentDescription == "Modes" && it.isClickable }.performClick()
        assertEquals(ModesActivity::class.java.name, Shadows.shadowOf(a).nextStartedActivity.component!!.className)
    }

    @Test fun c_modesScreen_bigCards_editor_picker() {
        val a = Robolectric.buildActivity(ModesActivity::class.java).setup().get(); idle()
        val t = texts(a)
        for (n in listOf("Coding mode", "Chill mode", "Work mode", "Shoot mode", "Sleep mode", "Game mode")) assertTrue(n, t.contains(n))
        assertEquals(6, all(a.window.decorView).count { (it.contentDescription ?: "").startsWith("On ") })
        assertTrue(all(a.window.decorView).filter { (it.contentDescription ?: "").startsWith("On ") }.all { it.minimumHeight >= UiKit.dp(a, 52) })
        assertTrue(t.contains("➕ Naya mode banao"))
        assertFalse("no Protocol anywhere", t.any { it.contains("protocol", true) })
        shot(a, "list", 2600)
        // edit coding → editor
        all(a.window.decorView).first { it.contentDescription == "Edit Coding mode" }.performClick(); idle()
        val e = texts(a)
        assertTrue(e.any { it.startsWith("✏️ Coding mode") }); assertTrue(e.contains("↺ Default pe reset")); assertTrue(e.contains("➕ Step jodo")); assertTrue(e.contains("💾 Save"))
        assertTrue(e.any { it.contains("JARVIS Code Studio") }); assertTrue(e.contains("ISHA"))
        shot(a, "editor", 3500)
        all(a.window.decorView).filterIsInstance<android.widget.ScrollView>().first().let { it.scrollTo(0, 2600) }
        shot(a, "editor_steps", 3500)
        all(a.window.decorView).first { it.contentDescription == "Step jodo" }.performClick(); idle()
        all(a.window.decorView).filterIsInstance<android.widget.ScrollView>().first().scrollTo(0, 0)
        val p = texts(a)
        assertTrue(p.contains("➕ Step chuno")); for (k in Modes.Kind.values()) assertTrue(k.label, p.contains(k.label))
        shot(a, "picker", 2700)
    }

    @Test fun d_newModeFromTheScreen_persists() {
        val a = Robolectric.buildActivity(ModesActivity::class.java, Intent(app, ModesActivity::class.java).putExtra(ModesActivity.EXTRA_EDIT, "new")).setup().get(); idle()
        all(a.window.decorView).filterIsInstance<EditText>().first().setText("Gym")
        all(a.window.decorView).first { it.contentDescription == "Step jodo" }.performClick(); idle()
        all(a.window.decorView).first { it.contentDescription == "Torch" && it.isClickable }.performClick(); idle()
        try { android.app.AlertDialog::class.java; org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss() } catch (_: Throwable) {}
        all(a.window.decorView).first { it.contentDescription == "Save" }.performClick(); idle()
        val st = ModesAndroid.store(app)
        val gym = st.all().first { it.name == "Gym" }
        assertEquals(listOf(Modes.Kind.TORCH), gym.steps.map { it.kind })
        assertTrue(texts(a).contains("Gym mode"))
        assertEquals(gym, Modes.Store(ModesAndroid.PrefsKV(app)).byId(gym.id))   // a new process reads the same prefs
    }

    @Test fun e_realDevice_dndRingerVolume_restoreOnOff_notificationWithBandKaro() {
        val nm = app.getSystemService(NotificationManager::class.java)
        Shadows.shadowOf(nm).setNotificationPolicyAccessGranted(true)
        val am = app.getSystemService(AudioManager::class.java)
        am.ringerMode = AudioManager.RINGER_MODE_NORMAL; am.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        Prefs.persona = Persona.JARVIS
        val m = Modes.Mode("c_t", "Test", "⚡", Modes.C_SHOOT, Persona.FRIDAY, Modes.KEEP, listOf(Modes.Step(Modes.Kind.DND, "on"), Modes.Step(Modes.Kind.RINGER, "silent"), Modes.Step(Modes.Kind.VOLUME, "0")))
        val rep = ModesAndroid.start(app, m, ActionSource.BUTTON)!!; idle()
        assertEquals(3, rep.okCount)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
        assertEquals(AudioManager.RINGER_MODE_SILENT, am.ringerMode); assertEquals(0, am.getStreamVolume(AudioManager.STREAM_MUSIC)); assertEquals(Persona.EDITH, Prefs.persona)   // v2.1: one assistant
        assertEquals("⚡ TEST MODE", ModesAndroid.chipCache())
        val n = Shadows.shadowOf(nm).allNotifications.firstOrNull { it.extras.getString("android.title") == "⚡ TEST MODE" }
        assertNotNull(n); assertTrue(n!!.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("✋ Band karo", n.actions.single().title.toString())
        // "Band karo" from the notification (receiver) → everything back
        ModeOffReceiver().onReceive(app, Intent(ModesAndroid.ACTION_OFF)); idle()
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        assertEquals(AudioManager.RINGER_MODE_NORMAL, am.ringerMode); assertEquals(5, am.getStreamVolume(AudioManager.STREAM_MUSIC)); assertEquals(Persona.EDITH, Prefs.persona)   // v2.1: JARVIS is ISHA
        assertNull(ModesAndroid.active(app)); assertNull(ModesAndroid.chipCache())
        assertTrue(Shadows.shadowOf(nm).allNotifications.none { it.extras.getString("android.title") == "⚡ TEST MODE" })
    }

    @Test fun f_noPermission_stepSkippedWithALine_restContinue() {
        Shadows.shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationPolicyAccessGranted(false)
        val dev = PhoneDevice(app)
        val m = Modes.builtin("sleep")!!
        val r = dev.run(m.steps[0], m)
        assertFalse(r.ok); assertEquals("dnd", r.perm); assertTrue(r.line.contains("skip") && r.line.contains("DND permission"))
        val alarm = dev.run(m.steps[3], m); assertTrue(alarm.ok)
        val say = dev.run(m.steps[4], m); assertTrue(say.ok)
    }

    @Test fun g_voiceThroughTheApp_andRestart() {
        ModesAndroid.deviceOverride = V156ModesTest.FakeDevice()
        assertTrue(ModesAndroid.handleVoice(app, "Jarvis coding mode chalu karo")); idle()
        assertEquals("coding", ModesAndroid.store(app).activeId())
        assertFalse(ModesAndroid.handleVoice(app, "masti mode on"))
        assertFalse(ModesAndroid.handleVoice(app, "torch on karo"))
        assertTrue(ModesAndroid.handleVoice(app, "kaunsa mode chal raha hai"))
        // restart: a brand-new store over the same prefs still knows
        assertEquals("💻 CODING MODE", Modes.Store(ModesAndroid.PrefsKV(app)).active()!!.chip)
        assertTrue(ModesAndroid.handleVoice(app, "mode band karo")); idle()
        assertNull(Modes.Store(ModesAndroid.PrefsKV(app)).activeId())
        // CommandParser keeps old meanings
        assertTrue(CommandParser.parse("sleep mode") is Cmd.Sleep)
    }

    @Test fun h_activeChipShot() {
        ModesAndroid.deviceOverride = V156ModesTest.FakeDevice()
        ModesAndroid.start(app, ModesAndroid.store(app).byId("coding")!!, ActionSource.BUTTON); idle()
        val a = Robolectric.buildActivity(ModesActivity::class.java).setup().get(); idle()
        assertTrue(texts(a).any { it.contains("💻 CODING MODE chalu hai") }); assertTrue(texts(a).contains("● CHALU")); assertTrue(texts(a).contains("✋ Band karo"))
        shot(a, "active", 1500)
        // the home row + overlay badge, built with the same style values MainActivity / JarvisHud use (offscreen render, not a phone screenshot)
        val m = ModesAndroid.active(app)!!
        assertEquals("💻 CODING MODE", ModesAndroid.chipCache())
        val row = android.widget.LinearLayout(a).apply { orientation = android.widget.LinearLayout.HORIZONTAL; setPadding(UiKit.dp(a, 12), UiKit.dp(a, 10), UiKit.dp(a, 12), UiKit.dp(a, 10)); setBackgroundColor(UiKit.BG) }
        row.addView(TextView(a).apply { text = "🎛️ Modes"; textSize = 15f; gravity = android.view.Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(HomeLook.text)
            setPadding(UiKit.dp(a, 14), 0, UiKit.dp(a, 14), 0); background = UiKit.bg(a, HomeLook.surface, 22, HomeLook.stroke, 1f) }, android.widget.LinearLayout.LayoutParams(-2, UiKit.dp(a, 44)).apply { marginEnd = UiKit.dp(a, 8) })
        row.addView(TextView(a).apply { text = m.chip + "  ✕"; textSize = 14f; gravity = android.view.Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(0xFF000000.toInt())
            setPadding(UiKit.dp(a, 12), 0, UiKit.dp(a, 12), 0); background = UiKit.bg(a, m.color, 22) }, android.widget.LinearLayout.LayoutParams(-2, UiKit.dp(a, 44)))
        row.addView(TextView(a).apply { text = ModesAndroid.chipCache(); textSize = 11f; setTextColor(0xFF8FB3B8.toInt()); setPadding(UiKit.dp(a, 8), UiKit.dp(a, 3), UiKit.dp(a, 8), UiKit.dp(a, 3))
            background = UiKit.bg(a, 0x2204717F, 10, 0x5504717F, 1f) }, android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginStart = UiKit.dp(a, 16); gravity = android.view.Gravity.CENTER_VERTICAL })
        row.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); row.layout(0, 0, 1080, row.measuredHeight)
        val b = Bitmap.createBitmap(1080, row.measuredHeight, Bitmap.Config.ARGB_8888); b.eraseColor(UiKit.BG); row.draw(Canvas(b))
        FileOutputStream(File("build/v156/chip.png").also { it.parentFile?.mkdirs() }).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ModesAndroid.stop(app, speak = false)
    }
}
