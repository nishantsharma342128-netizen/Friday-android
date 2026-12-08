package com.nishant.jarvis

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.WindowManager
import org.junit.After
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
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.Calendar
import java.util.TimeZone

/**
 * v1.66 ISHA Desk Buddy (his Nov 3 asks: the desk-buddy reel, "1 dekhte hai", "bs mere personal phone par", "bs ISHA ko banana aur kisi ko nahi").
 * Mode start/stop, voice routes, sleep timer, gestures, low battery, camera OFF by default, ISHA-only wake, the eyes rendered by the app's own painter.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V166DeskBuddyTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() { val s = shadowOf(Looper.getMainLooper()); s.idleFor(Duration.ofMillis(300)); s.idle() }

    @Before fun setUp() {
        Prefs.onboarded = true
        Assistant.init(app)
        app.getSharedPreferences("jarvis_deskbuddy", 0).edit().clear().commit()
        DeskBuddyAndroid.prevPersona = null; DeskBuddyAndroid.launchOverride = null
        Persona.set(Persona.JARVIS)
        DeskBuddyGate.open = false; DeskBuddyActivity.current = null; DeskBuddyRunner.run = null
        // the full suite shares this JVM: clear what other tests may leave on the router
        Assistant.editorTarget = null; Assistant.edithTarget = null; Assistant.sceneTarget = null; Assistant.partsTarget = null; Assistant.pendingFollowUp = null
        PowerPack.chainRunning = false
        try { V146J2Translator.state = J2Trans.State() } catch (_: Throwable) {}
        try { if (LangRuntime.mode != Langs.HINGLISH) LangRuntime.mode = Langs.HINGLISH } catch (_: Throwable) {}
        RouteProbe.take()
    }
    @After fun tearDown() { DeskBuddyActivity.current = null; DeskBuddyRunner.run = null; DeskBuddyGate.open = false; DeskBuddyAndroid.launchOverride = null; try { DeskBuddyAndroid.setChargeAuto(app, false) } catch (_: Throwable) {} }

    @Test fun version166() {
        assertTrue(AppVersion.CODE >= 82)   // v1.67 bumped to 83 (V167IshaBossTest pins it)
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
        assertTrue(g.contains("play-services-mlkit-face-detection"))   // Play-services face model (free, not bundled)
    }

    // ------------------------------------------------------------------ voice
    @Test fun voiceParse() {
        val on = listOf("desk buddy chalu karo", "Desk buddy on", "desk buddy", "buddy mode", "buddy mode on karo", "desk buddy mode", "desk buddy kholo",
            "edith desk buddy", "edith buddy mode", "Hey edith, desk buddy start karo.", "desk buddy ban jao", "deskbuddy chalu kar do",
            "डेस्क बडी चालू करो", "डेस्क बडी मोड ऑन करो", "बडी मोड", "ईशा डेस्क बडी", "desk badi chalu karo")
        for (p in on) assertEquals(p, DeskBuddyVoice.Intent.ON, DeskBuddyVoice.parse(p))
        val off = listOf("desk buddy band karo", "desk buddy off", "buddy mode band karo", "desk buddy mode off kar do", "desk buddy exit", "डेस्क बडी बंद करो", "edith desk buddy band kar do")
        for (p in off) assertEquals(p, DeskBuddyVoice.Intent.OFF, DeskBuddyVoice.parse(p))
        for (p in listOf("calculator chalu karo", "buddy kaisa hai", "desk lamp on karo", "mera buddy kahan hai", "desk buddy app banao jo react mein ho", "coding mode on", ""))
            assertNull(p, DeskBuddyVoice.parse(p))
    }

    private fun route(text: String): List<String> {
        val started = ArrayList<String>()
        DeskBuddyAndroid.launchOverride = { i -> started.add(i.component?.className?.substringAfterLast('.') ?: "?"); true }
        Assistant.handleText(text, fromVoice = true)
        repeat(4) { idle() }
        return RouteProbe.take() + started.map { "act:$it" } + listOf("stage:" + Assistant.routeStage)
    }

    @Test fun voiceRoutesOpenAsIsha() {
        val sig = route("desk buddy chalu karo")
        assertTrue(sig.toString(), "tool:desk_buddy" in sig && "act:DeskBuddyActivity" in sig && "stage:desk buddy" in sig)
        assertEquals(Persona.EDITH, Prefs.persona)                       // ISHA's feature (JARVIS is ISHA now)
        assertNull(DeskBuddyAndroid.prevPersona)
        // "ISHA buddy mode" (ISHA becomes "edith" in the router) and Devanagari
        Persona.set(Persona.FRIDAY)
        assertTrue(route("ISHA buddy mode").contains("tool:desk_buddy"))
        assertTrue(route("डेस्क बडी चालू करो").contains("tool:desk_buddy"))
        // off: nothing open → says so, and the earlier persona comes back
        val off = route("desk buddy band karo")
        assertTrue(off.toString(), "tool:desk_buddy_off" in off)
        assertEquals(Persona.EDITH, Prefs.persona)   // v2.1: one assistant, FRIDAY is ISHA
        // never "open an app called desk buddy"
        assertFalse(route("desk buddy chalu karo").any { it.startsWith("cmd:OpenApp") || it == "tool:open_app" })
        assertTrue(VoiceRoute.otherLayers("desk buddy chalu karo"))
    }

    @Test fun homeNavAndCard() {
        assertEquals(DeskBuddyActivity::class.java.name, HomeNav.intent(app, "desk_buddy")!!.component!!.className)
        val src = File("src/main/java/com/nishant/jarvis/MainActivity.kt").readText()
        assertTrue(src.contains("👀  ISHA Desk Buddy") && src.contains("DeskBuddyAndroid.open(ctx, speak = false)"))
    }

    // ------------------------------------------------------------------ screen: start / stop, keep-on only while open, camera OFF by default
    @Test fun screenStartStopAndCameraOffByDefault() {
        Persona.set(Persona.JARVIS)
        val c = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup()
        val a = c.get()
        assertEquals(Persona.EDITH, Prefs.persona)
        assertTrue(DeskBuddyGate.open); assertEquals(a, DeskBuddyActivity.current)
        assertTrue((a.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)
        assertFalse(DeskBuddyAndroid.settings(a).camera); assertFalse(DeskBuddyAndroid.settings(a).chargeAutoStart)
        assertFalse(a.cameraActive()); assertNull(shadowOf(a).lastRequestedPermission)   // no permission prompt unless he turns face follow on
        c.pause()
        assertFalse(DeskBuddyGate.open)
        assertTrue((a.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) == 0)
        c.stop().destroy()
        assertNull(DeskBuddyActivity.current)
        assertEquals(Persona.EDITH, Prefs.persona)   // v2.1: ISHA is the only persona, so exit keeps ISHA
    }

    @Test fun cameraPermissionOnlyWhenTurnedOn() {
        val a = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup().get()
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        a.setCameraWanted(true)
        assertNotNull(shadowOf(a).lastRequestedPermission)
        assertEquals(Manifest.permission.CAMERA, shadowOf(a).lastRequestedPermission.requestedPermissions[0])
        // denied → switched back off with a loud reason
        a.onRequestPermissionsResult(DeskBuddyActivity.REQ_CAM, arrayOf(Manifest.permission.CAMERA), intArrayOf(-1))
        assertFalse(DeskBuddyAndroid.settings(a).camera); assertFalse(a.cameraActive())
    }

    @Test fun gesturesOnScreen() {
        val c = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup(); val a = c.get()
        assertEquals(DeskBuddy.Mood.NEUTRAL, a.brain.base)
        a.act(DeskBuddy.Gesture.DOUBLE_TAP); assertEquals(DeskBuddy.Mood.HAPPY, a.brain.base)
        a.act(DeskBuddy.Gesture.DOUBLE_TAP); assertEquals(DeskBuddy.Mood.WINK, a.brain.base)
        a.act(DeskBuddy.Gesture.SWIPE_UP); assertTrue(a.isFinishing)
        val b = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup().get()
        @Suppress("DEPRECATION") b.onBackPressed(); assertTrue(b.isFinishing)
    }

    @Test fun gestureMath() {
        assertEquals(DeskBuddy.Gesture.SWIPE_UP, DeskBuddy.fling(10f, -500f, -2000f, 1080))
        assertEquals(DeskBuddy.Gesture.NONE, DeskBuddy.fling(10f, 500f, 2000f, 1080))     // down
        assertEquals(DeskBuddy.Gesture.NONE, DeskBuddy.fling(600f, -300f, -2000f, 1080))  // sideways
        assertEquals(DeskBuddy.Gesture.NONE, DeskBuddy.fling(0f, -60f, -2000f, 1080))     // too short
        assertEquals(DeskBuddy.Action.TALK, DeskBuddy.action(DeskBuddy.Gesture.TAP))
        assertEquals(DeskBuddy.Action.CYCLE_MOOD, DeskBuddy.action(DeskBuddy.Gesture.DOUBLE_TAP))
        assertEquals(DeskBuddy.Action.EXIT, DeskBuddy.action(DeskBuddy.Gesture.SWIPE_UP))
        var m = DeskBuddy.Mood.NEUTRAL; val seen = HashSet<DeskBuddy.Mood>()
        repeat(DeskBuddy.CYCLE.size) { m = DeskBuddy.nextMood(m); seen.add(m) }
        assertEquals(DeskBuddy.CYCLE.toSet(), seen)
    }

    // ------------------------------------------------------------------ sleep timer
    @Test fun sleepAfterTwoMinutes() {
        val t0 = 1_000_000L
        val b = DeskBuddy.Brain(t0)
        assertEquals(DeskBuddy.Mood.NEUTRAL, b.tick(t0 + 119_000, JState.IDLE)); assertFalse(b.asleep)
        assertEquals(1f, b.dim(t0 + 30_000)); assertEquals(0.45f, b.dim(t0 + 61_000)); assertEquals(0.12f, b.windowBrightness(t0 + 61_000))
        assertEquals(DeskBuddy.Mood.SLEEPING, b.tick(t0 + 120_000, JState.IDLE)); assertTrue(b.asleep)
        assertEquals(DeskBuddy.Mood.SLEEPING, b.tick(t0 + 125_000, JState.WAKE))   // the passive wake loop is not activity
        assertTrue(b.poke(t0 + 130_000, DeskBuddy.Poke.FACE)); assertFalse(b.asleep)
        assertEquals(DeskBuddy.Mood.SURPRISED, b.tick(t0 + 130_100, JState.IDLE))
        assertEquals(DeskBuddy.Mood.NEUTRAL, b.tick(t0 + 131_000, JState.IDLE))
        // a voice turn keeps it awake
        assertEquals(DeskBuddy.Mood.TALKING, b.tick(t0 + 400_000, JState.SPEAKING)); assertFalse(b.asleep)
        assertEquals(DeskBuddy.Mood.THINKING, b.tick(t0 + 401_000, JState.THINKING))
        assertEquals(DeskBuddy.Mood.LISTENING, b.tick(t0 + 402_000, JState.LISTENING))
        // asleep: 15 fps, 1 face check a second
        val p = DeskBuddy.power(DeskBuddy.Settings(), 80, false, false)
        assertEquals(1000L / 15, DeskBuddy.frameMs(p, true)); assertEquals(1000L / 60, DeskBuddy.frameMs(p, false))
        assertEquals(1000L, DeskBuddy.faceEveryMs(true)); assertEquals(200L, DeskBuddy.faceEveryMs(false))
    }

    // ------------------------------------------------------------------ low battery
    @Test fun lowBatteryPath() {
        val s = DeskBuddy.Settings(camera = true)
        val low = DeskBuddy.power(s, 15, false, true)
        assertTrue(low.low); assertFalse(low.camera); assertEquals(30, low.fps); assertTrue(low.warning!!.contains("15%"))
        val chg = DeskBuddy.power(s, 15, true, true)
        assertFalse(chg.low); assertTrue(chg.camera); assertEquals(60, chg.fps); assertNull(chg.warning)
        assertFalse(DeskBuddy.power(DeskBuddy.Settings(), 90, false, true).camera)                 // camera OFF by default
        assertTrue(DeskBuddy.power(s, 90, false, false).warning!!.contains("permission"))           // fail loud, never silent
        val a = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup().get()
        a.setBattery(12, false)
        assertTrue(a.power.low); assertEquals(30, a.power.fps); assertFalse(a.cameraActive()); assertEquals(1000L / 30, a.view.frameMs)
        a.setBattery(12, true); assertFalse(a.power.low); assertEquals(60, a.power.fps)
    }

    @Test fun chargeAutoStartOffByDefault() {
        assertFalse(DeskBuddyAndroid.settings(app).chargeAutoStart)
        DeskBuddyAndroid.syncCharge(app); assertFalse(DeskBuddyAndroid.watchingCharge())
        DeskBuddyAndroid.setChargeAuto(app, true); assertTrue(DeskBuddyAndroid.watchingCharge())
        DeskBuddyAndroid.setChargeAuto(app, false); assertFalse(DeskBuddyAndroid.watchingCharge())
        // toggle off → a charge event does nothing
        val started = ArrayList<String>(); DeskBuddyAndroid.launchOverride = { started.add("x"); true }
        DeskBuddyAndroid.onCharging(app); assertTrue(started.isEmpty())
    }

    // ------------------------------------------------------------------ ISHA only
    @Test fun onlyIshaWakesTheBuddy() {
        assertEquals(Persona.EDITH, DeskBuddy.PERSONA)
        DeskBuddyGate.open = true
        assertTrue(DeskBuddyGate.blocks(Persona.JARVIS)); assertTrue(DeskBuddyGate.blocks(Persona.FRIDAY)); assertFalse(DeskBuddyGate.blocks(Persona.EDITH))
        DeskBuddyGate.open = false
        assertFalse(DeskBuddyGate.blocks(Persona.JARVIS))   // buddy closed → the normal wake words work as before
        assertTrue(DeskBuddy.rejectLine(Persona.JARVIS).contains("sirf “ISHA”"))
        // the wake detector already maps every ISHA spelling to the ISHA persona
        for (w in listOf("isha kya haal hai", "ईशा सुनो", "edith time batao")) assertEquals(w, Persona.EDITH, WakeWord.detect(listOf(w))?.persona)
        assertEquals(Persona.JARVIS, WakeWord.detect(listOf("hey jarvis time batao"))?.persona)   // the name parser; v1.67 gates wakes in WakeStrict (ISHA main)
        // the wake path in Assistant asks the gate before anything wakes
        val src = File("src/main/java/com/nishant/jarvis/Assistant.kt").readText()
        assertTrue(src.contains("DeskBuddyGate.blocks(hit.persona)"))
        // eyes are ISHA purple
        assertEquals(Color.rgb(168, 85, 247), DeskBuddyPainter.MAIN)
    }

    // ------------------------------------------------------------------ eyes, face follow, mouth, info
    @Test fun eyesBlinkLookAndFollow() {
        val e = DeskBuddy.Eyes(3L)
        var minOpen = 1f; var t = 0L
        while (t < 8000) { minOpen = minOf(minOpen, e.frame(t, 16, DeskBuddy.Mood.NEUTRAL, null, 0f, 1f).open); t += 16 }
        assertTrue("blinked", minOpen < 0.3f)
        repeat(90) { t += 16; e.frame(t, 16, DeskBuddy.Mood.THINKING, null, 0f, 1f) }
        assertTrue("thinking looks up: ${e.y}", e.y < -0.6f)
        repeat(90) { t += 16; e.frame(t, 16, DeskBuddy.Mood.NEUTRAL, 0.8f to 0.1f, 0f, 1f) }
        assertTrue("follows face x=${e.x}", e.x > 0.7f)
        assertEquals(0f, e.openness(t, DeskBuddy.Mood.SLEEPING))
        // face on the image's left (his right) → eyes go to his right (+x); higher face → look up
        assertTrue(DeskBuddy.faceToLook(100f, 240f, 640, 480).first > 0.5f)
        assertTrue(DeskBuddy.faceToLook(540f, 240f, 640, 480).first < -0.5f)
        assertTrue(DeskBuddy.faceToLook(320f, 40f, 640, 480).second < -0.5f)
        assertEquals(0f to 0f, DeskBuddy.faceToLook(1f, 1f, 0, 0))
    }

    @Test fun mouthFollowsVoice() {
        val loud = ByteArray(2000) { i -> if (i % 2 == 1) (if ((i / 2) % 2 == 0) 0x30 else 0xD0.toByte().toInt()).toByte() else 0 }
        assertTrue(DeskBuddy.pcmLevel(loud) > 0.9f); assertEquals(0f, DeskBuddy.pcmLevel(ByteArray(400)))
        assertEquals(0f, DeskBuddy.mouth(JState.LISTENING, 1f, 10, 0))
        assertTrue(DeskBuddy.mouth(JState.SPEAKING, 0.8f, 50, 0) > 0.8f)
        assertTrue(DeskBuddy.mouth(JState.SPEAKING, 0f, 50, 0) < 0.2f)
        assertTrue(DeskBuddy.mouth(JState.SPEAKING, 0f, -1, 1234) > 0.05f)   // Edge-voice fallback: soft talking wobble
        BuddyLevel.feed(loud, 1000L); assertTrue(BuddyLevel.level > 0.9f); assertEquals(100L, BuddyLevel.age(1100L))
        assertTrue(File("src/main/java/com/nishant/jarvis/GeminiVoice.kt").readText().contains("BuddyLevel.feed(pcm)"))
    }

    @Test fun infoStrip() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        cal.set(2026, 10, 3, 13, 45, 0); val now = cal.timeInMillis
        assertEquals("1:45 PM", DeskBuddy.clock(now, cal.clone() as Calendar))
        assertEquals("28° ☀️", DeskBuddy.weatherShort(27.6, 0)); assertEquals("24° 🌧️", DeskBuddy.weatherShort(24.0, 63))
        val c2 = cal.clone() as Calendar
        assertEquals("📌 2:15 PM dawai", DeskBuddy.nextLine(listOf(now + 30 * 60_000L to "dawai", now - 1000L to "old"), now + 3 * 3_600_000L, now, c2))
        assertEquals("⏰ 4:45 PM", DeskBuddy.nextLine(emptyList(), now + 3 * 3_600_000L, now, cal.clone() as Calendar))
        assertNull(DeskBuddy.nextLine(emptyList(), null, now))
        assertEquals("1:45 PM  ·  28° ☀️", DeskBuddy.infoLine("1:45 PM", "28° ☀️", null))
    }

    // ------------------------------------------------------------------ the eyes, drawn by the app's own painter (PNG screenshots)
    private val out = File("/tmp/v166_shots").apply { mkdirs() }
    private fun shot(name: String, f: DeskBuddy.Frame, hud: DeskBuddyPainter.Hud): Bitmap {
        val b = Bitmap.createBitmap(1200, 540, Bitmap.Config.ARGB_8888)
        DeskBuddyPainter.draw(Canvas(b), b.width, b.height, f, hud)
        FileOutputStream(File(out, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }
    private fun purple(c: Int) = Color.blue(c) > 150 && Color.red(c) > 90 && Color.green(c) < Color.blue(c)

    @Test fun rendersAwakeTalkingSleeping() {
        val hud = DeskBuddyPainter.Hud("1:45 PM  ·  28°  ·  ⏰ 6:00 AM", camera = true)
        val awake = shot("awake.png", DeskBuddy.Frame(0.25f, -0.1f, 1f, DeskBuddy.Mood.NEUTRAL, 0f, 0L, 1f), hud)
        // left eye centre ≈ (600 − 204 + 0.25·102, 238 − 0.1·49)
        assertTrue(purple(awake.getPixel(600 - 204 + 25, 233))); assertTrue(purple(awake.getPixel(600 + 204 + 25, 233)))
        awake.getPixel(600, 60).let { assertTrue(Color.red(it) < 40 && Color.green(it) < 40 && Color.blue(it) < 40) }
        val talk = shot("talking.png", DeskBuddy.Frame(0f, -0.05f, 1f, DeskBuddy.Mood.TALKING, 0.8f, 0L, 1f), hud)
        assertTrue("mouth open", (440..520).any { purple(talk.getPixel(600, it)) }); assertFalse("no mouth when idle", (440..520).any { purple(awake.getPixel(600, it)) })
        shot("happy.png", DeskBuddy.Frame(0f, 0f, 1f, DeskBuddy.Mood.HAPPY, 0f, 0L, 1f), hud)
        shot("angry.png", DeskBuddy.Frame(0f, 0f, 1f, DeskBuddy.Mood.ANGRY, 0f, 0L, 1f), hud)
        shot("thinking.png", DeskBuddy.Frame(0.2f, -0.85f, 1f, DeskBuddy.Mood.THINKING, 0f, 0L, 1f), hud)
        shot("surprised.png", DeskBuddy.Frame(0f, 0f, 1f, DeskBuddy.Mood.SURPRISED, 0f, 0L, 1f), hud)
        val sleep = shot("sleeping.png", DeskBuddy.Frame(0f, 0.25f, 0f, DeskBuddy.Mood.SLEEPING, 0f, 300L, 0.25f), DeskBuddyPainter.Hud("1:45 PM  ·  28°"))
        // asleep: the eye area is mostly dark (shut + dim)
        var lit = 0; for (x in 300..500 step 4) for (y in 150..330 step 4) if (Color.blue(sleep.getPixel(x, y)) > 120) lit++
        assertTrue("asleep is dark ($lit)", lit < 40)
        shot("lowbattery.png", DeskBuddy.Frame(0f, 0f, 1f, DeskBuddy.Mood.SLEEPY, 0f, 0L, 1f), DeskBuddyPainter.Hud("1:45 PM", warning = "🔋 15% — low power: camera band, 30fps"))
        assertTrue(File(out, "awake.png").length() > 2000)
    }

    // ------------------------------------------------------------------ steers: ISHA's Desk Buddy personality + voice (Nov 3 1:45 / 1:59 PM)
    @Test fun personalityPromptOnlyWhileOpen() {
        Persona.set(Persona.EDITH)
        DeskBuddyGate.open = false
        assertFalse(Persona.promptLine().contains("DESK BUDDY MODE"))
        DeskBuddyGate.open = true
        val p = Persona.promptLine()
        assertTrue(p.contains("DESK BUDDY MODE") && p.contains("'sir'") && p.contains("kabhi sexual ya romantic nahi"))
        Persona.set(Persona.JARVIS); assertTrue(Persona.promptLine().contains("DESK BUDDY MODE"))   // v2.1: JARVIS resolves to ISHA, same add-on
        DeskBuddyGate.open = false
    }

    @Test fun deskBuddyVoiceDefaultsSoftAndUsesPicker() {
        Prefs.setGeminiVoice(GeminiVoiceCore.DESK, GeminiVoiceCore.DESK_DEFAULT_VOICE)
        assertEquals("Achernar", GeminiVoiceCore.DEFAULTS[GeminiVoiceCore.DESK]); assertEquals("soft", GeminiVoiceCore.known("Achernar")!!.vibe)
        assertTrue(GeminiVoiceCore.known("Achernar")!!.female)
        DeskBuddyGate.open = false
        assertEquals(GeminiVoiceCore.choice(Persona.EDITH), GeminiVoiceCore.voiceFor(Persona.EDITH)!!.voice)   // normal ISHA unchanged
        DeskBuddyGate.open = true
        val v = GeminiVoiceCore.voiceFor(Persona.EDITH)!!
        assertEquals("Achernar", v.voice); assertTrue(v.style.contains("soft, slightly breathy") && v.style.contains("never seductive"))
        assertTrue(GeminiVoiceCore.systemInstruction(v).contains("Speak the user's text exactly"))
        assertEquals("Charon", GeminiVoiceCore.voiceFor(Persona.JARVIS)!!.voice)   // JARVIS keeps his own voice
        Prefs.setGeminiVoice(GeminiVoiceCore.DESK, "Vindemiatrix"); assertEquals("Vindemiatrix", GeminiVoiceCore.voiceFor(Persona.EDITH)!!.voice)   // he can switch
        Prefs.setGeminiVoice(GeminiVoiceCore.DESK, GeminiVoiceCore.DESK_DEFAULT_VOICE)
        assertEquals("ISHA Desk Buddy", GeminiVoiceCore.label(GeminiVoiceCore.DESK)); assertTrue(GeminiVoiceCore.sampleLine(GeminiVoiceCore.DESK).startsWith("Sir,"))
        DeskBuddyGate.open = false
        // the picker in the Desk Buddy settings is the same v1.63 one
        val a = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup().get()
        val picker = V163VoicePicker.build(a, GeminiVoiceCore.DESK)
        assertEquals("gemini_picker:deskbuddy", picker.tag)
        assertTrue(File("src/main/java/com/nishant/jarvis/DeskBuddyActivity.kt").readText().contains("V163VoicePicker.build(this, GeminiVoiceCore.DESK)"))
    }

    @Test fun greetingsAndReplyMood() {
        val g = DeskBuddyPersona.GREETINGS
        assertTrue(g.size >= 20); assertEquals(g.size, g.toSet().size)
        assertTrue(g.contains("Aa gaye? Main toh soch rahi thi bhool gaye mujhe 😏") && g.contains("Sir, phir se late? Main wait kar rahi thi 🙄"))
        assertTrue(DeskBuddyPersona.CAME_BACK.contains("Camera band kar doge to bhi main dil se dekh lungi 😌"))
        assertTrue(DeskBuddyPersona.LOOK_AWAY.any { it.startsWith("Sir, phone pe reels hi dekhoge?") })
        val bad = Regex("(?i)(sexy|kiss|darling|jaanu|baby|love you|bed)")
        for (l in g + DeskBuddyPersona.LOOK_AWAY + DeskBuddyPersona.CAME_BACK) assertFalse(l, bad.containsMatchIn(l))
        val rnd = java.util.Random(1); var last: String? = null
        repeat(50) { val x = DeskBuddyPersona.greeting(rnd, last); assertTrue(x != last); last = x }
        assertTrue(DeskBuddyPersona.mayGreet(10_000L, 0L)); assertFalse(DeskBuddyPersona.mayGreet(50_000L, 10_000L)); assertTrue(DeskBuddyPersona.mayGreet(70_000L, 10_000L))
        assertEquals(DeskBuddy.Mood.WINK, DeskBuddyPersona.replyMood("Haha, phir se bug? Drama mat karo boss 😏"))
        assertEquals(DeskBuddy.Mood.SMIRK, DeskBuddyPersona.replyMood("Haha, phir se bug?", alt = true))
        assertEquals(DeskBuddy.Mood.HAPPY, DeskBuddyPersona.replyMood("Wah Nishant, reel mast bani! 🎉"))
        assertEquals(DeskBuddy.Mood.HAPPY, DeskBuddyPersona.replyMood("Thak gaye ho, thoda aaram karo."))
        assertEquals(DeskBuddy.Mood.SURPRISED, DeskBuddyPersona.replyMood("Sach mein? 10k views?"))
        assertNull(DeskBuddyPersona.replyMood("Kal subah 9 baje meeting hai."))
        // the reply's mood shows on the eyes while she speaks; listening wins over it
        val b = DeskBuddy.Brain(0L); b.react(DeskBuddy.Mood.WINK, 1000L, 3000L)
        assertEquals(DeskBuddy.Mood.WINK, b.tick(2000L, JState.SPEAKING)); assertEquals(DeskBuddy.Mood.LISTENING, b.tick(2500L, JState.LISTENING))
        assertEquals(DeskBuddy.Mood.TALKING, b.tick(4500L, JState.SPEAKING))
        assertTrue(DeskBuddy.CYCLE.containsAll(listOf(DeskBuddy.Mood.WINK, DeskBuddy.Mood.SMIRK)))
    }

    @Test fun cameraHeuristics() {
        val w = DeskBuddyPersona.CamWatch()
        assertNull(w.onFrame(0L, true, 0f))
        assertNull(w.onFrame(1_000L, true, 45f))
        assertEquals(DeskBuddyPersona.Cam.LOOK_AWAY, w.onFrame(21_500L, true, 45f))     // looked away 20 s
        assertNull(w.onFrame(22_000L, false, 0f))
        assertNull(w.onFrame(60_000L, true, 0f))                                      // came back, but < 3 min since the last line
        val w2 = DeskBuddyPersona.CamWatch()
        w2.onFrame(0L, true, 0f); w2.onFrame(1_000L, false, 0f)
        assertNull(w2.onFrame(20_000L, true, 0f))                                     // gone only 19 s
        w2.onFrame(21_000L, false, 0f)
        assertEquals(DeskBuddyPersona.Cam.CAME_BACK, w2.onFrame(55_000L, true, 0f))    // gone ≥ 30 s
    }

    @Test fun rendersWinkAndSmirk() {
        val hud = DeskBuddyPainter.Hud("1:45 PM")
        val wink = shot("wink.png", DeskBuddy.Frame(0f, 0f, 1f, DeskBuddy.Mood.WINK, 0f, 0L, 1f), hud)
        val smirk = shot("smirk.png", DeskBuddy.Frame(0.3f, 0f, 1f, DeskBuddy.Mood.SMIRK, 0f, 0L, 1f), hud)
        // wink: left eye solid at its centre, right eye centre is dark (only an arc)
        assertTrue(purple(wink.getPixel(600 - 204, 238))); assertFalse(purple(wink.getPixel(600 + 204, 260)))
        var lit = 0; for (x in 380..440) if (purple(smirk.getPixel(x + 30, 160))) lit++   // lowered lid on the left eye: its top is dark
        assertTrue(lit < 10)
        shot("talking_wink.png", DeskBuddy.Frame(0f, 0f, 1f, DeskBuddy.Mood.WINK, 0.7f, 0L, 1f), hud)
    }

    // ------------------------------------------------------------------ steer 2:13 PM: tasks from the buddy (pop-up window → result → back)
    @Test fun taskTable() {
        fun k(a: String?, d: String?, p: String?) = DeskBuddyTasks.classify(a, d, p)
        assertEquals(DeskBuddyTasks.Kind.WA_SEND, k("android.intent.action.VIEW", "https://wa.me/919811111111?text=main%205%20min", "com.whatsapp"))
        assertEquals(DeskBuddyTasks.Kind.OPEN_APP, k("android.intent.action.MAIN", null, "com.whatsapp"))
        assertEquals(DeskBuddyTasks.Kind.CALL, k("android.intent.action.CALL", "tel:+919811111111", null))
        assertEquals(DeskBuddyTasks.Kind.NAVIGATION, k("android.intent.action.VIEW", "google.navigation:q=Jaipur", "com.google.android.apps.maps"))
        assertEquals(DeskBuddyTasks.Kind.CAMERA, k("android.media.action.STILL_IMAGE_CAMERA", null, null))
        assertEquals(DeskBuddyTasks.Kind.MEDIA, k("android.intent.action.VIEW", "https://www.youtube.com/watch?v=x", "com.google.android.youtube"))
        assertEquals(DeskBuddyTasks.Kind.SETTINGS, k("android.settings.panel.action.WIFI", null, null))
        assertEquals(DeskBuddyTasks.Kind.CLOCK, k("android.intent.action.SET_ALARM", null, null))
        assertEquals(DeskBuddyTasks.Kind.COMPOSE, k("android.intent.action.SENDTO", "smsto:123", null))
        assertEquals(DeskBuddyTasks.Kind.OPEN_APP, k("android.intent.action.MAIN", null, "com.instagram.android"))
        // stay open: music/video, call, navigation, camera (+ apps he opened, drafts he sends himself); come back: WhatsApp auto-send, settings, clock
        val stay = DeskBuddyTasks.Kind.values().filter { it.policy == DeskBuddyTasks.Policy.STAY_OPEN }.toSet()
        assertTrue(stay.containsAll(listOf(DeskBuddyTasks.Kind.MEDIA, DeskBuddyTasks.Kind.CALL, DeskBuddyTasks.Kind.NAVIGATION, DeskBuddyTasks.Kind.CAMERA)))
        assertEquals(setOf(DeskBuddyTasks.Kind.WA_SEND, DeskBuddyTasks.Kind.SETTINGS, DeskBuddyTasks.Kind.CLOCK), DeskBuddyTasks.Kind.values().toSet() - stay)
        assertTrue(DeskBuddyTasks.Kind.values().filter { it.policy == DeskBuddyTasks.Policy.CLOSE_AFTER }.all { it.timeoutMs in 5_000L..30_000L })
        assertEquals(listOf(162, 486, 918, 1674), DeskBuddyTasks.popupBounds(1080, 2160).toList())   // centred 70 % × 55 %
        assertEquals("Bhej diya sir 😌", DeskBuddyTasks.doneLine(DeskBuddyTasks.Kind.WA_SEND, true))
        assertTrue(DeskBuddyTasks.stayLine(DeskBuddyTasks.Kind.MEDIA).contains("wapas aao"))
    }

    @Test fun runStateMachine() {
        val w = DeskBuddyTasks.Run(DeskBuddyTasks.Kind.WA_SEND, 0L)
        assertFalse(w.timedOut(10_000L)); assertTrue(w.signal(true)); assertTrue(w.ok); assertFalse(w.signal(false))   // one ending only
        val w2 = DeskBuddyTasks.Run(DeskBuddyTasks.Kind.WA_SEND, 0L); assertTrue(w2.timedOut(26_000L)); assertFalse(w2.ok)   // no send seen → says so
        val s = DeskBuddyTasks.Run(DeskBuddyTasks.Kind.SETTINGS, 0L); assertTrue(s.timedOut(21_000L)); assertTrue(s.ok)
        val m = DeskBuddyTasks.Run(DeskBuddyTasks.Kind.MEDIA, 0L); assertFalse(m.timedOut(3_600_000L)); assertEquals(DeskBuddyTasks.State.RUNNING, m.state)
        assertTrue(m.back()); assertEquals(DeskBuddyTasks.State.BACK, m.state)
        for (p in listOf("wapas aao", "desk buddy pe wapas aao", "ISHA wapas aa jao", "buddy pe wapas aao na", "वापस आओ", "edith wapas chalo")) assertTrue(p, DeskBuddyTasks.isReturn(IshaAlias.toEdith(p)))
        for (p in listOf("ghar wapas aao", "wapas aao to call karna", "music band karo")) assertFalse(p, DeskBuddyTasks.isReturn(p))
    }

    @Test fun launchesGoThroughThePopupRunnerOnlyWhileOpen() {
        val wa = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/919811111111?text=hi")).setPackage("com.whatsapp")
        // buddy closed → plain launch, runner untouched
        Actions.launch(android.content.Intent(wa)); assertNull(DeskBuddyRunner.run)
        while (shadowOf(app).nextStartedActivity != null) {}
        val a = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup().get()
        assertTrue(DeskBuddyRunner.active())
        assertTrue(Actions.launch(android.content.Intent(wa)))
        assertNotNull(DeskBuddyRunner.lastBounds)
        assertEquals(DeskBuddyTasks.Kind.COMPOSE, DeskBuddyRunner.lastKind)   // no Screen Control here → he presses send himself → stays open
        assertEquals("com.whatsapp", shadowOf(app).nextStartedActivity?.`package`)
        // an own screen is never wrapped
        assertFalse(DeskBuddyRunner.wants(app, android.content.Intent(app, MainActivity::class.java)))
        // WhatsApp auto-send done → "Bhej diya sir 😌" and Desk Buddy comes to the front
        DeskBuddyRunner.run = DeskBuddyTasks.Run(DeskBuddyTasks.Kind.WA_SEND, System.currentTimeMillis())
        assertTrue(DeskBuddyRunner.signal(DeskBuddyTasks.Kind.WA_SEND, true))
        assertEquals("Bhej diya sir 😌", DeskBuddyRunner.lastLine); assertNull(DeskBuddyRunner.run)
        val front = shadowOf(app).nextStartedActivity!!
        assertEquals(DeskBuddyActivity::class.java.name, front.component!!.className)
        assertTrue(front.flags and android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT != 0)
        // music: stays; "wapas aao" brings the buddy back
        DeskBuddyRunner.run = DeskBuddyTasks.Run(DeskBuddyTasks.Kind.MEDIA, System.currentTimeMillis())
        assertFalse(DeskBuddyRunner.signal(DeskBuddyTasks.Kind.WA_SEND, true))
        val sig = route("ISHA wapas aao")
        assertTrue(sig.toString(), "tool:desk_buddy_back" in sig); assertNull(DeskBuddyRunner.run)
        assertTrue(File("src/main/java/com/nishant/jarvis/Actions.kt").readText().contains("DeskBuddyRunner.signal(DeskBuddyTasks.Kind.WA_SEND, ok)"))
        a.finish()
    }

    @Test fun whatsappSentenceFromTheBuddy() {
        ShadowContentResolverHelper.contacts()
        val pm = shadowOf(app.packageManager)
        val ai = android.content.pm.ApplicationInfo().apply { packageName = "com.whatsapp"; name = "WhatsApp" }
        pm.installPackage(android.content.pm.PackageInfo().apply { packageName = "com.whatsapp"; applicationInfo = ai })
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        Actions.clearAppCache()
        MultiEditHooks.screen = null; MultiEditHooks.resumed = false   // a multi-clip screen left by another test would take the sentence
        Robolectric.buildActivity(DeskBuddyActivity::class.java).setup()
        while (shadowOf(app).nextStartedActivity != null) {}
        Assistant.handleText("Karen, Rahul ko WhatsApp pe bol do main 5 min mein aa raha hu", fromVoice = true)
        repeat(12) { idle(); Thread.sleep(60) }
        val started = generateSequence { shadowOf(app).nextStartedActivity }.toList()
        assertTrue("WhatsApp opened through the buddy runner: ${started.map { it.dataString }} stage=${Assistant.routeStage}",
            started.any { it.`package` == "com.whatsapp" && it.dataString.orEmpty().contains("text=") } && DeskBuddyRunner.lastBounds != null)
    }

    // ------------------------------------------------------------------ 2:25 PM ISHA edge glow · 2:37 PM power button → Desk Buddy
    @Test fun glowStateMachine() {
        assertEquals(IshaGlow.Mode.LISTEN, IshaGlow.mode(Persona.EDITH, JState.LISTENING, true))
        assertEquals(IshaGlow.Mode.THINK, IshaGlow.mode(Persona.EDITH, JState.THINKING, true))
        assertEquals(IshaGlow.Mode.SPEAK, IshaGlow.mode(Persona.EDITH, JState.SPEAKING, true))
        assertEquals(IshaGlow.Mode.OFF, IshaGlow.mode(Persona.EDITH, JState.WAKE, true))    // passive wake loop ≠ active
        assertEquals(IshaGlow.Mode.OFF, IshaGlow.mode(Persona.EDITH, JState.IDLE, true))
        assertEquals(IshaGlow.Mode.OFF, IshaGlow.mode(Persona.JARVIS, JState.SPEAKING, true))  // ISHA only
        assertEquals(IshaGlow.Mode.OFF, IshaGlow.mode(Persona.FRIDAY, JState.LISTENING, true))
        assertEquals(IshaGlow.Mode.OFF, IshaGlow.mode(Persona.EDITH, JState.LISTENING, false)) // toggle off
        val f = IshaGlow.Fader()
        f.set(IshaGlow.Mode.LISTEN, 1000L); assertTrue(f.attached)
        f.step(1100L); assertTrue(f.level in 0.35f..0.45f); f.step(1200L); f.step(1300L); assertEquals(1f, f.level)   // ~250 ms fade-in
        f.set(IshaGlow.Mode.OFF, 1300L); assertTrue(f.step(1400L)); assertTrue(f.step(1500L)); assertTrue(f.step(1600L))
        assertFalse(f.step(1700L)); assertFalse(f.attached); assertEquals(0f, f.level)              // faded out → removed
        assertTrue(IshaGlow.intensity(IshaGlow.Mode.SPEAK, 0L, 1f) > IshaGlow.intensity(IshaGlow.Mode.SPEAK, 0L, 0f))
        assertTrue(IshaGlow.angle(IshaGlow.Mode.THINK, 1000L) != IshaGlow.angle(IshaGlow.Mode.THINK, 1500L))
        assertTrue(DeskBuddyAndroid.settings(app).glow)   // default ON
        // wired into every Assistant state change; inside Desk Buddy the eyes screen draws it (no second window)
        assertTrue(File("src/main/java/com/nishant/jarvis/Assistant.kt").readText().contains("IshaGlowOverlay.onState(app, s)"))
        Persona.set(Persona.EDITH); DeskBuddyGate.open = true
        IshaGlowOverlay.onState(app, JState.LISTENING); assertEquals(IshaGlow.Mode.LISTEN, IshaGlowOverlay.lastMode); assertFalse(IshaGlowOverlay.showing())
        DeskBuddyGate.open = false; Persona.set(Persona.JARVIS)   // v2.1: JARVIS resolves to ISHA, so the glow still shows
        IshaGlowOverlay.onState(app, JState.LISTENING); assertEquals(IshaGlow.Mode.LISTEN, IshaGlowOverlay.lastMode)
    }

    @Test fun rendersGlowPreview() {
        // a dark phone frame (portrait, 1080x2400 at 1/2), ISHA speaking: eyes + glow from the app's own painters
        val w = 540; val h = 1200
        val b = Bitmap.createBitmap(w + 60, h + 60, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawColor(Color.rgb(18, 18, 22))
        val body = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 40, 48) }
        c.drawRoundRect(android.graphics.RectF(4f, 4f, w + 56f, h + 56f), 70f, 70f, body)
        c.save(); c.translate(30f, 30f)
        val clip = android.graphics.Path().apply { addRoundRect(android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()), 48f, 48f, android.graphics.Path.Direction.CW) }
        c.clipPath(clip)
        DeskBuddyPainter.draw(c, w, h, DeskBuddy.Frame(0f, -0.05f, 1f, DeskBuddy.Mood.TALKING, 0.6f, 0L, 1f), DeskBuddyPainter.Hud("2:30 PM  ·  28°"))
        IshaGlowPainter.draw(c, w, h, 0.95f, 30f, 48f, 1.4f)
        c.restore()
        FileOutputStream(File(out, "isha_glow.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(Color.blue(b.getPixel(30 + w / 2, 33)) > 120)            // the edge glows
        assertTrue(Color.blue(b.getPixel(30 + 24, 30 + 24)) > 120)          // and the corner
        assertTrue(Color.blue(b.getPixel(30 + w / 2, 30 + h - 200)) < 60)  // the middle of the screen stays dark
    }

    @Test fun powerButtonOpensBuddy() {
        assertTrue(DeskBuddyAndroid.settings(app).powerButton)   // default ON
        val started = ArrayList<android.content.Intent>(); DeskBuddyAndroid.launchOverride = { started.add(it); true }
        Persona.set(Persona.JARVIS)
        assertTrue(DeskBuddyAndroid.fromAssist(app))
        assertEquals(DeskBuddyActivity::class.java.name, started.single().component!!.className)
        assertTrue(started.single().getBooleanExtra(DeskBuddyActivity.EXTRA_LISTEN, false))
        assertEquals(Persona.EDITH, Prefs.persona); assertNull(DeskBuddyAndroid.prevPersona)   // v2.1: one assistant, nothing to hand over
        DeskBuddyAndroid.setPowerButton(app, false); started.clear()
        assertFalse(DeskBuddyAndroid.fromAssist(app)); assertTrue(started.isEmpty())   // OFF → the normal JARVIS assistant
        DeskBuddyAndroid.setPowerButton(app, true)
        val src = File("src/main/java/com/nishant/jarvis/AssistOverlay.kt").readText()
        assertEquals(2, Regex("DeskBuddyAndroid\\.fromAssist\\(").findAll(src).count())   // VoiceInteraction session + ASSIST activity
        val man = File("src/main/AndroidManifest.xml").readText()
        assertFalse(man.contains("IshaDeskBuddyLauncher"))   // v2.1: Desk Buddy removed from the app's launcher (code kept for restore)
        assertTrue(DeskBuddy.POWER_HELP.contains("Side button") && DeskBuddy.POWER_HELP.contains("Digital assistant"))
        // the assist activity really routes (setting ON)
        DeskBuddyAndroid.launchOverride = null
        val a = Robolectric.buildActivity(AssistActivity::class.java).create().get()
        assertTrue(a.isFinishing)
        assertEquals(DeskBuddyActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
    }

    // ------------------------------------------------------------------ 2:51 PM "agar phone landscape bhi hai to bhi ye sahi chale"
    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi") fun landscapeAndReverseLandscape() {
        val man = File("src/main/AndroidManifest.xml").readText()
        val decl = Regex("<activity android:name=\"\\.DeskBuddyActivity\"[^>]*>").find(man)!!.value
        assertTrue(decl, decl.contains("android:screenOrientation=\"fullSensor\""))            // v1.67: all 4 orientations (his 3:43 PM "sidhe mai bhi bna")
        for (k in listOf("orientation", "screenSize", "screenLayout")) assertTrue(decl, Regex("configChanges=\"[^\"]*\\b$k\\b").containsMatchIn(decl))   // no restart on rotate
        val ctl = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup()
        val a = ctl.get(); idle()
        assertEquals(android.content.res.Configuration.ORIENTATION_LANDSCAPE, a.resources.configuration.orientation)
        // reverse landscape: the 90° → 270° flip has no configuration change — the display listener path re-points the camera analysis
        val disp = org.robolectric.shadows.ShadowDisplay.getDefaultDisplay()
        shadowOf(disp).setRotation(android.view.Surface.ROTATION_270)
        a.syncRotation(); assertEquals(android.view.Surface.ROTATION_270, a.analysisRotation)
        shadowOf(disp).setRotation(android.view.Surface.ROTATION_90)
        val brain0 = a.brain; val syncs = a.rotationSyncs
        a.onConfigurationChanged(a.resources.configuration)                              // a real rotation: same screen, same brain, re-laid out
        assertTrue(a.rotationSyncs > syncs); assertEquals(android.view.Surface.ROTATION_90, a.analysisRotation)
        assertTrue(a === DeskBuddyActivity.current); assertTrue(brain0 === a.brain); assertTrue(DeskBuddyGate.open)
        // face follow per rotation: CameraX hands faces in the UPRIGHT image, so the same mapping holds in both landscapes (mirrored front camera)
        assertTrue(DeskBuddy.faceToLook(100f, 180f, 480, 360).first > 0f); assertTrue(DeskBuddy.faceToLook(380f, 180f, 480, 360).first < 0f)
        assertTrue(File("src/main/java/com/nishant/jarvis/DeskBuddyActivity.kt").readText().contains(".setTargetRotation(analysisRotation)"))
        assertTrue(File("src/main/java/com/nishant/jarvis/IshaGlow.kt").readText().contains("LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS"))
        // the real screen, drawn at the phone's landscape size (M06 720x1600 → 1600x720): eyes centred, info readable, glow at the edges
        val w = 1600; val h = 720
        a.view.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        a.view.layout(0, 0, w, h)
        fun render(glow: Float): Bitmap {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            a.view.frameSource = { DeskBuddy.Frame(0f, 0f, 1f, DeskBuddy.Mood.HAPPY, 0f, 0L, 1f) to DeskBuddyPainter.Hud("2:52 PM  ·  28°  ·  ⏰ 6:00 AM", camera = true, glow = glow, glowAngle = 40f, density = 2f) }
            a.view.draw(Canvas(b)); return b
        }
        val b = render(0f)
        val gap = (w * 0.17f).toInt(); val cy = (h * 0.44f).toInt()
        assertTrue(purple(b.getPixel(w / 2 - gap, cy - 60))); assertTrue(purple(b.getPixel(w / 2 + gap, cy - 60)))      // both eyes, centred
        assertFalse(purple(b.getPixel(w / 2, cy - 60)))                                                                  // dark between them
        val strip = (w / 4 until w * 3 / 4 step 4).count { x -> (h - 60 until h - 4).any { y -> Color.red(b.getPixel(x, y)) > 120 } }
        assertTrue("info strip drawn at the bottom: $strip", strip > 20)
        val g = render(0.9f)
        assertTrue(Color.blue(g.getPixel(w / 2, 3)) > 120 && Color.blue(g.getPixel(4, h / 2)) > 120)                   // glow on the long and the short edge
        FileOutputStream(File(out, "landscape.png")).use { g.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ctl.pause().stop().destroy()
    }

}

object ShadowContentResolverHelper {
    fun contacts() = org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(android.provider.ContactsContract.AUTHORITY, V162VoiceReplayTest.FakeContacts().also { it.onCreate() })

}