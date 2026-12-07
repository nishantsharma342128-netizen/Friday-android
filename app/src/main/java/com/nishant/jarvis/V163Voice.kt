package com.nishant.jarvis

/**
 * v1.63 EDITH's voice, the pure half. Live: [GeminiVoiceCore] (EDITH = [GeminiVoiceCore.EDITH_DEFAULT_VOICE] unless he picks another in
 * Settings › Gemini awaaz). Fallbacks when Gemini is down: the online voice (Persona.EDITH_DEFAULT_VOICE "boss:emma", female) and then the
 * phone's own TTS, where [femaleFor] swaps a male-sounding engine voice for a female one of the same language (engines do not expose
 * gender; the name rules are the same as Assistant.looksMale: Google "-x-end/ene/hid/hie…" and Samsung "smtm" are male).
 */
object V163Voice {
    private val MALE = Regex("-x-(end|ene|hid|hie|rjs|gbd|gbb|iol|iom|tpd|tpc|sfg)")
    private val FEMALE_HINT = Regex("female|-x-(ena|enc|hia|hic)|smtf\\d")

    fun looksMale(name: String): Boolean {
        val n = name.lowercase()
        if (n.contains("female")) return false
        if (n.contains("male")) return true
        return MALE.containsMatchIn(n) || Regex("smtm\\d").containsMatchIn(n)
    }

    /** null = keep [current] (already female-sounding, or the phone has no other voice in that language). */
    fun femaleFor(current: String, lang: String, voices: List<Pair<String, String>>): String? {
        if (!looksMale(current)) return null
        val same = voices.filter { it.second == lang && !looksMale(it.first) }.map { it.first }
        return same.firstOrNull { FEMALE_HINT.containsMatchIn(it.lowercase()) } ?: same.firstOrNull { !it.contains("network", true) } ?: same.firstOrNull()
    }
}
