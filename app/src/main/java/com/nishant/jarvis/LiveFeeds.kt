package com.nishant.jarvis

import org.json.JSONObject
import java.util.Locale

/**
 * v1.28 live data tools — free, no key, every source has fallbacks, nothing is ever invented.
 * Pure (network injected as [get]) so the parsers are unit-tested on fixtures saved from the box (Oct 29, 2026).
 */
object CricketLive {
    const val CRICINFO_RSS = "https://static.cricinfo.com/rss/livescores.xml"

    data class Inn(val runs: Int, val wkts: Int, val overs: Double)
    data class Match(val id: String, val t1: String, val t1s: String, val t2: String, val t2s: String, val desc: String, val series: String,
                     val format: String, val state: String, val status: String, val inn1: List<Inn>, val inn2: List<Inn>, val source: String) {
        val live: Boolean get() = Regex("(?i)in progress|innings break|tea|lunch|stumps|drink|rain|delay|toss").containsMatchIn(state + " " + status) && !complete
        val complete: Boolean get() = Regex("(?i)complete|won by|drawn|tied|no result|abandon").containsMatchIn(state + " " + status)
        val preview: Boolean get() = Regex("(?i)preview|upcoming|scheduled").containsMatchIn(state) || (inn1.isEmpty() && inn2.isEmpty() && !complete && !Regex("(?i)in progress").containsMatchIn(state))
        val name: String get() = "$t1 vs $t2" + (if (desc.isNotBlank()) ", $desc" else "")
    }
    data class Answer(val text: String, val spoken: String, val source: String, val matches: List<Match>, val ok: Boolean)

    private fun ov(o: Double): String { val whole = o.toInt(); val balls = Math.round((o - whole) * 10).toInt(); return if (balls >= 6) "${whole + 1}" else if (balls == 0) "$whole" else "$whole.$balls" }
    fun inn(i: Inn) = "${i.runs}/${i.wkts}" + (if (i.overs > 0) " (${ov(i.overs)} ov)" else "")
    fun scoreLine(m: Match): String {
        val a = if (m.inn1.isNotEmpty()) "${m.t1s} " + m.inn1.joinToString(" & ") { inn(it) } else ""
        val b = if (m.inn2.isNotEmpty()) "${m.t2s} " + m.inn2.joinToString(" & ") { inn(it) } else ""
        return listOf(a, b).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** Unescapes the Next.js flight data (\" → ") so the embedded match JSON can be read. */
    fun unescape(html: String): String = html.replace("\\\\\"", "\u0001").replace("\\\"", "\"").replace("\u0001", "\\\"")

    /** Balanced {...} starting at [start] (string-aware). */
    fun objectAt(s: String, start: Int, max: Int = 20000): String? {
        var depth = 0; var inStr = false; var esc = false
        var i = start
        while (i < s.length && i < start + max) {
            val c = s[i]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false }
            else when (c) { '"' -> inStr = true; '{' -> depth++; '}' -> { depth--; if (depth == 0) return s.substring(start, i + 1) } }
            i++
        }
        return null
    }

    fun objectAtLarge(s: String, start: Int) = objectAt(s, start, 3_000_000)

    /** Cricinfo's live-scores RSS — "Jharkhand 131/4 * v Delhi 515/5". */
    fun parseCricinfoRss(xml: String): List<Match> {
        val out = ArrayList<Match>()
        for (it in Regex("(?s)<item>.*?<title>(.*?)</title>.*?<guid>(.*?)</guid>").findAll(xml)) {
            val t = it.groupValues[1].replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
            val parts = t.split(Regex("\\s+v\\s+"), 2); if (parts.size < 2) continue
            fun side(p: String): Pair<String, List<Inn>> {
                val name = p.replace(Regex("\\d.*$"), "").replace("*", "").trim()
                val sc = Regex("(\\d{1,3})(?:/(\\d{1,2}))?").findAll(p.substringAfter(name)).map { m -> Inn(m.groupValues[1].toInt(), m.groupValues[2].toIntOrNull() ?: 10, 0.0) }.toList()
                return name to sc
            }
            val (a, ai) = side(parts[0]); val (b, bi) = side(parts[1])
            if (a.isBlank() || b.isBlank()) continue
            val batting = if (parts[0].contains("*")) a else if (parts[1].contains("*")) b else ""
            out.add(Match(it.groupValues[2].trim(), a, short(a), b, short(b), "", "", "", if (batting.isNotBlank()) "In Progress" else "", if (batting.isNotBlank()) "$batting batting" else "", ai, bi, "Cricinfo"))
        }
        return out
    }

