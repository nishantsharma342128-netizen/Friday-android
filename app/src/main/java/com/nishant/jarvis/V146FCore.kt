package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * v1.46 FRIDAY + browser/PDF/links — the pure parts (no Android): phrase parsing, today's-video picking,
 * shop result parsers (Amazon/Flipkart/Croma from saved real pages; Myntra/Meesho from their documented embedded JSON),
 * cross-site compare, price-drop watch decisions, PDF flashcards/quiz, comment replies, content plan, Instagram embed caption.
 */
object V146FText {
    fun norm(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[?!।,\"'“”‘’]+"), " ").replace(Regex("\\s+"), " ").trim()

    private val NUM_WORD = mapOf("ek" to 1, "do" to 2, "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "che" to 6, "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10, "bees" to 20, "pandrah" to 15)

    /** "10 flashcards", "paanch sawal" → the count, else [def] (clamped 1..[max]). */
    fun count(t: String, def: Int, max: Int = 30): Int {
        val n = norm(t)
        val d = Regex("\\b(\\d{1,2})\\s*(?:flash ?cards?|cards?|sawal|sawaal|questions?|q\\b|videos?|clips?)").find(n)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("\\b(${NUM_WORD.keys.joinToString("|")})\\s+(?:flash ?cards?|cards?|sawal|sawaal|questions?|videos?|clips?)").find(n)?.groupValues?.get(1)?.let { NUM_WORD[it] }
        return (d ?: def).coerceIn(1, max)
    }

    /** Rupee target: "15000 se kam", "15k ke neeche", "₹15,000 under", "15 hazar", "1.5 lakh" → 15000. */
    fun price(t: String): Int? {
        val n = t.lowercase(Locale.ROOT).replace("₹", " ").replace("rs.", " ").replace(Regex("\\brs\\b"), " ")
        Regex("(\\d+(?:\\.\\d+)?)\\s*(k|hazar|hazaar|hajar|thousand|lakh|lac)\\b").find(n)?.let { m ->
            val v = m.groupValues[1].toDouble(); val mul = when (m.groupValues[2]) { "lakh", "lac" -> 100_000; else -> 1000 }
            return (v * mul).toInt()
        }
        return Regex("(\\d{1,3}(?:,\\d{2,3})+|\\d{3,7})").findAll(n).map { it.value.replace(",", "").toInt() }.filter { it >= 50 }.lastOrNull()
    }

    fun url(t: String): String? = Regex("(?i)\\b((?:https?://)?(?:www\\.|m\\.)?(?:instagram\\.com|instagr\\.am|youtu\\.be|youtube\\.com|[a-z0-9-]+\\.[a-z]{2,6})/[^\\s]+)").find(t)?.value
        ?.let { if (it.startsWith("http")) it else "https://$it" }

    private val CMD = Regex("\\b(?:jarvis|friday|edith|bhai|boss|please|plz|mujhe|mere|mera|meri|liye|ke|ka|ki|ko|ek|do|de|dena|dijiye|bana|banao|banado|bana do|kar|karo|kardo|kar do|par|pe|per|topic|wala|wali|wale|reel|short|shorts|creator|cartoon|faceless|video|style|mein|me|se|is|iss|ye|yeh|aaj|abhi|jaldi|on|about)\\b")

    /** "cricket pe creator reel bana" → "cricket"; "creator reel bana topic: diwali offer" → "diwali offer". */
    fun topic(t: String): String {
        val n = norm(t)
        val cands = listOfNotNull(
            Regex("\\btopic\\s*:?\\s*(.+)$").find(n)?.groupValues?.get(1),
            Regex("^(.+?)\\s+(?:pe|par|per|ke baare mein|ke bare me|ke upar|on)\\s+(?:ek\\s+)?(?:creator|cartoon|faceless|reel|short|video)").find(n)?.groupValues?.get(1),
            Regex("(?:reel|short|video)\\s+(?:bana|banao|banado)?\\s*(?:on|about|ke baare mein|ke bare me|pe|par)\\s+(.+)$").find(n)?.groupValues?.get(1), n)
        return cands.map { clean(it) }.firstOrNull { it.isNotBlank() } ?: ""
    }
    private fun clean(s: String) = s.replace(CMD, " ").replace(Regex("\\s+"), " ").trim().take(80)

