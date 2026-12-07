package com.nishant.jarvis
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.FileOutputStream

/** v1.33 render helpers (720 px wide = his Samsung M06). */
object V133Shots {
    val dir: File get() = File("/home/user/tab/files/jarvis_v1.33_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens133") }
    fun idle() = shadowOf(Looper.getMainLooper()).idle()
    fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { if (v.getChildAt(it).visibility == View.VISIBLE) all(v.getChildAt(it)) else "" } else ""
    private fun scrolls(v: View): List<ScrollView> = (if (v is ScrollView) listOf(v) else emptyList()) + (if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList())
    fun png(b: Bitmap, name: String) { val f = File(dir, "$name.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    fun window(a: android.app.Activity, name: String, w: Int = 720, h: Int = 1600) {
        idle(); val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(HomeLook.bg); v.draw(c); png(b, name)
    }
    /** whole scrolling content (header strip of [head] px from the window, then the full list) */
    fun tall(a: android.app.Activity, name: String, w: Int = 720, head: Int = 0, maxH: Int = 7000): Int {
        idle(); val root = a.window.decorView as ViewGroup
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, 1600)
        val sv = scrolls(root).firstOrNull() ?: run { window(a, name, w); return 1600 }
        val content = sv.getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(400, maxH); content.layout(0, 0, w, h)
        val loc = IntArray(2); sv.getLocationInWindow(loc); val top = if (head > 0) head else loc[1]
        val bmp = Bitmap.createBitmap(w, h + top, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(HomeLook.bg)
        c.save(); c.clipRect(0, 0, w, top); root.draw(c); c.restore()
        c.translate(0f, top.toFloat()); content.draw(c); png(bmp, name); return h + top
    }
}
