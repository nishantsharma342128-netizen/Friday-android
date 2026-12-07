package com.nishant.jarvis

import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * v1.52 — FRIDAY "Viral Bright" / "Viral Dark" presets + online stock clips, from the style study of the 6 creators he
 * likes (38 reels, style_profiles/combined.json: sheexplainsmoney, prernagupta, ritikaignites = bright & warm;
 * vishalraheja, easeyourfinances, the.collab.guy = dark & cinematic). His words (Nov 1, 11:16 AM): "Bs isne dekh le aur
 * aise hi auto editor bna de"; (11:23 AM) "online jo stock clips hoti hai unko use kar sake aur khud se cards bna ke".
 *
 *  - [ViralPreset]: preset params (Creator Reel stays the default and unchanged).
 *  - [KeywordPager] + [NumberHighlighter]: 1–3 big keywords (yellow / gold) over a small white sub-line, ₹ / % on a black
 *    box, red = bad words, green = good words.
 *  - [ViralBeats]: a beat every ~3 s, a 1.2x zoom punch on ~1 in 5 talking-head cuts, the slow push-in stays.
 *  - [StockKeywords]: transcript (English + Hinglish) → English stock queries (paisa → money, server → server room …).
 *  - [StockNet]: Pixabay (his own key) → Wikimedia Commons (no key) → painted v1.51 coding cards; pure parsers, HTTP behind
 *    an interface (mocked in tests). The key never appears in a report: [StockNet.redact].
 *  - [ViralLayout]: B-roll in a split-top band (15 %.. above his head) or a PiP box beside him, never over the face;
 *    labels / questions only in the 15–35 % band, never above 15 %.
 *  - [ViralBuild]: the post-pass on a Creator Reel EDL (stock slots, "A vs B" card, "Comment KEYWORD" + Follow end, sparse SFX).
 * Pure Kotlin (V152Test).
 */
object V152 {
    const val VERSION_CODE = 58
    const val VERSION_NAME = "1.52"
    const val STOCK_MODE = "vstock"
    const val STOCK_PREFIX = "stock:"
    const val CARD_VS = "vs"
    const val CARD_CTA = "vcta"
    const val YELLOW = 0xFFFAE206.toInt()
    const val GOLD = 0xFFFBE556.toInt()
    const val GOLD_DARK = 0xFFC99A3E.toInt()
    const val RED = 0xFFE53935.toInt()
    const val GREEN = 0xFF2EBD4E.toInt()
    const val FOLLOW_BLUE = 0xFF0095F6.toInt()

    /** "stock:<english query>|<painted fallback query>" */
    fun stockQuery(q: String, fallback: String) = "$STOCK_PREFIX$q|$fallback"
    fun queryOf(slot: BrollSlot): String = slot.query.removePrefix(STOCK_PREFIX).substringBefore('|')
    fun fallbackOf(slot: BrollSlot): BrollSlot = BrollSlot(slot.t, slot.dur, slot.query.substringAfter('|', AutoBroll.PREFIX + "CODE:"), AutoBroll.MODE)
}

// ====================================================================== 1. presets
object ViralPreset {
    enum class Id(val key: String, val label: String, val emoji: String) {
        CREATOR_REEL("reel", "Creator Reel", "🎬"), VIRAL_BRIGHT("bright", "Viral Bright", "☀️"), VIRAL_DARK("dark", "Viral Dark", "🌙");
        companion object { fun of(k: String?): Id = values().firstOrNull { it.key == k?.lowercase()?.trim() } ?: CREATOR_REEL }
    }

    data class Params(
        val id: Id,
        val capY: Float = 0.63f,            // chest height (combined median 63 %)
        val keySizePctW: Float = 0.08f,     // keyword cap height ≈ 8 % of the width
        val subSizePctW: Float = 0.045f,
        val keyColor: Int = V152.YELLOW,
        val keyColor2: Int = V152.YELLOW,   // gradient end (gold on Dark)
        val subColor: Int = 0xFFFFFFFF.toInt(),
        val beatMs: Long = 3000,
        val punchEvery: Int = 5,
        val punchScale: Float = 1.2f,
        val brollMinPct: Float = 0.40f,
        val brollMaxPct: Float = 0.65f,
        val splitTopH: Float = 0.36f,       // B-roll band height (33–40 %)
        val musicLevel: Float = 0.8f,       // −30 LUFS base × 0.8 ≈ −32 LUFS = 18 dB under a −14 voice
        val sfxGapMs: Long = 6000,
        val maxStock: Int = 6,
        val stockMinMs: Long = 1500,
        val stockMaxMs: Long = 3000,
        val labelTop: Float = 0.15f,
        val labelBottom: Float = 0.35f,
        /** Overlay vignette alpha at the edges (0 = none); Dark = low-key cinematic look. */
        val vignette: Int = 0,
        /** Colour numbers (V148Enhance) from the profiles' fridayHint (sat / contrast / warmth). */
        val brightness: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f, val warmth: Float = 0f, val shadows: Float = 0f,
    )

    val BRIGHT = Params(Id.VIRAL_BRIGHT, keyColor = V152.YELLOW, keyColor2 = 0xFFF4BE0B.toInt(), musicLevel = 0.85f, vignette = 0,
        brightness = 0.06f, contrast = 0.07f, saturation = 0.08f, warmth = 0.22f, shadows = 0.08f)
    val DARK = Params(Id.VIRAL_DARK, keyColor = V152.GOLD, keyColor2 = V152.GOLD_DARK, musicLevel = 0.75f, vignette = 0x8C,
        brightness = -0.10f, contrast = 0.05f, saturation = -0.04f, warmth = 0.04f, shadows = -0.18f)

    fun isOn(o: ProOptions) = CreatorReel.isOn(o) && (o.viral == Id.VIRAL_BRIGHT.key || o.viral == Id.VIRAL_DARK.key)
    fun of(o: ProOptions): Id = if (!CreatorReel.isOn(o)) Id.CREATOR_REEL else Id.of(o.viral)
    fun params(id: Id): Params = when (id) { Id.VIRAL_DARK -> DARK; else -> BRIGHT }
    fun params(o: ProOptions): Params = params(of(o))

    fun enhanceJson(p: Params): String = V148Enhance.Settings(on = true, auto = false, analysed = true, brightness = p.brightness, contrast = p.contrast,
        saturation = p.saturation, warmth = p.warmth, shadows = p.shadows).encode()

