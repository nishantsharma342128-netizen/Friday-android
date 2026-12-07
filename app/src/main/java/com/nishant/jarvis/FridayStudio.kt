package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * v1.22 FRIDAY Creator Studio — the pure (JVM-testable) half. His ask (Oct 28, 6:25 PM): "Friday ko bhi update kar dena sath mai
 * yt channel ke liye aur insta ke liye". Builds on v1.6 FridayCore (search clues + drafts) and v1.21 (profile model, video reminder).
 * Rules: titles / descriptions / captions in ENGLISH (his rule), spoken script + UI Hinglish. FRIDAY never posts or uploads by
 * itself and shows no views/followers (that needs his login). Free signals only: YouTube RSS, Google Trends RSS, Google News RSS.
 */

// ===================================================================== B1. channel profiles
object StudioChannels {
    enum class Platform { YOUTUBE, INSTAGRAM }
    data class Channel(val id: String, val name: String, val handle: String, val platform: Platform, val face: Boolean, val channelId: String,
                       val niche: String, val tone: String, val audience: String, val link: String) {
        val label: String get() = (if (platform == Platform.YOUTUBE) "YouTube " else "Instagram ") + handle + if (platform == Platform.YOUTUBE) (if (face) " · face" else " · faceless") else ""
        fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("handle", handle).put("platform", platform.name).put("face", face)
            .put("channelId", channelId).put("niche", niche).put("tone", tone).put("audience", audience).put("link", link)
    }
    const val FACE = "yt_face"; const val FACELESS = "yt_faceless"; const val INSTA = "ig"
    val DEFAULTS = listOf(
        Channel(FACE, "Phone to Code", "@phonetocode", Platform.YOUTUBE, true, "UC_VAy1AI0ZtfJWnBjvOgbKA",
            "Coding on a phone: Python, web dev, Android, AI tools, B.Tech tips", "Energetic face-to-camera, Hinglish, friendly 'bhai' vibe",
            "Indian students and beginners who don't have a laptop", "https://www.youtube.com/@phonetocode"),
        Channel(FACELESS, "Phone 2 Code", "@phone2codee", Platform.YOUTUBE, false, "UChbjZFBAr3rAnr4wBlA2QbQ",
            "Faceless screen-recorded coding tips and tools on Android", "Fast, punchy on-screen text + Hinglish voiceover",
            "Beginners who want quick copy-paste wins", "https://www.youtube.com/@phone2codee"),
        Channel(INSTA, "Phone 2 Code", "@phone2codee", Platform.INSTAGRAM, false, "",
            "Coding-on-phone reels and carousels", "Clean, visual, save-worthy carousels; short Hinglish reels",
            "Students scrolling Instagram who want to learn coding", "https://www.instagram.com/phone2codee/"))

    fun fromJson(j: JSONObject, fallback: Channel): Channel = Channel(fallback.id, j.optString("name").ifBlank { fallback.name }.take(40),
        j.optString("handle").ifBlank { fallback.handle }.take(40), fallback.platform, fallback.face,
        j.optString("channelId").trim().takeIf { it.isEmpty() || Regex("^UC[0-9A-Za-z_-]{22}$").matches(it) } ?: fallback.channelId,
        j.optString("niche").ifBlank { fallback.niche }.take(200), j.optString("tone").ifBlank { fallback.tone }.take(200),
        j.optString("audience").ifBlank { fallback.audience }.take(200), fallback.link)
    fun encode(list: List<Channel>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
    fun decode(s: String?): List<Channel> {
        val saved = try { JSONArray(s ?: "[]").let { a -> (0 until a.length()).map { a.getJSONObject(it) } } } catch (_: Exception) { emptyList() }
        return DEFAULTS.map { d -> saved.firstOrNull { it.optString("id") == d.id }?.let { fromJson(it, d) } ?: d }
    }
    fun byId(list: List<Channel>, id: String) = list.firstOrNull { it.id == id } ?: list.first()
}

// ===================================================================== language rule helper
object StudioLang {
    private val HINGLISH = setOf("hai", "hain", "kaise", "kaisa", "kya", "karo", "karein", "kare", "kar", "mein", "ka", "ki", "ke", "se", "aur", "nahi", "nahin",
        "bhai", "yaar", "bana", "banao", "banaye", "sikho", "seekho", "apna", "apne", "tum", "aap", "hum", "mujhe", "ko", "bhi", "toh", "wala", "wali", "sirf", "ye", "yeh",
        "woh", "kyun", "kyon", "abhi", "dekho", "jaldi", "bilkul", "matlab", "chahiye", "hoga", "hota", "karte", "karna", "zaroor", "sabse", "dost", "accha", "acha")
    fun words(s: String) = s.lowercase(Locale.ROOT).split(Regex("[^a-z\\u0900-\\u097F']+")).filter { it.isNotBlank() }
    fun hasDevanagari(s: String) = s.any { it in '\u0900'..'\u097F' }
    fun hinglishRatio(s: String): Double { val w = words(s); if (w.isEmpty()) return 0.0; return w.count { it in HINGLISH }.toDouble() / w.size }
    /** His rule: YT/Insta titles, descriptions and captions are English. */
    fun looksEnglish(s: String): Boolean = !hasDevanagari(s) && hinglishRatio(s) < 0.12

