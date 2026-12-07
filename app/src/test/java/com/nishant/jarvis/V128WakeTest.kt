package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.28 Part 2: two-stage wake. Fixtures = recognizer outputs (what Google/Samsung speech returns) for real calls vs the false-trigger
 * cases behind his symptom ("bina bole jag jata hai"): TV/Hindi speech, fuzzy look-alikes, weak words, "hai AI", name mid-sentence.
 * (The recognizer itself can't run on the box — these are its text outputs, not audio.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V128WakeTest {
    private val set = WakeGate.Settings()
    private fun run(heard: String, media: Boolean = false, level: Float = 0.6f, conf: Float? = null, s: WakeGate.Settings = set, now: Long = 100_000L, lastAccept: Long = 0L): WakeGate.Decision? {
        val hit = WakeWord.detectOne(heard) ?: return null
        val sc = WakeGate.score(WakeGate.words(heard), hit, conf, media, level)
        val cmd = hit.rest.split(" ").any { it.length > 1 && it !in setOf("hey", "ok", "please", "hi", "ji", "haan") }
        return WakeGate.decide(sc, s, cmd, now, lastAccept, media)
    }

    @Test fun realCallsWake() {
        assertEquals(WakeGate.Verdict.ACCEPT, run("jarvis torch on karo")?.verdict)
        assertEquals(WakeGate.Verdict.ACCEPT, run("hey jarvis aaj ka mausam batao")?.verdict)
        assertEquals(WakeGate.Verdict.ACCEPT, run("जार्विस गाना चलाओ")?.verdict)
        assertEquals(WakeGate.Verdict.ACCEPT, run("friday meri video edit kar")?.verdict)
        // name alone → stage 2 (listen for the command), not an instant face
        assertEquals(WakeGate.Verdict.CONFIRM, run("jarvis")?.verdict)
        assertEquals(WakeGate.Verdict.CONFIRM, run("hey jarvis")?.verdict)
        assertTrue(WakeGate.confirmed("torch on karo")); assertFalse(WakeGate.confirmed("")); assertFalse(WakeGate.confirmed("hmm"))
    }

    @Test fun falseTriggersRejected() {
        // fuzzy look-alikes and weak words the old matcher accepted
        listOf("customer service", "service", "hey service", "travis scott ka gaana", "davis cup", "jervice centre").forEach { h ->
            val d = run(h); assertTrue("$h → $d", d == null || d.verdict == WakeGate.Verdict.REJECT)
        }
        // a truncated "jarvi" alone never shows the face directly — stage 2 must hear a command
        assertNotEquals(WakeGate.Verdict.ACCEPT, run("jarvi")?.verdict)
        // name in the middle of a long TV sentence
        val tv = run("aur phir usne kaha ki iron man ka jarvis bahut smart hai aur sab kuch karta hai")
        assertTrue("$tv", tv == null || tv.verdict == WakeGate.Verdict.REJECT)
        // Hindi "है" + "AI" no longer wakes
        assertNull(WakeWord.detectOne("hai ai se sab hoga"))
        // phone playing a video: stricter
        val m = run("jarvis", media = true, conf = 0.4f); assertEquals(WakeGate.Verdict.REJECT, m?.verdict)
        // faint / far sound
        assertNotEquals(WakeGate.Verdict.ACCEPT, run("jarvis", level = 0.05f, conf = 0.45f)?.verdict)
        assertEquals(WakeGate.Verdict.REJECT, run("jarvis", level = 0.05f, conf = 0.3f, media = true)?.verdict)
    }

    @Test fun sensitivityAndCooldown() {
        assertEquals(0.80, WakeGate.threshold(3), 1e-9); assertEquals(0.45, WakeGate.threshold(10), 1e-9)
        val fuzzy = "jarvees bata"
        val strict = run(fuzzy); val easy = run(fuzzy, s = set.copy(sensitivity = 10))
        assertTrue("$strict / $easy", strict?.verdict != WakeGate.Verdict.ACCEPT || easy?.verdict == WakeGate.Verdict.ACCEPT)
        assertEquals(WakeGate.Verdict.COOLDOWN, run("jarvis torch on", now = 101_000L, lastAccept = 100_000L)?.verdict)
        assertEquals(WakeGate.Verdict.ACCEPT, run("jarvis torch on", now = 104_500L, lastAccept = 100_000L)?.verdict)
        // confirm OFF + a very clear name → direct
        assertEquals(WakeGate.Verdict.ACCEPT, run("jarvis", s = set.copy(confirm = false), conf = 0.95f)?.verdict)
    }

    @Test fun screenAndPartialPolicy() {
        assertFalse("dark screen stays dark by default", WakeGate.showFace(screenOn = false, wakeScreenOn = false))
        assertTrue(WakeGate.showFace(true, false)); assertTrue(WakeGate.showFace(false, true))
        assertFalse("partials no longer wake", WakeGate.partialMayWake(false, 1.0, 3))
        assertTrue(WakeGate.partialMayWake(true, 1.0, 3))
    }

    @Test fun logRoundTripAndLines() {
        var l = emptyList<WakeGate.Event>()
        repeat(45) { i -> l = WakeGate.add(l, WakeGate.Event(1000L * i, "jarvis $i", Persona.JARVIS, 0.9, if (i % 2 == 0) WakeGate.Verdict.ACCEPT else WakeGate.Verdict.REJECT, "r$i", 0.5f, false, i % 3 != 0)) }
        assertEquals(WakeGate.MAX_EVENTS, l.size)
        val back = WakeGate.decode(WakeGate.encode(l)); assertEquals(l, back)
        assertTrue(WakeGate.line(l.last()).contains("score 0.90"))
        assertTrue(WakeGate.summary(l, 45_000L).contains("faltu awaaz roki"))
    }

    @Test fun captionSizeRuleWired() {
        assertEquals(61.2f, CaptionFit.fontPx(720), 0.5f); assertEquals(91.8f, CaptionFit.fontPx(1080), 0.5f)
        assertEquals(listOf("naya AI", "tool Tab"), CaptionFit.split2("naya AI tool Tab"))
        assertTrue(CaptionFit.ctxPx(720) >= 45f)
    }
}
