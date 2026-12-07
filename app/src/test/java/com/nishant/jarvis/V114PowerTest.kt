package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test

/** v1.14 Power Pack pure logic: multi-step parser, gestures, clap detector, app-lock, greeting, HUD registry, character state machine. */
class V114PowerTest {
    private val p: (String) -> Cmd = { CommandParser.parse(it) }

    @Test fun chainInstagramScreenshot() {
        val s = MultiStep.split("Instagram kholo aur screenshot lo", p)!!
        assertEquals(2, s.size)
        assertTrue(s[0].cmd.toString(), s[0].cmd is Cmd.OpenApp)
        assertEquals(Cmd.Global(GlobalAction.SCREENSHOT), s[1].cmd)
    }
    @Test fun chainTorchVolume() {
        val s = MultiStep.split("torch on karo phir volume full", p)!!
        assertEquals(2, s.size)
        assertEquals(Cmd.Torch(true), s[0].cmd)
        assertTrue(s[1].cmd.toString(), s[1].cmd is Cmd.Volume && (s[1].cmd as Cmd.Volume).op == Level.MAX)
    }
    @Test fun chainThree() {
        val s = MultiStep.split("jarvis wifi kholo, phir torch band karo and then time batao", p)
        assertNotNull(s); assertEquals(3, s!!.size)
        assertEquals(Cmd.Time, s[2].cmd)
    }
    @Test fun singleCommandsStaySingle() {
        assertNull(MultiStep.split("instagram kholo", p))
        assertNull(MultiStep.split("mausam kaisa hai aaj aur kal", p).let { if (it != null && it.all { s -> s.cmd is Cmd.Weather }) null else it })
        assertNull(MultiStep.split("bharat aur pakistan ka match kab hai", p))
    }
    @Test fun messageWithAurStaysOneStep() {
        val s = MultiStep.split("Rahul ko WhatsApp pe msg bhejo ki main aa raha hoon aur khana kha lunga", p)
        assertTrue("got $s", s == null || s.size == 1)
    }
    @Test fun geminiListParse() {
        assertEquals(listOf("instagram kholo", "screenshot lo"), MultiStep.parseGeminiList("```json\n[\"instagram kholo\", \"screenshot lo\"]\n```"))
        assertTrue(MultiStep.looksChained("youtube chalao aur volume badhao"))
        assertFalse(MultiStep.looksChained("youtube chalao"))
    }
    @Test fun waitsAndStops() {
        assertTrue(MultiStep.waitAfter(Cmd.OpenApp("instagram")) >= 2000)
        assertTrue(MultiStep.endsChain(Cmd.WaCall("rahul", false)))
        assertEquals("1. a\n2. b", MultiStep.describe(listOf(MultiStep.Step("a", Cmd.Time), MultiStep.Step("b", Cmd.Date))))
    }

    @Test fun greetingByTime() {
        assertEquals("Good morning Boss! JARVIS online hai. Aaj kya karna hai?", Greeting.text(8, 5, "Nishant", true, "JARVIS"))
        assertTrue(Greeting.text(14, 0, "Nishant", false, "FRIDAY").startsWith("Good afternoon Nishant!"))
        assertTrue(Greeting.text(19, 0, "", true, "ISHA").startsWith("Good evening Boss"))
        assertTrue(Greeting.text(1, 0, "N", true, "JARVIS").startsWith("Itni raat"))
        assertEquals("Hello Nishant, 9:07 PM ho gaye", Greeting.text(21, 7, "Nishant", true, "JARVIS", "Hello {name}, {time} ho gaye"))
        assertTrue(Greeting.text(8, 0, "N", true, "JARVIS", "  ").startsWith("Good morning"))
    }

    @Test fun gestureRegistry() {
        assertTrue("need 30+ actions", GestureActions.ALL.size >= 31)
        assertEquals(GestureActions.ALL.size, GestureActions.ALL.map { it.id }.toSet().size)
        assertEquals(Cmd.Torch(null), GestureActions.toCmd("torch"))
        assertEquals(Cmd.Global(GlobalAction.SCREENSHOT), GestureActions.toCmd("screenshot"))
        assertNull(GestureActions.toCmd("open_app", ""))
        assertEquals(Cmd.OpenApp("instagram"), GestureActions.toCmd("open_app", "instagram"))
        assertEquals(Cmd.WaMessage("Rahul", "aa raha hoon"), GestureActions.toCmd("wa_msg", "Rahul | aa raha hoon"))
        assertEquals(Cmd.WaCall("Mummy", false), GestureActions.toCmd("wa_call", "Mummy"))
        assertNull(GestureActions.toCmd("music_toggle"))   // Android-only (media key)
        assertEquals("none", GestureActions.get("does-not-exist").id)
        assertTrue(GestureActions.summary("open_app", "instagram").contains("instagram"))
    }

