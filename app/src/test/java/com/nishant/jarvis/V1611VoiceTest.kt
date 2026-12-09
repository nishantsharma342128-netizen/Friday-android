package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.61.1 hotfix: a SPOKEN phone command (Devanagari / mixed / punctuated / with JARVIS's own window up) = the TYPED one. */
class V1611VoiceTest {
    private val pp: (String) -> Cmd = { t -> PersonaRouter.chainParse(t) { CommandParser.parse(it) } }
    private fun routed(spoken: String) = VoiceRoute.routeText(spoken, voice = true) ?: spoken   // what handleText routes
    private fun steps(t: String) = MultiStep.split(t, pp)?.map { it.cmd }
    private val typed = "YouTube kholo aur search pe tap karo"

    @Test fun devanagariIsTheTypedSentence() {
        assertEquals("youtube kholo aur search pe tap karo", AppCmd.voiceText("यूट्यूब खोलो और सर्च पे टैप करो"))
        assertEquals("search pe tap karo", AppCmd.voiceText("सर्च पे टैप करो"))
    }

    @Test fun everySpokenFormGivesTheTypedChain() {
        val want = steps(typed)
        assertNotNull(want); assertEquals(2, want!!.size)
        assertTrue(want[0] is Cmd.OpenApp); assertEquals("search", (want[1] as Cmd.Tap).text)
        val forms = listOf(
            "यूट्यूब खोलो और सर्च पे टैप करो",            // hi-IN recogniser
            "YouTube खोलो और search पे tap करो",          // mixed script
            "यूट्यूब खोलो, और सर्च पे टैप करो।",           // Devanagari + danda
            "YouTube kholo, aur Search pe tap karo.",     // recogniser punctuation
            "YouTube kholo aur search pe tap karo?",
            "जार्विस यूट्यूब खोलो और सर्च पे टैप करो"       // wake name in front
        )
        for (f in forms) {
            val got = steps(routed(f))
            assertNotNull(f, got)
            assertEquals(f, want.map { it::class }, got!!.map { it::class })
            assertEquals(f, "search", (got[1] as Cmd.Tap).text)
            assertEquals(f, (want[0] as Cmd.OpenApp).name, (got[0] as Cmd.OpenApp).name)
        }
    }

    @Test fun v161WasBrokenForDevanagari() {
        // the bug, kept as evidence: the letter-by-letter guess (all v1.61 had for these words) made them unknown → chat brain (Cmd.Ai)
        assertEquals("sarch", TextUtil.transliterate("सर्च")); assertEquals("taip", TextUtil.transliterate("टैप"))
        assertTrue(CommandParser.parse("sarch pe taip karo") is Cmd.Ai)
        // v1.61.1: the same word table now also serves the parser's own pre-normaliser, so even text that skips the voice hook parses
        assertNotNull(MultiStep.split("यूट्यूब खोलो और सर्च पे टैप करो", pp))
    }

    @Test fun singleSpokenCommands() {
        assertEquals("search", (CommandParser.parse(routed("सर्च पे टैप करो")) as Cmd.Tap).text)
        assertTrue(CommandParser.parse(routed("यूट्यूब खोलो")) is Cmd.OpenApp)
        assertTrue(CommandParser.parse(routed("YouTube kholo.")) is Cmd.OpenApp)
        assertEquals(true, (CommandParser.parse(routed("टॉर्च ऑन करो")) as Cmd.Torch).on)
        val s = steps(routed("इंस्टाग्राम खोलो और स्क्रीनशॉट लो"))
        assertNotNull(s); assertTrue(s!![0] is Cmd.OpenApp); assertTrue(s[1] is Cmd.Global)
        assertTrue(CommandParser.parse(routed("नीचे स्क्रॉल करो")) is Cmd.Scroll)
    }

    @Test fun hindiQuestionStillGoesToTheBrainAsSaid() {
        assertNull(VoiceRoute.routeText("भारत की राजधानी क्या है", voice = true))
        assertNull(VoiceRoute.routeText("aaj kaisa din tha?", voice = true))
    }

    @Test fun typedHinglishUntouchedAndIdempotent() {
        assertNull(VoiceRoute.routeText(typed, voice = false))
        assertNull(VoiceRoute.routeText("YouTube kholo, aur Search pe tap karo.", voice = false))   // typed punctuation: v1.61 path, unchanged
        assertNull(VoiceRoute.routeText("YouTube kholo, aur Search pe tap karo.", voice = true))    // spoken Latin: already parses like typing
        assertEquals("youtube kholo aur search pe tap karo", VoiceRoute.routeText("यूट्यूब खोलो और सर्च पे टैप करो", voice = false))   // Hindi keyboard
        for (f in listOf("यूट्यूब खोलो और सर्च पे टैप करो", "यूट्यूब खोलो, और सर्च पे टैप करो।")) {
            val once = VoiceRoute.routeText(f, true)!!
            assertNull(f, VoiceRoute.routeText(once, true))   // no loop in handleText
        }
        assertEquals("2.5 ka square", AppCmd.voiceText("2.5 ka square?"))   // decimals survive
    }

    @Test fun ownMicIsNotABusyStep() {
        assertFalse(VoiceRoute.stepBusy(asking = false, handsBusy = false, state = JState.LISTENING))
        assertFalse(VoiceRoute.stepBusy(false, false, JState.WAKE))
        assertTrue(VoiceRoute.stepBusy(true, false, JState.LISTENING))      // a real question to him still waits
        assertTrue(VoiceRoute.stepBusy(false, true, JState.IDLE))
        assertTrue(VoiceRoute.stepBusy(false, false, JState.SPEAKING))
        assertTrue(VoiceRoute.stepBusy(false, false, JState.THINKING))
        assertFalse(VoiceRoute.followUpAllowed(chainRunning = true)); assertTrue(VoiceRoute.followUpAllowed(false))
    }

    @Test fun newChainWins() {
        assertTrue(VoiceRoute.isNewChain(routed("यूट्यूब खोलो और सर्च पे टैप करो")))
        assertFalse(VoiceRoute.isNewChain("search pe tap karo"))
        assertFalse(VoiceRoute.isNewChain("ruko"))
    }

    @Test fun ownWindowsAreNeverTheTarget() {
        val own = "com.nishant.jarvis"
        val ws = listOf(
            OwnWindows.W("com.android.systemui", false, false, 0, 0, 1080, 80),
            OwnWindows.W(own, false, true, 0, 1500, 1080, 2400),                 // voice HUD / listening window has focus
            OwnWindows.W("com.google.android.youtube", true, false, 0, 0, 1080, 2400))
        assertEquals(2, OwnWindows.pick(ws, own))
        assertEquals(0, OwnWindows.pick(listOf(OwnWindows.W("com.app", true, true), OwnWindows.W(own, true, false)), own))
        assertEquals(-1, OwnWindows.pick(listOf(OwnWindows.W(own, true, true)), own))
        assertTrue(OwnWindows.ownAt(ws, own, 500, 2000))
        assertFalse(OwnWindows.ownAt(ws, own, 1000, 150))   // YouTube's search icon, top right
    }

    @Test fun hooksAreInTheExistingPaths() {
        val src = File("src/main/java/com/nishant/jarvis")
        val a = File(src, "Assistant.kt").readText()
        val norm = a.indexOf("VoiceRoute.routeText(text, fromVoice)")
        assertTrue(norm > 0)
        assertTrue("normaliser before the owner map / routers", norm < a.indexOf("PersonaGate.check(text)") && norm < a.indexOf("HandsFree.handle(app, text)") && norm < a.indexOf("PowerPack.tryChain(text)"))
        assertTrue(norm > a.indexOf("LangRuntime.preprocess(text)"))   // Bhasha still sees his own words first
        assertTrue(a.contains("if (VoiceRoute.followUpAllowed(PowerPack.chainRunning)) sessionFx(") && a.contains("serviceActive && VoiceRoute.followUpAllowed(PowerPack.chainRunning)"))
        assertTrue(a.contains("McuAgent.cancelForNew()") && a.contains("PowerPack.cancelForNew()"))
        assertTrue(File(src, "McuAndroid.kt").readText().contains("VoiceRoute.stepBusy(asking, SmartHands.busy, Assistant.state)"))
        val svc = File(src, "JarvisAccessibilityService.kt").readText()
        assertEquals(3, Regex("appRoot\\(\\)").findAll(svc).count() - 1)   // definition + smartSnapshot + scroll + editableTarget
        assertTrue(svc.contains("if (ownAt(x, y)) clearOwnUi()"))
        // one normaliser: no second Devanagari word table
        assertEquals(1, src.listFiles()!!.filter { it.isFile }.count { it.readText().contains("\"सर्च\" to \"search\"") })
        assertTrue(File(src, "AppCmd.kt").readText().contains("HfText.DEV + DEV_WORDS"))   // the v1.45 table is reused, not copied
        assertEquals(1, src.listFiles()!!.filter { it.isFile }.count { it.readText().contains("fun voiceText(") })
    }

    @Test fun noNewPermissions() {
        val m = File("src/main/AndroidManifest.xml").readText()
        val perms = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(m).map { it.groupValues[1] }.toSet()
        assertEquals("v1.61 permission set, unchanged", 42, perms.size)
        assertTrue(AppVersion.CODE >= 73); assertTrue(AppVersion.NAME >= "1.61.1")   // v1.61.2 moved on (V1612CartoonTest checks the exact version)
    }
}
