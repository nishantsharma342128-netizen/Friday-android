package com.nishant.jarvis

import java.net.URLEncoder
import java.util.Locale

/** v1.5: WhatsApp-send helpers (pure, unit-tested). */
object WaSend {
    /** Contact match good enough to send without asking. */
    fun confident(spoken: String, contactName: String): Boolean {
        val q = TextUtil.plain(spoken).removeSuffix(" ji").removeSuffix(" bhai").trim()
        if (q.isEmpty()) return false
        val n = TextUtil.plain(contactName)
        if (n == q || n.split(" ").firstOrNull() == q) return true
        if (TextUtil.phoneticKey(q) == TextUtil.phoneticKey(n.split(" ").first())) return true
        return TextUtil.matchScore(q, contactName) >= 0.85
    }

    private val YES = Regex("^(?:haan|ha|han|haa|haan ji|ha ji|ji|ji haan|yes|yeah|yup|ok|okay|theek hai|thik hai|bhej do|bhejo|bhej de|kar do|sure|done|haan bhejo|haan bhej do|bilkul|hmm|hmm haan|हां|हाँ|हा)$")
    fun isYes(a: String): Boolean = YES.matches(a.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ").replace(Regex("\\s+"), " ").trim())

    /** +91 default for 10-digit Indian numbers; digits only for wa.me / api.whatsapp.com. */
    fun e164Digits(raw: String): String = Actions.waNumber(raw)

    fun chatUrl(number: String, message: String): String =
        "https://api.whatsapp.com/send?phone=${e164Digits(number)}&text=${URLEncoder.encode(message, "UTF-8").replace("+", "%20")}"
}
