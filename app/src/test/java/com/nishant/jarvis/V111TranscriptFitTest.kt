package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * v1.11: his 12:11 IST phone report said "transcript 154w 11.1s-103.5s IGNORED: times past clip end" on the 64.5 s
 * clip — Gemini's times ran ~1.6x long and the whole transcript was thrown away. Synthetic versions of the real
 * transcript of that clip (whose true times are known) go through the app's own builder on his real audio.
 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class V111TranscriptFitTest {
    private fun stream(n: String) = javaClass.classLoader!!.getResourceAsStream(n)!!
    private val pcm: ShortArray by lazy { V110CutsTest.readWav(stream("v110/nishant_oct25_16k.wav").readBytes()) }
    private val audio by lazy { CutAudio(pcm) }
    private val facing by lazy { FacingTrack.decode(stream("v110/nishant_oct25_facing.txt").reader().readText().trim())!! }
    private val rawJson by lazy { stream("v18/nishant_oct25_plan.json").reader().readText() }
    private val truth by lazy { ProAi.parse(rawJson).base.words }
    private val totalMs = 64_520L
    private val face = NBox(0.30f, 0.25f, 0.72f, 0.63f)
    private fun note(s: String) { println(s); File("build/v111_transcript.txt").apply { parentFile?.mkdirs() }.appendText(s + "\n") }

    /** Same transcript, every segment time passed through [f] (seconds -> JSON value). */
    private fun variant(f: (Double, Int) -> Any): String {
        val o = JSONObject(rawJson)
        val segs = o.getJSONArray("segments"); val out = JSONArray()
        for (i in 0 until segs.length()) {
            val s = segs.getJSONObject(i)
            out.put(JSONObject().put("t", s.getString("t")).put("s", f(s.getDouble("s"), i)).put("e", f(s.getDouble("e"), i)))
        }
        o.put("segments", out)
        return o.toString()
    }

    private fun speech(o: ProOptions) = Silence.speech(audio.db20, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), maxOf(totalMs, audio.db20.size * 20L))
    private fun edl(json: String?): ProEdl {
        val o = FocusedTrader.options()
        return ProBuilder.build(speech(o), totalMs, json?.let { ProAi.parse(it) }, face, o, audio.db20, audio, facing)
    }
    private fun fit(json: String): TranscriptFit.Result {
        val o = FocusedTrader.options()
        val w = ProAi.parse(json).base.words
        return TranscriptFit.fix(w, audio.phrases.map { it.core }, totalMs, SmartCut.transcriptProblem(w, speech(o), totalMs))
    }
    /** median / p90 |start error| against the true word times, ms */
    private fun err(words: List<Word>): Pair<Long, Long> {
        val d = words.zip(truth).map { abs(it.first.s - it.second.s) }.sorted()
        return d[d.size / 2] to d[(d.size * 9) / 10]
    }

    @Test fun stretched_1_6x_isRescaled_notIgnored() {
        val js = variant { t, _ -> t * 1.605 }
        val r = fit(js)
        val (med, p90) = err(r.words)
        note("1.6x: ${r.mode} ${r.note()} on-speech %.2f, start error median ${med}ms p90 ${p90}ms".format(java.util.Locale.US, r.onSpeech))
        assertEquals(TranscriptFit.Mode.RESCALED, r.mode)
        assertTrue("scale ${r.scale}", abs(r.scale - 1 / 1.605) < 0.03)
        assertTrue(r.fit >= 0.55f)
        assertTrue("median $med", med <= 250); assertTrue("p90 $p90", p90 <= 600)
        // through the whole builder: transcript trusted, cuts as good as v1.10, and the report says which path ran
        val e = edl(js); val st = e.cut!!.stats
        note("  ${st.reportLine()}")
        assertTrue(st.transcriptOk)
        assertTrue(st.reportLine().contains("rescaled x0.6"))
        assertTrue("kept ${st.keptMs}", st.keptMs in 38_000..48_500)   // v1.27: real jump cuts keep every word, fewer pauses
        assertTrue(!TimeMap(e.keep).isKept(6_500) && TimeMap(e.keep).isKept(13_500))
        assertTrue("captions ${e.pages.size}", e.pages.size >= 10)
        // captions sit on his voice: page starts land on detected speech
        val sp = speech(FocusedTrader.options())
        val onVoice = e.pages.count { p -> val src = e.map.toSrc(p.s); sp.any { src >= it.s - 300 && src <= it.e + 300 } }
        assertTrue("pages on voice $onVoice/${e.pages.size}", onVoice >= e.pages.size * 0.9)
    }

    @Test fun mmss_strings_parseToSeconds() {
        val js = variant { t, i -> if (i % 2 == 0) "%d:%05.2f".format(java.util.Locale.US, (t / 60).toInt(), t % 60) else "00:%02d:%05.2f".format(java.util.Locale.US, (t / 60).toInt(), t % 60) }
        val w = ProAi.parse(js).base.words
        val (med, p90) = err(w)
        note("mm:ss strings: ${w.size} words, error median ${med}ms p90 ${p90}ms; first ${w.first().s} last ${w.last().e}")
        assertEquals(truth.size, w.size)
        assertTrue(p90 <= 15)
        assertEquals(TranscriptFit.Mode.OK, fit(js).mode)
    }

    @Test fun offset_isShiftedBack() {
        val js = variant { t, _ -> t + 2.6 }
        val r = fit(js)
        val (med, p90) = err(r.words)
        note("+2.6s offset: ${r.mode} ${r.note()}, error median ${med}ms p90 ${p90}ms")
        assertEquals(TranscriptFit.Mode.RESCALED, r.mode)
        assertTrue(abs(r.scale - 1) < 0.03); assertTrue("median $med", med <= 250)
        val st = edl(js).cut!!.stats
        note("  ${st.reportLine()}")
        assertTrue(st.transcriptOk)
        assertTrue("kept ${st.keptMs}", st.keptMs in 38_000..48_500)   // v1.27: real jump cuts keep every word, fewer pauses
    }

    @Test fun stretchOffsetJitter_isRescaledOrAligned() {
        val rnd = java.util.Random(11)
        val jit = DoubleArray(200) { (rnd.nextDouble() - 0.5) * 1.2 }
        val js = variant { t, i -> (t * 1.35 + 4.0 + jit[i]).coerceAtLeast(0.0) }
        val r = fit(js)
        val (med, p90) = err(r.words)
        note("x1.35 +4s jitter±0.6s: ${r.mode} ${r.note()}, error median ${med}ms p90 ${p90}ms")
        assertTrue(r.mode == TranscriptFit.Mode.RESCALED || r.mode == TranscriptFit.Mode.ALIGNED)
        assertTrue("median $med", med <= 600)
        val st = edl(js).cut!!.stats
        note("  ${st.reportLine()}")
        assertTrue("kept ${st.keptMs}", st.keptMs in 38_000..48_500)   // v1.27: real jump cuts keep every word, fewer pauses
    }

    @Test fun garbage_isIgnoredWithReason_cutsUnchanged() {
        val rnd = java.util.Random(5)
        val js = variant { _, _ -> rnd.nextDouble() * 140 }
        val r = fit(js)
        note("garbage: ${r.mode} ${r.note()}")
        assertEquals(TranscriptFit.Mode.IGNORED, r.mode)
        val st = edl(js).cut!!.stats
        note("  ${st.reportLine()}")
        assertTrue(!st.transcriptOk && st.reportLine().contains("IGNORED"))
        assertTrue("kept ${st.keptMs}", st.keptMs in 38_000..48_500)   // v1.27: real jump cuts keep every word, fewer pauses
    }

    @Test fun gemini_timeWarp_movesCardsAndBroll() {
        val o = JSONObject(variant { t, _ -> t * 1.6 })
        o.put("cards", JSONArray().put(JSONObject().put("t", 21.0 * 1.6).put("text", "MISTAKE")))
        o.put("broll", JSONArray().put(JSONObject().put("t", 38.0 * 1.6).put("dur", 2.0).put("query", "python code")))
        val p = ProAi.parse(o.toString())
        val r = fit(o.toString())
        val w = TranscriptFit.warpPlan(p, r)
        note("warp: card ${p.cards[0].tMs} -> ${w.cards[0].tMs}, broll ${p.broll[0].tMs} -> ${w.broll[0].tMs}")
        assertTrue(abs(w.cards[0].tMs - 21_000) < 700)
        assertTrue(abs(w.broll[0].tMs - 38_000) < 700)
    }

    @Test fun trueTimes_stayUntouched() {
        val r = fit(rawJson)
        note("true times: ${r.mode} fit %.2f".format(java.util.Locale.US, r.fit))
        assertEquals(TranscriptFit.Mode.OK, r.mode)
    }

    @Test fun reportHeader_showsRealVersion() {
        val log = ExportLog("SM-M066B", 36, "x")
        val head = log.text().lines().first()
        note("report header: $head")
        assertTrue(head.startsWith("JARVIS export v" + AppVersion.NAME + " (" + AppVersion.CODE + ")"))
        assertTrue(!head.contains("v1.8"))
        // the constant matches the real build version
        val gradle = listOf(File("build.gradle"), File("app/build.gradle")).first { it.exists() && it.readText().contains("versionName") }.readText()
        assertTrue(gradle.contains("versionName '${AppVersion.NAME}'") && gradle.contains("versionCode ${AppVersion.CODE}"))
    }
}