    /**
     * The preset on top of the Creator Reel look (his trims / hook / clips / timeline edits are kept). Creator Reel = the
     * v1.51 options exactly (viral = null). His own colour settings (Video Enhancer ON) win over the preset grade.
     */
    fun options(base: ProOptions, id: Id): ProOptions {
        val reel = CreatorReel.options(base).copy(viral = null)
        if (id == Id.CREATOR_REEL) return reel.copy(enhance = base.enhance?.takeIf { !isPresetEnhance(it) })
        val p = params(id)
        val own = base.enhance?.takeIf { !isPresetEnhance(it) && V148Enhance.Settings.decode(it).on }
        return reel.copy(viral = id.key, styleName = id.label, capY = p.capY, capWords = 5, capCase = "sentence", accent = p.keyColor, accent2 = p.keyColor2,
            musicLevel = p.musicLevel, stockOptIn = base.stockOptIn || base.viral == null, autoBroll = true, grade = "none",
            enhance = own ?: enhanceJson(p), sfxDensity = 0.4f)
    }

    private fun isPresetEnhance(json: String) = json == enhanceJson(BRIGHT) || json == enhanceJson(DARK)
}

// ====================================================================== 2. numbers + good / bad words + keyword pages
object NumberHighlighter {
    data class Hit(val from: Int, val to: Int, val text: String)

    private val NUM = Regex("^(₹|rs\\.?|inr)?(\\d[\\d,]*(\\.\\d+)?)(%|k|l|cr|lakh|crore|x)?$", RegexOption.IGNORE_CASE)
    private val UNIT = linkedMapOf("percent" to "%", "pratishat" to "%", "%" to "%", "lakh" to " LAKH", "lac" to " LAKH", "lakhs" to " LAKH",
        "crore" to " CRORE", "cr" to " CR", "hazaar" to "K", "hazar" to "K", "thousand" to "K", "k" to "K", "million" to "M")
    private val RUPEE = setOf("rupaye", "rupay", "rupees", "rupee", "rs", "₹", "inr", "rupiya", "rupaiye", "rupya")

    private fun low(s: String) = s.lowercase().trim().trim('.', ',', '!', '?', ':', ';', '"', '\'')
    fun isNumber(tok: String) = NUM.matches(low(tok))

    /** Numbers in a token list with their ₹ / unit neighbours merged ("500 rupaye" → ₹500, "50 percent" → 50%, "1 lakh" → 1 LAKH). */
    fun find(tokens: List<String>): List<Hit> {
        val out = ArrayList<Hit>()
        var i = 0
        while (i < tokens.size) {
            val m = NUM.matchEntire(low(tokens[i]))
            if (m == null) { i++; continue }
            var from = i; var to = i
            var rupee = m.groupValues[1].isNotEmpty() || (i > 0 && low(tokens[i - 1]) in RUPEE).also { if (it) from = i - 1 }
            var unit = when (m.groupValues[4].lowercase()) { "%" -> "%"; "k" -> "K"; "l", "lakh" -> " LAKH"; "cr", "crore" -> " CRORE"; "x" -> "X"; else -> "" }
            if (unit.isEmpty() && i + 1 < tokens.size) UNIT[low(tokens[i + 1])]?.let { unit = it; to = i + 1 }
            if (!rupee && to + 1 < tokens.size && low(tokens[to + 1]) in RUPEE) { rupee = true; to += 1 }
            val text = (if (rupee) "₹" else "") + m.groupValues[2] + unit
            out.add(Hit(from, to, text.uppercase()))
            i = to + 1
        }
        return out
    }
}

object ToneWords {
    enum class Tone { KEY, NUMBER, GOOD, BAD }
    val BAD = setOf("loss", "nuksan", "nuksaan", "galti", "galat", "mistake", "mistakes", "wrong", "dead", "khatam", "debt", "karza", "karz", "scam", "fraud",
        "risk", "bad", "bura", "fail", "fake", "waste", "barbaad", "barbad", "mehenga", "expensive", "problem", "danger", "never", "kabhi", "trap", "loot", "dhokha", "tax")
    val GOOD = setOf("profit", "fayda", "faayda", "growth", "save", "bachat", "bachao", "earn", "kamai", "kamao", "free", "best", "alive", "zinda", "sahi", "right",
        "success", "future", "rich", "amir", "easy", "aasan", "double", "win", "jeet", "safe", "skill", "smart", "high", "income")
    fun of(norm: String): Tone = when (norm) { in BAD -> Tone.BAD; in GOOD -> Tone.GOOD; else -> Tone.KEY }
}

object KeywordPager {
    /** Hinglish glue words the stopword list lets through — never the BIG keyword ("LEKIN", "SAKTA", "ZAROOR"). */
    val WEAK = setOf("lekin", "dekho", "dekh", "sakta", "sakte", "sakti", "kar", "karna", "karo", "karke", "kiya", "diya", "dena", "lena", "hai", "hain", "hoga", "hogi",
        "raha", "rahe", "rahi", "zaroor", "bhi", "bas", "abhi", "tak", "yahi", "wahi", "aap", "aapko", "tum", "tumhe", "tumko", "mein", "main", "toh", "agar", "phir", "par",
        "pareshan", "bahut", "saare", "saari", "yaani", "matlab", "chahte", "chahiye", "wala", "wali", "wale", "kuch", "sab", "bilkul", "batata", "bata", "bataunga", "dunga", "ho", "chuka",
        "hua", "hui", "gaya", "gayi", "kaise", "kya", "kyun", "ke", "ki", "ka", "ko", "se", "ne", "uska", "uski", "unka", "iska", "isko", "usko", "banane", "banana", "padega", "liye",
        "bana", "banta", "banti", "batata", "batati", "de", "dega", "degi", "denge", "liya", "hi", "to", "aur", "ab", "ye", "yeh", "wo", "woh", "is", "us", "un", "in", "jo", "jab",
        "tumhe", "hum", "hame", "humein", "mujhe", "apna", "apni", "apne", "koi", "kisi", "sakta", "sakenge", "lena", "laga", "lagta", "hota", "hoti", "hote", "tha", "thi", "the")
    fun topic(n: String) = StockKeywords.MAP.any { n in it.first } || AutoBroll.kindFor(listOf(n)) != null
    /** [plain] = no strong word on this line (only glue words): the short line itself in white, no yellow keyword. */
    data class KwPage(val s: Long, val e: Long, val key: String, val sub: String, val tone: ToneWords.Tone, val keyIdx: List<Int>, val plain: Boolean = false)

    private fun clean(s: String) = CaptionFit.roman(s).replace(Regex("[^\\p{L}\\p{N}\\p{M}₹%?'.,]"), "").trim('.', ',')

