package com.nishant.jarvis

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * v1.36 his bug (Oct 30, 4:55 PM): "Mai jab bhi jarvis bolta hu torch on ho jati hai".
 * 1. Reproduces the cause on the v1.35 clap detector (copied verbatim below as [LegacyClapV135]): a "Jarvis"-like envelope, and "Jarvis" + the wake chime,
 *    count as a double clap → clap action (default torch). 2. Proves the v1.36 detector rejects them (and hundreds of variants) while real claps still work.
 * 3. Proves no voice path turns "Jarvis" / "hey jarvis" / "जार्विस" into an action, torch needs explicit words / taps, chips need a deliberate tap.
 */
class V136TorchTest {
    @After fun tearDown() { ActionTrigger.clock = { System.currentTimeMillis() }; ActionTrigger.reset(); ActionLog.resetForTest() }

    /** v1.35 ClapDetector, unchanged (for the reproduction). */
    class LegacyClapV135(var sensitivity: Float = 1f) {
        private var floor = 600f; private var prev = 0
        private var onsetAt = -1L; private var onsetPeak = 0; private var loudFrames = 0
        private var lastClap = -10_000L; private var refractoryUntil = 0L
        private fun threshold() = max(9000f / sensitivity.coerceIn(0.4f, 2.5f), floor * 5f)
        fun feed(peak: Int, tMs: Long): Boolean {
            var fired = false
            if (onsetAt >= 0) {
                if (peak > onsetPeak * 0.45f) loudFrames++
                if (peak > onsetPeak) onsetPeak = peak
                val age = tMs - onsetAt
                if (loudFrames > 5) { onsetAt = -1 }
                else if (age >= 80 && peak < onsetPeak * 0.35f) {
                    val t = onsetAt; onsetAt = -1
                    if (t >= refractoryUntil) { val gap = t - lastClap; if (gap in 120..750) { fired = true; refractoryUntil = t + 1500; lastClap = -10_000L } else lastClap = t }
                } else if (age > 220) onsetAt = -1
            } else if (peak > threshold() && peak > prev * 2.2f + 300) { onsetAt = tMs; onsetPeak = peak; loudFrames = 0 }
            if (onsetAt < 0) floor += ((min(peak, 8000)) - floor) * 0.02f
            prev = peak
            return fired
        }
    }

    private fun quiet(n: Int) = List(n) { 300 + (it * 37 % 200) }
    private fun firesNew(frames: List<Int>, sens: Float = 1f): Int { val d = ClapDetector(sens); var n = 0; frames.forEachIndexed { i, a -> if (d.feed(a, i * 20L)) n++ }; return n }
    private fun firesOld(frames: List<Int>, sens: Float = 1f): Int { val d = LegacyClapV135(sens); var n = 0; frames.forEachIndexed { i, a -> if (d.feed(a, i * 20L)) n++ }; return n }

    // 20 ms peak frames of a spoken "Jarvis" (J pop, "aa", r-v dip, short "i", "s" hiss) — synthesized on the box from a plosive + vowel + fricative model
    private val JARVIS = listOf(0, 0, 25415, 4275, 3962, 9136, 11681, 14506, 13731, 10321, 12960, 6692, 5411, 4831, 5013, 1339, 1508, 4104, 10505, 10036, 10149, 4751, 2832, 4558, 4188, 3976, 4284, 3950, 3680, 2737, 0, 0)
    // "Jarvis" followed (after the recognizer's pause) by JARVIS's own two-note wake chime picked up by the mic
    private val JARVIS_THEN_CHIME = listOf(0, 0, 22992, 8639, 8467, 16174, 20213, 18868, 20151, 20195, 22020, 15331, 8796, 8825, 9065, 6114, 5309, 7043, 20387, 16214, 17700, 10588, 3853, 4394, 2965, 3870, 3479, 3387, 2801) +
        List(21) { 0 } + listOf(16471, 12714, 6161, 3129, 8234, 17887, 12220, 8290, 5277, 3453, 2280, 1444, 980, 0, 0)

