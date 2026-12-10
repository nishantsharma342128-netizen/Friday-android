package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

/**
 * v1.68 "Karen, <movie> chalao" — movies by voice from LEGAL sources only.
 * Only official apps / websites of rights holders or public-domain archives. Never pirate sites, scraping of
 * streams, torrents, or stream extraction that bypasses a platform's own player.
 *
 * Free first: MX Player → YouTube (free / rights-holder uploads) → JioHotstar → Zee5 → Plex → Airtel Xstream → Internet Archive
 * (public domain). Netflix and Prime Video only at the end (when installed) or when he names them.
 * Pure parts (parsing, platform table, selection, Gemini-reply parsing, archive metadata, watch-later list) are unit-tested (V168MovieTest).
 */
object MovieCore {
    enum class Platform(
        val id: String, val label: String, val pkgs: List<String>, val free: Boolean, val domains: List<String>,
        val aliases: List<String>, private val search: (String) -> String,
    ) {
        MXPLAYER("mxplayer", "MX Player", listOf("com.mxtech.videoplayer.ad"), true, listOf("mxplayer.in"),
            listOf("amazon mx player", "mx player", "mxplayer", "amazon mx", "mx"), { "https://www.mxplayer.in/search?q=" + MovieCore.enc(it) }),
        YOUTUBE("youtube", "YouTube", listOf("com.google.android.youtube"), true, listOf("youtube.com", "youtu.be"),
            listOf("youtube movies", "youtube", "yt"), { "https://www.youtube.com/results?search_query=" + MovieCore.enc("$it full movie") }),
        HOTSTAR("hotstar", "JioHotstar", listOf("com.jio.media.ondemand", "in.startv.hotstar"), true, listOf("hotstar.com", "jiohotstar.com"),
            listOf("jio hotstar", "jiohotstar", "disney hotstar", "hotstar", "jio cinema", "jiocinema"), { "https://www.hotstar.com/in/explore?search_query=" + MovieCore.enc(it) }),
        ZEE5("zee5", "Zee5", listOf("com.graymatrix.did"), true, listOf("zee5.com"),
            listOf("zee 5", "zee5", "zee five", "zee"), { "https://www.zee5.com/search?q=" + MovieCore.enc(it) }),
        PLEX("plex", "Plex", listOf("com.plexapp.android"), true, listOf("plex.tv"),
            listOf("plex"), { "https://watch.plex.tv/search?q=" + MovieCore.enc(it) }),
        AIRTEL("airtel", "Airtel Xstream Play", listOf("tv.accedo.airtel.wynk"), true, listOf("airtelxstream.in"),
            listOf("airtel xstream play", "airtel xstream", "xstream play", "xstream", "airtel"), { "https://www.airtelxstream.in/search?q=" + MovieCore.enc(it) }),
        ARCHIVE("archive", "Internet Archive", emptyList(), true, listOf("archive.org"),
            listOf("internet archive", "archive org", "archive"), { "https://archive.org/search?query=" + MovieCore.enc(it) + "&and[]=mediatype%3A%22movies%22" }),
        NETFLIX("netflix", "Netflix", listOf("com.netflix.mediaclient"), false, listOf("netflix.com"),
            listOf("netflix"), { "https://www.netflix.com/search?q=" + MovieCore.enc(it) }),
        PRIME("prime", "Prime Video", listOf("com.amazon.avod.thirdpartyclient"), false, listOf("primevideo.com", "amazon.in", "amazon.com"),
            listOf("amazon prime video", "prime video", "amazon prime", "prime"), { "https://www.primevideo.com/search?phrase=" + MovieCore.enc(it) });

        fun searchUrl(title: String): String = search(title)
        /** True for an https URL on this platform's own domain (or a subdomain). */
        fun owns(url: String?): Boolean {
            val u = try { URI(url ?: return false) } catch (_: Exception) { return false }
            if (!u.scheme.equals("https", true)) return false
            val h = u.host?.lowercase(Locale.ROOT) ?: return false
            return domains.any { h == it || h.endsWith(".$it") }
        }
    }

