package com.nishant.jarvis.os

import com.nishant.jarvis.CricketLive
import com.nishant.jarvis.JarvisApp
import com.nishant.jarvis.MovieCore
import com.nishant.jarvis.NetError
import com.nishant.jarvis.NewsLive
import com.nishant.jarvis.Weather
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** (url, headers) → response body. Throws [NetError] on a non-2xx answer. Injected in tests. */
typealias KarenHttp = (String, Map<String, String>) -> String

/**
 * v1.71 Karen free APIs — one pure core with an injectable HTTP function, short timeouts, an identifying User-Agent, a TTL cache and
 * a fallback chain per category. Nothing is ever invented: when every source fails the answer says so.
 *  • Weather  : Open-Meteo → MET Norway locationforecast 2.0 (coords: Open-Meteo geocoding → Nominatim)
 *  • News     : [NewsLive] chains (Google News RSS → TOI / The Hindu / NDTV / BBC Hindi; tech → Gadgets360 / Livemint / Hacker News)
 *  • Cricket  : CricketData.org (only with his key; checks `status`) → Cricinfo RSS → honest "key chahiye / score abhi nahi mila"
 *  • Movies   : INFO ONLY — TMDB (key) → OMDb (key) → Wikipedia (films) / TVmaze (series). Rating, cast, trailer LINK, where to watch
 *               with a deep link into the official app/site ([MovieCore.Platform]). No playing, no streaming, no pirate sources, no scraping.
 * Keys (tmdb / omdb / cricketdata) live only in the encrypted [SecurityService] store, never in code.
 */
object KarenApis {
    const val VERSION = "1.72.0"
    const val UA = "Karen-Android/$VERSION (+https://github.com/nishantsharma342128-netizen/Friday-android)"
    const val CONNECT_MS = 8_000
    const val READ_MS = 10_000

    const val TTL_WEATHER = 15 * 60_000L
    const val TTL_NEWS = 10 * 60_000L
    const val TTL_CRICKET = 60_000L
    const val TTL_MOVIES = 24 * 60 * 60_000L

    // key slots (KeyHome / AI Brain) — values in SecurityService under [secretName]
    const val TMDB = "tmdb"
    const val OMDB = "omdb"
    const val CRICKETDATA = "cricketdata"
    val KEY_SLOTS = listOf(TMDB, OMDB, CRICKETDATA)
    fun secretName(slot: String) = "api_$slot"

    /** Credits / attribution shown in About (TMDB terms require the exact sentence). */
    const val TMDB_NOTICE = "This product uses the TMDB API but is not endorsed or certified by TMDB."
    val CREDITS: String = listOf(
        "Data sources (free APIs):",
        "• Mausam: Open-Meteo (open-meteo.com, CC BY 4.0) aur MET Norway (api.met.no, CC BY 4.0). Jagah: © OpenStreetMap contributors (Nominatim, ODbL).",
        "• Movies: $TMDB_NOTICE Where-to-watch data: JustWatch (via TMDB). OMDb API, Wikipedia (CC BY-SA), TVmaze (CC BY-SA).",
        "• News: publishers ke RSS feeds (sirf headline + link), Google News, Hacker News API.",
        "• Cricket: CricketData.org (aapki key), ESPNcricinfo RSS."
    ).joinToString("\n")

    @Volatile var clock: () -> Long = { System.currentTimeMillis() }
    /** slot → key ("" = none). Production reads the encrypted store; tests replace it. */
    @Volatile var keys: (String) -> String = { slot ->
        try { JarvisApp.ctx?.let { SecurityService.secret(it, secretName(slot)) } ?: "" } catch (_: Throwable) { "" }
    }

