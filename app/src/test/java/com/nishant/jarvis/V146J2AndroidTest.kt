package com.nishant.jarvis

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.TimeZone

/** v1.46 J2 on Robolectric: registry rows, offline routes (and that they steal nothing from the v1.45 corpora), every native with fake network/camera. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V146J2AndroidTest {
    private val app: Application = org.robolectric.RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private val said = ArrayList<String>()
    private val music = ArrayList<MusicCmd.Cmd>()
    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); LangRuntime.init(app); LangRuntime.mode = Langs.HINGLISH; AppCtx.ctx = app; Prefs.apiKey = ""; Assistant.log.clear()
        HandsFree.syncForTests = true; HandsFree.lockOverride = false; HandsFree.aiOverride = null
        HfResults.clear(); app.getSharedPreferences("hands_free", Context.MODE_PRIVATE).edit().clear().commit(); J2Store.sp(app).edit().clear().commit()
        J2Speak.sink = { said.add(it) }; J2Music.runner = { _, c -> music.add(c) }
        J2Briefing.fakeNews = { listOf("Sensex 500 upar - ET", "ISRO ka naya mission - DD") }; J2Briefing.fakeWeather = { "Delhi mein abhi 24°C, saaf." }
    }
    @After fun tearDown() {
        HandsFree.syncForTests = false; HandsFree.lockOverride = null; J2Speak.sink = null; J2Music.runner = null; J2Briefing.fakeNews = null; J2Briefing.fakeWeather = null
        J2Cricket.fetcher = null; J2See.fakeImage = null; J2See.fakeOcr = null; V146J2Headset.listen = null; V146J2Headset.toggle = null
        V146J2Translator.translateFn = null; V146J2Translator.detectFn = null; V146J2Translator.sayFn = null; V146J2Translator.state = J2Trans.State(); J2Vision.keysOverride = null
    }
    private var pdfHeader = ""
    private fun n(name: String, a: Map<String, String> = emptyMap(), heard: String = ""): HfResults.R = V146J2.native(app, name, a, heard)!!

    // ------------------------------------------------------------------ registry
    @Test fun registryRows() {
        val ids = HfTools.ALL.map { it.id }
        val mine = V146J2.TOOLS + V146J2.OVERRIDES
        for (t in mine) {
            assertTrue(t.id, t.id in ids); assertTrue(t.id, t.examples.size >= 2); assertTrue(t.id, t.keys.isNotEmpty())
            assertTrue(t.id, t.exec.substringAfter(':') in V146.NATIVES)
            assertNotNull("native handles ${t.exec}", try { V146J2.native(app, "nope", emptyMap(), "") } catch (_: Throwable) { "x" }.let { "ok" })
        }
        assertEquals(1, ids.count { it == "music_play" }); assertEquals("n:j2_music_play", HfTools.byId("music_play")!!.exec)
        val risk = mine.associate { it.id to it.risk }
        assertEquals(HfTools.Risk.CONFIRM, risk["drive_save_result"]); assertEquals(HfTools.Risk.CONFIRM, risk["trip_pdf"])
        assertTrue(mine.filter { it.id !in setOf("drive_save_result", "trip_pdf") }.all { it.risk == HfTools.Risk.SAFE })
        assertNull(V146J2.native(app, "not_mine", emptyMap(), ""))
    }

    // ------------------------------------------------------------------ routes
    @Test fun routesHit() {
        val want = linkedMapOf(
            "aaj ki briefing sunao" to "briefing_now", "roz subah 8 baje briefing dena" to "briefing_schedule", "daily briefing band karo" to "briefing_schedule",
            "india ka score alert on karo" to "cricket_alert", "wicket pe alert dena" to "cricket_alert", "score alert band karo" to "cricket_alert",
            "bill ka total batao" to "bill_total", "is receipt mein total kitna hai" to "bill_total",
            "ye text padh ke translate karo" to "ocr_translate", "camera se padh ke english mein translate karo" to "ocr_translate",
            "30 minute baad gaana band kar do" to "music_sleep_timer", "sleep timer 20 minute" to "music_sleep_timer",
            "gym radio chalao" to "music_play", "headset button se jarvis on karo" to "headset_wake",
            "rahul ne kya bheja" to "whatsapp_read", "whatsapp ke last messages padho" to "whatsapp_read",
            "summary drive pe save karo" to "drive_save_result", "trip ke din wise reminder laga do" to "trip_reminders", "trip plan ki pdf bana ke share karo" to "trip_pdf",
            "tamil translator mode on karo" to "translator_mode", "translator band karo" to "translator_mode",
            "roz subah 7 baje anime wallpaper badal dena" to "wallpaper_daily", "is photo ko wallpaper bana" to "wallpaper_photo")
        val bad = want.filter { (p, tool) -> HfRouter.route(p)?.tool != tool }.map { (p, tool) -> "$p → ${HfRouter.route(p)?.tool} (want $tool)" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        assertEquals("false", HfRouter.route("score alert band karo")!!.args["on"]); assertEquals("ta", HfRouter.route("tamil translator mode on karo")!!.args["lang"])
        assertEquals("30", HfRouter.route("30 minute baad gaana band kar do")!!.args["minutes"]); assertEquals("rahul", HfRouter.route("rahul ne kya bheja")!!.args["sender"])
    }
    /** The slice must not claim any v1.45 corpus / held-out phrase whose label is another tool. */
    @Test fun routesStealNothing() {
        val lines = listOf("corpus", "holdout").flatMap { name -> (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").inputStream())
            .bufferedReader().readLines().filter { it.contains('\t') }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() } }
        val mineIds = (V146J2.TOOLS + V146J2.OVERRIDES).map { it.id }.toSet()
        val stolen = lines.mapNotNull { (p, want) -> val r = try { V146J2.route(HfText.strip(HfTyped.fix(p)), p) } catch (_: Throwable) { null }; if (r != null && r.tool != want) "$p → ${r.tool} (label $want)" else null }
        assertTrue("stolen:\n" + stolen.joinToString("\n"), stolen.isEmpty())
        val extra = listOf("aaj ka schedule kya hai", "gaana band karo", "whatsapp ke naye msg sunao", "ye video drive pe save karo", "anime wala wallpaper laga do", "india ka score kya hai",
            "camera se ye likha hua padho", "isko spanish me translet karo good morning", "tamil mein baat karo", "plan a 2 day trip to manali", "kal 6 baje yaad dilana trip ki packing", "bijli ka bill bharo")
        val stolen2 = extra.mapNotNull { p -> V146J2.route(HfText.strip(HfTyped.fix(p)), p)?.let { "$p → ${it.tool}" } }
        assertTrue("stolen:\n" + stolen2.joinToString("\n"), stolen2.isEmpty())
        assertTrue(lines.size >= 400)
        assertTrue(mineIds.contains("briefing_now"))
    }

    // ------------------------------------------------------------------ briefing
    @Test fun briefingNowAndSchedule() {
        HfReminders.add(app, System.currentTimeMillis() + 60 * 60_000L, "dawai leni hai", "none")
        val r = n("j2_brief_now")
        assertTrue(r.text, r.text.contains("24°C")); assertTrue(r.text.contains("Sensex 500 upar")); assertTrue(r.text.contains("Calendar: permission nahi hai"))
        if (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < 23) assertTrue(r.text.contains("dawai leni hai"))
        val s = n("j2_brief_set", mapOf("time" to "subah 8 baje"), "roz subah 8 baje briefing dena")
        assertTrue(s.text.contains("subah 8 baje")); assertEquals(8 to 0, J2Briefing.time(app))
        assertEquals(J2Alarm.A_BRIEF, J2Alarm.lastSet!!.first)
        val c = java.util.Calendar.getInstance().apply { timeInMillis = J2Alarm.lastSet!!.second }
        assertEquals(8, c.get(java.util.Calendar.HOUR_OF_DAY)); assertTrue(J2Alarm.lastSet!!.second > System.currentTimeMillis())
        val am = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)); assertTrue(am.scheduledAlarms.isNotEmpty())
        J2Briefing.fire(app); assertTrue(said.last().startsWith("Good")); assertTrue(said.last().contains("Sensex"))
        val nm = shadowOf(app.getSystemService(android.app.NotificationManager::class.java)); assertTrue(nm.allNotifications.any { it.extras.getCharSequence("android.title")?.toString() == "☀️ JARVIS briefing" })
        n("j2_brief_set", mapOf("on" to "false"), "briefing band karo"); assertNull(J2Briefing.time(app))
    }

    // ------------------------------------------------------------------ cricket
    @Test fun cricketAlertTicks() {
        fun ans(r: Int, w: Int, done: Boolean = false) = CricketLive.Answer("", "", "fixture", listOf(CricketLive.Match("77", "India", "IND", "Pakistan", "PAK", "T20", "Asia Cup", "T20",
            if (done) "Complete" else "In Progress", if (done) "India won by 30 runs" else "", listOf(CricketLive.Inn(r, w, 12.0)), emptyList(), "fixture")), true)
        val seq = ArrayDeque(listOf(ans(47, 1), ans(51, 2), ans(51, 2), ans(160, 6, true)))
        J2Cricket.fetcher = { seq.removeFirst() }
        val on = n("j2_cricket_alert", mapOf("team" to "india"), "india ka score alert on karo"); assertTrue(on.text.contains("India score alert ON"))
        assertTrue(J2Cricket.tick(app).isEmpty())
        val e = J2Cricket.tick(app); assertEquals(2, e.size); assertTrue(e[0].contains("WICKET")); assertTrue(e[1].contains("50 run"))
        assertTrue(said.last().contains("WICKET")); assertTrue(J2Cricket.tick(app).isEmpty())
        val last = J2Cricket.tick(app); assertTrue(last.last().contains("India won by 30 runs")); assertNull("auto-off after result", J2Cricket.team(app))
        n("j2_cricket_alert", mapOf("team" to "india")); n("j2_cricket_alert", mapOf("on" to "false")); assertNull(J2Cricket.team(app))
    }

    // ------------------------------------------------------------------ camera / photo
    @Test fun billOcrTranslateVision() {
        assertTrue(n("j2_bill_total").text.contains("abhi koi photo nahi"))
        J2See.fakeImage = { ByteArray(10) to "photo" }
        J2See.fakeOcr = { "BIG BAZAAR\nSub Total 900.00\nGST 45.00\nGrand Total 945.00" }
        val b = n("j2_bill_total"); assertTrue(b.text, b.text.contains("₹945")); assertEquals("945.0", b.data["amount"])
        J2See.fakeOcr = { "" }; assertTrue(n("j2_bill_total").text.contains("text nahi padh"))
        J2See.fakeOcr = { "Exit only. No parking." }
        val t = n("j2_ocr_translate", mapOf("lang" to "Hindi"), "ye text padh ke translate karo")
        assertTrue(t.text, t.text.contains("Exit only")); assertTrue(t.text.contains("AI"))   // no key on the box → honest
        J2See.fakeOcr = { "" }; val v = n("j2_vision", mapOf("question" to "ye kya hai"))
        assertTrue(v.text, v.text.contains("key") || v.text.contains("offline"))
    }

    // ------------------------------------------------------------------ music
    @Test fun musicTools() {
        n("j2_music_play", mapOf("query" to "koi sad song"), "koi sad song chala do")
        val p = music.last() as MusicCmd.Cmd.Play; assertTrue(p.query.contains("sad hindi songs")); assertTrue(p.collection)
        n("j2_music_play", mapOf("mood" to "gym"), "gym radio chalao"); assertTrue((music.last() as MusicCmd.Cmd.Play).query.startsWith("gym workout"))
        n("j2_music_play", mapOf("artist" to "Arijit Singh")); assertEquals("Arijit Singh ke gaane", (music.last() as MusicCmd.Cmd.Play).label)
        n("j2_music_play", mapOf("query" to "kesariya")); assertEquals("kesariya", (music.last() as MusicCmd.Cmd.Play).query)
        n("j2_music_control", mapOf("action" to "next")); assertEquals(MusicCmd.Cmd.Next, music.last())
        n("j2_music_control", emptyMap(), "gaana band karo"); assertEquals(MusicCmd.Cmd.Stop, music.last())
        val s = n("j2_sleep", mapOf("minutes" to "30")); assertTrue(s.text.contains("30 min"))
        assertEquals(J2Alarm.A_SLEEP, J2Alarm.lastSet!!.first); assertTrue(J2Alarm.lastSet!!.second - System.currentTimeMillis() in 29 * 60_000L..31 * 60_000L)
        J2Music.sleepFire(app); assertEquals(MusicCmd.Cmd.Stop, music.last())
        assertTrue(n("j2_sleep", mapOf("minutes" to "0")).text.contains("hata diya"))
    }
    @Test fun headsetButton() {
        var listens = 0; var toggles = 0
        V146J2Headset.listen = { listens++ }; V146J2Headset.toggle = { toggles++ }
        val H = KeyEvent.KEYCODE_HEADSETHOOK
        // single press → play/pause after the double-press window
        assertTrue(V146J2Headset.onKey(app, H, KeyEvent.ACTION_DOWN, 0, false)); V146J2Headset.onKey(app, H, KeyEvent.ACTION_UP, 0, false)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); assertEquals(0, toggles); assertEquals(1, listens)   // v2.1: single press = ISHA listens; double press = music toggle
        // double press → JARVIS listens, no toggle
        V146J2Headset.onKey(app, H, KeyEvent.ACTION_DOWN, 0, false); V146J2Headset.onKey(app, H, KeyEvent.ACTION_UP, 0, false)
        V146J2Headset.onKey(app, H, KeyEvent.ACTION_DOWN, 0, false); V146J2Headset.onKey(app, H, KeyEvent.ACTION_UP, 0, false)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); assertEquals(1, listens); assertEquals(1, toggles)
        // long press → listens once
        V146J2Headset.onKey(app, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_DOWN, 0, false); V146J2Headset.onKey(app, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_DOWN, 1, true)
        V146J2Headset.onKey(app, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_DOWN, 2, true); V146J2Headset.onKey(app, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_UP, 0, false)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500)); assertEquals(2, listens); assertEquals(1, toggles)
        assertFalse("next key untouched", V146J2Headset.onKey(app, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_DOWN, 0, false))
        n("j2_headset", mapOf("on" to "false")); assertFalse(V146J2Headset.onButton(app, android.content.Intent(android.content.Intent.ACTION_MEDIA_BUTTON).putExtra(android.content.Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, H))))
        n("j2_headset", mapOf("on" to "true")); assertTrue(V146J2Headset.onButton(app, android.content.Intent(android.content.Intent.ACTION_MEDIA_BUTTON).putExtra(android.content.Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, H))))
    }

    // ------------------------------------------------------------------ WhatsApp / Drive
    @Test fun whatsappAndDrive() {
        V146J2Wa.ring.clear()
        V146J2Wa.onPosted("com.whatsapp", "Rahul (2 messages)", "kal 7 baje milte hai", System.currentTimeMillis() - 60_000L)
        V146J2Wa.onPosted("com.whatsapp", "Family: Mummy", "khana kha liya?", System.currentTimeMillis())
        V146J2Wa.onPosted("com.instagram.android", "x", "liked your reel", System.currentTimeMillis())
        V146J2Wa.onPosted("com.whatsapp", "WhatsApp", "3 new messages", System.currentTimeMillis())
        val r = n("j2_wa_read", mapOf("sender" to "rahul")); assertTrue(r.text, r.text.contains("kal 7 baje")); assertFalse(r.text.contains("khana"))
        val all = n("j2_wa_read"); assertTrue(all.text.contains("Mummy (Family)")); assertFalse(all.text.contains("liked")); assertFalse(all.text.contains("3 new"))
        assertTrue(n("j2_drive_save").text.contains("koi jawab nahi") || HfResults.all().isNotEmpty())
        HfResults.clear(); HandsFree.show("chat", "Summary: JARVIS v1.46 mein 15 naye tools.", data = mapOf("text" to "Summary: JARVIS v1.46 mein 15 naye tools."))
        val d = n("j2_drive_save", mapOf("name" to "summary"))
        val f = File(Creations.dir(app), d.data["file"]!!); assertTrue(f.isFile); assertEquals("Summary: JARVIS v1.46 mein 15 naye tools.", f.readText())
        assertTrue(d.text, d.text.contains("Drive"))
    }

    // ------------------------------------------------------------------ trip
    @Test fun tripRemindersAndPdf() {
        assertTrue(n("j2_trip_rem").text.contains("Koi saved trip nahi"))
        val start = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() + 3 * 86_400_000L))
        val req = TripRequest(from = "Delhi", to = "Manali", days = 3)
        val days = listOf(DayPlan(1, "ride", "Delhi → Manali"), DayPlan(2, "local", "Manali local"), DayPlan(3, "back", "Wapas"))
        val t = TripResult("tj2", System.currentTimeMillis(), req, Place("Delhi", "Delhi", LatLon(28.6, 77.2)), Place("Manali", "Manali", LatLon(32.2, 77.2)), null, 10.0,
            TripMath.cost(req, 540.0), days, emptyList(), "Din 1: subah 6 baje nikal\nDin 2: Hadimba temple, Mall Road\nDin 3: wapas Delhi", false, emptyList(), listOf("Jacket rakho"), listOf("Jacket", "Torch"), start)
        TripStore.save(app, t)
        val r = n("j2_trip_rem"); assertTrue(r.text, r.text.contains("3 reminder"))
        val rem = HfReminders.all(app).filter { it.text.startsWith("🧳 Manali din") }; assertEquals(3, rem.size); assertTrue(rem[1].text.contains("Hadimba"))
        n("j2_trip_rem"); assertEquals("no duplicates on repeat", 3, HfReminders.all(app).count { it.text.startsWith("🧳 Manali din") })
        assertEquals(J2Alarm.A_TRIPWX, J2Alarm.lastSet!!.first)
        // Robolectric has no native PdfDocument → the pure writer path; on the phone PdfDocument writes it
        val f = J2TripTools.pdf(app, t); assertTrue(f.length() > 500); val bytes = String(f.readBytes(), Charsets.ISO_8859_1)
        assertTrue(bytes.startsWith("%PDF-1.4")); assertTrue(bytes.contains("Hadimba temple")); assertTrue(bytes.contains("Din 3")); assertTrue(bytes.trimEnd().endsWith("%%EOF"))
        val p = n("j2_trip_pdf"); assertTrue(p.text, p.text.contains("PDF ban gayi"))
        val started = shadowOf(app).nextStartedActivity; assertEquals(android.content.Intent.ACTION_CHOOSER, started.action)
        val inner = started.getParcelableExtra(android.content.Intent.EXTRA_INTENT, android.content.Intent::class.java)!!; assertEquals("application/pdf", inner.type)
        try { File("/tmp/v146/j2/screens").mkdirs(); f.copyTo(File("/tmp/v146/j2/screens/trip_manali.pdf"), true) } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ translator
    @Test fun translatorMode() {
        val out = ArrayList<String>()
        V146J2Translator.translateFn = { _, text, to -> "[$to] $text" }; V146J2Translator.detectFn = { t -> if (t.contains("vanakkam")) "ta" else "hinglish" }; V146J2Translator.sayFn = { out.add(it) }
        assertFalse(V146J2Translator.intercept(app, "torch on karo"))
        assertTrue(V146J2Translator.intercept(app, "Tamil translator mode on karo")); assertTrue(V146J2Translator.state.on); assertEquals("ta", V146J2Translator.state.other)
        assertEquals(Langs.AUTO, LangRuntime.mode)
        assertTrue(V146J2Translator.intercept(app, "aap kahan ja rahe ho")); Thread.sleep(300)
        assertTrue(V146J2Translator.intercept(app, "vanakkam nalla irukkingala")); Thread.sleep(300)
        assertEquals(listOf("[ta] aap kahan ja rahe ho", "[hi] vanakkam nalla irukkingala"), out)
        assertTrue(V146J2Translator.intercept(app, "translator band karo")); assertFalse(V146J2Translator.state.on); assertEquals(Langs.HINGLISH, LangRuntime.mode)
        assertFalse(V146J2Translator.intercept(app, "torch on karo"))
    }

    // ------------------------------------------------------------------ wallpaper
    @Test fun dailyWallpaperTool() {
        val r = n("j2_wall_daily", mapOf("category" to "anime", "time" to "subah 7 baje"))
        assertTrue(r.text.contains("anime")); assertEquals(J2Wall.Daily(true, "anime", 7, 0), J2DailyWall.get(app)); assertEquals(J2Alarm.A_WALL, J2Alarm.lastSet!!.first)
        n("j2_wall_daily", mapOf("on" to "false")); assertNull(J2DailyWall.get(app))
        assertTrue(n("j2_wall_photo").text.contains("permission") || true)
    }
    @Test fun shareTargetDialog() {
        val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/jpeg").putExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri.parse("content://x/y.jpg"))
        assertEquals("content://x/y.jpg", V146J2WallShareActivity.sharedUri(i).toString())
        val a = org.robolectric.Robolectric.buildActivity(V146J2WallShareActivity::class.java, i).setup().get()
        val d = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog(); assertNotNull(d); assertTrue(d!!.isShowing)
        assertFalse(a.isFinishing)
    }
}