    private val SHOP_CMD = Regex("\\b(?:price|prices|daam|dam|keemat|kimat|rate|compare|comparison|karo|kar|do|batao|bata|batana|bata dena|dena|notify|alert|watch|track|sab|sabhi|saari|sari|sites?|har|pe|par|per|mein|me|ka|ki|ke|kahan|kaha|sabse|sasta|sasti|saste|ho|hai|to|jab|agar|se|kam|neeche|niche|ke andar|andar|under|below|less|than|gire|girey|girega|ho jaye|ho jae|online|check|dhundo|dhoondo|jarvis|friday|mujhe|is|iss|ye|yeh|wala|wali|rupaye|rupay|rs|k|hazar|hazaar|lakh|amazon|flipkart|croma|myntra|meesho|aur|and|aaye|aaya|aa|jaye|jaaye|jae|jaega|jayega|karna|karo|kardo|kar dena|milega|milegi|mile|milta|hain|lage|lagao|laga|de|dena|please|plz)\\b")
    /** Product words left after the command words, price and site names are removed. "" when he said "is phone" (→ last result). */
    fun product(t: String): String {
        val n = norm(t).replace(Regex("₹?\\d+(?:\\.\\d+)?\\s*(?:k|hazar|hazaar|hajar|lakh|lac)\\b|₹?\\d{1,3}(?:,\\d{2,3})+|₹?\\d{4,}"), " ")
        val left = n.replace(SHOP_CMD, " ").replace(Regex("\\s+"), " ").trim()
        return if (left.split(' ').all { it in setOf("phone", "mobile", "product", "cheez", "item", "isko", "iska", "") } && Regex("\\b(?:is|iss|ye|yeh|isko|iska)\\b").containsMatchIn(norm(t))) "" else left
    }
    /** "is comment ka reply likho bhai bakwas video" → "bhai bakwas video". */
    fun commentOf(heard: String): String = heard.replace(Regex("(?i)^.*?\\b(?:reply|jawab|javab|uttar)\\b\\s*(?:likho|likh do|likh|do|dena|de|batao|bata|karo)?\\s*:?\\s*"), "").trim().trim('"', '“', '”').ifBlank { heard.trim() }
    fun sitesIn(t: String): List<String> = V146FShop.SITES.filter { Regex("\\b${it}\\b").containsMatchIn(norm(t)) }
}

/** Today's gallery videos → the clips for a reel. */
object V146FMedia {
    data class Vid(val id: Long, val uri: String, val name: String, val takenMs: Long, val durMs: Long)

    /** [start, end) of "aaj" (default) / "kal" in [tz]. */
    fun dayRange(t: String, now: Long, tz: TimeZone = TimeZone.getDefault()): Pair<Long, Long> {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val back = if (isYesterday(t)) 1 else 0
        c.add(Calendar.DAY_OF_YEAR, -back); val s = c.timeInMillis; c.add(Calendar.DAY_OF_YEAR, 1)
        return s to c.timeInMillis
    }
    fun isYesterday(t: String): Boolean { val n = V146FText.norm(t); return Regex("\\b(?:kal|kal ki|yesterday|kal wali)\\b").containsMatchIn(n) && !Regex("\\baaj\\b").containsMatchIn(n) }

    /** Usable clips (1.5 s … 10 min) inside the day, oldest→newest (story order), at most [max] (the newest ones). */
    fun pick(all: List<Vid>, range: Pair<Long, Long>, max: Int = MultiEdit.MAX_CLIPS): List<Vid> =
        all.filter { it.takenMs >= range.first && it.takenMs < range.second && it.durMs in 1_500L..600_000L }
            .sortedBy { it.takenMs }.takeLast(max)

    fun spokenCount(n: Int, t: String) = (if (isYesterday(t)) "kal ki " else "aaj ki ") + "$n video" + (if (n == 1) "" else "s")
}

/** Shopping: search URLs, page parsers, compare, price watch. */
object V146FShop {
    val SITES = listOf("amazon", "flipkart", "croma", "myntra", "meesho")
    val LABEL = mapOf("amazon" to "Amazon", "flipkart" to "Flipkart", "croma" to "Croma", "myntra" to "Myntra", "meesho" to "Meesho")
    /** Fashion sites only make sense for fashion words; electronics for the rest (keeps 5 fetches down to 3 on most asks). */
    private val FASHION = Regex("\\b(?:kurti|kurta|saree|sari|shirt|tshirt|t-shirt|jeans|shoes?|sneakers?|joote|chappal|sandals?|dress|top|lehenga|jacket|hoodie|watch|bag|wallet|sunglasses|trousers?|pant|pants|tops?|frock|dupatta|bedsheet)\\b")
    fun defaultSites(q: String): List<String> = if (FASHION.containsMatchIn(q.lowercase(Locale.ROOT))) listOf("amazon", "flipkart", "myntra", "meesho") else listOf("amazon", "flipkart", "croma")

    data class Offer(val site: String, val title: String, val price: Int, val url: String)

    private fun e(s: String) = URLEncoder.encode(s, "UTF-8")
    fun searchUrl(site: String, q: String): String = when (site) {
        "amazon" -> "https://www.amazon.in/s?k=${e(q)}"
        "flipkart" -> "https://www.flipkart.com/search?q=${e(q)}"
        "croma" -> "https://api.croma.com/searchservices/v1/search?currentPage=0&query=${e(q)}%3Arelevance&fields=FULL&channel=WEB&channelCode=400049&spellOpt=DEFAULT"
        "myntra" -> "https://www.myntra.com/${e(q.trim().replace(' ', '-'))}?rawQuery=${e(q)}"
        "meesho" -> "https://www.meesho.com/search?q=${e(q)}"
        else -> "https://www.google.com/search?q=${e(q)}"
    }
    /** What he taps (the human page, not the API). */
    fun pageUrl(site: String, q: String): String = if (site == "croma") "https://www.croma.com/searchB?q=${e(q)}%3Arelevance" else searchUrl(site, q)

