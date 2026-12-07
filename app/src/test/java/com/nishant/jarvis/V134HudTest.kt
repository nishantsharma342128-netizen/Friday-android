package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V134HudTest {
    @Test fun modesPerState() {
        assertEquals(HudCore.Mode.SLEEP, HudCore.mode(JState.WAKE, 0, 0, 1000))          // the passive loop is "asleep" on screen
        assertEquals(HudCore.Mode.SLEEP, HudCore.mode(JState.IDLE, 0, 0, 1000))
        assertEquals(HudCore.Mode.WAKE, HudCore.mode(JState.LISTENING, 1500, 0, 1000))
        assertEquals(HudCore.Mode.LISTENING, HudCore.mode(JState.LISTENING, 900, 0, 1000))
        assertEquals(HudCore.Mode.THINKING, HudCore.mode(JState.THINKING, 0, 0, 1000))
        assertEquals(HudCore.Mode.SPEAKING, HudCore.mode(JState.SPEAKING, 0, 5000, 1000))
        assertEquals(HudCore.Mode.DONE, HudCore.mode(JState.IDLE, 0, 1500, 1000))
        assertFalse(HudCore.usesMic(HudCore.Mode.SLEEP)); assertTrue(HudCore.usesMic(HudCore.Mode.LISTENING)); assertFalse(HudCore.usesMic(HudCore.Mode.SPEAKING))
    }

    @Test fun personaTintsAndPalette() {
        assertEquals(0xFFFA963D.toInt(), HudCore.tint(Persona.FRIDAY).glow)
        assertEquals(0xFF04717F.toInt(), HudCore.tint(Persona.JARVIS).deep)
        assertEquals("E.D.I.T.H", HudCore.tint(Persona.EDITH).label)
        assertNotEquals(HudCore.tint(Persona.JARVIS).glow, HudCore.tint(Persona.EDITH).glow)
    }

    @Test fun greetingByTime() {
        assertEquals("Good morning, Nishant sir", HudCore.greeting(8, "Nishant"))
        assertEquals("Good afternoon, Nishant sir", HudCore.greeting(14, "nishant kumar"))
        assertEquals("Good evening, Nishant sir", HudCore.greeting(19, "Nishant"))
        assertTrue(HudCore.greeting(1, "Nishant").startsWith("Itni raat"))
        assertEquals("Good evening, Boss", HudCore.greeting(19, "Nishant", callBoss = true))
    }

    @Test fun smartChips() {
        val m = HudCore.chips(HudCore.ChipCtx(8, Persona.JARVIS))
        assertTrue(m.size in 3..4); assertTrue(m.any { it.command == "aaj ka plan batao" }); assertTrue(m.any { it.command == "torch on" })
        val n = HudCore.chips(HudCore.ChipCtx(23, Persona.JARVIS, torchOn = true, musicPlaying = true))
        assertTrue(n.any { it.command == "torch off" }); assertTrue(n.any { it.command == "music band karo" }); assertTrue(n.any { it.label.contains("Alarm") })
        val f = HudCore.chips(HudCore.ChipCtx(19, Persona.FRIDAY))
        assertEquals("video edit karo", f.first().command)
        val r = HudCore.chips(HudCore.ChipCtx(19, Persona.JARVIS, recent = listOf("whatsapp kholo")))
        assertEquals(4, r.size); assertEquals("whatsapp kholo", r.last().command)
        assertEquals(listOf("b c", "a b"), HudCore.pushRecent(listOf("a b", "b c"), "b c"))
        assertTrue(HudCore.rememberable("whatsapp kholo")); assertFalse(HudCore.rememberable("bas")); assertFalse(HudCore.rememberable("torch"))
        assertTrue(r.map { it.command }.distinct().size == r.size)
        assertEquals("🕘 Whatsapp", r.last().label); assertEquals("Youtube", HudCore.recentLabel("youtube kholo")); assertEquals("Brightne…", HudCore.recentLabel("brightness kam karo"))
    }

    @Test fun wordByWordReveal() {
        val t = "Torch on kar diya sir"
        assertEquals("", HudCore.reveal(t, 0)); assertEquals("Torch", HudCore.reveal(t, 50)); assertEquals("Torch on", HudCore.reveal(t, 150))
        assertEquals(t, HudCore.reveal(t, 5000)); assertTrue(HudCore.revealDone(t, 5000)); assertFalse(HudCore.revealDone(t, 200))
    }

    @Test fun ttsEnvelopeFollowsLipTimeline() {
        val tl = HudCore.parseTimeline(LipSync.toJson(listOf('X' to 100, 'A' to 120, 'M' to 60)))
        assertEquals(3, tl.size)
        assertEquals(0f, HudCore.envelope(tl, 50), 0.001f); assertEquals(1f, HudCore.envelope(tl, 150), 0.001f); assertEquals(0.12f, HudCore.envelope(tl, 250), 0.001f)
        assertEquals(0f, HudCore.envelope(tl, 900), 0.001f); assertTrue(HudCore.parseTimeline("garbage").isEmpty())
    }

    @Test fun edgeSnapAndGestures() {
        val r = HudCore.snap(600, 500, 88, 88, 720, 1600, 56, 96); assertTrue(r.right); assertEquals(720 - 88, r.x)
        val l = HudCore.snap(100, 5, 88, 88, 720, 1600, 56, 96); assertFalse(l.right); assertEquals(0, l.x); assertEquals(56, l.y)
        val b = HudCore.snap(100, 1590, 88, 88, 720, 1600, 56, 96); assertEquals(1600 - 96 - 88, b.y)
        assertEquals(HudCore.Gesture.TAP, HudCore.gesture(2f, 3f, 120, 2f, false))
        assertEquals(HudCore.Gesture.LONG_PRESS, HudCore.gesture(2f, 3f, 700, 2f, false))
        assertEquals(HudCore.Gesture.SWIPE_AWAY, HudCore.gesture(260f, 10f, 200, 2f, true))
        assertEquals(HudCore.Gesture.DRAG, HudCore.gesture(30f, 200f, 900, 2f, true))
        assertEquals(16L, HudCore.frameDelayMs(HudCore.Mode.LISTENING, false)); assertTrue(HudCore.frameDelayMs(HudCore.Mode.SLEEP, true) >= 60)
    }

    @Test fun soundsAreShortAndQuiet() {
        assertTrue(HudSound.CHIME.size in 4000..7000)   // ~240 ms @ 22 kHz
        assertTrue(HudSound.TICK.size < 1500)
        assertTrue(HudSound.CHIME.maxOf { kotlin.math.abs(it.toInt()) } < Short.MAX_VALUE * 0.4)
    }
}
