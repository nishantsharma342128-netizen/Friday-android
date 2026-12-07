package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * v1.51: FRIDAY fixes from his Nov 1 real-phone export. Fixture: his Nov 1 raw take (raw_nov1.mp4, 62.9 s) as Gemini
 * returns it (Roman Hinglish segments with the real times from a word-level transcript), including the retakes:
 * "AI bas…", "Yaani ke in…", the first backend take, "Ya phir", the ABANDONED "aur us website ka backend banane ke liye
 * aapko bahut saari website ka use" (36.0-39.4 s) and the clean "Us website ka backend aapko hi banana padega" (40.6 s).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V151Test {
    private fun plan() = ProAi.parse(javaClass.getResourceAsStream("/v151/nishant_nov1_plan.json")!!.readBytes().toString(Charsets.UTF_8))
    private val face = NBox(0.33f, 0.30f, 0.67f, 0.52f)     // his face on the Nov 1 take (frames at 3 / 12 / 20 s)
    private fun speech(p: ProPlan): List<Span> { val out = ArrayList<Span>(); for (w in p.base.words) { if (out.isNotEmpty() && w.s - out.last().e < 120) out[out.size - 1] = Span(out.last().s, w.e) else out.add(Span(w.s, w.e)) }; return out }
    private fun reel(o: ProOptions = CreatorReel.options()): ProEdl { val p = plan(); return ProBuilder.build(speech(p), 62_900, p, face, o) }

    /** Gemini's real shape: 1-6 word phrases (each its own segment). */
    private fun shortPhrases(words: List<Word>): List<Word> = words.mapIndexed { i, w -> if ((i + 1) % 4 == 0) w.copy(phraseEnd = true) else w }

    @Test fun a_version() {
        assertTrue(AppVersion.CODE >= 57)   // v1.52 moved on (V152Test pins the exact version)
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
    }

    // ------------------------------------------------------------------ 3. abandoned / restarted sentence
    @Test fun b_abandonedSentenceIsCut() {
        val w = plan().base.words
        val cuts = Abandoned.find(w)
        val hit = cuts.firstOrNull { it.s <= 36_500 && it.e >= 39_000 }
        assertNotNull("abandoned 'website ka backend banane ke liye … use' cut: $cuts", hit)
        assertTrue("clean take at 40.6 s stays: $hit", hit!!.e <= 40_600)
        // nothing else he says is touched (his first line, the 'abhi tak DEAD nahi hua' line, the CTA)
        for (keep in listOf(5_500L, 12_000L, 41_500L, 47_000L, 60_000L)) assertTrue("kept $keep: $cuts", cuts.none { keep in it.s..it.e })
        // same with Gemini's short phrases
        val c2 = Abandoned.find(shortPhrases(w))
        assertTrue("short phrases: $c2", c2.any { it.s <= 36_500 && it.e >= 39_000 && it.e <= 40_600 })
    }

    @Test fun c_abandonedRules() {
        fun ws(vararg p: Pair<String, Long>) = p.mapIndexed { i, (t, s) -> Word(t, s, s + 280, false) }
        // finished sentence followed by a related one = normal speech, not a retake
        val normal = ws("Web" to 0, "Development" to 300, "ab" to 600, "DEAD" to 900, "ho" to 1200, "chuka" to 1500, "hai?" to 1800,
            "Web" to 3000, "Development" to 3300, "abhi" to 3600, "tak" to 3900, "DEAD" to 4200, "nahi" to 4500, "hua" to 4800, "hai." to 5100)
        assertTrue(Abandoned.find(normal).isEmpty())
        // trails off on a dangling word, then restarts with the key phrase -> cut
        val trail = ws("mera" to 0, "naya" to 300, "app" to 600, "launch" to 900, "karne" to 1200, "ke" to 1500, "liye" to 1800,
            "mera" to 3200, "naya" to 3500, "app" to 3800, "launch" to 4100, "ho" to 4400, "gaya" to 4700, "hai." to 5000)
        val c = Abandoned.find(trail)
        assertEquals(1, c.size); assertTrue(c[0].e <= 3200 && c[0].s <= 0L + 10)
        // too far apart (> 10 s) -> left alone
        val far = trail.mapIndexed { i, x -> if (i >= 7) x.copy(s = x.s + 12_000, e = x.e + 12_000) else x }
        assertTrue(Abandoned.find(far).isEmpty())
        assertTrue(Abandoned.unfinished(Abandoned.sentences(ws("bahut" to 0, "saari" to 300, "website" to 600, "ka" to 900, "use..." to 1200)).first()))
        assertFalse(Abandoned.unfinished(Abandoned.sentences(ws("aapko" to 0, "hi" to 300, "banana" to 600, "padega." to 900)).first()))
    }

    @Test fun d_reelEditDropsAbandonedHalfKeepsCleanTake() {
        val e = reel()
        val m = e.map
        assertFalse("abandoned half (37.5 s) kept: ${e.keep}", m.isKept(37_500))
        assertFalse("abandoned half (38.8 s) kept: ${e.keep}", m.isKept(38_800))
        assertTrue("clean backend take (41.5 s) cut: ${e.keep}", m.isKept(41_500))
        assertTrue("hook line kept", m.isKept(5_500))
        val st = e.cut!!.stats
        assertTrue("report names it: ${st.reportLine()}", st.reportLine().contains("adhoori line"))
        assertTrue(st.retakes >= 1)
    }

    // ------------------------------------------------------------------ 4. hook
    @Test fun e_hookFromTranscript() {
        val w = plan().base.words
        assertEquals("WEB DEV IS DEAD?", HookBuilder.build(w, null))
        assertEquals("WEB DEV IS DEAD?", HookBuilder.build(shortPhrases(w), null))
        val e = reel()
        assertNotNull("v1.50 report: Hook: no", e.hook)
        assertEquals("WEB DEV IS DEAD?", e.hook!!.text)
        assertTrue(e.hook!!.text.split(" ").size <= 5)
        assertEquals(0L, e.hook!!.s)
        // his own text wins
        assertEquals("MERA HOOK", reel(CreatorReel.options().copy(hookText = "mera hook")).hook!!.text)
        // the v1.50 bug: a best line whose hook text is empty must not leave the edit without a hook
        val q = listOf(Word("AI", 0, 300), Word("kya", 300, 600), Word("karta", 600, 900), Word("hai?", 900, 1200, true),
            Word("aapko", 1500, 1800), Word("bas", 1800, 2100), Word("front", 2100, 2400), Word("end", 2400, 2700), Word("bana", 2700, 3000), Word("dega.", 3000, 3300, true))
        val h = HookBuilder.build(q, null)
        assertTrue("got '$h'", !h.isNullOrBlank() && h.replace("?", "").isNotBlank())
        assertEquals("REACT IS DEAD!", HookBuilder.claimRewrite(listOf("react", "ab", "dead", "ho", "gaya"), false))
        assertEquals("WEB DEV IS NOT DEAD!", HookBuilder.claimRewrite(listOf("web", "development", "dead", "nahi", "hua"), false))
    }

    // ------------------------------------------------------------------ 5. painted B-roll + slot fit
    @Test fun f_autoBrollCardsWhenNoClips() {
        val e = reel()
        val cards = e.broll.filter { it.mode == AutoBroll.MODE }
        assertTrue("cards: ${e.broll}", cards.size >= 4)     // v1.52: fewer but longer (≥ 3 s fully visible, his 11:58 AM feedback)
        assertTrue(cards.all { BigCard.visibleMs(it.dur) >= 3000 })
        val hookEnd = e.hook!!.e
        assertTrue(cards.all { it.t >= hookEnd && it.t + it.dur <= e.mainMs - 1500 })
        for (k in 1 until cards.size) assertTrue("gap ${cards[k].t - cards[k - 1].t}", cards[k].t - cards[k - 1].t in AutoBroll.CARD_MS..(AutoBroll.CARD_MS + AutoBroll.GAP_MS + (AutoBroll.GAP_MS * 0.6f).toLong()))
        val kinds = cards.map { AutoBroll.parse(it.query) }
        assertTrue(kinds.none { it == null })
        for (k in 1 until kinds.size) assertTrue("same card twice in a row: $kinds", kinds[k] != kinds[k - 1])
        assertTrue("backend / API / DB card where he talks backend: $kinds", kinds.any { it == AutoBroll.Kind.BACKEND || it == AutoBroll.Kind.API || it == AutoBroll.Kind.DB })
        assertTrue(e.transitions.none { tr -> cards.any { it.t == tr.t || it.t + it.dur == tr.t } })   // no full-screen flash every 3 s
        // his own clips still win (no painted cards then)
        assertTrue(reel(CreatorReel.options().copy(myClips = listOf("/x/a.mp4"))).broll.none { it.mode == AutoBroll.MODE })
        // switched off -> none
        assertTrue(reel(CreatorReel.options().copy(autoBroll = false)).broll.none { it.mode == AutoBroll.MODE })
        assertTrue(ProOptionsJson.fromJson(ProOptionsJson.toJson(CreatorReel.options().copy(autoBroll = false))).autoBroll.not())
    }

    @Test fun g_cardNeverOverFaceNorTop15() {
        for (f in listOf(face, NBox(0.30f, 0.22f, 0.70f, 0.48f), NBox(0.20f, 0.35f, 0.62f, 0.60f), NBox(0.35f, 0.18f, 0.66f, 0.40f), NBox(0.30f, 0.40f, 0.70f, 0.62f))) {
            val r = AutoBroll.region(f, 0.73f)
            assertNotNull("no room for $f", r)
            val sf = CreatorReel.safeFace(f)      // the reel's face padding
            val overlap = r!!.l < sf.r && sf.l < r.r && r.t < sf.b && sf.t < r.b
            assertFalse("card $r over face $sf", overlap)
            assertTrue("above 15 %: $r", r.t >= 0.15f)
            assertFalse("over the caption block: $r", r.t < 0.845f && r.b > 0.615f)
            assertTrue("wide enough for real code: $r", r.r - r.l >= 0.30f)
        }
        // card text is real code, never gibberish
        for (k in AutoBroll.Kind.values()) assertTrue(AutoBroll.code(k).all { line -> line.isNotBlank() && line.length <= 36 })
        assertTrue(AutoBroll.code(AutoBroll.Kind.BACKEND).joinToString("\n").contains("app.post(\"/order\""))
    }

    @Test fun h_noSlotFitMessageSurvivesTheReport() {
        // v1.50: "no slot fit (hook/cards/length)" became "no slot fit (hook<path>" in his report
        val c = ExportSupport.clean("no slot fit (hook/cards/length)")
        assertFalse(c, c.contains("<path>")); assertTrue(c, c.contains("length)"))
        assertTrue(ExportSupport.clean("saved /storage/emulated/0/Movies/JARVIS/x.mp4").contains("<path>"))
        val e = reel(CreatorReel.options().copy(autoBroll = false))
        val why = AutoBroll.whyNone(e, 0)
        assertFalse(why.contains("/")); assertEquals(why, ExportSupport.clean(why, 120))
        assertTrue(AutoBroll.whyNone(e.copy(pages = emptyList(), plan = null), 0).startsWith("no transcript"))
    }

    // ------------------------------------------------------------------ 1+2. final file checks
    @Test fun i_loudnessMeasuredOnFinalFile() {
        assertEquals(6.7, FinalCheck.gainFor(-20.7), 0.01)     // his "_clean" file
        assertEquals(0.0, FinalCheck.gainFor(-13.7), 0.0)
        assertEquals(0.0, FinalCheck.gainFor(-14.9), 0.0)
        assertEquals(0.0, FinalCheck.gainFor(null), 0.0)
        assertEquals(-4.0, FinalCheck.gainFor(-10.0), 0.01)
        // a quiet voice-like signal is brought to -14 LUFS +-1 by the same gain path the phone uses
        val n = 48_000 * 6
        val st = ShortArray(n * 2) { k -> val i = k / 2; val env = 0.5 + 0.5 * sin(2 * PI * 3 * i / 48000.0); (3500 * env * sin(2 * PI * 220 * i / 48000.0) + 1600 * env * sin(2 * PI * 1250 * i / 48000.0)).toInt().toShort() }
        val m0 = V151Export.measure(st)
        assertTrue("fixture is quiet: ${m0.lufs}", m0.lufs < -18)
        val m1 = V151Export.measure(V151Export.gain(st, FinalCheck.gainFor(m0.lufs)))
        assertTrue("after fix ${m1.lufs}", abs(m1.lufs - (-14.0)) <= 1.0)
        assertTrue("peak ${m1.peakDb}", m1.peakDb <= -0.9)
    }

    @Test fun j_overlayVerifier() {
        val w = 270; val h = 480
        val plain = IntArray(w * h) { 0xFF6E5A4A.toInt() }       // skin / wall tones, no text
        val withText = plain.copyOf()
        // a caption word at 73 %: white letters with a black outline
        val y0 = (0.70f * h).toInt(); val y1 = (0.76f * h).toInt()
        for (y in y0 until y1) for (x in 40 until 230) { val col = (x / 6) % 3; withText[y * w + x] = when (col) { 0 -> Color.BLACK; 1 -> Color.WHITE; else -> Color.WHITE } }
        val sPlain = FinalCheck.textScore(plain, w, h, 0.655f, 0.805f)
        val sText = FinalCheck.textScore(withText, w, h, 0.655f, 0.805f)
        assertEquals(0f, sPlain, 0f)
        assertTrue(FinalCheck.samplePass(sText, sPlain))
        assertFalse("same picture as the source = not burned in", FinalCheck.samplePass(sText, sText))
        assertFalse(FinalCheck.verdict(listOf(false, false, true, false)).ok)
        assertTrue(FinalCheck.verdict(listOf(true, true, false, true)).ok)
        assertFalse(FinalCheck.verdict(emptyList()).ok)
        assertTrue(FinalCheck.verdict(listOf(false, false)).line().contains("NOT burned"))
        val e = reel()
        val times = FinalCheck.sampleTimes(e.pages, e.hook!!.e)
        assertEquals(4, times.size); assertTrue(times.all { t -> e.pages.any { t >= it.s && t < it.e } && t >= e.hook!!.e })
        // the report never claims overlays the saved file does not have
        assertTrue(V151Export.resultClaim("1080p, overlays: 9, zooms: 19, captions: 49", false, 1080).contains("NOT in the saved file"))
        assertTrue(V151Export.resultClaim("1080p, overlays: 9, zooms: 19, captions: 49", true, 1080).contains("verified"))
    }

    @Test fun k_cleanTwinNamedAndMastered() {
        assertEquals("FRIDAY_20261101_105936_NO_TEXT_InShot.mp4", V148AutoEdit.cleanName("FRIDAY_20261101_105936"))
        val l = V148AutoEdit.cleanLadder()
        assertEquals(AudioRoute.TRACK, l[0].audio)     // mastered voice, not the raw -20.7 LUFS phone audio
        val src = File("src/main/java/com/nishant/jarvis/EditRunner.kt").readText()
        val clean = src.substring(src.indexOf("private fun exportClean"))
        assertFalse("clean twin must not go to the Gallery next to the captioned edit", clean.contains("VideoSave.saveVerified"))
        assertTrue(src.contains("V151Export.check(app, out, src, prep.edl, stage)"))
        assertTrue(src.contains("Saved: \$base.mp4"))
    }

    // ------------------------------------------------------------------ preview (no real face: a placeholder silhouette)
    @Test fun z_preview() {
        val e = reel()
        val assets = File("src/main/assets/fonts")
        fun tf(n: String) = Typeface.createFromFile(File(assets, n))
        val fonts = ProFonts(tf("Anton-Regular.ttf"), tf("Poppins-Black.ttf"), tf("Bangers-Regular.ttf"), tf("Poppins-SemiBoldItalic.ttf"), tf("MontserratAlternates-ExtraBold.ttf"), tf("Montserrat-ExtraBold.ttf"))
        val painter = ProPainter(e, fonts, null, null) { _, _ -> null }
        val card = e.broll.firstOrNull { AutoBroll.parse(it.query) == AutoBroll.Kind.BACKEND || AutoBroll.parse(it.query) == AutoBroll.Kind.API }
            ?: e.broll.first { AutoBroll.parse(it.query) != null }      // v1.52: fewer, longer cards
        val code = e.broll.firstOrNull { AutoBroll.parse(it.query) in setOf(AutoBroll.Kind.CODE, AutoBroll.Kind.ALIVE, AutoBroll.Kind.PROMPT, AutoBroll.Kind.DB) && it != card }
        val times = listOfNotNull(260L, card.t + card.dur * 3 / 4, code?.let { it.t + it.dur * 3 / 4 })
        val out = Bitmap.createBitmap(1080 * times.size, 1920, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        for ((i, t) in times.withIndex()) {
            val f = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
            val c = Canvas(f)
            val bg = Paint().apply { shader = LinearGradient(0f, 0f, 0f, 1920f, 0xFF3A3F44.toInt(), 0xFF1C1F22.toInt(), Shader.TileMode.CLAMP) }
            c.drawRect(0f, 0f, 1080f, 1920f, bg)
            val sil = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5B6168.toInt() }
            val fb = e.camera().faceOut(t) ?: face
            val cx = (fb.l + fb.r) / 2 * 1080; val r = (fb.r - fb.l) * 1080 * 0.42f
            c.drawCircle(cx, (fb.t + fb.b) / 2 * 1920, r, sil)                                        // head (placeholder)
            c.drawRoundRect(RectF(cx - r * 2.3f, fb.b * 1920 + r * 0.5f, cx + r * 2.3f, 1920f + 200), r, r, sil)   // shoulders
            val ov = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
            painter.draw(Canvas(ov), t)
            c.drawBitmap(ov, 0f, 0f, null)
            oc.drawBitmap(f, 1080f * i, 0f, null)
        }
        val dir = File(System.getenv("JARVIS_V151_PREVIEW") ?: "build/screens151").apply { mkdirs() }
        FileOutputStream(File(dir, "jarvis_v1.51_edit_preview.jpg")).use { Bitmap.createScaledBitmap(out, out.width / 2, out.height / 2, true).compress(Bitmap.CompressFormat.JPEG, 88, it) }
        File(dir, "preview_note.txt").writeText("hook='${e.hook?.text}' cards=${e.broll.map { it.query }} times=$times")
    }
}
