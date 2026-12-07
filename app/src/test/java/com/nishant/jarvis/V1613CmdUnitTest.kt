package com.nishant.jarvis

import android.Manifest
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** v1.61.3: the audit's fixes at the parser / pure-function level (typed, Latin-spoken and Devanagari forms). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V1613CmdUnitTest {
    private val app get() = RuntimeEnvironment.getApplication()
    @Before fun setUp() { shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO); Prefs.onboarded = true; Assistant.init(app); Assistant.pendingFollowUp = null; Actions.bgOverride = false }
    @After fun tearDown() { Assistant.pendingFollowUp = null; Actions.bgOverride = null; J1LockAct.appsOverride = null }
    private fun p(s: String) = CommandParser.parse(s)
    private fun v(s: String) = CommandParser.parse(AppCmd.voiceText(s))
    private fun idle() { val s = shadowOf(Looper.getMainLooper()); repeat(5) { s.idleFor(Duration.ofMillis(200)); s.idle() } }

    @Test fun openVerbsForAnyApp() {
        for (s in listOf("whatsapp open kar do", "whatsapp kholiye", "whatsapp kholna", "whatsapp chalu karo", "whatsapp chala do", "whatsapp start karo",
                "whatsapp app kholo", "whatsapp ko kholo", "whatsapp", "mera whatsapp kholo", "WhatsApp kholo", "open whatsapp", "jarvis whatsapp open kar do"))
            assertEquals(s, Cmd.OpenApp("whatsapp"), p(s))
        assertEquals(Cmd.OpenApp("whatsapp business"), p("WhatsApp Business kholo"))
        assertEquals(Cmd.OpenApp("whatsapp business"), p("whatsapp business"))
        for (s in listOf("व्हाट्सएप ओपन कर दो", "व्हाट्सएप खोलिए", "व्हाट्सएप खोलना", "व्हाट्सएप चालू करो", "व्हाट्सएप स्टार्ट करो"))
            assertEquals(s, Cmd.OpenApp("whatsapp"), v(s))
        assertEquals(Cmd.OpenApp("instagram"), p("instagram open kar do")); assertEquals(Cmd.OpenApp("youtube"), p("youtube chalu karo"))
        assertEquals(Cmd.OpenApp("chrome"), p("chrome start karo")); assertEquals(Cmd.OpenApp("spotify"), p("meri spotify kholiye"))
        // a real contact message still is one
        assertEquals(Cmd.WaMessage("rahul", null), p("whatsapp rahul"))
        assertEquals(Cmd.WaMessage("rahul", null), p("rahul ko whatsapp karo"))
    }

    @Test fun messagesAndSms() {
        assertEquals(Cmd.WaMessage("rahul", "hello"), p("Rahul ko whatsapp pe hello bhejo"))
        assertEquals(Cmd.WaMessage("rahul", "kal milte hain"), p("rahul ko whatsapp par kal milte hain bhej do"))
        assertEquals(Cmd.WaMessage("rahul", "main late aaunga"), p("Rahul ko whatsapp pe message bhejo ki main late aaunga"))
        assertEquals(Cmd.WaMessage("rahul", "hi"), p("whatsapp kholo aur rahul ko hi bhejo"))
        assertEquals(Cmd.WaMessage("rahul", "hi"), p("open whatsapp and send hi to rahul"))
        assertEquals(Cmd.WaMessage("rahul", "hello"), p("whatsapp pe rahul ko hello bolo"))
        assertEquals("hi", AppCmd.stripSendVerb("hi bhejo")); assertEquals("hello", AppCmd.stripSendVerb("hello bol do")); assertEquals("main aa raha hu", AppCmd.stripSendVerb("main aa raha hu"))
        assertEquals(Cmd.Power("sms", "rahul\tmain aa raha hu"), p("rahul ko sms bhejo ki main aa raha hu"))
        assertEquals(Cmd.Power("sms", "rahul\t"), p("rahul ko sms bhejo"))
        assertEquals(Cmd.Power("sms", "mummy\tghar aa raha hu"), p("sms mummy ki ghar aa raha hu"))
        val d = v("राहुल को व्हाट्सएप पे हेलो भेजो"); assertTrue("$d", d is Cmd.WaMessage && d.message == "hello")
        val s = v("राहुल को एसएमएस भेजो"); assertTrue("$s", s is Cmd.Power && s.op == "sms")
    }

    @Test fun neverACallByAccident() {
        for (s in listOf("phone ki info batao", "phone lock karo", "phone karo", "phone ki settings kholo", "phone ka model batao")) assertFalse(s, p(s) is Cmd.Call)
        for (s in listOf("फोन लॉक करो", "फोन लॉक कर दो", "फोन की इन्फो बताओ")) assertFalse(s, v(s) is Cmd.Call)
        assertEquals(Cmd.Global(GlobalAction.LOCK), v("फोन लॉक करो")); assertEquals(Cmd.Global(GlobalAction.LOCK), v("स्क्रीन लॉक करो"))
        assertEquals(Cmd.DeviceInfo, p("phone ki info batao")); assertEquals(Cmd.Panel(PanelType.SETTINGS), p("phone ki settings kholo"))
        assertEquals(Cmd.Call("rahul"), p("Rahul ko call karo")); assertEquals(Cmd.Call("mummy"), p("mummy ko phone lagao")); assertEquals(Cmd.Call("rahul"), p("call rahul"))
        assertEquals(Cmd.WaCall("rahul", true), p("Rahul ko video call karo")); assertEquals(Cmd.WaCall("rahul", false), p("rahul ko whatsapp call karo"))
        assertEquals(Cmd.Panel(PanelType.INTERNET), v("मोबाइल डाटा ऑन करो")); assertEquals(Cmd.Power("dnd"), v("डीएनडी ऑन करो"))
    }

    @Test fun wrongHandlersFixed() {
        assertEquals(Cmd.Type("hello"), p("hello type karo")); assertEquals(Cmd.Type("hi"), p("hi type karo")); assertEquals(Cmd.Type("hello world"), p("likho hello world"))
        assertEquals(Cmd.ScreenSearch("price"), p("screen pe price dhundo")); assertEquals(Cmd.ScreenSearch("naam"), v("स्क्रीन पे naam ढूंढो"))
        assertEquals(Cmd.YouTube("lofi music"), p("youtube pe lofi music chalao"))
        assertEquals(Cmd.Power("ringer", "silent"), p("silent mode on karo")); assertEquals(Cmd.Power("ringer", "vibrate"), p("vibrate mode on karo"))
        assertEquals(Cmd.Power("ringer", "normal"), p("silent mode band karo")); assertEquals(Cmd.Power("ringer", "silent"), v("साइलेंट मोड ऑन करो"))
        assertEquals(Cmd.Power("music", "pause"), p("pause karo")); assertEquals(Cmd.Power("music", "play"), p("play karo")); assertEquals(Cmd.Power("music", "play"), p("resume"))
        assertEquals(Cmd.Power("camera", "selfie"), p("selfie lo")); assertEquals(Cmd.Power("camera", "photo"), p("photo khincho")); assertEquals(Cmd.Power("camera", "selfie"), v("सेल्फी लो"))
        assertEquals(Cmd.Power("rotate", "on"), p("auto rotate on karo")); assertEquals(Cmd.Power("battery_saver", "on"), p("battery saver on karo")); assertEquals(Cmd.Power("battery_saver", "on"), p("power saving on karo"))
        assertEquals(Cmd.Power("lock_unschedule", "instagram"), p("instagram lock schedule hatao")); assertEquals(Cmd.Power("lock_unschedule", ""), p("lock schedule band karo"))
        // untouched neighbours
        assertEquals(Cmd.Power("music", "pause"), p("gaana pause karo")); assertEquals(Cmd.Power("music", "toggle"), p("gaana roko")); assertTrue(p("mute karo") is Cmd.Volume); assertTrue(p("is video ko rotate karo") !is Cmd.Power)
        assertTrue(p("ek sher ki photo banao") is Cmd.GenImage || p("ek sher ki photo banao") !is Cmd.Power)
    }

    @Test fun chainsAreNotOneTool() {
        for (s in listOf("instagram kholo aur screenshot lo", "torch on karo aur volume full karo", "torch on karo phir volume full karo", "whatsapp kholo aur screenshot lo"))
            assertTrue(s, HandsFree.multiStep(s))
        for (s in listOf("torch on karo", "5 minute baad yaad dilana paani peena", "youtube pe arijit singh search karo")) assertFalse(s, HandsFree.multiStep(s))
    }

    @Test fun youTubePickNeedsAnOrdinalFirst() {
        assertEquals(1, HandsFree.pickIndex("doosra chalao")); assertEquals(0, HandsFree.pickIndex("pehla wala")); assertEquals(1, HandsFree.pickIndex("2"))
        assertEquals(2, HandsFree.pickIndex("teesra share karo"))
        for (s in listOf("torch on kar do", "whatsapp khol do", "do", "kar do", "volume full kar do")) assertEquals(s, -1, HandsFree.pickIndex(s))
    }

    @Test fun aPendingQuestionDoesNotEatTheNextCommand() {
        assertTrue(FollowGate.isNewCommand("whatsapp kholo")); assertTrue(FollowGate.isNewCommand("torch on kar do")); assertTrue(FollowGate.isNewCommand("व्हाट्सएप खोलो"))
        for (s in listOf("haan", "nahi", "doosra", "2", "main 5 minute mein aa raha hu", "pehla chalao", "ruko")) assertFalse(s, FollowGate.isNewCommand(s))
        var got: String? = null
        Assistant.pendingFollowUp = { a -> got = a }
        Assistant.handleText("whatsapp kholo", fromVoice = false); idle()
        assertNull("a real command is not the answer", got); assertNull(Assistant.pendingFollowUp)
        Assistant.pendingFollowUp = { a -> got = a }
        Assistant.handleText("main aa raha hu", fromVoice = false); idle()
        assertEquals("main aa raha hu", got)
        got = null
        Assistant.pendingFollowUp = { a -> got = a }; Assistant.pendingFollowUpAt = System.currentTimeMillis() - 46_000L
        Assistant.handleText("main aa raha hu", fromVoice = false); idle()
        assertNull("expired after 45 s", got)
    }

    @Test fun lockScheduleCanBeRemoved() {
        J1LockAct.appsOverride = listOf("Instagram" to "com.instagram.android", "YouTube" to "com.google.android.youtube")
        J1LockAct.schedule(app, "raat 10 se subah 7 tak instagram lock karo"); J1LockAct.schedule(app, "raat 11 se subah 6 tak youtube lock karo")
        assertEquals(2, J1LockAct.rules(app).size)
        assertEquals(listOf("Instagram"), J1LockAct.unschedule(app, "instagram")); assertEquals(listOf("com.google.android.youtube"), J1LockAct.rules(app).map { it.pkg })
        assertEquals(listOf("YouTube"), J1LockAct.unschedule(app, "")); assertTrue(J1LockAct.rules(app).isEmpty())
        J1LockAct.schedule(app, "raat 10 se subah 7 tak instagram lock karo")
        PhoneToggles.unscheduleLock(app, "instagram"); idle()
        assertTrue(J1LockAct.rules(app).isEmpty())
        assertTrue("${Assistant.log.takeLast(5).map { it.text }}", Assistant.log.takeLast(8).any { it.text.contains("Instagram ka lock schedule hata diya") })
    }

    @Test fun quickSettingsTilePlanner() {
        assertEquals(true, PhoneToggles.wantOn("wifi on karo")); assertEquals(false, PhoneToggles.wantOn("bluetooth band karo")); assertNull(PhoneToggles.wantOn("wifi settings kholo"))
        assertEquals(true, PhoneToggles.wantOn("वाईफाई चालू करो")); assertEquals(false, PhoneToggles.wantOn("hotspot off kar do"))
        val s = PhoneSense.Screen("com.android.systemui", listOf(PhoneSense.Cand("Internet, Jio 4G"), PhoneSense.Cand("Bluetooth, Off"), PhoneSense.Cand("Wi‑Fi", state = "c"), PhoneSense.Cand("Airplane mode")))
        val bt = PhoneToggles.pickTile(s, PhoneToggles.TILES.getValue(PanelType.BLUETOOTH))!!; assertEquals(1, bt.index); assertEquals(false, bt.isOn)
        val wf = PhoneToggles.pickTile(s, PhoneToggles.TILES.getValue(PanelType.WIFI))!!; assertEquals(2, wf.index); assertEquals(true, wf.isOn)
        assertEquals(3, PhoneToggles.pickTile(s, PhoneToggles.TILES.getValue(PanelType.AIRPLANE))!!.index)
        assertNull(PhoneToggles.pickTile(s, PhoneToggles.TILES.getValue(PanelType.HOTSPOT)))
    }

    @Test fun versionAndNoNewPermissions() {
        assertTrue(AppVersion.CODE >= 75)   // v1.62 moved on (V162VoiceReplayTest checks the exact version)
        val g = java.io.File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
        val m = java.io.File("src/main/AndroidManifest.xml").readText()
        assertEquals("v1.61.2 permission set, unchanged", 42, Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(m).map { it.groupValues[1] }.toSet().size)
    }

    @Test fun backgroundLaunchIsHonest() {
        Actions.bgOverride = true
        val n0 = Assistant.log.size
        Actions.execute(Cmd.OpenApp("jarvisnotthere"), "x"); idle()
        Actions.bgOverride = true
        shadowOf(app.packageManager).addResolveInfoForIntent(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER),
            android.content.pm.ResolveInfo().apply { nonLocalizedLabel = "WhatsApp"; activityInfo = android.content.pm.ActivityInfo().apply { packageName = "com.whatsapp"; name = "com.whatsapp.Main"; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.whatsapp" } } })
        Actions.clearAppCache()
        Actions.execute(Cmd.OpenApp("whatsapp"), "whatsapp kholo"); idle()
        val said = Assistant.log.drop(n0).map { it.text }
        assertTrue("$said", said.any { it.contains("Screen Control on karo") && it.contains("WhatsApp") })
        assertFalse("$said", said.any { it == "WhatsApp khol raha hoon." })
    }
}