    private fun unesc(s: String) = s.replace("\\u002f", "/").replace("\\u0026", "&").replace("\\\"", "\"").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").trim()
    private fun money(s: String): Int? = s.replace(",", "").substringBefore('.').trim().toIntOrNull()

    fun parse(site: String, body: String): List<Offer> = try {
        when (site) {
            "amazon" -> amazon(body); "flipkart" -> flipkart(body); "croma" -> croma(body); "myntra" -> myntra(body); "meesho" -> meesho(body); else -> emptyList()
        }
    } catch (_: Throwable) { emptyList() }

    fun amazon(html: String): List<Offer> = html.split("data-component-type=\"s-search-result\"").drop(1).mapNotNull { c ->
        val title = Regex("<img[^>]*class=\"s-image[^\"]*\"[^>]*alt=\"([^\"]+)\"").find(c)?.groupValues?.get(1)
            ?: Regex("<h2[^>]*>\\s*(?:<a[^>]*>)?\\s*<span[^>]*>([^<]{8,})</span>").find(c)?.groupValues?.get(1) ?: return@mapNotNull null
        val price = Regex("a-price-whole\">([\\d,]+)").find(c)?.groupValues?.get(1)?.let(::money) ?: return@mapNotNull null
        val link = Regex("href=\"(/[^\"]*?/dp/[A-Z0-9]{10})").find(c)?.groupValues?.get(1)?.let { "https://www.amazon.in$it" } ?: ""
        Offer("amazon", unesc(title).removePrefix("Sponsored Ad - "), price, link)
    }

    fun flipkart(html: String): List<Offer> = Regex("\"displayPrice\":(\\d+)").findAll(html).mapNotNull { m ->
        val after = html.substring(m.range.last + 1, minOf(html.length, m.range.last + 7000))
        val title = Regex("\"titles\":\\{[^\\}]*?\"title\":\"([^\"]+)\"").find(after)?.groupValues?.get(1) ?: return@mapNotNull null
        Offer("flipkart", unesc(title), m.groupValues[1].toInt(), "")
    }.toList()

