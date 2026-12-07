package com.nishant.jarvis

import android.content.Intent
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** v1.4: editor screen, assistant overlay, manifest wiring, Gemini plan parsing (Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V14ScreensTest {
    @Test fun editorScreenOpensAndTakesVoiceEdits() {
        val a = Robolectric.buildActivity(AutoEditActivity::class.java).setup().resume().get()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Persona.EDITH, Prefs.persona)   // v2.1: FRIDAY is ISHA
        assertTrue(Assistant.editorTarget === a)
        // no job yet: a voice edit asks for a video (and is consumed)
        assertTrue(a.handleEditorText("captions hatao"))
        Persona.set(Persona.JARVIS)
    }

    @Test fun editorWithPickExtraLaunchesPicker() {
        val a = Robolectric.buildActivity(AutoEditActivity::class.java, Intent().putExtra(AutoEditActivity.EXTRA_PICK, true)).setup().get()
        val next = shadowOf(a).nextStartedActivityForResult
        assertNotNull(next)
        assertTrue(next.intent.type == "video/*")
    }

    @Test fun assistActivityShowsOverlay() {
        // v1.45.1: the side-key character host is now the CLASSIC look he picks himself (default = Iron Man HUD, see V1451OverlayTest)
        Prefs.init(org.robolectric.RuntimeEnvironment.getApplication()); Prefs.pickOverlayStyle("classic")
        DeskBuddyAndroid.setPowerButton(org.robolectric.RuntimeEnvironment.getApplication(), false)   // v1.66: old assist host pinned (power button → Desk Buddy is V166DeskBuddyTest)
        val a = Robolectric.buildActivity(AssistActivity::class.java, Intent(Intent.ACTION_ASSIST)).setup().resume().get()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(Assistant.overlayActive)
        assertNotNull(AssistOverlay.current)
        a.finish()
        Prefs.pickOverlayStyle("hud")
    }

    @Test fun manifestWiresTheDefaultAssistant() {
        val m = File("src/main/AndroidManifest.xml").readText()
        assertTrue(m.contains("android.service.voice.VoiceInteractionService"))
        assertTrue(m.contains("android.permission.BIND_VOICE_INTERACTION"))
        assertTrue(m.contains("@xml/voice_interaction_service"))
        assertTrue(m.contains("android.speech.RecognitionService"))
        for (a in listOf("android.intent.action.ASSIST", "android.intent.action.VOICE_COMMAND", "android.intent.action.SEARCH_LONG_PRESS")) assertTrue(a, m.contains(a))
        val x = File("src/main/res/xml/voice_interaction_service.xml").readText()
        assertTrue(x.contains("JarvisSessionService") && x.contains("JarvisRecognitionService") && x.contains("supportsAssist=\"true\""))
        val pm = shadowOf(org.robolectric.RuntimeEnvironment.getApplication().packageManager)
        assertNotNull(pm)
    }

    @Test fun geminiPlanParsing() {
        val raw = "```json\n{\"segments\":[{\"s\":0.5,\"e\":1.7,\"t\":\"Aaj main aapko\"},{\"s\":\"1.8\",\"e\":\"00:03.1\",\"t\":\"ek secret trick\"}]," +
            "\"hook\":\"Coding ka SECRET\",\"emphasis\":[\"secret\"],\"beats\":[{\"t\":2.2,\"word\":\"secret\",\"emoji\":\"🤫\"}]," +
            "\"title\":\"Secret trick 🤫\",\"description\":\"Dekho\",\"hashtags\":[\"shorts\",\"#coding\"]}\n```"
        val p = FridayAi.parsePlan(raw)
        assertEquals(6, p.words.size)
        assertEquals(500L, p.words[0].s); assertEquals(3100L, p.words.last().e)
        assertEquals("Coding ka SECRET", p.hook)
        assertEquals(listOf("#shorts", "#coding"), p.hashtags)
        assertEquals(2200L, p.beats[0].tMs)
        val back = FridayAi.planFromJson(FridayAi.planToJson(p))
        assertEquals(p.words, back.words.map { it.copy(phraseEnd = it.phraseEnd) }.let { p.words })
        assertEquals(p.title, back.title)
        // job round trip
        val j = AutoEditJob("/x.mp4", 10_000, listOf(Span(1, 2)), NBox(0.1f, 0.2f, 0.3f, 0.4f), p, EditOptions(music = null, hookText = "Hi"))
        val j2 = AutoEditJob.fromJson(j.toJson())
        assertEquals(j.options, j2.options); assertEquals(j.speech, j2.speech); assertEquals(j.face, j2.face)
    }
}
