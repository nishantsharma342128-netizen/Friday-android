package com.nishant.jarvis

import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * v1.5: wake-word matching ("Jarvis" / "Friday", Roman + Devanagari, fuzzy) and the wake loop's live status
 * (read by the Settings "Wake word test" card). The matching part is pure and unit-tested.
 */
object WakeWord {
    data class Hit(val persona: String, val rest: String, val heard: String, val index: Int)

    // Devanagari spellings recognizers return for the two names (hi-IN results, or en-IN with Hindi mixed in)
    private val DEV_JARVIS = listOf("जार्विस", "जारविस", "जार्वीस", "जारवीस", "जार्विज़", "जार्विज", "जर्विस", "जार्वेस", "जार्विश", "जारविश")
    private val DEV_FRIDAY = listOf("फ्राइडे", "फ्राइडेय", "फ्राईडे", "फ्रायडे", "फ़्राइडे", "फ्राइडै", "फ्राइड", "फ्रायडेय", "फ्रायडेे", "फ्राईडेय")

    private val JARVIS_STRONG = setOf(
        "jarvis", "jaarvis", "jarvish", "jarwis", "jaarwis", "jervis", "jarvees", "jarviz", "jarbis", "jarviss",
        "jarvi", "jaarvees", "jaarvish", "jarwish", "jarveez", "jarvice", "jarvas"
    )
    /** Words a recognizer gives for "Jarvis" that are also ordinary words: accepted only when addressed. */
    private val JARVIS_WEAK = setOf("service", "travis", "javis", "charvis", "garvis", "jervice", "harvis", "davis", "jarvies")
    private val FRIDAY_STRONG = setOf(
        "friday", "fryday", "fraiday", "phraday", "fridey", "fridae", "fraide", "fraidey", "fraideh", "fraidey", "phriday",
        "fridayy", "fraidei", "fraidee"
    )
    // v1.13 EDITH. "edit" is NOT a wake word ("video edit karo" must stay FRIDAY's) — only real EDITH spellings.
    private val DEV_EDITH = listOf("एडिथ", "ईडिथ", "एडीथ", "ईडीथ", "इडिथ", "एडिट्ह", "एडिद", "एडिथा")
    private val EDITH_STRONG = setOf("edith", "edeeth", "idith", "eedith", "editha", "edit h", "aidith", "edithe", "edeth", "iditha", "eadith", "edithh")
    private val EDITH_WEAK = setOf("adith", "aditha", "eddith", "editt", "idit")
    private val FRIDAY_WEAK = setOf("freeday", "fride", "frady", "friyday", "fredy")
    private val LEAD = setOf("hey", "hi", "hello", "ok", "okay", "oye", "oy", "are", "arey", "arre", "haan", "o", "oh", "hay", "he", "ae", "ay", "hai")

    fun clean(raw: String): String {
        var t = raw.lowercase(Locale.ROOT)   // v0.6.0: the only wake word is "Friday" (ISHA / Jarvis / Edith no longer wake)
        // Devanagari names straight to Roman tokens before the generic transliteration (keeps "फ्राइडेय" etc.)
        for (d in DEV_JARVIS.sortedByDescending { it.length }) t = t.replace(d, " jarvis ")
        for (d in DEV_FRIDAY.sortedByDescending { it.length }) t = t.replace(d, " friday ")
        for (d in DEV_EDITH.sortedByDescending { it.length }) t = t.replace(d, " edith ")
        t = TextUtil.transliterate(t).lowercase(Locale.ROOT)
        t = t.replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        return t
    }

    /** "jarvis" / "friday" when this single token is a strong spelling (or a close fuzzy match). */
    fun strongName(w: String): String? {
        if (w in FRIDAY_STRONG) return Persona.FRIDAY
        if (w.length >= 5 && TextUtil.ratio(w, "friday") >= 0.8 && w[0] in "fp") return Persona.FRIDAY
        return null
    }

    private fun weakName(w: String): String? = when (w) {
        in FRIDAY_WEAK -> Persona.FRIDAY
        else -> null      // v0.6.0: Jarvis / Edith weak spellings are not wake words any more
    }

    /** v1.14: persona used for the neutral "Hey AI" wake (the current one; the auto-router then picks who does the job). */
    var neutralPersona: () -> String = { try { Prefs.persona } catch (_: Exception) { Persona.JARVIS } }