    /** One caption line → 1–3 big key words (numbers first, then emphasis / good-bad / longest content words) + the rest as a small sub-line. */
    fun split(pg: CapPage): KwPage? {
        val toks = pg.words.map { clean(it.text) }
        if (toks.all { it.isEmpty() }) return null
        val norms = toks.map { Stopwords.norm(it) }
        val nums = NumberHighlighter.find(toks)
        val keyIdx: List<Int>
        val key: String
        var tone: ToneWords.Tone
        if (nums.isNotEmpty()) {
            val h = nums.first()
            keyIdx = (h.from..h.to).toList(); key = h.text; tone = ToneWords.Tone.NUMBER
        } else {
            val content = toks.indices.filter { toks[it].isNotEmpty() && Stopwords.isContent(norms[it]) && norms[it] !in WEAK }
            if (content.isEmpty()) {
                // only glue words ("kar de dega", "tumhe bhi bahut"): show the short line itself, white, no fake keyword
                val idx = toks.indices.filter { toks[it].isNotEmpty() }.take(3)
                val rest = toks.indices.filter { it !in idx && toks[it].isNotEmpty() }.joinToString(" ") { toks[it].lowercase() }
                return KwPage(pg.s, pg.e, idx.joinToString(" ") { toks[it] }.uppercase(), rest.take(34).replaceFirstChar { it.uppercase() }, ToneWords.Tone.KEY, idx, plain = true)
            }
            val n = ((content.size + 1) / 2).coerceIn(1, 3)
            val pool = if (content.isNotEmpty()) content else toks.indices.filter { toks[it].isNotEmpty() }
            fun score(i: Int) = (if (pg.words[i].emph) 3f else 0f) + (if (ToneWords.of(norms[i]) != ToneWords.Tone.KEY) 2f else 0f) + toks[i].length * 0.1f - i * 0.01f +
                (if (KeywordPager.topic(norms[i])) 3f else 0f) + (if (toks[i].length >= 2 && toks[i].all { !it.isLetter() || it.isUpperCase() }) 2f else 0f) - (if (norms[i] in WEAK) 4f else 0f)
            keyIdx = pool.sortedByDescending { score(it) }.take(if (content.isEmpty()) 1 else n).sorted()
            key = keyIdx.joinToString(" ") { toks[it] }.uppercase()
            val tones = keyIdx.map { ToneWords.of(norms[it]) }
            tone = when { ToneWords.Tone.BAD in tones -> ToneWords.Tone.BAD; ToneWords.Tone.GOOD in tones -> ToneWords.Tone.GOOD; else -> ToneWords.Tone.KEY }
        }
        var sub = toks.indices.filter { it !in keyIdx && toks[it].isNotEmpty() }.joinToString(" ") { toks[it].lowercase() }
        if (sub.length > 34) sub = sub.take(34).substringBeforeLast(' ') + "…"
        if (sub.isNotEmpty()) sub = sub.replaceFirstChar { it.uppercase() }
        return KwPage(pg.s, pg.e, key, sub, tone, keyIdx)
    }

    fun pages(pages: List<CapPage>): List<KwPage> = pages.mapNotNull { split(it) }

    fun colorOf(tone: ToneWords.Tone, p: ViralPreset.Params): Int = when (tone) {
        ToneWords.Tone.BAD -> V152.RED; ToneWords.Tone.GOOD -> V152.GREEN; else -> p.keyColor }
}

// ====================================================================== 3. beats: ~3 s, 1.2x punch on 1 in 5 cuts
object ViralBeats {
    fun shots(map: ProMap, face: NBox?, p: ViralPreset.Params): List<Shot> {
        val base = CreatorReel.shots(map, face)
        if (base.isEmpty()) return base
        val wide = base.minOf { it.scale }
        val close = wide * 1.08f
        val split = ArrayList<Shot>()
        for (sh in base) {
            val len = sh.e - sh.s
            if (len <= p.beatMs * 1.15f) { split.add(sh); continue }
            val n = ceil(len / p.beatMs.toDouble()).toInt().coerceAtLeast(2)
            for (k in 0 until n) {
                val s = sh.s + len * k / n; val e = sh.s + len * (k + 1) / n
                val sc = if (k == 0) sh.scale else if ((split.lastOrNull()?.scale ?: wide) > wide + 0.001f) wide else close
                split.add(Shot(s, e, sc))
            }
        }
        // a zoom punch (1.2x of the wide framing) on every [punchEvery]-th talking-head cut that is long enough to read
        return split.mapIndexed { k, sh -> if (k % p.punchEvery == p.punchEvery - 1 && sh.e - sh.s >= 700) sh.copy(scale = (wide * p.punchScale).coerceAtMost(2.0f)) else sh }
    }

    /** Keyword punch-ins thinned to >= 5 s apart and away from a 1.2x punch shot (no double zoom). */
    fun punches(pun: List<Long>, shots: List<Shot>): List<Long> {
        val wide = shots.minOfOrNull { it.scale } ?: 1f
        val big = shots.filter { it.scale >= wide * 1.15f }
        val out = ArrayList<Long>()
        for (t in pun.sorted()) if ((out.isEmpty() || t - out.last() >= 5000) && big.none { t >= it.s - 400 && t < it.e + 400 }) out.add(t)
        return out
    }

    /** Every visual beat: shot changes, punches, B-roll / card in & out. */
    fun beats(e: ProEdl): List<Long> = (e.shots.map { it.s } + e.punches + e.broll.flatMap { listOf(it.t, it.t + it.dur) } + e.cards.flatMap { listOf(it.t, it.t + it.dur) } + listOf(0L, e.mainMs))
        .filter { it in 0..e.mainMs }.distinct().sorted()

    fun maxGap(e: ProEdl): Long { val b = beats(e); return (1 until b.size).maxOfOrNull { b[it] - b[it - 1] } ?: 0L }
}

