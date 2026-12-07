package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/*
 * v1.59 FRIDAY skills (pure half, JVM-tested in V159FridayTest). His ask (Nov 2, 5:53-6:00 AM, Hermes Agent reel): carousel maker,
 * trend radar, idea engine, topic → faceless video — "koi bhi feature duplicate na ho". So each one EXTENDS what FRIDAY had:
 *  - carousel  → the v1.22 Insta pack carousel (StudioPacks.instaPack + CarouselRender): [CarouselPlan] keeps it 5-10 slides,
 *                cover → content → CTA, design-floor text (no emoji icons, no "·" meta); one voice command saves + shares the PNGs.
 *  - trends    → the v1.22 Studio signals (Google Trends + Google News RSS) get coding/AI sources: GitHub trending, Hacker News,
 *                dev.to (+ Reddit when the phone's network allows it), each with a one-line why + a reel angle. [TrendRadar]
 *  - ideas     → the v1.22 Studio idea engine ("aaj ka video idea do") now leads with 5 reel ideas (hook + angle, Hinglish)
 *                from his own best videos (YouTube RSS view counts) + the radar. [ReelIdeas]. EDITH's Idea Lab (app ideas) stays separate.
 *  - faceless  → the v1.32 Cartoon Short (faceless) editor: "X topic pe faceless video bana" now writes the script, speaks it with the
 *                existing voice engine, and feeds that voice into the SAME editor (captions, icons, stock clips, music). [FacelessPlan]
 */

// ===================================================================== trend radar
object TrendRadar {
    data class Item(val title: String, val source: String, val url: String, val score: Int, val why: String, val angle: String, val kind: String)

    const val HN_URL = "https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=30"
    const val GITHUB_URL = "https://github.com/trending?since=daily"
    const val DEVTO_URL = "https://dev.to/api/articles?top=1&per_page=20&tag=ai"
    val REDDIT_URLS = listOf("https://www.reddit.com/r/LocalLLaMA/top.json?t=day&limit=10", "https://www.reddit.com/r/programming/top.json?t=day&limit=10")
    const val CACHE_MS = 3 * 3_600_000L

    private val NICHE = Regex("(?i)\\b(?:ai|a\\.i\\.|llm|llms|gpt|chatgpt|claude|gemini|openai|anthropic|agent|agents|agentic|model|models|prompt|rag|ml|neural|" +
        "code|coding|coder|developer|devs?|program\\w*|python|javascript|typescript|java|kotlin|rust|go|golang|zig|react|node|web|css|html|api|sdk|app|apps|android|" +
        "linux|terminal|cli|github|git|open[- ]?source|repo|framework|library|browser|database|sql|compiler|automation|bot|robot\\w*|tool|tools|cursor|copilot|vs ?code|mcp)\\b")
    fun inNiche(s: String) = NICHE.containsMatchIn(s)
    private val AI = Regex("(?i)\\b(?:ai|llm|gpt|claude|gemini|openai|anthropic|agent\\w*|model|rag|prompt|ml|neural|copilot|cursor|mcp)\\b")

    private fun short(t: String, n: Int = 60): String { val s = t.replace(Regex("\\s+"), " ").trim(); return if (s.length <= n) s else s.take(n).substringBeforeLast(' ') + "…" }
    private fun num(n: Int): String = when { n >= 1000 -> String.format(Locale.US, "%.1fk", n / 1000.0).replace(".0k", "k"); else -> n.toString() }

    /** The reel angle — what HE would say on camera (Hinglish), by kind of item. */
    fun angle(title: String, kind: String): String {
        val s = short(title, 48)
        return when {
            kind == "repo" -> "\"$s\" — ye repo kya karta hai, 30 sec mein phone pe demo"
            AI.containsMatchIn(title) -> "\"$s\" — coders ke liye iska matlab, 3 points mein"
            kind == "article" -> "\"$s\" — problem → trick → result, Hinglish mein simple"
            else -> "\"$s\" — aaj ki tech baat, coder ke angle se 20 sec mein"
        }
    }

