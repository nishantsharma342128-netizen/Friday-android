package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Before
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

/**
 * v1.40 screens at his M06 size (720 px wide) → /home/user/tab/files/jarvis_v1.40_screens/.
 * Real AppForgeActivity / ConnectionsActivity. The chat lines and the plan are an EXAMPLE (banner); projects come from the real templates;
 * "CodeAssist installed" is SIMULATED (no phone here).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V140ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.40_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens140") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""
        app.getSharedPreferences("jarvis_v140", Context.MODE_PRIVATE).edit().clear().commit()
        ForgeStore.dir(app).deleteRecursively()
        AppForgeActivity.installedOverride = true; AppForgeActivity.linkedOverride = false
        ConnectionsActivity.autoLoad = false
    }

    private fun texts(v: View): String = when (v) { is TextView -> v.text.toString() + "\n"; is ViewGroup -> (0 until v.childCount).joinToString("") { texts(v.getChildAt(it)) }; else -> "" }
    private fun draw(v: View, name: String, h: Int = 1600, tall: Boolean = false, banner: String? = null): Bitmap {
        idle(); val w = 720
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), if (tall) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED) else View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        val hh = if (tall) v.measuredHeight.coerceIn(400, 9000) else h
        v.layout(0, 0, w, hh)
        val b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(UiKit.BG); v.draw(c)
        if (banner != null) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FDE500.toInt() }
            c.drawRect(0f, 0f, w.toFloat(), 46f, p)
            p.color = Color.BLACK; p.textSize = 24f; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
            c.drawText(banner, w / 2f, 32f, p)
        }
        outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }
    private fun content(a: android.app.Activity): View = (a.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0)

    private fun seed(): Forge.Project {
        val tps = ForgeStore.templates(app)
        assertTrue(tps.size == 11)
        val todo = ForgeEngine.fromTemplate(app, tps.first { it.id == "todo" }).let { it.copy(sentAt = System.currentTimeMillis() - 3 * 3600_000L, updated = System.currentTimeMillis() - 3 * 3600_000L) }
        ForgeStore.save(app, todo)
        val quiz = ForgeEngine.fromTemplate(app, tps.first { it.id == "quiz" }).copy(updated = System.currentTimeMillis() - 26 * 3600_000L)
        ForgeStore.save(app, quiz)
        val calc = ForgeEngine.fromTemplate(app, tps.first { it.id == "calculator" }).let { Forge.commit(it, it.files, "history line", System.currentTimeMillis(), "is app mein history line add karo") }.copy(sentAt = System.currentTimeMillis() - 60_000L)
        ForgeStore.save(app, calc)
        return calc
    }

    @Test fun builderChat() {
        seed()
        ForgeStore.addChat(app, "YOU", "JARVIS ek expense tracker app bana jisme dark mode ho")
        ForgeStore.addChat(app, "JARVIS", "Plan ready 👇 \"Banao\" dabao ya badlav likho.")
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.plan = Forge.Plan("Expense Tracker", listOf("Home – kharche + total", "Add – naya kharcha"), listOf("Kharcha add karo (naam, ₹, category)", "Upar total", "Long-press se delete", "Phone mein save", "◐ Dark mode button"), emptyList())
        a.render()
        val t = texts(a.body)
        assertTrue(t.contains("JARVIS ka plan")); assertTrue(t.contains("Calculator")); assertTrue(t.lowercase().contains("ready apps"))
        draw(content(a), "f01_builder_plan.png", banner = "EXAMPLE chat + plan (no Gemini call from the box)")
        val body = a.body; (body.parent as ViewGroup).removeView(body)
        draw(body, "f02_builder_full.png", tall = true, banner = "EXAMPLE chat · real templates")
    }

    @Test fun projectsList() {
        seed()
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.tab = "projects"; a.render()
        val t = texts(a.body)
        assertTrue(t.contains("Todo")); assertTrue(t.contains("Quiz")); assertTrue(t.contains("📤 Zip"))
        draw(content(a), "f03_projects.png")
    }

    @Test fun codeAssistTab() {
        seed()
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.tab = "ca"; a.render()
        val t = texts(a.body)
        assertTrue(t.lowercase().contains("how it works")); assertTrue(t.contains("Installed")); assertTrue(t.contains("folder jodo"))
        draw(content(a), "f04_codeassist_steps.png", banner = "CodeAssist 'installed' SIMULATED")
        AppForgeActivity.installedOverride = false; a.render()
        assertTrue(texts(a.body).contains("Play Store"))
        draw(content(a), "f05_codeassist_not_installed.png")
    }

    @Test fun fixPanel() {
        seed()
        ForgeStore.addChat(app, "YOU", "error theek karo")
        ForgeStore.addChat(app, "JARVIS", "Error theek kiya (2). bEqual → bEquals, formatt → format. CodeAssist ke project mein 1 file update kar di. Wahan ▶ Run dabao.")
        val a = Robolectric.buildActivity(AppForgeActivity::class.java, android.content.Intent(app, AppForgeActivity::class.java).putExtra(AppForgeActivity.EXTRA_ACTION, AppForgeActivity.ACT_FIX)).setup().get()
        a.render()
        assertTrue(texts(a.body).contains("Build error theek karo"))
        draw(content(a), "f06_fix_error.png", banner = "EXAMPLE fix reply")
    }

    @Test fun connectCard() {
        ConnectionsActivity.envOverride = Connectors.Env(installed = setOf("com.tyron.code", "com.whatsapp"), linked = setOf("codeassist", "whatsapp", "youtube"), channels = 2, notif = true)
        ConnectionsActivity.caLinkedOverride = false
        try {
            val a = Robolectric.buildActivity(ConnectionsActivity::class.java).setup().get()
            a.render()
            val t = texts(a.body)
            assertTrue(t.contains("CodeAssist (apps banao)")); assertTrue(t.contains("How it works"))
            val body = a.body; (body.parent as ViewGroup).removeView(body)
            draw(body, "f07_connect_apps_codeassist.png", tall = true, banner = "Phone state SIMULATED")
        } finally { ConnectionsActivity.envOverride = null; ConnectionsActivity.caLinkedOverride = null }
    }
}
