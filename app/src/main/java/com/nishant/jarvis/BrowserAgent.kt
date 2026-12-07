package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * v1.30 JARVIS Browser agent — pure core (V130BrowserTest). The page is read by assets/browser/agent.js (DOM → JSON snapshot);
 * this side decides. Two drivers:
 *   • a deterministic plan for "<site> pe <price> ke andar <thing> dhoondh" (works with no key): open the site's search with the price filter,
 *     read product cards, filter + sort, report the top ones with links;
 *   • with his Gemini key, a step loop (snapshot → one JSON action → execute → repeat, max 12) for anything else.
 * Hard rules ([guard]): never types into password/OTP/card fields; CAPTCHA → stop and ask him; buy/pay/send/submit/post/delete → his confirm tap.
 */
object BrowserAgent {
    data class El(val i: String, val tag: String, val text: String, val type: String = "", val name: String = "", val href: String = "", val ph: String = "",
                  val secret: Boolean = false, val risky: Boolean = false, val off: Boolean = false)
    data class Product(val title: String, val price: Double?, val rating: Double?, val link: String, val i: String)
    data class Snap(val url: String, val title: String, val captcha: Boolean, val login: Boolean, val elements: List<El>, val products: List<Product>, val text: String)

    fun parseSnap(json: String): Snap {
        val j = JSONObject(json)
        val els = j.optJSONArray("elements") ?: JSONArray(); val ps = j.optJSONArray("products") ?: JSONArray()
        return Snap(j.optString("url"), j.optString("title"), j.optBoolean("captcha"), j.optBoolean("login"),
            (0 until els.length()).map { els.getJSONObject(it) }.map { e -> El(e.opt("i").toString(), e.optString("tag"), e.optString("text"), e.optString("type"), e.optString("name"), e.optString("href"), e.optString("ph"),
                e.optBoolean("secret"), e.optBoolean("risky"), e.optBoolean("off")) },
            (0 until ps.length()).map { ps.getJSONObject(it) }.map { p -> Product(p.optString("title"), if (p.isNull("price")) null else p.optDouble("price"), if (p.isNull("rating")) null else p.optDouble("rating"), p.optString("link"), p.opt("i").toString()) },
            j.optString("text"))
    }

    // ------------------------------------------------------------------ goal → plan
    data class Site(val id: String, val label: String, val shop: Boolean, val search: (String, Int?, Int?) -> String)
    private fun e(s: String) = URLEncoder.encode(s, "UTF-8")
    val SITES = listOf(
        Site("flipkart", "Flipkart", true) { q, lo, hi -> "https://www.flipkart.com/search?q=${e(q)}" + (if (lo != null || hi != null) "&p%5B%5D=facets.price_range.from%3D${lo ?: "Min"}&p%5B%5D=facets.price_range.to%3D${hi ?: "Max"}" else "") },
        Site("amazon", "Amazon", true) { q, lo, hi -> "https://www.amazon.in/s?k=${e(q)}" + (if (lo != null || hi != null) "&rh=p_36%3A${lo?.let { it * 100 } ?: ""}-${hi?.let { it * 100 } ?: ""}" else "") },
        Site("myntra", "Myntra", true) { q, _, _ -> "https://www.myntra.com/${e(q.replace(' ', '-'))}?rawQuery=${e(q)}" },
        Site("meesho", "Meesho", true) { q, _, _ -> "https://www.meesho.com/search?q=${e(q)}" },
        Site("ajio", "AJIO", true) { q, _, _ -> "https://www.ajio.com/search/?text=${e(q)}" },
        Site("snapdeal", "Snapdeal", true) { q, lo, hi -> "https://www.snapdeal.com/search?keyword=${e(q)}" + (if (hi != null) "&q=Price%3A${lo ?: 0}%2C$hi" else "") },
        Site("croma", "Croma", true) { q, _, _ -> "https://www.croma.com/searchB?q=${e(q)}%3Arelevance" },
        Site("jiomart", "JioMart", true) { q, _, _ -> "https://www.jiomart.com/search/${e(q)}" },
        Site("nykaa", "Nykaa", true) { q, _, _ -> "https://www.nykaa.com/search/result/?q=${e(q)}" },
        Site("youtube", "YouTube", false) { q, _, _ -> "https://m.youtube.com/results?search_query=${e(q)}" },
        Site("wikipedia", "Wikipedia", false) { q, _, _ -> "https://en.m.wikipedia.org/w/index.php?search=${e(q)}" },
        Site("google", "Google", false) { q, _, _ -> "https://www.google.com/search?q=${e(q)}" }
    )
    private val SITE_RE = Regex("\\b(flipkart|amazon|amzn|myntra|meesho|ajio|snapdeal|croma|jiomart|jio mart|nykaa|youtube|yt|wikipedia|wiki|google)\\b")

