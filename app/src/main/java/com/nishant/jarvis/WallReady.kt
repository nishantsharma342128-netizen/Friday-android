package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * v1.35 READY wallpaper gallery (pure, unit-tested in V135ReadyTest).
 *
 * His ask (Oct 30, 4:07 PM): "wallpaper wala feature phir change kar, usme kuch ready wallpaper bhi ho jo mai laga saku, jaroori nahi ki 3D hi lagau".
 * Sources (all keyless, checked live from the box on 2026-10-30):
 *  - Wallhaven API  (search, purity=100 → SFW only; categories general/anime only, never "people"; ratios=portrait)
 *  - Bing daily image (HPImageArchive JSON; 1080x1920 portrait variant of each day's photo) → "📅 Aaj ka"
 *  - Picsum (Unsplash licence photos) → fallback when Wallhaven is down / rate-limited
 *  - 12 bundled offline wallpapers (assets/ready, 1.4 MB; licences in README)
 */
data class ReadyItem(
    val id: String,
    val source: String,
    val thumb: String,
    val full: String,
    val credit: String,
    val page: String = "",
    val w: Int = 0,
    val h: Int = 0,
    val category: String = "",
    val bytes: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("source", source).put("thumb", thumb).put("full", full).put("credit", credit)
        .put("page", page).put("w", w).put("h", h).put("category", category).put("bytes", bytes)
    val isAsset get() = full.startsWith(ReadyBundle.SCHEME)
    companion object {
        fun fromJson(o: JSONObject) = ReadyItem(o.optString("id"), o.optString("source"), o.optString("thumb"), o.optString("full"), o.optString("credit"),
            o.optString("page"), o.optInt("w"), o.optInt("h"), o.optString("category"), o.optLong("bytes"))
        fun listFrom(s: String?): List<ReadyItem> = try { val a = JSONArray(s ?: "[]"); (0 until a.length()).map { fromJson(a.getJSONObject(it)) } } catch (_: Exception) { emptyList() }
        fun listTo(l: List<ReadyItem>): String = JSONArray().also { a -> l.forEach { a.put(it.toJson()) } }.toString()
    }
}

/** One category chip: what to ask Wallhaven for (several queries rotate so pages stay fresh) + the words that pick it by voice. */
data class ReadyCat(
    val id: String,
    val emoji: String,
    val label: String,
    val queries: List<String>,
    /** Wallhaven categories bitmask general/anime/people. "people" is never on. */
    val whCats: String,
    val voice: List<String>,
    val sorting: String = "relevance",
    /** v1.37: Wallhaven "atleast" (minimum resolution, e.g. 1080x1920 / 2160x3840); blank = any. */
    val atleast: String = "",
    /** v1.37: extra Wallhaven tag exclusions for this chip (on top of [ReadySources.EXCLUDE]). */
    val exclude: String = ""
) { val chip get() = "$emoji $label" }

object ReadyCats {
    const val TRENDING = "trending"; const val TODAY = "today"; const val FAV = "fav"; const val OFFLINE = "offline"; const val SEARCH = "search"
    val ALL = listOf(
        ReadyCat(TRENDING, "🔥", "Trending", listOf(""), "100", listOf("trending", "top", "best", "popular", "badhiya", "achha", "accha", "mast", "sundar", "koi bhi", "random"), sorting = "toplist"),
        ReadyCat(TODAY, "📅", "Aaj ka", listOf(""), "", listOf("aaj ka", "aaj wala", "today", "daily", "bing")),
        ReadyCat("anime", "🎌", "Anime", listOf("anime landscape", "naruto", "one piece", "goku", "demon slayer", "anime scenery"), "010", listOf("anime", "animee", "naruto", "goku", "manga", "एनीमे")),
        ReadyCat("cars", "🏎️", "Cars", listOf("car", "supercar", "jdm", "lamborghini", "porsche", "bmw"), "100", listOf("car", "cars", "gaadi", "gadi", "gaddi", "supercar", "jdm", "bike", "lamborghini", "porsche", "bmw", "कार", "गाड़ी")),
        ReadyCat("nature", "🌿", "Nature", listOf("landscape", "nature", "mountains", "forest", "waterfall", "beach"), "100", listOf("nature", "natural", "prakriti", "pahad", "pahar", "mountain", "mountains", "jungle", "forest", "samundar", "beach", "ped", "flowers", "phool", "landscape", "प्रकृति")),
        ReadyCat("space", "🌌", "Space", listOf("space", "galaxy", "nebula", "planet", "earth from space"), "100", listOf("space", "galaxy", "antariksh", "taare", "stars", "planet", "planets", "nebula", "moon", "chand", "अंतरिक्ष")),
        ReadyCat("dark", "🖤", "Dark / AMOLED", listOf("dark minimalism", "black background", "dark city", "dark"), "100", listOf("dark", "amoled", "black", "kala", "kaala", "andhera", "night", "raat", "काला")),
        ReadyCat("minimal", "◻️", "Minimal", listOf("minimalism", "simple background", "abstract"), "100", listOf("minimal", "minimalist", "minimalism", "simple", "saada", "sada", "clean", "abstract")),
        ReadyCat("superhero", "🦸", "Superhero", listOf("Iron Man", "Spider-Man", "Batman", "marvel", "avengers", "superhero"), "110", listOf("superhero", "super hero", "marvel", "avengers", "iron man", "ironman", "spiderman", "spider man", "batman", "dc", "hulk", "thor", "captain america")),
        ReadyCat(FAV, "❤️", "Favourites", emptyList(), "", listOf("favourite", "favorite", "fav", "favourites", "favorites", "pasandida", "pasand wala", "pasand wali", "saved", "save kiya", "mera wala")),
        ReadyCat(OFFLINE, "📦", "Offline", emptyList(), "", listOf("offline wala", "bundled"))
    )
    /** The chips shown on the Ready tab, in order. */
    val CHIPS = ALL.map { it.id }
    val BROWSE = listOf("anime", "cars", "nature", "space", "dark", "minimal", "superhero")
    fun of(id: String?): ReadyCat? = ALL.firstOrNull { it.id == id } ?: Ready3D.of(id)
    /** Voice words → category (longest phrase wins, so "iron man" beats "man"). */
    fun fromWords(t: String): ReadyCat? {
        val n = " " + WallPrompt.norm(t) + " "
        return ALL.flatMap { c -> c.voice.map { it to c } }.sortedByDescending { it.first.length }.firstOrNull { (w, _) -> n.contains(" $w ") }?.second
    }
}

/** SFW guard: Wallhaven purity must be "sfw", "people" category is dropped, and a search can never ask for NSFW words. */
object ReadySfw {
    private val BAD = Regex("\\b(?:nsfw|nude|nudes|naked|sexy|sex|hot girl|hot girls|bikini|lingerie|boobs?|ecchi|hentai|porn|18\\+|adult|underwear|swimsuit|cleavage|thighs?|lewd|waifu body|nangi|nanga|ganda|gandi)\\b", RegexOption.IGNORE_CASE)
    fun badQuery(q: String): Boolean = BAD.containsMatchIn(q.lowercase())
    fun ok(purity: String, category: String): Boolean = purity.equals("sfw", true) && !category.equals("people", true)
    /** A search box query, cleaned; null = refused. */
    fun clean(q: String): String? { val c = q.replace(Regex("[^\\p{L}\\p{N} \\-']"), " ").replace(Regex("\\s+"), " ").trim().take(60); return if (c.isBlank() || badQuery(c)) null else c }
}

object ReadySources {
    const val WH = "https://wallhaven.cc/api/v1/search"
    const val BING = "https://www.bing.com/HPImageArchive.aspx?format=js&n=8&mkt=en-IN&idx="
    const val PICSUM = "https://picsum.photos/v2/list?limit=30&page="
    /** Full images above this are skipped (a 18 MB PNG to set a 720px wallpaper wastes his data). */
    const val MAX_BYTES = 12L * 1024 * 1024
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    /**
     * Tags excluded from EVERY Wallhaven query. Measured on the box 2026-10-30: "sfw" + favourites sorting alone filled "Cars" and "Dark" with
     * posed girls (stockings, models) — not NSFW but not what he asked for; with these exclusions + relevance the chips show cars, space, etc.
     */
    const val EXCLUDE = "-women -woman -girl -girls -model -\"anime girls\" -cleavage -legs -stockings -thighs -lingerie -ass -bikini"

    /** Wallhaven search URL. purity=100 (SFW) is ALWAYS sent; people category never. */
    fun wallhaven(q: String, cats: String, sorting: String, page: Int, seed: String? = null, atleast: String = "", exclude: String = ""): String {
        val c = (cats.ifBlank { "110" }.padEnd(3, '0').take(2) + "0")   // force people = 0
        val sb = StringBuilder(WH).append("?purity=100&categories=").append(c).append("&ratios=portrait&sorting=").append(sorting).append("&page=").append(max(1, page))
        sb.append("&q=").append(enc((q.trim() + " " + EXCLUDE + (if (exclude.isNotBlank()) " " + exclude.trim() else "")).trim()))
        if (sorting == "toplist") sb.append("&topRange=1y")
        if (Regex("^[0-9]{3,5}x[0-9]{3,5}$").matches(atleast)) sb.append("&atleast=").append(atleast)
        if (sorting == "random" && !seed.isNullOrBlank()) sb.append("&seed=").append(seed.filter { it.isLetterOrDigit() }.take(6))
        return sb.toString()
    }
    /** URL for page [page] of a category (queries rotate every page so infinite scroll mixes "car / supercar / jdm …"). */
    fun forCategory(cat: ReadyCat, page: Int, random: Boolean = false, seed: String? = null): String {
        val q = if (cat.queries.isEmpty()) "" else cat.queries[(page - 1).mod(cat.queries.size)]
        val qPage = if (cat.queries.size <= 1) page else (page - 1) / cat.queries.size + 1
        return wallhaven(q, cat.whCats, if (random) "random" else cat.sorting, qPage, seed, cat.atleast, cat.exclude)
    }
    fun search(q: String, page: Int): String = wallhaven(q, "110", "relevance", page)

    data class Page(val items: List<ReadyItem>, val lastPage: Int, val dropped: Int)
    fun parseWallhaven(json: String, cat: String = ""): Page = try {
        val o = JSONObject(json); val a = o.optJSONArray("data") ?: JSONArray()
        var dropped = 0
        val items = (0 until a.length()).mapNotNull { i ->
            val x = a.getJSONObject(i)
            val purity = x.optString("purity"); val category = x.optString("category")
            if (!ReadySfw.ok(purity, category)) { dropped++; return@mapNotNull null }
            val size = x.optLong("file_size")
            if (size > MAX_BYTES) { dropped++; return@mapNotNull null }
            val th = x.optJSONObject("thumbs")
            val thumb = th?.optString("original")?.takeIf { it.startsWith("https") } ?: th?.optString("large")?.takeIf { it.startsWith("https") } ?: return@mapNotNull null
            val full = x.optString("path").takeIf { it.startsWith("https") } ?: return@mapNotNull null
            ReadyItem("wh_" + x.optString("id"), "Wallhaven", thumb, full, "wallhaven.cc/w/" + x.optString("id"), x.optString("url"),
                x.optInt("dimension_x"), x.optInt("dimension_y"), cat.ifBlank { category }, size)
        }
        Page(items, o.optJSONObject("meta")?.optInt("last_page", 1) ?: 1, dropped)
    } catch (_: Exception) { Page(emptyList(), 0, 0) }

    /** Bing: each day's photo has a portrait 1080x1920 variant (urlbase + "_1080x1920.jpg"); copyright goes in the credit. */
    fun parseBing(json: String): List<ReadyItem> = try {
        val a = JSONObject(json).optJSONArray("images") ?: JSONArray()
        (0 until a.length()).mapNotNull { i ->
            val x = a.getJSONObject(i); val base = x.optString("urlbase").takeIf { it.startsWith("/th?id=") } ?: return@mapNotNull null
            val day = x.optString("startdate")
            ReadyItem("bing_" + day, "Bing", "https://www.bing.com${base}_480x800.jpg", "https://www.bing.com${base}_1080x1920.jpg",
                "Bing · " + x.optString("copyright").ifBlank { x.optString("title") }.take(140), x.optString("copyrightlink"), 1080, 1920, ReadyCats.TODAY)
        }
    } catch (_: Exception) { emptyList() }

    /** Picsum list → portrait crops sized for the phone (Unsplash licence, author credited). */
    fun parsePicsum(json: String, w: Int = 720, h: Int = 1600, cat: String = ""): List<ReadyItem> = try {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { i ->
            val x = a.getJSONObject(i); val id = x.optString("id").takeIf { it.isNotBlank() && it.all { c -> c.isDigit() } } ?: return@mapNotNull null
            ReadyItem("ps_$id", "Picsum (Unsplash)", "https://picsum.photos/id/$id/216/480", "https://picsum.photos/id/$id/$w/$h", "Photo: " + x.optString("author").take(60) + " · Unsplash", x.optString("url"), w, h, cat)
        }
    } catch (_: Exception) { emptyList() }
}

/** The 12 wallpapers inside the APK (assets/ready/…): shown offline and used when every source fails. Licences: README "v1.35". */
object ReadyBundle {
    const val SCHEME = "asset://ready/"
    data class B(val file: String, val category: String, val credit: String)
    val ALL = listOf(
        B("b_nature_10.jpg", "nature", "Photo: Paul Friday · Unsplash"),
        B("b_nature_15.jpg", "nature", "Photo: Paul Friday · Unsplash"),
        B("b_nature_28.jpg", "nature", "Photo: Jerry Adney · Unsplash"),
        B("b_nature_29.jpg", "nature", "Photo: Go Wild · Unsplash"),
        B("b_nature_82.jpg", "nature", "Photo: Rula Sibai · Unsplash"),
        B("b_nature_196.jpg", "nature", "Photo: Dyaa Eldin Moustafa · Unsplash"),
        B("b_minimal_54.jpg", "minimal", "Photo: Nicholas Swanson · Unsplash"),
        B("b_dark_184.jpg", "dark", "Photo: Tim de Groot · Unsplash"),
        B("b_dark_56.jpg", "dark", "Photo: Sebastian Muller · Unsplash"),
        B("o_dark_arcreactor.jpg", "dark", "Friday original art (CC0)"),
        B("o_space_nebula.jpg", "space", "Friday original art (CC0)"),
        B("o_minimal_sunset.jpg", "minimal", "Friday original art (CC0)")
    )
    fun items(category: String? = null): List<ReadyItem> = ALL.filter { category == null || category == ReadyCats.OFFLINE || category == ReadyCats.TRENDING || it.category == category }
        .map { ReadyItem("asset_" + it.file.substringBeforeLast('.'), "Friday offline", SCHEME + it.file, SCHEME + it.file, it.credit, "", 720, 1600, it.category) }
        .ifEmpty { if (category != null) items(null) else emptyList() }
    fun assetPath(url: String) = "ready/" + url.removePrefix(SCHEME)
}

/** Crop/position maths for the preview: centre-crop to the screen ratio, then a drag offset in -1..1 moves the window. */
object ReadyCrop {
    data class R(val left: Int, val top: Int, val right: Int, val bottom: Int) { val width get() = right - left; val height get() = bottom - top }
    fun rect(srcW: Int, srcH: Int, dstW: Int, dstH: Int, offX: Float = 0f, offY: Float = 0f): R {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return R(0, 0, max(0, srcW), max(0, srcH))
        val want = dstW.toFloat() / dstH
        var cw = srcW; var ch = srcH
        if (srcW.toFloat() / srcH > want) cw = (srcH * want).roundToInt() else ch = (srcW / want).roundToInt()
        cw = min(cw, srcW); ch = min(ch, srcH)
        val sx = (srcW - cw) / 2f; val sy = (srcH - ch) / 2f
        val x = (sx + sx * offX.coerceIn(-1f, 1f)).roundToInt().coerceIn(0, srcW - cw)
        val y = (sy + sy * offY.coerceIn(-1f, 1f)).roundToInt().coerceIn(0, srcH - ch)
        return R(x, y, x + cw, y + ch)
    }
    /** A finger drag of [dxPx] on a view [viewW] wide moves the window; returns the new offset (clamped). */
    fun drag(off: Float, dxPx: Float, viewSpan: Int, slack: Int): Float {
        if (slack <= 0 || viewSpan <= 0) return 0f
        return (off - dxPx / (slack / 2f).coerceAtLeast(1f)).coerceIn(-1f, 1f)
    }
}

/** Home / Lock / Dono → the WallpaperManager flags (FLAG_SYSTEM = 1, FLAG_LOCK = 2 — Android's own values). */
object ReadyTarget {
    const val FLAG_SYSTEM = 1; const val FLAG_LOCK = 2
    fun flags(target: Int) = when (target) { WallTarget.HOME -> FLAG_SYSTEM; WallTarget.LOCK -> FLAG_LOCK; else -> FLAG_SYSTEM or FLAG_LOCK }
    fun parse(s: String?): Int? = when (s?.lowercase()?.trim()) { "home", "1", "system" -> WallTarget.HOME; "lock", "2" -> WallTarget.LOCK; "both", "dono", "3" -> WallTarget.BOTH; else -> null }
}

/** Auto-change ("roz khud badlo"): settings → a periodic job spec; picking the next wallpaper without repeats. */
object ReadyAuto {
    const val DAILY = "daily"; const val SIX = "6h"; const val HOURLY = "1h"
    val INTERVALS = listOf(DAILY to "Roz", SIX to "Har 6 ghante", HOURLY to "Har ghanta")
    data class Settings(val on: Boolean = false, val every: String = DAILY, val source: String = ReadyCats.FAV, val target: Int = WallTarget.HOME, val wifiOnly: Boolean = true) {
        fun toJson(): String = JSONObject().put("on", on).put("every", every).put("source", source).put("target", target).put("wifi", wifiOnly).toString()
        companion object {
            fun parse(s: String?): Settings = try { val o = JSONObject(s ?: "{}"); Settings(o.optBoolean("on", false), o.optString("every", DAILY).takeIf { e -> INTERVALS.any { it.first == e } } ?: DAILY,
                o.optString("source", ReadyCats.FAV).ifBlank { ReadyCats.FAV }, o.optInt("target", WallTarget.HOME).coerceIn(1, 3), o.optBoolean("wifi", true)) } catch (_: Exception) { Settings() }
        }
    }
    fun periodMs(every: String): Long = when (every) { HOURLY -> 3_600_000L; SIX -> 6 * 3_600_000L; else -> 24 * 3_600_000L }
    /** Android's minimum periodic job is 15 min; flex = last 25% of the window so the OS can batch it with other work (battery). */
    data class JobSpec(val periodMs: Long, val flexMs: Long, val network: String, val batteryNotLow: Boolean, val persisted: Boolean)
    fun jobSpec(s: Settings, favsAllLocal: Boolean): JobSpec {
        val p = max(periodMs(s.every), 15 * 60_000L)
        val net = when { s.source == ReadyCats.FAV && favsAllLocal -> "none"; s.source == ReadyCats.OFFLINE -> "none"; s.wifiOnly -> "unmetered"; else -> "any" }
        return JobSpec(p, p / 4, net, batteryNotLow = true, persisted = true)
    }
    /** Next item: random, but never one of the last few applied (no repeats until the pool is used up). */
    fun pick(pool: List<ReadyItem>, recent: List<String>, rnd: Random = Random.Default): ReadyItem? {
        if (pool.isEmpty()) return null
        val fresh = pool.filter { it.id !in recent }
        return (fresh.ifEmpty { pool.filter { it.id != recent.lastOrNull() }.ifEmpty { pool } }).random(rnd)
    }
    fun pushRecent(recent: List<String>, id: String, keep: Int = 12): List<String> = (recent.filter { it != id } + id).takeLast(keep)
    fun describe(s: Settings): String = if (!s.on) "Band" else "${INTERVALS.firstOrNull { it.first == s.every }?.second ?: "Roz"} · " +
        (ReadyCats.of(s.source)?.chip ?: s.source) + " · " + WallTarget.label(s.target) + if (s.wifiOnly) " · sirf WiFi" else ""
}

/** Favourites (stored as JSON in prefs; newest first, max 200). */
object ReadyFavs {
    const val MAX = 200
    fun toggle(l: List<ReadyItem>, it: ReadyItem): List<ReadyItem> = if (l.any { f -> f.id == it.id }) l.filter { f -> f.id != it.id } else (listOf(it) + l).take(MAX)
    fun has(l: List<ReadyItem>, id: String) = l.any { it.id == id }
}

/**
 * Voice/chat → READY wallpaper. "anime wallpaper laga do", "Jarvis wallpaper badlo", "dark wallpaper lock screen pe", "favourite wallpaper laga".
 * Anything that DESCRIBES a new picture ("neon Iron Man wallpaper", "Krishna minimal art …") or says bana/generate/AI stays with the AI generator.
 */
object ReadyVoice {
    data class Ask(val category: String, val target: Int?)
    private val CREATE = Regex("\\b(?:bana|banao|banado|bana do|bana de|banade|bnao|bnado|generate|create|make|ai|unique|design|draw|paint|custom|apna|khud ka)\\b")
    private val CHANGE = Regex("\\b(?:badal|badlo|badal do|badaldo|badle|change|naya|nayi|new|dusra|doosra|dusri|aur koi|next|agla|refresh|shuffle|random|koi bhi|kuch bhi)\\b")
    private val READY = Regex("\\b(?:ready|readymade|ready made|gallery|collection|bana bana(?:ya)?|pehle se)\\b")
    private val FILLER = setOf("wallpaper", "wallpapers", "walpaper", "wal", "paper", "wall", "वॉलपेपर", "वालपेपर", "laga", "lagao", "lagado", "laga", "do", "de", "dedo", "lagade", "lga", "lgao", "lagana", "lagaa", "set", "kar", "karo", "kardo", "kar do",
        "chahiye", "chaiye", "chahie", "dikha", "dikhao", "apply", "please", "plz", "pls", "jarvis", "ek", "koi", "wala", "wali", "wale", "ka", "ki", "ke", "pe", "par", "per", "mein", "me", "main",
        "screen", "home", "lock", "lockscreen", "homescreen", "dono", "donon", "both", "jagah", "aur", "and", "on", "se", "sa", "si", "hd", "4k", "photo", "pic", "picture", "image", "mera", "meri", "mere",
        "phone", "ka", "abhi", "jaldi", "yaar", "yar", "bhai", "zara", "jara", "the", "a", "an", "to", "my", "for", "in", "ready", "readymade", "gallery", "collection", "badal", "badlo", "badle", "change",
        "naya", "nayi", "new", "dusra", "doosra", "dusri", "next", "agla", "refresh", "shuffle", "random", "bhi", "kuch", "style", "type", "theme", "achha", "accha", "acha", "badhiya", "mast", "sundar", "best", "top", "pehle", "hai", "h", "kr", "krdo", "krdo")
    fun parse(t0: String): Ask? {
        val t = WallPrompt.norm(ToolRouter.stripName(WallPrompt.norm(t0)))
        if (CREATE.containsMatchIn(t)) return null
        val target = WallTarget.of(t)
        val cat = ReadyCats.fromWords(t)
        // words left after removing the category's own words + filler: if anything descriptive is left, it is an AI ask
        var rest = " $t "
        cat?.voice?.sortedByDescending { it.length }?.forEach { rest = rest.replace(" $it ", " ") }
        val left = rest.trim().split(' ').filter { it.isNotBlank() && it !in FILLER }
        if (cat != null && left.isEmpty()) return Ask(cat.id, target)
        if (cat == null && left.isEmpty() && (CHANGE.containsMatchIn(t) || READY.containsMatchIn(t))) return Ask(ReadyCats.TRENDING, target)
        if (cat != null && READY.containsMatchIn(t) && left.size <= 2) return Ask(cat.id, target)
        return null
    }
}
