package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.61 smart phone control (JARVIS): verify → retry → fallback chain, stuck detection, step cap, safety, no new permissions. */
class V161SmartTest {
    private fun c(label: String, id: String = "", x: Int = 100, y: Int = 200, editable: Boolean = false, state: String = "") = PhoneSense.Cand(label, id, true, x, y, editable, false, state)
    private fun scr(vararg l: PhoneSense.Cand, pkg: String = "com.app") = PhoneSense.Screen(pkg, l.toList())

    /** A fake phone: a list of screens; each action decides which screen comes next. Records every move. */
    private class Fake(var cur: PhoneSense.Screen?) : PhoneSense.Hands {
        val moves = ArrayList<String>()
        var onNode: (PhoneSense.Pick) -> PhoneSense.Screen? = { cur }
        var onPoint: (Int, Int) -> PhoneSense.Screen? = { _, _ -> cur }
        var scrolls: MutableList<PhoneSense.Screen> = ArrayList()
        var visionPt: Pair<Int, Int>? = null
        var typed: (String, Boolean) -> PhoneSense.Screen? = { _, _ -> cur }
        var nodeResult = true
        override fun screen() = cur
        override fun tapNode(p: PhoneSense.Pick, long: Boolean): Boolean { moves.add("node:${p.cand.label}"); cur = onNode(p); return nodeResult }
        override fun tapPoint(x: Int, y: Int, long: Boolean): Boolean { moves.add("xy:$x,$y"); cur = onPoint(x, y); return true }
        override fun scroll(down: Boolean): Boolean { moves.add(if (down) "scroll:down" else "scroll:up"); if (scrolls.isEmpty()) return true; cur = scrolls.removeAt(0); return true }
        override fun typeText(text: String, replace: Boolean): Boolean { moves.add("type:$replace"); cur = typed(text, replace); return true }
        override fun focusBox(): Boolean { moves.add("focus"); return true }
        override fun back(): Boolean { moves.add("back"); return true }
        override fun reopen(pkg: String): Boolean { moves.add("reopen:$pkg"); return true }
        override fun vision(want: String, s: PhoneSense.Screen): Pair<Int, Int>? { moves.add("vision"); return visionPt }
        override fun pause(ms: Long) {}
    }

    // ------------------------------------------------------------ fallback chain ordering
    @Test fun tierOrderIsElementFuzzyScrollCoordVision() {
        assertEquals(listOf(PhoneSense.Tier.EXACT, PhoneSense.Tier.FUZZY, PhoneSense.Tier.SCROLL, PhoneSense.Tier.COORD, PhoneSense.Tier.VISION), PhoneSense.ORDER)
    }
    @Test fun exactBeatsFuzzyAndMatchesIdAndDesc() {
        val s = scr(c("Subscribed"), c("Subscribe"))
        assertEquals("Subscribe", PhoneSense.find("subscribe", s)!!.cand.label)
        assertEquals(PhoneSense.Tier.EXACT, PhoneSense.find("SUBSCRIBE", s)!!.tier)
        val byId = scr(c("", id = "com.app:id/search_button"))
        assertEquals(PhoneSense.Tier.EXACT, PhoneSense.exact("search button", byId)!!.tier)
    }
    @Test fun fuzzyHindiEnglishTypos() {
        assertEquals(PhoneSense.Tier.FUZZY, PhoneSense.find("setings", scr(c("Settings")))!!.tier)
        assertNotNull(PhoneSense.find("khojo", scr(c("Search"))))                 // Hinglish word → English button
        assertNotNull(PhoneSense.find("सेटिंग्स", scr(c("Settings"))))            // Devanagari ask, English label
        assertNull(PhoneSense.find("camera", scr(c("Settings"), c("Profile"))))
    }
    @Test fun visionReplyParsing() {
        assertEquals(540 to 1200, PhoneSense.parseVisionPoint("{\"x\":500,\"y\":500}", 1080, 2400))
        assertEquals(540 to 1200, PhoneSense.parseVisionPoint("```json\n{\"box_2d\":[400,400,600,600]}\n```", 1080, 2400))
        assertNull(PhoneSense.parseVisionPoint("{\"none\":true}", 1080, 2400))
        assertNull(PhoneSense.parseVisionPoint("no idea", 1080, 2400))
        assertNull(PhoneSense.parseVisionPoint("{\"x\":1500,\"y\":20}", 1080, 2400))
    }

