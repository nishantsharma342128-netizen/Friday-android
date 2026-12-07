package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v1.64 🎬 Smart Edit (pro): director plan parse / validate, B-roll pick + fallback, overlay placement (never over his face),
 * the segmentation compositor (3D title behind his head), the painter, the voice route and the job JSON.
 * Fixture: test/resources/v164/director_plan.json = a real plan the director prompt produced for his Nov 2 B.Tech raw video (box run).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V164SmartTest {
    private val S = V164Smart
    private fun fixture() = javaClass.getResourceAsStream("/v164/director_plan.json")!!.readBytes().toString(Charsets.UTF_8)
    private fun bigOverlaps(p: V164Smart.Plan): Boolean {
        val b = p.moms.filter { it.kind in S.BIG }.sortedBy { it.t }
        return b.zipWithNext().any { (a, c) -> c.t < a.e + S.GAP_MS }
    }

    // ------------------------------------------------------------------ prompt + parse
    @Test fun promptCarriesDurationAndWordTimings() {
        val t = "len {DUR} s\n{WORDS}"
        val p = S.prompt(t, 57_000, listOf(Word("B.TECH", 3330, 3630), Word("karke", 3630, 3930)))
        assertTrue(p.contains("len 57.00 s")); assertTrue(p.contains("B.TECH(3.33-3.63) karke(3.63-3.93)"))
        assertTrue(S.prompt(t, 1000, emptyList()).contains("no transcript"))
    }

    @Test fun parseIsLenientAboutFencesAndAliases() {
        val raw = "Sure!\n```json\n{\"hook\":{\"text\":\"b.tech = job?\",\"sub\":\"nahi\"},\"moments\":[{\"type\":\"terminal\",\"t\":5,\"e\":8,\"code\":\"a\\nb\"},{\"kind\":\"lower third\",\"t\":10,\"text\":\"x\"},{\"kind\":\"weird\",\"t\":1}]}\n```"
        val p = S.parse(raw, 30_000)!!
        assertEquals(listOf(S.CODE, S.STRIP), p.moms.map { it.kind })
        assertEquals(5000L, p.moms[0].t); assertEquals("b.tech = job?", p.hook!!.text)
        assertNull(S.parse("no json here", 1000)); assertNull(S.parse("{\"moments\":[]}", 1000)); assertNull(S.parse(null, 1000))
    }

    @Test fun realDirectorPlanValidatesClean() {
        val p0 = S.parse(fixture(), 57_000)!!
        assertTrue(p0.moms.size >= 30)
        val p = S.validate(p0, 57_000, 2840)
        assertFalse("no two big visuals together", bigOverlaps(p))
        for (m in p.moms) {
            val l = S.LEN[m.kind]!!
            if (l.max > 0) assertTrue("${m.kind} ${m.dur}", m.dur in l.min..l.max)
            assertTrue("last second free", m.e <= 56_000)
            if (m.kind != S.TITLE && m.kind != S.ZOOM) assertTrue("${m.kind} not in the hook", m.t >= 2840 + 800)
        }
        assertTrue(p.count(S.BROLL) in 4..9); assertTrue(p.count(S.TITLE) in 3..6); assertTrue(p.count(S.CODE) >= 1); assertTrue(p.count(S.EMOJI) >= 3)
        p.moms.filter { it.kind == S.TITLE }.forEach { m -> assertTrue(m.text.lines().size <= 2 && m.text.lines().all { it.length <= 14 }) }
        p.moms.filter { it.kind == S.CODE }.forEach { m -> assertTrue(m.code.lines().size <= 6 && m.code.lines().all { it.length <= 28 }) }
        assertEquals("B.TECH = JOB?", p.hook!!.text)
    }

    @Test fun validateRepairsOverlapsLengthsHookTailAndCaps() {
        val ms = listOf(
            V164Smart.Mom(S.BROLL, 500, 2000, query = "laptop"),                 // in the hook → out
            V164Smart.Mom(S.BROLL, 5000, 9000, query = "Office, Job!!"),          // too long → 2.6 s; query cleaned
            V164Smart.Mom(S.TITLE, 6000, 7000, text = "too close"),              // overlaps the B-roll, lower priority → out
            V164Smart.Mom(S.CODE, 8000, 8100, code = "a\nb\nc"),                 // overlaps + higher priority → replaces the B-roll
            V164Smart.Mom(S.STRIP, 19_500, 22_000, text = "ends in the last second"),
            V164Smart.Mom(S.TITLE, 12_000, 13_000, text = "bahut zyada zaroori hai yaar"),
        ) + (0 until 20).map { V164Smart.Mom(S.EMOJI, 3000L + it * 300, emoji = "🔥🔥🔥") }
        val p = S.validate(V164Smart.Plan(null, "", emptyList(), ms, null), 20_000, 0)
        assertFalse(bigOverlaps(p))
        assertNull(p.moms.firstOrNull { it.kind == S.BROLL && it.t < 800 })
        val code = p.moms.single { it.kind == S.CODE }
        assertEquals(8000L, code.t); assertTrue(code.dur >= 2200)
        assertTrue(p.moms.none { it.kind == S.BROLL && it.t == 5000L })
        assertTrue(p.moms.none { it.kind == S.STRIP })                           // could not keep 1.5 s before the free last second
        val ti = p.moms.single { it.kind == S.TITLE }
        assertTrue(ti.text.lines().size <= 2 && ti.text.lines().all { it.length <= 14 })
        val em = p.moms.filter { it.kind == S.EMOJI }
        assertTrue(em.size <= S.capOf(S.EMOJI, 20_000)); assertTrue(em.zipWithNext().all { (a, b) -> b.t - a.t >= 1500 })
        assertTrue(em.all { it.emoji.codePointCount(0, it.emoji.length) == 1 })
        assertTrue(p.notes.isNotEmpty())
        assertEquals("BILKUL NAHI", S.fitTitle("bilkul\\nnahi"))            // short: one line, nothing hides behind his head
        assertEquals("BAHUT\nZAROORI", S.fitTitle("BAHUT\nZAROORI"))
        assertEquals(6, S.fitCode((1..12).joinToString("\n") { "x".repeat(50) }).lines().size)
    }

    @Test fun planJsonRoundTripKeepsClipsAndMasks() {
        val p = S.validate(S.parse(fixture(), 57_000)!!, 57_000, 2840).let { v -> v.copy(maskDir = "/m", moms = v.moms.map { if (it.kind == S.BROLL) it.copy(clip = "/c/${it.t}.mp4") else it }) }
        val q = S.fromJson(S.toJson(p))!!
        assertEquals(p.moms.size, q.moms.size); assertEquals("/m", q.maskDir)
        assertEquals(p.moms.filter { it.kind == S.BROLL }.map { it.clip }, q.moms.filter { it.kind == S.BROLL }.map { it.clip })
        assertEquals(p.moms.map { it.t }, q.moms.map { it.t }); assertEquals(p.hook, q.hook)
        // the job carries it (ProOptionsJson)
        val o = ProOptions(smartPro = true, smartPlan = S.toJson(p))
        val o2 = ProOptionsJson.fromJson(ProOptionsJson.toJson(o))
        assertTrue(o2.smartPro); assertEquals(o.smartPlan, o2.smartPlan)
        assertFalse(ProOptionsJson.fromJson(ProOptionsJson.toJson(ProOptions())).smartPro)
    }

    // ------------------------------------------------------------------ B-roll pick + fallback
    @Test fun pickParsesAndRejects() {
        assertEquals(1, V164Smart.Pick.parse("{\"pick\":2,\"why\":\"laptop\"}", 5).index)
        assertEquals(-1, V164Smart.Pick.parse("{\"pick\":0,\"why\":\"none\"}", 5).index)
        assertEquals(-1, V164Smart.Pick.parse("{\"pick\":9}", 5).index)
        assertEquals(-1, V164Smart.Pick.parse("garbage", 5).index)
        val r = V164Smart.Pick.parseBatch("```json\n{\"picks\":[{\"slot\":2,\"pick\":3,\"why\":\"office\"},{\"slot\":1,\"pick\":0,\"why\":\"no match\"},{\"slot\":3,\"pick\":7}]}\n```", listOf(4, 5, 5))
        assertEquals(listOf(-1, 2, -1), r.map { it.index }); assertEquals("office", r[1].why)
        assertEquals(listOf(-1, -1), V164Smart.Pick.parseBatch(null, listOf(3, 3)).map { it.index })
        val bp = V164Smart.Pick.batchPrompt(listOf(V164Smart.Mom(S.BROLL, 0, 1000, query = "google search laptop") to "maine google par"), listOf(5))
        assertTrue(bp.contains("Slot 1: he says \"maine google par\"") && bp.contains("answer 0") && bp.contains("S1C2"))
    }

    @Test fun candidatesFromPixabayJson() {
        fun hit(id: Int, w: Int, size: Long, dur: Int, thumb: Boolean = true) = "{\"id\":$id,\"duration\":$dur,\"tags\":\"office, work\",\"videos\":{\"small\":{\"url\":\"https://cdn.pixabay.com/v/$id.mp4\",\"width\":$w,\"height\":${w * 9 / 16},\"size\":$size" +
            (if (thumb) ",\"thumbnail\":\"https://cdn.pixabay.com/t/$id.jpg\"" else "") + "}}}"
        val json = "{\"hits\":[" + listOf(hit(1, 1280, 3_000_000, 10), hit(2, 3840, 3_000_000, 10), hit(3, 960, 30_000_000, 10), hit(4, 960, 2_000_000, 1),
            hit(5, 960, 2_000_000, 9, thumb = false), hit(6, 1280, 2_000_000, 12), hit(7, 1280, 2_000_000, 12), hit(8, 1280, 2_000_000, 12), hit(9, 1280, 2_000_000, 12), hit(10, 1280, 2_000_000, 12)).joinToString(",") + "]}"
        val c = V164Smart.Pick.candidates(json, setOf("https://cdn.pixabay.com/v/6.mp4"))
        assertEquals(listOf("1", "7", "8", "9", "10"), c.map { it.id })      // 4K, too big, too short, no thumbnail, already used → skipped; max 5
        assertTrue(c.all { it.thumb.startsWith("https://") })
        assertTrue(V164Smart.Pick.candidates("{oops").isEmpty())
    }

    @Test fun rejectedSlotBecomesTitleOrCodeNeverAClip() {
        val m = V164Smart.Mom(S.BROLL, 10_000, 11_500, query = "unemployed young man", clip = "/x.mp4")
        val t = V164Smart.Pick.fallbackFor(m, "WO LOG BEROZGAR HAIN")
        assertEquals(S.TITLE, t.kind); assertEquals("BEROZGAR", t.text); assertEquals("", t.clip)
        val c = V164Smart.Pick.fallbackFor(m.copy(query = "app developer"), "APP DEVELOPMENT BHI HO SAKTI HAI")
        assertEquals(S.CODE, c.kind); assertTrue(c.code.lines().size >= 3); assertTrue(c.dur >= 2200)
        // a B-roll with no downloaded clip never reaches the edit
        val e = S.apply(edl(), V164Smart.Plan(null, "", emptyList(), listOf(m.copy(t = 6000, e = 7500, clip = "")), null))
        assertTrue(e.broll.isEmpty())
    }

    // ------------------------------------------------------------------ apply + placement (never over his face)
    private val face = NBox(0.43f, 0.37f, 0.73f, 0.58f)
    private fun edl(): ProEdl {
        val words = (0 until 60).map { Word("w$it", 1000L + it * 450, 1000L + it * 450 + 380) }
        val speech = listOf(Span(900, 13_000), Span(14_000, 28_500))
        return ProBuilder.build(speech, 30_000, ProPlan(AiPlan(words = words)), face, ProOptions(scenes = CreatorReel.ID))
    }
    private fun smartPlan() = V164Smart.Plan(V164Smart.Hook("B.TECH = JOB?", "NAHI"), "upbeat", emptyList(), listOf(
        V164Smart.Mom(S.TITLE, 4000, 5500, text = "BEROZGAR", color = "orange"),
        V164Smart.Mom(S.BROLL, 7000, 8500, query = "office", clip = "/c/office.mp4", transition = "whip", sfx = "whoosh"),
        V164Smart.Mom(S.CODE, 10_000, 13_000, title = "skill.js", lang = "javascript", code = "const a = 1;\nlet b = 2;\nconsole.log(a + b);"),
        V164Smart.Mom(S.STRIP, 15_000, 17_000, text = "EK SKILL = JOB", color = "teal"),
        V164Smart.Mom(S.EMOJI, 18_000, emoji = "🎯"),
        V164Smart.Mom(S.ZOOM, 20_000)), V164Smart.Hook("B.TECH SE JOB?", "NAHI"))

    @Test fun applyBuildsTheSmartEditAndDropsFillerCards() {
        val e0 = edl()
        val e = S.apply(e0, smartPlan())
        val ed = e.smart!!
        assertNull("the hook is the 3D title", e.hook)
        assertTrue(ed.titles.first().hook); assertEquals(0L, ed.titles.first().t)
        assertEquals(listOf("B.TECH = JOB?", "BEROZGAR"), ed.titles.take(2).map { it.text })
        // long empty stretches get his own stressed word / line (gap filler), never a generic card
        val pageWords = e0.pages.flatMap { pg -> pg.words.map { it.text.uppercase() } }.toSet()
        assertTrue(ed.titles.drop(2).all { it.text in pageWords }); assertTrue(ed.titles.size <= 2 + e0.mainMs / 8000 + 1)
        assertEquals(1, e.broll.size); assertTrue(e.broll[0].query.startsWith(S.PREFIX)); assertEquals("full", e.broll[0].mode)
        assertTrue(e.transitions.any { it.t == e.broll[0].t && it.kind == "whip" }); assertTrue(e.transitions.any { it.kind == "return" })
        assertTrue(e.sfx.any { it.name == "whip" }); assertTrue(e.sfx.any { it.name == "pop" })
        assertTrue(e.cards.isEmpty()); assertTrue(e.stickers.isEmpty())
        assertEquals(1, ed.codes.size); assertEquals(1, ed.strips.size); assertEquals(1, ed.emojis.size)
        assertTrue(ed.maskWindows.size >= 2)
        // the time map: source 14.0 s → output (the 13–14 s pause was cut)
        val map = e0.map
        assertEquals(map.toOut(4000), ed.titles[1].t)
        // nothing over his face
        val cam = e.camera()
        for (c in ed.codes) { var t = c.t; while (t < c.t + c.dur) { cam.faceOut(t)?.let { f -> assertFalse("code over face @$t ${c.box} $f", V164Smart.Place.overlaps(c.box, f)) }; t += 100 } }
        for (s in ed.strips) { var t = s.t; while (t < s.t + s.dur) { cam.faceOut(t)?.let { f -> assertFalse("strip over face", V164Smart.Place.overlaps(s.box, f)) }; t += 100 } }
        for (m in ed.emojis) cam.faceOut(m.t)?.let { f -> assertFalse("emoji on face", m.x > f.l && m.x < f.r && m.y > f.t && m.y < f.b) }
        assertTrue(ed.codes.all { it.box.r - it.box.l >= 0.62f })
        // the whole project path (Studio preview == export) picks it up from the options
        val o = e0.opt.copy(smartPro = true, smartPlan = S.toJson(smartPlan()))
        val viaProject = V148Project.finish(e0.copy(opt = o))
        assertNotNull(viaProject.smart); assertTrue(viaProject.broll.all { it.query.startsWith(S.PREFIX) })
        assertNull(V148Project.finish(e0).smart)
    }

    @Test fun placementNeverCoversTheFace() {
        val faces = listOf(NBox(0.43f, 0.37f, 0.73f, 0.58f), NBox(0.3f, 0.2f, 0.7f, 0.5f), NBox(0.25f, 0.45f, 0.75f, 0.70f), NBox(0.1f, 0.1f, 0.4f, 0.35f), NBox(0.35f, 0.05f, 0.65f, 0.3f))
        for (f in faces) for (lines in 2..7) {
            val c = V164Smart.Place.code(f, 0.73f, lines)
            assertFalse("code $c over $f", V164Smart.Place.overlaps(c, f)); assertTrue(c.r - c.l >= 0.62f); assertTrue(c.b - c.t >= 0.12f)
            val s = V164Smart.Place.strip(f, 0.73f); assertFalse("strip $s over $f", V164Smart.Place.overlaps(s, f))
            for (i in 0..3) { val (x, y) = V164Smart.Place.emoji(f, i); assertFalse("emoji on $f", x > f.l && x < f.r && y > f.t && y < f.b) }
        }
        // the 3D title zone touches the top of his head (so the mask hides it behind him) but stays in the top half
        val tb = V164Smart.Place.title(face); assertTrue(tb.b > face.t - 0.05f && tb.b < 0.5f && tb.t >= 0.04f)
    }

    // ------------------------------------------------------------------ segmentation compositor
    @Test fun cutOutHidesOnlyThePersonThroughTheCamera() {
        val mw = 100; val mh = 100
        val a = ByteArray(mw * mh); for (y in 0 until mh) for (x in 50 until mh) a[y * mw + x] = 255.toByte()     // person = right half of the source
        val mask = V164Comp.Mask(mw, mh, a)
        val px = IntArray(100 * 10) { 0xFFFFFFFF.toInt() }
        val n = V164Comp.cutOut(px, 100, 10, 0, 0, 100, 10, mask, Cam(1f, 0f, 0f))
        assertEquals(255, px[5 * 100 + 10] ushr 24); assertEquals(0, px[5 * 100 + 80] ushr 24)
        assertTrue(n in 450..560)
        // camera zoom 2x on the left quarter: output x 0..1 = source 0..0.5 → nothing hidden except the very edge
        val px2 = IntArray(100 * 10) { 0xFFFFFFFF.toInt() }
        V164Comp.cutOut(px2, 100, 10, 0, 0, 100, 10, mask, Cam(2f, 0f, 0f))
        assertEquals(255, px2[5 * 100 + 50] ushr 24); assertTrue(px2[5 * 100 + 99] ushr 24 < 255)
        // transparent pixels stay untouched
        val px3 = IntArray(100) { 0 }; assertEquals(0, V164Comp.cutOut(px3, 100, 1, 0, 0, 100, 1, mask, Cam(1f, 0f, 0f)))
    }

    @Test fun templateSilhouetteCoversHeadAndBodyNotTheWall() {
        val m = V164Comp.template(face)
        assertTrue(m.sample(0.58f, 0.45f) > 200)                                   // face
        assertTrue(m.sample(0.58f, 0.33f) > 200)                                   // hair above the face box
        assertTrue(m.sample(0.58f, 0.90f) > 200)                                   // body
        assertTrue(m.sample(0.10f, 0.20f) < 20); assertTrue(m.sample(0.95f, 0.20f) < 20)   // wall
        assertTrue(m.coverage() in 0.15f..0.6f)
        val conf = FloatArray(4) { it * 0.33f }
        assertEquals(listOf(0, 0, 197, 255), V164Comp.fromConfidence(conf, 2, 2).a.map { it.toInt() and 0xFF })
        val times = V164Comp.sampleTimes(listOf(Span(1000, 1500), Span(1400, 2000)))
        assertTrue(times.first() <= 1000 && times.last() >= 2000 && times.toList() == times.toList().sorted() && times.distinct().size == times.size)
        assertEquals(1, V164Comp.nearest(longArrayOf(100, 200, 300), 210)); assertEquals(-1, V164Comp.nearest(longArrayOf(100), 900))
    }

    @Test fun painterDrawsTitleBehindHeadCodeStripEmoji() {
        val e = S.apply(edl(), smartPlan())
        val ed = e.smart!!
        val fonts = ProFonts(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.DEFAULT_BOLD,
            android.graphics.Typeface.DEFAULT, android.graphics.Typeface.DEFAULT)
        val full = V164Comp.Mask(4, 4, ByteArray(16) { 255.toByte() })
        val vpNoMask = V164Painter(e, ed, fonts, e.camera()) { null }
        val vpAll = V164Painter(e, ed, fonts, e.camera()) { full }
        fun alphaSum(vp: V164Painter, t: Long, under: Boolean = true): Long {
            val b = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888); val c = Canvas(b)
            if (under) vp.drawUnder(c, t) else vp.drawOver(c, t)
            val px = IntArray(1080 * 1920); b.getPixels(px, 0, 1080, 0, 0, 1080, 1920); return px.sumOf { (it ushr 24).toLong() }
        }
        val tt = ed.titles[1].t + 900
        val title = alphaSum(vpNoMask, tt)
        assertTrue("title drawn", title > 1_000_000)
        assertTrue("whole frame is person → title fully hidden", alphaSum(vpAll, tt) < title / 50)
        val code = ed.codes[0]; assertTrue(alphaSum(vpNoMask, code.t + 1500) > 5_000_000)
        assertTrue(alphaSum(vpNoMask, ed.strips[0].t + 800, under = false) > 1_000_000)
        assertTrue(vpNoMask.busy(ed.emojis[0].t + 100))
        // ProPainter redraws every frame while a smart overlay is on screen
        val pp = ProPainter(e, fonts, null, null) { _, _ -> null }.also { it.smartMasks = { null } }
        assertTrue(pp.key(tt).startsWith("a")); assertTrue(pp.key(code.t + 10).startsWith("a"))
        val b = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888); pp.draw(Canvas(b), tt)
        // thumbnail: hook title + pill drawn onto the frame
        val frame = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF555555.toInt()) }
        val th = vpNoMask.thumbnail(frame, null, null)
        val px = IntArray(1080 * 1920); th.getPixels(px, 0, 1080, 0, 0, 1080, 1920)
        assertTrue(px.count { it != 0xFF555555.toInt() } > 50_000)
        tokenColours()
    }
    private fun tokenColours() {
        val t = V164Painter.tokens("const x = \"hi\"; // note")
        assertEquals(0xFFC678DD.toInt(), t.first { it.first == "const" }.second)
        assertEquals(0xFF98C379.toInt(), t.first { it.first == "\"hi\"" }.second)
        assertEquals(0xFF7F848E.toInt(), t.last().second)
        assertEquals("const x = \"hi\"; // note", t.joinToString("") { it.first })
    }

    @Test fun versionIs164() {
        assertTrue(AppVersion.CODE >= 78)     // v1.64.1 = 79 (V1641SmartFixTest pins it)
        val g = java.io.File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}") && g.contains("versionName '${AppVersion.NAME}'"))
        assertTrue(g.contains("play-services-tflite-java"))      // TFLite from Play services (only the JNI client stub ships)
        val m = java.io.File("src/main/AndroidManifest.xml").readText()
        assertEquals("no new permission", 42, Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(m).map { it.groupValues[1] }.toSet().size)
    }

    // ------------------------------------------------------------------ voice route
    @Test fun voiceRoutesSmartEdit() {
        for (s in listOf("smart edit karo", "pro edit karo", "meri video ka smart edit karo", "professional edit kar do", "smart edit pro chalao"))
            assertEquals(s, Cmd.AutoEditRef("smart pro"), CommandParser.parse(s))
        assertEquals(VEdit.ApplyStyle("smart pro"), VideoParser.edit("smart edit karo"))
        assertEquals(Cmd.Persona("friday", "smart edit karo"), CommandParser.parse("friday smart edit karo"))     // FRIDAY wakes, then runs the same route
        assertEquals(Cmd.AutoEdit, CommandParser.parse("meri video edit karo"))
        assertEquals(Cmd.AutoEditRef(null), CommandParser.parse("is video jaisa edit karo"))
    }
}