    /** Free-first fallback order (his order). Netflix / Prime come after, only when installed or named. */
    val FREE_ORDER = listOf(Platform.MXPLAYER, Platform.YOUTUBE, Platform.HOTSTAR, Platform.ZEE5, Platform.PLEX, Platform.AIRTEL, Platform.ARCHIVE)
    val PAID_ORDER = listOf(Platform.NETFLIX, Platform.PRIME)
    val ALL = FREE_ORDER + PAID_ORDER

    fun enc(s: String): String = URLEncoder.encode(s.trim(), "UTF-8")

    /** "netflix" / "amazon mx player" / "hotstar" → platform (longest alias wins: "amazon mx" is MX Player, not Prime). */
    fun platformOf(words: String?): Platform? {
        val t = norm(words ?: return null)
        if (t.isEmpty()) return null
        val all = ALL.flatMap { p -> p.aliases.map { it to p } }.sortedByDescending { it.first.length }
        return all.firstOrNull { (a, _) -> t == a }?.second
    }
    /** A platform named anywhere in [text] (longest alias first) with its match range, or null. */
    fun findPlatform(text: String): Pair<Platform, IntRange>? {
        val t = text.lowercase(Locale.ROOT)
        val all = ALL.flatMap { p -> p.aliases.filter { it.length > 2 }.map { it to p } }.sortedByDescending { it.first.length }
        for ((a, p) in all) {
            val m = Regex("(?<![a-z0-9])" + Regex.escape(a) + "(?![a-z0-9])").find(t) ?: continue
            return p to m.range
        }
        return null
    }

