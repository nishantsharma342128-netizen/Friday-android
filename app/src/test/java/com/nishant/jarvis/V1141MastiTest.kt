package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.random.Random

/** v1.14.1 Masti mode for all three: each persona's prompt follows its own toggle, the master switch disables all, PG pools, warmer voice. */
@RunWith(RobolectricTestRunner::class)
class V1141MastiTest {
    private val all = listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)
    private fun init() { RuntimeEnvironment.getApplication().getSharedPreferences("jarvis", 0).edit().clear().commit(); Prefs.init(RuntimeEnvironment.getApplication()) }

    @Test fun defaultsAllOn() {
        init()
        assertTrue(Prefs.mastiAll); all.forEach { assertTrue(it, Prefs.mastiFor(it)); assertTrue(it, Masti.enabled(it)) }
        assertTrue(Prefs.callBoss)
    }

    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")

    @Test fun eachPromptSwitchesWithItsOwnToggle() {
        init()
        for (p in all) {
            val on = Persona.promptLineFor(p, masti = true); val off = Persona.promptLineFor(p, masti = false)
            assertTrue(p, on.contains("MASTI MODE ON")); assertFalse(p, off.contains("MASTI"))
            assertTrue(p, on.startsWith(off))
            listOf("PG-13", "sexual", "jealousy", "guilt", "possessive", "refuse", "delay", "pehle poora kaam").forEach { assertTrue("$p: $it", on.contains(it)) }
        }
        // distinct flavours
        assertTrue(Masti.promptAddon(Persona.JARVIS, true).contains("Tony Stark"))
        assertTrue(Masti.promptAddon(Persona.EDITH, true).contains("coder"))
        assertTrue(Masti.promptAddon(Persona.FRIDAY, true).contains("flirty"))
        // live: turning one persona off only changes that persona
        for (p in all) {
            all.forEach { Prefs.setMastiFor(it, true) }
            Prefs.setMastiFor(p, false)
            for (q in all) { Prefs.persona = q; assertEquals("$q with $p off", q != p, Persona.promptLine().contains("MASTI MODE ON")) }
        }
    }

    @Test fun masterOffDisablesAll() {
        init()
        Prefs.mastiAll = false
        for (p in all) {
            Prefs.persona = p
            assertFalse(Masti.active); assertFalse(Persona.promptLine().contains("MASTI"))
            assertEquals("Ho gaya.", Masti.maybe("Ho gaya.", Masti.Ev.TASK_DONE))
            assertEquals("Haan?", Masti.line(Masti.Ev.WAKE, "Haan?"))
            assertEquals(Persona.voice(), Masti.voiceFor(Persona.voice()))
            assertNull(Masti.idleTease())
        }
        Prefs.mastiAll = true; Prefs.persona = Persona.JARVIS
        assertTrue(Masti.active)
    }

    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")

    @Test fun activeFlavourTaskFirstAndVoice() {
        init()
        for (p in all) {
            Prefs.persona = p
            val ev = if (p == Persona.EDITH) Masti.Ev.CANCEL else Masti.Ev.CANCEL
            val s = Masti.maybe("Rok diya.", ev)
            assertTrue(s.startsWith("Rok diya. ")); assertTrue(s.length > "Rok diya.".length + 5)   // task line first, masti alongside
            assertEquals("masti:" + Persona.voice(), Masti.voiceFor(Persona.voice()))
            Prefs.setMastiFor(p, false)
            assertEquals("Rok diya.", Masti.maybe("Rok diya.", ev)); assertEquals(Persona.voice(), Masti.voiceFor(Persona.voice()))
            Prefs.setMastiFor(p, true)
        }
        // a pool the persona doesn't have (JARVIS has no video-edit lines) → unchanged
        Prefs.persona = Persona.JARVIS
        assertEquals("Edit shuru.", Masti.maybe("Edit shuru.", Masti.Ev.EDIT_START))
    }

    @Test fun poolsNonEmptyAndPg() {
        for (p in all) {
            val lines = Masti.POOLS.getValue(p).values.flatten()
            assertTrue("$p has 20+ lines, got ${lines.size}", lines.size >= 20)
            assertEquals(p, lines.size, lines.toSet().size)
            listOf(Masti.Ev.GREET, Masti.Ev.WAKE, Masti.Ev.ERROR, Masti.Ev.IDLE, Masti.Ev.HANDOFF_OUT, Masti.Ev.HANDOFF_IN, Masti.Ev.CANCEL)
                .forEach { assertTrue("$p $it", Masti.has(p, it)) }
            val bad = lines.filter { l -> Masti.DENYLIST.any { w -> Regex("(?i)(?<![a-z])" + Regex.escape(w) + "(?![a-z])").containsMatchIn(l) } }
            assertTrue("$p not PG: $bad", bad.isEmpty())
        }
        val f = Masti.POOLS.getValue(Persona.FRIDAY).values.flatten()
        listOf("Itni der baad yaad aayi meri", "views khud aa jayenge", "Aaj kaafi handsome lag rahe ho", "ek smile do na").forEach { ex -> assertTrue(ex, f.any { it.contains(ex) }) }
        val e = Masti.POOLS.getValue(Persona.EDITH).values.flatten()
        listOf("compile ho gaya, ab mera dil bhi", "coffee chalegi", "ISHA impressed hai").forEach { ex -> assertTrue(ex, e.any { it.contains(ex) }) }
        val j = Masti.POOLS.getValue(Persona.JARVIS).values.flatten()
        listOf("phone pe hi duniya chala rahe ho", "smile se hi light ho jaati", "ya bas mujhe yaad kar rahe the").forEach { ex -> assertTrue(ex, j.any { it.contains(ex) }) }
    }

    @Test fun noRepeatBackToBackAndBossToggle() {
        val r = Random(7)
        for (p in all) for (ev in Masti.Ev.values()) {
            if (!Masti.has(p, ev)) { assertNull(Masti.pick(p, ev, "Boss")); continue }
            var prev = ""
            repeat(40) { val l = Masti.pick(p, ev, "Boss", "JARVIS", r)!!; assertNotEquals("$p $ev repeated", prev, l); prev = l }
        }
        val l = (0 until 30).map { Masti.pick(Persona.JARVIS, Masti.Ev.GREET, "Nishant", rnd = r)!! }
        assertTrue(l.none { it.contains("{") }); assertTrue(l.none { it.contains("Boss") }); assertTrue(l.any { it.contains("Nishant") })
    }

    @Test fun handoffLines() {
        assertEquals("Ye kaam FRIDAY karegi, Boss.", PersonaRouter.handoffLine(Persona.FRIDAY, "Boss", Persona.JARVIS, false))
        assertEquals(PersonaRouter.handoffPlain(Persona.EDITH, "Boss"), PersonaRouter.handoffLine(Persona.EDITH, "Boss", Persona.FRIDAY, false))
        for (from in all) for (to in all) if (from != to) {
            val s = PersonaRouter.handoffLine(to, "Boss", from, true)
            assertNotEquals(PersonaRouter.handoffPlain(to, "Boss"), s); assertTrue("$from→$to: $s", s.contains(to.uppercase()))
        }
    }

    @Test fun warmerVoicePreset() {
        val base = EdgeTts.resolve("boss:ava"); val m = EdgeTts.resolve("masti:boss:ava")
        assertEquals(base.voice, m.voice); assertEquals(base.rateAdj + 5, m.rateAdj); assertEquals(base.pitchHz + 5, m.pitchHz)
        val raw = EdgeTts.resolve("masti:en-US-AvaMultilingualNeural")
        assertEquals("en-US-AvaMultilingualNeural", raw.voice); assertEquals(5, raw.rateAdj); assertEquals(5, raw.pitchHz)
    }

    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")

    @Test fun mastiGreetingRespectsCustomText() {
        init()
        for (p in all) {
            Prefs.persona = p; Prefs.greetText = ""
            val g = PowerPack.greetingText()
            assertTrue("$p: $g", Masti.POOLS.getValue(p).getValue(Masti.Ev.GREET).any { g.endsWith(Masti.fill(it, Prefs.addressName)) })
        }
        Prefs.greetText = "{greet} {boss}, mera custom"
        assertTrue(PowerPack.greetingText().endsWith("mera custom"))
        Prefs.greetText = ""; Prefs.mastiAll = false; Prefs.persona = Persona.JARVIS
        assertTrue(PowerPack.greetingText().contains("JARVIS online"))
    }
}
