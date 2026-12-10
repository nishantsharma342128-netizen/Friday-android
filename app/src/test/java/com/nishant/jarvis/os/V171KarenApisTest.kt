package com.nishant.jarvis.os

import com.nishant.jarvis.HfRouter
import com.nishant.jarvis.KeyHome
import com.nishant.jarvis.MovieAndroid
import com.nishant.jarvis.MovieCore
import com.nishant.jarvis.NetError
import com.nishant.jarvis.V146
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** v1.71 Karen free APIs: parsers, fallback order, TTL cache, bad / missing keys, Hinglish routing (all HTTP mocked). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V171KarenApisTest {
    private var now = 1_800_000_000_000L
    private val calls = ArrayList<String>()
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        KarenApis.clock = { now }
        KarenApis.clearCache()
        KarenApis.keys = { "" }
        calls.clear()
    }
    @After fun tearDown() { KarenApis.clock = { System.currentTimeMillis() }; KarenApis.clearCache() }

    /** Fake HTTP: first matching url fragment wins; a value of null → HTTP 503; an Int → that HTTP error. */
    private fun fake(vararg routes: Pair<String, Any?>): KarenHttp = { url, _ ->
        calls.add(url)
        val hit = routes.firstOrNull { url.contains(it.first) } ?: throw NetError(404, "no route $url")
        when (val v = hit.second) { is String -> v; is Int -> throw NetError(v, "http $v"); else -> throw NetError(503, "down") }
    }

    // ------------------------------------------------------------------ fixtures
    private val OPEN_METEO = """{"current":{"temperature_2m":24.2,"relative_humidity_2m":40,"apparent_temperature":25.0,"weather_code":2,"wind_speed_10m":7.5},
        "daily":{"temperature_2m_max":[27.0],"temperature_2m_min":[12.5],"precipitation_probability_max":[10]}}"""
    private fun metHour(t: Double, p: Double, sym: String) = """{"time":"x","data":{"instant":{"details":{"air_temperature":$t,"relative_humidity":46.7,"wind_speed":2.0}},
        "next_1_hours":{"summary":{"symbol_code":"$sym"},"details":{"precipitation_amount":$p}}}}"""
    private val MET = """{"type":"Feature","properties":{"timeseries":[${metHour(23.9, 0.0, "partlycloudy_day")},${metHour(21.0, 0.5, "lightrain")},${metHour(18.0, 0.0, "cloudy")},${metHour(26.0, 0.0, "clearsky_day")}]}}"""
    private val RSS_TOI = """<rss><channel><item><title>India headline one</title><link>https://toi.in/1</link></item><item><title>India headline two</title><link>https://toi.in/2</link></item></channel></rss>"""
    private val RSS_EMPTY = """<rss><channel></channel></rss>"""
    private val CRIC_OK = """{"apikey":"k","data":[{"id":"m1","name":"India vs Australia, 3rd ODI","matchType":"odi","status":"India need 40 runs in 30 balls","teams":["India","Australia"],
        "teamInfo":[{"name":"India","shortname":"IND"},{"name":"Australia","shortname":"AUS"}],
        "score":[{"r":281,"w":7,"o":50,"inning":"Australia Inning 1"},{"r":242,"w":4,"o":45,"inning":"India Inning 1"}],"matchStarted":true,"matchEnded":false}],"status":"success"}"""
    private val CRIC_BAD = """{"status":"failure","reason":"Invalid API Key"}"""
    private val CRICINFO = """<rss><channel><item><title>England 386/5  v Sri Lanka 123/2 *</title><guid>http://www.cricinfo.com/1</guid></item></channel></rss>"""
    private val TMDB_SEARCH = """{"results":[{"media_type":"person","id":1},{"media_type":"movie","id":360814,"title":"Dangal"}]}"""
    private val TMDB_DETAIL = """{"id":360814,"title":"Dangal","release_date":"2016-12-21","vote_average":8.0,"vote_count":1500,"overview":"Wrestler trains his daughters.",
        "genres":[{"name":"Drama"},{"name":"Sport"}],
        "credits":{"cast":[{"name":"Aamir Khan"},{"name":"Fatima Sana Shaikh"}],"crew":[{"job":"Producer","name":"P"},{"job":"Director","name":"Nitesh Tiwari"}]},
        "videos":{"results":[{"site":"YouTube","type":"Teaser","key":"TEASER1234"},{"site":"YouTube","type":"Trailer","key":"x_7YlGv9u1g"}]},
        "watch/providers":{"results":{"IN":{"link":"https://www.themoviedb.org/movie/360814/watch?locale=IN","flatrate":[{"provider_name":"Netflix"}]}}}}"""
    private val OMDB_OK = """{"Title":"Dangal","Year":"2016","imdbRating":"8.3","imdbVotes":"200,000","Actors":"Aamir Khan, Sakshi Tanwar","Director":"Nitesh Tiwari","Plot":"Biopic.","Genre":"Action, Biography","Type":"movie","imdbID":"tt5074352","Response":"True"}"""
    private val WIKI_SEARCH = """{"pages":[{"key":"Dangal_(soundtrack)","title":"Dangal (soundtrack)","description":"soundtrack album","excerpt":"film"},{"key":"Dangal_(2016_film)","title":"Dangal (2016 film)","description":"2016 Indian film by Nitesh Tiwari","excerpt":"Dangal is a 2016 film"}]}"""
    private val WIKI_SUMMARY = """{"type":"standard","title":"Dangal (2016 film)","description":"2016 Indian film by Nitesh Tiwari","extract":"Dangal is a 2016 Indian sports drama film.","content_urls":{"mobile":{"page":"https://en.m.wikipedia.org/wiki/Dangal_(2016_film)"}}}"""
    private val TVMAZE = """{"id":47014,"url":"https://www.tvmaze.com/shows/47014/panchayat","name":"Panchayat","premiered":"2020-04-03","rating":{"average":8.6},"genres":["Drama","Comedy"],
        "network":null,"webChannel":{"id":3,"name":"Prime Video"},"summary":"<p><b>Panchayat</b> captures the journey of Abhishek.</p>","_embedded":{"cast":[{"person":{"name":"Jitendra Kumar"}},{"person":{"name":"Neena Gupta"}}]}}"""

    // ------------------------------------------------------------------ weather
    @Test fun weatherOpenMeteoFirst() {
        val tried = ArrayList<String>()
        val w = KarenApis.weather(28.61, 77.21, "Delhi", fake("api.open-meteo.com" to OPEN_METEO, "api.met.no" to MET), tried)
        assertEquals("Open-Meteo", w.source); assertEquals(24.2, w.report.temp, 0.01); assertEquals(10, w.report.rainChance)
        assertTrue(calls.none { it.contains("met.no") })
    }
    @Test fun weatherFallsBackToMetNorway() {
        val tried = ArrayList<String>()
        val w = KarenApis.weather(28.6139, 77.2090, "Delhi", fake("api.open-meteo.com" to null, "api.met.no" to MET), tried)
        assertEquals(tried.toString(), "MET Norway", w.source)
        assertEquals(23.9, w.report.temp, 0.01); assertEquals(26.0, w.report.max, 0.01); assertEquals(18.0, w.report.min, 0.01)
        assertEquals(2, w.report.code); assertEquals(25, w.report.rainChance)   // 1 of 4 hours wet
        assertEquals(7.2, w.report.wind, 0.01)                                 // 2 m/s → km/h
        assertTrue(calls.last().contains("lat=28.6139&lon=77.2090"))           // ≤ 4 decimals (MET terms)
        try { KarenApis.weather(1.0, 2.0, "x", fake("open-meteo" to null, "met.no" to null)); fail("both down must throw") } catch (_: Exception) {}
    }
    @Test fun metSymbols() {
        assertEquals(0, KarenApis.metCode("clearsky_day")); assertEquals(95, KarenApis.metCode("heavyrainandthunder")); assertEquals(65, KarenApis.metCode("heavyrainshowers_night"))
        assertEquals(45, KarenApis.metCode("fog")); assertEquals(71, KarenApis.metCode("snow")); assertEquals(3, KarenApis.metCode("cloudy"))
    }
    @Test fun geocodeFallsBackToNominatim() {
        val g = KarenApis.geocode("Delhi", fake("geocoding-api.open-meteo.com" to """{"results":[]}""", "nominatim" to """[{"lat":"28.63","lon":"77.21","name":"Delhi"}]"""))
        assertNotNull(g); assertEquals(28.63, g!!.first, 0.001)
        assertNull(KarenApis.geocode("Nowhere", fake("open-meteo" to null, "nominatim" to "[]")))
    }

    // ------------------------------------------------------------------ cache
    @Test fun ttlCacheServesRepeatsAndExpires() {
        val h = fake("api.open-meteo.com" to OPEN_METEO)
        KarenApis.weather(1.0, 2.0, "x", h, useCache = true); KarenApis.weather(1.0, 2.0, "x", h, useCache = true)
        assertEquals("second call within 15 min comes from the cache", 1, calls.size)
        now += KarenApis.TTL_WEATHER + 1
        KarenApis.weather(1.0, 2.0, "x", h, useCache = true)
        assertEquals(2, calls.size)
        // a test's own fake never sees cached bodies unless it asks
        KarenApis.weather(1.0, 2.0, "x", h); KarenApis.weather(1.0, 2.0, "x", h)
        assertEquals(4, calls.size)
        assertEquals(60_000L, KarenApis.TTL_CRICKET); assertEquals(10 * 60_000L, KarenApis.TTL_NEWS); assertEquals(24 * 3_600_000L, KarenApis.TTL_MOVIES)
    }

    // ------------------------------------------------------------------ news
    @Test fun dailyDigestIndiaAndTechWithFallbacks() {
        val hnIds = "[101,102]"
        val hn1 = """{"id":101,"title":"Show HN: tiny thing","url":"https://x.dev"}"""; val hn2 = """{"id":102,"title":"Ask HN: hello"}"""
        val tried = ArrayList<String>()
        val a = KarenApis.newsDaily(false, fake("news.google.com" to null, "timesofindia" to RSS_TOI, "thehindu.com/sci-tech" to RSS_EMPTY, "gadgets360" to null,
            "livemint" to 500, "topstories.json" to hnIds, "item/101" to hn1, "item/102" to hn2), tried)
        assertTrue(a.text, a.ok)
        assertTrue(a.text, a.text.contains("India headline one") && a.text.contains("— Times of India"))
        assertTrue(a.text, a.text.contains("Show HN: tiny thing") && a.text.contains("— Hacker News"))
        assertTrue(tried.toString(), tried.indexOfFirst { it.startsWith("Google News") } < tried.indexOfFirst { it.startsWith("Times of India") })
        val none = KarenApis.newsDaily(false, fake())
        assertFalse(none.ok); assertTrue(none.text.contains("nahi aayi"))
    }
    @Test fun techTopicUsesTechFeeds() {
        val r = KarenApis.news("tech", false, fake("news.google.com" to RSS_EMPTY, "thehindu.com/sci-tech" to RSS_TOI))
        assertTrue(r.text, r.ok && r.source == "The Hindu Sci-Tech")
    }

    // ------------------------------------------------------------------ cricket
    @Test fun cricketDataWithKey() {
        val a = KarenApis.cricket("India ka score", "goodkey", fake("api.cricapi.com" to CRIC_OK, "cricinfo" to CRICINFO))
        assertTrue(a.text, a.ok && a.source == "CricketData.org")
        assertTrue(a.text, a.text.contains("IND 242/4 (45 ov)") && a.text.contains("AUS 281/7"))
        assertTrue(calls.none { it.contains("cricinfo") || it.contains("cricbuzz") })
    }
    @Test fun cricketBadKeyIsStatusFailureNotHttpError() {
        val cd = KarenApis.parseCricData(CRIC_BAD); assertFalse(cd.ok); assertEquals("Invalid API Key", cd.reason)
        val tried = ArrayList<String>()
        val a = KarenApis.cricket("england ka score", "badkey", fake("api.cricapi.com" to CRIC_BAD, "cricinfo" to CRICINFO), tried, useCache = true)
        assertTrue(a.text, a.ok && a.source == "Cricinfo" && a.text.contains("386/5"))
        assertTrue(tried.toString(), tried[0].contains("Invalid API Key"))
        // the failure body is never cached: a second call asks CricketData again
        KarenApis.cricket("england ka score", "badkey", fake("api.cricapi.com" to CRIC_BAD, "cricinfo" to CRICINFO), useCache = true)
        assertEquals(2, calls.count { it.contains("cricapi") })
        val dead = KarenApis.cricket("score", "badkey", fake("api.cricapi.com" to CRIC_BAD, "cricinfo" to null))
        assertFalse(dead.ok); assertTrue(dead.text, dead.text.contains("key kaam nahi") && dead.text.contains("andaza nahi"))
    }
    @Test fun cricketMissingKeySkipsCricketDataAndSaysKeyChahiye() {
        val tried = ArrayList<String>()
        val a = KarenApis.cricket("score", null, fake("cricinfo" to null), tried)
        assertFalse(a.ok); assertTrue(a.text, a.text.contains("CricketData") && a.text.contains("andaza nahi"))
        assertTrue(calls.none { it.contains("cricapi") || it.contains("cricbuzz") })
        assertTrue(tried.toString(), tried[0].contains("key nahi"))
    }

    // ------------------------------------------------------------------ movies (info only)
    @Test fun tmdbFullInfoWithOttDeepLink() {
        val tried = ArrayList<String>()
        val info = KarenApis.movie("Dangal", fake("api.themoviedb.org/3/search" to TMDB_SEARCH, "api.themoviedb.org/3/movie/360814" to TMDB_DETAIL), tried, tmdbKey = "abc123key", omdbKey = "")
        assertNotNull(tried.toString(), info); info!!
        assertEquals("Dangal", info.title); assertEquals("2016", info.year); assertEquals("TMDB", info.source)
        assertTrue(info.rating!!.startsWith("8.0/10")); assertEquals(listOf("Aamir Khan", "Fatima Sana Shaikh"), info.cast); assertEquals("Nitesh Tiwari", info.director)
        assertEquals("https://www.youtube.com/watch?v=x_7YlGv9u1g", info.trailer); assertFalse(info.trailerIsSearch)
        assertEquals(MovieCore.Platform.NETFLIX, info.platform); assertTrue(info.watchUrl!!.startsWith("https://www.netflix.com/search?q=Dangal"))
        assertTrue(calls.any { it.contains("append_to_response=credits,videos,watch/providers") && it.contains("api_key=abc123key") })
        assertTrue(calls.first().contains("region=IN"))
        val ans = KarenApis.movieAnswer("Dangal", KarenApis.Aspect.WHERE, info)
        assertTrue(ans.text, ans.text.contains(KarenApis.TMDB_NOTICE) && ans.text.contains("JustWatch") && ans.spoken.contains("Netflix"))
    }
    @Test fun tmdbBadKeyFallsToOmdbThenNoKeySources() {
        val tried = ArrayList<String>()
        val info = KarenApis.movie("Dangal", fake("api.themoviedb.org" to 401, "omdbapi.com" to OMDB_OK), tried, tmdbKey = "bad", omdbKey = "ok1")
        assertEquals(tried.toString(), "OMDb", info!!.source); assertTrue(tried[0].contains("401")); assertTrue(info.rating!!.startsWith("8.3/10 (IMDb"))
        assertTrue(info.trailerIsSearch && info.trailer!!.startsWith("https://www.youtube.com/results?search_query="))
        val t2 = ArrayList<String>()
        val wiki = KarenApis.movie("Dangal", fake("omdbapi.com" to """{"Response":"False","Error":"Invalid API key!"}""", "w/rest.php/v1/search" to WIKI_SEARCH, "rest_v1/page/summary" to WIKI_SUMMARY), t2, tmdbKey = "", omdbKey = "bad")
        assertEquals(t2.toString(), "Wikipedia", wiki!!.source); assertEquals("Dangal", wiki.title); assertEquals("2016", wiki.year)
        assertTrue(calls.any { it.contains("Dangal_%282016_film%29") })
        assertTrue(t2.toString(), t2.any { it.contains("Invalid API key") })
    }
    @Test fun seriesGoesToTvmazeWithOtt() {
        val info = KarenApis.movie("Panchayat web series", fake("api.tvmaze.com/singlesearch" to TVMAZE), tmdbKey = "", omdbKey = "")
        assertEquals("TVmaze", info!!.source); assertEquals("series", info.kind); assertEquals(listOf("Prime Video"), info.providers)
        assertEquals(MovieCore.Platform.PRIME, info.platform); assertEquals(listOf("Jitendra Kumar", "Neena Gupta"), info.cast)
        assertTrue(calls.first().contains("q=Panchayat&embed=cast"))
        assertNull(KarenApis.movie("Zzzz", fake(), tmdbKey = "", omdbKey = ""))
        val none = KarenApis.movieAnswer("Zzzz", KarenApis.Aspect.INFO, null); assertFalse(none.ok); assertTrue(none.text.contains("andaza nahi"))
    }
    @Test fun movieInfoNeverPlays() {
        // the info answer is text + links only; no source in the chain is a streaming / pirate host
        val ans = KarenApis.movieAnswer("Dangal", KarenApis.Aspect.TRAILER, KarenApis.parseTmdbDetail(TMDB_DETAIL, "movie"))
        assertTrue(ans.text.contains("youtube.com/watch?v=x_7YlGv9u1g"))
        val src = java.io.File("src/main/java/com/nishant/jarvis/os/KarenApis.kt").readText() + java.io.File("src/main/java/com/nishant/jarvis/os/KarenApiTools.kt").readText()
        for (w in listOf("ExoPlayer", "MoviePlayerActivity", "torrent", "magnet:", "cricbuzz.com", "MovieAndroid.play")) assertFalse(w, src.contains(w))
    }

    // ------------------------------------------------------------------ routing (Hinglish)
    @Test fun infoPhrasesRouteToMovieInfoNotPlayback() {
        val cases = mapOf(
            "Dangal ka trailer dikhao" to KarenApis.Aspect.TRAILER, "Dangal ki rating kya hai" to KarenApis.Aspect.RATING, "Panchayat kis app pe hai" to KarenApis.Aspect.WHERE,
            "Jawan movie ki cast batao" to KarenApis.Aspect.CAST, "Pushpa 2 kahan dekh sakte hain" to KarenApis.Aspect.WHERE, "Karen, Animal movie ke baare mein batao" to KarenApis.Aspect.INFO,
            "Stree 2 ki imdb rating kitni hai" to KarenApis.Aspect.RATING, "Mirzapur web series kis app pe hai" to KarenApis.Aspect.WHERE, "where can i watch Inception" to KarenApis.Aspect.WHERE,
            "Dangal movie ka trailer dikhao" to KarenApis.Aspect.TRAILER, "Kalki kaisi movie hai" to KarenApis.Aspect.RATING)
        for ((p, aspect) in cases) {
            val c = KarenApiTools.parse(p) as? KarenApiTools.Cmd.Movie ?: throw AssertionError("no route: $p")
            assertEquals(p, aspect, c.aspect)
            assertNull("must not play: $p", MovieCore.parse(p))
            assertFalse("handleVoice must not start playback: $p", MovieAndroid.handleVoice(app, p))
            assertEquals(p, KarenApiTools.MOVIE, HfRouter.route(p)?.tool)
        }
        assertEquals("Dangal", (KarenApiTools.parse("Dangal ka trailer dikhao") as KarenApiTools.Cmd.Movie).title)
        assertEquals("Panchayat", (KarenApiTools.parse("Panchayat kis app pe hai") as KarenApiTools.Cmd.Movie).title)
        assertEquals("Mirzapur", (KarenApiTools.parse("Mirzapur web series kis app pe hai") as KarenApiTools.Cmd.Movie).title)
        // "Dangal movie ka trailer youtube pe dikhao" used to look like a YouTube play — now an info ask
        assertNull(MovieCore.parse("Dangal movie ka trailer youtube pe dikhao"))
    }
    @Test fun playbackAndOtherCommandsUntouched() {
        assertEquals(MovieCore.Ask.Play("Jawan"), MovieCore.parse("Jawan movie chalao"))
        assertEquals(MovieCore.Ask.Play("Stranger Things", MovieCore.Platform.NETFLIX), MovieCore.parse("Netflix pe Stranger Things chalao"))
        for (p in listOf("Jawan movie chalao", "WhatsApp ki rating kya hai", "is app ki rating kya hai", "battery kitni hai", "aaj ki news", "youtube pe gaana chalao",
            "credit score kaise badhaye", "meri watchlist batao", "approvals dikhao")) assertNull(p, KarenApiTools.parse(p))
    }
    @Test fun newsDailyRoutes() {
        for (p in listOf("aaj ki India aur tech news", "India aur tech ki khabrein sunao", "daily news digest sunao", "news digest", "tech and india news")) {
            assertTrue(p, KarenApiTools.parse(p) is KarenApiTools.Cmd.News)
            assertEquals(p, KarenApiTools.NEWS, HfRouter.route(p)?.tool)
        }
    }
    @Test fun sliceRegisteredFirstAndToolsSafe() {
        assertEquals(KarenApiTools, V146.SLICES.first())
        for (id in KarenApiTools.IDS) { val t = com.nishant.jarvis.HfTools.byId(id)!!; assertEquals(com.nishant.jarvis.HfTools.Risk.SAFE, t.risk); assertEquals("n:$id", t.exec); assertTrue(t.examples.size >= 2) }
    }

    // ------------------------------------------------------------------ keys + credits
    @Test fun keysAreEncryptedSlotsNeverHardcoded() {
        val sp = app.getSharedPreferences("v171_secret_test", 0); sp.edit().clear().commit()
        SecurityService.useStoreForTests(sp)
        try {
            for (id in listOf("tmdb", "omdb", "cricketdata")) assertTrue(id, KeyHome.SLOTS.any { it.id == id })
            assertTrue(KeyHome.set(app, "tmdb", "  abcdef123456  "))
            assertEquals("abcdef123456", sp.getString(KarenApis.secretName("tmdb"), null))
            assertEquals("abcdef123456", KeyHome.get(app, "tmdb"))
            assertFalse("too short / spaces rejected", KeyHome.set(app, "omdb", "ab"))
            assertFalse(KeyHome.set(app, "cricketdata", "has space inside"))
            val src = java.io.File("src/main/java/com/nishant/jarvis/os/KarenApis.kt").readText()
            assertFalse(Regex("apikey=[A-Za-z0-9-]{8,}|api_key=[A-Za-z0-9]{8,}").containsMatchIn(src))
        } finally { SecurityService.useStoreForTests(null) }
    }
    @Test fun creditsCarryTmdbNoticeAndCcBy() {
        assertTrue(KarenApis.CREDITS.contains("This product uses the TMDB API but is not endorsed or certified by TMDB"))
        assertTrue(KarenApis.CREDITS.contains("JustWatch")); assertTrue(KarenApis.CREDITS.contains("Open-Meteo") && KarenApis.CREDITS.contains("MET Norway") && KarenApis.CREDITS.contains("CC BY 4.0"))
        assertTrue(KarenApis.UA.startsWith("Karen-Android/")); assertEquals(8_000, KarenApis.CONNECT_MS); assertEquals(10_000, KarenApis.READ_MS)
    }
}