    private fun run(d: ClapDetector, frames: List<Int>): Int { var n = 0; frames.forEachIndexed { i, a -> if (d.feed(a, i * 20L)) n++ }; return n }
    private fun quiet(n: Int) = List(n) { 300 + (it * 37 % 200) }
    private fun clap() = listOf(22000, 9000, 3000, 900, 500, 400)
    @Test fun doubleClapFires() {
        assertEquals(1, run(ClapDetector(), quiet(40) + clap() + quiet(9) + clap() + quiet(40)))
    }
    @Test fun singleClapDoesNot() { assertEquals(0, run(ClapDetector(), quiet(40) + clap() + quiet(80))) }
    @Test fun slowClapsDoNot() { assertEquals(0, run(ClapDetector(), quiet(40) + clap() + quiet(60) + clap() + quiet(40))) }
    @Test fun speechDoesNot() {
        val speech = List(150) { i -> if ((i / 12) % 2 == 0) 14000 + (i * 911 % 6000) else 2000 }
        assertEquals(0, run(ClapDetector(), quiet(40) + speech + quiet(20)))
    }
    @Test fun refractoryAfterFire() {
        val d = ClapDetector()
        assertEquals(1, run(d, quiet(40) + clap() + quiet(9) + clap() + quiet(5) + clap() + quiet(30)))
    }

    @Test fun appLockMatching() {
        assertTrue(AppLockCore.matches(listOf("open sesame jarvis"), "Open Sesame Jarvis"))
        assertTrue(AppLockCore.matches(listOf("blah", "open sesami jarvis"), "open sesame jarvis"))
        assertFalse(AppLockCore.matches(listOf("hello jarvis"), "open sesame jarvis"))
        assertFalse(AppLockCore.matches(listOf("abc"), "abc"))          // too short a phrase never matches
        assertTrue(AppLockCore.pinOk("4821", AppLockCore.pinHash("4821")))
        assertFalse(AppLockCore.pinOk("4822", AppLockCore.pinHash("4821")))
        assertFalse(AppLockCore.validPin("12a4")); assertTrue(AppLockCore.validPin("123456"))
        assertTrue(AppLockCore.stillUnlocked(1000, null, 5000))
        assertTrue(AppLockCore.stillUnlocked(1000, 2000, 30_000))
        assertFalse(AppLockCore.stillUnlocked(1000, 2000, 90_000))
        assertFalse(AppLockCore.stillUnlocked(null, null, 1))
        assertTrue("com.nishant.jarvis" in AppLockCore.NEVER)
    }

    @Test fun hudRegistry() {
        assertTrue(HudStyles.ALL.size >= 14)
        assertEquals(HudStyles.ALL.size, HudStyles.ALL.map { it.id }.toSet().size)
        assertEquals("reactor", HudStyles.get("nope").id)
        assertEquals(0.36f, HudStyles.yFrac("top"), 0.001f)
        assertEquals(1.25f, HudStyles.clampSize(3f), 0.001f)
    }

    @Test fun characterStateMachine() {
        val a = CharacterAnim()
        var f = a.frame(1000, null)
        assertEquals(CharacterAnim.Pose.BASE, f.pose); assertEquals("", f.mouth)
        a.onState(JState.THINKING, 2000)
        assertEquals(CharacterAnim.Pose.THINK, a.frame(2100, null).pose)
        a.onState(JState.SPEAKING, 30_000)                    // first speech after a quiet spell → wave
        f = a.frame(30_100, 'A')
        assertEquals(CharacterAnim.Pose.WAVE, f.pose); assertEquals("mouth_a", f.mouth)
        assertEquals("mouth_o", a.frame(30_200, 'O').mouth)
        assertEquals("", a.frame(30_300, 'M').mouth)
        assertEquals(CharacterAnim.Pose.BASE, a.frame(31_900, 'E').pose)   // wave expired
        assertEquals(CharacterAnim.Pose.POINT, a.frame(34_000, 'E').pose)  // long answer → point
        a.onState(JState.IDLE, 36_000)
        assertEquals("", a.frame(40_000, null).mouth)
        a.onState(JState.SPEAKING, 41_000)                    // quick follow-up → no second wave
        assertEquals(CharacterAnim.Pose.BASE, a.frame(41_100, 'A').pose)
        a.gesture(CharacterAnim.Pose.THINK, 50_000, 500)
        assertEquals(CharacterAnim.Pose.THINK, a.frame(50_200, null).pose)
        // blinks: at least one, and short, in a 6 s window
        val blinks = (0 until 6000 step 10).count { a.blinking(it.toLong()) }
        assertTrue("blink frames $blinks", blinks in 10..40)
        val fr = a.frame(1234, null); assertTrue(fr.breathe in 0.99f..1.01f && kotlin.math.abs(fr.swayDeg) < 2f)
    }
}
