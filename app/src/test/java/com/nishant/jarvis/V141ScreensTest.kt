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
import org.junit.After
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
 * v1.41 screens at his M06 width (720 px) → /home/user/tab/files/jarvis_v1.41_screens/.
 * Real AiBrainActivity / AppForgeActivity. Provider statuses + usage are SIMULATED (no keys on the box), the chat lines are an EXAMPLE.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V141ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.41_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens141") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""
        app.getSharedPreferences("jarvis_ai_brain", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(AiKeys.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        ForgeStore.dir(app).deleteRecursively()
        app.getSharedPreferences("jarvis_v140", Context.MODE_PRIVATE).edit().clear().commit()
        AppForgeActivity.installedOverride = true; AppForgeActivity.linkedOverride = false
        AiBrainActivity.demo = mapOf(
            "gemini" to (AiBrainRuntime.Status.LIMIT to "Aaj: 21 call · 20 ok · 1 limit · 0 fail"),
            "groq" to (AiBrainRuntime.Status.READY to "Aaj: 14 call · 14 ok · 0 limit · 0 fail"),
            "openrouter" to (AiBrainRuntime.Status.READY to "Aaj: 9 call · 8 ok · 1 limit · 0 fail"),
            "mistral" to (AiBrainRuntime.Status.UNTESTED to ""),
            "cerebras" to (AiBrainRuntime.Status.NONE to ""),
            "custom" to (AiBrainRuntime.Status.NONE to ""))
        AiBrainActivity.demoModels = mapOf("gemini" to "Auto (gemini-3.5-flash → flash-lite)", "groq" to "Auto (openai/gpt-oss-120b)", "openrouter" to "Auto (poolside/laguna-s-2.1:free)", "mistral" to "Auto (codestral-latest)")
    }
    @After fun tearDown() { AiBrainActivity.demo = null; AiBrainActivity.demoModels = null }

    private fun texts(v: View): String = when (v) { is TextView -> v.text.toString() + "\n"; is ViewGroup -> (0 until v.childCount).joinToString("") { texts(v.getChildAt(it)) }; else -> "" }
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

    @Test fun aiBrainScreen() {
        val a = Robolectric.buildActivity(AiBrainActivity::class.java).setup().get()
        a.render()
        val t = texts(a.body)
        for (n in listOf("Gemini", "Groq", "OpenRouter", "Mistral", "Cerebras", "Custom", "SIMULATED", "Code", "Fix", "Plan", "Explain")) assertTrue(n, t.contains(n))
        assertTrue(t.contains("Trial") || t.contains("card"))
        draw(content(a), "g01_ai_brain.png", banner = "Statuses + usage SIMULATED (no keys on the box)")
        val body = a.body; (body.parent as ViewGroup).removeView(body)
        draw(body, "g02_ai_brain_full.png", tall = true, banner = "Statuses + usage SIMULATED")
    }

    @Test fun addKeySteps() {
        val a = Robolectric.buildActivity(AiBrainActivity::class.java).setup().get()
        a.open = "groq"; a.testMsg["groq"] = "✅ Chal raha · Groq · gpt-oss-120b · 0.6s"; a.render()
        val t = texts(a.body)
        assertTrue(t.contains("Free key kaise banaye")); assertTrue(t.contains("console.groq.com"))
        draw(content(a), "g03_groq_key_steps.png", banner = "EXAMPLE test result (SIMULATED)")
    }

    @Test fun builderAnsweredByAndTabButton() {
        val tps = ForgeStore.templates(app)
        val p = ForgeEngine.fromTemplate(app, tps.first { it.id == "todo" }).copy(name = "Habit Tracker")
        ForgeStore.save(app, p)
        ForgeStore.addChat(app, "YOU", "ISHA ek habit tracker app bana jisme streak ho")
        ForgeStore.addChat(app, "ISHA", "Plan ready 👇 \"Banao\" dabao ya badlav likho.\n🧠 Groq · gpt-oss-120b")
        ForgeStore.addChat(app, "YOU", "haan banao")
        ForgeStore.addChat(app, "ISHA", "Maine Habit Tracker bana diya — roz tick karo, streak badhegi! Check kiya: 6 hisson mein likha, khud review karke sudhara, 1 round fix, 3 chhoti galti auto-fix — CodeAssist ke liye ready ✅\n🧠 Groq · gpt-oss-120b + OpenRouter · laguna-s-2.1:free")
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.render()
        val t = texts(a.body)
        assertTrue(t.contains("Tab se banwao")); assertTrue(t.contains(TabAsk.LINE)); assertTrue(t.contains("🧠 Groq")); assertTrue(t.contains("AI Brain"))
        draw(content(a), "g04_builder_answered_by.png", banner = "EXAMPLE chat · 'answered by' EXAMPLE")
        val body = a.body; (body.parent as ViewGroup).removeView(body)
        draw(body, "g05_builder_full.png", tall = true, banner = "EXAMPLE chat · providers SIMULATED")
    }

    @Test fun codeAssistTabCaproj() {
        val a = Robolectric.buildActivity(AppForgeActivity::class.java).setup().get()
        a.tab = "ca"; a.render()
        val t = texts(a.body)
        assertTrue(t.contains(".caproj"))
        draw(content(a), "g06_codeassist_caproj_steps.png", banner = "CodeAssist 'installed' SIMULATED")
    }
}