    fun norm(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    // ------------------------------------------------------------------ voice commands

    sealed class Ask {
        data class Play(val title: String, val platform: Platform? = null) : Ask()
        data class Save(val title: String) : Ask()
        data class Remove(val title: String) : Ask()
        object ShowList : Ask() { override fun toString() = "ShowList" }
        /** From the watch-later list: by title, or by position (0 = first, -1 = last). */
        data class PlayFromList(val title: String? = null, val index: Int? = null) : Ask()
    }

    private const val PLAY_V = "(?:chalao|chala do|chala de|chalado|chalaao|lagao|laga do|laga de|lagado|play karo|play kar do|play kardo|play|dikhao|dikha do|start karo|shuru karo|khol do|kholo|open karo|stream karo)"
    private const val MOVIE_W = "(?:movie|movies|film|picture|pikchar|filam|web series|series)"
    private const val LIST_W = "(?:watch ?list|watchlist|watch later(?: list)?|baad mein dekhne wali(?: list| movies)?|baad me dekhne wali(?: list| movies)?)"
    private val ORDINALS = mapOf("pehli" to 0, "pahli" to 0, "first" to 0, "1st" to 0, "ek" to 0, "doosri" to 1, "dusri" to 1, "second" to 1, "2nd" to 1,
        "teesri" to 2, "tisri" to 2, "third" to 2, "3rd" to 2, "chauthi" to 3, "fourth" to 3, "last" to -1, "aakhri" to -1, "akhri" to -1, "latest" to -1)

    /** Strips a trailing "movie" / "film" word and fillers from a heard title. */
    fun cleanTitle(raw: String): String {
        var t = raw.trim().trim(',', '.', '!', '?', '"', '\'', '“', '”').trim()
        t = t.replace(Regex("(?i)^(?:the movie|movie|film|ek|wo|woh|vo|meri|mera|mujhe|muje|mere ko|hume|humein)\\s+"), "")
        t = t.replace(Regex("(?i)\\s+(?:ki|wali|wala)?\\s*$MOVIE_W$"), "")
        t = t.replace(Regex("(?i)\\s+(?:ko|please|plz|zara|abhi|mere liye|for me|now)$"), "")
        return t.trim()
    }

    /**
     * Voice → movie ask, or null (left to every other command). Conservative: a plain "X chalao" (could be a song) needs a
     * movie word or a named video platform; "youtube pe X chalao" without a movie word stays YouTube's own video search.
     */
    fun parse(raw0: String): Ask? {
        val raw = raw0.trim().trim('.', '!', '?').trim().replace(Regex("\\s+"), " ")
        if (raw.isEmpty()) return null
        val t = raw.lowercase(Locale.ROOT)
        if (t.length != raw.length) return null

        // ---- watch later list
        if (Regex("^(?:(?:meri|mera|my|show|show me|open|kholo)\\s+)?(?:my\\s+)?$LIST_W(?:\\s+(?:batao|bata do|dikhao|dikha do|kholo|khol do|sunao|padho|show karo|open karo|kya hai|mein kya hai|me kya hai))?$").matches(t) ||
            Regex("^(?:what(?:'s| is) (?:on|in) my $LIST_W|show my $LIST_W|read my $LIST_W)$").matches(t)) return Ask.ShowList
        Regex("^$LIST_W\\s+(?:ki|se|mein se|me se|ka)\\s+(\\S+)\\s+$MOVIE_W\\s+$PLAY_V$").find(t)?.let { m ->
            ORDINALS[m.groupValues[1]]?.let { return Ask.PlayFromList(index = it) } }
        Regex("^play (?:the )?(first|second|third|last|latest) (?:movie )?(?:from|on|in) (?:my )?$LIST_W$").find(t)?.let { m -> return Ask.PlayFromList(index = ORDINALS[m.groupValues[1]] ?: 0) }
        Regex("^$LIST_W\\s+(?:se|mein se|me se)\\s+(.+?)\\s+$PLAY_V$").find(t)?.let { m -> return Ask.PlayFromList(title = cleanTitle(orig(raw, m.groups[1]!!.range))) }
        Regex("^play (.+?) from (?:my )?$LIST_W$").find(t)?.let { m -> return Ask.PlayFromList(title = cleanTitle(orig(raw, m.groups[1]!!.range))) }
        Regex("^(.+?)\\s+(?:ko\\s+)?$LIST_W\\s+(?:se|mein se|me se)\\s+(?:hata do|hatao|hata de|nikal do|nikalo|remove karo|remove kar do|delete karo|delete kar do|remove|delete)$").find(t)?.let { m ->
            return Ask.Remove(cleanTitle(orig(raw, m.groups[1]!!.range))) }
        Regex("^(?:remove|delete) (.+?) from (?:my )?$LIST_W$").find(t)?.let { m -> return Ask.Remove(cleanTitle(orig(raw, m.groups[1]!!.range))) }
        Regex("^add (.+?) to (?:my )?$LIST_W$").find(t)?.let { m -> return Ask.Save(cleanTitle(orig(raw, m.groups[1]!!.range))) }
        Regex("^(?:save|add) (.+?) (?:for later|to watch later)$").find(t)?.let { m -> return Ask.Save(cleanTitle(orig(raw, m.groups[1]!!.range))) }
        Regex("^(.+?)\\s+(?:ko\\s+)?$LIST_W\\s+(?:mein|me|pe|par|main)\\s+(?:daal do|daalo|dal do|dalo|daal de|add karo|add kar do|save karo|save kar do|save kar lo|rakh do|rakho|add)$").find(t)?.let { m ->
            return Ask.Save(cleanTitle(orig(raw, m.groups[1]!!.range))) }
        Regex("^(.+?)\\s+(?:baad mein|baad me|baad main|later)\\s+(?:dekhni hai|dekhna hai|dekhenge|dekhunga|dekhungi|dekhni h|dekhna h|dekh lenge)$").find(t)?.let { m ->
            return Ask.Save(cleanTitle(orig(raw, m.groups[1]!!.range))) }
        Regex("^(.+?\\s+$MOVIE_W)\\s+(?:save kar lo|save karo|save kar do|save kar le|yaad rakhna|note kar lo)$").find(t)?.let { m ->
            return Ask.Save(cleanTitle(orig(raw, m.groups[1]!!.range))) }

        // ---- play (v1.71: an INFO question — trailer / rating / review / cast / "kis app pe hai" / "kahan dekhein" — is never a play;
        //      Karen's movie_info tool answers it with links only)
        if (isInfoAsk(t)) return null
        val plat = findPlatform(t)
        val hasMovieWord = Regex("(?<![a-z])$MOVIE_W(?![a-z])").containsMatchIn(t)
        // "Netflix pe X chalao" / "X netflix pe chalao" / "play X on netflix"
        if (plat != null) {
            val p = plat.first
            val withoutPlat = (t.substring(0, plat.second.first) + " " + t.substring(plat.second.last + 1)).replace(Regex("\\s+"), " ").trim()
            val origNoPlat = (raw.substring(0, plat.second.first) + " " + raw.substring(plat.second.last + 1)).replace(Regex("\\s+"), " ").trim()
            if (p == Platform.YOUTUBE && !hasMovieWord) return null   // "youtube pe X chalao" = YouTube video search (existing feature)
            // the platform must be addressed as a place ("netflix pe …", "… on netflix") or the sentence must be about a movie —
            // so "whatsapp archive chat kholo" / "airtel ka recharge" never become movies
            val before = t.substring(0, plat.second.first).trimEnd(); val after = t.substring(plat.second.last + 1).trimStart()
            val asPlace = Regex("(?:^|\\s)(?:on|in)$").containsMatchIn(before) || Regex("^(?:pe|par|pe se|par se|mein|me)(?:\\s|$)").containsMatchIn(after)
            if (!asPlace && !hasMovieWord) return null
            val m1 = Regex("^(?:(?:pe|par|par se|pe se|mein|me|on)\\s+)?(.+?)\\s+(?:(?:pe|par|mein|me)\\s+)?$PLAY_V$").find(withoutPlat)
            val m2 = Regex("^(?:play|watch|stream|open)\\s+(.+?)(?:\\s+(?:on|in))?$").find(withoutPlat)
            val m = m1 ?: m2 ?: return null
            val title = cleanTitle(origNoPlat.substring(m.groups[1]!!.range.first.coerceAtMost(origNoPlat.length), (m.groups[1]!!.range.last + 1).coerceAtMost(origNoPlat.length)))
                .replace(Regex("(?i)^(?:pe|par|on)\\s+"), "").replace(Regex("(?i)\\s+(?:pe|par|on|mein|me)$"), "").trim()
            if (title.isBlank() || title.split(" ").size > 10) return null
            if (Regex("^(?:app|ko|kuch|koi|ek)$").matches(title.lowercase(Locale.ROOT))) return null
            return Ask.Play(title, p)
        }
        if (!hasMovieWord) return null
        Regex("^(.+?\\s+$MOVIE_W)\\s+(?:$PLAY_V|dekhni hai|dekhna hai|dekhni h)$").find(t)?.let { m ->
            val title = cleanTitle(orig(raw, m.groups[1]!!.range)); if (title.isNotBlank()) return Ask.Play(title) }
        Regex("^(?:play|watch|stream) (?:the )?(?:$MOVIE_W )?(.+?)(?: $MOVIE_W)?$").find(t)?.let { m ->
            val title = cleanTitle(orig(raw, m.groups[1]!!.range)); if (title.isNotBlank()) return Ask.Play(title) }
        Regex("^$MOVIE_W\\s+(.+?)\\s+$PLAY_V$").find(t)?.let { m -> val title = cleanTitle(orig(raw, m.groups[1]!!.range)); if (title.isNotBlank()) return Ask.Play(title) }
        return null
    }

    /** v1.71: "Dangal ka trailer dikhao", "Dangal ki rating kya hai", "Panchayat kis app pe hai", "X kahan dekh sakte hain" → info, not playback. */
    fun isInfoAsk(text: String): Boolean {
        val t = text.lowercase(Locale.ROOT)
        return Regex("(?<![a-z])(?:trailer|teaser|rating|ratings|imdb|review|reviews|cast|star ?cast|director|box ?office|release date|kab release|kab aayegi|kab aaegi|story kya|kahani kya|ke baare mein|ke bare me|ke bare mein|details|jaankari|jankari)(?![a-z])").containsMatchIn(t) ||
            Regex("(?<![a-z])(?:kis|kaun ?se|kaunsi|konse|konsi|which) (?:app|ott|platform|channel)(?![a-z])").containsMatchIn(t) ||
            Regex("(?<![a-z])(?:kahan|kaha|kidhar|where)(?: pe| par)? (?:dekh|dekhein|dekhe|dekhu|milegi|milega|stream|available|watch)").containsMatchIn(t) ||
            Regex("(?<![a-z])where (?:can i |to |do i )?(?:watch|stream)(?![a-z])").containsMatchIn(t) ||
            Regex("(?<![a-z])(?:kaisi|kaisa) (?:movie|film|series|web series|show) hai(?![a-z])").containsMatchIn(t)
    }

    private fun orig(raw: String, r: IntRange): String = raw.substring(r.first.coerceIn(0, raw.length), (r.last + 1).coerceIn(0, raw.length))

    // ------------------------------------------------------------------ bare title ("Karen, Pushpa 2" / "Karen, Jawan movie")

    private val NOT_TITLE = setOf("kya", "kaise", "kyu", "kyun", "kyon", "kab", "kaun", "kaunsa", "kahan", "kitna", "kitne", "what", "how", "why", "when",
        "who", "where", "which", "batao", "bata", "bolo", "karo", "kar", "do", "de", "hai", "hain", "tha", "kholo", "open", "band", "on", "off", "call",
        "message", "bhejo", "send", "set", "alarm", "timer", "reminder", "torch", "volume", "wifi", "bluetooth", "screenshot", "weather", "mausam",
        "news", "time", "date", "gaana", "gana", "song", "songs", "music", "photo", "image", "video", "ok", "okay", "haan", "nahi", "thanks", "thank",
        "hello", "hi", "hey", "bye", "good", "morning", "night", "mujhe", "main", "mai", "tum", "aap", "is", "the", "a", "please", "plz", "stop", "ruko")

    /** A short utterance that might be only a title (no verb, no question). Returns the candidate title or null. */
    fun bareCandidate(text: String): String? {
        val t = text.trim().trim('.', '!', ',').trim()
        if (t.isEmpty() || t.contains('?') || t.length > 60) return null
        val words = norm(t).split(" ").filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 6) return null
        val hasMovieWord = words.last() in setOf("movie", "film", "picture", "series")
        val core = if (hasMovieWord) words.dropLast(1) else words
        if (core.isEmpty()) return null
        if (core.any { it in NOT_TITLE }) return null
        if (!hasMovieWord && core.size == 1 && core[0].length < 3) return null
        return cleanTitle(t)
    }

