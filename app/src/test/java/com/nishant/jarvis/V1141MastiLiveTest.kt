package com.nishant.jarvis

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Renders 2 Masti lines per persona through the app's own voice pipeline (clean → pieces → masti preset → Edge), each in its default voice:
 *  JARVIS_LIVE=1 MASTI_OUT=/tmp/masti ./gradlew testDebugUnitTest --tests '*V1141MastiLiveTest*' */
class V1141MastiLiveTest {
    @Test fun renderSample() {
        assumeTrue(System.getenv("JARVIS_LIVE") == "1")
        val out = File(System.getenv("MASTI_OUT") ?: "/tmp/masti").apply { mkdirs() }
        val lines = listOf(
            "boss:ava" to "Torch on. Waise aapki smile se hi light ho jaati 😏",
            "boss:ava" to "Ho gaya Boss. Kuch aur, ya bas mujhe yaad kar rahe the? 😏",
            Persona.FRIDAY_DEFAULT_VOICE to "Itni der baad yaad aayi meri, Boss? 😏",
            Persona.FRIDAY_DEFAULT_VOICE to "Shuru kar rahi hoon. Ye reel itni hot banegi ki views khud aa jayenge 🔥",
            Persona.EDITH_DEFAULT_VOICE to "Ho gaya Boss! Tumhara code compile ho gaya, ab mera dil bhi 😉",
            Persona.EDITH_DEFAULT_VOICE to "Bug fix kar diya Boss, thank you mein coffee chalegi ☕")
        val list = StringBuilder(); val info = StringBuilder()
        var n = 0
        for ((li, pair) in lines.withIndex()) {
            val (v, line) = pair
            val pre = EdgeTts.resolve(Masti.VOICE_PREFIX + v)
            val rate = EdgeTts.addPct(SpeechPrep.rate(1.0f), pre.rateAdj)
            info.append("$li $v -> ${pre.voice} rate=$rate pitch=${EdgeTts.pitchHz(pre.pitchHz)}\n")
            for (p in SpeechPrep.pieces(TtsText.clean(line, true))) {
                val text = if (Hinglish.needsDevanagari(pre.voice)) Hinglish.toDevanagari(p.text) else p.text
                val r = EdgeTts.synth(text, pre.voice, rate, EdgeTts.pitchHz(pre.pitchHz))
                val f = File(out, "p%02d.mp3".format(n++)); f.writeBytes(r.mp3)
                list.append("${f.name}\t${p.pauseAfterMs}\t$li\n")
            }
        }
        File(out, "list.tsv").writeText(list.toString()); File(out, "info.txt").writeText(info.toString())
    }
}
