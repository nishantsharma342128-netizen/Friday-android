package com.nishant.jarvis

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

/** Renders the v1.5 editor options screen (with a saved style chip and a matched reference note) to build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V15EditorScreenTest {
    @Test fun editorScreen() {
        Prefs.onboarded = true
        Prefs.stylePresets = StylePresets.put(StylePresets.put("{}", "MrBeast style", StyleProfile(capStyle = CapStyle.MRBEAST)), "Desktop v6", StyleProfile())
        val dir = File("build/tmp/v15shot").apply { mkdirs() }
        val src = File(dir, "source.mp4").apply { writeBytes(ByteArray(10)) }
        val j = AutoEditJob(src.absolutePath, pro = ProOptions(capStyle = CapStyle.CREATOR, speed = 1.1f))
        j.durationMs = 64000
        j.styleNote = "Style matched (local analysis): medium cuts (~1.5 s/shot), 1.1x speed, Creator captions, strong zooms, B-roll cutaways, flash transitions, Warm natural"
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        j.save(ctx)
        val e = Robolectric.buildActivity(AutoEditActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val v = e.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF1B2330.toInt())
        v.draw(Canvas(b))
        val f = File("build/screens/v15_editor.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
