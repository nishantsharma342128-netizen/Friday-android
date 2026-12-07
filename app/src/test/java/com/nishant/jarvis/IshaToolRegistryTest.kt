package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.4 P1: the JARVIS-parity tool registry (pure JVM). */
class IshaToolRegistryTest {

    private val JARVIS_21 = listOf(
        "open_app", "open_website", "search_in_chrome", "search_and_play_youtube", "search_youtube",
        "youtube_accessibility_action", "media_playback_control", "send_whatsapp_message", "whatsapp_call",
        "call_contact", "set_volume", "set_brightness", "builtin_chrome_search", "go_to_background",
        "set_flashlight", "click_ui_element", "type_text", "scroll_screen", "press_key", "task_completed", "inspect_screen")

    private fun noSleep(): (Long) -> Unit = { }

    @Test fun registryHasExactlyTheTwentyOneJarvisNames() {
        assertEquals(21, IshaToolRegistry.SPECS.size)
        assertEquals(JARVIS_21.toSet(), IshaToolRegistry.NAMES)
    }

    @Test fun sendMessageParamsMatchJarvis() {
        val s = IshaToolRegistry.spec("send_whatsapp_message")!!
        assertEquals(listOf("recipient_name", "message", "app_number", "confirmed"), s.params.map { it.name })
        assertEquals(listOf("recipient_name", "message"), s.params.filter { it.required }.map { it.name })
        assertTrue(s.confirm)
    }

    @Test fun whatsappCallIsConfirmedAndCarriesCallType() {
        val s = IshaToolRegistry.spec("whatsapp_call")!!
        assertTrue(s.confirm)
        assertTrue(s.params.any { it.name == "call_type" })
    }

    @Test fun openWebsiteUrlsIsAnArray() {
        val p = IshaToolRegistry.spec("open_website")!!.params.first { it.name == "urls" }
        assertEquals("ARRAY", p.type)
        assertTrue(p.required)
    }

    @Test fun unknownToolAnswersUnknown() {
        val r = IshaToolRegistry.Dispatcher(emptyMap(), noSleep()).invoke("make_coffee", emptyMap())
        assertEquals(IshaToolRegistry.Status.UNKNOWN_TOOL, r.status)
    }

    @Test fun missingRequiredArgumentNeverRunsHandler() {
        var ran = false
        val d = IshaToolRegistry.Dispatcher(mapOf("call_contact" to { _ -> ran = true; IshaToolRegistry.Attempt(true) }), noSleep())
        val r = d.invoke("call_contact", emptyMap())
        assertEquals(IshaToolRegistry.Status.MISSING_ARG, r.status)
        assertFalse(ran)
        assertTrue(r.say.contains("contact name"))
    }

    @Test fun sendNeedsConfirmBeforeRunning() {
        var ran = 0
        val d = IshaToolRegistry.Dispatcher(mapOf("send_whatsapp_message" to { _ -> ran++; IshaToolRegistry.Attempt(true) }), noSleep())
        val r = d.invoke("send_whatsapp_message", mapOf("recipient_name" to "Rahul", "message" to "main late hoon"))
        assertEquals(IshaToolRegistry.Status.NEEDS_CONFIRM, r.status)
        assertEquals(0, ran)
        assertTrue(r.say.contains("Rahul") && r.say.contains("main late hoon"))
    }

    @Test fun confirmedStringTrueRunsAndStringFalseDoesNot() {
        var ran = 0
        val d = IshaToolRegistry.Dispatcher(mapOf("send_whatsapp_message" to { _ -> ran++; IshaToolRegistry.Attempt(true) }), noSleep())
        val base = mapOf("recipient_name" to "Rahul", "message" to "hi")
        assertEquals(IshaToolRegistry.Status.NEEDS_CONFIRM, d.invoke("send_whatsapp_message", base + ("confirmed" to "false")).status)
        assertEquals(0, ran)
        assertEquals(IshaToolRegistry.Status.DONE, d.invoke("send_whatsapp_message", base + ("confirmed" to "true")).status)
        assertEquals(1, ran)
    }

    @Test fun dispatchFailureIsRetriedWithBackoffThenSucceeds() {
        var calls = 0
        val sleeps = mutableListOf<Long>()
        val d = IshaToolRegistry.Dispatcher(mapOf("set_flashlight" to { _ -> calls++; IshaToolRegistry.Attempt(dispatched = calls >= 2) }), { sleeps.add(it) })
        val r = d.invoke("set_flashlight", mapOf("enabled" to "true"))
        assertEquals(IshaToolRegistry.Status.DONE, r.status)
        assertEquals(2, r.attempts)
        assertEquals(listOf(IshaToolRegistry.BACKOFF_MS), sleeps)
    }

