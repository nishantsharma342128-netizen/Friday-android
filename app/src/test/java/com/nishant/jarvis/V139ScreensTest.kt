package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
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
 * v1.39 screens at his M06 size (720 px wide) → /home/user/tab/files/jarvis_v1.39_screens/.
 * Bhasha picker and Connect apps are the real activities. The Connect-apps phone state (which apps are installed / permitted) is SIMULATED;
 * the YouTube rows are REAL data from his channels' public pages + real thumbnails fetched on the box (Oct 31). The chat is an EXAMPLE (banner).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V139ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.39_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens139") }
    private val work = File("/home/user/tab/work/v139")
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; LangRuntime.init(app); Prefs.apiKey = ""
        app.getSharedPreferences("jarvis_v139", Context.MODE_PRIVATE).edit().clear().commit()
        ConnectionsActivity.autoLoad = false
    }

    private fun texts(v: View): String = when (v) { is TextView -> v.text.toString() + "\n"; is ViewGroup -> (0 until v.childCount).joinToString("") { texts(v.getChildAt(it)) }; else -> "" }
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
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
        save(b, name); return b
    }
    private fun content(a: android.app.Activity): View = (a.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0)
    /** The scrolling body of a UiKit.screen (tall render). */
    private fun body(a: android.app.Activity): LinearLayout = ((content(a) as ViewGroup).getChildAt(0) as ViewGroup).getChildAt(0) as LinearLayout

    @Test fun bhashaPicker() {
        LangRuntime.switchTo("ta")
        val a = Robolectric.buildActivity(BhashaActivity::class.java).setup().get()
        a.ttsCheck = { false }   // no phone voices assumed: natural voice for 31 (+ English), "download" note for Punjabi / Odia / Assamese
        a.render()
        val t = texts(a.body)
        assertTrue(t.contains("35 languages")); assertTrue(t.contains("✅ Tamil")); assertTrue(t.contains("Odia")); assertTrue(t.contains("awaaz download karni hogi"))
        draw(content(a), "b01_bhasha_picker.png")
        val body = a.body; (body.parent as ViewGroup).removeView(body)
        draw(body, "b02_bhasha_all_languages.png", tall = true)
    }

    @Test fun chatExamples() {
        val col = UiKit.column(app, 18, 10).apply { setBackgroundColor(UiKit.BG) }
        col.addView(UiKit.text(app, "JARVIS · Bhasha", 20f, bold = true).apply { setPadding(0, 56, 0, 6) })
        fun bubble(who: String, s: String, me: Boolean, sys: Boolean = false) {
            val tv = UiKit.text(app, s, if (sys) 13f else 15.5f, if (sys) UiKit.DIM else UiKit.TEXT)
            tv.setPadding(22, 14, 22, 14); tv.background = UiKit.bg(app, if (sys) UiKit.BG else if (me) 0xFF12505C.toInt() else UiKit.SURFACE, 16, if (sys) UiKit.STROKE else 0, if (sys) 1f else 0f)
            val l = UiKit.text(app, who, 11.5f, if (me) UiKit.ACCENT else UiKit.OK, bold = true)
            val wrap = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL; gravity = if (me) Gravity.END else Gravity.START; addView(l); addView(tv, LinearLayout.LayoutParams(-2, -2).apply { if (me) leftMargin = 90 else rightMargin = 90 }) }
            col.addView(wrap, UiKit.lp(app, 10))
        }
        val ta = Langs.byCode("ta")!!; val es = Langs.byCode("es")!!
        bubble("YOU · voice", "Jarvis Tamil mein baat karo", true)
        assertEquals("ta", LangSwitch.parse("Jarvis Tamil mein baat karo")!!.code)
        bubble("JARVIS · ta-IN voice", ta.ok, false)
        bubble("YOU · voice", "இன்று சென்னையில் வானிலை எப்படி?", true)
        bubble("JARVIS (example reply)", "இன்று சென்னையில் வெயில் 31°C, மாலை லேசான மழை வாய்ப்பு உள்ளது. குடை எடுத்துச் செல்லுங்கள்!", false)
        bubble("YOU", "speak in Spanish", true)
        assertEquals("es", LangSwitch.parse("speak in Spanish")!!.code)
        bubble("JARVIS · es-ES voice", es.ok, false)
        val heard = "enciende la linterna"
        bubble("YOU · voice", heard, true)
        val h = LangCmd.toHinglish(heard)!!
        assertTrue(CommandParser.parse(h) is Cmd.Torch)
        bubble("SYS", "🌐 Spanish → \"$h\" (offline)", false, sys = true)
        bubble("JARVIS", "Torch on kar diya. (chhote confirm Hinglish mein)", false)
        bubble("YOU", "¿Cuál es la capital de Japón?", true)
        bubble("JARVIS (example reply)", "La capital de Japón es Tokio. ¿Quieres saber algo más sobre Japón?", false)
        draw(col, "b03_chat_tamil_spanish_EXAMPLE.png", banner = "EXAMPLE CHAT (sample replies, not live Gemini output)")
    }

    private fun realFeed(h: String): YtFeed.Feed? {
        val v = File(work, "fresh_${h}_videos.html").takeIf { it.isFile }?.readText()
        val s = File(work, "fresh_${h}_shorts.html").takeIf { it.isFile }?.readText()
        return YtPage.feed(v, s, "@$h", "")
    }

    @Test fun connectionsHub() {
        ConnectionsActivity.envOverride = Connectors.Env(
            installed = setOf("com.whatsapp", "com.google.android.apps.docs", "com.google.android.gm", "com.google.android.youtube", "com.instagram.android", "com.canva.editor",
                "org.telegram.messenger", "com.google.android.apps.maps", "com.android.chrome"),
            notif = false, a11y = true, folder = true, calendarPerm = true, contactsPerm = true, channels = 2,
            linked = setOf("whatsapp", "drive", "calendar", "youtube", "canva", "gmail", "contacts"))
        ConnectionsActivity.folderLabelOverride = "JARVIS Videos"
        ConnectStore.setFolder(app, FolderLink.Saved("content://com.google.android.apps.docs.storage/tree/x", "JARVIS Videos", "com.google.android.apps.docs.storage"))
        var real = 0
        for (h in listOf("phonetocode", "phone2codee")) realFeed(h)?.let { f -> ConnectionsActivity.ytFeeds["@$h"] = f; real++
            f.videos.forEach { v -> File(work, "thumbs/${v.id}.jpg").takeIf { it.isFile }?.let { ConnectionsActivity.thumbs[v.id] = BitmapFactory.decodeFile(it.path) } } }
        try {
            val a = Robolectric.buildActivity(ConnectionsActivity::class.java).setup().get()
            a.render()
            val t = texts(a.body)
            assertTrue(t.contains("Connected")); assertTrue(t.contains("Not connected")); assertTrue(t.contains("📂 Folder: JARVIS Videos")); assertTrue(t.contains("Coming later"))
            if (real == 2) { assertTrue(t, t.contains("Phone to Code") && t.contains("Phone 2 Code")); assertTrue(t.contains("SHORT · ")) }
            draw(content(a), "b04_connect_apps.png")
            val body = a.body; (body.parent as ViewGroup).removeView(body)
            draw(body, "b05_connect_apps_all.png", tall = true)
            // single cards: Drive folder + YouTube latest videos
            for ((key, name) in listOf("Google Drive" to "b06_card_drive_folder.png", "YouTube (mere channels)" to "b07_card_youtube_latest_REAL.png", "WhatsApp" to "b08_card_whatsapp.png")) {
                val card = (0 until body.childCount).map { body.getChildAt(it) }.first { texts(it).lines().firstOrNull()?.contains(key) == true }
                val b = Bitmap.createBitmap(720, card.height + 24, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(UiKit.BG); c.translate(card.left.toFloat(), 12f); card.draw(c); save(b, name)
            }
        } finally { ConnectionsActivity.envOverride = null; ConnectionsActivity.folderLabelOverride = null; ConnectionsActivity.ytFeeds.clear(); ConnectionsActivity.thumbs.clear() }
    }
}
