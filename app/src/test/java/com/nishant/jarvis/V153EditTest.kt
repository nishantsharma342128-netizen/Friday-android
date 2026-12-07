package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/**
 * v1.53 FRIDAY fixes from his first v1.52 export (12:33 PM): caption sync (captions ran 0.5–1.6 s early), mid-word joins,
 * "tumne hataya" on FRIDAY's own cuts, stutters. Fixture: his Nov 1 raw take's Gemini plan (V151Test); the real audio test runs only
 * with JARVIS_RAW_PCM (16 kHz mono s16le of raw_nov1, local only, never bundled).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V153EditTest {
    private fun planJson() = javaClass.getResourceAsStream("/v151/nishant_nov1_plan.json")!!.readBytes().toString(Charsets.UTF_8)
    private fun plan(json: String = planJson()) = ProAi.parse(json)
    private val face = NBox(0.33f, 0.30f, 0.67f, 0.52f)

    /** The drift measured on his export: Gemini times early by 0.3 s at the start growing to 1.5 s at the end. */
    private fun drifted(json: String): String {
        val o = JSONObject(json); val a = o.getJSONArray("segments")
        for (i in 0 until a.length()) { val s = a.getJSONObject(i); val t = s.getDouble("s"); val d = 0.3 + 1.2 * (t / 62.9)
            s.put("s", Math.max(0.0, t - d)); s.put("e", Math.max(0.05, s.getDouble("e") - d)) }
        return o.toString()
    }
    /** Synthetic audio: speech exactly where [truth] says. */
    private fun dbOf(totalMs: Long, truth: List<Word>): FloatArray {
        val db = FloatArray((totalMs / 20).toInt()) { -60f }
        for (w in truth) for (f in (w.s / 20).toInt() until (w.e / 20).toInt()) if (f in db.indices) db[f] = -18f + (f % 3)
        return db
    }

    @Test fun a_alignRecoversDriftedTranscript_synthetic() {
        val truth = plan().base.words
        val total = 62_900L
        val db = dbOf(total, truth)
        val dWords = plan(drifted(planJson())).base.words
        assertEquals(truth.size, dWords.size)
        val before = truth.indices.map { abs(dWords[it].s - truth[it].s) }
        val r = SpeechAlign.align(dWords, db, total)
        assertTrue(r.applied)
        val after = truth.indices.map { abs(r.words[it].s - truth[it].s) }
        val within = after.count { it <= 150 }.toDouble() / after.size
        val msg = "before avg ${before.average().toLong()} ms (worst ${before.max()}), after avg ${after.average().toLong()} ms (worst ${after.max()}), within150 ${"%.0f".format(within * 100)}%"
        File("build/v153").mkdirs(); File("build/v153/caption_sync_synthetic.txt").writeText(msg + "\n")
        assertTrue(msg, before.average() > 500)
        assertTrue(msg, within >= 0.85)
        assertTrue(msg, after.average() <= 120)
        // monotonic
        assertTrue((1 until r.words.size).all { r.words[it].s >= r.words[it - 1].s })
        // an already-good transcript barely moves
        val r2 = SpeechAlign.align(truth, db, total)
        assertTrue(truth.indices.map { abs(r2.words[it].s - truth[it].s) }.average() <= 60)
    }

    /** Out-time starts of caption words vs the true word starts mapped through the same cut map (matched in order by text). */
    private fun capErrors(pages: List<CapPage>, truth: List<Word>, map: ProMap): List<Long> {
        val out = ArrayList<Long>(); var k = 0
        for (p in pages) for (cw in p.words) {
            val n = Transcript.norm(cw.text)
            var j = k; while (j < truth.size && Transcript.norm(truth[j].text) != n) j++
            if (j < truth.size && j - k <= 4) { out.add(cw.s - map.toOut(truth[j].s)); k = j + 1 }
        }
        return out
    }

    @Test fun b_pagesFollowTheVoice_fullBuild_synthetic() {
        val truth = plan().base.words
        val db = dbOf(62_900, truth)
        val o = CreatorReel.options()
        val sp = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), 62_900)
        val e = ProBuilder.build(sp, 62_900, plan(drifted(planJson())), face, o, db)
        val err = capErrors(e.pages, truth, e.map)
        val firstErr = capErrors(e.pages.map { it.copy(words = it.words.take(1)) }, truth, e.map)
        assertTrue("matched ${err.size}", err.size >= 60)
        val ok = firstErr.count { abs(it) <= 150 }.toDouble() / firstErr.size
        val old = ProCaptions.plan(plan(drifted(planJson())).base.words, e.map, emptySet(), o)
        val oldErr = capErrors(old.map { it.copy(words = it.words.take(1)) }, truth, e.map)
        val line = "v1.53 page onsets vs true word onsets: avg ±${firstErr.map { abs(it) }.average().toLong()} ms, worst ${firstErr.maxByOrNull { abs(it) }} ms, within 150 ms ${"%.0f".format(ok * 100)}% | " +
            "v1.52 (no align): avg ±${oldErr.map { abs(it) }.average().toLong()} ms | report: ${SpeechAlign.syncLine(e.pages, e.map, db)}"
        File("build/v153").mkdirs(); File("build/v153/caption_sync_build.txt").writeText(line + "\n")
        assertTrue(line, ok >= 0.9)
        assertTrue(line, oldErr.map { abs(it) }.average() > 400)
        // full export path (V148Project.edl = build + Studio + v2 upgrade): no join inside a word, and FRIDAY's cuts are not "tumne hataya"
        val e2 = V148Project.edl(sp, 62_900, plan(drifted(planJson())), face, o, db, null, null)
        assertTrue(CutGuard.reportLine(e2.keep, db), CutGuard.joins(e2.keep, db).none { it.midWord })
        assertTrue(e2.cut!!.segs.none { !it.keep && it.kind == CutKind.USER })
        assertEquals(0, e2.cut!!.stats.userCuts)
    }

    @Test fun c_stutters() {
        fun w(vararg p: Pair<String, Long>) = p.map { Word(it.first, it.second, it.second + 250) }
        val a = w("yaani" to 1000, "yaani" to 1400, "ke" to 1700, "ek" to 1900)
        assertEquals(listOf(Span(1000, 1400)), Stutter.cuts(a))
        assertEquals(listOf(Span(500, 900)), Stutter.cuts(w("but" to 100, "uska" to 500, "uska" to 900, "backend" to 1200)))
        assertEquals(listOf(Span(0, 700)), Stutter.cuts(w("us" to 0, "website" to 300, "us" to 700, "website" to 1000, "ka" to 1300)))
        // Hindi reduplication is not a stutter
        assertTrue(Stutter.cuts(w("yahi" to 0, "bol" to 300, "bol" to 600, "kar" to 900)).isEmpty())
        assertTrue(Stutter.cuts(w("dheere" to 0, "dheere" to 400)).isEmpty())
        // far apart = not a stutter
        assertTrue(Stutter.cuts(w("code" to 0, "code" to 2500)).isEmpty())
        // captions show a stutter once, keep "bol bol"
        val d = Stutter.dedupe(listOf("YAANI" to 1000L, "YAANI" to 1400L, "KE" to 1700L), { it.first }, { it.second })
        assertEquals(listOf("YAANI", "KE"), d.map { it.first })
        assertEquals(3, Stutter.dedupe(listOf("YAHI" to 0L, "BOL" to 300L, "BOL" to 600L), { it.first }, { it.second }).size)
    }

    @Test fun d_hisRawTake_captionSyncAndCuts() {
        val path = System.getenv("JARVIS_RAW_PCM"); assumeTrue(path != null && File(path).exists())
        val bytes = File(path!!).readBytes()
        val p16 = ShortArray(bytes.size / 2) { i -> ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort() }
        val total = p16.size * 1000L / 16000
        val db = Silence.frameDb(p16, 16000)
        val sb = StringBuilder()
        // drift invariance on his REAL audio: the plan shifted by his export's drift pattern lands back where the plan itself lands
        val good = SpeechAlign.align(plan().base.words, db, total).words
        val back = SpeechAlign.align(plan(drifted(planJson())).base.words, db, total).words
        val diff = good.indices.map { abs(good[it].s - back[it].s) }
        val drift = plan().base.words.indices.map { abs(plan().base.words[it].s - plan(drifted(planJson())).base.words[it].s) }
        sb.append("drift injected: avg ${drift.average().toLong()} ms; after align vs aligned original: avg ${diff.average().toLong()} ms, within 150 ms ${"%.0f".format(diff.count { it <= 150 } * 100.0 / diff.size)}%\n")
        for ((name, json) in listOf("Gemini plan as given" to planJson(), "same plan drifted early 0.3→1.5 s (his export's pattern)" to drifted(planJson()))) {
            val o = CreatorReel.options()
            val sp = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), maxOf(total, db.size * 20L))
            val e = V148Project.edl(sp, total, plan(json), face, o, db, CutAudio.of(p16), null)
            val y = SpeechAlign.sync(e.pages, e.map, db)
            val old = SpeechAlign.sync(ProCaptions.plan(plan(json).base.words, e.map, emptySet(), o), e.map, db)
            sb.append("$name\n  v1.53 Caption sync: ${SpeechAlign.syncLine(e.pages, e.map, db)}\n")
            sb.append("  v1.52 words (no align): ${old.onVoice}/${old.pages} on voice, early ${old.early} (worst ${old.worstEarlyMs} ms), late ${old.late} (worst ${old.worstLateMs} ms)\n")
            sb.append("  Cut check: ${CutGuard.reportLine(e.keep, db)}\n  cuts: ${e.cut!!.segs.filter { !it.keep }.joinToString(", ") { "%.1f-%.1f %s".format(it.s / 1000f, it.e / 1000f, it.kind?.label) }}\n")
            assertTrue(sb.toString(), CutGuard.joins(e.keep, db).none { it.midWord })
            assertTrue(sb.toString(), e.cut!!.segs.none { !it.keep && it.kind == CutKind.USER })
            assertTrue(sb.toString(), y.early + y.late <= maxOf(2, y.pages / 10))
        }
        File(System.getenv("JARVIS_V153_OUT") ?: "build/v153").apply { mkdirs() }.let { File(it, "raw_take_sync.txt").writeText(sb.toString()) }
        assertTrue(sb.toString(), diff.count { it <= 150 } >= diff.size * 0.85)
    }

    /** v1.53 verifier on his REAL frames (local only: JARVIS_V153_FRAMES = dir with ex_*.png from his v1.52 export + rw_*.png from raw_nov1). */
    @Test fun e_verifierSeesHisBurnedCaptions() {
        val dir = System.getenv("JARVIS_V153_FRAMES")?.let { File(it) }; assumeTrue(dir != null && dir.isDirectory)
        fun px(f: File): Triple<IntArray, Int, Int> { val b = android.graphics.BitmapFactory.decodeFile(f.absolutePath); val a = IntArray(b.width * b.height); b.getPixels(a, 0, b.width, 0, 0, b.width, b.height); return Triple(a, b.width, b.height) }
        val cap = listOf("ex_3.0.png", "ex_6.0.png", "ex_15.0.png", "ex_38.0.png").map { File(dir, it) }.filter { it.exists() }
        val raw = dir!!.listFiles { f -> f.name.startsWith("rw_") }!!.sortedBy { it.name }
        assumeTrue(cap.size == 4 && raw.isNotEmpty())
        val sb = StringBuilder()
        val rawScores = raw.map { val (a, w, h) = px(it); ViralCheck.score2(a, w, h, 0.72f) }
        val oldPass = ArrayList<Boolean>(); val newPass = ArrayList<Boolean>()
        for ((i, f) in cap.withIndex()) {
            val (a, w, h) = px(f); val (ra, rw, rh) = px(raw[i % raw.size])
            val o2 = ViralCheck.score2(a, w, h, 0.72f); val s2 = ViralCheck.score2(ra, rw, rh, 0.72f)
            val o1 = FinalCheck.textScore(a, w, h, 0.645f, 0.795f); val s1 = FinalCheck.textScore(ra, rw, rh, 0.645f, 0.795f)
            oldPass.add(FinalCheck.samplePass(o1, s1)); newPass.add(FinalCheck.samplePass2(o2, s2))
            sb.append("${f.name}: v1.52 score %.4f vs src %.4f → ${oldPass.last()} | v1.53 score %.4f vs src %.4f → ${newPass.last()}\n".format(o1, s1, o2, s2))
        }
        sb.append("raw (no captions) v1.53 scores: ${rawScores.joinToString { "%.4f".format(it) }}\n")
        File("build/v153").mkdirs(); File("build/v153/verifier_real_frames.txt").writeText(sb.toString())
        assertTrue(sb.toString(), newPass.all { it })
        assertTrue(sb.toString(), rawScores.all { it < 0.010f })          // no false PASS on a frame with no captions
        assertTrue(FinalCheck.verdict(newPass).ok)
        assertTrue(FinalCheck.verdict(listOf(true, false, false), listOf(1000, 2000, 3000)).line().contains("2.0s, 3.0s"))
    }
}
