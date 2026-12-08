package com.nishant.jarvis

import android.app.NotificationManager
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.TimeZone
import java.util.zip.ZipInputStream

/** v1.22: AI Creator (custom personas + AI web apps) and FRIDAY Creator Studio. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V122Test {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun res(name: String) = File("src/test/resources/v122/$name").readText()

    @Before fun setUp() {
        Prefs.init(app); McuStore.reinit(app); AiStore.reinit(app); StudioStore.reinit(app); Prefs.persona = Persona.JARVIS
        File(app.filesDir, "ai_creator/ais.json").delete()
    }

    // ------------------------------------------------------------------ A1 persona creator
    @Test fun parsesHisSentence() {
        val d = AiCreator.parseCreate("ISHA, ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole")!!
        assertEquals("ROCKY", d.name); assertEquals(AiCreator.Kind.FITNESS, d.kind); assertEquals("Hindi", d.language)
        assertTrue(d.role, d.role.contains("gym trainer", true)); assertFalse(d.female)
    }
    @Test fun parsesVariants() {
        val p = AiCreator.parseCreate("naya AI banao naam Priya, maths teacher ladki, English mein bole")!!
        assertEquals("Priya", p.name); assertEquals(AiCreator.Kind.STUDY, p.kind); assertEquals("English", p.language); assertTrue(p.female)
        val r = AiCreator.parseCreate("ROCKY naam ka AI bana jo funny gym trainer ho")!!
        assertEquals("ROCKY", r.name); assertEquals(AiCreator.Kind.FITNESS, r.kind); assertTrue(r.personality.contains("funny")); assertFalse(r.role.contains("ROCKY"))
        val f = AiCreator.parseCreate("ek AI bana jiska naam Raju ho jo mera dost ho")!!
        assertEquals("Raju", f.name); assertEquals(AiCreator.Kind.FRIEND, f.kind); assertEquals("Hinglish", f.language)
        val c = AiCreator.parseCreate("create an AI named Masterji who teaches cooking recipes")!!
        assertEquals("Masterji", c.name); assertEquals(AiCreator.Kind.COOKING, c.kind)
        // not creations / invalid names
        assertNull(AiCreator.parseCreate("ISHA, gym ki website bana"))
        assertNull(AiCreator.parseCreate("ek AI image bana do sher ki"))
        assertNull(AiCreator.parseCreate("ek AI bana jiska naam JARVIS ho"))
        assertNull(AiCreator.parseCreate("ek AI bana jiska naam Karen ho"))   // v1.68: the assistant's own name is reserved
        assertFalse(AiCreator.isCreate("ISHA ek AI wala chatbot website bana"))
    }

    private fun rocky(id: String = "ai_r") = AiCreator.fromDraft(AiCreator.parseCreate("ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole")!!, id, 1000L)

    @Test fun persistsEditsDeletesAndLimits() {
        assertNull(AiStore.save(rocky()))
        AiStore.reinit(app)
        val back = AiStore.all().single()
        assertEquals("ROCKY", back.name); assertEquals("hi-IN-MadhurNeural", back.voice); assertEquals(AiCreator.Kind.FITNESS, back.kind)
        assertNotNull(AiStore.save(rocky("ai_other")))                // duplicate name refused
        assertNull(AiStore.save(back.copy(personality = "strict but caring", dos = listOf("Har jawab mein ek tip"))))
        assertEquals("strict but caring", AiStore.get("ai_r")!!.personality)
        for (i in 1 until AiCreator.MAX) assertNull(AiStore.save(rocky("x$i").copy(name = "Bot$i")))
        assertEquals(AiCreator.MAX, AiStore.all().size)
        assertTrue(AiStore.save(rocky("y").copy(name = "Eleven"))!!.contains("Max"))
        AiStore.addChat("ai_r", "you", "hi"); AiStore.delete("ai_r")
        assertNull(AiStore.get("ai_r")); assertTrue(AiStore.chat("ai_r").isEmpty())
    }

    @Test fun callByNameScopeAndHandoff() {
        val r = rocky(); val list = listOf(r)
        val hit = AiCreator.addressed("ROCKY, aaj ka workout", list)!!
        assertEquals("ROCKY", hit.first.name); assertEquals("aaj ka workout", hit.second)
        assertEquals("kal ka diet plan", AiCreator.addressed("hey rocky kal ka diet plan", list)!!.second)
        assertNull(AiCreator.addressed("JARVIS, torch on", list))
        // a contact with the same name as a custom AI: "Raju ko call karo" stays a phone call; "Raju, ..." is the AI
        val raju = r.copy(id = "ai_raju", name = "Raju", kind = AiCreator.Kind.FRIEND)
        val phone: (String) -> Boolean = { t -> CommandParser.parse(t).let { it !is Cmd.Ai && it !is Cmd.Type && it !is Cmd.Empty } }
        assertTrue(CommandParser.parse("Raju ko call karo") is Cmd.Call)
        assertNull(AiCreator.addressed("Raju ko call karo", listOf(raju), phone))
        assertEquals("kya haal hai", AiCreator.addressed("Raju, kya haal hai", listOf(raju), phone)!!.second)
        assertEquals("aaj ka workout", AiCreator.addressed("rocky aaj ka workout", list, phone)!!.second)
        assertTrue(AiCreator.inScope(r, "aaj ka workout batao"))
        assertTrue(AiCreator.inScope(r, "kaise ho"))
        val code = "python mein list kaise banate hain"
        val cat = RoleBook.categorize(code, CommandParser.parse(code))
        assertEquals(RoleBook.Cat.CODING, cat)
        assertFalse(AiCreator.inScope(r, code, cat))
        val owner = RoleBook.owner(cat, RoleBook.DEFAULTS)!!
        assertEquals(Persona.EDITH, owner)
        assertTrue(AiCreator.handoffLine(r, owner).contains("ISHA ka kaam"))
        // re-allotted roles move the handoff target too
        assertEquals(Persona.JARVIS, RoleBook.owner(cat, RoleBook.DEFAULTS + (RoleBook.Cat.CODING to Persona.JARVIS)))
        // friend persona answers general chat but not phone/coding jobs
        val friend = r.copy(kind = AiCreator.Kind.FRIEND, role = "dost")
        assertTrue(AiCreator.inScope(friend, "life mein kya karun", RoleBook.Cat.GENERAL)); assertFalse(AiCreator.inScope(friend, code, RoleBook.Cat.CODING))
        // sticky chat
        assertEquals("ROCKY", AiCreator.startChat("ROCKY se baat karo", list)!!.name); assertTrue(AiCreator.isStop("bas"))
    }

    @Test fun brainPromptAndNoKeyInBody() {
        val r = rocky()
        var sent: JSONObject? = null; var url = ""
        val ans = AiBrain.reply(r, "aaj ka workout?", listOf("you" to "hi", "ai" to "Namaste"), key = "AI" + "zaFAKEKEYFORTESTS000000000000000000", models = listOf("gemini-flash-latest")) { u, b -> url = u; sent = b
            """{"candidates":[{"content":{"parts":[{"text":"20 pushups karo"}]}}]}""" }
        assertEquals("20 pushups karo", ans)
        val sys = sent!!.getJSONObject("system_instruction").toString()
        assertTrue(sys.contains("ROCKY")); assertTrue(sys.contains("STRICT ROLE")); assertTrue(sys.contains("sentient nahi")); assertTrue(sys.contains("saral Hindi"))
        assertFalse(sent.toString().contains("AIza")); assertTrue(url.endsWith("gemini-flash-latest:generateContent"))
        assertEquals(3, sent!!.getJSONArray("contents").length())   // one history turn (user+model) + the new user turn
        try { AiBrain.reply(r, "x", emptyList(), key = "") ; fail() } catch (e: NetError) { assertEquals(-1, e.code) }
    }

    @Test fun exportImportRoundTrip() {
        val r = rocky().copy(dos = listOf("Warm-up yaad dilao"), donts = listOf("Steroids ki salah"))
        val json = AiCreator.exportJson(listOf(r))
        assertTrue(json.contains("jarvis-custom-ai")); assertFalse(json.contains("AIza"))
        var n = 0
        val (l, added, msg) = AiCreator.importJson(emptyList(), json, 5L) { "imp${n++}" }
        assertEquals(listOf("ROCKY"), added); assertEquals(listOf("Warm-up yaad dilao"), l.single().dos); assertEquals(AiCreator.Kind.FITNESS, l.single().kind)
        assertTrue(msg.contains("ROCKY"))
        val again = AiCreator.importJson(l, json, 6L) { "imp${n++}" }
        assertTrue(again.second.isEmpty()); assertTrue(again.third.contains("Chhodi"))
        assertTrue(AiCreator.importJson(l, "not json", 7L) { "z" }.third.contains("samajh nahi"))
        // single object + bad voice falls back to a real catalogue voice
        val one = AiCreator.importJson(emptyList(), """{"name":"Guru","kind":"study","voice":"nope","language":"English"}""", 8L) { "g" }
        assertEquals("en-IN-PrabhatNeural", one.first.single().voice)
        // via the store
        assertTrue(AiStore.import(json).contains("ROCKY")); assertEquals(1, AiStore.all().size)
    }

    // ------------------------------------------------------------------ A2 AI web apps
    private val ai = listOf("ai_chatbot", "ai_summarizer", "ai_quiz", "ai_caption", "ai_image", "ai_translator")
    private fun asset(id: String, f: String) = File("src/main/assets/edith_templates/$id/$f")

    @Test fun aiTemplatesNeverCarryAKey() {
        assertTrue(EdithAiApps.ALL.size >= 5)
        for (id in ai) {
            assertNotNull(EdithTemplates.byId(id))
            val files = listOf("index.html", "style.css", "ai.js", "app.js").associateWith { asset(id, it).readText() }
            files.values.forEach { assertFalse("$id has a key", EdithAiApps.containsKey(it)) }
            val aijs = files.getValue("ai.js")
            assertTrue(aijs.contains("localStorage.getItem(KEY_STORE)")); assertTrue(aijs.contains("'x-goog-api-key': key")); assertTrue(aijs.contains("window.JarvisAI"))
            assertTrue(files.getValue("index.html").contains("ai.js"))
        }
        assertEquals("ai_chatbot", EdithTemplates.match("ai chatbot bana do")?.id)
        assertEquals("ai_summarizer", EdithTemplates.match("notes summarizer banao")?.id)
        assertTrue(Edith.buildPrompt("mujhe ek chatbot website chahiye jo AI se jawab de", null, false).contains("END USER"))
        assertFalse(Edith.buildPrompt("gym ki website", null, false).contains("END USER"))
    }

    @Test fun keyNeverInZipExport() {
        val own = "AI" + "zaSyOWNKEY_nishant_1234567890abcdefgh"
        val other = "AIzaSyB" + "x".repeat(32)
        val files = mapOf("index.html" to "<script src=app.js></script>", "app.js" to "const KEY='$own'; const K2=\"$other\"; fetch(u,{headers:{'x-goog-api-key':KEY}})",
            "secrets.json" to "{}", "local.properties" to "sdk.dir=x")
        val p = Edith.Project("p1", "AI App", files = files, created = 1, updated = 1)
        val zip = Edith.zip(p, secret = own)
        val all = StringBuilder(); val names = ArrayList<String>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z -> var e = z.nextEntry; while (e != null) { names.add(e.name); all.append(z.readBytes().toString(Charsets.UTF_8)); e = z.nextEntry } }
        assertFalse(all.contains(own)); assertFalse(all.contains(other)); assertFalse(all.contains("AIza"))
        assertTrue(all.contains("x-goog-api-key")); assertTrue(names.none { it.contains("secrets") || it.contains("local.properties") })
        // a real starter zipped while his key is set in Prefs
        Prefs.apiKey = own
        val starter = ai.associate { it to "" }.keys.first().let { id -> listOf("index.html", "style.css", "ai.js", "app.js").associateWith { asset(id, it).readText() } }
        val z2 = Edith.zip(Edith.Project("p2", "Bot", files = starter + ("config.js" to "window.K='$own'"), created = 1, updated = 1))
        assertFalse(String(z2, Charsets.ISO_8859_1).contains("OWNKEY"))
        Prefs.apiKey = ""
    }

    @Test fun templatesLoadWithZeroJsErrors() {
        // Box harness samples/edith_ai_check.py (headless Chromium): plain load + mock-bridge flow per template. The report pins file hashes.
        val rep = JSONObject(res("ai_templates_js_report.json"))
        var checked = 0
        for (id in ai) {
            val r = rep.getJSONObject(id)
            assertEquals("$id plain errors", 0, r.getJSONObject("plain").getJSONArray("errors").length())
            assertEquals("$id bridge errors", 0, r.getJSONObject("bridge").getJSONArray("errors").length())
            assertTrue("$id flow", r.getJSONObject("bridge").getBoolean("flow_ok")); assertFalse(r.getBoolean("bridge_body_has_key"))
            val hashes = r.getJSONObject("files")
            for (k in hashes.keys()) {
                val h = MessageDigest.getInstance("SHA-256").digest(asset(id, k).readBytes()).joinToString("") { "%02x".format(it) }
                assertEquals("$id/$k changed since the JS check — rerun samples/edith_ai_check.py", hashes.getString(k), h)
            }
            checked++
        }
        assertTrue(checked >= 5)
    }

    @Test fun previewBridgeIsGuarded() {
        var page = true; var key = "AI" + "zaFAKE0000000000000000000000000000000"
        val b = EdithAiBridge({ page }, {}, { key }) { _, _, _ -> "{}" }
        assertNull(b.check("r1", "gemini-flash-latest", "{}", 10_000L))
        assertEquals(400, b.check("r1", "../evil", "{}", 10_000L)!!.first)
        assertEquals(413, b.check("r1", "gemini-flash-latest", "x".repeat(70_000), 10_000L)!!.first)
        page = false; assertEquals(403, b.check("r1", "gemini-flash-latest", "{}", 10_000L)!!.first); page = true
        key = ""; assertEquals(401, b.check("r1", "gemini-flash-latest", "{}", 10_000L)!!.first)
        val js = b.js("r1", true, "{\"a\":\"</script>'\"}", 200)
        assertTrue(js.startsWith("window.__jarvisAiDone&&window.__jarvisAiDone(\"r1\",true,")); assertFalse(js.contains("AIza"))
        // the bridge is wired only into the in-app preview
        val act = File("src/main/java/com/nishant/jarvis/EdithActivity.kt").readText(); val run = File("src/main/java/com/nishant/jarvis/EdithRunActivity.kt").readText()
        assertTrue(act.contains("EdithWebView(this, allowAi = true)")); assertFalse(run.contains("allowAi"))
        assertTrue(File("proguard-rules.pro").readText().contains("com.nishant.jarvis.EdithAiBridge"))
    }

    // ------------------------------------------------------------------ B FRIDAY Creator Studio
    private val face get() = StudioChannels.byId(StudioChannels.DEFAULTS, StudioChannels.FACE)

    @Test fun videoPackStructureAndEnglishRule() {
        val p = StudioPacks.videoPack("Python list comprehension", face)
        assertEquals("Python List Comprehension", p.topic)
        assertEquals(3, p.titles.size); p.titles.forEach { assertTrue(it, StudioLang.looksEnglish(it)); assertTrue(it.length <= 100) }
        assertTrue(StudioLang.looksEnglish(p.description)); assertTrue(StudioLang.looksEnglish(p.pinned))
        assertTrue(p.description.contains("Timestamps")); assertTrue(p.description.contains("@phone2codee"))
        assertTrue(p.thumbText.split(' ').size in 2..4)
        assertTrue(p.hook.isNotBlank()); assertEquals(5, p.shorts.beats.size); assertEquals(7, p.long.beats.size)
        assertTrue(StudioLang.hinglishRatio(p.script(true)) > 0.05)    // spoken script stays Hinglish
        assertTrue(p.tags.size <= 15 && p.tags.joinToString(",").length <= 450); assertTrue(p.hashtags.contains("#shorts"))
        // Hinglish topic still gives English titles
        val h = StudioPacks.videoPack("phone se python kaise sikhe", face)
        h.titles.forEach { assertTrue(it, StudioLang.looksEnglish(it)) }
        assertFalse(StudioLang.looksEnglish("Phone pe python kaise seekhe bhai"))
        // AI merge keeps the English rule
        val m = StudioPacks.mergeVideo(p, """{"titles":["Python ka jadoo dekho bhai","List Comprehension in One Line 🔥","Write Shorter Python Loops"],"description":"Ye video mein hum seekhenge ki kaise list comprehension kaam karta hai bhai","hook":"Ek line mein loop? Haan!","script":["a","b","c","d","e"]}""")
        assertTrue(m.ai); m.titles.forEach { assertTrue(it, StudioLang.looksEnglish(it)) }; assertEquals(p.description, m.description); assertEquals("Ek line mein loop? Haan!", m.hook)
        assertEquals(p, StudioPacks.mergeVideo(p, "garbage"))
    }

    @Test fun instaPack() {
        val ig = StudioChannels.byId(StudioChannels.DEFAULTS, StudioChannels.INSTA)
        val p = StudioPacks.instaPack("Python list comprehension", ig)
        assertTrue(p.slides.size in 5..8); assertEquals(StudioPacks.SlideKind.COVER, p.slides.first().kind); assertEquals(StudioPacks.SlideKind.CTA, p.slides.last().kind)
        assertTrue(p.slides.any { it.kind == StudioPacks.SlideKind.CODE })
        assertTrue(StudioLang.looksEnglish(p.caption)); assertEquals(setOf("Broad", "Niche", "Micro"), p.hashtagSets.keys)
        p.slides.forEach { assertTrue(it.title, StudioLang.looksEnglish(it.title + " " + it.body)) }
        assertTrue(p.postingTime.contains("general guidance")); assertTrue(p.stories.size >= 3)
        assertTrue(StudioPacks.instaPack("Termux basics", ig).slides.size in 5..8)
    }

    @Test fun rssFixturesParse() {
        val f = StudioRss.youtube(res("yt_face.xml"))
        assertEquals(15, f.size); assertTrue(f.first().title.contains("Learn Python on Your Phone")); assertTrue(f.first().short); assertTrue(f.first().published > 0)
        assertTrue(f.any { it.title.contains("Web & Python") })     // &amp; unescaped
        val fl = StudioRss.youtube(res("yt_faceless.xml")); assertEquals(3, fl.size); assertEquals("YXtJqik8Vfw", fl.first().videoId)
        val tr = StudioRss.trends(res("trends_in.xml")); assertEquals(10, tr.size); assertTrue(tr.all { it.traffic.isNotBlank() })
        val nw = StudioRss.news(res("news_tech.xml")); assertEquals(15, nw.size)
        assertTrue(nw.none { it.title.endsWith(" - " + it.source) && it.source.isNotBlank() }); assertTrue(nw.first().source.isNotBlank()); assertTrue(nw.first().published > 0)
    }

    @Test fun ideasNeverRepeatUploads() {
        val uploads = (StudioRss.youtube(res("yt_face.xml")) + StudioRss.youtube(res("yt_faceless.xml"))).map { it.title }
        assertTrue(StudioIdeas.isDuplicate("Python on phone without laptop", uploads))
        assertTrue(StudioIdeas.isDuplicate("Bina Coding Website Banao", uploads))
        assertFalse(StudioIdeas.isDuplicate("Python List Comprehension", uploads))
        val ideas = StudioIdeas.ideas(listOf("Python", "React"), uploads, StudioRss.trends(res("trends_in.xml")), StudioRss.news(res("news_tech.xml")), avoid = listOf("Python Dictionary Tricks"), n = 8)
        assertEquals(8, ideas.size)
        ideas.forEach { i -> assertFalse(i.topic, StudioIdeas.isDuplicate(i.topic, uploads)); assertFalse(StudioIdeas.similar(i.topic, "Python Dictionary Tricks")) }
        assertTrue(ideas.first().source.contains("pasand"))
        assertTrue(ideas.any { it.source.startsWith("Tech news") })
        assertEquals(ideas.size, ideas.map { it.topic }.distinct().size)
        assertTrue(StudioIdeas.ideas(emptyList(), emptyList(), n = 5).size == 5)   // offline: evergreen still works
    }

    @Test fun calendarDrivesReminders() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val now = StudioCalendar.at("2026-10-28", 19 * 60 + 5, tz)
        val item = StudioCalendar.Item("a", "2026-10-28", 19 * 60, StudioChannels.FACE, "Python List Comprehension", StudioIdeas.Format.SHORT)
        val later = StudioCalendar.Item("b", "2026-10-29", 19 * 60, StudioChannels.INSTA, "CSS Flexbox", StudioIdeas.Format.CAROUSEL)
        assertEquals(listOf("a"), StudioCalendar.due(listOf(item, later), now, tz).map { it.id })
        assertTrue(StudioCalendar.due(StudioCalendar.markNotified(listOf(item), setOf("a")), now, tz).isEmpty())
        assertTrue(StudioCalendar.due(StudioCalendar.markDone(listOf(item), "a"), now, tz).isEmpty())
        assertTrue(StudioCalendar.due(listOf(item.copy(remind = false)), now, tz).isEmpty())
        assertEquals("2026-10-26", StudioCalendar.weekStart(now, tz))   // Monday
        assertEquals(7, StudioCalendar.weekDays("2026-10-26", tz).size)
        val ideas = StudioIdeas.ideas(listOf("Python"), emptyList(), n = 7)
        var k = 0
        val planned = StudioCalendar.autoPlan(listOf(item), ideas, "2026-10-26", tz, 19 * 60, emptySet()) { "n${k++}" }
        assertEquals(7, planned.size); assertEquals(1, planned.count { it.day == "2026-10-28" })
        assertEquals(listOf(item), StudioCalendar.decode(StudioCalendar.encode(listOf(item))))
    }

    @Test fun calendarItemNotifiesAndDoneTeachesProfile() {
        val tz = McuStore.tz; val now = System.currentTimeMillis()
        val minute = ((now - StudioCalendar.at(StudioCalendar.dayKey(now, tz), 0, tz)) / 60_000L).toInt()
        Prefs.quietStart = 3; Prefs.quietEnd = 3          // no quiet hours for the test
        McuStore.proactive = McuStore.proactive.copy(battery = false, morning = false, tips = false, weekly = false)
        StudioStore.calendar = listOf(StudioCalendar.Item("p1", StudioCalendar.dayKey(now, tz), (minute - 2).coerceAtLeast(0), StudioChannels.FACE, "React useState Hook", StudioIdeas.Format.SHORT))
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        McuEco.tick(app, now)
        val nm = app.getSystemService(NotificationManager::class.java)
        val posted = shadowOf(nm).allNotifications.map { it.extras.getCharSequence("android.text").toString() }
        assertTrue(posted.toString(), posted.any { it.contains("React useState Hook") })
        assertTrue(StudioStore.calendar.single().notified)
        McuEcoReceiver().onReceive(app, Intent(McuEco.ACTION_DONE).putExtra("plan", "p1").putExtra("notif", 2106))
        assertTrue(StudioStore.calendar.single().done)
        assertTrue(McuStore.profile().videosInLast(System.currentTimeMillis(), 1).any { it.second == "React" })   // learned as his React interest
        assertEquals(1, McuStore.nudgeState.done.values.sum())
        Prefs.quietStart = 23; Prefs.quietEnd = 7
    }

    @Test fun carouselRenderSizes() {
        val p = StudioPacks.instaPack("Python list comprehension", StudioChannels.byId(StudioChannels.DEFAULTS, StudioChannels.INSTA))
        for (s in p.slides) { val b = CarouselRender.render(s, p.slides.size, "@phone2codee"); assertEquals(1080, b.width); assertEquals(1350, b.height)
            // v1.59 design floor: solid teal ground (orange only on the CTA slide) instead of the old orange footer bar
            assertEquals(if (s.kind == StudioPacks.SlideKind.CTA) CarouselRender.ORANGE else CarouselRender.TEAL_DARK, b.getPixel(540, 1349)) }
    }

    @Test fun studioVoiceCommands() {
        assertEquals(StudioCommands.Op.Ideas, StudioCommands.match("FRIDAY, aaj ka video idea do"))
        assertEquals(StudioCommands.Op.Pack("Python list comprehension"), StudioCommands.match("FRIDAY, is topic ka video pack bana: Python list comprehension"))
        assertEquals(StudioCommands.Op.Insta("", true), StudioCommands.match("FRIDAY, insta carousel bana"))
        assertEquals(StudioCommands.Op.Reply("bhai python kaise sikhe?"), StudioCommands.match("FRIDAY, is comment ka reply: bhai python kaise sikhe?"))
        assertEquals(StudioCommands.Op.Calendar, StudioCommands.match("content calendar kholo"))
        assertNull(StudioCommands.match("FRIDAY, ek reel edit karo"))
        assertNull(StudioCommands.match("aaj ka video ho gaya"))   // stays the v1.21 MCU command
    }

    @Test fun commentReplies() {
        val q = StudioReplies.drafts("bhai python phone pe kaise chalayein?", face)
        assertEquals(3, q.size); assertEquals(StudioReplies.Kind.QUESTION, StudioReplies.kind("bhai python phone pe kaise chalayein?"))
        val en = StudioReplies.drafts("This was really helpful, thanks a lot!", face)
        en.forEach { assertTrue(it, StudioLang.looksEnglish(it)) }
        assertEquals(StudioReplies.Kind.SPAM, StudioReplies.kind("earn \$500 daily dm me for crypto profit https://x.y"))
        assertEquals(StudioReplies.Kind.REQUEST, StudioReplies.kind("please make a video on React"))
        assertEquals(q, StudioReplies.mergeAi(q, "[\"only one\"]"))
    }

    @Test fun channelProfilesPersist() {
        assertEquals(3, StudioStore.channels.size)
        assertEquals("UChbjZFBAr3rAnr4wBlA2QbQ", StudioStore.channels.first { it.id == StudioChannels.FACELESS }.channelId)
        StudioStore.channels = StudioStore.channels.map { if (it.id == StudioChannels.INSTA) it.copy(niche = "AI tools reels") else it }
        StudioStore.reinit(app)
        assertEquals("AI tools reels", StudioStore.channels.first { it.id == StudioChannels.INSTA }.niche)
        assertEquals(StudioChannels.DEFAULTS.map { it.id }, StudioChannels.decode("garbage").map { it.id })
    }

    @Test fun hooksEndToEnd() {
        Prefs.persona = Persona.JARVIS; McuStore.strict = true
        assertTrue(AiHooks.handle(app, "ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole"))   // JARVIS hands it to EDITH, EDITH creates it
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("ROCKY", AiStore.all().single().name)
        assertEquals(Persona.EDITH, Prefs.persona)
        assertTrue(AiHooks.handle(app, "ROCKY se baat karo")); assertEquals(AiStore.all().single().id, AiStore.active)
        assertTrue(AiHooks.handle(app, "bas")); assertEquals("", AiStore.active)
        assertFalse(AiHooks.handle(app, "torch on"))
        assertFalse(AiHooks.handle(app, "aaj ka video ho gaya"))          // v1.21 MCU command still reaches McuHooks
        assertTrue(AiHooks.handle(app, "FRIDAY, is topic ka video pack bana: Python list comprehension"))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(Persona.EDITH, Prefs.persona)   // v2.1: FRIDAY is ISHA
        val started = shadowOf(app).nextStartedActivity
        assertEquals(VideoPackActivity::class.java.name, started.component!!.className); assertEquals("Python list comprehension", started.getStringExtra("topic"))
    }
}
