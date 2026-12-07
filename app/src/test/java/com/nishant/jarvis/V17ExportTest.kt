package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

/** v1.7 staged export: ladder, time warp, premixed soundtrack, report persistence, honest degradation names. */
class V17ExportTest {
    private val src = java.io.File("src/main/java/com/nishant/jarvis/ProEngine.kt").readText()
    private val stageFn = src.substring(src.indexOf("fun exportStage("), src.indexOf("private fun codecNames"))

    @Test fun ladderIsRichestFirstAndEndsCutOnly() {
        val l = ExportStage.ladder(1080)
        assertEquals("S1-pro", l.first().id)
        assertEquals(1080, l.first().width); assertEquals(1920, l.first().height)
        assertEquals(720, l[1].width); assertEquals(1280, l[1].height)
        assertTrue(l.last().cutOnly)
        // every non-final stage carries captions
        for (s in l.dropLast(1)) assertNotEquals(s.id, OverlayLevel.NONE, s.overlay)
        // overlay never gets richer going down; neither does resolution
        for (i in 1 until l.size) assertTrue(l[i].overlay.ordinal >= l[i - 1].overlay.ordinal)
        for (i in 1 until l.size - 1) assertTrue(l[i].width <= l[i - 1].width)
        assertEquals(720, l.last().width)   // the cut-only stage is the one proven on the M06 (720p)
    }

    @Test fun ladderDropsDuplicateStagesForA720pSource() {
        val l = ExportStage.ladder(ExportStage.nativeSide(720, 1280))
        assertEquals(listOf("S1-pro", "S3-nograde", "S4-captions", "S5-captions", "S6-cutonly"), l.map { it.id })
        assertEquals(720, ExportStage.nativeSide(1280, 720))
        assertEquals(1080, ExportStage.nativeSide(2160, 3840))
        assertEquals(540, ExportStage.nativeSide(320, 568))
        assertEquals(478, ExportStage.even(479))
        assertEquals(540, ExportStage.nativeSide(478, 850))
    }

    @Test fun diagnosticMatrixTestsOneFeatureAtATime() {
        val m = ExportStage.diagnosticMatrix(720)
        val bare = m.first()
        assertEquals(OverlayLevel.NONE, bare.overlay); assertFalse(bare.grade || bare.zoom || bare.speed)
        assertTrue(m.any { it.id == "D6-audioTrack" && it.audio == AudioRoute.TRACK && it.overlay == OverlayLevel.NONE })
        assertTrue(m.any { it.grade && it.overlay == OverlayLevel.NONE })
        assertTrue(m.any { it.cutOnly })
        assertTrue(m.any { it.id == "D9-fullPro" })
        assertEquals("D10-legacyV16", m.last().id)
    }

    @Test fun degradationsAreNamed() {
        val l = ExportStage.ladder(1080)
        assertTrue(l[0].missing(true, true, true, true, 1080).isEmpty())
        val s4 = l.first { it.id == "S4-captions" }.missing(true, true, true, true, 1080)
        assertTrue(s4.toString(), s4.containsAll(listOf("B-roll", "colour grade", "zoom punch-ins", "speed-up", "1080p se 720p")))
        assertFalse(s4.contains("music"))
        val cut = l.last().missing(true, true, true, true, 1080)
        assertTrue(cut.containsAll(listOf("captions/hook/graphics", "music", "SFX")))
        // an edit without B-roll is not told B-roll is missing
        assertFalse(l.first { it.id == "S4-captions" }.missing(false, true, true, true, 720).contains("B-roll"))
    }

    @Test fun timeWarpMapsEditTimeToStageTime() {
        val same = TimeWarp(10_000, 10_500, 1.1f, 1.1f)
        assertEquals(10_500, same.stageOutMs); assertEquals(4321, same.toEdl(4321))
        val slow = TimeWarp(10_000, 10_500, 1.1f, 1f)   // stage dropped the speed-up
        assertEquals(11_000, slow.stageMainMs); assertEquals(11_500, slow.stageOutMs)
        assertEquals(5_000, slow.toEdl(5_500)); assertEquals(10_200, slow.toEdl(11_200))
        for (t in listOf(0L, 1234L, 9_999L, 10_300L)) assertTrue(abs(slow.toEdl(slow.toStage(t)) - t) <= 1)
    }

    @Test fun spanFramesNeverDrift() {
        val keep = (0 until 37).map { Span(it * 1000L, it * 1000L + 333 + it * 7) }
        for (sp in listOf(1f, 1.1f, 1.25f)) {
            val f = AudioMaster.spanFrames(keep, sp)
            val total = keep.sumOf { it.len }
            assertEquals(Math.round(total * 48.0 / sp).toInt(), f.sum())
        }
    }

    private fun tone(frames: Int, hz: Double = 440.0) = ShortArray(frames * 2) { (sin(2 * Math.PI * hz * (it / 2) / 48000) * 12000).toInt().toShort() }

    @Test fun sonicStretchKeepsPitchAndExactLength() {
        val inp = tone(48000)
        val out = AudioMaster.stretch(inp, 1.1f, Math.round(48000 / 1.1).toInt())
        assertEquals(Math.round(48000 / 1.1).toInt() * 2, out.size)
        // zero crossings per second unchanged (pitch kept) within 3%
        fun zc(a: ShortArray, from: Int, to: Int): Int { var n = 0; for (i in from + 2 until to step 2) if ((a[i - 2] < 0) != (a[i] < 0)) n++; return n }
        val zin = zc(inp, 4800, 4800 + 2 * 24000); val zout = zc(out, 4800, 4800 + 2 * 24000)
        assertTrue("in $zin out $zout", abs(zin - zout) <= zin * 0.03)
        // not silent
        assertTrue(out.copyOfRange(2000, 40000).maxOf { abs(it.toInt()) } > 8000)
    }

