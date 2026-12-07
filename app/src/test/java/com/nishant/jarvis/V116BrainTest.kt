package com.nishant.jarvis

import android.graphics.Typeface
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** v1.16 "general intelligence in all three AIs": router, memory, context, live-info chain (mocked network), calculator, cache. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V116BrainTest {
    private val J = Persona.JARVIS; private val F = Persona.FRIDAY; private val E = Persona.EDITH
    private val p: (String) -> Cmd = { CommandParser.parse(it) }
    private fun who(t: String, cur: String, inChat: Boolean = false) = PersonaRouter.decide(t, cur, inChat, p).persona
    private fun tmp(): File = Files.createTempDirectory("brain").toFile()

    @Before fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx); BrainEngine.init(ctx)
        Prefs.apiKey = "test-key"; Prefs.webSearch = true; Prefs.memoryOn = true; Prefs.callBoss = true
        BrainEngine.memory.clear(); BrainEngine.convo.clear(); BrainEngine.cache.clear()
    }

    // ------------------------------------------------------------------ router
    @Test fun generalQuestionsStayWithCurrentPersona() {
        val qs = listOf("photosynthesis kya hai", "newton ka teesra niyam samjhao", "python kya hai", "javascript aur java mein kya fark hai",
            "youtube channel grow kaise karu", "kal exam hai, padhai kaise karu", "what is the capital of australia", "2 din ka goa trip kaise plan karu",
            "mujhe neend nahi aati kya karu", "react kya hota hai", "is reel ko viral kaise banaye", "html css kaise sikhu", "kya main roz 2 ghante coding karun?")
        for (q in qs) for (cur in listOf(J, F, E)) assertEquals("\"$q\" asked to $cur", cur, who(q, cur))
    }

    @Test fun jobsStillGoToTheSpecialist() {
        assertEquals(J, who("torch on karo", F)); assertEquals(J, who("instagram kholo", E)); assertEquals(J, who("Rahul ko call karo", E))
        assertEquals(F, who("video edit karo", J)); assertEquals(F, who("shorts bana do", E)); assertEquals(F, who("reel ke liye hook likho", J))
        assertEquals(F, who("is video ka title kya hoga", J))                                  // his content deliverable → FRIDAY
        assertEquals(E, who("todo app bana do", J)); assertEquals(E, who("python mein calculator ka code likho", F)); assertEquals(E, who("mera portfolio website banao", F))
    }

    @Test fun followUpsStayInTheChat() {
        assertEquals(J, who("iska code bhi do", J, inChat = true))           // talking to JARVIS about python → JARVIS continues
        assertEquals(F, who("aur example do", F, inChat = true))
        assertEquals(E, who("pehle wala point samjhao", E, inChat = true))
        assertEquals(E, who("iska code bhi do", J, inChat = false))          // cold "code do" is still EDITH's job
    }

    @Test fun brainCommandsAreAnsweredByCurrentPersona() {
        assertEquals(F, who("yaad rakhna mera channel Phone to Code hai", F))
        assertEquals(E, who("25 guna 4 kitna hota hai", E))
        assertEquals(F, who("is photo mein kya hai", F))
        assertEquals(J, who("kya yaad hai mere baare mein", J))
    }

    // ------------------------------------------------------------------ parser
    @Test fun parserBrainIntents() {
        val checks: List<Pair<String, (Cmd) -> Boolean>> = listOf(
            "Yaad rakhna mera channel Phone to Code hai" to { c -> c == Cmd.Remember("mera channel phone to code hai") },
            "yaad rakhna ki kal exam hai" to { c -> c == Cmd.Remember("kal exam hai") },
            "meri behen ka birthday 5 march ko hai yaad rakhna" to { c -> c == Cmd.Remember("meri behen ka birthday 5 march ko hai") },
            "remember that my favourite colour is black" to { c -> c == Cmd.Remember("my favourite colour is black") },
            "kya yaad hai mere baare mein" to { c -> c == Cmd.Recall },
            "mere baare mein kya jaante ho" to { c -> c == Cmd.Recall },
            "what do you remember about me" to { c -> c == Cmd.Recall },
            "bhool jao ki kal exam hai" to { c -> c == Cmd.Forget("kal exam hai") },
            "exam wali baat bhool jao" to { c -> c is Cmd.Forget && c.what.startsWith("exam") },
            "mere baare mein sab bhool jao" to { c -> c == Cmd.Forget("*") },
            "new chat" to { c -> c == Cmd.ClearChat },
            "25 guna 4 kitna hota hai" to { c -> c is Cmd.Maths },
            "what is 15% of 2400" to { c -> c is Cmd.Maths },
            "is photo mein kya hai" to { c -> c is Cmd.ImageAsk && !c.camera },
            "camera se photo kheench ke batao ye kya hai" to { c -> c is Cmd.ImageAsk && c.camera },
            "mera android version kya hai" to { c -> c == Cmd.DeviceInfo },
            "pani peene ki yaad dilana" to { c -> c !is Cmd.Remember },
            "ek sher ki image banao" to { c -> c is Cmd.GenImage },
            "time kya hua hai" to { c -> c == Cmd.Time },
            "5 minute ka timer lagao" to { c -> c is Cmd.Timer },
            "volume 50 karo" to { c -> c !is Cmd.Maths },
            "photosynthesis kya hai" to { c -> c is Cmd.Ai })
        val wrong = checks.filter { (t, ok) -> !ok(p(t)) }.map { (t, _) -> "\"$t\" → ${p(t)}" }
        assertTrue("wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun rememberIsNotSplitIntoAChain() {
        val chain: (String) -> Cmd = { t -> PersonaRouter.chainParse(t, p) }
        assertNull(MultiStep.split("yaad rakhna ki kal exam hai aur parso party hai", chain))
        assertNotNull(MultiStep.split("torch on karo aur volume full kar do", chain))
    }

    // ------------------------------------------------------------------ calculator (local, 0 AI calls)
    @Test fun calculator() {
        assertEquals("25 × 4 = 100", Calc.answer("25 guna 4 kitna hota hai"))
        assertEquals("12 + 7 × 3 = 33", Calc.answer("12 plus 7 into 3"))
        assertEquals("360", Calc.answer("what is 15% of 2400")!!.substringAfter("= "))
        assertEquals("90", Calc.answer("500 ka 18 percent")!!.substringAfter("= "))
        assertEquals("12", Calc.answer("144 ka square root")!!.substringAfter("= "))
        assertEquals("1024", Calc.answer("2 ki power 10")!!.substringAfter("= "))
        assertEquals("49", Calc.answer("7 ka square")!!.substringAfter("= "))
        assertEquals("2.5", Calc.answer("(3+2)/2")!!.substringAfter("= "))
        assertEquals("150000", Calc.answer("1,50,000 + 0")!!.substringAfter("= "))
        assertEquals("-3", Calc.answer("2 - 5")!!.substringAfter("= "))
        assertTrue(Calc.answer("10 / 0")!!.contains("Zero"))
        assertNull(Calc.answer("mera exam 5 tarikh ko hai"))
        assertNull(Calc.answer("42"))
        assertNull(Calc.answer("hello"))
        assertEquals(3.0, Calc.eval("1+2"), 1e-9); assertEquals(8.0, Calc.eval("2^3"), 1e-9); assertEquals(-4.0, Calc.eval("-2*2"), 1e-9)
    }

    // ------------------------------------------------------------------ long-term memory
    @Test fun memorySaveRecallDeleteAndPersist() {
        val dir = tmp(); var clock = 1_700_000_000_000L
        val m = LongMemory(File(dir, "memory.json")) { clock++ }
        m.add("mera channel Phone to Code hai"); m.add("kal exam hai"); m.add("meri behen ka naam Riya hai")
        assertEquals(3, m.size)
        m.add("Mera channel Phone to Code hai.")                         // near-duplicate → updated, not added
        assertEquals(3, m.size)
        m.add("mera naam Nishant hai"); m.add("mera naam Nishu hai")       // same subject → replaced
        assertEquals(4, m.size); assertTrue(m.all().any { it.text == "mera naam Nishu hai" }); assertFalse(m.all().any { it.text == "mera naam Nishant hai" })
        val block = m.promptBlock()
        assertTrue(block, block.contains("Phone to Code") && block.contains("kal exam hai"))
        assertTrue(m.recallText("Boss").startsWith("Mujhe ye yaad hai, Boss"))
        // reload from disk
        val m2 = LongMemory(File(dir, "memory.json"))
        assertEquals(4, m2.size)
        val gone = m2.forget("exam wali baat")
        assertEquals(listOf("kal exam hai"), gone.map { it.text })
        assertTrue(m2.forget("cricket").isEmpty())
        assertTrue(m2.delete(m2.all().first().id)); assertEquals(2, m2.size)
        m2.clear(); assertEquals(0, LongMemory(File(dir, "memory.json")).size)
    }

    @Test fun memoryIsInjectedIntoThePrompt() {
        BrainEngine.memory.add("mera channel Phone to Code hai")
        val ex = BrainEngine.extra(J, 80)
        assertTrue(ex.contains("ABOUT") && ex.contains("Phone to Code") && ex.contains("battery: 80%"))
        Prefs.memoryOn = false
        assertFalse(BrainEngine.extra(J, 80).contains("Phone to Code"))
        Prefs.memoryOn = true
        assertTrue(BrainPrompt.general("Nishant").contains("NEVER refuse"))
    }

    // ------------------------------------------------------------------ conversation context
    @Test fun contextWindowTrimsAndSummarises() {
        val dir = tmp(); var clock = 1_700_000_000_000L
        val c = ConvoMemory(File(dir, "convo.json"), window = 12) { clock += 1000; clock }
        for (i in 1..20) c.add(J, "sawaal number $i kya hai?", "Jawab number $i. Detail yahan.")
        assertEquals(12, c.count(J))
        assertEquals("sawaal number 9 kya hai?", c.turns(J).first().user)
        val sum = c.summary(J)
        assertTrue(sum, sum.contains("sawaal number 8") && sum.lines().size == 8)
        assertTrue(sum.length <= ConvoMemory.SUMMARY_MAX)
        // personas are separate, shared glance for handoffs
        c.add(F, "reel ka hook kya ho", "Pehle 2 second mein sawaal pucho.")
        assertEquals(1, c.count(F))
        assertTrue(c.shared(J).contains("FRIDAY"))
        assertTrue(c.recent(J))
        // persists
        val c2 = ConvoMemory(File(dir, "convo.json"))
        assertEquals(12, c2.count(J)); assertEquals(sum, c2.summary(J))
        c2.clear(J); assertEquals(0, c2.count(J)); assertEquals(1, c2.count(F))
        // long turns are clipped
        c2.add(E, "x".repeat(5000), "y".repeat(5000)); assertEquals(ConvoMemory.MAX_MODEL, c2.turns(E).last().model.length)
    }

    @Test fun followUpSendsHistoryToGemini() {
        val seen = ArrayList<Int>()
        BrainEngine.gemini = { _, _, hist, _ -> seen.add(hist.size); Gemini.Reply("Theek hai Boss, ye raha jawab ${seen.size}.", "m", false, emptyList()) }
        BrainEngine.answer("python kya hai", J); BrainEngine.answer("aur iska example do", J); BrainEngine.answer("pehle wala point samjhao", J)
        assertEquals(listOf(0, 1, 2), seen)
        assertEquals(0, BrainEngine.convo.count(F))                         // FRIDAY's chat untouched
    }

    // ------------------------------------------------------------------ live info (mocked network)
    private fun mock(map: Map<String, String>, calls: MutableList<String> = ArrayList()) = LiveInfo.Fetch { url -> calls.add(url); map.entries.firstOrNull { url.contains(it.key) }?.value ?: throw java.io.IOException("offline $url") }

    @Test fun liveInfoFallbackChain() {
        val calls = ArrayList<String>()
        val ddgHit = mock(mapOf("duckduckgo" to """{"AbstractText":"Narendra Modi is an Indian politician who has served as the prime minister of India since 2014.","AbstractSource":"Wikipedia","AbstractURL":"https://en.wikipedia.org/wiki/Narendra_Modi"}"""), calls)
        assertEquals("Wikipedia", LiveInfo.lookup("Narendra Modi kaun hai", ddgHit)!!.source)
        assertEquals(1, calls.size); assertTrue(calls[0].contains("q=narendra+modi"))
        // DDG empty → Wikipedia opensearch + summary
        val wiki = mock(mapOf("duckduckgo" to """{"AbstractText":"","Answer":""}""", "opensearch" to """["taj mahal",["Taj Mahal"],[""],["https://en.wikipedia.org/wiki/Taj_Mahal"]]""",
            "page/summary/Taj_Mahal" to """{"type":"standard","title":"Taj Mahal","extract":"The Taj Mahal is an ivory-white marble mausoleum in Agra, India. It was commissioned in 1631 by Shah Jahan."}"""))
        val sn = LiveInfo.lookup("Taj Mahal kisne banaya", wiki)!!
        assertEquals("Wikipedia", sn.source); assertTrue(sn.text.contains("Shah Jahan"))
        assertTrue(LiveInfo.direct(sn).startsWith("Wikipedia ke hisaab se: The Taj Mahal"))
        // everything down → null (never invented)
        assertNull(LiveInfo.lookup("Taj Mahal kisne banaya", mock(emptyMap())))
        assertTrue(LiveInfo.needsLive("aaj india ka match ka score kya hai")); assertFalse(LiveInfo.needsLive("photosynthesis kya hai"))
        assertEquals("taj mahal", LiveInfo.searchTerms("Taj Mahal kisne banaya batao?"))
    }

    @Test fun groundingFailsThenFreeSourceIsInjected() {
        BrainEngine.fetch = mock(mapOf("duckduckgo" to """{"Answer":"India won by 5 wickets","AbstractURL":""}"""))
        val prompts = ArrayList<Pair<Boolean, String>>()
        BrainEngine.gemini = { _, extra, _, grounded -> prompts.add(grounded to extra); if (grounded) throw NetError(Gemini.NO_GROUNDING, "x") else Gemini.Reply("DuckDuckGo ke hisaab se India 5 wicket se jeeta, Boss.", "m", false, emptyList()) }
        // v1.28: a cricket question now goes to the live-score tool first; this checks the generic grounding → free-source path
        val r = BrainEngine.answer("aaj bihar chunav ka result kya raha", J)
        assertEquals(listOf(true, false), prompts.map { it.first })
        assertTrue(prompts[1].second.contains("LIVE INFO (source: DuckDuckGo"))
        assertTrue(r.text.contains("🔎 DuckDuckGo"))
        assertFalse(r.spoken.contains("🔎"))
    }

    @Test fun groundedAnswerShowsSources() {
        BrainEngine.gemini = { _, _, _, g -> Gemini.Reply("Aaj Delhi mein AQI 210 hai, Boss.", "m", g, if (g) listOf("aqi.in", "IQAir") else emptyList()) }
        val r = BrainEngine.answer("aaj delhi ka aqi kitna hai", J)
        assertEquals(BrainEngine.Src.GROUNDED, r.src); assertTrue(r.text.endsWith("🔎 Google Search: aqi.in, IQAir"))
    }

    @Test fun quotaAndOfflineFallbacksAreHonest() {
        BrainEngine.fetch = mock(mapOf("duckduckgo" to """{"AbstractText":"Photosynthesis is the process by which plants use sunlight, water and carbon dioxide to make food.","AbstractSource":"Wikipedia"}"""))
        BrainEngine.gemini = { _, _, _, _ -> throw NetError(429, "quota") }
        val a = BrainEngine.answer("photosynthesis kya hai", J)
        assertEquals(BrainEngine.Src.FREE_SOURCE, a.src); assertTrue(a.text, a.text.contains("quota khatam") && a.text.contains("Wikipedia ke hisaab se"))
        val b = BrainEngine.answer("mujhe ek motivational shayari sunao", J)
        assertEquals(BrainEngine.Src.QUOTA, b.src); assertTrue(b.text.contains("Reset"))
        BrainEngine.gemini = { _, _, _, _ -> throw java.net.UnknownHostException("no net") }
        val c = BrainEngine.answer("mujhe ek shayari sunao", J)
        assertEquals(BrainEngine.Src.OFFLINE, c.src); assertTrue(c.text.contains("Internet nahi"))
        // no key: free lookup still answers facts, otherwise asks for the key honestly
        BrainEngine.hasKey = { false }
        try {
            assertEquals(BrainEngine.Src.FREE_SOURCE, BrainEngine.answer("photosynthesis kya hai", J).src)
            assertEquals(BrainEngine.Src.NO_KEY, BrainEngine.answer("ek kavita likho", J).src)
            assertEquals(BrainEngine.Src.LOCAL, BrainEngine.answer("12 guna 12", J).src)
        } finally { BrainEngine.hasKey = { Prefs.apiKey.isNotBlank() } }
    }

    // ------------------------------------------------------------------ cache + quota
    @Test fun cacheAnswersRepeatsWithZeroCalls() {
        var calls = 0
        BrainEngine.gemini = { q, _, _, _ -> calls++; Gemini.Reply("Jawab: $q", "m", false, emptyList()) }
        val a = BrainEngine.answer("Photosynthesis kya hai?", F)
        val b = BrainEngine.answer("photosynthesis kya hai", F)
        assertEquals(1, calls); assertEquals(BrainEngine.Src.CACHE, b.src); assertEquals(a.text, b.text)
        BrainEngine.answer("photosynthesis kya hai", J); assertEquals(2, calls)          // per persona (own voice)
        BrainEngine.answer("aur example do", F); BrainEngine.answer("aur example do", F); assertEquals(4, calls)   // follow-ups never cached
        // TTL
        var now = 0L; val c = AnswerCache(null) { now }
        c.put("k", "v", live = true); assertEquals("v", c.get("k")); now += AnswerCache.LIVE_TTL + 1; assertNull(c.get("k"))
        c.put("s", "v", live = false); now += AnswerCache.LIVE_TTL + 1; assertEquals("v", c.get("s")); now += AnswerCache.TTL; assertNull(c.get("s"))
    }

    @Test fun quotaMeter() {
        var now = 1_793_000_000_000L                   // 2026-10-26 ~ evening IST
        val q = QuotaMeter(null) { now }
        val models = listOf("a", "b")
        assertEquals(40, q.remaining(models)); assertNull(q.hint(models))
        repeat(15) { q.call("a") }; q.quota("b")
        assertEquals(5, q.remaining(models)); assertTrue(q.low(models))
        assertTrue(q.hint(models)!!.contains("lagbhag 5"))
        assertNull(q.hint(models))                      // once per hour
        assertTrue(q.resetIst(), Regex("^(aaj|kal) \\d{1,2}:\\d{2} (AM|PM)$").matches(q.resetIst()))
        now += 26 * 3600_000L; assertEquals(40, q.remaining(models))   // new Pacific day
    }

    // ------------------------------------------------------------------ speech + screen
    @Test fun longAnswersAreShortenedForSpeech() {
        val long = "Photosynthesis mein plant dhoop se khana banata hai, Boss. Ye leaves mein hota hai.\n\n- **Sunlight** energy deti hai\n- **CO2** hawa se\n- **Paani** jadon se\n\n```\n6CO2 + 6H2O -> C6H12O6 + 6O2\n```"
        val s = SpeakShort.of(long)
        assertTrue(s, s.startsWith("Photosynthesis mein plant dhoop se khana banata hai, Boss.") && s.endsWith("Poora jawab screen pe hai."))
        assertFalse(s.contains("**") || s.contains("CO2 +"))
        assertEquals("Haan Boss, 4 baje hain.", SpeakShort.of("Haan Boss, 4 baje hain."))
    }

    @Test fun markdownRendersAsSpans() {
        val sp = MdRender.render("Seedha jawab.\n\n- **Bold** point\n1. step `code`\n```\nval x = 1\n```", 0xFFFFFFFF.toInt())
        val s = sp.toString()
        assertTrue(s, s.contains("•  Bold point") && s.contains("1.  step code") && s.contains("val x = 1") && !s.contains("**") && !s.contains("```"))
        assertTrue(sp.getSpans(0, sp.length, StyleSpan::class.java).any { it.style == Typeface.BOLD })
        assertTrue(sp.getSpans(0, sp.length, TypefaceSpan::class.java).isNotEmpty())
        assertTrue(sp.getSpans(0, sp.length, BackgroundColorSpan::class.java).isNotEmpty())
        assertEquals("• Bold x", MdRender.plain("- **Bold** `x`"))
    }

    @Test fun geminiRequestCarriesHistoryAndSearchTool() {
        val hist = listOf(ConvoMemory.Turn("python kya hai", "Python ek language hai.", 0))
        val b = Gemini.chatBody("SYS", hist, "aur example do", "gemini-3.5-flash-lite", grounded = true, thinking = true)
        val c = b.getJSONArray("contents")
        assertEquals(3, c.length()); assertEquals("model", c.getJSONObject(1).getString("role")); assertEquals("aur example do", c.getJSONObject(2).getJSONArray("parts").getJSONObject(0).getString("text"))
        assertTrue(b.getJSONArray("tools").getJSONObject(0).has("google_search"))
        assertFalse(Gemini.chatBody("SYS", hist, "x", "m", grounded = false, thinking = false).has("tools"))
        assertEquals(listOf("aqi.in"), Gemini.sources("""{"candidates":[{"content":{"parts":[{"text":"x"}]},"groundingMetadata":{"groundingChunks":[{"web":{"title":"aqi.in"}}]}}]}"""))
    }

    @Test fun groundingWalkThrowsNoGroundingInsteadOfAnsweringBlind() {
        val urls = ArrayList<String>()
        try {
            Gemini.chat("aaj ka score", "", emptyList(), grounded = true, meter = null, models = listOf("m1", "m2")) { url, body -> urls.add(url); assertTrue(body.has("tools")); throw NetError(400, "Search Grounding is not supported") }
            fail("should throw")
        } catch (e: NetError) { assertEquals(Gemini.NO_GROUNDING, e.code) }
        assertEquals(2, urls.size)
        val r = Gemini.chat("hi", "", emptyList(), grounded = false, meter = null, models = listOf("m1", "m2")) { url, _ ->
            if (url.contains("m1")) throw NetError(429, "quota per day") else """{"candidates":[{"content":{"parts":[{"text":"Haan Boss"}]}}]}""" }
        assertEquals("m2", r.model); assertEquals("Haan Boss", r.text)
    }
}