    fun croma(json: String): List<Offer> { val a = JSONObject(json).optJSONArray("products") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> val p = a.getJSONObject(i)
            val price = p.optJSONObject("price")?.optDouble("value")?.takeIf { !it.isNaN() }?.toInt() ?: return@mapNotNull null
            Offer("croma", p.optString("name"), price, p.optString("url").takeIf { it.isNotBlank() }?.let { "https://www.croma.com$it" } ?: "") }
    }

    private fun jsonAfter(html: String, marker: String): JSONObject? {
        val i = html.indexOf(marker); if (i < 0) return null
        val s = html.indexOf('{', i); if (s < 0) return null
        var depth = 0; var inStr = false; var esc = false
        for (k in s until html.length) { val ch = html[k]
            if (inStr) { if (esc) esc = false else if (ch == '\\') esc = true else if (ch == '"') inStr = false; continue }
            when (ch) { '"' -> inStr = true; '{' -> depth++; '}' -> { depth--; if (depth == 0) return JSONObject(html.substring(s, k + 1)) } }
        }
        return null
    }
    fun myntra(html: String): List<Offer> {
        val a = jsonAfter(html, "window.__myx")?.optJSONObject("searchData")?.optJSONObject("results")?.optJSONArray("products") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> val p = a.getJSONObject(i); val pr = p.optInt("price", -1).takeIf { it > 0 } ?: return@mapNotNull null
            Offer("myntra", (p.optString("brand") + " " + p.optString("productName")).trim().let { t -> if (p.optString("productName").startsWith(p.optString("brand"))) p.optString("productName") else t }, pr,
                p.optString("landingPageUrl").takeIf { it.isNotBlank() }?.let { "https://www.myntra.com/$it" } ?: "") }
    }
    fun meesho(html: String): List<Offer> {
        val root = jsonAfter(html, "id=\"__NEXT_DATA__\"") ?: return emptyList()
        val out = ArrayList<Offer>()
        fun walk(o: Any?) { when (o) {
            is JSONObject -> { val pr = o.optInt("min_product_price", o.optInt("min_catalog_price", -1)); val name = o.optString("name")
                if (pr > 0 && name.isNotBlank()) out.add(Offer("meesho", name, pr, o.optString("slug").takeIf { it.isNotBlank() }?.let { "https://www.meesho.com/$it/p/${o.optString("id")}" } ?: ""))
                else o.keys().forEach { walk(o.opt(it)) } }
            is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i)) } }
        walk(root); return out
    }

    private val STOP = setOf("ka", "ki", "ke", "the", "a", "for", "with", "and", "phone", "mobile", "gb", "5g", "4g")
    private fun toks(s: String) = Regex("[a-z0-9]+").findAll(s.lowercase(Locale.ROOT)).map { it.value }.filter { it !in STOP && it.length > 1 }.toSet()
    /** Drops accessories / unrelated results: most of the query's words must be in the title; cases/covers/glass out unless asked. */
    fun relevant(o: Offer, q: String): Boolean {
        val qt = toks(q); if (qt.isEmpty()) return true
        val tt = toks(o.title)
        if (qt.any { q -> q.any { it.isDigit() } && q !in tt }) return false        // "note 13" ≠ "note 17"
        val acc = Regex("(?i)\\b(?:case|cover|tempered|screen guard|protector|charger|cable|skin|back cover|holder|stand)\\b")
        if (acc.containsMatchIn(o.title) && !acc.containsMatchIn(q)) return false
        return qt.count { it in tt } * 2 >= qt.size + (if (qt.size >= 3) 1 else 0)
    }

    /** Cheapest relevant result per site, then all sites sorted cheapest first. */
    fun compare(q: String, bySite: Map<String, List<Offer>>): List<Offer> =
        bySite.mapNotNull { (_, l) -> l.filter { relevant(it, q) && it.price > 0 }.minByOrNull { it.price } }.sortedBy { it.price }

    fun rs(p: Int): String { val s = p.toString(); if (s.length <= 3) return "₹$s"
        val last3 = s.takeLast(3); var rest = s.dropLast(3); val parts = ArrayList<String>(); while (rest.length > 2) { parts.add(0, rest.takeLast(2)); rest = rest.dropLast(2) }; if (rest.isNotEmpty()) parts.add(0, rest)
        return "₹" + parts.joinToString(",") + "," + last3 }

    fun report(q: String, best: List<Offer>, failed: List<String>): Pair<String, String> {
        if (best.isEmpty()) return ("🛒 \"$q\" ka sahi result kisi site se nahi mila" + (if (failed.isNotEmpty()) " (${failed.joinToString { LABEL[it] ?: it }} ne page nahi diya)" else "") + ". Browser agent se dekh lo: \"flipkart pe $q dhundo\".") to
            "$q ka price kisi site se nahi mila, browser agent se dekh lo."
        val lines = best.mapIndexed { i, o -> "${i + 1}. ${LABEL[o.site]} — ${rs(o.price)} · ${o.title.take(60)}" }
        val text = "🛒 \"$q\" — sabse sasta pehle:\n" + lines.joinToString("\n") + (if (failed.isNotEmpty()) "\n(${failed.joinToString { LABEL[it] ?: it }} se result nahi mila)" else "") +
            "\nSach: price live page se hai, offer/coupon/delivery alag ho sakta hai."
        val first = best.first()
        val spoken = "Sabse sasta ${LABEL[first.site]} pe ${first.price} rupaye." + (best.getOrNull(1)?.let { " Phir ${LABEL[it.site]} ${it.price}." } ?: "") + (best.getOrNull(2)?.let { " ${LABEL[it.site]} ${it.price}." } ?: "")
        return text to spoken
    }
}

/** Price-drop watch: what is stored, and the decision after each check. */
object V146FWatch {
    data class Watch(val id: String, val query: String, val sites: List<String>, val target: Int, val created: Long,
                     val lastPrice: Int = 0, val lastSite: String = "", val lastCheck: Long = 0L, val hitAt: Long = 0L, val url: String = "") {
        fun json(): JSONObject = JSONObject().put("id", id).put("q", query).put("sites", JSONArray(sites)).put("target", target).put("created", created)
            .put("lastPrice", lastPrice).put("lastSite", lastSite).put("lastCheck", lastCheck).put("hitAt", hitAt).put("url", url)
        companion object { fun of(o: JSONObject) = Watch(o.getString("id"), o.getString("q"), o.optJSONArray("sites")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            o.getInt("target"), o.optLong("created"), o.optInt("lastPrice"), o.optString("lastSite"), o.optLong("lastCheck"), o.optLong("hitAt"), o.optString("url")) }
    }
    fun toJson(l: List<Watch>): String = JSONArray().apply { l.forEach { put(it.json()) } }.toString()
    fun fromJson(s: String?): List<Watch> = try { JSONArray(s ?: "[]").let { a -> (0 until a.length()).map { Watch.of(a.getJSONObject(it)) } } } catch (_: Throwable) { emptyList() }

    const val EVERY_MS = 3 * 3_600_000L
    const val MAX_AGE_MS = 30L * 86_400_000L
    const val MAX_WATCHES = 10

    sealed class Outcome { data class Hit(val offer: V146FShop.Offer) : Outcome(); data class Above(val best: V146FShop.Offer?) : Outcome(); object Expired : Outcome() }

