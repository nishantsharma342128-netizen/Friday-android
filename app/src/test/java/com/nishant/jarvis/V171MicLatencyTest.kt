package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.71 mic latency: warm recognizer reuse rules, short chirp gap, instant listening UI, no sync log I/O on the tap path. */
class V171MicLatencyTest {
    @Test fun parkOnlyAfterCleanEnd() {
        assertTrue(MicWarm.shouldPark(null)); assertTrue(MicWarm.shouldPark(MicWarm.CANCELLED)); assertTrue(MicWarm.shouldPark(6)); assertTrue(MicWarm.shouldPark(7))
        for (code in listOf(3, 5, 8, 11, 2, 4, 9)) assertFalse("error $code gets a fresh recognizer", MicWarm.shouldPark(code))
        assertTrue(MicWarm.reuse(true, 1_000)); assertFalse(MicWarm.reuse(false, 1_000)); assertFalse(MicWarm.reuse(true, MicWarm.MAX_PARK_MS)); assertFalse(MicWarm.reuse(true, -5))
    }
    @Test fun availabilityCached() {
        assertTrue(MicWarm.needsAvailCheck(0L, false, 1_000))
        assertFalse(MicWarm.needsAvailCheck(1_000, true, 1_000 + MicWarm.AVAIL_TTL_MS - 1))
        assertTrue(MicWarm.needsAvailCheck(1_000, true, 1_000 + MicWarm.AVAIL_TTL_MS))
        assertTrue("a 'no' is re-checked every time", MicWarm.needsAvailCheck(1_000, false, 1_001))
    }
    @Test fun tapStartsFast() {
        assertTrue("chirp gap ≤ 60 ms (was 160)", MicHandoff.startDelay(false, true, 10_000) <= 60L)
        assertEquals(0L, MicHandoff.startDelay(false, false, 10_000))
        assertEquals("wake hand-off still waits for the mic", 450L, MicHandoff.startDelay(true, true, 0))
        assertTrue(MicWarm.instantUi("manual")); assertTrue(MicWarm.instantUi("gesture")); assertFalse(MicWarm.instantUi("wake")); assertFalse(MicWarm.instantUi("followup"))
    }
    @Test fun assistantWiresWarmMic() {
        val a = File("src/main/java/com/nishant/jarvis/Assistant.kt").readText()
        assertTrue(a.contains("takeSpare(m)?.let { return it }"))
        assertTrue(a.contains("releaseRec(r, Mode.COMMAND, null)"))
        assertTrue(a.contains("if (MicWarm.instantUi(origin)) { keepListeningUi = true; setState(JState.LISTENING)"))
        assertTrue(a.contains("if (!recognitionAvailable())"))
        assertTrue(a.contains("fun prewarmMic()") && a.contains("checkRecognitionSupport"))
        assertTrue(File("src/main/java/com/nishant/jarvis/MainActivity.kt").readText().contains("Assistant.prewarmMic()"))
        val d = File("src/main/java/com/nishant/jarvis/MicDiag.kt").readText()
        assertTrue("log file writes off the main thread", d.contains("io.execute { append(d, line) }"))
    }
}