    private val FILL = Regex("\\b(?:kaise|kya|hai|hain|ka|ki|ke|mein|me|karo|kare|karein|banao|banaye|sikho|seekho|samjho|bana|batao|pe|par|wala|wali|ek|ko|video|topic|is|ye|yeh)\\b", RegexOption.IGNORE_CASE)
    /** "phone se python kaise sikhe" → "Python On Phone". Keeps an English topic unchanged (Title Case). */
    fun englishTopic(topic: String): String {
        var t = topic.trim().replace(Regex("\\s+"), " ")
        t = t.replace(Regex("(?i)\\bbina laptop\\b"), "without laptop").replace(Regex("(?i)\\bphone se\\b"), "on phone").replace(Regex("(?i)\\bmobile se\\b"), "on mobile")
            .replace(Regex("(?i)\\bfree mein\\b"), "for free").replace(Regex("(?i)\\bsikhe\\b|\\bseekhe\\b"), "learn")
        if (!looksEnglish(t)) t = t.replace(FILL, " ")
        t = t.replace(Regex("[^A-Za-z0-9+#.\\- ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (t.isBlank()) t = "Coding On Phone"
        return t.split(' ').joinToString(" ") { w -> if (w.length <= 3 && w.uppercase(Locale.ROOT) in ACR) w.uppercase(Locale.ROOT) else if (w.any { it.isUpperCase() }) w else w.replaceFirstChar { it.uppercase(Locale.ROOT) } }.take(70)
    }
    private val ACR = setOf("AI", "API", "CSS", "JS", "SQL", "UI", "UX", "APK", "PC", "DSA", "OOP", "GIT", "PWA", "IDE")
}

// ===================================================================== B2. free trend signals (RSS)
object StudioRss {
    data class Upload(val title: String, val videoId: String, val published: Long, val short: Boolean, val views: Long = 0)
    data class Trend(val title: String, val traffic: String, val news: String)
    data class News(val title: String, val source: String, val link: String, val published: Long)

    fun ytFeedUrl(channelId: String) = "https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"
    const val TRENDS_URL = "https://trends.google.com/trending/rss?geo=IN"
    const val NEWS_URL = "https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=en-IN&gl=IN&ceid=IN:en"

    fun unescape(s: String): String {
        var t = s.trim()
        Regex("^<!\\[CDATA\\[(.*)]]>$", RegexOption.DOT_MATCHES_ALL).find(t)?.let { t = it.groupValues[1] }
        t = t.replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: "" }
            .replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: "" }
        return t.replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&").trim()
    }
    private fun tag(block: String, name: String): String? =
        Regex("<" + Regex.escape(name) + "(?:\\s[^>]*)?>(.*?)</" + Regex.escape(name) + ">", RegexOption.DOT_MATCHES_ALL).find(block)?.groupValues?.get(1)?.let { unescape(it) }
    private fun blocks(xml: String, name: String): List<String> = Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { it.groupValues[1] }.toList()

    private fun iso(s: String?): Long = try { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(s ?: "")?.time ?: 0L } catch (_: Exception) { 0L }
    private fun rfc(s: String?): Long = try { SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).parse((s ?: "").replace(" GMT", " +0000"))?.time ?: 0L } catch (_: Exception) { 0L }

    /** YouTube channel Atom feed (latest ~15 uploads, public, no key). */
    fun youtube(xml: String): List<Upload> = blocks(xml, "entry").mapNotNull { b ->
        val title = tag(b, "title") ?: return@mapNotNull null
        val vid = tag(b, "yt:videoId") ?: ""
        val link = Regex("<link[^>]+href=\"([^\"]+)\"").find(b)?.groupValues?.get(1) ?: ""
        Upload(title, vid, iso(tag(b, "published")), link.contains("/shorts/") || title.contains("#shorts", true),
            Regex("<media:statistics[^>]*views=\"(\\d+)\"").find(b)?.groupValues?.get(1)?.toLongOrNull() ?: 0L)   // v1.59: his best videos for the idea engine
    }
    /** Google Trends daily RSS (India). Titles can be in any script. */
    fun trends(xml: String): List<Trend> = blocks(xml, "item").mapNotNull { b ->
        val t = tag(b, "title") ?: return@mapNotNull null
        Trend(t, tag(b, "ht:approx_traffic") ?: "", tag(b, "ht:news_item_title") ?: "")
    }
    /** Google News RSS (Technology, India English). "Headline - Source" → headline + source. */
    fun news(xml: String): List<News> = blocks(xml, "item").mapNotNull { b ->
        val raw = tag(b, "title") ?: return@mapNotNull null
        val src = tag(b, "source") ?: raw.substringAfterLast(" - ", "")
        val title = if (src.isNotBlank() && raw.endsWith(" - $src")) raw.removeSuffix(" - $src").trim() else raw
        News(title, src, tag(b, "link") ?: "", rfc(tag(b, "pubDate")))
    }

    private val TECH = Regex("(?i)\\b(?:ai|a\\.i\\.|chatgpt|gemini|openai|google|android|iphone|ios|apple|samsung|app|apps|coding|code|python|java|javascript|developer|software|" +
        "whatsapp|instagram|youtube|update|launch|laptop|smartphone|phone|5g|jio|upi|cyber|hack|hacker|robot|robotics|windows|linux|microsoft|meta|chip|processor|" +
        "gpu|nvidia|tech|technology|gadget|startup|internet|browser|chrome|github|cloud|data|privacy|security|game|gaming|free fire|bgmi|minecraft)\\b")
    fun isTech(s: String) = TECH.containsMatchIn(s)
}

// ===================================================================== B2. idea engine (local first, no quota)
object StudioIdeas {
    enum class Format { SHORT, LONG, REEL, CAROUSEL }
    data class Idea(val topic: String, val angle: String, val source: String, val format: Format, val channelId: String, val hook: String = "")

    /** Evergreen coding-on-phone topics: topic (English, used for titles) → interest key (matches the v1.21 profile model). */
    val BANK: List<Pair<String, String>> = listOf(
        "Python List Comprehension" to "Python", "Python Dictionary Tricks" to "Python", "Python on Android with Pydroid 3" to "Python",
        "Python Calculator App on Phone" to "Python", "Python f-strings Explained" to "Python", "Python Lambda Functions" to "Python",
        "Python Mini Game on Phone" to "Python", "Python Web Scraping Basics" to "Python",
        "JavaScript Array Methods" to "JavaScript", "JavaScript Promises in 60 Seconds" to "JavaScript", "JavaScript To-Do App on Phone" to "JavaScript",
        "JavaScript Dark Mode Toggle" to "JavaScript", "React useState Hook" to "React", "React App from Your Phone" to "React",
        "HTML Portfolio Page in 10 Minutes" to "HTML", "HTML Tags Nobody Uses" to "HTML", "CSS Flexbox in One Short" to "CSS",
        "CSS Glowing Button" to "CSS", "CSS Grid Layout Basics" to "CSS", "Build an Android App Without a PC" to "Android",
        "Android Developer Options for Coders" to "Android", "Free AI Tools for Coders" to "AI", "Build a Chatbot with Gemini API" to "AI",
        "AI Website Builder on Your Phone" to "AI", "Prompting AI to Write Better Code" to "AI", "Termux Commands Every Coder Needs" to "Termux",
        "Run Python in Termux" to "Termux", "Host a Website Free from Your Phone" to "Web dev", "Landing Page Challenge in 10 Minutes" to "Web dev",
        "Push Code to GitHub from Phone" to "Git/GitHub", "Git Commands You Use Daily" to "Git/GitHub", "Control Arduino from Your Phone" to "Robotics",
        "SQL Basics on Phone" to "SQL", "DSA Arrays for Beginners" to "DSA", "Coding Logic Building Trick" to "",
        "Best Coding Apps for Android" to "", "Coding Mistakes Beginners Make" to "", "Phone Coding Setup Tour" to "", "B.Tech Skills That Matter" to "")

