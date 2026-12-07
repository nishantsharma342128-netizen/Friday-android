package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs
import kotlin.math.round

/** v1.27 real jump cuts, captions, export size, B-roll policy — on Nishant's real Oct 29 take (8 kHz fixture of nishant_oct29_raw.mp4). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V127Test {
    companion object {
        fun wav(name: String = "v127/nishant_oct29_8k.wav"): Pair<ShortArray, Int> {
            val b = V127Test::class.java.classLoader!!.getResource(name)!!.readBytes()
            fun i32(o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)
            var p = 12; var rate = 8000
            while (p + 8 <= b.size) {
                val id = String(b, p, 4, Charsets.US_ASCII); val len = i32(p + 4)
                if (id == "fmt ") rate = i32(p + 12)
                if (id == "data") { val n = minOf(len, b.size - p - 8) / 2; return ShortArray(n) { ((b[p + 8 + 2 * it].toInt() and 255) or (b[p + 9 + 2 * it].toInt() shl 8)).toShort() } to rate }
                p += 8 + len + (len and 1)
            }
            error("no data chunk")
        }
        fun up16(p: ShortArray) = ShortArray(p.size * 2) { p[it / 2] }
        /** speech instants checked by ear/transcript in the raw take (s): every one must survive the cut */
        val SPOKEN = listOf(20_500L, 25_500, 29_800, 32_000, 34_500, 39_300, 44_500, 49_000, 53_000, 55_000)
        const val SIL_DB = -45f        // his speech peaks ~ -5 dBFS, the room ~ -70 dBFS
    }

    private fun outSilence(pcm: ShortArray, sr: Int, keep: List<Span>): Long {
        val r = JumpCut.render(pcm, sr, keep)
        val db = Silence.frameDb(r, sr, 20)
        var best = 0L; var run = 0L
        for (v in db) { if (v < SIL_DB) { run += 20; best = maxOf(best, run) } else run = 0 }
        return best
    }

    @Test fun beforeAfterOnHisTake() {
        val (pcm, sr) = wav()
        val total = pcm.size * 1000L / sr
        assertTrue("fixture is the 65.5 s take", total in 65_000..66_000)
        val p = JumpCut.fromPcm(pcm, sr, total, CutStrength.NORMAL)
        assertTrue(p.vadOk)
        val first = p.keep.first().s
        assertTrue("leading ~19.8 s of fiddling removed (first kept $first)", first in 19_000..19_950)
        assertTrue("tail removed (last kept ${p.keep.last().e})", p.keep.last().e <= 57_000)
        for (t in SPOKEN) assertTrue("spoken instant $t kept", p.keep.any { t in it.s..it.e })
        assertTrue("output ${p.outMs} ms = voiced speech + pads", p.outMs in 24_000..32_000)
        val sil = outSilence(pcm, sr, p.keep)
        assertTrue("longest silence left inside the edit = $sil ms", sil <= 350)
        val st = JumpCut.stats(p.keep, total)
        assertTrue(st.pausesRemoved >= 6)
        assertTrue(st.line().startsWith("Pauses removed: ${st.pausesRemoved} · saved "))
        // the v1.26 energy-only detector on the same take, for the report
        val old = Silence.speech(Silence.frameDb(pcm, sr, 20), Silence.Opts(padMs = 130, minSilenceMs = 300), total)
        val light = JumpCut.fromPcm(pcm, sr, total, CutStrength.LIGHT)
        val tight = JumpCut.fromPcm(pcm, sr, total, CutStrength.TIGHT)
        assertTrue(tight.outMs < p.outMs && p.outMs < light.outMs)
        File("build/v127_numbers.txt").writeText(buildString {
            append("raw ${total} ms\n")
            append("v1.26 energy speech: first ${old.first().s} ms, ${old.size} spans, ${old.sumOf { it.len }} ms\n")
            for ((n, q) in listOf("light" to light, "normal" to p, "tight" to tight)) append("$n: out ${q.outMs} ms, pieces ${q.keep.size}, first ${q.keep.first().s}, last ${q.keep.last().e}, maxSilence ${outSilence(pcm, sr, q.keep)} ms, ${JumpCut.stats(q.keep, total).line()}\n")
            append("normal keep: " + p.keep.joinToString(" ") { "${it.s}-${it.e}" } + "\n")
        })
    }

    @Test fun smartCutPlannerUsesJumpCuts() {
        val (p8, _) = wav()
        val pcm = up16(p8)
        val total = pcm.size * 1000L / 16000
        val audio = CutAudio(pcm, 16000)
        val o = ProOptions()
        val speech = Silence.speech(Silence.frameDb(pcm, 16000), Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), total)
        val cp = SmartCut.plan(speech, total, total, emptyList(), emptyList(), o, audio, null, null)
        assertTrue("planner lead cut (first ${cp.keep.first().s})", cp.keep.first().s >= 19_000)
        val out = cp.keep.sumOf { it.len }
        assertTrue("planner output $out", out in 22_000..34_000)
        assertTrue("planner leaves no pause > 350 ms", outSilence(pcm, 16000, cp.keep) <= 350)
        for (t in SPOKEN) assertTrue("spoken $t kept by the planner", cp.keep.any { t in it.s..it.e })
        val off = SmartCut.plan(speech, total, total, emptyList(), emptyList(), o.copy(cutPauses = false), audio, null, null)
        assertTrue("cuts OFF keeps the take", off.keep.sumOf { it.len } > 60_000)
        File("build/v127_planner.txt").writeText("planner normal: out $out ms, pieces ${cp.keep.size}: " + cp.keep.joinToString(" ") { "${it.s}-${it.e}" } +
            "\n" + JumpCut.stats(cp.keep, total).line() + "\n")
    }

    private fun synth(): ShortArray {
        val sr = 16000
        val parts = ArrayList<Pair<Boolean, Int>>()   // voiced?, ms
        listOf(false to 1000, true to 1000, false to 200, true to 800, false to 400, true to 800, false to 1000, true to 600, false to 1800, false to 1500).forEach { parts.add(it) }
        val out = ArrayList<Short>()
        val rnd = java.util.Random(7)
        var ph = 0.0
        for ((v, ms) in parts) for (i in 0 until sr * ms / 1000) {
            val s = if (v) { ph += 150.0 / sr; val saw = (ph - Math.floor(ph)) * 2 - 1; 0.3 * saw } else rnd.nextGaussian() * 0.0003
            out.add((s * 32767).toInt().toShort())
        }
        // a loud click (noise, no pitch) in the long gap after the last burst
        val at = sr * 5800 / 1000 + sr * 800 / 1000
        for (i in 0 until sr * 60 / 1000) out[at + i] = (rnd.nextGaussian() * 0.4 * 32767).toInt().coerceIn(-32768, 32767).toShort()
        return out.toShortArray()
    }

    @Test fun syntheticGapsStrengthsFramesAndClick() {
        val pcm = synth(); val total = pcm.size * 1000L / 16000
        val n = JumpCut.fromPcm(pcm, 16000, total, CutStrength.NORMAL)
        val l = JumpCut.fromPcm(pcm, 16000, total, CutStrength.LIGHT)
        val t = JumpCut.fromPcm(pcm, 16000, total, CutStrength.TIGHT)
        assertEquals("normal: 0.4 s + 1.0 s gaps cut, 0.2 s breath kept", 2, n.pausesRemoved)
        assertEquals("light keeps the 0.4 s gap", 1, l.pausesRemoved)
        assertEquals("tight cuts the 0.2 s gap too", 3, t.pausesRemoved)
        assertTrue("lead silence trimmed", n.keep.first().s in 850..1000)
        assertTrue("click dropped (last kept ${n.keep.last().e})", n.keep.last().e < 6_000)
        val fm = 1000.0 / 30
        for (k in n.keep) for (x in listOf(k.s, k.e)) if (x != total) assertTrue("frame boundary $x", abs(x - round(x / fm) * fm) < 1.01)
        val r = JumpCut.render(pcm, 16000, n.keep)
        val firstJoin = ((n.keep[0].len) * 16).toInt()
        assertTrue("crossfade starts the next piece from 0", abs(r[firstJoin].toInt()) < 200)
    }

    @Test fun fillersAndTighten() {
        assertTrue(JumpCut.isFiller("umm")); assertTrue(JumpCut.isFiller("Umm,")); assertTrue(JumpCut.isFiller("aaa")); assertTrue(JumpCut.isFiller("hmm")); assertTrue(JumpCut.isFiller("uh"))
        assertFalse(JumpCut.isFiller("aap")); assertFalse(JumpCut.isFiller("aa")); assertFalse(JumpCut.isFiller("hum")); assertFalse(JumpCut.isFiller("job"))
        val speech = listOf(Span(1000, 4000))
        val words = listOf(Word("agar", 1000, 1400), Word("umm", 2000, 2400), Word("tum", 2500, 2900))
        val p = JumpCut.plan(speech, 6000, CutStrength.NORMAL, JumpCut.fillerSpans(words))
        assertEquals(1, p.fillersRemoved)
        assertTrue(p.keep.none { 2200L in it.s..it.e })
        val k = JumpCut.tighten(listOf(Span(0, 6000)), p)
        assertEquals(p.keep.size, k.size)
        assertEquals(listOf(Span(0, 6000)), JumpCut.tighten(listOf(Span(0, 6000)), p.copy(vadOk = false)))
    }

    @Test fun captionLinesPlacementRoman() {
        val text = "agar tum IT field mein job kar rahe ho to tumhari job bhi jaane wali hai"
        val ws = text.split(" ").mapIndexed { i, w -> Word(w, i * 300L, i * 300L + 260) }
        val lines = CaptionFit.lines(ws)
        assertTrue(lines.all { it.words.size in 2..4 })
        assertEquals(text, lines.joinToString(" ") { it.text })
        assertTrue(lines.all { it.text.length <= 24 })
        assertEquals(0.73f, CaptionFit.safeY(null), 0.001f)
        val face = NBox(0.25f, 0.18f, 0.75f, 0.68f)
        val y = CaptionFit.safeY(face)
        assertTrue(y in 0.70f..0.86f); assertFalse(CaptionFit.overlapsFace(face, y))
        assertTrue(CaptionFit.safeY(NBox(0.3f, 0.1f, 0.7f, 0.5f)) in 0.72f..0.74f)
        assertTrue(CaptionFit.fontPx(720) >= 60f)
        val r = CaptionFit.roman("अगर तुम आईटी")
        assertFalse(TextUtil.hasDevanagari(r)); assertTrue(r.isNotBlank())
        val dl = CaptionFit.lines(listOf(Word("जॉब", 0, 300), Word("जाने", 300, 600), Word("वाली", 600, 900)))
        assertFalse(dl.any { TextUtil.hasDevanagari(it.text) })
    }

    @Test fun captionTapToFix() {
        val ws = listOf(Word("to", 100, 300), Word("bas", 300, 500), Word("fab", 500, 800))
        val f1 = CaptionFix.edit(emptyMap(), ws, "to bas Tab")
        assertEquals("Tab", f1[500L]); assertEquals("to bas Tab", CaptionFix.apply(ws, f1).joinToString(" ") { it.text })
        val f2 = CaptionFix.edit(emptyMap(), ws, "Tab")
        assertEquals(listOf("Tab"), CaptionFix.apply(ws, f2).map { it.text })
        val o = ProOptions(cutStrength = "tight", stockOptIn = true, broll = true, upscale1080 = true, capFix = f1)
        val back = ProOptionsJson.fromJson(ProOptionsJson.toJson(o))
        assertEquals("tight", back.cutStrength); assertTrue(back.stockOptIn); assertTrue(back.upscale1080); assertEquals(f1, back.capFix)
        val old = ProOptionsJson.fromJson(org.json.JSONObject().put("cut", true))
        assertEquals("normal", old.cutStrength); assertFalse(old.stockOptIn); assertFalse(old.upscale1080)
    }

    @Test fun exportNeverDownscales() {
        assertEquals(720, ExportPolicy.shortSide(720, 1280))
        assertEquals(1080, ExportPolicy.shortSide(1080, 1920))
        assertEquals(1080, ExportPolicy.shortSide(720, 1280, upscale1080 = true))
        assertEquals(480, ExportPolicy.shortSide(480, 854))
        assertEquals(720 to 1280, ExportPolicy.size(720, 1280))
        assertEquals(1080 to 1920, ExportPolicy.size(720, 1280, true))
        assertTrue(ExportPolicy.bitrate(1080) in 8_000_000..10_000_000)
        assertTrue(ExportPolicy.bitrate(720) >= 5_000_000)
        assertEquals(48000, ExportPolicy.AUDIO_RATE)
        assertFalse(ExportPolicy.downscales(720, 1280, 720)); assertTrue(ExportPolicy.downscales(720, 1280, 540))
        val native = ExportStage.nativeSide(720, 1280)
        val l = ExportStage.ladder(native)
        assertTrue("no fallback below his 720: " + l.joinToString { it.describe() }, l.all { it.width >= 720 })
        assertEquals(1080, ExportStage.ladder(native, 1080).first().width)
    }

    @Test fun versionIs127() {   // v1.33: was pinned to 1.31 (stale since v1.32); v1.45.1: a patch release (x.y.z) takes one extra code
        assertTrue(AppVersion.CODE >= 33)
        val parts = AppVersion.NAME.split('.'); val minor = parts[1].toInt()
        // v1.46: codes stay one ahead after the 1.45.1 patch; v1.48.1 (code 52) is a second patch → one more from then on
        // v1.49.1 (code 54) is a third patch → one more again
        // v1.49.2 (code 55) is a fourth patch → one more again
        val patch = if (parts.size > 2) parts[2].toIntOrNull() ?: 0 else 0
        // v1.57.1 (code 64) is a fifth patch → one more again; v1.57.2 (code 65) a sixth → one more again; v1.57.3 (code 66) a seventh
        // v1.60.1 (code 70) is an eighth patch → one more again; v1.60.2 (code 71) a ninth → one more again; v1.61.1 (code 73) a tenth
        // v1.61.2 (code 74) an eleventh → one more again; v1.61.3 (code 75) a twelfth → one more again
        val off = when { minor >= 68 || (minor == 67 && patch >= 1) -> 17; minor >= 66 || (minor == 65 && patch >= 1) -> 16; minor >= 65 || (minor == 64 && patch >= 1) -> 15; minor >= 62 || (minor == 61 && patch >= 3) -> 14; minor == 61 && patch >= 2 -> 13; minor == 61 && patch >= 1 -> 12; minor >= 61 || (minor == 60 && patch >= 2) -> 11; minor == 60 && patch >= 1 -> 10; minor >= 58 || (minor == 57 && patch >= 3) -> 9; minor == 57 && patch >= 2 -> 8; minor == 57 && patch >= 1 -> 7; minor >= 50 || (minor == 49 && patch >= 2) -> 6; minor == 49 && parts.size > 2 -> 5; minor >= 49 || (minor == 48 && parts.size > 2) -> 4; parts.size > 2 || minor >= 46 -> 3; else -> 2 }
        assertTrue(minor <= AppVersion.CODE - off)   // v2.2: this table stops at v1.61; later builds only have to be newer
    }

    @Test fun noRandomStockByDefault() {
        assertFalse(BrollPolicy.stockAllowed(ProOptions()))
        assertFalse(BrollPolicy.stockAllowed(ProOptions(broll = true)))
        assertTrue(BrollPolicy.stockAllowed(ProOptions(broll = true, stockOptIn = true)))
        val ws = listOf(Word("ye", 4600, 4800), Word("coding", 4800, 5300), Word("kar", 5300, 5500))
        assertTrue(BrollPolicy.relevant("programmer computer", 5000, ws))
        assertFalse(BrollPolicy.relevant("woman white shirt", 5000, ws))
        assertFalse(BrollPolicy.relevant("programmer computer", 20_000, ws))
        // his oct 25 plan (Gemini asked for stock B-roll): default options -> no stock slot, classic and Focused Trader
        val res = { n: String -> javaClass.classLoader!!.getResource("v18/$n")!!.readText() }
        val db = res("nishant_oct25_db20.txt").trim().split(" ").map { it.toFloat() }.toFloatArray()
        val plan = ProAi.parse(res("nishant_oct25_plan.json"))
        val o = ProOptions()
        val speech = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), 64_520)
        assertTrue(ProBuilder.build(speech, 64_520, plan, null, o, db).broll.isEmpty())
        val f = ProBuilder.build(speech, 64_520, plan, null, FocusedTrader.options(o), db)
        assertTrue("focused trader: split beats become his own cards/zooms", f.broll.isEmpty())
    }
}