    @Test fun reproducesV135BugOnOldDetector() {
        assertEquals("v1.35: \"Jarvis\" alone counted as a double clap", 1, firesOld(quiet(30) + JARVIS + quiet(30)))
        assertEquals("v1.35: \"Jarvis\" + wake chime counted as a double clap", 1, firesOld(quiet(30) + JARVIS_THEN_CHIME + quiet(30)))
    }

    @Test fun v136DetectorRejectsTheSameFrames() {
        for (s in listOf(0.5f, 1f, 1.5f, 2f, 2.5f)) {
            assertEquals(0, firesNew(quiet(30) + JARVIS + quiet(30), s))
            assertEquals(0, firesNew(quiet(30) + JARVIS_THEN_CHIME + quiet(30), s))
            assertEquals(0, firesNew(quiet(30) + JARVIS + quiet(5) + JARVIS + quiet(30), s))   // "Jarvis… Jarvis"
        }
    }

    // ---- synthetic audio: "Jarvis" / "hey Jarvis" / "जार्विस" as samples (16 kHz) → 20 ms peak frames, exactly what ClapListener feeds
    private class Rng(var s: Long) { fun next(): Double { s = (s * 6364136223846793005L + 1442695040888963407L); return ((s ushr 11) and ((1L shl 53) - 1)).toDouble() / (1L shl 53) }
        fun u(a: Double, b: Double) = a + (b - a) * next(); fun g(): Double { var x = 0.0; repeat(6) { x += next() }; return (x - 3.0) / 0.707 } }
    private fun synth(r: Rng, hey: Boolean, pop: Double, amp: Double, vDip: Double, iMs: Int, sLevel: Double): DoubleArray {
        val out = ArrayList<Double>(); val sr = 16000
        fun seg(ms: Int, kind: String, a: Double) { val n = sr * ms / 1000; val f0 = r.u(110.0, 170.0)
            for (k in 0 until n) { val t = k.toDouble() / sr
                val x = when (kind) {
                    "burst" -> (if (r.next() > 0.5) 1.0 else -1.0) * exp(-t / 0.006)
                    "vowel" -> { var v = 0.0; for (h in 1..10) v += sin(2 * Math.PI * f0 * h * t) / h; v / 1.6 * min(1.0, min(k / (n * 0.2), (n - k) / (n * 0.2) + 0.4)) }
                    "fric" -> (r.g() * 0.33).coerceIn(-1.0, 1.0)
                    "vf" -> 0.7 * sin(2 * Math.PI * f0 * t) + r.g() * 0.1
                    else -> 0.0 }
                out.add(x * a * (1 + 0.12 * r.g())) } }
        seg(300, "sil", 0.0)
        if (hey) { seg(60, "fric", amp * 0.3); seg(180, "vowel", amp * 0.9); seg(60, "sil", 0.0) }
        seg(15, "burst", pop); seg(35, "fric", amp * 0.4); seg(r.u(120.0, 220.0).toInt(), "vowel", amp); seg(50, "vf", amp * 0.5); seg(50, "vf", amp * vDip)
        seg(iMs, "vowel", amp * 0.85); seg(150, "fric", amp * sLevel); seg(400, "sil", 0.0)
        return out.toDoubleArray()
    }
    private fun chime(gain: Double): DoubleArray {   // the same two notes as HudSound.CHIME (987.8 Hz 90 ms + 1480 Hz 150 ms), resampled to 16 kHz
        val sr = 16000; val out = ArrayList<Double>()
        for ((hz, ms) in listOf(987.8 to 90, 1479.98 to 150)) { val n = ms * sr / 1000
            for (k in 0 until n) { val env = min(1.0, k / (sr * 0.006)) * exp(-3.2 * k / n); out.add((sin(2 * Math.PI * hz * k / sr) * 0.7 + sin(4 * Math.PI * hz * k / sr) * 0.2) * env * 0.35 * gain) } }
        return out.toDoubleArray()
    }
    private fun frames(x: DoubleArray): List<Int> = (0 until x.size / 320).map { f -> var p = 0; for (i in f * 320 until f * 320 + 320) { val v = abs((x[i] * 32767).coerceIn(-32767.0, 32767.0)).toInt(); if (v > p) p = v }; p }

