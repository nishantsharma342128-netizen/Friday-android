package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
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
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream

/** v1.30 renders → /home/user/tab/files/jarvis_v1.30_screens/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V130ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.30_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun texts(v: View, out: StringBuilder = StringBuilder()): String { if (v is TextView) out.append(v.text).append('\n'); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out.toString() }
    private fun scrolls(v: View): List<ScrollView> = if (v is ScrollView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList()
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    fun tall(root: View, name: String, w: Int = 720) {
        idle()
        val content = scrolls(root).firstOrNull()?.getChildAt(0) ?: root
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(600, 6000); content.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF051B21.toInt()); content.draw(Canvas(b)); save(b, name)
    }
    fun fixed(root: View, name: String, w: Int = 720, h: Int = 1560) {
        idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF051B21.toInt()); root.draw(Canvas(b)); save(b, name)
    }
    private fun content(a: android.app.Activity): View = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
    private fun waitFor(cond: () -> Boolean) { repeat(60) { idle(); if (cond()) return; Thread.sleep(100) }; idle() }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = ""
        Prefs.persona = Persona.EDITH; Prefs.greeting = false; Prefs.listenOnOpen = false; Prefs.serviceWanted = false
        File(app.filesDir, "docchat").deleteRecursively(); File(app.filesDir, "code_studio").deleteRecursively()
    }

    private fun seedDocs(): DocMeta {
        val coi = File("/home/user/tab/work/v130/coi.pdf")
        val pages = if (coi.exists()) DocImport.pdfPages(app, coi) { }
            else (1..40).map { DocText.Page(it, "21. Protection of life and personal liberty.—No person shall be deprived of his life or personal liberty except according to procedure established by law. Page $it text.") }
        DocStore.save(app, "Physics Class 12 notes", "text", DocText.fromPlain("Chapter 1 Electric charges. Coulomb's law gives the force between two charges.\n\nChapter 2 Potential and capacitance."), "x")
        return DocStore.save(app, "Constitution of India", "pdf", pages, "legislative.gov.in")
    }

    @Test fun pdfScreens() {
        val m = seedDocs()
        val lib = Robolectric.buildActivity(DocChatActivity::class.java, Intent(app, DocChatActivity::class.java)).setup().get()
        tall(content(lib), "pdf_1_library.png")
        assertTrue(texts(content(lib)).contains("Constitution of India"))
        val a = Robolectric.buildActivity(DocChatActivity::class.java, Intent(app, DocChatActivity::class.java).putExtra(DocChatActivity.EXTRA_DOC, m.id)).setup().get()
        a.ask("Article 21 kya kehta hai?")
        waitFor { !texts(content(a)).contains("\n…\n") && texts(content(a)).contains("page") && texts(content(a)).contains("offline") }
        a.ask("Untouchability ke baare mein kya likha hai?")
        waitFor { texts(content(a)).split("offline").size >= 3 }
        tall(content(a), "pdf_2_chat_offline.png")
        assertTrue(texts(content(a)), texts(content(a)).contains("📄 page"))
    }

    @Test fun codeScreens() {
        val home = Robolectric.buildActivity(CodeStudioActivity::class.java, Intent(app, CodeStudioActivity::class.java)).setup().get()
        tall(content(home), "code_1_languages.png")
        assertTrue(texts(content(home)).contains("Rust"))
        val p0 = CodeRunner.post
        try {
            // the answer Judge0 CE gave on the box for this template (base64, as the app asks)
            CodeRunner.post = { u, _ -> if (u.contains("wandbox")) """{"status":"0","signal":"","compiler_error":"","program_output":"Maths       88  A\nScience     92  A+\nEnglish     76  B\nHindi       81  A\nComputer    97  A+\n----------------------\nAverage    86.8  A\n","program_error":""}""" else """{"stdout":"TWF0aHMgICAgICAgODggIEEKU2NpZW5jZSAgICAgOTIgIEErCkVuZ2xpc2ggICAgIDc2ICBCCkhpbmRpICAgICAgIDgxICBBCkNvbXB1dGVyICAgIDk3ICBBKwotLS0tLS0tLS0tLS0tLS0tLS0tLS0tCkF2ZXJhZ2UgICAgODYuOCAgQQo=","time":"0.02","stderr":null,"compile_output":null,"message":null,"status":{"id":3,"description":"Accepted"}}""" }
            val py = CodeTemplates.newProject("python", "Marks Calculator", 1L).let { it.copy(files = it.files) }
            CodeStore.save(app, py)
            val a = Robolectric.buildActivity(CodeStudioActivity::class.java, Intent(app, CodeStudioActivity::class.java).putExtra(CodeStudioActivity.EXTRA_ID, py.id)).setup().get()
            a.run(); waitFor { texts(content(a)).contains("Average") }
            fixed(content(a), "code_2_python_run.png")
            assertTrue(texts(content(a)), texts(content(a)).contains("Average"))
            CodeRunner.post = { u, _ -> if (u.contains("wandbox")) """{"status":"1","signal":"","compiler_error":"prog.cc: In function 'int main()':\nprog.cc:8:22: error: 'maxOff' was not declared in this scope; did you mean 'maxOf'?\n    8 |     std::cout << maxOff(nums);\n      |                  ^~~~~~\n","program_output":"","program_error":""}""" else """{"stdout":null,"stderr":"VHJhY2ViYWNrIChtb3N0IHJlY2VudCBjYWxsIGxhc3QpOgogIEZpbGUgIi9ib3gvc2NyaXB0LnB5IiwgbGluZSAzLCBpbiA8bW9kdWxlPgogICAgcHJpbnQodG90YWwpCk5hbWVFcnJvcjogbmFtZSAndG90YWwnIGlzIG5vdCBkZWZpbmVkCg==","compile_output":null,"message":null,"status":{"id":11,"description":"Runtime Error (NZEC)"}}""" }
            val node = CodeTemplates.newProject("cpp", "Number Tools", 1L); CodeStore.save(app, node)
            val b = Robolectric.buildActivity(CodeStudioActivity::class.java, Intent(app, CodeStudioActivity::class.java).putExtra(CodeStudioActivity.EXTRA_ID, node.id)).setup().get()
            b.run(); waitFor { texts(content(b)).contains("JARVIS theek kar") }
            fixed(content(b), "code_3_error_fix.png")
            assertTrue(texts(content(b)).contains("JARVIS theek kar"))
        } finally { CodeRunner.post = p0 }
        val n = CodeTemplates.newProject("node", "Notes API", 1L); CodeStore.save(app, n)
        val c = Robolectric.buildActivity(CodeStudioActivity::class.java, Intent(app, CodeStudioActivity::class.java).putExtra(CodeStudioActivity.EXTRA_ID, n.id)).setup().get()
        c.findViewById<View>(android.R.id.content); val tree = texts(content(c))
        assertTrue(tree.contains("📁"))
        fixed(content(c), "code_4_node_editor.png")
    }

    @Test fun browserScreens() {
        val a = Robolectric.buildActivity(BrowserActivity::class.java, Intent(app, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, "https://www.flipkart.com/")).setup().get()
        val snap = BrowserAgent.parseSnap(File("src/test/resources/v130/flipkart.json").readText())
        a.log("🕹️ Kaam: Flipkart pe 500 ke andar earphones dhoondh", UiKit.ACCENT)
        a.log("1️⃣ Flipkart khol ke \"earphones\" dhoondh raha hoon (₹500 tak)")
        a.showSearch(BrowserAgent.parseGoal("Flipkart pe 500 ke andar earphones dhoondh"), snap)
        fixed(content(a), "browser_1_agent_flipkart.png")
        assertTrue(texts(content(a)).contains("₹"))
        val b = Robolectric.buildActivity(BrowserActivity::class.java, Intent(app, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_URL, SitePublish.DROP)).setup().get()
        b.log("🚀 \"Coaching Class\" publish: Netlify Drop khol raha hoon, ZIP khud daalunga…"); b.log("📦 ZIP daal di (3 KB) — Netlify upload kar raha hai…", UiKit.DIM)
        b.showPublished(SitePublish.Status("https://gorgeous-melba-5106c3.netlify.app", true, "My-Drop-Site")); idle()
        fixed(content(b), "browser_2_publish_live.png")
        val d = ShadowDialog.getLatestDialog()
        if (d != null) { val v = d.window!!.decorView; fixed(v, "browser_3_publish_dialog.png", 720, 900) }
    }
}
