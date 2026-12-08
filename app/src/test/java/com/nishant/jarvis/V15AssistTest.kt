package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings
import java.io.File
import java.io.FileOutputStream

/** v1.5: bottom-face assistant, wake word routing, app actions (WhatsApp / YouTube / Instagram), keep-awake. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V15AssistTest {
    @Before fun setUp() { Persona.set(Persona.JARVIS); Prefs.assistOrb = false; BottomFace.sessionShown(null); ShadowSettings.setCanDrawOverlays(true) }

    // ------------------------------------------------------------ wake word -> persona -> overlay
    private fun who(s: String) = WakeWord.detectOne(s)?.persona

    // v1.68: "Karen" is the only wake word — the old JARVIS / FRIDAY spellings no longer wake (KarenTest covers Karen's own spellings)
    @Test fun jarvisVariants() {
        for (s in listOf("Jarvis", "hey jarvis", "Jarvis ji", "jarwis", "jaarvis", "ok jarvis time kya hai", "जार्विस", "हे जार्विस", "जारविस", "hey service", "service"))
            assertNull(s, who(s))
        for (s in listOf("Karen", "hey karen", "Karen ji", "ok karen time kya hai", "कैरन", "हे कैरन")) assertEquals(s, Persona.EDITH, who(s))
    }

    @Test fun fridayVariants() {
        for (s in listOf("Friday", "hey friday", "fraiday", "fryday", "फ्राइडे", "फ्राइडेय", "हे फ्राइडे", "friday ji", "Friday shorts bana do", "oye friday"))
            assertNull(s, who(s))   // v1.68: Friday no longer wakes
    }

    @Test fun falsePositivesRejected() {
        for (s in listOf("is friday ko meeting hai na", "customer service se baat karo", "service center kahan hai", "travis scott ka gana",
                "next friday movie dekhne chalenge", "fridge band karo", "aaj mausam kaisa hai", "", "   "))
            assertNull(s, WakeWord.detectOne(s))
    }

    @Test fun restAndAllAlternatives() {
        val h = WakeWord.detectOne("Hey Jarvis ji WhatsApp kholo")!!
        assertEquals("whatsapp kholo", h.rest)
        // the 2nd alternative carries the name: still a hit
        val h2 = WakeWord.detect(listOf("are you free day", "hey friday"))!!
        assertEquals(Persona.FRIDAY, h2.persona)
        assertNull(WakeWord.detect(listOf("hello", "kya haal hai")))
        assertNull(WakeWord.detect(null))
    }

    @Test fun routeFaceOrOrbPerName() {
        assertEquals(OverlayRoute.Route(Persona.FRIDAY, OverlayRoute.Visual.FACE), OverlayRoute.route("hey friday", Persona.JARVIS, false))
        assertEquals(OverlayRoute.Route(Persona.JARVIS, OverlayRoute.Visual.FACE), OverlayRoute.route("जार्विस", Persona.FRIDAY, false))
        assertEquals(OverlayRoute.Route(Persona.FRIDAY, OverlayRoute.Visual.ORB), OverlayRoute.route("फ्राइडे", Persona.JARVIS, true))
        assertNull(OverlayRoute.route("kuch bhi", Persona.JARVIS, false))
        // palettes: JARVIS cyan, FRIDAY orange
        val j = OverlayRoute.palette(Persona.JARVIS)[0]; val f = OverlayRoute.palette(Persona.FRIDAY)[0]
        assertTrue(android.graphics.Color.blue(j) > 200 && android.graphics.Color.red(j) < 50)
        assertTrue(android.graphics.Color.red(f) > 200 && android.graphics.Color.blue(f) < 100)
    }

    @Test fun backoff() {
        assertEquals(150L, WakeWord.backoffMs(android.speech.SpeechRecognizer.ERROR_NO_MATCH, 5))
        assertTrue(WakeWord.backoffMs(android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 0) < WakeWord.backoffMs(android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 5))
        assertEquals(15000L, WakeWord.backoffMs(android.speech.SpeechRecognizer.ERROR_SERVER, 25))
    }

    // ------------------------------------------------------------ placement + dismissal
    @Test fun bottomPlacementMath() {
        for ((w, h, nav, d) in listOf(listOf(720, 1600, 48, 2), listOf(1080, 2400, 126, 3), listOf(1080, 2340, 0, 3), listOf(1440, 3088, 168, 4))) {
            val b = BottomPlacement.compute(w, h, nav, d.toFloat())
            val frac = b.width.toFloat() / w
            assertTrue("width $frac", frac in 0.35f..0.40f)
            assertEquals((w - b.width) / 2, b.x)
            assertTrue("above nav bar", b.bottom(h) <= h - nav - 1)
            assertTrue("in the lower half", b.top(h) > h / 2)
        }
        // landscape: sized from the short side, still above the nav bar
        val l = BottomPlacement.compute(2400, 1080, 0, 3f)
        assertTrue(l.height < 1080 / 2)
    }

    @Test fun dismissRules() {
        assertTrue(DismissRules.shouldAutoDismiss(JState.IDLE, 4000, false))
        assertTrue(DismissRules.shouldAutoDismiss(JState.WAKE, 5000, false))
        assertFalse(DismissRules.shouldAutoDismiss(JState.IDLE, 3000, false))
        assertFalse(DismissRules.shouldAutoDismiss(JState.SPEAKING, 9000, false))
        assertFalse(DismissRules.shouldAutoDismiss(JState.LISTENING, 9000, false))
        assertFalse(DismissRules.shouldAutoDismiss(JState.THINKING, 9000, false))
        assertFalse(DismissRules.shouldAutoDismiss(JState.IDLE, 9000, true))   // waiting for a follow-up answer
        for (s in listOf("bas", "band karo", "Jarvis bas", "bas karo yaar", "band kar do", "बस", "बंद करो", "ok bye", "chup"))
            assertTrue(s, DismissRules.isStop(s))
        for (s in listOf("band karo wifi", "bas stop pe utar dena", "light band karo", "whatsapp kholo"))
            assertFalse(s, DismissRules.isStop(s))
        assertEquals(DismissRules.Gesture.TAP, DismissRules.gesture(3f, 4f, 120, 3f))
        assertEquals(DismissRules.Gesture.SWIPE_DOWN, DismissRules.gesture(20f, 300f, 250, 3f))
        assertEquals(DismissRules.Gesture.NONE, DismissRules.gesture(300f, 60f, 250, 3f))
        assertEquals(DismissRules.Gesture.NONE, DismissRules.gesture(0f, -300f, 250, 3f))   // swipe up
    }

    @Test fun keepScreenOnLogic() {
        assertTrue(KeepAwake.shouldKeepOn(true, JState.SPEAKING, false, false, false))
        assertTrue(KeepAwake.shouldKeepOn(true, JState.THINKING, false, false, false))
        assertTrue(KeepAwake.shouldKeepOn(true, JState.IDLE, true, false, false))
        assertTrue(KeepAwake.shouldKeepOn(true, JState.WAKE, false, true, false))
        assertTrue(KeepAwake.shouldKeepOn(true, JState.IDLE, false, false, true))
        assertFalse(KeepAwake.shouldKeepOn(true, JState.WAKE, false, false, false))   // just waiting for "Jarvis"
        assertFalse(KeepAwake.shouldKeepOn(false, JState.SPEAKING, true, true, true)) // setting off
        val f = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        assertEquals(f, KeepAwake.flags(0, true) and f); assertEquals(0, KeepAwake.flags(f, false) and f)
    }

    @Test fun wakeStatusLines() {
        val good = WakeStatus.Inputs(true, true, true, true, false, true, true, true, true, false, 2000, "jarvis", "JARVIS (3 s ago)")
        assertTrue(WakeStatus.lines(good).all { it.ok })
        val bad = good.copy(micPerm = false, overlayPerm = false, batteryExempt = false, a11yOn = false, recognizerAvailable = false)
        val fixes = WakeStatus.lines(bad).map { it.fix }.toSet()
        assertTrue(fixes.containsAll(setOf(WakeStatus.Fix.MIC, WakeStatus.Fix.OVERLAY, WakeStatus.Fix.BATTERY, WakeStatus.Fix.A11Y, WakeStatus.Fix.RECOGNIZER)))
        assertEquals(WakeStatus.Fix.RETRY, WakeStatus.lines(good.copy(micBlocked = true))[1].fix)
        assertEquals(WakeStatus.Fix.START, WakeStatus.lines(good.copy(serviceRunning = false))[1].fix)
        assertEquals(WakeStatus.Fix.RETRY, WakeStatus.lines(good.copy(loopAliveMs = 90_000))[1].fix)
        assertTrue(WakeStatus.lines(good.copy(a11yOn = false)).any { it.text.contains("Screen control: OFF") })
    }

    // ------------------------------------------------------------ app actions
    private fun p(s: String) = CommandParser.parse(s)

    @Test fun whatsappPhrasingsRoute() {
        val exp = Cmd.WaMessage("rahul", "main 5 baje aaunga")
        for (s in listOf(
            "WhatsApp kholke Rahul ko msg bhej de ki main 5 baje aaunga",
            "WhatsApp kholo aur Rahul ko message bhejo ki main 5 baje aaunga",
            "WhatsApp khol ke Rahul ko message bhej do ki main 5 baje aaunga",
            "Rahul ko WhatsApp karo ki main 5 baje aaunga",
            "WhatsApp pe Rahul ko bolo ki main 5 baje aaunga",
            "Rahul ko WhatsApp pe message bhejo ki main 5 baje aaunga",
            "Jarvis WhatsApp kholke Rahul ko msg bhej de ki main 5 baje aaunga"
        )) assertEquals(s, exp, p(s))
        assertEquals(Cmd.WaMessage("rahul", null), p("open WhatsApp and send a message to Rahul"))
        // hi-IN recognizer output (Devanagari)
        val d = p("व्हाट्सएप खोलकर राहुल को मैसेज भेज दे कि मैं 5 बजे आऊंगा") as Cmd.WaMessage
        assertEquals("main 5 baje aaunga", d.message); assertTrue(WaSend.confident(d.name, "Rahul"))
        val d2 = p("राहुल को व्हाट्सएप पर मैसेज भेजो कि मैं 5 बजे आऊंगा") as Cmd.WaMessage
        assertEquals("main 5 baje aaunga", d2.message)
        // nothing else broke
        assertEquals(Cmd.OpenApp("whatsapp"), p("WhatsApp kholo"))
    }

    @Test fun whatsappHelpers() {
        assertEquals("https://api.whatsapp.com/send?phone=919876543210&text=main%205%20baje%20aaunga", WaSend.chatUrl("098765 43210", "main 5 baje aaunga"))
        assertEquals("447700900123", WaSend.e164Digits("+44 7700 900123"))
        for (y in listOf("haan", "haan bhejo", "yes", "ok", "हाँ", "theek hai")) assertTrue(y, WaSend.isYes(y))
        for (n in listOf("nahi", "no", "ruko", "mat bhejo")) assertFalse(n, WaSend.isYes(n))
        assertTrue(WaSend.confident("rahul", "Rahul Sharma"))
        assertTrue(WaSend.confident("mummy", "Mummy"))
        assertFalse(WaSend.confident("rohit", "Rahul Sharma"))
    }

    @Test fun mediaAndAppPhrasings() {
        assertEquals(Cmd.YouTube("arijit singh ka song"), p("YouTube pe Arijit Singh ka song chalao"))
        assertEquals(Cmd.YouTube("kesariya"), p("YT pe kesariya chalao"))
        assertTrue(p("यूट्यूब पे केसरिया गाना चलाओ") is Cmd.YouTube)
        assertEquals(MediaPlay("spotify", "kesariya"), p("Spotify pe kesariya bajao"))
        assertEquals(MediaPlay("ytmusic", "kesariya"), p("YouTube Music pe kesariya bajao"))
        assertEquals(AppSection("instagram", "reels"), p("Instagram pe reels kholo"))
        assertEquals(AppSection("instagram", "reels"), p("insta reels kholo"))
        assertEquals(Cmd.OpenApp("instagram"), p("Instagram kholo"))
    }

    @Test fun youtubeFirstResult() {
        val html = """..."adPlacementRenderer":{"x":1},"reelShelfRenderer":{"items":[{"reelItemRenderer":{"videoId":"SHORTS00001"}}]},""" +
            """"videoRenderer":{"videoId":"BddP6PYo2gs","thumbnail":{}},"videoRenderer":{"videoId":"6mr4cYJ7yew"}"""
        assertEquals("BddP6PYo2gs", AppCmd.firstVideoId(html))
        assertNull(AppCmd.firstVideoId("<html>nothing</html>"))
        assertEquals("https://www.youtube.com/watch?v=BddP6PYo2gs", AppCmd.watchUrl("BddP6PYo2gs"))
        assertTrue(AppCmd.searchUrl("kesariya song").contains("search_query=kesariya+song"))
        assertEquals("spotify:search:kesariya%20song", AppCmd.spotifySearchUri("kesariya song"))
        assertTrue(JarvisAccessibilityService.looksLikeVideoResult("Kesariya - Brahmastra - 4 minutes, 28 seconds - Go to channel"))
        assertFalse(JarvisAccessibilityService.looksLikeVideoResult("Shorts Kesariya 0:59"))
        assertFalse(JarvisAccessibilityService.looksLikeVideoResult("Sponsored Ad - 0:30"))
        assertFalse(JarvisAccessibilityService.looksLikeVideoResult("Search YouTube"))
    }

    // ------------------------------------------------------------ Robolectric: overlay + rendering
    @Test fun wakeShowsThatPersonasFaceAtTheBottomAndDismisses() {
        ShadowSettings.setCanDrawOverlays(true)
        val hit = WakeWord.detectOne("hey friday")!!
        BottomFace.onWake(hit, listen = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Persona.EDITH, Prefs.persona)   // v2.1: "hey friday" is ISHA
        assertTrue(BottomFace.showing)
        assertTrue(Assistant.overlayActive)
        assertTrue("shown in ${BottomFace.lastShowMs} ms", BottomFace.lastShowMs < 1000)
        BottomFace.dismiss(byUser = true)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(BottomFace.showing)
        // "Jarvis" -> JARVIS's face
        BottomFace.onWake(WakeWord.detectOne("जार्विस")!!, listen = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(Persona.isFriday)
        BottomFace.dismiss(); shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun noOverlayPermissionIsReportedNotSilent() {
        ShadowSettings.setCanDrawOverlays(false)
        val before = WakeWord.overlayFailures
        assertFalse(BottomFace.show(RuntimeEnvironment.getApplication(), listen = false))
        assertEquals(before + 1, WakeWord.overlayFailures)
        ShadowSettings.setCanDrawOverlays(true)
    }

    @Test fun sideKeyOverlayIsOnlyTheFace() {
        // v1.45.1: the side-key character host is now the CLASSIC look he picks himself (default = Iron Man HUD, see V1451OverlayTest)
        Prefs.init(org.robolectric.RuntimeEnvironment.getApplication()); Prefs.pickOverlayStyle("classic")
        DeskBuddyAndroid.setPowerButton(org.robolectric.RuntimeEnvironment.getApplication(), false)   // v1.66: old assist host pinned (power button → Desk Buddy is V166DeskBuddyTest)
        val ctl = Robolectric.buildActivity(AssistActivity::class.java).setup().resume()
        shadowOf(Looper.getMainLooper()).idle()
        val o = AssistOverlay.current!!
        // no buttons / text panels: the root holds exactly the face view
        assertEquals(1, o.root.childCount)
        assertTrue(o.root.getChildAt(0) is BottomFaceView)
        val faceKids = (0 until o.face.childCount).map { o.face.getChildAt(it) }
        assertTrue(faceKids.none { it is android.widget.Button })
        assertEquals(View.GONE, o.face.caption.visibility)       // caption off by default
        val lp = o.face.layoutParams as android.widget.FrameLayout.LayoutParams
        assertEquals(android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL, lp.gravity)
        // a wake while the side-key face is up re-listens there (never two faces)
        assertTrue(BottomFace.show(RuntimeEnvironment.getApplication(), listen = false)); assertFalse(BottomFace.showing)
        ctl.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(AssistOverlay.current)
        Prefs.pickOverlayStyle("hud")
    }

    @Test fun renderBottomFaces() {
        val ctx = RuntimeEnvironment.getApplication()
        val dir = File(System.getProperty("v15.out") ?: "build/v15shots").apply { mkdirs() }
        for (who in listOf(Persona.JARVIS, Persona.FRIDAY)) for (st in listOf(JState.LISTENING, JState.SPEAKING)) {
            val v = NativeFaceView(ctx).apply { persona = who; jstate = st; fixedTimeMs = 1234L; mouthLevel = if (st == JState.SPEAKING) 0.7f else -1f }
            val w = 420; val h = (w * BottomPlacement.HEIGHT_RATIO).toInt()
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bmp))
            // something visible was drawn, centred, transparent corners
            assertTrue(android.graphics.Color.alpha(bmp.getPixel(w / 2, (h * 0.47f).toInt())) > 0)
            assertEquals(0, android.graphics.Color.alpha(bmp.getPixel(1, 1)))
            FileOutputStream(File(dir, "face_${who}_${st.name.lowercase()}.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun manifestAndSettings() {
        val m = File("src/main/AndroidManifest.xml").readText()
        for (s in listOf("SYSTEM_ALERT_WINDOW", "FOREGROUND_SERVICE_MICROPHONE", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "RECEIVE_BOOT_COMPLETED",
                "com.instagram.android", "com.spotify.music", "com.google.android.apps.youtube.music", "com.whatsapp", "android:stopWithTask=\"false\""))
            assertTrue(s, m.contains(s))
        // v1.55: wake status → Settings › More › Jagana; API keys → More; screen-on → More › Orb aur overlay
        val all = StringBuilder()
        fun walk(v: View) { if (v is android.widget.TextView) all.append(v.text).append('\n'); if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        var a: android.app.Activity? = null
        for (p in listOf(SettingsTree.WAKE, SettingsTree.MORE, SettingsTree.OVERLAY)) {
            a = Robolectric.buildActivity(SettingsActivity::class.java, SettingsActivity.page(RuntimeEnvironment.getApplication(), p)).setup().resume().get()
            shadowOf(Looper.getMainLooper()).idle(); walk(a!!.window.decorView) }
        val t = all.toString()
        // v1.11 regrouped Settings (plan §2f): wake status + B-roll key moved into groups / Advanced
        assertTrue(t.contains("Sunne ki status", ignoreCase = true)); assertTrue(t.contains("API keys", ignoreCase = true));   /* v1.53: every key → AI Brain */ assertTrue(t.contains("Screen control") || t.contains("Mic permission") || t.contains("Permissions"))
        assertTrue(t.contains("Screen on rakho"))
        a!!.finish()
    }
}
