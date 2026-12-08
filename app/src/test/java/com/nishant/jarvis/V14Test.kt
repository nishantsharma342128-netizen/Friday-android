package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** v1.4: FRIDAY auto-edit decisions, persona routing, new voices (pure JVM). */
class V14Test {
    // ------------------------------------------------------------ synthetic audio
    private fun synth(vararg parts: Pair<Double, Boolean>, noiseDb: Double = -52.0): ShortArray {
        val rnd = Random(7)
        val out = ArrayList<Short>()
        val noise = 32767 * Math.pow(10.0, noiseDb / 20)
        var n = 0
        for ((sec, speech) in parts) {
            repeat((sec * 16000).toInt()) {
                var v = (rnd.nextDouble() * 2 - 1) * noise
                if (speech) v += 9000 * sin(2 * PI * 180 * n / 16000.0) * (0.6 + 0.4 * sin(2 * PI * 4 * n / 16000.0))
                out.add(v.toInt().coerceIn(-32768, 32767).toShort()); n++
            }
        }
        return out.toShortArray()
    }

    @Test fun silenceCutsPausesKeepsShortGapsAndPads() {
        val pcm = synth(1.0 to false, 1.5 to true, 0.8 to false, 1.0 to true, 0.2 to false, 1.0 to true, 2.0 to false)
        val db = Silence.frameDb(pcm, 16000)
        val sp = Silence.speech(db, Silence.Opts(), pcm.size / 16L)
        assertEquals(2, sp.size)
        // speech 1: 1.0-2.5 s, padded by 120 ms
        assertTrue(sp[0].s in 840L..900L); assertTrue(sp[0].e in 2600L..2660L)
        // the 0.2 s gap is kept (one span 3.3 - 5.5 s)
        assertTrue(sp[1].s in 3140L..3200L); assertTrue(sp[1].e in 5600L..5660L)
    }

    @Test fun silenceAdaptsToNoisyRoom() {
        val pcm = synth(1.0 to false, 1.0 to true, 1.0 to false, 1.0 to true, 1.0 to false, noiseDb = -30.0)
        val sp = Silence.speech(Silence.frameDb(pcm, 16000), Silence.Opts(), pcm.size / 16L)
        assertEquals(2, sp.size)
    }

    @Test fun silenceKeepsEverythingWithoutContrast() {
        val pcm = synth(3.0 to true)
        val sp = Silence.speech(Silence.frameDb(pcm, 16000), Silence.Opts(), 3000)
        assertEquals(listOf(Span(0, 3000)), sp)
    }

    @Test fun clicksAreIgnored() {
        val pcm = synth(1.0 to false, 0.04 to true, 1.0 to false, 1.0 to true, 1.0 to false)
        val sp = Silence.speech(Silence.frameDb(pcm, 16000), Silence.Opts(), pcm.size / 16L)
        assertEquals(1, sp.size)
        assertTrue(sp[0].s > 1500)
    }

    @Test fun timeMapAndTrim() {
        val m = TimeMap(listOf(Span(1000, 2000), Span(3000, 4000)))
        assertEquals(2000L, m.outMs)
        assertEquals(500L, m.toOut(1500)); assertEquals(1000L, m.toOut(2500)); assertEquals(1500L, m.toOut(3500))
        assertEquals(listOf(Span(1500, 2000), Span(3000, 4000)), EdlBuilder.trimOut(m.keep, 500, 0))
        assertEquals(listOf(Span(3500, 4000)), EdlBuilder.trimOut(m.keep, 1500, 0))
        assertEquals(listOf(Span(1000, 2000), Span(3000, 3200)), EdlBuilder.trimOut(m.keep, 0, 800))
    }

    @Test fun retakeRemovesTheEarlierTake() {
        val w = Transcript.wordsFromPhrases(listOf(
            Triple("Mere dost ne apni life ke", 5000L, 7000L), Triple("4 saal barbaad kar diye", 7000L, 9000L),
            Triple("Mere dost ne apni life ke", 12000L, 14000L), Triple("4 saal barbaad kar diye", 14000L, 16000L)))
        val cuts = Retakes.find(w)
        assertEquals(1, cuts.size)
        assertTrue(cuts[0].s <= 5000 && cuts[0].e in 11800L..12000L)
        assertEquals(listOf(Span(11940, 16000)), Retakes.subtract(listOf(Span(4800, 16000)), cuts))
    }

