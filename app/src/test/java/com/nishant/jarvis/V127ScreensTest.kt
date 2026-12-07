package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.27 renders: editor summary card + result card with "Pauses removed", Cut strength setting (his real Oct 29 take). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V127ScreensTest {
    private val outDir = File("/home/user/tab/files/jarvis_v1.27_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens") }

    private fun shot(a: android.app.Activity, name: String, h: Int = 1600) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 720, h)
        val b = Bitmap.createBitmap(720, h, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF0A343F.toInt())
        v.draw(Canvas(b))
        outDir.mkdirs()
        FileOutputStream(File(outDir, "$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> {
        if (v is TextView) out.add(v.text.toString())
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }

    private fun setJob(a: AutoEditActivity, j: AutoEditJob) {
        val f = AutoEditActivity::class.java.getDeclaredField("job"); f.isAccessible = true; f.set(a, j)
    }
    private fun call(a: AutoEditActivity, name: String) {
        val m = AutoEditActivity::class.java.getDeclaredMethod(name); m.isAccessible = true; m.invoke(a)
    }

    @Test fun summaryOptionsResult() {
        Prefs.onboarded = true
        val (p8, _) = V127Test.wav()
        val pcm = V127Test.up16(p8)
        val total = pcm.size * 1000L / 16000
        val dir = File("build/tmp/v127shot").apply { mkdirs() }
        val src = File(dir, "source.mp4").apply { writeBytes(ByteArray(10)) }
        val o = ProOptions()
        val speech = Silence.speech(Silence.frameDb(pcm, 16000), Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), total)
        val words = listOf("agar", "tum", "IT", "field", "mein", "job", "kar", "rahe", "ho").mapIndexed { i, w -> Word(w, 19_900L + i * 330, 19_900L + i * 330 + 300) }
        EditRunner.lastCut = EditRunner.CutInputs(src.absolutePath, speech, total, total, words, emptyList(), CutAudio(pcm, 16000))
        val j = AutoEditJob(src.absolutePath, pro = FocusedTrader.options(o))
        j.durationMs = total
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        j.save(ctx)
        val a = Robolectric.buildActivity(AutoEditActivity::class.java).setup().get()
        setJob(a, j)
        call(a, "showStep3")
        shadowOf(Looper.getMainLooper()).idle()
        val t1 = texts(a.window.decorView)
        shot(a, "v127_summary_card")
        assertTrue("summary shows pauses removed: $t1", t1.any { it.contains("Pauses removed:") })
        call(a, "showAdvanced")
        shadowOf(Looper.getMainLooper()).idle()
        val t2 = texts(a.window.decorView)
        shot(a, "v127_cut_strength_setting", 2400)
        assertTrue("cut strength row: $t2", t2.any { it.contains("Cut strength") } && t2.any { it == "Normal" })
        assertTrue(t2.any { it.contains("Internet stock clips") })
        // result card
        val out = File(dir, "edit.mp4").apply { writeBytes(ByteArray(10)) }
        j.outputFile = out.absolutePath; j.summary = "65s → 27s"
        j.save(ctx)
        val r = Robolectric.buildActivity(AutoEditActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val t3 = texts(r.window.decorView)
        shot(r, "v127_result_card")
        assertTrue("result shows pauses removed: $t3", t3.any { it.contains("Pauses removed:") })
    }
}
