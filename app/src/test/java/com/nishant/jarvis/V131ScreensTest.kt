package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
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

/** v1.31 renders → /home/user/tab/files/jarvis_v1.31_screens/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V131ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.31_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens") }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun texts(v: View, out: StringBuilder = StringBuilder()): String { if (v is TextView) out.append(v.text).append('\n'); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out.toString() }
    private fun scrolls(v: View): List<ScrollView> = if (v is ScrollView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList()
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun tall(root: View, name: String, w: Int = 720) {
        idle()
        val content = scrolls(root).firstOrNull()?.getChildAt(0) ?: root
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(600, 6000); content.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF051B21.toInt()); content.draw(Canvas(b)); save(b, name)
    }
    private fun content(a: android.app.Activity): View = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
    private val live = File("/home/user/tab/work/v131/live")

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = ""
        Prefs.persona = Persona.JARVIS; Prefs.greeting = false; Prefs.listenOnOpen = false; Prefs.serviceWanted = false
        TgVault.codec = object : TgVault.Codec { override fun enc(plain: String) = "enc:" + plain.reversed(); override fun dec(blob: String) = blob.removePrefix("enc:").reversed() }
        TgStore.sp(app).edit().clear().apply()
    }

    private fun sampleImages(): List<File> {
        val real = live.listFiles { f -> f.name.endsWith(".jpg") }.orEmpty().sortedBy { it.name }
        if (real.isNotEmpty()) return real
        val (w, h) = 720 to 1600
        return OfflineArt.PATTERNS.take(4).mapIndexed { i, p -> File(app.cacheDir, "s$i.jpg").also { f -> f.outputStream().use { OfflinePainter.draw(OfflineArtSpec(p, listOf(0xFF00E5FF.toInt(), 0xFF6200EA.toInt()), i.toLong()), w, h).compress(Bitmap.CompressFormat.JPEG, 90, it) } } }
    }

    @Test fun wallpaperScreens() {
        WallpaperActivity.autoLoad = false   // v1.35: Ready is the first tab now; no network inside Robolectric
        val a = Robolectric.buildActivity(WallpaperActivity::class.java).setup().get()
        a.tab = "live"; a.render()             // v1.35: the v1.31 live section lives on its own tab
        tall(content(a), "wall_01_screen.png")
        assertTrue(texts(content(a)).contains("LIVE WALLPAPER"))
        val imgs = sampleImages()
        // previews of the first sample ask (real box output when the live test ran)
        val first = imgs.filter { it.name.startsWith("1_") }.ifEmpty { imgs.take(3) }.take(3)
        first.forEachIndexed { i, f -> val c = File(WallStore.dir(app), "prev_scr_$i.jpg"); f.copyTo(c, true); a.previews.add(WallGen.Preview(c.nameWithoutExtension, c, if (f.name.contains("Horde")) "AI Horde" else if (f.name.contains("Poll")) "Pollinations" else "Offline art", "neon Iron Man helmet")) }
        val pf = WallpaperActivity::class.java.getDeclaredField("picked"); pf.isAccessible = true; pf.set(a, a.previews.firstOrNull())
        val sf = WallpaperActivity::class.java.getDeclaredField("spec"); sf.isAccessible = true; sf.set(a, WallPrompt.build("JARVIS, neon Iron Man helmet wallpaper laga"))
        val pr = WallpaperActivity::class.java.getDeclaredField("prompt"); pr.isAccessible = true; pr.set(a, "neon Iron Man helmet")
        val nf = WallpaperActivity::class.java.getDeclaredField("note"); nf.isAccessible = true; nf.set(a, "${a.previews.size} naye unique wallpaper bane (tere words se, AI ne abhi banaye).")
        a.tab = "ai"; a.render(); tall(content(a), "wall_02_previews.png")
        assertTrue(texts(content(a)).contains("Ye lagao"))
    }

    @Test fun liveAndThreeDFrames() {
        val w = 360; val h = 800
        val modes = listOf("hud", "particles", "clock", "matrix", "reactor", "planet", "parallax")
        val src = sampleImages().first()
        DepthLayers.make(app, src)
        val sheet = Bitmap.createBitmap(w * 4 + 50, h * 2 + 30, Bitmap.Config.ARGB_8888); val sc = Canvas(sheet); sc.drawColor(Color.rgb(8, 12, 18))
        modes.forEachIndexed { i, m ->
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val st = LivePainter.State(); st.t = 1_730_252_000_000L + i * 1700L; st.tiltX = 18f; st.tiltY = -8f
            if (m == "parallax") st.layers = LivePainter.loadLayers(app, w, h)
            repeat(if (m == "particles" || m == "matrix") 25 else 1) { st.t += 40; LivePainter.draw(c, w, h, m, st) }
            save(b, "live_${i + 1}_$m.png")
            sc.drawBitmap(b, (10 + (i % 4) * (w + 10)).toFloat(), (10 + (i / 4) * (h + 10)).toFloat(), null)
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 28f }
        sc.drawText("JARVIS Live: HUD · particles · clock · matrix · 3D reactor · 3D planet · 3D depth (Canvas preview; on phone reactor/planet use OpenGL)", 20f, sheet.height - 4f, p.apply { textSize = 18f })
        save(sheet, "live_all.png")
        // depth layers
        val d = WallStore.depthDir(app); val parts = listOf("bg.jpg", "mid.jpg", "fg.png").map { android.graphics.BitmapFactory.decodeFile(File(d, it).path) }
        val dl = Bitmap.createBitmap(3 * 300 + 40, 680, Bitmap.Config.ARGB_8888); val dc = Canvas(dl); dc.drawColor(Color.rgb(40, 40, 40))
        val chk = Paint().apply { color = Color.rgb(70, 70, 70) }
        parts.forEachIndexed { i, b -> val x = 10 + i * 310; for (yy in 0 until 66) for (xx in 0 until 30) if ((xx + yy) % 2 == 0) dc.drawRect((x + xx * 10).toFloat(), (10 + yy * 10).toFloat(), (x + xx * 10 + 10).toFloat(), (10 + yy * 10 + 10).toFloat(), chk)
            dc.drawBitmap(b, null, Rect(x, 10, x + 300, 676), null) }
        save(dl, "wall_depth_layers.png")
    }

    @Test fun offlineArt() {
        val w = 300; val h = 660
        val b = Bitmap.createBitmap(6 * (w + 10) + 10, h + 20, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(Color.BLACK)
        val specs = listOf("laal aur kaala jarvis hud", "neela samundar", "purple space with planets", "orange geometric", "pink minimal gradient", "green matrix code")
        specs.forEachIndexed { i, s -> c.drawBitmap(OfflinePainter.draw(OfflineArt.spec(WallPrompt.build("$s wallpaper offline"), 11L + i), w, h), (10 + i * (w + 10)).toFloat(), 10f, null) }
        save(b, "wall_offline_art.png")
    }

    @Test fun telegramScreens() {
        var a = Robolectric.buildActivity(TelegramActivity::class.java).setup().get()
        tall(content(a), "tg_01_setup.png"); assertTrue(texts(content(a)).contains("BotFather"))
        TgVault.save(app, ("123456789:" + "AA" + "FakeTokenForTestsOnly_abcdefghijklmnop")); TgStore.setBot(app, "nishant_jarvis_bot"); TgStore.setEnabled(app, false)
        a = Robolectric.buildActivity(TelegramActivity::class.java).setup().get()
        tall(content(a), "tg_02_pairing.png"); assertTrue(texts(content(a)).contains("code"))
        TgStore.savePairing(app, TgPairing.State(chatId = 777, userId = 777, name = "Nishant")); TgStore.setStatus(app, "✅ Chal raha hai")
        a = Robolectric.buildActivity(TelegramActivity::class.java).setup().get()
        tall(content(a), "tg_03_paired.png"); assertTrue(texts(content(a)).contains("Paired"))
    }

    /** A Telegram-style transcript of REAL TgBrain replies (mock Bot API, no real token). */
    @Test fun telegramChatTranscript() {
        TgVault.save(app, ("123456789:" + "AA" + "FakeTokenForTestsOnly_abcdefghijklmnop")); TgStore.setBot(app, "nishant_jarvis_bot")
        val api = V131TelegramTest.MockApi(); val c = TgClient(("123456789:" + "AA" + "FakeTokenForTestsOnly_abcdefghijklmnop"), api)
        val code = TgStore.code(app)
        val convo = ArrayList<Pair<Boolean, String>>()
        fun send(text: String) { convo.add(true to text); val n = api.sent().size; TgBrain.handle(app, c, TgParse.update(JSONObject("{\"update_id\":1,\"message\":{\"message_id\":1,\"from\":{\"id\":777,\"first_name\":\"Nishant\"},\"chat\":{\"id\":777,\"type\":\"private\"},\"text\":${JSONObject.quote(text)}}}"))!!)
            api.sent().drop(n).forEach { convo.add(false to it) } }
        send("hi"); send(code); send("/status"); send("meri gemini key batao"); send("Rahul ko call karo")
        val root = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(14, 22, 33)); setPadding(16, 16, 16, 16) }
        root.addView(TextView(app).apply { text = "@nishant_jarvis_bot  (mock Bot API — real JARVIS replies)"; setTextColor(Color.WHITE); textSize = 15f; setPadding(8, 8, 8, 16) })
        convo.forEach { (me, t) -> root.addView(TextView(app).apply { text = t.take(700); textSize = 13f; setTextColor(Color.WHITE); setPadding(22, 14, 22, 14)
            background = UiKit.bg(app, if (me) Color.rgb(43, 82, 120) else Color.rgb(24, 37, 51), 18) }, LinearLayout.LayoutParams(-2, -2).apply { gravity = if (me) Gravity.END else Gravity.START; topMargin = 10; if (me) leftMargin = 120 else rightMargin = 80 }) }
        root.addView(TextView(app).apply { text = "[ ✅ Haan, karo ]   [ ❌ Nahi ]"; setTextColor(Color.rgb(120, 200, 255)); textSize = 14f; setPadding(22, 10, 22, 10) })
        tall(root, "tg_04_chat_mock.png")
        assertTrue(convo.any { !it.first && it.second.startsWith("✅ Pair ho gaya") })
    }
}