    // ------------------------------------------------------------ captions + layout
    private fun words(): List<Word> = Transcript.wordsFromPhrases(listOf(
        Triple("Dekho, is galti ka naam hai", 0L, 1500L), Triple("baar baar alag alag cheezein seekhna.", 1600L, 3200L),
        Triple("Python aur AIML", 4000L, 5000L)))

    @Test fun captionsAre2to4WordsUppercaseWithHighlight() {
        val caps = Captions.plan(words(), TimeMap(listOf(Span(0, 6000))), setOf("galti", "Python"))
        assertTrue(caps.isNotEmpty())
        caps.forEach { c -> assertTrue(c.words.size in 1..4); c.words.forEach { assertEquals(it.uppercase(), it) } }
        assertTrue(caps.any { it.hi >= 0 && it.words[it.hi] == "GALTI" })
        assertTrue(caps.any { it.hi >= 0 && it.words[it.hi] == "PYTHON" })
        // in order, not overlapping
        caps.zipWithNext().forEach { (a, b) -> assertTrue(a.endMs <= b.startMs) }
    }

    @Test fun captionsFollowTheCuts() {
        val map = TimeMap(listOf(Span(0, 3300), Span(3900, 5200)))   // 3.3-3.9 s cut
        val caps = Captions.plan(words(), map, emptySet())
        val py = caps.first { it.words.contains("PYTHON") }
        assertTrue(py.startMs in 3300L..3500L)
        assertTrue(caps.last().endMs <= map.outMs)
    }

    @Test fun layoutNeverTopFortyPercentOrFace() {
        val faces = listOf(null, NBox(0.3f, 0.2f, 0.7f, 0.5f), NBox(0.30f, 0.25f, 0.72f, 0.63f), NBox(0.25f, 0.35f, 0.75f, 0.72f), NBox(0.1f, 0.1f, 0.5f, 0.45f))
        for (f in faces) {
            val l = SafeLayout.plan(f)
            assertTrue("unsafe for $f: $l", SafeLayout.isSafe(l, f))
            l.boxes().forEach { assertTrue(it.t >= Layout.TOP_LIMIT - 1e-4f); assertTrue(it.b <= 1.0f) }
        }
        val d = SafeLayout.plan(null)
        assertEquals(0.73f, d.captionY, 0.001f)       // chest level by default
        assertTrue(d.hookY < d.captionY)              // hook in the lower middle, above the captions
    }

    @Test fun beatsEveryTwoToFourSecondsAfterTheHook() {
        val map = TimeMap(listOf(Span(0, 30_000)))
        val beats = Beats.plan(listOf(AiBeat(5000, "code", "💻"), AiBeat(5500, "x", "🔥"), AiBeat(15000, "paisa", "")), emptyList(), map, 30_000)
        assertTrue(beats.first().tMs >= 2800)
        beats.zipWithNext().forEach { (a, b) -> assertTrue("gap ${b.tMs - a.tMs}", b.tMs - a.tMs in 2000L..4000L) }
        assertTrue(30_000 - 600 - beats.last().tMs <= 4000)
        assertEquals("💻", beats.first { it.tMs == 5000L }.emoji)
        assertEquals("💰", beats.first { it.tMs == 15000L }.emoji)    // keyword fallback
    }

    @Test fun zoomPunchesStayBounded() {
        val map = TimeMap(listOf(Span(0, 2000), Span(2500, 6000)))
        val z = ZoomCurve(listOf(Beat(3000, null)), map, hook = true)
        assertTrue(z.scaleAt(0) > 1.15f)              // hook punch
        assertEquals(1f, z.scaleAt(1000), 0.001f)
        assertTrue(z.scaleAt(3200) > 1.1f)             // beat on an alternate (punched-in) segment
        for (t in 0L..6000L step 33) assertTrue(z.scaleAt(t) in 1f..ZoomCurve.MAX)
    }

