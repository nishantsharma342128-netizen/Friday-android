package com.nishant.jarvis

import android.app.WallpaperManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

/** v1.35 READY wallpaper gallery: parsers on JSON recorded from the live APIs on the box (2026-10-30), SFW filter, query mapping, flags, auto-change, voice routing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V135ReadyTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private fun fx(n: String) = File("src/test/resources/v135/$n").readText()

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app)
        app.getSharedPreferences("jarvis_ready", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("jarvis_wall", Context.MODE_PRIVATE).edit().clear().commit()
        ReadyNet.getBytes = { _, _ -> Net.Bytes(404, "text/plain", ByteArray(0)) }
        ReadyNet.getText = { throw NetError(503, "offline in test") }
    }

    // ---------------------------------------------------------------- sources
    @Test fun wallhavenParserOnRecordedPages() {
        for (n in listOf("wh_anime.json", "wh_cars.json", "wh_superhero.json", "wh_trending.json")) {
            val p = ReadySources.parseWallhaven(fx(n), "x")
            assertTrue(n, p.items.size >= 10)
            p.items.forEach {
                assertTrue(it.id, it.id.startsWith("wh_")); assertEquals("Wallhaven", it.source)
                assertTrue(it.thumb, it.thumb.startsWith("https://th.wallhaven.cc/orig/") || it.thumb.startsWith("https://th.wallhaven.cc/lg/"))
                assertTrue(it.full, it.full.startsWith("https://w.wallhaven.cc/full/"))
                assertTrue(it.h > it.w)   // portrait only
                assertTrue(it.bytes <= ReadySources.MAX_BYTES)
            }
            assertTrue(p.lastPage >= 1)
        }
    }
    @Test fun sfwFilterDropsSketchyNsfwPeopleAndHugeFiles() {
        val p = ReadySources.parseWallhaven(fx("wh_mixed.json"), "anime")
        assertEquals(listOf("wh_aaa111", "wh_fff666"), p.items.map { it.id })
        assertEquals(4, p.dropped); assertEquals(3, p.lastPage)
        assertEquals("https://th.wallhaven.cc/orig/aa/aaa111.jpg", p.items[0].thumb)
        assertEquals("https://th.wallhaven.cc/lg/ff/fff666.jpg", p.items[1].thumb)   // no "original" → large
        assertTrue(ReadySfw.ok("sfw", "general")); assertFalse(ReadySfw.ok("sketchy", "general")); assertFalse(ReadySfw.ok("nsfw", "anime")); assertFalse(ReadySfw.ok("sfw", "people"))
        assertTrue(ReadySources.parseWallhaven("not json").items.isEmpty())
    }
    @Test fun searchWordsAreGuarded() {
        listOf("sexy anime girl", "hot girls", "nsfw", "bikini beach", "hentai", "Nude art", "ecchi").forEach { assertNull(it, ReadySfw.clean(it)) }
        assertEquals("neon city", ReadySfw.clean("  neon   city!! "))
        assertEquals("Goku", ReadySfw.clean("Goku"))
        assertNull(ReadySfw.clean("   "))
    }
    @Test fun bingAndPicsumParsers() {
        val b = ReadySources.parseBing(fx("bing.json"))
        assertEquals(8, b.size)
        b.forEach { assertTrue(it.full, it.full.startsWith("https://www.bing.com/th?id=OHR.") && it.full.endsWith("_1080x1920.jpg")); assertTrue(it.thumb.endsWith("_480x800.jpg")); assertTrue(it.credit.startsWith("Bing · ")); assertEquals(ReadyCats.TODAY, it.category) }
        val p = ReadySources.parsePicsum(fx("picsum.json"), 720, 1600)
        assertEquals(30, p.size)
        assertTrue(p[0].full.matches(Regex("https://picsum\\.photos/id/\\d+/720/1600"))); assertTrue(p[0].credit.endsWith("Unsplash"))
        assertTrue(ReadySources.parseBing("{}").isEmpty()); assertTrue(ReadySources.parsePicsum("[]").isEmpty())
    }
    @Test fun categoryToQueryMapping() {
        val cars = ReadyCats.of("cars")!!
        val u1 = ReadySources.forCategory(cars, 1)
        assertTrue(u1, u1.startsWith("https://wallhaven.cc/api/v1/search?purity=100&categories=100&ratios=portrait&sorting=relevance&page=1&q=car%20-women"))
        assertTrue(ReadySources.forCategory(cars, 2).contains("q=supercar%20"))
        assertTrue(ReadySources.forCategory(cars, 3).contains("q=jdm%20"))
        assertTrue(ReadySources.forCategory(cars, 7).let { it.contains("q=car%20") && it.contains("page=2") })   // queries rotate, then page 2
        assertTrue(ReadySources.forCategory(ReadyCats.of("anime")!!, 1).contains("categories=010"))
        assertTrue(ReadySources.forCategory(ReadyCats.of("superhero")!!, 1).contains("q=Iron%20Man"))
        assertTrue(ReadySources.forCategory(ReadyCats.of("dark")!!, 1).contains("q=dark%20minimalism"))
        val tr = ReadySources.forCategory(ReadyCats.of(ReadyCats.TRENDING)!!, 1)
        assertTrue(tr, tr.contains("sorting=toplist") && tr.contains("topRange=1y"))
        // people category can never be switched on, purity is always SFW, the exclusions ride every query (search too)
        assertTrue(ReadySources.wallhaven("x", "111", "relevance", 1).contains("categories=110"))
        for (u in listOf(u1, tr, ReadySources.search("tiger", 1), ReadySources.forCategory(cars, 2, random = true, seed = "abc"))) {
            assertTrue(u, u.contains("purity=100&")); assertTrue(u.contains("ratios=portrait")); assertTrue(u, u.contains("-girls%20-model"))
        }
        assertTrue(ReadySources.forCategory(cars, 1, random = true, seed = "ab!c9").contains("sorting=random&page=1&q=car") )
        assertTrue(ReadySources.forCategory(cars, 1, random = true, seed = "ab!c9").endsWith("&seed=abc9"))
        // every browse chip exists with queries; voice words find them
        ReadyCats.BROWSE.forEach { assertTrue(it, ReadyCats.of(it)!!.queries.isNotEmpty()) }
        assertEquals("cars", ReadyCats.fromWords("gaadi wala")?.id); assertEquals("superhero", ReadyCats.fromWords("iron man ka")?.id); assertEquals("dark", ReadyCats.fromWords("amoled")?.id)
        assertEquals("space", ReadyCats.fromWords("antariksh")?.id); assertNull(ReadyCats.fromWords("tum kaise ho"))
    }

    // ---------------------------------------------------------------- crop + flags
    @Test fun cropMaths() {
        assertEquals(ReadyCrop.R(108, 0, 972, 1920), ReadyCrop.rect(1080, 1920, 720, 1600))
        assertEquals(ReadyCrop.R(216, 0, 1080, 1920), ReadyCrop.rect(1080, 1920, 720, 1600, offX = 1f))
        assertEquals(ReadyCrop.R(0, 0, 864, 1920), ReadyCrop.rect(1080, 1920, 720, 1600, offX = -5f))
        val land = ReadyCrop.rect(1920, 1080, 720, 1600); assertEquals(486, land.width); assertEquals(1080, land.height); assertEquals(717, land.left)
        val tall = ReadyCrop.rect(1000, 3000, 720, 1600); assertEquals(1000, tall.width); assertEquals(2222, tall.height); assertEquals(389, tall.top)
        assertEquals(0f, ReadyCrop.drag(0f, 50f, 720, 0), 0.0001f)
        assertTrue(ReadyCrop.drag(0f, 50f, 720, 200) < 0f); assertEquals(1f, ReadyCrop.drag(0.9f, -999f, 720, 200), 0.0001f)
    }
    @Test fun setTargetFlags() {
        assertEquals(WallpaperManager.FLAG_SYSTEM, ReadyTarget.flags(WallTarget.HOME))
        assertEquals(WallpaperManager.FLAG_LOCK, ReadyTarget.flags(WallTarget.LOCK))
        assertEquals(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK, ReadyTarget.flags(WallTarget.BOTH))
        for (t in 1..3) assertEquals(WallApply.flags(t), ReadyTarget.flags(t))
        assertEquals(WallTarget.LOCK, ReadyTarget.parse("lock")); assertEquals(WallTarget.BOTH, ReadyTarget.parse("3")); assertNull(ReadyTarget.parse(""))
    }

    // ---------------------------------------------------------------- auto-change
    @Test fun autoChangeSpecAndPicking() {
        val s = ReadyAuto.Settings()
        assertFalse(s.on)   // OFF by default
        assertEquals(s, ReadyAuto.Settings.parse(s.toJson())); assertEquals(ReadyAuto.Settings(), ReadyAuto.Settings.parse("garbage"))
        val on = s.copy(on = true, every = ReadyAuto.SIX, source = "anime", target = WallTarget.LOCK, wifiOnly = true)
        assertEquals(on, ReadyAuto.Settings.parse(on.toJson()))
        assertEquals(24 * 3_600_000L, ReadyAuto.periodMs(ReadyAuto.DAILY)); assertEquals(6 * 3_600_000L, ReadyAuto.periodMs(ReadyAuto.SIX)); assertEquals(3_600_000L, ReadyAuto.periodMs(ReadyAuto.HOURLY))
        assertEquals("unmetered", ReadyAuto.jobSpec(on, false).network)
        assertEquals("any", ReadyAuto.jobSpec(on.copy(wifiOnly = false), false).network)
        assertEquals("none", ReadyAuto.jobSpec(on.copy(source = ReadyCats.FAV), true).network)   // favourites are on the phone
        assertEquals("unmetered", ReadyAuto.jobSpec(on.copy(source = ReadyCats.FAV), false).network)
        val js = ReadyAuto.jobSpec(on, false); assertTrue(js.batteryNotLow); assertTrue(js.persisted); assertEquals(js.periodMs / 4, js.flexMs)
        val pool = (1..5).map { ReadyItem("i$it", "t", "t", "f", "c") }
        repeat(30) { assertTrue(ReadyAuto.pick(pool, listOf("i1", "i2", "i3", "i4"), Random(it))!!.id == "i5") }
        repeat(30) { assertTrue(ReadyAuto.pick(pool, pool.map { p -> p.id }, Random(it))!!.id != "i5") }   // all used → anything but the last one
        assertNull(ReadyAuto.pick(emptyList(), emptyList()))
        var r = emptyList<String>(); (1..20).forEach { r = ReadyAuto.pushRecent(r, "x$it") }; assertEquals(12, r.size); assertEquals("x20", r.last())
        assertEquals("Band", ReadyAuto.describe(s)); assertTrue(ReadyAuto.describe(on).contains("Har 6 ghante")); assertTrue(ReadyAuto.describe(on).contains("sirf WiFi"))
    }
    @Test fun autoChangeSchedulesOneBatterySafeJob() {
        val js = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        assertTrue(ReadyAutoJob.schedule(app, ReadyAuto.Settings(on = true, every = ReadyAuto.SIX, source = "nature", wifiOnly = true)))
        val j = js.getPendingJob(ReadyAutoJob.JOB_ID)!!
        assertTrue(j.isPeriodic); assertEquals(6 * 3_600_000L, j.intervalMillis); assertTrue(j.isPersisted); assertTrue(j.isRequireBatteryNotLow)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, j.networkType)
        assertEquals(ReadyAutoService::class.java.name, j.service.className)
        assertTrue(ReadyAutoJob.schedule(app, ReadyAuto.Settings(on = true, every = ReadyAuto.HOURLY, source = "space", wifiOnly = false)))
        assertEquals(1, js.allPendingJobs.count { it.id == ReadyAutoJob.JOB_ID })   // replaced, not duplicated
        assertEquals(3_600_000L, js.getPendingJob(ReadyAutoJob.JOB_ID)!!.intervalMillis); assertEquals(JobInfo.NETWORK_TYPE_ANY, js.getPendingJob(ReadyAutoJob.JOB_ID)!!.networkType)
        assertFalse(ReadyAutoJob.schedule(app, ReadyAuto.Settings(on = false)))
        assertNull(js.getPendingJob(ReadyAutoJob.JOB_ID))
    }

    // ---------------------------------------------------------------- voice / chat routing
    @Test fun voiceRoutesReadyAsks() {
        fun ready(t: String) = WallCmd.parse(t) as? WallCmd.Cmd.Ready
        assertEquals(WallCmd.Cmd.Ready("anime", null), WallCmd.parse("anime wallpaper laga do"))
        assertEquals(WallCmd.Cmd.Ready(ReadyCats.TRENDING, null), WallCmd.parse("Jarvis wallpaper badlo"))
        assertEquals(WallCmd.Cmd.Ready(ReadyCats.TRENDING, null), WallCmd.parse("wallpaper badlo"))
        assertEquals(WallCmd.Cmd.Ready("dark", WallTarget.LOCK), WallCmd.parse("dark wallpaper lock screen pe"))
        assertEquals(WallCmd.Cmd.Ready(ReadyCats.FAV, null), WallCmd.parse("favourite wallpaper laga"))
        assertEquals(WallCmd.Cmd.Ready("cars", WallTarget.BOTH), WallCmd.parse("JARVIS, cars wala wallpaper dono pe laga"))
        assertEquals("space", ready("space wallpaper chahiye")?.category)
        assertEquals("superhero", ready("superhero wallpaper laga do")?.category)
        assertEquals("superhero", ready("marvel wallpaper lagao")?.category)
        assertEquals(ReadyCats.TODAY, ready("aaj ka wallpaper laga")?.category)
        assertEquals("nature", ready("nature wallpaper home screen pe laga")?.category)
        assertEquals(WallTarget.HOME, ready("nature wallpaper home screen pe laga")?.target)
        assertEquals("minimal", ready("minimal wallpaper")?.category)
        assertEquals("dark", ready("amoled wallpaper laga do")?.category)
        assertEquals(ReadyCats.TRENDING, ready("koi bhi accha wallpaper laga do")?.category)
        assertEquals(ReadyCats.TRENDING, ready("ready wallpaper laga")?.category)
        assertEquals("anime", ready("ready anime wallpaper laga do")?.category)
        // stays with the AI generator / other wallpaper tools
        assertTrue(WallCmd.parse("JARVIS, neon Iron Man wallpaper laga") is WallCmd.Cmd.Generate)
        assertTrue(WallCmd.parse("dark space with planets wala wallpaper bana") is WallCmd.Cmd.Generate)
        assertTrue(WallCmd.parse("Krishna minimal art wallpaper lock screen pe laga") is WallCmd.Cmd.Generate)
        assertTrue(WallCmd.parse("cyberpunk city in rain wallpaper chahiye") is WallCmd.Cmd.Generate)
        assertTrue(WallCmd.parse("anime wallpaper bana") is WallCmd.Cmd.Generate)
        assertTrue(WallCmd.parse("FRIDAY, wallpaper laga neela samundar") is WallCmd.Cmd.Generate)
        assertEquals(WallCmd.Cmd.Open, WallCmd.parse("wallpaper"))
        assertTrue(WallCmd.parse("live wallpaper laga") is WallCmd.Cmd.Live)
        assertTrue(WallCmd.parse("3D wallpaper laga") is WallCmd.Cmd.ThreeD)
        assertEquals(WallCmd.Cmd.Previous, WallCmd.parse("pichla wallpaper wapas"))
        assertNull(WallCmd.parse("anime dekhna hai"))   // no "wallpaper" → not a wallpaper ask
    }
    @Test fun toolLayerCarriesTheReadyCategory() {
        val c = ToolRouter.early("anime wallpaper laga do")!!
        assertEquals("wallpaper", c.tool); assertEquals("anime", c.arg("ready")); assertEquals("", c.arg("target"))
        val l = ToolRouter.early("dark wallpaper lock screen pe")!!; assertEquals("dark", l.arg("ready")); assertEquals(WallTarget.LOCK.toString(), l.arg("target"))
        assertEquals(ReadyCats.FAV, ToolRouter.early("favourite wallpaper laga")!!.arg("ready"))
        assertEquals(ReadyCats.TRENDING, ToolRouter.early("Jarvis wallpaper badlo")!!.arg("ready"))
        assertEquals("", ToolRouter.early("JARVIS, neon Iron Man wallpaper laga")!!.arg("ready"))
        assertTrue(ToolRouter.declarations(Persona.JARVIS).toString().contains("ready gallery category"))
        assertFalse(ChatRoute.resolve("anime wallpaper laga do").feature == "phone_command")
    }

    // ---------------------------------------------------------------- bundle, repo, favourites, apply
    @Test fun bundleIsSmallAndPresent() {
        assertEquals(12, ReadyBundle.ALL.size)
        var total = 0L
        ReadyBundle.ALL.forEach { b -> val f = File("src/main/assets/ready/${b.file}"); assertTrue(b.file, f.isFile); total += f.length(); assertTrue(b.credit.isNotBlank()) }
        assertTrue("bundle $total bytes", total <= 2L * 1024 * 1024)
        assertTrue(ReadyBundle.items("nature").all { it.category == "nature" })
        assertEquals(12, ReadyBundle.items(ReadyCats.OFFLINE).size)
        assertEquals(12, ReadyBundle.items("anime").size)   // nothing bundled for anime → all of them rather than an empty grid
        assertTrue(ReadyBundle.items().all { it.isAsset })
    }
    @Test fun repoUsesSourcesThenFallsBack() {
        ReadyNet.getText = { u -> when { u.startsWith(ReadySources.WH) -> fx("wh_cars.json"); u.startsWith("https://www.bing.com") -> fx("bing.json"); u.startsWith("https://picsum") -> fx("picsum.json"); else -> throw NetError(404, "") } }
        File(app.cacheDir, "ready_pages").deleteRecursively()
        val cars = ReadyRepo.page(app, "cars", 1); assertTrue(cars.items.size >= 10); assertTrue(cars.more); assertTrue(cars.items.all { it.category == "cars" })
        assertEquals(8, ReadyRepo.page(app, ReadyCats.TODAY, 1).items.size); assertTrue(ReadyRepo.page(app, ReadyCats.TODAY, 3).items.isEmpty())
        assertTrue(ReadyRepo.page(app, ReadyCats.SEARCH, 1, "sexy girl").note.startsWith("🚫"))
        assertEquals(12, ReadyRepo.page(app, ReadyCats.OFFLINE, 1).items.size)
        assertTrue(ReadyRepo.page(app, ReadyCats.FAV, 1).items.isEmpty())
        // Wallhaven rate-limits → Picsum + bundled for nature; bundled for anime
        File(app.cacheDir, "ready_pages").deleteRecursively()
        ReadyNet.getText = { u -> if (u.startsWith("https://picsum")) fx("picsum.json") else throw NetError(429, "Too Many Requests") }
        val nat = ReadyRepo.page(app, "nature", 1)
        assertTrue(nat.note.contains("limit")); assertTrue(nat.items.any { it.isAsset }); assertTrue(nat.items.any { it.source.startsWith("Picsum") })
        val an = ReadyRepo.page(app, "anime", 1); assertTrue(an.items.isNotEmpty()); assertTrue(an.items.all { it.isAsset })
        // a page seen once still shows when the net drops (stale cache)
        ReadyNet.getText = { fx("wh_anime.json") }; File(app.cacheDir, "ready_pages").deleteRecursively()
        val first = ReadyRepo.page(app, "anime", 1).items.size
        ReadyNet.getText = { throw NetError(0, "no net") }
        assertEquals(first, ReadyRepo.page(app, "anime", 1).items.size)
    }
    @Test fun favouritesToggleAndPersist() {
        val it = ReadySources.parseWallhaven(fx("wh_anime.json"), "anime").items.first()
        assertTrue(ReadyStore.toggleFav(app, it)); assertTrue(ReadyFavs.has(ReadyStore.favs(app), it.id)); assertEquals(it, ReadyStore.favs(app).first())
        assertFalse(ReadyStore.toggleFav(app, it)); assertTrue(ReadyStore.favs(app).isEmpty())
        var l = emptyList<ReadyItem>(); (1..250).forEach { n -> l = ReadyFavs.toggle(l, ReadyItem("f$n", "s", "t", "f", "c")) }
        assertEquals(ReadyFavs.MAX, l.size); assertEquals("f250", l.first().id)
        assertEquals(l, ReadyItem.listFrom(ReadyItem.listTo(l)))
    }
    @Test fun applyNowSetsAndKeepsHistory() {
        val jpg = ByteArrayOutputStream().also { Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF04717F.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        ReadyNet.getText = { fx("wh_cars.json") }
        ReadyNet.getBytes = { _, _ -> Net.Bytes(200, "image/jpeg", jpg) }
        val r = ReadyApply.applyNow(app, "cars", WallTarget.LOCK)
        assertTrue(r.second, r.first); assertTrue(r.second.contains("Cars")); assertTrue(r.second.contains("🔒 Lock"))
        val h = WallStore.history(app).last(); assertEquals("ready", h.kind); assertEquals(WallTarget.LOCK, h.target); assertTrue(File(h.path).isFile)
        assertEquals(1, ReadyStore.recent(app).size)
        // favourites empty → a clear Hinglish hint, nothing applied
        val f = ReadyApply.applyNow(app, ReadyCats.FAV, null); assertFalse(f.first); assertTrue(f.second.contains("❤️"))
        // every source down → bundled offline wallpaper still applies
        ReadyNet.getText = { throw NetError(0, "no net") }; ReadyNet.getBytes = { _, _ -> throw java.io.IOException("no net") }
        val o = ReadyApply.applyNow(app, "nature", null); assertTrue(o.second, o.first); assertTrue(o.second.contains("JARVIS offline"))
        assertTrue(WallStore.history(app).size >= 2)
    }
}
