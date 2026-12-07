package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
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
class V118ScreensTest {
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { all(v.getChildAt(it)) } else ""
    @Test fun remoteHelpRendered() {
        val a = Robolectric.buildActivity(RemoteHelpActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val text = all(a.window.decorView)
        assertTrue(text, text.contains("FRIDAY ek reel ka hook likh"))
        assertTrue(text, text.contains("ISHA python code likh"))
        assertTrue(text, text.contains("IND NZ score"))
        assertTrue(text, text.contains("PIN"))
        val v = a.window.decorView; val w = 1080; val h = 2340
        repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h) }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
        val path = File("build/screens/v118_remote_help.png"); path.parentFile?.mkdirs(); FileOutputStream(path).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        a.finish()
    }
}