    val defaultHttp: KarenHttp = { url, headers ->
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = CONNECT_MS; c.readTimeout = READ_MS
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            if (code !in 200..299) throw NetError(code, (c.errorStream?.bufferedReader()?.use { it.readText() } ?: "").take(200))
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
    @Volatile var http: KarenHttp = defaultHttp

    // ------------------------------------------------------------------ TTL cache
    class Cache(private val now: () -> Long) {
        private val map = LinkedHashMap<String, Pair<Long, String>>()
        @Synchronized fun get(key: String, ttl: Long): String? {
            val e = map[key] ?: return null
            return if (now() - e.first < ttl) e.second else { map.remove(key); null }
        }
        @Synchronized fun put(key: String, body: String) { map[key] = now() to body; if (map.size > 200) map.remove(map.keys.first()) }
        @Synchronized fun clear() = map.clear()
        @Synchronized fun size() = map.size
    }
    val cache = Cache { clock() }
    fun clearCache() = cache.clear()

    /**
     * One GET. The cache is used for the production HTTP ([h] == null) or when a test asks for it ([useCache]); a test's own fake
     * HTTP never sees another test's cached body. [cacheIf] keeps error-shaped 200 answers (bad key) out of the cache.
     */
    fun call(url: String, ttl: Long, h: KarenHttp? = null, useCache: Boolean = false, headers: Map<String, String> = emptyMap(), cacheIf: (String) -> Boolean = { true }): String {
        val on = useCache || h == null
        if (on) cache.get(url, ttl)?.let { return it }
        val body = (h ?: http)(url, headers)
        if (on && cacheIf(body)) cache.put(url, body)
        return body
    }
    /** Adapter for the older `(String) -> String` fetchers ([NewsLive], [CricketLive]). */
    fun getter(ttl: Long, h: KarenHttp? = null, useCache: Boolean = false): (String) -> String = { u -> call(u, ttl, h, useCache) }

    fun enc(s: String): String = URLEncoder.encode(s.trim(), "UTF-8")
    private fun r4(d: Double) = String.format(Locale.ROOT, "%.4f", d)
    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k, "").trim()
    fun stripHtml(s: String): String = s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&#039;", "'").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()

    // ================================================================== WEATHER
    data class Wx(val report: Weather.Report, val source: String)

    fun openMeteoUrl(lat: Double, lon: Double) = "https://api.open-meteo.com/v1/forecast?latitude=${r4(lat)}&longitude=${r4(lon)}" +
        "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m" +
        "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1"
    fun metUrl(lat: Double, lon: Double) = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${r4(lat)}&lon=${r4(lon)}"

    fun parseOpenMeteo(json: String, place: String): Weather.Report {
        val j = JSONObject(json)
        val c = j.getJSONObject("current")
        val d = j.getJSONObject("daily")
        return Weather.Report(
            place, c.optDouble("temperature_2m"), c.optDouble("apparent_temperature"), c.optInt("relative_humidity_2m"),
            c.optInt("weather_code"), c.optDouble("wind_speed_10m"),
            d.getJSONArray("temperature_2m_max").optDouble(0), d.getJSONArray("temperature_2m_min").optDouble(0),
            d.optJSONArray("precipitation_probability_max")?.optInt(0, 0) ?: 0)
    }

    /** MET Norway symbol_code ("partlycloudy_day", "heavyrainshowers") → the WMO code [Weather.describe] speaks. */
    fun metCode(symbol: String): Int {
        val s = symbol.substringBefore('_').lowercase(Locale.ROOT)
        return when {
            s.contains("thunder") -> 95
            s.contains("sleet") -> 66
            s.contains("snow") -> 71
            s.startsWith("heavyrain") -> 65
            s.startsWith("lightrain") -> 51
            s.contains("rain") -> 61
            s == "fog" -> 45
            s == "cloudy" -> 3
            s == "partlycloudy" || s == "fair" -> 2
            s == "clearsky" -> 0
            else -> 3
        }
    }

    /**
     * MET Norway compact forecast → [Weather.Report]. "Feels like" = air temperature (MET compact has no apparent temperature);
     * rain chance = share of the next 24 hourly slots with ≥ 0.1 mm forecast (MET compact has no probability field).
     */
    fun parseMetNo(json: String, place: String): Weather.Report {
        val ts = JSONObject(json).getJSONObject("properties").getJSONArray("timeseries")
        if (ts.length() == 0) throw NetError(0, "MET: empty timeseries")
        val first = ts.getJSONObject(0).getJSONObject("data")
        val inst = first.getJSONObject("instant").getJSONObject("details")
        val temp = inst.getDouble("air_temperature")
        val sym = first.optJSONObject("next_1_hours")?.optJSONObject("summary")?.optString("symbol_code")
            ?: first.optJSONObject("next_6_hours")?.optJSONObject("summary")?.optString("symbol_code") ?: "cloudy"
        var max = temp; var min = temp; var wet = 0; var slots = 0
        for (i in 0 until minOf(24, ts.length())) {
            val d = ts.getJSONObject(i).getJSONObject("data")
            val t = d.getJSONObject("instant").getJSONObject("details").optDouble("air_temperature", temp)
            if (!t.isNaN()) { max = maxOf(max, t); min = minOf(min, t) }
            val p = d.optJSONObject("next_1_hours")?.optJSONObject("details")?.optDouble("precipitation_amount", Double.NaN) ?: Double.NaN
            if (!p.isNaN()) { slots++; if (p >= 0.1) wet++ }
        }
        val rain = if (slots == 0) 0 else Math.round(wet * 100.0 / slots).toInt()
        return Weather.Report(place, temp, temp, inst.optDouble("relative_humidity", 0.0).let { if (it.isNaN()) 0 else Math.round(it).toInt() },
            metCode(sym), inst.optDouble("wind_speed", 0.0) * 3.6, max, min, rain)
    }