    data class Goal(val raw: String, val site: Site?, val query: String, val min: Int?, val max: Int?, val cheapest: Boolean, val shopping: Boolean)

    private fun num(s: String): Int? {
        val t = s.lowercase(Locale.ROOT).replace(",", "").trim()
        Regex("^(\\d+(?:\\.\\d+)?)\\s*(k|hazar|hazaar|hajar|thousand)$").find(t)?.let { return (it.groupValues[1].toDouble() * 1000).toInt() }
        return t.filter { it.isDigit() }.toIntOrNull()
    }
    private const val N = "(?:₹|rs\\.?|rupees?|rupaye|rupay)?\\s*(\\d[\\d,]*(?:\\.\\d+)?\\s*(?:(?:k|hazar|hazaar|hajar|thousand)\\b)?)\\s*(?:₹|rs\\.?|rupees?|rupaye|rupay|ka|ke|ki)?"

    fun parseGoal(text: String): Goal {
        val t = " " + text.lowercase(Locale.ROOT).replace(Regex("[?!।]"), " ") + " "
        var min: Int? = null; var max: Int? = null
        Regex("$N\\s*(?:se|to|-|–)\\s*$N\\s*(?:ke beech|ke bich|tak|between)?").find(t)?.let { m ->
            val after = t.substring(m.range.last + 1).trimStart()
            if (Regex("beech|bich|between|tak| to |-|–").containsMatchIn(m.value) || Regex("^(?:beech|bich|between|tak)\\b").containsMatchIn(after)) { min = num(m.groupValues[1]); max = num(m.groupValues[2]) } }
        if (max == null) Regex("$N\\s*(?:ke andar|ke under|ke niche|ke neeche|se kam|se km|tak|or less|budget|max)|(?:under|below|less than|within|upto|up to|max|budget)\\s*$N").find(t)?.let { m -> max = num(m.groupValues[1].ifBlank { m.groupValues[2] }) }
        if (min == null) Regex("$N\\s*(?:se upar|se zyada|se jyada|se adhik|plus|or more)|(?:above|over|more than)\\s*$N").find(t)?.let { m -> min = num(m.groupValues[1].ifBlank { m.groupValues[2] }) }
        val siteWord = SITE_RE.find(t)?.groupValues?.get(1)
        val site = when (siteWord) { null -> null; "amzn" -> SITES[1]; "jio mart" -> SITES.first { it.id == "jiomart" }; "yt" -> SITES.first { it.id == "youtube" }; "wiki" -> SITES.first { it.id == "wikipedia" }; else -> SITES.firstOrNull { it.id == siteWord } }
        val cheapest = Regex("\\b(?:sasta|saste|sasti|cheapest|sabse kam|lowest price|kam daam|kam price)\\b").containsMatchIn(t)
        var q = t.replace(Regex("$N\\s*(?:se|to|-|–)\\s*$N\\s*(?:ke beech|ke bich|tak|between)?"), " ")
            .replace(Regex("$N\\s*(?:ke andar|ke under|ke niche|ke neeche|se kam|se km|tak|or less|se upar|se zyada|se jyada|se adhik|plus|or more)"), " ")
            .replace(Regex("(?:under|below|less than|within|upto|up to|above|over|more than|budget)\\s*$N"), " ")
            .replace(SITE_RE, " ")
            .replace(Regex("\\b(?:jarvis|friday|edith|browser|mein|me|pe|par|per|pr|on|se|ke|ki|ka|ko|liye|dhoondh|dhundh|dhoondho|dhundho|dhoond|dhund|khoj|khojo|search|karo|kar|do|de|dikha|dikhao|batao|bata|kholo|khol|open|find|chahiye|mujhe|mere|mera|ek|koi|achha|accha|acha|best|top|sasta|saste|sasti|cheapest|sabse|kam|price|daam|wala|wali|wale|aur|and|compare|tulna|list|chal|chalo|jaa|ja|jao|website|site|app|in|for|the|a|please|plz|bhai|beech|bich|between)\\b"), " ")
            .replace(Regex("[^\\p{L}\\p{N} +&-]"), " ").replace(Regex("\\s+"), " ").trim()
        val shopping = site?.shop == true || max != null || min != null || cheapest || Regex("\\b(?:kharid|khareed|buy|price|daam|order|shopping)\\b").containsMatchIn(t)
        return Goal(text, site ?: if (shopping) SITES[0] else null, q, min, max, cheapest, shopping)
    }

    /** "Flipkart pe 500 ke andar earphones dhoondh" → a site search the deterministic plan can do. */
    fun isSearchTask(g: Goal): Boolean = g.site != null && g.query.isNotBlank() && g.query.split(' ').size <= 8
    fun startUrl(g: Goal): String? = g.site?.takeIf { g.query.isNotBlank() }?.search?.invoke(g.query, g.min, g.max)

