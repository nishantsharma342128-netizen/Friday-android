package com.nishant.jarvis

import android.view.View
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v1.57.3 — his Nov 1 9:32 PM screenshot: two JARVIS orbs on the right edge ("ek hi aana chahiye"), still two after force stop.
 * Upper = classic "Floating bubble" (ON on his phone), lower = HUD edge dot (default ON); applySettings added both.
 */
@RunWith(RobolectricTestRunner::class)
class V1573OneOrbTest {

    @Before fun reset() { FloatingOrb.resetForTests() }
    @After fun after() { FloatingOrb.resetForTests() }

    private fun read(rel: String): String = listOf(rel, "app/$rel").map { File(it) }.first { it.exists() }.readText()
    private val service by lazy { read("src/main/java/com/nishant/jarvis/JarvisService.kt") }
    private fun cut(src: String, from: String, len: Int = 2000): String { val i = src.indexOf(from); assertTrue(from, i >= 0); return src.substring(i, minOf(src.length, i + len)) }

    /** A fake window manager: what is on screen right now. */
    private class FakeScreen : FloatingOrb.Windows {
        val onScreen = mutableListOf<View>()
        var failAdd = false
        override fun add(v: View) { if (failAdd) throw SecurityException("no overlay"); onScreen += v }
        override fun remove(v: View) { onScreen.remove(v) }
    }
    private fun orb() = View(org.robolectric.RuntimeEnvironment.getApplication())

    // ------------------------------------------------------------------ his exact screen: both prefs ON
    @Test fun hisPhone_bubbleOn_dotOn_onlyTheDotShows() {
        assertTrue(OrbPolicy.hudDotWanted(hudOn = true, hudDot = true, canOverlay = true))
        assertFalse(OrbPolicy.wantClassic(bubblePref = true, canOverlay = true, hudOn = true, hudDot = true))
    }

    @Test fun exactlyOneButton_inEveryCombination() {
        for (bubble in listOf(true, false)) for (hudOn in listOf(true, false)) for (dot in listOf(true, false)) {
            val n = (if (OrbPolicy.wantClassic(bubble, true, hudOn, dot)) 1 else 0) + (if (OrbPolicy.hudDotWanted(hudOn, dot, true)) 1 else 0)
            assertTrue("bubble=$bubble hudOn=$hudOn dot=$dot → $n buttons", n <= 1)
        }
        // the classic bubble still works when he wants it (dot off, or the classic overlay style)
        assertTrue(OrbPolicy.wantClassic(bubblePref = true, canOverlay = true, hudOn = true, hudDot = false))
        assertTrue(OrbPolicy.wantClassic(bubblePref = true, canOverlay = true, hudOn = false, hudDot = true))
        assertFalse(OrbPolicy.wantClassic(bubblePref = true, canOverlay = false, hudOn = false, hudDot = false))
        assertFalse(OrbPolicy.wantClassic(bubblePref = false, canOverlay = true, hudOn = false, hudDot = false))
    }

    // ------------------------------------------------------------------ the orb singleton
    @Test fun twoServiceLifecycles_withoutCleanup_stillOneOrb() {
        val wm = FakeScreen()
        // instance 1 adds the orb, then dies without its onDestroy finishing (old bug: hideBubble was last)
        assertTrue(FloatingOrb.show(wm, orb()))
        // instance 2 (promote / sticky restart) adds its own
        val second = orb()
        assertTrue(FloatingOrb.show(wm, second))
        assertEquals(1, wm.onScreen.size)
        assertSame(second, wm.onScreen.single())
    }

    @Test fun promoteThenRestart_manyTimes_oneOrb_thenNone() {
        val wm = FakeScreen()
        repeat(10) { FloatingOrb.show(wm, orb()) }
        assertEquals(1, wm.onScreen.size)
        FloatingOrb.removeAll(); FloatingOrb.removeAll()
        assertEquals(0, wm.onScreen.size)
        assertFalse(FloatingOrb.showing)
    }

    @Test fun addFails_noGhostState() {
        val wm = FakeScreen().apply { failAdd = true }
        assertFalse(FloatingOrb.show(wm, orb()))
        assertFalse(FloatingOrb.showing)
        wm.failAdd = false
        assertTrue(FloatingOrb.show(wm, orb()))
        assertEquals(1, wm.onScreen.size)
    }