    /** Open-Meteo → MET Norway. Throws the last error only when both fail. */
    fun weather(lat: Double, lon: Double, place: String, h: KarenHttp? = null, tried: MutableList<String>? = null, useCache: Boolean = false): Wx {
        var last: Exception? = null
        try {
            val r = parseOpenMeteo(call(openMeteoUrl(lat, lon), TTL_WEATHER, h, useCache), place)
            tried?.add("Open-Meteo: ok"); return Wx(r, "Open-Meteo")
        } catch (e: Exception) { last = e; tried?.add("Open-Meteo: ${e.message?.take(60)}") }
        try {
            val r = parseMetNo(call(metUrl(lat, lon), TTL_WEATHER, h, useCache), place)
            tried?.add("MET Norway: ok"); return Wx(r, "MET Norway")
        } catch (e: Exception) { last = e; tried?.add("MET Norway: ${e.message?.take(60)}") }
        throw last ?: NetError(0, "weather unavailable")
    }

    fun parseOpenMeteoGeo(json: String, city: String): Triple<Double, Double, String>? {
        val arr = JSONObject(json).optJSONArray("results") ?: return null
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return Triple(o.getDouble("latitude"), o.getDouble("longitude"), o.optString("name", city))
    }
    fun parseNominatim(json: String, city: String): Triple<Double, Double, String>? {
        val arr = JSONArray(json)
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        val lat = o.optString("lat").toDoubleOrNull() ?: return null
        val lon = o.optString("lon").toDoubleOrNull() ?: return null
        return Triple(lat, lon, o.optString("name").ifBlank { city })
    }

    /** City → coordinates: Open-Meteo geocoding → Nominatim (OSM). Null = no source knows the place. */
    fun geocode(city: String, h: KarenHttp? = null, tried: MutableList<String>? = null, useCache: Boolean = false): Triple<Double, Double, String>? {
        try {
            val g = parseOpenMeteoGeo(call("https://geocoding-api.open-meteo.com/v1/search?name=${enc(city)}&count=1&language=en&format=json", TTL_MOVIES, h, useCache), city)
            tried?.add("Open-Meteo geocode: ${if (g != null) "ok" else "0"}")
            if (g != null) return g
        } catch (e: Exception) { tried?.add("Open-Meteo geocode: ${e.message?.take(60)}") }
        try {
            val g = parseNominatim(call("https://nominatim.openstreetmap.org/search?q=${enc(city)}&format=json&limit=1", TTL_MOVIES, h, useCache), city)
            tried?.add("Nominatim: ${if (g != null) "ok" else "0"}")
            return g
        } catch (e: Exception) { tried?.add("Nominatim: ${e.message?.take(60)}") }
        return null
    }

    // ================================================================== NEWS
    /** "India + tech daily" through [NewsLive.daily] with the news TTL. */
    fun newsDaily(hindi: Boolean, h: KarenHttp? = null, tried: MutableList<String>? = null, useCache: Boolean = false): NewsLive.Answer =
        NewsLive.daily(hindi, getter(TTL_NEWS, h, useCache), 4, tried)
    fun news(topic: String?, hindi: Boolean, h: KarenHttp? = null, tried: MutableList<String>? = null, useCache: Boolean = false): NewsLive.Answer =
        NewsLive.fetch(topic, hindi, getter(TTL_NEWS, h, useCache), 5, tried)

    // ================================================================== CRICKET
    const val CRICAPI = "https://api.cricapi.com/v1/currentMatches"
    data class CricData(val ok: Boolean, val reason: String, val matches: List<CricketLive.Match>)

    private fun shortName(n: String) = n.trim().split(" ").filter { it.isNotBlank() }.let { if (it.size == 1) it[0].take(3).uppercase(Locale.ROOT) else it.joinToString("") { w -> w.take(1).uppercase(Locale.ROOT) } }

