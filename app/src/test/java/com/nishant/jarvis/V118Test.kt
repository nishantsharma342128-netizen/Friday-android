package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V118Test {
    @Test fun namedPersonaTenVariants() {
        val cases = listOf(
            "FRIDAY ek logo bana" to Persona.FRIDAY, "friday, hook likh" to Persona.FRIDAY,
            "Friday: status" to Persona.FRIDAY, "  FRIDAY  code likh " to Persona.FRIDAY,
            "ISHA python code likh" to Persona.EDITH, "edith: score" to Persona.EDITH,
            "Edith, reel ka script likh" to Persona.EDITH, "JARVIS score kya hai" to Persona.JARVIS,
            "jarvis: status" to Persona.JARVIS, "Jarvis, battery" to Persona.JARVIS,
            "Fridayly something" to null, "hey FRIDAY logo" to null)
        cases.forEach { (s, who) -> assertEquals(s, who, RemotePersona.route(s).persona) }
        assertEquals("🧡 FRIDAY: ", RemotePersona.prefix(Persona.FRIDAY))
        assertEquals("💜 ISHA: ", RemotePersona.prefix(Persona.EDITH))
        assertTrue(RemotePersona.assistantReply("🧡 FRIDAY: reply"))
        assertTrue(RemotePersona.assistantReply("💜 ISHA: reply"))
        assertFalse(RemotePersona.assistantReply("FRIDAY: user says hi"))
    }
    @Test fun createHinglishClassifierFourteen() {
        val cases = listOf(
            "ek logo bana chai brand ka" to CreateIntent.Kind.IMAGE,
            "thumbnail bana" to CreateIntent.Kind.IMAGE,
            "photo generate kar meri billi ki" to CreateIntent.Kind.IMAGE,
            "poster design kar" to CreateIntent.Kind.IMAGE,
            "is topic pe reel script likh" to CreateIntent.Kind.TEXT,
            "python code likh jo files sort kare" to CreateIntent.Kind.TEXT,
            "reel ka hook likh" to CreateIntent.Kind.TEXT,
            "caption likh do" to CreateIntent.Kind.TEXT,
            "ISHA java code create kar" to CreateIntent.Kind.TEXT,
            "3D scene bana space ka" to CreateIntent.Kind.SCENE,
            "ek reel bana" to CreateIntent.Kind.SCENE,
            "video create karo" to CreateIntent.Kind.SCENE,
            "phone bajao" to CreateIntent.Kind.NONE,
            "score kya hai" to CreateIntent.Kind.NONE,
            "mummy ko sms kar ki late aaunga" to CreateIntent.Kind.NONE,
            "ek logo kya hai" to CreateIntent.Kind.NONE)
        cases.forEach { (s, k) -> assertEquals(s, k, CreateIntent.classify(s).kind) }
    }
    @Test fun splitAndContinuation() {
        val text = (1..560).joinToString(" ") { "word$it" }
        val pieces = CreateIntent.chunks(text)
        assertTrue(pieces.size > 3)
        assertTrue(pieces.all { it.length <= 680 })
        assertEquals(text, pieces.joinToString(""))
        val code = "fun greet() {\n    println(\"hello\")\n}\n".repeat(80).trim()
        assertEquals(code, CreateIntent.chunks(code).joinToString(""))
        assertEquals(listOf("hello"), CreateIntent.chunks(" hello "))
        assertEquals(emptyList<String>(), CreateIntent.chunks("   "))
    }
    private fun fixture(f: String) = javaClass.classLoader!!.getResource("v118/$f.html")!!.readText()
    @Test fun cricketFixturesNoNetwork() {
        val urls = CricbuzzLive.links(fixture("index"))
        assertEquals(2, urls.size)
        assertTrue(urls.all { it.startsWith("https://www.cricbuzz.com/live-cricket-scores/") })
        val live = CricbuzzLive.parse(fixture("live"), urls[0])!!
        assertTrue(live.name.contains("New Zealand vs India"))
        assertEquals("live", live.status)
        assertTrue(live.score!!.startsWith("NZ 4/0"))
        val pause = CricbuzzLive.parse(fixture("break"), urls[0])!!
        assertEquals("Innings Break", pause.status)
        assertEquals("IND 180/6 (20)", pause.score)
        val result = CricbuzzLive.parse(fixture("result"), urls[0])!!
        assertTrue(result.status.contains("won by 7 wickets"))
        assertNull(CricbuzzLive.parse(fixture("nomatch"), urls[0]))
        assertEquals(live, CricbuzzLive.select("IND NZ score", listOf(live, CricbuzzLive.Match("Australia vs England", "AUS 8/0", "live", urls[1]))))
        assertTrue(CricbuzzLive.query("India ka match"))
    }
    @Test fun remotePinStillMandatory() {
        val c = RuntimeEnvironment.getApplication()
        RemoteState.setOn(c, false)
        val id = "whatsapp:borrowed-v118"
        assertFalse(RemoteSession.active(c, id))
        assertNull(RemoteCore.parts("FRIDAY ek logo bana"))
        assertFalse(RemoteCore.looksLikeCommand("ISHA code likh"))
        assertNotNull(RemoteCore.parts("Karen Strong8 location")); assertNull(RemoteCore.parts("JARVIS Strong8 location"))   // v1.69: Karen <PIN> only
        assertFalse(RemoteState.on(c))
        assertNull(RemotePersona.route("ek logo bana").persona)
    }
}