    fun hn(json: String): List<Item> = try {
        val a = JSONObject(json).optJSONArray("hits") ?: JSONArray()
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { h ->
            val t = h.optString("title").trim(); if (t.isEmpty()) return@let null
            val pts = h.optInt("points"); val com = h.optInt("num_comments")
            val url = h.optString("url").ifBlank { "https://news.ycombinator.com/item?id=" + h.optString("objectID") }
            Item(t, "Hacker News", url, pts, "Hacker News pe ${num(pts)} points, ${num(com)} comments", angle(t, "news"), "news")
        } }
    } catch (_: Exception) { emptyList() }

    fun github(html: String): List<Item> = Regex("(?s)<article class=\"Box-row\">(.*?)</article>").findAll(html).mapNotNull { m ->
        val b = m.groupValues[1]
        val path = Regex("(?s)<h2[^>]*>.*?href=\"/([^\"/]+/[^\"/]+)\"").find(b)?.groupValues?.get(1) ?: return@mapNotNull null
        val desc = Regex("(?s)<p class=\"col-9[^\"]*\">(.*?)</p>").find(b)?.groupValues?.get(1)?.let { StudioRss.unescape(it.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ")) } ?: ""
        val lang = Regex("itemprop=\"programmingLanguage\">([^<]+)<").find(b)?.groupValues?.get(1)?.trim() ?: ""
        val today = Regex("([\\d,]+)\\s+stars? (?:today|this week)").find(b)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() ?: 0
        val name = path.substringAfter('/')
        val title = name + (if (desc.isNotBlank()) ": " + short(desc, 90) else "")
        Item(title, "GitHub trending", "https://github.com/$path", today,
            "GitHub pe aaj ${num(today)} stars" + (if (lang.isNotBlank()) " ($lang)" else ""), angle(if (desc.isNotBlank()) "$name — ${short(desc, 40)}" else name, "repo"), "repo")
    }.toList()

    fun devto(json: String): List<Item> = try {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { o ->
            val t = o.optString("title").trim(); if (t.isEmpty()) return@let null
            val r = o.optInt("public_reactions_count", o.optInt("positive_reactions_count"))
            Item(t, "dev.to", o.optString("url"), r, "dev.to pe ${num(r)} developers ne pasand kiya", angle(t, "article"), "article")
        } }
    } catch (_: Exception) { emptyList() }

    /** Reddit listing JSON (data.children[].data). Often blocked off-phone; best effort. */
    fun reddit(json: String): List<Item> = try {
        val a = JSONObject(json).optJSONObject("data")?.optJSONArray("children") ?: JSONArray()
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.optJSONObject("data")?.let { d ->
            val t = d.optString("title").trim(); if (t.isEmpty() || d.optBoolean("over_18")) return@let null
            val ups = d.optInt("ups"); val sub = d.optString("subreddit")
            Item(t, "Reddit r/$sub", "https://www.reddit.com" + d.optString("permalink"), ups, "r/$sub pe ${num(ups)} upvotes", angle(t, "news"), "news")
        } }
    } catch (_: Exception) { emptyList() }

    fun fromNews(news: List<StudioRss.News>): List<Item> = news.filter { StudioRss.isTech(it.title) }.map {
        Item(it.title, it.source.ifBlank { "Google News" }, it.link, 50, "Aaj ki tech news (${it.source.ifBlank { "Google News" }})", angle(it.title, "news"), "news") }

    /**
     * Niche filter (coding / AI), de-duplicated, best first, sources mixed (round-robin) so one site can't fill the list.
     * Scores are only compared inside a source (HN points ≠ GitHub stars).
     */
    fun merge(sources: List<List<Item>>, n: Int = 8): List<Item> {
        val lists = sources.map { l -> l.filter { inNiche(it.title) }.sortedByDescending { it.score } }.filter { it.isNotEmpty() }
        val out = ArrayList<Item>()
        var i = 0
        while (out.size < n && lists.any { i < it.size }) {
            for (l in lists) if (i < l.size && out.size < n) { val it0 = l[i]; if (out.none { StudioIdeas.similar(it.title, it0.title) || it.url == it0.url }) out.add(it0) }
            i++
        }
        return out
    }

    fun encode(items: List<Item>, at: Long): String = JSONObject().put("at", at).put("items", JSONArray().apply { items.forEach { put(JSONObject().put("t", it.title).put("s", it.source)
        .put("u", it.url).put("n", it.score).put("w", it.why).put("a", it.angle).put("k", it.kind)) } }).toString()
    fun decode(s: String?): Pair<Long, List<Item>> = try {
        val j = JSONObject(s ?: ""); val a = j.optJSONArray("items") ?: JSONArray()
        j.optLong("at") to (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.optString("t"), it.optString("s"), it.optString("u"), it.optInt("n"), it.optString("w"), it.optString("a"), it.optString("k")) }
    } catch (_: Exception) { 0L to emptyList() }
    fun fresh(cachedAt: Long, now: Long) = cachedAt > 0 && now - cachedAt in 0 until CACHE_MS

    /** Spoken summary: top 3, short. */
    fun spoken(items: List<Item>): String = if (items.isEmpty()) "Abhi trend list nahi mili, net check karo." else
        "Aaj coding aur AI mein: " + items.take(3).joinToString(". ") { short(it.title.substringBefore(':'), 40) } + ". Poori list screen pe."
}

