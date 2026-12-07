package com.nishant.jarvis

import java.util.Locale

/**
 * v1.67.1 (his Nov 3 5:48 PM: "Isha ne suna par kiya nahi bol diya ki ho gya").
 *  1) [stripAddress]: "ISHA, Rahul ko WhatsApp pe hi bhejo" (comma from the recogniser / keyboard) used to be split by the multi-step planner into
 *     two "tasks" — "ISHA" (a persona switch to the old coder role) + the command — and finish with "2/2 kaam ho gaye" whatever happened.
 *     A leading name + punctuation is an ADDRESS, never a step: "edith, x" → "edith x" (the same routing as without the comma).
 *  2) [fix]: an AI chat reply can never claim a phone action is done — chat has no hands. A done-claim on an action ask is replaced by an
 *     honest line (and the caller tries the local command parser first).
 *  3) [RULE]: the same rule inside every persona prompt.
 * Pure. No regex braces (Android ICU rule).
 */
object HonestGuard {
    const val RULE = "HONESTY RULE (sabse zaroori): Is chat se tum khud phone pe koi kaam (WhatsApp message, call, app kholna, alarm, torch, volume, settings, music) NAHI karte — wo sirf app ke tools karte hain. " +
        "Kabhi bhi 'ho gaya', 'bhej diya', 'kar diya', 'laga diya', 'khol diya', 'done' mat bolo jab tak tool ka result success na aaye. " +
        "Agar kaam nahi hua ya tum nahi kar sakte to seedha asli wajah batao aur sahi voice command batao (jaise 'Rahul ko WhatsApp pe hi bhejo', 'YouTube kholo', 'mummy ko call karo')."

    private val ADDRESS = Regex("^(\\s*(?:hey |hi |ok |okay |oye |arre |suno |hello )?(?:edith|jarvis|friday))\\s*[,:;!.।?]+\\s*", RegexOption.IGNORE_CASE)

    /** "edith, call mummy" → "edith call mummy"; "hey edith: x" → "hey edith x". Anything else unchanged. */
    fun stripAddress(t: String): String {
        val m = ADDRESS.find(t) ?: return t
        val rest = t.substring(m.range.last + 1)
        return if (rest.isBlank()) m.groupValues[1].trim() else m.groupValues[1].trimStart() + " " + rest
    }

    private val ACTION = Regex("(?i)(?<![a-z])(?:whats ?app|watsapp|wa pe|message|msg|sms|bhej|send|call|phone lagao|dial|khol|open|chalu|band kar|alarm|timer|torch|flash|volume|awaaz|brightness|wifi|wi-fi|bluetooth|hotspot|screenshot|gaana|gana|song|music|bajao|play|camera|photo kheench|reminder|yaad dila|setting)")
    private val ASK = Regex("(?i)(?<![a-z])(?:karo|kar do|kardo|kar de|karde|kariye|kijiye|bhejo|bhej do|bhej de|kholo|khol do|khol de|lagao|laga do|laga de|chalao|chala do|bajao|baja do|badhao|badha do|kam karo|ghatao|on karo|off karo|band karo|send|open|call|play|set|turn on|turn off|start)(?![a-z])")
    private val DONE = Regex("(?i)(?<![a-z])(?:ho gaya|ho gya|ho gayi|ho gyi|ho chuka|bhej diya|bhej di|bhej dia|send kar diya|sent|kar diya|kar di|kar dia|laga diya|laga di|khol diya|khol di|chala diya|chala di|baja diya|baja raha|baja rahi|on kar diya|off kar diya|band kar diya|done|message chala gaya|call laga di|call kar diya|call kar raha|call kar rahi|khol raha|khol rahi|bhej raha|bhej rahi)(?![a-z])")

    /** Did he ask the phone to DO something (not a question about it)? */
    fun isActionAsk(q: String): Boolean {
        val t = TextUtil.normalize(q).replace("aa", "a").replace("ii", "i")
        return ACTION.containsMatchIn(t) && ASK.containsMatchIn(t)
    }

    fun claimsDone(reply: String): Boolean = DONE.containsMatchIn(reply.lowercase(Locale.ROOT)) || (try { DONE.containsMatchIn(TextUtil.normalize(reply).replace("aa", "a").replace("ii", "i")) } catch (_: Throwable) { false })

    /** The honest line when a chat reply claimed an action it never ran; null = the reply is fine. */
    fun fix(q: String, reply: String, honorific: String = "Sir"): String? =
        if (isActionAsk(q) && claimsDone(reply)) honest(q, honorific) else null

    fun honest(q: String, h: String = "Sir"): String {
        val t = TextUtil.normalize(q)
        val ex = when {
            Regex("whats ?app|watsapp|message|msg|bhej").containsMatchIn(t) -> "\"Rahul ko WhatsApp pe hi bhejo\""
            Regex("call|phone lagao|dial").containsMatchIn(t) -> "\"mummy ko call karo\""
            Regex("alarm|timer").containsMatchIn(t) -> "\"alarm 6 baje laga do\""
            else -> "\"YouTube kholo\""
        }
        return "$h, ye kaam hua nahi. Maine suna, par command samajh nahi aaya, isliye phone pe kuch nahi chala. Aise bolo: $ex."
    }
}
