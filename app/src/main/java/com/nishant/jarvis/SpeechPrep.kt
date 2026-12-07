package com.nishant.jarvis

/**
 * v1.11 "voice aur jyada natural": text prep for the neural voice, on top of [TtsText.clean].
 *  - tech words / abbreviations said the way an Indian creator says them ("B.Tech" -> "B Tech", "AI/ML" -> "AI aur ML",
 *    "API" -> "A P I", "JS" -> "JavaScript"), long digit strings read digit by digit, times "4:30" -> "4 baj kar 30";
 *  - emojis / markdown / URLs stripped (TtsText);
 *  - punctuation becomes PAUSES: the reply is cut into sentence pieces and each piece carries the silence that follows
 *    it (comma piece 150 ms, sentence 220 ms, question 280 ms). The free Edge voice rejects SSML <break> (checked
 *    2026-10-26: "No audio was received"), so pauses are real silence between pieces at playback;
 *  - a slightly slower rate (x0.94) than the user's speed setting.
 * The first piece is kept short so the first sentence plays while the rest is still being synthesised.
 * Pure Kotlin, unit-tested (V111VoiceTest).
 */
object SpeechPrep {
    data class Piece(val text: String, val pauseAfterMs: Int)

    const val RATE_FACTOR = 0.94f
    const val PAUSE_COMMA = 150
    const val PAUSE_SENTENCE = 220
    const val PAUSE_QUESTION = 280

    /** Voices offered in Settings › Awaaz (checked against Edge's live voice list on 2026-10-26). */
    val PICKER = listOf(
        "boss:ava" to "Ava Boss · Hindi + English, female ★ (tez + confident)",
        "boss:swara" to "Swara Boss · Hindi/Hinglish, female",
        "boss:emma" to "Emma Boss · Hindi + English, female",
        "hi-IN-MadhurNeural" to "Madhur · Hindi/Hinglish, male ★",
        "hi-IN-SwaraNeural" to "Swara · Hindi/Hinglish, female",
        "en-IN-PrabhatNeural" to "Prabhat · Indian English, male",
        "en-IN-NeerjaExpressiveNeural" to "Neerja Expressive · Indian English, female",
        "en-IN-NeerjaNeural" to "Neerja · Indian English, female",
        "en-US-AndrewMultilingualNeural" to "Andrew · Hindi + English, male",
        "en-US-AvaMultilingualNeural" to "Ava · Hindi + English, female",
        "en-US-EmmaMultilingualNeural" to "Emma · Hindi + English, female",
    )
    const val SAMPLE = "Haan Nishant, main Friday hoon. Tumhari 64 second ki video ab 43 second ki ban gayi hai, aur retake bhi kat gaya. Kya main ise YouTube pe daal doon?"

    private val TECH = listOf(
        "\\bB\\.\\s?Tech\\b" to "B Tech", "\\bM\\.\\s?Tech\\b" to "M Tech", "\\bB\\.\\s?Sc\\b" to "B S C", "\\bBCA\\b" to "B C A", "\\bMCA\\b" to "M C A",
        "\\bAI\\s?/\\s?ML\\b" to "AI aur ML", "\\bUI\\s?/\\s?UX\\b" to "U I, U X", "\\bAPIs\\b" to "A P Is", "\\bAPI\\b" to "A P I", "\\bDSA\\b" to "D S A",
        "\\bJS\\b" to "JavaScript", "\\bTS\\b" to "TypeScript", "\\bHTML\\b" to "H T M L", "\\bCSS\\b" to "C S S", "\\bSQL\\b" to "sequel",
        "\\bGitHub\\b" to "Git Hub", "\\bVS\\s?Code\\b" to "V S Code", "\\bnpm\\b" to "N P M", "\\bOK\\b" to "okay", "(?i)\\bwi-?fi\\b" to "wifi",
        "\\bC\\+\\+" to "C plus plus", "\\bC#" to "C sharp", "\\.NET\\b" to "dot net", "\\bNode\\.js\\b" to "Node J S", "\\bReact\\.js\\b" to "React",
        "\\bIIT\\b" to "I I T", "\\bCSE\\b" to "C S E", "\\bPDF\\b" to "P D F", "\\bURL\\b" to "U R L", "\\bOTP\\b" to "O T P", "\\bUPI\\b" to "U P I",
        "\\bYT\\b" to "YouTube", "\\bIG\\b" to "Instagram", "\\binsta\\b" to "Insta", "\\bpls\\b" to "please",
    )