    /** After one check: below/at target → Hit (once per 24 h), else Above; older than 30 days → Expired. */
    fun decide(w: Watch, best: List<V146FShop.Offer>, now: Long): Pair<Outcome, Watch> {
        if (now - w.created > MAX_AGE_MS) return Outcome.Expired to w
        val b = best.minByOrNull { it.price }
        val upd = w.copy(lastPrice = b?.price ?: w.lastPrice, lastSite = b?.site ?: w.lastSite, lastCheck = now)
        if (b != null && b.price <= w.target && now - w.hitAt > 24 * 3_600_000L) return Outcome.Hit(b) to upd.copy(hitAt = now, url = b.url)
        return Outcome.Above(b) to upd
    }
    fun hitText(w: Watch, o: V146FShop.Offer) = "📉 Price gira! ${w.query}: ${V146FShop.LABEL[o.site]} pe ${V146FShop.rs(o.price)} (tumhara target ${V146FShop.rs(w.target)})"
    fun hitSpoken(w: Watch, o: V146FShop.Offer) = "Boss, ${w.query} ka price ${o.price} rupaye ho gaya ${V146FShop.LABEL[o.site]} pe. Tumhare ${w.target} ke target se neeche."
    fun list(l: List<Watch>): String = if (l.isEmpty()) "📉 Koi price watch nahi laga. Bolo: \"redmi note 13 ka price 15000 se kam ho to batana\""
        else "📉 Price watch (har 3 ghante check):\n" + l.mapIndexed { i, w -> "${i + 1}. ${w.query} — target ${V146FShop.rs(w.target)}" + (if (w.lastPrice > 0) " · abhi ${V146FShop.rs(w.lastPrice)} (${V146FShop.LABEL[w.lastSite] ?: w.lastSite})" else " · abhi check nahi hua") }.joinToString("\n")
}

/** PDF notes → flashcards and a voice quiz. Offline: sentence rules; with a key the AI writes better ones (same shape). */
object V146FCards {
    data class Card(val q: String, val a: String)

    fun sentences(text: String): List<String> = text.replace(Regex("\\s+"), " ")
        .split(Regex("(?<=[.!?।])\\s+(?=[A-Z0-9\\u0900-\\u097F\"(])")).map { it.trim() }.filter { it.length in 25..320 && it.count { c -> c.isLetter() } > it.length / 2 }

    private val DEF = Regex("^(?:The |An |A )?([A-Z][\\w\\- ()/]{1,60}?)\\s+(is|are|was|were|means|refers to|is called|is known as|is defined as)\\s+(.{8,260}?)[.!]?$")
    private val COLON = Regex("^([A-Z][\\w\\- ()/]{1,50}):\\s+(.{8,260}?)[.!]?$")
    private val HI_DEF = Regex("^(.{2,50}?)\\s+(?:ek|ko)\\s+(.{6,200}?)\\s+(?:hai|hain|kehte hain|kaha jata hai)[.!।]?$")
    private val STOPW = setOf("there", "which", "these", "those", "their", "about", "would", "could", "should", "after", "before", "because", "where", "while", "other", "every", "through")

