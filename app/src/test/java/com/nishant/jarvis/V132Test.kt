package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * v1.32 "Creator Reel" — the default FRIDAY auto-edit fixed after his Oct 30 words ("kitni bekar edit ki hai … bilkul same
 * tere jaise video editor"). Fixture: the phrase plan of his real Oct 30 take (nishant_oct30_bolcut_raw.mp4), in the shape
 * Gemini returns, INCLUDING the template cards ("STEP 1 / Fill Details", "PROBLEM") and a stock B-roll slot his bad edit showed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V132Test {
    private fun plan() = ProAi.parse(javaClass.getResourceAsStream("/v132/nishant_oct30_plan.json")!!.readBytes().toString(Charsets.UTF_8))
    private val face = NBox(0.32f, 0.333f, 0.73f, 0.562f)     // his face box on the take (box detector, median of 24 frames)
    private fun speech(p: ProPlan) = p.base.words.groupBy { 0 }.let { _ ->
        val out = ArrayList<Span>(); for (w in p.base.words) { if (out.isNotEmpty() && w.s - out.last().e < 120) out[out.size - 1] = Span(out.last().s, w.e) else out.add(Span(w.s, w.e)) }; out }
    private fun reelEdl(o: ProOptions = CreatorReel.options()): ProEdl { val p = plan(); return Studio.apply(ProBuilder.build(speech(p), 69_500, p, face, o), StudioEdits.decode(o.studio)) }
    private fun words(vararg s: String): List<Word> { var t = 0L; return s.flatMap { line -> val ws = line.split(" "); ws.mapIndexed { i, w -> Word(w, t, t + 260, i == ws.size - 1).also { t += 300 } }.also { t += 500 } } }

    // ------------------------------------------------------------------ stopwords
    @Test fun stopwordsHinglishEnglishDevanagari() {
        for (w in listOf("mein", "में", "ki", "agar", "aap", "aur", "us", "par", "the", "and", "to", "hai", "है", "wahan", "MEIN", "Ki,")) assertTrue(w, Stopwords.isStop(w))
        for (w in listOf("editing", "minute", "2", "100", "app", "website", "instagram", "problem", "creator", "वीडियो")) assertTrue(w, Stopwords.isContent(w))
        assertNull(Stopwords.trimPhrase("ki agar aap"))
        assertNull(Stopwords.trimPhrase("aur us par"))
        assertEquals("app", Stopwords.trimPhrase("aur us par app"))
        assertEquals("video editing", Stopwords.trimPhrase("to video editing mein"))
    }

    @Test fun focusedCardsNeverPickAStopword() {
        // root cause of the white "MEIN" card: the stop check ran on Devanagari before transliteration
        assertFalse(FocusDirector.isKey("में")); assertFalse(FocusDirector.isKey("mein")); assertFalse(FocusDirector.isKey("aapko"))
        assertTrue(FocusDirector.isKey("editing"))
        val pg = CapPage(0, 900, listOf(CapWord("में", 0, 200, true), CapWord("की", 200, 400, false), CapWord("अगर", 400, 600, false)), 0)
        assertEquals("", FocusDirector.keyText(pg))
    }

    @Test fun captionHighlightsAreNeverStopwords() {
        val e = reelEdl()
        val hi = e.pages.flatMap { p -> p.words.filter { it.emph } }
        assertTrue(hi.isNotEmpty())
        for (w in hi) assertTrue(w.text, Stopwords.isContent(w.text))
    }

    // ------------------------------------------------------------------ face-first default, no template text
    @Test fun creatorReelIsFaceFirstWithNoCards() {
        val o = CreatorReel.options()
        assertEquals(CreatorReel.ID, o.scenes); assertEquals(CapStyle.REEL, o.capStyle); assertFalse(o.cards); assertFalse(o.stockOptIn)
        assertEquals("none", o.transition); assertEquals(1.0f, o.speed); assertTrue(o.upscale1080); assertTrue(o.thumbnail)
        val e = reelEdl()
        assertTrue("template cards from the AI plan must not show", e.cards.isEmpty())
        assertTrue("no stock B-roll (v1.51: only painted cards)", e.broll.all { it.mode == AutoBroll.MODE })
        assertNull("no Focused Trader scenes", e.focus)
        assertNull("no subscribe card unless he switches it on", e.endCard)
        assertTrue(e.transitions.isEmpty())
        // every overlay text is his own words: captions + hook come from the transcript
        val said = plan().base.words.map { Stopwords.norm(it.text) }.toSet()
        for (p in e.pages) for (w in p.words) assertTrue(w.text, Stopwords.norm(w.text) in said)
        for (h in e.hook!!.text.split(" ")) assertTrue(h, Stopwords.norm(h) in said || h.trimEnd('?').all { it.isDigit() })
        // stickers only on real keywords, >= 5 s apart
        for (i in 1 until e.stickers.size) assertTrue(e.stickers[i].t - e.stickers[i - 1].t >= 5000)
    }

    @Test fun endCardOnlyWhenHePicksIt() {
        val ed = StudioEdits(endCard = true, endCardPicked = true)
        assertEquals(ed, StudioEdits.decode(ed.encode()))
        val o = CreatorReel.options().copy(studio = ed.encode())
        assertNotNull(reelEdl(o).endCard)
        assertFalse(StudioEdits.decode("{\"end\":true}").endCardPicked)
    }

    @Test fun focusedTraderStillAvailable() {
        val o = FocusedTrader.options(ProOptions())
        assertEquals(FocusedTrader.ID, o.scenes)
        assertFalse(CreatorReel.isOn(o))
    }

    // ------------------------------------------------------------------ captions vs face
    @Test fun captionsSitBelowTheChin() {
        for (fb in listOf(0.45f, 0.56f, 0.62f, 0.68f)) {
            val env = NBox(0.3f, fb - 0.22f, 0.7f, fb)
            val l = ProBuilder.layout(env, CreatorReel.options())
            assertTrue("face bottom $fb -> cap ${l.capY}", l.capY - ProLayout.CAP_H / 2 >= fb)
            assertTrue(l.capY <= 0.86f)
        }
        assertEquals(0.73f, ProBuilder.layout(NBox(0.32f, 0.33f, 0.73f, 0.56f), CreatorReel.options()).capY, 0.001f)
        // on his take, through every zoom: the caption band never touches the face
        val e = reelEdl(); val cam = e.camera()
        var t = 0L
        while (t < e.mainMs) { val f = cam.faceOut(t)!!; assertTrue("t=$t face ${f.b}", f.b <= e.layout.capY - ProLayout.CAP_H / 2 + 0.001f); t += 100 }
    }

    // ------------------------------------------------------------------ hook
    @Test fun hookPicksHisStrongestLine() {
        val e = reelEdl()
        assertEquals("2 MINUTE PURI VIDEO EDIT", e.hook!!.text)
        assertEquals(0L, e.hook!!.s)
        val w = words("hello doston kaise ho", "aaj main aapko", "sirf 2 minute mein app bana sakte ho")
        val h = CreatorReel.pickHook(w, null)!!
        assertTrue(h.text, h.text.startsWith("2 MINUTE MEIN APP"))
        assertNotNull("weak greeting lead-in gets cut", CreatorReel.weakLead(w, h))
        val strong = words("kya tum bhi 3 saal se coding seekh rahe ho?", "main 2 minute mein sikhaunga")
        assertNull(CreatorReel.weakLead(strong, CreatorReel.pickHook(strong, null)))
        assertEquals("3 SAAL SE CODING SEEKH?", CreatorReel.hookText(words("kya tum bhi 3 saal se coding seekh rahe ho?")))
        assertTrue(CreatorReel.score(words("hello doston")) < CreatorReel.score(words("sirf 100 rupay mein website banao")))
    }

    // ------------------------------------------------------------------ repeats / false starts
    @Test fun repeatedTakeKeepsTheLastOne() {
        val w = words("wahan par jakar wahan par jakar tum video editing kar sakte ho")
        val r = CreatorReel.repeats(w)
        assertEquals(1, r.size)
        assertTrue("${r[0]} vs ${w.take(4)}", r[0].s <= w[0].s && r[0].e < w[3].s && r[0].e >= w[2].e)
        assertTrue("bahut", CreatorReel.repeats(words("bahut bahut accha video")).isEmpty())
        assertEquals("main main", 1, CreatorReel.repeats(words("main main try karunga")).size)
        // on his take: the "wahan par jakar" retake and the "development mein hai" false start are both gone
        val e = reelEdl(); val m = e.map
        val first = plan().base.words.first { Stopwords.norm(it.text) == "jakar" }
        assertFalse("first jakar ${first} kept: ${e.keep}", m.isKept((first.s + first.e) / 2))
        assertTrue("false start: ${e.cut!!.segs}", e.cut!!.segs.any { !it.keep && it.e > 50_000 && it.s < 50_000 })
    }

    // ------------------------------------------------------------------ his own clips (screen recordings) in a phone frame
    // ------------------------------------------------------------------ v1.32 Cartoon Short (faceless channel)
    private fun cartoonEdl(o: ProOptions = CartoonShort.options()): ProEdl {
        val p = ProAi.parse(javaClass.getResourceAsStream("/v132/nishant_oct30_plan.json")!!.readBytes().toString(Charsets.UTF_8))
        val sp = ArrayList<Span>(); for (w in p.base.words) { if (sp.isNotEmpty() && w.s - sp.last().e < 120) sp[sp.size - 1] = Span(sp.last().s, w.e) else sp.add(Span(w.s, w.e)) }
        val db = FloatArray(69_500 / 20) { k -> if (p.base.words.any { w -> k * 20L in w.s..w.e }) -18f - (k % 7) * 3f else -60f }
        return ProBuilder.build(sp, 69_500, p, NBox(0.32f, 0.333f, 0.73f, 0.562f), o, db)
    }

    @Test fun cartoonShortIsFacelessPresenterFirst() {
        val o = CartoonShort.options()
        assertEquals(CartoonShort.ID, o.scenes); assertFalse(o.hook); assertFalse(o.stickers); assertFalse(o.cards); assertEquals("none", o.grade)
        assertTrue(o.thumbnail); assertEquals(1f, o.speed); assertEquals(CapStyle.REEL, o.capStyle)
        val back = ProOptionsJson.fromJson(ProOptionsJson.toJson(o.copy(presenter = "/p.jpg")))
        assertEquals("/p.jpg", back.presenter); assertEquals(CartoonShort.ID, back.scenes)
        val e = cartoonEdl()
        assertNull("no top text / hook card", e.hook)
        assertTrue(e.stickers.isEmpty() && e.cards.isEmpty() && e.punches.isEmpty())
        assertNotNull("voice drives the mouth", e.voiceDb)
        assertNull(e.endCard)
        assertTrue(e.broll.isNotEmpty())
        for (b in e.broll) {
            assertTrue(b.mode == CartoonShort.ICON_MODE || b.mode == CartoonShort.CLIP_MODE)
            if (b.mode == CartoonShort.ICON_MODE) assertTrue(b.query, b.query.removePrefix(CartoonShort.ICON) in Icons.ALL)
        }
        val sceneMs = e.broll.sumOf { it.dur }
        assertTrue("presenter on screen most of the time: $sceneMs of ${e.mainMs}", sceneMs <= e.mainMs * 0.45)
        for (k in 1 until e.broll.size) assertTrue(e.broll[k].t - (e.broll[k - 1].t + e.broll[k - 1].dur) >= 1500)
        // captions on the chest band, well below the presenter's (padded) face, at every framing
        assertEquals(CartoonShort.CAP_Y, e.layout.capY, 0.001f)
        assertTrue(CreatorReel.safeFace(CartoonShort.faceOut(CartoonShort.CLOSE * 1.06f)).b < e.layout.capY - ProLayout.CAP_H / 2)
        // his clips become full-screen topic shots, never stock
        val withClips = cartoonEdl(o.copy(myClips = listOf("/a.mp4")))
        assertEquals(1, withClips.broll.count { it.mode == CartoonShort.CLIP_MODE })
        assertTrue(withClips.broll.none { !it.query.startsWith(CartoonShort.ICON) && !it.query.startsWith(CreatorReel.MYCLIP) })
    }

    @Test fun cartoonVoiceCommands() {
        for (c in listOf("cartoon short bana", "faceless edit", "cartoon wali short bana do", "isko cartoon short bana do", "faceless video banao"))
            assertEquals(c, VEdit.ApplyStyle("cartoon short"), VideoParser.edit(c))
        assertTrue(CartoonShort.amp(-60f) == 0f && CartoonShort.amp(-10f) == 1f)
    }

    @Test fun myClipsBecomePhoneFrameCutaways() {
        val o = CreatorReel.options().copy(myClips = listOf("/a.mp4", "/b.mp4"))
        val back = ProOptionsJson.fromJson(ProOptionsJson.toJson(o))
        assertEquals(o.myClips, back.myClips); assertEquals(CreatorReel.ID, back.scenes); assertEquals(CapStyle.REEL, back.capStyle)
        val e = reelEdl(o)
        assertEquals(2, e.broll.size)
        for (b in e.broll) { assertEquals("phone", b.mode); assertTrue(b.query.startsWith(CreatorReel.MYCLIP)); assertTrue(b.t >= e.hook!!.e + 1000); assertTrue(b.t + b.dur <= e.mainMs - 2500) }
        assertTrue(e.broll[1].t - e.broll[0].t >= 5000)
        assertTrue(e.sfx.any { it.name == "whoosh" && abs(it.t - e.broll[0].t) < 200 })
        assertTrue("no clips -> painted coding cards only (v1.51), never stock", reelEdl().broll.all { it.mode == AutoBroll.MODE })
        assertTrue("never stock", e.broll.none { !it.query.startsWith(CreatorReel.MYCLIP) })
    }

    // ------------------------------------------------------------------ camera + sfx
    @Test fun smoothPunchInsEveryTwoToFourSeconds() {
        val e = reelEdl(); val cam = e.camera()
        val p = e.punches
        assertTrue(p.size >= e.mainMs / 4500)
        for (i in 1 until p.size) assertTrue("gap ${p[i] - p[i - 1]}", p[i] - p[i - 1] in 2200..4300)
        var prev = cam.at(0); var maxStep = 0f; var maxS = 0f; var at = 0L
        var t = 33L
        while (t < e.mainMs) {
            val c = cam.at(t)
            if (e.keep.indices.none { abs(e.map.segStartOut(it) - t) < 40 } && abs(c.scale - prev.scale) > maxStep) { maxStep = abs(c.scale - prev.scale); at = t }
            maxS = maxOf(maxS, c.scale); prev = c; t += 33
        }
        assertTrue("eased, no jumps: $maxStep at $at punches $p cuts ${e.keep.indices.map { e.map.segStartOut(it) }}", maxStep < 0.03f)
        assertTrue("1.0 -> ~1.12-1.3 range: $maxS", maxS in 1.1f..1.35f)
    }

    @Test fun eventSfxAreQuiet() {
        val e = reelEdl()
        assertTrue(e.sfx.any { it.name == "whoosh" }); assertTrue(e.sfx.any { it.name == "pop" })
        for (c in e.sfx) assertTrue("${c.name} ${c.gainDb}", c.gainDb <= -12f)
        for (i in 1 until e.sfx.size) assertTrue(e.sfx[i].t - e.sfx[i - 1].t >= 100)
        assertEquals(1.26f, CreatorReel.options().musicLevel, 0.01f)   // Hip Hop 02 at ~-28 LUFS under his -14 voice (MUSIC_UNDER_LUFS -30 + 2 dB)
    }

    @Test fun lastHalfSecondIsTheThumbnail() {
        val e = reelEdl()
        assertNotNull(e.tail); assertTrue(e.outMs - e.mainMs in 300..700)
    }

    // ------------------------------------------------------------------ export
    @Test fun exportsFullHdHighProfile() {
        assertTrue(CreatorReel.options().upscale1080)
        assertEquals(1080 to 1920, ExportPolicy.size(720, 1280, true))
        assertEquals(9_000_000, ExportPolicy.bitrate(1080))
        assertEquals(192_000, ExportPolicy.AUDIO_BITRATE)
        assertEquals(48_000, ExportPolicy.AUDIO_RATE)
    }

    // ------------------------------------------------------------------ voice commands
    @Test fun hinglishEditCommands() {
        assertEquals(VEdit.CutPauses(true), VideoParser.edit("pauses hata do"))
        assertEquals(VEdit.Captions(true), VideoParser.edit("captions daal do"))
        assertEquals("yahan zoom karo", VEdit.Zoom(true), VideoParser.edit("yahan zoom karo"))
        assertEquals("thoda music", VEdit.MusicSoft, VideoParser.edit("thoda music"))
        assertEquals("hook tez kar", VEdit.HookPunchy, VideoParser.edit("hook tez kar"))
        assertEquals(VEdit.HookPunchy, VideoParser.edit("Friday, hook aur catchy banao"))
        assertEquals(VEdit.HookText("PAISA HI PAISA"), VideoParser.edit("hook: PAISA HI PAISA"))
        assertEquals("mere jaisa", VEdit.ApplyStyle("creator reel"), VideoParser.edit("tere jaisa edit karo"))
        assertTrue(VideoParser.edit("creator reel style lagao") is VEdit.ApplyStyle)
        assertEquals(VEdit.MyClips, VideoParser.edit("screen recording daal do"))
        assertEquals(VEdit.MyClips, VideoParser.edit("meri clips lagao"))
        assertEquals(VEdit.Broll(false), VideoParser.edit("broll hatao"))
    }
}