    private val STOP = setOf("the", "a", "an", "to", "in", "on", "of", "for", "and", "or", "with", "your", "you", "my", "is", "are", "how", "what", "why", "this", "that",
        "it", "be", "can", "do", "use", "using", "learn", "make", "build", "seconds", "second", "minutes", "minute", "60", "10", "one", "short", "shorts", "full", "tutorial",
        "hindi", "beginners", "beginner", "free", "best", "new", "need", "needed", "dont", "don't", "stop", "these", "every", "only", "no", "without", "from", "s",
        "hai", "ka", "ki", "ke", "se", "karo", "banao", "mein", "kaise", "kya", "ye", "nahi", "shuru", "coding", "code", "phone", "android", "mobile", "app")
    private val SYN = mapOf("py" to "python", "js" to "javascript", "site" to "website", "websites" to "website", "apps" to "app", "laptop" to "laptop", "tricks" to "trick",
        "mistakes" to "mistake", "projects" to "project", "tips" to "tip", "commands" to "command", "functions" to "function", "methods" to "method")
    /** Key words of a title (lowercase, no emoji/hashtags/stop words). */
    fun keys(s: String): Set<String> = s.lowercase(Locale.ROOT).replace(Regex("#\\S+"), " ").split(Regex("[^a-z0-9.+]+"))
        .map { it.trim('.') }.map { SYN[it] ?: it }.filter { it.length > 1 && it !in STOP }.toSet()
    /** True when an idea is basically something he already uploaded (or planned). */
    fun similar(a: String, b: String): Boolean {
        val x = keys(a); val y = keys(b)
        if (x.isEmpty() || y.isEmpty()) return false
        val inter = x.intersect(y).size
        val small = minOf(x.size, y.size)
        return inter.toDouble() / (x.size + y.size - inter) >= 0.5 || (small >= 1 && inter == small && (small >= 2 || maxOf(x.size, y.size) <= 2))
    }
    fun isDuplicate(topic: String, done: List<String>) = done.any { similar(topic, it) }

    private fun shortHeadline(h: String): String = h.split(Regex("[:|–—]| - ")).first().trim().take(64)

    /**
     * [interests] from the v1.21 profile (most-liked first); [uploads] titles from his RSS feeds; [trends]/[news] free signals;
     * [clues] YouTube autocomplete clues from the v1.6 desk; [avoid] calendar topics. Never repeats an uploaded topic.
     */
    fun ideas(interests: List<String>, uploads: List<String>, trends: List<StudioRss.Trend> = emptyList(), news: List<StudioRss.News> = emptyList(),
              clues: List<String> = emptyList(), avoid: List<String> = emptyList(), n: Int = 6, seed: Int = 0): List<Idea> {
        val done = uploads + avoid
        val out = ArrayList<Idea>()
        fun add(i: Idea) { if (out.size < n && !isDuplicate(i.topic, done) && out.none { similar(it.topic, i.topic) }) out.add(i) }
        // 1. his interests (profile) — strongest signal
        val liked = interests.map { it.lowercase(Locale.ROOT) }
        val byInterest = BANK.filter { it.second.isNotBlank() && liked.any { l -> it.second.lowercase(Locale.ROOT).contains(l) || l.contains(it.second.lowercase(Locale.ROOT)) } }
        rotate(byInterest, seed).take(3).forEachIndexed { i, (t, k) ->
            add(Idea(t, "Tumhe $k pasand hai — phone pe karke dikhao", "Tumhari pasand: $k", if (i % 2 == 0) Format.SHORT else Format.CAROUSEL, if (i % 2 == 0) StudioChannels.FACE else StudioChannels.INSTA)) }
        // 2. tech news (Google News RSS) → coding angle
        news.filter { StudioRss.isTech(it.title) && StudioLang.looksEnglish(it.title) }.take(6).forEach { nw ->
            add(Idea("Explained: " + shortHeadline(nw.title), "Aaj ki tech news ko coder ke angle se 30 sec mein samjhao", "Tech news (${nw.source.ifBlank { "Google News" }})", Format.SHORT, StudioChannels.FACELESS)) }
        // 3. Google Trends India (only tech + English titles)
        trends.filter { StudioRss.isTech(it.title + " " + it.news) && StudioLang.looksEnglish(it.title) }.take(3).forEach { tr ->
            add(Idea(tr.title.replaceFirstChar { it.uppercase(Locale.ROOT) } + " — What Coders Should Know", "India mein trend ho raha hai (${tr.traffic.ifBlank { "searches" }}) — coding angle do", "Google Trends India", Format.SHORT, StudioChannels.FACE)) }
        // 4. YouTube autocomplete clues (v1.6 desk) — search demand
        clues.take(3).forEach { c -> add(Idea(StudioLang.englishTopic(c), "Log YouTube pe ye search kar rahe hain", "YouTube search clue", Format.LONG, StudioChannels.FACE)) }
        // 5. evergreen bank
        rotate(BANK, seed + 3).forEachIndexed { i, (t, _) -> add(Idea(t, "Evergreen: beginners hamesha search karte hain", "Evergreen", if (i % 3 == 0) Format.REEL else Format.SHORT, if (i % 2 == 0) StudioChannels.FACELESS else StudioChannels.INSTA)) }
        return out
    }
    private fun <T> rotate(l: List<T>, seed: Int): List<T> = if (l.isEmpty()) l else { val k = ((seed % l.size) + l.size) % l.size; l.drop(k) + l.take(k) }
}

