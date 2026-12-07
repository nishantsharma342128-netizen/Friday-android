package com.nishant.jarvis

import java.net.URI
import java.util.Locale

/** HTML-only, no key. Empty/blocked pages return null and callers use the existing live-search path. */
object CricbuzzLive {
    const val INDEX = "https://www.cricbuzz.com/cricket-match/live-scores"
    data class Match(val name: String, val score: String?, val status: String, val url: String)
    private val link = Regex("(?i)href\\s*=\\s*[\"']([^\"']*/live-cricket-scores/\\d+/[^\"'#? ]+)[\"']")
    private val title = Regex("(?is)<title[^>]*>(.*?)</title>")
    private val tag = Regex("<[^>]+>")
    private fun clean(raw: String) = raw.replace(tag, " ").replace("&amp;", "&").replace("&#39;", "'")
        .replace("&quot;", "\"").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()
    fun links(html: String): List<String> = link.findAll(html).mapNotNull {
        val h = it.groupValues[1].replace("&amp;", "&")
        try { val uri = URI(INDEX).resolve(h); if (uri.scheme == "https" && uri.host == "www.cricbuzz.com") uri.toString() else null } catch (_: Exception) { null }
    }.distinct().take(80).toList()
    fun parse(html: String, url: String): Match? {
        val t = clean(title.find(html)?.groupValues?.get(1) ?: return null)
        val sections = t.split(Regex("\\s*[|–]\\s*"), limit = 3)
        val head = sections.firstOrNull()?.trim().orEmpty()
        // Cricbuzz puts the live score in title ahead of '|', but at innings break/result it may show only match name.
        val score = Regex("(?i)\\b(?:IND|NZ|ENG|AUS|PAK|SA|SL|WI|BAN|AFG|IRE|USA|UAE|NEP|[A-Z][a-z]{2,})\\s+\\d{1,3}/\\d{1,2}(?:\\s*\\([^)]*\\))?").find(head)?.value
        val name = Regex("(?i)([A-Za-z][A-Za-z .]+?\\s+vs\\s+[A-Za-z][A-Za-z .]+?)(?:,|\\s*[-|]|$)").find(t)?.groupValues?.get(1)?.trim()
            ?: head.substringAfter("|").takeIf { it.contains(" vs ", true) }?.trim()
            ?: return null
        val status = when {
            Regex("(?i)won by|match tied|no result|abandoned|match drawn").containsMatchIn(t) -> Regex("(?i)(?:[A-Za-z ]+ won by [^|,.]+|match tied|no result|abandoned|match drawn)").find(t)?.value?.trim() ?: "result"
            Regex("(?i)innings break|innings interval|lunch|tea break|rain delay|stumps").containsMatchIn(t) -> Regex("(?i)innings break|innings interval|lunch|tea break|rain delay|stumps").find(t)?.value ?: "break"
            score != null -> "live"
            else -> "status unavailable"
        }
        return Match(name.take(110), score, status, url)
    }
    /** v1.28: Cricbuzz page titles no longer carry scores — the real answer comes from [CricketLive] (embedded JSON + 2 fallbacks). */
    fun liveText(q: String, get: (String) -> String = { ToolExec.get(it) }): String? = CricketLive.fetch(q, get).let { if (it.ok) it.text else null }
    fun query(q: String): Boolean = ToolRouter.isCricket(q)   // v1.28: cricket context required ("credit score" is not cricket)
    fun select(q: String, matches: List<Match>): Match? {
        val s = q.lowercase(Locale.ROOT)
        val teams = mapOf("india" to listOf("india", "ind"), "new zealand" to listOf("new zealand", "nz"), "australia" to listOf("australia", "aus"), "england" to listOf("england", "eng"), "pakistan" to listOf("pakistan", "pak"))
        val sought = teams.filterValues { aliases -> aliases.any { Regex("(?i)\\b${Regex.escape(it)}\\b").containsMatchIn(s) } }.keys.ifEmpty { setOf("india") }
        return matches.filter { m -> sought.all { team -> m.name.contains(team, true) || (team == "new zealand" && Regex("\\bNZ\\b").containsMatchIn(m.name)) } }
            .maxByOrNull { if (it.status == "live") 3 else if (it.status == "status unavailable") 0 else 1 }
    }
    fun format(m: Match) = "🏏 ${m.name}: ${m.score?.plus(" · ") ?: ""}${m.status} (Cricbuzz)"
    @Volatile private var cachedAt = 0L
    @Volatile private var cache: List<Match> = emptyList()
    @Synchronized fun fetch(q: String, get: (String) -> String = { Net.get(it) }): Match? {
        val now = System.currentTimeMillis()
        if (now - cachedAt >= 30_000 || cachedAt == 0L) {
            val listing = get(INDEX)
            // Only requested teams first; cap network pages, never chase external hosts.
            val desired = links(listing).sortedByDescending { url ->
                val u = url.lowercase(Locale.ROOT); val tokens = q.lowercase(Locale.ROOT)
                (if (u.contains("india") || u.contains("-ind-")) 2 else 0) + (if (tokens.contains("nz") && (u.contains("zealand") || u.contains("-nz-"))) 2 else 0)
            }.take(6)
            cache = desired.mapNotNull { u -> try { parse(get(u), u) } catch (_: Exception) { null } }
            cachedAt = now
        }
        return select(q, cache)
    }
}
