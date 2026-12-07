package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v1.33 upgrades: PDF routing, voice chat reliability, Code Studio input + auto-fix, YouTube/Insta checks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V133UpgradeTest {
    private fun route(t: String, p: String = Persona.JARVIS) = ChatRoute.resolve(t, p).feature

    // ---------------------------------------------------------------- PDF se baat routing (known miss in v1.30–v1.32)
    @Test fun pdfQuestionsRouteToPdfChat() {
        for (t in listOf("meri pdf mein article 21 kya kehta hai", "Meri PDF me Article 21 kya bolta hai?", "pdf mein section 80C ke baare mein kya likha hai", "notes mein newton ka teesra niyam kya hai",
                "is document mein refund policy kya hai", "chapter 3 mein photosynthesis kaise hota hai", "book mein hero kaun hai", "meri pdf ke hisaab se GDP kitna hai"))
            assertEquals(t, "pdf_chat", route(t))
        assertEquals("article 21 kya kehta hai", DocIntent.question("meri pdf mein article 21 kya kehta hai"))
    }
    @Test fun pdfRouteDoesNotStealOtherAsks() {
        for (t in listOf("notes mein likh do kal doodh lena hai", "pdf bana do is page ka", "ye pdf rahul ko whatsapp pe bhej", "credit score kaise badhaye", "tum kaise ho", "aaj ka mausam kaisa hai"))
            assertNotEquals(t, "pdf_chat", route(t))
    }
    @Test fun capabilityTestIsFullyGreenNow() {
        val rows = CapabilityTest.run()
        assertEquals(CapabilityTest.report(rows), rows.size, rows.count { it.ok })
    }

    // ---------------------------------------------------------------- voice chat reliability
    @Test fun recognizerErrorsRetryInsteadOfDying() {
        val v = VoiceLoop(); v.on(VoiceLoop.Ev.Start)
        assertEquals(listOf(VoiceLoop.Act.RETRY_LISTEN), v.on(VoiceLoop.Ev.Error(8)))   // ERROR_RECOGNIZER_BUSY right after TTS
        assertEquals(listOf(VoiceLoop.Act.RETRY_LISTEN), v.on(VoiceLoop.Ev.Error(5)))
        assertEquals(0, v.misses); assertEquals(VoiceLoop.S.LISTENING, v.state)
        assertEquals(listOf(VoiceLoop.Act.HANDLE), v.on(VoiceLoop.Ev.Heard("aaj ka hook likho", 1_000)))
        assertEquals(0, v.errors)
        v.on(VoiceLoop.Ev.ReplyStarted); v.on(VoiceLoop.Ev.ReplyDone)
        repeat(3) { assertEquals(listOf(VoiceLoop.Act.RETRY_LISTEN), v.on(VoiceLoop.Ev.Error(7))) }
        assertEquals(listOf(VoiceLoop.Act.SAY_MIC_TROUBLE), v.on(VoiceLoop.Ev.Error(7))); assertEquals(VoiceLoop.S.PAUSED, v.state)
        assertTrue(VoiceLoop.backoffMs(2, true) > VoiceLoop.backoffMs(2, false))
    }
    @Test fun silenceGetsANudgeAndFourTries() {
        val v = VoiceLoop(); v.on(VoiceLoop.Ev.Start)
        assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.Miss))
        assertEquals(listOf(VoiceLoop.Act.NUDGE), v.on(VoiceLoop.Ev.Miss))
        assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.Miss))
        assertEquals(listOf(VoiceLoop.Act.SAY_PAUSE), v.on(VoiceLoop.Ev.Miss)); assertEquals(VoiceLoop.S.PAUSED, v.state)
    }
    @Test fun ownReplyEchoIsIgnored() {
        val v = VoiceLoop(); v.on(VoiceLoop.Ev.Start); v.on(VoiceLoop.Ev.Heard("python kya hai", 1_000)); v.on(VoiceLoop.Ev.ReplyStarted)
        v.noteReply("Python ek simple programming language hai, phone pe bhi chal jaati hai."); v.markReplyEnd(10_000); v.on(VoiceLoop.Ev.ReplyDone)
        assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.Heard("simple programming language hai phone pe", 11_000)))   // the speaker, not him
        assertEquals(VoiceLoop.S.LISTENING, v.state)
        assertEquals(listOf(VoiceLoop.Act.HANDLE), v.on(VoiceLoop.Ev.Heard("aur ek example do", 11_500)))                          // his real follow-up
        assertTrue(VoiceLoop.isEcho("phone pe bhi chal jaati", "Python phone pe bhi chal jaati hai")); assertFalse(VoiceLoop.isEcho("ok", "ok hai"))
    }
    @Test fun thinkingWatchdog() {
        val v = VoiceLoop(); v.on(VoiceLoop.Ev.Start); v.on(VoiceLoop.Ev.Heard("kal ka weather", 100_000))
        assertTrue(v.on(VoiceLoop.Ev.Tick(105_000)).isEmpty())
        assertEquals(listOf(VoiceLoop.Act.SHOW_SLOW), v.on(VoiceLoop.Ev.Tick(112_500)))
        assertTrue(v.on(VoiceLoop.Ev.Tick(113_500)).isEmpty())                      // shown once
        assertEquals(listOf(VoiceLoop.Act.SAY_TIMEOUT), v.on(VoiceLoop.Ev.Tick(130_100))); assertEquals(VoiceLoop.S.LISTENING, v.state)
        v.on(VoiceLoop.Ev.ReplyStarted); assertEquals(listOf(VoiceLoop.Act.LISTEN), v.on(VoiceLoop.Ev.ReplyDone))   // timeout line spoken → listens again
    }

    // ---------------------------------------------------------------- EDITH Code Studio: input + auto-fix
    @Test fun detectsProgramsThatReadInput() {
        assertEquals(2, CodeInput.reads(mapOf("main.py" to "name = input('Naam? ')\nage = int(input('Age? '))\nprint(name, age)")))
        assertTrue(CodeInput.needs(mapOf("main.c" to "int x; scanf(\"%d\", &x);")))
        assertTrue(CodeInput.needs(mapOf("main.cpp" to "int a; std::cin >> a;")))
        assertTrue(CodeInput.needs(mapOf("Main.java" to "Scanner sc = new Scanner(System.in);")))
        assertTrue(CodeInput.needs(mapOf("main.go" to "fmt.Scanln(&n)")))
        assertTrue(CodeInput.needs(mapOf("main.kt" to "val n = readln().toInt()")))
        assertFalse(CodeInput.needs(mapOf("main.py" to "print('hello')\nfor i in range(3): print(i)", "index.html" to "<input>")))
        assertEquals("5\nRahul\n", CodeInput.normalize("5\r\nRahul\n\n"))
        assertEquals("", CodeInput.normalize(""))
    }
    @Test fun eofErrorIsExplainedAndStopsAutoFix() {
        val py = "Traceback (most recent call last):\n  File \"script.py\", line 1, in <module>\nEOFError: EOF when reading a line"
        assertTrue(CodeInput.isEof(py)); assertTrue(CodeInput.isEof("Exception in thread \"main\" java.util.NoSuchElementException"))
        assertTrue(CodeRunCore.hint(py)!!.contains("Input box"))
        assertEquals(AutoFix.Step.NEED_INPUT, AutoFix.next(false, py, 1))
        assertEquals(AutoFix.Step.FIX_AGAIN, AutoFix.next(false, "NameError: name 'total' is not defined", 1))
        assertEquals(AutoFix.Step.STOP, AutoFix.next(false, "NameError: name 'total' is not defined", 0))
        assertEquals(AutoFix.Step.DONE, AutoFix.next(true, "", 0))
        assertTrue(AutoFix.ask(1).contains("1/2"))
    }
    @Test fun stdinReachesTheOnlineRunner() {
        val p0 = CodeRunner.post; var sent: JSONObject? = null
        try {
            CodeRunner.post = { _, b -> sent = b; """{"stdout":"SGkgUmFodWwK","stderr":null,"compile_output":null,"message":null,"status":{"id":3,"description":"Accepted"}}""" }
            val p = CodeTemplates.newProject("python", "Hello input", 1L).let { it.copy(files = mapOf(it.mainFile to "n = input()\nprint('Hi', n)")) }
            val r = CodeRunner.run(p, CodeInput.normalize("Rahul"))
            assertTrue(r.ok); assertEquals("Hi Rahul\n", r.stdout)
            assertEquals("Rahul\n", String(java.util.Base64.getDecoder().decode(sent!!.getString("stdin"))))
        } finally { CodeRunner.post = p0 }
    }

    // ---------------------------------------------------------------- FRIDAY YouTube / Instagram helpers
    @Test fun titleScores() {
        val good = CreatorCheck.title("Python List Comprehension in 60 Seconds (On Your Phone!) 📱", "Python list comprehension")
        val weak = CreatorCheck.title("my new video", "Python list comprehension")
        val long = CreatorCheck.title("This is a very very long title about how you can learn Python list comprehension on your phone today", "Python list comprehension")
        assertTrue("${good.points} > ${weak.points}", good.points > weak.points + 30)
        assertTrue(good.points >= 80); assertTrue(weak.tips.any { it.contains("python") })
        assertTrue(long.tips.first().contains("chars"))
        assertTrue(CreatorCheck.title("STOP DOING THIS PYTHON MISTAKE NOW", "python").tips.any { it.contains("CAPS") })
        assertEquals(1, CreatorCheck.bestTitle(listOf("my video", "Learn Python Without a Laptop in 7 Days 🔥", "python"), "Python"))
    }
    @Test fun hashtagRules() {
        val yt = CreatorCheck.youtube(listOf("#shorts", "#coding", "coding", "# Python!!", "#phonecoding"), "Python list comprehension", short = true)
        assertEquals(listOf("#Python", "#shorts", "#coding", "#phonecoding"), yt.tags)   // "coding" duplicate dropped, topic first
        assertEquals("#python", yt.tags.first().lowercase())
        assertTrue(yt.tags.contains("#shorts")); assertTrue(yt.note.contains("3 dikhenge"))
        assertFalse(CreatorCheck.youtube(listOf("#shorts", "#coding"), "Python", short = false).tags.contains("#shorts"))
        val many = CreatorCheck.youtube((1..20).map { "#tag$it" }, "Python", true); assertEquals(15, many.tags.size); assertTrue(many.note.startsWith("15 se zyada"))
        val ig = CreatorCheck.insta(linkedMapOf("Broad" to listOf("#coding", "#programming", "#tech"), "Niche" to listOf("#python", "#pythonprogramming", "#learnpython", "#codinglife")), "Python list comprehension")
        assertEquals(5, ig.tags.size); assertEquals(5, ig.tags.map { it.lowercase() }.toSet().size); assertEquals("#python", ig.tags.first())
        assertTrue(ig.tags.contains("#coding"))
        assertEquals(listOf("#ai", "#Python"), CreatorCheck.cleanTags(listOf("#ai", "#AI", "ai", "#", "#1", "Python")))
    }
    @Test fun captionHook() {
        assertTrue(CreatorCheck.captionFirstLine("Stop scrolling — learn Python on your phone in 20 seconds 📱\n\nSave this post!").points >= 80)
        assertTrue(CreatorCheck.captionFirstLine("x".repeat(160) + "\nfollow").tips.first().contains("125"))
    }
}
