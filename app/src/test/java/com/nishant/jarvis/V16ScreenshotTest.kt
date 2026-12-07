package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import org.robolectric.shadows.ShadowAlertDialog
import android.widget.Button
import org.junit.Assert.assertNotNull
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

/** UI proofs rendered in Robolectric, not from Nishant's phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V16ScreenshotTest {
    private fun shot(view: View, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        b.eraseColor(0xFF0D1926.toInt()); view.draw(Canvas(b))
        val out = File("build/screens/$name.png"); out.parentFile?.mkdirs()
        FileOutputStream(out).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun buttons(v: View): List<Button> = (if (v is Button) listOf(v) else emptyList()) +
        (if (v is ViewGroup) (0 until v.childCount).flatMap { buttons(v.getChildAt(it)) } else emptyList())

    @Test fun dashboardAndReportRendered() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = FridayStore(ctx)
        store.saveClues(listOf(TrendClue("phone se coding kaise kare", "phone se coding", System.currentTimeMillis(), FridayCore.autocompleteUrl("phone se coding"))))
        val d = FridayCore.generate("phone se coding kaise kare", FridayDestination.YOUTUBE_FACELESS)
        store.addDraft(d)
        val a = Robolectric.buildActivity(FridayManagerActivity::class.java).setup().get()
        shot(a.window.decorView, "v16_creator_desk")
        buttons(a.window.decorView).first { it.text.toString().contains("Generate report now") }.performClick()
        shot(a.window.decorView, "v16_daily_report")
        buttons(a.window.decorView).first { it.text.toString().contains("Creator desk") }.performClick()
        buttons(a.window.decorView).first { it.text.toString().contains("${d.destination.display} · ${d.topic}") }.performClick()
        shot(a.window.decorView, "v16_review_faceless")
        fun findScroll(v: View): ScrollView? = if (v is ScrollView) v else if (v is ViewGroup)
            (0 until v.childCount).firstNotNullOfOrNull { findScroll(v.getChildAt(it)) } else null
        val scroller = findScroll(a.window.decorView)!!
        scroller.scrollTo(0, 1350)
        shot(a.window.decorView, "v16_review_actions")
        buttons(a.window.decorView).first { it.text.toString().contains("Review handoff to") }.performClick()
        val dlg = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dlg)
        shot(dlg.window!!.decorView, "v16_confirmation_dialog")
        assertNotNull(File("build/screens/v16_review_faceless.png").takeIf { it.length() > 1000 })
    }
}
