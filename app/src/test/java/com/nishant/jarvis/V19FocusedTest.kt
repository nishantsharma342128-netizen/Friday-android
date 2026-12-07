package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** v1.9: Focused Trader preset + scene director + local reference learning (RefLearn) on real reels. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class V19FocusedTest {
    private fun res(n: String) = javaClass.classLoader!!.getResource("v18/$n")!!.readText()
    private val db: FloatArray by lazy { res("nishant_oct25_db20.txt").trim().split(Regex("\\s+")).map { it.toFloat() }.toFloatArray() }
    private val totalMs get() = db.size * 20L
    private val face = NBox(0.30f, 0.25f, 0.72f, 0.63f)
    private fun note(s: String) { println(s); File("build/v19_numbers.txt").apply { parentFile?.mkdirs() }.appendText(s + "\n") }

    private fun focusedEdl(o: ProOptions = FocusedTrader.options().copy(broll = true, stockOptIn = true)): ProEdl {   // v1.27: stock is opt-in
        val speech = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), totalMs)
        return ProBuilder.build(speech, totalMs, ProAi.parse(res("nishant_oct25_plan.json")), face, o, db)
    }

    @Test fun preset_isDefaultAndEncodesGuide() {
        val o = FocusedTrader.options()
        assertEquals(FocusedTrader.ID, o.scenes); assertEquals(CapStyle.KEYWORD, o.capStyle); assertEquals(1.0f, o.speed)
        assertEquals("warm", o.grade); assertEquals("split", o.brollMode); assertTrue(o.hook /* v1.12: hook first (his recipe) */); assertTrue(o.capY in 0.72f..0.74f)
        assertEquals(1.25f, FocusedTrader.PUNCH_SCALE); assertTrue(FocusedTrader.isDefault(null)); assertTrue(FocusedTrader.isDefault("focused trader"))
        // a v1.8 saved profile (no "scenes" key) keeps its cut settings; JSON round trip keeps the style
        val back = ProOptionsJson.fromJson(ProOptionsJson.toJson(o))
        assertEquals(FocusedTrader.ID, back.scenes); assertEquals(CapStyle.KEYWORD, back.capStyle)
        val classic = ProOptionsJson.fromJson(ProOptionsJson.toJson(ProOptions()))
        assertNull(classic.scenes)
    }

    @Test fun director_realClip_v18PlanKept_andChangesEvery2to4s() {
        val classic = focusedEdl(ProOptions())
        val e = focusedEdl()
        // the v1.8 planner is untouched: identical kept spans
        assertEquals(classic.keep, e.keep); assertEquals(classic.mainMs, e.mainMs)
        val fp = e.focus; assertNotNull(fp); fp!!
        note("v19 focused: main=${e.mainMs} " + fp.summary())
        // speech from frame 0, punch-in first, snap wide inside 0.4-1 s
        assertEquals("punch", fp.scenes[0].kind); assertEquals(0L, fp.scenes[0].s); assertTrue(fp.scenes[0].e in 400L..1000L)
        assertEquals(0L, e.keep.first().let { e.map.toOut(it.s) })
        // a visual change every 2-4 s (the hook punch and the CTA are the only exceptions)
        val body = fp.scenes.drop(1).dropLast(1)
        for (s in body) assertTrue("scene ${s.kind} ${s.s}-${s.e}", s.e - s.s in 1500L..4200L)
        assertTrue(fp.count("split") >= 2); assertTrue(fp.count("paper") >= 1); assertTrue(fp.count("screen") >= 1)
        assertEquals("cta", fp.scenes.last().kind); assertEquals(e.mainMs, fp.scenes.last().e)
        assertNotNull(e.tail)    // 0.5 s thumbnail end
        // whoosh on every graphic / layout change, low music, keyword captions at chest level
        for (s in fp.scenes.filter { it.kind in setOf("split", "paper", "screen", "cta") }) assertTrue(e.sfx.any { it.name == "whoosh" && kotlin.math.abs(it.t - s.s) < 200 })
        assertTrue(e.layout.capY in 0.70f..0.80f)
        assertTrue(e.broll.all { it.mode == "split" }); assertTrue(e.cards.map { it.kind }.toSet().containsAll(listOf("paper", "screen", "cta")))
    }

    @Test fun captions_neverOverFace_andSplitMovesFaceDown() {
        val e = focusedEdl(); val cam = e.camera()
        var t = 0L
        while (t < e.mainMs) {
            val f = cam.faceOut(t)!!
            if (cam.inSplit(t)) {
                assertTrue("split face top ${f.t} at $t", f.t >= ProPainter.SPLIT_PANEL - 0.01f)
                assertTrue(ProPainter.SPLIT_CAP_Y + 0.05f <= f.t + 0.02f)
            } else assertTrue("caption over face at $t: face b=${f.b} cap=${e.layout.capY}", e.layout.capY - ProLayout.CAP_H / 2 >= f.b)
            t += 100
        }
    }

    @Test fun keywordCaption_split() {
        fun pg(vararg w: String, emph: Set<Int> = emptySet()) = CapPage(0, 1000, w.mapIndexed { i, x -> CapWord(x, i * 200L, i * 200L + 180, i in emph) }, 0)
        assertEquals("skill" to "ek par", FocusDirector.keyText(pg("ek", "skill", "par")) to FocusDirector.ctxText(pg("ek", "skill", "par")))
        assertEquals("Python", FocusDirector.keyText(pg("aaj", "Python", "seekha", emph = setOf(1))))
        assertEquals("", FocusDirector.keyText(pg("hai")))
        assertEquals("", FocusDirector.ctxText(pg("hai")))
        assertEquals("FOCUS", FocusDirector.ctaWord(listOf(pg("focus", "karo", emph = setOf(0)), pg("skill", "pe", "focus"))))
    }

    @Test fun degrade_stageWithoutCamera_splitBecomesPip_andNoFaceMove() {
        val e = focusedEdl()
        val noZoom = ProEngine.stageEdl(e, zoom = false, level = OverlayLevel.FULL)
        assertTrue(noZoom.broll.all { it.mode == "pip" }); assertTrue(noZoom.focus!!.splits.isEmpty())
        val light = ProEngine.stageEdl(e, zoom = true, level = OverlayLevel.LIGHT)
        assertTrue(light.broll.isEmpty()); assertTrue(light.focus!!.splits.isEmpty())
        val full = ProEngine.stageEdl(e, zoom = true, level = OverlayLevel.FULL)
        assertTrue(full.focus!!.splits.isNotEmpty())
    }

    // ---------------------------------------------------------------- local reference learning on 2 real reels
    private fun decode(mp4: File): Triple<List<StyleAnalyzer.Frame>, ShortArray, Long> {
        val pv = ProcessBuilder("ffmpeg", "-v", "error", "-i", mp4.path, "-t", "90", "-vf", "fps=5,scale=72:128", "-f", "rawvideo", "-pix_fmt", "rgb24", "-").start()
        val raw = pv.inputStream.readBytes(); pv.waitFor()
        val n = raw.size / (72 * 128 * 3)
        val frames = (0 until n).map { i -> StyleAnalyzer.Frame(72, 128, IntArray(72 * 128) { p -> val o = (i * 72 * 128 + p) * 3; (0xFF shl 24) or ((raw[o].toInt() and 255) shl 16) or ((raw[o + 1].toInt() and 255) shl 8) or (raw[o + 2].toInt() and 255) }) }
        val pa = ProcessBuilder("ffmpeg", "-v", "error", "-i", mp4.path, "-t", "90", "-ac", "1", "-ar", "16000", "-f", "s16le", "-").start()
        val ab = pa.inputStream.readBytes(); pa.waitFor()
        val sb = ByteBuffer.wrap(ab).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); val pcm = ShortArray(sb.remaining()).also { sb.get(it) }
        return Triple(frames, pcm, n * 200L)
    }

    private fun learn(id: String): RefReport? {
        val f = File(System.getenv("JARVIS_REF_DIR") ?: "/home/user/tab/files/ref_focused_trader", "$id.mp4")
        if (!f.exists()) return null
        val (fr, pcm, dur) = decode(f)
        return RefLearn.analyze(fr, 5f, pcm, dur, "Focused Trader ref $id").also { note("v19 ref $id: " + it.hinglish() + " | changes=${it.changes} capH=${it.capHeightFrac} textFrac=${it.textFrac} bedUnder=${it.musicUnderDb}dB sfx/min=${it.sfxPerMin}") }
    }

    /** Style guide: shot 2.2-4.1 s (median 3.3), captions chest (~60-65 %), -14 LUFS, low music bed, punch-ins present. */
    @Test fun refLearn_twoFocusedTraderReels_nearGuide() {
        val ids = listOf("DdUBNrWJBWU", "Dd1hAl_piF5")
        val reps = ids.mapNotNull { learn(it) }
        assumeTrue(reps.size == 2)
        for (r in reps) {
            assertTrue("avg shot ${r.avgShotSec}", r.avgShotSec in 1.6f..5.0f)
            assertTrue("lufs ${r.lufs}", r.lufs in -18f..-11f)
            assertTrue("caption y ${r.capY}", r.capY in 0.50f..0.80f)
            assertTrue("punch-ins ${r.punchIns}", r.punchIns >= 1)
            assertEquals("music ${r.music} ${r.musicUnderDb}", "low", r.music)
            assertTrue("cuts ${r.changes}", r.changes >= 8)
            assertTrue(r.hinglish().startsWith("cuts har "))
            val o = RefLearn.options(r, ProOptions())
            assertEquals(FocusedTrader.ID, o.scenes)
            // saved as a named preset and read back
            val store = StylePresets.put("{}", r.name, r.profile)
            assertNotNull(StylePresets.get(store, r.name))
        }
    }
}
