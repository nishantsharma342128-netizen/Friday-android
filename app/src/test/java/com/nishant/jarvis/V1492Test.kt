package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.49.2: "overlay sun raha hai par reply nahi de raha" — result → router → reply → TTS → wake-resume, with the session fence. */
class V1492Test {
    private val src = File("src/main/java/com/nishant/jarvis")
    private fun a() = File(src, "Assistant.kt").readText()

    @Test fun version() {
        assertTrue(AppVersion.CODE >= 55)   // v1.50 moved on (V150Test pins the exact version)
        assertTrue(File("build.gradle").readText().contains("versionCode ${AppVersion.CODE}"))
    }

    // ---- text the command runs
    @Test fun finalWinsOverPartial() {
        val p = VoiceFlow.pickText(listOf("whatsapp kholo", "whatsapp khol"), "whatsapp kh")
        assertEquals("whatsapp kholo", p.text); assertEquals(VoiceFlow.Src.FINAL, p.src)
    }
    @Test fun emptyFinalUsesTheShownPartial() {
        for (finals in listOf(emptyList(), listOf(""), listOf("  ", ""), null)) {
            val p = VoiceFlow.pickText(finals, "  aaj ka weather   batao ")
            assertEquals("aaj ka weather batao", p.text); assertEquals(VoiceFlow.Src.PARTIAL, p.src)
        }
    }
    @Test fun blankFirstFinalSkipped() = assertEquals("time kya hua", VoiceFlow.pickText(listOf(" ", "time kya hua"), "").text)
    @Test fun nothingHeardIsNone() {
        assertEquals(VoiceFlow.Src.NONE, VoiceFlow.pickText(emptyList(), "").src)
        assertEquals(VoiceFlow.Src.NONE, VoiceFlow.pickText(listOf(""), "a").src)
    }
    @Test fun errorAfterPartialRunsIt() {
        for (code in listOf(7, 6, 5, 11, 3, 4, 2, 1, 8)) assertTrue("code $code", VoiceFlow.rescueOnError(code, "youtube kholo"))
        for (code in listOf(9, 12, 13)) assertFalse("code $code", VoiceFlow.rescueOnError(code, "youtube kholo"))
        assertFalse(VoiceFlow.rescueOnError(7, "")); assertFalse(VoiceFlow.rescueOnError(7, " k "))
    }

    // ---- fence
    @Test fun fenceDropsLateCallbacksOfAFinishedSession() {
        val f = VoiceFlow.Fence()
        val s1 = f.start(); assertTrue(f.current(s1))
        f.end()                                   // onResults handled
        assertFalse("late onError after onResults", f.current(s1))
        val s2 = f.start(); assertTrue(f.current(s2)); assertFalse(f.current(s1))
        f.end(); f.end()                          // double end is harmless
        val s3 = f.start(); assertTrue(f.current(s3)); assertFalse(f.current(s2))
    }
    @Test fun fenceKeepsTheLiveSessionOpenUntilItEnds() {
        val f = VoiceFlow.Fence(); val s = f.start()
        repeat(5) { assertTrue("partials / rms keep flowing", f.current(s)) }
        assertTrue(f.isOpen); f.end(); assertFalse(f.isOpen)
    }

    // ---- gate: wake loop waits for the reply to finish speaking
    @Test fun wakeHeldUntilTtsDone() {
        val g = VoiceFlow.Gate()
        assertEquals(0L, g.wakeDelay(1_000))
        g.heard(1_000)
        assertTrue(g.wakeDelay(1_100) > 0)
        g.reply(2_000); g.ttsStart()
        assertTrue("never while speaking", g.wakeDelay(60_000) > 0)
        g.ttsEnd()
        assertEquals(0L, g.wakeDelay(9_000))
    }
    @Test fun silentActionReleasesAfterHold() {
        val g = VoiceFlow.Gate(); g.heard(0)
        assertEquals(VoiceFlow.REPLY_HOLD_MS - 100, g.wakeDelay(100))
        assertEquals(0L, g.wakeDelay(VoiceFlow.REPLY_HOLD_MS))
    }
    @Test fun noReplyCheck() {
        val g = VoiceFlow.Gate(); g.heard(0)
        assertFalse(g.noReply(VoiceFlow.NO_REPLY_CHECK_MS - 1, false))
        assertTrue(g.noReply(VoiceFlow.NO_REPLY_CHECK_MS, false))
        assertFalse("Gemini still thinking", g.noReply(VoiceFlow.NO_REPLY_CHECK_MS, true))
        assertTrue(g.noReply(VoiceFlow.NO_REPLY_MAX_MS, true))
        g.reply(VoiceFlow.NO_REPLY_CHECK_MS + 1)
        assertFalse(g.noReply(VoiceFlow.NO_REPLY_MAX_MS * 2, false))
        g.cancel(); assertFalse(g.noReply(99_999_999, false))
    }

    /** The whole overlay sequence as the Assistant drives it, with the same Fence + Gate it uses. */
    private class Flow {
        val fence = VoiceFlow.Fence(); val gate = VoiceFlow.Gate()
        val steps = ArrayList<String>(); var partial = ""; var session = 0; var routed: String? = null; var spoken = false
        fun listen() { session = fence.start(); partial = ""; gate.cancel(); steps.add("listen") }
        fun onPartial(s: Int, p: String) { if (fence.current(s)) partial = p }
        fun onResults(s: Int, finals: List<String>, now: Long) { if (!fence.current(s)) { steps.add("dropped late result"); return }; fence.end(); run(VoiceFlow.pickText(finals, partial).text, now) }
        fun onError(s: Int, code: Int, now: Long) {
            if (!fence.current(s)) { steps.add("dropped late error $code"); return }
            fence.end()
            if (VoiceFlow.rescueOnError(code, partial)) run(VoiceFlow.pickText(emptyList(), partial).text, now) else steps.add("miss $code")
        }
        private fun run(text: String, now: Long) {
            if (text.isEmpty()) { steps.add("miss"); return }
            steps.add("heard $text"); gate.heard(now)
            routed = if (text.contains("whatsapp")) "open_app" else "chat"; steps.add("route $routed")
        }
        fun say(now: Long, text: String) { gate.reply(now); steps.add("reply $text") }
        fun ttsStart() { gate.ttsStart(); steps.add("tts start") }
        fun ttsDone() { gate.ttsEnd(); spoken = true; steps.add("tts done") }
        fun wakeMay(now: Long) = gate.wakeDelay(now) == 0L
    }

