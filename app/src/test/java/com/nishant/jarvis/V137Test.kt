package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** v1.37: Ready 3D (4K badge, SFW, URLs, recorded Wallhaven pages), live presets/videos, screen reading (routing, summary, fallbacks). Pure JVM. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V137Test {
    private fun fx(name: String): String = File("src/test/resources/v137/$name").readText()

    // ---------------------------------------------------------------- resolution badge
    @Test fun badgeIsTruthful() {
        assertEquals("4K", ReadyRes.badge(2160, 3840)); assertEquals("4K", ReadyRes.badge(3840, 2160)); assertEquals("4K", ReadyRes.badge(3456, 5181))
        assertEquals("4K", ReadyRes.badge(2160, 4320)); assertEquals("4K", ReadyRes.badge(1800, 3840))        // long side 3840 counts
        assertEquals("2K", ReadyRes.badge(2100, 3700)); assertEquals("2K", ReadyRes.badge(1440, 3000)); assertEquals("2K", ReadyRes.badge(1290, 2796))
        assertEquals("FHD", ReadyRes.badge(1080, 1920)); assertEquals("FHD", ReadyRes.badge(1080, 2340))
        assertEquals("HD", ReadyRes.badge(720, 1280)); assertEquals("", ReadyRes.badge(480, 800)); assertEquals("", ReadyRes.badge(0, 0))
        // never "4K" just under the line
        assertFalse(ReadyRes.badge(2159, 3839) == "4K")
    }
    @Test fun downscaleToFitKeepsMemorySmall() {
        assertEquals(4, ReadyRes.sampleFor(7500, 10000, 720, 1600))   // 1875x2500 ≈ 19 MB, not 300 MB
        assertEquals(2, ReadyRes.sampleFor(2160, 3840, 720, 1600))
        assertEquals(1, ReadyRes.sampleFor(1080, 1920, 720, 1600))
        assertEquals(1, ReadyRes.sampleFor(0, 0, 720, 1600))
        val s = ReadyRes.sampleFor(7500, 10000, 720, 1600); assertTrue(7500 / s >= 720 && 10000 / s >= 1600)
    }

    // ---------------------------------------------------------------- Ready 3D
    @Test fun ready3dChipsAndUrls() {
        assertEquals(9, Ready3D.CATS.size); assertTrue(Ready3D.CHIPS.contains(ReadyCats.FAV))
        assertTrue(Ready3D.CATS.none { c -> ReadyCats.ALL.any { it.id == c.id } })
        for (c in Ready3D.CATS) {
            assertEquals(c, ReadyCats.of(c.id)); assertTrue(Ready3D.is3d(c.id))
            val u = ReadySources.forCategory(c, 1)
            assertTrue(u, u.contains("purity=100")); assertTrue(u.contains("ratios=portrait")); assertTrue(u, u.contains("&atleast=" + c.atleast))
            assertTrue(u, Regex("categories=1[01]0").containsMatchIn(u))     // people bit always 0
            assertTrue(u.contains("-women") && u.contains("-girls") && u.contains("-typography"))
            assertFalse(u, u.contains("-anime"))   // measured: "-anime" empties Wallhaven results
        }
        assertTrue(ReadySources.forCategory(Ready3D.of(Ready3D.K4)!!, 1).contains("atleast=2160x3840"))
        assertTrue(ReadySources.forCategory(Ready3D.of(Ready3D.TOP)!!, 1).contains("sorting=favorites"))
        // hero keeps Iron Man / Spider-Man: no "-man"
        assertFalse(ReadySources.forCategory(Ready3D.of("3d_hero")!!, 1).contains("-man"))
        assertFalse(ReadySources.forCategory(Ready3D.of("3d_cars")!!, 1).contains("-man"))
        // queries rotate with pages
        assertTrue(ReadySources.forCategory(Ready3D.of("3d_neon")!!, 2).contains("cyberpunk"))
        // old Ready chips unchanged (no atleast)
        assertFalse(ReadySources.forCategory(ReadyCats.of("cars")!!, 1).contains("atleast"))
    }
    @Test fun recordedWallhaven3dPagesParseSfwOnly() {
        var total = 0
        for (c in Ready3D.CATS) {
            val p = ReadySources.parseWallhaven(fx("wh_${c.id}.json"), c.id)
            assertTrue("${c.id} empty", p.items.isNotEmpty()); total += p.items.size
            val raw = JSONObject(fx("wh_${c.id}.json")).getJSONArray("data")
            for (i in 0 until raw.length()) { val x = raw.getJSONObject(i); assertEquals("sfw", x.getString("purity")); assertTrue(x.getString("category") != "people") }
            p.items.forEach { assertTrue(it.full.startsWith("https://w.wallhaven.cc/")); assertTrue(it.thumb.startsWith("https://")); assertEquals(c.id, it.category)
                val min = minOf(it.w, it.h); if (c.atleast == Ready3D.MIN_4K) assertEquals("4K", ReadyRes.badge(it.w, it.h)) else assertTrue("${it.id} ${it.w}x${it.h}", min >= 1080) }
        }
        assertTrue(total >= 100)
    }
    @Test fun sfwFilterDropsSketchyAndPeople() {
        val o = JSONObject(fx("wh_3d_top.json")); val a = o.getJSONArray("data")
        a.getJSONObject(0).put("purity", "sketchy"); a.getJSONObject(1).put("purity", "nsfw"); a.getJSONObject(2).put("category", "people")
        val p = ReadySources.parseWallhaven(o.toString(), Ready3D.TOP)
        assertTrue(p.dropped >= 3); assertTrue(p.items.size <= a.length() - 3)
        assertTrue(p.items.none { it.id == "wh_" + a.getJSONObject(0).getString("id") || it.id == "wh_" + a.getJSONObject(1).getString("id") || it.id == "wh_" + a.getJSONObject(2).getString("id") })
        assertNull(ReadySfw.clean("sexy 3d girl")); assertNotNull(ReadySfw.clean("3d car"))
    }

    // ---------------------------------------------------------------- live presets + videos
    @Test fun livePresetRegistryAndFrameCap() {
        assertEquals(16, LivePresets.ALL.size); assertEquals(16, LivePresets.IDS.size)
        assertTrue(listOf("hud", "particles", "clock", "matrix").all { LivePresets.isPreset(it) })   // v1.31 ids still work
        for (p in LivePresets.ALL) {
            assertTrue(p.id, LivePresets.fps(p.id, false) in 1..30); assertTrue(LivePresets.fps(p.id, true) <= 15)
            assertTrue(WallLive.fps(p.id, false) <= 30); assertEquals("canvas", WallLive.family(p.id)); assertFalse(WallLive.usesSensor(p.id))
            assertNull(LivePresets.frameDelayMs(p.id, false, visible = false))     // not visible → nothing scheduled
            assertTrue(LivePresets.frameDelayMs(p.id, false, true)!! >= 33)
            assertFalse(WallLive.label(p.id) == p.id)
        }
        assertEquals(30, LivePresets.fps("nebula", false)); assertEquals(15, LivePresets.fps("aurora", true)); assertEquals(1, LivePresets.fps("clock", true))
        assertEquals("aurora", LivePresets.fromWords("aurora live wallpaper laga do")); assertEquals("rain_glass", LivePresets.fromWords("baarish wala live wallpaper"))
        assertEquals("neon_grid", LivePresets.fromWords("neon grid live")); assertNull(LivePresets.fromWords("live wallpaper"))
    }
    @Test fun liveVoiceRoutes() {
        assertEquals(WallCmd.Cmd.Live("aurora"), WallCmd.parse("Jarvis aurora live wallpaper laga do"))
        assertEquals(WallCmd.Cmd.Live("galaxy"), WallCmd.parse("galaxy wala live wallpaper lagao"))
        assertEquals(WallCmd.Cmd.Live("matrix"), WallCmd.parse("matrix live wallpaper"))
        assertEquals(WallCmd.Cmd.Live(""), WallCmd.parse("live wallpaper lagao"))
        val r = WallCmd.parse("ready 3d wallpaper dikhao"); assertTrue(r is WallCmd.Cmd.ThreeD && r.style == "ready")
        val r4 = WallCmd.parse("4k 3d wallpaper dikhao"); assertTrue(r4 is WallCmd.Cmd.ThreeD && r4.style == "ready")
        val rr = WallCmd.parse("3d arc reactor wallpaper laga"); assertTrue(rr is WallCmd.Cmd.ThreeD && rr.style == "reactor")
    }
    @Test fun liveVideosAreFreeLicenceAndSane() {
        assertTrue(LiveVideos.ALL.size >= 10)
        assertEquals(LiveVideos.ALL.size, LiveVideos.ALL.map { it.id }.toSet().size)
        for (v in LiveVideos.ALL) {
            assertTrue(v.url, v.url.startsWith("https://upload.wikimedia.org/wikipedia/commons/transcoded/") && v.url.endsWith(".1080p.vp9.webm"))
            assertTrue(v.thumb.startsWith("https://")); assertTrue(v.page.startsWith("https://commons.wikimedia.org/wiki/File"))
            assertTrue(v.licence, LiveVideos.licenceOk(v.licence)); assertTrue(v.author.isNotBlank()); assertTrue(v.credit.contains("Wikimedia Commons"))
            assertTrue(v.approxMb in 0.5..25.0); assertTrue(v.seconds in 3..60); assertTrue(LiveVideos.isVideo(v.id)); assertFalse(LivePresets.isPreset(v.id))
            assertTrue(v.fileName().matches(Regex("loop_[a-z0-9_]+\\.webm")))
        }
        assertFalse(LiveVideos.licenceOk("All rights reserved")); assertFalse(LiveVideos.licenceOk("Mixkit Stock Video Free License"))
        assertTrue(LiveVideos.USER_AGENT.contains("JarvisApp") && LiveVideos.USER_AGENT.contains("@"))
    }
    @Test fun videoCachePolicy() {
        val mb = 1024L * 1024
        val fs = listOf(LiveVideoCache.F("a", 10 * mb, 1), LiveVideoCache.F("b", 10 * mb, 5), LiveVideoCache.F("c", 10 * mb, 4), LiveVideoCache.F("d", 10 * mb, 3), LiveVideoCache.F("e", 10 * mb, 2), LiveVideoCache.F("f", 10 * mb, 6))
        val del = LiveVideoCache.toDelete(fs, inUse = "a")
        assertFalse(del.contains("a")); assertEquals(listOf("e"), del.filter { it != "d" && it != "c" && it != "b" && it != "f" }); assertEquals(2, del.size)
        // size cap: 3 x 30 MB with an 80 MB cap → the oldest goes even though under the count
        val big = listOf(LiveVideoCache.F("x", 30 * mb, 3), LiveVideoCache.F("y", 30 * mb, 2), LiveVideoCache.F("z", 30 * mb, 1))
        assertEquals(listOf("z"), LiveVideoCache.toDelete(big, null))
        assertTrue(LiveVideoCache.complete(100, 100)); assertFalse(LiveVideoCache.complete(99, 100)); assertTrue(LiveVideoCache.complete(55, -1)); assertFalse(LiveVideoCache.complete(0, -1))
    }

    // ---------------------------------------------------------------- screen reading: routing
    private val SCREEN_YES = listOf(
        "Jarvis screen par kya hai", "jarvis screen pe kya hai", "screen pe kya likha hai", "Jarvis screen padh", "screen padho", "jarvis meri screen pe kya hai",
        "ye kya hai", "Jarvis ye kya hai", "yeh kya hai batao", "screen pe kya chal raha hai", "screen par kya dikh raha hai", "jarvis screen read karo",
        "read my screen", "what's on my screen", "what is on the screen", "screen dekh ke batao", "is screen pe kya hai", "screen pe kya kya hai",
        "जार्विस स्क्रीन पर क्या है", "स्क्रीन पे क्या लिखा है", "ये क्या है", "स्क्रीन पढ़ो", "hey jarvis screen me kya hai", "ispe kya likha hai",
        "screen ka matlab batao", "describe my screen", "what's this", "jarvis screen padh ke sunao", "screen par kya likha hua hai", "display pe kya hai")
    private val SCREEN_NO = listOf("screenshot lo", "screen lock karo", "brightness badhao", "is photo mein kya hai", "torch on karo", "jarvis", "wallpaper badlo",
        "screen recording start karo", "screen timeout badhao", "aaj ka mausam kya hai", "ye kya bakwas hai yaar tum kuch kaam ke nahi ho kya sach mein", "home screen pe wallpaper lagao",
        "whatsapp kholo", "kya hai")
    @Test fun screenReadRoutingPhrases() {
        assertTrue(SCREEN_YES.size >= 30)
        for (p in SCREEN_YES) {
            assertNotNull("should read screen: $p", ScreenReadParser.parse(p))
            val c = CommandParser.parse(p)
            assertTrue("$p → $c", c == Cmd.ReadScreen)
        }
        for (p in SCREEN_NO) assertNull("not a screen read: $p", ScreenReadParser.parse(p))
        assertFalse(CommandParser.parse("is photo mein kya hai") == Cmd.ReadScreen)
        assertFalse(CommandParser.parse("screenshot lo") == Cmd.ReadScreen)
        assertEquals(ScreenReadParser.Kind.READ, ScreenReadParser.parse("screen pe kya likha hai")!!.kind)
        assertEquals(ScreenReadParser.Kind.READ, ScreenReadParser.parse("screen padh")!!.kind)
        assertEquals(ScreenReadParser.Kind.WHAT, ScreenReadParser.parse("ye kya hai")!!.kind)
        // the torch guard is untouched: a screen read never contains torch words and never becomes torch
        assertFalse(ActionGuard.hasTorchWords("Jarvis screen par kya hai"))
    }

    // ---------------------------------------------------------------- accessibility summarizer (fixture node trees)
    private fun nodes(name: String): List<SNode> { val a = JSONArray(fx(name)); return (0 until a.length()).map { val o = a.getJSONObject(it)
        SNode(o.optString("text"), o.optString("desc"), o.optString("cls"), o.optString("id"), o.optInt("top"), o.optInt("left"), o.optBoolean("click"), o.optBoolean("edit"), o.optBoolean("pw"), o.optBoolean("heading")) } }
    @Test fun summarizerWhatsAppChat() {
        val r = ScreenSummary.summarize("WhatsApp", nodes("nodes_whatsapp.json"))
        assertEquals("Rahul Bhai · online", r.title)
        assertTrue(r.spoken, r.spoken.startsWith("📱 WhatsApp khula hai. Upar: \"Rahul Bhai · online\"."))
        assertTrue(r.lines.any { it.contains("kal 5 baje gym") }); assertTrue(r.buttons.contains("Video call")); assertTrue(r.lines.any { it.startsWith("✏️") })
        assertFalse(r.lines.any { it == "10:24" || it == "87%" })   // status-bar noise skipped
    }
    @Test fun summarizerSkipsPasswordsAndHandlesEmpty() {
        val r = ScreenSummary.summarize("Instagram", nodes("nodes_login.json"))
        assertEquals(1, r.skippedPasswords); assertFalse(r.card.contains("hunter2")); assertTrue(r.spoken.contains("Password wala box maine nahi padha"))
        assertTrue(r.buttons.contains("Log in"))
        val e = ScreenSummary.summarize("Gallery", listOf(SNode(cls = "android.widget.ImageView", top = 400)))
        assertTrue(e.spoken.contains("padhne layak text nahi mila"))
        val yt = ScreenSummary.summarize("YouTube", nodes("nodes_youtube.json"))
        assertTrue(yt.spoken.contains("YouTube khula hai")); assertTrue(yt.lines.any { it.contains("Iron Man") })
    }
    @Test fun ocrExtraOnlyAddsNewText() {
        val ex = ScreenSummary.ocrExtra("WhatsApp\nMEME: When the code works\non first try\n12\nRahul Bhai", listOf("Rahul Bhai", "WhatsApp"))
        assertEquals(listOf("MEME: When the code works", "on first try"), ex)
    }

    // ---------------------------------------------------------------- engine fallbacks
    private val ask = ScreenReadParser.parse("Jarvis screen par kya hai")!!
    private fun input(key: Boolean = true, online: Boolean = true, shot: Boolean = true, secure: Boolean = false, access: Boolean = true) =
        ScreenReadEngine.Input(ask, "WhatsApp", "com.whatsapp", nodes("nodes_whatsapp.json"), secure, shot, key, online, access)
    @Test fun geminiUsedWhenKeyWorks() {
        var prompt = ""
        val a = ScreenReadEngine.answer(input(), { "OCR" }) { p -> prompt = p; "WhatsApp mein Rahul se chat khuli hai, wo kal 5 baje gym ka bol raha hai." }
        assertEquals(ScreenReadEngine.Source.GEMINI, a.source); assertTrue(a.spoken.contains("Rahul"))
        assertTrue(prompt.contains("Rahul Bhai")); assertTrue(prompt.contains("Password, OTP"))
    }
    @Test fun quotaFallsBackOffline() {
        val a = ScreenReadEngine.answer(input(), { "MEME: When the code works" }) { throw ScreenReadEngine.VisionError(429, "quota") }
        assertEquals(ScreenReadEngine.Source.OFFLINE_OCR, a.source); assertTrue(a.note.contains("quota")); assertTrue(a.spoken.contains("WhatsApp khula hai")); assertTrue(a.spoken.contains("MEME"))
        val b = ScreenReadEngine.answer(input(), null) { throw RuntimeException("timeout") }
        assertEquals(ScreenReadEngine.Source.OFFLINE, b.source); assertTrue(b.note.contains("Internet"))
        val k = ScreenReadEngine.answer(input(), null) { throw ScreenReadEngine.VisionError(403, "bad key") }
        assertTrue(k.note.contains("key"))
    }
    @Test fun noKeyOrNoNetNeverCallsGemini() {
        var calls = 0
        val a = ScreenReadEngine.answer(input(key = false), null) { calls++; "x" }
        val b = ScreenReadEngine.answer(input(online = false), null) { calls++; "x" }
        assertEquals(0, calls); assertEquals(ScreenReadEngine.Source.OFFLINE, a.source); assertTrue(a.note.contains("key")); assertTrue(b.note.contains("Internet"))
        val c = ScreenReadEngine.answer(input(shot = false), { calls++; "x" }) { calls++; "x" }
        assertEquals(0, calls); assertTrue(c.spoken.contains("WhatsApp"))
    }
    @Test fun secureScreenAndNoAccessAreHonest() {
        var calls = 0
        val s = ScreenReadEngine.answer(input(secure = true), { calls++; "secret" }) { calls++; "x" }
        assertEquals(ScreenReadEngine.Source.BLOCKED, s.source); assertEquals(0, calls); assertFalse(s.spoken.contains("Rahul")); assertTrue(s.spoken.contains("protected"))
        val n = ScreenReadEngine.answer(input(access = false), null, null)
        assertEquals(ScreenReadEngine.Source.NO_ACCESS, n.source); assertTrue(n.spoken.contains("Screen Control"))
    }
}