    @Test fun hundredsOfJarvisVariantsNeverDoubleClap() {
        var oldFires = 0; var total = 0
        for (seed in 1..240) {
            val r = Rng(seed * 7919L)
            val hey = seed % 3 == 0
            val x = synth(r, hey, r.u(0.3, 1.0), r.u(0.2, 0.75), r.u(0.03, 0.4), r.u(50.0, 140.0).toInt(), r.u(0.08, 0.5))
            val withChime = x + DoubleArray((r.u(0.1, 0.9) * 16000).toInt()) + chime(r.u(1.0, 2.8)) + DoubleArray(8000)
            for (fr in listOf(frames(x), frames(withChime))) {
                total++
                if (firesOld(fr) > 0) oldFires++
                for (s in listOf(1f, 2f, 2.5f)) assertEquals("seed $seed hey=$hey sens $s", 0, firesNew(fr, s))
            }
        }
        assertTrue("the old detector misfired on some of these ($oldFires/$total) — that is the bug", oldFires > 0)
    }

    @Test fun realClapsStillWork() {
        val claps = listOf(listOf(22000, 9000, 3000, 900, 500, 400), listOf(15000, 14000, 2500, 600, 450, 400), listOf(30000, 12000, 4000, 1200, 500, 400),
            listOf(12000, 5200, 1500, 600, 400, 350), listOf(9800, 13500, 3000, 900, 400, 380))
        for (a in claps) for (b in claps) for (gap in listOf(5, 9, 15, 25)) {
            assertEquals("$a + $gap + $b", 1, firesNew(quiet(40) + a + quiet(gap) + b + quiet(40)))
        }
        // a real clap model with random frame alignment: most pairs fire
        var ok = 0; var n = 0
        for (seed in 1..120) { val r = Rng(seed * 104729L); val tau = r.u(0.004, 0.014)
            fun clap(a: Double) = DoubleArray(2400) { k -> (r.g() * 0.33).coerceIn(-1.0, 1.0) * exp(-(k / 16000.0) / tau) * a }
            val x = DoubleArray(8000 + (r.next() * 320).toInt()) + clap(r.u(0.5, 1.0)) + DoubleArray((r.u(0.15, 0.45) * 16000).toInt()) + clap(r.u(0.5, 1.0)) + DoubleArray(16000)
            n++; if (firesNew(frames(x)) == 1) ok++ }
        assertTrue("real claps $ok/$n", ok >= n * 0.85)
    }

    @Test fun clapThenTalkingDoesNotFire() {
        // two claps then speech right after (inside the 250 ms confirm) = not a deliberate double clap
        val speech = List(20) { 9000 + (it * 911 % 5000) }
        assertEquals(0, firesNew(quiet(40) + listOf(22000, 9000, 3000, 900) + quiet(8) + listOf(22000, 9000, 3000, 900) + quiet(2) + speech + quiet(30)))
    }

    @Test fun holdAndSpeechSilenceTheDetector() {
        val d = ClapDetector(); var n = 0; var t = 0L
        fun feed(fr: List<Int>) { fr.forEach { if (d.feed(it, t)) n++; t += 20 } }
        feed(quiet(30)); d.noteSpeech(t)       // the wake recognizer just heard words
        feed(listOf(22000, 9000, 3000, 900) + quiet(9) + listOf(22000, 9000, 3000, 900) + quiet(20))
        assertEquals("claps inside 1.5 s of speech are ignored", 0, n)
        feed(quiet(80)); feed(listOf(22000, 9000, 3000, 900) + quiet(9) + listOf(22000, 9000, 3000, 900) + quiet(30))
        assertEquals("later, a real double clap works", 1, n)
        d.hold(t + 2000); feed(listOf(22000, 9000, 3000, 900) + quiet(9) + listOf(22000, 9000, 3000, 900) + quiet(30))
        assertEquals("own chime/TTS hold", 1, n)
    }