    @Test fun overlayHappyPath() {
        val f = Flow(); f.listen(); val s = f.session
        f.onPartial(s, "whatsapp kh"); f.onPartial(s, "whatsapp kholo")
        f.onResults(s, listOf("whatsapp kholo"), 1_000)
        assertFalse("wake waits for the reply", f.wakeMay(1_200))
        f.say(1_300, "WhatsApp khol diya"); f.ttsStart()
        assertFalse(f.wakeMay(5_000))
        f.onError(s, 5, 5_100)                  // late ERROR_CLIENT after results (Samsung): dropped
        f.ttsDone()
        assertTrue(f.wakeMay(5_200))
        assertEquals(listOf("listen", "heard whatsapp kholo", "route open_app", "reply WhatsApp khol diya", "tts start", "dropped late error 5", "tts done"), f.steps)
    }

    @Test fun noMatchAfterPartialsStillReplies() {   // the 9:39 AM bug: words on the overlay, then ERROR_NO_MATCH → no reply
        val f = Flow(); f.listen(); val s = f.session
        f.onPartial(s, "aaj ka weather batao")
        f.onError(s, 7, 2_000)
        assertEquals("route chat", f.steps.last())
        f.say(2_500, "Aaj 31 degree"); f.ttsStart(); f.ttsDone()
        assertTrue(f.spoken); assertTrue(f.wakeMay(3_000))
    }

    @Test fun emptyFinalAfterPartialsStillReplies() {
        val f = Flow(); f.listen(); val s = f.session
        f.onPartial(s, "time kya hua")
        f.onResults(s, listOf(""), 1_500)
        assertTrue(f.steps.contains("heard time kya hua"))
    }

    @Test fun realSilenceIsAMiss() {
        val f = Flow(); f.listen(); f.onError(f.session, 7, 1_000)
        assertEquals("miss 7", f.steps.last()); assertTrue(f.wakeMay(1_001))
    }

    @Test fun secondResultOfSameSessionDropped() {
        val f = Flow(); f.listen(); val s = f.session
        f.onResults(s, listOf("youtube kholo"), 1_000); f.onResults(s, listOf("youtube kholo"), 1_050)
        assertEquals(1, f.steps.count { it.startsWith("heard") }); assertEquals("dropped late result", f.steps.last())
    }

    @Test fun newListenCancelsOldReplyHold() {
        val f = Flow(); f.listen(); f.onResults(f.session, listOf("joke sunao"), 0)
        f.listen(); assertTrue(f.wakeMay(10))
    }

    // ---- the Assistant really uses it
    @Test fun assistantWiring() {
        val t = a()
        assertTrue(t.contains("private fun current() = fence.current(session)"))
        assertTrue(t.contains("val session = fence.start()"))
        assertTrue(t.contains("VoiceFlow.pickText(list, lastCmdPartial)"))
        assertTrue(t.contains("VoiceFlow.rescueOnError(error, lastCmdPartial)"))
        assertTrue(t.contains("val hold = replyGate.wakeDelay(System.currentTimeMillis())"))
        assertTrue(t.contains("replyGate.heard(System.currentTimeMillis())"))
        assertTrue(t.contains("replyGate.ttsEnd()"))
        // the rescue happens before the v1.49.1 mic retry and before the "Kuch suna nahi" branch
        val err = t.substring(t.indexOf("private fun handleCommandError"))
        assertTrue(err.indexOf("rescueOnError") < err.indexOf("MicHandoff.retryCommand"))
        // every command end closes the fence
        val res = t.substring(t.indexOf("private fun handleCommandResults"))
        assertTrue(res.indexOf("fence.end()") in 0 until res.indexOf("VoiceFlow.pickText"))
        // the steps reach the Wake test log
        for (step in listOf("\"1 suna\"", "\"3 reply\"", "\"4 TTS start\"", "\"5 TTS done\"", "\"⚠ jawab nahi\"", "\"⚠ TTS error\"")) assertTrue(step, t.contains(step))
        assertTrue(File(src, "V145Android.kt").readText().contains("Assistant.trace(\"2 route\""))
        assertTrue(File(src, "JarvisHud.kt").readText().contains("Assistant.awaitingReply()"))
    }

    @Test fun traceLinesReadable() {
        val e = WakeGate.Event(0L, "3 reply", VoiceFlow.PERSONA, 0.0, WakeGate.Verdict.ACCEPT, "\"WhatsApp khol diya\" · step: tool open_app", 0f, false, true)
        val l = WakeGate.line(e)
        assertTrue(l, l.contains("🎙️ 3 reply")); assertTrue(l.contains("tool open_app")); assertFalse(l.contains("score"))
        assertTrue(WakeGate.summary(listOf(e), 1L).startsWith("Pichle 1 ghante: 0 baar jaga"))
        assertEquals("Suna: \"aaj ka weather\" — jawab nahi aaya (tool weather)", VoiceFlow.noReplyText("aaj ka weather", "tool weather"))
    }
}