    data class TitleGuess(val isTitle: Boolean, val title: String, val year: Int?)
    const val CLASSIFY_SYSTEM = "You classify a short voice command for an Indian phone assistant. Reply with JSON only."
    fun classifyPrompt(text: String) = "Is this utterance only the name of a movie or TV/web show (Indian or international), with no other request? " +
        "Utterance: \"${text.take(80)}\". Reply JSON {\"isTitle\": true|false, \"title\": \"official title\", \"year\": number|null}."

    /** Gemini's {isTitle,title,year} (tolerates ```json fences and extra text). */
    fun parseTitleGuess(reply: String?): TitleGuess? = try {
        val o = JSONObject(jsonPart(reply ?: ""))
        TitleGuess(o.optBoolean("isTitle", false), o.optString("title", "").trim(), o.optInt("year", 0).takeIf { it in 1890..2100 })
    } catch (_: Exception) { null }

    /** Bare-title decision: [reply] = the classifier's answer. Play only when it says it IS a title. */
    fun bareDecision(text: String, reply: String?): Ask.Play? {
        val cand = bareCandidate(text) ?: return null
        val g = parseTitleGuess(reply) ?: return null
        if (!g.isTitle) return null
        return Ask.Play(g.title.ifBlank { cand })
    }

    // ------------------------------------------------------------------ availability ("where can X be streamed in India?")

