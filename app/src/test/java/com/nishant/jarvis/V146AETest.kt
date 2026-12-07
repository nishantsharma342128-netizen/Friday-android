package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.46 AE: auto edit export 1080p default, overlay-keeping fallbacks, no white cards, Auto Edit v2 events in the REAL
 *  ProEdl the phone renders, face / top rule; real 1080x1920 frames painted by the phone's own ProPainter → /tmp/v146/ae/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V146AETest {
    private fun fx(n: String) = (javaClass.classLoader!!.getResourceAsStream("v146f/$n") ?: File("src/test/resources/v146f/$n").inputStream()).readBytes()
    private val v2words by lazy { V146FEdit.wordsOf(String(fx("face_words.json"))) }
    private val faceN = NBox(0.42f, 0.37f, 0.74f, 0.66f)          // his head in raw30.jpg
    private val face = V146AE.box(faceN)

    private fun edl0(cards: Boolean = true): ProEdl {
        val ws = v2words.map { Word(it.w, (it.s * 1000).toLong(), (it.e * 1000).toLong()) }
        val speech = ArrayList<Span>()
        for (w in ws) { val l = speech.lastOrNull(); if (l != null && w.s - l.e < 300) speech[speech.size - 1] = Span(l.s, w.e) else speech.add(Span(w.s, w.e)) }
        val total = ws.last().e + 1200
        val aiCards = if (cards) listOf(AiCard(ws[ws.size / 3].s, "CODING", "seekho"), AiCard(ws[ws.size * 2 / 3].s, "PRACTICE", "roz")) else emptyList()
        val plan = ProPlan(AiPlan(words = ws), cards = aiCards)
        return ProBuilder.build(speech, total, plan, faceN, ProOptions(broll = false))
    }

    @Test fun a_autoEditExportsAre1080x1920ByDefault() {
        for (native in listOf(480, 540, 720, 1080)) {
            val l = V146AE.ladder(ExportStage.nativeSide(native, native * 16 / 9))
            assertEquals(1080, l.first().width); assertEquals(1920, l.first().height)
            assertTrue("never below 720: ${l.map { it.describe() }}", l.all { it.width >= 720 })
        }
        assertEquals(1080, V146AE.ladder(540, 1080).first().width)
        assertEquals(720, V146AE.ladder(1080, 720).first().width)                // his own Studio choice stays
        // the old ladder (other screens) is untouched
        assertEquals(720, ExportStage.ladder(720).first().width)
    }

    @Test fun b_fallbackLadderKeepsOverlays() {
        val l = V146AE.ladder(1080)
        val firstReduced = l.indexOfFirst { it.overlay != OverlayLevel.FULL }
        val full = l.subList(0, firstReduced)
        assertTrue("a 720 FULL stage with zoom exists before any reduced stage", full.any { it.width == 720 && it.zoom })
        assertTrue("1080 FULL first", full.take(2).all { it.width == 1080 && it.zoom && it.overlay == OverlayLevel.FULL })
        assertTrue("graphics stage keeps zoom", l.first { it.overlay == OverlayLevel.LIGHT }.zoom)
        val log = ExportLog("M06", 36, "test")
        log.add("S1-pro1080", "probe", false, 10, "MediaCodec encoder 0x80001001 config failed")
        log.add("S5-nozoom720", "probe", false, 10, "IllegalStateException codec")
        assertTrue("non-overlay failure: captions-only is skipped", V146AE.skip(l.first { it.overlay == OverlayLevel.CAPTIONS }, log))
        assertTrue(V146AE.skip(l.first { it.overlay == OverlayLevel.LIGHT }, log))
        assertFalse(V146AE.skip(l.first(), log))
        assertFalse("cut-only last resort never skipped", V146AE.skip(l.last(), log))
        log.add("S5-nozoom720", "full", false, 10, "VideoFrameProcessingException: OverlayEffect bitmap OutOfMemoryError")
        assertFalse("overlay failure: lighter graphics may run", V146AE.skip(l.first { it.overlay == OverlayLevel.LIGHT }, log))
        val e = V146AE.upgrade(edl0())
        val line = V146AE.resultLine(l.first(), e)
        assertTrue(line, line.startsWith("1080p, overlays: ") && !line.contains("overlays: 0,") && !line.contains("zooms: 0"))
    }

    @Test fun c_noWhiteCardsInTheEdl() {
        val e0 = edl0()
        assertTrue("fixture really has white keyword cards before the fix", e0.cards.any(V146AE::isWhite))
        val e = V146AE.upgrade(e0)
        assertTrue(e.cards.none(V146AE::isWhite))
        for (c in e0.cards.filter(V146AE::isWhite)) assertTrue("card at ${c.t} became a punch-in", e.punches.any { kotlin.math.abs(it - c.t) < 900 })
        for (t in 0 until e.mainMs.toInt() step 40) assertTrue(e.cardAt(t.toLong())?.let { !V146AE.isWhite(it) } ?: true)
    }

    @Test fun d_v2EventsReachTheRenderersEventList() {
        val e0 = V146AE.noWhiteCards(edl0())
        val e = V146AE.applyV2(e0)
        assertTrue(V146AE.lastNote, V146AE.lastNote.startsWith("v2:"))
        val newSt = e.stickers - e0.stickers.toSet(); val newLay = e.layers.filter { it.id >= V146AE.LAYER_ID0 }
        assertTrue("v2 stickers ${V146AE.lastNote}", newSt.size >= 2)
        assertTrue("v2 code card / CTA ${V146AE.lastNote}", newLay.isNotEmpty())
        assertTrue("v2 zooms", e.punches.size > e0.punches.size)
        assertTrue("v2 sfx", e.sfx.size > e0.sfx.size)
        val painter = ProPainter(e, fonts(), null, null) { _, _ -> null }
        for (s in newSt) assertEquals("painter animates the v2 sticker", "a${s.t + 100}", painter.key(s.t + 100))
        for (l in newLay) assertEquals("painter animates the v2 card", "a${l.t + 100}", painter.key(l.t + 100))
        // the old path still works when v2 has nothing to read
        val bare = e0.copy(pages = emptyList())
        assertEquals(bare, V146AE.upgrade(bare))
    }

    @Test fun e_nothingOnHisFaceNothingAtTheTop() {
        val e = V146AE.upgrade(edl0())
        for (s in e.stickers) { val b = V146AE.stickerBox(s); assertFalse("sticker $s on face", b.hits(face)); assertTrue("sticker $s top", b.t >= V146AE.TOP_MIN) }
        for (l in e.layers) { val b = V146AE.layerBox(l); assertFalse("layer ${l.text} on face", b.hits(face)); assertTrue("layer ${l.text} top", b.t >= V146AE.TOP_MIN) }
        assertTrue("captions below the face: ${e.layout.capY}", e.layout.capY - ProLayout.CAP_H / 2 >= face.b - 0.005f)
        assertTrue("hook below the face: hookY ${e.layout.hookY} capY ${e.layout.capY} face ${face.b}", e.layout.hookY - ProLayout.HOOK_H / 2 >= face.b - 0.005f && e.layout.hookY >= 0.6f)
        // the v2 plan itself (checks screen / box proof)
        val tl = V146FEdit.plan(v2words, face)
        for (ev in tl.events) ev.box?.let { assertTrue("${ev.type} ${ev.text} top ${it.t}", it.t >= V146FEdit.TOP_MIN); assertFalse("${ev.type} on face", it.hits(face)) }
        val hook = tl.events.first { it.type == "hook" }
        val hb = V146FEditPaint.hookBox(1080, 1920, hook.text)
        assertTrue("hook in the caption band ($hb)", hb.t >= 0.6f && hb.t >= V146FEdit.TOP_MIN); assertFalse("hook on face $hb", hb.hits(face))
    }

    @Test fun f_realFramesThroughThePhonesPainter() {
        val e = V146AE.upgrade(edl0())
        val src = BitmapFactory.decodeByteArray(fx("raw30.jpg"), 0, fx("raw30.jpg").size)
        val out = File("/tmp/v146/ae/screens").takeIf { it.parentFile?.exists() == true } ?: File("build/screens146ae"); out.mkdirs()
        val painter = ProPainter(e, fonts(), null, null) { _, _ -> null }
        val newSt = e.stickers.filter { it.icon.isNotBlank() }; val lay = e.layers.filter { it.id >= V146AE.LAYER_ID0 }
        val hookT = (e.hook?.e ?: 1200L) / 2
        val capT = e.pages.firstOrNull { it.s > (e.hook?.e ?: 0) && e.stickers.none { s -> it.s + 700 in s.t until s.t + s.dur } && e.layers.none { l -> it.s + 700 in l.t until l.t + l.dur } }?.let { it.s + 700 } ?: 4000L
        val picks = listOf(hookT to "hook", (newSt.first().t + 400) to "sticker", (lay.first().t + 400) to "card", capT to "caption")
        val tiles = ArrayList<Bitmap>()
        for ((t, name) in picks) {
            val f = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888); val c = Canvas(f)
            c.drawBitmap(src, null, RectF(0f, 0f, ProPainter.W.toFloat(), ProPainter.H.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            val ov = Bitmap.createBitmap(ProPainter.W, ProPainter.H, Bitmap.Config.ARGB_8888); painter.draw(Canvas(ov), t); c.drawBitmap(ov, 0f, 0f, null)
            assertEquals(1080, f.width); assertEquals(1920, f.height)
            // nothing drawn in the top 15 % (rows above 0.15 H identical to the raw frame)
            val raw = Bitmap.createScaledBitmap(src, 1080, 1920, true)
            var diff = 0; for (y in 0 until (1920 * 0.15f).toInt() step 8) for (x in 0 until 1080 step 8) { val px = ov.getPixel(x, y); if (px ushr 24 > 40 && maxOf(Color.red(px), Color.green(px), Color.blue(px)) > 60) diff++ }   // the cine vignette (dark) is not an overlay
            FileOutputStream(File(out, "ae_$name.png")).use { f.compress(Bitmap.CompressFormat.PNG, 90, it) }
            assertEquals("$name: overlay pixels in the top 15 %", 0, diff)
            tiles.add(Bitmap.createScaledBitmap(f, 360, 640, true)); raw.recycle()
        }
        val sheet = Bitmap.createBitmap(360 * 4 + 50, 640 + 80, Bitmap.Config.ARGB_8888); val c = Canvas(sheet); c.drawColor(Color.rgb(20, 20, 24))
        tiles.forEachIndexed { i, b -> c.drawBitmap(b, 10f + i * 370f, 60f, null) }
        c.drawText("v1.46 auto edit through the phone's ProPainter, 1080x1920 (hook in caption band · v2 sticker · v2 code card · caption)  ${V146AE.lastNote}", 12f, 38f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 20f })
        FileOutputStream(File(out, "ae_sheet.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
        assertTrue(File(out, "ae_sheet.png").length() > 10_000)
    }

    private fun fonts(): ProFonts {
        val a = File("src/main/assets/fonts")
        fun tf(n: String) = Typeface.createFromFile(File(a, n))
        return ProFonts(tf("Anton-Regular.ttf"), tf("Poppins-Black.ttf"), tf("Bangers-Regular.ttf"), tf("Poppins-SemiBoldItalic.ttf"), tf("MontserratAlternates-ExtraBold.ttf"))
    }
}
