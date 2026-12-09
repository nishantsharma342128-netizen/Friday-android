package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.50: overlay = full assistant — stays awake until the task is done, "Sir, task done", follow-up conversation, chat card, audit. */
class V150Test {
    private val src = File("src/main/java/com/nishant/jarvis")
    private fun f(n: String) = File(src, n).readText()
    private fun M() = OverlaySession.Machine()

    @Test fun version() {
        assertTrue(AppVersion.CODE >= 56)   // v1.51 moved on (V151Test pins the exact version)
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
    }

    @Test fun quickCommandRepliesThenFollowUpThenSleep() {
        val m = M(); m.open(); assertTrue(m.awake); assertTrue(m.holdsMic())
        assertTrue(m.heard("WhatsApp kholo", 1_000).isEmpty()); assertEquals(OverlaySession.S.WORKING, m.state)
        m.reply("WhatsApp khol diya"); m.speakStart(); assertEquals(OverlaySession.S.SPEAKING, m.state)
        val fx = m.speakDone(3_000)
        assertEquals(OverlaySession.S.FOLLOWUP, m.state); assertTrue(fx.single() is OverlaySession.Fx.Listen)
        assertTrue("still awake during the follow-up window", m.awake)
        m.listening(); assertEquals(OverlaySession.S.LISTENING, m.state)
        assertEquals(listOf(OverlaySession.Fx.Sleep), m.followMiss(9_000)); assertFalse(m.awake); assertFalse(m.holdsMic())
    }

    @Test fun neverSleepsWhileAJobRuns() {
        val m = M(); m.open(); m.heard("3d model bana de car ka", 0)
        val job = m.jobStart("3D model: car", 0)
        m.reply("3D model bana raha hoon"); m.speakStart()
        assertTrue("TTS of the 'working on it' line done → still WORKING, no follow-up, no sleep", m.speakDone(2_000).isEmpty())
        assertEquals(OverlaySession.S.WORKING, m.state)
        for (t in listOf(10_000L, 60_000L, 5 * 60_000L)) { assertTrue(m.tick(t).isEmpty()); assertTrue(m.awake) }
        assertTrue(m.followMiss(70_000).isEmpty()); assertTrue(m.silentDone(70_000).isEmpty())
        val done = m.jobEnd(job, true, "car ka 3D model ready hai.", 6 * 60_000L)
        assertEquals("Sir, task done. car ka 3D model ready hai.", (done.single() as OverlaySession.Fx.Say).text)
        m.speakStart(); assertTrue(m.speakDone(6 * 60_000L + 3000).single() is OverlaySession.Fx.Listen)
        assertEquals(listOf(OverlaySession.Fx.Sleep), m.tick(6 * 60_000L + 3000 + OverlaySession.FOLLOW_MS + 6001))
    }

    @Test fun failedJobSaysWhy() {
        val m = M(); m.open(); m.heard("image banao", 0); val j = m.jobStart("Image", 0)
        assertEquals("Sir, Image nahi ho paya. Free limit khatam.", (m.jobEnd(j, false, "Free limit khatam.", 5).single() as OverlaySession.Fx.Say).text)
    }

    @Test fun deadJobReleasedBySafetyCap() {
        val m = M(); m.open(); m.heard("x", 0); m.jobStart("Soch raha hoon", 0, 3 * 60_000L)
        m.tick(3 * 60_000L + 1); assertFalse(m.working)
    }

    @Test fun sleepOnlyAfterTtsDone() {
        val m = M(); m.open(); m.heard("time kya hua", 0); m.reply("Saade nau baje hain"); m.speakStart()
        assertTrue(m.tick(60_000).isEmpty()); assertEquals(OverlaySession.S.SPEAKING, m.state)
        assertTrue(m.followMiss(60_000).isEmpty())
    }

    @Test fun endWords() {
        for (w in listOf("bas", "Bas.", "thank you", "Thank you Jarvis", "thanks sir", "so jao", "ok bye", "shukriya", "band karo", "रहने दो".let { "rehne do" }, "बस"))
            assertTrue(w, OverlaySession.isEndWord(w))
        for (w in listOf("bas WhatsApp kholo", "thank you message bhejo mummy ko", "band karo torch aur music aur wifi", "so jao mode ka timer 10 minute ka lagao", "car ka 3d model bana de", ""))
            assertFalse(w, OverlaySession.isEndWord(w))
        val m = M(); m.open(); m.heard("kya haal hai", 0); m.reply("Badhiya"); m.speakStart(); m.speakDone(10); m.listening()
        val fx = m.heard("thank you", 20)
        assertTrue(fx.single() is OverlaySession.Fx.Say)
        m.speakStart(); assertEquals(listOf(OverlaySession.Fx.Sleep), m.speakDone(30))
    }

