package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LipSyncTest {
    @Test fun lettersToVisemes() {
        assertEquals(listOf('M', 'A', 'R', 'E'), LipSync.visemes("Bande"))
        assertEquals(listOf('R', 'E', 'R', 'O'), LipSync.visemes("hello"))
        assertEquals(listOf('M', 'U', 'R'), LipSync.visemes("moon"))
        assertEquals(listOf('F', 'I', 'F', 'E'), LipSync.visemes("five"))
        assertEquals(listOf('R', 'A', 'M', 'I'), LipSync.visemes("Kaabi"))
        assertTrue(LipSync.visemes("नमस्ते").isNotEmpty())
        assertTrue(LipSync.visemes("...").isEmpty())
        LipSync.visemes("JARVIS online, 42 degree!").forEach { assertTrue(LipSync.VISEMES.contains(it)) }
    }

    @Test fun wordTimelineSumsToDuration() {
        val tl = LipSync.wordTimeline("jarvis", 400)
        assertEquals(400, tl.sumOf { it.second })
        assertTrue(tl.first { it.first == 'A' }.second > tl.first { it.first == 'R' }.second)
    }

    @Test fun fasterSpeechIsShorter() {
        assertTrue(LipSync.wordMs("namaste", 2f) < LipSync.wordMs("namaste", 1f))
        val slow = LipSync.textTimeline("Good evening Nishant. JARVIS online.", 0.8f).sumOf { it.second }
        val fast = LipSync.textTimeline("Good evening Nishant. JARVIS online.", 1.5f).sumOf { it.second }
        assertTrue(fast < slow)
        assertTrue(LipSync.textTimeline("Hi, boss.", 1f).any { it.first == 'X' })
    }

    @Test fun json() {
        assertEquals("[[\"A\",100],[\"M\",50]]", LipSync.toJson(listOf('A' to 100, 'M' to 50)))
    }
}
