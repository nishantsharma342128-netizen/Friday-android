package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.58 — music player screen + endless same-vibe autoplay (his Nov 2 5:37 AM ask). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V158MusicPlayerTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { if (v.getChildAt(it).visibility == View.VISIBLE) all(v.getChildAt(it)) else "" } else ""
    private fun find(v: View, desc: String): View? { if (v.contentDescription?.toString() == desc) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), desc)?.let { return it }; return null }
    private fun read(rel: String): String = listOf(rel, "app/$rel").map { File(it) }.first { it.exists() }.readText()

    private fun t(id: String, title: String, artist: String = "Arijit Singh", d: Int = 250) = Track(id.padEnd(11, 'x').take(11), title, artist, durSec = d, thumb = Track.thumbFor(id))
    private val tum = Track("Umqb9KENgmk", "Tum Hi Ho", "Arijit Singh", "Aashiqui 2", 262, Track.thumbFor("Umqb9KENgmk"))
    private val radio = listOf(t("chann", "Channa Mereya"), t("agar", "Agar Tum Saath Ho", "Alka Yagnik, Arijit Singh"), t("raabta", "Raabta"),
        t("hawayein", "Hawayein"), t("phir", "Phir Bhi Tumko Chaahunga"), t("kesariya", "Kesariya"))

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = "test-key"
        Prefs.lookJson = ""; HomeLook.reload(); Prefs.serviceWanted = false; Prefs.faceMode = false; Prefs.characterMode = false; Prefs.listenOnOpen = false
        app.getSharedPreferences("jarvis", 0).edit().remove("music_open_screen").remove("music_same_vibe").commit()
        File(app.filesDir, "home_chat/chat.json").delete(); ChatStore.reinit(app)
        File(app.filesDir, "music/music.json").delete(); MusicStore.reinit(app); MusicPlayer.debugReset()
        MusicScreen.lockOverride = false; MusicScreen.screenOnOverride = true
    }
    @After fun tearDown() { MusicPlayer.debugReset(); MusicScreen.lockOverride = null; MusicScreen.screenOnOverride = null; MusicPlayerActivity.artForTests = null }

    // ------------------------------------------------------------------ settings defaults
    @Test fun settingsDefaultOn() {
        assertTrue(Prefs.musicOpenScreen); assertTrue(Prefs.musicSameVibe)
        assertTrue(MusicScreen.enabled()); assertTrue(MusicVibe.enabled())
        Prefs.musicSameVibe = false; assertFalse(MusicVibe.enabled()); Prefs.musicSameVibe = true
    }
    @Test fun settingsRowsInMusicScreen() {
        val a = Robolectric.buildActivity(MusicSettingsActivity::class.java).setup().get(); idle()
        val s = all(a.window.decorView)
        assertTrue(s, s.contains("Song bolte hi player screen kholo")); assertTrue(s.contains("Same type ke gaane chalte raho"))
    }

    // ------------------------------------------------------------------ command → opens the screen
    @Test fun openRule() {
        assertTrue(MusicScreen.shouldOpen(pref = true, locked = false, screenOn = true, carMode = false))
        assertFalse(MusicScreen.shouldOpen(false, false, true, false))     // setting OFF
        assertFalse(MusicScreen.shouldOpen(true, true, true, false))       // lock screen: keep playing, don't force the screen
        assertFalse(MusicScreen.shouldOpen(true, false, false, false))     // screen off
        assertFalse(MusicScreen.shouldOpen(true, false, true, true))       // driving (car mode)
    }
    @Test fun maybeOpenStartsPlayerActivity() {
        shadowOf(app).clearNextStartedActivities()
        assertTrue(MusicScreen.maybeOpen(app))
        val i: Intent = shadowOf(app).nextStartedActivity
        assertEquals(MusicPlayerActivity::class.java.name, i.component?.className)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(i.getBooleanExtra(MusicPlayerActivity.EXTRA_FROM_OVERLAY, false))   // JARVIS not on screen = came from the overlay
    }
    @Test fun maybeOpenSkippedWhenLockedOrOff() {
        shadowOf(app).clearNextStartedActivities()
        MusicScreen.lockOverride = true; assertFalse(MusicScreen.maybeOpen(app)); assertNull(shadowOf(app).nextStartedActivity)
        MusicScreen.lockOverride = false; Prefs.musicOpenScreen = false; assertFalse(MusicScreen.maybeOpen(app)); assertNull(shadowOf(app).nextStartedActivity)
        Prefs.musicOpenScreen = true
    }
    @Test fun playCommandsAreWiredToOpenTheScreen() {
        val src = read("src/main/java/com/nishant/jarvis/MusicAndroid.kt")
        val fin = src.substring(src.indexOf("private fun finish(c: Context"), src.indexOf("fun handoff("))
        assertTrue(fin, Regex("MusicPlayer.start\\(c, q\\)\\s*\\n\\s*MusicScreen.maybeOpen\\(c\\)").containsMatchIn(fin))
        assertTrue(fin.contains("MusicQueue.start(local, 0, \"local\")); MusicScreen.maybeOpen(c)"))
        assertTrue(src.contains("MusicQueue.start(mix.tracks, 0, mix.name)); MusicScreen.maybeOpen(c)"))
        val man = read("src/main/AndroidManifest.xml")
        assertTrue(man.contains("android:name=\".MusicPlayerActivity\" android:exported=\"false\""))
        // embed fallback must not throw him back into chat while the player is in front
        assertTrue(src.contains("!MainActivityVisible.visible && !MusicPlayerActivity.visible"))
    }

    // ------------------------------------------------------------------ endless same vibe
    @Test fun extendsOnlyWhenTwoOrFewerLeft() {
        val q4 = MusicQueue.start(listOf(tum) + radio.take(3))            // 3 after current
        assertFalse(MusicVibe.needsMore(q4))
        assertTrue(MusicVibe.needsMore(q4.copy(index = 1)))              // 2 left
        assertTrue(MusicVibe.needsMore(MusicQueue.start(listOf(tum))))   // single song
        assertFalse(MusicVibe.needsMore(q4.copy(index = 1, repeat = Repeat.ALL)))   // his own loop
        assertEquals(0, MusicQueue().remaining())
        val sh = MusicQueue.start(listOf(tum) + radio.take(4)).withShuffle(true, kotlin.random.Random(3))
        assertEquals(4, sh.remaining()); assertEquals(4, sh.upNext(10).size)
    }
    @Test fun pickSkipsHistoryDislikedQueuedAndDupes() {
        var st = MusicState(queue = MusicQueue.start(listOf(tum, radio[0])))
        st = st.played(radio[1]).dislike(radio[2])
        val cands = listOf(tum, radio[0], radio[1], radio[2], radio[3], radio[3], radio[4], t("short", "Intro", d = 30))
        val p = MusicVibe.pick(cands, st)
        assertEquals(listOf(radio[3], radio[4]).map { it.key }, p.map { it.key })
        // everything already heard → same-vibe songs from history are better than silence (never disliked/queued)
        val st2 = MusicState(queue = MusicQueue.start(listOf(tum))).played(radio[3]).played(radio[4]).dislike(radio[2])
        assertEquals(listOf(radio[3], radio[4]).map { it.key }, MusicVibe.pick(listOf(radio[2], radio[3], radio[4]), st2).map { it.key })
    }
    @Test fun extendUsesRadioOfCurrentThenSeedThenSearch() {
        val q = MusicQueue.start(listOf(tum, radio[0], radio[1])).copy(index = 2)   // seed = Tum Hi Ho, now on Agar Tum Saath Ho
        val st = MusicState(queue = q)
        val asked = ArrayList<String>()
        val r1 = MusicVibe.extend(q, st, { id -> asked += "radio:$id"; if (id == radio[1].id) radio.drop(2) else emptyList() }, { s -> asked += "search:$s"; emptyList() })
        assertEquals(listOf("radio:${radio[1].id}"), asked); assertEquals(radio.drop(2).map { it.key }, r1.map { it.key })
        asked.clear()
        val r2 = MusicVibe.extend(q, st, { id -> asked += "radio:$id"; if (id == tum.id) radio.drop(3) else emptyList() }, { s -> asked += "search:$s"; emptyList() })
        assertEquals(listOf("radio:${radio[1].id}", "radio:${tum.id}"), asked); assertEquals(3, r2.size)
        asked.clear()
        val r3 = MusicVibe.extend(q, st, { id -> asked += "radio:$id"; throw RuntimeException("offline") }, { s -> asked += "search:$s"; if (s == "Arijit Singh songs") listOf(t("ae", "Ae Dil Hai Mushkil")) else emptyList() })
        assertEquals("search:Arijit Singh songs", asked.last()); assertEquals("Ae Dil Hai Mushkil", r3.single().title)
        // phone song: no radio, straight to search on its singer
        val local = Track("42", "Kal Ho Naa Ho", "Sonu Nigam", source = "local", uri = "content://x/42")
        asked.clear(); MusicVibe.extend(MusicQueue.start(listOf(local)), MusicState(), { id -> asked += "radio:$id"; emptyList() }, { s -> asked += "search:$s"; emptyList() })
        assertEquals(listOf("search:Sonu Nigam songs"), asked)
        assertEquals("Arijit Singh", MusicVibe.mainArtist("Arijit Singh, Shreya Ghoshal & Pritam"))
    }
    @Test fun newSongResetsTheVibe() {
        val q1 = MusicQueue.start(listOf(tum) + radio, 0, "tum hi ho")
        assertEquals(tum.key, q1.vibe); assertEquals(tum, MusicVibe.seedOf(q1))
        assertEquals(tum.key, q1.append(listOf(t("x1", "New one"))).vibe)                  // autoplay keeps the vibe
        val kishore = Track("kishoreid11", "Pal Pal Dil Ke Paas", "Kishore Kumar")
        val q2 = MusicQueue.start(listOf(kishore), 0, "kishore ke gaane")
        assertEquals(kishore.key, q2.vibe); assertEquals("Kishore Kumar songs", MusicVibe.fallbackQuery(MusicVibe.seedOf(q2)))
        // a refill started for the old vibe is dropped
        val g = MusicVibe.Gate(); val started = g.gen
        assertTrue(g.current(started, q1.vibe, q1))
        g.reset()
        assertFalse(g.current(started, q1.vibe, q2))
        // persisted
        assertEquals(q1.vibe, MusicQueue.of(q1.toJson()).vibe)
        // the player resets its gate on every new start
        assertTrue(read("src/main/java/com/nishant/jarvis/MusicAndroid.kt").contains("vibeGate.reset()"))
    }
    @Test fun upNextAndJump() {
        val q = MusicQueue.start(listOf(tum) + radio)
        assertEquals(radio.take(3).map { it.title }, q.upNext(3).map { it.second.title })
        assertEquals(3, q.jump(3).index); assertEquals(q, q.jump(99))
    }
    @Test fun artCrop() {
        assertEquals(Triple(105, 45, 270), MusicArt.squareOf(480, 360))   // hqdefault: inner 16:9 picture, centre square
        assertEquals(Triple(0, 0, 544), MusicArt.squareOf(544, 544))
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", MusicArt.bigUrl("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"))
    }

    // ------------------------------------------------------------------ the screen
    private fun art(): Bitmap? = listOf("src/test/resources/music/tumhiho_hq.jpg", "app/src/test/resources/music/tumhiho_hq.jpg").map { File(it) }.firstOrNull { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    @Test fun screenShowsSongAndUpdatesLive() {
        MusicPlayerActivity.artForTests = art()
        MusicPlayer.debugShow(app, MusicQueue.start(listOf(tum) + radio.take(4), 0, "Tum Hi Ho"), isPlaying = true)
        val c = Robolectric.buildActivity(MusicPlayerActivity::class.java).setup(); idle(); val a = c.get()
        assertTrue(MusicPlayerActivity.visible)
        var s = all(a.window.decorView)
        for (w in listOf("ABHI CHAL RAHA HAI", "Tum Hi Ho", "Arijit Singh", "AGLE GAANE", "Channa Mereya", "Raabta", "1:23", "4:22", "Isi type ke gaane", "Pasand (0)")) assertTrue("$w in $s", s.contains(w))
        assertNotNull(find(a.window.decorView, "Rok do"))
        // MusicPlayer listener → paused shows ▶
        MusicPlayer.debugShow(app, MusicStore.state.queue, isPlaying = false); idle()
        assertNotNull(find(a.window.decorView, "Chala do")); assertTrue(all(a.window.decorView).contains("Ruka hua"))
        // next song (voice "agla gaana") → screen follows
        MusicPlayer.debugShow(app, MusicStore.state.queue.copy(index = 1), isPlaying = true); idle()
        s = all(a.window.decorView); assertTrue(s, s.contains("Channa Mereya")); assertNotNull(find(a.window.decorView, "Rok do"))
        // autoplay appended songs → "Agle gaane" grows live
        MusicStore.update { it.copy(queue = it.queue.append(listOf(t("kesar2", "Kesariya Rangu")))) }; idle()
        MusicPlayer.debugShow(app, MusicStore.state.queue.copy(index = 4), isPlaying = true); idle()
        assertTrue(all(a.window.decorView).contains("Kesariya Rangu"))
        // ♥ favourite
        find(a.window.decorView, "Favourite mein daalo")!!.performClick(); idle()
        assertTrue(MusicStore.state.favourites.any { it.title == "Hawayein" }); assertNotNull(find(a.window.decorView, "Favourite hai"))
        assertEquals("❤️ Pasand mein add", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertTrue(all(a.window.decorView).contains("Pasand (1)"))
        find(a.window.decorView, "Favourite hai")!!.performClick(); idle()
        assertEquals("Pasand se hata", org.robolectric.shadows.ShadowToast.getTextOfLatestToast()); assertTrue(MusicStore.state.favourites.isEmpty())
        c.pause(); assertFalse(MusicPlayerActivity.visible)
        c.stop().destroy()
    }
    @Test fun emptyStateWhenNothingPlays() {
        val c = Robolectric.buildActivity(MusicPlayerActivity::class.java).setup(); idle()
        assertTrue(all(c.get().window.decorView).contains("Abhi koi gaana nahi chal raha"))
        c.pause().stop().destroy()
    }
    @Test fun chatCardIsOneCompactLineThatOpensPlayer() {
        MusicPlayer.debugShow(app, MusicQueue.start(listOf(tum) + radio.take(2), 0, "tum hi ho"), isPlaying = true)
        MusicCards.nowPlaying(tum); MusicCards.nowPlaying(tum); MusicCards.nowPlaying(tum)
        assertEquals(1, ChatStore.all().count { it.card?.key == MusicCards.KEY })
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); idle(); val a = c.get()
        shadowOf(app).clearNextStartedActivities()
        val card = find(a.window.decorView, "Player kholo")
        assertNotNull(card); card!!.performClick()
        val i = shadowOf(a).nextStartedActivity ?: shadowOf(app).nextStartedActivity
        assertEquals(MusicPlayerActivity::class.java.name, i?.component?.className)
        c.pause().stop().destroy()
    }


    // ------------------------------------------------------------------ v1.58 likes (his 5:49 AM add)
    @Test fun likedSongPhrasesPlayAllLikes() {
        val idle = MusicCmd.Ctx(); val on = MusicCmd.Ctx(active = true)
        for (s in listOf("mere favourite song chala", "mere favorite song chala", "mere favrate gaane chala", "mere favorit songs bajao", "fevorite song play karo",
                "like wale gaane chala", "like kiye hue gaane chalao", "liked songs chala", "liked songs play karo", "pasand wale gaane chala", "pasand wale song bajao",
                "Jarvis mere favourite songs chala do", "favourites chala", "pasandida gaane bajao", "play my favorite songs", "play liked songs")) {
            assertEquals(s, MusicCmd.Cmd.Favourites, MusicCmd.parse(s, idle))
            assertEquals(s, MusicCmd.Cmd.Favourites, MusicCmd.parse(s, on))
            assertEquals(s, HomeCmds.Cmd.Music(MusicCmd.Cmd.Favourites), HomeCmds.parse(s, emptyList(), null, idle))
        }
        // liking the song that plays now
        for (s in listOf("ye gaana like kar", "like kar do", "isko like karo", "ye song like kar de", "pasand hai", "ye gaana pasand hai", "mujhe ye pasand aaya", "isko favourite mein daal"))
            assertEquals(s, MusicCmd.Cmd.AddFavourite, MusicCmd.parse(s, on))
        // dislike still wins, and no song playing = not a like
        assertEquals(MusicCmd.Cmd.Dislike, MusicCmd.parse("ye gaana pasand nahi", on))
        assertNotEquals(MusicCmd.Cmd.AddFavourite, MusicCmd.parse("pasand hai", idle))
        // unchanged neighbours
        assertEquals(MusicCmd.Cmd.Mix, MusicCmd.parse("mera playlist chala", idle))
        assertTrue(MusicCmd.parse("Arijit ke gaane chala", idle) is MusicCmd.Cmd.Play)
    }
    @Test fun likedQueueIsAllLikesShuffledThenSameVibe() {
        val favs = listOf(tum) + radio
        val q = MusicHooks.likedQueue(favs, null, kotlin.random.Random(7))
        assertEquals(favs.map { it.key }.toSet(), q.items.map { it.key }.toSet()); assertEquals(favs.size, q.items.size)
        assertNotEquals(favs.map { it.key }, q.items.map { it.key })           // shuffled
        assertEquals(MusicHooks.LIKED_ORIGIN, q.origin); assertEquals(Repeat.OFF, q.repeat)
        val q2 = MusicHooks.likedQueue(favs, radio[2]); assertEquals(radio[2].key, q2.items[0].key); assertEquals(radio[2].key, q2.vibe)
        // near the end of the liked list → same-vibe autoplay tops it up (never stops)
        assertTrue(MusicVibe.needsMore(q.copy(index = q.items.size - 2)))
        assertTrue(MusicHooks.NO_LIKES.contains("♥"))
    }
    @Test fun likedListOnPlayer() {
        MusicStore.update { it.addFav(radio[1]).addFav(radio[0]).addFav(tum) }
        MusicPlayer.debugShow(app, MusicQueue.start(listOf(tum) + radio.take(3), 0, "x"), isPlaying = true)
        val c = Robolectric.buildActivity(MusicPlayerActivity::class.java).setup(); idle(); val a = c.get()
        assertTrue(all(a.window.decorView).contains("Pasand (3)"))
        find(a.window.decorView, "Pasand ke gaane")!!.performClick(); idle()
        val d = a.likedDialog!!; assertTrue(d.isShowing)
        val dv = d.window!!.decorView
        var s = all(dv); for (w in listOf("Pasand ke gaane (3)", "Sab chalao", "Tum Hi Ho", "Channa Mereya", "Agar Tum Saath Ho")) assertTrue("$w in $s", s.contains(w))
        // long-press removes
        find(dv, "Pasand: Channa Mereya")!!.performLongClick(); idle()
        assertFalse(MusicStore.state.favourites.any { it.title == "Channa Mereya" })
        s = all(d.window!!.decorView); assertTrue(s, s.contains("Pasand ke gaane (2)")); assertFalse(s.contains("Channa Mereya"))
        assertTrue(all(a.window.decorView).contains("Pasand (2)"))
        c.pause().stop().destroy()
    }
    @Test fun likesWiring() {
        val src = read("src/main/java/com/nishant/jarvis/MusicAndroid.kt")
        assertTrue(src.contains("MusicCmd.Cmd.Favourites -> playLiked(c, null)"))
        val pl = src.substring(src.indexOf("fun playLiked("), src.indexOf("fun playLiked(") + 700)
        assertTrue(pl, pl.contains("MusicScreen.maybeOpen(c)")); assertTrue(pl.contains("NO_LIKES"))
    }

    /** Preview for Nishant: build/screens/v158_player.png (real activity, real layout values). */
    @Test fun renderPreview() {
        MusicPlayerActivity.artForTests = art()
        MusicStore.update { it.addFav(tum) }
        // the real YouTube Music radio of "Tum Hi Ho" (read Nov 2, 2026) with its real thumbnails
        val real = listOf(Track("vUCM_0evdQY", "Ae Dil Hai Mushkil", "Arijit Singh", durSec = 179), Track("hoNb6HuNmU0", "Khairiyat", "Arijit Singh", durSec = 239),
            Track("xRb8hxwN5zc", "Agar Tum Saath Ho", "Alka Yagnik, Arijit Singh", durSec = 192), Track("gvyUuxdRdR4", "Raataan Lambiyan", "Jubin Nautiyal", durSec = 152),
            Track("tQL-gx7PeBc", "Sunn Raha Hai", "Ankit Tiwari", durSec = 166)).map { it.copy(thumb = Track.thumbFor(it.id)) }
        for (r in real) listOf("src/test/resources/music/${r.id}.jpg", "app/src/test/resources/music/${r.id}.jpg").map { File(it) }.firstOrNull { it.exists() }?.let { Thumbs.put(r.thumb, BitmapFactory.decodeFile(it.path)) }
        MusicPlayer.debugShow(app, MusicQueue.start(listOf(tum) + real, 0, "Tum Hi Ho"), isPlaying = true)
        val c = Robolectric.buildActivity(MusicPlayerActivity::class.java).setup(); idle(); val a = c.get()
        val w = 1080; val h = 2340
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.drawColor(UiKit.BG); v.draw(cv)
        val f = File("build/screens/v158_player.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        c.pause().stop().destroy()
    }
}
