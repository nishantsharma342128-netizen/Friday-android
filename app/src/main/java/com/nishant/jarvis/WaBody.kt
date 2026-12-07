package com.nishant.jarvis

/**
 * v2.0.0: the WhatsApp message body cleaner. Fixes the known bug where "whatsapp pe ki ..." left the
 * connector words ("pe", "ki", "ke", "that", ":") and the send verb inside the text that was sent.
 * Pure string logic, no Android calls, so it can be unit-tested on the JVM.
 */
object WaBody {
    private val LEAD = Regex("^(?:(?:pe|par|pr|se|on|ki|ke|that|ye|yeh|ek|bolo|bol|bata do|keh do|:|-|,)\\s+)+", RegexOption.IGNORE_CASE)
    private val TAIL = Regex("\\s+(?:bhejo|bhej do|bhejdo|bhej de|bhejna|bhejiye|bhej dena|send karo|send kar do|send kardo|send|bhej)\\s*$", RegexOption.IGNORE_CASE)
    private val BARE_VERB = Regex("^(?:bhejo|bhej do|bhejdo|bhej de|bhejna|bhejiye|send karo|send kar do|send kardo|send|karo|kar do|kardo|likho|likh do|pe|par|on|se|ki|ke)$", RegexOption.IGNORE_CASE)

    /** Returns the message text that should really be sent, or null when only connector/verb words were given. */
    fun clean(raw: String?): String? {
        var t = raw?.trim() ?: return null
        repeat(3) {
            t = LEAD.replace(t, "").trim()
            t = TAIL.replace(t, "").trim()
        }
        if (t.isBlank() || BARE_VERB.matches(t)) return null
        return t
    }
}
