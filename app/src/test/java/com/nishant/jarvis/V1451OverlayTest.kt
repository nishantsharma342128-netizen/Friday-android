package com.nishant.jarvis

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Looper
import android.service.voice.VoiceInteractionSession
import android.view.View
import android.widget.FrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.io.File
import java.io.FileOutputStream

/** v1.45.1: every way to call JARVIS shows the Iron Man HUD unless he picked the classic character himself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V1451OverlayTest {
    private val app: Application = org.robolectric.RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app
        Prefs.overlayStyle = "hud"
        DeskBuddyAndroid.setPowerButton(app, false)   // v1.66: pins the old assist HUD; power button → ISHA Desk Buddy (default ON) is V166DeskBuddyTest.powerButtonOpensBuddy
        ShadowSettings.setCanDrawOverlays(true); shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        OverlayEntry.lockedOverride = false; OverlayEntry.canOverlayOverride = null; OverlayEntry.resetForTests()
        JarvisHud.remove(); JarvisHud.hiddenByUser = false; idle()
    }
    @After fun tearDown() { JarvisHud.remove(); OverlayEntry.lockedOverride = null; OverlayEntry.canOverlayOverride = null; Prefs.overlayStyle = "hud"; idle() }

    private fun tap(v: View) {
        val t = android.os.SystemClock.uptimeMillis()
        val d = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 20f, 20f, 0)
        val u = android.view.MotionEvent.obtain(t, t + 80, android.view.MotionEvent.ACTION_UP, 20f, 20f, 0)
        v.dispatchTouchEvent(d); v.dispatchTouchEvent(u); d.recycle(); u.recycle()
    }

    /** His 3:36 PM description: "ek bhot chota ORB tha jispe click karke ek window open hota tha". */
    @Test fun tinyOrbAlwaysThereTapOpensWindowAnswerGoesBackToOrb() {
        assertTrue(Prefs.hudDot)
        // service on → the tiny orb sits on the screen edge
        Robolectric.buildService(JarvisService::class.java, Intent(app, JarvisService::class.java)).create().startCommand(0, 1); idle()
        assertTrue("orb after service start", JarvisHud.dotShowing)
        val orb = JarvisHud.viewForTests!!
        // tap the orb → the HUD window opens (and listens)
        tap(orb); idle()
        assertTrue("tap opens the window", JarvisHud.expanded); assertFalse(orb.dotMode); org.junit.Assert.assertSame(orb, JarvisHud.viewForTests)
        // answer finished → back to the tiny orb (not removed, never the character)
        JarvisHud.collapse(); idle()
        assertTrue("collapses back to the orb", JarvisHud.dotShowing); org.junit.Assert.assertSame(orb, JarvisHud.viewForTests); assertNull(AssistOverlay.current)
        // home long-press while the orb is up → the SAME orb opens into the window
        val s = session(VoiceInteractionSession.SHOW_WITH_ASSIST)
        assertEquals(OverlayEntry.Look.HUD, s.look); assertTrue(JarvisHud.expanded); org.junit.Assert.assertSame(orb, JarvisHud.viewForTests)
        JarvisHud.collapse(); idle(); assertTrue(JarvisHud.dotShowing)
        // lock-screen assist borrows the panel into its own window, then the orb comes back
        OverlayEntry.lockedOverride = true
        val ls = session(0); assertTrue(JarvisHud.embedded); ls.onHide(); idle()
        OverlayEntry.lockedOverride = false
        assertTrue("orb back after lock-screen assist", JarvisHud.dotShowing)
    }

    private fun assertHud(where: String) {
        idle()
        assertEquals(where, OverlayEntry.Look.HUD, OverlayEntry.lastLook)
        assertTrue("$where: HUD up", JarvisHud.expanded)
        assertNull("$where: no character host", AssistOverlay.current)
    }
    private fun runListenService(i: Intent) {
        assertEquals(JarvisService.ACTION_LISTEN, i.action)
        Robolectric.buildService(JarvisService::class.java, i).create().startCommand(0, 1)
    }
    private fun listenFromTrampoline(i: Intent) {
        Robolectric.buildActivity(HfListenActivity::class.java, i).setup()
        val svc = generateSequence { shadowOf(app).nextStartedService }.toList().first { it.action == JarvisService.ACTION_LISTEN }
        runListenService(svc)
    }

    @Test fun ruleIsHudUnlessClassicPicked() {
        assertEquals(OverlayEntry.Look.HUD, OverlayEntry.decide("hud", canOverlay = true, locked = false))
        assertEquals(OverlayEntry.Look.HUD, OverlayEntry.decide("", canOverlay = true, locked = false))
        assertEquals(OverlayEntry.Look.HUD_IN_WINDOW, OverlayEntry.decide("hud", canOverlay = true, locked = true))
        assertEquals(OverlayEntry.Look.HUD_IN_WINDOW, OverlayEntry.decide("hud", canOverlay = false, locked = false))
        assertEquals(OverlayEntry.Look.CLASSIC, OverlayEntry.decide("classic", canOverlay = true, locked = false))
        assertEquals("hud", Prefs.overlayStyle); assertTrue(BottomFace.hudOn())
    }

    @Test fun migrationRestoresHudUnlessHePicked() {
        Prefs.overlayStyle = "classic"; Prefs.overlayStylePicked = false; clearMigrated()
        Prefs.migrateV1451(); assertEquals("hud", Prefs.overlayStyle)
        Prefs.migrateV1451(); assertEquals("hud", Prefs.overlayStyle)   // one-time
        Prefs.pickOverlayStyle("classic"); clearMigrated()
        Prefs.migrateV1451(); assertEquals("classic", Prefs.overlayStyle); assertTrue(Prefs.overlayStylePicked)
    }
    private fun clearMigrated() {
        // Prefs keeps its own SharedPreferences file; clear the flag through a fresh migration key read
        val f = Prefs::class.java.getDeclaredField("sp").apply { isAccessible = true }
        (f.get(Prefs) as android.content.SharedPreferences).edit().remove("v1451_migrated").commit()
    }

    @Test fun wakeWordShowsHud() {
        BottomFace.onWake(WakeWord.Hit(Persona.JARVIS, "", "jarvis", 0), listen = false)
        assertHud("wake word")
    }

    @Test fun quickTileShowsHud() {
        Robolectric.buildService(JarvisTileService::class.java).create().get().onClick(); idle()
        listenFromTrampoline(shadowOf(app).nextStartedActivity)
        assertHud("quick tile")
    }

    @Test fun launcherShortcutShowsHud() {
        listenFromTrampoline(Intent("com.nishant.jarvis.HF_LISTEN").setClassName(app, HfListenActivity::class.java.name))
        assertHud("launcher shortcut")
    }

    @Test fun widgetMicShowsHud() {
        val v = HfWidget.views(app, false).apply(app, FrameLayout(app))
        v.findViewById<View>(R.id.hf_mic).performClick(); idle()
        listenFromTrampoline(shadowOf(app).nextStartedActivity)
        assertHud("widget mic")
    }

    @Test fun notificationListenShowsHud() {
        runListenService(Intent(app, JarvisService::class.java).setAction(JarvisService.ACTION_LISTEN))
        assertHud("notification Listen")
    }

    @Test fun clapShakeWakeShowsHud() {
        MainActivityVisible.visible = false
        PowerPack.runGesture(app, "wake", "", "shake")
        assertHud("shake / clap")
    }

    private fun session(flags: Int): JarvisSession {
        val s = JarvisSession(app); s.onCreateContentView(); s.onShow(null, flags); idle(); return s
    }

    @Test fun assistGestureShowsHudAndNoCharacter() {
        val s = session(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE)
        assertEquals(OverlayEntry.Look.HUD, s.look); assertEquals("assist", OverlayEntry.lastEntry)
        assertHud("assist gesture (home long-press)")
        assertTrue(WakeLog.events().any { it.heard.contains("assistant gesture") })
        // screen text still arrives after the HUD is up (and closes the empty window right after)
        s.onHandleAssist(null, null, null); idle()
        assertHud("assist gesture after screen data")
    }

    @Test fun sideKeyShowsHud() {
        val s = session(0)
        assertEquals(OverlayEntry.Look.HUD, s.look)
        assertHud("side key")
    }

    @Test fun lockScreenAssistShowsHudInsideItsWindow() {
        OverlayEntry.lockedOverride = true
        val s = session(VoiceInteractionSession.SHOW_SOURCE_ASSIST_GESTURE)
        assertEquals(OverlayEntry.Look.HUD_IN_WINDOW, s.look)
        assertTrue(JarvisHud.embedded && JarvisHud.expanded); assertNull(AssistOverlay.current)
        assertTrue(OverlayEntry.lastLook != OverlayEntry.Look.CLASSIC)
        s.onHide(); idle()
        assertFalse(JarvisHud.embedded)
    }

    @Test fun noOverlayPermissionAssistStillHud() {
        OverlayEntry.canOverlayOverride = false
        val s = session(VoiceInteractionSession.SHOW_WITH_ASSIST)
        assertEquals(OverlayEntry.Look.HUD_IN_WINDOW, s.look); assertNull(AssistOverlay.current)
    }

    @Test fun assistActivityFallbackShowsHud() {
        val a = Robolectric.buildActivity(AssistActivity::class.java, Intent(Intent.ACTION_ASSIST)).setup().get()
        assertEquals(OverlayEntry.Look.HUD, a.look); assertTrue(a.isFinishing); assertHud("ASSIST activity")
        JarvisHud.remove(); idle()
        OverlayEntry.lockedOverride = true
        val b = Robolectric.buildActivity(AssistActivity::class.java, Intent(Intent.ACTION_ASSIST)).setup().get()
        assertEquals(OverlayEntry.Look.HUD_IN_WINDOW, b.look); assertTrue(JarvisHud.embedded); assertNull(AssistOverlay.current)
    }

    @Test fun characterOnlyWhenHePicksIt() {
        Prefs.pickOverlayStyle("classic")
        val s = session(VoiceInteractionSession.SHOW_WITH_ASSIST)
        assertEquals(OverlayEntry.Look.CLASSIC, s.look); assertTrue(AssistOverlay.current != null)
        s.onHide(); idle()
        Prefs.pickOverlayStyle("hud")
        assertEquals(OverlayEntry.Look.HUD, session(0).look)
    }

}