    data class Avail(val platform: Platform, val free: Boolean, val url: String?)
    const val AVAIL_SYSTEM = "You help an Indian user find where a movie or show can be watched LEGALLY in India. Reply with JSON only. Never suggest piracy sites."
    fun availPrompt(title: String) = "Where can \"${title.take(80)}\" be streamed in India right now? Choose ONLY from: " +
        ALL.joinToString(", ") { it.label } + ". Prefer a platform where it is FREE (with ads) if one has it. " +
        "Answer JSON {\"platform\": \"one of those names\", \"free\": true|false, \"url\": \"https link on that platform's own site, or null\"}."

    /** Gemini's availability answer → an allowed platform (else null). A URL is kept only if it is https on that platform's own domain. */
    fun parseAvail(reply: String?): Avail? = try {
        val o = JSONObject(jsonPart(reply ?: ""))
        val p = platformOf(o.optString("platform", "")) ?: findPlatform(o.optString("platform", ""))?.first
        if (p == null) null else {
            val url = o.optString("url", "").trim().takeIf { it.isNotEmpty() && it != "null" && p.owns(it) }
            Avail(p, if (o.has("free")) o.optBoolean("free", p.free) else p.free, url)
        }
    } catch (_: Exception) { null }

    // ------------------------------------------------------------------ choosing what to open

