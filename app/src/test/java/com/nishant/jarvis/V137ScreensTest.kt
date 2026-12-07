package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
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
 * v1.37 renders at his M06 width (720 px) → /home/user/tab/files/jarvis_v1.37_screens/: Ready 3D grids with REAL thumbnails fetched on the box
 * (/home/user/tab/work/v137, pages recorded from the live Wallhaven API), the Live gallery (16 presets drawn by the real painter + Commons posters),
 * live previews, and the screen-read answer in the HUD glass card. Demo frames of 4 presets → build/v137_demo (ffmpeg → mp4 outside the test).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V137ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.37_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens137") }
    private val work = File("/home/user/tab/work/v137")
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun texts(v: View, out: StringBuilder = StringBuilder()): String { if (v is TextView) out.append(v.text).append('\n'); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out.toString() }
    private fun scrolls(v: View): List<ScrollView> = if (v is ScrollView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList()
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun content(a: android.app.Activity): View = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
    private fun tall(root: View, name: String, maxH: Int = 2400, w: Int = 720) {
        idle()
        val content = scrolls(root).firstOrNull()?.getChildAt(0) ?: root
        content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(600, 8000); content.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, minOf(h, maxH), Bitmap.Config.ARGB_8888); b.eraseColor(0xFF051B21.toInt()); content.draw(Canvas(b)); save(b, name)
    }
    private fun screen(root: View, name: String, w: Int = 720, h: Int = 1600) {
        idle(); root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(b)); save(b, name)
    }

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = ""
        Prefs.persona = Persona.JARVIS; Prefs.greeting = false; Prefs.listenOnOpen = false; Prefs.serviceWanted = false
        WallpaperActivity.autoLoad = false
        app.getSharedPreferences("jarvis_ready", Context.MODE_PRIVATE).edit().clear().commit()
        ReadyNet.getBytes = { _, _ -> Net.Bytes(404, "text/plain", ByteArray(0)) }
        ReadyNet.getText = { throw NetError(503, "offline in test") }
    }

    private fun fixture(cat: String): String = File(work, "fx/wh_$cat.json").takeIf { it.isFile }?.readText() ?: File("src/test/resources/v137/wh_$cat.json").readText()
    private fun thumbFile(cat: String, it: ReadyItem): File? = File(work, "thumbs/${cat}_${it.id.removePrefix("wh_")}.jpg").takeIf { f -> f.isFile && f.length() > 0 }
    private fun itemsFor(cat: String, n: Int = 12): Pair<List<ReadyItem>, Int> {
        val items = ReadySources.parseWallhaven(fixture(cat), cat).items.take(n)
        var missing = 0
        items.forEach { val b = thumbFile(cat, it)?.let { f -> BitmapFactory.decodeFile(f.absolutePath) }; if (b != null) ReadyThumbs.put(it.thumb, b) else missing++ }
        return items to missing
    }

    @Test fun ready3dGalleryWithRealThumbs() {
        val real = File(work, "thumbs").isDirectory
        var missing = 0
        listOf(Ready3D.TOP, Ready3D.K4, "3d_cars", "3d_neon", "3d_space", "3d_hero", "3d_abstract", "3d_amoled", "3d_minimal").forEachIndexed { i, cat ->
            val (items, miss) = itemsFor(cat); missing += miss
            assertTrue("$cat has items", items.isNotEmpty())
            val a = Robolectric.buildActivity(WallpaperActivity::class.java).setup().get()
            a.readyCat = cat; a.tab = "3d"; a.readyItems.clear(); a.readyItems.addAll(items); a.readyNote = ReadyCats.of(cat)!!.chip + " · Wallhaven (sirf SFW) · " + (if (cat == Ready3D.K4) "sirf 4K" else "HD se upar")
            val f = WallpaperActivity::class.java.getDeclaredField("readyPage"); f.isAccessible = true; f.setInt(a, 1)
            a.render()
            assertEquals(cat, a.readyCat)
            val t = texts(content(a)); assertTrue(t.contains("READY 3D WALLPAPERS")); assertTrue(t.contains(ReadyCats.of(cat)!!.chip)); assertTrue(t.contains("3D WALLPAPER · LIVE"))
            if (cat == Ready3D.K4) assertEquals(items.size, Regex("(?m)^4K$").findAll(t).count())
            tall(content(a), "d%02d_ready3d_%s.png".format(i + 1, cat), maxH = 2300)
        }
        if (real) assertEquals("thumbnails missing", 0, missing)
    }

    @Test fun readyTabStillWorksAndTabsKeepTheirChip() {
        val a = Robolectric.buildActivity(WallpaperActivity::class.java).setup().get()
        assertEquals("ready", a.tab); val main = a.readyCat; assertTrue(!Ready3D.is3d(main))
        a.tab = "3d"; a.render(); assertEquals(Ready3D.TOP, a.readyCat)
        a.tab = "ready"; a.render(); assertEquals(main, a.readyCat)
        a.tab = "3d"; a.render(); assertEquals(Ready3D.TOP, a.readyCat)
    }

    private fun videoThumbs() {
        val map = File(work, "vthumbs/map.json").takeIf { it.isFile }?.let { JSONObject(it.readText()) } ?: return
        LiveVideos.ALL.forEach { v -> map.optString(v.id).takeIf { it.isNotBlank() }?.let { p -> BitmapFactory.decodeFile(p)?.let { ReadyThumbs.put(v.thumb, it) } } }
    }

    @Test fun liveGalleryAndPreviews() {
        videoThumbs()
        val a = Robolectric.buildActivity(WallpaperActivity::class.java).setup().get()
        a.tab = "live"; a.render()
        val t = texts(content(a))
        LivePresets.ALL.forEach { assertTrue(it.chip, t.contains(it.chip)) }
        LiveVideos.ALL.forEach { assertTrue(it.label, t.contains(it.label)) }
        assertTrue(t.contains("READY LIVE WALLPAPERS")); assertTrue(t.contains("lock screen pe live nahi"))
        tall(content(a), "l01_live_gallery.png", maxH = 3000)
        // preset preview
        val pi = Intent(app, LivePreviewActivity::class.java).putExtra(LivePreviewActivity.EXTRA_ID, "nebula")
        val p = Robolectric.buildActivity(LivePreviewActivity::class.java, pi).setup().get()
        p.presetView!!.animate = false
        val pt = texts(content(p)); assertTrue(pt.contains("Home screen pe lagao")); assertTrue(pt.contains("Lock screen pe iski photo")); assertTrue(pt.contains("Set wallpaper"))
        screen(content(p), "l02_preview_nebula.png")
        listOf("rain_glass", "neon_grid", "aurora").forEachIndexed { i, id -> val q = Robolectric.buildActivity(LivePreviewActivity::class.java, Intent(app, LivePreviewActivity::class.java).putExtra(LivePreviewActivity.EXTRA_ID, id)).setup().get()
            q.presetView!!.animate = false; screen(content(q), "l0${3 + i}_preview_$id.png") }
        // video preview (poster until the clip streams)
        val vi = Intent(app, LivePreviewActivity::class.java).putExtra(LivePreviewActivity.EXTRA_ID, "v_waterfall")
        val v = Robolectric.buildActivity(LivePreviewActivity::class.java, vi).setup().get()
        val vt = texts(content(v)); assertTrue(vt.contains("Wikimedia Commons")); assertTrue(vt.contains("CC BY 4.0"))
        screen(content(v), "l06_preview_video_waterfall.png")
    }

    @Test fun everyPresetDrawsAndMoves() {
        val w = 240; val h = 533
        val sheet = Bitmap.createBitmap(w * 4 + 50, h * 4 + 50, Bitmap.Config.ARGB_8888); val sc = Canvas(sheet); sc.drawColor(0xFF051B21.toInt())
        val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 20f; typeface = Typeface.DEFAULT_BOLD; setShadowLayer(4f, 0f, 0f, Color.BLACK) }
        LivePresets.ALL.forEachIndexed { i, p ->
            val a = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); PresetPainter.draw(Canvas(a), w, h, p.id, 5_000L)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); PresetPainter.draw(Canvas(b), w, h, p.id, if (p.id == "clock") 7_000L else 5_400L)
            val px = IntArray(w * h); a.getPixels(px, 0, w, 0, 0, w, h); val qx = IntArray(w * h); b.getPixels(qx, 0, w, 0, 0, w, h)
            assertTrue("${p.id} not blank", px.toSet().size > 50)
            assertTrue("${p.id} animates", px.indices.count { px[it] != qx[it] } > 30)
            val x = 10 + (i % 4) * (w + 10); val y = 10 + (i / 4) * (h + 10)
            sc.drawBitmap(a, x.toFloat(), y.toFloat(), null); sc.drawText(p.chip, x + 8f, y + h - 14f, lp)
        }
        save(sheet, "l07_all_16_presets.png")
    }

    /** 4 presets × 3 s × 30 fps at 360x800 for the demo video (encoded outside the test). */
    @Test fun demoFrames() {
        val dir = File("build/v137_demo").apply { deleteRecursively(); mkdirs() }
        val w = 360; val h = 800; var n = 0
        val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 26f; typeface = Typeface.DEFAULT_BOLD; setShadowLayer(6f, 0f, 0f, Color.BLACK) }
        for (id in listOf("reactor_pulse", "rain_glass", "neon_grid", "aurora", "galaxy")) for (f in 0 until 90) {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); PresetPainter.draw(c, w, h, id, 4_000L + f * 33L)
            c.drawText(LivePresets.of(id)!!.chip, 20f, h - 30f, lp)
            FileOutputStream(File(dir, "f%04d.png".format(n++))).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertEquals(450, n)
    }

    private fun nodes(): List<SNode> { val a = JSONArray(File("src/test/resources/v137/nodes_whatsapp.json").readText()); return (0 until a.length()).map { val o = a.getJSONObject(it)
        SNode(o.optString("text"), o.optString("desc"), o.optString("cls"), o.optString("id"), o.optInt("top"), o.optInt("left"), o.optBoolean("click"), o.optBoolean("edit"), o.optBoolean("pw"), o.optBoolean("heading")) } }

    /** A plain mock of the chat screen the fixture describes (the HUD is the real view). */
    private fun chatMock(c: Canvas, W: Int, H: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF0B141A.toInt(); c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
        p.color = 0xFF1F2C34.toInt(); c.drawRect(0f, 0f, W.toFloat(), 170f, p)
        p.color = Color.WHITE; p.textSize = 34f; p.typeface = Typeface.DEFAULT_BOLD; c.drawText("Rahul Bhai", 130f, 110f, p)
        p.textSize = 22f; p.typeface = Typeface.DEFAULT; p.color = 0xFF8696A0.toInt(); c.drawText("online", 130f, 145f, p)
        p.color = 0xFF25D366.toInt(); c.drawCircle(75f, 110f, 38f, p)
        fun bubble(y: Float, s: String, me: Boolean) { p.textSize = 28f; val tw = p.measureText(s); val x = if (me) W - 40f - tw - 30f else 40f
            p.color = if (me) 0xFF005C4B.toInt() else 0xFF1F2C34.toInt(); c.drawRoundRect(x, y, x + tw + 30f, y + 64f, 18f, 18f, p); p.color = Color.WHITE; c.drawText(s, x + 15f, y + 42f, p) }
        bubble(400f, "Bhai kal 5 baje gym chalega?", false); bubble(500f, "Haan pakka", true); bubble(600f, "BolCut ka edit bhej diya, dekh lena", false)
        p.color = 0xFF1F2C34.toInt(); c.drawRoundRect(20f, H - 120f, W - 110f, H - 50f, 35f, 35f, p); p.color = 0xFF8696A0.toInt(); p.textSize = 26f; c.drawText("Message", 70f, H - 75f, p)
    }

    @Test fun screenReadAnswerCard() {
        val W = 720; val H = 1600
        val ask = ScreenReadParser.parse("Jarvis screen par kya hai")!!
        val offline = ScreenReadEngine.answer(ScreenReadEngine.Input(ask, "WhatsApp", "com.whatsapp", nodes(), false, true, false, true), { "BolCut ka edit bhej diya, dekh lena" }, null)
        assertEquals(ScreenReadEngine.Source.OFFLINE, offline.source)
        val blocked = ScreenReadEngine.answer(ScreenReadEngine.Input(ask, "PhonePe", "com.phonepe.app", nodes(), true, false, true, true), null, null)
        listOf(Triple(offline, "s01_screen_read_offline_card.png", "Jarvis screen par kya hai"), Triple(blocked, "s02_screen_read_secure_blocked.png", "Jarvis screen par kya hai")).forEach { (ans, name, heard) ->
            val v = HudView(app); v.orb.animate = false; v.dotOrb.animate = false
            val now = 1_000_000L; v.clock = { now }; v.orb.clock = { now }; v.dotOrb.clock = { now }
            v.applyPersona(Persona.JARVIS); v.stateSource = { JState.SPEAKING }; v.rmsSource = { 0f }
            v.setChips(HudCore.chips(HudCore.ChipCtx(21, Persona.JARVIS)))
            v.heard(heard); v.replyText(ans.spoken, now - 60_000); v.tick(now)
            val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val c = Canvas(b); chatMock(c, W, H)
            val w = W - 40
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, w, v.measuredHeight)
            c.save(); c.translate(20f, H - 150f - v.measuredHeight); v.draw(c); c.restore()
            assertEquals(ans.spoken, v.reply.text.toString())
            save(b, name)
        }
        assertTrue(offline.spoken.contains("WhatsApp khula hai")); assertTrue(blocked.spoken.contains("protected"))
    }
}
