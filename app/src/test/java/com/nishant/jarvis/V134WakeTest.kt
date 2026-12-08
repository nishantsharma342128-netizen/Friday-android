package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.34 "sirf JARVIS bolne pe" — fixtures are recognizer TEXT outputs (Hinglish / Devanagari), not audio: the real mic needs his phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V134WakeTest {
    private val strict = WakeStrict.Settings(jarvisOnly = true)
    private fun wake(s: String, set: WakeStrict.Settings = strict) = WakeStrict.check(listOf(s), set) as? WakeStrict.Result.Wake

    private val SHOULD_WAKE_WITH_COMMAND = listOf(
        "Jarvis torch on karo" to "torch on karo",
        "hey jarvis music chalao" to "music chalao",
        "ok jarvis alarm laga do 6 baje" to "alarm laga do 6 baje",
        "jarvish volume badhao" to "volume badhao",
        "jervis whatsapp kholo" to "whatsapp kholo",
        "arre jarvis mausam batao" to "mausam batao",
        "jarvis jarvis torch on" to "torch on",
        "jarvis please wifi band karo" to "wifi band karo",
        "Jarvis, aaj ka plan batao" to "aaj ka plan batao",
        "jarwis screenshot lo" to "screenshot lo",
        "hello jarvis bhai brightness kam karo" to "brightness kam karo",
        "jaarvis youtube kholo" to "youtube kholo",
    )
    private val SHOULD_WAKE_BARE = listOf("jarvis", "hey jarvis", "Jarvis?", "jarvis ji", "है जार्विस", "जार्विस", "jarvi", "ok jarvis please")
    private val MUST_NOT_WAKE = listOf(
        "aaj mausam kaisa hai", "torch on karo", "maine jarvis app banaya hai", "mera jarvis kaam nahi kar raha", "yeh jarvis ka naya version hai",
        "jarvisapp download karo", "friday ko meeting hai", "service center kab khulega", "travis scott ka gaana chalao", "davis cup final",
        "hey AI torch on", "फ्राइड राइस बनाओ", "bhai video edit kar de", "harvest moon", "ok google", "Edith code likho", "hello hello",
        "javed bhai aa gaye", "jharkhand ki news", "is video mein jarvis bolta hai torch on", "मैंने जार्विस ऐप बनाया", "haan haan theek hai",
        "chalo bye", "subscribe karo channel ko", "jarvis-like assistant banana hai mujhe"
    )

    @Test fun commandInSameBreathRuns() {
        for ((heard, rest) in SHOULD_WAKE_WITH_COMMAND) {
            val w = wake(heard); assertNotNull("should wake: $heard", w)
            assertEquals(heard, rest, w!!.rest); assertFalse(heard, w.bare); assertEquals(Persona.JARVIS, w.persona)
        }
        val dev = wake("जार्विस टॉर्च ऑन करो"); assertNotNull(dev); assertFalse(dev!!.bare)
    }

    @Test fun nameAloneArmsOneCommand() { for (h in SHOULD_WAKE_BARE) { val w = wake(h); assertNotNull("bare wake: $h", w); assertTrue(h, w!!.bare) } }

    @Test fun everythingElseIsDiscardedSilently() {
        for (h in MUST_NOT_WAKE) {
            val r = WakeStrict.check(listOf(h), strict)
            if (h == "jarvis-like assistant banana hai mujhe") { /* "jarvis like …" starts with the name: a real wake by the rule (start of utterance) */ assertTrue(r is WakeStrict.Result.Wake); continue }
            assertTrue("must NOT wake: $h → $r", r is WakeStrict.Result.Discard)
        }
        // talking ABOUT jarvis is named in the log reason
        val mid = WakeStrict.check(listOf("maine jarvis app banaya hai"), strict) as WakeStrict.Result.Discard
        assertTrue(mid.nameSeen); assertTrue(mid.reason, mid.reason.contains("beech"))
        assertTrue(MUST_NOT_WAKE.size + SHOULD_WAKE_BARE.size + SHOULD_WAKE_WITH_COMMAND.size >= 30)
    }

    @Test fun wordBoundaryNotInsideOtherWords() {
        // v1.68: the name is Karen (isJarvis = "is the assistant's name")
        assertTrue(WakeStrict.isJarvis("karen")); assertTrue(WakeStrict.isJarvis("kareen")); assertTrue(WakeStrict.isJarvis("caren"))
        assertFalse(WakeStrict.isJarvis("karenapp")); assertFalse(WakeStrict.isJarvis("karan")); assertFalse(WakeStrict.isJarvis("kiran")); assertFalse(WakeStrict.isJarvis("karein"))
        assertFalse(WakeStrict.isJarvis("jarvis")); assertFalse(WakeStrict.isJarvis("service"))
    }

    @Test fun otherPersonasViaJarvisAndOptionalNames() {
        val f = wake("Jarvis, Friday ko bolo video edit kare"); assertEquals(Persona.FRIDAY, f!!.persona); assertEquals("video edit kare", f.rest)
        val e = wake("jarvis edith website banao"); assertEquals(Persona.EDITH, e!!.persona); assertEquals("website banao", e.rest)
        assertNull(wake("friday video edit karo"))   // default sirf-JARVIS
        val open = WakeStrict.Settings(jarvisOnly = false)
        assertEquals(Persona.FRIDAY, wake("friday video edit karo", open)!!.persona)
        assertNull(wake("is friday meeting hai", open))   // a weekday mid-sentence still never wakes
    }

    @Test fun ownVoiceEchoIgnored() {
        val said = "Torch on kar diya, Nishant sir. JARVIS hamesha haazir."
        assertTrue(WakeStrict.isEcho("jarvis hamesha haazir", said, 600))
        assertTrue(WakeStrict.check(listOf("jarvis hamesha haazir"), strict, said, 600) is WakeStrict.Result.Discard)
        assertTrue(WakeStrict.check(listOf("jarvis torch on"), strict, said, -1) is WakeStrict.Result.Discard)          // still speaking
        assertFalse(WakeStrict.isEcho("jarvis volume badhao", said, 600))                                               // a NEW command right after is his
        assertTrue(WakeStrict.check(listOf("jarvis volume badhao"), strict, said, 600) is WakeStrict.Result.Wake)
        assertTrue(WakeStrict.check(listOf("jarvis hamesha haazir"), strict, said, 6000) is WakeStrict.Result.Wake)     // long after = him
        assertTrue(WakeStrict.isEcho("jarvis", "Main JARVIS hoon", 900)); assertFalse(WakeStrict.isEcho("jarvis", "Main JARVIS hoon", 2500))
    }

    @Test fun laterAlternativeStillWakes() {
        val r = WakeStrict.check(listOf("charvis torch on", "jarvis torch on"), strict)
        assertTrue(r is WakeStrict.Result.Wake); assertEquals("torch on", (r as WakeStrict.Result.Wake).rest)
    }

    // ---------------------------------------------------------------- state machine
    private fun fx(l: List<WakeMachine.Fx>) = l.map { it::class.simpleName }
    private fun noSignal(l: List<WakeMachine.Fx>) = l.none { it is WakeMachine.Fx.Chime || it is WakeMachine.Fx.Haptic || it is WakeMachine.Fx.ShowHud || it is WakeMachine.Fx.Run }

    @Test fun sleepIgnoresTalkWithoutName() {
        val m = WakeMachine()
        for (h in MUST_NOT_WAKE.filter { !it.startsWith("jarvis-like") }) { val out = m.onWakeTranscript(listOf(h), 1000); assertTrue("$h → ${fx(out)}", noSignal(out)); assertEquals(WakeMachine.S.SLEEP, m.state) }
        assertEquals(0, m.transitions)
    }

    @Test fun bareNameChimesListensOnceThenSleeps() {
        val m = WakeMachine()
        val a = m.onWakeTranscript(listOf("jarvis"), 1000)
        assertEquals(WakeMachine.S.ARMED, m.state)
        assertTrue(a.contains(WakeMachine.Fx.Chime)); assertTrue(a.contains(WakeMachine.Fx.Haptic)); assertTrue(a.contains(WakeMachine.Fx.Listen(WakeMachine.ARM_MS)))
        assertEquals(listOf(WakeMachine.Fx.Listen(3000)), m.onTimeout(4000))                 // window not over yet
        assertEquals(listOf(WakeMachine.Fx.Sleep), m.onTimeout(7001)); assertEquals(WakeMachine.S.SLEEP, m.state)
        // armed → command → working → reply → sleep (no follow-up by default)
        m.onWakeTranscript(listOf("hey jarvis"), 10_000)
        val run = m.onCommand("torch on karo", 11_000); assertEquals(listOf<WakeMachine.Fx>(WakeMachine.Fx.Run("torch on karo", Persona.JARVIS)), run)
        assertEquals(WakeMachine.S.WORKING, m.state)
        m.onSpeakStart("Torch on kar diya"); m.onSpeakEnd(12_000)
        val done = m.onReplyDone(12_000); assertTrue(done.contains(WakeMachine.Fx.DoneTick)); assertTrue(done.contains(WakeMachine.Fx.Sleep)); assertEquals(WakeMachine.S.SLEEP, m.state)
    }

    @Test fun armedSilenceEchoAndRepeatedName() {
        val m = WakeMachine()
        m.onWakeTranscript(listOf("jarvis"), 0); val e = m.onCommand("", 2000); assertTrue(noSignal(e)); assertEquals(WakeMachine.S.SLEEP, m.state)
        m.onWakeTranscript(listOf("jarvis"), 10_000); val h = m.onCommand("hmm", 11_000); assertTrue(noSignal(h)); assertEquals(WakeMachine.S.SLEEP, m.state)
        m.onSpeakStart("Haan sir, boliye"); m.onSpeakEnd(20_000)
        m.onWakeTranscript(listOf("jarvis"), 25_000)
        m.onSpeakStart("Ji sir, boliye kya karna hai"); m.onSpeakEnd(25_500)
        val echo = m.onCommand("ji sir boliye kya karna hai", 26_000); assertTrue(noSignal(echo)); assertEquals(WakeMachine.S.SLEEP, m.state)
        m.onWakeTranscript(listOf("jarvis"), 40_000)
        assertEquals(listOf<WakeMachine.Fx>(WakeMachine.Fx.Run("torch on", Persona.JARVIS)), m.onCommand("jarvis torch on", 41_000))
    }

    @Test fun commandInSameUtteranceSkipsChime() {
        val m = WakeMachine()
        val out = m.onWakeTranscript(listOf("jarvis torch on"), 1000)
        assertFalse(out.contains(WakeMachine.Fx.Chime)); assertTrue(out.contains(WakeMachine.Fx.Run("torch on", Persona.JARVIS))); assertEquals(WakeMachine.S.WORKING, m.state)
        // while working, the passive loop's transcripts are ignored
        assertTrue(m.onWakeTranscript(listOf("jarvis music chalao"), 1500).single() is WakeMachine.Fx.Ignore)
    }

    @Test fun followUpModeOptional() {
        val m = WakeMachine(followUp = true)
        m.onWakeTranscript(listOf("jarvis torch on"), 0)
        val f = m.onReplyDone(3000); assertEquals(WakeMachine.S.FOLLOW_UP, m.state); assertTrue(f.contains(WakeMachine.Fx.Listen(WakeMachine.FOLLOW_MS))); assertFalse(f.contains(WakeMachine.Fx.Chime))
        assertTrue(m.onCommand("aur volume badhao", 4000).contains(WakeMachine.Fx.Run("aur volume badhao", Persona.JARVIS)))
        m.onReplyDone(6000); assertEquals(WakeMachine.S.FOLLOW_UP, m.state)
        assertEquals(listOf(WakeMachine.Fx.Sleep), m.onTimeout(11_500)); assertEquals(WakeMachine.S.SLEEP, m.state)
        // default OFF
        val d = WakeMachine(); d.onWakeTranscript(listOf("jarvis torch on"), 0); d.onReplyDone(100); assertEquals(WakeMachine.S.SLEEP, d.state)
    }

    @Test fun gesturesOnlyWhenEnabled() {
        val m = WakeMachine()
        assertTrue(m.onGesture(false, 0).single() is WakeMachine.Fx.Ignore); assertEquals(WakeMachine.S.SLEEP, m.state)
        assertTrue(m.onGesture(true, 0).contains(WakeMachine.Fx.Chime)); assertEquals(WakeMachine.S.ARMED, m.state)
        m.reset(); assertEquals(WakeMachine.S.SLEEP, m.state)
        assertTrue(m.onManual(0).contains(WakeMachine.Fx.ShowHud))
    }

    @Test fun replyDoneOutsideWorkingDoesNothing() { val m = WakeMachine(); assertTrue(m.onReplyDone(0).isEmpty()); assertTrue(m.onTimeout(0).isEmpty()); assertTrue(m.onCommand("torch on", 0).single() is WakeMachine.Fx.Ignore) }

    // ---------------------------------------------------------------- shake
    private val G = 9.80665f
    @Test fun shakeNeedsRealBackAndForth() {
        val d = ShakeDetector(thresholdG = 1.6f)
        var t = 0L
        repeat(50) { assertFalse(d.onSample(0f, 0.2f, G, t)); t += 20 }                            // at rest
        // one hard drop on the bed (single spike, then rest)
        assertFalse(d.onSample(0f, 0f, G + 30f, t)); t += 20
        repeat(40) { assertFalse(d.onSample(0f, 0f, G, t)); t += 20 }
        // walking / pocket: ±0.5 g alternating
        repeat(60) { i -> assertFalse(d.onSample(if (i % 2 == 0) 5f else -5f, 0f, G, t)); t += 60 }
        // a real shake: ±2.5 g alternating every 120 ms
        var fired = false
        repeat(8) { i -> if (d.onSample(if (i % 2 == 0) 25f else -25f, 0f, G, t)) fired = true; t += 120 }
        assertTrue(fired)
    }

    @Test fun shakeDefaultsOffAfterMigration() {
        Prefs.init(org.robolectric.RuntimeEnvironment.getApplication())
        val sp = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("jarvis", android.content.Context.MODE_PRIVATE)
        sp.edit().clear().putBoolean("shake", true).apply()          // an old install that had it ON
        Prefs.migrateV134()
        assertFalse(Prefs.shake); assertEquals("hud", Prefs.overlayStyle)
        Prefs.shake = true; Prefs.migrateV134(); assertTrue("migration runs once; his own ON later stays", Prefs.shake)
        sp.edit().clear().apply(); assertFalse("fresh install: OFF", Prefs.shake)
    }
}