    // ------------------------------------------------------------ verify + retry
    @Test fun verifiedTapStopsAtFirstTier() {
        val home = scr(c("Settings"), c("Profile")); val next = scr(c("Wi-Fi"), c("Bluetooth"), pkg = "com.android.settings")
        val f = Fake(home).apply { onNode = { next } }
        val o = PhoneSense.tap(f, "settings")
        assertTrue(o.ok); assertEquals(PhoneSense.Tier.EXACT, o.tier); assertEquals(listOf("node:Settings"), f.moves); assertEquals(1, o.tries)
    }
    @Test fun noChangeRetriesOnceThenCoordinateFallback() {
        val home = scr(c("Play", x = 300, y = 900)); val playing = scr(c("Pause", x = 300, y = 900))
        val f = Fake(home).apply { onPoint = { _, _ -> playing } }   // click action does nothing; a real finger tap works
        val o = PhoneSense.tap(f, "play")
        assertTrue(o.ok); assertEquals(PhoneSense.Tier.COORD, o.tier)
        assertEquals(listOf("node:Play", "node:Play", "xy:300,900"), f.moves)
    }
    @Test fun notOnScreenScrollsAndFinds() {
        val top = scr(c("A"), c("B")); val down1 = scr(c("C"), c("D")); val down2 = scr(c("E"), c("Logout")); val after = scr(c("Bye"))
        val f = Fake(top).apply { scrolls = mutableListOf(down1, down2); onNode = { after } }
        val o = PhoneSense.tap(f, "logout")
        assertTrue(o.ok); assertEquals(PhoneSense.Tier.SCROLL, o.tier)
        assertEquals(listOf("scroll:down", "scroll:down", "node:Logout"), f.moves)
    }
    @Test fun visionIsLastAndOnlyWhenNothingElse() {
        val s = scr(c("Feed")); val after = scr(c("Reel"))
        val f = Fake(s).apply { visionPt = 10 to 20; onPoint = { _, _ -> after } }
        val o = PhoneSense.tap(f, "camera icon")
        assertTrue(o.ok); assertEquals(PhoneSense.Tier.VISION, o.tier)
        assertEquals("vision", f.moves.dropLast(1).last()); assertEquals("xy:10,20", f.moves.last())
        assertTrue(f.moves.indexOf("vision") > f.moves.indexOf("scroll:down"))
    }
    @Test fun nothingWorksSaysWhatBlockedIt() {
        val f = Fake(scr(c("Feed")))
        val o = PhoneSense.tap(f, "camera icon")
        assertFalse(o.ok); assertEquals(PhoneSense.Why.NOT_FOUND, o.why)
        assertTrue(o.line!!.contains("camera icon")); assertTrue(o.line!!.length < 120)
        val dead = Fake(scr(c("Play", x = 5, y = 5)))
        val o2 = PhoneSense.tap(dead, "play")
        assertFalse(o2.ok); assertTrue(o2.line!!.isNotBlank())
        assertNull(PhoneSense.tap(Fake(null), "x").tier); assertEquals(PhoneSense.Why.NO_SCREEN, PhoneSense.tap(Fake(null), "x").why)
    }
    @Test fun typeVerifiesTextLandedAndRetriesOnce() {
        val box = scr(c("Search", editable = true))
        val f = Fake(box).apply { typed = { t, replace -> if (replace) scr(c(t, editable = true)) else box } }
        val o = PhoneSense.type(f, "mumbai")
        assertTrue(o.ok); assertEquals(listOf("type:false", "focus", "type:true"), f.moves)
        val never = Fake(box)
        assertFalse(PhoneSense.type(never, "mumbai").ok)
    }