/** Render (native graphics, like V134ScreensTest): what the home long-press shows now. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class V1451RenderTest {
    private val app: Application = org.robolectric.RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    @Before fun setUp() { Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.overlayStyle = "hud"; JarvisHud.remove(); DeskBuddyAndroid.setPowerButton(app, false) }   // v1.66: old assist HUD pinned
    @After fun tearDown() { JarvisHud.remove(); OverlayEntry.lockedOverride = null; idle() }
    // ---- render: what the home long-press shows now (HUD panel listening) + where it goes after the reply (edge orb)
    @Test fun renderAssistHud() {
        val W = 720; val H = 1280
        OverlayEntry.lockedOverride = true   // embedded host = the same HudView the overlay uses, but drawable here
        val s = JarvisSession(app); val host = s.onCreateContentView() as FrameLayout; s.onShow(null, 0); idle()
        val hv = host.getChildAt(0) as HudView
        hv.orb.animate = false; hv.dotOrb.animate = false
        val t0 = 2_000_000L
        hv.clock = { t0 }; hv.orb.clock = { t0 }; hv.dotOrb.clock = { t0 }
        hv.applyPersona(Persona.JARVIS); hv.stateSource = { JState.LISTENING }; hv.rmsSource = { 0.45f }
        hv.setChips(HudCore.chips(HudCore.ChipCtx(15, Persona.JARVIS, recent = listOf("whatsapp kholo"))))
        hv.clearTexts(); hv.greet(HudCore.greeting(15, "Nishant"), t0 - 1500); hv.heard("youtube pe lofi chalao"); repeat(8) { hv.tick(t0 + it * 16) }
        val out = Bitmap.createBitmap(W * 2 + 30, H, Bitmap.Config.ARGB_8888); val c = Canvas(out); c.drawColor(Color.BLACK)
        fun home(dx: Float) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            c.save(); c.translate(dx, 0f); c.clipRect(0f, 0f, W.toFloat(), H.toFloat())
            p.shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), intArrayOf(0xFF0B1E2A.toInt(), 0xFF0A343F.toInt(), 0xFF2A1A3F.toInt()), null, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p); p.shader = null
            p.shader = RadialGradient(W * 0.75f, H * 0.25f, 420f, 0x5504717F, 0x0004717F, Shader.TileMode.CLAMP); c.drawCircle(W * 0.75f, H * 0.25f, 420f, p); p.shader = null
            p.color = Color.WHITE; p.textSize = 120f; c.drawText("3:52", 60f, 230f, p); p.textSize = 30f; p.color = 0xCCFFFFFF.toInt(); c.drawText("Saturday, 31 October", 66f, 280f, p)
            val cols = intArrayOf(0xFF25D366.toInt(), 0xFFFF0033.toInt(), 0xFFE1306C.toInt(), 0xFF2D8CFF.toInt(), 0xFFFA963D.toInt(), 0xFF04717F.toInt(), 0xFF7C3AED.toInt(), 0xFFFDE500.toInt())
            for (i in 0 until 8) { val x = 70f + (i % 4) * 160f; val y = 560f + (i / 4) * 180f; p.color = cols[i]; c.drawRoundRect(x, y, x + 104f, y + 104f, 30f, 30f, p) }
            c.restore()
        }
        fun caption(dx: Float, t: String) { val p = Paint(Paint.ANTI_ALIAS_FLAG); p.color = 0xCC000000.toInt(); c.drawRoundRect(dx + 24f, 330f, dx + W - 24f, 420f, 22f, 22f, p); p.color = HudCore.YELLOW; p.textSize = 28f; p.typeface = Typeface.DEFAULT_BOLD; val tw = p.measureText(t); c.drawText(t, dx + (W - tw) / 2, 386f, p) }
        home(0f)
        val dot = HudView(app).also { it.orb.animate = false; it.dotOrb.animate = false; it.clock = { t0 }; it.orb.clock = { t0 }; it.dotOrb.clock = { t0 } }
        dot.applyPersona(Persona.JARVIS); dot.stateSource = { JState.WAKE }; dot.setDot(true); dot.tick(t0)
        val sz = 112; dot.measure(View.MeasureSpec.makeMeasureSpec(sz, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(sz, View.MeasureSpec.EXACTLY)); dot.layout(0, 0, sz, sz)
        c.save(); c.translate(W - sz + sz / 4f, H * 0.42f); dot.draw(c); c.restore()
        caption(0f, "Chhota orb hamesha kinare pe")
        val dx = W + 30f; home(dx)
        val w = W - 40
        hv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); hv.layout(0, 0, w, hv.measuredHeight)
        c.save(); c.translate(dx + 20f, H - 110f - hv.measuredHeight); hv.draw(c); c.restore()
        caption(dx, "Orb tap / home lamba dabao → window + sunna")
        assertTrue(hv.measuredHeight > 100)
        val f = File("/home/user/tab/files/v1451_assist_hud.jpg").let { if (it.parentFile?.exists() == true) it else File("build/v1451_assist_hud.jpg") }
        FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        s.onHide()
    }
}