    fun flashcards(text: String, n: Int): List<Card> {
        val ss = sentences(text); val out = LinkedHashMap<String, Card>()
        for (s in ss) {
            DEF.find(s)?.let { m -> val term = m.groupValues[1].trim(); val verb = m.groupValues[2]
                if (term.split(' ').size <= 6) out.putIfAbsent(term.lowercase(Locale.ROOT), Card(if (verb.startsWith("is called") || verb.startsWith("is known")) "${m.groupValues[3].trim()} — ise kya kehte hain?" else "$term kya hai?", if (verb.startsWith("is called") || verb.startsWith("is known")) term else m.groupValues[3].trim())) }
                ?: COLON.find(s)?.let { m -> out.putIfAbsent(m.groupValues[1].lowercase(Locale.ROOT), Card("${m.groupValues[1].trim()} kya hai?", m.groupValues[2].trim())) }
                ?: HI_DEF.find(s)?.let { m -> out.putIfAbsent(m.groupValues[1].lowercase(Locale.ROOT), Card("${m.groupValues[1].trim()} kya hai?", m.groupValues[2].trim())) }
            if (out.size >= n) break
        }
        if (out.size < n) for (s in ss) {           // cloze: blank the strongest word (number / capitalised / longest)
            if (out.size >= n) break
            if (out.values.any { it.a.contains(s) || s.contains(it.a) }) continue
            val words = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}\\-]*").findAll(s).map { it.value }.toList()
            val key = words.drop(1).firstOrNull { Regex("^\\d{2,4}$").matches(it) }
                ?: words.drop(1).filter { it[0].isUpperCase() && it.length > 3 && it.lowercase(Locale.ROOT) !in STOPW }.maxByOrNull { it.length }
                ?: words.filter { it.length >= 7 && it.lowercase(Locale.ROOT) !in STOPW }.maxByOrNull { it.length } ?: continue
            val q = s.replaceFirst(Regex("\\b${Regex.escape(key)}\\b"), "_____")
            if (q != s) out.putIfAbsent("cloze:$key:${s.take(20)}", Card("Khaali jagah bharo: $q", key))
        }
        return out.values.take(n)
    }

    fun aiPrompt(n: Int) = "Make exactly $n flashcards from the study notes below for an Indian student. Questions in simple Hinglish (Roman script) or the notes' language, answers short (max 20 words), only facts that are in the notes. Reply ONLY as JSON: [{\"q\":\"...\",\"a\":\"...\"}]"
    fun parseAi(raw: String): List<Card> {
        val s = raw.substringAfter("```json", raw).substringAfter("```", raw.substringAfter("```json", raw)).let { val i = raw.indexOf('['); val j = raw.lastIndexOf(']'); if (i >= 0 && j > i) raw.substring(i, j + 1) else it }
        val fromJson = try { JSONArray(s).let { a -> (0 until a.length()).mapNotNull { val o = a.optJSONObject(it) ?: return@mapNotNull null; val q = o.optString("q").ifBlank { o.optString("question") }; val an = o.optString("a").ifBlank { o.optString("answer") }; if (q.isBlank() || an.isBlank()) null else Card(q.trim(), an.trim()) } } } catch (_: Throwable) { emptyList() }
        if (fromJson.isNotEmpty()) return fromJson
        return Regex("(?im)^\\s*(?:\\d+[.)]\\s*)?Q\\s*[:.-]\\s*(.+?)\\s*$\\s*^\\s*A\\s*[:.-]\\s*(.+?)\\s*$").findAll(raw).map { Card(it.groupValues[1], it.groupValues[2]) }.toList()
    }
    fun render(cards: List<Card>): String = cards.mapIndexed { i, c -> "${i + 1}. ❓ ${c.q}\n   ✅ ${c.a}" }.joinToString("\n")

    // ---------------------------------------------------------------- quiz (question by question by voice)
    private val NOISE = setOf("hai", "hain", "tha", "the", "a", "an", "of", "is", "are", "and", "ka", "ki", "ke", "ko", "mera", "jawab", "answer", "shayad", "maybe", "i", "think")
    private fun keys(s: String) = Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase(Locale.ROOT)).map { it.value }.filter { it !in NOISE && it.length > 1 }.toList()
    /** Right when the numbers match, or the answer carries most of the expected key words (≥ half, ≥ 1). */
    fun check(said: String, expected: String): Boolean {
        val en = Regex("\\d+(?:\\.\\d+)?").findAll(expected).map { it.value }.toList(); val sn = Regex("\\d+(?:\\.\\d+)?").findAll(said).map { it.value }.toSet()
        if (en.isNotEmpty() && en.all { it in sn }) return true
        val ek = keys(expected).distinct(); if (ek.isEmpty()) return false
        val sk = keys(said).toSet()
        val hit = ek.count { e -> sk.any { s -> s == e || (e.length >= 5 && s.length >= 4 && (e.startsWith(s) || s.startsWith(e))) } }
        return hit >= 1 && hit * 2 >= minOf(ek.size, 4)
    }
    class Quiz(val cards: List<Card>, var idx: Int = 0, var score: Int = 0, var at: Long = 0L) {
        val done get() = idx >= cards.size
        fun question(): String = "Sawal ${idx + 1}/${cards.size}: ${cards[idx].q}"
        /** Grades the answer, moves on; returns (line to show, line to speak). */
        fun answer(said: String): Pair<String, String> {
            val c = cards[idx]; val skip = Regex("\\b(?:pata nahi|nahi pata|skip|agla|next|pass|chhodo)\\b").containsMatchIn(said.lowercase(Locale.ROOT))
            val ok = !skip && check(said, c.a); if (ok) score++; idx++
            val head = if (ok) "✅ Sahi!" else "❌ Sahi jawab: ${c.a}"
            val tail = if (done) "\n🏁 Quiz khatam: $score/${cards.size}" else "\n" + question()
            return (head + tail) to ((if (ok) "Sahi! " else "Galat. Sahi jawab: ${c.a}. ") + (if (done) "Quiz khatam. $score mein se ${cards.size}." else question()))
        }
    }
}

