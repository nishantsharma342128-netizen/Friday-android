package com.nishant.jarvis

import com.nishant.jarvis.MovieCore.Ask
import com.nishant.jarvis.MovieCore.Platform
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** v1.68 movies by voice: parser, legal platform order, Gemini replies (mocked), archive metadata, watch later. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V168MovieTest {
    private val origLlm = MovieAndroid.llm
    private val origHttp = MovieAndroid.http
    @After fun restore() { MovieAndroid.llm = origLlm; MovieAndroid.http = origHttp }

    @Test fun parsesPlayPhrasesHinglishAndEnglish() {
        assertEquals(Ask.Play("Jawan"), MovieCore.parse("Jawan movie chalao"))
        assertEquals(Ask.Play("Pushpa 2"), MovieCore.parse("Pushpa 2 movie laga do"))
        assertEquals(Ask.Play("Pushpa 2"), MovieCore.parse("mujhe Pushpa 2 movie dekhni hai"))
        assertEquals(Ask.Play("Inception"), MovieCore.parse("play the movie Inception"))
        assertEquals(Ask.Play("Stranger Things", Platform.NETFLIX), MovieCore.parse("Netflix pe Stranger Things chalao"))
        assertEquals(Ask.Play("Jawan", Platform.NETFLIX), MovieCore.parse("Jawan netflix pe chalao"))
        assertEquals(Ask.Play("Panchayat", Platform.PRIME), MovieCore.parse("play Panchayat on prime video"))
        assertEquals(Ask.Play("Aashram", Platform.MXPLAYER), MovieCore.parse("amazon mx player pe Aashram lagao"))
        assertEquals(Ask.Play("Sholay", Platform.YOUTUBE), MovieCore.parse("youtube pe Sholay movie chalao"))
    }

    @Test fun leavesOtherCommandsAlone() {
        for (s in listOf("gaana chalao", "arijit ke songs play karo", "youtube pe lofi chalao", "netflix kholo", "amazon prime kholo", "torch on",
                "koi achi movie batao", "movie chalao", "airtel ka recharge karo", "call mummy", "whatsapp archive chat kholo", "plex app kholo"))
            assertNull(s, MovieCore.parse(s))
    }

    @Test fun watchLaterPhrases() {
        assertEquals(Ask.Save("Jawan"), MovieCore.parse("Jawan baad mein dekhni hai"))
        assertEquals(Ask.Save("Dunki"), MovieCore.parse("Dunki watchlist mein daal do"))
        assertEquals(Ask.Save("Oppenheimer"), MovieCore.parse("add Oppenheimer to watch later"))
        assertEquals(Ask.Save("Animal"), MovieCore.parse("Animal movie save kar lo"))
        assertEquals(Ask.ShowList, MovieCore.parse("meri watchlist batao"))
        assertEquals(Ask.ShowList, MovieCore.parse("watch later list batao"))
        assertEquals(Ask.PlayFromList(title = "Jawan"), MovieCore.parse("watchlist se Jawan chalao"))
        assertEquals(Ask.PlayFromList(index = 0), MovieCore.parse("watchlist ki pehli movie chalao"))
        assertEquals(Ask.PlayFromList(index = -1), MovieCore.parse("play the last movie from my watchlist"))
        assertEquals(Ask.Remove("Jawan"), MovieCore.parse("Jawan watchlist se hata do"))
        assertEquals(Ask.Remove("Dunki"), MovieCore.parse("remove Dunki from my watch later"))
    }

    @Test fun watchLaterListStore() {
        var l = WatchLater.add(emptyList(), WatchLater.Item("Jawan"))
        l = WatchLater.add(l, WatchLater.Item("jawan"))            // case-insensitive de-dupe
        l = WatchLater.add(l, WatchLater.Item("Dunki", "netflix"))
        assertEquals(listOf("Jawan", "Dunki"), l.map { it.title })
        assertEquals(l, WatchLater.fromJson(WatchLater.toJson(l)))
        assertEquals("Dunki", WatchLater.at(l, -1)!!.title)
        assertEquals("Jawan", WatchLater.find(l, "JAWAN")!!.title)
        val (l2, hit) = WatchLater.remove(l, "jawan")
        assertEquals("Jawan", hit!!.title); assertEquals(listOf("Dunki"), l2.map { it.title })
        // persisted store
        val ctx = RuntimeEnvironment.getApplication()
        WatchLaterStore.add(ctx, "Sholay"); WatchLaterStore.add(ctx, "SHOLAY"); WatchLaterStore.add(ctx, "Lagaan")
        assertEquals(listOf("Sholay", "Lagaan"), WatchLaterStore.list(ctx).map { it.title })
        assertEquals("Sholay", WatchLaterStore.remove(ctx, "sholay")!!.title)
        assertEquals(listOf("Lagaan"), WatchLaterStore.list(ctx).map { it.title })
    }

    @Test fun platformTableIsLegalAndFreeFirst() {
        assertEquals(listOf(Platform.MXPLAYER, Platform.YOUTUBE, Platform.HOTSTAR, Platform.ZEE5, Platform.PLEX, Platform.AIRTEL, Platform.ARCHIVE), MovieCore.FREE_ORDER)
        assertEquals(listOf(Platform.NETFLIX, Platform.PRIME), MovieCore.PAID_ORDER)
        assertEquals("https://www.mxplayer.in/search?q=Pushpa+2", Platform.MXPLAYER.searchUrl("Pushpa 2"))
        assertEquals("https://www.youtube.com/results?search_query=Pushpa+2+full+movie", Platform.YOUTUBE.searchUrl("Pushpa 2"))
        assertEquals("https://www.hotstar.com/in/explore?search_query=Jawan", Platform.HOTSTAR.searchUrl("Jawan"))
        assertEquals("https://www.zee5.com/search?q=Jawan", Platform.ZEE5.searchUrl("Jawan"))
        assertEquals("https://watch.plex.tv/search?q=Jawan", Platform.PLEX.searchUrl("Jawan"))
        assertEquals("https://www.airtelxstream.in/search?q=Jawan", Platform.AIRTEL.searchUrl("Jawan"))
        assertEquals("https://archive.org/search?query=Nosferatu&and[]=mediatype%3A%22movies%22", Platform.ARCHIVE.searchUrl("Nosferatu"))
        assertEquals("https://www.netflix.com/search?q=Jawan", Platform.NETFLIX.searchUrl("Jawan"))
        assertEquals("https://www.primevideo.com/search?phrase=Jawan", Platform.PRIME.searchUrl("Jawan"))
        for (p in MovieCore.ALL) assertTrue(p.searchUrl("x").startsWith("https://"))
    }

    @Test fun planOfflineIsFixedFreeFirstOrder() {
        val none: (Platform) -> String? = { null }
        assertEquals(listOf(Platform.YOUTUBE, Platform.MXPLAYER, Platform.ARCHIVE), MovieCore.plan("Jawan", null, null, none).map { it.platform })
        val some: (Platform) -> String? = { p -> if (p == Platform.ZEE5 || p == Platform.NETFLIX || p == Platform.MXPLAYER) p.pkgs[0] else null }
        assertEquals(listOf(Platform.MXPLAYER, Platform.ZEE5, Platform.NETFLIX, Platform.YOUTUBE, Platform.ARCHIVE), MovieCore.plan("Jawan", null, null, some).map { it.platform })
        // his named platform wins, alone
        val p = MovieCore.plan("Jawan", Platform.PRIME, null, none)
        assertEquals(listOf(Platform.PRIME), p.map { it.platform }); assertNull(p[0].pkg)
    }

    @Test fun planUsesLookupFreeFirstPaidOnlyWhenInstalled() {
        val none: (Platform) -> String? = { null }
        val free = MovieCore.parseAvail("""```json {"platform":"Zee5","free":true,"url":"https://www.zee5.com/movies/details/jawan/0-0-1"} ```""")!!
        assertEquals(Platform.ZEE5, free.platform); assertEquals("https://www.zee5.com/movies/details/jawan/0-0-1", free.url)
        val plan = MovieCore.plan("Jawan", null, free, none)
        assertEquals(Platform.ZEE5, plan[0].platform); assertEquals(free.url, plan[0].url)
        // paid platform, app missing → skipped (free order instead)
        val paid = MovieCore.parseAvail("""{"platform":"Netflix","free":false,"url":"https://www.netflix.com/title/81213884"}""")!!
        assertFalse(MovieCore.plan("Jawan", null, paid, none).any { it.platform == Platform.NETFLIX })
        // paid platform installed → first
        assertEquals(Platform.NETFLIX, MovieCore.plan("Jawan", null, paid) { if (it == Platform.NETFLIX) "com.netflix.mediaclient" else null }[0].platform)
        // a URL on another domain (or a pirate site) is never kept; an unknown platform is rejected
        assertNull(MovieCore.parseAvail("""{"platform":"Zee5","free":true,"url":"https://evil.example/zee5.com/jawan"}""")!!.url)
        assertNull(MovieCore.parseAvail("""{"platform":"SomePirateSite","free":true,"url":"https://pirate.example/jawan"}"""))
    }

    @Test fun bareTitleRoutingWithMockedGemini() {
        MovieAndroid.llm = { _, _, _ -> """{"isTitle": true, "title": "Pushpa 2: The Rule", "year": 2024}""" }
        assertEquals(Ask.Play("Pushpa 2: The Rule"), MovieAndroid.resolveBare("Pushpa 2"))
        assertEquals(Ask.Play("Pushpa 2: The Rule"), MovieAndroid.resolveBare("Jawan movie").let { it })   // classifier decides the title
        MovieAndroid.llm = { _, _, _ -> """{"isTitle": false, "title": "", "year": null}""" }
        assertNull(MovieAndroid.resolveBare("Shahrukh Khan"))
        MovieAndroid.llm = { _, _, _ -> null }   // offline / no key
        assertNull(MovieAndroid.resolveBare("Pushpa 2"))
        // never sent to the classifier: questions, commands
        var asked = 0
        MovieAndroid.llm = { _, _, _ -> asked++; """{"isTitle": true, "title": "x"}""" }
        for (s in listOf("aaj mausam kaisa hai", "torch on karo", "what is the time?", "wifi"))
            assertNull(s, MovieAndroid.resolveBare(s))
        assertEquals(0, asked)
        assertEquals("Jawan", MovieCore.bareCandidate("Jawan movie"))
    }

    @Test fun resolvePrefersInAppFreeSourceThenPlatforms() {
        // Gemini says: free on YouTube with the official upload's URL; oEmbed confirms it → in-app YouTube first
        MovieAndroid.llm = { system, _, _ -> if (system == MovieCore.AVAIL_SYSTEM) """{"platform":"YouTube","free":true,"url":"https://www.youtube.com/watch?v=dQw4w9WgXcQ"}""" else null }
        MovieAndroid.http = { url -> if (url.startsWith("https://www.youtube.com/oembed")) """{"title":"Movie","author_name":"Studio"}""" else null }
        val plan = MovieAndroid.resolve("Some Movie", null) { null }
        assertTrue(plan[0] is MovieCore.Target.YouTubeEmbed); assertEquals("dQw4w9WgXcQ", (plan[0] as MovieCore.Target.YouTubeEmbed).videoId)
        assertTrue(plan[0].inApp)
        assertEquals("Some Movie app mein chala rahi hoon (YouTube).", MovieCore.sayOpening("Some Movie", plan[0]))
        // oEmbed fails → no in-app; the YouTube page opens instead
        MovieAndroid.http = { null }
        val plan2 = MovieAndroid.resolve("Some Movie", null) { null }
        assertFalse(plan2[0].inApp); assertEquals(Platform.YOUTUBE, plan2[0].platform)
        assertEquals("Some Movie YouTube pe khol rahi hoon.", MovieCore.sayOpening("Some Movie", plan2[0]))
        // DRM platform → opened in its app, never embedded
        MovieAndroid.llm = { system, _, _ -> if (system == MovieCore.AVAIL_SYSTEM) """{"platform":"JioHotstar","free":true}""" else null }
        val plan3 = MovieAndroid.resolve("Jawan", null) { if (it == Platform.HOTSTAR) "in.startv.hotstar" else null }
        assertEquals(Platform.HOTSTAR, plan3[0].platform); assertFalse(plan3[0].inApp)
        assertEquals("in.startv.hotstar", (plan3[0] as MovieCore.Target.Open).pkg)
    }

    @Test fun archiveSearchAndMetadataParsing() {
        val search = """{"response":{"numFound":3,"docs":[
            {"identifier":"jawan-2023-hindi","title":"Jawan","year":"2023"},
            {"identifier":"Nosferatu_1922","title":"Nosferatu","year":"1922","licenseurl":"http://creativecommons.org/publicdomain/mark/1.0/","collection":["feature_films","moviesandfilms"]},
            {"identifier":"nosferatu-remix","title":"Nosferatu Remix Party","collection":"opensource_movies"}]}}"""
        val docs = MovieCore.parseArchiveSearch(search)
        assertEquals(3, docs.size)
        assertFalse(MovieCore.archiveLegal(docs[0]))   // a user upload of a studio film is never played
        assertTrue(MovieCore.archiveLegal(docs[1]))
        assertEquals("Nosferatu_1922", MovieCore.pickArchive("Nosferatu", docs)!!.identifier)
        assertNull(MovieCore.pickArchive("Jawan", docs))
        val meta = """{"files":[
            {"name":"Nosferatu_1922.ogv","format":"Ogg Video","size":"100"},
            {"name":"Nosferatu_1922_512kb.mp4","format":"512Kb MPEG4","size":"200000000"},
            {"name":"Nosferatu 1922.mp4","format":"h.264","size":"900000000"},
            {"name":"Nosferatu_1922.ia.mp4","format":"h.264 IA","size":"400000000"},
            {"name":"Nosferatu_1922.thumbs/x.jpg","format":"Thumbnail","size":"10"}]}"""
        assertEquals("https://archive.org/download/Nosferatu_1922/Nosferatu%201922.mp4", MovieCore.pickArchiveMp4("Nosferatu_1922", meta))
        assertNull(MovieCore.pickArchiveMp4("x", """{"files":[{"name":"a.ogv","format":"Ogg Video"}]}"""))
        assertTrue(MovieCore.archiveSearchUrl("Nosferatu").startsWith("https://archive.org/advancedsearch.php?q=title%3A%28Nosferatu%29+AND+mediatype%3Amovies"))
        assertEquals("https://archive.org/metadata/Nosferatu_1922", MovieCore.archiveMetaUrl("Nosferatu_1922"))
        // resolve: no Gemini (offline/no key) → archive checked; a legal match plays in the app
        MovieAndroid.llm = { _, _, _ -> null }
        MovieAndroid.http = { url -> if (url.contains("advancedsearch")) search else if (url.contains("/metadata/")) meta else null }
        val plan = MovieAndroid.resolve("Nosferatu", null) { null }
        assertTrue(plan[0] is MovieCore.Target.ArchiveFile)
        assertEquals("Nosferatu app mein chala rahi hoon (Internet Archive).", MovieCore.sayOpening("Nosferatu", plan[0]))
    }

    @Test fun youtubeIdsOnlyFromYoutube() {
        assertEquals("dQw4w9WgXcQ", MovieCore.youtubeId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1"))
        assertEquals("dQw4w9WgXcQ", MovieCore.youtubeId("https://youtu.be/dQw4w9WgXcQ"))
        assertNull(MovieCore.youtubeId("https://notyoutube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(MovieCore.youtubeId("http://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("https://www.youtube.com/embed/dQw4w9WgXcQ?autoplay=1&playsinline=1&rel=0", MovieCore.embedUrl("dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", MovieCore.parseYtSearch("""{"items":[{"id":{"kind":"youtube#video","videoId":"dQw4w9WgXcQ"}}]}"""))
        assertNull(MovieCore.parseYtId("""{"videoId": null}"""))
    }
}
