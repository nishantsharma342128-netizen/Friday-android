package com.nishant.jarvis

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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

/** v1.11 screens (real Robolectric renders, 1080x2340 like his M06) + the new sprite faces. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V111ScreensTest {
    private fun save(b: Bitmap, name: String) {
        val f = File("build/screens/$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun shot(a: Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(2340, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); save(b, name)
    }

    @Test fun screens() {
        Prefs.onboarded = true; Prefs.introSeen = true
        shot(Robolectric.buildActivity(MainActivity::class.java).setup().get(), "v111_home")
        shot(Robolectric.buildActivity(SettingsActivity::class.java).setup().get(), "v111_settings")
        Prefs.onboarded = false; Prefs.introSeen = false
        shot(Robolectric.buildActivity(OnboardingActivity::class.java).setup().get(), "v111_intro")
        Prefs.onboarded = true; Prefs.introSeen = true
        try { shot(Robolectric.buildActivity(AutoEditActivity::class.java).setup().get(), "v111_editor_step1") } catch (e: Throwable) { println("editor shot: $e") }
    }

    @Test fun spriteFaces_assetsAndVisemes() {
        val ctx = RuntimeEnvironment.getApplication()
        for (p in listOf(Persona.JARVIS, Persona.FRIDAY)) for (f in FaceSprites.FRAMES) assertNotNull("$p/$f", FaceSprites.bitmap(ctx, p, f))
        assertEquals("m_a", FaceSprites.frameFor('A')); assertEquals("m_o", FaceSprites.frameFor('U')); assertEquals("base", FaceSprites.frameFor('M'))
        val seq = FaceSprites.parse(LipSync.toJson(listOf('A' to 100, 'M' to 80, 'O' to 120)))
        assertEquals(3, seq.size)
        assertEquals('A', FaceSprites.at(seq, 50)); assertEquals('M', FaceSprites.at(seq, 150)); assertEquals('O', FaceSprites.at(seq, 290)); assertEquals(null, FaceSprites.at(seq, 400))
        assertFalse(FaceSprites.blinking(1000)); assertTrue(FaceSprites.blinking(2850))
        // render both personas mid-word for the notes
        for ((p, name) in listOf(Persona.JARVIS to "v111_face_jarvis", Persona.FRIDAY to "v111_face_friday")) {
            val v = SpriteFaceView(ctx); v.persona = p
            v.speak(LipSync.toJson(listOf('A' to 5000)), true)
            assertEquals("m_a", v.currentFrame())
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 600, 600)
            val b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888); Canvas(b).drawColor(0xFF0B0F14.toInt()); v.draw(Canvas(b)); save(b, name)
        }
    }
}
