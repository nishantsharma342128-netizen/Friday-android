package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.11: "Missing vs full pro: hook (text nahi mila)" on his v1.10 phone export — the hook must never be empty. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class V111HookTest {
    private fun w(vararg t: String): List<Word> = t.mapIndexed { i, s -> Word(s, i * 300L, i * 300L + 250, i == t.size - 1) }

    @Test fun fromOpeningSentence_romanAndDevanagari() {
        assertEquals("4 SAAL BARBAAD?!", HookText.fromWords(w("mere", "ek", "friend", "ne", "apne", "chaar", "saal", "barbaad", "kar", "diye")))
        assertEquals("4 साल बर्बाद?!", HookText.fromWords(w("मेरे", "एक", "friend", "ने", "अपने", "चार", "साल", "बर्बाद", "कर", "दिए।")))
        val h = HookText.fromWords(w("aaj", "main", "aapko", "python", "ka", "secret", "trick", "batata", "hoon"), setOf("python", "secret"))!!
        assertTrue(h, h.contains("PYTHON") && h.endsWith("?!"))
    }

    @Test fun pick_neverEmpty() {
        assertEquals("Meri hook", HookText.pick("Meri hook", "G", emptyList(), emptySet(), null))
        assertEquals("4 SAAL BARBAAD?!", HookText.pick(null, "4 SAAL BARBAAD?!", emptyList(), emptySet(), null))
        assertEquals("CODING KA SECRET", HookText.pick(null, " ", emptyList(), emptySet(), "Coding ka SECRET 🔥 #shorts"))
        assertEquals(HookText.GENERIC, HookText.pick(null, null, emptyList(), emptySet(), null))
    }

    @Test fun focusedTrader_keepsHookWhenOn() {
        val js = JSONObject(javaClass.classLoader!!.getResourceAsStream("v18/nishant_oct25_plan.json").reader().readText()).put("hook", "").toString()
        val plan = ProAi.parse(js)
        val speech = listOf(Span(5_700, 8_000), Span(12_700, 23_800), Span(25_700, 32_300), Span(35_000, 63_400))
        val o = FocusedTrader.options().copy(hook = true)
        val e = ProBuilder.build(speech, 64_520L, plan, NBox(0.30f, 0.25f, 0.72f, 0.63f), o)
        assertNotNull("hook dropped", e.hook)
        println("hook: " + e.hook!!.text)
        assertTrue(e.hook!!.text.isNotBlank())
        assertTrue(e.hook!!.text, e.hook!!.text.startsWith("4"))
        // no transcript at all: still a hook
        val e2 = ProBuilder.build(speech, 64_520L, null, null, o)
        assertEquals(HookText.GENERIC, e2.hook?.text)
    }
}