// ===================================================================== idea engine (5 reel ideas a day)
object ReelIdeas {
    data class ReelIdea(val hook: String, val angle: String, val topic: String, val basedOn: String)

    /** His best-performing uploads (RSS view counts), most viewed first; views 0 = unknown. */
    fun best(uploads: List<StudioRss.Upload>, n: Int = 3): List<StudioRss.Upload> = uploads.filter { it.views > 0 }.sortedByDescending { it.views }.take(n)

    private fun clean(t: String) = t.replace(Regex("#\\S+"), "").replace(Regex("[|].*$"), "").replace(GuardText.EMOJI, "").replace(Regex("\\s+"), " ").trim().take(60)

    /** Local (offline) 5 ideas: 2 from his winners, 3 from the radar, evergreen fill. Always 5 when n = 5. */
    fun local(uploads: List<StudioRss.Upload>, trends: List<TrendRadar.Item>, done: List<String> = emptyList(), seed: Int = 0, n: Int = 5): List<ReelIdea> {
        val out = ArrayList<ReelIdea>()
        fun add(r: ReelIdea) { if (out.size < n && out.none { StudioIdeas.similar(it.topic, r.topic) } && !StudioIdeas.isDuplicate(r.topic, done)) out.add(r) }
        val win = best(uploads)
        win.take(2).forEachIndexed { i, u ->
            val t = clean(u.title)
            if (i == 0) add(ReelIdea("\"$t\" ka part 2 — 3 aur tricks jo log nahi jaante", "Ye tumhari sabse chali video hai (${u.views} views) — usi topic pe aage badho", "$t part 2", "Tumhari best video"))
            else add(ReelIdea("$t — 5 galtiyan jo beginners karte hain", "Tumhari chali hui video (${u.views} views) ka ulta angle: galtiyan", "$t mistakes", "Tumhari best video"))
        }
        trends.take(6).forEach { tr ->
            val name = clean(tr.title.substringBefore(':'))
            val hook = when (tr.kind) { "repo" -> "Ye free tool aaj GitHub pe sabse upar hai — phone pe chala ke dikhata hoon"
                "article" -> "$name — 20 second mein samjho"
                else -> "$name — coders ke liye iska matlab kya hai?" }
            add(ReelIdea(hook, tr.angle, name, tr.source))
        }
        val bank = StudioIdeas.BANK.map { it.first }
        val k = if (bank.isEmpty()) 0 else ((seed % bank.size) + bank.size) % bank.size
        for (t in bank.drop(k) + bank.take(k)) { if (out.size >= n) break; add(ReelIdea("$t — phone se, bina laptop", "Evergreen: beginners hamesha search karte hain", t, "Evergreen")) }
        return out
    }

    fun aiPrompt(uploads: List<StudioRss.Upload>, trends: List<TrendRadar.Item>, niche: String): String = buildString {
        append("You are Friday, content strategist for Nishant (Hinglish coding-on-phone creator; niche: ").append(niche).append(").\n")
        val win = best(uploads, 5)
        if (win.isNotEmpty()) append("His best videos by views:\n").append(win.joinToString("\n") { "- ${clean(it.title)} (${it.views} views)" }).append('\n')
        if (trends.isNotEmpty()) append("Trending today:\n").append(trends.take(8).joinToString("\n") { "- ${it.title} [${it.source}]" }).append('\n')
        append("Give exactly 5 Instagram reel ideas for TODAY. Each: a 1-line hook he says in the first 2 seconds (Hinglish, Roman script, max 12 words), and a 1-line angle (Hinglish). ")
        append("Never invent numbers. Reply with JSON only: {\"ideas\":[{\"hook\":\"…\",\"angle\":\"…\",\"topic\":\"short English topic\",\"based_on\":\"best video|trend|evergreen\"}]}")
    }
    fun parseAi(json: String): List<ReelIdea> = try {
        val j = JSONObject(json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val a = j.optJSONArray("ideas") ?: JSONArray()
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            val h = o.optString("hook").trim(); val an = o.optString("angle").trim()
            if (h.length < 6 || an.length < 6) null else ReelIdea(h.take(120), an.take(160), o.optString("topic").trim().ifBlank { h }.take(60), o.optString("based_on").trim().ifBlank { "AI" }.take(30))
        }.take(5)
    } catch (_: Exception) { emptyList() }