    @Test fun soundtrackIsExactlyStageLongAndCarriesVoiceAndBed() {
        val keep = listOf(Span(0, 2000), Span(3000, 4500), Span(6000, 7000))
        val tail = Span(9000, 9500)
        val edlSpeed = 1.1f
        val map = ProMap(keep, edlSpeed)
        val edlOut = map.mainMs + tail.len
        val bed = ShortArray((edlOut * 48 * 2).toInt()) { 1000 }
        for (stageSpeed in listOf(1.1f, 1f)) {
            val warp = TimeWarp(map.mainMs, edlOut, edlSpeed, stageSpeed)
            val pcm = AudioMaster.render(keep, tail, warp, 0f, { s -> tone((s.len * 48).toInt()) }, bed)
            val expectFrames = AudioMaster.spanFrames(keep, stageSpeed).sum() + 500 * 48
            assertEquals(expectFrames * 2, pcm.size)
            assertTrue("${pcm.size / 2 / 48} vs ${warp.stageOutMs}", abs(pcm.size / 2 / 48 - warp.stageOutMs) <= 2)
            // voice present in the main part, only the bed (≈1000) in the tail
            val vmax = pcm.copyOfRange(10_000, 40_000).maxOf { abs(it.toInt()) }
            assertTrue("voice $vmax", vmax > 8000)
            val tailPart = pcm.copyOfRange(pcm.size - 400 * 96, pcm.size - 5 * 96)   // bed is edl.outMs long (ms-truncated): last ms may be pad
            assertTrue("tail ${tailPart.minOrNull()}..${tailPart.maxOrNull()} speed $stageSpeed", tailPart.all { abs(it - 1000) < 60 })
        }
    }

    @Test fun newGraphHasNoneOfTheRiskyV16Parts() {
        assertFalse(stageFn.contains("FrameDropEffect"))
        assertFalse(stageFn.contains("createExperimentalSpeedChangingEffect"))
        assertFalse(stageFn.contains("GainProcessor")); assertFalse(stageFn.contains("LimiterProcessor"))
        assertTrue(stageFn.contains("Effects(emptyList(), fx)"))          // no composition audio processors
        assertTrue(stageFn.contains("setRemoveAudio(true)"))              // video sequence carries no audio
        assertTrue(stageFn.contains("SpeedChangeEffect(edl.speed)"))      // video-only speed, no audio coupling
        assertTrue(stageFn.contains("stage.width, stage.height, warp"))   // overlay sized to the output frame
        assertTrue(stageFn.contains("STALL_NO_PROGRESS"))
    }

    @Test fun probeCoversTheOpeningSeconds() {
        val keep = listOf(Span(0, 1000), Span(2000, 3000), Span(5000, 9000))
        val p = ProEngine.probeSpans(keep, 1f, 3000)
        assertEquals(3, p.size); assertEquals(Span(5000, 6000), p[2])
        val q = ProEngine.probeSpans(keep, 1.1f, 3000)
        assertEquals(5000L, q[2].s); assertTrue(q[2].e.toString(), abs(q[2].e - 6300) <= 2)
    }

    @Test fun reportKeepsTheExactProErrorAfterAFallbackSucceeds() {
        val log = ExportLog("SM-M066B", 36, "720x1280 rot0 video/hevc 64s")
        var saved = ""
        log.onChange = { saved = log.text() }
        log.add("audio", "master", true, 900, "70500ms")
        log.add("S1-pro", "probe", false, 1200, ExportSupport.diagnostic("ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED(5001)",
            RuntimeException("wrap", IllegalStateException("glCompileShader failed for /data/user/0/com.nishant.jarvis/x.glsl"))))
        log.add("S3-nograde", "probe", true, 900, "120KB")
        log.add("S3-nograde", "full", true, 64000, "9000KB")
        log.final = "S3-nograde"; log.degraded = listOf("colour grade")
        val t = log.text()
        assertEquals(t, saved.substringBefore("Result:") + t.substring(t.indexOf("Result:")))
        assertTrue(t, t.contains("Pro error: S1-pro probe: ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED(5001)"))
        assertTrue(t, t.contains("glCompileShader failed"))
        assertFalse(t, t.contains("/data/user"))
        assertTrue(t.contains("Missing vs full pro: colour grade"))
        assertTrue(t.contains("PASS S3-nograde full"))
    }

    @Test fun diagnosticCleansSecretsButKeepsTheMessage() {
        val d = ExportSupport.diagnostic("REMUX", IllegalArgumentException("bad track https://x.com/a?key=abc /storage/emulated/0/DCIM/a.mp4 api_key=" + "AIza" + "SyD012345678901234567890123456789 user@mail.com"))
        assertTrue(d, d.startsWith("REMUX | IllegalArgumentException: bad track"))
        for (bad in listOf("x.com", "storage", "AIza", "mail.com", "abc")) assertFalse("$bad in $d", d.contains(bad))
        assertTrue(ExportSupport.fatal("ERROR_CODE_IO_FILE_NOT_FOUND(2005) | x"))
        assertFalse(ExportSupport.fatal("ERROR_CODE_ENCODING_FAILED(4001)"))
    }
}