    // ------------------------------------------------------------ safety (existing tiers stay; fallbacks never escalate)
    @Test fun fallbackNeverTapsRiskyButtonForHarmlessAsk() {
        assertTrue(PhoneSense.risky("Send")); assertTrue(PhoneSense.risky("Pay now")); assertTrue(PhoneSense.risky("Delete")); assertTrue(PhoneSense.risky("भेजें"))
        assertFalse(PhoneSense.risky("Settings"))
        val f = Fake(scr(c("Send")))
        val o = PhoneSense.tap(f, "sen")
        assertFalse(o.ok); assertEquals(PhoneSense.Why.RISKY, o.why); assertTrue(f.moves.isEmpty())
        assertTrue(f.moves.none { it == "vision" })
    }
    @Test fun riskyTapHeAskedForIsNeverRetried() {
        val s = scr(c("Send", x = 1, y = 1))
        val f = Fake(s)   // nothing changes after send
        val o = PhoneSense.tap(f, "send")
        assertFalse(o.ok)
        assertEquals(1, f.moves.count { it == "node:Send" })     // no double send
        assertEquals(1, f.moves.count { it.startsWith("xy:") })  // the alternative route once, no retry
        assertTrue(f.moves.none { it == "vision" })
    }

    // ------------------------------------------------------------ step history, stuck, cap
    @Test fun stuckDetection() {
        val m = PhoneSense.Memory()
        m.add("a", 1, false); m.add("b", 1, false); assertFalse(m.stuck())
        m.add("c", 1, false); assertTrue(m.stuck())
        m.add("d", 2, true); assertFalse(m.stuck())
        val m2 = PhoneSense.Memory(); m2.add("a", 1, false); m2.add("b", 2, false); m2.add("c", 3, false); assertFalse(m2.stuck())
    }
    @Test fun historyStopsLoops() {
        val m = PhoneSense.Memory(); m.add("node:play", 7, false)
        assertTrue(m.triedAndFailed("node:play", 7)); assertFalse(m.triedAndFailed("node:play", 8))
        val s = scr(c("Play", x = -1, y = -1)); val f = Fake(s)
        val mem = PhoneSense.Memory().apply { add("node:play", s.sig, false) }
        PhoneSense.tap(f, "play", mem = mem)
        assertTrue(f.moves.none { it == "node:Play" })   // the same failed tap on the same screen is not repeated
    }
    @Test fun stepCapStopsEverything() {
        val m = PhoneSense.Memory()
        repeat(PhoneSense.MAX_STEPS) { m.add("x$it", it, true) }
        assertTrue(m.capped())
        val f = Fake(scr(c("Settings")))
        val o = PhoneSense.tap(f, "settings", mem = m)
        assertFalse(o.ok); assertEquals(PhoneSense.Why.CAP, o.why); assertTrue(f.moves.isEmpty())
        assertEquals(PhoneSense.Why.CAP, PhoneSense.type(f, "hi", m).why)
        assertNull(PhoneSense.recovery(emptySet(), "com.app", m))
    }
    @Test fun stuckScreenEndsTheTap() {
        val s = scr(c("Next", x = 10, y = 10))
        val mem = PhoneSense.Memory().apply { add("other", s.sig, false) }
        val f = Fake(s)
        val o = PhoneSense.tap(f, "next", mem = mem)
        assertFalse(o.ok); assertEquals(PhoneSense.Why.STUCK, o.why)
        assertTrue(f.moves.size <= 3)
    }
    @Test fun chainRecoveryBackThenReopenEachOnce() {
        val m = PhoneSense.Memory()
        assertEquals(PhoneSense.Rec.BACK, PhoneSense.recovery(emptySet(), "com.app", m))
        assertEquals(PhoneSense.Rec.REOPEN, PhoneSense.recovery(setOf(PhoneSense.Rec.BACK), "com.app", m))
        assertNull(PhoneSense.recovery(setOf(PhoneSense.Rec.BACK), null, m))
        assertNull(PhoneSense.recovery(setOf(PhoneSense.Rec.BACK, PhoneSense.Rec.REOPEN), "com.app", m))
        assertTrue(PhoneSense.chainLine(2, "subscribe pe tap karo", "nahi mila").startsWith("Step 2"))
    }
    @Test fun verifyRules() {
        val a = scr(c("Home")); val b = scr(c("Chats"), pkg = "com.whatsapp")
        assertTrue(PhoneSense.verified(a, b)); assertFalse(PhoneSense.verified(a, a))
        assertTrue(PhoneSense.verified(a, b, expectPkg = "com.whatsapp")); assertFalse(PhoneSense.verified(a, a, expectPkg = "com.whatsapp"))
        assertTrue(PhoneSense.verified(a, scr(c("Home"), c("Liked")), expectText = "liked"))
        assertTrue(PhoneSense.verified(scr(c("Like", state = "")), scr(c("Like", state = "s"))))   // a toggle counts as a change
        assertFalse(PhoneSense.verified(a, null))
        assertTrue(PhoneSense.screenStep(Cmd.Tap("x"))); assertTrue(PhoneSense.screenStep(Cmd.OpenApp("x"))); assertFalse(PhoneSense.screenStep(Cmd.Torch(true)))
    }