// ===================================================================== B3. video pack (local template; optional one Gemini call)
object StudioPacks {
    data class Beat(val time: String, val label: String, val line: String)
    data class Variant(val name: String, val duration: String, val beats: List<Beat>, val note: String)
    data class VideoPack(val topic: String, val channelId: String, val hook: String, val titles: List<String>, val description: String, val tags: List<String>,
                         val hashtags: List<String>, val thumbText: String, val thumbPrompt: String, val pinned: String, val shorts: Variant, val long: Variant, val ai: Boolean = false) {
        fun script(short: Boolean) = (if (short) shorts else long).beats.joinToString("\n") { "[${it.time}] ${it.label}: ${it.line}" }
        fun allText(short: Boolean = true): String = buildString {
            append("🎬 ").append(topic).append("\n\nHOOK (0–3s): ").append(hook).append("\n\nSCRIPT (").append(if (short) shorts.name else long.name).append(")\n").append(script(short))
            append("\n\nTITLES\n").append(titles.mapIndexed { i, t -> "${i + 1}. $t" }.joinToString("\n")).append("\n\nDESCRIPTION\n").append(description)
            append("\n\nTAGS\n").append(tags.joinToString(", ")).append("\n\nHASHTAGS\n").append(hashtags.joinToString(" "))
            append("\n\nTHUMBNAIL TEXT: ").append(thumbText).append("\n\nPINNED COMMENT\n").append(pinned)
        }
    }

    /** Topic family → (tool on phone, one concrete example line, tag words). */
    data class Kind(val key: String, val tool: String, val example: String, val tags: List<String>)
    fun kind(topic: String): Kind {
        val t = topic.lowercase(Locale.ROOT)
        return when {
            t.contains("python") || t.contains("pydroid") -> Kind("python", "Pydroid 3", "nums = [1,2,3] → [x*2 for x in nums]", listOf("python", "python tutorial", "python in hindi", "pydroid 3"))
            t.contains("react") -> Kind("react", "Acode + browser", "const [count, setCount] = useState(0)", listOf("react", "react js", "react hooks"))
            t.contains("javascript") || Regex("\\bjs\\b").containsMatchIn(t) -> Kind("javascript", "Acode", "[1,2,3].map(x => x * 2)", listOf("javascript", "js tutorial", "javascript in hindi"))
            t.contains("css") -> Kind("css", "Acode", "display: flex; gap: 12px;", listOf("css", "css tricks", "web design"))
            t.contains("html") || t.contains("website") || t.contains("landing") || t.contains("portfolio") -> Kind("web", "Acode", "<h1>Hello from my phone</h1>", listOf("html", "website", "web development"))
            t.contains("termux") || t.contains("linux") -> Kind("termux", "Termux", "pkg install python", listOf("termux", "termux commands", "linux"))
            t.contains("git") -> Kind("git", "Termux + GitHub", "git add . && git commit -m \"first\"", listOf("git", "github", "git tutorial"))
            t.contains("ai") || t.contains("gemini") || t.contains("chatgpt") || t.contains("chatbot") -> Kind("ai", "Friday / Gemini", "Prompt: \"Write a to-do app in HTML\"", listOf("ai tools", "ai for coding", "gemini api"))
            t.contains("android") || t.contains("apk") -> Kind("android", "Android IDE / Friday Friday", "Button → Toast(\"Hello\")", listOf("android development", "android app", "app development"))
            t.contains("sql") -> Kind("sql", "SQLite app", "SELECT * FROM users;", listOf("sql", "database", "sql tutorial"))
            else -> Kind("general", "your phone", "ek chhota sa demo", listOf("coding tips", "programming"))
        }
    }

    private val BASE_TAGS = listOf("coding on phone", "phone se coding", "coding in hindi", "learn coding", "programming for beginners", "mobile coding", "no laptop coding")

    fun thumbText(topic: String): String {
        val w = StudioLang.englishTopic(topic).uppercase(Locale.ROOT).split(' ').filter { it.isNotBlank() && it !in setOf("THE", "A", "AN", "IN", "ON", "OF", "TO", "FOR", "WITH", "YOUR") }
        val core = w.take(2).joinToString(" ").ifBlank { "CODE" }
        return (if (w.size <= 1) "$core ON PHONE" else "$core?!").trim()
    }

    fun videoPack(topicIn: String, ch: StudioChannels.Channel, others: List<StudioChannels.Channel> = StudioChannels.DEFAULTS): VideoPack {
        val topic = StudioLang.englishTopic(topicIn)
        val k = kind(topic)
        val face = ch.face
        val hook = if (face) "Laptop nahi hai? Koi baat nahi — $topic main abhi isi phone pe dikhata hoon! (phone camera ki taraf dikhao)"
                   else "On-screen: \"$topic — 30 sec mein, sirf phone se 📱\" + type karte hue screen"
        val shorts = Variant("Short (30–45 s)", "≤45 s", listOf(
            Beat("0:00–0:03", "Hook", hook),
            Beat("0:03–0:10", "Problem", "Zyada log $topic ko mushkil samajhte hain, par asal mein ye 1 line ka kaam hai."),
            Beat("0:10–0:25", "Demo", "${k.tool} kholo → ye likho: ${k.example} → Run dabao."),
            Beat("0:25–0:35", "Result", "Dekho output! Yahi $topic hai — simple."),
            Beat("0:35–0:45", "CTA", "Aisi aur phone coding tricks ke liye follow karo, aur comment mein batao next kya seekhna hai!")),
            if (face) "Face cam: hook aur CTA camera pe, demo screen recording" else "Faceless: screen recording + bold captions + voiceover")
        val long = Variant("Long video (6–8 min)", "6–8 min", listOf(
            Beat("0:00", "Hook + promise", "$topic aaj phone pe end-to-end seekhenge, laptop ki zaroorat nahi."),
            Beat("0:30", "What & why", "$topic kya hai aur real projects mein kahan kaam aata hai — 2 examples."),
            Beat("1:30", "Phone setup", "${k.tool} install/open karo, settings jo zaroori hain."),
            Beat("3:00", "Step-by-step", "Pehla example: ${k.example}. Phir ek real use-case banao."),
            Beat("5:00", "Common mistakes", "Beginners ki 3 galtiyan aur unka fix."),
            Beat("6:00", "Mini challenge", "Viewers ke liye ek chhota task — answer comment mein."),
            Beat("7:00", "Outro", "Recap + next video ka teaser + subscribe/follow.")),
            "Timestamps description mein upload ke baad sahi kar lena")
        val titles = listOf("$topic in 60 Seconds (On Your Phone!) 📱", "Learn $topic Without a Laptop 🔥", "$topic Explained for Beginners | Phone Coding")
            .map { it.take(95) }
        val other = others.filter { it.id != ch.id }
        val description = buildString {
            append("Learn $topic using only your phone — no laptop needed! In this video I show the exact steps in ${k.tool}.\n\n")
            append("⏱ Timestamps (edit after upload):\n0:00 Intro\n0:30 What is $topic\n1:30 Phone setup\n3:00 Step-by-step demo\n5:00 Common mistakes\n6:00 Mini challenge\n\n")
            append("🔗 Links:\n")
            other.forEach { append("• ").append(it.name).append(" (").append(it.handle).append("): ").append(it.link).append('\n') }
            append("• Tool used: ").append(k.tool).append("\n\n")
            append("💬 Comment which topic I should cover next!\n\n#coding #").append(k.key.replace("general", "programming")).append(" #phonecoding")
        }
        val tags = (k.tags + topic.lowercase(Locale.ROOT) + BASE_TAGS).distinct().fold(ArrayList<String>()) { acc, t -> if ((acc + t).joinToString(",").length <= 450 && acc.size < 15) acc.add(t); acc }
        val hashtags = listOf("#shorts", "#coding", "#" + k.key.replace("general", "programming"), "#phonecoding", "#learncoding").distinct()
        val thumb = thumbText(topic)
        val thumbPrompt = "Bold YouTube thumbnail background about $topic, a smartphone showing glowing code, teal and orange neon, dark background, high contrast, no text"
        val pinned = "Which topic should I cover next? Drop it below 👇 Want the $topic code? Comment \"CODE\" and I'll pin it!"
        return VideoPack(topic, ch.id, hook, titles, description, tags, hashtags, thumb, thumbPrompt, pinned, shorts, long)
    }

