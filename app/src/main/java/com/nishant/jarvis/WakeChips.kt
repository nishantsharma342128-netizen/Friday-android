package com.nishant.jarvis

/**
 * v2.2 wake-word chips (his Nov 7 ask: "hey google" should wake ISHA, not only "isha").
 * "ISHA" is always on. The "Hey Google" chip (default ON) makes ISHA's own listener accept "hey google, <command>"
 * ("ok google" too) and open ISHA with that command. Needs the Google app's own "Hey Google" hotword switched OFF,
 * otherwise Gemini opens as well. Pure matching lives here so it is unit-tested (WakeChipsTest).
 */
object WakeChips {
    const val ISHA = "isha"
    const val HEY_GOOGLE = "hey_google"

    data class Chip(val id: String, val label: String, val helper: String, val locked: Boolean)

    val CHIPS: List<Chip> = listOf(
        Chip(ISHA, "Friday", "Hamesha ON. \"Friday\" / \"Hey Friday\" se jaagti hai.", locked = true),
        Chip(HEY_GOOGLE, "Hey Google", "ON: \"Hey Google, ...\" bolne par bhi Friday jaagegi. Iske liye Google app ka \"Hey Google\" band rakho, warna Gemini bhi khul jayega.", locked = false),
    )

    /** Words the recognizer may give for "google" (Roman; the Devanagari form is transliterated first). */
    private val GOOGLE = setOf("google", "gogle", "googel", "googal", "goggle", "gugal", "guggle")
    private val LEAD = setOf("hey", "hi", "ok", "okay", "hay", "he", "oye")

    /** Chips that are on. ISHA is always in the set. */
    fun enabled(): Set<String> = (try { Prefs.wakeChips } catch (_: Throwable) { HEY_GOOGLE })
        .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet() + ISHA

    fun setEnabled(id: String, on: Boolean) {
        if (id == ISHA) return
        val cur = enabled().filter { it != ISHA }.toMutableSet()
        if (on) cur.add(id) else cur.remove(id)
        try { Prefs.wakeChips = cur.joinToString(",") } catch (_: Throwable) {}
    }

    /**
     * Pure: the command that follows "hey google" in an already-cleaned recognizer string, or null when the string
     * does not open with "hey/ok google". Empty rest = the bare wake ("hey google" alone).
     */
    fun heyGoogleRest(clean: String): String? {
        val w = clean.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (w.size < 2 || w[0] !in LEAD || w[1] !in GOOGLE) return null
        return w.drop(2).joinToString(" ")
    }

    /** The first candidate that opens with "hey google" while the chip is on; persona is ISHA (EDITH internally). */
    fun match(candidates: List<String>?, enabled: Set<String>): WakeWord.Hit? {
        if (HEY_GOOGLE !in enabled) return null
        for (c in candidates.orEmpty()) {
            val rest = heyGoogleRest(WakeWord.clean(c)) ?: continue
            return WakeWord.Hit(Persona.EDITH, rest, c, 0)
        }
        return null
    }
}