    // ------------------------------------------------------------ house rules
    @Test fun noNewPermissions() {
        val f = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }
        val got = Regex("uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(f.readText()).map { it.groupValues[1] }.toSortedSet()
        val v1602 = sortedSetOf("android.permission.ACCESS_BACKGROUND_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_NETWORK_STATE", "android.permission.ACCESS_NOTIFICATION_POLICY", "android.permission.CALL_PHONE", "android.permission.CAMERA", "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_DATA_SYNC", "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK", "android.permission.FOREGROUND_SERVICE_MEDIA_PROCESSING", "android.permission.FOREGROUND_SERVICE_MICROPHONE", "android.permission.FOREGROUND_SERVICE_SPECIAL_USE", "android.permission.INTERNET", "android.permission.MANAGE_EXTERNAL_STORAGE", "android.permission.MODIFY_AUDIO_SETTINGS", "android.permission.POST_NOTIFICATIONS", "android.permission.QUERY_ALL_PACKAGES", "android.permission.READ_CALENDAR", "android.permission.READ_CALL_LOG", "android.permission.READ_CONTACTS", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.READ_MEDIA_AUDIO", "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", "android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.RECEIVE_SMS", "android.permission.RECORD_AUDIO", "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.SCHEDULE_EXACT_ALARM", "android.permission.SEND_SMS", "android.permission.SET_WALLPAPER", "android.permission.SYSTEM_ALERT_WINDOW", "android.permission.USE_BIOMETRIC", "android.permission.USE_EXACT_ALARM", "android.permission.USE_FULL_SCREEN_INTENT", "android.permission.VIBRATE", "android.permission.WAKE_LOCK", "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.WRITE_SETTINGS", "com.android.alarm.permission.SET_ALARM")
        assertEquals(v1602, got)
    }
    @Test fun noSecondAgentOrScreen() {
        val dir = listOf(File("src/main/java/com/nishant/jarvis"), File("app/src/main/java/com/nishant/jarvis")).first { it.exists() }
        val mine = dir.listFiles()!!.filter { it.name.startsWith("V161") }.map { it.name }.sorted()
        assertEquals(listOf("V1611Voice.kt", "V161Smart.kt", "V161SmartAndroid.kt"), mine)   // v1.61.1 hotfix: spoken = typed (pure helpers, no screen)
        mine.forEach { assertFalse(File(dir, it).readText().contains(": Activity()") || File(dir, it).readText().contains("AppCompatActivity")) }
        assertTrue(AppVersion.CODE >= 72); assertTrue(AppVersion.NAME >= "1.61")   /* v1.62 moved on */   // v1.61.1 hotfix keeps this green
    }
}