    @Test fun silentActionSaysDone() {
        val m = M(); m.open(); m.heard("screen scroll karo", 0)
        assertEquals("Sir, task done.", (m.silentDone(500).single() as OverlaySession.Fx.Say).text)
        assertTrue("only once", m.silentDone(600).isEmpty())
        val n = M(); n.open(); n.heard("scroll", 0); n.reply("Scrolled"); assertTrue(n.silentDone(100).isEmpty())
        val q = M(); q.open(); q.heard("x", 0); assertEquals(listOf(OverlaySession.Fx.Sleep), q.tick(OverlaySession.SILENT_DONE_MS + 1))
    }

    @Test fun conversationKeepsTurnsForTheCard() {
        val m = M(); m.open()
        for (i in 1..6) { m.heard("sawaal $i", i * 1000L); m.reply("jawab $i"); m.speakStart(); m.speakDone(i * 1000L + 500); m.listening() }
        assertEquals(OverlaySession.MAX_TURNS, m.turns.size); assertEquals("sawaal 6", m.turns.last().you)
        val h = HudChat.history(m.turns)
        assertTrue(h, h.contains("Tu: sawaal 5")); assertTrue(h.contains("jawab 5")); assertFalse("live turn stays in the big lines", h.contains("sawaal 6"))
        assertFalse(h.contains("sawaal 3"))
        assertEquals("", HudChat.history(listOf(OverlaySession.Turn("ek"))))
    }

    @Test fun staleListenSleeps() {
        val m = M(); m.open(); m.tick(1_000)
        assertTrue(m.tick(1_000 + OverlaySession.STALE_LISTEN_MS).isEmpty())
        assertEquals(listOf(OverlaySession.Fx.Sleep), m.tick(1_001 + OverlaySession.STALE_LISTEN_MS))
        val w = M(); w.open(); w.heard("x", 0); w.jobStart("video", 0); w.tick(1); assertTrue(w.tick(10 * 60_000L).isEmpty())
    }

    // ---- his 10:14 AM report: "hello jarvis" on the overlay → no reply
    @Test fun nameAndGreetingsAlwaysGetAReply() {
        for (g in listOf("hello karen", "Hello Karen!", "हेलो कैरन", "hi karen", "hey karen", "namaste karen", "namaste", "hello", "good morning karen", "कैरन", "ok karen sir"))   // v1.68: Karen
            assertEquals(g, VoiceFlow.NameKind.GREETING.takeIf { g.lowercase().let { it.contains("hello") || it.contains("hi") || it.contains("hey") || it.contains("namaste") || it.contains("हेलो") || it.contains("morning") } } ?: VoiceFlow.NameKind.NAME_ONLY, VoiceFlow.nameKind(g))
        assertEquals(VoiceFlow.NameKind.NAME_ONLY, VoiceFlow.nameKind("karen"))
        assertEquals(VoiceFlow.NameKind.NAME_ONLY, VoiceFlow.nameKind("Karen?"))
        for (c in listOf("kaise ho karen", "karen whatsapp kholo", "karen aaj ka weather batao", "hello mummy ko call karo", "हेलो कैरन टॉर्च जलाओ"))
            assertEquals(c, VoiceFlow.NameKind.COMMAND, VoiceFlow.nameKind(c))
        assertEquals("Haan sir, boliye.", VoiceFlow.nameReply(VoiceFlow.NameKind.NAME_ONLY, 10))
        assertTrue(VoiceFlow.nameReply(VoiceFlow.NameKind.GREETING, 9).startsWith("Good morning sir!"))
        assertTrue(VoiceFlow.nameReply(VoiceFlow.NameKind.GREETING, 14).endsWith("Boliye, kya karna hai?"))
    }

    @Test fun nameStrippedFromARealSentence() {
        assertEquals("kaise ho", VoiceFlow.stripName("kaise ho karen"))
        assertEquals("whatsapp kholo", VoiceFlow.stripName("Karen whatsapp kholo"))
        assertEquals("टॉर्च जलाओ", VoiceFlow.stripName("कैरन टॉर्च जलाओ"))
        assertEquals("karen", VoiceFlow.stripName("karen"))
        assertEquals("kaise ho", VoiceFlow.stripName("kaise ho, karen?").trim(',', '?', ' '))
        assertEquals("kaise ho jarvis", VoiceFlow.stripName("kaise ho jarvis"))   // v1.68: old names are ordinary words now
    }

    @Test fun greetingInTheOverlayRepliesThenListens() {
        val m = M(); m.open()
        m.heard("hello jarvis", 0); m.reply(VoiceFlow.nameReply(VoiceFlow.NameKind.GREETING, 10)); m.speakStart()
        assertTrue("then it keeps listening (FOLLOWUP), no sleep", m.speakDone(2_000).single() is OverlaySession.Fx.Listen)
        assertEquals(OverlaySession.S.FOLLOWUP, m.state)
    }

