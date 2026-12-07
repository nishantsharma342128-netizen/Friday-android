package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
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

/** v1.49 real screens at his phone width (360 dp): Repo AI on real GitHub data (needle; Obtainium with the APK scan) → /tmp/v149/ (v1.49.1: the wake word setting test went with the feature). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V149ScreensTest {
    private val out = File("/tmp/v149").let { if (it.parentFile?.exists() == true) it else File("build/v149") }.apply { mkdirs() }
    private val app get() = RuntimeEnvironment.getApplication()
    private val NOW = java.time.Instant.parse("2026-11-01T02:00:00Z").toEpochMilli()
    private fun res(p: String): String = javaClass.classLoader!!.getResourceAsStream("v149/$p")!!.bufferedReader().readText()
    private fun has(p: String) = javaClass.classLoader!!.getResource("v149/$p") != null
    private fun texts(v: View): String = when (v) { is TextView -> v.text.toString() + "\n"; is ViewGroup -> (0 until v.childCount).joinToString("") { texts(v.getChildAt(it)) }; else -> "" }
    private fun save(b: Bitmap, n: String) = FileOutputStream(File(out, n)).use { b.compress(Bitmap.CompressFormat.PNG, 92, it) }
    private fun shot(v: View, n: String): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, 720, v.measuredHeight)
        val b = Bitmap.createBitmap(720, v.measuredHeight, Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(UiKit.BG); v.draw(this) }; save(b, n); return b
    }
    private fun mock() {
        RepoNet.now = { NOW }
        RepoNet.http = { u ->
            val api = Regex("https://api\\.github\\.com/repos/([^/]+)/([^/?]+)(.*)").find(u)
            val raw = Regex("https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/[^/]+/(.+)").find(u)
            when {
                api != null -> { val d = "${api.groupValues[1]}~${api.groupValues[2]}"; val rest = api.groupValues[3]
                    val f = when { rest.isEmpty() -> "meta.json"; rest.startsWith("/git/trees") -> "tree.json"; rest.startsWith("/releases") -> "releases.json"; else -> "" }
                    if (f.isNotEmpty() && has("$d/$f")) RepoNet.Resp(200, res("$d/$f"), emptyMap()) else RepoNet.Resp(404, "", emptyMap()) }
                raw != null -> { val p = "${raw.groupValues[1]}~${raw.groupValues[2]}/${raw.groupValues[3]}"; if (has(p)) RepoNet.Resp(200, res(p), emptyMap()) else RepoNet.Resp(404, "", emptyMap()) }
                else -> RepoNet.Resp(404, "", emptyMap())
            }
        }
    }
    @After fun tearDown() { RepoAiActivity.syncForTests = false; RepoAiActivity.aiForTests = null; RepoNet.apkForTests = null; RepoNet.now = { System.currentTimeMillis() } }

    private fun body(a: RepoAiActivity): View { val root = a.window.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup; return (root.getChildAt(0) as ViewGroup).getChildAt(0) }

    @Test fun repoAiNeedleOffline() {
        Prefs.init(app); Prefs.apiKey = ""; File(app.filesDir, "repoai").deleteRecursively(); mock(); RepoAiActivity.syncForTests = true
        val a = Robolectric.buildActivity(RepoAiActivity::class.java, android.content.Intent(app, RepoAiActivity::class.java).putExtra(RepoAiActivity.EXTRA_Q, "https://github.com/cactus-compute/needle")).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val all = texts(body(a))
        for (w in listOf("cactus-compute/needle", "⭐ 14.4k", "Ye kya hai", "Kaam ka ya hype", "✅ Kaam ka", "Safety", "Phone pe kaise chalayein", "pip install cactus-needle", "Repo se poocho", "JARVIS mein add karo", "Offline summary"))
            assertTrue("screen shows '$w'\n$all", all.contains(w))
        a.ask("Whistle kitna bada hai?"); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(texts(body(a)).contains("16.9 MB"))
        shot(body(a), "repo_needle.png")
        // the lower cards on their own (run steps + chat + add to JARVIS) for the sheet
        val outV = (body(a) as ViewGroup).getChildAt(3) as ViewGroup
        val picks = (0 until outV.childCount).map { outV.getChildAt(it) }.filter { c -> texts(c).let { it.startsWith("📱 Phone pe kaise") || it.startsWith("💬 Repo se poocho") || it.startsWith("➕ JARVIS mein add") } }
        assertEquals(3, picks.size)
        val gap = 24; val hh = picks.sumOf { it.height } + gap * picks.size
        val b = Bitmap.createBitmap(720, hh, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.drawColor(UiKit.BG)
        var y = gap / 2; for (c in picks) { cv.save(); cv.translate(c.left.toFloat(), y.toFloat()); c.draw(cv); cv.restore(); y += c.height + gap }
        save(b, "repo_needle_lower.png")
    }

    @Test fun repoAiObtainiumWithAiAndApkScan() {
        Prefs.init(app); File(app.filesDir, "repoai").deleteRecursively(); mock(); RepoAiActivity.syncForTests = true
        RepoAiActivity.aiForTests = { _, _ -> "YE KYA HAI: Obtainium ek app hai jo GitHub/GitLab jaise sites se apps ke naye versions seedha download karta hai, Play Store ke bina.\nKYA KAR SAKTE HO:\n• GitHub releases wale apps auto update\n• Update aate hi notification\n• Ek list mein saare apps\nPHONE PE: Releases ka arm64 APK install karo.\nKAAM KA YA HYPE: Kaam ka: 21k stars, roz update." }
        val manifest = javaClass.classLoader!!.getResourceAsStream("v149/obt_manifest.bin")!!.readBytes()
        RepoNet.apkForTests = { _, f -> java.util.zip.ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(java.util.zip.ZipEntry("AndroidManifest.xml")); z.write(manifest); z.closeEntry() } }
        val a = Robolectric.buildActivity(RepoAiActivity::class.java, android.content.Intent(app, RepoAiActivity::class.java).putExtra(RepoAiActivity.EXTRA_Q, "github.com/ImranR98/Obtainium")).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        // tap the first "Permissions scan"
        fun find(v: View, t: String): View? = if (v is TextView && v.text.toString().startsWith(t)) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), t) } else null
        find(body(a), "🔍 Permissions scan")!!.performClick(); shadowOf(Looper.getMainLooper()).idle()
        val all = texts(body(a))
        for (w in listOf("Obtainium ek app hai", "🤖 AI", "app-arm64-v8a-release.apk", "⚠️ Dhyaan se: REQUEST_INSTALL_PACKAGES", "dev.imranr.obtainium", "Doosre apps install kar sakta hai", "install karo", "APK seedha install"))
            assertTrue("screen shows '$w'\n$all", all.contains(w))
        shot(body(a), "repo_obtainium.png")
    }
}
