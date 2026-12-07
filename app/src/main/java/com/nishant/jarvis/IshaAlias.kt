package com.nishant.jarvis

import java.util.Locale

/**
 * v1.65.1 (his ask 2 Nov, 9:59 PM: "edith ka name har jagah se change karke isha rakh dena"): the coder persona is called ISHA
 * everywhere he sees or hears. Internally the persona id stays "edith" (prefs, saved projects, routes), so every place that
 * accepted "edith" accepts "isha" by mapping his ISHA words onto that id before routing; "edith" itself stays a silent alias.
 *
 * THE ALIAS TABLE — the only place the old name is allowed in user-facing code (UserFacingNameTest checks this).
 */
object IshaAlias {
    const val NAME = "ISHA"
    /** Roman spellings a recognizer / his keyboard gives for ISHA. */
    val ROMAN = setOf("isha", "ishaa", "eesha", "eeshaa", "ishah")
    /** Devanagari spellings. */
    val DEV = listOf("ईशा", "इशा", "ईषा", "इषा")
    /** Old name, kept as a silent alias (he can still say it). */
    val OLD = setOf("edith", "एडिथ")
    /** Chat-log speaker tag that older versions saved; shown as ISHA. */
    const val OLD_TAG = "Friday"
    fun shownTag(who: String): String = who   // v0.5.0: one visible name (Friday); old tags are not remapped to ISHA any more
    /** Old saved text (chat history, notes) — the old name shown as ISHA. */
    fun shownText(t: String): String = t   // v0.5.0: no remap (was: old tag shown as ISHA)
    private val ROMAN_RX = Regex("(?i)(?<![\\p{L}\\p{N}])(?:" + ROMAN.sortedByDescending { it.length }.joinToString("|") + ")(?![\\p{L}\\p{N}])")

    fun isIshaToken(w: String): Boolean = w.lowercase(Locale.ROOT) in ROMAN || w in DEV

    /** "isha ek website bana do" → "edith ek website bana do" (routing only; his own words are shown unchanged). */
    fun toEdith(text: String): String {
        if (text.isEmpty()) return text
        var t = text
        for (d in DEV) if (t.contains(d)) t = t.replace(d, "edith")
        return if (ROMAN_RX.containsMatchIn(t)) ROMAN_RX.replace(t, "edith") else t
    }
}