    @Test fun clapGate() {
        assertTrue(ClapGate.mayListen(JState.IDLE, true, 10_000, 10_000))
        assertTrue(ClapGate.mayListen(JState.WAKE, true, 10_000, 10_000))
        assertFalse("wake recognizer heard speech 0.4 s ago", ClapGate.mayListen(JState.WAKE, true, 400, 10_000))
        assertFalse("1.49 s", ClapGate.mayListen(JState.IDLE, true, 1499, 10_000))
        assertFalse("own chime", ClapGate.mayListen(JState.IDLE, true, 10_000, 200))
        assertFalse("own chime still playing (future stamp)", ClapGate.mayListen(JState.IDLE, true, 10_000, -300))
        assertFalse("armed after Jarvis", ClapGate.mayListen(JState.IDLE, false, 10_000, 10_000))
        for (s in listOf(JState.LISTENING, JState.SPEAKING, JState.THINKING)) assertFalse(ClapGate.mayListen(s, true, 10_000, 10_000))
        assertTrue(ClapGate.mayListen(JState.IDLE, true, 1500, 1500))
    }

    // ---- voice: "Jarvis" alone is never an action
    private val NAME_ONLY = listOf("jarvis", "Jarvis", "JARVIS", "hey jarvis", "Hey Jarvis!", "ok jarvis", "jarvis jarvis", "jarvis please", "arre jarvis", "jarvis ji", "hello jarvis", "jarvis?", "जार्विस", "है जार्विस", "jarvish", "jervis")

    @Test fun nameAloneNeverActs() {
        for (p in NAME_ONLY) {
            val r = WakeStrict.check(listOf(p), WakeStrict.Settings())
            if (r is WakeStrict.Result.Wake) {
                assertTrue("$p must be bare", r.bare)
                assertFalse("$p rest '${r.rest}' must not act", ActionGuard.voiceMayAct(r.rest))
            }
            val m = WakeMachine()
            val fx = m.onWakeTranscript(listOf(p), 1_000)
            assertTrue("$p → $fx", fx.none { it is WakeMachine.Fx.Run })
            // he says the name again inside the 6 s window → nothing runs
            if (m.state == WakeMachine.S.ARMED) assertTrue("$p again", m.onCommand(p, 2_000).none { it is WakeMachine.Fx.Run })
            assertFalse("$p is not a torch command", CommandParser.parse(WakeWord.clean(p)) is Cmd.Torch)
            assertFalse("$p has no torch words", ActionGuard.hasTorchWords(p))
        }
        val bare = WakeMachine().onWakeTranscript(listOf("jarvis"), 0)
        assertTrue(bare.contains(WakeMachine.Fx.Chime)); assertTrue(bare.any { it is WakeMachine.Fx.Listen })
    }

    @Test fun nameAndTorchStillRuns() {
        for (p in listOf("jarvis torch on", "hey jarvis torch on karo", "jarvis flashlight band karo", "jarvis torch jalao")) {
            val fx = WakeMachine().onWakeTranscript(listOf(p), 0)
            val run = fx.filterIsInstance<WakeMachine.Fx.Run>().firstOrNull(); assertNotNull(p, run)
            assertTrue(p, CommandParser.parse(run!!.text) is Cmd.Torch)
            assertTrue(p, ActionGuard.torch(ActionTrigger.Trigger(ActionSource.VOICE, run.text, 0), (CommandParser.parse(run.text) as Cmd.Torch).on, run.text).allowed)
        }
    }

