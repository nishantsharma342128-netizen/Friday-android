package com.nishant.jarvis

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** v1.57: Groq = JARVIS ka brain (Gemini text only the fallback) + the Gemini awaaz settings block in ONE place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V157GroqBrainTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val oldGemini = BrainEngine.gemini
    private var geminiCalls = 0

    @Before fun setUp() {
        Prefs.init(app); BrainEngine.init(app)
        Prefs.apiKey = "test-key"; Prefs.webSearch = true; Prefs.memoryOn = true
        BrainEngine.memory.clear(); BrainEngine.convo.clear(); BrainEngine.cache.clear()
        BrainEngine.hfTools = null
        geminiCalls = 0
        BrainEngine.gemini = { _, _, _, _ -> geminiCalls++; Gemini.Reply("Gemini ka jawab", "gemini-test", false, emptyList()) }
    }
    @After fun tearDown() { BrainEngine.gemini = oldGemini; BrainEngine.freeChat = null; BrainEngine.groqFirst = { false }; BrainEngine.hfTools = null }

    @Test fun withGroqKeyGroqAnswersFirst() {
        var asked = 0
        BrainEngine.freeChat = { _, _ -> asked++; "Groq ka jawab" to "Groq · openai/gpt-oss-120b" }
        BrainEngine.groqFirst = { true }
        val r = BrainEngine.answer("photosynthesis kya hai", Persona.JARVIS)
        assertEquals("Groq ka jawab", r.text); assertEquals(1, asked); assertEquals(0, geminiCalls)
        assertTrue(r.note!!.contains("Groq"))
    }

    @Test fun withoutGroqKeyOldOrderGeminiFirst() {
        var asked = 0
        BrainEngine.freeChat = { _, _ -> asked++; "Groq ka jawab" to "Groq" }
        BrainEngine.groqFirst = { false }
        val r = BrainEngine.answer("newton ka teesra niyam samjhao", Persona.JARVIS)
        assertEquals("Gemini ka jawab", r.text); assertEquals(0, asked); assertEquals(1, geminiCalls)
        assertEquals(BrainEngine.Src.GEMINI, r.src)
    }

    @Test fun groqErrorOr429FallsBackToGemini() {
        BrainEngine.groqFirst = { true }
        BrainEngine.freeChat = { _, _ -> throw NetError(429, "rate limit") }
        assertEquals("Gemini ka jawab", BrainEngine.answer("python kya hai", Persona.EDITH).text); assertEquals(1, geminiCalls)
        BrainEngine.freeChat = { _, _ -> null }
        assertEquals("Gemini ka jawab", BrainEngine.answer("react kya hota hai", Persona.FRIDAY).text); assertEquals(2, geminiCalls)
    }

    @Test fun groqKeyDetectionAndHint() {
        AiKeys.codec = object : AiKeys.Codec { override fun enc(plain: String) = "x:" + plain; override fun dec(blob: String) = blob.removePrefix("x:") }
        AiKeys.set(app, "groq", null)
        assertFalse(GroqBrain.on(app)); assertEquals("⚡ " + GroqBrain.HINT, GroqBrain.hint(app))
        assertTrue(GroqBrain.HINT.contains("Gemini limit bachegi"))
        AiKeys.set(app, "groq", "gsk_test_123")
        assertTrue(GroqBrain.on(app)); assertNull(GroqBrain.hint(app))
        AiBrainStore.setEnabled(app, "groq", false); assertFalse(GroqBrain.on(app))
        AiBrainStore.setEnabled(app, "groq", true); AiKeys.set(app, "groq", null)
    }

    // ------------------------------------------------------------------ settings: one place for the Gemini voice
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    @Test fun geminiVoiceRowLivesOnceInMoreSettingsVoice() {
        val rows = SettingsTree.ALL_ROWS.filter { it.id == "gemini_voice" }
        assertEquals(1, rows.size)
        assertEquals(SettingsTree.VOICE, SettingsTree.locate("gemini_voice")!!.first.id)
        assertTrue(SettingsTree.ALL_ROWS.none { it.id != "gemini_voice" && it.keys.any { k -> k == "voice cache" } })
        Prefs.apiKey = "AIzaTEST"
        val a = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, SettingsTree.VOICE)).setup().get()
        val vs = all(a.window.decorView)
        assertEquals(1, vs.count { it.tag == "gemini_voice_block" })
        assertEquals(1, vs.count { it.tag == "gemini_cache_clear" })
        assertEquals(3, vs.count { (it.tag as? String)?.startsWith("gemini_play:") == true })
        val texts = vs.filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
        assertTrue(texts.contains("Charon")); assertTrue(texts.contains("Leda")); assertTrue(texts.contains("Aoede"))   // v1.63 EDITH = Leda
        assertTrue(texts.contains("Voice cache saaf karo"))
        assertTrue(GeminiVoice.on(a))                          // default ON when a Gemini key exists
        Prefs.apiKey = ""; assertFalse(GeminiVoice.on(a))      // no key → old voice
        Prefs.apiKey = "AIzaTEST"
        GeminiVoice.setOn(a, false); assertFalse(GeminiVoice.on(a)); GeminiVoice.setOn(a, true)
        // cache clear empties the folder
        java.io.File(GeminiVoice.cacheDir(a), "x.m4a").writeBytes(ByteArray(1000))
        assertEquals(1, GeminiVoice.cacheStats(a).first)
        assertEquals(1000L, GeminiVoice.clearCache(a)); assertEquals(0, GeminiVoice.cacheStats(a).first)
    }

    @Test fun routeOnlyForTheThreePersonas() {
        Prefs.apiKey = "AIzaTEST"; GeminiVoice.setOn(app, true); GeminiVoice.clearLimits(app)
        GeminiVoice.clearCache(app)
        // the test phone has no internet → no Gemini attempt, the old voice speaks directly…
        assertNull(GeminiVoice.route(app, Persona.JARVIS, "Haan sir"))
        // …but a line saved earlier plays from the phone, offline too
        java.io.File(GeminiVoice.cacheDir(app), GeminiVoiceCore.cacheKey(Persona.JARVIS, "Charon", "Haan sir") + ".m4a").writeBytes(ByteArray(500))
        java.io.File(GeminiVoice.cacheDir(app), GeminiVoiceCore.cacheKey(Persona.FRIDAY, "Aoede", "Haan") + ".m4a").writeBytes(ByteArray(500))
        java.io.File(GeminiVoice.cacheDir(app), GeminiVoiceCore.cacheKey(Persona.EDITH, "Leda", "Haan") + ".m4a").writeBytes(ByteArray(500))
        assertEquals("Charon", GeminiVoice.route(app, Persona.JARVIS, "Haan sir")?.voice)
        assertEquals("Aoede", GeminiVoice.route(app, Persona.FRIDAY, "Haan")?.voice)
        assertEquals("Leda", GeminiVoice.route(app, Persona.EDITH, "Haan")?.voice)     // v1.63 EDITH = Leda
        assertNull(GeminiVoice.route(app, "c_myai", "Haan"))
        GeminiVoice.setOn(app, false); assertNull(GeminiVoice.route(app, Persona.JARVIS, "Haan")); GeminiVoice.setOn(app, true)
        Prefs.apiKey = ""; assertNull(GeminiVoice.route(app, Persona.JARVIS, "Haan"))
        GeminiVoice.clearCache(app)
    }
}
