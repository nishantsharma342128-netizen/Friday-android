package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V111VoiceTest {
    private val reply = "Haan Nishant bhai! 😎 Tumhari video ready hai... Maine 64.5 second ki clip ko 43 second ka bana diya — retake bhi kaat diya. " +
        "B.Tech mein AI/ML aur DSA dono seekh rahe ho? Pehle ek skill pe focus karo: JS ya Python. Kal 4:30 baje reminder dun? OTP 482913 kisi ko mat batana."

    @Test fun normalize_hinglishTechAndEmoji() {
        val n = SpeechPrep.normalize(reply)
        println(n)
        assertFalse(n.contains("😎"))
        assertTrue(n.contains("B Tech") && n.contains("AI aur ML") && n.contains("D S A") && n.contains("JavaScript"))
        assertTrue(n.contains("saade 4 baje") && n.contains("64 point 5 second"))
        assertTrue(n.contains("4 8 2 9 1 3"))
        assertFalse(n.contains("—") || n.contains("..."))
    }

    @Test fun pieces_shortFirst_pausesFromPunctuation() {
        val p = SpeechPrep.pieces(reply)
        p.forEach { println("${it.pauseAfterMs}ms | ${it.text}") }
        assertTrue(p.size >= 4)
        assertTrue("first ${p[0].text}", p[0].text.length <= 70)
        assertTrue(p.all { it.pauseAfterMs in 150..300 })
        assertTrue(p.any { it.pauseAfterMs == SpeechPrep.PAUSE_QUESTION })
        assertTrue(p.all { it.text.isNotBlank() })
        assertEquals("-6%", SpeechPrep.rate(1.0f))
        // dump for the desktop voice-sample render (Edge voice + real pauses)
        val f = File("build/v111_voice_pieces.tsv"); f.parentFile?.mkdirs()
        val sample = SpeechPrep.pieces(SpeechPrep.SAMPLE + " " + reply)
        f.writeText(sample.joinToString("\n") { "${it.pauseAfterMs}\t${it.text}\t${Hinglish.toDevanagari(it.text)}" })
    }

    @Test fun picker_hasIndianNeuralVoices() {
        val ids = SpeechPrep.PICKER.map { it.first }
        assertTrue("hi-IN-MadhurNeural" in ids && "hi-IN-SwaraNeural" in ids && "en-IN-PrabhatNeural" in ids && "en-IN-NeerjaExpressiveNeural" in ids)
    }
}
