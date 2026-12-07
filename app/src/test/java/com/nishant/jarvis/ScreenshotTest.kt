package com.nishant.jarvis

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    private fun shot(a: Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(2340, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val f = File("build/screens/$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun screens() {
        Prefs.onboarded = true
        Assistant.addLog("YOU", "YouTube kholo")
        Assistant.addLog("JARVIS", "YouTube khol raha hoon.")
        Assistant.addLog("YOU", "aaj ka mausam kaisa hai")
        Assistant.addLog("JARVIS", "Lucknow mein abhi 27 degree hai, aasman saaf hai.")
        shot(Robolectric.buildActivity(MainActivity::class.java).setup().get(), "main")
        shot(Robolectric.buildActivity(SettingsActivity::class.java).setup().get(), "settings")
        Prefs.onboarded = false
        shot(Robolectric.buildActivity(OnboardingActivity::class.java).setup().get(), "onboarding")
    }
}
