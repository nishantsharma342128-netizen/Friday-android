package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V120ScreensTest {
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { all(v.getChildAt(it)) } else ""
    private fun saveTall(root: View, name: String) {
        fun scroll(v: View): ScrollView? = if (v is ScrollView) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { scroll(v.getChildAt(it)) } else null
        val content = scroll(root)!!.getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(800, 9000)
        content.layout(0, 0, 1080, h)
        val bmp = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(UiKit.BG); content.draw(c)
        val path = File("build/screens/$name"); path.parentFile?.mkdirs(); FileOutputStream(path).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun sampleState(): List<SelfCheck.Item> {
        val c = RuntimeEnvironment.getApplication()
        val local = SelfCheck.local(c)
        val net = listOf(
            SelfCheck.Item("AI", "Gemini key sahi hai (ping)", false, "Aaj ka free Gemini quota khatam ho gaya. Reset kal 12:30 PM ke aas paas.", "Key daalo") {},
            SelfCheck.Item("Internet (free services)", "Mausam (Open-Meteo)", true, "Chal raha hai (412 ms)"),
            SelfCheck.Item("Internet (free services)", "Route (OSRM)", true, "Chal raha hai (890 ms)"),
            SelfCheck.Item("Internet (free services)", "Jagah dhundo (Nominatim)", true, "Chal raha hai (530 ms)"),
            SelfCheck.Item("Internet (free services)", "Cricket score (Cricbuzz)", false, "Server ne mana kiya (HTTP 403)", "Net settings") {},
            SelfCheck.Item("Internet (free services)", "Crypto rate (CoinGecko)", true, "Chal raha hai (610 ms)"),
            SelfCheck.Item("Internet (free services)", "Dollar rate (er-api)", true, "Chal raha hai (300 ms)"),
            SelfCheck.Item("Internet (free services)", "Image banana (Pollinations)", null, "Check ho raha hai…"),
            SelfCheck.Item("Internet (free services)", "Natural awaaz server", true, "Server mil gaya (200 ms)", optional = true))
        return local + net
    }

    @Test fun selfCheckScreen() {
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app); Prefs.apiKey = "AIzaSyDEMO1234567xyz"
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.CALL_PHONE, android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.RECEIVE_SMS, android.Manifest.permission.SEND_SMS)
        val ctl = Robolectric.buildActivity(SelfCheckActivity::class.java)
        val a = ctl.get(); a.autoRun = false
        ctl.setup()
        a.render(sampleState())
        val text = all(a.window.decorView)
        assertTrue(text.contains("🩺 Self-check"))
        assertTrue(text.contains("❌")); assertTrue(text.contains("✅")); assertTrue(text.contains("⏳"))
        assertTrue(text.contains("🔧 Allow karo"))
        assertTrue(text.contains("Report copy"))
        saveTall(a.window.decorView, "v120_selfcheck.png")
        val rep = SelfCheck.report(a.items)
        File("build/screens/v120_selfcheck_report.txt").writeText(rep)
        assertTrue(rep.lines().size > 15)
    }

    @Test fun selfCheckAllGreenSummary() {
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app)
        val ctl = Robolectric.buildActivity(SelfCheckActivity::class.java); val a = ctl.get(); a.autoRun = false; ctl.setup()
        a.render(listOf(SelfCheck.Item("AI", "Gemini key daali hai", true, "ok"), SelfCheck.Item("Remote JARVIS", "Remote JARVIS ON (PIN set)", false, "Band hai", optional = true)))
        assertTrue(all(a.window.decorView).contains("Sab zaroori cheezein theek"))
    }

    @Test fun imageAskErrorCards() {
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app)
        val a = Robolectric.buildActivity(ImageAskActivity::class.java).setup().get()
        val bmp = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 120, 200)) }
        a.setImage(bmp)
        a.showAnswer("Isme kya hai?", "Ye ek **neela** background hai, koi cheez nahi dikh rahi.", ok = true, speak = false)
        a.showAnswer("Text padho", GeminiErr.hinglish(NetError(401, "API key not valid")), ok = false, speak = false)
        a.showAnswer("Aur detail do", GeminiErr.hinglish(NetError(429, "PerMinute")), ok = false, speak = false)
        val text = all(a.window.decorView)
        assertTrue(text.contains("aistudio.google.com")); assertTrue(text.contains("1 minute"))
        saveTall(a.window.decorView, "v120_photo_ask_errors.png")
    }

    @Test fun settingsHasSelfCheckRow() {
        val app = RuntimeEnvironment.getApplication(); Prefs.init(app)
        val a = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(RuntimeEnvironment.getApplication(), SettingsTree.MORE)).setup().get()   // v1.55: Settings › More settings
        assertTrue(all(a.window.decorView).contains("Self-check"))
        saveTall(a.window.decorView, "v120_settings.png")
    }
}