    // ----------------------------------------------------------------- B4. Instagram pack
    enum class SlideKind { COVER, POINT, CODE, SUMMARY, CTA }
    data class Slide(val n: Int, val title: String, val body: String, val kind: SlideKind)
    data class InstaPack(val topic: String, val reel: List<Beat>, val caption: String, val hashtagSets: Map<String, List<String>>, val slides: List<Slide>,
                         val stories: List<String>, val postingTime: String, val ai: Boolean = false) {
        fun allText(): String = buildString {
            append("📸 ").append(topic).append("\n\nREEL SCRIPT\n").append(reel.joinToString("\n") { "[${it.time}] ${it.label}: ${it.line}" })
            append("\n\nCAPTION\n").append(caption).append("\n\nHASHTAGS\n")
            hashtagSets.forEach { (k, v) -> append(k).append(": ").append(v.joinToString(" ")).append('\n') }
            append("\nCAROUSEL\n").append(slides.joinToString("\n") { "${it.n}. ${it.title} — ${it.body}" })
            append("\n\nSTORY IDEAS\n").append(stories.joinToString("\n") { "• $it" }).append("\n\n").append(postingTime)
        }
    }
    const val POSTING_TIME = "Best time (general guidance, not your analytics): Reels 7–9 PM IST on weekdays, 11 AM–1 PM on weekends; carousels 12–2 PM. Apni asli audience timing Instagram Insights mein dekho."

    /** Small built-in knowledge for common topics (slide points, English). */
    private fun points(topic: String, k: Kind): List<Pair<String, String>> {
        val t = topic.lowercase(Locale.ROOT)
        return when {
            t.contains("list comprehension") -> listOf("The old way" to "for x in nums:\n    out.append(x*2)", "One line instead" to "out = [x*2 for x in nums]",
                "Add a filter" to "evens = [x for x in nums if x % 2 == 0]", "Works on strings too" to "caps = [w.upper() for w in words]", "Don't overdo it" to "If it gets hard to read, go back to a loop.")
            t.contains("flexbox") -> listOf("Turn it on" to "display: flex;", "Space items" to "justify-content: space-between;", "Center vertically" to "align-items: center;", "Gap, not margins" to "gap: 12px;")
            t.contains("git") -> listOf("Save changes" to "git add .", "Commit" to "git commit -m \"message\"", "Upload" to "git push origin main", "Check first" to "git status")
            k.key == "termux" -> listOf("Update first" to "pkg update && pkg upgrade", "Install Python" to "pkg install python", "Storage access" to "termux-setup-storage", "Run a file" to "python app.py")
            else -> listOf("What is it?" to "$topic in one simple sentence.", "Why it matters" to "Where you will actually use $topic.",
                "Try it on your phone" to "Open ${k.tool}: ${k.example}", "Common mistake" to "Skipping the basics — practice small examples first.", "Pro tip" to "Build one tiny project with $topic this week.")
        }
    }

    fun instaPack(topicIn: String, ch: StudioChannels.Channel): InstaPack {
        val topic = StudioLang.englishTopic(topicIn)
        val k = kind(topic)
        val pts = points(topic, k).take(5)
        val slides = ArrayList<Slide>()
        slides.add(Slide(1, topic, "Swipe to learn it on your phone", SlideKind.COVER))
        pts.forEach { (h, b) -> slides.add(Slide(slides.size + 1, h, b, if (b.contains('=') || b.contains('(') || b.contains(';') || b.startsWith("git") || b.startsWith("pkg")) SlideKind.CODE else SlideKind.POINT)) }
        slides.add(Slide(slides.size + 1, "Quick recap", pts.mapIndexed { i, p -> "${i + 1}. ${p.first}" }.joinToString("\n"), SlideKind.SUMMARY))
        slides.add(Slide(slides.size + 1, "Save this for later", "Follow ${ch.handle} for daily coding-on-phone tips", SlideKind.CTA))
        val reel = listOf(Beat("0:00–0:02", "Hook", "Text on screen: \"$topic — phone pe, 20 sec mein\""),
            Beat("0:02–0:12", "Demo", "${k.tool} mein type karo: ${k.example}"), Beat("0:12–0:18", "Result", "Output dikhao + zoom"),
            Beat("0:18–0:22", "CTA", "\"Save karo, kaam aayega!\" + follow ${ch.handle}"))
        val caption = "Stop scrolling — learn $topic on your phone in 20 seconds 📱\n\nNo laptop needed. Try it in ${k.tool} and tell me your output in the comments 👇\n\nSave this post for later and share it with a friend who is learning to code!"
        val niche = listOf("#" + k.key.replace("general", "programming"), "#learncoding", "#codingforbeginners", "#webdevelopment", "#pythonprogramming", "#codinglife").distinct().take(6)
        val sets = linkedMapOf("Broad" to listOf("#coding", "#programming", "#tech", "#developer", "#reelsindia"), "Niche" to niche,
            "Micro" to listOf("#phonecoding", "#codingonphone", "#nolaptopcoding", "#phone2code", "#hinglishcoding"))
        val stories = listOf("Poll: \"$topic — pehle suna tha?\" Haan / Nahi", "Question box: \"$topic mein kya confuse karta hai?\"",
            "Quiz sticker: ek output guess karo (${k.example})", "Slider: \"Kitna easy laga? 😎\"")
        return InstaPack(topic, reel, caption, sets, CarouselPlan.normalize(slides, topic, ch.handle), stories, POSTING_TIME)   // v1.59: 5-10, cover → content → CTA
    }