    /** CricketData.org currentMatches. A bad key answers HTTP 200 with `status:"failure"` — so [CricData.ok] reads `status`, not the code. */
    fun parseCricData(json: String): CricData {
        val o = JSONObject(json)
        val status = o.optString("status")
        if (!status.equals("success", true)) return CricData(false, o.optString("reason").ifBlank { status.ifBlank { "unknown" } }, emptyList())
        val arr = o.optJSONArray("data") ?: return CricData(true, "", emptyList())
        val out = ArrayList<CricketLive.Match>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val teams = m.optJSONArray("teams")
            val t1 = teams?.optString(0).orEmpty().trim(); val t2 = teams?.optString(1).orEmpty().trim()
            if (t1.isBlank() || t2.isBlank()) continue
            val info = m.optJSONArray("teamInfo")
            fun sn(team: String): String {
                if (info != null) for (k in 0 until info.length()) { val ti = info.optJSONObject(k) ?: continue; if (ti.optString("name").equals(team, true)) ti.optString("shortname").takeIf { it.isNotBlank() }?.let { return it } }
                return shortName(team)
            }
            val i1 = ArrayList<CricketLive.Inn>(); val i2 = ArrayList<CricketLive.Inn>()
            m.optJSONArray("score")?.let { sc ->
                for (k in 0 until sc.length()) {
                    val s = sc.optJSONObject(k) ?: continue
                    val inn = CricketLive.Inn(s.optInt("r"), s.optInt("w"), s.optDouble("o", 0.0).let { if (it.isNaN()) 0.0 else it })
                    val label = s.optString("inning").lowercase(Locale.ROOT)
                    if (label.startsWith(t2.lowercase(Locale.ROOT)) && !label.startsWith(t1.lowercase(Locale.ROOT))) i2.add(inn) else i1.add(inn)
                }
            }
            val ended = m.optBoolean("matchEnded", false); val started = m.optBoolean("matchStarted", false)
            val name = m.optString("name")
            out.add(CricketLive.Match(m.optString("id"), t1, sn(t1), t2, sn(t2), name.substringAfter(", ", "").take(60), "", m.optString("matchType"),
                if (ended) "Complete" else if (started) "In Progress" else "Preview", m.optString("status"), i1, i2, "CricketData.org"))
        }
        return CricData(true, "", out)
    }

    const val NO_KEY_HINT = "Pakka live score ke liye CricketData.org ki free key chahiye: Saari settings → AI Brain → Baaki keys → \"CricketData\"."

    /**
     * CricketData.org (only with a key) → Cricinfo RSS → honest message. Never states a score it did not read; never scrapes HTML.
     * [key] null = the saved key.
     */
    fun cricket(q: String, key: String? = null, h: KarenHttp? = null, tried: MutableList<String>? = null, useCache: Boolean = false): CricketLive.Answer {
        val k = (key ?: try { keys(CRICKETDATA) } catch (_: Throwable) { "" }).trim()
        var badKey = false
        if (k.isNotEmpty()) {
            try {
                val cd = parseCricData(call("$CRICAPI?apikey=${enc(k)}&offset=0", TTL_CRICKET, h, useCache, cacheIf = { it.contains("\"success\"") }))
                if (!cd.ok) { badKey = true; tried?.add("CricketData.org: ${cd.reason.take(60)}") }
                else {
                    tried?.add("CricketData.org: ${cd.matches.size} matches")
                    if (cd.matches.isNotEmpty()) return CricketLive.answer(q, cd.matches, "CricketData.org")
                }
            } catch (e: Exception) { tried?.add("CricketData.org: ${e.message?.take(60)}") }
        } else tried?.add("CricketData.org: key nahi")
        try {
            val ci = CricketLive.parseCricinfoRss(call(CricketLive.CRICINFO_RSS, TTL_CRICKET, h, useCache))
            tried?.add("Cricinfo RSS: ${ci.size} matches")
            if (ci.isNotEmpty()) return CricketLive.answer(q, ci, "Cricinfo")
        } catch (e: Exception) { tried?.add("Cricinfo RSS: ${e.message?.take(60)}") }
        val text = when {
            badKey -> "❌ CricketData key kaam nahi kar rahi (galat ya expired) — AI Brain mein nayi key daalo. Cricinfo se bhi score abhi nahi mila. Main andaza nahi lagaungi."
            k.isEmpty() -> "❌ Live score abhi nahi mila (Cricinfo RSS se kuch nahi aaya). Main andaza nahi lagaungi.\n$NO_KEY_HINT"
            else -> "❌ Live score abhi kisi source se nahi mila (CricketData.org, Cricinfo). Net check karke dobara pucho — main andaza nahi lagaungi."
        }
        val spoken = if (k.isEmpty()) "Score abhi nahi mila. Pakka score ke liye CricketData ki free key chahiye." else "Live score abhi nahi mil paya, main andaza nahi lagaungi."
        return CricketLive.Answer(text, spoken, if (k.isEmpty()) "Cricinfo" else "CricketData.org, Cricinfo", emptyList(), false)
    }

    // ================================================================== MOVIES (info only)
    enum class Aspect { INFO, RATING, TRAILER, WHERE, CAST }

    data class MovieInfo(
        val title: String, val year: String, val kind: String, val rating: String?, val overview: String, val cast: List<String>,
        val director: String?, val genres: List<String>, val trailer: String?, val trailerIsSearch: Boolean,
        val providers: List<String>, val platform: MovieCore.Platform?, val watchUrl: String?, val providersLink: String?,
        val source: String, val link: String?
    )

    data class MovieAnswer(val text: String, val spoken: String, val info: MovieInfo?, val source: String, val ok: Boolean)

    fun ytSearch(title: String, year: String) = "https://www.youtube.com/results?search_query=" + enc("$title ${year.take(4)} official trailer".replace(Regex("\\s+"), " "))

    /** First provider name that is an official platform we know → (platform, deep link into its app/site search). */
    fun platformFor(providers: List<String>, title: String): Pair<MovieCore.Platform, String>? {
        for (p in providers) {
            val pl = MovieCore.platformOf(p) ?: MovieCore.findPlatform(p)?.first ?: continue
            return pl to pl.searchUrl(title)
        }
        return null
    }

    private fun tmdbAuth(key: String): Pair<String, Map<String, String>> =
        if (key.startsWith("eyJ") && key.length > 60) "" to mapOf("Authorization" to "Bearer $key", "accept" to "application/json")
        else "api_key=${enc(key)}&" to emptyMap()

    fun tmdbSearchUrl(q: String, auth: String) = "https://api.themoviedb.org/3/search/multi?${auth}query=${enc(q)}&include_adult=false&language=en-IN&region=IN&page=1"
    fun tmdbDetailUrl(type: String, id: Long, auth: String) = "https://api.themoviedb.org/3/$type/$id?${auth}language=en-IN&append_to_response=credits,videos,watch/providers"

    /** search/multi → (media_type, id) of the best movie/tv hit (series hint prefers tv). */
    fun parseTmdbSearch(json: String, preferTv: Boolean): Pair<String, Long>? {
        val arr = JSONObject(json).optJSONArray("results") ?: return null
        var first: Pair<String, Long>? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val t = o.optString("media_type")
            if (t != "movie" && t != "tv") continue
            val hit = t to o.optLong("id")
            if (first == null) first = hit
            if (preferTv == (t == "tv")) return hit
        }
        return first
    }

    fun parseTmdbDetail(json: String, type: String): MovieInfo {
        val o = JSONObject(json)
        val title = o.str("title").ifBlank { o.str("name") }
        val year = (o.str("release_date").ifBlank { o.str("first_air_date") }).take(4)
        val vote = o.optDouble("vote_average", 0.0); val count = o.optInt("vote_count", 0)
        val rating = if (count > 0 && !vote.isNaN() && vote > 0) String.format(Locale.ROOT, "%.1f/10 (TMDB, %d votes)", vote, count) else null
        val credits = o.optJSONObject("credits")
        val cast = ArrayList<String>()
        credits?.optJSONArray("cast")?.let { c -> for (i in 0 until minOf(5, c.length())) c.optJSONObject(i)?.str("name")?.takeIf { it.isNotBlank() }?.let { cast.add(it) } }
        var director: String? = null
        credits?.optJSONArray("crew")?.let { c -> for (i in 0 until c.length()) { val p = c.optJSONObject(i) ?: continue; if (p.optString("job") == "Director") { director = p.str("name"); break } } }
        if (director == null) o.optJSONArray("created_by")?.optJSONObject(0)?.str("name")?.takeIf { it.isNotBlank() }?.let { director = it }
        val genres = ArrayList<String>()
        o.optJSONArray("genres")?.let { g -> for (i in 0 until g.length()) g.optJSONObject(i)?.str("name")?.takeIf { it.isNotBlank() }?.let { genres.add(it) } }
        var trailer: String? = null
        o.optJSONObject("videos")?.optJSONArray("results")?.let { v ->
            var teaser: String? = null
            for (i in 0 until v.length()) {
                val x = v.optJSONObject(i) ?: continue
                if (x.optString("site") != "YouTube") continue
                val k = x.str("key"); if (!Regex("^[A-Za-z0-9_-]{6,20}$").matches(k)) continue
                val u = "https://www.youtube.com/watch?v=$k"
                if (x.optString("type") == "Trailer") { trailer = u; break }
                if (teaser == null && x.optString("type") == "Teaser") teaser = u
            }
            if (trailer == null) trailer = teaser
        }
        val providers = ArrayList<String>(); var pLink: String? = null
        o.optJSONObject("watch/providers")?.optJSONObject("results")?.optJSONObject("IN")?.let { inn ->
            pLink = inn.str("link").takeIf { it.startsWith("https://") }
            for (bucket in listOf("flatrate", "free", "ads", "rent", "buy")) inn.optJSONArray(bucket)?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.str("provider_name")?.takeIf { it.isNotBlank() && it !in providers }?.let { providers.add(it) }
            }
        }
        val pf = platformFor(providers, title)
        val id = o.optLong("id")
        return MovieInfo(title, year, if (type == "tv") "series" else "movie", rating, o.str("overview").take(400), cast, director, genres,
            trailer ?: ytSearch(title, year), trailer == null, providers, pf?.first, pf?.second, pLink, "TMDB", "https://www.themoviedb.org/$type/$id")
    }

    fun omdbUrl(q: String, key: String) = "https://www.omdbapi.com/?t=${enc(q)}&plot=short&apikey=${enc(key)}"

    /** OMDb by title. `Response:"False"` → null (Error says why; "Invalid API key!" is a bad key). */
    fun parseOmdb(json: String): Pair<MovieInfo?, String> {
        val o = JSONObject(json)
        if (!o.optString("Response").equals("True", true)) return null to o.optString("Error")
        fun v(k: String) = o.str(k).takeIf { it.isNotBlank() && it != "N/A" }
        val title = v("Title") ?: return null to "no title"
        val year = (v("Year") ?: "").take(4)
        val rating = v("imdbRating")?.let { r -> "$r/10 (IMDb" + (v("imdbVotes")?.let { ", $it votes" } ?: "") + ")" }
        val type = if (v("Type") == "series") "series" else "movie"
        return MovieInfo(title, year, type, rating, v("Plot") ?: "", v("Actors")?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.take(5) ?: emptyList(),
            v("Director"), v("Genre")?.split(",")?.map { it.trim() } ?: emptyList(), ytSearch(title, year), true, emptyList(), null, null, null, "OMDb",
            v("imdbID")?.let { "https://www.imdb.com/title/$it/" }) to ""
    }

    fun wikiSearchUrl(q: String, series: Boolean) = "https://en.wikipedia.org/w/rest.php/v1/search/page?q=${enc(q + if (series) " web series" else " film")}&limit=5"
    fun wikiSummaryUrl(key: String) = "https://en.wikipedia.org/api/rest_v1/page/summary/${URLEncoder.encode(key, "UTF-8").replace("+", "%20")}"

    /** Search hits → the page key of the first film/series article (description says "film" / "series"). */
    fun parseWikiSearch(json: String, series: Boolean): String? {
        val arr = JSONObject(json).optJSONArray("pages") ?: return null
        val want = if (series) Regex("(?i)series|television|tv show|sitcom|drama") else Regex("(?i)\\bfilm\\b|movie")
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val d = p.str("description") + " " + stripHtml(p.str("excerpt"))
            if (want.containsMatchIn(d) && !Regex("(?i)soundtrack|album|disambiguation").containsMatchIn(p.str("description"))) return p.str("key").ifBlank { null }
        }
        return null
    }

    fun parseWikiSummary(json: String, series: Boolean): MovieInfo? {
        val o = JSONObject(json)
        if (o.optString("type") == "disambiguation") return null
        val title = o.str("title").replace(Regex("\\s*\\([^)]*\\)$"), "").ifBlank { return null }
        val desc = o.str("description")
        val year = Regex("(1[89]|20)\\d{2}").find(desc + " " + o.str("extract").take(200))?.value ?: ""
        val page = o.optJSONObject("content_urls")?.optJSONObject("mobile")?.str("page")?.takeIf { it.startsWith("https://") }
        return MovieInfo(title, year, if (series) "series" else "movie", null, o.str("extract").take(400), emptyList(), null, emptyList(),
            ytSearch(title, year), true, emptyList(), null, null, null, "Wikipedia", page)
    }

    fun tvmazeUrl(q: String) = "https://api.tvmaze.com/singlesearch/shows?q=${enc(q)}&embed=cast"

    /** TVmaze show (+ embedded cast). webChannel / network = where it streams or airs. */
    fun parseTvmaze(json: String): MovieInfo? {
        val o = JSONObject(json)
        val title = o.str("name").ifBlank { return null }
        val year = o.str("premiered").take(4)
        val r = o.optJSONObject("rating")?.optDouble("average", Double.NaN) ?: Double.NaN
        val rating = if (!r.isNaN() && r > 0) String.format(Locale.ROOT, "%.1f/10 (TVmaze)", r) else null
        val genres = ArrayList<String>(); o.optJSONArray("genres")?.let { g -> for (i in 0 until g.length()) g.optString(i).takeIf { it.isNotBlank() }?.let { genres.add(it) } }
        val cast = ArrayList<String>()
        o.optJSONObject("_embedded")?.optJSONArray("cast")?.let { c -> for (i in 0 until minOf(5, c.length())) c.optJSONObject(i)?.optJSONObject("person")?.str("name")?.takeIf { it.isNotBlank() }?.let { cast.add(it) } }
        val ch = o.optJSONObject("webChannel")?.str("name")?.takeIf { it.isNotBlank() } ?: o.optJSONObject("network")?.str("name")?.takeIf { it.isNotBlank() }
        val providers = listOfNotNull(ch)
        val pf = platformFor(providers, title)
        return MovieInfo(title, year, "series", rating, stripHtml(o.str("summary")).take(400), cast, null, genres, ytSearch(title, year), true,
            providers, pf?.first, pf?.second, null, "TVmaze", o.str("url").takeIf { it.startsWith("https://") })
    }

    fun looksSeries(q: String) = Regex("(?i)\\b(?:series|web ?series|season|show|serial|episode)\\b").containsMatchIn(q)
    fun cleanMovieTitle(q: String) = q.replace(Regex("(?i)\\b(?:the )?(?:movie|film|picture|web ?series|series|show|serial)\\b"), " ").replace(Regex("\\s+"), " ").trim()

    /** TMDB (key) → OMDb (key) → Wikipedia / TVmaze (no key; series hint picks TVmaze first). Null = nothing found anywhere. */
    fun movie(query: String, h: KarenHttp? = null, tried: MutableList<String>? = null, useCache: Boolean = false, tmdbKey: String? = null, omdbKey: String? = null): MovieInfo? {
        val series = looksSeries(query)
        val q = cleanMovieTitle(query).ifBlank { query.trim() }
        if (q.isBlank()) return null
        val tk = (tmdbKey ?: try { keys(TMDB) } catch (_: Throwable) { "" }).trim()
        if (tk.isNotEmpty()) {
          try {
            val (auth, hdr) = tmdbAuth(tk)
            val hit = parseTmdbSearch(call(tmdbSearchUrl(q, auth), TTL_MOVIES, h, useCache, hdr), series)
            if (hit == null) tried?.add("TMDB: 0")
            else {
                val info = parseTmdbDetail(call(tmdbDetailUrl(hit.first, hit.second, auth), TTL_MOVIES, h, useCache, hdr), hit.first)
                tried?.add("TMDB: ok"); return info
            }
        } catch (e: NetError) { tried?.add(if (e.code == 401) "TMDB: key galat (401)" else "TMDB: ${e.code} ${e.message?.take(40)}") }
        catch (e: Exception) { tried?.add("TMDB: ${e.message?.take(60)}") }
        } else tried?.add("TMDB: key nahi")
        val ok = (omdbKey ?: try { keys(OMDB) } catch (_: Throwable) { "" }).trim()
        if (ok.isNotEmpty()) {
          try {
            val (info, err) = parseOmdb(call(omdbUrl(q, ok), TTL_MOVIES, h, useCache, cacheIf = { it.contains("\"Response\":\"True\"") }))
            tried?.add("OMDb: " + (if (info != null) "ok" else err.ifBlank { "0" }.take(40)))
            if (info != null) return info
        } catch (e: Exception) { tried?.add("OMDb: ${e.message?.take(60)}") }
        } else tried?.add("OMDb: key nahi")
        val wiki: () -> MovieInfo? = {
            try {
                val key = parseWikiSearch(call(wikiSearchUrl(q, series), TTL_MOVIES, h, useCache), series)
                val info = key?.let { parseWikiSummary(call(wikiSummaryUrl(it), TTL_MOVIES, h, useCache), series) }
                tried?.add("Wikipedia: ${if (info != null) "ok" else "0"}"); info
            } catch (e: Exception) { tried?.add("Wikipedia: ${e.message?.take(60)}"); null }
        }
        val tvmaze: () -> MovieInfo? = {
            try {
                val info = parseTvmaze(call(tvmazeUrl(q), TTL_MOVIES, h, useCache))
                tried?.add("TVmaze: ${if (info != null) "ok" else "0"}"); info
            } catch (e: NetError) { tried?.add("TVmaze: ${if (e.code == 404) "0" else e.code.toString()}"); null }
            catch (e: Exception) { tried?.add("TVmaze: ${e.message?.take(60)}"); null }
        }
        return if (series) (tvmaze() ?: wiki()) else (wiki() ?: tvmaze())
    }

    /** Hinglish card + a short spoken line focused on what he asked ([aspect]). Links only — Karen never plays the film. */
    fun movieAnswer(query: String, aspect: Aspect, info: MovieInfo?): MovieAnswer {
        val q = cleanMovieTitle(query).ifBlank { query.trim() }
        if (info == null) return MovieAnswer("❌ \"$q\" ki jaankari abhi kisi source se nahi mili (TMDB / OMDb / Wikipedia / TVmaze). Naam thoda alag bolke dekho — main andaza nahi lagaungi.",
            "$q ki jaankari abhi nahi mili.", null, "", false)
        val i = info
        val head = "🎬 ${i.title}" + (if (i.year.isNotBlank()) " (${i.year})" else "") + (if (i.kind == "series") " · series" else "")
        val where = when {
            i.providers.isNotEmpty() -> "📺 Kahan dekhein (India): ${i.providers.take(4).joinToString(", ")}" + (i.platform?.let { p -> "\n   ${p.label} kholo: ${i.watchUrl}" } ?: "")
            else -> "📺 Kahan dekhein: pakki jaankari nahi mili" + if (i.source != "TMDB") " (TMDB key lagao to OTT list aayegi)" else ""
        }
        val lines = listOfNotNull(
            head,
            i.rating?.let { "⭐ Rating: $it" } ?: "⭐ Rating: ${if (i.source == "Wikipedia") "is source pe nahi hai (TMDB / OMDb key se milegi)" else "abhi nahi mili"}",
            i.genres.takeIf { it.isNotEmpty() }?.let { "🎭 ${it.take(3).joinToString(", ")}" },
            i.director?.let { "🎬 Director: $it" },
            i.cast.takeIf { it.isNotEmpty() }?.let { "👥 Cast: ${it.joinToString(", ")}" },
            i.overview.takeIf { it.isNotBlank() }?.let { "📝 ${it.take(260)}" },
            "▶️ Trailer: ${i.trailer}" + if (i.trailerIsSearch) " (YouTube search)" else " (YouTube)",
            where,
            i.providersLink?.let { "   Watch options: $it (JustWatch data)" },
            "— ${i.source}" + (i.link?.let { " · $it" } ?: "") + if (i.source == "TMDB") "\n$TMDB_NOTICE" else ""
        )
        val name = i.title
        val spoken = when (aspect) {
            Aspect.RATING -> i.rating?.let { "$name ki rating $it hai." } ?: "$name ki rating abhi nahi mili."
            Aspect.TRAILER -> "$name ka trailer link screen pe hai, tap karke YouTube pe dekh lo."
            Aspect.WHERE -> if (i.providers.isNotEmpty()) "$name ${i.providers.take(2).joinToString(" aur ")} pe hai." else "$name kahan stream ho rahi hai, pakki jaankari nahi mili."
            Aspect.CAST -> if (i.cast.isNotEmpty()) "$name mein ${i.cast.take(3).joinToString(", ")} hain." + (i.director?.let { " Director $it." } ?: "") else "$name ki cast abhi nahi mili."
            Aspect.INFO -> "$name" + (if (i.year.isNotBlank()) ", ${i.year}." else ".") + (i.rating?.let { " Rating $it." } ?: "") + (i.overview.takeIf { it.isNotBlank() }?.let { " " + it.take(140) } ?: "")
        }
        return MovieAnswer(lines.joinToString("\n"), spoken, i, i.source, true)
    }
}