    @Test fun verifiedFalseIsRetried() {
        var calls = 0
        val d = IshaToolRegistry.Dispatcher(mapOf("open_app" to { _ -> calls++; IshaToolRegistry.Attempt(dispatched = true, verified = calls > 1) }), noSleep())
        assertEquals(IshaToolRegistry.Status.DONE, d.invoke("open_app", mapOf("app_name" to "YouTube")).status)
        assertEquals(2, calls)
    }

    @Test fun exhaustedAttemptsUseFallbackOnce() {
        var yt = 0; var search = 0
        val d = IshaToolRegistry.Dispatcher(mapOf(
            "search_and_play_youtube" to { _ -> yt++; IshaToolRegistry.Attempt(false) },
            "search_youtube" to { _ -> search++; IshaToolRegistry.Attempt(true) }), noSleep())
        val r = d.invoke("search_and_play_youtube", mapOf("query" to "Tum Hi Ho"))
        assertEquals(IshaToolRegistry.Status.DONE, r.status)
        assertEquals("search_and_play_youtube", r.via)
        assertEquals(2, yt)
        assertEquals(1, search)
    }

    @Test fun exhaustedWithoutFallbackFailsWithHandlerWords() {
        val d = IshaToolRegistry.Dispatcher(mapOf("set_brightness" to { _ -> IshaToolRegistry.Attempt(false, "Brightness nahi badli.") }), noSleep())
        val r = d.invoke("set_brightness", mapOf("action" to "set", "percentage" to 40))
        assertEquals(IshaToolRegistry.Status.FAILED, r.status)
        assertEquals("Brightness nahi badli.", r.say)
    }

    @Test fun toolWithoutHandlerIsNotBuiltNotPretended() {
        val r = IshaToolRegistry.Dispatcher(emptyMap(), noSleep()).invoke("youtube_accessibility_action", mapOf("action" to "like"))
        assertEquals(IshaToolRegistry.Status.NOT_BUILT, r.status)
    }

    @Test fun throwingHandlerIsAFailedAttemptNotACrash() {
        val d = IshaToolRegistry.Dispatcher(mapOf("press_key" to { _ -> throw IllegalStateException("boom") }), noSleep())
        val r = d.invoke("press_key", mapOf("key" to "back"))
        assertEquals(IshaToolRegistry.Status.FAILED, r.status)
    }

    @Test fun handlerReceivesTypedArguments() {
        var seen: IshaToolRegistry.Args? = null
        val d = IshaToolRegistry.Dispatcher(mapOf("set_volume" to { a -> seen = a; IshaToolRegistry.Attempt(true) }), noSleep())
        d.invoke("set_volume", mapOf("action" to "set", "percentage" to "70"))
        assertEquals(70, seen!!.int("percentage"))
        assertEquals("set", seen!!.str("action"))
    }

    @Test fun argsCoerceBooleansAndLists() {
        val a = IshaToolRegistry.Args(mapOf("t" to "TRUE", "f" to "nahi", "n" to "maybe", "l" to "[\"github.com\", \"names21st.dev\"]", "s" to "x.com"))
        assertEquals(true, a.bool("t"))
        assertEquals(false, a.bool("f"))
        assertEquals(null, a.bool("n"))
        assertEquals(listOf("github.com", "names21st.dev"), a.list("l"))
        assertEquals(listOf("x.com"), a.list("s"))
        assertEquals(emptyList<String>(), a.list("absent"))
    }

    @Test fun parseStringListHandlesEscapesAndBlanks() {
        assertEquals(listOf("a b"), IshaToolRegistry.parseStringList("[\"a b\", \"\"]"))
        assertEquals(emptyList<String>(), IshaToolRegistry.parseStringList("null"))
    }

    @Test fun geminiNamesStayUnderTheFunctionNameRule() {
        for (s in IshaToolRegistry.SPECS) {
            assertTrue(s.name, Regex("^[a-zA-Z0-9_]+$").matches(s.name))
            assertNotNull(s.description)
        }
    }

    @Test fun declarationsDoNotCollideWithIshaToolBook() {
        for (n in IshaToolRegistry.NAMES) assertEquals(null, ToolBook.byId(n))
    }
}
