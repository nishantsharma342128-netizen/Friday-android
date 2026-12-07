package com.nishant.jarvis

/**
 * v1.3: cleans any reply before it is spoken (both voices): no markdown, emojis, URLs or stray symbols;
 * common abbreviations, units, currency and number formats expanded so they are read the way a person says them.
 * Pure Kotlin (unit-tested).
 */
object TtsText {
    private val ORD = mapOf(1 to "first", 2 to "second", 3 to "third", 4 to "fourth", 5 to "fifth", 6 to "sixth", 7 to "seventh", 8 to "eighth", 9 to "ninth", 10 to "tenth")

    fun clean(input: String, hinglish: Boolean = true): String {
        val and = if (hinglish) "aur" else "and"
        val to = if (hinglish) "se" else "to"
        var s = input
        s = s.replace(Regex("\\bISHA\\b"), "Friday")   // v1.65.1: spoken as a name ("Isha"), never spelled out I-S-H-A
        s = s.replace(Regex("```[\\s\\S]*?```"), " ")
        s = s.replace(Regex("\\[([^\\]]*)]\\(([^)]*)\\)"), "$1")                 // [text](url) -> text
        s = s.replace(Regex("(?i)\\b(?:https?://|www\\.)\\S+"), " ")               // URLs are not spoken
        // list markers / headings at line start become sentence breaks
        s = s.replace(Regex("(?m)^\\s*(?:[-*•▪●◦–—>#]+|\\d{1,2}[.)])\\s+"), "\n")
        // emojis, pictographs, variation selectors, joiners, arrows
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val n = Character.charCount(cp)
            val drop = cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp == 0xFE0F || cp == 0x200D ||
                cp in 0x2190..0x21FF || cp in 0x2300..0x23FF || cp in 0xE000..0xF8FF || cp == 0x20E3
            if (!drop) sb.appendCodePoint(cp) else if (cp in 0x2190..0x21FF) sb.append(' ').append(to).append(' ')
            i += n
        }
        s = sb.toString()
        // abbreviations
        val abbr = listOf(
            "(?i)\\be\\.g\\.(?=\\s|$)" to (if (hinglish) "jaise" else "for example"),
            "(?i)\\bi\\.e\\.(?=\\s|$)" to (if (hinglish) "yaani" else "that is"),
            "(?i)\\betc\\.?(?=\\s|$|[,!?])" to "etcetera",
            "(?i)\\bvs\\.?(?=\\s)" to "versus",
            "(?i)\\bapprox\\.?(?=\\s)" to (if (hinglish) "lagbhag" else "approximately"),
            "\\bDr\\.(?=\\s)" to "Doctor", "\\bMr\\.(?=\\s)" to "Mister", "\\bMrs\\.(?=\\s)" to "Missus",
            "(?i)\\bpls\\b|\\bplz\\b" to "please", "(?i)\\bthx\\b" to "thanks", "(?i)\\bbtw\\b" to "by the way",
            "(?i)\\bw/(?=\\s)" to "with", "\\b24/7\\b" to "twenty four seven"
        )
        for ((re, rep) in abbr) s = s.replace(Regex(re), rep)
        // currency
        s = s.replace(Regex("(?:₹|(?i:\\bRs\\.?|\\bINR))\\s?(\\d[\\d,]*(?:\\.\\d+)?)")) { m -> m.groupValues[1] + " rupaye".let { if (hinglish) it else " rupees" } }
        s = s.replace(Regex("\\$\\s?(\\d[\\d,]*(?:\\.\\d+)?)")) { m -> m.groupValues[1] + " dollar" }
        // Indian / western digit grouping: 1,50,000 -> 150000 (otherwise read as a list)
        s = s.replace(Regex("(?<=\\d),(?=\\d{2,3}\\b)"), "")
        // units after numbers
        val units = listOf(
            "km/h|kmph" to "kilometre per hour", "km" to "kilometre", "kg" to "kilo", "cm" to "centimetre", "mm" to "millimetre",
            "m" to "metre", "g" to "gram", "ml" to "ml", "hrs?" to (if (hinglish) "ghante" else "hours"), "mins?" to "minute",
            "secs?" to "second", "GB" to "GB", "MB" to "MB", "mph" to "miles per hour"
        )
        for ((u, w) in units) s = s.replace(Regex("(\\d)\\s?(?:$u)\\b")) { m -> m.groupValues[1] + " " + w }
        s = s.replace(Regex("(\\d)\\s?°\\s?[CcFf]?\\b"), "$1 degree").replace("°", " degree")
        s = s.replace(Regex("(\\d)\\s?%"), "$1 percent")
        s = s.replace(Regex("\\b(\\d{1,2})(?:st|nd|rd|th)\\b")) { m -> m.groupValues[1].toInt().let { ORD[it] ?: it.toString() } }
        s = s.replace(Regex("\\b(\\d+)\\s?[-–]\\s?(\\d+)\\b(?!:)")) { m -> "${m.groupValues[1]} $to ${m.groupValues[2]}" }
        s = s.replace(Regex("\\b(\\d+)\\s?[xX×]\\b"), if (hinglish) "$1 guna" else "$1 times")
        s = s.replace(Regex("(\\d)\\s?\\+\\s?(\\d)"), "$1 plus $2")
        s = s.replace(Regex("(\\d)\\s?/\\s?(\\d)"), "$1 by $2")
        s = s.replace("&", " $and ")
        s = s.replace("@", " at ")
        // remaining markdown / symbols
        s = s.replace(Regex("[*_#`>|~^=<\\{\\}\\[\\]\\\\]"), " ")
        s = s.replace(Regex("\\s*\"\\s*"), " ").replace(Regex("[“”‘’]"), "'")
        s = s.replace(Regex("\\(\\s*([^)]*)\\)"), ", $1,")                     // parentheses -> soft pauses
        // newlines: give each line its own sentence pause
        s = s.replace(Regex("\\s*\\n+\\s*")) { ". " }
        // punctuation tidy
        s = s.replace(Regex("([!?])[!?]+"), "$1").replace(Regex("\\.{4,}"), "...")
        s = s.replace(Regex("(?<!\\.)\\.\\s*\\.(?!\\.)"), ".")
        s = s.replace(Regex("\\s+([,.!?;:।])"), "$1").replace(Regex("([,;:])\\1+"), "$1")
        s = s.replace(Regex("^[\\s,.;:]+"), "").replace(Regex("[,;:]\\s*([.!?])"), "$1")
        s = s.replace(Regex(",\\s*,"), ",")
        s = s.replace(Regex("\\s+"), " ").trim()
        return s.replace(Regex("\\s*[,;:]+$"), ".")
    }

    /**
     * Splits a reply into chunks for the neural voice: the first sentence alone (so audio starts fast),
     * then groups of sentences up to [maxLen] chars. Long sentences are split at commas/spaces.
     */
    fun chunks(text: String, maxLen: Int = 260): List<String> {
        val sentences = Regex("[^.!?।]+(?:[.!?।]+|$)").findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val parts = ArrayList<String>()
        for (sen in sentences) {
            var rest = sen
            while (rest.length > maxLen) {
                var cut = rest.lastIndexOf(", ", maxLen)
                if (cut < maxLen / 3) cut = rest.lastIndexOf(' ', maxLen)
                if (cut <= 0) cut = maxLen
                parts.add(rest.substring(0, cut + 1).trim()); rest = rest.substring(cut + 1).trim()
            }
            if (rest.isNotEmpty()) parts.add(rest)
        }
        if (parts.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        var cur = parts[0]
        var first = true
        for (p in parts.drop(1)) {
            val limit = if (first) 40 else maxLen      // first chunk stays short unless it is tiny
            if (cur.length + 1 + p.length <= limit) cur = "$cur $p"
            else { out.add(cur); cur = p; first = false }
        }
        out.add(cur)
        return out
    }
}
