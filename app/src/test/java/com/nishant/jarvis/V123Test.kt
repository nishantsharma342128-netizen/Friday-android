package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** v1.23 "Edit Anything" — pure logic: features, scene cuts, scores, near-dups, beats, reference style, recipes → EDL, commands. */
class V123Test {
    private val W = 64; private val H = 36

    private fun frame(seed: Int, r: Int, g: Int, b: Int, noise: Int = 20, shiftX: Int = 0, square: Int = -1): IntArray {
        val rnd = java.util.Random(seed.toLong())
        return IntArray(W * H) { i ->
            val x = i % W; val y = i / W
            val n = rnd.nextInt(noise + 1) - noise / 2
            val grad = ((x + shiftX) * 40 / W)
            var rr = (r + grad + n).coerceIn(0, 255); var gg = (g + n).coerceIn(0, 255); var bb = (b - grad + n).coerceIn(0, 255)
            if (square >= 0 && x in square until square + 10 && y in 10 until 22) { rr = 250; gg = 250; bb = 250 }
            (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
    }

    private fun sceneFrames(): List<MFrame> {
        val out = ArrayList<MFrame>(); var prev: IntArray? = null; var t = 0L
        val scenes = listOf(Triple(200, 40, 40), Triple(30, 160, 60), Triple(40, 60, 210))
        for ((k, c) in scenes.withIndex()) for (i in 0 until 6) {
            val px = frame(k * 100 + i, c.first, c.second, c.third, square = 5 + i * 6)
            out.add(MFeatures.of(t, W, H, px, prev)); prev = px; t += 500
        }
        return out
    }

    @Test fun sceneCutsOnSyntheticSequence() {
        val f = sceneFrames()
        assertEquals(listOf(6, 12), MSceneCut.cuts(f))
        val shots = MSceneCut.shots(f, 9_000)
        assertEquals(3, shots.size)
        assertEquals(2750L, shots[0].e); assertEquals(5750L, shots[1].e); assertEquals(9_000L, shots[2].e)
        // no false cuts inside a moving shot
        assertTrue(f.drop(1).take(5).all { it.motion > 0.5f })
    }

    @Test fun sharpnessMotionExposureAndShake() {
        val checker = IntArray(W * H) { i -> if (((i % W) / 2 + (i / W) / 2) % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        val flat = IntArray(W * H) { 0xFF808080.toInt() }
        val sharp = MFeatures.of(0, W, H, checker); val blur = MFeatures.of(0, W, H, flat)
        assertTrue(sharp.sharp > 1000f * (blur.sharp + 1))
        assertTrue(MScore.sharpNorm(sharp.sharp) > 0.9f && MScore.sharpNorm(blur.sharp) < 0.05f)
        assertTrue(MScore.exposureNorm(125f) > 0.99f && MScore.exposureNorm(10f) < 0.2f)
        // a static pair has no motion; a moving square does
        val a = frame(1, 100, 100, 100, noise = 0, square = 10); val b = frame(1, 100, 100, 100, noise = 0, square = 30)
        assertEquals(0f, MFeatures.of(500, W, H, a, a).motion, 0.001f)
        assertTrue(MFeatures.of(500, W, H, b, a).motion > 1f)
        // shake: alternating shifts → high, steady pan → low
        fun fr(sx: Float) = MFrame(0, FloatArray(64), 100f, 128f, 0.3f, 0f, 0L, 5f, 5f, 5f, sx, 0f)
        assertTrue(MScore.shake(listOf(fr(0f), fr(8f), fr(-8f), fr(8f), fr(-8f), fr(8f))) > 0.6f)
        assertTrue(MScore.shake(listOf(fr(0f), fr(4f), fr(4f), fr(4f), fr(4f), fr(4f))) < 0.1f)
    }

    @Test fun segmentsScoreTheBetterSceneHigher() {
        val f = sceneFrames()
        // speech in the middle scene
        val pcm = ShortArray(16000 * 9) { i -> if (i in 16000 * 3 until 16000 * 6) (sin(2 * PI * 180 * i / 16000) * 9000 * (if ((i / 1600) % 2 == 0) 1.0 else 0.3)).toInt().toShort() else 0 }
        val au = MAudio.of(pcm)
        val segs = MScore.segments(0, f, au, 9_000)
        assertEquals(3, segs.size)
        assertTrue(segs[1].speech > 0.6f); assertTrue(segs[0].speech < 0.1f)
        assertTrue("speech scene scores higher", segs[1].score > segs[0].score)
        assertTrue(segs[1].why().contains("baat"))
        // speech spans: one span around 3–6 s
        val sp = au.speechSpans()
        assertEquals(1, sp.size); assertTrue(abs(sp[0].s - 3000) <= 200 && abs(sp[0].e - 6000) <= 200)
        // long shots split into ≤4 s windows
        val one = (0 until 20).map { MFeatures.of(it * 500L, W, H, frame(it, 120, 120, 120)) }
        assertTrue(MScore.segments(0, one, null, 10_000).all { it.len <= 4_000 })
    }

    @Test fun nearDuplicateRemoval() {
        val px = frame(5, 150, 90, 40)
        val f1 = MFeatures.of(0, W, H, px); val f2 = MFeatures.of(0, W, H, frame(6, 150, 90, 40))   // same shot, other noise
        val f3 = MFeatures.of(0, W, H, frame(7, 20, 60, 220, shiftX = 30))
        assertTrue(MFeatures.hamming(f1.dhash, f2.dhash) <= 10)
        val a = MSeg(0, 0, 3000, score = 2f, dhash = f1.dhash, hist = f1.hist)
        val b = MSeg(1, 0, 3000, score = 1.5f, dhash = f2.dhash, hist = f2.hist)
        val c = MSeg(2, 0, 3000, score = 1f, dhash = f3.dhash, hist = f3.hist)
        val kept = MScore.dedupe(listOf(b, a, c))
        assertEquals(listOf(a, c).map { it.key }.toSet(), kept.map { it.key }.toSet())
    }

    private fun clicks(bpm: Float, secs: Int, rate: Int = 16000, offsetMs: Int = 120): ShortArray {
        val pcm = ShortArray(rate * secs); val period = 60f / bpm
        var t = offsetMs / 1000f
        val rnd = java.util.Random(3)
        while (t < secs) { val o = (t * rate).toInt(); for (k in 0 until rate / 100) if (o + k < pcm.size) pcm[o + k] = ((sin(2 * PI * 1500 * k / rate) * 0.6 + (rnd.nextFloat() - 0.5) * 0.4) * 20000 * (1 - k / (rate / 100f))).toInt().toShort(); t += period }
        for (i in pcm.indices) pcm[i] = (pcm[i] + (rnd.nextInt(200) - 100)).coerceIn(-32768, 32767).toShort()
        return pcm
    }

    @Test fun beatDetectionOnClickTracks() {
        for (bpm in listOf(90f, 120f, 128f, 140f)) {
            val r = MBeats.detect(clicks(bpm, 12), 16000)
            assertEquals("bpm $bpm", bpm, r.bpm, 3f)
            // beats land on the clicks (offset 120 ms)
            val period = 60_000f / bpm
            val mid = r.beats.filter { it in 2000..10000 }
            assertTrue(mid.isNotEmpty())
            for (b in mid) { val ph = ((b - 120) % period + period) % period; assertTrue("phase $ph", ph < 40 || period - ph < 40) }
        }
        assertEquals(0f, MBeats.detect(ShortArray(1000), 16000).bpm, 0f)
        val ext = MBeats.extend(listOf(100L, 600L), 120f, 3000)
        assertEquals(listOf(100L, 600L, 1100L, 1600L, 2100L, 2600L), ext)
    }

    private fun hist(k: Int) = FloatArray(64).also { it[k % 64] = 1f }

    @Test fun referenceStyleFromSyntheticMetadata() {
        // 20 s reference at 2 fps, a new shot every 1 s (on the 120 BPM beat grid), one fade to black, warm, captions at the bottom band
        val f = ArrayList<MFrame>()
        for (i in 0 until 40) {
            val t = i * 500L + 250
            val shot = (t / 1000).toInt()
            val bands = FloatArray(12) { if (it == 9) 0.2f else 0.01f }
            val dark = i == 21
            f.add(MFrame(t, hist(shot * 5), 400f, if (dark) 8f else 140f, 0.35f, 0.12f, shot.toLong() * 0x9E3779B97F4A7C15uL.toLong(), 30f, 20f, 20f, 0f, 0f, bands))
        }
        val beats = (0 until 40).map { it * 500L }
        val r = MRefExtract.extract(f, 2f, 1080, 1920, 20_000, beats, 120f, null)
        assertEquals(MAspect.P9_16, r.aspect)
        assertTrue(abs(r.medianShotMs - 1000L) <= 260L)
        assertTrue("avg ${r.avgShotMs}", r.avgShotMs in 800..1300)
        assertTrue("on beat ${r.cutOnBeat}", r.cutOnBeat >= 0.9f)
        assertTrue(r.captions); assertEquals("bottom", r.captionBand)
        assertEquals(MTone.WARM, r.tone)
        assertTrue((r.transitions[MTrans.FADE] ?: 0) >= 1)
        assertTrue(r.card().size == 8 && r.card()[0].contains("Cut speed"))
        // the edit built from it copies the rhythm/aspect/beat
        val clips = (0 until 4).map { MClip(it, "u$it", "c$it", 20_000) }
        val segs = clips.flatMap { c -> (0 until 5).map { k -> MSeg(c.id, k * 4000L, k * 4000L + 4000, sharp = 0.8f, motion = 0.4f, exposure = 0.9f, score = 1f + k * 0.1f + c.id * 0.05f, dhash = (c.id * 10 + k).toLong() * 0x5851F42D4C957F2DL) } }
        val edl = MPlan.build(clips, segs, MParams(type = MType.REEL, useRef = true), r, MBeats.extend(listOf(0L), 120f, 60_000))
        assertEquals(MAspect.P9_16, edl.aspect)
        assertTrue("out ${edl.outMs}", abs(edl.outMs - 20_000L) <= 600L)
        val avg = edl.shots.sumOf { it.outLen } / edl.shots.size
        assertTrue("avg shot $avg", avg in 500..1600)
        assertTrue(edl.matched.any { it.startsWith("✂️") })
    }

    // ---- recipes → EDL
    private val beats120 = MBeats.extend(listOf(0L), 120f, 600_000)
    private fun tenClips(): Pair<List<MClip>, List<MSeg>> {
        val clips = (0 until 10).map { MClip(it, "content://v/$it", "clip$it.mp4", 20_000) }
        val segs = clips.flatMap { c -> (0 until 5).map { k ->
            val sc = 0.5f + ((c.id * 7 + k * 3) % 11) / 10f
            MSeg(c.id, k * 4000L, k * 4000L + 4000, sharp = 0.7f, motion = 0.2f + (k % 3) * 0.2f, exposure = 0.9f, faces = if (c.id % 2 == 0) 0.6f else 0f,
                loud = 0.4f, speech = if (c.id < 3) 0.7f else 0.05f, score = sc, peakMs = k * 4000L + 2000, dhash = (c.id * 100 + k).toLong() * 0x9E3779B97F4A7C15uL.toLong())
        } }
        return clips to segs
    }
    private fun contiguous(e: MEdl) {
        var t = 0L
        for (s in e.shots) { assertEquals(t, s.outS); assertTrue(s.outE > s.outS); assertTrue(abs(((s.srcE - s.srcS) / s.speed).toLong() - s.outLen) <= 2); t = s.outE }
        assertEquals(t, e.outMs)
        // never text on the face/top except meme mode
        if (e.type != MType.MEME) assertTrue(e.texts.all { it.y >= 0.5f })
        // shots stay inside their source segments
        for (s in e.shots) if (!s.photo) assertTrue(s.srcS >= 0 && s.srcE <= 20_000)
    }

    @Test fun everyRecipeBuildsAValidEdl() {
        val (clips, segs) = tenClips()
        val speech = clips.associate { c -> c.id to (if (c.id < 3) listOf(Span(500, 3500), Span(4200, 9000), Span(12_000, 15_500)) else emptyList()) }
        for (t in MType.values()) {
            val e = MPlan.build(clips, segs, MParams(type = t, hook = "PHONE SE CODING"), null, beats120, speech)
            assertTrue("$t has shots", e.shots.isNotEmpty())
            contiguous(e)
            val r = MRecipes.of(if (t == MType.AUTO) e.type else t)
            assertEquals("$t aspect", r.aspect, e.aspect)
            if (r.targetMs > 0 && t != MType.BEFORE_AFTER) assertTrue("$t length ${e.outMs}", e.outMs in (r.targetMs * 0.9).toLong()..r.targetMs + 50)
            assertTrue(e.texts.any { it.text == "PHONE SE CODING" && it.y == MPlan.HOOK_Y })
        }
    }

    @Test fun beatSyncCutsLandOnBeats() {
        val (clips, segs) = tenClips()
        for (bpm in listOf(100f, 120f, 128f)) {
            val beats = MBeats.extend(listOf(37L), bpm, 600_000)
            val e = MPlan.build(clips, segs, MParams(type = MType.BEAT_SYNC, targetMs = 20_000), null, beats)
            contiguous(e)
            assertTrue(e.shots.size >= 8)
            for (s in e.shots.drop(1)) assertTrue("cut ${s.outS} on a beat ($bpm)", beats.any { abs(it - s.outS) <= 2 })
            assertTrue(e.outMs in 17_000..20_000)
            // faster cuts → more shots
            val fast = MPlan.build(clips, segs, MParams(type = MType.BEAT_SYNC, targetMs = 20_000, pace = 2.25f), null, beats)
            assertTrue(fast.shots.size > e.shots.size)
        }
    }

    @Test fun tenClipSelectionRespectsTargetAndSceneCount() {
        val (clips, segs) = tenClips()
        for (target in listOf(15_000L, 30_000L, 60_000L)) {
            val e = MPlan.build(clips, segs, MParams(type = MType.HIGHLIGHTS, targetMs = target), null, beats120)
            assertTrue("target $target got ${e.outMs}", e.outMs in (target - 1000)..target)
            assertTrue("variety", e.shots.map { it.clip }.toSet().size >= minOf(5, e.shots.size))
        }
        val five = MPlan.build(clips, segs, MParams(type = MType.REEL, maxScenes = 5), null, beats120)
        assertTrue(five.shots.size <= 5)
        assertTrue(five.notes.any { it.contains("best 5") })
        // hook first: the best-scored scene opens the reel
        val reel = MPlan.build(clips, segs, MParams(type = MType.REEL), null, beats120)
        val best = segs.maxByOrNull { MPlan.rescore(it, MRecipes.of(MType.REEL).weights) }!!
        assertEquals(best.clip, reel.shots.first().clip)
        // not enough material → honest note, no padding
        val short = MPlan.build(clips.take(1), segs.filter { it.clip == 0 }.take(2), MParams(type = MType.REEL, targetMs = 60_000), null, beats120)
        assertTrue(short.outMs <= 8_000); assertTrue(short.notes.any { it.contains("maanga tha") })
        // his manual order is kept
        val order = listOf(segs[7].key, segs[2].key, segs[30].key)
        val man = MPlan.build(clips, segs.filter { it.key in order }, MParams(type = MType.MONTAGE), null, beats120, order = order)
        assertEquals(order, man.shots.map { "${it.clip}:${segs.first { s -> s.clip == it.clip && it.srcS >= s.s && it.srcE <= s.e }.s}" })
    }

    @Test fun tutorialKeepsSpeechOnlyAndSlowMoDoublesLength() {
        val (clips, segs) = tenClips()
        val speech = mapOf(0 to listOf(Span(500, 3500), Span(4200, 9000)), 1 to listOf(Span(1000, 2000)))
        val e = MPlan.build(clips.take(2), segs.filter { it.clip < 2 }, MParams(type = MType.TUTORIAL), null, emptyList(), speech)
        assertEquals(3, e.shots.size)
        assertEquals(3000L + 4800 + 1000, e.outMs)
        assertTrue(e.captions); assertTrue(e.notes.any { it.contains("Pauses hata") })
        // slow motion: action shots at 0.5x, output time = 2× source
        val slow = MPlan.build(clips, segs, MParams(type = MType.MONTAGE, slowMo = true), null, beats120)
        contiguous(slow)
        assertTrue(slow.shots.any { it.speed == 0.5f && it.outLen == (it.srcE - it.srcS) * 2 })
        assertTrue(slow.shots.filter { it.speed != 1f }.none { it.sourceAudio })
    }

    @Test fun memeAndBeforeAfter() {
        val (clips, segs) = tenClips()
        val m = MPlan.build(clips, segs, MParams(type = MType.MEME, memeTop = "jab bug mila", memeBottom = "aur fix ho gaya"), null, beats120)
        assertTrue(m.texts.any { it.kind == "meme_top" && it.y < 0.2f && it.text == "JAB BUG MILA" })
        assertTrue(m.texts.any { it.kind == "meme_bottom" && it.y > 0.8f })
        assertTrue(m.shots.any { it.zoom >= 1.2f }); assertTrue(m.sfx.any { it.name == "bass" })
        val ba = listOf(MClip(0, "a", "room_before.mp4", 10_000), MClip(1, "b", "room_after.mp4", 10_000))
        val bs = listOf(MSeg(0, 0, 8000, score = 1f), MSeg(1, 0, 8000, score = 1f))
        val e = MPlan.build(ba, bs, MParams(type = MType.AUTO), null, emptyList())
        assertEquals(MType.BEFORE_AFTER, e.type)
        assertEquals(listOf("BEFORE", "AFTER"), e.shots.map { it.label })
        assertEquals(MTrans.WIPE, e.shots[1].transIn)
        assertTrue(e.texts.count { it.kind == "label" } == 2)
    }

    @Test fun autoModePicksARecipeFromContent() {
        assertEquals(MType.TUTORIAL, MRecipes.auto(MRecipes.Stats(2, 0, 120_000, 0.7f, 0.1f, 0.05f, 0f)))
        assertEquals(MType.REEL, MRecipes.auto(MRecipes.Stats(3, 0, 60_000, 0.5f, 0.2f, 0.6f, 0f)))
        assertEquals(MType.VLOG, MRecipes.auto(MRecipes.Stats(8, 0, 400_000, 0.4f, 0.3f, 0.5f, 0f)))
        assertEquals(MType.BEAT_SYNC, MRecipes.auto(MRecipes.Stats(10, 0, 200_000, 0.05f, 0.6f, 0.1f, 0.7f)))
        assertEquals(MType.MONTAGE, MRecipes.auto(MRecipes.Stats(10, 7, 60_000, 0f, 0.1f, 0.1f, 0f)))
        assertEquals(MType.HIGHLIGHTS, MRecipes.auto(MRecipes.Stats(5, 0, 100_000, 0.1f, 0.2f, 0.1f, 0.1f)))
    }

    @Test fun estimateOffersFastModeForTenClips() {
        val ten = MultiEstimate.seconds(10 * 60_000L, 10, false)
        assertTrue(ten > 150); assertTrue(MultiEstimate.shouldOfferFast(600_000, 10))
        assertTrue(MultiEstimate.seconds(600_000, 10, true) < ten / 2)
        assertFalse(MultiEstimate.shouldOfferFast(60_000, 2))
        assertEquals("~5 minute", MultiEstimate.hinglish(290))
    }

    // ---- Hinglish commands (15+)
    private fun ops(t: String) = MCommands.parse(t).ops

    @Test fun hinglishEditCommands() {
        val a = MCommands.parse("in sab se ek 30 sec ki reel bana is reference jaisi")
        assertTrue(a.isNew && a.multi)
        assertTrue(a.ops.containsAll(listOf(MCommands.Op.Type(MType.REEL), MCommands.Op.Length(30_000), MCommands.Op.UseRef(true))))
        val b = MCommands.parse("10 videos se vlog bana 1 minute ka")
        assertTrue(b.isNew && b.multi); assertTrue(b.ops.containsAll(listOf(MCommands.Op.Type(MType.VLOG), MCommands.Op.Length(60_000))))
        val c = MCommands.parse("beat sync montage bana is gaane pe")
        assertTrue(c.ops.contains(MCommands.Op.Type(MType.BEAT_SYNC))); assertTrue(c.ops.contains(MCommands.Op.Music("own"))); assertTrue(c.isNew)
        assertEquals(listOf(MCommands.Op.Scenes(5)), ops("sirf best 5 scenes rakh"))
        assertEquals(listOf(MCommands.Op.SlowMo(true)), ops("slow motion daal"))
        assertEquals(listOf(MCommands.Op.Pace(true)), ops("zyada fast cuts"))
        assertEquals(listOf(MCommands.Op.Captions(false)), ops("captions hata"))
        assertEquals(listOf(MCommands.Op.Music("next")), ops("music badal"))
        assertEquals(listOf(MCommands.Op.Color(MTone.WARM)), ops("colour warm kar"))
        assertEquals(listOf(MCommands.Op.Color(MTone.BW)), ops("black and white kar do"))
        assertTrue(ops("landscape mein kar").contains(MCommands.Op.Ratio(MAspect.L16_9)))
        assertTrue(ops("1080p mein export karo").containsAll(listOf(MCommands.Op.Quality(true), MCommands.Op.Render)))
        assertTrue(ops("ek meme video bana in clips se").contains(MCommands.Op.Type(MType.MEME)))
        assertTrue(ops("before after video bana").contains(MCommands.Op.Type(MType.BEFORE_AFTER)))
        assertTrue(ops("tutorial bana pauses hata ke").contains(MCommands.Op.Type(MType.TUTORIAL)))
        assertTrue(ops("sab videos se highlights bana 45 second ka").containsAll(listOf(MCommands.Op.Type(MType.HIGHLIGHTS), MCommands.Op.Length(45_000))))
        assertTrue(ops("kuch bhi bana de in videos se").contains(MCommands.Op.Type(MType.AUTO)))
        assertEquals(listOf(MCommands.Op.Music("none")), ops("music hata do"))
        assertEquals(listOf(MCommands.Op.Pace(false)), ops("thoda slow cuts kar"))
        assertEquals(listOf(MCommands.Op.Transitions(MTrans.CUT)), ops("transitions hata do"))
        assertEquals(listOf(MCommands.Op.Sfx(false)), ops("sfx hatao"))
        assertTrue(ops("aadha minute ki reel bana").contains(MCommands.Op.Length(30_000)))
        assertTrue(ops("hook likho 'PHONE SE APP'").any { it is MCommands.Op.Hook && it.text.equals("phone se app", true) })
        assertTrue(ops("square size mein kar").contains(MCommands.Op.Ratio(MAspect.S1_1)))
        assertTrue(ops("slow motion hata do").contains(MCommands.Op.SlowMo(false)))
    }

    @Test fun commandRoutingDoesNotStealSingleVideoCommands() {
        assertTrue(MCommands.isMultiStart("in sab se ek 30 sec ki reel bana is reference jaisi"))
        assertTrue(MCommands.isMultiStart("Friday, 10 videos se vlog bana 1 minute ka"))
        assertTrue(MCommands.isMultiStart("beat sync montage bana is gaane pe"))
        assertTrue(MCommands.isMultiStart("kuch bhi bana de"))
        // the v1.4/v1.5 single-video editor keeps these
        assertFalse(MCommands.isMultiStart("video edit karo"))
        assertFalse(MCommands.isMultiStart("is video jaisa edit karo"))
        assertFalse(MCommands.isMultiStart("captions hatao"))
        assertFalse(MCommands.isMultiStart("music lagao"))
        assertFalse(MCommands.isMultiStart("aaj ka mausam kaisa hai"))
    }

    @Test fun commandsApplyToParams() {
        var p = MParams(type = MType.REEL)
        p = MCommands.apply(p, ops("in sab se ek 30 sec ki reel bana is reference jaisi"), true)
        assertEquals(MType.REEL, p.type); assertEquals(30_000L, p.targetMs); assertTrue(p.useRef)
        p = MCommands.apply(p, ops("zyada fast cuts"), false); assertEquals(1.5f, p.pace, 0.01f)
        p = MCommands.apply(p, ops("music badal"), false); assertEquals(1, p.musicIndex)
        p = MCommands.apply(p, ops("captions hata"), false); assertEquals(false, p.captions)
        p = MCommands.apply(p, ops("colour warm kar"), false); assertEquals(MTone.WARM, p.tone)
        assertEquals(30_000L, p.targetMs)
        val r = MPlan.recipe(p, MType.REEL, null)
        assertEquals("loop_hiphop", r.music); assertFalse(r.captions); assertEquals(MTone.WARM, r.tone)
        assertTrue(r.maxShot < MRecipes.of(MType.REEL).maxShot)
        // a new edit resets per-edit choices
        val q = MCommands.apply(p, ops("10 videos se vlog bana 1 minute ka"), true)
        assertEquals(MType.VLOG, q.type); assertNull(q.captions); assertEquals(1f, q.pace, 0f)
        assertTrue(MCommands.describe(ops("zyada fast cuts")).contains("fast"))
    }

    @Test fun soundtrackMixAndCompatiblePlan() {
        val f = java.io.File.createTempFile("v123mix", ".wav")
        val frames = 48000                       // 1 s
        val voice = ShortArray(frames) { if (it in 12000..36000) (sin(2 * PI * 200 * it / 48000) * 12000).toInt().toShort() else 0 }
        val music = ShortArray(9600 * 2) { (sin(2 * PI * 100 * (it / 2) / 48000) * 20000).toInt().toShort() }
        val env = FloatArray(50) { if (it in 15..45) 0.1f else 1f }
        val sfx = mapOf("pop" to ShortArray(4800) { 30000 })
        MultiRender.streamMix(f, frames, voice, 2f, music, 1.5f, env, sfx, listOf(SfxCue(900, "pop", 0f), SfxCue(5000, "pop", 0f)))
        val (rate, ch, s) = AudioBed.readWav(f.readBytes())
        assertEquals(48000, rate); assertEquals(2, ch); assertEquals(frames * 2, s.size)
        assertTrue("limited", s.all { abs(it.toInt()) <= 31700 })
        assertTrue("sfx at 0.9 s", abs(s[2 * 44000].toInt()) > 20000)
        f.delete()
        // compatible fallback keeps every shot's output length (audio stays in sync) with no slow motion
        val clips = listOf(MClip(0, "a", "a", 20_000))
        val e = MPlan.build(clips, listOf(MSeg(0, 0, 8000, motion = 0.8f, score = 1f), MSeg(0, 8000, 16000, motion = 0.8f, score = 2f, dhash = 99L)), MParams(type = MType.MONTAGE, slowMo = true), null, emptyList())
        assertTrue(e.shots.any { it.speed == 0.5f })
        val c = MultiRender.compatible(e, clips)
        assertTrue(c.shots.all { it.speed == 1f }); assertEquals(e.outMs, c.outMs); assertEquals(e.shots.map { it.outLen }, c.shots.map { it.outLen })
    }
}
