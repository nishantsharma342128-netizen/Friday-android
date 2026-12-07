package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * v1.8 planner on Nishant's REAL 64.5 s clip (frame levels from his audio + a word-timed transcript fixture).
 * v1.7 reported "edit 8s 4 cuts" for this clip; these tests pin the fix: all spoken content stays (40-55 s).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V18PlannerTest {
    private fun res(n: String) = javaClass.classLoader!!.getResource("v18/$n")!!.readText()
    private val db: FloatArray by lazy { res("nishant_oct25_db20.txt").trim().split(" ").map { it.toFloat() }.toFloatArray() }
    private val totalMs = 64_520L
    private val plan by lazy { ProAi.parse(res("nishant_oct25_plan.json")) }
    private fun speech(o: ProOptions, d: FloatArray = db) = Silence.speech(d, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), maxOf(totalMs, d.size * 20L))
    private fun kept(e: ProEdl) = e.keep.sumOf { it.len }
    private val log = StringBuilder()
    private fun note(s: String) { println(s); log.append(s).append('\n'); File("build/v18_planner_numbers.txt").apply { parentFile?.mkdirs() }.appendText(s + "\n") }

    /** The v1.7 rules (pad 75 / minSilence 250, word-range clamp, unbounded retakes) for the before/after numbers. */
    private fun v17Keep(sp: List<Span>, words: List<Word>): List<Span> {
        var keep = sp
        if (words.isNotEmpty()) {
            keep = Retakes.subtract(keep, Retakes.find(words))
            keep = Retakes.subtract(keep, Fillers.find(words))
            val a = words.first().s - 200; val b = words.last().e + 300
            keep = keep.mapNotNull { k -> val s = maxOf(k.s, a); val e = minOf(k.e, b); if (e - s >= 80) Span(s, e) else null }
        }
        return keep
    }

    @Test fun silenceOnly_realAudio_keepsAllSpeech() {
        val o = ProOptions()
        val e = ProBuilder.build(speech(o), totalMs, null, null, o, db)
        val k = kept(e)
        note("REAL no-transcript: kept ${k}ms of $totalMs (${e.keep.size} pieces) | ${e.cut!!.stats.reportLine()}")
        assertTrue("kept $k", k in 40_000..58_000)
    }

    @Test fun goodTranscript_realAudio_40to55s() {
        val o = ProOptions()
        val e = ProBuilder.build(speech(o), totalMs, plan, null, o, db)
        val st = e.cut!!.stats
        note("REAL good transcript: ${st.reportLine()}")
        note("  cuts: ${e.cut!!.cutList()}")
        note("  summary: ${st.headline()}")
        note("  keep: " + e.keep.joinToString(" ") { "${it.s}-${it.e}" })
        assertTrue(st.transcriptOk)
        assertTrue("kept ${st.keptMs}", st.keptMs in 40_000..55_000)
        assertFalse(st.floorHit)
        // the real retake ("…ne apne chaar saal barbaad kar diye" said twice) is cut, nothing else that long
        assertTrue("retakes ${st.retakes}", st.retakes in 1..3)
        assertTrue(e.cut!!.segs.filter { !it.keep }.all { it.len <= SmartCut.MAX_RETAKE_MS + 400 || it.kind == CutKind.HEAD })
        // every transcript word's midpoint survives except words inside the cut retakes / head
        val retakeCuts = e.cut!!.segs.filter { !it.keep && it.kind == CutKind.RETAKE }
        val lost = plan.base.words.filter { w -> val m = (w.s + w.e) / 2; !TimeMap(e.keep).isKept(m) && retakeCuts.none { m in it.s..it.e } }
        assertTrue("lost words outside retakes: ${lost.map { it.text }}", lost.size <= plan.base.words.size / 20)
    }

    @Test fun v17Bug_shortTranscript_reproducedAndFixed() {
        // Gemini timings that stop at ~12 s (or a transcript of only the first 12 s): v1.7 clamped the whole edit to it
        val short = plan.base.words.filter { it.e <= 12_000 }
        val v17 = v17Keep(Silence.speech(db, Silence.Opts(padMs = 75, minSilenceMs = 250), totalMs), short).sumOf { it.len }
        val o = ProOptions()
        val e = ProBuilder.build(speech(o), totalMs, ProPlan(AiPlan(words = short)), null, o, db)
        note("REPRO short transcript: v1.7 kept ${v17}ms -> v1.8 kept ${kept(e)}ms | ${e.cut!!.stats.reportLine()}")
        assertTrue("v1.7 should reproduce the 8 s bug, got $v17", v17 < 12_000)
        assertFalse(e.cut!!.stats.transcriptOk)
        assertTrue(kept(e) >= 45_000)
        // captions are re-spread over the whole speech instead of piling into the first 12 s
        assertTrue(e.cut!!.words.last().e > 30_000)
    }

    @Test fun v17Bug_shortDecode_reproducedAndFixed() {
        // the phone decoder delivered only ~12.5 s of audio for a 64.5 s video
        val cutDb = db.copyOf(625)
        val v17 = v17Keep(Silence.speech(cutDb, Silence.Opts(padMs = 75, minSilenceMs = 250), totalMs), emptyList()).sumOf { it.len }
        val o = ProOptions()
        val e = ProBuilder.build(speech(o, cutDb), totalMs, null, null, o, cutDb)
        note("REPRO short decode: v1.7 kept ${v17}ms -> v1.8 kept ${kept(e)}ms | ${e.cut!!.stats.reportLine()}")
        assertTrue(v17 < 12_000)
        assertTrue(e.cut!!.stats.audioPadded)
        assertTrue(kept(e) >= 55_000)
    }

    @Test fun safetyFloor_and_deepCut() {
        // a transcript whose "retakes" would remove most of the clip
        val w = ArrayList<Word>()
        var t = 1000L
        repeat(6) { rep -> for (x in listOf("python", "seekhna", "bahut", "zaroori", "hai")) { w.add(Word(x, t, t + 300)); t += 320 }; t += 200 }
        val sp = listOf(Span(800, t + 200))
        val o = ProOptions()
        val cp = SmartCut.plan(sp, t + 1000, t + 1000, w, emptyList(), o)
        assertTrue(cp.stats.keptMs >= cp.stats.speechMs * SmartCut.FLOOR)
        val user = SmartCut.plan(sp, t + 1000, t + 1000, w, emptyList(), o.copy(forceCut = listOf(Span(800, t - 500))))
        assertTrue("user cuts always win", user.stats.keptMs < 1500)
    }

    @Test fun retake_onlyWhenConfident() {
        fun ws(vararg s: String, start: Long = 0L) = s.mapIndexed { i, x -> Word(x, start + i * 400L, start + i * 400L + 350) }
        // genuine retake: same 5 content words repeated right away
        val a = ws("aaj", "main", "python", "loops", "sikhaunga", "aaj", "main", "python", "loops", "sikhaunga", "chalo")
        assertEquals(1, SmartCut.confidentRetakes(a).size)
        // function-word repeats ("ki ek ke liye") are not a retake
        val b = ws("ye", "ki", "ek", "ke", "liye", "hai", "aur", "ye", "ki", "ek", "ke", "liye", "hai")
        assertTrue(SmartCut.confidentRetakes(b).isEmpty())
        // a long gap (> 9 s) is a callback, not a retake
        val c = ws("ek", "skill", "par", "focus", "karo") + ws("kuch", "aur", start = 2000) + ws("ek", "skill", "par", "focus", "karo", start = 14_000)
        assertTrue(SmartCut.confidentRetakes(c.sortedBy { it.s }).isEmpty())
    }

    @Test fun timeline_toggle_restoresAndRemoves() {
        val o = ProOptions()
        val sp = speech(o)
        val cp = SmartCut.plan(sp, totalMs, totalMs, emptyList(), emptyList(), o)
        val pause = cp.segs.first { !it.keep && it.kind == CutKind.PAUSE }
        val o2 = SmartCut.toggle(o, pause)
        val cp2 = SmartCut.plan(sp, totalMs, totalMs, emptyList(), emptyList(), o2)
        assertEquals(cp.stats.keptMs + pause.len, cp2.stats.keptMs)
        val kept = cp2.segs.first { it.keep && it.len > 2000 }
        val cp3 = SmartCut.plan(sp, totalMs, totalMs, emptyList(), emptyList(), SmartCut.toggle(o2, kept))
        assertEquals(cp2.stats.keptMs - kept.len, cp3.stats.keptMs)
        assertTrue(cp3.segs.any { !it.keep && it.kind == CutKind.USER })
        // options survive save/load
        val o3 = SmartCut.toggle(o2, kept)
        val js = ProOptionsJson.toJson(o3)
        val back = ProOptionsJson.fromJson(org.json.JSONObject(js.toString()))
        assertEquals(js.toString(), o3.forceCut.size, back.forceCut.size); assertEquals(o3.forceKeep.size, back.forceKeep.size)
        // segments tile the clip exactly
        assertEquals(totalMs, cp3.segs.sumOf { it.len }); assertEquals(0L, cp3.segs.first().s)
    }

    @Test fun oldSavedOptions_migrateToSaneDefaults() {
        val old = org.json.JSONObject().put("pad", 75).put("minSil", 250).put("capY", 0.70).put("speed", 1.0)
        val o = ProOptionsJson.fromJson(old)
        assertEquals(130, o.padMs); assertEquals(300, o.minSilenceMs); assertEquals(0.73f, o.capY, 1e-4f); assertEquals(1.0f, o.speed, 1e-4f)
        assertEquals(1.0f, ProOptions().speed, 1e-4f)
    }

    @Test fun broll_withoutGeminiPlan_fromTranscriptKeywords() {
        assertTrue(ProBuilder.build(speech(ProOptions()), totalMs, ProPlan(plan.base), null, ProOptions(), db).broll.isEmpty())   // v1.27: stock OFF by default
        val o = ProOptions(broll = true, stockOptIn = true)
        val e = ProBuilder.build(speech(o), totalMs, ProPlan(plan.base), null, o, db)
        note("REAL B-roll slots without Gemini plan: ${e.broll.map { "${it.t}ms '${it.query}'" }}")
        assertTrue(e.broll.size in 2..o.brollMax)
        assertTrue(e.broll.all { it.query.all { c -> c.code < 128 } })   // English stock queries
        assertEquals("python code screen", BrollKeywords.queryFor("Python"))
        assertEquals("job interview office", BrollKeywords.queryFor("जॉब"))
    }

    @Test fun captions_chestLevel_and_reportLine() {
        val o = ProOptions()
        val e = ProBuilder.build(speech(o), totalMs, plan, NBox(0.3f, 0.12f, 0.7f, 0.45f), o, db)
        assertTrue(e.pages.isNotEmpty())
        assertTrue("capY ${e.layout.capY}", e.layout.capY in 0.62f..0.76f)
        val line = e.cut!!.stats.reportLine()
        assertTrue(line.startsWith("Plan: src 64.5s")); assertTrue(line.contains("transcript")); assertTrue(line.contains("kept"))
    }

    @Test fun offlineCaptions_chunksAndPlanJson() {
        val ch = OfflineCaptions.chunks(listOf(Span(0, 20_000), Span(21_000, 21_200), Span(22_000, 25_000)))
        assertEquals(listOf(Span(0, 9000), Span(9000, 18000), Span(18000, 20000), Span(22000, 25000)), ch)
        val j = OfflineCaptions.planJson(listOf(Span(1000, 3000) to "aaj main python sikhaunga", Span(4000, 6000) to "chalo shuru karte hain"))
        val p = ProAi.parse(j)
        assertEquals(8, p.base.words.size); assertEquals(1000L, p.base.words.first().s); assertTrue(p.base.words.last().e <= 6000)
        assertEquals("aaj main python sikhaunga", p.base.hook)
    }

    @Test fun pcm16_resample() {
        val st = ShortArray(48000 * 2) { if (it % 2 == 0) 1000 else 3000 }
        val m = Pcm16.toMono16k(st, 48000, 2)
        assertEquals(16000, m.size); assertEquals(2000, m[100].toInt())
    }

    /** Uses the actual 16 kHz PCM when present on the box (ffmpeg stands in for MediaCodec). */
    @Test fun realPcm_whenAvailable() {
        val f = File(System.getenv("JARVIS_V18_WAV") ?: "/home/user/tab/files/v18work/raw16k.wav")
        org.junit.Assume.assumeTrue(f.exists())
        val wav = f.readBytes(); val b = ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val pcm = ShortArray(b.remaining()).also { b.get(it) }
        val d = Silence.frameDb(pcm, 16000)
        val o = ProOptions()
        val v17 = v17Keep(Silence.speech(d, Silence.Opts(padMs = 75, minSilenceMs = 250), totalMs), emptyList()).sumOf { it.len }
        val e = ProBuilder.build(Silence.speech(d, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), maxOf(totalMs, d.size * 20L)), totalMs, plan, null, o, d)
        note("REAL PCM (${f.name}): v1.7 silence-only ${v17}ms; v1.8 with transcript ${kept(e)}ms main ${e.mainMs}ms | ${e.cut!!.stats.reportLine()}")
        assertTrue(kept(e) in 40_000..55_000)
    }
}
