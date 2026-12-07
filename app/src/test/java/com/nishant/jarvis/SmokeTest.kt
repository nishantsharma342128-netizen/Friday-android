package com.nishant.jarvis

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmokeTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
        Prefs.onboarded = true
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun mainActivityStarts() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
        c.pause().stop().destroy()
    }

    @Test fun mainActivityListenIntent() {
        val i = android.content.Intent(app, MainActivity::class.java).setAction(MainActivity.ACTION_LISTEN)
        Robolectric.buildActivity(MainActivity::class.java, i).setup()
        idle()
    }

    @Test fun firstRunOpensOnboarding() {
        Prefs.onboarded = false
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        // v1.14.1: skip intents a previous test's delayed handler may have started late (e.g. "YouTube khul raha hai") — flaky by order
        val seen = generateSequence { shadowOf(a).nextStartedActivity }.take(20).toList()
        assertTrue("started=" + seen, seen.any { it.component?.className == OnboardingActivity::class.java.name })
    }

    @Test fun settingsActivityStarts() {
        val c = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        idle()
        c.pause().stop().destroy()
    }

    @Test fun onboardingWalksAllSteps() {
        val c = Robolectric.buildActivity(OnboardingActivity::class.java).setup()
        val a = c.get()
        // press Next/Skip through every step, then finish
        repeat(Perms.steps.size + 1) {
            val root = a.window.decorView
            val btn = findButton(root) { it.startsWith("Next") || it.startsWith("Skip") || it.startsWith("Done") }
            btn?.performClick()
            idle()
        }
        assertTrue(Prefs.onboarded)
    }

    private fun findButton(v: android.view.View, pred: (String) -> Boolean): android.widget.Button? {
        if (v is android.widget.Button && v.visibility == android.view.View.VISIBLE && pred(v.text.toString())) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findButton(v.getChildAt(i), pred)?.let { return it }
        return null
    }

    @Test fun orbDrawsInAllStates() {
        val v = OrbView(app)
        v.layout(0, 0, 600, 600)
        val bmp = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val small = OrbView(app).apply { compact = true; layout(0, 0, 150, 150) }
        small.draw(Canvas(Bitmap.createBitmap(150, 150, Bitmap.Config.ARGB_8888)))
    }

    @Test fun localCommandsDontCrash() {
        val phrases = listOf(
            "time kya hai", "aaj ki date", "battery kitni hai", "torch on karo", "torch off", "volume badhao", "volume 40 percent",
            "awaz band karo", "brightness kam karo", "wifi on karo", "bluetooth kholo", "screenshot lo", "go home", "peeche jao",
            "lock screen", "subah 6 baje alarm laga do", "5 minute ka timer", "youtube kholo", "mummy ko call karo",
            "rahul ko whatsapp pe message bhejo ki hello", "rahul ko whatsapp call karo", "tap send", "scroll down", "type hello",
            "search shoes", "screen pe kya hai", "copy karo", "youtube pe kesariya chalao", "google pe ipl score search karo",
            "who are you", "ruko", "new chat", "alarm laga do", "timer lagao", "so jao"
        )
        for (ph in phrases) {
            Assistant.handleText(ph, fromVoice = false)
            idle()
        }
        assertTrue(Assistant.log.size > phrases.size)
        Assistant.log.forEach { println("LOG ${it.who}: ${it.text}") }
    }

    @Test fun serviceStartsAndStops() {
        val c = Robolectric.buildService(JarvisService::class.java).create().startCommand(0, 1)
        idle()
        assertTrue(JarvisService.running)
        c.destroy()
        assertTrue(!JarvisService.running)
    }

    @Test fun tileAndBoot() {
        val t = Robolectric.buildService(JarvisTileService::class.java).create().get()
        t.onStartListening()
        Prefs.serviceWanted = true
        BootReceiver().onReceive(app, android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED))
    }
}