// ====================================================================== 4. stock keywords (English + Hinglish)
object StockKeywords {
    /** spoken token → English stock query. First match in time wins. */
    val MAP: List<Pair<Set<String>, String>> = listOf(
        setOf("paisa", "paise", "paison", "money", "rupaye", "rupees", "cash", "salary", "kamai", "kamao", "income", "earn", "earning", "amir", "rich") to "money",
        setOf("bank", "banks", "loan", "emi", "account", "atm", "credit", "card") to "bank",
        setOf("server", "servers", "backend", "cloud", "hosting", "deploy") to "server room",
        setOf("laptop", "computer", "pc", "macbook") to "laptop",
        setOf("coding", "code", "coder", "programming", "programmer", "developer", "developers", "javascript", "python", "html", "css") to "coding",
        setOf("database", "data", "sql", "mongodb") to "data center",
        setOf("website", "websites", "web", "internet", "online", "browser") to "internet",
        setOf("ai", "robot", "chatgpt", "gpt", "gemini", "automation", "machine") to "artificial intelligence",
        setOf("phone", "mobile", "smartphone", "app", "apps") to "smartphone",
        setOf("office", "job", "naukri", "kaam", "work", "company", "boss", "career") to "office work",
        setOf("business", "dukaan", "shop", "startup", "dhandha") to "business",
        setOf("stock", "stocks", "share", "shares", "market", "trading", "invest", "investment", "sip", "mutual") to "stock market",
        setOf("gold", "sona") to "gold",
        setOf("ghar", "house", "home", "flat", "rent", "kiraya") to "house",
        setOf("car", "gaadi", "gadi", "bike") to "car",
        setOf("padhai", "study", "college", "student", "students", "school", "exam", "seekhna", "seekho", "learn") to "students studying",
        setOf("time", "samay", "waqt", "ghadi", "clock", "deadline") to "clock",
        setOf("future", "growth", "badhna", "grow", "success") to "growth",
        setOf("team", "log", "logon", "people") to "people working",
        setOf("city", "shehar", "mumbai", "delhi", "bangalore") to "city",
        setOf("shopping", "kharidna", "buy", "kharid") to "shopping",
        setOf("travel", "ghumna", "trip", "flight") to "travel",
    )

    fun queryFor(token: String): String? { val n = Stopwords.norm(CaptionFit.roman(token)); return MAP.firstOrNull { n in it.first }?.second }

    /** The stock query spoken in [t0, t1) (output time), or null. */
    fun at(pages: List<CapPage>, t0: Long, t1: Long): String? =
        pages.flatMap { it.words }.filter { it.s >= t0 && it.s < t1 }.firstNotNullOfOrNull { queryFor(it.text) }
}

// ====================================================================== 5. stock providers (pure parse + fallback chain)
interface StockHttp {
    /** (HTTP code, body). Throws on network failure / timeout. */
    fun get(url: String, timeoutMs: Int): Pair<Int, String>
}

object StockNet {
    data class Clip(val url: String, val provider: String, val page: String, val license: String, val author: String,
                    val w: Int, val h: Int, val bytes: Long, val durS: Double, val ext: String)
    data class Find(val clip: Clip?, val provider: String, val reason: String)

    const val PIXABAY = "pixabay"
    const val WIKIMEDIA = "wikimedia"
    const val MAX_CLIP_BYTES = 8L shl 20        // mobile data: one clip <= 8 MB
    const val MAX_TOTAL_BYTES = 30L shl 20      // all clips of one edit <= 30 MB
    const val API_TIMEOUT_MS = 8000
    const val UA = "Friday/1.52 (Android; Friday video editor)"

    fun pixabayUrl(key: String, q: String) = "https://pixabay.com/api/videos/?key=" + URLEncoder.encode(key, "UTF-8") +
        "&q=" + URLEncoder.encode(q, "UTF-8") + "&safesearch=true&per_page=10&video_type=film"

    fun wikimediaUrl(q: String) = "https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2&generator=search&gsrnamespace=6" +
        "&gsrsearch=" + URLEncoder.encode("$q filetype:video", "UTF-8") + "&gsrlimit=8&prop=videoinfo&viprop=url%7Csize%7Cmime%7Cderivatives%7Cextmetadata"

    /** Never let the key reach a report / log: the key itself and any key=… query value are masked. */
    fun redact(s: String?, key: String?): String {
        var out = s ?: ""
        if (!key.isNullOrBlank() && key.length >= 4) out = out.replace(key, "***")
        return out.replace(Regex("(?i)(key=)[^&\\s\"]+"), "$1***")
    }

    private fun fits(w: Int, h: Int) = w > 0 && h > 0 && max(w, h) <= 1280 && min(w, h) <= 720 && min(w, h) >= 240

    /** Pixabay /api/videos JSON → clips, best first: portrait first, then the smallest rendition ≤ 720p (≥ 360 short side), ≥ 2.5 s. */
    fun parsePixabay(json: String): List<Clip> {
        val hits = JSONObject(json).optJSONArray("hits") ?: return emptyList()
        val out = ArrayList<Pair<Float, Clip>>()
        for (i in 0 until hits.length()) {
            val h = hits.optJSONObject(i) ?: continue
            val dur = h.optDouble("duration", 0.0)
            if (dur < 2.5) continue
            val vids = h.optJSONObject("videos") ?: continue
            var best: Clip? = null; var bestScore = Float.MAX_VALUE
            for (name in listOf("tiny", "small", "medium", "large")) {
                val v = vids.optJSONObject(name) ?: continue
                val url = v.optString("url"); val w = v.optInt("width"); val hh = v.optInt("height"); val size = v.optLong("size", 0L)
                if (url.isBlank() || !fits(w, hh) || min(w, hh) < 360) continue
                if (size > MAX_CLIP_BYTES) continue
                val sc = abs(min(w, hh) - 540) / 100f + size / (4f * (1 shl 20))
                if (sc < bestScore) { bestScore = sc; best = Clip(url, PIXABAY, h.optString("pageURL"), "Pixabay Content License", h.optString("user"), w, hh, size, dur, "mp4") }
            }
            val b = best ?: continue
            out.add((bestScore + (if (b.h >= b.w) 0f else 3f) + i * 0.4f) to b)
        }
        return out.sortedBy { it.first }.map { it.second }
    }

    private fun strip(html: String) = html.replace(Regex("<[^>]*>"), "").replace("&amp;", "&").trim().take(60)