    private val TEAM_ALIASES = linkedMapOf(
        "india" to listOf("india", "ind", "bharat", "भारत", "indw", "team india"), "new zealand" to listOf("new zealand", "nz", "kiwi", "kiwis"),
        "australia" to listOf("australia", "aus", "kangaroo"), "england" to listOf("england", "eng"), "pakistan" to listOf("pakistan", "pak"),
        "south africa" to listOf("south africa", "sa", "rsa", "proteas"), "sri lanka" to listOf("sri lanka", "sl", "srilanka"), "west indies" to listOf("west indies", "wi", "windies"),
        "bangladesh" to listOf("bangladesh", "ban", "bd"), "afghanistan" to listOf("afghanistan", "afg"), "zimbabwe" to listOf("zimbabwe", "zim"), "ireland" to listOf("ireland", "ire"),
        "nepal" to listOf("nepal", "nep"), "netherlands" to listOf("netherlands", "ned"),
        "mumbai" to listOf("mumbai", "mi"), "chennai" to listOf("chennai", "csk"), "bengaluru" to listOf("bengaluru", "bangalore", "rcb"), "kolkata" to listOf("kolkata", "kkr"),
        "delhi" to listOf("delhi", "dc"), "punjab" to listOf("punjab", "pbks"), "rajasthan" to listOf("rajasthan", "rr"), "hyderabad" to listOf("hyderabad", "srh"),
        "gujarat" to listOf("gujarat", "gt"), "lucknow" to listOf("lucknow", "lsg"))
    private fun short(n: String) = n.trim().split(" ").let { if (it.size == 1) it[0].take(3).uppercase(Locale.ROOT) else it.joinToString("") { w -> w.take(1).uppercase(Locale.ROOT) } }

    fun teamsIn(q: String): List<String> {
        val s = " " + q.lowercase(Locale.ROOT).replace(Regex("[^a-z\\u0900-\\u097f ]"), " ") + " "
        return TEAM_ALIASES.filter { (_, al) -> al.any { a -> if (a.length <= 3) s.contains(" $a ") else s.contains(a) } }.keys.toList()
    }
    private fun has(m: Match, team: String) = (m.t1 + " " + m.t2).lowercase(Locale.ROOT).let { n -> n.contains(team) || (team == "india" && Regex("\\bindia\\b").containsMatchIn(n)) }
    private fun women(q: String) = Regex("(?i)\\b(?:women|womens|mahila|ladies|ladkiyon|indw)\\b").containsMatchIn(q)
    fun isWomen(m: Match) = Regex("(?i)\\bwomen").containsMatchIn(m.t1 + " " + m.t2 + " " + m.series + " " + m.desc) || Regex("^[A-Z]{2,4}W$").matches(m.t1s)
    private fun rank(m: Match): Int = (if (m.live) 30 else if (m.complete) 10 else 0) + (if (Regex("(?i)test|odi|t20").containsMatchIn(m.format + m.desc)) 3 else 0) + (if (m.inn1.isNotEmpty() || m.inn2.isNotEmpty()) 2 else 0)

    fun line(m: Match): String {
        val sc = scoreLine(m)
        val st = m.status.ifBlank { m.state }
        return "🏏 ${m.name}" + (if (sc.isNotBlank()) "\n   $sc" else "") + (if (st.isNotBlank()) "\n   ${st}" else "")
    }
    fun spoken(m: Match): String {
        val sc = (if (m.inn1.isNotEmpty()) "${m.t1} ${m.inn1.last().runs} par ${m.inn1.last().wkts}" else "") +
            (if (m.inn2.isNotEmpty()) ", ${m.t2} ${m.inn2.last().runs} par ${m.inn2.last().wkts}" else "")
        return "${m.t1} versus ${m.t2}. " + (if (sc.isNotBlank()) "$sc. " else "") + m.status.ifBlank { m.state }
    }

