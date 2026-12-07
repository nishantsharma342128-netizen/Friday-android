package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin

/** v1.12: Studio edits, the studio voice chain / master, and real Robolectric renders of the Studio screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V112StudioTest {
    private fun synth(): ProEdl {
        // 20 s talking clip, 4 phrases, a pause in the middle
        val words = ArrayList<Word>()
        var t = 300L
        for (i in 0 until 36) { if (i == 18) t += 1500; words.add(Word("word$i", t, t + 380, i % 6 == 5)); t += 460 }
        val plan = ProPlan(AiPlan(words, "PHONE SE PYTHON?!", setOf("word3"), emptyList(), "t", "d", emptyList()))
        val db = FloatArray(1100) { i -> val ms = i * 20L; if (words.any { ms >= it.s && ms < it.e }) -18f else -55f }
        val speech = Silence.speech(db, Silence.Opts(), 22000)
        return ProBuilder.build(speech, 22000, plan, NBox(0.3f, 0.2f, 0.7f, 0.5f), FocusedTrader.options(ProOptions()), db)
    }

    @Test fun editsRoundTripAndApply() {
        val e0 = synth()
        assertNotNull("hook is on in the default style", e0.hook)
        val map = e0.map
        val p0 = e0.pages[1]
        val ed = StudioEdits(capText = mapOf(Studio.pageKey(map, p0) to "PYTHON FREE MEIN"), capHidden = setOf(Studio.pageKey(map, e0.pages[2])),
            layers = listOf(TextLayer(1, "2 APPS", map.toSrc(4000), 2000, 0.5f, 0.2f, 0.09f, ProOptions.YELLOW)), addSfx = listOf(map.toSrc(5000) to "ding"),
            clipGain = listOf(e0.keep[0] to -6f), splits = listOf(1234L))
        val back = StudioEdits.decode(ed.encode())
        assertEquals(ed, back)
        val e1 = Studio.apply(e0, back, "@phonetocode")
        assertEquals(e0.pages.size - 1, e1.pages.size)
        assertEquals(listOf("PYTHON", "FREE", "MEIN"), e1.pages[1].words.map { it.text })
        assertTrue(e1.pages[1].words.zipWithNext().all { (a, b) -> a.s <= b.s })
        assertEquals(1, e1.layers.size); assertTrue(abs(e1.layers[0].t - 4000) < 50)
        assertTrue(e1.sfx.any { it.name == "ding" && abs(it.t - 5000) < 50 })
        assertEquals(-6f, e1.keepGainDb!![0])
        val end = e1.endCard!!
        assertTrue(end.e <= e1.mainMs && end.e - end.s >= 1800)
        assertTrue("click + bell on the subscribe tap", e1.sfx.any { it.name == "click" && it.t == end.tapAt } && e1.sfx.any { it.name == "ding" && it.t == end.tapAt + 170 })
        assertTrue("no Instagram CTA card under the end card", e1.cards.none { it.kind == "cta" })
        assertTrue("a visual beat at least every 4 s, got ${Studio.maxGap(e1)}", Studio.maxGap(e1) <= 4000)
        // timeline model
        val m = TimelineModel(e1, back.splits)
        assertTrue(m.clips.size >= e1.keep.size)
        assertEquals(e1.pages.size, m.caps.size)
        assertTrue(m.over.any { it.key == "end" } && m.over.any { it.key == "hook" } && m.over.any { it.key == "layer:1" })
        assertNotNull(m.hit(TimelineModel.CAPS, e1.pages[0].s + 10, 50))
        assertNull(StudioEdits.decode("garbage").let { if (it == StudioEdits()) null else it })
        // options JSON keeps the studio string
        val o = e0.opt.copy(studio = back.encode())
        assertEquals(o.studio, ProOptionsJson.fromJson(ProOptionsJson.toJson(o)).studio)
    }

    @Test fun voiceChainAndMaster() {
        val n = 48000 * 6
        val st = FloatArray(n * 2) { i -> val f = i / 2; val tt = f / 48000.0; val env = if ((f / 12000) % 2 == 0) 1.0 else 0.02; (env * 9000 * sin(2 * Math.PI * 220 * tt) + 300 * sin(2 * Math.PI * 7000 * tt) + 40 * sin(f * 12.9898)).toFloat() }
        val r = VoiceChain.process(st)
        assertTrue(r.toString(), st.all { !it.isNaN() })
        val m = Master.process(st)
        val peak = st.maxOf { abs(it) } / 32768.0
        assertTrue("ceiling ${20 * kotlin.math.log10(peak)}", 20 * kotlin.math.log10(peak) <= Master.CEIL_DB + 0.05)
        val l = VoiceChain.lufsStereo(st)
        assertTrue("$m -> $l", l > -16.5 && l < -13.0)
    }

    // ------------------------------------------------------------------ screens
    private fun save(b: Bitmap, name: String) { val f = File("build/screens/$name.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun shot(a: android.app.Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val v = a.window.decorView
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(2340, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); save(b, name)
    }

    @Test fun studioScreens() {
        Prefs.onboarded = true; Prefs.introSeen = true
        val dirName = System.getenv("JARVIS_PROOF112")
        val e: ProEdl; val db: FloatArray?; val frames: File?
        if (dirName != null) {
            val dir = File(dirName)
            val wav = File(dir, "raw16k.wav").readBytes(); val sb = ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); val pcm = ShortArray(sb.remaining()).also { sb.get(it) }
            val o = FocusedTrader.options(ProOptions())
            db = Silence.frameDb(pcm, 16000)
            val speech = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), pcm.size / 16L)
            val face = File(dir, "face.txt").readText().trim().split(Regex("\\s+")).map { it.toFloat() }.let { NBox(it[0], it[1], it[2], it[3]) }
            e = Studio.apply(ProBuilder.build(speech, pcm.size / 16L, ProAi.parse(File(dir, "plan.json").readText()), face, o, db, CutAudio.of(pcm), FacingTrack.decode(null)),
                StudioEdits(layers = listOf(TextLayer(1, "4 SAAL?!", 20000, 2200, 0.5f, 0.17f, 0.10f, ProOptions.YELLOW), TextLayer(2, "🔥", 20000, 2200, 0.82f, 0.30f, 0.15f, 0, emoji = true))), "@phonetocode")
            frames = File(dir, "frames2")
        } else { e = synth(); db = null; frames = null }
        fun still(src: Long): Bitmap? = frames?.let { BitmapFactory.decodeFile(File(it, "f%04d.jpg".format((src / 500 + 1).toInt())).path) }
        val tcache = HashMap<Long, Bitmap?>()
        val thumbs = { src: Long -> val k = src / 500; tcache.getOrPut(k) { still(src)?.let { Bitmap.createScaledBitmap(it, 54, 96, true) } } }
        val m = e.map
        val shots = listOf(
            Triple("v112_studio_main", null as TSel?, 6000L),
            Triple("v112_studio_clip_selected", TSel(TimelineModel.VIDEO, minOf(2, e.keep.size - 1)), m.segStartOut(minOf(2, e.keep.size - 1)) + 400),
            Triple("v112_studio_caption_selected", TSel(TimelineModel.CAPS, 12), e.pages.getOrNull(12)?.let { it.s + 150 } ?: 9000L),
            Triple("v112_studio_text_layer", TSel(TimelineModel.OVER, TimelineModel(e).over.indexOfFirst { it.key == "layer:1" }), m.toOut(20000) + 700),
            Triple("v112_studio_endcard", TSel(TimelineModel.OVER, TimelineModel(e).over.indexOfFirst { it.key == "end" }), (e.endCard?.tapAt ?: 0L) + 400),
        )
        for ((name, sel, at) in shots) {
            val a = Robolectric.buildActivity(StudioActivity::class.java).setup().get()
            a.demo(e, still(m.toSrc(at)), db, thumbs, sel, at)
            shot(a, name)
        }
        val a = Robolectric.buildActivity(StudioActivity::class.java).setup().get()
        a.demo(e, still(m.toSrc(6000)), db, thumbs, null, 6000)
        a.demoProgress(0.62f, "Video bana rahi hoon… 62% (baaki ~40 sec)")
        shot(a, "v112_studio_export_progress")
    }
}
