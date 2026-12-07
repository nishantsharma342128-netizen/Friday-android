package com.nishant.jarvis

import java.util.Locale

/**
 * v1.33 FRIDAY YouTube/Instagram helper upgrade (pure, unit-tested in V133UpgradeTest): every title in the YouTube pack gets a score
 * out of 100 with one Hinglish tip, hashtags are cleaned to the platforms' rules, and the Insta pack gets one ready "best 5" set and a
 * caption first-line check. Rules used (public platform behaviour, no API/key):
 *  - YouTube: titles get cut around 60 characters on phones; the first 3 hashtags show above the title; more than 15 hashtags →
 *    YouTube ignores ALL of them (YouTube help: "Hashtag policies").
 *  - Instagram: max 5 hashtags per post/reel (Instagram's own limit, Dec 2025); the caption shows ~125 characters before "…more".
 */
object CreatorCheck {
    data class Score(val points: Int, val tips: List<String>) { val stars: String get() = when { points >= 80 -> "⭐⭐⭐"; points >= 60 -> "⭐⭐"; else -> "⭐" } }

    private val POWER = Regex("(?i)\\b(?:secret|mistakes?|easy|fast|faster|best|never|stop|without|free|only|simple|hack|trick|tips?|beginners?|step by step|in \\d+ (?:sec|seconds|min|minutes|days)|vs|why|how|before|after|first|ultimate|complete|real|shocking|truth|asaan|jaldi|sirf)\\b")
    private val STOP = setOf("in", "on", "the", "a", "an", "of", "for", "to", "and", "with", "your", "my", "is", "kaise", "ka", "ki", "ke", "se", "mein")

    fun mainWord(topic: String): String = topic.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}+#]+")).filter { it.length >= 2 && it !in STOP }.firstOrNull() ?: ""

    /** YouTube title score (Shorts or long). */
    fun title(title: String, topic: String, short: Boolean = true): Score {
        var p = 50; val tips = ArrayList<String>()
        val t = title.replace(Regex("\\s*#shorts\\b", RegexOption.IGNORE_CASE), "").trim()
        val len = t.length
        when {
            len in 25..60 -> p += 15
            len > 70 -> { p -= 20; tips.add("Title ${len} chars ka hai — phone pe ~60 ke baad kat jaata hai, chhota karo") }
            len > 60 -> { p -= 5; tips.add("60 chars se thoda lamba — end ka hissa kat sakta hai") }
            len < 20 -> { p -= 10; tips.add("Bahut chhota — kya milega woh bhi likho (jaise \"in 60 Seconds\")") }
        }
        val mw = mainWord(topic)
        val first = t.lowercase(Locale.ROOT).split(Regex("\\s+")).take(4).joinToString(" ")
        if (mw.isNotBlank()) { if (first.contains(mw)) p += 15 else if (t.lowercase(Locale.ROOT).contains(mw)) { p += 5; tips.add("\"$mw\" ko shuru ke 3-4 words mein lao (search mein dikhega)") } else { p -= 15; tips.add("Topic ka main word \"$mw\" title mein nahi hai") } }
        if (Regex("\\d").containsMatchIn(t)) p += 10 else tips.add("Ek number daalo (60 sec, 3 tips, 2026) — click badhta hai")
        if (POWER.containsMatchIn(t)) p += 10 else tips.add("Ek power word: Easy / Without / Mistake / Secret / Fast")
        if (t.contains('?') || t.contains('!')) p += 5
        val caps = t.split(Regex("\\s+")).count { it.length >= 4 && it.any(Char::isLetter) && it == it.uppercase(Locale.ROOT) }
        if (caps > 2) { p -= 10; tips.add("Itne CAPS clickbait lagte hain — 1-2 word hi CAPS") }
        val emoji = t.codePoints().filter { it >= 0x1F300 }.count()
        if (emoji > 2) { p -= 5; tips.add("Emoji 1-2 kaafi hain") }
        if (!short && len < 30) tips.add("Long video: thoda detail (kis ke liye, kya seekhenge)")
        return Score(p.coerceIn(0, 100), tips.take(2))
    }

    fun bestTitle(titles: List<String>, topic: String, short: Boolean = true): Int = titles.indices.maxByOrNull { title(titles[it], topic, short).points } ?: 0

    /** "#Python", "python", "# python!!" → "#python"; drops blanks + duplicates (case-insensitive), keeps order. */
    fun cleanTags(raw: List<String>): List<String> {
        val seen = HashSet<String>(); val out = ArrayList<String>()
        for (r in raw.flatMap { it.split(Regex("[\\s,]+")) }) {
            val core = r.trim().trimStart('#').replace(Regex("[^\\p{L}\\p{N}_]"), "")
            if (core.length < 2 || core.all(Char::isDigit)) continue
            if (seen.add(core.lowercase(Locale.ROOT))) out.add("#" + core)
        }
        return out
    }

    data class Tags(val tags: List<String>, val note: String)
    /** YouTube: topic tag first, #shorts kept for Shorts, max 15 (more = all ignored); note says which 3 show above the title. */
    fun youtube(raw: List<String>, topic: String, short: Boolean): Tags {
        var l = cleanTags(raw).filter { short || !it.equals("#shorts", true) }
        val mw = mainWord(topic).replace(Regex("[^\\p{L}\\p{N}_]"), "")
        if (mw.length >= 2) l = listOf(l.firstOrNull { it.equals("#$mw", true) } ?: "#$mw") + l.filter { !it.equals("#$mw", true) }   // topic tag first (shows above the title)
        if (short && l.none { it.equals("#shorts", true) }) l = l + "#shorts"
        val over = l.size > 15
        l = l.take(15)
        return Tags(l, (if (over) "15 se zyada the — YouTube 15+ pe saare ignore kar deta hai, isliye 15 rakhe. " else "") + "Title ke upar ye 3 dikhenge: " + l.take(3).joinToString(" "))
    }

    /** Instagram: one ready set of max 5 — topic/niche first, then broad, from the pack's sets. */
    fun insta(sets: Map<String, List<String>>, topic: String): Tags {
        val mw = mainWord(topic).replace(Regex("[^\\p{L}\\p{N}_]"), "")
        val niche = sets.entries.filter { !it.key.equals("Broad", true) }.flatMap { it.value }
        val broad = sets.entries.filter { it.key.equals("Broad", true) }.flatMap { it.value }
        val pick = cleanTags((if (mw.length >= 2) listOf("#$mw") else emptyList()) + niche.take(3) + broad.take(2) + niche.drop(3) + broad.drop(2)).take(5)
        return Tags(pick, "Instagram ab ek post pe max 5 hashtag leta hai — ye 5 sabse kaam ke hain")
    }

    /** Caption: the first ~125 chars show before "…more". */
    fun captionFirstLine(caption: String): Score {
        val first = caption.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: ""
        val tips = ArrayList<String>(); var p = 70
        if (first.length > 125) { p -= 25; tips.add("Pehli line ${first.length} chars — 125 ke baad \"…more\" mein chhup jaati hai, hook pehle 125 mein rakho") }
        if (first.length < 15) { p -= 15; tips.add("Pehli line mein hook likho (scroll rokne wala)") }
        if (POWER.containsMatchIn(first) || first.contains('?')) p += 20 else tips.add("Hook mein Stop / How / Why / Easy jaisa word")
        if (Regex("(?i)comment|save|share|follow").containsMatchIn(caption)) p += 10 else tips.add("End mein CTA: \"Save karo / comment karo\"")
        return Score(p.coerceIn(0, 100), tips.take(2))
    }
}
