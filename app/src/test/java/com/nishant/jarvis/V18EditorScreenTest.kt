package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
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

/** Renders the v1.8 cut-timeline screen (Nishant's real clip plan) and the result summary card to build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V18EditorScreenTest {
    private fun res(n: String) = javaClass.classLoader!!.getResource("v18/$n")!!.readText()

    private fun shot(a: android.app.Activity, name: String, h: Int = 2340) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, h)
        val b = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF1B2330.toInt())
        v.draw(Canvas(b))
        val f = File("build/screens/$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun cutTimelineAndSummary() {
        Prefs.onboarded = true
        val dir = File("build/tmp/v18shot").apply { mkdirs() }
        val src = File(dir, "source.mp4").apply { writeBytes(ByteArray(10)) }
        val db = res("nishant_oct25_db20.txt").trim().split(" ").map { it.toFloat() }.toFloatArray()
        val plan = ProAi.parse(res("nishant_oct25_plan.json"))
        val o = ProOptions()
        val speech = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), 64_520)
        EditRunner.lastCut = EditRunner.CutInputs(src.absolutePath, speech, 64_520, db.size * 20L, WordAlign.refine(plan.base.words, db), emptyList())
        val j = AutoEditJob(src.absolutePath, pro = o)
        j.durationMs = 64_520
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        j.save(ctx)
        val a = Robolectric.buildActivity(AutoEditActivity::class.java).setup().get()
        val m = AutoEditActivity::class.java.getDeclaredMethod("showCuts", AutoEditJob::class.java).apply { isAccessible = true }
        m.invoke(a, j)
        shot(a, "v18_cuts")
        // restore one pause through the same toggle the bar/list uses, re-render
        val cp = EditRunner.lastCut!!.plan(j.pro)
        j.pro = SmartCut.toggle(j.pro, cp.segs.first { !it.keep && it.kind == CutKind.PAUSE })
        m.invoke(a, j)
        shot(a, "v18_cuts_restored")
        assertTrue(File("build/screens/v18_cuts.png").length() > 10_000)
        // result screen with the summary card
        val out = File(dir, "edit.mp4").apply { writeBytes(ByteArray(10)) }
        j.outputFile = out.absolutePath; j.summary = "64s → 45s · 10 pauses hataye · 1 retake · captions ✓ · B-roll 2/2"
        j.save(ctx)
        val r = Robolectric.buildActivity(AutoEditActivity::class.java).setup().get()
        shot(r, "v18_result")
    }
}