    /** Best wake hit in one recognizer string, or null. */
    fun detectOne(raw: String): Hit? {
        val t = clean(raw)
        if (t.isEmpty()) return null
        val words = t.split(" ")
        var lead = 0
        while (lead < words.size && words[lead] in LEAD) lead++
        // v1.14 neutral wake: "hey AI ..." / "ok AI ..." (needs the hey/ok in front, so "AI" inside a sentence never wakes)
        if (lead >= 1 && lead < words.size && words[lead - 1] in setOf("hey", "hi", "ok", "okay", "oye", "hay")   /* v1.28: not "hai" (Hindi है) */ &&
            (words[lead] == "ai" || words[lead] == "assistant" || (words[lead] == "a" && words.getOrNull(lead + 1) == "i"))) {
            val skip = if (words[lead] == "a") 2 else 1
            return Hit(neutralPersona(), words.drop(lead + skip).joinToString(" ").trim(), raw, lead)
        }
        for ((i, w) in words.withIndex()) {
            val strong = strongName(w)
            val weak = if (strong == null) weakName(w) else null
            val who = strong ?: weak ?: continue
            val addressed = i == lead                     // first real word ("hey friday ...", "jarvis ...")
            val short = words.size - lead <= 3              // "friday", "hey friday ji", "jarvis kya haal"
            val ok = when {
                weak != null -> addressed && (i > 0 || words.size <= 2)     // "service" alone / "hey service"
                who == Persona.FRIDAY -> addressed || short                  // a weekday: "is friday meeting hai" is not a wake
                who == Persona.EDITH -> addressed || short
                else -> true                                                 // "Jarvis" is nobody's ordinary word
            }
            if (!ok) continue
            var rest = words.drop(i + 1)
            while (rest.isNotEmpty() && rest[0] in setOf("ji", "jee", "please", "bhai", "sun", "suno", "sunno")) rest = rest.drop(1)
            return Hit(who, rest.joinToString(" ").trim(), raw, i)
        }
        return null
    }

    /** Checks every alternative (results bundle order = confidence order); first one with a hit wins. */
    fun detect(candidates: List<String>?): Hit? {
        if (candidates.isNullOrEmpty()) return null
        for (c in candidates) detectOne(c)?.let { return it }
        return null
    }

    // ------------------------------------------------------------------ live status (main thread writes)
    @Volatile var loopStartedAt = 0L
    @Volatile var lastReadyAt = 0L
    @Volatile var lastErrorCode = 0
    @Volatile var lastErrorAt = 0L
    @Volatile var lastHeard = ""
    @Volatile var lastHeardAt = 0L
    @Volatile var lastWake: Hit? = null
    @Volatile var lastWakeAt = 0L
    @Volatile var overlayFailures = 0
    @Volatile var stalls = 0
    @Volatile var foregroundBlockedAt = 0L

    fun noteStart() { loopStartedAt = System.currentTimeMillis() }
    fun noteReady() { lastReadyAt = System.currentTimeMillis() }
    fun noteError(code: Int) { lastErrorCode = code; lastErrorAt = System.currentTimeMillis() }
    fun noteHeard(list: List<String>?) { val s = list?.firstOrNull() ?: return; if (s.isNotBlank()) { lastHeard = s; lastHeardAt = System.currentTimeMillis() } }
    fun noteWake(h: Hit) { lastWake = h; lastWakeAt = System.currentTimeMillis() }

    /** True when the last recognizer error says the mic itself is unavailable (other app recording / audio error). */
    fun micBlocked(now: Long = System.currentTimeMillis()): Boolean =
        now - lastErrorAt < 20_000 && lastErrorCode in setOf(SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY) &&
            lastReadyAt < lastErrorAt

    fun errorName(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network timeout"
        SpeechRecognizer.ERROR_NETWORK -> "network"
        SpeechRecognizer.ERROR_AUDIO -> "audio/mic busy"
        SpeechRecognizer.ERROR_SERVER -> "server"
        SpeechRecognizer.ERROR_CLIENT -> "client"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "speech timeout"
        SpeechRecognizer.ERROR_NO_MATCH -> "no match"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "mic permission"
        10 -> "too many requests"
        11 -> "server disconnected"
        12 -> "language not supported"
        13 -> "language unavailable"
        14 -> "cannot check support"
        15 -> "cannot listen to download events"
        else -> "error $code"
    }

    /** Backoff for the wake loop after a recognizer error (pure; consecutive = errors in a row). */
    fun backoffMs(code: Int, consecutive: Int): Long = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 150L
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> if (consecutive < 3) 600L else 2500L
        SpeechRecognizer.ERROR_CLIENT, 11 -> if (consecutive < 3) 400L else 2000L
        SpeechRecognizer.ERROR_AUDIO -> if (consecutive < 3) 1500L else 6000L
        else -> when { consecutive > 20 -> 15000L; consecutive > 8 -> 5000L; consecutive > 3 -> 2000L; else -> 800L }
    }
}
