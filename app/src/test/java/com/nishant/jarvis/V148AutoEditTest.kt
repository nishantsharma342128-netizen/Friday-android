package com.nishant.jarvis

import android.app.Notification
import android.content.Intent
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.48 FRIDAY auto edit helper: safe v2 cuts, real code window, overlay layout pass, step notification, Edit Anything 1080,
 *  InShot + clean copy, inshot_open voice tool (router: no stealing; held-out / blind unchanged). Frames → /tmp/v148/autoedit_screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V148AutoEditTest {
    private fun fx(n: String) = (javaClass.classLoader!!.getResourceAsStream("v146f/$n") ?: File("src/test/resources/v146f/$n").inputStream()).readBytes()
    private val v2words by lazy { V146FEdit.wordsOf(String(fx("face_words.json"))) }
    private val faceN = NBox(0.42f, 0.37f, 0.74f, 0.66f)          // his head in raw30.jpg
    private val face = V146AE.box(faceN)
    private fun words() = v2words.map { Word(it.w, (it.s * 1000).toLong(), (it.e * 1000).toLong(), it.w.endsWith(".") || it.w.endsWith(",") || it.w.endsWith("?")) }
    private fun speechOf(ws: List<Word>): List<Span> { val sp = ArrayList<Span>(); for (w in ws) { val l = sp.lastOrNull(); if (l != null && w.s - l.e < 300) sp[sp.size - 1] = Span(l.s, w.e) else sp.add(Span(w.s, w.e)) }; return sp }

    /** His real transcript plus a "main main" stutter and a Hindi double "jaldi jaldi" that must stay. */
    private fun realish(): List<Word> {
        val ws = words().toMutableList()
        val i = ws.indexOfFirst { it.text == "main" }
        val m = ws[i]
        val shift = 360L
        val out = ArrayList<Word>()
        for ((k, w) in ws.withIndex()) {
            if (k == i) { out.add(Word("main", m.s, m.s + 160)); out.add(Word("main", m.s + 160 + 200, m.e + shift)) }
            else out.add(if (k > i) w.copy(s = w.s + shift, e = w.e + shift) else w)
        }
        val j = out.indexOfFirst { it.text == "seekhna" }
        val sj = out[j]
        val o2 = ArrayList<Word>(out.subList(0, j)); o2.add(Word("jaldi", sj.s, sj.s + 200)); o2.add(Word("jaldi", sj.s + 260, sj.s + 460))
        for (w in out.subList(j, out.size)) o2.add(w.copy(s = w.s + 520, e = w.e + 520))
        return o2
    }

    // ------------------------------------------------------------------ 1. safe filler / false-start cuts
    @Test fun a_v2CutsAreWordSafe() {
        val ws = realish()
        val cuts = V148Cuts.plan(ws)
        val kinds = cuts.groupBy { it.kind }
        assertTrue("umm cut (with the restart it sits in): $cuts", cuts.any { it.words.split(' ').contains("umm") })
        assertTrue("main main stutter cut: $cuts", kinds["stutter"]?.any { it.words == "main" } == true)
        assertTrue("restart 'lekin aapse sabhi' cut: $cuts", kinds["restart"]?.any { it.words.contains("lekin aapse sabhi") } == true)
        assertTrue("jaldi jaldi kept: $cuts", cuts.none { it.words.contains("jaldi") })
        val spans = cuts.map { it.span }
        assertTrue("never inside a kept word", V148Cuts.wordSafe(ws, spans))
        // every kept word keeps >= 30 ms air on both sides
        val dropped = cuts.flatMap { c -> ws.filter { it.s >= c.span.s && it.e <= c.span.e } }.toSet()
        for (w in ws - dropped) for (c in spans) assertTrue("$w vs $c", c.e <= w.s - V148Cuts.WORD_GAP + 1 || c.s >= w.e + V148Cuts.WORD_GAP - 1)
        // the second take of the restart is kept, whole
        val second = ws.withIndex().filter { it.value.text == "lekin" }[1].value
        assertTrue(spans.none { it.s < second.e && second.s < it.e })
    }

    @Test fun b_noCutsWithoutAlignment() {
        val ws = realish()
        assertTrue(V148Cuts.aligned(ws))
        val flat = ws.map { it.copy(s = 1000, e = 1000) }                     // timings collapsed: no alignment
        assertFalse(V148Cuts.aligned(flat)); assertTrue(V148Cuts.plan(flat).isEmpty())
        val few = ws.take(4); assertTrue(V148Cuts.plan(few).isEmpty())
        // his real line "…karna chahte ho. jaise ki aap app development karna chahte ho…" repeats 3 words but is NOT a retake
        assertTrue(V148Cuts.plan(ws).none { it.words.contains("development") || it.words.contains("Kotlin") })
        // a lone filler between kept words is its own cut
        val lone = listOf("aaj", "hum", "umm", "python", "seekhenge", "bilkul", "free", "mein").mapIndexed { i, t -> Word(t, i * 400L, i * 400L + 250) }
        assertEquals(listOf("filler"), V148Cuts.plan(lone).map { it.kind })
        // "hai ki hai ki hai" is not a restart (no content words); "ek ek" / numbers are never stutters
        val junk = listOf("hai", "ki", "hai", "ki", "hai", "ki", "ek", "ek", "theek", "hai").mapIndexed { i, t -> Word(t, i * 300L, i * 300L + 200) }
        assertTrue(V148Cuts.plan(junk).none { it.kind == "restart" || it.words == "ek" })
    }

    @Test fun c_smartCutUsesThemUnderTheSafetyFloor() {
        val ws = realish()
        val speech = speechOf(ws)
        val total = ws.last().e + 1500
        val plan = SmartCut.plan(speech, total, total, ws, emptyList(), ProOptions(broll = false))
        val keep = plan.keep
        fun kept(w: Word) = keep.any { (w.s + w.e) / 2 in it.s..it.e }
        val restart = V148Cuts.plan(ws).first { it.kind == "restart" }
        val firstLekin = ws.first { it.text == "lekin" }
        assertFalse("first take is cut", kept(firstLekin))
        assertTrue("restart cut is inside the cut list", keep.none { it.s < restart.span.e - 100 && restart.span.s + 100 < it.e })
        val second = ws.withIndex().filter { it.value.text == "lekin" }[1].value
        assertTrue("second take kept", kept(second))
        assertTrue("jaldi jaldi both kept", ws.filter { it.text == "jaldi" }.all(::kept))
        val speechMs = speech.sumOf { it.len }
        assertTrue("safety floor: ${keep.sumOf { it.len }} of $speechMs", keep.sumOf { it.len } >= speechMs * SmartCut.FLOOR)
        // with fillers off nothing of v2 is used
        val off = SmartCut.plan(speech, total, total, ws, emptyList(), ProOptions(broll = false, removeFillers = false))
        assertTrue(off.keep.any { (firstLekin.s + firstLekin.e) / 2 in it.s..it.e })
    }

    // ------------------------------------------------------------------ 2+3. code window + layout pass
    private fun edl0(): ProEdl {
        val ws = words()
        val speech = speechOf(ws)
        val total = ws.last().e + 1200
        val plan = ProPlan(AiPlan(words = ws), cards = listOf(AiCard(ws[ws.size / 3].s, "CODING", "seekho")))
        return ProBuilder.build(speech, total, plan, faceN, ProOptions(broll = false))
    }

    @Test fun d_codeCardIsARealWindowBesideOrBelowTheFace() {
        val e = V146AE.upgrade(edl0())
        val cards = e.layers.filter(V148CodeCard::isCode)
        assertTrue("v2 code card made: ${V146AE.lastNote}", cards.isNotEmpty())
        for (l in cards) {
            val b = V148CodeCard.box(l)
            assertFalse("on face $b", b.hits(face)); assertTrue("top $b", b.t >= V146AE.TOP_MIN)
            assertTrue("not on the caption band $b", b.t >= V148Layout.capBand(e).b || b.b <= V148Layout.capBand(e).t)
            assertTrue("real code lines: ${l.text}", l.text.contains('\n') || l.text.contains('('))
            assertEquals(b, V146AE.layerBox(l))
        }
        val toks = V148CodeCard.tokens("for i in range(10):  # ✓")
        assertEquals(V148CodeCard.KW, toks.first { it.first == "for" }.second)
        assertEquals(V148CodeCard.FN, toks.first { it.first == "range" }.second)
        assertEquals(V148CodeCard.NUM, toks.first { it.first == "10" }.second)
        assertEquals(V148CodeCard.OK, toks.last().second)
        assertEquals(V148CodeCard.STR, V148CodeCard.tokens("print(\"hi\")").first { it.first == "\"hi\"" }.second)
    }

    @Test fun e_layoutPassNoTwoOverlaysOverlapNothingOnFace() {
        val e = V146AE.upgrade(edl0())
        val probs = V148Layout.problems(e, face)
        assertTrue("overlaps: $probs  (${V146AE.lastNote})", probs.isEmpty())
        // a forced clash: code card, CTA and a sticker all at the same place and time → moved / trimmed, never stacked
        val t = e.mainMs - 3000
        val code = V148CodeCard.layer(7, "for i in range(10):\n    print(i)", t - 1500, 2200, 0.5f, 0.88f)
        val cta = TextLayer(V148Layout.CTA_ID, "FOLLOW KARO", t, 2400, 0.5f, 0.88f, 0.055f, V146FEdit.ORANGE, t = t)
        val st = Sticker(t - 200, 1500, "python", 0.5f, 0.88f, 0.15f)
        val clash = e.copy(layers = e.layers.filterNot { it.id >= V146AE.LAYER_ID0 } + code + cta, stickers = listOf(st))
        assertFalse("fixture really clashes", V148Layout.problems(clash, face).isEmpty())
        val fixed = V148Layout.resolve(clash, face)
        assertTrue(V148Layout.problems(fixed, face).toString(), V148Layout.problems(fixed, face).isEmpty())
        val cta2 = fixed.layers.first { it.id == V148Layout.CTA_ID }
        assertEquals("CTA keeps its place and time", cta, cta2)
        assertTrue("code card still shown (moved or trimmed): ${V148Layout.lastNote}", fixed.layers.any(V148CodeCard::isCode))
    }

    @Test fun f_realFramesCodeCardCtaCaptionSticker() {
        val e = V146AE.upgrade(edl0())
        val src = BitmapFactory.decodeByteArray(fx("raw30.jpg"), 0, fx("raw30.jpg").size)
        val out = File("/tmp/v148/autoedit_screens").takeIf { it.parentFile?.exists() == true } ?: File("build/screens148ae"); out.mkdirs()
        val painter = ProPainter(e, fonts(), null, null) { _, _ -> null }
        val code = e.layers.first(V148CodeCard::isCode)
        val cta = e.layers.firstOrNull { it.id == V148Layout.CTA_ID }
        val st = e.stickers.first()
        val capT = e.pages.firstOrNull { pg -> val tt = pg.s + 500; tt > (e.hook?.e ?: 0) && e.stickers.none { tt in it.t until it.t + it.dur } && e.layers.none { tt in it.t until it.t + it.dur } }?.let { it.s + 500 } ?: 5000L
        val picks = listOf((code.t + 300) to "code_typing", (code.t + 1300) to "code_card", (st.t + 400) to "sticker", ((cta?.t ?: (e.mainMs - 1500)) + 500) to "cta", capT to "caption")
        val tiles = ArrayList<Bitmap>()
        for ((t, name) in picks) {
            val f = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888); val c = Canvas(f)
            c.drawBitmap(src, null, RectF(0f, 0f, ProPainter.W.toFloat(), ProPainter.H.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            val ov = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888); painter.draw(Canvas(ov), t); c.drawBitmap(ov, 0f, 0f, null)
            var top = 0; for (y in 0 until (1920 * 0.15f).toInt() step 8) for (x in 0 until 1080 step 8) { val px = ov.getPixel(x, y); if (px ushr 24 > 40 && maxOf(Color.red(px), Color.green(px), Color.blue(px)) > 60) top++ }
            assertEquals("$name: overlay pixels in the top 15 %", 0, top)
            FileOutputStream(File(out, "ae148_$name.png")).use { f.compress(Bitmap.CompressFormat.PNG, 90, it) }
            tiles.add(Bitmap.createScaledBitmap(f, 360, 640, true))
        }
        // the code window really is dark (not yellow text): sample its body
        val ov = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888); painter.draw(Canvas(ov), code.t + 1300)
        val b = V148CodeCard.box(code)
        val px = ov.getPixel(((b.l + 0.02f) * 1080).toInt(), ((b.b - 0.012f) * 1920).toInt())
        assertTrue("dark window body ${Integer.toHexString(px)}", px ushr 24 > 200 && Color.red(px) < 60 && Color.green(px) < 60 && Color.blue(px) < 70)
        val sheet = Bitmap.createBitmap(360 * tiles.size + 10 * (tiles.size + 1), 640 + 70, Bitmap.Config.ARGB_8888); val c = Canvas(sheet); c.drawColor(Color.rgb(20, 20, 24))
        tiles.forEachIndexed { i, t -> c.drawBitmap(t, 10f + i * 370f, 60f, null) }
        c.drawText("v1.48 auto edit 1080x1920 · code window typing · code window · sticker · CTA · caption   ${V146AE.lastNote}", 12f, 38f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 20f })
        FileOutputStream(File(out, "ae148_sheet.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
        assertTrue(File(out, "ae148_sheet.png").length() > 10_000)
    }

    // ------------------------------------------------------------------ 4. step progress
    @Test fun g_stepProgressInTheNotification() {
        assertEquals(1, V148Steps.step(0.05f, "Audio sun rahi hoon… pauses + chehra dhoondh rahi hoon"))
        assertEquals(2, V148Steps.step(0.13f, "Captions + edit plan (Gemini)…"))
        assertEquals(2, V148Steps.step(0.2f, "Chehra check kar rahi hoon: camera ki taraf kab dekh rahe ho…"))
        assertEquals(3, V148Steps.step(0.36f, "Music aur sound effects mix kar rahi hoon…"))
        assertEquals(4, V148Steps.step(0.40f, "Video check: pro 1080p…"))
        assertEquals(4, V148Steps.step(0.63f, "Video bana rahi hoon (pro 1080p)… 38%"))
        assertEquals(5, V148Steps.step(0.99f, "Audio jod rahi hoon…"))
        assertEquals(5, V148Steps.step(0.99f, "Clean copy (InShot ke liye)… 40%"))
        assertEquals("Step 4/5: Video encode… 63%  •  ~2 min baaki", V148Steps.title(63, "Video bana rahi hoon…", 120))
        val ctx = RuntimeEnvironment.getApplication()
        val n = EditExportService.build(ctx, 40, "Video check: pro 1080p…", -1)
        assertEquals("Step 4/5: Video encode… 40%", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        val n2 = EditExportService.build(ctx, 18, "Captions + edit plan (Gemini)…", 95)
        assertTrue(n2.extras.getCharSequence(Notification.EXTRA_TITLE).toString().startsWith("Step 2/5: Captions + plan… 18%"))
    }

    // ------------------------------------------------------------------ 5. Edit Anything 1080
    @Test fun h_editAnythingDefaults1080() {
        assertTrue(MParams().hd)
        assertEquals(1080 to 1920, MAspect.P9_16.size(MParams().hd))
        // a v1.47 save carried "hd": false as the old default → 1080 now; his explicit v1.48 choice is kept
        val old = MultiStore.paramsJson(MParams(hd = false)).apply { remove("hd148") }
        assertTrue(MultiStore.paramsOf(old).hd)
        assertFalse(MultiStore.paramsOf(MultiStore.paramsJson(MParams(hd = false))).hd)
        assertEquals(MParams(type = MType.MEME, hd = true), MultiStore.paramsOf(MultiStore.paramsJson(MParams(type = MType.MEME, hd = true))))
        // the 720 retry scales the before/after freeze frames to the 720 canvas
        val fb = mapOf(0 to Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888))
        val s = V148AutoEdit.scaleFreeze(fb, 720, 1280); assertEquals(720, s[0]!!.width); assertEquals(1280, s[0]!!.height)
        assertFalse("no 480 anywhere", MAspect.values().any { minOf(it.size(false).first, it.size(false).second) < 720 })
    }

    // ------------------------------------------------------------------ 6+7. clean copy + InShot
    @Test fun i_cleanCopyIsCutsOnly1080Then720() {
        val l = V148AutoEdit.cleanLadder()
        assertEquals(1080, l.first().width); assertEquals(1920, l.first().height)
        // v1.51: mastered voice track first (his -20.7 LUFS clean copy), raw audio only as the last try
        assertTrue(l.all { it.width >= 720 && it.overlay == OverlayLevel.NONE && !it.zoom && !it.grade })
        assertEquals(AudioRoute.TRACK, l.first().audio); assertEquals(AudioRoute.SOURCE, l.last().audio)
        val e = V146AE.upgrade(edl0())
        val c = V148AutoEdit.cleanEdl(e)
        assertEquals(e.keep, c.keep); assertNull(c.tail); assertNull(c.hook)
        assertTrue(c.stickers.isEmpty() && c.layers.isEmpty() && c.cards.isEmpty() && c.sfx.isEmpty() && c.punches.isEmpty())
        assertEquals("FRIDAY_20261031_220000_NO_TEXT_InShot.mp4", V148AutoEdit.cleanName("FRIDAY_20261031_220000"))   // v1.51 clear name
        val ctx = RuntimeEnvironment.getApplication()
        assertTrue("default ON", V148AutoEdit.cleanOn(ctx))
        assertTrue(V148AutoEdit.wantClean(ctx, ProOptions(), basic = false))
        assertFalse("basic cut-only export needs no twin", V148AutoEdit.wantClean(ctx, ProOptions(), basic = true))
        V148AutoEdit.setCleanOn(ctx, false); assertFalse(V148AutoEdit.wantClean(ctx, ProOptions(), false)); V148AutoEdit.setCleanOn(ctx, true)
        assertTrue(V148AutoEdit.resultNote(true, 1080).contains("1080p")); assertTrue(V148AutoEdit.resultNote(false, 0).contains("nahi"))
    }

    private fun videoFile(name: String): File = File(File(File(RuntimeEnvironment.getApplication().filesDir, "autoedit"), "exports").apply { mkdirs() }, name).apply { writeBytes(ByteArray(2048) { 1 }) }

    @Test fun j_inshotOpensTheExportOrTheShareSheet() {
        val ctx = RuntimeEnvironment.getApplication()
        val f = videoFile("FRIDAY_20261031_220000.mp4")
        val sh = Shadows.shadowOf(ctx)
        // not installed → share chooser
        assertEquals(V148AutoEdit.Opened.CHOOSER, V148AutoEdit.openInInShot(ctx, f))
        assertEquals(Intent.ACTION_CHOOSER, sh.nextStartedActivity.action)
        // installed → straight into InShot with a read grant on the file
        Shadows.shadowOf(ctx.packageManager).installPackage(PackageInfo().apply { packageName = V148AutoEdit.INSHOT })
        assertEquals(V148AutoEdit.Opened.INSHOT, V148AutoEdit.openInInShot(ctx, f))
        val i = sh.nextStartedActivity
        assertEquals(V148AutoEdit.INSHOT, i.`package`); assertEquals(Intent.ACTION_SEND, i.action); assertEquals("video/mp4", i.type)
        @Suppress("DEPRECATION") val u = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", u.scheme); assertEquals(AnyFileProvider.AUTHORITY, u.authority); assertTrue(u.toString().contains("FRIDAY_20261031_220000.mp4"))
        assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0); assertEquals(u, i.clipData!!.getItemAt(0).uri)
        // Android 11+ package visibility
        assertTrue(File("src/main/AndroidManifest.xml").readText().contains("<package android:name=\"com.camerasideas.instashot\" />"))
        // the done notification carries the action
        assertEquals("InShot mein kholo", V148AutoEdit.notifAction(ctx, "content://media/external/video/media/7")!!.title.toString())
        val dn = EditExportService.doneNotification(ctx, true, "1080p", "content://media/external/video/media/7")
        assertTrue(dn.actions.map { it.title.toString() }.toString(), dn.actions.take(3).any { it.title.toString() == "InShot mein kholo" })
    }

    @Test fun k_voiceToolOpensLastOrCleanCopy() {
        val ctx = RuntimeEnvironment.getApplication(); HandsFree.syncForTests = true
        Shadows.shadowOf(ctx.packageManager).installPackage(PackageInfo().apply { packageName = V148AutoEdit.INSHOT })
        val sh = Shadows.shadowOf(ctx)
        val full = videoFile("FRIDAY_20261031_221500.mp4"); val clean = videoFile("FRIDAY_20261031_221500_clean.mp4")
        V148AutoEdit.remember(ctx, false, null, full.absolutePath)
        val r0 = V146.native(ctx, "inshot_open", mapOf("copy" to "clean"), "clean wali inshot mein khol")!!
        assertTrue("no clean yet → full edit: ${r0.text}", r0.text.contains("full edit"))
        @Suppress("DEPRECATION") assertTrue(sh.nextStartedActivity.getParcelableExtra<Uri>(Intent.EXTRA_STREAM).toString().endsWith("221500.mp4"))
        V148AutoEdit.remember(ctx, true, null, clean.absolutePath)
        val r = V146.native(ctx, "inshot_open", mapOf("copy" to "clean"), "clean wali inshot mein khol")!!
        assertTrue(r.text, r.text.startsWith("🎬 InShot mein clean copy"))
        @Suppress("DEPRECATION") assertTrue(sh.nextStartedActivity.getParcelableExtra<Uri>(Intent.EXTRA_STREAM).toString().endsWith("_clean.mp4"))
        val r2 = V146.native(ctx, "inshot_open", emptyMap(), "inshot mein khol")!!
        assertTrue(r2.text, r2.text.contains("last edit"))
        // a new full edit forgets the old twin
        V148AutoEdit.remember(ctx, false, null, full.absolutePath); assertNull(V148AutoEdit.last(ctx, true))
    }

    // ------------------------------------------------------------------ 8. router
    private val MINE = listOf("InShot mein khol", "last video inshot mein edit karna hai", "inshot mein kholo", "video inshot mein bhej do",
        "edit wali video inshot me daal do", "meri last edit inshot pe khol do", "clean wali video inshot mein edit karna hai", "bina text wali copy inshot mein kholo",
        "friday wali video inshot mein edit karunga", "is video ko inshot mein open karo")
    private val NOT_MINE = listOf("auto edit kar", "thumbnail bana", "studio mein kholo", "inshot kholo", "inshot app kholo", "inshot kaise use karte hai",
        "inshot download karo", "last edit studio mein kholo", "video enhance kar", "is video ka thumbnail bana", "capcut kholo", "youtube kholo")
    private fun tool(p: String) = HfRouter.route(p)?.tool

    @Test fun l_routerInshotOpenWithoutStealing() {
        for (p in MINE) assertEquals(p, "inshot_open", tool(p))
        assertEquals("clean", HfRouter.route("clean wali video inshot mein edit karna hai")!!.args["copy"])
        assertEquals("clean", HfRouter.route("bina text wali copy inshot mein kholo")!!.args["copy"])
        for (p in NOT_MINE) assertTrue("$p → ${tool(p)}", tool(p) != "inshot_open")
        val t = HfTools.byId("inshot_open"); assertNotNull("in HfTools.ALL", t); t!!
        assertEquals(HfTools.Risk.SAFE, t.risk); assertEquals("n:inshot_open", t.exec); assertTrue(t.examples.size >= 2)
        for (e in t.examples) assertEquals(e, "inshot_open", tool(e))
        org.json.JSONObject(HfTools.schema(t).toString()); org.json.JSONObject(HfTools.geminiSchema(t).toString())
        assertEquals(HfTools.ALL.size, HfTools.ids.toSet().size)
        assertTrue("inshot_open" in V146.NATIVES)
    }

    private fun corpus(name: String): List<Pair<String, String>> = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").inputStream())
        .bufferedReader().readLines().filter { it.contains('\t') }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() }
    @Test fun m_heldOutAndBlindUnchanged() {
        val ho = corpus("holdout"); val bl = corpus("corpus")
        fun score(rows: List<Pair<String, String>>) = rows.count { (p, w) -> (tool(p) ?: "chat") == w }
        val stolen = (ho + bl).filter { (p, w) -> tool(p) == "inshot_open" && w != "inshot_open" }
        assertTrue("inshot_open took: $stolen", stolen.isEmpty())
        val h = score(ho); val b = score(bl)
        val rep = String.format("held-out %d/%d = %.1f%%  blind %d/%d = %.1f%%", h, ho.size, h * 100.0 / ho.size, b, bl.size, b * 100.0 / bl.size)
        File("/tmp/v148").takeIf { it.isDirectory }?.let { File(it, "autoedit_router.txt").writeText(rep + "\n") }
        assertTrue(rep, h * 1000 >= 950 * ho.size); assertTrue(rep, b * 1000 >= 978 * bl.size)
    }

    private fun fonts(): ProFonts {
        val a = File("src/main/assets/fonts")
        fun tf(n: String) = Typeface.createFromFile(File(a, n))
        return ProFonts(tf("Anton-Regular.ttf"), tf("Poppins-Black.ttf"), tf("Bangers-Regular.ttf"), tf("Poppins-SemiBoldItalic.ttf"), tf("MontserratAlternates-ExtraBold.ttf"))
    }
}
