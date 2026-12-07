package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** v1.28 Part 1 + 5: tool layer, capability test (≥95%), live cricket/news parsers on box fixtures, Gemini function calls, link tools. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V128ToolTest {
    private fun fx(n: String) = File("src/test/resources/v128/$n").readText()

    @Test fun capabilityTestAtLeast95() {
        val rows = CapabilityTest.run()
        val report = CapabilityTest.report(rows)
        val before = rows.filter { it.before != it.case.expect && !it.case.expect.split('|').contains(it.before) }
        File("/home/user/tab/work/v128").takeIf { it.isDirectory }?.let { d ->
            File(d, "capability_report.txt").writeText(report + "\n\nBEFORE (v1.27 chain) wrong/unreachable: ${before.size}/${rows.size}\n" +
                before.joinToString("\n") { "  \"${it.case.text}\" → v1.27: ${it.before}  | v1.28: ${it.got}" })
        }
        val ok = rows.count { it.ok }
        assertTrue(report, rows.size >= 36)
        assertTrue(report, ok * 100 >= 95 * rows.size)
        assertTrue("links ≥ 6", rows.count { it.case.expect.startsWith("link_") } >= 6)
    }

    @Test fun personaNameNeverBlocksTool() {
        listOf("JARVIS", "FRIDAY", "ISHA").forEach { p ->
            assertEquals(p, "cricket_score", ToolRouter.early("$p, India ka score batao")?.tool)
            assertEquals(p, "news", ToolRouter.early("$p aaj ki khabar sunao")?.tool)
        }
    }

    @Test fun cricketIntentNoFalsePositives() {
        listOf("credit score kaise badhaye", "video mein match cut laga", "ye font match karo", "exam marks score", "game khol", "cibil score check").forEach { assertNull(it, ToolRouter.early(it)?.takeIf { c -> c.tool == "cricket_score" }) }
        listOf("ipl score", "ind vs nz kya hua", "test match ka haal", "kitne wicket gire", "India ki batting chal rahi hai kya", "scorecard dikhao", "Pakistan haar gaya kya").forEach { assertEquals(it, "cricket_score", ToolRouter.early(it)?.tool) }
    }

    @Test fun cricbuzzEmbeddedJson() {
        val m = CricketLive.parseCricbuzzJson(fx("cricbuzz_live.html"))
        assertTrue("matches ${m.size}", m.size >= 5)
        val eng = m.first { it.t1s == "ENG" && it.t2s == "SL" }
        assertEquals(386, eng.inn1[0].runs); assertEquals(5, eng.inn1[0].wkts); assertEquals(77, eng.inn2[0].runs)
        assertTrue(eng.live)
        assertTrue(CricketLive.scoreLine(eng), CricketLive.scoreLine(eng).contains("ENG 386/5 (50 ov)"))
        val a = CricketLive.answer("england ka score", m, "Cricbuzz")
        assertTrue(a.text, a.text.contains("386/5") && a.text.contains("Sri Lanka need 310"))
        // India's match is a preview: honest, no invented score
        val ind = CricketLive.answer("India ka match kitne pe hai", m, "Cricbuzz")
        assertTrue(ind.text, ind.text.contains("India") && !Regex("IND \\d+/").containsMatchIn(ind.text))
        // nothing → says so, never guesses
        val none = CricketLive.answer("India ka score", emptyList(), "x"); assertFalse(none.ok); assertTrue(none.text.contains("andaza nahi"))
    }

    @Test fun cricketFallbacksInOrder() {
        val html = fx("cricbuzz_live.html"); val rss = fx("cricinfo_live.xml")
        val tried = ArrayList<String>()
        val a = CricketLive.fetch("score", { u -> if (u == CricketLive.CRICBUZZ) throw NetError(503, "down") else if (u == CricketLive.CRICBUZZ_M) html else rss }, tried)
        assertTrue(tried.toString(), a.ok && a.source == "Cricbuzz")
        val b = CricketLive.fetch("score", { u -> if (u.contains("cricbuzz")) throw NetError(403, "x") else rss }, ArrayList())
        assertTrue(b.text, b.ok && b.source == "Cricinfo")
        val links = CricketLive.parseCricbuzzLinks(html)
        assertTrue(links.any { it.status.contains("Need 310") })
        val c = CricketLive.fetch("score", { u -> if (u.contains("cricinfo")) throw NetError(0, "x") else "<a title=\"England vs Sri Lanka, 6th Match - Need 310 to win \" href=\"/live-cricket-scores/170751/eng-vs-sl\">" }, ArrayList())
        assertTrue(c.text, c.ok && c.text.contains("Need 310"))
        val d = CricketLive.fetch("score", { throw NetError(0, "offline") }, ArrayList()); assertFalse(d.ok)
        val ci = CricketLive.parseCricinfoRss(rss); assertTrue(ci.size >= 3); assertTrue(ci[0].inn1.isNotEmpty())
    }

    @Test fun newsFeedsAndFallback() {
        val g = NewsLive.parseRss(fx("gnews_top.xml"), "Google News"); assertTrue(g.size >= 5); assertFalse(g[0].title.endsWith(" - " + g[0].source))
        assertTrue(NewsLive.parseRss(fx("toi_top.xml"), "TOI").size >= 5)
        assertTrue(NewsLive.parseRss(fx("bbc_hindi.xml"), "BBC Hindi").size >= 5)
        val tried = ArrayList<String>()
        val a = NewsLive.fetch(null, false, { u -> if (u.contains("news.google")) throw NetError(500, "x") else fx("toi_top.xml") }, 5, tried)
        assertTrue(a.text, a.ok && a.source == "Times of India")
        assertFalse(NewsLive.fetch(null, false, { throw NetError(0, "x") }).ok)
        assertEquals("sports", ToolRouter.newsTopic("sports news batao")); assertNull(ToolRouter.newsTopic("aaj ki news sunao"))
    }

    @Test fun geminiFunctionCall() {
        val decl = ToolRouter.declarations(Persona.FRIDAY)
        assertTrue(decl.length() >= 25)
        assertEquals("auto_edit", decl.getJSONObject(0).getString("name").let { ToolBook.forPersona(Persona.FRIDAY).first().id })
        val resp = """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"news","args":{"topic":"bihar election"}}}]}}]}"""
        val c = ToolRouter.fromGemini(resp, "bihar mein kya hua")!!
        assertEquals("news", c.tool); assertEquals("bihar election", c.arg("topic"))
        assertNull(ToolRouter.fromGemini("""{"candidates":[{"content":{"parts":[{"text":"hello"}]}}]}"""))
        assertNull(ToolRouter.fromGemini("""{"candidates":[{"content":{"parts":[{"functionCall":{"name":"rm_rf","args":{}}}]}}]}"""))
        val body = Gemini.chatBody("sys", emptyList(), "q", "gemini-2.5-flash", false, false, ToolRouter.toolsBlock(Persona.JARVIS))
        assertTrue(body.getJSONArray("tools").getJSONObject(0).has("functionDeclarations"))
        assertFalse(Gemini.chatBody("sys", emptyList(), "q", "m", true, false, ToolRouter.toolsBlock(Persona.JARVIS)).toString().contains("functionDeclarations"))
        assertTrue(ToolRouter.looksLikeRequest("bihar mein kya hua batao")); assertFalse(ToolRouter.looksLikeRequest("kaise ho"))
    }

    @Test fun brainUsesLiveScoreNotGemini() {
        val (k0, g0, l0, t0) = listOf(BrainEngine.hasKey, BrainEngine.gemini, BrainEngine.liveGet, BrainEngine.geminiTools)
        try { brainCase() } finally {
            @Suppress("UNCHECKED_CAST") run { BrainEngine.hasKey = k0 as () -> Boolean; BrainEngine.gemini = g0 as (String, String, List<ConvoMemory.Turn>, Boolean) -> Gemini.Reply
                BrainEngine.liveGet = l0 as (String) -> String; BrainEngine.geminiTools = t0 as (String, String, List<ConvoMemory.Turn>, String) -> Gemini.Reply }
        }
    }
    private fun brainCase() {
        BrainEngine.hasKey = { true }
        var geminiCalled = false
        BrainEngine.gemini = { _, _, _, _ -> geminiCalled = true; Gemini.Reply("India 250/3", "m", false, emptyList()) }
        BrainEngine.liveGet = { u -> if (u.contains("cricbuzz")) fx("cricbuzz_live.html") else throw NetError(0, "x") }
        val r = BrainEngine.answer("england ka score kya hai", Persona.JARVIS)
        assertFalse(geminiCalled); assertTrue(r.text, r.text.contains("386/5"))
        // Gemini chooses a tool for an un-routed ask
        BrainEngine.liveGet = { throw NetError(0, "x") }
        BrainEngine.geminiTools = { _, _, _, _ -> Gemini.Reply("", "m", false, emptyList(), ToolRouter.Call("post_queue")) }
        val t = BrainEngine.answer("mera kal ka post plan dikhao zara", Persona.FRIDAY)
        assertEquals(BrainEngine.Src.TOOL, t.src); assertEquals("post_queue", t.call?.tool)
    }

    @Test fun linkTools() {
        assertEquals(LinkTools.Kind.YOUTUBE, LinkTools.kind("https://youtu.be/dQw4w9WgXcQ")); assertEquals("dQw4w9WgXcQ", LinkTools.ytId("https://youtube.com/shorts/dQw4w9WgXcQ?si=1"))
        val y = LinkTools.parseWatch(fx("yt_watch.html"))!!
        assertTrue(y.title.contains("Never Gonna Give You Up")); assertEquals("Rick Astley", y.channel); assertTrue(y.seconds in 200..240); assertTrue(y.tracks.isNotEmpty())
        val ch = LinkTools.chapters("Intro\n0:00 Shuru\n1:05 Setup kaise kare\n12:30 Result")
        assertEquals(3, ch.size); assertEquals(65, ch[1].first)
        val segs = LinkTools.parseJson3("""{"events":[{"tStartMs":0,"segs":[{"utf8":"Agar tum IT field mein"}]},{"tStartMs":1500,"segs":[{"utf8":"job kar rahe ho"}]},{"tStartMs":2600,"segs":[{"utf8":"ye video dekho"}]},{"tStartMs":3900,"segs":[{"utf8":"naya AI tool"}]},{"tStartMs":5000,"segs":[{"utf8":"Tab"}]}]}""")
        assertEquals(5, segs.size)
        val notes = LinkTools.styleNotes(y, segs); assertTrue(notes, notes.contains("Hook line") && notes.contains("Pace"))
        // no transcript → honest prompt, no invented timestamps
        val m = LinkTools.fetch("https://youtu.be/dQw4w9WgXcQ", { u -> if (u.contains("/watch")) fx("yt_watch.html") else "" })
        assertFalse(m.hasTranscript); assertTrue(m.label.contains("transcript nahi"))
        val p = LinkTools.prompt("link_points", m, "key points"); assertTrue(p.contains("do not invent timestamps") && p.contains("Transcript nahi mila"))
        val withT = LinkTools.fetch("https://youtu.be/dQw4w9WgXcQ", { u -> if (u.contains("/watch")) fx("yt_watch.html") else """{"events":[{"tStartMs":0,"segs":[{"utf8":"hello"}]}]}""" })
        assertTrue(withT.hasTranscript); assertTrue(withT.body.contains("[0:00] hello"))
        // Instagram login wall is said plainly
        val ig = LinkTools.fetch("https://www.instagram.com/reel/C9abcDEF/", { "<html><head><title>Instagram</title></head><body></body></html>" })
        assertFalse(ig.ok); assertTrue(ig.label.contains("login"))
        val ig2 = LinkTools.parseInstagram("""<meta property="og:title" content="Phone to Code on Instagram: &quot;IT jobs khatam?&quot;"><meta property="og:description" content="1,204 likes - phonetocode on Instagram: &quot;IT jobs khatam? Naya AI tool #ai&quot;">""")
        assertFalse(ig2.loginWall); assertTrue(ig2.text, ig2.text.contains("IT jobs khatam"))
        val art = LinkTools.parsePage("<html><head><title>T</title><script>var x=1</script></head><body><nav>menu</nav><p>" + "Ye ek lambi khabar hai jo kaafi details deti hai. ".repeat(12) + "</p></body></html>")
        assertTrue(art.text.length > 400 && !art.text.contains("var x"))
        assertEquals("TIGHT", LinkTools.cutStrengthFor("Pace: 3.1 words/s (fast — Tight cuts)"))
    }

    @Test fun designNoLongerFallsToArm() {
        assertEquals("design", ToolRouter.early("ISHA, smart dustbin design kar")?.tool)
        assertEquals("design_picker", ToolRouter.early("saare designs dikha")?.tool)
        assertNull(ToolRouter.early("ISHA, ek calculator website bana"))
        assertNull("open design edits stay with the designer", ToolRouter.early("isme ek servo aur jod", ToolRouter.Ctx(designOpen = true)))
    }

    /** Opt-in live check from the box: JARVIS_LIVE=1 ./gradlew testDebugUnitTest --tests '*V128ToolTest.live*' */
    @Test fun liveSources() {
        if (System.getenv("JARVIS_LIVE") != "1") return
        val get: (String) -> String = { u ->
            val c = java.net.URL(u).openConnection() as java.net.HttpURLConnection
            c.setRequestProperty("User-Agent", ToolExec.UA); c.connectTimeout = 15000; c.readTimeout = 25000
            if (c.responseCode !in 200..299) throw NetError(c.responseCode, "http"); c.inputStream.bufferedReader().readText()
        }
        val out = StringBuilder()
        val tried = ArrayList<String>(); val a = CricketLive.fetch("live score kya hai", get, tried); out.append("CRICKET ok=${a.ok} src=${a.source} tried=$tried\n${a.text}\n\n")
        val t2 = ArrayList<String>(); val b = CricketLive.fetch("India ka match kitne pe hai", get, t2); out.append("INDIA ${b.text}\n\n")
        val ci = CricketLive.parseCricinfoRss(get(CricketLive.CRICINFO_RSS)); out.append("CRICINFO RSS ${ci.size} matches, first: ${ci.firstOrNull()?.let { CricketLive.line(it) }}\n\n")
        val n = NewsLive.fetch(null, false, get); out.append("NEWS ${n.source}\n${n.text}\n\n")
        val nh = NewsLive.fetch(null, true, get); out.append("NEWS HI ${nh.source}\n${nh.text.take(400)}\n\n")
        val ns = NewsLive.fetch("sports", false, get); out.append("NEWS SPORTS ${ns.source}\n${ns.text.take(400)}\n\n")
        val tl = ArrayList<String>(); val m = LinkTools.fetch("https://youtu.be/dQw4w9WgXcQ", get, tl); out.append("YT ${m.title} | ${m.label} | tried=$tl\n\n")
        val tw = ArrayList<String>(); val w = LinkTools.fetch("https://www.thehindu.com/news/national/", get, tw); out.append("WEB ${w.title} | ${w.label} | ${w.body.length} chars | tried=$tw\n")
        File("/home/user/tab/work/v128/live_check.txt").writeText(out.toString())
        assertTrue(out.toString(), a.ok && n.ok)
    }
}
