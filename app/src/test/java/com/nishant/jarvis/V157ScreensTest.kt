package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.57 preview: Settings › More settings › Awaaz with the new Gemini awaaz block on top. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V157ScreensTest {
    @Test fun voicePage() {
        val app = RuntimeEnvironment.getApplication()
        Prefs.init(app); Prefs.apiKey = "AIzaPREVIEW"; GeminiVoice.setOn(app, true); GeminiVoice.clearLimits(app)
        val a = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, SettingsTree.VOICE)).setup().get()
        val v = a.window.decorView.rootView
        val h = 2000
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, h)
        val b = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); b.eraseColor(UiKit.BG); v.draw(Canvas(b))
        val d = File("build/v157").apply { mkdirs() }
        FileOutputStream(File(d, "voice.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
