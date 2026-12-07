package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vectors generated with the reference Python implementation (edge-tts 7.3.1 drm.generate_sec_ms_gec_v2). */
class EdgeTtsTest {
    @Test fun gecTokenMatchesReference() {
        assertEquals("52BC7A17B50DFEC9-28C4394775C8751CD2F6859C030C06DB1489ACAB3B3A7651831FC26895177ED6", EdgeTts.GecToken.generate(0.0))
        assertEquals("2CD23A2CA0B2595A-F3C846C370E05F9CC83ACC5F995C5F5D87A4D0F14CE8936A0F902E64099E38A2", EdgeTts.GecToken.generate(1700000000.0))
        assertEquals("D96E7FBD4DD2970E-90C3494324F333E9CAD6C2FBF64C010C4986898CB1299C3A2724A9E25C61EF8E", EdgeTts.GecToken.generate(1761400000.5))
        assertEquals("2D53AE79BABA1836-B8B1E1EB63A0281B58B809609078BF1D6D5147978D4835960D423F7C73F4B098", EdgeTts.GecToken.generate(1793000123.9))
        assertEquals("D6A193ABEFE26ADB-E062D89E5CD85ADAC860A7E2EF0EA0226CB8DDCEF0EEEFE661A30C82E5897674", EdgeTts.GecToken.generate(1761410000.0))
        assertEquals("3FD47531060852BA-8421D2C25DCD1A3D590DD13E90A6AD397C6458E21C297AA1F1CC8B62C34D8C89", EdgeTts.GecToken.generate(1761411234.0))
    }

    @Test fun ticksRoundToFiveMinutes() {
        assertEquals(EdgeTts.GecToken.ticks(1761409800.0 - 11644473600.0 % 300 + 300), EdgeTts.GecToken.ticks(1761409800.0 - 11644473600.0 % 300 + 599))
        assertTrue(EdgeTts.GecToken.ticks(1761410000.0) != EdgeTts.GecToken.ticks(1761410000.0 + 300))
        assertTrue(EdgeTts.GecToken.ticks(1761410000.0) % 3_000_000_000L == 0L)
    }

    @Test fun ssmlEscapesAndRate() {
        val s = EdgeTts.ssml("Tom & Jerry <3 \"hi\"", "hi-IN-MadhurNeural", EdgeTts.ratePct(0.95f), EdgeTts.pitchHz(0))
        assertTrue(s.contains("Tom &amp; Jerry &lt;3 &quot;hi&quot;"))
        assertTrue(s.contains("rate='-5%'"))
        assertEquals("+20%", EdgeTts.ratePct(1.2f))
        assertEquals("+0%", EdgeTts.ratePct(1.0f))
    }

    @Test fun parsesWordBoundaryMetadata() {
        val json = """{"Metadata":[{"Type":"WordBoundary","Data":{"Offset":1026250,"Duration":2368330,"text":{"Text":"Haan","Length":4,"BoundaryType":"WordBoundary"}}}]}"""
        val w = EdgeTts.parseMetadata(json)
        assertEquals(1, w.size)
        assertEquals(EdgeTts.Word(102, 236, "Haan"), w[0])
        assertTrue(EdgeTts.parseMetadata("""{"Metadata":[{"Type":"SessionEnd","Data":{"Offset":0}}]}""").isEmpty())
        assertTrue(EdgeTts.parseMetadata("garbage").isEmpty())
    }
}