    fun filter(ps: List<Product>, g: Goal): List<Product> {
        val words = g.query.split(' ').filter { it.length > 2 }
        val priced = ps.filter { p -> p.price != null && (g.max == null || p.price <= g.max) && (g.min == null || p.price >= g.min) }
            .distinctBy { it.title.lowercase(Locale.ROOT).take(40) }
        // the site's own search already chose relevance; the words only drop noise when enough titles carry them ("earphones" → "Bluetooth Headset" still counts)
        val named = priced.filter { p -> words.any { w -> p.title.lowercase(Locale.ROOT).contains(w.trimEnd('s')) } }
        val inRange = if (words.isEmpty() || inRangeLoose(words) || named.size < 3) priced else named
        return if (g.cheapest) inRange.sortedBy { it.price } else inRange.sortedWith(compareByDescending<Product> { it.rating ?: 0.0 }.thenBy { it.price })
    }
    private fun inRangeLoose(words: List<String>) = words.size > 3

    fun report(g: Goal, ps: List<Product>, siteLabel: String): String {
        val range = when { g.min != null && g.max != null -> "₹${g.min}–₹${g.max}"; g.max != null -> "₹${g.max} ke andar"; g.min != null -> "₹${g.min} se upar"; else -> "" }
        if (ps.isEmpty()) return "🔎 $siteLabel pe \"${g.query}\" $range ke products page pe nahi padh paya (shayad login/app-only page ya alag design). Page khula hai — scroll karke dekho, ya bolo \"Amazon pe dhoondh\"."
        return "🛒 $siteLabel pe \"${g.query}\" $range — ${ps.size} mile, top ${minOf(5, ps.size)}:\n" +
            ps.take(5).mapIndexed { k, p -> "${k + 1}. ${p.title.take(70)} — ₹${"%,d".format(p.price?.toInt() ?: 0)}" + (p.rating?.let { " · ⭐$it" } ?: "") }.joinToString("\n") +
            "\nKisi pe tap karo to khol dunga. Kharidna tum khud confirm karoge."
    }

    // ------------------------------------------------------------------ LLM step loop
    data class Action(val kind: String, val i: String = "", val text: String = "", val url: String = "", val say: String = "", val submit: Boolean = false)
    val KINDS = setOf("click", "type", "scroll", "open", "back", "read", "done", "ask_user")

    fun system(): String = """You control a web browser for the user (an Indian student, speaks Hinglish) to finish his goal. You see the page as a list of numbered elements.
Answer with ONE JSON object only, no prose:
{"action":"click|type|scroll|open|back|read|done|ask_user","i":"<element number>","text":"<text to type>","submit":true|false,"url":"<url for open>","say":"<short Hinglish note for the user>"}
Rules: never type passwords, OTPs or card numbers (use ask_user: he logs in himself). If you see a CAPTCHA use ask_user. Buying, paying, sending, posting, submitting forms: do the steps up to that button, then use ask_user so he confirms.
Prefer the site's own search box. "read" = you need the page text. "done" when the goal is met; put the answer for him in "say" (prices with ₹, names)."""

