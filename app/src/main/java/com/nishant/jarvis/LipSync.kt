package com.nishant.jarvis

/**
 * v1.2 lip sync: turns spoken text into a viseme timeline for the 3D face.
 * Visemes: A, E, I, O, U (vowel shapes), M (M/B/P lips closed), F (F/V), R (other consonants, "rest"), X (silence/pause).
 * Pure Kotlin so it is unit-tested; the face (assets/face.html) interpolates between shapes.
 */
object LipSync {
    const val VISEMES = "AEIOUMFRX"

    /** Letters of one word -> viseme sequence (consecutive duplicates merged). Devanagari is transliterated first. */
    fun visemes(word: String): List<Char> {
        var w = word.lowercase()
        if (TextUtil.hasDevanagari(w)) w = TextUtil.transliterate(w).lowercase()
        w = w.filter { it in 'a'..'z' || it in '0'..'9' }
        val out = ArrayList<Char>()
        fun add(c: Char) { if (out.isEmpty() || out.last() != c) out.add(c) }
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val n = if (i + 1 < w.length) w[i + 1] else ' '
            val two = "$c$n"
            when (two) {
                "oo" -> { add('U'); i += 2; continue }
                "ee" -> { add('I'); i += 2; continue }
                "aa" -> { add('A'); i += 2; continue }
                "ai", "ay", "ei" -> { add('E'); i += 2; continue }
                "au", "aw", "ou", "ow" -> { add('O'); i += 2; continue }
                "ph" -> { add('F'); i += 2; continue }
                "th", "sh", "ch", "gh", "kh", "dh", "bh" -> {
                    add(if (c == 'b') 'M' else 'R'); i += 2; continue
                }
            }
            when (c) {
                'a' -> add('A')
                'e' -> add('E')
                'i', 'y' -> add('I')
                'o' -> add('O')
                'u', 'w', 'q' -> add('U')
                'm', 'b', 'p' -> add('M')
                'f', 'v' -> add('F')
                'h' -> if (out.isEmpty()) add('R') // a lone 'h' mid-word is breath, not a shape
                in '0'..'9' -> { add('R'); add('E') }
                else -> add('R')
            }
            i++
        }
        return out
    }

    /** Rough spoken length of a word in ms at [rate] (1.0 = normal). */
    fun wordMs(word: String, rate: Float = 1f): Int {
        val letters = word.count { it.isLetterOrDigit() }.coerceAtLeast(1)
        val r = rate.coerceIn(0.3f, 3f)
        return ((70 + 62 * letters) / r).toInt().coerceIn(110, 1600)
    }

    /** Spread [durMs] over the word's visemes: vowels hold longer than consonants. */
    fun wordTimeline(word: String, durMs: Int): List<Pair<Char, Int>> {
        val v = visemes(word)
        if (v.isEmpty()) return emptyList()
        val weights = v.map { when (it) { 'A', 'E', 'I', 'O', 'U' -> 1.6f; 'M' -> 1.0f; 'F' -> 1.0f; else -> 0.8f } }
        val total = weights.sum()
        val out = ArrayList<Pair<Char, Int>>()
        var used = 0
        for ((k, c) in v.withIndex()) {
            val d = if (k == v.lastIndex) durMs - used else (durMs * weights[k] / total).toInt()
            out.add(c to d.coerceAtLeast(30)); used += d
        }
        return out
    }

    /** Fallback when the TTS engine never reports word ranges: the whole text, word by word, with pauses at punctuation. */
    fun textTimeline(text: String, rate: Float = 1f): List<Pair<Char, Int>> {
        val out = ArrayList<Pair<Char, Int>>()
        val r = rate.coerceIn(0.3f, 3f)
        val tokens = Regex("[\\p{L}\\p{M}\\p{N}']+|[.,!?;:\u0964]").findAll(text).map { it.value }.toList()
        for (tok in tokens) {
            if (tok.length == 1 && tok[0] in ".,!?;:\u0964") {
                out.add('X' to ((if (tok == ",") 160 else 280) / r).toInt())
                continue
            }
            out.addAll(wordTimeline(tok, wordMs(tok, rate)))
            out.add('X' to (45 / r).toInt())
        }
        return out
    }

    /**
     * v1.3: exact timeline from the neural voice's WordBoundary events (offset/duration in ms from audio start).
     * Gaps between words become closed-mouth 'X'; each word's visemes are spread over its real duration.
     */
    fun boundaryTimeline(words: List<EdgeTts.Word>): List<Pair<Char, Int>> {
        val out = ArrayList<Pair<Char, Int>>()
        var cursor = 0
        for (w in words.sortedBy { it.offsetMs }) {
            if (w.offsetMs > cursor) out.add('X' to (w.offsetMs - cursor))
            val start = maxOf(w.offsetMs, cursor)
            val dur = (w.offsetMs + w.durMs - start).coerceAtLeast(40)
            val tl = wordTimeline(w.text, dur)
            if (tl.isEmpty()) out.add('R' to dur) else out.addAll(tl)
            cursor = start + (if (tl.isEmpty()) dur else tl.sumOf { it.second })
        }
        return out
    }

    fun toJson(seq: List<Pair<Char, Int>>): String =
        seq.joinToString(",", "[", "]") { "[\"${it.first}\",${it.second}]" }
}
