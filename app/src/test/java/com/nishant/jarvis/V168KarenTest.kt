package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v1.68 "ONE AI NAMED KAREN": one name, one wake word, no persona switching. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V168KarenTest {

    @Test fun karenWakesOldNamesDoNot() {
        for (s in listOf("Karen", "hey karen", "Karen torch on", "ok Karen, call mummy", "कैरन टॉर्च ऑन")) {
            val r = WakeStrict.checkOne(s)
            assertTrue("wake: $s → $r", r is WakeStrict.Result.Wake)
            assertEquals(Persona.EDITH, (r as WakeStrict.Result.Wake).persona)
        }
        for (s in listOf("Jarvis torch on", "hey jarvis", "Friday", "hey friday", "ISHA", "hey isha", "edith", "karan ko call karo", "kya karein"))
            assertTrue("no wake: $s", WakeStrict.checkOne(s) is WakeStrict.Result.Discard)
        assertEquals("torch on", (WakeStrict.checkOne("Karen torch on") as WakeStrict.Result.Wake).rest)
    }

    @Test fun wakeWordDetectorOnlyKaren() {
        assertNotNull(WakeWord.detectOne("hey karen"))
        assertEquals(Persona.EDITH, WakeWord.detectOne("karen bolo")!!.persona)
        assertNull(WakeWord.detectOne("hey jarvis"))
        assertNull(WakeWord.detectOne("friday"))
        assertNull(WakeWord.detectOne("isha"))
    }

    @Test fun addressIsStrippedButContactNamedKarenIsNot() {
        assertEquals("torch on", KarenName.stripAddress("Karen, torch on"))
        assertEquals("call mummy", KarenName.stripAddress("hey Karen: call mummy"))
        assertEquals("", KarenName.stripAddress("Hey Karen"))
        assertNull(KarenName.stripAddress("Karen ko call karo"))
        assertNull(KarenName.stripAddress("torch on"))
        assertEquals("edith", IshaAlias.toEdith("Karen"))
        assertEquals("torch on", IshaAlias.toEdith("Karen torch on"))
        assertEquals("Isha ko call karo", IshaAlias.toEdith("Isha ko call karo"))
    }

    @Test fun oneVisibleNameAndVoice() {
        assertEquals("Karen", Persona.name)
        for (p in listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) {
            assertEquals("Karen", PersonaOwner.display(p))
            assertEquals("Karen", McuStyle.display(p))
            assertEquals(Persona.EDITH, Persona.unify(p))
        }
        assertEquals("Achernar", GeminiVoiceCore.DEFAULTS[Persona.EDITH])
        assertEquals("Karen", IshaAlias.shownTag("Friday"))
        assertEquals("Karen", IshaAlias.shownTag("JARVIS"))
        assertTrue(Persona.basePromptLine(Persona.JARVIS).contains("Karen"))
        assertEquals(Persona.basePromptLine(Persona.FRIDAY), Persona.basePromptLine(Persona.EDITH))
    }

    @Test fun karenCommandStillRoutesToTheCommand() {
        val c = CommandParser.parse("Karen torch on")
        assertTrue("got $c", c !is Cmd.Edith && c !is Cmd.Persona)
        assertTrue(CommandParser.parse("Karen") is Cmd.Persona)
    }
}