    /** Pick what he asked about. Never invents: if nothing matches, says which matches ARE on. */
    fun answer(q: String, all: List<Match>, source: String): Answer {
        if (all.isEmpty()) return Answer("❌ Live score abhi kisi source se nahi mila ($source). Net check karke dobara pucho — main andaza nahi lagaunga.", "Live score abhi nahi mil paya, main andaza nahi lagaunga.", source, emptyList(), false)
        val teams = teamsIn(q)
        val pool = all.filter { m -> isWomen(m) == women(q) }.ifEmpty { all }
        if (teams.isNotEmpty()) {
            val hit = pool.filter { m -> teams.all { has(m, it) } }.ifEmpty { pool.filter { m -> teams.any { has(m, it) } } }.sortedByDescending { rank(it) }
            if (hit.isNotEmpty()) {
                val top = hit.first()
                val extra = if (top.preview) "\n(Match abhi shuru nahi hua — score tab aayega jab khel shuru hoga.)" else ""
                return Answer(line(top) + extra + "\n— ${top.source}, abhi", spoken(top), top.source, listOf(top), true)
            }
            val livesNow = pool.filter { it.live }.sortedByDescending { rank(it) }.take(3)
            val name = teams.joinToString(" / ") { it.replaceFirstChar { c -> c.uppercase() } }
            return Answer("$name ka abhi koi match list mein nahi hai." + (if (livesNow.isNotEmpty()) "\nAbhi ye chal rahe hain:\n" + livesNow.joinToString("\n") { line(it) } else "") + "\n— $source", "$name ka abhi koi match nahi chal raha.", source, livesNow, true)
        }
        val live = pool.filter { it.live }.sortedByDescending { rank(it) }
        val show = (if (live.isNotEmpty()) live else pool.sortedByDescending { rank(it) }).take(3)
        val head = if (live.isNotEmpty()) "Abhi live:" else "Abhi koi match live nahi; latest:"
        return Answer(head + "\n" + show.joinToString("\n") { line(it) } + "\n— $source", show.firstOrNull()?.let { spoken(it) } ?: "Koi match nahi mila.", source, show, true)
    }

    /**
     * v1.71: CricketData.org (only with his key) → Cricinfo RSS → honest "key chahiye / score abhi nahi mila" ([com.nishant.jarvis.os.KarenApis.cricket]).
     * The old Cricbuzz HTML scraping path is removed. [get] null = Karen's own HTTP with the 60-second cache; tests inject a fake.
     */
    fun fetch(q: String, get: ((String) -> String)? = null, tried: MutableList<String>? = null, key: String? = null): Answer =
        com.nishant.jarvis.os.KarenApis.cricket(q, key, get?.let { g -> { u: String, _: Map<String, String> -> g(u) } }, tried)
}

object NewsLive {
    data class Item(val title: String, val source: String, val link: String)
    data class Answer(val text: String, val spoken: String, val items: List<Item>, val source: String, val ok: Boolean)

    private fun cdata(s: String) = s.replace(Regex("(?s)<!\\[CDATA\\[(.*?)]]>"), "$1").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#039;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace(Regex("<[^>]+>"), "").replace(Regex("\\s+"), " ").trim()

    /** Any RSS 2.0 feed (Google News, TOI, The Hindu, NDTV, BBC, Bing News). Google News titles end in " - Source". */
    fun parseRss(xml: String, feedName: String, limit: Int = 8): List<Item> {
        val out = ArrayList<Item>()
        for (m in Regex("(?s)<item\\b.*?</item>").findAll(xml)) {
            val body = m.value
            val t = cdata(Regex("(?s)<title>(.*?)</title>").find(body)?.groupValues?.get(1) ?: continue)
            if (t.isBlank()) continue
            val link = cdata(Regex("(?s)<link>(.*?)</link>").find(body)?.groupValues?.get(1) ?: "")
            val src = Regex("(?s)<source[^>]*>(.*?)</source>").find(body)?.groupValues?.get(1)?.let { cdata(it) }
            val title = if (src != null && t.endsWith(" - $src")) t.removeSuffix(" - $src") else t
            if (out.none { it.title.equals(title, true) }) out.add(Item(title.take(180), src ?: feedName, link))
            if (out.size >= limit) break
        }
        return out
    }

    private val TOPICS = mapOf(
        "sports" to listOf("sports", "sport", "khel", "खेल"), "cricket" to listOf("cricket", "क्रिकेट"), "technology" to listOf("tech", "technology", "gadget", "mobile", "ai"),
        "business" to listOf("business", "share market", "stock", "market", "sensex", "nifty", "byapar", "vyapar"), "entertainment" to listOf("bollywood", "movie", "film", "entertainment", "manoranjan"),
        "politics" to listOf("politics", "rajneeti", "election", "chunav"), "world" to listOf("world", "duniya", "international", "videsh"))
    fun topicOf(t: String?): String? = t?.lowercase(Locale.ROOT)?.trim()?.takeIf { it.isNotBlank() }

