package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Logo3DTest {
    private fun res(n: String) = javaClass.classLoader!!.getResource("logos/$n")!!.readText()

    @Test fun detectsLogosBrandsAndEmoji() {
        assertEquals(Logo3D.Kind.Brand("whatsapp", "whatsapp"), Logo3D.detect("WhatsApp logo"))
        assertEquals("whatsapp", (Logo3D.detect("whatsapp ka logo 3d mein banao") as Logo3D.Kind.Brand).slug)
        assertEquals("youtube", (Logo3D.detect("YouTube logo") as Logo3D.Kind.Brand).slug)
        assertEquals("instagram", (Logo3D.detect("insta logo") as Logo3D.Kind.Brand).slug)
        assertEquals(Logo3D.Kind.Emoji("1f525"), Logo3D.detect("🔥"))
        assertEquals(Logo3D.Kind.Emoji("1f44d"), Logo3D.detect("thumbs up emoji"))
        assertEquals(Logo3D.Kind.Emoji("2764"), Logo3D.detect("❤️ ka 3d"))
        assertTrue(Logo3D.detect("JARVIS channel logo") is Logo3D.Kind.Generic)
        assertNull(Logo3D.detect("red sports car"))
        assertNull(Logo3D.detect("iPhone 15"))
        assertNull(Logo3D.detect("gaming chair"))
        assertEquals("dotnet", Logo3D.slug(".NET")); assertEquals("cplusplus", Logo3D.slug("C++"))
    }

    @Test fun svgCleaning() {
        assertNotNull(Logo3D.cleanSvg("Sure!\n```svg\n<svg viewBox=\"0 0 10 10\"><circle cx=\"5\" cy=\"5\" r=\"4\" fill=\"#f00\"/></svg>\n```"))
        assertNull(Logo3D.cleanSvg("<svg><script>alert(1)</script><path d=\"M0 0\"/></svg>"))
        assertNull(Logo3D.cleanSvg("no svg here"))
        assertNull(Logo3D.cleanSvg("<svg viewBox=\"0 0 1 1\"></svg>"))
    }

    @Test fun brandSpecsUseRealShapesAndColours() {
        val out = File("build/spec3d").apply { mkdirs() }
        val wa = Logo3D.brandSpec("whatsapp", "WhatsApp logo", res("whatsapp.svg"), null)
        assertEquals("rounded", wa.getJSONObject("tile").getString("shape")); assertEquals("#25d366", wa.getJSONObject("tile").getString("color"))
        assertEquals("#ffffff", wa.getJSONArray("layers").getJSONObject(0).getString("color"))
        val yt = Logo3D.brandSpec("youtube", "YouTube logo", res("youtube.svg"), null)
        assertEquals(2, yt.getJSONArray("layers").length())   // red body + white play triangle
        val ig = Logo3D.brandSpec("instagram", "Instagram logo", res("instagram.svg"), null)
        assertEquals(5, ig.getJSONObject("tile").getJSONArray("gradient").length())
        val unknown = Logo3D.brandSpec("someco", "SomeCo logo", res("whatsapp.svg"), "#FFEE00")
        assertEquals("#111111", unknown.getJSONArray("layers").getJSONObject(0).getString("color"))  // dark glyph on a light tile
        val fire = Logo3D.emojiSpec("1f525", "fire emoji", res("1f525.svg"))
        for ((n, s) in listOf("whatsapp_logo" to wa, "youtube_logo" to yt, "instagram_logo" to ig, "fire_emoji" to fire)) File(out, "logo_$n.json").writeText(s.toString(1))
    }
}