    /** AI ideas when they parse to 5, topped up from the local ones. */
    fun merge(ai: List<ReelIdea>, local: List<ReelIdea>, n: Int = 5): List<ReelIdea> {
        val out = ArrayList(ai.take(n))
        for (l in local) if (out.size < n && out.none { StudioIdeas.similar(it.topic, l.topic) }) out.add(l)
        return out
    }
    fun toStudio(r: ReelIdea): StudioIdeas.Idea = StudioIdeas.Idea(r.topic, r.angle, r.basedOn, StudioIdeas.Format.REEL, StudioChannels.INSTA, r.hook)
    fun spoken(list: List<ReelIdea>): String = if (list.isEmpty()) "Ideas nahi bane." else "Aaj ke ${list.size} reel ideas. Pehla: " + list.first().hook + ". Baaki screen pe."
}

// ===================================================================== carousel
object CarouselPlan {
    const val MIN = 5; const val MAX = 10
    private fun tidy(s: String) = s.replace(GuardText.EMOJI, "").replace(Regex("\\s+[\\u00B7\\u2022]\\s+"), "\n").replace(Regex("[ \\t]+"), " ").trim()

    /** Cover first, CTA last, 5-10 slides, numbered, design-floor text (no emoji, no "·" lists). */
    fun normalize(slides: List<StudioPacks.Slide>, topic: String, handle: String): List<StudioPacks.Slide> {
        val mid = slides.filter { it.kind != StudioPacks.SlideKind.COVER && it.kind != StudioPacks.SlideKind.CTA }.map { it.copy(title = tidy(it.title), body = tidy(it.body)) }.toMutableList()
        val cover = slides.firstOrNull { it.kind == StudioPacks.SlideKind.COVER }?.let { it.copy(title = tidy(it.title), body = tidy(it.body).ifBlank { "Swipe to learn it on your phone" }) }
            ?: StudioPacks.Slide(1, topic, "Swipe to learn it on your phone", StudioPacks.SlideKind.COVER)
        val cta = slides.lastOrNull { it.kind == StudioPacks.SlideKind.CTA }?.let { it.copy(title = tidy(it.title), body = tidy(it.body)) }
            ?: StudioPacks.Slide(0, "Save this for later", "Follow $handle for daily coding-on-phone tips", StudioPacks.SlideKind.CTA)
        val pads = listOf("Try it today" to "Open your phone and do one small example of $topic now.", "Pro tip" to "Build one tiny project with $topic this week.", "Remember" to "Small daily practice beats one long weekend.")
        var p = 0
        while (mid.size + 2 < MIN && p < pads.size) { mid.add(StudioPacks.Slide(0, pads[p].first, pads[p].second, StudioPacks.SlideKind.POINT)); p++ }
        while (mid.size + 2 > MAX) mid.removeAt(mid.size - (if (mid.last().kind == StudioPacks.SlideKind.SUMMARY) 2 else 1))
        return (listOf(cover) + mid + cta).mapIndexed { i, s -> s.copy(n = i + 1) }
    }

    /** "python loops pe carousel bana" / "carousel bana do css grid pe" / "insta carousel: git basics" → topic. */
    fun topic(text: String): String {
        val t = text.trim().replace(Regex("^(?i)(?:(?:hey|ok|oye)\\s+)?(?:friday|fryday|jarvis|edith)[\\s,:!.-]+"), "")
        t.substringAfter(':', "").trim().takeIf { it.isNotBlank() }?.let { return it }
        Regex("(?i)^(?:ek\\s+)?(.+?)\\s+(?:pe|par|per|ke upar|ke baare mein|ke bare me|on|about)\\s+(?:ek\\s+)?(?:insta(?:gram)?\\s+)?carousel").find(t)?.let { return it.groupValues[1].trim() }
        Regex("(?i)carousel\\s+(?:bana(?:o|do|de| do)?|banao|create|chahiye)?\\s*(?:on|for|about|pe|par)\\s+(.+)$").find(t)?.let { return it.groupValues[1].trim().removeSuffix(" pe").trim() }
        Regex("(?i)carousel\\s+(?:on|for|about)\\s+(.+)$").find(t)?.let { return it.groupValues[1].trim() }
        Regex("(?i)carousel\\s+(?:bana(?:o|do|de)?|banao|create)(?:\\s+(?:do|de|dena))?\\s+(.+?)\\s+(?:pe|par|per|ke upar|ke baare mein)\\s*$").find(t)?.let { return it.groupValues[1].trim() }
        return ""
    }
}