    // v1.71 Karen free APIs: more publisher feeds + a combined "India + tech daily" (KarenApis / news_daily tool)
    const val HN_TOP = "https://hacker-news.firebaseio.com/v0/topstories.json"
    fun hnItem(id: Long) = "https://hacker-news.firebaseio.com/v0/item/$id.json"
    fun isTech(topic: String?): Boolean = topic != null && Regex("(?i)^(?:tech|technology|gadget|gadgets|mobile|ai|science|sci-tech|startup|startups)(?: news)?$").matches(topic.trim())

    /** India headlines, in fallback order (Google News first). */
    fun indiaFeeds(hindi: Boolean): List<Pair<String, String>> {
        val loc = if (hindi) "hl=hi&gl=IN&ceid=IN:hi" else "hl=en-IN&gl=IN&ceid=IN:en"
        return listOfNotNull(
            "Google News" to "https://news.google.com/rss?$loc",
            if (hindi) "BBC Hindi" to "https://feeds.bbci.co.uk/hindi/rss.xml" else null,
            "Times of India" to "https://timesofindia.indiatimes.com/rssfeedstopstories.cms",
            "The Hindu" to "https://www.thehindu.com/news/national/feeder/default.rss",
            "NDTV" to "https://feeds.feedburner.com/ndtvnews-top-stories",
            if (!hindi) "BBC Hindi" to "https://feeds.bbci.co.uk/hindi/rss.xml" else null)
    }
    /** Tech headlines, in fallback order; Hacker News (Firebase API, JSON) last. */
    fun techFeeds(hindi: Boolean): List<Pair<String, String>> {
        val loc = if (hindi) "hl=hi&gl=IN&ceid=IN:hi" else "hl=en-IN&gl=IN&ceid=IN:en"
        return listOf(
            "Google News" to "https://news.google.com/rss/search?q=technology&$loc",
            "The Hindu Sci-Tech" to "https://www.thehindu.com/sci-tech/technology/feeder/default.rss",
            "Gadgets360" to "https://feeds.feedburner.com/gadgets360-latest",
            "Livemint Tech" to "https://www.livemint.com/rss/technology",
            "Hacker News" to HN_TOP)
    }

    /** Hacker News top story ids (JSON array) → first [limit] ids. */
    fun parseHnIds(json: String, limit: Int): List<Long> {
        val arr = org.json.JSONArray(json); val out = ArrayList<Long>()
        for (i in 0 until minOf(limit, arr.length())) out.add(arr.optLong(i))
        return out.filter { it > 0 }
    }
    fun parseHnItem(json: String): Item? {
        val o = JSONObject(json)
        val t = o.optString("title").trim(); if (t.isBlank() || o.optBoolean("deleted") || o.optBoolean("dead")) return null
        return Item(t.take(180), "Hacker News", o.optString("url").ifBlank { "https://news.ycombinator.com/item?id=${o.optLong("id")}" })
    }
    /** One feed → items (RSS, or the Hacker News API). */
    fun items(name: String, url: String, get: (String) -> String, limit: Int): List<Item> =
        if (url == HN_TOP) parseHnIds(get(url), limit).mapNotNull { id -> try { parseHnItem(get(hnItem(id))) } catch (_: Exception) { null } }
        else parseRss(get(url), name, limit)

    private fun firstOk(list: List<Pair<String, String>>, get: (String) -> String, limit: Int, tried: MutableList<String>?): Pair<String, List<Item>>? {
        for ((name, url) in list) {
            try {
                val got = items(name, url, get, limit)
                tried?.add("$name: ${got.size}")
                if (got.isNotEmpty()) return name to got
            } catch (e: Exception) { tried?.add("$name: ${e.message?.take(60)}") }
        }
        return null
    }