    // ----------------------------------------------------------------- optional AI polish (ONE Gemini call per pack)
    fun aiPrompt(topic: String, ch: StudioChannels.Channel, insta: Boolean): String = """You are Friday, YouTube/Instagram content assistant for Nishant (channel ${ch.name} ${ch.handle}, ${if (ch.face) "face-to-camera" else "faceless screen recording"}).
Niche: ${ch.niche}. Tone: ${ch.tone}. Audience: ${ch.audience}.
Topic: ${StudioLang.englishTopic(topic)}.
RULES: titles, description, caption, pinned comment and slide text MUST be in ENGLISH. Hook and script lines in casual Hinglish (Roman script).
Do not invent views, statistics, trends or analytics. Keep technical claims correct.
Return ONLY a JSON object with keys: ${if (insta) "caption (string), slides (array of 5-7 objects {title, body}), reel (array of 4 strings, Hinglish)" else "hook (Hinglish string), titles (array of 3 English strings <=90 chars), description (English string, 3-5 lines), pinned (English string), script (array of 5 Hinglish strings for a 45 s Short)"}."""

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).trim().takeIf { s -> s.isNotBlank() } }

    /** Merge a Gemini JSON answer, keeping the local value whenever the AI breaks his English rule or the shape. */
    fun mergeVideo(p: VideoPack, json: String): VideoPack = try {
        val j = JSONObject(json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val titles = strings(j.optJSONArray("titles")).filter { StudioLang.looksEnglish(it) }.map { it.take(95) }
        val desc = j.optString("description").trim().takeIf { it.length > 40 && StudioLang.looksEnglish(it) }
        val pinned = j.optString("pinned").trim().takeIf { it.isNotBlank() && StudioLang.looksEnglish(it) }
        val hook = j.optString("hook").trim().takeIf { it.isNotBlank() }
        val script = strings(j.optJSONArray("script"))
        val beats = if (script.size >= 4) p.shorts.beats.mapIndexed { i, b -> if (i < script.size) b.copy(line = script[i].take(240)) else b } else p.shorts.beats
        p.copy(hook = hook?.take(200) ?: p.hook, titles = if (titles.size >= 2) (titles + p.titles).distinct().take(3) else p.titles,
            description = desc?.let { it.take(2500) + "\n\n" + p.description.substringAfter("🔗 Links:", "").let { l -> if (l.isBlank()) "" else "🔗 Links:$l" } }?.trim() ?: p.description,
            pinned = pinned?.take(300) ?: p.pinned, shorts = p.shorts.copy(beats = beats), ai = true)
    } catch (_: Exception) { p }

    fun mergeInsta(p: InstaPack, json: String): InstaPack = try {
        val j = JSONObject(json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val cap = j.optString("caption").trim().takeIf { it.length > 20 && StudioLang.looksEnglish(it) }
        val arr = j.optJSONArray("slides")
        val ss = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { o ->
            val t = o.optString("title").trim(); val b = o.optString("body").trim()
            if (t.isBlank() || !StudioLang.looksEnglish("$t $b")) null else t.take(60) to b.take(220) } }
        val slides = if (ss.size >= 3) {
            val mid = ss.take(7).mapIndexed { i, (t, b) -> Slide(i + 2, t, b, if (b.contains('=') || b.contains('(')) SlideKind.CODE else SlideKind.POINT) }
            CarouselPlan.normalize(listOf(p.slides.first()) + mid + p.slides.takeLast(2), p.topic, p.slides.last().body.substringAfter("Follow ").substringBefore(' ').ifBlank { "@phone2codee" })   // v1.59: 5-10
        } else p.slides
        val reel = strings(j.optJSONArray("reel"))
        p.copy(caption = cap?.take(2000) ?: p.caption, slides = slides,
            reel = if (reel.size >= 3) p.reel.mapIndexed { i, b -> if (i < reel.size) b.copy(line = reel[i].take(200)) else b } else p.reel, ai = true)
    } catch (_: Exception) { p }
}

// ===================================================================== B5. content calendar (ties into v1.21 video reminder)
object StudioCalendar {
    data class Item(val id: String, val day: String, val timeMin: Int, val channelId: String, val topic: String, val format: StudioIdeas.Format,
                    val done: Boolean = false, val remind: Boolean = true, val notified: Boolean = false) {
        fun toJson(): JSONObject = JSONObject().put("id", id).put("day", day).put("t", timeMin).put("ch", channelId).put("topic", topic).put("f", format.name)
            .put("done", done).put("remind", remind).put("notified", notified)
    }
    fun fromJson(o: JSONObject): Item? = try {
        val day = o.getString("day"); require(Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(day))
        Item(o.getString("id"), day, o.optInt("t", 19 * 60).coerceIn(0, 1439), o.optString("ch", StudioChannels.FACE), o.getString("topic").take(120),
            StudioIdeas.Format.entries.firstOrNull { it.name == o.optString("f") } ?: StudioIdeas.Format.SHORT, o.optBoolean("done"), o.optBoolean("remind", true), o.optBoolean("notified"))
    } catch (_: Exception) { null }
    fun encode(l: List<Item>): String = JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()
    fun decode(s: String?): List<Item> = try { JSONArray(s ?: "[]").let { a -> (0 until a.length()).mapNotNull { fromJson(a.getJSONObject(it)) } } } catch (_: Exception) { emptyList() }

    private fun cal(tz: TimeZone, ms: Long) = Calendar.getInstance(tz, Locale.US).apply { timeInMillis = ms }
    fun dayKey(ms: Long, tz: TimeZone): String = VideoNudge.dayKey(ms, tz)
    fun at(day: String, minute: Int, tz: TimeZone): Long {
        val p = day.split('-').map { it.toInt() }
        return Calendar.getInstance(tz, Locale.US).apply { clear(); set(p[0], p[1] - 1, p[2], minute / 60, minute % 60, 0) }.timeInMillis
    }
    /** Monday of the week containing [ms]. */
    fun weekStart(ms: Long, tz: TimeZone): String {
        val c = cal(tz, ms); val dow = c.get(Calendar.DAY_OF_WEEK); val back = (dow + 5) % 7
        c.add(Calendar.DAY_OF_YEAR, -back); return dayKey(c.timeInMillis, tz)
    }
    fun weekDays(startDay: String, tz: TimeZone): List<String> { val base = at(startDay, 12 * 60, tz); return (0 until 7).map { dayKey(base + it * 86_400_000L, tz) } }
    fun label(day: String, tz: TimeZone): String = SimpleDateFormat("EEE d MMM", Locale.ENGLISH).apply { timeZone = tz }.format(at(day, 12 * 60, tz))
    fun week(items: List<Item>, startDay: String, tz: TimeZone): List<Pair<String, List<Item>>> =
        weekDays(startDay, tz).map { d -> d to items.filter { it.day == d }.sortedBy { it.timeMin } }