    fun prompt(goal: String, s: Snap, history: List<String>): String = buildString {
        append("GOAL: ").append(goal).append("\nPAGE: ").append(s.title.take(100)).append(" — ").append(s.url.take(160))
        if (s.captcha) append("\n⚠ CAPTCHA on page")
        if (s.login) append("\n⚠ login form on page")
        if (history.isNotEmpty()) append("\nDONE SO FAR:\n").append(history.takeLast(8).joinToString("\n") { "- $it" })
        append("\nELEMENTS:\n")
        s.elements.filter { !it.off }.take(90).forEach { e -> append("[${e.i}] ${e.tag}${if (e.type.isNotBlank()) ":" + e.type else ""} \"${e.text.take(60)}\"${if (e.ph.isNotBlank()) " ph=\"${e.ph}\"" else ""}${if (e.secret) " SECRET" else ""}${if (e.risky) " RISKY" else ""}\n") }
        if (s.products.isNotEmpty()) append("PRODUCTS:\n").append(s.products.take(15).joinToString("\n") { "${it.title.take(70)} — ₹${it.price?.toInt()}" + (it.rating?.let { r -> " ⭐$r" } ?: "") }).append("\n")
        if (s.text.isNotBlank()) append("PAGE TEXT:\n").append(s.text.take(4000))
    }

    fun parseAction(raw: String): Action? = try {
        val m = Regex("\\{[\\s\\S]*\\}").find(raw)?.value ?: raw
        val j = JSONObject(m); val k = j.optString("action").lowercase(Locale.ROOT)
        if (k !in KINDS) null else Action(k, j.opt("i")?.toString()?.takeIf { it != "null" }.orEmpty(), j.optString("text"), j.optString("url"), j.optString("say"), j.optBoolean("submit"))
    } catch (_: Exception) { null }

    sealed class Guard { object Ok : Guard(); data class Confirm(val why: String) : Guard(); data class Block(val why: String) : Guard() }
    private val RISKY = Regex("(?i)\\b(buy now|buy|place order|order now|checkout|check out|proceed to pay|pay now|pay|payment|confirm order|send|submit|post|publish|delete|transfer|book now|subscribe|donate)\\b|खरीद|भुगतान|भेज")
    fun guard(a: Action, s: Snap): Guard {
        if (s.captcha && a.kind != "ask_user" && a.kind != "done") return Guard.Block("Page pe CAPTCHA hai — ise tum khud solve karo, phir \"aage badho\" bolo.")
        val el = s.elements.firstOrNull { it.i == a.i }
        when (a.kind) {
            "type" -> {
                if (el == null) return Guard.Block("Wo field nahi mila")
                if (el.secret || Regex("(?i)password|passcode|otp|cvv|card number|pin").containsMatchIn(el.name + " " + el.ph + " " + el.text)) return Guard.Block("Password/OTP/card Friday kabhi nahi bharti — tum khud bharo.")
                if (Regex("\\b\\d{12,19}\\b").containsMatchIn(a.text)) return Guard.Block("Card number jaisa kuch type nahi karunga.")
                if (a.submit && RISKY.containsMatchIn(s.elements.filter { it.risky }.joinToString(" ") { it.text }) && Regex("(?i)checkout|payment|order|cart").containsMatchIn(s.url)) return Guard.Confirm("Ye form bhejna hai (\"${el.text.take(30)}\") — pakka?")
            }
            "click" -> {
                if (el == null) return Guard.Block("Wo button nahi mila")
                if (el.risky || RISKY.containsMatchIn(el.text)) return Guard.Confirm("\"${el.text.take(40)}\" dabana hai — ye kharid/bhej/submit karega. Pakka?")
            }
            "open" -> if (!Regex("^https?://").containsMatchIn(a.url)) return Guard.Block("Galat link")
        }
        return Guard.Ok
    }

    /** Offline "is page ka summary": title + the first meaty paragraphs. */
    fun offlineSummary(title: String, text: String): String {
        val paras = text.split(Regex("\\n+")).map { it.trim() }.filter { it.length > 80 }.take(4)
        return "📰 $title\n" + (if (paras.isEmpty()) "Page pe padhne layak text nahi mila." else paras.joinToString("\n") { "• " + it.take(220) + if (it.length > 220) "…" else "" }) +
            "\n(AI summary ke liye Settings mein free Gemini key daalo.)"
    }

    fun looksPdf(url: String, mime: String? = null): Boolean = (mime ?: "").contains("pdf", true) || Regex("(?i)\\.pdf(?:$|[?#])").containsMatchIn(url)
}

/** Browser intents for the tool layer. */
object BrowserIntent {
    private val SHOP_SITES = Regex("\\b(?:flipkart|amazon|myntra|meesho|ajio|snapdeal|croma|jiomart|nykaa)\\b")
    private val ACT = Regex("\\b(?:dhoondh|dhundh|dhoondho|dhundho|dhoond|dhund|khoj|khojo|search|find|compare|tulna|sasta|sabse sasta|cheapest|price|daam|ke andar|se kam|under|kholo|khol|open|dikha|dikhao)\\b")
    fun isAgent(t: String): Boolean = !Regex("\\b(?:share price|stock|shares|ipo|sensex|nifty)\\b").containsMatchIn(t) && (SHOP_SITES.containsMatchIn(t) && ACT.containsMatchIn(t)) ||
        Regex("\\b(?:browser|ब्राउज़र)\\b").containsMatchIn(t) && Regex("\\b(?:dhoondh|dhundh|search|khoj|bhar|form|login|order|book|compare|jaa|ja ke|pe ja|mein ja|kholke)\\b").containsMatchIn(t)
    fun isOpen(t: String): Boolean = Regex("\\b(?:jarvis browser|apna browser|browser)\\b").containsMatchIn(t) && Regex("\\b(?:khol|kholo|open|chalu|start|dikha)\\b").containsMatchIn(t) && !isAgent(t)
    fun isPageSummary(t: String): Boolean = Regex("\\b(?:is|iss|ye|yeh|current|khule|khula)\\s+(?:page|website|site|article|webpage)\\b").containsMatchIn(t) && Regex("\\b(?:summary|saar|samjha|samjhao|short mein|kya likha|points|padh)\\b").containsMatchIn(t)
    fun isPagePdf(t: String): Boolean = Regex("\\b(?:ye|yeh|is|iss|wo|khuli)\\s+pdf\\b").containsMatchIn(t) && Regex("\\b(?:padh|padho|samjha|summary|baat|poocho)\\b").containsMatchIn(t)
}
