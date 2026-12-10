package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** v1.71: "app" / "website" in a sentence must not start the builder — only a clear creation ask does; a vague need asks Haan/Nahi. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V171BuildIntentTest {
    @org.junit.Before fun setUp() { BuildIntent.clearBypassForTests() }
    private val CREATE = listOf(
        "ek website banao", "mere liye app bana do", "todo app bana do", "ek todo app bana do", "portfolio website banao", "meri dukaan ki website banao",
        "coaching class ki website bana do", "ek calculator app banao", "kotlin mein notes app banao", "snake game banao", "landing page bana do",
        "build me a website", "make me a portfolio website", "create an app for my shop", "website banwa do", "Karen ek website banao",
        "is type ki landing page bana do mere app ke liye", "mere business ke liye ek web app create karo", "ek quiz app develop karo", "generate a landing page")
    private val NOT_CREATE = listOf(
        "WhatsApp app kholo", "YouTube website pe ja", "is app ka update batao", "website ka naam kya hai", "youtube app kholo", "instagram app band karo",
        "amazon app pe phone dhundo", "flipkart website kholo", "chrome mein website kholo", "is website ka link bhejo", "app update karo", "best photo editing app konsa hai",
        "website kaise banaye", "app kaise banate hain", "how to make a website", "Karen WhatsApp app kholo", "is app ki rating kya hai", "ye website safe hai kya",
        "app ka version kya hai", "whatsapp app ka cache clear karo", "website", "app", "settings app kholo", "app kholo aur photo bana do", "youtube website pe gaana chalao",
        "is app ko uninstall karo", "kaunsa app accha hai", "paytm app open karo", "website search karo cricket", "gaana chalao", "ek sher ki image banao")
    private val AMBIGUOUS = listOf("mujhe ek website chahiye", "naya app chahiye", "app banana hai", "mujhe website banwani hai", "kya tum mere liye website bana sakti ho", "ek app chahiye mere business ke liye")

    @Test fun createOnlyOnClearVerb() {
        for (p in CREATE) assertEquals(p, BuildIntent.V.CREATE, BuildIntent.classify(p))
        for (p in NOT_CREATE) assertEquals(p, BuildIntent.V.NOT_CREATE, BuildIntent.classify(p))
        for (p in AMBIGUOUS) assertEquals(p, BuildIntent.V.AMBIGUOUS, BuildIntent.classify(p))
    }

    @Test fun commandParserNeverBuildsOnOpenSearchQuestion() {
        for (p in NOT_CREATE + AMBIGUOUS) assertFalse(p, CommandParser.parse(p) is Cmd.Edith)
        for (p in listOf("ek website banao", "mere liye app bana do", "todo app bana do", "build me a website", "Karen ek website banao")) assertTrue(p, CommandParser.parse(p) is Cmd.Edith)
    }

    @Test fun personaRouterKeywordsDoNotStartBuilder() {
        val parse: (String) -> Cmd = { CommandParser.parse(it) }
        for (p in listOf("YouTube website pe ja", "website ka naam kya hai", "is website ka design accha hai kya", "website ka traffic batao", "javascript website ka error")) {
            val d = PersonaRouter.decide(p, Persona.JARVIS, parse)
            assertFalse("$p → ${d.cmd}", d.cmd is Cmd.Edith)
        }
        assertTrue(PersonaRouter.decide("mere liye portfolio website banao", Persona.JARVIS, parse).cmd is Cmd.Edith)
    }

    @Test fun hfRouterDropsBuilderToolsUnlessCreate() {
        for (p in listOf("WhatsApp app kholo", "YouTube website pe ja", "is app ka update batao", "website ka naam kya hai", "app ka version kya hai")) {
            val r = HfRouter.route(p)
            assertFalse("$p → ${r?.tool}", r?.tool in BuildIntent.BUILDER_TOOLS)
        }
        assertNull(HfRouter.buildGate(HfRouter.Route("edith_code", mapOf("request" to "x"), "test"), "website ka naam kya hai"))
        assertEquals("edith_code", HfRouter.buildGate(HfRouter.Route("edith_code", mapOf("request" to "x"), "test"), "ek website banao")?.tool)
        assertEquals("browser", HfRouter.buildGate(HfRouter.Route("browser", emptyMap(), "test"), "YouTube website pe ja")?.tool)
    }

    @Test fun ambiguousAsksHaanNahi() {
        var asked: String? = null; var built: String? = null; var passed: String? = null
        var reply: ((String) -> Unit)? = null
        val ask: (String, (String) -> Unit) -> Unit = { q, cb -> asked = q; reply = cb }
        assertTrue(BuildIntent.handleVoice("mujhe ek website chahiye", ask, { built = it }, { passed = it }))
        assertEquals("Aap naya app/website banwana chahte ho? Haan/Nahi", asked)
        reply!!("haan"); assertEquals("mujhe ek website chahiye", built); assertNull(passed)
        built = null
        assertTrue(BuildIntent.handleVoice("naya app chahiye", ask, { built = it }, { passed = it }))
        reply!!("nahi"); assertNull(built); assertEquals("naya app chahiye", passed)
        assertEquals("after Nahi the same words are not a build for a minute", BuildIntent.V.NOT_CREATE, BuildIntent.classify("naya app chahiye"))
        passed = null
        assertTrue(BuildIntent.handleVoice("app banana hai", ask, { built = it }, { passed = it }))
        reply!!("hmm pata nahi kya bolu"); assertNull("unclear answer never builds", built)
        // clear asks and non-asks never trigger the question
        asked = null
        assertFalse(BuildIntent.handleVoice("ek website banao", ask, {}, {})); assertFalse(BuildIntent.handleVoice("WhatsApp app kholo", ask, {}, {})); assertNull(asked)
        assertEquals(true, BuildIntent.answer("haan bana do")); assertEquals(false, BuildIntent.answer("nahi rehne do")); assertNull(BuildIntent.answer("shayad"))
    }

    @Test fun contextBuildsWithoutTheWordKeepOldRouting() {
        // no "app"/"website" in the sentence → the gate stays out of the way ("ab isko banao" after an idea plan, "ek form bana do")
        assertFalse(BuildIntent.blocksBuilder("ab isko banao")); assertFalse(BuildIntent.blocksBuilder("idea test karo"))
        assertTrue(BuildIntent.blocksBuilder("WhatsApp app kholo")); assertTrue(BuildIntent.blocksBuilder("mujhe ek website chahiye")); assertFalse(BuildIntent.blocksBuilder("ek website banao"))
        assertEquals("app_build", HfRouter.buildGate(HfRouter.Route("app_build", emptyMap(), "test"), "ab isko banao")?.tool)
    }

    @Test fun builderToolsListed() {
        for (id in BuildIntent.BUILDER_TOOLS) assertNotEquals(id, null, HfTools.byId(id))
    }
}
