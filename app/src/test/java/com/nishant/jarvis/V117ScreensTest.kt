package com.nishant.jarvis

import android.app.Activity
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V117ScreensTest {
    private fun shot(a: Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView; val w = 1080; val h = 2340
        repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h) }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
        val path = File("build/screens/v117_$name.png"); path.parentFile?.mkdirs(); FileOutputStream(path).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { all(v.getChildAt(it)) } else ""
    @Test fun remoteSetupRender() {
        val c = RuntimeEnvironment.getApplication(); Prefs.init(c); RemoteState.setOn(c, false)
        val a = Robolectric.buildActivity(RemoteActivity::class.java).setup().get(); shot(a, "setup")
        val t = all(a.window.decorView); assertTrue(t, t.contains("Secret PIN")); assertTrue(t.contains("Test karo")); assertTrue(t.contains("OFF"))
    }
    @Test fun permissionCheckerRender() {
        val a = Robolectric.buildActivity(RemotePermissionsActivity::class.java).setup().get(); shot(a, "permissions")
        val t = all(a.window.decorView); assertTrue(t, t.contains("Never sleeping apps") && t.contains("Allow all the time"))
    }
    @Test fun logRender() {
        val c = RuntimeEnvironment.getApplication(); RemoteState.clearLog(c)
        RemoteState.log(c, "sms:+919876543210", "Accepted Location"); RemoteState.log(c, "wa:chat", "Wrong PIN · blocked 1 hour")
        val a = Robolectric.buildActivity(RemoteLogActivity::class.java).setup().get(); shot(a, "log")
        val t = all(a.window.decorView); assertTrue(t, t.contains("Accepted Location") && t.contains("Wrong PIN")); assertFalse(t.contains("Unique78"))
    }
}
