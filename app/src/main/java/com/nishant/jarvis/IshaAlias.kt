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
    const val NAME = KarenName.NAME
    /** v1.68: the assistant's name is Karen. Roman spellings (routing only — "Karen" alone = the assistant). ISHA is no longer a name here: "Isha" is a common contact name. */
    val ROMAN = KarenName.ROMAN
    /** Devanagari spellings. */
    val DEV = KarenName.DEV
    /** Old name, kept as a silent alias (he can still say it). */
    val OLD = setOf("edith", "एडिथ")
    /** Chat-log speaker tag that older versions saved; shown as Karen. */
    const val OLD_TAG = "Karen"
    private val OLD_TAGS = setOf("Friday", "FRIDAY", "JARVIS", "Jarvis", "ISHA", "EDITH", "Edith")
    fun shownTag(who: String): String = if (who in OLD_TAGS) KarenName.NAME else who   // v1.68: old saved names show as Karen
    /** Old saved text (chat history, notes) — unchanged. */
    fun shownText(t: String): String = t

    fun isIshaToken(w: String): Boolean = KarenName.isKaren(w)

    /** v1.68: "Karen, torch on" → "torch on" (an address, never a step); bare "Karen" → "edith" (the one assistant's id → greeting). */
    fun toEdith(text: String): String {
        if (text.isEmpty()) return text
        val r = KarenName.stripAddress(text) ?: return text
        return if (r.isBlank()) "edith" else r
    }
}
