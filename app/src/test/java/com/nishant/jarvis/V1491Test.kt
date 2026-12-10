package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.49.1: the offline "Hey JARVIS" wake word is gone (voice path = v1.48.1) + the overlay's "Kuch suna nahi — dobara bolo" and the logged error code. */
class V1491Test {
    private val main = File("src/main")

    @Test fun wakeWordFeatureIsGone() {
        for (c in listOf("OwwWake", "OwwUi", "OwwTflite", "OwwGate", "OwwDetector", "OwwModels"))
            assertTrue("$c must not exist", runCatching { Class.forName("com.nishant.jarvis.$c") }.isFailure)
        assertFalse("no oww models in assets", File(main, "assets/oww").exists())
        val gradle = File("build.gradle").readText()
        assertFalse(gradle.contains("org.tensorflow:tensorflow-lite")); assertFalse(gradle.contains("onnxruntime"))   // v1.64: only the Play-services TFLite (person mask) + arm abiFilters, no wake-word model
        val src = File(main, "java/com/nishant/jarvis")
        val hits = src.listFiles()!!.filter { it.name.endsWith(".kt") && it.readText().let { t -> t.contains("OwwWake") || t.contains("OwwUi") || t.contains("Hey JARVIS\" (offline)") } }
        assertTrue("wake word code left in: $hits", hits.isEmpty())
        // the recognizer wake loop is never paused by anything but his own "Jarvis bolte hi sune" toggle again (as in v1.48.1)
        assertFalse(File(src, "Assistant.kt").readText().contains("replacesRecognizer"))
        assertTrue(File(src, "JarvisService.kt").readText().contains("if (!Prefs.wakeWord) Assistant.pauseWake(true) else Assistant.pauseWake(false)"))
    }

    @Test fun versionIs1491() {
        assertTrue(AppVersion.CODE >= 54)   // v1.49.2 moved on (V1492Test checks the exact version)
        val g = File("build.gradle").readText()
        assertTrue(g.contains("versionCode ${AppVersion.CODE}"))
    }

    @Test fun overlayTextForNoSpeech() {
        assertEquals("Kuch suna nahi — dobara bolo", VoiceMiss.overlayText(7))
        assertEquals("Kuch suna nahi — dobara bolo", VoiceMiss.overlayText(6))
        assertEquals("Mic nahi mila (error 3) — dobara bolo", VoiceMiss.overlayText(3))
        assertEquals("Mic nahi mila (error 8) — dobara bolo", VoiceMiss.overlayText(8))
        assertNull("permission has its own spoken line", VoiceMiss.overlayText(9))
        assertNull("network has its own spoken line", VoiceMiss.overlayText(2))
        assertNull(VoiceMiss.overlayText(12))
    }

    @Test fun onlyMarkedSysLinesReachTheOverlay() {
        assertEquals(VoiceMiss.TEXT, VoiceMiss.fromLog("SYS", VoiceMiss.OVERLAY_PREFIX + VoiceMiss.TEXT))
        assertNull(VoiceMiss.fromLog("SYS", "Wake loop restart"))
        assertNull(VoiceMiss.fromLog("JARVIS", VoiceMiss.OVERLAY_PREFIX + "x"))
        assertNull(VoiceMiss.fromLog("YOU", VoiceMiss.OVERLAY_PREFIX + VoiceMiss.TEXT))
    }

    @Test fun debugReasonCarriesCodeAndMicLevel() {
        val silent = VoiceMiss.debugReason(7, "manual", 0f)
        assertTrue(silent, silent.startsWith("mic error 7 (NO_MATCH) · manual · max level 0.00"))
        assertTrue(silent, silent.contains("mic chup tha"))
        val spoke = VoiceMiss.debugReason(6, "gesture", 0.62f)
        assertTrue(spoke, spoke.contains("SPEECH_TIMEOUT") && spoke.contains("0.62") && !spoke.contains("chup"))
        assertTrue(VoiceMiss.debugReason(8, "wake", 0f).contains("RECOGNIZER_BUSY"))
        assertEquals("UNKNOWN", VoiceMiss.name(99))
        assertTrue("fits the 120-char debug log field", VoiceMiss.debugReason(15, "followup", 0.01f).length <= 120)
    }

    // ---- v1.49.1 mic hand-off: wake loop ON/OFF × overlay / orb / in-app / wake-hit start; every end path resumes the wake loop

    @Test fun handoffDelays() {
        assertEquals("no wake session: v1.71 short 60 ms chirp gap (was 160)", 60L, MicHandoff.startDelay(false, true, 10_000))
        assertEquals("no chirp, no wake: start now", 0L, MicHandoff.startDelay(false, false, 10_000))
        assertEquals("wake recognizer just destroyed: wait for the mic", 450L, MicHandoff.startDelay(true, true, 0))
        assertEquals(450L, MicHandoff.startDelay(true, false, 0))
        assertEquals("partly settled already", 250L, MicHandoff.startDelay(true, false, 200))
        assertEquals("long settled: chirp gap only", 60L, MicHandoff.startDelay(true, true, 5_000))
        assertTrue(MicHandoff.RESUME_AFTER_MS >= 500)
    }

