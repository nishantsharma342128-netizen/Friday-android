package com.nishant.jarvis

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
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
class V14ScreenshotTest {
    private fun shot(v: View, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF1B2330.toInt())
        v.draw(Canvas(b))
        val f = File("build/screens/$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun screens() {
        Prefs.onboarded = true
        val e = Robolectric.buildActivity(AutoEditActivity::class.java).setup().get()
        shot(e.window.decorView, "v14_editor")
        Persona.set(Persona.FRIDAY)
        val m = Robolectric.buildActivity(MainActivity::class.java).setup().resume().get()
        Assistant.addLog("YOU", "Friday, shorts bana do")
        Assistant.addLog("FRIDAY", "Haan boss, Friday here. Raw video chuno.")
        shot(m.window.decorView, "v14_main_friday")
        Persona.set(Persona.JARVIS)
        val a = Robolectric.buildActivity(AssistActivity::class.java).setup().resume().get()
        Assistant.addLog("YOU", "is screen pe kya hai")
        Assistant.addLog("JARVIS", "Screen pe aapka WhatsApp chat khula hai, Rahul ne kal ka plan poocha hai.")
        shot(a.window.decorView, "v14_assist_overlay")
    }
}