    /** Wikimedia Commons search (videoinfo + derivatives) → VP9 WebM renditions ≤ 720p (Android decodes WebM/VP9; Ogg Theora is skipped). */
    fun parseWikimedia(json: String, query: String = ""): List<Clip> {
        val qWords = query.lowercase().split(' ').filter { it.length > 2 }
        val pages = JSONObject(json).optJSONObject("query")?.optJSONArray("pages") ?: return emptyList()
        val out = ArrayList<Pair<Float, Clip>>()
        for (i in 0 until pages.length()) {
            val p = pages.optJSONObject(i) ?: continue
            val vi = p.optJSONArray("videoinfo")?.optJSONObject(0) ?: continue
            val dur = vi.optDouble("duration", 0.0)
            if (dur < 2.5 || dur > 180 || vi.optInt("width") <= 0) continue      // films / lectures: too big for 3 s of B-roll
            val title = p.optString("title").lowercase()
            val onTopic = qWords.isNotEmpty() && qWords.all { title.contains(it) }
            val ow = vi.optInt("width"); val oh = vi.optInt("height"); val osize = vi.optLong("size", 0L)
            val meta = vi.optJSONObject("extmetadata")
            val lic = meta?.optJSONObject("LicenseShortName")?.optString("value")?.let { strip(it) }?.ifBlank { null } ?: "see Commons page"
            val author = meta?.optJSONObject("Artist")?.optString("value")?.let { strip(it) } ?: ""
            val page = vi.optString("descriptionurl").ifBlank { "https://commons.wikimedia.org/wiki/" + p.optString("title").replace(' ', '_') }
            var best: Clip? = null; var bestScore = Float.MAX_VALUE
            val ders = vi.optJSONArray("derivatives")
            val cands = ArrayList<Triple<String, Int, Int>>()
            if (ders != null) for (k in 0 until ders.length()) {
                val d = ders.optJSONObject(k) ?: continue
                if (!d.optString("type").startsWith("video/webm")) continue
                cands.add(Triple(d.optString("src"), d.optInt("width"), d.optInt("height")))
            }
            if (vi.optString("mime") == "video/webm") cands.add(Triple(vi.optString("url"), ow, oh))
            for ((src, w, h) in cands) {
                if (src.isBlank() || !fits(w, h)) continue
                val est = if (ow > 0 && oh > 0 && osize > 0) (osize * (w.toLong() * h) / (ow.toLong() * oh)).coerceAtLeast(1L) else 0L
                if (est > MAX_CLIP_BYTES) continue
                val sc = abs(min(w, h) - 480) / 100f
                if (sc < bestScore) { bestScore = sc; best = Clip(src, WIKIMEDIA, page, lic, author, w, h, est, dur, "webm") }
            }
            val b = best ?: continue
            out.add((bestScore + (if (b.h >= b.w) 0f else 1.5f) + i * 0.3f + (dur / 60.0).toFloat() - (if (onTopic) 2f else 0f)) to b)
        }
        return out.sortedBy { it.first }.map { it.second }
    }

    /**
     * Pixabay (his key) → Wikimedia Commons (no key). [Find.reason] says why a provider was skipped / failed (key redacted);
     * clip = null → the caller paints a v1.51 card instead.
     */
    fun find(query: String, pixabayKey: String?, http: StockHttp, skip: Set<String> = emptySet()): Find {
        val why = ArrayList<String>()
        if (pixabayKey.isNullOrBlank()) why.add("Pixabay key nahi")
        else try {
            val (code, body) = http.get(pixabayUrl(pixabayKey, query), API_TIMEOUT_MS)
            if (code == 200) parsePixabay(body).firstOrNull { it.url !in skip }?.let { return Find(it, PIXABAY, why.joinToString("; ")) } ?: why.add("Pixabay: \"$query\" nahi mila")
            else why.add(if (code == 400 || code == 401 || code == 403) "Pixabay key galat ($code)" else if (code == 429) "Pixabay limit (429)" else "Pixabay $code")
        } catch (e: Exception) { why.add("Pixabay " + redact(e.javaClass.simpleName, pixabayKey)) }
        try {
            val (code, body) = http.get(wikimediaUrl(query), API_TIMEOUT_MS)
            if (code == 200) parseWikimedia(body, query).firstOrNull { it.url !in skip }?.let { return Find(it, WIKIMEDIA, why.joinToString("; ")) } ?: why.add("Wikimedia: \"$query\" nahi mila")
            else why.add("Wikimedia $code")
        } catch (e: Exception) { why.add("Wikimedia " + e.javaClass.simpleName) }
        return Find(null, "", redact(why.joinToString("; "), pixabayKey))
    }
}

// ====================================================================== 6. placement (never over the face, never above 15 %)
object ViralLayout {
    const val TOP = 0.155f
    enum class Kind { SPLIT, PIP }
    data class Place(val kind: Kind, val box: NBox, val captionsOnTop: Boolean = false)

    /** Stock clip spot: split-top band (15 % → his padded head top, ≤ [splitH], ≥ 20 % tall), else the big-card spot. */
    fun stockSpot(face: NBox?, capY: Float, splitH: Float = 0.36f): BigCard.Spot? {
        val f = face?.let { CreatorReel.safeFace(it) }
        val bottom = min(TOP + splitH, f?.t ?: (TOP + splitH))
        if (bottom - TOP >= 0.20f) return BigCard.Spot(NBox(0f, TOP, 1f, bottom), false)
        return BigCard.spot(face, capY)
    }

    /** Stock clip: SPLIT = full-width top band; PIP = a big card box (≥ 45 % wide) beside / under him. Never over the face. */
    fun stock(face: NBox?, capY: Float, splitH: Float = 0.36f): Place? {
        val s = stockSpot(face, capY, splitH) ?: return null
        return if (s.box.l == 0f && s.box.r == 1f) Place(Kind.SPLIT, s.box) else Place(Kind.PIP, BigCard.rect(s), s.captionsOnTop)
    }

    /** "A vs B" card: the 15–35 % label band when it is free, else the big-card spot (captions on top). */
    fun vsSpot(face: NBox?, capY: Float): BigCard.Spot? = label(face)?.let { BigCard.Spot(it, false) } ?: BigCard.spot(face, capY)

    /** Labels / questions / "A vs B": only inside 15–35 % of the height, above his head or beside it; null = no room (skip it). */
    fun label(face: NBox?, top: Float = TOP, bottom: Float = 0.35f): NBox? {
        val f = face?.let { CreatorReel.safeFace(it) } ?: return NBox(0.06f, top, 0.94f, bottom)
        val above = NBox(0.06f, top, 0.94f, min(bottom, f.t))
        if (above.b - above.t >= 0.075f) return above
        val left = NBox(0.03f, top, f.l, bottom); val right = NBox(f.r, top, 0.97f, bottom)
        return listOf(left, right).filter { it.r - it.l >= 0.28f && !it.intersects(f) }.maxByOrNull { it.r - it.l }
    }
}

// ====================================================================== 7. the post-pass on a Creator Reel EDL
object ViralBuild {
    data class Vs(val t: Long, val a: String, val b: String)

    private val PAIRS = listOf("frontend" to "backend", "ai" to "human", "job" to "business", "naukri" to "business", "fd" to "sip", "saving" to "investing",
        "rent" to "buy", "old" to "new", "purana" to "naya", "free" to "paid", "loss" to "profit", "credit" to "debit", "android" to "ios", "salary" to "business")
    private val JOIN = setOf("vs", "versus", "ya", "or", "aur")