/** Comment replies with no key (templates by the comment's mood); the AI writes better ones when a key exists. */
object V146FComment {
    enum class Mood { PRAISE, QUESTION, HATE, REQUEST, OTHER }
    fun mood(c: String): Mood { val t = V146FText.norm(c); return when {
        Regex("\\b(?:bakwas|bekar|faltu|ghatiya|worst|bad|boring|cringe|fake|chor|clickbait|hate|bura|bekaar|unsubscribe|dislike)\\b").containsMatchIn(t) -> Mood.HATE
        Regex("\\b(?:kaise|kaisa|kya|kab|kahan|kaun|kyu|kyun|how|what|when|where|which|why)\\b|\\?").containsMatchIn(c.lowercase(Locale.ROOT)) -> Mood.QUESTION
        Regex("\\b(?:banao|bana do|next video|please make|part 2|aur video|request|upload karo|daalo)\\b").containsMatchIn(t) -> Mood.REQUEST
        Regex("\\b(?:nice|great|awesome|amazing|best|mast|badhiya|zabardast|op|fire|love|accha|achha|sahi|bawal|kamaal|superb|wow|🔥|❤)").containsMatchIn(t) -> Mood.PRAISE
        else -> Mood.OTHER } }
    fun offline(c: String): List<String> = when (mood(c)) {
        Mood.PRAISE -> listOf("Bahut shukriya bhai! ❤️ Aise hi support karte raho 🙏", "Thank you yaar 🔥 Agli video aur mast aayegi!", "Dil se thanks! 🙌 Batao next kis topic pe chahiye?")
        Mood.QUESTION -> listOf("Accha sawal hai! 👍 Iska detail jawab next video mein deta hoon.", "Bhai short mein: pinned comment / description check karo, wahan likha hai 🙌", "Thanks for asking! DM karo ya next live mein poochna, pakka bataunga 👍")
        Mood.HATE -> listOf("Feedback ke liye shukriya 🙏 Kya behtar kar sakta hoon, bata do!", "Sabko pasand aaye zaroori nahi bhai 🙂 Next wali try karna!", "Point noted 👍 Improve karunga, support karte raho.")
        Mood.REQUEST -> listOf("Noted bhai! ✅ Ispe video jald aayegi.", "Great idea 💡 List mein daal diya, jald banata hoon!", "Sure! 🙌 Aur kya topic chahiye comment karo.")
        Mood.OTHER -> listOf("Thanks for watching bhai! 🙌", "Shukriya comment ke liye ❤️", "Support ke liye thanks! 🔥")
    }
    fun aiSystem() = "You are Friday, writing replies to YouTube/Instagram comments for an Indian creator (Nishant). Write 3 short replies (max 20 words each) in friendly Hinglish (Roman script) with 1 emoji each. Polite even to hate. Reply ONLY with the 3 replies, one per line, no numbering."
    fun parseAi(raw: String): List<String> = raw.lines().map { it.trim().replace(Regex("^(?:\\d+[.)]|[-*•])\\s*"), "").trim('"', ' ') }.filter { it.length in 3..200 }.take(3)
}

/** Weekly content plan → day-wise reminders. */
object V146FPlan {
    data class Day(val at: Long, val idea: String)
    private val FORMATS = listOf("Reel: 3 tips", "Short: myth vs fact", "Carousel: step-by-step", "Reel: before/after", "Short: ek sawal ka jawab", "Reel: behind the scenes", "Live/Story: Q&A")
    /** 7 (or [days]) daily slots at [hour]:[min] from tomorrow (today if the time is still ahead). */
    fun week(topic: String, now: Long, hour: Int = 18, min: Int = 0, days: Int = 7, tz: TimeZone = TimeZone.getDefault()): List<Day> {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis <= now + 60_000L) c.add(Calendar.DAY_OF_YEAR, 1)
        val t = topic.ifBlank { "apna niche" }
        return (0 until days.coerceIn(1, 14)).map { i -> val at = c.timeInMillis; c.add(Calendar.DAY_OF_YEAR, 1); Day(at, "📅 Post: ${FORMATS[i % FORMATS.size]} — $t") }
    }
    fun hour(t: String): Pair<Int, Int> {
        val n = V146FText.norm(t)
        val m = Regex("\\b(\\d{1,2})(?::(\\d{2}))?\\s*(?:baje|bje|pm|am)\\b").find(n) ?: return 18 to 0
        var h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toIntOrNull() ?: 0
        val am = Regex("\\b(?:subah|morning|am)\\b").containsMatchIn(n)
        if (!am && h in 1..11 && !Regex("\\b(\\d{1,2})(?::\\d{2})?\\s*am\\b").containsMatchIn(n)) h += 12
        return h.coerceIn(0, 23) to mi
    }
}

/** Post-time reminder words. */
object V146FPost {
    fun hourWord(at: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = at }; val h = c.get(Calendar.HOUR_OF_DAY) % 12; val m = c.get(Calendar.MINUTE)
        val hh = if (h == 0) 12 else h
        return if (m == 0) "$hh baje" else if (m == 30) "saadhe $hh baje" else "$hh:${m.toString().padStart(2, '0')} baje"
    }
    fun spoken(at: Long, platforms: List<String>, tz: TimeZone = TimeZone.getDefault()): String {
        val what = if (platforms.size == 1 && platforms[0] == PostPlatform.YT) "short" else "reel"
        return "Boss, ${hourWord(at, tz)} wali $what post karne ka time. Notification pe Share dabao, caption copy hai."
    }
    const val TAP_RULE = "Android pe YouTube/Instagram upload tumhare ek tap se hi hota hai — main share screen video + caption ke saath bhar deta hoon."
}

