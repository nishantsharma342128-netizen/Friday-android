package com.nishant.jarvis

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

/** v1.31 Part 1: his words → precise prompt, wallpaper commands, sources, history, depth split, 3D meshes, tilt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V131WallTest {
    private val work = File("/home/user/tab/work/v131").takeIf { it.parentFile?.isDirectory == true }?.also { it.mkdirs() }

    @Test fun fiveSamplePromptsKeepHisSubjectStyleAndColour() {
        val cases = listOf(
            "JARVIS, neon Iron Man helmet wallpaper laga" to listOf("iron man helmet", "neon"),
            "dark space with planets wala wallpaper bana" to listOf("space", "planets", "dark"),
            "Krishna minimal art wallpaper laga" to listOf("krishna", "minimalist"),
            "cyberpunk city in rain wallpaper chahiye" to listOf("city", "rain", "cyberpunk"),
            "JARVIS arc reactor blue wallpaper laga" to listOf("arc reactor", "blue"))
        val dump = StringBuilder()
        for ((txt, must) in cases) {
            val s = WallPrompt.build(txt)
            val p = s.prompt.lowercase()
            must.forEach { assertTrue("$txt → $p (missing $it)", p.contains(it)) }
            assertTrue(p.contains("no text")); assertTrue(p.contains("vertical phone wallpaper"))
            assertFalse("$txt → ${s.prompt}", s.surprise)
            assertFalse("command words leak: $p", Regex("\\b(?:laga|bana|chahiye|wala)\\b").containsMatchIn(p))
            dump.append(txt).append("\n  → ").append(s.prompt).append('\n')
        }
        work?.let { File(it, "wall_prompts.txt").writeText(dump.toString()) }
    }

    @Test fun hinglishWordsAreTranslated() {
        val s = WallPrompt.build("neela samundar aur pahad raat mein wallpaper laga")
        listOf("blue", "ocean", "mountains", "night").forEach { assertTrue(s.prompt, s.prompt.contains(it)) }
        val sher = WallPrompt.build("khatarnak sher ka wallpaper bana laal aur kaala")
        assertTrue(sher.prompt, sher.prompt.contains("lion")); assertTrue(sher.colors.containsAll(listOf("red", "black"))); assertEquals("fierce", sher.mood)
        val shiv = WallPrompt.build("mahadev ka wallpaper")
        assertTrue(shiv.prompt, shiv.prompt.contains("Lord Shiva"))
        assertTrue(WallPrompt.build("wallpaper badal do").surprise)   // "badal" = change, not clouds
        assertFalse(WallPrompt.build("wallpaper badal do").prompt.contains("clouds"))
    }

    @Test fun targetsAreRead() {
        assertEquals(WallTarget.LOCK, WallPrompt.build("lock screen pe Krishna wallpaper laga").target)
        assertEquals(WallTarget.HOME, WallPrompt.build("home screen pe galaxy wallpaper").target)
        assertEquals(WallTarget.BOTH, WallPrompt.build("dono jagah tiger wallpaper laga").target)
        assertNull(WallPrompt.build("tiger wallpaper laga").target)
    }

    @Test fun commandsParse() {
        assertTrue(WallCmd.parse("JARVIS, neon Iron Man wallpaper laga") is WallCmd.Cmd.Generate)
        assertEquals("hud", (WallCmd.parse("JARVIS HUD live wallpaper laga") as WallCmd.Cmd.Live).style)
        assertEquals("", (WallCmd.parse("live wallpaper laga") as WallCmd.Cmd.Live).style)
        assertEquals("matrix", (WallCmd.parse("matrix wala live wallpaper set kar") as WallCmd.Cmd.Live).style)
        assertEquals("clock", (WallCmd.parse("ghadi wala live wallpaper") as WallCmd.Cmd.Live).style)
        assertEquals("video", (WallCmd.parse("meri video ko live wallpaper bana") as WallCmd.Cmd.Live).style)
        assertEquals("friday", (WallCmd.parse("FRIDAY ki edited video live wallpaper bana") as WallCmd.Cmd.Live).style)
        val d3 = WallCmd.parse("3D wallpaper laga") as WallCmd.Cmd.ThreeD; assertEquals("parallax", d3.style); assertNull(d3.spec)
        assertEquals("reactor", (WallCmd.parse("arc reactor 3d wallpaper laga") as WallCmd.Cmd.ThreeD).style)
        assertEquals("planet", (WallCmd.parse("3d planet wallpaper") as WallCmd.Cmd.ThreeD).style)
        val dp = WallCmd.parse("sher ka 3D wallpaper bana") as WallCmd.Cmd.ThreeD; assertEquals("parallax", dp.style); assertTrue(dp.spec!!.prompt.contains("lion"))
        assertEquals(WallCmd.Cmd.Previous, WallCmd.parse("pichla wallpaper wapas"))
        assertEquals(WallCmd.Cmd.Previous, WallCmd.parse("purana wallpaper wapas laga do"))
        assertEquals(WallCmd.Cmd.Open, WallCmd.parse("wallpaper"))
        assertEquals(WallCmd.Cmd.Open, WallCmd.parse("wallpaper settings kholo"))
        assertTrue(WallCmd.parse("bina internet wallpaper bana") is WallCmd.Cmd.Offline)
        listOf("3d scene mein background blue kar", "image bana sher ki", "photo bhejo", "tum kaise ho").forEach { assertNull(it, WallCmd.parse(it)) }
    }

    @Test fun toolLayerRoutesWallpaperAndTelegram() {
        assertEquals("wallpaper", ToolRouter.early("JARVIS, neon Iron Man wallpaper laga")?.tool)
        assertEquals("live_wallpaper", ToolRouter.early("live wallpaper laga")?.tool)
        assertEquals("wallpaper_3d", ToolRouter.early("3D wallpaper laga")?.tool)
        assertEquals("wallpaper_undo", ToolRouter.early("pichla wallpaper wapas")?.tool)
        assertEquals("telegram", ToolRouter.early("telegram bot setup kar")?.tool)
        assertNull(ToolRouter.early("telegram pe message bhejo")?.takeIf { it.tool == "telegram" })
        listOf("wallpaper", "live_wallpaper", "wallpaper_3d", "wallpaper_undo", "telegram").forEach { assertNotNull(it, ToolBook.byId(it)) }
        // Gemini sees them as function declarations
        val decl = ToolRouter.declarations(Persona.JARVIS).toString()
        assertTrue(decl.contains("\"wallpaper\"")); assertTrue(decl.contains("live_wallpaper")); assertTrue(decl.contains("telegram"))
        // the old picsum path is gone from chat
        assertFalse(ChatRoute.resolve("wallpaper badlo").feature == "phone_command")
    }

    @Test fun sourcesBuildAndParse() {
        val u = WallSources.pollinations("neon Iron Man helmet, no text", 42, 720, 1600)
        assertTrue(u, u.startsWith("https://image.pollinations.ai/prompt/neon%20Iron%20Man"))
        assertTrue(u.contains("seed=42")); assertTrue(u.contains("width=720")); assertTrue(u.contains("height=1696")); assertTrue(u.contains("nologo=true"))
        assertTrue(WallSources.pollLimited(402, "{\"error\":{\"code\":\"FREE_LIMIT\"}}")); assertFalse(WallSources.pollLimited(200, "jpeg"))
        val b = WallSources.hordeBody("tiger", WallPrompt.NEGATIVE)
        assertTrue(b.getString("prompt").contains(" ### ")); assertEquals(2, b.getJSONObject("params").getInt("n")); assertFalse(b.getBoolean("nsfw"))
        assertEquals("abc", WallSources.hordeId("{\"id\":\"abc\",\"kudos\":9}"))
        assertTrue(WallSources.hordeCheck("{\"done\":true,\"faulted\":false,\"wait_time\":0,\"is_possible\":true}").done)
        assertEquals(listOf("https://x/1.webp"), WallSources.hordeImages("{\"generations\":[{\"img\":\"https://x/1.webp\",\"censored\":false},{\"img\":\"https://x/2.webp\",\"censored\":true}]}"))
    }

    @Test fun aiPolishMustKeepSubject() {
        val base = WallPrompt.build("neon Iron Man helmet wallpaper")
        assertEquals(base, WallPrompt.aiParse("{\"prompt\":\"a beautiful sunset over the sea with palm trees\"}", base))   // swapped subject → rejected
        val ok = WallPrompt.aiParse("```json\n{\"prompt\":\"Iron Man helmet glowing neon red and gold, synthwave lighting\"}\n```", base)
        assertTrue(ok.prompt.startsWith("Iron Man helmet glowing")); assertTrue(ok.prompt.contains("no text"))
        assertEquals(base, WallPrompt.aiParse("not json", base))
    }

    @Test fun historyPreviousAndCap() {
        var h = emptyList<WallEntry>()
        assertNull(WallHistory.previous(h))
        h = WallHistory.add(h, WallEntry("/a.jpg", "a", WallTarget.BOTH, "image", 1))
        assertNull(WallHistory.previous(h))
        h = WallHistory.add(h, WallEntry("/b.jpg", "b", WallTarget.HOME, "image", 2))
        assertEquals("/a.jpg", WallHistory.previous(h)!!.path)
        assertEquals(1, WallHistory.dropLast(h).size)
        repeat(30) { h = WallHistory.add(h, WallEntry("/x$it.jpg", "x", 3, "image", it.toLong())) }
        assertEquals(WallHistory.MAX, h.size)
        assertEquals(h, WallHistory.parse(WallHistory.dump(h)))
    }

    @Test fun offlineArtUsesHisColoursAndPattern() {
        val s = OfflineArt.spec(WallPrompt.build("laal aur kaala space wallpaper offline"), 5)
        assertEquals("space", s.pattern); assertEquals(OfflineArt.color("red"), s.colors[0])
        assertEquals("hud", OfflineArt.spec(WallPrompt.build("jarvis hud wallpaper"), 1).pattern)
    }

    @Test fun depthMaskFindsCentredSubject() {
        val w = 60; val h = 120; val px = IntArray(w * h) { 0xFF101820.toInt() }
        for (y in 40 until 80) for (x in 18 until 42) px[y * w + x] = 0xFFFF4020.toInt()
        val m = DepthMask.compute(px, w, h)
        assertTrue("subject in front", m[60 * w + 30] > 0.8f)
        assertTrue("background behind", m[5 * w + 5] < 0.1f)
        val cov = DepthMask.coverage(m); assertTrue("$cov", cov in 0.08f..0.3f)
    }

    @Test fun meshesAndProjection() {
        val s = Mesh3D.sphere(8, 12); assertEquals(9 * 13, s.vertexCount); assertEquals(8 * 12 * 6, s.index.size); assertTrue(s.index.all { it < s.vertexCount })
        val t = Mesh3D.torus(1f, 0.2f, 16, 8); assertEquals(17 * 9, t.vertexCount); assertTrue(t.index.all { it < t.vertexCount })
        val p = Mesh3D.project(0f, 0f, 0f, 0.3f, 0.2f, 100f, 200f, 50f); assertEquals(100f, p[0], 0.001f); assertEquals(200f, p[1], 0.001f)
    }

    @Test fun tiltIsSmoothAndClamped() {
        val f = TiltFilter(alpha = 0.5f, maxPx = 40f)
        repeat(30) { f.push(9.81f, 6.5f) }
        assertEquals(-40f, f.x, 0.5f); assertEquals(0f, f.y, 0.5f)
        repeat(30) { f.push(-50f, 50f) }
        assertTrue(f.x <= 40.01f && f.y <= 40.01f)
        assertEquals(1, WallLive.fps("clock", true)); assertTrue(WallLive.fps("hud", true) < WallLive.fps("hud", false)); assertTrue(WallLive.usesSensor("parallax")); assertFalse(WallLive.usesSensor("hud"))
    }

    @Test fun genWithMocksGivesPreviewsAndOfflineFallback() {
        val app = org.robolectric.RuntimeEnvironment.getApplication(); Prefs.init(app); Prefs.apiKey = ""
        WallStore.setPollAt(app, 0)
        val oldB = WallGen.getBytes; val oldP = WallGen.postHorde; val oldT = WallGen.getText; val oldS = WallGen.sleep
        try {
            WallGen.sleep = {}
            WallGen.getBytes = { _, _ -> Net.Bytes(402, "application/json", "{\"error\":{\"code\":\"FREE_LIMIT\"}}".toByteArray()) }
            WallGen.postHorde = { _, _ -> throw NetError(503, "down") }
            val got = ArrayList<WallGen.Preview>(); var note = ""; val latch = java.util.concurrent.CountDownLatch(1)
            WallGen.previews(app, WallPrompt.build("neela space wallpaper"), 3, { got.add(it) }, { _, n -> note = n; latch.countDown() })
            assertTrue(latch.await(30, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(2, got.size); assertTrue(got.all { it.source == "Offline art" && it.file.length() > 1000 }); assertTrue(note, note.contains("offline"))
        } finally { WallGen.getBytes = oldB; WallGen.postHorde = oldP; WallGen.getText = oldT; WallGen.sleep = oldS }
    }
}
