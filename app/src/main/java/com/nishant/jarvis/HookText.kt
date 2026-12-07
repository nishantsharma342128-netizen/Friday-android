package com.nishant.jarvis

/**
 * v1.11: the hook title must never be empty (his 12:22 IST v1.10 report: "Missing vs full pro: hook (text nahi mila)").
 * Order: his own hook text > Gemini's hook > a hook made from the opening sentence of the transcript (Gemini or offline
 * captions) — a number + the strongest words, e.g. "mere ek friend ne apne chaar saal barbaad kar diye" -> "4 SAAL BARBAAD?!"
 * > the Gemini title > a generic line. Pure Kotlin (V111HookTest).
 */
object HookText {
    private val STOP = setOf("mere", "meri", "mera", "ek", "ne", "apne", "apni", "apna", "kar", "diye", "diya", "hai", "hain", "ho", "ka", "ki", "ke", "ko",
        "se", "me", "mein", "aur", "toh", "to", "ye", "yeh", "wo", "woh", "is", "us", "iss", "bhi", "hi", "na", "nahi", "jo", "aaj", "main", "hum", "tum", "aap",
        "aapko", "tumhe", "kya", "kaise", "the", "a", "an", "and", "of", "to", "in", "is", "my", "your", "i", "you", "friend", "dost", "bhai", "dosto", "doston", "दोस्त", "भाई",
        "मेरे", "मेरी", "मेरा", "एक", "ने", "अपने", "अपनी", "कर", "दिए", "दिया", "है", "हैं", "का", "की", "के", "को", "से", "में", "और", "तो", "ये", "भी", "ही", "ना", "नहीं", "जो")
    private val NUM = mapOf("teen" to "3", "chaar" to "4", "char" to "4", "paanch" to "5", "panch" to "5", "chhe" to "6", "saat" to "7", "aath" to "8",
        "nau" to "9", "das" to "10", "bees" to "20", "sau" to "100", "तीन" to "3", "चार" to "4", "पाँच" to "5", "पांच" to "5", "छह" to "6", "सात" to "7",
        "आठ" to "8", "नौ" to "9", "दस" to "10", "सौ" to "100")
    const val GENERIC = "RUKO! YE DEKHO"

    private fun clean(w: String) = w.replace(Regex("[^\\p{L}\\p{N}\\p{M}]"), "")

    fun pick(user: String?, gemini: String?, words: List<Word>, emphasis: Set<String>, title: String?): String {
        user?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        gemini?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        fromWords(words, emphasis)?.let { return it }
        title?.let { t -> val w = t.replace(Regex("#\\S+"), "").split(Regex("\\s+")).map { clean(it) }.filter { it.isNotEmpty() }.take(5); if (w.isNotEmpty()) return w.joinToString(" ").uppercase() }
        return GENERIC
    }

    /** The opening sentence's number + strongest words ("4 SAAL BARBAAD?!"), or null when there are no words. */
    fun fromWords(words: List<Word>, emphasis: Set<String> = emptySet()): String? {
        if (words.isEmpty()) return null
        val first = ArrayList<Word>()
        for (w in words) {
            first.add(w)
            val sentenceEnd = w.text.trimEnd().lastOrNull()?.let { it in ".!?।" } == true
            if ((sentenceEnd && first.size >= 3) || (w.phraseEnd && first.size >= 9) || first.size >= 14) break
        }
        val toks = first.map { clean(it.text) }.filter { it.isNotEmpty() }
        val emph = emphasis.map { Transcript.norm(it) }.toSet()
        val numAt = toks.indexOfFirst { it.all(Char::isDigit) || it.lowercase() in NUM }
        val content = { t: String -> t.lowercase() !in STOP && t.length >= 2 }
        val chosen = ArrayList<String>()
        if (numAt >= 0) {
            chosen.add(NUM[toks[numAt].lowercase()] ?: toks[numAt])
            for (t in toks.drop(numAt + 1)) { if (chosen.size >= 3) break; if (content(t)) chosen.add(t) }
        }
        if (chosen.size < 2) {
            chosen.clear()
            val c = toks.filter(content)
            val strong = c.filter { Transcript.norm(it) in emph }
            chosen.addAll((strong + c.filter { it !in strong }).distinct().take(3).sortedBy { toks.indexOf(it) })
        }
        if (chosen.isEmpty()) return null
        return chosen.joinToString(" ").uppercase() + "?!"
    }
}
