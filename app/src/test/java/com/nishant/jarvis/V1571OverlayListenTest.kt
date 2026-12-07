package com.nishant.jarvis

import com.nishant.jarvis.GeminiVoiceCore as C
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * v1.57.1 — his Nov 1 6:05 PM report on v1.57: "overlay par kuch sun nahi raha" · "mic on ho jata hai, sunta nahi" ·
 * with the Gemini voice switch OFF it hears and answers in the old voice.
 *
 * Root cause: the echo guard ([WakeMachine.speaking]) is set when a line starts and cleared only in finishUtterance. The
 * phone voice called finishUtterance on every cut (UtteranceProgressListener.onStop); a Gemini line that is cut (mic tap,
 * HUD swiped away, stopSpeaking, a new listen) ends with Result.STOPPED and reports NOTHING, and the Gemini onDone only
 * finished lines that were still registered. So "JARVIS is still speaking" stayed true for ever → msSinceTts = -1 →
 * WakeStrict.isEcho = true for EVERY transcript → "Jarvis" and every wake / follow-up command were dropped silently as
 * "apni hi awaaz" while the mic ran.
 */
class V1571OverlayListenTest {

    // ------------------------------------------------------------------ the bug, reproduced on the state machine
    @Test fun stuckSpeakingFlagDropsEveryWakeAsEcho_v157() {
        val m = WakeMachine()
        m.onSpeakStart("Haan sir, aaj mausam saaf hai, 28 degree", 1_000)      // a Gemini line starts…
        // …and is cut (mic tap / HUD closed) — v1.57 never called onSpeakEnd for a cut Gemini line
        val wake = m.onWakeTranscript(listOf("jarvis"), 20_000)
        assertTrue("v1.57 behaviour: his own 'Jarvis' is taken as JARVIS's echo", wake.single() is WakeMachine.Fx.Ignore)
        assertTrue((wake.single() as WakeMachine.Fx.Ignore).reason.contains("apni hi awaaz"))
        assertEquals(WakeMachine.S.SLEEP, m.state)
        // also a command after a manual arm is thrown away as echo while the flag is stuck
        m.onManual(21_000)
        assertTrue(m.onCommand("whatsapp kholo", 22_000).any { it is WakeMachine.Fx.Ignore && it.reason == "apni hi awaaz" })
    }

    @Test fun cutLineEndsTheEchoClock_wakeHeardAgain() {
        val m = WakeMachine()
        m.onSpeakStart("Haan sir, aaj mausam saaf hai, 28 degree", 1_000)
        m.onSpeakEnd(2_000)          // v1.57.1: Assistant.speechCut() on every cut
        val wake = m.onWakeTranscript(listOf("jarvis"), 20_000)
        assertEquals(WakeMachine.S.ARMED, m.state)
        assertTrue(wake.contains(WakeMachine.Fx.ShowHud)); assertTrue(wake.contains(WakeMachine.Fx.Listen(WakeMachine.ARM_MS)))
        assertEquals(listOf<WakeMachine.Fx>(WakeMachine.Fx.Run("whatsapp kholo", Persona.JARVIS)), m.onCommand("whatsapp kholo", 21_000))
    }

    @Test fun staleSpeakingFlagExpiresOnItsOwn_safetyNet() {
        val m = WakeMachine()
        m.onSpeakStart("Ek lambi line jo kabhi khatam report nahi hui", 1_000)
        assertEquals(-1L, m.echoMs(30_000))                                        // a real reply may still be playing
        assertTrue(m.onWakeTranscript(listOf("jarvis"), 30_000).single() is WakeMachine.Fx.Ignore)
        val t = 1_000 + WakeMachine.MAX_SPEAK_MS + 1
        assertTrue(m.echoMs(t) >= 0); assertFalse(m.speaking)
        m.onWakeTranscript(listOf("jarvis"), t)
        assertEquals(WakeMachine.S.ARMED, m.state)
        assertTrue(WakeMachine.MAX_SPEAK_MS >= 90_000L)   // longer than any spoken reply + the Gemini watchdog
    }

    @Test fun realEchoStillDropped() {
        val m = WakeMachine()
        m.onSpeakStart("Ji sir, boliye kya karna hai", 10_000); m.onSpeakEnd(12_000)
        m.onWakeTranscript(listOf("jarvis"), 12_500)
        assertTrue(m.onCommand("ji sir boliye kya karna hai", 13_000).any { it is WakeMachine.Fx.Ignore && it.reason == "apni hi awaaz" })
        // and while it is genuinely speaking, the passive loop ignores its own "jarvis"
        val m2 = WakeMachine(); m2.onSpeakStart("Main JARVIS hoon", 50_000)
        assertTrue(m2.onWakeTranscript(listOf("jarvis"), 51_000).single() is WakeMachine.Fx.Ignore)
    }

    // ------------------------------------------------------------------ why the Assistant must do the bookkeeping itself
    private class Rec : GeminiVoiceEngine.Out {
        val ev = ArrayList<String>()
        override fun start(id: String) { ev.add("start") }
        override fun done(id: String) { ev.add("done") }
        override fun fallback(id: String, why: C.Fail) { ev.add("fallback") }
    }
    private class Env : GeminiVoiceEngine.Env {
        var b = C.QuotaBook()
        override fun on() = true
        override fun key() = "AIzaTESTKEY12345678901234"
        override fun online() = true
        override fun book() = b
        override fun saveBook(b: C.QuotaBook) { this.b = b }
        override fun countLine() {}
    }
    private class NoCache : GeminiVoiceEngine.Cache {
        override fun play(key: String, onStart: () -> Unit, stopped: () -> Boolean) = false
        override fun put(key: String, pcm: ByteArray) {}
    }