    sealed class Target {
        abstract val platform: Platform
        val inApp: Boolean get() = this is ArchiveFile || this is YouTubeEmbed
        /** In-app player: Internet Archive public-domain MP4 (ExoPlayer). */
        data class ArchiveFile(val identifier: String, val mp4Url: String, val title: String) : Target() { override val platform get() = Platform.ARCHIVE }
        /** In-app player: official YouTube IFrame embed (the video's own player; no stream extraction). */
        data class YouTubeEmbed(val videoId: String) : Target() { override val platform get() = Platform.YOUTUBE }
        /** The platform's app (setPackage) or its site in the browser. */
        data class Open(override val platform: Platform, val url: String, val pkg: String?) : Target()
    }

    /**
     * The ordered plan of platforms to try (the Android side opens the first that launches).
     * - He named a platform → only that one (his choice wins; its app if installed, else its site).
     * - The lookup found a FREE platform → it goes first; a paid one (Netflix / Prime / free=false) only if its app is installed.
     * - Then the free-first order (installed apps), Netflix / Prime if installed, and finally YouTube / Archive on the web.
     */
    fun plan(title: String, explicit: Platform?, avail: Avail?, installed: (Platform) -> String?): List<Target.Open> {
        fun open(p: Platform, url: String? = null) = Target.Open(p, url ?: p.searchUrl(title), installed(p))
        if (explicit != null) return listOf(open(explicit, avail?.takeIf { it.platform == explicit }?.url))
        val out = LinkedHashMap<Platform, Target.Open>()
        if (avail != null) {
            val freeHere = avail.free && avail.platform.free
            if (freeHere || installed(avail.platform) != null) out[avail.platform] = open(avail.platform, avail.url)
        }
        for (p in FREE_ORDER) if (p.pkgs.isNotEmpty() && installed(p) != null && p !in out) out[p] = open(p)
        for (p in PAID_ORDER) if (installed(p) != null && p !in out) out[p] = open(p)
        for (p in listOf(Platform.YOUTUBE, Platform.MXPLAYER, Platform.ARCHIVE)) if (p !in out) out[p] = open(p)
        return out.values.toList()
    }

    /** Should we try an in-app source first? Only for free in-app-capable platforms (YouTube embed / Archive). */
    fun wantsInApp(explicit: Platform?, avail: Avail?): Platform? {
        if (explicit != null) return explicit.takeIf { it == Platform.YOUTUBE || it == Platform.ARCHIVE }
        val p = avail?.platform ?: return null
        return p.takeIf { (it == Platform.YOUTUBE || it == Platform.ARCHIVE) && avail.free }
    }

    fun sayOpening(title: String, t: Target): String = if (t.inApp) "$title app mein chala rahi hoon (${t.platform.label})."
        else "$title ${t.platform.label} pe khol rahi hoon."

    // ------------------------------------------------------------------ YouTube helpers (official player only)

