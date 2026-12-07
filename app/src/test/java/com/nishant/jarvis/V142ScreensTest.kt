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
import android.widget.TextView
import org.junit.Assert.assertEquals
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
 * v1.42 screens at his M06 width (720 px) → /home/user/tab/files/jarvis_v1.42_screens/: the language picker, Compose ready apps + a
 * Compose project, the Projects list with stack badges, the CodeAssist tab (.caproj first). Real AppForgeActivity; chat lines are EXAMPLES.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V142ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.42_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens142") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""
        app.getSharedPreferences("jarvis_ai_brain", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(AiKeys.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        ForgeStore.dir(app).deleteRecursively()
        app.getSharedPreferences("jarvis_v140", Context.MODE_PRIVATE).edit().clear().commit()
        AppForgeActivity.installedOverride = true; AppForgeActivity.linkedOverride = false
    }

    private fun texts(v: View): String = when (v) { is TextView -> v.text.toString() + "\n"; is ViewGroup -> (0 until v.childCount).joinToString("") { texts(v.getChildAt(it)) }; else -> "" }
    private fun find(v: View, tag: String): View? = if (v.tag == tag) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), tag) } else null
    private fun draw(v: View, name: String, h: Int = 1600, tall: Boolean = false, banner: String? = null) {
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
    }
    private fun content(a: android.app.Activity): View = (a.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0)

    @Test fun stackPicker() {
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.render()
        var t = texts(a.body)
        for (s in listOf("Java + XML", "Kotlin + XML", "Compose", "Auto", "App ki language")) assertTrue(s, t.contains(s))
        assertEquals("java", ForgeStore.stackChoice(app))   // default stays Java + XML
        assertTrue(t.contains("Calculator") && t.contains("Video Trimmer"))
        draw(content(a), "s01_picker_java_default.png")
        // tap 🟣 Kotlin
        find(a.body, "stack_kotlin")!!.performClick(); idle()
        assertEquals("kotlin", ForgeStore.stackChoice(app))
        t = texts(a.body)
        assertTrue(t, t.lowercase().contains("ready apps · 🟣 kotlin") && t.contains("bina internet"))
        draw(content(a), "s02_picker_kotlin.png", banner = "Language picker · Kotlin + XML chosen")
        find(a.body, "stack_compose")!!.performClick(); idle()
        t = texts(a.body)
        assertTrue(t, t.lowercase().contains("ready apps · 🎨 compose") && t.contains("internet"))
        val body = a.body; (body.parent as ViewGroup).removeView(body)
        draw(body, "s03_picker_compose_full.png", tall = true, banner = "Compose chosen · 4 ready Compose apps")
    }

    @Test fun composeTemplateProject() {
        ForgeStore.setStackChoice(app, "compose")
        val tp = ForgeStore.templatesFor(app, AppStack.COMPOSE).first { it.id == "calculator_compose" }
        val p = ForgeEngine.fromTemplate(app, tp)
        assertEquals(AppStack.COMPOSE, p.stack); assertEquals("com.nishant.calculatorcompose", p.pkg)
        ForgeStore.save(app, p)
        ForgeStore.addChat(app, "YOU", "ISHA compose mein calculator app banao")
        ForgeStore.addChat(app, "ISHA", "🧮 Calculator ready (🎨 Compose) — ready template, pehle se box pe CodeAssist se build karke check kiya hua. (Compose: pehli baar Run pe internet ON rakhna — CodeAssist ~30 MB libraries ek baar download karega.)")
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.render()
        val t = texts(a.body)
        assertTrue(t.contains("🎨 Compose") && t.contains("1 Kotlin") && t.contains("✅ checked"))
        draw(content(a), "s04_compose_template_project.png", banner = "EXAMPLE chat · real Compose template project")
    }

    @Test fun projectsWithBadges() {
        val now = System.currentTimeMillis()
        val all = ForgeStore.templates(app) + ForgeStore.stackTemplates(app)
        listOf("todo" to 3, "notes_kt" to 2, "counter_compose" to 1, "quiz" to 0).forEach { (id, ago) ->
            val p = ForgeEngine.fromTemplate(app, all.first { it.id == id })
            ForgeStore.save(app, p.copy(updated = now - ago * 3_600_000L, sentAt = now - ago * 3_600_000L))
        }
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.tab = "projects"; a.render()
        val t = texts(a.body)
        for (s in listOf("☕ Java", "🟣 Kotlin", "🎨 Compose")) assertTrue(s, t.contains(s))
        assertTrue(find(a.body, "badge_kotlin") != null && find(a.body, "badge_compose") != null && find(a.body, "badge_java") != null)
        val body = a.body; (body.parent as ViewGroup).removeView(body)
        draw(body, "s05_projects_badges.png", tall = true, banner = "Projects list · stack badges (real templates)")
    }

    @Test fun codeAssistTabCaprojFirst() {
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.tab = "ca"; a.render()
        val t = texts(a.body)
        assertTrue(t.contains(".caproj") && t.contains("Import") && t.contains("Android 11+") && t.contains("optional"))
        val body = a.body; (body.parent as ViewGroup).removeView(body)
        draw(body, "s06_codeassist_tab.png", tall = true, banner = "CodeAssist 'installed' SIMULATED")
    }
}
