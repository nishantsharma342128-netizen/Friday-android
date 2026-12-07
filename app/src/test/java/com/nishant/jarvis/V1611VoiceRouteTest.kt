package com.nishant.jarvis

import android.Manifest
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** v1.61.1: the real router (Assistant.handleText) gives a SPOKEN Devanagari / punctuated command the same plan as the TYPED one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V1611VoiceRouteTest {
    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        Prefs.onboarded = true
        Assistant.init(app)
        reset()
    }
    @After fun tearDown() { repeat(15) { idle(); Thread.sleep(100) }; reset() }   // let the tool layer's own thread land, then leave no plan running
    fun reset() { McuAgent.cancelForNew(); PowerPack.cancelForNew(); PowerPack.chainRunning = false; Assistant.pendingFollowUp = null; ActionLog.clear() }
    private fun idle() = repeat(5) { shadowOf(Looper.getMainLooper()).idle() }

    /** The plan lines JARVIS logged for [text] (team checklist / chain steps), with his own words as the YOU line. */
    private fun run(text: String, voice: Boolean, until: (List<String>) -> Boolean = { plan(it) != null }): List<String> {
        reset(); val n0 = Assistant.log.size
        Assistant.handleText(text, fromVoice = voice)
        var got: List<String> = emptyList()
        for (i in 0 until 60) { idle(); got = Assistant.log.drop(n0).map { it.who + ":" + it.text }; if (until(got)) break; Thread.sleep(100) }   // the v1.45 tool layer answers on its own thread
        return got
    }
    private fun plan(lines: List<String>) = lines.firstOrNull { it.contains("kaam:") || it.contains("steps:") }?.substringAfter(":")?.lowercase()?.replace("⏳", "")?.replace(Regex("\\s+"), " ")?.trim()

    @Test fun spokenFormsGetTheTypedPlan() {
        val typed = run("YouTube kholo aur search pe tap karo", voice = false)
        val want = plan(typed)
        assertTrue("typed plan: $typed", want != null && want.contains("youtube kholo") && want.contains("search pe tap karo"))
        for (f in listOf("यूट्यूब खोलो और सर्च पे टैप करो", "YouTube खोलो और search पे tap करो", "YouTube kholo, aur Search pe tap karo.", "जार्विस यूट्यूब खोलो और सर्च पे टैप करो")) {
            val got = run(f, voice = true)
            assertEquals("$f → $got", want, plan(got))
            assertTrue("he sees his own words: $got", got.first() == "YOU:$f")
            assertFalse("not the chat brain: $got", got.any { it.contains("Gemini key chahiye") })
        }
    }

    @Test fun aNewSpokenChainIsNeverOneTap() {
        run("YouTube kholo aur search pe tap karo", voice = false); assertTrue(PowerPack.chainRunning)   // leaves a team plan "running" (no real phone here)
        val n0 = Assistant.log.size
        Assistant.handleText("यूट्यूब खोलो और सर्च पे टैप करो", fromVoice = true)
        var got: List<String> = emptyList()
        for (i in 0 until 60) { idle(); got = Assistant.log.drop(n0).map { it.who + ":" + it.text }; if (plan(got) != null) break; Thread.sleep(100) }
        assertTrue("$got", got.any { it.contains("Pichla kaam roka") })
        assertTrue("$got", plan(got)?.contains("search pe tap karo") == true)
        assertFalse("$got", ActionLog.entries().any { it.action == "Tap" && it.heard.contains("kholo") })
    }

    @Test fun singleSpokenTapIsATap() {
        val got = run("सर्च पे टैप करो", voice = true) { ActionLog.entries().any { e -> e.action == "Tap" } }
        assertTrue("$got", ActionLog.entries().any { it.action == "Tap" && it.source == ActionSource.VOICE })
        assertFalse("$got", got.any { it.contains("Gemini key chahiye") })
    }
}
