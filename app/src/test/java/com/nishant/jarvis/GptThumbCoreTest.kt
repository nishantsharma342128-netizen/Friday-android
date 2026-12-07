package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.48.1 ✨ pure half: his ChatGPT prompt builder (every chip combo), the Kaggle scene prompt, the headline guard, the 1.5x cap. */
class GptThumbCoreTest {
    private val TITLE = "how to choose first coding language"

    private fun subsets(): List<Set<GEmotion>> = (1 until (1 shl GEmotion.values().size)).map { m -> GEmotion.values().filterIndexed { i, _ -> m and (1 shl i) != 0 }.toSet() }

    @Test fun everyChipComboFillsHisTemplate() {
        var n = 0
        for (c in GContent.values()) for (st in GStyle.values()) for (f in GFormat.values()) for (face in listOf(true, false)) for (emo in subsets()) {
            val r = GptThumbReq(TITLE, GptPrompt.DEFAULT_AUDIENCE, c, emo, st, f, face)
            val p = GptPrompt.build(r); n++
            val ctx = "$c $st $f face=$face $emo"
            // his structure, his words, in his order
            val order = listOf("Create a high-converting", "Title -: $TITLE ( rewrite in a engaging way. With Audience attention-grabbing title)", "Target Audience: ${GptPrompt.DEFAULT_AUDIENCE}",
                "Content Type: ${c.text}", "Emotion: ", "Style: ${st.label}", "Include Human Face: ${if (face) "yes" else "no"}",
                "Analyze the information and generate the best", "Create one powerful headline maximum 5 words and one detailed AI image generation prompt",
                "mobile-friendly, attention-grabbing, high CTR, visually clean, professional, and include clear space for the headline text.")
            var at = -1
            for (o in order) { val i = p.indexOf(o, at + 1); assertTrue("$ctx missing/out of order: $o\n$p", i > at); at = i }
            val emoLine = p.lines().first { it.startsWith("Emotion: ") }
            assertEquals(ctx, "Emotion: " + GEmotion.values().filter { it in emo }.joinToString(" / ") { it.label }, emoLine)
            // ChatGPT must draw the final image and spell the headline exactly
            assertTrue(ctx, p.contains("directly generate the final ${f.ratio} ${f.thing} image yourself"))
            assertTrue(ctx, p.contains("spelled exactly"))
            // face lines only when Yes, with the expression of the first ticked emotion
            val faceLines = listOf("Also make this photo clear and matching with the thumbnail", "Use this photo for thumbnail. Change the pose according",
                "change the clothes and edit the photo face will same just enhance photo. Use expression accordingly.")
            for (l in faceLines) assertEquals("$ctx '$l'", face, p.contains(l))
            if (face) assertTrue(ctx, p.trimEnd().endsWith(GEmotion.values().filter { it in emo }.joinToString(" + ") { it.expression } + " expression"))
            // 9:16 Reel cover vs 16:9 YouTube thumbnail — never both
            if (f == GFormat.REEL) { assertTrue(ctx, p.startsWith("Create a high-converting Instagram Reel cover") && p.contains("optimized for a 9:16 Instagram Reel cover")); assertFalse(ctx, p.contains("16:9") || p.contains("YouTube")) }
            else { assertTrue(ctx, p.startsWith("Create a high-converting YouTube thumbnail") && p.contains("optimized for a 16:9 YouTube thumbnail")); assertFalse(ctx, p.contains("9:16") || p.contains("Reel")) }
            assertFalse(ctx, p.contains("[") || p.contains("]"))    // no unfilled [a / b] slots left
        }
        assertEquals(4 * 4 * 2 * 2 * 15, n)
    }

    @Test fun expressionsAndDefaults() {
        val curious = GptPrompt.build(GptThumbReq(TITLE, emotions = setOf(GEmotion.CURIOSITY)))
        assertTrue(curious.trimEnd().endsWith("Thinking expression"))
        assertTrue(GptPrompt.build(GptThumbReq(TITLE, emotions = setOf(GEmotion.SHOCK))).trimEnd().endsWith("Shocked expression"))
        // nothing ticked → Curiosity; blank audience → his default
        val d = GptPrompt.build(GptThumbReq(TITLE, audience = " ", emotions = emptySet()))
        assertTrue(d.contains("Emotion: Curiosity\n") && d.contains("Target Audience: ${GptPrompt.DEFAULT_AUDIENCE}"))
        assertTrue(GptPrompt.build(GptThumbReq(TITLE, face = false)).contains("No human face"))
    }