// ===================================================================== topic → faceless video (feeds the existing Cartoon Short editor)
object FacelessPlan {
    data class Script(val title: String, val lines: List<String>, val keywords: List<String>) {
        val text: String get() = lines.joinToString(" ")
        val words: Int get() = GuardText.words(text)
        /** Rough spoken length at Hinglish reel pace (~2.6 words/s). */
        val seconds: Int get() = (words / 2.6).toInt().coerceAtLeast(8)
    }

    /** True when he wants a NEW video from a topic (not an edit of his own recording). */
    fun isTopicVideo(heard: String, topic: String): Boolean {
        val t = heard.lowercase(Locale.ROOT)
        if (topic.isBlank()) return false
        if (Regex("\\b(?:meri|mera|my|apni|latest|last|aakhri|recording|record ki|gallery)\\b.*\\b(?:video|recording|clip)\\b|\\b(?:recording|clip) (?:se|ko)\\b").containsMatchIn(t)) return false
        return Regex("\\bfaceless\\b").containsMatchIn(t) && Regex("\\b(?:video|reel|short)\\b").containsMatchIn(t)
    }

    fun prompt(topic: String, research: String): String = buildString {
        append("Write a 30-45 second FACELESS Instagram reel / YouTube Short voiceover for Nishant's channel Phone 2 Code (coding on phone, Hinglish).\n")
        append("Topic: ").append(topic).append('\n')
        if (research.isNotBlank()) append("Facts you may use (do not invent others):\n").append(research.take(1500)).append('\n')
        append("Rules: Roman-script Hinglish, simple words, 6-9 short lines (max 14 words each); line 1 is a hook, last line asks to follow/save. ")
        append("No numbers or claims that are not in the facts. Also give 3 English stock-footage search keywords (visual nouns).\n")
        append("Reply JSON only: {\"title\":\"English title\",\"lines\":[\"…\"],\"keywords\":[\"…\",\"…\",\"…\"]}")
    }

    fun parse(json: String): Script? = try {
        val j = JSONObject(json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val a = j.optJSONArray("lines") ?: JSONArray(); val k = j.optJSONArray("keywords") ?: JSONArray()
        val lines = (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotBlank() }.map { it.replace(GuardText.EMOJI, "").take(140) }
        val kw = (0 until k.length()).map { k.optString(it).trim() }.filter { it.isNotBlank() && it.length <= 40 }.take(4)
        if (lines.size < 4) null else Script(j.optString("title").trim().ifBlank { lines.first() }.take(80), lines.take(10), kw)
    } catch (_: Exception) { null }

    /** No AI key / AI failed: an honest template script from the research summary (no invented facts). */
    fun offline(topic: String, research: String): Script {
        val facts = research.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.length in 20..160 }.take(3)
        val lines = ArrayList<String>()
        lines.add("$topic — 30 second mein samjho, bina laptop!")
        if (facts.isEmpty()) lines.addAll(listOf("Pehle basic samjho: $topic kya hai aur kahan kaam aata hai.", "Phone pe ek chhota example try karo.", "Galti mat karo: seedha bada project mat uthao."))
        else facts.forEach { lines.add(it) }
        lines.add("Isko aaj hi phone pe try karo.")
        lines.add("Aise hi tips ke liye follow karo, aur save kar lo!")
        val kw = StudioIdeas.keys(topic).filter { it.length > 2 }.take(2).ifEmpty { listOf("coding") } + listOf("smartphone coding")
        return Script(topic.take(80), lines, kw.distinct().take(3))
    }

    /** Wikipedia REST summary (keyless) → plain extract. */
    fun wikiSearchUrl(topic: String) = "https://en.wikipedia.org/w/api.php?action=opensearch&format=json&limit=1&search=" + java.net.URLEncoder.encode(topic, "UTF-8")
    fun wikiSummaryUrl(title: String) = "https://en.wikipedia.org/api/rest_v1/page/summary/" + java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "_")
    fun wikiTitle(opensearch: String): String? = try { JSONArray(opensearch).optJSONArray(1)?.optString(0)?.takeIf { it.isNotBlank() } } catch (_: Exception) { null }
    fun wikiExtract(json: String): String = try { JSONObject(json).optString("extract").trim().take(1500) } catch (_: Exception) { "" }
}
