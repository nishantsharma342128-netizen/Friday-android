package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.view.View
import org.junit.Assert.assertTrue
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

/** v1.13: real Robolectric renders of the EDITH screens → app/build/screens/edith_*.png (the WebView area renders blank in Robolectric;
 *  when $EDITH_SHOTS holds a Chromium render of the same project, the test pastes it into the WebView's bounds and labels it). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class EdithScreensTest {
    private val html = "<!DOCTYPE html>\n<html>\n<head>\n<title>Iron Temple</title>\n<link rel=\"stylesheet\" href=\"style.css\">\n</head>\n<body>\n<h1 class=\"hero\">Build Your Legacy</h1>\n<button id=\"join\" class=\"btn\">Join Now</button>\n<script src=\"app.js\"></script>\n</body>\n</html>\n"
    private val css = ":root { --primary: #2563eb; }\n.btn {\n  background: var(--primary);\n  color: white;\n  padding: 12px 24px;\n  border-radius: 999px;\n}\n"
    private val js = "// join button\nconst btn = document.getElementById('join');\nbtn.addEventListener('click', () => {\n  window.open('https://wa.me/919999999999', '_blank');\n});\n"

    private fun save(b: Bitmap, name: String) { val f = File("build/screens/$name.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun shot(a: android.app.Activity, name: String, paste: Pair<View, File?>? = null) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1233, 2673)
        shadowOf(Looper.getMainLooper()).idle()
        val b = Bitmap.createBitmap(1233, 2673, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        paste?.let { (wv0, img) ->
            val wv = (wv0.parent as? View) ?: wv0
            if (img != null && img.exists()) {
                val loc = IntArray(2); var x = 0; var y = 0; var cur: View? = wv
                while (cur != null && cur !== v) { x += cur.left - cur.scrollX; y += cur.top - cur.scrollY; cur = cur.parent as? View }
                val src = BitmapFactory.decodeFile(img.path)
                val c = Canvas(b)
                val dst = Rect(x, y, x + wv.width, y + wv.height)
                val scale = wv.width.toFloat() / src.width
                val srcH = (wv.height / scale).toInt().coerceAtMost(src.height)
                c.drawBitmap(src, Rect(0, 0, src.width, srcH), Rect(dst.left, dst.top, dst.right, dst.top + (srcH * scale).toInt()), Paint(Paint.FILTER_BITMAP_FLAG))
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 0, 0, 0) }
                c.drawRect(dst.left.toFloat(), dst.bottom - 64f, dst.right.toFloat(), dst.bottom.toFloat(), p)
                c.drawText("page area: Chromium render of the same files (Robolectric draws WebView blank)", dst.left + 20f, dst.bottom - 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 30f })
            }
        }
        save(b, name)
    }

    private fun project(): Edith.Project {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx); Prefs.userName = "Nishant"; Prefs.apiKey = "test"; Prefs.onboarded = true
        val dir = System.getenv("EDITH_SAMPLES")
        val files = if (dir != null && File(dir, "sites/gym_v2/index.html").exists()) File(dir, "projects/gym").listFiles()!!.filter { it.isFile && it.name in setOf("index.html", "style.css", "app.js") }.associate { it.name to it.readText() }
            else mapOf("index.html" to html, "style.css" to css, "app.js" to js)
        val files2 = if (dir != null && File(dir, "sites/gym_v2/index.html").exists()) File(dir, "projects/gym_v2").listFiles()!!.filter { it.isFile && it.name in setOf("index.html", "style.css", "app.js") }.associate { it.name to it.readText() }
            else files + ("style.css" to css.replace("#2563eb", "#7c3aed"))
        var p = EdithStore.create(ctx, "Iron Temple Dehradun")
        p = Edith.commit(p, files, "mujhe ek gym ki website chahiye, naam Iron Temple Dehradun", 1_761_480_000_000L)
        p = Edith.commit(p, files2, "button blue kar do aur light/dark toggle add karo", 1_761_480_300_000L)
        p = p.copy(chat = listOf(
            "you" to "mujhe ek gym ki website chahiye, naam Iron Temple Dehradun, dark theme, membership plans aur WhatsApp button",
            "edith" to "Iron Temple Dehradun ki website ready hai! Dark theme, 3 membership plans aur WhatsApp button laga diya hai. Preview dekho 👁",
            "you" to "button blue kar do aur ek light/dark mode toggle add karo",
            "edith" to "Ho gaya! Buttons ab blue hain aur upar ☀️/🌙 toggle hai — choice yaad rahegi."))
        EdithStore.save(ctx, p)
        Prefs.edithProject = p.id
        EdithStore.save(ctx, Edith.commit(EdithStore.create(ctx, "Phone to Code links"), mapOf("index.html" to html), "link-in-bio", 1_761_470_000_000L))
        return p
    }

    @Test fun edithScreens() {
        val p = project()
        val shots = System.getenv("EDITH_SHOTS")?.let { File(it) }
        // home with the EDITH card
        val homeC = Robolectric.buildActivity(MainActivity::class.java).setup()
        shot(homeC.get(), "edith_home_card")
        // chat with history + changes card
        val ac = Robolectric.buildActivity(EdithActivity::class.java, Intent().putExtra(EdithActivity.EXTRA_PROJECT, p.id)).setup()
        val a = ac.get()
        shot(a, "edith_chat")
        // preview (chrome real; page pasted from Chromium when available)
        a.findViewById<View>(android.R.id.content)
        val tabs = (a.window.decorView.findViewWithTag<View>(null))
        val m = EdithActivity::class.java.getDeclaredMethod("showTab", Int::class.javaPrimitiveType).apply { isAccessible = true }
        m.invoke(a, 1); shot(a, "edith_preview", a.web to shots?.let { File(it, "gym_v2_mobile.png") })
        m.invoke(a, 2); shot(a, "edith_code")
        m.invoke(a, 3); shot(a, "edith_projects")
        // empty state: welcome + quick-start templates
        Prefs.edithProject = ""
        val bc = Robolectric.buildActivity(EdithActivity::class.java).setup()
        shot(bc.get(), "edith_welcome")
        for (c in listOf(bc, ac, homeC)) c.pause().stop().destroy()
        Assistant.edithTarget = null
        Persona.set(Persona.JARVIS)
        assertTrue(File("build/screens/edith_chat.png").length() > 10_000)
    }
}