    @Test fun kagglePromptHasTheSceneButNoText() {
        for (f in GFormat.values()) for (st in GStyle.values()) for (e in GEmotion.values()) {
            val k = GptPrompt.kaggle(GptThumbReq(TITLE, emotions = setOf(e), style = st, format = f))
            assertTrue(k, k.startsWith("Keep the same person and exactly the same face."))
            assertTrue(k, k.contains(e.kaggle) && k.contains("smartphone that shows colourful code") && k.contains("room") && k.contains("No text, no letters"))
            assertFalse("the title never goes to the image model: $k", k.lowercase().contains("coding language"))
            assertTrue(k, k.all { it.code < 128 })    // plain English for the free model
        }
        assertTrue(GptPrompt.kaggle(GptThumbReq(TITLE, emotions = setOf(GEmotion.CURIOSITY))).contains("thinking"))
    }

    @Test fun localHeadlineAndPoints() {
        assertEquals(listOf("CHOOSE", "FIRST", "CODING", "LANGUAGE"), GptPrompt.localHeadline(TITLE))
        assertEquals(listOf("HOW", "TO", "LEARN", "PYTHON"), GptPrompt.localHeadline("how to learn python"))
        assertEquals(listOf("PYTHON", "YA", "JAVA?"), GptPrompt.localHeadline("  Python ya Java? "))
        assertTrue(GptPrompt.localHeadline("   ").isEmpty())
        assertEquals(listOf("Beginner friendly", "Easy to learn", "Huge community"), GptPrompt.points("✅ Beginner friendly, Easy to learn\n• Huge community, extra one"))
    }

    @Test fun headlineGuardRejectsTranscriptGarbage() {
        val bad = "YAWN TO FIRSE TOGUN"
        assertFalse(HeadlineGuard.matchesTitle(bad, TITLE))
        assertFalse(HeadlineGuard.matchesTitle("yawn firse togun", "Phone se app kaise banaye"))
        // garbage never reaches the thumbnail: with a title the title wins, without one → null (ask him)
        assertEquals(TITLE, HeadlineGuard.pick(null, TITLE, listOf(bad)))
        assertNull(HeadlineGuard.pick(null, null, listOf(bad)))
        assertNull(HeadlineGuard.pick("  ", "", listOf(bad, "FIRST CODING LANGUAGE")))
        // a real hook made of the title's words is allowed (it is punchier than the full title)
        assertTrue(HeadlineGuard.matchesTitle("FIRST CODING LANGUAGE", TITLE))
        assertTrue(HeadlineGuard.matchesTitle("Choose Coding Language?", TITLE))
        assertEquals("FIRST CODING LANGUAGE", HeadlineGuard.pick(null, TITLE, listOf(bad, "FIRST CODING LANGUAGE")))
        // what he typed always wins
        assertEquals("5 MIN ME APP", HeadlineGuard.pick("5 MIN ME APP", TITLE, listOf(bad)))
        // junk-only input is not a headline
        assertNull(HeadlineGuard.clean("!!! ... ##"))
        assertNull(HeadlineGuard.clean("a b c"))
        assertNull(HeadlineGuard.clean((1..20).joinToString(" ") { "word$it" }))
    }

    @Test fun smallFaceIsNeverStretchedPast1_5x() {
        val m: (String, Float) -> Float = { s, size -> s.length * size * 0.5f }
        val hook = HookWords.pick("FIRST CODING LANGUAGE")
        val small = TBox(0.44f, 0.30f, 0.56f, 0.36f)   // face = 6% of a 1080x1920 frame's height
        for (size in ThumbSize.values()) for (v in ThumbVariant.values()) {
            val free = ThumbLayout.plan(size, v, 1080, 1920, small, hook, m)
            val capped = ThumbLayout.plan(size, v, 1080, 1920, small, hook, m, maxUpscale = 1.5f)
            val sFree = free.subject.w / 1080f; val sCap = capped.subject.w / 1080f
            assertTrue("$size $v capped scale $sCap", sCap <= 1.5f + 1e-3f)
            assertTrue("$size $v free $sFree", sFree >= sCap - 1e-3f)
            capped.faceSafe?.let { fs -> assertFalse("$size $v text on face", capped.textBox.intersects(fs)) }
        }
        // a big face is untouched by the cap
        val big = TBox(0.30f, 0.20f, 0.70f, 0.42f)
        val a = ThumbLayout.plan(ThumbSize.SHORT, ThumbVariant.A, 1080, 1920, big, hook, m)
        val b = ThumbLayout.plan(ThumbSize.SHORT, ThumbVariant.A, 1080, 1920, big, hook, m, maxUpscale = 1.5f)
        assertEquals(a.subject, b.subject)
    }

    @Test fun biggerSharpFaceWinsWhenAsked() {
        val tiny = FrameStats(1000, TBox(0.45f, 0.30f, 0.55f, 0.36f), 0.6f, 100f, 0.8f, 0.55f, 0.3f)
        val bigF = FrameStats(5000, TBox(0.30f, 0.20f, 0.70f, 0.45f), 0.6f, 96f, 0.8f, 0.55f, 0.3f)
        assertEquals(5000L, FrameScore.top(listOf(tiny, bigF), 1, faceArea = true)[0].stats.ms)
    }
}