    /** Planned item → reminder: due when its time passed, not done, reminder on, not yet notified. */
    fun due(items: List<Item>, now: Long, tz: TimeZone): List<Item> = items.filter { it.remind && !it.done && !it.notified && now >= at(it.day, it.timeMin, tz) && now - at(it.day, it.timeMin, tz) < 12 * 3_600_000L }
    fun markNotified(items: List<Item>, ids: Set<String>) = items.map { if (it.id in ids) it.copy(notified = true) else it }
    fun markDone(items: List<Item>, id: String) = items.map { if (it.id == id) it.copy(done = true) else it }
    fun todayPlan(items: List<Item>, now: Long, tz: TimeZone): Item? = items.filter { it.day == dayKey(now, tz) && !it.done }.minByOrNull { it.timeMin }
    fun prune(items: List<Item>, now: Long, tz: TimeZone): List<Item> { val keep = dayKey(now - 35 * 86_400_000L, tz); return items.filter { it.day >= keep }.takeLast(200) }

    /** Fill the empty days of a week from ideas (one per day at [timeMin], or only on [days] = Calendar.DAY_OF_WEEK values). */
    fun autoPlan(items: List<Item>, ideas: List<StudioIdeas.Idea>, startDay: String, tz: TimeZone, timeMin: Int, days: Set<Int>, idGen: (Int) -> String): List<Item> {
        val out = items.toMutableList(); var k = 0
        for (d in weekDays(startDay, tz)) {
            val dow = cal(tz, at(d, 12 * 60, tz)).get(Calendar.DAY_OF_WEEK)
            if (days.isNotEmpty() && dow !in days) continue
            if (out.any { it.day == d }) continue
            val idea = ideas.getOrNull(k) ?: break
            out.add(Item(idGen(k), d, timeMin, idea.channelId, idea.topic, idea.format)); k++
        }
        return out
    }
}

