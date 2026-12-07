package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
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

/** v1.24 Robolectric renders → app/build/screens/v124_*.png (JARVIS home, FRIDAY active, chat cards, ⚙️ settings, dark/light, wake ON/OFF, custom AI, intro). */
/** v1.25 JARVIS Music renders → app/build/screens/v125_*.png (chat with now-playing card, mini-player on home, ⚙️ Music settings, ⚙️ with the Music row). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V125ScreensTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { if (v.getChildAt(it).visibility == View.VISIBLE) all(v.getChildAt(it)) else "" } else ""
    private fun scrolls(v: View): List<ScrollView> = (if (v is ScrollView) listOf(v) else emptyList()) + (if (v is ViewGroup) (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) } else emptyList())
    private fun png(b: Bitmap, name: String) { val f = File("build/screens/$name"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun saveWindow(a: android.app.Activity, name: String, w: Int = 1080, h: Int = 2340, bottom: Boolean = true) {
        idle()
        val v = a.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        if (bottom) scrolls(v).forEach { it.scrollTo(0, 100000) }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(HomeLook.bg); v.draw(c); png(b, name)
    }
    private fun saveTall(root: View, name: String) {
        idle()
        val sv = scrolls(root).first(); val content = sv.getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(800, 9000); content.layout(0, 0, 1080, h)
        val bmp = Bitmap.createBitmap(1080, h + 330, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(HomeLook.bg)
        val top = (root as ViewGroup); top.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); top.layout(0, 0, 1080, 2340)
        // header + search (first 330 px of the window) then the whole list
        c.save(); c.clipRect(0, 0, 1080, 330); top.draw(c); c.restore()
        c.translate(0f, 330f); content.draw(c)
        png(bmp, name)
    }

    private val tum = Track("fsiPzT50ZiM", "Tum Hi Ho", "Arijit Singh", "Aashiqui 2", 262, "")
    private val songs = listOf(tum, Track("utU4laPPKls", "Sanam Re", "Arijit Singh", "", 310), Track("lOBmToX9gr8", "Sunn Raha Hai", "Ankit Tiwari", "", 391),
        Track("1nrKhy0z6JI", "Kal Ho Naa Ho", "Sonu Nigam", "", 322), Track("TptB8jNQmb8", "Phir Mohabbat", "Arijit Singh", "", 333), Track("aaaaaaaaaa1", "Kesariya", "Arijit Singh", "", 268),
        Track("aaaaaaaaaa2", "Believer", "Imagine Dragons", "", 204), Track("aaaaaaaaaa3", "Pal Pal Dil Ke Paas", "Kishore Kumar", "", 270), Track("aaaaaaaaaa4", "Lag Ja Gale", "Lata Mangeshkar", "", 255),
        Track("aaaaaaaaaa5", "Channa Mereya", "Arijit Singh", "", 289), Track("aaaaaaaaaa6", "Shape of You", "Ed Sheeran", "", 233))

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.onboarded = true; Prefs.introSeen = true; Prefs.v124IntroSeen = true; Prefs.apiKey = "test-key"
        Prefs.lookJson = ""; HomeLook.reload(); Prefs.serviceWanted = false; Prefs.faceMode = false; Prefs.characterMode = false
        Prefs.persona = Persona.JARVIS; Prefs.greeting = false; Prefs.listenOnOpen = false
        AiStore.reinit(app); File(app.filesDir, "ai_creator/ais.json").delete(); AiStore.active = ""
        File(app.filesDir, "home_chat/chat.json").delete(); ChatStore.reinit(app)
        File(app.filesDir, "music/music.json").delete(); MusicStore.reinit(app); MusicPlayer.debugReset()
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.POST_NOTIFICATIONS, android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.CALL_PHONE)
    }
    @After fun tearDown() { MusicPlayer.debugReset(); HomeLook.look = ThemeCmd.Look(); Prefs.persona = Persona.JARVIS }

    private fun home() = Robolectric.buildActivity(MainActivity::class.java).setup().also { idle() }

    @Test fun chatWithNowPlayingCard() {
        ChatStore.add("YOU", "JARVIS, Tum Hi Ho chala")
        MusicPlayer.debugShow(app, MusicQueue.start(songs, 0, "tum hi ho"), isPlaying = true)
        MusicCards.nowPlaying(tum)
        ChatStore.add("JARVIS", "🎵 \"Tum Hi Ho\" · Arijit Singh chala raha hoon")
        ChatStore.add("YOU", "isko favourite mein daal")
        MusicStore.update { it.addFav(tum) }
        ChatStore.add("JARVIS", "❤️ \"Tum Hi Ho\" favourites mein daal diya.")
        MusicCards.nowPlaying(tum)      // the now-playing card moves to the end when it updates
        val c = home(); val a = c.get(); idle()
        val t = all(a.window.decorView)
        assertTrue(t, t.contains("ABHI CHAL RAHA HAI")); assertTrue(t.contains("Tum Hi Ho")); assertTrue(t.contains("❤️")); assertTrue(t.contains("⏸"))
        assertTrue(t.contains("🌐 online · Arijit Singh"))      // mini-player
        saveWindow(a, "v125_chat_now_playing.png")
        c.pause().stop().destroy()
    }

    @Test fun miniPlayerOnHome() {
        ChatStore.add("YOU", "Arijit ke gaane chala")
        ChatStore.add("JARVIS", "🎵 Arijit ke gaane chala raha hoon: pehla \"Sanam Re\" (Arijit Singh)")
        MusicPlayer.debugShow(app, MusicQueue.start(songs.drop(1), 0, "arijit songs"), isPlaying = false)
        val c = home(); val a = c.get(); idle()
        val t = all(a.window.decorView)
        assertTrue(t.contains("Sanam Re")); assertTrue(t.contains("⏸ ruka")); assertTrue(t.contains("▶️")); assertTrue(t.contains("⏭"))
        saveWindow(a, "v125_home_mini_player.png")
        // nothing playing → no mini player
        MusicPlayer.debugReset(); idle()
        assertFalse(all(a.window.decorView).contains("⏸ ruka"))
        c.pause().stop().destroy()
    }

    @Test fun musicSettingsScreen() {
        val now = System.currentTimeMillis()
        val log = songs.flatMap { s -> listOf(Listen(s.key, s.title, s.artist, 240, s.durSec, true, false, 22, now - 3_600_000L), Listen(s.key, s.title, s.artist, 240, s.durSec, true, false, 9, now - 86_400_000L)) }
        MusicStore.update { st -> st.copy(history = songs, listens = log, favourites = songs.take(3)) }
        val c = Robolectric.buildActivity(MusicSettingsActivity::class.java).setup(); idle()
        val a = c.get(); val t = all(a.window.decorView)
        for (w in listOf("JARVIS Music", "JARVIS ke andar (online)", "Phone ke gaane pehle", "Doosra music app", "Tere liye Mix", "FAVOURITES (3)", "HAAL HI MEIN SUNA", "Screen band hone pe bhi gaana chale", "Tum Hi Ho"))
            assertTrue(w, t.contains(w))
        saveWindow(a, "v125_music_settings.png", bottom = false)
        c.pause().stop().destroy()
    }

    @Test fun musicSettingsEmpty() {
        val c = Robolectric.buildActivity(MusicSettingsActivity::class.java).setup(); idle()
        val t = all(c.get().window.decorView)
        assertTrue(t.contains("Playlist ban rahi hai")); assertTrue(t.contains("Abhi khaali"))
        c.pause().stop().destroy()
    }

    @Test fun toolsHasMusicRow() {
        // v1.55: Settings › JARVIS lists JARVIS Music (once); search finds it too
        val c = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(app, SettingsTree.JARVIS)).setup(); idle()
        val a = c.get(); val t = all(a.window.decorView)
        assertTrue(t.contains("JARVIS Music"))
        assertTrue(SettingsTree.search("music").any { it.second.target == "music" })
        saveWindow(a, "v125_settings_music_row.png")
        assertNotNull(HomeNav.intent(app, "music"))
        c.pause().stop().destroy()
    }
}
