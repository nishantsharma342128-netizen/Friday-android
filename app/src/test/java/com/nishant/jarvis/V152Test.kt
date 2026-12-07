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
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.log10

/**
 * v1.52: Viral Bright / Viral Dark presets + online stock clips + big, long cards. Fixture: his Nov 1 raw take
 * (same as V151Test). Network: the Wikimedia smoke test runs only with JARVIS_NET_SMOKE=1.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V152Test {
    private fun plan() = ProAi.parse(javaClass.getResourceAsStream("/v151/nishant_nov1_plan.json")!!.readBytes().toString(Charsets.UTF_8))
    private val face = NBox(0.33f, 0.30f, 0.67f, 0.52f)
    private fun speech(p: ProPlan): List<Span> { val out = ArrayList<Span>(); for (w in p.base.words) { if (out.isNotEmpty() && w.s - out.last().e < 120) out[out.size - 1] = Span(out.last().s, w.e) else out.add(Span(w.s, w.e)) }; return out }
    private fun edl(o: ProOptions, f: NBox? = face): ProEdl { val p = plan(); return ProBuilder.build(speech(p), 62_900, p, f, o) }
    private fun bright() = ViralPreset.options(ProOptions(), ViralPreset.Id.VIRAL_BRIGHT)
    private fun dark() = ViralPreset.options(ProOptions(), ViralPreset.Id.VIRAL_DARK)
    private fun page(vararg w: String): CapPage = CapPage(0, 2000, w.mapIndexed { i, t -> CapWord(t, i * 300L, i * 300L + 280, false) }, 0)

    @Test fun a_version() {
        assertTrue(AppVersion.CODE >= 58)   // v1.53 moved on (V153Test pins the exact version)
        assertEquals(58, V152.VERSION_CODE); assertEquals("1.52", V152.VERSION_NAME)
    }

    // ------------------------------------------------------------------ presets
    @Test fun b_presetParams() {
        // Creator Reel stays exactly the v1.51 default
        assertEquals(CreatorReel.options(ProOptions()), ViralPreset.options(ProOptions(), ViralPreset.Id.CREATOR_REEL))
        assertNull(CreatorReel.options(ProOptions()).viral)
        assertEquals(ViralPreset.Id.CREATOR_REEL, ViralPreset.of(CreatorReel.options()))
        for ((o, id) in listOf(bright() to ViralPreset.Id.VIRAL_BRIGHT, dark() to ViralPreset.Id.VIRAL_DARK)) {
            assertTrue(CreatorReel.isOn(o)); assertTrue(ViralPreset.isOn(o)); assertEquals(id, ViralPreset.of(o))
            assertEquals(id.label, o.styleName)
            assertEquals(0.63f, o.capY, 0.001f)
            assertEquals(5, o.capWords)
            assertTrue(o.stockOptIn); assertTrue(o.autoBroll)
            // music bed 15–22 dB under a −14 LUFS voice
            val musicLufs = AudioBed.MUSIC_UNDER_LUFS + 20f * log10(o.musicLevel)
            assertTrue("music $musicLufs", -14f - musicLufs in 15f..22f)
            val en = V148Enhance.Settings.decode(o.enhance)
            assertTrue(en.on)
            // round trip keeps the preset
            assertEquals(id.key, ProOptionsJson.fromJson(ProOptionsJson.toJson(o)).viral)
        }
        assertTrue(V148Enhance.Settings.decode(bright().enhance).warmth > 0f)
        assertTrue(V148Enhance.Settings.decode(dark().enhance).brightness < 0f)
        assertEquals(V152.YELLOW, bright().accent); assertEquals(V152.GOLD, dark().accent)
        assertTrue(ViralPreset.DARK.vignette > 0 && ViralPreset.BRIGHT.vignette == 0)
        // back to Creator Reel: preset grade + viral flag gone
        val back = ViralPreset.options(dark(), ViralPreset.Id.CREATOR_REEL)
        assertNull(back.viral); assertNull(back.enhance); assertEquals(CreatorReel.options(ProOptions()).capY, back.capY, 0f)
        // his own Video Enhancer settings win over the preset grade
        val mine = V148Enhance.Settings(on = true, contrast = 0.3f).encode()
        assertEquals(mine, ViralPreset.options(ProOptions(enhance = mine), ViralPreset.Id.VIRAL_BRIGHT).enhance)
    }

    // ------------------------------------------------------------------ keyword captions + numbers
    @Test fun c_keywordPager() {
        val k = KeywordPager.split(page("us", "website", "ka", "backend", "banana"))!!
        assertTrue(k.keyIdx.size in 1..3)
        assertTrue(k.key, k.key.contains("BACKEND") || k.key.contains("WEBSITE"))
        assertTrue(k.sub.isNotEmpty()); assertFalse(k.sub.uppercase().contains(k.key))
        val n = KeywordPager.split(page("sirf", "500", "rupaye", "mein"))!!
        assertEquals("₹500", n.key); assertEquals(ToneWords.Tone.NUMBER, n.tone)
        val bad = KeywordPager.split(page("web", "development", "dead", "hai"))!!
        assertTrue(bad.key.contains("DEAD")); assertEquals(ToneWords.Tone.BAD, bad.tone)
        assertEquals(V152.RED, KeywordPager.colorOf(bad.tone, ViralPreset.BRIGHT))
        val glue = KeywordPager.split(page("kar", "de", "dega"))!!
        assertTrue(glue.plain); assertEquals("KAR DE DEGA", glue.key)
        assertFalse(KeywordPager.split(page("tumhe", "backend", "banana", "padega"))!!.plain)
        assertEquals("BACKEND", KeywordPager.split(page("tumhe", "backend", "banana", "padega"))!!.key)
        val good = KeywordPager.split(page("ye", "skill", "future", "hai"))!!
        assertEquals(ToneWords.Tone.GOOD, good.tone); assertEquals(V152.GREEN, KeywordPager.colorOf(good.tone, ViralPreset.BRIGHT))
        assertEquals(ViralPreset.DARK.keyColor, KeywordPager.colorOf(ToneWords.Tone.KEY, ViralPreset.DARK))
        // every page of his take: 1–3 key words
        val e = edl(bright())
        val pages = KeywordPager.pages(e.pages)
        assertTrue(pages.isNotEmpty())
        assertTrue(pages.all { it.keyIdx.size in 1..3 && it.key.isNotBlank() })
    }

    @Test fun d_numberHighlighter() {
        fun one(vararg t: String) = NumberHighlighter.find(t.toList()).single().text
        assertEquals("₹500", one("sirf", "500", "rupaye", "mein"))
        assertEquals("₹500", one("rs", "500"))
        assertEquals("50%", one("50", "percent", "log"))
        assertEquals("20%", one("20%"))
        assertEquals("₹2,000", one("₹2,000"))
        assertEquals("₹1 LAKH", one("1", "lakh", "rupaye"))
        assertEquals("10K", one("10k", "followers"))
        assertTrue(NumberHighlighter.find(listOf("web", "dev", "dead")).isEmpty())
        assertEquals(2, NumberHighlighter.find(listOf("5", "saal", "mein", "10", "lakh")).size)
    }

    // ------------------------------------------------------------------ beats
    @Test fun e_beatsEvery3sAndPunch() {
        val e = edl(bright())
        assertTrue("max gap ${ViralBeats.maxGap(e)}", ViralBeats.maxGap(e) <= 3600)
        val wide = e.shots.minOf { it.scale }
        val punch = e.shots.filter { abs(it.scale - wide * 1.2f) < 0.01f }
        assertTrue(punch.isNotEmpty())
        val ratio = punch.size.toFloat() / e.shots.size
        assertTrue("punch ratio $ratio", ratio in 0.10f..0.30f)
        assertNotNull(e.hook); assertEquals(0L, e.hook!!.s)          // hook from frame 1
        assertTrue(e.camera().at(0).scale > e.camera().at(900).scale * 0.99f)    // frame 0 already moving (zoom settle)
        // sparse SFX vs the Creator Reel
        val reel = edl(CreatorReel.options())
        assertTrue("sfx ${e.sfx.size} vs ${reel.sfx.size}", e.sfx.size < reel.sfx.size)
        // Creator Reel shots unchanged by v1.52
        val p = plan(); val r2 = ProBuilder.build(speech(p), 62_900, p, face, CreatorReel.options())
        assertEquals(reel.shots, r2.shots)
    }

    // ------------------------------------------------------------------ stock words
    @Test fun f_stockKeywords() {
        assertEquals("money", StockKeywords.queryFor("paisa"))
        assertEquals("money", StockKeywords.queryFor("Paise,"))
        assertEquals("server room", StockKeywords.queryFor("server"))
        assertEquals("server room", StockKeywords.queryFor("backend"))
        assertEquals("laptop", StockKeywords.queryFor("laptop"))
        assertEquals("coding", StockKeywords.queryFor("coding"))
        assertEquals("bank", StockKeywords.queryFor("bank"))
        assertNull(StockKeywords.queryFor("hai"))
        val e = edl(bright())
        val stock = e.broll.filter { it.mode == V152.STOCK_MODE }
        assertTrue("stock slots ${e.broll.map { it.query }}", stock.isNotEmpty())
        assertTrue(stock.size <= 6)
        assertTrue(stock.all { it.dur in 1500..3000 })
        assertTrue(stock.all { V152.queryOf(it).isNotBlank() && AutoBroll.parse(V152.fallbackOf(it).query) != null })
        // no stock when he switched stock off: painted cards only
        val off = edl(bright().copy(stockOptIn = false))
        assertTrue(off.broll.none { it.mode == V152.STOCK_MODE })
        // Creator Reel never fetches stock
        assertTrue(edl(CreatorReel.options()).broll.none { it.mode == V152.STOCK_MODE })
    }

    // ------------------------------------------------------------------ providers (mock HTTP)
    private val pixJson = """{"total":2,"totalHits":2,"hits":[
      {"id":1,"pageURL":"https://pixabay.com/videos/id-1/","type":"film","tags":"laptop","duration":12,"user":"alice",
       "videos":{"large":{"url":"https://cdn.pixabay.com/v/1_large.mp4","width":1920,"height":1080,"size":9000000},
                 "medium":{"url":"https://cdn.pixabay.com/v/1_medium.mp4","width":1280,"height":720,"size":3500000},
                 "small":{"url":"https://cdn.pixabay.com/v/1_small.mp4","width":960,"height":540,"size":1500000},
                 "tiny":{"url":"https://cdn.pixabay.com/v/1_tiny.mp4","width":640,"height":360,"size":600000}}},
      {"id":2,"pageURL":"https://pixabay.com/videos/id-2/","type":"film","tags":"laptop","duration":9,"user":"bob",
       "videos":{"large":{"url":"","width":0,"height":0,"size":0},
                 "medium":{"url":"https://cdn.pixabay.com/v/2_medium.mp4","width":720,"height":1280,"size":2500000},
                 "small":{"url":"https://cdn.pixabay.com/v/2_small.mp4","width":540,"height":960,"size":1200000},
                 "tiny":{"url":"https://cdn.pixabay.com/v/2_tiny.mp4","width":360,"height":640,"size":500000}}}]}"""
    private val wikiJson = """{"batchcomplete":true,"query":{"pages":[
      {"pageid":9,"ns":6,"title":"File:Laptop Compaq LTE.ogv","videoinfo":[{"size":5564411,"width":1920,"height":1080,"duration":8.56,"mime":"application/ogg",
        "url":"https://upload.wikimedia.org/a.ogv","descriptionurl":"https://commons.wikimedia.org/wiki/File:Laptop_Compaq_LTE.ogv",
        "extmetadata":{"LicenseShortName":{"value":"CC BY-SA 4.0"},"Artist":{"value":"<a href=\"x\">Someone</a>"}},
        "derivatives":[{"src":"https://upload.wikimedia.org/t/a.ogv.240p.vp9.webm","type":"video/webm; codecs=\"vp9, opus\"","width":426,"height":240},
                       {"src":"https://upload.wikimedia.org/t/a.ogv.360p.mpeg4.mov","type":"video/quicktime; codecs=\"mp4v\"","width":640,"height":360},
                       {"src":"https://upload.wikimedia.org/t/a.ogv.480p.vp9.webm","type":"video/webm; codecs=\"vp9, opus\"","width":854,"height":480},
                       {"src":"https://upload.wikimedia.org/t/a.ogv.1080p.vp9.webm","type":"video/webm; codecs=\"vp9, opus\"","width":1920,"height":1080}]}]}]}}"""

    private class Mock(val routes: (String) -> Pair<Int, String>) : StockHttp {
        val calls = ArrayList<String>()
        override fun get(url: String, timeoutMs: Int): Pair<Int, String> { calls.add(url); return routes(url) }
    }
    private val KEY = "12345678-a1b2c3d4e5f6a7b8c9d0e1f2a"

    @Test fun g_providerFallback() {
        // Pixabay parse: portrait first, ≤ 720p, smallest sensible rendition
        val pc = StockNet.parsePixabay(pixJson)
        assertEquals("https://cdn.pixabay.com/v/2_small.mp4", pc.first().url)
        assertTrue(pc.all { minOf(it.w, it.h) <= 720 && it.bytes <= StockNet.MAX_CLIP_BYTES })
        assertEquals("Pixabay Content License", pc.first().license)
        // Wikimedia parse: VP9 WebM ≤ 720p (480p), never the Ogg Theora original / mp4v .mov
        val wc = StockNet.parseWikimedia(wikiJson)
        assertEquals("https://upload.wikimedia.org/t/a.ogv.480p.vp9.webm", wc.single().url)
        assertEquals("CC BY-SA 4.0", wc.single().license); assertEquals("Someone", wc.single().author)
        // 1) key + Pixabay ok
        val ok = Mock { u -> if (u.contains("pixabay")) 200 to pixJson else 200 to wikiJson }
        val f1 = StockNet.find("laptop", KEY, ok)
        assertEquals(StockNet.PIXABAY, f1.clip!!.provider); assertEquals(1, ok.calls.size)
        // 2) wrong key (400) → Wikimedia, reason says so, the key never appears
        val bad = Mock { u -> if (u.contains("pixabay")) 400 to "[ERROR 400] Invalid or missing API key (https://pixabay.com/api/docs/)." else 200 to wikiJson }
        val f2 = StockNet.find("laptop", KEY, bad)
        assertEquals(StockNet.WIKIMEDIA, f2.clip!!.provider)
        assertTrue(f2.reason, f2.reason.contains("Pixabay key galat"))
        assertFalse(f2.reason.contains(KEY))
        // 3) network error carrying the key in its message → redacted, Wikimedia still tried
        val boom = Mock { u -> if (u.contains("pixabay")) throw java.io.FileNotFoundException(u) else 200 to """{"query":{"pages":[]}}""" }
        val f3 = StockNet.find("laptop", KEY, boom)
        assertNull(f3.clip); assertFalse(f3.reason.contains(KEY)); assertTrue(f3.reason.contains("Wikimedia"))
        // 4) no key → straight to Wikimedia (no Pixabay call)
        val nokey = Mock { u -> assertFalse(u.contains("pixabay")); 200 to wikiJson }
        val f4 = StockNet.find("laptop", "", nokey)
        assertEquals(StockNet.WIKIMEDIA, f4.clip!!.provider); assertTrue(f4.reason.contains("Pixabay key nahi"))
        // 5) offline → no clip, a reason (the caller paints a card)
        val off = Mock { throw java.net.UnknownHostException("pixabay.com") }
        val f5 = StockNet.find("laptop", KEY, off)
        assertNull(f5.clip); assertTrue(f5.reason.isNotBlank())
        // redaction of a URL with the key
        assertFalse(StockNet.redact("GET " + StockNet.pixabayUrl(KEY, "money") + " failed", null).contains(KEY))
        assertTrue(StockNet.pixabayUrl(KEY, "server room").contains("q=server+room"))
        // a used clip is skipped for the next slot
        val f6 = StockNet.find("laptop", KEY, ok, setOf("https://cdn.pixabay.com/v/2_small.mp4"))
        assertEquals("https://cdn.pixabay.com/v/1_tiny.mp4".substringBefore("_"), f6.clip!!.url.substringBefore("_"))
        // fallback slot = the painted v1.51 card
        val slot = BrollSlot(5000, 3000, V152.stockQuery("money", "auto:CODE:paisa"), V152.STOCK_MODE)
        assertEquals("money", V152.queryOf(slot))
        assertEquals(AutoBroll.MODE, V152.fallbackOf(slot).mode); assertEquals(AutoBroll.Kind.CODE, AutoBroll.parse(V152.fallbackOf(slot).query))
    }

    // ------------------------------------------------------------------ placement
    @Test fun h_neverOverFaceNeverAbove15() {
        val faces = listOf(face, NBox(0.30f, 0.20f, 0.70f, 0.46f), NBox(0.36f, 0.42f, 0.64f, 0.62f), NBox(0.10f, 0.25f, 0.42f, 0.50f), NBox(0.55f, 0.30f, 0.90f, 0.55f),
            NBox(0.38f, 0.50f, 0.62f, 0.66f), NBox(0.25f, 0.22f, 0.75f, 0.60f))
        for (f in faces) for (capY in listOf(0.63f, 0.70f, 0.76f)) {
            val sf = CreatorReel.safeFace(f)
            ViralLayout.stock(f, capY)?.let { p ->
                assertTrue("stock top ${p.box}", p.box.t >= 0.15f)
                assertFalse("stock over face $f ${p.box}", p.box.intersects(sf))
                if (p.kind == ViralLayout.Kind.PIP) assertTrue(p.box.r - p.box.l >= BigCard.MIN_W - 1e-4f)
            }
            ViralLayout.label(f)?.let { b -> assertTrue(b.t >= 0.15f && b.b <= 0.35f + 1e-4f); assertFalse(b.intersects(sf)) }
            BigCard.spot(f, capY)?.let { s ->
                val r = BigCard.rect(s)
                assertTrue("card width ${r.r - r.l} for $f", r.r - r.l >= BigCard.MIN_W - 1e-4f)
                assertTrue(r.t >= 0.15f); assertFalse("card over face $f $r", r.intersects(sf))
                assertTrue(r.b <= BigCard.BOTTOM + 1e-4f)
            }
        }
        // his Nov 1 framing gets a big card (lower panel, captions on top)
        val s = BigCard.spot(face, 0.70f)!!
        assertTrue(s.captionsOnTop)
        val r = BigCard.rect(s)
        assertTrue("card ${(r.r - r.l) * 100}% wide", r.r - r.l >= 0.45f)
    }

    // ------------------------------------------------------------------ his 11:58 AM: cards stay ≥ 3 s, ~40 % of the time
    @Test fun i_cardsLongAndBig() {
        for (o in listOf(CreatorReel.options(), bright(), dark())) {
            val e = edl(o)
            val cards = e.broll.filter { it.mode == AutoBroll.MODE || it.mode == V152.STOCK_MODE }
            assertTrue(cards.isNotEmpty())
            for (c in cards.filter { it.mode == AutoBroll.MODE }) assertTrue("visible ${BigCard.visibleMs(c.dur)}", BigCard.visibleMs(c.dur) >= 3000)
            val cov = ViralBuild.coverage(e)
            if (ViralPreset.isOn(o)) assertTrue("viral coverage $cov main ${e.mainMs} hook ${e.hook?.e} broll ${e.broll.map { "${it.t}+${it.dur}:${it.mode}" }} cards ${e.cards.map { "${it.t}+${it.dur}:${it.kind}" }}", cov in 0.40f..0.65f) else assertTrue("reel coverage $cov", cov in 0.33f..0.55f)
        }
        // stickers ~2x bigger than v1.51 (0.14)
        assertTrue(CreatorReel.STICKER >= 0.24f)
    }

    @Test fun j_viralEdl() {
        val e = edl(bright())
        val cta = e.cards.single { it.kind == V152.CARD_CTA }
        assertTrue(cta.t + cta.dur == e.mainMs && cta.dur in 1000..2000)
        assertTrue(cta.text, cta.text in setOf("BACKEND", "WEBSITE"))
        assertTrue(e.cards.any { it.kind == V152.CARD_VS && it.text == "FRONTEND" && it.sub == "BACKEND" })
        assertTrue(e.layout.capY in 0.60f..0.76f)
        assertTrue(e.hook!!.text.isNotBlank())
        // no B-roll under the CTA / vs card
        for (c in e.cards) assertTrue(e.broll.none { it.t < c.t + c.dur && c.t < it.t + it.dur })
        val rep = ViralBuild.report(e, listOf(StockNet.Clip("u", "pixabay", "p", "Pixabay Content License", "alice", 540, 960, 1, 9.0, "mp4"),
            StockNet.Clip("w", "wikimedia", "q", "CC BY-SA 4.0", "", 854, 480, 1, 8.0, "webm")), listOf("Pixabay key nahi"))
        assertTrue(rep, rep.startsWith("Preset: Viral Bright"))
        assertTrue(rep.contains("Stock clips: 2/") && rep.contains("pixabay 1") && rep.contains("wikimedia 1"))
        assertTrue(rep.contains("fallback") && rep.contains("CC BY-SA 4.0"))
        assertFalse(rep.contains("http") || rep.contains(KEY))
        assertEquals("Preset: Creator Reel", ViralBuild.report(edl(CreatorReel.options()), emptyList(), emptyList()))
    }

    @Test fun k_burnedInCheckForKeywordCaptions() {
        val w = 270; val h = 480
        val plain = IntArray(w * h) { 0xFF6E5A4A.toInt() }
        val yellow = plain.copyOf()
        for (y in (0.60f * h).toInt() until (0.66f * h).toInt()) for (x in 50 until 220) if ((x / 5) % 2 == 0) yellow[y * w + x] = V152.YELLOW
        assertEquals(0f, FinalCheck.textScore(yellow, w, h, 0.555f, 0.705f), 0.001f)     // v1.51 check misses outline-less text
        val s = ViralCheck.score(true, yellow, w, h, 0.555f, 0.705f)
        assertTrue(FinalCheck.samplePass(s, ViralCheck.score(true, plain, w, h, 0.555f, 0.705f)))
        assertEquals(FinalCheck.textScore(yellow, w, h, 0.555f, 0.705f), ViralCheck.score(false, yellow, w, h, 0.555f, 0.705f), 0f)
    }

    @Test fun l_uiAndSettingsWired() {
        val ui = File("src/main/java/com/nishant/jarvis/AutoEditActivity.kt").readText()
        assertTrue(ui.contains("presetRow()") && ui.contains("ViralPreset.Id.values()"))
        val st = File("src/main/java/com/nishant/jarvis/KeyHome.kt").readText()   // v1.53: the Pixabay box moved to AI Brain
        assertTrue(st.contains("Prefs.pixabayKey = v.trim()") && st.contains("pixabay.com/api/docs"))
        val eng = File("src/main/java/com/nishant/jarvis/ProEngine.kt").readText()
        assertTrue(eng.contains("StockNet.redact"))
        assertFalse(eng.contains("Log.") && eng.contains("pixKey)") && Regex("Log\\.[a-z]\\(.*pixKey").containsMatchIn(eng))
    }

    // ------------------------------------------------------------------ cut quality: never mid-word (his 11:58 AM)
    private fun dbOf(totalMs: Long, words: List<Span>): FloatArray = FloatArray((totalMs / 20).toInt()) { i -> val t = i * 20L + 10; if (words.any { t >= it.s && t < it.e }) -18f else -62f }

    @Test fun n_cutGuardNeverMidWord() {
        val words = listOf(Span(1000, 1400), Span(1500, 2000), Span(2600, 3000), Span(3060, 3500), Span(4200, 4800))
        val db = dbOf(6000, words)
        val keep = listOf(Span(0, 1700), Span(2650, 4000), Span(4100, 5200))       // end inside "1500-2000", start inside "2600-3000"
        val before = CutGuard.joins(keep, db)
        assertEquals(2, before.size); assertTrue(before[0].midWord); assertTrue(before[0].endCut); assertTrue(CutGuard.joins(keep, db)[0].midWord)
        assertTrue(CutGuard.reportLine(keep, db).startsWith("cuts: 2, mid-word"))
        val fixed = CutGuard.fix(keep, db, 6000)
        val after = CutGuard.joins(fixed, db)
        assertTrue("fixed $fixed", after.none { it.midWord })
        assertEquals("cuts: ${after.size}, mid-word 0", CutGuard.reportLine(fixed, db))
        // whole words kept: 1500-2000 and 2600-3000 survive
        assertTrue(fixed.any { it.s <= 1500 && it.e >= 2000 + 100 })
        assertTrue(fixed.any { it.s <= 2600 - 80 && it.e >= 3000 })
        // a boundary moves at most 120 ms when there is a quiet point that close
        val near = CutGuard.fix(listOf(Span(0, 1460), Span(2560, 4000)), db, 6000)
        assertTrue(near[0].e in 1400..1500)
        // micro pieces (< 0.6 s) merge into a close neighbour
        val micro = CutGuard.fix(listOf(Span(0, 1000), Span(1100, 1420), Span(1450, 3000)), dbOf(4000, listOf(Span(200, 900), Span(1150, 1300), Span(1600, 2800))), 4000)
        assertTrue("micro $micro", micro.none { it.len < 600 })
        // no audio track → unchanged, honest report
        assertTrue(CutGuard.reportLine(keep, null).contains("n/a"))
        // the reel camera still alternates wide / close on every jump cut (hides the join)
        val e = edl(CreatorReel.options())
        val alt = (1 until e.shots.size).count { e.shots[it].scale != e.shots[it - 1].scale }
        assertTrue(alt >= (e.shots.size - 1) / 2)
        assertEquals(30L, AudioMaster.XFADE_MS)
    }

    /** His real Nov 1 raw take (local only, JARVIS_RAW_PCM = 16 kHz mono s16le; never bundled): v1.51 joins vs v1.52 joins. */
    @Test fun p_hisRawTakeNoMidWordJoins() {
        val path = System.getenv("JARVIS_RAW_PCM"); assumeTrue(path != null && File(path).exists())
        val bytes = File(path!!).readBytes()
        val p16 = ShortArray(bytes.size / 2) { i -> ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort() }
        val total = p16.size * 1000L / 16000
        val sb = StringBuilder()
        for (o in listOf(CreatorReel.options(), bright())) {
            val db = Silence.frameDb(p16, 16000)
            val sp = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), maxOf(total, db.size * 20L))
            val e = ProBuilder.build(sp, total, plan(), face, o, db, CutAudio.of(p16))
            val old = e.cut!!.keep
            val thr = CutPolish.wordThreshold(db)
            sb.append(o.styleName).append(" | v1.51 logic: ").append(CutGuard.reportLine(old, db)).append('\n')
            for (j in CutGuard.joins(old, db, thr).filter { it.midWord }) sb.append("   mid-word join at out %.2fs (source %.2fs → %.2fs)%s%s\n".format(j.outMs / 1000f, j.srcEnd / 1000f, j.srcStart / 1000f, if (j.endCut) " word cut at the end" else "", if (j.startCut) " onset clipped" else ""))
            sb.append(o.styleName).append(" | v1.52 logic: ").append(CutGuard.reportLine(e.keep, db)).append('\n')
            assertTrue(sb.toString(), CutGuard.joins(e.keep, db, thr).none { it.midWord })
        }
        File(System.getenv("JARVIS_V152_OUT") ?: "build/screens152").apply { mkdirs() }.let { File(it, "cut_check.txt").writeText(sb.toString()) }
    }

    // ------------------------------------------------------------------ 🧠 Smart Edit: director + video type
    private fun words() = plan().base.words

    @Test fun q_directorRules() {
        val p = Director.rules(words(), "Gemini key nahi")
        assertEquals("rules", p.source)
        assertTrue(p.line(), p.line().startsWith("Director: rules (Gemini key nahi)"))
        val first = p.items.first()
        assertEquals(Director.Intent.HOOK, first.intent); assertEquals(Director.Style.HOOK_SLAM, first.style)
        assertTrue(p.items.any { it.text.contains("backend", true) && it.card in setOf(Director.CardT.CODE, Director.CardT.API) })
        assertTrue(p.items.any { it.intent == Director.Intent.QUESTION && it.style == Director.Style.QUESTION_LABEL })
        assertTrue(p.items.any { it.intent == Director.Intent.CTA && it.card == Director.CardT.NONE })
        assertTrue(p.items.any { it.card == Director.CardT.VS || it.intent == Director.Intent.COMPARISON || it.card == Director.CardT.CHIPS })
        assertTrue(p.cta, p.cta in setOf("BACKEND", "WEBSITE"))
        assertTrue(Director.row(first.copy(s = 4500), "WEB DEV IS DEAD?").startsWith("0:04 hook → 'WEB DEV IS DEAD?' slam"))
    }

    @Test fun r_directorGeminiJsonValidated() {
        val ok = """{"items":[{"t":4.5,"e":6.7,"intent":"hook","card":"none","overlay":"","style":"hook_slam","emph":["DEAD"],"zoom":true,"sfx":"bass","stock":""},
            {"t":27.7,"e":30.9,"intent":"claim","card":"api","overlay":"web","style":"keyword","emph":["backend"],"zoom":false,"sfx":"pop","stock":""},
            {"t":40.6,"e":43.0,"intent":"explain","card":"stock","overlay":"bogus","style":"normal","emph":[],"zoom":false,"sfx":"boom","stock":"server room"},
            {"t":99.0,"e":100.0,"intent":"explain","card":"code","style":"normal"}],"cta":"backend"}"""
        val p = Director.parse(ok, 62_900, words())!!
        assertEquals("gemini", p.source); assertEquals(3, p.items.size)      // t = 99 s is outside the 62.9 s video → dropped
        assertEquals(Director.CardT.API, p.items[1].card); assertEquals("web", p.items[1].overlay)
        assertEquals("", p.items[2].overlay); assertEquals("", p.items[2].sfx); assertEquals("server room", p.items[2].stock)
        assertEquals("BACKEND", p.cta)
        assertTrue(p.items[1].text.contains("backend"))
        // more than half invalid / garbage / empty → null (rules take over)
        assertNull(Director.parse("""{"items":[{"t":1,"intent":"dance","card":"none"},{"t":2,"intent":"hook","card":"laser"},{"t":3,"intent":"hook","card":"none","style":"normal"}]}""", 62_900, words()))
        assertNull(Director.parse("not json", 62_900, words()))
        assertNull(Director.parse("""{"items":[]}""", 62_900, words()))
        assertNotNull(Director.parse("```json\n$ok\n```", 62_900, words()))
        // stored plan round trip + his taps
        val back = Director.fromJson(Director.toJson(p))!!
        assertEquals(p.items, back.items); assertEquals(p.cta, back.cta)
        val c1 = Director.cycle(p, 1); assertEquals(Director.CardT.CHIPS, c1.items[1].card)
        val rm = Director.remove(p, 1); assertEquals(Director.CardT.NONE, rm.items[1].card); assertEquals(Director.Style.NORMAL, rm.items[1].style)
        assertTrue(Director.SYS.contains("hook_slam") && Director.userPrompt(words()).contains("[4.5-6.7] Web Development ab DEAD ho chuka hai?"))
    }

    private fun synth(w: Int, h: Int, f: (Int, Int) -> Int) = IntArray(w * h) { f(it % w, it / w) }

    @Test fun s_videoTypeClassifier() {
        val w = 120; val h = 214
        // screen recording: white editor with dark code lines in the upper half
        val screen = synth(w, h) { x, y -> if (y in 30..110 && (y / 6) % 2 == 0 && x in 10..(20 + (y * 7) % 90) && (x / 3) % 2 == 0) 0xFF202020.toInt() else 0xFFF7F7F7.toInt() }
        val fs = VideoType.features(screen, w, h)
        assertTrue("flat ${fs.flat} edge ${fs.edge}", fs.flat >= 0.4f && fs.edge >= 0.03f)
        val roi = VideoType.roi(screen, w, h)
        assertTrue("roi $roi", roi.t < 0.5f)
        val rS = VideoType.classify(0f, listOf(fs, fs), w, h, roi)
        assertEquals(VideoType.Kind.SCREEN, rS.kind); assertTrue(rS.line().startsWith("Video type: screen recording"))
        // faceless b-roll: busy natural texture, no face
        val rnd = java.util.Random(7)
        val broll = synth(w, h) { x, y -> val v = 60 + ((x * 3 + y * 2) % 80) + rnd.nextInt(60); (0xFF shl 24) or ((v / 2) shl 16) or (v shl 8) or (v / 3) }
        val rF = VideoType.classify(0f, listOf(VideoType.features(broll, w, h)), w, h)
        assertEquals(VideoType.Kind.FACELESS, rF.kind)
        // talking head: his face in most samples
        assertEquals(VideoType.Kind.TALKING, VideoType.classify(0.8f, listOf(VideoType.features(broll, w, h)), w, h).kind)
        assertTrue(VideoType.classify(0f, emptyList(), 1920, 1080).landscape)
        assertEquals(roi, VideoType.roiOf(VideoType.roiString(roi)).let { b -> NBox(b!!.l, b.t, b.r, b.b) }.let { it2 -> if (abs(it2.l - roi.l) < 0.001f) roi else it2 })
    }

    @Test fun t_planToTimelineOnHisTake() {
        val e = edl(CreatorReel.options())
        val d = e.director!!
        assertEquals("rules", d.source)
        val cardItems = d.items.filter { it.card != Director.CardT.NONE && it.card != Director.CardT.VS }
        assertTrue(cardItems.isNotEmpty())
        val map = e.map
        val planned = e.broll.filter { b -> cardItems.any { it2 -> map.isKept(it2.s) && abs(b.t - maxOf(e.hook!!.e + 300, map.toOut(it2.s) - 300)) <= 50 } }
        assertTrue("director cards ${e.broll.map { it.t }}", planned.isNotEmpty())
        for (b in e.broll) { assertTrue(BigCard.visibleMs(b.dur) >= 3000 || b.mode == V152.STOCK_MODE); assertTrue(b.t >= e.hook!!.e) }
        assertTrue(ViralBuild.coverage(e) in 0.30f..0.60f)
        // his taps win: every card removed → only painted fill-in cards remain, never on top of each other
        val none = Director.Plan(d.items.map { it.copy(card = Director.CardT.NONE) }, "rules", "test")
        val e2 = edl(CreatorReel.options().copy(directorPlan = Director.toJson(none)))
        for (k in 1 until e2.broll.size) assertTrue(e2.broll[k].t >= e2.broll[k - 1].t + e2.broll[k - 1].dur)
        // Smart Edit off → no director
        assertNull(edl(CreatorReel.options().copy(smartEdit = false)).director)
        // screen recording: zoom anchor = the busy region, captions low; faceless: no face anchor
        val roi = NBox(0.1f, 0.2f, 0.6f, 0.45f)
        val es = edl(CreatorReel.options().copy(videoType = "screen", videoRoi = VideoType.roiString(roi)))
        assertEquals(roi.l, es.face!!.l, 0.002f); assertTrue(es.layout.capY >= 0.78f)
        assertNull(edl(CreatorReel.options().copy(videoType = "faceless")).face)
        // viral preset uses the plan's CTA word
        assertTrue(edl(bright()).cards.any { it.kind == V152.CARD_CTA && it.text == d.cta })
    }

    // ------------------------------------------------------------------ real network smoke (JARVIS_NET_SMOKE=1)
    @Test fun m_wikimediaSmoke() {
        assumeTrue(System.getenv("JARVIS_NET_SMOKE") == "1")
        val http = object : StockHttp {
            override fun get(url: String, timeoutMs: Int): Pair<Int, String> {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.setRequestProperty("User-Agent", StockNet.UA)
                val code = c.responseCode
                return code to ((if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
            }
        }
        val out = StringBuilder()
        for (q in listOf("laptop", "money", "server room")) {
            val f = StockNet.find(q, null, http)
            out.append(q).append(" -> ").append(f.clip?.let { "${it.provider} ${it.w}x${it.h} ${it.license} ${it.url}" } ?: "none").append(" | ").append(f.reason).append('\n')
        }
        // Pixabay without a key: the real 400 → the reason, never a crash
        val noKey = StockNet.find("laptop", "invalid-key-for-smoke", http)
        out.append("pixabay(bad key) -> ").append(noKey.clip?.provider ?: "none").append(" | ").append(noKey.reason).append('\n')
        File(System.getenv("JARVIS_V152_OUT") ?: "build/screens152").apply { mkdirs() }.let { File(it, "net_smoke.txt").writeText(out.toString()) }
        assertTrue(out.toString(), out.contains("wikimedia"))
        assertTrue(noKey.reason.contains("Pixabay key galat"))
    }

    // ------------------------------------------------------------------ preview (grey placeholder figure, synthetic stock frame)
    @Test fun z_preview() {
        val assets = File("src/main/assets/fonts")
        fun tf(n: String) = Typeface.createFromFile(File(assets, n))
        val fonts = ProFonts(tf("Anton-Regular.ttf"), tf("Poppins-Black.ttf"), tf("Bangers-Regular.ttf"), tf("Poppins-SemiBoldItalic.ttf"), tf("MontserratAlternates-ExtraBold.ttf"), tf("Montserrat-ExtraBold.ttf"))
        // synthetic "stock clip" frame: a blue-teal gradient with a laptop-ish shape (no real stock / creator content)
        val fake = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            c.drawRect(0f, 0f, 540f, 960f, Paint().apply { shader = LinearGradient(0f, 0f, 540f, 960f, 0xFF1E3C72.toInt(), 0xFF2A9D8F.toInt(), Shader.TileMode.CLAMP) })
            val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFDDE3EA.toInt() }
            c.drawRoundRect(RectF(110f, 360f, 430f, 560f), 16f, 16f, q); q.color = 0xFF0F1720.toInt(); c.drawRoundRect(RectF(124f, 374f, 416f, 546f), 10f, 10f, q)
            q.color = 0xFFB8C2CC.toInt(); c.drawRect(80f, 560f, 460f, 590f, q)
            q.color = 0xFF39D98A.toInt(); for (i in 0 until 5) c.drawRect(140f, 392f + i * 28f, 140f + 60f + (i * 53 % 200), 404f + i * 28f, q)
            q.color = Color.WHITE; q.textSize = 26f; c.drawText("STOCK CLIP (placeholder)", 110f, 650f, q)
        }
        val rows = ArrayList<Bitmap>()
        val notes = StringBuilder()
        val faceHigh = NBox(0.39f, 0.58f, 0.61f, 0.72f)      // a framing with room above the head → split-top B-roll
        for (o in listOf(bright(), dark())) {
            val e0 = edl(o)
            val e1 = edl(o, faceHigh)
            val painter0 = ProPainter(e0, fonts, null, null) { b, _ -> if (b.mode == V152.STOCK_MODE) fake else null }
            val painter1 = ProPainter(e1, fonts, null, null) { b, _ -> if (b.mode == V152.STOCK_MODE) fake else null }
            val stock0 = e0.broll.firstOrNull { it.mode == V152.STOCK_MODE }
            val stock1 = e1.broll.firstOrNull { it.mode == V152.STOCK_MODE }
            val card0 = e0.broll.firstOrNull { it.mode == AutoBroll.MODE }
            val vs = e0.cards.firstOrNull { it.kind == V152.CARD_VS }
            val cta = e0.cards.first { it.kind == V152.CARD_CTA }
            val numT = 0L
            // a face-only moment whose caption has a real yellow keyword (not a glue-word line)
            val free = e0.pages.filter { pg -> pg.s > (e0.hook?.e ?: 0) && e0.brollAt(pg.s + 400) == null && e0.cardAt(pg.s + 400) == null }
            val plain = (free.firstOrNull { pg -> KeywordPager.split(pg)?.plain == false } ?: free.firstOrNull())?.let { it.s + 400 } ?: 4000L
            val shots = listOfNotNull(
                Triple(painter0, e0, 300L), Triple(painter0, e0, plain),
                stock1?.let { Triple(painter1, e1, it.t + it.dur / 2) }, stock0?.let { Triple(painter0, e0, it.t + it.dur / 2) },
                card0?.let { Triple(painter0, e0, it.t + it.dur * 3 / 4) }, vs?.let { Triple(painter0, e0, it.t + 1500) }, Triple(painter0, e0, cta.t + cta.dur - 300))
            notes.append(o.styleName).append(": times=").append(shots.map { it.third }).append(" hook='").append(e0.hook?.text).append("' cta=").append(cta.text)
                .append(" vs=").append(vs?.let { it.text + "|" + it.sub }).append(" stock=").append(e0.broll.filter { it.mode == V152.STOCK_MODE }.map { V152.queryOf(it) })
                .append(" coverage=").append((ViralBuild.coverage(e0) * 100).toInt()).append("%\n")
            val row = Bitmap.createBitmap(1080 * shots.size, 1920, Bitmap.Config.ARGB_8888)
            val rc = Canvas(row)
            for ((i, sh) in shots.withIndex()) {
                val (painter, e, t) = sh
                val f = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
                val c = Canvas(f)
                val top = if (o.viral == "dark") 0xFF22262B.toInt() else 0xFF8A8F96.toInt(); val bot = if (o.viral == "dark") 0xFF0E1013.toInt() else 0xFF5D636B.toInt()
                c.drawRect(0f, 0f, 1080f, 1920f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 1920f, top, bot, Shader.TileMode.CLAMP) })
                val sil = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (o.viral == "dark") 0xFF4A5058.toInt() else 0xFFB4BAC2.toInt() }
                val fb = e.camera().faceOut(t) ?: e.face!!
                val cx = (fb.l + fb.r) / 2 * 1080; val r = (fb.r - fb.l) * 1080 * 0.42f
                c.drawCircle(cx, (fb.t + fb.b) / 2 * 1920, r, sil)
                c.drawRoundRect(RectF(cx - r * 2.3f, fb.b * 1920 + r * 0.5f, cx + r * 2.3f, 1920f + 200), r, r, sil)
                val ov = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
                painter.draw(Canvas(ov), t)
                c.drawBitmap(ov, 0f, 0f, null)
                // 15 % guide (thin) so the preview shows nothing above it
                c.drawRect(0f, 0.15f * 1920 - 2, 1080f, 0.15f * 1920 + 2, Paint().apply { color = 0x55FF3B30 })
                rc.drawBitmap(f, 1080f * i, 0f, null)
            }
            rows.add(row)
        }
        val wMax = rows.maxOf { it.width }
        val out = Bitmap.createBitmap(wMax, 1920 * rows.size + 0, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out); oc.drawColor(Color.BLACK)
        for ((i, r) in rows.withIndex()) oc.drawBitmap(r, 0f, 1920f * i, null)
        val dir = File(System.getenv("JARVIS_V152_OUT") ?: "build/screens152").apply { mkdirs() }
        FileOutputStream(File(dir, "jarvis_v1.52_preset_preview.jpg")).use { Bitmap.createScaledBitmap(out, out.width / 4, out.height / 4, true).compress(Bitmap.CompressFormat.JPEG, 86, it) }
        File(dir, "preview_note.txt").writeText(notes.toString())
    }
}
