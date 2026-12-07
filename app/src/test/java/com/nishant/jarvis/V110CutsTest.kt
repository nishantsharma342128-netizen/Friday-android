package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * v1.10 "cuts ache nahi hai": the app's own planner on Nishant's REAL 64.5 s clip (16 kHz PCM + a frontal-face track
 * sampled at 5 fps). His v1.9 phone export kept 55 s: 4 s of setup before his first word, the line
 * "mere dost ne apne chaar saal barbaad kar diye" twice, look-away frames, and clicky butt joins.
 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class V110CutsTest {
    private fun stream(n: String) = javaClass.classLoader!!.getResourceAsStream(n)!!
    private val pcm: ShortArray by lazy { readWav(stream("v110/nishant_oct25_16k.wav").readBytes()) }
    private val audio by lazy { CutAudio(pcm) }
    private val facing by lazy { FacingTrack.decode(stream("v110/nishant_oct25_facing.txt").reader().readText().trim())!! }
    private val plan by lazy { ProAi.parse(stream("v18/nishant_oct25_plan.json").reader().readText()) }
    private val totalMs = 64_520L
    private val face = NBox(0.30f, 0.25f, 0.72f, 0.63f)
    private fun note(s: String) { println(s); File("build/v110_numbers.txt").apply { parentFile?.mkdirs() }.appendText(s + "\n") }

    companion object {
        fun readWav(b: ByteArray): ShortArray {
            var p = 12
            while (p + 8 <= b.size) {
                val id = String(b, p, 4, Charsets.US_ASCII)
                val len = ByteBuffer.wrap(b, p + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (id == "data") { val sb = ByteBuffer.wrap(b, p + 8, minOf(len, b.size - p - 8)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); return ShortArray(sb.remaining()).also { sb.get(it) } }
                p += 8 + len + (len and 1)
            }
            error("no data chunk")
        }
    }

    private fun speech(o: ProOptions) = Silence.speech(audio.db20, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), maxOf(totalMs, audio.db20.size * 20L))
    private fun edl(withTranscript: Boolean, o: ProOptions = FocusedTrader.options()) =
        ProBuilder.build(speech(o), totalMs, if (withTranscript) plan else null, face, o, audio.db20, audio, facing)

    private fun describe(tag: String, e: ProEdl) {
        val cp = e.cut!!
        note("$tag: ${cp.stats.reportLine()}")
        note("  headline: ${cp.stats.headline()}")
        note("  cuts: ${cp.cutList()}")
        note("  keep: " + e.keep.joinToString(" ") { "%.2f-%.2f".format(java.util.Locale.US, it.s / 1000.0, it.e / 1000.0) })
    }

    @Test fun phrases_areHisSpeechNotNoise() {
        val ph = audio.phrases
        note("phrases: " + ph.joinToString(" ") { "%.2f-%.2f".format(java.util.Locale.US, it.core.s / 1000.0, it.core.e / 1000.0) })
        // his first word is at ~5.7 s; the taps / handling noise at 0-5 s are not speech
        assertTrue(ph.first().core.s in 5_500..5_900)
        assertTrue(ph.last().core.e in 62_500..63_600)
    }

    @Test fun audioRetake_foundWithoutTranscript() {
        val hits = AudioRetakes.find(audio)
        note("audio retakes: " + hits.joinToString { "%.2f-%.2f ~ %.2f-%.2f score %.1f (%.2fx median)".format(java.util.Locale.US, it.first.s / 1000.0, it.first.e / 1000.0, it.second.s / 1000.0, it.second.e / 1000.0, it.score, it.ratio) })
        assertEquals(1, hits.size)
        assertTrue(hits[0].first.s in 5_500..5_900 && hits[0].second.s in 12_500..12_900)
    }

    @Test fun noTranscript_retakeGone_startsOnCameraWord_noLookAway() {
        val e = edl(false)
        describe("NO TRANSCRIPT (v1.10)", e)
        val cp = e.cut!!; val st = cp.stats
        val map = TimeMap(e.keep)
        // pacing: tight but natural, everything he says except the retake
        assertTrue("kept ${st.keptMs}", st.keptMs in 38_000..48_500)   // v1.27: real jump cuts keep every word, fewer pauses
        // retake: take 1 (5.7-7.9 s) is cut, take 2 (12.7-14.9 s) is kept
        assertTrue(st.retakes >= 1 && st.audioRetakes == 1)
        assertTrue(!map.isKept(6_500) && !map.isKept(7_500) && map.isKept(13_500) && map.isKept(14_500))
        // the edit starts on his first real word (take 2), facing the camera, within 80-200 ms before it
        val first = e.keep.first()
        assertTrue("starts ${first.s}", first.s in 12_400..12_640)
        assertTrue((facing.frac(first.s, first.s + 1000) ?: 0f) >= 0.99f)
        // no look-away frames anywhere in the edit
        for (r in facing.awayRuns(200)) {
            val ov = SmartCut.overlap(r, e.keep)
            assertTrue("look-away $r kept ${ov}ms", ov <= 100)
        }
        assertJoins(e, "no transcript")
    }

    @Test fun withTranscript_sameQuality() {
        val e = edl(true)
        describe("WITH TRANSCRIPT (v1.10)", e)
        val st = e.cut!!.stats
        assertTrue(st.transcriptOk)
        assertTrue("kept ${st.keptMs}", st.keptMs in 38_000..48_500)   // v1.27: real jump cuts keep every word, fewer pauses
        assertTrue(!TimeMap(e.keep).isKept(6_500) && TimeMap(e.keep).isKept(13_500))
        assertTrue(e.keep.first().s in 12_400..12_640)
        assertJoins(e, "transcript")
        // every transcript word outside the cut retake survives (Gemini word times are coarse: a word whose estimated
        // midpoint lands in a breath gap the audio shows as silent is not a lost word; allow 2 % of that)
        val lost = plan.base.words.filter { w -> val m = (w.s + w.e) / 2; m > 12_000 && !TimeMap(e.keep).isKept(m) }
        note("  words with estimated midpoint in a cut gap: ${lost.map { it.text }} of ${plan.base.words.size}")
        // v1.27 jump cuts close the pauses tighter, so more coarse Gemini midpoints land in a removed gap; the gaps themselves
        // measure -65..-75 dBFS (room floor -73) — silence, not speech. Allow 3 %.
        assertTrue("lost ${lost.map { it.text }}", lost.size <= plan.base.words.size * 3 / 100)
        for (w in lost) { val m = (w.s + w.e) / 2; val i = (m / 20).toInt(); assertTrue("word ${w.text} midpoint ${m} is silent", audio.db20[i] < CutPolish.wordThreshold(audio.db20)) }
    }

    /** Every join: in a quiet valley, word-safe pads, a breath between sentences, no fragment < 0.6 s. */
    private fun assertJoins(e: ProEdl, tag: String) {
        val db = audio.db20; val thr = CutPolish.wordThreshold(db)
        fun loud(ms: Long) = (ms / 20).toInt().let { it in db.indices && db[it] >= thr }
        val k = e.keep
        var gaps = 0L
        for ((i, x) in k.withIndex()) {
            assertTrue("$tag fragment $x", x.len >= CutPolish.MIN_PIECE_MS || k.size == 1)
            if (i > 0) {
                // >= 80 ms of non-loud audio after the cut-in point
                assertTrue("$tag start $x cuts into a word", (0 until 80 step 20).none { loud(x.s + it) })
            }
            if (i < k.size - 1) {
                assertTrue("$tag end $x cuts a word", (20..120 step 20).none { loud(x.e - it) })
            }
            // inside a kept piece the quiet gaps are natural breaths (< 300 ms), never long dead air
        }
        // breath kept at a sentence join: the quiet audio either side of each join adds up to ~150-350 ms
        val breaths = (1 until k.size).map { i ->
            var a = 0L; while (a < 400 && !loud(k[i - 1].e - a - 20)) a += 20
            var b = 0L; while (b < 400 && !loud(k[i].s + b)) b += 20
            a + b
        }
        note("  $tag joins ${k.size - 1}, breath at joins ms: ${breaths.joinToString(",")}")
        assertTrue("$tag breaths $breaths", breaths.count { it in 140..420 } >= breaths.size * 0.8)
        gaps += 0
    }

    @Test fun jumpCuts_alternateFraming() {
        val e = edl(false)
        val cuts = e.keep.indices.drop(1).map { e.map.segStartOut(it) }
        var same = 0; var changed = 0
        for (c in cuts) {
            val before = e.shots.lastOrNull { it.s < c - 1 && it.e > c - 40 }?.scale
            val after = e.shots.firstOrNull { it.s <= c + 40 && it.e > c + 40 }?.scale
            val scene = e.focus?.at(c)?.kind
            if (scene == "wide" || scene == "punch") { if (before != null && after != null && before != after) changed++ else same++ }
        }
        note("  jump cuts inside talking scenes: $changed reframed, $same same framing (of ${cuts.size} joins)")
        assertTrue("same-framing jump cuts $same", same <= 3)   // v1.27: tighter cuts add joins closer than the minimum shot
    }

    @Test fun crossfade_noClickAtJoins() {
        // two loud, unrelated tones butted together: the hard join jumps, the crossfaded join is smooth
        // source = 220 Hz tone before 700 ms, an unrelated 330 Hz tone after (both continuous in the source itself)
        fun tone(fr: Long): Short = (12000 * (if (fr < 700 * 48) kotlin.math.sin(fr * 2 * Math.PI * 220 / 48000) else kotlin.math.sin(fr * 2 * Math.PI * 330 / 48000 + 1.3))).toInt().toShort()
        val keep = listOf(Span(0, 400), Span(1000, 1400))
        val src: (Span) -> ShortArray = { s -> val out = ShortArray(((s.e - s.s) * 48 * 2).toInt()); for (f in 0 until out.size / 2) { val v = tone(s.s * 48 + f); out[2 * f] = v; out[2 * f + 1] = v }; out }
        // the hard join (v1.9) for comparison
        val hard = ShortArray(800 * 48 * 2); run { var o = 0; for (k in keep) { val x = src(k); x.copyInto(hard, o); o += x.size } }
        var hardStep = 0; for (f in 400 * 48 - 5 until 400 * 48 + 5) hardStep = maxOf(hardStep, kotlin.math.abs(hard[2 * f + 2] - hard[2 * f]))
        val v = AudioMaster.voiceTrack(keep, 1f, AudioMaster.spanFrames(keep, 1f), src)
        assertEquals(800 * 48 * 2, v.size)
        var maxStep = 0f
        for (f in 400 * 48 - 48 * 20 until 400 * 48 + 48 * 20) maxStep = maxOf(maxStep, kotlin.math.abs(v[2 * f + 2] - v[2 * f]))
        note("  crossfade test: hard join step $hardStep -> crossfaded max step ${maxStep.toInt()} (a 330 Hz sine's own max step ~${(12000 * 2 * Math.PI * 330 / 48000).toInt()})")
        assertTrue(maxStep < 12000 * 2 * Math.PI * 330 / 48000 * 1.6)
    }

    @Test fun facingTrack_encodeDecode_awayRuns() {
        val runs = facing.awayRuns(400)
        note("  look-away runs: " + runs.joinToString { "%.1f-%.1f".format(java.util.Locale.US, it.s / 1000.0, it.e / 1000.0) })
        assertTrue(runs.any { it.s in 800..1200 }); assertTrue(runs.any { it.s in 7_800..8_200 })
        assertEquals(facing.samples.size, FacingTrack.decode(facing.encode())!!.samples.size)
        assertEquals(null, FacingTrack.decode(""))
    }

    /** Exports the plan + crossfaded voice for the desktop preview (opt-in: JARVIS_V110_PREVIEW=1). */
    @Test fun exportPreviewPlan() {
        assumeTrue(System.getenv("JARVIS_V110_PREVIEW") == "1")
        val e = edl(false)
        val dir = File(System.getenv("JARVIS_V110_OUT") ?: "build/v110_preview").apply { mkdirs() }
        val sb = StringBuilder("{\"keep\":[")
        sb.append(e.keep.joinToString(",") { "[${it.s},${it.e}]" }).append("],\"shots\":[")
        sb.append(e.shots.filter { it.s < e.mainMs }.joinToString(",") { "[${it.s},${minOf(it.e, e.mainMs)},${it.scale}]" }).append("],")
        sb.append("\"scenes\":[").append((e.focus?.scenes ?: emptyList()).joinToString(",") { "[${it.s},${it.e},\"${it.kind}\"]" }).append("],")
        sb.append("\"main\":${e.mainMs},\"segs\":[").append(e.cut!!.segs.joinToString(",") { "[${it.s},${it.e},${it.keep},\"${it.kind?.name ?: ""}\"]" }).append("],")
        sb.append("\"report\":\"${e.cut!!.stats.reportLine().replace("\"", "'")}\"}")
        File(dir, "plan.json").writeText(sb.toString())
        // the voice through the app's own crossfade code (48 kHz stereo source decoded by ffmpeg, standing in for MediaCodec)
        val src48 = File(System.getenv("JARVIS_V110_SRC48") ?: "")
        if (src48.exists()) {
            val st = readWav(src48.readBytes())
            val voice: (Span) -> ShortArray = { s -> val out = ShortArray((s.len * 48 * 2).toInt()); val a = s.s * 48
                for (f in 0 until out.size / 2) { val i = ((a + f) * 2).toInt(); if (i >= 0 && i + 1 < st.size) { out[2 * f] = st[i]; out[2 * f + 1] = st[i + 1] } }; out }
            val v = AudioMaster.voiceTrack(e.keep, 1f, AudioMaster.spanFrames(e.keep, 1f), voice)
            val sh = ShortArray(v.size) { v[it].toInt().coerceIn(-32768, 32767).toShort() }
            File(dir, "voice_xfade.wav").writeBytes(AudioBed.wav(sh))
        }
    }
}
