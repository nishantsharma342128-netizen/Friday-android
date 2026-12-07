package com.nishant.jarvis

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Hits the real free Edge neural TTS: JARVIS_LIVE=1 ./gradlew testDebugUnitTest --tests '*EdgeTtsLiveTest*' */
class EdgeTtsLiveTest {
    @Test fun synthesizesHinglishWithWordBoundaries() {
        assumeTrue(System.getenv("JARVIS_LIVE") == "1")
        for (v in EdgeTts.VOICES.map { it.first }) {
            val r = EdgeTts.synth("Haan boss, main ready hoon. Bataiye kya karna hai?", v, EdgeTts.ratePct(0.95f))
            println("$v: ${r.mp3.size} bytes, ${r.words.size} words: ${r.words.take(4)}")
            assertTrue(r.mp3.size > 5000)
            assertTrue(r.words.size >= 5)
            if (v == EdgeTts.DEFAULT_VOICE) File(System.getProperty("java.io.tmpdir"), "jarvis_kotlin_tts.mp3").writeBytes(r.mp3)
        }
    }
}