// ===================================================================== B6. comment reply helper
object StudioReplies {
    private val TECH_TERMS = setOf("python", "javascript", "react", "html", "css", "termux", "git", "github", "pydroid", "acode", "java", "kotlin", "sql", "flutter", "node",
        "api", "ai", "gemini", "chatgpt", "website", "dsa", "linux", "flexbox", "arduino", "esp32", "excel", "c++", "typescript", "django", "flask", "firebase", "app")
    enum class Kind { QUESTION, PRAISE, CRITICISM, REQUEST, SPAM, OTHER }
    fun kind(c: String): Kind {
        val t = c.lowercase(Locale.ROOT)
        return when {
            Regex("https?://|t\\.me/|whatsapp me|dm me for|earn \\$|crypto profit|sub4sub|check my channel").containsMatchIn(t) -> Kind.SPAM
            Regex("\\b(?:please make|make a video|video banao|video bana do|next video|ispe video|pe video|tutorial on|can you make|banao na)\\b").containsMatchIn(t) -> Kind.REQUEST
            t.contains('?') || Regex("^(?:how|what|why|which|can|kaise|kya|kaunsa|kyu|kyun|konsa)\\b|\\b(?:kaise|kya|kaunsa|kyu|kyun|konsa|how to)\\b").containsMatchIn(t) -> Kind.QUESTION
            Regex("\\b(?:bakwas|fake|useless|worst|boring|clickbait|galat|wrong|bad video|not working|kaam nahi)\\b").containsMatchIn(t) -> Kind.CRITICISM
            Regex("\\b(?:great|awesome|amazing|nice|love|best|helpful|thanks|thank you|mast|badhiya|zabardast|op|superb|bhai op|kamaal|shandaar)\\b|🔥|❤️|👍").containsMatchIn(t) -> Kind.PRAISE
            else -> Kind.OTHER
        }
    }
    /** 3 reply drafts in his style (friendly "bhai", short, one emoji). English comment → English drafts. */
    fun drafts(comment: String, ch: StudioChannels.Channel): List<String> {
        val en = StudioLang.looksEnglish(comment) && StudioLang.words(comment).size >= 3
        val topic = StudioIdeas.keys(comment).firstOrNull { it in TECH_TERMS }?.replaceFirstChar { it.uppercase(Locale.ROOT) } ?: if (en) "this" else "is topic"
        return when (kind(comment)) {
            Kind.QUESTION -> if (en) listOf("Great question! Short answer: try it step by step on your phone — I'll make a quick video on $topic soon 🙌",
                "Thanks for asking! Check the steps in the video again and tell me where you got stuck 👇", "Good one! Pinning this — full answer coming in my next Short on $topic 🔥")
                else listOf("Badhiya sawaal bhai! Short mein: phone pe step by step try karo — $topic pe jaldi ek video laata hoon 🙌",
                "Thanks bhai! Video ke steps dobara dekho, aur batao kahan atak rahe ho 👇", "Sahi pakda! Ye comment pin kar raha hoon — next Short isi pe 🔥")
            Kind.PRAISE -> if (en) listOf("Thank you so much! 🙏 More phone coding tips coming every week.", "Means a lot! ❤️ Which topic should I cover next?", "Glad it helped! Share it with a friend who's learning to code 🔥")
                else listOf("Thank you bhai! 🙏 Aise hi aur phone coding tips aate rahenge.", "Dil se shukriya ❤️ Batao next kis topic pe video chahiye?", "Khushi hui ki kaam aaya! Kisi coding wale dost ko bhi bhejo 🔥")
            Kind.REQUEST -> if (en) listOf("Noted! Adding $topic to my content list 📝", "Great idea — $topic video coming soon. Stay tuned 🔔", "Love this suggestion! Want it as a Short or a full tutorial?")
                else listOf("Note kar liya bhai! $topic list mein add 📝", "Mast idea — $topic pe video jaldi aayega, bell daba ke rakho 🔔", "Badhiya suggestion! Short chahiye ya full tutorial?")
            Kind.CRITICISM -> if (en) listOf("Thanks for the honest feedback 🙏 What exactly didn't work for you? I'll help.", "Fair point — I'll make it clearer in the next video.", "Sorry it didn't work! Tell me your phone and the error, I'll check 👍")
                else listOf("Honest feedback ke liye thanks bhai 🙏 Batao kya kaam nahi kiya, main help karta hoon.", "Point sahi hai — next video mein aur clear samjhaunga.", "Sorry bhai! Apna phone aur error batao, main check karta hoon 👍")
            Kind.SPAM -> listOf("(Spam lag raha hai — reply mat karo, YouTube Studio mein hide/remove kar do.)", "(Link wala comment: safe nahi, reply skip karo.)", "(Ignore + report as spam best hai.)")
            Kind.OTHER -> if (en) listOf("Thanks for watching! 🙌", "Appreciate you being here! More coming soon 🔥", "Thanks! Tell me what you want to learn next 👇")
                else listOf("Dekhne ke liye thanks bhai! 🙌", "Saath bane raho, aur bhi aa raha hai 🔥", "Thanks! Batao next kya seekhna hai 👇")
        }.map { it.take(280) }
    }
    fun aiPrompt(comment: String, ch: StudioChannels.Channel) = "You are Friday drafting replies for creator Nishant (${ch.handle}, ${ch.tone}). Comment: \"${comment.take(500)}\". " +
        "Write 3 short reply drafts in his style (friendly, 'bhai' if Hinglish, max 1 emoji, no false promises, no links). Reply in the comment's language (English comment → English). Return ONLY a JSON array of 3 strings."
    fun mergeAi(local: List<String>, json: String): List<String> = try {
        val a = JSONArray(json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val l = (0 until a.length()).mapNotNull { a.optString(it).trim().takeIf { s -> s.isNotBlank() && !s.contains("http") }?.take(280) }
        if (l.size >= 3) l.take(3) else local
    } catch (_: Exception) { local }
}

// ===================================================================== voice commands for the studio
object StudioCommands {
    sealed class Op { object Ideas : Op(); object Trends : Op(); data class Pack(val topic: String) : Op(); data class Insta(val topic: String, val carousel: Boolean) : Op()
        data class Reply(val comment: String) : Op(); object Calendar : Op(); object Home : Op() }
    private fun norm(t: String) = t.trim().replace(Regex("^(?:(?:hey|ok|oye)\\s+)?(?:friday|fryday|jarvis|edith)[\\s,:!.-]+", RegexOption.IGNORE_CASE), "").trim()
    // v1.59 trend radar + reel ideas phrases (Hinglish / Hindi / English + STT slips); music, wallpaper, video play stay with their owners
    private val TREND = Regex("\\btrend radar\\b|\\b(?:kya|kaun ?sa|kaunsi|kya kya|what(?:'s| is)?|which)\\b.*\\b(?:trend|trends|trending|trnd|tranding|trand|viral)\\b|\\b(?:trend|trends|trending|tranding|trand)\\b.*\\b(?:kya hai|kya ho raha|ho raha|chal raha|chal rahe|batao|bata|dikhao|list)\\b|\\b(?:coding|ai|tech|programming|developer)\\b.*\\b(?:trends|trending|tranding)\\b|ट्रेंड|ट्रेंडिंग")
    private val TREND_NOT = Regex("\\b(?:gaana|gaane|gana|gane|song|songs|music|bajao|baja|chala|chalao|play|wallpaper|news sunao|movie|movies|film)\\b")
    private val REEL_IDEAS = Regex("\\b(?:reel|reels|content|insta|instagram|video)\\b.*\\b(?:ideas?|aidea|idia)\\b.*\\b(?:do|de|batao|bata|chahiye|chaiye|dikhao|suggest|give)\\b|\\b(?:\\d|paanch|panch|five)\\s+(?:reel|video|content)\\s+(?:ideas?|idia)\\b|\\bidea engine\\b|\\bkya (?:reel|video) (?:banau|banaun|banaye|banayein|post karu|daalu)\\b")
    fun match(text: String): Op? {
        val t = norm(text); val l = t.lowercase(Locale.ROOT).replace(Regex("[,!.?]"), " ").replace(Regex("\\s+"), " ").trim()
        fun after(): String = t.substringAfter(':', "").trim().ifBlank {
            Regex("(?i)(?:pack|carousel|reel|post)\\s+(?:bana(?:o|do|de)?|banao|create|do)?\\s*(?:on|for|about|pe|par)?\\s*(.+)$").find(t)?.groupValues?.get(1)?.trim()?.takeIf { it.split(' ').size <= 8 && !Regex("(?i)^(?:bana|banao|do|de|kar)$").matches(it) } ?: "" }
        return when {
            Regex("^(?:creator studio|content studio|friday studio|studio)(?: kholo| dikhao| open)?$").matches(l) -> Op.Home
            Regex("^(?:content calendar|calendar|video calendar|posting calendar|hafte ka plan|weekly plan)(?: kholo| dikhao| banao| open)?$").matches(l) -> Op.Calendar
            Regex("\\bcomment\\b.*\\b(?:reply|jawab)\\b|\\b(?:reply|jawab)\\b.*\\bcomment\\b").containsMatchIn(l) -> Op.Reply(t.substringAfter(':', "").trim())
            Regex("\\b(?:insta|instagram)\\b.*\\b(?:carousel|pack|post|reel)\\b|\\bcarousel\\b").containsMatchIn(l) -> Op.Insta(after().ifBlank { if (l.contains("carousel")) CarouselPlan.topic(t) else "" }, l.contains("carousel"))
            TREND.containsMatchIn(l) && !TREND_NOT.containsMatchIn(l) -> Op.Trends   // v1.59 trend radar
            Regex("\\bvideo pack\\b|\\bpack bana|\\bvideo ka pack\\b").containsMatchIn(l) -> Op.Pack(after())
            Regex("^(?:aaj ka |aj ka |aaj ke liye )?(?:video |content |reel )?(?:idea|ideas|topic)(?:s)? (?:do|de|batao|chahiye|dikhao)$|^(?:aaj|aj) (?:kya|kaunsa) video banau?n?$|^(?:aaj ka|aj ka) video idea$").matches(l) || REEL_IDEAS.containsMatchIn(l) -> Op.Ideas
            else -> null
        }
    }
}
