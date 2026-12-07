package com.nishant.jarvis

import java.util.Locale

/** Pure text helpers: Devanagari -> Latin, normalisation, fuzzy matching. No Android deps (unit-tested). */
object TextUtil {

    private val consonants = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "n",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh",
        'ष' to "sh", 'स' to "s", 'ह' to "h", 'ळ' to "l",
        '\u0958' to "q", '\u0959' to "kh", '\u095A' to "g", '\u095B' to "z", '\u095C' to "r",
        '\u095D' to "rh", '\u095E' to "f", '\u095F' to "y"
    )
    private val nuktaForms = mapOf('ज' to "z", 'फ' to "f", 'ड' to "r", 'ढ' to "rh", 'क' to "q", 'ख' to "kh", 'ग' to "g")
    private val vowels = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo",
        'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e"
    )
    private val matras = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo", 'ृ' to "ri",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", 'ॉ' to "o", 'ॅ' to "e"
    )
    private const val VIRAMA = '्'
    private const val NUKTA = '़'

    fun hasDevanagari(s: String): Boolean = s.any { it in '\u0900'..'\u097F' }

    /** Rough, readable Devanagari -> Latin transliteration (schwa dropped at word end). */
    fun transliterate(input: String): String {
        if (!hasDevanagari(input)) return input
        val sb = StringBuilder()
        var i = 0
        val s = input
        while (i < s.length) {
            val c = s[i]
            val next = if (i + 1 < s.length) s[i + 1] else ' '
            when {
                consonants.containsKey(c) -> {
                    var base = consonants[c]!!
                    var j = i + 1
                    if (next == NUKTA) { base = nuktaForms[c] ?: base; j++ }
                    sb.append(base)
                    val after = if (j < s.length) s[j] else ' '
                    when {
                        after == VIRAMA -> j++
                        matras.containsKey(after) -> { sb.append(matras[after]); j++ }
                        isDevaLetter(after) -> {
                            // schwa deletion: "karna" not "karana" — drop the inherent 'a' when this
                            // consonant follows a vowel and the next consonant carries its own vowel sign.
                            val after2 = if (j + 1 < s.length) s[j + 1] else ' '
                            val prevIsVowel = sb.length > base.length && sb[sb.length - base.length - 1] in "aeiou"
                            val nextHasMatra = consonants.containsKey(after) && matras.containsKey(after2)
                            if (!(prevIsVowel && nextHasMatra)) sb.append('a')
                        }
                        else -> { /* word end: drop schwa */ }
                    }
                    i = j
                    continue
                }
                vowels.containsKey(c) -> sb.append(vowels[c])
                matras.containsKey(c) -> sb.append(matras[c])
                c == 'ं' || c == 'ँ' -> sb.append('n')
                c == 'ः' -> sb.append('h')
                c == VIRAMA || c == NUKTA -> {}
                c in '०'..'९' -> sb.append('0' + (c - '०'))
                c == '।' || c == '॥' -> sb.append('.')
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    private fun isDevaLetter(c: Char) = consonants.containsKey(c) || vowels.containsKey(c)

    /** lower-case, transliterate, strip punctuation (keeps : . % for times/percent), collapse spaces. */
    fun normalize(raw: String): String {
        var t = transliterate(IshaAlias.toEdith(raw)).lowercase(Locale.ROOT)   // v1.65.1: "isha" = the coder persona (id "edith")
        t = t.replace('’', '\'').replace("'s ", "s ").replace("'", "")
        t = t.replace(Regex("[^a-z0-9:%.\\s+-]"), " ")
        t = t.replace(Regex("(?<![0-9])[.:](?![0-9])"), " ")
        t = t.replace(Regex("\\s+"), " ").trim()
        return t
    }

    /** Lower-case, alphanumerics only, single spaces. */
    fun plain(s: String): String =
        transliterate(IshaAlias.toEdith(s)).lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** A crude phonetic key so "yootyoob" ~ "YouTube", "vhaatsep" ~ "WhatsApp". */
    fun phoneticKey(s: String): String {
        var t = plain(s).replace(" ", "")
        if (t.isEmpty()) return t
        val reps = listOf(
            "ph" to "f", "w" to "v", "z" to "j", "q" to "k", "ck" to "k", "x" to "ks",
            "sh" to "s", "th" to "t", "dh" to "d", "bh" to "b", "kh" to "k", "gh" to "g",
            "ch" to "c", "jh" to "j", "c" to "k"
        )
        for ((a, b) in reps) t = t.replace(a, b)
        val first = t[0]
        val rest = t.substring(1).filter { it !in "aeiouyh" }
        val sb = StringBuilder().append(first)
        for (ch in rest) if (sb.last() != ch) sb.append(ch)
        return sb.toString()
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        return prev[b.length]
    }

    fun ratio(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        val d = levenshtein(a, b)
        return 1.0 - d.toDouble() / maxOf(a.length, b.length)
    }

    /** 0..1 how well spoken [query] matches a [candidate] name (app label / contact). */
    fun matchScore(query: String, candidate: String): Double {
        val q = plain(query)
        val c = plain(candidate)
        if (q.isEmpty() || c.isEmpty()) return 0.0
        if (q == c) return 1.0
        val qn = q.replace(" ", "")
        val cn = c.replace(" ", "")
        if (qn == cn) return 0.99
        var best = 0.0
        if (cn.startsWith(qn) && qn.length >= 3) best = maxOf(best, 0.9 - 0.01 * (cn.length - qn.length).coerceAtMost(10))
        val words = c.split(" ")
        if (words.any { it == q || it == qn }) best = maxOf(best, 0.88)
        if (words.isNotEmpty() && words[0].length >= 3 && qn.startsWith(words[0]) ) best = maxOf(best, 0.6)
        best = maxOf(best, ratio(qn, cn))
        // compare against each word too (contact "Rahul Sharma" vs "rahul")
        for (w in words) if (w.length >= 3) best = maxOf(best, ratio(qn, w) * 0.92)
        val qk = phoneticKey(q)
        val ck = phoneticKey(c)
        if (qk.length >= 2 && ck.length >= 2) {
            if (qk == ck) best = maxOf(best, 0.86)
            best = maxOf(best, ratio(qk, ck) * 0.85)
        }
        return best
    }

    private val numWords = mapOf(
        "ek" to 1, "one" to 1, "two" to 2, "teen" to 3, "three" to 3, "char" to 4, "chaar" to 4, "four" to 4,
        "paanch" to 5, "panch" to 5, "five" to 5, "chhe" to 6, "chhah" to 6, "che" to 6, "six" to 6,
        "saat" to 7, "seven" to 7, "aath" to 8, "eight" to 8, "nau" to 9, "nine" to 9,
        "das" to 10, "dus" to 10, "ten" to 10, "gyarah" to 11, "eleven" to 11, "barah" to 12, "baarah" to 12, "twelve" to 12,
        "pandrah" to 15, "fifteen" to 15, "bees" to 20, "twenty" to 20, "pachchis" to 25, "pachis" to 25,
        "tees" to 30, "thirty" to 30, "chalis" to 40, "chaalis" to 40, "forty" to 40,
        "pachas" to 50, "pachaas" to 50, "fifty" to 50, "sau" to 100, "hundred" to 100
    )

    /** Replace number words with digits (only call in numeric contexts). */
    fun wordsToDigits(t: String): String =
        t.split(" ").joinToString(" ") { w -> numWords[w]?.toString() ?: w }

    fun firstInt(t: String): Int? = Regex("(\\d{1,3})").find(t)?.groupValues?.get(1)?.toIntOrNull()

    /** Remove markdown-ish symbols so TTS doesn't read them. */
    fun forSpeech(s: String): String =
        s.replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("[*_#`>|~]"), "")
            .replace(Regex("\\[(.*?)]\\((.*?)\\)"), "$1")
            .replace(Regex("https?://\\S+"), "link")
            .replace(Regex("\\s+"), " ")
            .trim()
}
