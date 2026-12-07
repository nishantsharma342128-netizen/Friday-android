package com.nishant.jarvis

import android.media.AudioDeviceInfo
import org.junit.Assert.*
import org.junit.Test

/** v2.2 wake-word chips + Bluetooth earbuds route policy (pure parts). */
class WakeChipsTest {
    @Test fun heyGoogleOpensIshaWithTheCommand() {
        assertEquals("open edith", WakeChips.heyGoogleRest("hey google open edith"))
        assertEquals("", WakeChips.heyGoogleRest("hey google"))            // bare wake → listen for one command
        assertEquals("kal ka mausam", WakeChips.heyGoogleRest("ok google kal ka mausam"))
        assertEquals("", WakeChips.heyGoogleRest("hey gogle"))              // recognizer spelling
    }

    @Test fun notHeyGoogle() {
        assertNull(WakeChips.heyGoogleRest("google kholo"))                 // no lead word: Google's own job
        assertNull(WakeChips.heyGoogleRest("isha hey google"))
        assertNull(WakeChips.heyGoogleRest("hey friday"))
        assertNull(WakeChips.heyGoogleRest("hey"))
        assertNull(WakeChips.heyGoogleRest(""))
    }

    @Test fun matchNeedsTheChipOn() {
        val c = listOf("hey google open isha")
        assertNull(WakeChips.match(c, setOf(WakeChips.ISHA)))              // chip off → nothing
        val h = WakeChips.match(c, setOf(WakeChips.ISHA, WakeChips.HEY_GOOGLE))!!
        assertEquals(Persona.EDITH, h.persona)                             // ISHA, the only assistant
        assertTrue(h.rest.isNotEmpty())
        assertNull(WakeChips.match(listOf("torch on karo"), setOf(WakeChips.HEY_GOOGLE)))
    }

    @Test fun chipsListLocksIsha() {
        assertTrue(WakeChips.CHIPS.first { it.id == WakeChips.ISHA }.locked)
        assertFalse(WakeChips.CHIPS.first { it.id == WakeChips.HEY_GOOGLE }.locked)
    }

    @Test fun earbudsPreferHeadsetOverPhone() {
        val sco = AudioDeviceInfo.TYPE_BLUETOOTH_SCO; val a2dp = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        val spk = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        assertNull(BtEarbudRoute.preferred(listOf(spk to "Phone")))
        assertEquals(a2dp to "Buds", BtEarbudRoute.preferred(listOf(spk to "Phone", a2dp to "Buds")))
        assertEquals(sco to "Neckband", BtEarbudRoute.preferred(listOf(a2dp to "Buds", sco to "Neckband")))
    }

    @Test fun routeFollowsListening() {
        assertEquals(true, BtEarbudRoute.wantsRoute(JState.LISTENING))
        assertEquals(false, BtEarbudRoute.wantsRoute(JState.IDLE))
        assertEquals(false, BtEarbudRoute.wantsRoute(JState.WAKE))
        assertNull(BtEarbudRoute.wantsRoute(JState.SPEAKING))
    }
}
