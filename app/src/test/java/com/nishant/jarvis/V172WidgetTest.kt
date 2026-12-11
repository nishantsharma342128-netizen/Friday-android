package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.72: pure half of the advanced home-screen widget ([KarenWidgetCore]) — no Android types. */
class V172WidgetTest {

    @Test fun transparencyMapsToAlpha() {
        assertEquals(255, KarenWidgetCore.alphaFor(0))
        assertEquals(0, KarenWidgetCore.alphaFor(100))
        assertEquals(128, KarenWidgetCore.alphaFor(50))
        assertEquals(255, KarenWidgetCore.alphaFor(-5))   // clamped
        assertEquals(0, KarenWidgetCore.alphaFor(140))    // clamped
        assertEquals((128 shl 24) or (KarenWidgetCore.Theme.DARK.rgb and 0xFFFFFF), KarenWidgetCore.bgArgb(KarenWidgetCore.Config(transparency = 50)))
    }

    @Test fun configNormalizes() {
        val c = KarenWidgetCore.Config(transparency = 250, radiusDp = 13, textSize = "huge", quick = listOf("MAUSAM", "mausam", "nope", "news", "score", "music", "torch"))
            .normalized()
        assertEquals(100, c.transparency)
        assertEquals(12, c.radiusDp)                       // nearest allowed radius
        assertEquals("medium", c.textSize)                 // unknown falls back
        assertEquals(listOf("mausam", "news", "score", "music"), c.quick)  // known, distinct, max 4
        // no quick buttons chosen = none shown (the "Quick buttons" switch is the separate on/off)
        assertEquals(emptyList<String>(), KarenWidgetCore.Config(quick = emptyList()).normalized().quick)
        assertEquals(KarenWidgetCore.DEFAULT_QUICK, KarenWidgetCore.Config().normalized().quick)
    }

    @Test fun prefsRoundTrip() {
        val c = KarenWidgetCore.Config(transparency = 40, theme = KarenWidgetCore.Theme.LIGHT, radiusDp = 20, textSize = "large",
            showAnswer = false, showQuick = true, showInfo = false, quick = listOf("news", "torch"))
        val back = KarenWidgetCore.fromMap(7, KarenWidgetCore.toMap(7, c))
        assertEquals(c.normalized(), back)
        assertEquals(KarenWidgetCore.Config(), KarenWidgetCore.fromMap(7, emptyMap()))
        // another widget's keys never leak in
        assertEquals(KarenWidgetCore.Config(), KarenWidgetCore.fromMap(8, KarenWidgetCore.toMap(7, c)))
    }

    @Test fun sizeClasses() {
        assertEquals(KarenWidgetCore.Size.MINI, KarenWidgetCore.sizeOf(80, 60))
        assertEquals(KarenWidgetCore.Size.ROW, KarenWidgetCore.sizeOf(250, 60))
        assertEquals(KarenWidgetCore.Size.FULL, KarenWidgetCore.sizeOf(250, 180))
        assertEquals(KarenWidgetCore.Size.FULL, KarenWidgetCore.sizeOf(0, 0))
        assertEquals(0, KarenWidgetCore.quickSlots(KarenWidgetCore.Size.MINI, 80))
        assertEquals(2, KarenWidgetCore.quickSlots(KarenWidgetCore.Size.ROW, 180))
        assertEquals(3, KarenWidgetCore.quickSlots(KarenWidgetCore.Size.ROW, 250))
        assertEquals(4, KarenWidgetCore.quickSlots(KarenWidgetCore.Size.ROW, 320))
        assertEquals(3, KarenWidgetCore.quickSlots(KarenWidgetCore.Size.FULL, 180))
        assertEquals(4, KarenWidgetCore.quickSlots(KarenWidgetCore.Size.FULL, 320))
    }

    @Test fun answerTextIsShortAndClean() {
        assertEquals("Jawan ki rating 7.1 hai", KarenWidgetCore.widgetText("**Jawan** ki rating [7.1](https://example.com) hai"))
        assertTrue(KarenWidgetCore.widgetText("x".repeat(500)).length <= 220)
        assertTrue(KarenWidgetCore.widgetText("x".repeat(500)).endsWith("…"))
        assertTrue(KarenWidgetCore.isAnswer("KAREN", "hello"))
        assertFalse(KarenWidgetCore.isAnswer("YOU", "hello"))
        assertFalse(KarenWidgetCore.isAnswer("SYS", "hello"))
        assertFalse(KarenWidgetCore.isAnswer("KAREN", "  "))
    }

    @Test fun infoLine() {
        assertTrue(KarenWidgetCore.infoLine("Delhi 24°", "5 headlines").startsWith("🌤 Delhi 24°"))
        assertTrue(KarenWidgetCore.infoLine(null, null).contains("Mausam"))
    }

    @Test fun widgetCommandKinds() {
        assertEquals(KarenWidgetCore.Kind.WEATHER, KarenWidgetCore.kindOf("aaj ka mausam batao"))
        assertEquals(KarenWidgetCore.Kind.NEWS, KarenWidgetCore.kindOf("aaj ki news batao"))
        assertEquals(KarenWidgetCore.Kind.CRICKET, KarenWidgetCore.kindOf("live score batao"))
        assertEquals(KarenWidgetCore.Kind.MUSIC, KarenWidgetCore.kindOf("mera mix chalao"))
        assertEquals(KarenWidgetCore.Kind.MOVIE_INFO, KarenWidgetCore.kindOf("Jawan movie ki rating kya hai"))
        assertEquals(KarenWidgetCore.Kind.OTHER, KarenWidgetCore.kindOf("torch on karo"))
        assertEquals(KarenWidgetCore.Kind.OTHER, KarenWidgetCore.kindOf(""))
    }

    @Test fun ottOnlyKeepsOfficialOpenTargets() {
        val plan = listOf(
            MovieCore.Target.Open(MovieCore.Platform.NETFLIX, "https://www.netflix.com/title/1", null),
            MovieCore.Target.YouTubeEmbed("abc"),
        )
        val filtered = KarenWidgetCore.ottOnly(plan)
        assertEquals(1, filtered.size)
        assertTrue(filtered.first() is MovieCore.Target.Open)
    }

    @Test fun overlayLifecycle() {
        assertTrue(KarenWidgetCore.shouldClose(idle = true, answered = true, listenEnded = false, heard = false))
        assertTrue(KarenWidgetCore.shouldClose(idle = true, answered = false, listenEnded = true, heard = false))
        assertFalse(KarenWidgetCore.shouldClose(idle = false, answered = true, listenEnded = true, heard = true))
        assertFalse(KarenWidgetCore.shouldClose(idle = true, answered = false, listenEnded = true, heard = true))
        assertEquals(KarenWidgetCore.MicStep.LISTEN, KarenWidgetCore.micStep(granted = true, askedBefore = false, canAskAgain = false))
        assertEquals(KarenWidgetCore.MicStep.ASK, KarenWidgetCore.micStep(granted = false, askedBefore = false, canAskAgain = false))
        assertEquals(KarenWidgetCore.MicStep.ASK, KarenWidgetCore.micStep(granted = false, askedBefore = true, canAskAgain = true))
        assertEquals(KarenWidgetCore.MicStep.SETTINGS, KarenWidgetCore.micStep(granted = false, askedBefore = true, canAskAgain = false))
    }
}