    @Test fun retryOnlyStartRefusalsOnce() {
        for (c in listOf(3, 5, 8, 11)) assertTrue("code $c", MicHandoff.retryCommand(c, false, 0, 300))
        assertFalse("second refusal is reported", MicHandoff.retryCommand(8, false, 1, 300))
        assertFalse("already heard him", MicHandoff.retryCommand(8, true, 0, 300))
        assertFalse("late error is a real error", MicHandoff.retryCommand(5, false, 0, 6_000))
        for (c in listOf(1, 2, 4, 6, 7, 9, 12, 13)) assertFalse("code $c", MicHandoff.retryCommand(c, false, 0, 300))
    }

    private val starts = listOf("overlay", "orb", "in-app", "wake-hit")

    @Test fun wakeOnEveryStartStopsWakeFirstAndResumesOnEveryEnd() {
        for (origin in starts) for (end in listOf("results", "no-match", "timeout", "busy-twice", "busy-then-results", "network")) {
            val m = MicHandoff.Machine(wakeOn = true)
            assertEquals(MicHandoff.Machine.S.WAKE, m.state)
            val d = m.request(withChirp = origin != "wake-hit" || true)
            assertEquals("$origin: wake stopped first", "stopWake", m.log.first())
            assertTrue("$origin: waits for the mic ($d)", d >= MicHandoff.SETTLE_AFTER_WAKE_MS)
            assertFalse("$origin: wake loop can't grab the mic while pending", m.wakeTries())
            m.started(); assertEquals(MicHandoff.Machine.S.COMMAND, m.state)
            assertFalse("$origin: nor while the command listens", m.wakeTries())
            when (end) {
                "results" -> m.results()
                "no-match" -> assertFalse(m.error(7, false, 5_000))
                "timeout" -> m.timeout()
                "busy-twice" -> { assertTrue(m.error(8, false, 200)); assertFalse(m.wakeTries()); m.started(); assertFalse(m.error(8, false, 200)) }
                "busy-then-results" -> { assertTrue(m.error(5, false, 200)); m.started(); m.results() }
                "network" -> assertFalse(m.error(2, true, 3_000))
            }
            assertEquals("$origin/$end ends idle", MicHandoff.Machine.S.IDLE, m.state)
            assertTrue("$origin/$end resumes the wake loop: ${m.log}", m.log.last().startsWith("resumeWake"))
            assertTrue("$origin/$end wake loop back", m.wakeTries())
        }
    }

    @Test fun wakeOffNeverStartsTheWakeLoop() {
        for (origin in starts) for (end in listOf("results", "no-match", "timeout", "busy-then-results")) {
            val m = MicHandoff.Machine(wakeOn = false)
            assertEquals(MicHandoff.Machine.S.IDLE, m.state)
            assertEquals("$origin: no wake to stop → v1.71 60 ms chirp gap", MicHandoff.CHIRP_MS, m.request(withChirp = true))
            assertFalse(m.log.contains("stopWake"))
            m.started()
            when (end) { "results" -> m.results(); "no-match" -> m.error(6, false, 5_000); "timeout" -> m.timeout(); else -> { m.error(8, false, 100); m.started(); m.results() } }
            assertEquals(MicHandoff.Machine.S.IDLE, m.state)
            assertFalse("$origin/$end: ${m.log}", m.log.any { it.startsWith("resumeWake") })
            assertFalse(m.wakeTries())
        }
    }

    @Test fun assistantWiresTheHandoff() {
        val a = File(main, "java/com/nishant/jarvis/Assistant.kt").readText()
        // cancelled sessions are fenced, pending commands block the wake loop, retries + the debug log live in the error path
        assertTrue(a.contains("commandSession++ }"))
        assertTrue(a.contains("if (m == Mode.WAKE && commandPending) return"))
        assertTrue(a.contains("MicHandoff.startDelay("))
        assertTrue(a.contains("MicHandoff.retryCommand(error, cmdHeard, cmdRetries"))
        assertTrue(a.contains("VoiceMiss.debugReason(error, listenOrigin, cmdMaxRms)"))
        assertTrue(a.contains("fun stopAllListening() { cancelPendingCommand(); stopRecognizer() }"))
        // the Settings ON/OFF for the old wake word is still there and drives the loop
        assertTrue(File(main, "java/com/nishant/jarvis/SettingsActivity.kt").readText().contains("Prefs.wakeWord) { Prefs.wakeWord = it; JarvisService.refresh(this) }"))
        assertTrue(a.contains("if (!serviceActive || !Prefs.wakeWord || wakePaused) return"))
    }
}
