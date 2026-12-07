package com.nishant.jarvis

import java.util.Locale

/**
 * v1.68 "ONE AI NAMED KAREN": the only assistant name and the only wake word ("Karen" / "Hey Karen").
 * JARVIS / FRIDAY / ISHA / EDITH no longer wake. Internally the single persona id stays "edith" (prefs, saved projects).
 * Pure, unit-tested (KarenTest).
 */
object KarenName {
    const val NAME = "Karen"
    /** Roman spellings a recognizer / keyboard gives for "Karen". Not "karan"/"kiran" (common names) or "karein"/"karne" (Hindi verbs). */
    val ROMAN = setOf("karen", "kaaren", "kareen", "karren", "caren", "carren", "keren", "kerren", "kairen", "karyn", "caryn", "kaeren")
    /** Devanagari spellings (hi-IN recognizer). */
    val DEV = listOf("कैरेन", "कैरन", "करेन", "केरेन", "केरन", "कारेन", "कैरिन")
    private val LEAD = setOf("hey", "hi", "hello", "ok", "okay", "oye", "oy", "arre", "arey", "are", "suno", "sun", "hay", "he", "ae", "o", "oh", "yo")
    /** "Karen ko call karo" = a contact named Karen, not an address. */
    private val NOT_ADDRESS_NEXT = setOf("ko", "se", "ka", "ki", "ke", "ne", "wali", "wala", "wale", "jaisi", "jaisa")
    private val POLITE = setOf("ji", "jee", "please", "plz")

    fun isKaren(w: String): Boolean { val t = w.lowercase(Locale.ROOT).trim(); return t in ROMAN || t in DEV }

    /** Devanagari "कैरन" → " karen " so the Roman matcher sees it. */
    fun romanize(t: String): String { var s = t; for (d in DEV.sortedByDescending { it.length }) s = s.replace(d, " karen "); return s }

    /**
     * Strips a leading address: "Karen, torch on" → "torch on", "hey karen: call mummy" → "call mummy".
     * Bare "Karen" / "Hey Karen" → "" (the caller decides what a bare name means). Anything else unchanged.
     */
    fun stripAddress(text: String): String? {
        val src = romanize(text)
        val toks = Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(src).toList()
        var i = 0
        while (i < toks.size && i < 2 && toks[i].value.lowercase(Locale.ROOT) in LEAD) i++
        if (i >= toks.size || !isKaren(toks[i].value)) return null
        var rest = src.substring(toks[i].range.last + 1).trimStart(' ', ',', ':', ';', '!', '.', '।', '?', '-', '—', '\t')
        val first = rest.split(Regex("\\s+")).firstOrNull()?.lowercase(Locale.ROOT).orEmpty()
        if (first in NOT_ADDRESS_NEXT) return null
        while (rest.isNotEmpty()) {
            val f = rest.split(Regex("\\s+"), 2)
            if (f[0].lowercase(Locale.ROOT).trim(',', '.', '!') in POLITE) rest = f.getOrElse(1) { "" }.trimStart(' ', ',') else break
        }
        return rest.trim()
    }
}