    /** "India + tech daily": India top stories + tech, each from the first feed that answers. ok=false only when both fail. */
    fun daily(hindi: Boolean, get: (String) -> String, limit: Int = 4, tried: MutableList<String>? = null): Answer {
        val india = firstOk(indiaFeeds(hindi), get, limit, tried)
        val tech = firstOk(techFeeds(hindi), get, limit, tried)
        if (india == null && tech == null) return Answer("❌ Aaj ki news abhi kisi source se nahi aayi (Google News, TOI, The Hindu, NDTV, BBC Hindi, Gadgets360, Livemint, Hacker News). Net check karke dobara pucho.",
            "News abhi nahi aa paayi, internet check karo.", emptyList(), "", false)
        val sb = StringBuilder("📰 Aaj ka India + Tech digest")
        india?.let { (n, l) -> sb.append("\n\n🇮🇳 India:\n").append(l.mapIndexed { i, it -> "${i + 1}. ${it.title}" + (if (it.source != n) " (${it.source})" else "") }.joinToString("\n")).append("\n— $n") }
            ?: sb.append("\n\n🇮🇳 India: abhi nahi aayi")
        tech?.let { (n, l) -> sb.append("\n\n💻 Tech:\n").append(l.mapIndexed { i, it -> "${i + 1}. ${it.title}" + (if (it.source != n) " (${it.source})" else "") }.joinToString("\n")).append("\n— $n") }
            ?: sb.append("\n\n💻 Tech: abhi nahi aayi")
        val spoken = "Aaj ki khabrein. " + (india?.second?.take(2)?.joinToString(". ") { it.title }?.let { "India: $it. " } ?: "") +
            (tech?.second?.take(2)?.joinToString(". ") { it.title }?.let { "Tech: $it." } ?: "")
        val all = (india?.second ?: emptyList()) + (tech?.second ?: emptyList())
        return Answer(sb.toString(), spoken, all, listOfNotNull(india?.first, tech?.first).distinct().joinToString(" + "), true)
    }

    fun feeds(topic: String?, hindi: Boolean): List<Pair<String, String>> {
        val loc = if (hindi) "hl=hi&gl=IN&ceid=IN:hi" else "hl=en-IN&gl=IN&ceid=IN:en"
        val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
        if (isTech(topic)) return techFeeds(hindi)
        return if (topic == null) listOfNotNull(
            "Google News" to "https://news.google.com/rss?$loc",
            if (hindi) "BBC Hindi" to "https://feeds.bbci.co.uk/hindi/rss.xml" else "Times of India" to "https://timesofindia.indiatimes.com/rssfeedstopstories.cms",
            "The Hindu" to "https://www.thehindu.com/news/national/feeder/default.rss",
            "NDTV" to "https://feeds.feedburner.com/ndtvnews-top-stories",
            if (hindi) "Times of India" to "https://timesofindia.indiatimes.com/rssfeedstopstories.cms" else "BBC Hindi" to "https://feeds.bbci.co.uk/hindi/rss.xml")
        else listOf(
            "Google News" to "https://news.google.com/rss/search?q=${enc(topic)}&$loc",
            "Bing News" to "https://www.bing.com/news/search?q=${enc(topic + " India")}&format=rss",
            "Times of India" to (if (TOPICS["sports"]!!.any { topic.contains(it) } || topic.contains("cricket")) "https://timesofindia.indiatimes.com/rssfeeds/4719148.cms" else "https://timesofindia.indiatimes.com/rssfeedstopstories.cms"))
    }

    fun fetch(topic: String?, hindi: Boolean, get: (String) -> String, limit: Int = 5, tried: MutableList<String>? = null): Answer {
        val tp = topicOf(topic)
        for ((name, url) in feeds(tp, hindi)) {
            try {
                val items = this.items(name, url, get, limit)
                tried?.add("$name: ${items.size}")
                if (items.isNotEmpty()) {
                    val head = if (tp == null) "📰 Aaj ki top headlines" else "📰 ${tp.replaceFirstChar { it.uppercase() }} ki latest news"
                    val text = head + ":\n" + items.mapIndexed { i, it -> "${i + 1}. ${it.title}" + (if (it.source != name) " (${it.source})" else "") }.joinToString("\n") + "\n— $name"
                    val spoken = head.removePrefix("📰 ") + ". " + items.take(3).joinToString(". ") { it.title } + "."
                    return Answer(text, spoken, items, name, true)
                }
            } catch (e: Exception) { tried?.add("$name: ${e.message?.take(60)}") }
        }
        return Answer("❌ News abhi kisi source se nahi aayi (Google News, TOI, The Hindu, NDTV). Net check karke dobara pucho.", "News abhi nahi aa paayi, internet check karo.", emptyList(), "", false)
    }
}
