package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test

/** v1.14 smart auto-router: ≥30 Hinglish/English examples → who should do the job. */
class V114RouterTest {
    private val p: (String) -> Cmd = { CommandParser.parse(it) }
    private fun who(t: String, cur: String = Persona.JARVIS) = PersonaRouter.decide(t, cur, p).persona

    private val J = Persona.JARVIS; private val F = Persona.FRIDAY; private val E = Persona.EDITH

    @Test fun examples() {
        val cases = listOf(
            // JARVIS: phone control + general features
            "instagram kholo" to J, "youtube kholo" to J, "torch on karo" to J, "volume full kar do" to J, "Rahul ko call karo" to J,
            "Rahul ko whatsapp call karo" to J, "mummy ko whatsapp pe msg bhejo ki main aa raha hoon" to J, "kal subah 6 baje ka alarm lagao" to J,
            "aaj mausam kaisa hai" to J, "aaj ki news sunao" to J, "battery kitni hai" to J, "screenshot lo" to J, "wifi on karo" to J,
            "dashboard dikhao" to J, "wallpaper badlo" to J, "5 minute ka timer lagao" to J, "time kya hua hai" to J,
            // FRIDAY: YouTube / Insta / video
            "video edit karo" to F, "shorts bana do" to F, "is video ka title aur description likho" to F, "mere channel ki report do" to F,
            "reel ke liye hook likho" to F, "instagram reel ke liye caption aur hashtags do" to F,
            "thumbnail ke liye idea do" to F, "coding channel ke liye 3 video ideas do" to F, "is reel ke liye viral caption likho" to F,
            // EDITH: code / website / app
            "mujhe ek gym ki website chahiye" to E, "todo app bana do" to E, "python mein calculator ka code likho" to E,
            "ye javascript bug fix karo" to E, "mera portfolio website banao" to E, "react mein login page bana do" to E,
            "kotlin function likho jo list sort kare" to E, "ek api ka code likho python mein" to E,
        )
        val wrong = cases.filter { (t, w) -> who(t) != w }.map { (t, w) -> "\"$t\" → ${who(t)} (want $w)" }
        assertTrue("${cases.size} cases, wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
        assertTrue(cases.size >= 30)
    }

    /** v1.16 (general intelligence): plain QUESTIONS stay with whoever he is talking to — these used to bounce in v1.14. */
    @Test fun questionsStayWithCurrentSinceV116() {
        for (q in listOf("youtube channel grow kaise karu", "is reel ko viral kaise banaye", "html css kaise sikhu", "react mein login page kaise banate hain", "api kya hoti hai samjhao coding mein"))
            for (cur in listOf(J, F, E)) assertEquals("$q @ $cur", cur, who(q, cur))
    }

    @Test fun smallTalkStaysWithCurrent() {
        assertEquals(F, who("kaise ho", F))
        assertEquals(E, who("thank you yaar", E))
        assertEquals(J, who("tum kaun ho", J))
    }

    @Test fun phoneControlFromFridayGoesToJarvis() {
        assertEquals(J, who("torch on karo", F))
        assertEquals(J, who("instagram kholo", E))
    }

    @Test fun manualOverride() {
        // v1.68 one assistant (Karen): "ISHA" is an ordinary name now, and "Karen, …" is an address (stripped), never a persona override
        assertNull(PersonaRouter.explicit("ISHA se portfolio banwao"))
        assertNull(PersonaRouter.explicit("Karen, mere liye video ideas do"))
        assertNull(PersonaRouter.explicit("friday wali awaaz lagao"))
        assertNull(PersonaRouter.explicit("edith ko bulao"))
        assertEquals("reel edit karo", PersonaRouter.causative("reel edit karwao"))
    }

    @Test fun ambiguousNeedsGemini() {
        val d = PersonaRouter.decide("apni website ke liye ek promo video ka idea do", J, p)
        assertTrue(d.toString(), d.ambiguous)
        assertEquals("edith", PersonaRouter.parseGemini("Karen"))   // v1.68: one assistant — every answer is Karen (id "edith")
        assertEquals("edith", PersonaRouter.parseGemini(" karen.\n"))
        assertNull(PersonaRouter.parseGemini("FRIDAY"))
        assertNull(PersonaRouter.parseGemini("not sure"))
    }

    // v1.68: crossPersonaChain removed — "ISHA se … aur FRIDAY se …" hand-offs between assistants no longer exist (Karen only)

    @Test fun neutralWake() {
        WakeWord.neutralPersona = { Persona.FRIDAY }
        val h = WakeWord.detectOne("hey AI torch on karo")
        assertNotNull(h); assertEquals(Persona.FRIDAY, h!!.persona); assertEquals("torch on karo", h.rest)
        assertNull(WakeWord.detectOne("ye AI tools bahut ache hain"))
        WakeWord.neutralPersona = { Persona.JARVIS }
    }

    @Test fun lines() {
        assertEquals("Ye kaam FRIDAY karegi, Boss.", PersonaRouter.handoffLine(F, "Boss"))
        assertTrue(PersonaRouter.handoffLine(E, "Boss").contains("ISHA"))
        assertTrue(PersonaRouter.handoffLine(J, "Boss").contains("JARVIS"))
    }
}