    /** "A vs B": an explicit "X vs/ya Y" between two content words, else a known pair (frontend / backend …) said within 6 s. */
    fun compare(pages: List<CapPage>, after: Long, before: Long): Vs? {
        val ws = pages.flatMap { it.words }.filter { it.s >= after && it.s < before }
        val n = ws.map { Stopwords.norm(CaptionFit.roman(it.text)) }.toMutableList()
        for (i in 0 until n.size - 1) if (n[i + 1] == "end" && (n[i] == "front" || n[i] == "back")) n[i] = n[i] + "end"    // "Front End" → frontend
        for (i in 1 until n.size - 1) if (n[i] in setOf("vs", "versus") && Stopwords.isContent(n[i - 1]) && Stopwords.isContent(n[i + 1]))
            return Vs(ws[i - 1].s, n[i - 1].uppercase(), n[i + 1].uppercase())
        for ((a, b) in PAIRS) {
            val ia = n.indexOfFirst { it == a }; if (ia < 0) continue
            val ib = n.indices.firstOrNull { n[it] == b && abs(ws[it].s - ws[ia].s) <= 10_000 } ?: continue
            val first = min(ia, ib)
            return Vs(ws[first].s, n[first].uppercase(), n[if (first == ia) ib else ia].uppercase())
        }
        return null
    }

    /** The "Comment KEYWORD" word: his most repeated topic word (≥ 4 letters, not a stopword / good-bad word), else the hook's longest word. */
    fun ctaWord(pages: List<CapPage>, hook: String?): String {
        val cnt = HashMap<String, Int>()
        for (w in pages.flatMap { it.words }) {
            val n = Stopwords.norm(CaptionFit.roman(w.text))
            if (n.length < 4 || !Stopwords.isContent(n) || n in CreatorReel.TOPIC_WORDS || ToneWords.of(n) != ToneWords.Tone.KEY || n.any { it.isDigit() }) continue
            cnt[n] = (cnt[n] ?: 0) + 1
        }
        // topic words (stock / card keywords: backend, website, money …) beat everyday words ("banana", "padega")
        fun topic(w: String) = StockKeywords.MAP.any { w in it.first } || AutoBroll.kindFor(listOf(w)) != null
        val best = cnt.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value + (if (topic(it.key)) 3 else 0) }.thenByDescending { it.key.length }).firstOrNull()
        if (best != null && (best.value >= 2 || topic(best.key))) return best.key.uppercase()
        return hook?.split(Regex("\\s+"))?.map { it.replace(Regex("[^\\p{L}\\p{N}]"), "") }?.maxByOrNull { it.length }?.uppercase()?.ifBlank { null } ?: "LINK"
    }

    fun coverage(e: ProEdl): Float = if (e.mainMs <= 0) 0f else
        (e.broll.sumOf { it.dur } + e.cards.filter { it.kind == V152.CARD_VS }.sumOf { it.dur }).toFloat() / e.mainMs

    /** Creator Reel EDL → the viral look: stock slots (with their painted fallback), "A vs B" card, CTA end, sparse SFX. */
    fun finish(e: ProEdl, stockOn: Boolean, planCta: String? = null): ProEdl {
        val p = ViralPreset.params(e.opt)
        val hookEnd = e.hook?.e ?: 0L
        val main = e.mainMs
        val cards = ArrayList<Card>()
        var broll = e.broll.toMutableList()
        // CTA: "Comment KEYWORD" + Follow in the last ~1.8 s
        if (main >= 6000) {
            val d = min(1800L, main - hookEnd - 500).coerceAtLeast(1000L)
            cards.add(Card(main - d, d, planCta?.takeIf { it.length >= 3 } ?: ctaWord(e.pages, e.hook?.text), "Follow", V152.CARD_CTA))
        }
        // "A vs B" (labels only in 15–35 %)
        compare(e.pages, hookEnd + 200, main - 3500)?.let { v ->
            val t = max(hookEnd + 200, v.t - 150)
            if (ViralLayout.vsSpot(e.face, e.layout.capY) != null) cards.add(Card(t, BigCard.CARD_MS, v.a, v.b, V152.CARD_VS))
        }
        fun clash(t: Long, d: Long) = cards.any { t < it.t + it.dur + 150 && it.t < t + d + 150 }
        broll = broll.filter { !clash(it.t, it.dur) }.toMutableList()
        // refill the face-only stretches the cards above freed / left (graphics 40–65 % of the time), ≥ 0.6 s of face between
        if (e.opt.autoBroll && e.opt.myClips.isEmpty() && e.broll.all { it.mode == AutoBroll.MODE || it.mode == V152.STOCK_MODE }) {
            val have = broll.toList()
            broll.addAll(AutoBroll.plan(e.pages, hookEnd, main, { t, d -> clash(t, d) || have.any { t < it.t + it.dur + 600 && it.t < t + d + 600 } }, BigCard.GAP_VIRAL_MS))
            broll.sortBy { it.t }
        }
        // stock clips on the painted card slots where he SAYS a stock word (max 6, 1.5–3 s each)
        if (stockOn) {
            var n = broll.count { it.mode == V152.STOCK_MODE }      // the director's stock lines count against the 6
            broll = broll.map { b ->
                if (n >= p.maxStock || b.mode != AutoBroll.MODE) b
                else StockKeywords.at(e.pages, b.t - 400, b.t + b.dur)?.let { q -> n++; BrollSlot(b.t, b.dur.coerceIn(p.stockMinMs, p.stockMaxMs), V152.stockQuery(q, b.query), V152.STOCK_MODE) } ?: b
            }.toMutableList()
        }
        val stickers = e.stickers.filter { s -> !clash(s.t, s.dur) }
        // sparse SFX: the hook hit, B-roll pops, the end click; anything else >= 6 s apart, 3 dB quieter
        val sfx = ArrayList<SfxCue>(); var last = -100_000L
        for (c in e.sfx.sortedBy { it.t }) {
            val keep = c.t <= hookEnd + 200 || c.name == "click" || broll.any { abs(it.t - c.t) < 120 }
            if (keep) { sfx.add(c); continue }
            if (c.t - last >= p.sfxGapMs) { sfx.add(c.copy(gainDb = c.gainDb - 3f)); last = c.t }
        }
        return e.copy(cards = cards.sortedBy { it.t }, broll = broll.sortedBy { it.t }, stickers = stickers, sfx = sfx.sortedBy { it.t })
    }

    /** Report lines (no key, no URL with a key). */
    fun report(e: ProEdl, used: List<StockNet.Clip>, fallbacks: List<String>): String {
        val id = ViralPreset.of(e.opt)
        val sb = StringBuilder("Preset: ").append(id.label)
        if (id == ViralPreset.Id.CREATOR_REEL) return sb.toString()
        val slots = e.broll.count { it.mode == V152.STOCK_MODE }
        sb.append(" | graphics + B-roll ").append((coverage(e) * 100).toInt()).append("% of time")
        sb.append("\nStock clips: ").append(used.size).append('/').append(max(slots, used.size + fallbacks.size))
        if (used.isNotEmpty()) sb.append(" (").append(used.groupBy { it.provider }.entries.joinToString(", ") { "${it.key} ${it.value.size}" }).append(")")
        if (used.isEmpty() && slots == 0) sb.append(" (no stock word in the transcript)")
        if (fallbacks.isNotEmpty()) sb.append("\nStock fallback → painted cards: ").append(fallbacks.distinct().take(3).joinToString("; "))
        if (used.isNotEmpty()) sb.append("\nStock license: ").append(used.distinctBy { it.page }.take(6).joinToString("; ") { "${it.provider}: ${it.license}${if (it.author.isNotBlank()) " by ${it.author}" else ""}" })
        return sb.toString()
    }
}

