package com.nishant.jarvis

/*
 * v1.32 Hinglish + English (+ Devanagari) stopword list. Every "keyword" picker in the editors goes through here, so a
 * filler word ("mein", "ki agar aap", "aur us par", "the") can never become a card, an icon pop, a highlighted caption
 * word or a hook word again. Pure Kotlin (V132Test).
 *
 * Root cause it fixes (his Oct 30 edit): the Focused Trader card picker checked the stop list on the RAW recogniser text
 * (Devanagari "में") and only transliterated afterwards, so "MEIN" passed as a keyword and got its own white card.
 */
object Stopwords {
    private val ROMAN = setOf(
        // Hinglish glue
        "mein", "me", "mai", "main", "mujhe", "mujhko", "mera", "meri", "mere", "hum", "humne", "hamara", "hamari", "hamare", "tum", "tumhe", "tumhein",
        "tumko", "tumhara", "tumhari", "tumhare", "aap", "aapko", "aapka", "aapki", "aapke", "aapne", "ap", "apko", "apna", "apni", "apne", "wo", "woh", "vo",
        "voh", "wahi", "ye", "yeh", "yahi", "is", "iss", "isko", "isse", "iska", "iski", "iske", "us", "uss", "usko", "usse", "uska", "uski", "uske", "unka", "unki",
        "unke", "un", "unhe", "inhe", "jo", "jis", "jisko", "jiska", "jiski", "jiske", "jab", "tab", "tak", "agar", "magar", "lekin", "par", "pe", "pr", "aur",
        "or", "ya", "yaa", "ki", "ka", "ke", "ko", "se", "ne", "hi", "bhi", "to", "toh", "tho", "na", "nahi", "nahin", "mat", "hai", "hain", "hoon", "hun",
        "hu", "ho", "tha", "thi", "the", "hoga", "hogi", "honge", "hota", "hoti", "hote", "raha", "rahi", "rahe", "rha", "rhi", "rhe", "gaya", "gayi", "gaye",
        "kar", "karo", "kare", "karna", "karne", "karte", "karta", "karti", "kiya", "kiye", "kardo", "kar do", "de", "do", "diya", "diye", "dena", "deta", "deti",
        "dete", "le", "lo", "liya", "liye", "lena", "leta", "leti", "ek", "kuch", "koi", "sab", "sabhi", "kya", "kyun", "kyon", "kaise", "kaisa", "kaisi", "kab",
        "kahan", "kaha", "kidhar", "idhar", "udhar", "yahan", "wahan", "vahan", "waha", "vaha", "jaise", "waise", "aise", "aisa", "aisi", "waisa", "matlab",
        "bas", "abhi", "ab", "phir", "fir", "toh", "acha", "achha", "accha", "haan", "han", "ha", "ji", "arey", "are", "arre", "yaar", "bhai", "dosto", "doston",
        "guys", "dekho", "suno", "chalo", "wala", "wali", "wale", "vala", "vali", "vale", "sakte", "sakta", "sakti", "sake", "skte", "jata", "jati", "jate",
        "jaa", "ja", "jao", "jana", "jaane", "aa", "aana", "aata", "aati", "aate", "aaj", "kal", "liye", "lie", "saath", "sath", "andar", "bahar", "upar", "niche",
        "umm", "um", "uh", "hmm", "aaa", "ah", "oh", "okay", "ok", "hello", "hi",
        // English
        "a", "an", "the", "and", "or", "but", "if", "of", "in", "on", "at", "to", "for", "from", "by", "with", "as", "is", "am", "are", "was", "were", "be",
        "been", "being", "it", "its", "this", "that", "these", "those", "i", "you", "he", "she", "we", "they", "me", "him", "her", "us", "them", "my", "your",
        "his", "our", "their", "so", "do", "does", "did", "have", "has", "had", "will", "would", "can", "could", "should", "just", "very", "really", "then",
        "there", "here", "what", "which", "who", "how", "why", "when", "where", "not", "no", "yes", "all", "some", "any", "about", "into", "out", "up", "down",
        "literally", "basically", "actually", "like", "also",
    )
    private val DEVA = setOf("में", "मैं", "मै", "मुझे", "मेरा", "मेरी", "मेरे", "हम", "तुम", "तुम्हें", "आप", "आपको", "अपना", "अपनी", "अपने", "वो", "वह", "ये", "यह",
        "इस", "उस", "जो", "जब", "तब", "तक", "अगर", "पर", "और", "या", "की", "का", "के", "को", "से", "ने", "ही", "भी", "तो", "ना", "नहीं", "है", "हैं", "हूं", "हूँ",
        "हो", "था", "थी", "थे", "रहा", "रही", "रहे", "कर", "करो", "करना", "करने", "किया", "दे", "दो", "दिया", "ले", "लो", "एक", "कुछ", "कोई", "सब", "क्या",
        "क्यों", "कैसे", "कहां", "कहाँ", "यहां", "वहां", "वहाँ", "जैसे", "बस", "अभी", "अब", "फिर", "देखो", "वाला", "वाली", "वाले", "सकते", "जाता", "जाती", "आ")

    fun norm(w: String): String = w.lowercase().replace(Regex("[^\\p{L}\\p{N}\\p{M}]"), "")

    /** True for glue words in Roman Hinglish, English or Devanagari (Devanagari is also checked after transliteration). */
    fun isStop(w: String): Boolean {
        val n = norm(w)
        if (n.isEmpty()) return true
        if (n in ROMAN || n in DEVA) return true
        if (TextUtil.hasDevanagari(n)) { val r = norm(CaptionFit.roman(n)); if (r.isEmpty() || r in ROMAN) return true }
        return false
    }

    /** A word worth showing on its own (icon pop, highlight, card, hook): not a stopword, a number, or >= 3 letters. */
    fun isContent(w: String): Boolean {
        val n = norm(w)
        if (n.isEmpty() || isStop(n)) return false
        if (n.any { it.isDigit() }) return true
        val r = if (TextUtil.hasDevanagari(n)) norm(CaptionFit.roman(n)) else n
        return r.length >= 3
    }

    /** Drops stopwords from the edges of a phrase ("ki agar aap app" -> "app"); null when nothing is left. */
    fun trimPhrase(text: String): String? {
        val t = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.toMutableList()
        while (t.isNotEmpty() && !isContent(t.first())) t.removeAt(0)
        while (t.isNotEmpty() && !isContent(t.last())) t.removeAt(t.size - 1)
        return t.joinToString(" ").takeIf { it.isNotBlank() }
    }
}