    @Test fun edlEndsWithThumbnailAndHook() {
        val e = EdlBuilder.build(listOf(Span(500, 4000), Span(5000, 9000)), 10_000, AiPlan(words(), hook = "Ye galti mat karna yaar please bhai"), null, EditOptions())
        assertEquals(EdlBuilder.THUMB_MS, e.outMs - e.thumbStartMs)
        assertEquals("YE GALTI MAT KARNA YAAR PLEASE", e.hook!!.text)    // max 6 words
        assertTrue(EdlBuilder.toJson(e).contains("\"thumbnail\":true"))
        val off = EdlBuilder.build(listOf(Span(500, 4000)), 10_000, null, null, EditOptions(thumbnail = false, captions = false, hook = false))
        assertNull(off.tail); assertNull(off.hook); assertTrue(off.captions.isEmpty())
    }

    // ------------------------------------------------------------ follow-up voice edits
    @Test fun editCommands() {
        assertEquals(VEdit.Captions(false), VideoParser.edit("captions hatao"))
        assertEquals(VEdit.Captions(false), VideoParser.edit("subtitle hata do"))
        assertEquals(VEdit.Captions(true), VideoParser.edit("captions wapas lagao"))
        assertEquals(VEdit.Music(true), VideoParser.edit("music lagao"))
        assertEquals(VEdit.Music(false), VideoParser.edit("music hatao"))
        assertEquals(VEdit.Music(true, next = true), VideoParser.edit("music badlo"))
        assertEquals(VEdit.Music(true, pick = true), VideoParser.edit("phone se music lagao"))
        assertEquals(VEdit.HookText("Ye trick koi nahi batata"), VideoParser.edit("hook badlo: Ye trick koi nahi batata"))
        assertEquals(VEdit.HookText(null), VideoParser.edit("hook badlo"))
        assertEquals(VEdit.HookOff, VideoParser.edit("hook hatao"))
        assertEquals(VEdit.Grade("none"), VideoParser.edit("grade hatao"))
        assertEquals(VEdit.Grade("none"), VideoParser.edit("color grade hata do"))
        assertEquals(VEdit.Grade("warm"), VideoParser.edit("warm look lagao"))
        assertEquals(VEdit.TrimStart(3000), VideoParser.edit("pehle 3 second kaato"))
        assertEquals(VEdit.TrimStart(2000), VideoParser.edit("shuru ke do second hatao"))
        assertEquals(VEdit.TrimEnd(1500), VideoParser.edit("last 1.5 second cut karo"))
        assertEquals(VEdit.Thumbnail(pick = true), VideoParser.edit("thumbnail lagao"))
        assertEquals(VEdit.Thumbnail(pick = false, off = true), VideoParser.edit("thumbnail hatao"))
        assertEquals(VEdit.Redo, VideoParser.edit("dobara banao"))
        assertEquals(VEdit.Redo, VideoParser.edit("phir se banao"))
        assertEquals(VEdit.Share("whatsapp"), VideoParser.edit("whatsapp pe bhejo"))
        assertEquals(VEdit.Share("youtube"), VideoParser.edit("youtube pe upload karo"))
        assertEquals(VEdit.Beats(false), VideoParser.edit("zoom hatao"))
        assertEquals(VEdit.CutPauses(false), VideoParser.edit("pauses mat kaato"))
        assertEquals(VEdit.ShowMeta, VideoParser.edit("title dikhao"))
        assertNull(VideoParser.edit("aaj ka mausam kaisa hai"))
    }

