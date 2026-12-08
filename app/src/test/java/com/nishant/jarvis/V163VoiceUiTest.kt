package com.nishant.jarvis

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** v1.63: per-persona Gemini voice (persisted, used when that persona speaks), the 30-voice picker on the existing voice screens, the voice route, the editor switches. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V163VoiceUiTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() { Prefs.init(app); for (p in GeminiVoiceCore.PERSONAS) Prefs.setGeminiVoice(p, GeminiVoiceCore.DEFAULTS.getValue(p)) }
    @After fun tearDown() { for (p in GeminiVoiceCore.PERSONAS) Prefs.setGeminiVoice(p, GeminiVoiceCore.DEFAULTS.getValue(p)); Prefs.apiKey = "" }

    private fun all(v: View, out: MutableList<View> = ArrayList()): List<View> { out.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out); return out }

    @Test fun perPersonaVoicePersistedAndUsedWhenThatPersonaSpeaks() {
        assertEquals("Achernar", GeminiVoiceCore.voiceFor(Persona.EDITH)!!.voice)   // v1.68 Karen's default
        Prefs.setGeminiVoice(Persona.EDITH, "Kore"); Prefs.setGeminiVoice(Persona.JARVIS, "Puck")
        assertEquals("Kore", Prefs.geminiVoiceOf("edith")); assertEquals("Kore", GeminiVoiceCore.voiceFor(Persona.EDITH)!!.voice)
        assertEquals(GeminiVoiceCore.EDITH_STYLE, GeminiVoiceCore.voiceFor(Persona.EDITH)!!.style)       // style stays EDITH's
        // v1.68 one assistant: every owner id speaks in Karen's pick (an old JARVIS pick is ignored)
        assertEquals("Kore", GeminiVoiceCore.voiceFor(Persona.JARVIS)!!.voice)
        assertEquals("Kore", GeminiVoiceCore.voiceFor(Persona.FRIDAY)!!.voice)
        // the live route speaks EDITH's line in HER pick (a saved clip plays offline)
        Prefs.apiKey = "AIzaTEST"; GeminiVoice.setOn(app, true); GeminiVoice.clearLimits(app); GeminiVoice.clearCache(app)
        java.io.File(GeminiVoice.cacheDir(app), GeminiVoiceCore.cacheKey(Persona.EDITH, "Kore", "Haan boss") + ".m4a").writeBytes(ByteArray(500))
        assertEquals("Kore", GeminiVoice.route(app, Persona.EDITH, "Haan boss")?.voice)
        Prefs.setGeminiVoice(Persona.EDITH, "garbage"); assertEquals("Achernar", GeminiVoiceCore.voiceFor(Persona.EDITH)!!.voice)
        GeminiVoice.clearCache(app)
    }

    @Test fun edithKiAwaazBadloOpensHerTab() {
        assertEquals(Cmd.Power("voices", "edith"), CommandParser.parse("Karen ki awaaz badlo"))   // v1.68
        assertEquals(Cmd.Power("voices", "friday"), CommandParser.parse("friday ki awaaz badlo"))
        assertEquals(Cmd.Power("voices", ""), CommandParser.parse("teri awaaz badlo"))
    }

    @Test fun voiceScreenShowsAllThirtyGeminiVoicesFemaleFirstForEdith() {
        val a = Robolectric.buildActivity(PowerActivity::class.java, Intent(app, PowerActivity::class.java)
            .putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VOICES).putExtra(PowerActivity.EXTRA_ARG, "edith")).setup().get()
        val root = a.window.decorView
        assertTrue(all(root).any { it.tag == "gemini_picker:edith" })
        val rows = all(root).filter { (it.tag as? String)?.startsWith("gvoice:") == true }
        assertEquals("first 6, the pick on top", 6, rows.size); assertEquals("gvoice:Achernar", rows.first().tag)
        assertTrue(rows.all { GeminiVoiceCore.known((it.tag as String).removePrefix("gvoice:"))!!.female })
        all(root).first { it.tag == "gemini_picker_all" }.performClick()
        val rows2 = all(root).filter { (it.tag as? String)?.startsWith("gvoice:") == true }
        assertEquals(30, rows2.size)
        // Chuno on Kore → EDITH's voice is Kore, JARVIS / FRIDAY unchanged
        all(rows2.first { it.tag == "gvoice:Kore" }).first { it.tag == "gchoose" }.performClick()
        assertEquals("Kore", GeminiVoiceCore.choice(Persona.EDITH)); assertEquals("Charon", GeminiVoiceCore.choice(Persona.JARVIS))
        assertTrue(all(root).any { it.tag == "gvoice:Kore" && all(it).any { v -> v is android.widget.TextView && v.text.toString() == "Lagi hai" } })
    }

    @Test fun savedReferenceKeepsHisReelLook() {
        val store = StylePresets.put("", "Reference 1", StyleProfile(source = "local", capY = 0.9f))
        val o = StyleMapper.apply(StylePresets.get(store, "Reference 1")!!, ProOptions())
        assertEquals(0.73f, o.capY, 0.001f); assertEquals(V163Edit.TEAL, o.capStroke); assertEquals(V163Edit.ORANGE, o.accent2)
    }

    @Test fun studioEqualsExportWithV163() {
        val fx = (javaClass.classLoader!!.getResourceAsStream("v146f/face_words.json") ?: java.io.File("src/test/resources/v146f/face_words.json").inputStream()).readBytes()
        val ws = V146FEdit.wordsOf(String(fx)).map { Word(it.w, (it.s * 1000).toLong(), (it.e * 1000).toLong()) }
        val total = ws.last().e + 1200; val face = NBox(0.42f, 0.37f, 0.74f, 0.66f)
        val o0 = ProOptions(scenes = CreatorReel.ID)
        val n = (total * 16).toInt()
        val p16 = ShortArray(n) { i -> val ms = i / 16L; if (ws.any { ms >= it.s && ms < it.e }) (9000 * kotlin.math.sin(i * 0.09)).toInt().toShort() else (30 * kotlin.math.sin(i * 1.3)).toInt().toShort() }
        val job = AutoEditJob("/tmp/none.mp4", durationMs = total, face = face, plan = AiPlan(words = ws), pro = o0)
        try {
            V163Edit.force = V163Edit.Cfg(pixabay = true)
            val ss = StudioSession(job, p16).build(o0)
            val db = Silence.frameDb(p16, 16000)
            val sp = Silence.speech(db, Silence.Opts(padMs = o0.padMs, minSilenceMs = o0.minSilenceMs), maxOf(total, db.size * 20L))
            val ex = V148Project.edl(sp, total, ProPlan(job.plan!!), face, o0, db, CutAudio.of(p16), FacingTrack.decode(null))
            assertEquals(ex.keep, ss.keep); assertEquals(ex.broll, ss.broll); assertEquals(ex.transitions, ss.transitions); assertEquals(ex.sfx, ss.sfx)
            assertEquals(ex.punches, ss.punches); assertEquals(ex.layers, ss.layers); assertTrue(ex.shadow && ss.shadow)
            assertTrue("Pixabay inserts from his words", ex.broll.any { V163Edit.isOurs(it) })
            assertTrue("no generic auto code card", ex.layers.none { V148CodeCard.isCode(it) && it.id < V148Project.UCODE0 })
            assertTrue(ex.transitions.any { it.kind in V163Edit.IN_KINDS })
            assertEquals(110, ex.opt.padMs); assertEquals(250, ex.opt.minSilenceMs)
            println("V163 project: keep ${ex.keep.size}, inserts ${ex.broll.filter { V163Edit.isOurs(it) }.map { V163Edit.queryOf(it) + "@" + it.t + "+" + it.dur }}, transitions ${ex.transitions.map { it.kind + "@" + it.t }}, sfx ${ex.sfx.size}, punches ${ex.punches.size}")
        } finally { V163Edit.force = null }
    }

    @Test fun editorSwitchesInOnePlace() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, SettingsTree.FRIDAY)).setup().get()
        val texts = all(a.window.decorView).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        assertTrue(texts.any { it.contains("Real editor (v1.63)") })
        assertTrue(Prefs.v163Broll && Prefs.v163Trans && Prefs.v163Shadow && Prefs.v163Tight)    // all ON by default
        assertEquals(V163Edit.Cfg(pixabay = false), V163Edit.cfg())
        Prefs.pixabayKey = "k"; assertTrue(V163Edit.cfg().pixabay); Prefs.pixabayKey = ""
    }
}