    fun normalize(raw: String): String {
        var s = raw
        for ((re, rep) in TECH) s = s.replace(Regex(re), rep)
        // times: "4:30 baje" -> "saade 4 baje", "4:15" -> "4 baj kar 15 minute" (before TtsText turns ':' into a pause)
        s = s.replace(Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b(\\s*baje)?")) { m ->
            val h = m.groupValues[1].trimStart('0').ifBlank { "0" }; val mm = m.groupValues[2].trimStart('0'); val baje = m.groupValues[3].isNotBlank()
            when { mm.isEmpty() -> "$h baje"; mm == "30" -> "saade $h" + (if (baje) " baje" else ""); else -> "$h baj kar $mm minute" + (if (baje) " pe" else "") }
        }
        // decimals are one number, not a sentence end: 64.5 -> 64 point 5
        s = s.replace(Regex("(\\d)\\.(\\d)"), "$1 point $2")
        // long digit runs (phone numbers, OTPs) digit by digit
        s = s.replace(Regex("\\b\\d{6,}\\b")) { m -> m.value.toCharArray().joinToString(" ") }
        // dashes / colons / ellipses are spoken pauses, not words
        s = s.replace(Regex("\\s[-–—]\\s"), ", ").replace("…", ", ").replace(Regex("\\.{3,}"), ", ")
        s = TtsText.clean(s, hinglish = true)
        s = s.replace(Regex("\\s*:\\s*"), ", ").replace(Regex(",\\s*,+"), ",").replace(Regex("\\s+"), " ").trim()
        return s
    }

    /** Sentence pieces with the pause after each. The first piece stays short so audio starts fast. */
    fun pieces(raw: String): List<Piece> {
        val text = normalize(raw)
        if (text.isBlank()) return emptyList()
        val sentences = Regex("[^.!?।]+(?:[.!?।]+|$)").findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
        val out = ArrayList<Piece>()
        for ((si, sen) in sentences.withIndex()) {
            val end = sen.last()
            val pause = when (end) { '?' -> PAUSE_QUESTION; '!' -> 240; else -> PAUSE_SENTENCE }
            // a long sentence (or the very first one) splits at a comma so the voice breathes there
            val limit = if (si == 0) 70 else 160
            if (sen.length > limit && sen.contains(", ")) {
                val parts = ArrayList<String>(); var cur = ""
                for (p in sen.split(", ")) {
                    val cand = if (cur.isEmpty()) p else "$cur, $p"
                    if (cur.isNotEmpty() && cand.length > limit) { parts.add("$cur,"); cur = p } else cur = cand
                }
                if (cur.isNotEmpty()) parts.add(cur)
                parts.forEachIndexed { i, p -> out.add(Piece(p.trim(), if (i == parts.size - 1) pause else PAUSE_COMMA)) }
            } else out.add(Piece(sen, pause))
        }
        // merge tiny pieces ("Haan." "Theek hai.") into the next one, keeping the first piece short (<= 40 chars)
        val merged = ArrayList<Piece>()
        for (p in out) {
            val last = merged.lastOrNull()
            val cap = if (merged.size == 1) 40 else 160
            if (last != null && last.text.length < 18 && last.text.length + p.text.length + 1 <= cap) merged[merged.size - 1] = Piece(last.text + " " + p.text, p.pauseAfterMs)
            else merged.add(p)
        }
        return merged
    }

    fun rate(speed: Float) = EdgeTts.ratePct(speed * RATE_FACTOR)
}
