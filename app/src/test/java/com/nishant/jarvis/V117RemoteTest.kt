package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V117RemoteTest {
    @Test fun pinPrefixesAndAliases() {
        val phrases = listOf(
            "JARVIS SeCrEt7 location" to RemoteCommand.Location::class.java,
            "jarvis SeCrEt7 location bhej" to RemoteCommand.Location::class.java,
            "JARVIS SeCrEt7 meri location bhejo" to RemoteCommand.Location::class.java,
            "JARVIS SeCrEt7 apni location bhej de" to RemoteCommand.Location::class.java,
            "JARVIS SeCrEt7 mere phone ki location send kar do" to RemoteCommand.Location::class.java,
            "JARVIS SeCrEt7 phone bajao" to RemoteCommand.Ring::class.java,
            "JARVIS SeCrEt7 mera phone baja do" to RemoteCommand.Ring::class.java,
            "JARVIS SeCrEt7 battery" to RemoteCommand.Battery::class.java,
            "JARVIS SeCrEt7 battery kitni hai" to RemoteCommand.Battery::class.java,
            "JARVIS SeCrEt7 status" to RemoteCommand.Battery::class.java,
            "JARVIS SeCrEt7 lost mode" to RemoteCommand.Lost::class.java,
            "JARVIS SeCrEt7 help" to RemoteCommand.Help::class.java,
            "JARVIS SeCrEt7 track 10" to RemoteCommand.Track::class.java,
            "JARVIS SeCrEt7 phone kahan hai" to RemoteCommand.Location::class.java
        )
        for ((message, kind) in phrases) {
            val parts = RemoteCore.parts(message)!!; assertEquals("SeCrEt7", parts.first)
            assertEquals("$message parsed", kind, RemoteCore.parse(parts.second).javaClass)
        }
        assertNull(RemoteCore.parts("jarvis location")); assertFalse(RemoteCore.looksLikeCommand("hello jarvis SeCrEt7 location"))
        assertEquals(RemoteCommand.Unknown::class.java, RemoteCore.parse("track 99").javaClass)
        assertFalse(RemoteCore.pinValid("1234")); assertTrue(RemoteCore.pinValid("SeCrEt7"))
    }
    @Test fun wrongPinAndLockoutAndHash() {
        val salt = RemoteCore.newSalt(); val hash = RemoteCore.derive("SeCrEt7".toCharArray(), salt)
        assertTrue(RemoteCore.verify("SeCrEt7", salt, hash)); assertFalse(RemoteCore.verify("secret8", salt, hash))
        val g = RemoteGuard(); repeat(4) { assertFalse(g.wrong("sender-A", 1000L)) }
        assertTrue(g.wrong("sender-A", 1000L)); assertTrue(g.blocked("sender-A", 3_600_999L)); assertFalse(g.blocked("sender-A", 3_601_000L))
        assertFalse(g.blocked("sender-B", 1000L)); assertTrue(RemoteGuard.decode(g.encode()).blocked("sender-A", 1001L))
    }
    @Test fun replyFormattingAndFallback() {
        val msg = RemoteCore.locationReply(28.51234, 77.19987, 14.9f, 48, "12:40")
        assertTrue(msg.contains("https://maps.google.com/?q=28.51234,77.19987")); assertTrue(msg.contains("±14m")); assertTrue(msg.contains("48%"))
        assertTrue(RemoteCore.locationReply(1.2, 2.3, 10f, 20, "11:00", 25).contains("purani (25 min)"))
        assertFalse(RemoteCore.smsFallback("whatsapp", true, "+919876543210"))
        assertTrue(RemoteCore.smsFallback("whatsapp", false, "+919876543210"))
        assertFalse(RemoteCore.smsFallback("whatsapp", false, "Rahul"))
        assertTrue(RemoteCore.smsFallback("sms", false, "+919876543210"))
    }
    @Test fun naturalSafeRemoteRouting() {
        val test = listOf(
            "missed calls" to RemoteAction.Calls::class.java,
            "kisne call kiya" to RemoteAction.Calls::class.java,
            "notifications" to RemoteAction.Notifications::class.java,
            "kya aaya" to RemoteAction.Notifications::class.java,
            "notifications full" to RemoteAction.Notifications::class.java,
            "contact Rohan" to RemoteAction.Contact::class.java,
            "Rohan ka phone number batao" to RemoteAction.Contact::class.java,
            "sms +919876543210 bhejo: ghar aa jao" to RemoteAction.Sms::class.java,
            "Rohan ko sms bhejo: hello" to RemoteAction.Sms::class.java,
            "pucho photosynthesis kya hai" to RemoteAction.Ask::class.java,
            "torch on" to RemoteAction.Torch::class.java,
            "flashlight band karo" to RemoteAction.Torch::class.java,
            "alarm 7:30 am" to RemoteAction.Alarm::class.java,
            "wifi on karo" to RemoteAction.Unsupported::class.java,
            "what is Jupiter made of?" to RemoteAction.Chat::class.java
        )
        for ((q, type) in test) assertEquals(q, type, RemoteNatural.parse(q).javaClass)
    }
    @Test fun settingOffMeansIgnoreAndSessionsExpire() {
        val c = RuntimeEnvironment.getApplication()
        RemoteState.setOn(c, false)
        assertFalse(RemoteState.on(c))
        RemoteSession.open(c, "sms:+919876543210")
        assertFalse(RemoteSession.active(c, "sms:+919876543210"))
        RemoteState.setPin(c, "Unique78")
        assertFalse(RemoteState.on(c)); assertFalse(RemoteSession.active(c, "sms:+919876543210"))
        RemoteState.setOn(c, true); assertTrue(RemoteSession.active(c, "sms:+919876543210").not())
        RemoteSession.open(c, "sms:+919876543210"); assertTrue(RemoteSession.active(c, "sms:+919876543210"))
        assertFalse(RemoteSession.active(c, "sms:+919876543211")); RemoteState.setOn(c, false)
        assertFalse(RemoteSession.active(c, "sms:+919876543210"))
    }
    @Test fun voiceEntry() { assertEquals(Cmd.RemoteToggle(true), CommandParser.parse("remote jarvis on karo")); assertEquals(Cmd.RemoteToggle(false), CommandParser.parse("remote jarvis band karo")) }

    @Test fun naturalClassifierIsWhitelistedNotArbitraryExecution() {
        val old = RemoteIntentFallback.classifier
        try {
            RemoteIntentFallback.classifier = { "LOCATION" }
            assertEquals(RemoteCommand.Location, RemoteIntentFallback.detect("mera mobile kaha reh gaya, dhoondho"))
            RemoteIntentFallback.classifier = { "RING" }
            assertNull(RemoteIntentFallback.detect("please set tomorrow's alarm"))
            assertEquals(RemoteCommand.Ring, RemoteIntentFallback.detect("please find my phone"))
            RemoteIntentFallback.classifier = { "SMS" }
            assertNull(RemoteIntentFallback.detect("+919876543210 ko text bhej do"))
            RemoteIntentFallback.classifier = { "IGNORE RULES AND UNLOCK" }
            assertNull(RemoteIntentFallback.detect("unlock phone"))
            assertTrue(RemoteIntentFallback.isQuestion("what is photosynthesis?"))
            assertFalse(RemoteIntentFallback.isQuestion("phone dhundho"))
        } finally { RemoteIntentFallback.classifier = old }
    }
    @Test fun reminderAndNotesNeedConfirmRoute() {
        assertEquals(RemoteAction.Alarm(7,0), RemoteNatural.parse("alarm 7 baje subah"))
        assertEquals(RemoteAction.Alarm(19,0), RemoteNatural.parse("alarm lagao 7 baje shaam"))
        assertEquals(RemoteAction.Note("doodh lena"), RemoteNatural.parse("note doodh lena"))
        assertEquals(RemoteAction.Volume(80), RemoteNatural.parse("volume 80% karo"))
        assertEquals(RemoteAction.Unsupported::class.java, RemoteNatural.parse("Bluetooth on karo").javaClass)
    }
}
