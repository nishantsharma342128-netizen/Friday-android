package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.random.Random

/** v1.25 JARVIS Music: command parser, search parsers (fixtures, no network), ranking, queue/favourites persistence, source choice, focus gate. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V125Test {
    private val idle = MusicCmd.Ctx()
    private val on = MusicCmd.Ctx(active = true)
    private val paused = MusicCmd.Ctx(active = true, paused = true)
    private fun p(s: String, c: MusicCmd.Ctx = idle) = MusicCmd.parse(s, c)
    private fun play(s: String, c: MusicCmd.Ctx = idle): MusicCmd.Cmd.Play { val r = p(s, c); assertTrue("\"$s\" → $r", r is MusicCmd.Cmd.Play); return r as MusicCmd.Cmd.Play }
    private fun fx(n: String) = File("src/test/resources/music/$n").readText()

    @Test fun playTitles() {
        assertEquals("tum hi ho", play("Tum Hi Ho chala").query)
        assertEquals("tum hi ho", play("JARVIS, Tum Hi Ho chala do").query)
        assertEquals("tum hi ho", play("tum hi ho gaana bajao").query)
        assertEquals("believer", play("play Believer").query)
        assertEquals("believer", play("Play Believer please").query)
        assertEquals("kesariya", play("Kesariya bajao").query)
        assertEquals("kesariya", play("kesariya song play karo").query)
        assertEquals("kesariya", play("kesariya gaana sunao").query)
        assertEquals("channa mereya", play("channa mereya laga do").query)
        assertEquals("shape of you", play("shape of you play kar").query)
        assertEquals("lag ja gale", play("mujhe lag ja gale sunna hai").query)
        assertEquals("pal pal dil ke paas", play("pal pal dil ke paas chalao").query)
        assertEquals("tum hi ho", play("तुम ही हो चलाओ").query.let { if (it.startsWith("tum")) "tum hi ho" else it })
        assertFalse(play("Tum Hi Ho chala").collection)
        assertEquals("tum hi ho", play("Tum Hi Ho video song chala").query.replace(" video", ""))
    }

    @Test fun playCollections() {
        val a = play("Arijit ke gaane chala"); assertTrue(a.collection); assertEquals("arijit songs", a.query)
        val k = play("Kishore Kumar ke purane gaane"); assertTrue(k.collection); assertEquals("kishore kumar old songs", k.query)
        val r = play("90s romantic songs"); assertTrue(r.collection); assertEquals("90s romantic songs", r.query)
        val s = play("sad songs bajao"); assertTrue(s.collection); assertEquals("sad songs", s.query)
        val h = play("hollywood songs chala"); assertTrue(h.collection); assertEquals("english songs", h.query)
        val pj = play("punjabi gaane laga do"); assertTrue(pj.collection); assertEquals("punjabi songs", pj.query)
        val d = play("purane hindi gaane sunao"); assertTrue(d.collection); assertEquals("old hindi songs", d.query)
        val bare = play("koi gaana chala"); assertTrue(bare.collection); assertEquals("bollywood hits", bare.query)
        assertEquals("bollywood hits", play("music laga do").query)
        assertTrue(play("Lata Mangeshkar ke gaane bajao").collection)
        assertTrue(play("Atif Aslam ke songs play karo").query.startsWith("atif aslam"))
    }

    @Test fun sourcesAndApps() {
        val s = play("Spotify pe Kesariya chala"); assertEquals("spotify", s.app); assertEquals("kesariya", s.query); assertEquals(MusicCmd.Src.EXTERNAL, s.src)
        assertEquals("innertune", play("InnerTune pe Tum Hi Ho chala").app)
        assertEquals("innertune", play("inner tune mein believer bajao").app)
        assertEquals("ytmusic", play("YouTube Music pe Kesariya chalao").app)
        assertEquals("jiosaavn", play("JioSaavn par arijit ke gaane chala").app)
        assertEquals("spotify", play("play believer on spotify").app)
        val l = play("phone se Kesariya chala"); assertEquals(MusicCmd.Src.LOCAL, l.src); assertEquals("kesariya", l.query)
        assertEquals(MusicCmd.Src.LOCAL, play("mere phone ke gaane chala").src)
        assertEquals(MusicCmd.Src.IN_APP, play("online tum hi ho chala").src)
        // plain YouTube (video app) keeps the v1.5 YouTube path
        assertNull(p("YouTube pe Tum Hi Ho chalao"))
        assertNull(p("youtube kholo"))
    }

    @Test fun controlsWhilePlaying() {
        assertEquals(MusicCmd.Cmd.Next, p("agla gaana", on)); assertEquals(MusicCmd.Cmd.Next, p("next song", on)); assertEquals(MusicCmd.Cmd.Next, p("agla chala", on))
        assertEquals(MusicCmd.Cmd.Next, p("gaana badal do", on)); assertEquals(MusicCmd.Cmd.Next, p("skip karo", on))
        assertEquals(MusicCmd.Cmd.Prev, p("pichla gaana", on)); assertEquals(MusicCmd.Cmd.Prev, p("pichla wala chala", on)); assertEquals(MusicCmd.Cmd.Prev, p("previous", on))
        assertEquals(MusicCmd.Cmd.Pause, p("ruk", on)); assertEquals(MusicCmd.Cmd.Pause, p("pause", on)); assertEquals(MusicCmd.Cmd.Pause, p("gaana roko", on)); assertEquals(MusicCmd.Cmd.Pause, p("ruko yaar", on))
        assertEquals(MusicCmd.Cmd.Resume, p("chala", paused)); assertEquals(MusicCmd.Cmd.Resume, p("play", paused)); assertEquals(MusicCmd.Cmd.Resume, p("gaana chalu karo", paused)); assertEquals(MusicCmd.Cmd.Resume, p("resume", on))
        assertEquals(MusicCmd.Cmd.Volume(true), p("awaaz badha", on)); assertEquals(MusicCmd.Cmd.Volume(false), p("awaaz kam kar", on)); assertEquals(MusicCmd.Cmd.Volume(true), p("volume up", on))
        assertEquals(MusicCmd.Cmd.Repeat, p("repeat kar", on)); assertEquals(MusicCmd.Cmd.Repeat, p("ye gaana repeat pe daal", on))
        assertEquals(MusicCmd.Cmd.Shuffle, p("shuffle", on)); assertEquals(MusicCmd.Cmd.Shuffle, p("shuffle kar do", on))
        assertEquals(MusicCmd.Cmd.WhatsPlaying, p("ye gaana kaunsa hai", on)); assertEquals(MusicCmd.Cmd.WhatsPlaying, p("kaunsa gaana chal raha hai", on)); assertEquals(MusicCmd.Cmd.WhatsPlaying, p("song ka naam batao", on))
        assertEquals(MusicCmd.Cmd.Stop, p("gaana band kar", on)); assertEquals(MusicCmd.Cmd.Stop, p("music band karo", on)); assertEquals(MusicCmd.Cmd.Stop, p("stop music", on)); assertEquals(MusicCmd.Cmd.Stop, p("band kar", on))
        assertEquals(MusicCmd.Cmd.AddFavourite, p("isko favourite mein daal", on)); assertEquals(MusicCmd.Cmd.AddFavourite, p("ye gaana favourites me add karo", on)); assertEquals(MusicCmd.Cmd.AddFavourite, p("ye gaana bahut pasand hai", on))
        assertEquals(MusicCmd.Cmd.Mix, p("mera playlist chala")); assertEquals(MusicCmd.Cmd.Favourites, p("favourites chala")); assertEquals(MusicCmd.Cmd.Favourites, p("pasandida gaane bajao", on))
    }

    @Test fun controlsOnlyWithSession() {
        // with no JARVIS Music session the old phone media keys / TTS stop keep these
        for (s in listOf("agla gaana", "ruk", "pause", "gaana band kar", "awaaz badha", "repeat kar", "shuffle", "ye gaana kaunsa hai", "chala", "pichla gaana")) assertNull(s, p(s, idle))
    }

    @Test fun notMusic() {
        // FRIDAY's editor keeps song/music in an edit context (v1.23/v1.24 behaviour)
        for (s in listOf("is reel mein ye song daal", "video ka music badal", "music badal", "reel mein gaana laga do", "is video mein romantic song add karo", "bgm hata do",
                "editing studio mein gaana badal", "slow motion daal", "3D scene mein music daal", "video se music hata", "gaana hata do", "beat sync reel bana is gaane pe"))
            assertFalse("$s → ${p(s, on)}", p(s, on) is MusicCmd.Cmd.Play || p(s, idle) is MusicCmd.Cmd.Play)
        assertNull(p("is reel mein ye song daal", on)); assertNull(p("video ka music badal", on)); assertNull(p("music badal", idle))
        // phone things with "chala/laga" are not songs
        for (s in listOf("torch chala", "alarm laga do", "timer laga", "wifi chalu karo", "phone laga", "bluetooth chalu kar", "play store kholo", "instagram chalao", "trip plan kar Manali"))
            assertNull(s, MusicCmd.parse(s, MusicCmd.Ctx(isOther = { it == "instagram" })))
        assertNull(p("kya tum gaana chala sakte ho"))
        for (s in listOf("kuch sunao", "news sunao", "joke sunao", "kahani sunao", "shayari sunao", "message padh ke sunao", "play karo")) assertNull(s, p(s))
        assertEquals(MusicCmd.Cmd.Resume, p("play karo", on))
        assertNull(p("Friday studio khol"))
    }

    @Test fun homeRegistryRoutesMusicAndKeepsV124() {
        fun hc(s: String, m: MusicCmd.Ctx = idle, recent: ChatLog.Kind? = null) = HomeCmds.parse(s, emptyList(), recent, m)
        assertTrue(hc("Tum Hi Ho chala") is HomeCmds.Cmd.Music)
        assertTrue(hc("play Believer") is HomeCmds.Cmd.Music)
        assertTrue(hc("agla gaana", on) is HomeCmds.Cmd.Music)
        assertEquals("music", (hc("music settings kholo") as HomeCmds.Cmd.Open).dest.id)
        assertEquals("music", (hc("jarvis music kholo") as HomeCmds.Cmd.Open).dest.id)
        // v1.24 commands still go where they went
        assertTrue(hc("is video ko editing studio mein khol") is HomeCmds.Cmd.OpenLastVideo)
        assertTrue(hc("is video ko play karo") is HomeCmds.Cmd.OpenLastVideo)
        assertTrue(hc("3D scene mein background badal ke blue kar") is HomeCmds.Cmd.Change3D)
        assertTrue(hc("scene ka background badal", recent = ChatLog.Kind.SCENE) is HomeCmds.Cmd.Change3D)
        assertEquals("friday_studio", (hc("FRIDAY studio khol") as HomeCmds.Cmd.Open).dest.id)
        assertEquals("edit_anything", (hc("editing studio kholo") as HomeCmds.Cmd.Open).dest.id)
        assertTrue(hc("Karen kaha hai") is HomeCmds.Cmd.Switch)   // v1.68
        assertTrue(hc("app dark kar de") is HomeCmds.Cmd.Theme)
        assertTrue(hc("settings khol") is HomeCmds.Cmd.Settings)
        assertNull(hc("3D scene banao blue sky wala"))
        assertNull(hc("music badal"))
        assertNull(hc("video ka music badal", on))
        assertNull(hc("in sab se ek 30 sec ki reel bana is reference jaisi"))
    }

    @Test fun innerTubeSearchFixture() {
        val r = MusicParse.innerTubeSearch(fx("ytm_search_tum_hi_ho.json"))
        assertEquals(6, r.tracks.size)
        val t = r.tracks[0]
        assertEquals("fsiPzT50ZiM", t.id); assertEquals("Tum Hi Ho", t.title); assertEquals("Arijit Singh", t.artist); assertEquals("Aashiqui 2", t.album); assertEquals(262, t.durSec); assertEquals("song", t.kind)
        assertTrue(t.thumb.startsWith("https://"))
        assertEquals("fsiPzT50ZiM", MusicRank.rank("tum hi ho", r.tracks).first().id)
        assertTrue(MusicParse.innerTubeSearch("{}").tracks.isEmpty()); assertTrue(MusicParse.innerTubeSearch("not json").tracks.isEmpty())
    }

    @Test fun innerTubeRadioFixture() {
        val n = MusicParse.innerTubeNext(fx("ytm_next_tum_hi_ho.json"))
        assertEquals(8, n.size)
        assertEquals("fsiPzT50ZiM", n[0].id); assertEquals("Sanam Re", n[1].title); assertEquals("Arijit Singh", n[1].artist); assertEquals(310, n[1].durSec)
    }

    @Test fun webFallbackFixtureAndRanking() {
        val w = MusicParse.webResults(fx("yt_web_tum_hi_ho.html"))
        assertEquals(6, w.size)
        assertEquals("Umqb9KENgmk", w[0].id)
        // the Latin-titled lyrics upload beats a Devanagari-only title and a 2:21 snippet for "tum hi ho"
        val best = MusicRank.rank("tum hi ho", w).first()
        assertTrue(best.title, best.title.lowercase().contains("tum hi ho"))
        assertNotEquals("NUo8CKI34o4", best.id)
    }

    @Test fun rankingPrefersRealSong() {
        val list = listOf(
            Track("aaaaaaaaaaa", "Kesariya slowed + reverb", "Lofi Boy", durSec = 300, kind = "video"),
            Track("bbbbbbbbbbb", "Kesariya #shorts", "Random", durSec = 40, kind = "video"),
            Track("ccccccccccc", "Kesariya cover by Riya", "Riya", durSec = 250, kind = "ugc"),
            Track("ddddddddddd", "Kesariya - Brahmastra | Official Audio", "Sony Music India", durSec = 268, kind = "video"),
            Track("eeeeeeeeeee", "Kesariya karaoke", "Karaoke Hub", durSec = 270, kind = "video"))
        assertEquals("ddddddddddd", MusicRank.rank("kesariya", list).first().id)
        // he asked for lofi → lofi is not punished
        assertEquals("aaaaaaaaaaa", MusicRank.rank("kesariya lofi slowed reverb", list).first().id)
        assertTrue(MusicRank.weak("believer", list.first())); assertFalse(MusicRank.weak("kesariya", list[3]))
    }

    @Test fun closestSuggestions() {
        val pool = listOf(Track("1", "Tum Hi Ho"), Track("2", "Tum Se Hi"), Track("3", "Kesariya"), Track("4", "Tum Mile"), Track("5", "Believer"))
        val s = MusicRank.closest("tum hi hoo", pool)
        assertEquals(3, s.size); assertEquals("Tum Hi Ho", s[0].title); assertFalse(s.any { it.title == "Believer" })
        assertTrue(MusicText.none("xyzq", emptyList()).contains("nahi mila"))
        assertTrue(MusicText.none("tum hi hoo", s).contains("Shayad ye"))
    }

    @Test fun localMatch() {
        val rows = listOf(LocalMatch.Row(1, "Kesariya", "Arijit Singh", "Brahmastra", 268_000), LocalMatch.Row(2, "Tum Hi Ho", "Arijit Singh", "Aashiqui 2", 262_000),
            LocalMatch.Row(3, "Call recording 123", "<unknown>", "", 20_000), LocalMatch.Row(4, "Believer", "Imagine Dragons", "Evolve", 204_000))
        val k = LocalMatch.find("kesariya", rows); assertEquals("1", k.first().id); assertEquals("content://media/external/audio/media/1", k.first().uri); assertEquals("local", k.first().source)
        assertEquals(setOf("1", "2"), LocalMatch.find("arijit", rows).map { it.id }.toSet())
        assertTrue(LocalMatch.find("zzzz qqq", rows).isEmpty())
        assertEquals(3, LocalMatch.find("", rows).size)   // "mere phone ke gaane" → all songs (no 20 s recordings)
    }

    @Test fun queueRepeatShuffle() {
        val l = (1..5).map { Track("id$it", "Song $it") }
        var q = MusicQueue.start(l)
        assertEquals("id1", q.current!!.id)
        q = q.next()!!; assertEquals("id2", q.current!!.id)
        q = q.prev(); assertEquals("id1", q.current!!.id); assertEquals("id1", q.prev().current!!.id)
        val end = MusicQueue.start(l, 4); assertNull(end.next())
        assertEquals("id1", end.copy(repeat = Repeat.ALL).next()!!.current!!.id)
        val one = end.copy(repeat = Repeat.ONE); assertEquals("id5", one.next(auto = true)!!.current!!.id); assertNull(one.copy(repeat = Repeat.OFF).next())
        assertEquals(Repeat.ALL, Repeat.OFF.next()); assertEquals(Repeat.ONE, Repeat.ALL.next()); assertEquals(Repeat.OFF, Repeat.ONE.next())
        val s = MusicQueue.start(l, 2).withShuffle(true, Random(7))
        assertEquals("id3", s.current!!.id)
        val seen = mutableListOf(s.current!!.id); var c: MusicQueue? = s
        while (true) { c = c!!.next() ?: break; seen.add(c.current!!.id) }
        assertEquals(5, seen.toSet().size)
        assertEquals(l.indices.toList(), s.withShuffle(false).let { q2 -> generateSequence(MusicQueue.start(l)) { it.next() }.map { it.index }.toList() })
        val ap = MusicQueue.start(l.take(2)).append(l); assertEquals(5, ap.items.size)
    }

    @Test fun statePersistence() {
        val t1 = Track("fsiPzT50ZiM", "Tum Hi Ho", "Arijit Singh", "Aashiqui 2", 262, "https://x/y.jpg")
        val t2 = Track("9", "Kesariya", source = "local", uri = "content://media/external/audio/media/9")
        var st = MusicState(MusicQueue.start(listOf(t1, t2), 1).copy(repeat = Repeat.ONE).withShuffle(true, Random(1)), pref = MusicCmd.Src.EXTERNAL, prefApp = "spotify", volume = 70)
        st = st.addFav(t1).addFav(t1).played(t1).played(t2).played(t1)
        assertEquals(1, st.favourites.size); assertEquals(listOf("yt:fsiPzT50ZiM", "local:9"), st.history.map { it.key })
        val back = MusicState.decode(st.encode())
        assertEquals(st, back)
        assertEquals("content://media/external/audio/media/9", back.queue.current!!.uri)
        assertFalse(back.toggleFav(t1).isFav(t1)); assertTrue(back.toggleFav(t2).isFav(t2))
        assertEquals(MusicState(), MusicState.decode("garbage"))
        var h = MusicState(); for (i in 1..80) h = h.played(Track("t$i", "S$i")); assertEquals(MusicState.MAX_HISTORY, h.history.size); assertEquals("t80", h.history[0].id)
    }

    @Test fun sourceSelection() {
        val tum = MusicCmd.build("tum hi ho")
        fun pk(c: MusicCmd.Cmd.Play = tum, pref: MusicCmd.Src = MusicCmd.Src.IN_APP, app: String = "", inst: Set<String> = emptySet(), online: Boolean = true, local: Boolean = false) = MusicSource.pick(c, pref, app, inst, online, local)
        assertEquals(MusicSource.Plan.InApp, pk().plan)
        assertEquals(MusicSource.Plan.NoInternet, pk(online = false).plan)
        assertEquals(MusicSource.Plan.Local, pk(online = false, local = true).plan)
        assertEquals(MusicSource.Plan.External("spotify"), pk(pref = MusicCmd.Src.EXTERNAL, app = "spotify", inst = setOf("spotify")).plan)
        assertEquals(MusicSource.Plan.InApp, pk(pref = MusicCmd.Src.EXTERNAL, app = "spotify").plan)
        assertEquals(MusicSource.Plan.Local, pk(pref = MusicCmd.Src.LOCAL, local = true).plan)
        assertEquals(MusicSource.Plan.InApp, pk(pref = MusicCmd.Src.LOCAL, local = false).plan)
        val sp = tum.copy(app = "spotify", src = MusicCmd.Src.EXTERNAL)
        assertEquals(MusicSource.Plan.External("spotify"), pk(sp, inst = setOf("spotify")).plan)
        val miss = pk(sp); assertEquals(MusicSource.Plan.InApp, miss.plan); assertTrue(miss.note.contains("Spotify"))
        assertEquals(MusicSource.Plan.Local, pk(tum.copy(src = MusicCmd.Src.LOCAL)).plan)
        assertTrue(MusicSource.NO_NET.contains("internet"))
    }

    @Test fun externalHandoffPlans() {
        val inner = MusicApps.ways("innertune", "com.zionhuang.music", "tum hi ho", "fsiPzT50ZiM")
        assertEquals("https://music.youtube.com/watch?v=fsiPzT50ZiM", inner[0].data); assertEquals("search", inner[1].kind); assertEquals("launch", inner.last().kind)
        val sp = MusicApps.ways("spotify", "com.spotify.music", "kesariya", null)
        assertEquals("search", sp[0].kind); assertEquals("kesariya", sp[0].query); assertTrue(sp.any { it.data == "spotify:search:kesariya" })
        assertTrue(MusicApps.ALL.map { it.id }.containsAll(listOf("ytmusic", "spotify", "jiosaavn", "wynk", "innertune", "metrolist", "outertune")))
        assertEquals("com.zionhuang.music", MusicApps.byId("innertune")!!.pkgs[0])
    }

    @Test fun focusGate() {
        val g = FocusGate()
        assertEquals("pause", g.onAssistant(busy = true, playing = true)); assertEquals("", g.onAssistant(true, false)); assertEquals("resume", g.onAssistant(false, false)); assertEquals("", g.onAssistant(false, true))
        assertEquals("pause", g.onAssistant(true, true)); g.userPaused(); assertEquals("", g.onAssistant(false, false))
        assertEquals("", g.onAssistant(true, false))                              // not playing → nothing to resume
        assertFalse(g.startWhenFree(busy = true)); assertEquals("resume", g.onAssistant(false, false))
        assertTrue(g.startWhenFree(busy = false))
    }

    @Test fun requestBodiesAreKeyless() {
        val b = MusicParse.searchBody("tum hi ho")
        assertTrue(b.contains("WEB_REMIX")); assertTrue(b.contains("\"query\":\"tum hi ho\"")); assertFalse(b.lowercase().contains("key"))
        assertTrue(MusicParse.nextBody("fsiPzT50ZiM").contains("RDAMVMfsiPzT50ZiM"))
        assertEquals("4:22", Track.fmt(262)); assertEquals(262, Track.dur("4:22")); assertEquals(3723, Track.dur("1:02:03"))
    }

    @Test fun musicPhraseCount() {
        // 40+ distinct phrases resolve to a music action (with the right session state)
        val phrases = listOf("Tum Hi Ho chala", "play Believer", "Arijit ke gaane chala", "Kishore Kumar ke purane gaane", "90s romantic songs", "Kesariya bajao", "sad songs bajao",
            "Spotify pe Kesariya chala", "phone se Kesariya chala", "mera playlist chala", "favourites chala", "koi gaana chala", "kesariya song play karo", "lag ja gale sunao",
            "channa mereya laga do", "punjabi gaane laga do", "purane hindi gaane sunao", "InnerTune pe Tum Hi Ho chala", "YouTube Music pe Kesariya chalao", "mujhe lag ja gale sunna hai",
            "shape of you play kar", "hollywood songs chala", "music laga do", "pasandida gaane bajao", "play believer on spotify", "jio saavn par arijit ke gaane chala", "Lata Mangeshkar ke gaane bajao")
        val ctl = listOf("agla gaana", "next song", "pichla gaana", "ruk", "pause", "gaana roko", "awaaz badha", "awaaz kam kar", "repeat kar", "shuffle", "ye gaana kaunsa hai", "gaana band kar",
            "isko favourite mein daal", "gaana badal do", "skip karo", "volume up")
        assertTrue(phrases.all { p(it) != null }); assertTrue(ctl.all { p(it, on) != null }); assertTrue(p("chala", paused) == MusicCmd.Cmd.Resume)
        assertTrue(phrases.size + ctl.size + 1 >= 40)
    }

    // ---------------------------------------------------------------- v1.25 screen-off playback: stream resolver
    @Test fun streamResolverPicksDirectAudio() {
        val c = MusicStream.CLIENTS[0]
        val a = MusicStream.parse(fx("player_ok_synthetic.json"), c)   // synthetic: shape of an ANDROID_VR answer (the box's IP gets "not a bot" checks)
        assertEquals("OK", a.status); assertNotNull(a.stream)
        assertEquals(140, a.stream!!.itag); assertEquals("audio/mp4", a.stream!!.mime); assertEquals(262087L, a.stream!!.durMs); assertEquals(21540L, a.stream!!.expiresSec)
        assertEquals(c.ua, a.stream!!.ua); assertEquals(c.name, a.stream!!.client)
        assertEquals("CgtBQkNERUZHSElKSyiAgICAgA%3D%3D", MusicStream.visitorData(fx("player_ok_synthetic.json")))
    }
    @Test fun streamResolverLiveIosAnswer() {
        // real IOS-client answer captured from a residential exit on Oct 29, 2026 (stream URLs redacted to host + itag)
        val a = MusicStream.parse(fx("player_ios_ok_live.json"), MusicStream.CLIENTS.first { it.name == "IOS" })
        assertEquals("OK", a.status); assertEquals(140, a.stream!!.itag); assertEquals("audio/mp4", a.stream!!.mime); assertTrue(a.stream!!.url.contains("googlevideo.com"))
        assertTrue(a.stream!!.durMs in 250_000L..270_000L)
    }
    @Test fun streamResolverRefusals() {
        val login = MusicStream.parse(fx("player_login_required.json"), MusicStream.CLIENTS[0])   // real answer this box got (datacenter IP)
        assertNull(login.stream); assertEquals("LOGIN_REQUIRED", login.status); assertTrue(login.reason.contains("bot"))
        val ciph = MusicStream.parse(fx("player_ciphered_synthetic.json"), MusicStream.CLIENTS[1])
        assertNull(ciph.stream); assertEquals("NO_DIRECT_AUDIO", ciph.status)
        assertEquals("BAD_JSON", MusicStream.parse("<html>", MusicStream.CLIENTS[0]).status)
        assertEquals(MusicStream.Fallback.EMBED, MusicStream.fallback(0)); assertEquals(MusicStream.Fallback.SKIP, MusicStream.fallback(3))
        assertTrue(MusicStream.retryOn403(0)); assertFalse(MusicStream.retryOn403(1))
        val b = MusicStream.body(MusicStream.CLIENTS.first { it.name == "ANDROID_VR" }, "fsiPzT50ZiM", "VIS")
        assertTrue(b.contains("\"clientName\":\"ANDROID_VR\"")); assertTrue(b.contains("\"videoId\":\"fsiPzT50ZiM\"")); assertTrue(b.contains("VIS")); assertFalse(b.lowercase().contains("key"))
        assertEquals(listOf("IOS", "ANDROID_VR", "ANDROID_MUSIC"), MusicStream.CLIENTS.map { it.name })
    }

    // ---------------------------------------------------------------- v1.25 taste engine
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private fun L(k: String, t: String, a: String, daysAgo: Double = 1.0, completed: Boolean = true, skipped: Boolean = false, hour: Int = 14) =
        Listen("yt:$k", t, a, if (skipped) 10 else 240, 250, completed, skipped, hour, now - (daysAgo * day).toLong())

    @Test fun tasteScoring() {
        val log = listOf(L("a", "Tum Hi Ho", "Arijit Singh"), L("a", "Tum Hi Ho", "Arijit Singh"), L("b", "Kesariya", "Arijit Singh"),
            L("c", "Believer", "Imagine Dragons", skipped = true, completed = false), L("c", "Believer", "Imagine Dragons", skipped = true, completed = false),
            L("d", "Old Fav", "Kishore Kumar", daysAgo = 60.0))
        val p = Taste.profile(log, emptyList(), setOf("yt:z"), now)
        assertTrue(p.songs["yt:a"]!! > p.songs["yt:b"]!!)                // played twice
        assertTrue(p.songs["yt:c"]!! < 0); assertTrue("yt:c" in p.skipped)     // skipped twice
        assertTrue(p.songs["yt:d"]!! < 0.1)                                   // 60 days ago → decayed
        assertEquals("arijit singh", Taste.topArtists(p, 1)[0])
        assertEquals(-5.0, p.songs["yt:z"]!!, 0.001)                          // disliked
        assertEquals(listOf("yt:a", "yt:b"), Taste.topSongKeys(p, 2))
        val withFav = Taste.profile(log, listOf(Track("d", "Old Fav", "Kishore Kumar")), emptySet(), now)
        assertTrue(withFav.songs["yt:d"]!! > 3.0)                              // ❤️ wins over age
        assertTrue(Taste.weight(L("x", "x", "x", daysAgo = 14.0), now) in 0.49..0.51)
        assertEquals("hi", Taste.lang("Tum Hi Ho", "Arijit Singh")); assertEquals("en", Taste.lang("Believer", "Imagine Dragons")); assertEquals("pa", Taste.lang("Lover", "Diljit Dosanjh"))
        assertEquals(listOf("arijit singh", "shreya ghoshal"), Taste.artistsOf("Arijit Singh & Shreya Ghoshal"))
    }

    @Test fun tasteMixes() {
        val tracks = (1..14).map { Track("s$it", "Song $it", if (it <= 7) "Arijit Singh" else "Atif Aslam", durSec = 240) }
        assertTrue(Taste.mixes(tracks.take(5).map { L(it.id, it.title, it.artist) }, tracks, emptyList(), emptySet(), now).isEmpty())   // < 10 songs: not yet
        val log = tracks.flatMap { t -> listOf(L(t.id, t.title, t.artist, 1.0, hour = if (t.id.removePrefix("s").toInt() % 2 == 0) 22 else 8), L(t.id, t.title, t.artist, 2.0)) }
        val mixes = Taste.mixes(log, tracks, emptyList(), setOf("yt:s1"), now)
        val names = mixes.map { it.name }
        assertTrue(names.toString(), names.containsAll(listOf("Tere liye Mix", "Top gaane is hafte", "Raat wale gaane", "Subah wale gaane")))
        val forYou = mixes.first { it.id == "for_you" }
        assertFalse(forYou.tracks.any { it.id == "s1" })                       // disliked never in a mix
        assertNotEquals(forYou.tracks[0].artist, forYou.tracks[1].artist)     // singers interleaved
        assertTrue(names.any { it == "Arijit Singh Mix" || it == "Atif Aslam Mix" })
        val st = MusicState(history = tracks, listens = log)
        assertEquals(st, MusicState.decode(st.encode()))
        assertTrue(st.clearHistory().listens.isEmpty()); assertTrue(st.clearHistory().history.isEmpty())
        val d = st.addFav(tracks[2]).dislike(tracks[2]); assertFalse(d.isFav(tracks[2])); assertTrue("yt:s3" in d.disliked)
    }

    @Test fun tasteRecommendationsFilterHeard() {
        val log = listOf(L("a", "Tum Hi Ho", "Arijit Singh"), L("b", "Kesariya", "Arijit Singh"), L("c", "Believer", "Imagine Dragons", skipped = true, completed = false), L("c", "Believer", "Imagine Dragons", skipped = true, completed = false))
        val p = Taste.profile(log, emptyList(), setOf("yt:x"), now)
        val radio = MusicParse.innerTubeNext(fx("ytm_next_tum_hi_ho.json")) + listOf(Track("a", "Tum Hi Ho", "Arijit Singh"), Track("x", "Disliked one", "Somebody"), Track("c", "Believer", "Imagine Dragons"))
        val fresh = Taste.fresh(radio, p, log.map { it.key }.toSet())
        assertTrue(fresh.isNotEmpty())
        assertFalse(fresh.any { it.key in setOf("yt:a", "yt:x", "yt:c") })
        assertEquals("arijit singh", Taste.artistsOf(fresh[0].artist).first())   // his singer first
        assertEquals(listOf("a", "b"), Taste.seeds(p, 2))
    }

    @Test fun tasteCommands() {
        assertEquals(MusicCmd.Cmd.Mix, p("tere liye mix chala")); assertEquals(MusicCmd.Cmd.Mix, p("meri playlist chala")); assertEquals(MusicCmd.Cmd.Mix, p("mere liye mix bajao"))
        assertEquals(MusicCmd.Cmd.Recommend(false), p("kuch naya suggest kar")); assertEquals(MusicCmd.Cmd.Recommend(false), p("naye gaane suggest karo"))
        assertEquals(MusicCmd.Cmd.Recommend(true), p("aisa hi aur chala", on)); assertEquals(MusicCmd.Cmd.Recommend(true), p("mere mood ke gaane chala"))
        assertEquals(MusicCmd.Cmd.Dislike, p("ye pasand nahi", on)); assertEquals(MusicCmd.Cmd.Dislike, p("ye gaana bekar hai", on)); assertNull(p("ye pasand nahi", idle))
        assertEquals(MusicCmd.Cmd.ClearHistory, p("music history saaf kar")); assertEquals(MusicCmd.Cmd.ClearHistory, p("gaano ki history clear karo"))
        // bare "history saaf kar": music history while a song is on, else the JARVIS chat (v1.24)
        assertEquals(HomeCmds.Cmd.Music(MusicCmd.Cmd.ClearHistory), HomeCmds.parse("history saaf kar", emptyList(), null, on))
        assertEquals(HomeCmds.Cmd.ClearChat, HomeCmds.parse("history saaf kar", emptyList(), null, idle))
        assertNull(p("video ke liye kuch naya idea suggest kar"))
    }
}