    private val YT_ID = Regex("^[A-Za-z0-9_-]{11}$")
    fun isVideoId(s: String?): Boolean = s != null && YT_ID.matches(s)
    /** Video id from a youtube.com/watch?v= / youtu.be / embed / shorts URL (https, YouTube's own domain only). */
    fun youtubeId(url: String?): String? {
        if (!Platform.YOUTUBE.owns(url)) return null
        val u = URI(url!!)
        val host = u.host.lowercase(Locale.ROOT)
        val id = when {
            host.endsWith("youtu.be") -> u.path.trim('/').substringBefore('/')
            u.path.startsWith("/watch") -> (u.rawQuery ?: "").split('&').firstOrNull { it.startsWith("v=") }?.substring(2)
            u.path.startsWith("/embed/") || u.path.startsWith("/shorts/") || u.path.startsWith("/live/") -> u.path.split('/').getOrNull(2)
            else -> null
        }
        return id?.takeIf { isVideoId(it) }
    }
    fun embedUrl(id: String) = "https://www.youtube.com/embed/$id?autoplay=1&playsinline=1&rel=0"
    fun oembedUrl(id: String) = "https://www.youtube.com/oembed?url=" + enc("https://www.youtube.com/watch?v=$id") + "&format=json"
    /** oEmbed reply is valid (the video exists and is public/embeddable metadata). */
    fun oembedOk(json: String?): Boolean = try { JSONObject(json ?: "").optString("title").isNotBlank() } catch (_: Exception) { false }
    const val YT_ID_SYSTEM = "You find official YouTube uploads. Reply with JSON only."
    fun ytIdPrompt(title: String) = "Give the YouTube video ID of the official full movie \"${title.take(80)}\" uploaded by its rights holder (studio / label / official channel), " +
        "free to watch in India. If you are not sure such an official upload exists, return null. JSON {\"videoId\": \"11-char id or null\", \"channel\": \"name\"}."
    fun parseYtId(reply: String?): String? = try { JSONObject(jsonPart(reply ?: "")).optString("videoId").takeIf { isVideoId(it) } } catch (_: Exception) { null }
    /** YouTube Data API v3 search (only when he already saved a YouTube key). */
    fun ytSearchApi(title: String, key: String) = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoDuration=long&videoEmbeddable=true&maxResults=5&regionCode=IN&q=" +
        enc("$title full movie") + "&key=" + enc(key)
    fun parseYtSearch(json: String?): String? = try {
        val items = JSONObject(json ?: "").optJSONArray("items") ?: JSONArray()
        (0 until items.length()).asSequence().mapNotNull { items.getJSONObject(it).optJSONObject("id")?.optString("videoId") }.firstOrNull { isVideoId(it) }
    } catch (_: Exception) { null }

    // ------------------------------------------------------------------ Internet Archive (public domain only)