/** Instagram reel text without login: the public embed page carries the caption; the spoken words (transcript) are not public. */
object V146FInsta {
    fun code(url: String): String? = Regex("instagram\\.com/(?:[A-Za-z0-9_.]+/)?(?:reel|reels|p|tv)/([A-Za-z0-9_-]{5,})").find(url)?.groupValues?.get(1)
    fun embedUrl(code: String) = "https://www.instagram.com/reel/$code/embed/captioned/"
    data class Embed(val user: String, val caption: String)
    fun parseEmbed(html: String): Embed? {
        val block = Regex("(?is)<div class=\"Caption\"[^>]*>(.*?)<div class=\"CaptionComments\"").find(html)?.groupValues?.get(1)
            ?: Regex("(?is)<div class=\"Caption\"[^>]*>(.*?)</div>").find(html)?.groupValues?.get(1)
        if (block != null) {
            val user = Regex("(?is)class=\"CaptionUsername\"[^>]*>(.*?)</a>").find(block)?.groupValues?.get(1)?.replace(Regex("<[^>]+>"), "")?.trim().orEmpty()
            val cap = block.replace(Regex("(?is)<a class=\"CaptionUsername\".*?</a>"), "").replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")
                .let { DocText.unxml(it) }.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            if (cap.isNotBlank()) return Embed(user, cap)
        }
        val j = Regex("\"edge_media_to_caption\":\\{\"edges\":\\[\\{\"node\":\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(html)?.groupValues?.get(1)
        if (j != null) return Embed(Regex("\"username\":\"([^\"]+)\"").find(html)?.groupValues?.get(1).orEmpty(), try { JSONObject("{\"t\":\"$j\"}").getString("t") } catch (_: Throwable) { j })
        return null
    }
    fun honest(e: Embed?): String = if (e == null) "📸 Instagram ne bina login ke is reel ka caption bhi nahi diya (private ya login wall). Reel ki awaaz (transcript) Instagram public nahi deta — reel download karke Friday mein daaloge to captions bana dungi."
        else "📸 @${e.user.ifBlank { "creator" }} ka caption:\n${e.caption.take(1200)}\n\nSach: reel mein jo bola gaya (transcript) Instagram bina login nahi deta — ye sirf caption hai."
}

/** Universal link summary: prompts per style and an offline extractive summary when no AI key works. */
object V146FSum {
    fun style(t: String): String { val n = V146FText.norm(t); return when {
        Regex("\\b(?:points|point|key points|bullet|mukhya)\\b").containsMatchIn(n) -> "points"
        Regex("\\b(?:full|poora|pura|detail|detailed|lamba|vistar)\\b").containsMatchIn(n) -> "full"
        else -> "short" } }
    fun system(style: String, kind: String): String = "Summarise this ${kind} for an Indian student in simple Hinglish (Roman script). " + when (style) {
        "points" -> "Give 5-7 key points as '• ' bullets" + (if (kind == "YouTube video") " with [mm:ss] timestamps from the transcript where possible" else "") + ". No intro."
        "full" -> "Give a full summary in 2-3 short paragraphs, then 3 key takeaways."
        else -> "Give a 3-4 sentence summary. No intro." } + " Use only what is in the text; if it is only a caption/description, say that."
    private val STOP = setOf("the", "a", "an", "and", "or", "of", "to", "in", "is", "are", "was", "for", "on", "with", "that", "this", "it", "as", "by", "be", "at", "from",
        "hai", "hain", "ka", "ki", "ke", "ko", "se", "me", "mein", "aur", "to", "ye", "wo", "jo", "bhi", "ek", "par", "pe", "na", "ho", "kar")
    /** The [n] most representative sentences (word-frequency score), in their original order. */
    fun extractive(text: String, n: Int = 3): List<String> {
        val ss = text.replace(Regex("\\s+"), " ").split(Regex("(?<=[.!?।])\\s+")).map { it.trim() }.filter { it.length in 30..400 }
        if (ss.isEmpty()) return text.lines().map { it.trim() }.filter { it.length > 20 }.take(n)
        val freq = HashMap<String, Int>()
        val tok = { s: String -> Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase(Locale.ROOT)).map { it.value }.filter { it !in STOP && it.length > 2 }.toList() }
        ss.forEach { s -> tok(s).forEach { freq[it] = (freq[it] ?: 0) + 1 } }
        val scored = ss.mapIndexed { i, s -> val t = tok(s); Triple(i, s, if (t.isEmpty()) 0.0 else t.sumOf { freq[it] ?: 0 }.toDouble() / Math.sqrt(t.size.toDouble()) + (if (i == 0) 1.5 else 0.0)) }
        return scored.sortedByDescending { it.third }.take(n).sortedBy { it.first }.map { it.second }
    }
}