// ====================================================================== 8. the v1.51 burned-in check for keyword captions (no outline)
object ViralCheck {
    /** Fraction of the band in keyword colours (yellow / gold, red, green) or pure white — the viral captions have a soft shadow, no outline. */
    fun keyScore(px: IntArray, w: Int, h: Int, y0f: Float, y1f: Float): Float {
        val y0 = (y0f * h).toInt().coerceIn(0, h - 1); val y1 = (y1f * h).toInt().coerceIn(y0 + 1, h)
        var hit = 0; var n = 0
        for (y in y0 until y1) for (x in 0 until w) {
            n++
            val c = px[y * w + x]
            val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            val yellow = r > 215 && g > 160 && b < 100
            val white = r > 238 && g > 238 && b > 238
            val red = r > 200 && g < 80 && b < 80
            val green = g > 160 && r < 90 && b < 110
            if (yellow || white || red || green) hit++
        }
        return if (n == 0) 0f else hit.toFloat() / n
    }

    fun score(viral: Boolean, px: IntArray, w: Int, h: Int, y0f: Float, y1f: Float): Float =
        if (!viral) FinalCheck.textScore(px, w, h, y0f, y1f) else max(FinalCheck.textScore(px, w, h, y0f, y1f), keyScore(px, w, h, y0f, y1f))
    /** v1.53: the verifier's score — contrast text ([FinalCheck.textScore2]) in the caption band AND the band above it (captions sit on top of a lower-panel card). */
    fun score2(px: IntArray, w: Int, h: Int, capY: Float): Float =
        max(FinalCheck.textScore2(px, w, h, capY - 0.075f, capY + 0.075f), FinalCheck.textScore2(px, w, h, max(0.15f, capY - 0.22f), capY - 0.06f))
}

// ====================================================================== 9. big readable cards (his 11:58 AM feedback: v1.51 cards too small / too brief)
object BigCard {
    /** Card box width must be ≥ 45 % of the frame (v1.51 cards were ~15 %). */
    const val MIN_W = 0.58f            // v1.53: 0.45 still read small on his phone → 58 % (root's review of his 12:33 export)
    /** Fully visible ≥ 3 s: 3.6 s slot = 220 ms in + 3.18 s fully visible + 200 ms out; typing ends at 72 % → ~1 s readable hold. */
    const val CARD_MS = 3600L
    const val IN_MS = 220L
    const val OUT_MS = 200L
    const val GAP_REEL_MS = 4400L      // Creator Reel: ~45 % of the time
    const val GAP_VIRAL_MS = 2600L     // Viral presets: ~58 % (target 40–65 %)
    /** Room the captions take on top of a lower-panel card (fraction of height). */
    const val CAP_HEADER = 0.115f
    const val BOTTOM = 0.92f           // Shorts / Reels buttons keep the bottom ~8 %

    data class Spot(val box: NBox, val captionsOnTop: Boolean)

    fun visibleMs(dur: Long) = dur - IN_MS - OUT_MS

    /**
     * Where a big card goes: above his head (≥ 15 % tall), else beside his face (≥ 53 % wide), else the lower panel from
     * his padded chin down (the captions then sit on the card's top edge), else below the captions. Never over the padded
     * face, never above 15 %, card width ≥ 45 %.
     */
    fun spot(face: NBox?, capY: Float): Spot? {
        val top = 0.155f
        val capTop = capY - 0.075f; val capBot = capY + 0.075f
        val f = face?.let { CreatorReel.safeFace(it) } ?: return Spot(NBox(0.05f, top, 0.95f, min(0.45f, capTop)), false)
        val above = NBox(0.05f, top, 0.95f, min(f.t, capTop))
        if (above.b - above.t >= 0.15f) return Spot(above, false)
        val side = listOf(NBox(0.02f, max(top, f.t), f.l, capTop), NBox(f.r, max(top, f.t), 0.98f, capTop))
            .filter { it.r - it.l >= MIN_W + 0.04f && it.b - it.t >= 0.15f }.maxByOrNull { it.r - it.l }
        if (side != null) return Spot(side, false)
        val lt = max(f.b + 0.01f, top)
        if (BOTTOM - lt >= 0.24f) return Spot(NBox(0.03f, lt, 0.97f, BOTTOM), true)
        if (BOTTOM - capBot >= 0.12f) return Spot(NBox(0.03f, capBot, 0.97f, BOTTOM), false)
        return null
    }

    /** The card rectangle (fraction of the frame) inside a spot: ≥ 45 % wide, ≤ 1.3:1 tall, below the caption header when captions sit on top. */
    fun rect(s: Spot): NBox {
        val r = s.box
        val t0 = if (s.captionsOnTop) r.t + CAP_HEADER else r.t
        val rw = r.r - r.l; val rh = (r.b - t0)
        val w = max(MIN_W, rw * 0.92f).coerceAtMost(rw)
        val h = min(rh * 0.92f, w * 1080f / 1.3f / 1920f)     // landscape-ish card, ≥ 1.3:1 in pixels
        val cx = (r.l + r.r) / 2f; val cy = (t0 + r.b) / 2f
        return NBox(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }
}

// ====================================================================== 10. cut quality (his 11:58 AM "kuch cuts acche nahi hai"): never mid-word
object CutGuard {
    const val FRAME = 20
    const val SEARCH_MS = 120L
    const val PRE_ROLL_MS = 80L       // keep ≥ 80 ms before the first sound of a piece
    const val TAIL_MS = 100L          // keep ≥ 100 ms after the last sound of a piece
    const val MIN_SEG_MS = 600L

    private fun loud(db: FloatArray, thr: Float, ms: Long): Boolean { val i = (ms / FRAME).toInt(); return i in db.indices && db[i] >= thr }