    @Test fun torchGuard() {
        fun t(src: ActionSource, text: String, on: Boolean? = true, raw: String = "torch") = ActionGuard.torch(ActionTrigger.Trigger(src, text, 0), on, raw).allowed
        assertTrue(t(ActionSource.VOICE, "torch on karo")); assertTrue(t(ActionSource.VOICE, "flash jalao")); assertTrue(t(ActionSource.VOICE, "टॉर्च ऑन करो")); assertTrue(t(ActionSource.VOICE, "light on karo"))
        assertFalse("voice without torch words (e.g. an AI tool call)", t(ActionSource.VOICE, "andhera hai yaar"))
        assertFalse(t(ActionSource.VOICE, "jarvis")); assertFalse(t(ActionSource.VOICE, "")); assertFalse(t(ActionSource.VOICE, "lights wala gaana chala"))
        assertFalse(t(ActionSource.TYPED, "kuch bhi"))
        assertTrue(t(ActionSource.CHIP, "torch on")); assertTrue(t(ActionSource.BUTTON, "🔦 Torch")); assertTrue(t(ActionSource.CLAP, "👏")); assertTrue(t(ActionSource.SHAKE, "📳"))
        assertTrue(t(ActionSource.REMOTE, "")); assertTrue(t(ActionSource.TELEGRAM, "torch on"))
        assertTrue("turning OFF is always fine", t(ActionSource.VOICE, "good night", on = false))
        assertFalse(t(ActionSource.UNKNOWN, "", raw = "kuch")); assertTrue(t(ActionSource.UNKNOWN, "", raw = "torch on"))
        assertFalse(ActionGuard.hasTorchWords("flashback dekhte hain")); assertFalse(ActionGuard.hasTorchWords("highlight karo")); assertFalse(ActionGuard.hasTorchWords("torchwood"))
    }

    @Test fun triggerExpires() {
        var now = 1_000_000L; ActionTrigger.clock = { now }
        ActionTrigger.begin(ActionSource.VOICE, "torch on")
        assertEquals(ActionSource.VOICE, ActionTrigger.now().source)
        now += ActionTrigger.VALID_MS + 1
        assertEquals(ActionSource.UNKNOWN, ActionTrigger.now().source)
    }

    @Test fun chipsNeedADeliberateTap() {
        assertFalse(HudCore.chipTapOk(downAt = 1_100, shownAt = 1_000))
        assertFalse(HudCore.chipTapOk(downAt = 900, shownAt = 1_000))     // finger was already down when the overlay popped up
        assertTrue(HudCore.chipTapOk(downAt = 1_700, shownAt = 1_000))
        for (h in listOf(8, 14, 19, 23)) {
            val c = HudCore.chips(HudCore.ChipCtx(h, Persona.JARVIS))
            assertFalse("torch is not the first chip any more ($h)", c.first().command.startsWith("torch"))
            assertTrue(c.any { it.command.startsWith("torch") })
        }
    }

    @Test fun lastActionLog() {
        val mem = object : ActionLog.Store { var s = ""; override fun load() = s; override fun save(s: String) { this.s = s } }
        ActionLog.store = mem
        ActionLog.add(ActionLog.Entry(1_700_000_000_000, ActionSource.CLAP, "🔦 Torch on/off", "👏 Double clap"))
        ActionLog.add(ActionLog.Entry(1_700_000_005_000, ActionSource.VOICE, "🔦 Torch ON", "andhera\thai", allowed = false, why = "no torch word"))
        assertEquals(2, ActionLog.entries().size)
        assertTrue(ActionLog.line(ActionLog.entries()[0]).contains("👏 do baar taali"))
        assertTrue(ActionLog.line(ActionLog.last()!!).startsWith("🚫 ROKA"))
        val back = ActionLog.decode(mem.s)
        assertEquals(listOf(ActionSource.CLAP, ActionSource.VOICE), back.map { it.source }); assertFalse(back[1].allowed); assertEquals("andhera hai", back[1].heard)
        ActionLog.resetForTest(); ActionLog.store = mem
        assertEquals("persisted across restarts", 2, ActionLog.entries().size)
        repeat(30) { ActionLog.add(ActionLog.Entry(it.toLong(), ActionSource.CHIP, "x$it", "")) }
        assertEquals(15, ActionLog.entries().size)
        assertEquals("🔦 Torch ON", ActionLog.describe(Cmd.Torch(true))); assertEquals("🔦 Torch on/off", ActionLog.describe(Cmd.Torch(null)))
    }
}