    // ------------------------------------------------------------ persona + routing
    @Test fun personaAndVideoRouting() {
        assertEquals(Cmd.Persona("friday", null), CommandParser.parse("Friday"))
        assertEquals(Cmd.Persona("friday", null), CommandParser.parse("hey friday"))
        assertEquals(Cmd.Persona("friday", null), CommandParser.parse("Friday ko bulao"))
        assertEquals(Cmd.Persona("friday", "video edit karo"), CommandParser.parse("Friday, video edit karo"))
        assertEquals(Cmd.Persona("jarvis", null), CommandParser.parse("Jarvis wapas aao"))
        assertEquals(Cmd.Persona("jarvis", null), CommandParser.parse("back to jarvis"))
        assertEquals(Cmd.AutoEdit, CommandParser.parse("video edit karo"))
        assertEquals(Cmd.AutoEdit, CommandParser.parse("is video ko edit karo"))
        assertEquals(Cmd.AutoEdit, CommandParser.parse("shorts bana do"))
        assertEquals(Cmd.AutoEdit, CommandParser.parse("Karen short bana do"))
        assertEquals(Cmd.AutoEdit, CommandParser.parse("mera video edit kar do"))
        assertEquals(Cmd.VideoMeta, CommandParser.parse("title likho"))
        assertEquals(Cmd.ChannelReport, CommandParser.parse("channel report do"))
        // v1.68: only "Karen" is a wake word
        assertEquals("video edit karo", CommandParser.afterWakeWord("hey Karen video edit karo"))
        assertEquals("karen", CommandParser.wakeName("Karen sun"))
        assertNull(CommandParser.wakeName("Friday sun")); assertNull(CommandParser.wakeName("Jarvis torch on"))
        // older features still parse
        assertTrue(CommandParser.parse("YouTube kholo") is Cmd.OpenApp)
        assertTrue(CommandParser.parse("3D car banao") is Cmd.Gen3D)
        assertTrue(CommandParser.parse("ek sher ki image banao") is Cmd.GenImage)
    }

    @Test fun newVoicesByVoice() {
        assertEquals("en-GB-RyanNeural", (CommandParser.parse("JARVIS wali awaaz") as Cmd.VoiceSet).voice)
        assertEquals("en-GB-RyanNeural", (CommandParser.parse("british voice") as Cmd.VoiceSet).voice)
        assertEquals("en-US-AndrewMultilingualNeural", (CommandParser.parse("voice 1") as Cmd.VoiceSet).voice)
        assertEquals("en-AU-WilliamMultilingualNeural", (CommandParser.parse("voice 3 lagao") as Cmd.VoiceSet).voice)
        assertEquals("en-GB-ThomasNeural", (CommandParser.parse("awaaz number 5") as Cmd.VoiceSet).voice)
        assertEquals("en-US-AvaMultilingualNeural", (CommandParser.parse("voice 6") as Cmd.VoiceSet).voice)
        assertEquals("hi-IN-SwaraNeural", (CommandParser.parse("ladki ki awaaz") as Cmd.VoiceSet).voice)
        assertEquals(14, EdgeTts.VOICES.size)   // v1.13: + 3 Boss presets
        assertTrue(EdgeTts.englishOnly("en-GB-RyanNeural")); assertFalse(EdgeTts.englishOnly("en-US-AvaMultilingualNeural"))
    }

    @Test fun hinglishToDevanagariForMultilingualVoices() {
        assertTrue(Hinglish.needsDevanagari("en-US-AvaMultilingualNeural"))
        // v1.11: the hi-IN voices also get Devanagari (Roman "ise" was read as "I-S-E"); English-only voices never do
        assertTrue(Hinglish.needsDevanagari("hi-IN-MadhurNeural"))
        assertFalse(Hinglish.needsDevanagari("en-GB-RyanNeural"))
        val d = Hinglish.toDevanagari("Haan boss, main aapka video edit kar raha hoon. Bas do minute lagenge.")
        assertTrue(d, d.startsWith("हाँ बॉस, मैं आपका video edit कर रहा हूँ।") || d.startsWith("हाँ बॉस, मैं आपका video edit कर रहा हूँ."))
        assertTrue(d.contains("बस दो मिनट लगेंगे"))
        assertEquals("YouTube Python", Hinglish.toDevanagari("YouTube Python"))     // English stays English
        assertTrue(Hinglish.phonetic("samjhaata").let { it.startsWith("सम") && it.endsWith("झाता") })
    }
}