    /** A join cuts into a word: sound right before the end AND right after it in the source (the word went on), or sound at a start that was already sounding before it (onset clipped). */
    fun endMidWord(db: FloatArray, thr: Float, e: Long) = loud(db, thr, e - FRAME) && loud(db, thr, e + 10) && !valley(db, e)
    fun startMidWord(db: FloatArray, thr: Float, s: Long) = loud(db, thr, s + 10) && loud(db, thr, s - FRAME) && !valley(db, s)
    /** v1.53: a ≥ 8 dB energy dip at [t] (the gap between two words said without a pause) is a word boundary, not mid-word. */
    fun valley(db: FloatArray, t: Long): Boolean {
        val i = (t / FRAME).toInt(); if (i !in db.indices) return false
        val lo = (i - 1..i + 1).filter { it in db.indices }.minOf { db[it] }
        val l = (i - 4..i - 1).filter { it in db.indices }.maxOfOrNull { db[it] } ?: return false
        val r = (i + 1..i + 4).filter { it in db.indices }.maxOfOrNull { db[it] } ?: return false
        return l - lo >= 8f && r - lo >= 8f
    }
    /** v1.53: deepest dip within ±200 ms that counts as a [valley], or null. */
    private fun nearestValley(db: FloatArray, t: Long): Long? {
        var best: Long? = null; var bv = Float.MAX_VALUE
        var x = t - 200; while (x <= t + 200) { val i = (x / FRAME).toInt(); if (i in db.indices && valley(db, x)) { val v = db[i] + abs(x - t) / 100f; if (v < bv) { bv = v; best = x } }; x += FRAME }
        return best
    }

    data class Join(val outMs: Long, val srcEnd: Long, val srcStart: Long, val endCut: Boolean, val startCut: Boolean) { val midWord get() = endCut || startCut }

    fun joins(keep: List<Span>, db: FloatArray, thr: Float = CutPolish.wordThreshold(db)): List<Join> {
        val out = ArrayList<Join>(); var acc = 0L
        for (i in 0 until keep.size - 1) {
            acc += keep[i].len
            out.add(Join(acc, keep[i].e, keep[i + 1].s, endMidWord(db, thr, keep[i].e), startMidWord(db, thr, keep[i + 1].s)))
        }
        return out
    }

    /** "cuts: N, mid-word M" (+ the first mid-word joins' output times). */
    fun reportLine(keep: List<Span>, db: FloatArray?): String {
        if (db == null || db.isEmpty()) return "cuts: ${max(0, keep.size - 1)}, mid-word n/a (no audio level track)"
        val j = joins(keep, db)
        val bad = j.filter { it.midWord }
        return "cuts: ${j.size}, mid-word ${bad.size}" + if (bad.isEmpty()) "" else " at " + bad.take(4).joinToString(", ") { "%.1fs".format(it.outMs / 1000f) }
    }

    /** Nearest quiet frame edge to [t] within ±[SEARCH_MS] (ties → the side that keeps more of the word: later for an end, earlier for a start). */
    private fun nearestQuiet(db: FloatArray, thr: Float, t: Long, preferLater: Boolean): Long? {
        var d = 0L
        while (d <= SEARCH_MS) {
            val a = if (preferLater) t + d else t - d; val b = if (preferLater) t - d else t + d
            if (!loud(db, thr, a) && a >= 0) return a
            if (!loud(db, thr, b) && b >= 0) return b
            d += FRAME
        }
        return null
    }

    /**
     * Final pass on the keep list: every inner boundary that lands inside a word moves to the nearest quiet point within
     * ±120 ms (else the word is kept whole, up to 300 ms); then ≥ 80 ms pre-roll / ≥ 100 ms tail where the silence allows;
     * pieces < 0.6 s merge into a neighbour ≤ 300 ms away. (The 30 ms equal-power crossfade at every join is AudioMaster.XFADE_MS.)
     */
    fun fix(keep: List<Span>, db: FloatArray, totalMs: Long): List<Span> {
        if (keep.size < 2 || db.isEmpty()) return keep
        val thr = CutPolish.wordThreshold(db)
        val out = keep.toMutableList()
        for (i in out.indices) {
            var (s, e) = out[i]
            if (i > 0 && startMidWord(db, thr, s)) {
                // v1.53: quiet point ≤ 120 ms → else a word gap (energy dip) ≤ 200 ms → else start at the beginning of the voiced run (≤ 1.5 s)
                s = nearestQuiet(db, thr, s, preferLater = false) ?: nearestValley(db, s) ?: run { var t = s; while (t > s - 1500 && t > 0 && loud(db, thr, t - FRAME)) t -= FRAME; t }
            }
            if (i < out.size - 1 && endMidWord(db, thr, e)) {
                e = nearestQuiet(db, thr, e, preferLater = true) ?: nearestValley(db, e) ?: run { var t = e; while (t < e + 1500 && t < totalMs && loud(db, thr, t)) t += FRAME; t }
            }
            // pre-roll / tail inside the silence that is there
            if (i > 0) { val on = (s..(s + 200) step FRAME.toLong()).firstOrNull { loud(db, thr, it) }; if (on != null && on - s < PRE_ROLL_MS) { var t = s; while (t > on - PRE_ROLL_MS - 40 && t > 0 && !loud(db, thr, t - FRAME)) t -= FRAME; s = max(t, on - 120) } }
            if (i < out.size - 1) { val off = ((e - 200)..e step FRAME.toLong()).lastOrNull { loud(db, thr, it) }?.plus(FRAME); if (off != null && e - off < TAIL_MS) { var t = e; while (t < off + TAIL_MS + 50 && t < totalMs && !loud(db, thr, t)) t += FRAME; e = min(t, off + 150) } }
            out[i] = Span(s.coerceAtLeast(0), e.coerceAtMost(totalMs))
        }
        // overlaps → union; micro pieces → merge
        val u = ArrayList<Span>()
        for (k in out.sortedBy { it.s }) { val l = u.lastOrNull(); if (l != null && k.s <= l.e) u[u.size - 1] = Span(l.s, max(l.e, k.e)) else u.add(k) }
        var i = 0
        while (i < u.size && u.size > 1) {
            val x = u[i]
            if (x.len >= MIN_SEG_MS) { i++; continue }
            val gp = if (i > 0) x.s - u[i - 1].e else Long.MAX_VALUE
            val gn = if (i + 1 < u.size) u[i + 1].s - x.e else Long.MAX_VALUE
            when {
                gp <= 300 && gp <= gn -> { u[i - 1] = Span(u[i - 1].s, x.e); u.removeAt(i) }
                gn <= 300 -> { u[i + 1] = Span(x.s, u[i + 1].e); u.removeAt(i) }
                else -> i++
            }
        }
        return u
    }
}