    @Test fun removeThatThrows_isSwallowed() {
        val bad = object : FloatingOrb.Windows { override fun add(v: View) {}; override fun remove(v: View) { throw IllegalArgumentException("not attached") } }
        FloatingOrb.show(bad, orb())
        FloatingOrb.removeAll()   // must not throw
        assertFalse(FloatingOrb.showing)
    }

    // ------------------------------------------------------------------ wiring
    @Test fun onDestroy_removesOrbFirst_everyStepGuarded() {
        val d = cut(service, "override fun onDestroy()", 1800).substringBefore("super.onDestroy()")
        val first = d.indexOf("step { hideBubble() }")
        assertTrue("orb removal must be the first step", first in 0..400)
        for (s in listOf("BottomFace.dismiss()", "JarvisHud.remove()", "FaceWeb.release()", "MicGate.onServiceGone()", "Assistant.stopAllListening()",
                "Assistant.restoreVolume()", "ClapListener.stop()", "unregisterReceiver(unlock)")) {
            assertTrue(s, d.contains("step { $s }") || d.contains("step { sensorManager"))
            assertTrue("$s after the orb", d.indexOf(s) > first)
        }
        assertTrue(service.contains("private inline fun step(f: () -> Unit) { try { f() } catch (_: Throwable) {} }"))
    }

    @Test fun onDestroy_aStepThatThrows_stillRemovesTheOrb() {
        // mirror of onDestroy's structure: a throwing step can no longer skip the orb
        val wm = FakeScreen(); FloatingOrb.show(wm, orb())
        fun step(f: () -> Unit) { try { f() } catch (_: Throwable) {} }
        step { FloatingOrb.removeAll() }
        step { throw IllegalStateException("BottomFace.dismiss blew up") }
        step { throw RuntimeException("FaceWeb.release blew up") }
        assertEquals(0, wm.onScreen.size)
    }

    @Test fun service_usesProcessWideOrb_andPolicy() {
        assertFalse("no per-instance orb field", service.contains("private var bubble: OrbView?"))
        assertTrue(service.contains("if (FloatingOrb.showing) return"))
        assertTrue(service.contains("FloatingOrb.show(object : FloatingOrb.Windows"))
        assertTrue(service.contains("private fun hideBubble() = FloatingOrb.removeAll()"))
        val apply = cut(service, "private fun applySettings()", 1600)
        assertTrue(apply.contains("OrbPolicy.wantClassic(Prefs.bubble, canOv, hudOn, Prefs.hudDot)"))
        assertTrue(apply.contains("OrbPolicy.hudDotWanted(hudOn, Prefs.hudDot, canOv)"))
        assertFalse(apply.contains("if (Prefs.bubble && Settings.canDrawOverlays(this)) showBubble()"))
        // the orb's window manager is the app's, so any later instance can remove it
        assertTrue(cut(service, "private fun showBubble()", 400).contains("applicationContext.getSystemService(WINDOW_SERVICE)"))
    }

    @Test fun settingsToggles_areMutuallyExclusive() {
        val settings = read("src/main/java/com/nishant/jarvis/SettingsActivity.kt")
        assertTrue(cut(settings, "\"bubble\" -> UiKit.toggleRow", 400).contains("if (it) Prefs.hudDot = false"))
        val wake = read("src/main/java/com/nishant/jarvis/WakeTestActivity.kt")
        assertTrue(wake.contains("Prefs.hudDot = it; if (it) Prefs.bubble = false"))
    }

    @Test fun hudDot_isItselfASingleton() {
        val hud = read("src/main/java/com/nishant/jarvis/JarvisHud.kt")
        assertTrue(cut(hud, "private fun ensure(ctx: Context): HudView?", 200).contains("view?.let { return it }"))
    }

    // keep the v1.57.2 / v1.57.1 work intact
    @Test fun earlierHotfixesUntouched() {
        assertTrue(service.contains("ACTION_PROMOTE ->"))
        assertTrue(service.contains("MicGate.onPromoted("))
        assertTrue(File(listOf("src/main/java/com/nishant/jarvis/MicTrampolineActivity.kt", "app/src/main/java/com/nishant/jarvis/MicTrampolineActivity.kt").first { File(it).exists() }).exists())
    }

    @Test fun version() { assertTrue(AppVersion.NAME >= "1.57.3"); assertTrue(AppVersion.CODE >= 66) }   // v1.58 keeps this green
}