    @Test fun cutGeminiLineReportsNoDone_soAssistantEndsItItself() {
        var cut = false
        val audio = "{\"serverContent\":{\"modelTurn\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/pcm;rate=24000\",\"data\":\"" + Base64.getEncoder().encodeToString(ByteArray(4800)) + "\"}}]}}}"
        val ws = object : GeminiVoiceEngine.Transport {
            override fun open(url: String, setupJson: String, sink: (GeminiVoiceEngine.Event) -> Unit): GeminiVoiceEngine.Conn {
                sink(GeminiVoiceEngine.Event.Frame("{\"setupComplete\":{}}"))
                return object : GeminiVoiceEngine.Conn {
                    override fun send(text: String): Boolean { sink(GeminiVoiceEngine.Event.Frame(audio)); sink(GeminiVoiceEngine.Event.Frame(audio)); return true }
                    override fun close() {}
                }
            }
        }
        val player = object : GeminiVoiceEngine.Player {
            var n = 0
            override fun write(pcm: ByteArray): Boolean { n++; if (n == 1) cut = true; return true }   // he taps the mic mid-line
            override fun drain() {}
            override fun release() {}
        }
        val out = Rec()
        val r = GeminiVoiceEngine(ws, { player }, NoCache(), Env(), firstAudioMs = 500L, stallMs = 300L)
            .run(GeminiVoiceEngine.Job("u7", "Haan sir, aaj mausam saaf hai", C.voiceFor(Persona.JARVIS)!!, out)) { cut }
        assertEquals(GeminiVoiceEngine.Result.STOPPED, r)
        assertEquals(listOf("start"), out.ev)   // no done / no fallback for a cut line — unlike the phone voice's onStop
    }

    // ------------------------------------------------------------------ the wiring in Assistant (every cut + the wake loop heal)
    private val src: String by lazy {
        val f = listOf("src/main/java/com/nishant/jarvis/Assistant.kt", "app/src/main/java/com/nishant/jarvis/Assistant.kt").map { File(it) }.first { it.exists() }
        f.readText()
    }
    private fun body(fn: String): String { val i = src.indexOf(fn); assertTrue(fn, i >= 0); return src.substring(i, minOf(src.length, i + 3600)) }   // v1.57.2: listenNow grew by the mic gate

    @Test fun everyCutEndsTheEchoClock() {
        val cut = body("private fun speechCut(")
        assertTrue(cut.contains("wakeMachine.onSpeakEnd(now)")); assertTrue(cut.contains("abandonFocus()")); assertTrue(cut.contains("if (utteranceDone.isNotEmpty()) return"))
        // stopSpeaking (HUD swipe / mic tap while speaking / "ruko"), a new listen, the overlay text box
        assertTrue(body("fun stopSpeaking()").substringBefore("// ====").contains("speechCut(\"stopSpeaking\")"))
        val listen = body("fun listenNow(").substringBefore("private val pendingCommandStart")
        assertTrue(listen.indexOf("speechCut(\"naya listen\")") in listen.indexOf("utteranceDone.clear()")..listen.indexOf("pendingCommandStart"))
        assertTrue(body("fun overlayTyped(").contains("speechCut(\"overlay box\")"))
        // a Gemini line that ends after it was cleared still heals the guard
        assertTrue(body("private val geminiListener").contains("else speechCut(\"Gemini line purani\")"))
        // the wake loop never starts with a stale "speaking" flag
        val wake = body("private fun startWakeNow()").substringBefore("fun listenNow(")
        assertTrue(wake.contains("if (wakeMachine.speaking && utteranceDone.isEmpty()) speechCut(\"wake loop\")"))
        assertTrue(wake.indexOf("speechCut(\"wake loop\")") < wake.indexOf("startRecognizer(Mode.WAKE)"))
        // the partial-wake + logging paths read the same self-healing clock
        assertFalse(src.contains("if (wakeMachine.speaking) -1L"))
        assertTrue(src.contains("wakeMachine.echoMs("))
    }

    @Test fun finishedGeminiLineStillRestartsTheMic() {
        // the normal end (done) still runs finishUtterance → onSpeakEnd + overlay follow-up listen, as in v1.50–v1.56
        val g = body("private val geminiListener")
        assertTrue(g.contains("if (utteranceDone.containsKey(id)) finishUtterance(id)"))
        val fin = body("private fun finishUtterance(")
        assertTrue(fin.contains("wakeMachine.onSpeakEnd(System.currentTimeMillis())"))
        assertTrue(fin.contains("sessionFx(OverlaySession.m.speakDone(System.currentTimeMillis()))"))
        // fallback → old voice; watchdog → finishUtterance (never stuck)
        assertTrue(src.contains("geminiActive.remove(id); GeminiVoice.stop(); finishUtterance(id)"))
        val m = OverlaySession.Machine(); m.open(); m.heard("mausam batao", 0); m.speakStart()
        assertEquals(listOf<OverlaySession.Fx>(OverlaySession.Fx.Listen(OverlaySession.FOLLOW_LISTEN_DELAY_MS)), m.speakDone(1_000))
    }

    @Test fun version() {
        assertTrue(AppVersion.NAME >= "1.57.1"); assertTrue(AppVersion.CODE >= 64)   // v1.57.2 hotfix keeps this green
        val g = listOf("build.gradle", "app/build.gradle").map { File(it) }.first { it.exists() && it.readText().contains("versionCode") }.readText()
        assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
    }
}
