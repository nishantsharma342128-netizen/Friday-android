package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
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
 * v1.35 Ready gallery renders at his M06 width (720 px) → /home/user/tab/files/jarvis_v1.35_screens/.
 * Grids use the REAL thumbnails fetched on the box (/home/user/tab/work/v135/thumbs, pages recorded from the live APIs); without them it falls back to the
 * bundled offline wallpapers so the test still runs anywhere.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V135ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val outDir = File("/home/user/tab/files/jarvis_v1.35_screens").let { if (it.parentFile?.exists() == true) it else File("build/screens135") }
    private val work = File("/home/user/tab/work/v135")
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

    private fun fixture(cat: String): String? = File(work, "fx/wh_$cat.json").takeIf { it.isFile }?.readText() ?: File("src/test/resources/v135/wh_$cat.json").takeIf { it.isFile }?.readText()
    private fun thumbFile(it: ReadyItem): File? {
        val key = if (it.id.startsWith("bing_")) "today_" + it.id.removePrefix("bing_") else "_" + it.id.removePrefix("wh_")
        return File(work, "thumbs").listFiles { f -> f.name.endsWith("$key.jpg") }?.firstOrNull()
    }
    /** Items for a chip with their real thumbnails in the cache; returns how many thumbs were missing. */
    private fun itemsFor(cat: String, n: Int = 12): Pair<List<ReadyItem>, Int> {
        val items = when (cat) {
            ReadyCats.TODAY -> File(work, "fx/bing.json").takeIf { it.isFile }?.let { ReadySources.parseBing(it.readText()) } ?: emptyList()
            ReadyCats.OFFLINE -> ReadyBundle.items(ReadyCats.OFFLINE)
            else -> fixture(cat)?.let { ReadySources.parseWallhaven(it, cat).items } ?: emptyList()
        }.take(n).ifEmpty { ReadyBundle.items(null) }
        var missing = 0
        items.forEach { it ->
            val b = if (it.isAsset) ReadyThumbs.decode(app, it.thumb) else thumbFile(it)?.let { f -> BitmapFactory.decodeFile(f.absolutePath) }
            if (b != null) ReadyThumbs.put(it.thumb, b) else missing++
        }
        return items to missing
    }
    private fun gallery(cat: String, items: List<ReadyItem>, note: String): WallpaperActivity {
        val a = Robolectric.buildActivity(WallpaperActivity::class.java).setup().get()
        a.readyCat = cat; a.readyItems.clear(); a.readyItems.addAll(items); a.readyNote = note
        val f = WallpaperActivity::class.java.getDeclaredField("readyPage"); f.isAccessible = true; f.setInt(a, 1)
        a.render(); return a
    }

    @Test fun readyGalleryPerCategory() {
        val real = File(work, "thumbs").isDirectory
        val cats = listOf(ReadyCats.TRENDING, ReadyCats.TODAY, "anime", "cars", "nature", "space", "dark", "minimal", "superhero", ReadyCats.OFFLINE)
        var totalMissing = 0
        cats.forEachIndexed { i, cat ->
            val (items, missing) = itemsFor(cat)
            totalMissing += missing
            val c = ReadyCats.of(cat)!!
            val a = gallery(cat, items, if (cat == ReadyCats.TODAY) "📅 Roz ki ek nayi photo (Bing), phone ke size mein" else if (cat == ReadyCats.OFFLINE) "📦 App ke andar wale 12 wallpaper (bina internet)" else "${c.chip} · Wallhaven (sirf SFW)")
            assertEquals("ready", a.tab)
            val t = texts(content(a)); assertTrue(t.contains("🖼️ Ready")); assertTrue(t.contains("✨ AI")); assertTrue(t.contains(c.chip))
            tall(content(a), "r%02d_%s.png".format(i + 1, cat), maxH = 2000)
        }
        if (real) assertEquals("thumbnails missing for the recorded pages", 0, totalMissing)
    }

    @Test fun favouritesAndAutoChangeSettings() {
        val (items, _) = itemsFor("cars", 6)
        items.take(4).forEach { ReadyStore.saveFavs(app, ReadyFavs.toggle(ReadyStore.favs(app), it)) }
        val (an, _) = itemsFor("anime", 6); an.take(2).forEach { ReadyStore.saveFavs(app, ReadyFavs.toggle(ReadyStore.favs(app), it)) }
        val a = gallery(ReadyCats.FAV, ReadyStore.favs(app), "❤️ Tere favourites")
        tall(content(a), "r11_favourites.png", maxH = 1700)
        ReadyStore.saveAuto(app, ReadyAuto.Settings(on = true, every = ReadyAuto.DAILY, source = ReadyCats.FAV, target = WallTarget.BOTH, wifiOnly = true))
        ReadyStore.setLastRun(app, "30 Oct, 9:00 AM · badla")
        a.autoOpen = true; a.render()
        assertTrue(texts(content(a)).contains("Auto-change: Roz"))
        tall(content(a), "r12_auto_change.png", maxH = 2200)
        // the other tabs are still there
        a.tab = "ai"; a.render(); assertTrue(texts(content(a)).contains("Banao (AI, unique)")); tall(content(a), "r13_tab_ai.png", maxH = 1600)
        a.tab = "3d"; a.render(); assertTrue(texts(content(a)).contains("3D WALLPAPER")); tall(content(a), "r14_tab_3d.png", maxH = 1600)
        a.tab = "live"; a.render(); assertTrue(texts(content(a)).contains("LIVE WALLPAPER"))
    }

    private fun preview(item: ReadyItem, full: File?, name: String, overlay: Boolean = true, offX: Float = 0f) {
        val i = Intent(app, ReadyPreviewActivity::class.java).putExtra(ReadyPreviewActivity.EXTRA_ITEM, item.toJson().toString())
        val a = Robolectric.buildActivity(ReadyPreviewActivity::class.java, i).setup().get()
        a.pv.fixedTime = "10:08"; a.pv.overlay = overlay; a.pv.offX = offX
        val b = full?.let { BitmapFactory.decodeFile(it.absolutePath) } ?: ReadyThumbs.decode(app, item.full, 1080)
        a.pv.bitmap = b
        val t = texts(content(a)); assertTrue(t.contains("🏠 Home")); assertTrue(t.contains("🔒 Lock")); assertTrue(t.contains("📱 Dono")); assertTrue(t.contains("⬇️ Download")); assertTrue(t.contains("Share")); assertTrue(t.contains("© "))
        screen(content(a), name)
    }
    @Test fun previewScreens() {
        val fulls = File(work, "full").listFiles().orEmpty().sortedBy { it.name }
        fun itemFor(prefix: String, cat: String): Pair<ReadyItem, File?> {
            val f = fulls.firstOrNull { it.name.startsWith(prefix + "_") }
            val id = f?.nameWithoutExtension?.substringAfter('_')
            val all = (listOfNotNull(fixture(cat), File(work, "fx/wh_${cat}_p2.json").takeIf { it.isFile }?.readText())).flatMap { ReadySources.parseWallhaven(it, cat).items }
            val it = all.firstOrNull { x -> x.id == "wh_$id" } ?: ReadyBundle.items(null).first()
            return it to (if (it.isAsset) null else f)
        }
        val (car, cf) = itemFor("cars", "cars"); preview(car, cf, "p01_preview_cars_home.png")
        val (an, af) = itemFor("anime", "anime"); preview(an, af, "p02_preview_anime_clock.png")
        val (sp, sf) = itemFor("space", "space"); preview(sp, sf, "p03_preview_space_no_overlay_dragged.png", overlay = false, offX = 0.8f)
        val off = ReadyBundle.items("dark").first(); preview(off, null, "p04_preview_offline_arc.png")
    }
}