    @Test fun aiFailureIsNeverSilent() {
        assertEquals(VoiceFlow.AI_FALLBACK, VoiceFlow.spokenOrFallback("", ""))
        assertEquals(VoiceFlow.AI_FALLBACK, VoiceFlow.spokenOrFallback(null, "  "))
        assertEquals("Theek hoon sir", VoiceFlow.spokenOrFallback("Theek hoon sir", "x"))
        assertTrue(VoiceFlow.spokenOrFallback(" ", "Main badhiya hoon, aap batao.").isNotBlank())
        val a = f("Assistant.kt")
        assertFalse("the silent 'Sirf naam suna' drop is gone", a.contains("addLog(\"SYS\", \"Sirf naam suna — kaam bolo.\"); resumeWake(); return"))
        assertTrue(a.contains("val nk = VoiceFlow.nameKind(text)"))
        val b = f("BrainEngine.kt")
        assertTrue(b.contains("Result(VoiceFlow.AI_FALLBACK, Src.ERROR)")); assertTrue(b.contains("VoiceFlow.spokenOrFallback(r.spoken, r.text)"))
    }

    @Test fun smallTalkGoesToTheAiChat() {
        // unmatched words reach CommandParser → Cmd.Ai (BrainEngine.ask), never Cmd.Empty
        for (t in listOf("kaise ho", "tum kaun ho", "mujhe ek joke sunao", "aaj mera mood off hai"))
            assertFalse(t, CommandParser.parse(t) is Cmd.Empty)
    }

    @Test fun closeByUser() { val m = M(); m.open(); m.heard("x", 0); m.jobStart("j", 0); assertEquals(listOf(OverlaySession.Fx.Sleep), m.close()); assertFalse(m.awake) }

    // ---- wiring
    @Test fun assistantWiring() {
        val a = f("Assistant.kt")
        assertTrue(a.contains("if (OverlaySession.awake) { overlayHeard(text, typed = false); return }"))
        assertTrue("overlay text runs the same router as the app", a.substring(a.indexOf("private fun overlayHeard")).let { it.substring(0, it.indexOf("\n    }")) }.contains("handleText(text"))
        assertTrue(a.contains("if (OverlaySession.m.holdsMic()) return   // v1.50"))
        assertTrue(a.contains("sessionFx(OverlaySession.m.speakDone(System.currentTimeMillis()))"))
        assertTrue(a.contains("OverlaySession.m.jobStart(\"Soch raha hoon\""))
        val act = f("Actions.kt")
        assertTrue(act.contains("OverlayJobs.model3D(subject)")); assertTrue(act.contains("OverlayJobs.showImage(c)"))
        val hud = f("JarvisHud.kt")
        for (s in listOf("val input = EditText(ctx)", "val micBtn = TextView(ctx)", "Assistant.overlayTyped(t)", "OverlaySession.awake || typing", "OverlayJobs.open(c.command)")) assertTrue(s, hud.contains(s))
        assertFalse("tiny orb stays (no full-body character on the HUD)", hud.contains("CharacterView"))
    }

    /** Every app screen a voice tool can open is in the audit table (with the reason it still needs a screen). */
    @Test fun auditCoversEveryScreenATooLOpens() {
        val files = listOf("Actions.kt", "ToolExec.kt", "PowerPack.kt", "HomeAndroid.kt", "V140Android.kt", "RepoAi.kt")
        val re = Regex("(?:launch|startActivity)\\(\\s*(?:android\\.content\\.)?Intent\\((?:ctx|a|this|context)\\s*,\\s*([A-Za-z0-9]+Activity)::class")
        val opened = files.flatMap { n -> re.findAll(f(n)).map { it.groupValues[1] }.toList() }.toSet()
        assertTrue(opened.toString(), opened.size >= 10)
        val missing = opened - OverlayAudit.SCREENS.keys - setOf("HfTypeActivity")
        assertTrue("screens without an audit row: $missing", missing.isEmpty())
        for (k in OverlayAudit.SCREENS.keys) assertTrue("$k is a real screen", File(src, "$k.kt").exists() || src.listFiles()!!.any { it.isFile && it.readText().contains("class $k") })
        try { File("/tmp/v150").mkdirs(); File("/tmp/v150/overlay_audit.txt").writeText(
            (OverlayAudit.OVERLAY_ROWS + OverlayAudit.SCREENS.values).joinToString("\n") { "${it.way}\t${it.feature}\t${it.why}" } + "\nopened by tools: $opened\n") } catch (_: Exception) {}
    }

    @Test fun personasRouteFromTheSameRouter() {
        // the overlay calls Assistant.handleText → the same HandsFree / HfRouter as the app: each persona's tools answer their own examples
        for (p in listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) {
            val tools = HfTools.ALL.filter { it.persona == p && it.examples.isNotEmpty() }
            assertTrue("$p has tools", tools.isNotEmpty())
            val ok = tools.count { t -> t.examples.any { e -> HfRouter.route(e)?.tool == t.id } }
            assertTrue("$p: $ok/${tools.size}", ok * 10 >= tools.size * 8)
        }
        assertEquals("model3d", HfRouter.route("car ka 3d model banao")?.tool)
    }
}