    fun archiveSearchUrl(title: String) = "https://archive.org/advancedsearch.php?q=" + enc("title:(${title.replace(Regex("[()\":]"), " ").trim()}) AND mediatype:movies") +
        "&fl[]=identifier&fl[]=title&fl[]=year&fl[]=licenseurl&fl[]=collection&rows=5&output=json"
    fun archiveMetaUrl(id: String) = "https://archive.org/metadata/" + enc(id)

    data class ArchiveDoc(val identifier: String, val title: String, val year: Int?, val license: String, val collections: List<String>)
    private val PD_COLLECTIONS = setOf("feature_films", "publicdomainmovies", "public_domain_movies", "classic_cinema", "silent_films", "prelinger")

    fun parseArchiveSearch(json: String?): List<ArchiveDoc> = try {
        val docs = JSONObject(json ?: "").getJSONObject("response").getJSONArray("docs")
        (0 until docs.length()).map { i ->
            val d = docs.getJSONObject(i)
            val coll = when (val c = d.opt("collection")) { is JSONArray -> (0 until c.length()).map { c.getString(it) }; is String -> listOf(c); else -> emptyList() }
            val year = d.opt("year")?.toString()?.take(4)?.toIntOrNull()
            ArchiveDoc(d.optString("identifier"), d.optString("title"), year, d.optString("licenseurl", ""), coll)
        }.filter { it.identifier.isNotBlank() }
    } catch (_: Exception) { emptyList() }

    /** Public domain / Creative Commons or a public-domain film collection — anything else (user uploads of studio films) is skipped. */
    fun archiveLegal(d: ArchiveDoc): Boolean =
        Regex("(?i)publicdomain|creativecommons").containsMatchIn(d.license) || d.collections.any { it.lowercase(Locale.ROOT) in PD_COLLECTIONS }

    /** Best legal match whose title really is the asked title. */
    fun pickArchive(title: String, docs: List<ArchiveDoc>, year: Int? = null): ArchiveDoc? {
        val want = norm(title)
        return docs.filter { archiveLegal(it) }.filter { val h = norm(it.title); h == want || h.startsWith("$want ") || want.startsWith("$h ") || h.contains(want) && want.length >= 5 }
            .sortedWith(compareBy({ if (year != null && it.year == year) 0 else 1 }, { norm(it.title).length })).firstOrNull()
    }

    /** From /metadata/<id>: the largest h.264 / MPEG4 .mp4 file → its download URL. */
    fun pickArchiveMp4(id: String, metaJson: String?): String? = try {
        val o = JSONObject(metaJson ?: "")
        val files = o.optJSONArray("files") ?: JSONArray()
        val server = "https://archive.org/download/" + enc(id).replace("+", "%20") + "/"
        (0 until files.length()).map { files.getJSONObject(it) }
            .filter { it.optString("name").lowercase(Locale.ROOT).endsWith(".mp4") }
            .filter { val f = it.optString("format").lowercase(Locale.ROOT); f.contains("h.264") || f.contains("mpeg4") || f.contains("mp4") }
            .sortedWith(compareBy({ if (it.optString("format").lowercase(Locale.ROOT).contains("h.264")) 0 else 1 }, { -(it.optString("size").toLongOrNull() ?: 0L) }))
            .firstOrNull()?.let { server + it.optString("name").split('/').joinToString("/") { p -> enc(p).replace("+", "%20") } }
    } catch (_: Exception) { null }

    /** The JSON object inside a model reply (```json fences / prose around it). */
    fun jsonPart(s: String): String { val a = s.indexOf('{'); val b = s.lastIndexOf('}'); return if (a >= 0 && b > a) s.substring(a, b + 1) else s }
}

/** v1.68 Watch Later: his saved movies (title + platform found, if any). Case-insensitive de-dupe. Pure list ops + JSON. */
object WatchLater {
    data class Item(val title: String, val platform: String? = null, val addedAt: Long = 0L)

    fun key(t: String) = MovieCore.norm(t)
    fun add(list: List<Item>, item: Item): List<Item> {
        if (item.title.isBlank()) return list
        val i = list.indexOfFirst { key(it.title) == key(item.title) }
        return if (i >= 0) list.toMutableList().also { if (item.platform != null) it[i] = it[i].copy(platform = item.platform) } else list + item
    }
    fun remove(list: List<Item>, title: String): Pair<List<Item>, Item?> {
        val k = key(title)
        val hit = list.firstOrNull { key(it.title) == k } ?: list.firstOrNull { key(it.title).contains(k) && k.length >= 3 } ?: return list to null
        return list.filter { it !== hit } to hit
    }
    fun find(list: List<Item>, title: String): Item? { val k = key(title); return list.firstOrNull { key(it.title) == k } ?: list.firstOrNull { k.length >= 3 && key(it.title).contains(k) } }
    fun at(list: List<Item>, index: Int): Item? = if (list.isEmpty()) null else if (index < 0) list.last() else list.getOrNull(index)

    fun toJson(list: List<Item>): String = JSONArray().apply { list.forEach { put(JSONObject().put("t", it.title).put("p", it.platform ?: JSONObject.NULL).put("a", it.addedAt)) } }.toString()
    fun fromJson(s: String?): List<Item> = try {
        val a = JSONArray(s ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map { Item(it.optString("t"), it.optString("p").takeIf { p -> p.isNotBlank() && p != "null" }, it.optLong("a")) }.filter { it.title.isNotBlank() }
    } catch (_: Exception) { emptyList() }

    fun speak(list: List<Item>): String = if (list.isEmpty()) "Watch later list khaali hai. Bolo: \"<movie> watchlist mein daal do\"."
        else "Watch later mein ${list.size} ${if (list.size == 1) "movie hai" else "movies hain"}: " + list.take(10).mapIndexed { i, it -> "${i + 1}. ${it.title}" }.joinToString(", ") + "."
}
