package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.abs

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.Config(sdk = [35])
/** v1.47 Thumbnail Studio Pro — the pure parts (Robolectric only to decode the JPEG fixtures): frame scoring on his real frames, eyes, sharpness, hook words, text fit, face-safe layout, checklist, cutout. */
class ThumbCoreTest {
    private fun res(n: String): File = File(javaClass.classLoader!!.getResource("thumb/$n")?.file ?: "src/test/resources/thumb/$n")
    private fun report(name: String, text: String) { try { File("/tmp/thumb/reports").mkdirs(); File("/tmp/thumb/reports/$name").writeText(text) } catch (_: Exception) {} }
    class Img(val w: Int, val h: Int, val px: IntArray)
    private fun load(n: String): Img { val b = android.graphics.BitmapFactory.decodeFile(res(n).path); val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); return Img(b.width, b.height, px) }
    private val faces: JSONObject by lazy { JSONObject(res("faces.json").readText()) }
    /** Face box of a fixture (OpenCV stand-in for android.media.FaceDetector on the box), normalised. */
    private fun face(n: String): TBox? = faces.optJSONObject(n)?.getJSONArray("box")?.let { TBox(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getDouble(3).toFloat()) }

    /** The same measuring the phone does in ThumbStudio.measure, minus FaceDetector (face box from the fixture). */
    private fun stats(n: String, ms: Long): FrameStats {
        val im = load(n); val y = Pix.lumaOf(im.px); val f = face(n)
        val box = f?.scale(im.w.toFloat(), im.h.toFloat())
        val eyes = box?.let { val (mx, my, e) = FaceGeom.eyes(it); EyeCheck.openness(y, im.w, im.h, mx, my, e) } ?: 0.5f
        return FrameStats(ms, f, if (f != null) 0.6f else 0f, Pix.laplacianVar(y, im.w, im.h, box), eyes, Pix.meanStd(y, im.w, im.h, box).first, Pix.meanStd(y, im.w, im.h).second)
    }
    private val FRAMES = listOf("f001.jpg", "f020.jpg", "f022.jpg", "f028.jpg", "f038.jpg", "f063.jpg", "f066.jpg", "f070.jpg", "f075.jpg", "f081.jpg")
    private fun msOf(n: String) = (n.substring(1, 4).toLong() - 1) * 500

    @Test fun pickerChoosesClearOpenEyedFramesFromHisVideo() {
        val st = FRAMES.map { stats(it, msOf(it)) }
        val top = FrameScore.top(st, 3)
        val names = top.map { p -> FRAMES[st.indexOf(p.stats)] }
        val maxSharp = st.maxOf { it.sharp }
        report("frame_scores.txt", FRAMES.zip(st).joinToString("\n") { (n, s) -> "%s face=%s sharp=%.0f eyes=%.2f bright=%.2f score=%.3f".format(n, s.face != null, s.sharp, s.eyes, s.bright, FrameScore.score(s, maxSharp)) } +
            "\nTOP3 " + names + "\n" + top.joinToString("\n") { it.why })
        for (bad in listOf("f022.jpg", "f063.jpg", "f070.jpg")) assertFalse("$bad (no face / eyes shut) in top 3: $names", bad in names)
        assertEquals(3, names.size)
        assertTrue("3 different moments", top.zipWithNext().all { (a, b) -> abs(a.stats.ms - b.stats.ms) >= 1500 })
        // eyes shut / looking down scores below every clear frontal frame
        val e = FRAMES.zip(st).associate { it.first to it.second.eyes }
        for (open in listOf("f028.jpg", "f038.jpg", "f066.jpg", "f081.jpg")) assertTrue("eyes f070=${e["f070.jpg"]} vs $open=${e[open]}", e["f070.jpg"]!! < e[open]!!)
    }

    @Test fun eyeCheckOpenBeatsClosedOnASyntheticFace() {
        fun face(open: Boolean): IntArray { val w = 120; val h = 120; val y = IntArray(w * h) { 175 }
            for (cx in listOf(40, 80)) for (yy in 52..60) for (xx in cx - 9..cx + 9) {
                val d = abs(xx - cx); y[yy * w + xx] = if (!open) (if (yy == 57) 70 else 172) else if (d <= 3) 25 else if (d <= 8) 235 else 175 }
            return y }
        val o = EyeCheck.openness(face(true), 120, 120, 60f, 56f, 40f); val c = EyeCheck.openness(face(false), 120, 120, 60f, 56f, 40f)
        assertTrue("open=$o closed=$c", o > 0.6f && c < 0.35f)
    }

    @Test fun sharpnessDropsWhenBlurred() {
        val im = load("f038.jpg"); val y = Pix.lumaOf(im.px)
        val blurred = ThumbCutout.box(FloatArray(y.size) { y[it].toFloat() }, im.w, im.h, 3).map { it.toInt() }.toIntArray()
        val a = Pix.laplacianVar(y, im.w, im.h); val b = Pix.laplacianVar(blurred, im.w, im.h)
        assertTrue("sharp $a vs blurred $b", b < a * 0.3f)
    }

    @Test fun hookWordsAreShortCapsWithAKeyword() {
        val h = HookWords.pick("2027 me coding start ki soch rahe ho?")
        assertTrue(h.text, h.words.size in 2..4 && h.text == h.text.uppercase()); assertEquals("2027", h.words[h.key])
        assertEquals(listOf("AI", "SE", "PAISA"), HookWords.pick("ai se paisa").words)
        assertEquals("AI", HookWords.pick("ai se paisa").let { it.words[it.key] })
        assertEquals(HookWords.DEFAULT, HookWords.pick("").text)
        assertTrue(HookWords.pick("mere phone se ek poora android app banaya bina laptop ke aur free me").text.length <= 26)
        assertEquals("5 min me app", HookWords.fromCommand("thumbnail me text badal: 5 min me app"))
        assertEquals("AI SE PAISA", HookWords.fromCommand("thumbnail ka text 'AI SE PAISA' kar do"))
        assertEquals("phone se app", HookWords.fromCommand("thumbnail me text badal ke phone se app kar do"))
        assertNull(HookWords.fromCommand("thumbnail me text badal do"))
    }

    private val mono: (String, Float) -> Float = { s, size -> s.length * size * 0.46f + size * 0.14f }   // ~Anton width

    @Test fun textFitIsBigAndBalanced() {
        val f = TextFit.fit(listOf("PHONE", "SE", "APP"), 560f, 600f, 80f, 216f, mono)!!
        assertTrue(f.size >= 150f); assertTrue(f.width <= 560.5f && f.height <= 600.5f)
        assertTrue("2-3 lines for a narrow column", f.lines.size >= 2)
        assertNull(TextFit.fit(listOf("SUPERCALIFRAGILISTIC", "WORDS"), 200f, 100f, 80f, 216f, mono))
        assertEquals(1, TextFit.fit(listOf("WOW"), 900f, 300f, 50f, 216f, mono)!!.lines.size)
        assertEquals(4, TextFit.splits(3, 3).size)   // [3] [1,2] [2,1] [1,1,1]
    }

    @Test fun nothingEverTouchesTheFace() {
        val rnd = Random(47); var plans = 0
        val hooks = listOf("2027 ME CODING?", "PHONE SE APP", "AI SE PAISA KAMAO", "YE DEKHO!", "JARVIS")
        repeat(120) {
            val fw = 0.18f + rnd.nextFloat() * 0.5f; val fh = fw * (0.5f + rnd.nextFloat() * 0.35f)
            val l = rnd.nextFloat() * (1 - fw); val t = rnd.nextFloat() * (0.85f - fh)
            val face = if (rnd.nextInt(10) == 0) null else TBox(l, t, l + fw, t + fh)
            val (srcW, srcH) = if (rnd.nextBoolean()) 1080 to 1920 else 1920 to 1080
            for (size in ThumbSize.values()) for (v in ThumbVariant.values()) {
                val p = ThumbLayout.plan(size, v, srcW, srcH, face, HookWords.pick(hooks[rnd.nextInt(hooks.size)]), mono); plans++
                val canvas = TBox(0f, 0f, size.w.toFloat(), size.h.toFloat())
                assertTrue("text inside canvas $size $v ${p.textBox}", p.textBox.inside(canvas))
                assertTrue("readable text $size $v ${p.fit.size}", p.fit.size >= ThumbLayout.minText(size) * 0.8f - 0.01f)
                assertTrue("2-4 words", p.hook.words.size in 1..4)
                p.faceSafe?.let { fs ->
                    assertFalse("text on face $size $v face=$face text=${p.textBox} safe=$fs", p.textBox.intersects(fs))
                    for (s in p.stickers) assertFalse("${s.kind} on face $size $v", s.box.intersects(fs))
                }
                for (s in p.stickers) assertFalse("${s.kind} on text $size $v", s.box.intersects(p.textBox))
            }
        }
        assertEquals(120 * 9, plans)
    }

    @Test fun layoutLooksLikeAThumbnailForATypicalSelfieFrame() {
        val face = TBox(0.33f, 0.32f, 0.69f, 0.52f)   // his usual framing (f081)
        val a = ThumbLayout.plan(ThumbSize.YOUTUBE, ThumbVariant.A, 480, 854, face, HookWords.pick("2027 me coding start?"), mono)
        assertEquals("right", a.subjectSide); assertEquals("left", a.align)
        assertTrue("face big: ${a.face}", a.face!!.h >= 0.38f * 720)
        assertTrue("text big: ${a.fit.size}", a.fit.size >= 0.16f * 720)
        assertTrue(a.stickers.any { it.kind == "arrow" })
        val b = ThumbLayout.plan(ThumbSize.YOUTUBE, ThumbVariant.B, 480, 854, face, HookWords.pick("phone se app"), mono)
        assertEquals("left", b.subjectSide)
        val c = ThumbLayout.plan(ThumbSize.YOUTUBE, ThumbVariant.C, 480, 854, face, HookWords.pick("phone se app"), mono)
        assertTrue(c.stickers.any { it.kind == "code" })
        val s = ThumbLayout.plan(ThumbSize.SHORT, ThumbVariant.A, 480, 854, face, HookWords.pick("phone se app"), mono)
        assertTrue("shorts text above the face + inside the grid crop", s.textBox.b <= s.faceSafe!!.t && s.textBox.t >= 1920 * 0.14f - 1)
    }

    @Test fun checklistFlagsSmallTextAndLowContrast() {
        val face = TBox(0.33f, 0.32f, 0.69f, 0.52f)
        val p = ThumbLayout.plan(ThumbSize.YOUTUBE, ThumbVariant.A, 480, 854, face, HookWords.pick("phone se app"), mono)
        val good = CtrCheck.check(p, ThumbPalette.TEAL_DARK)
        assertEquals(good.line(), 100, good.score)
        val pale = CtrCheck.check(p, 0xFFF4F0E0.toInt())
        assertFalse(pale.items.first { it.name == "contrast" }.ok); assertTrue(pale.tips().isNotEmpty())
        val tiny = CtrCheck.check(p.copy(fit = p.fit.copy(size = 30f)), ThumbPalette.TEAL_DARK)
        assertFalse(tiny.items.first { it.name == "text" }.ok)
        assertTrue(CtrCheck.contrast(ThumbPalette.WHITE, ThumbPalette.TEAL_DARK) > 10)
        assertEquals(ThumbSize.SHORT, ThumbSize.of("shorts ke liye")); assertEquals(ThumbSize.INSTA, ThumbSize.of("insta post")); assertEquals(ThumbSize.YOUTUBE, ThumbSize.of(null))
    }

    @Test fun cutoutKeepsHimAndDropsTheWall() {
        val out = StringBuilder()
        for (n in listOf("f028.jpg", "f038.jpg", "f066.jpg", "f081.jpg")) {
            val im = load(n); val sw = 200; val sh = im.h * sw / im.w
            val px = IntArray(sw * sh) { i -> val x = (i % sw) * im.w / sw; val y = (i / sw) * im.h / sh; im.px[y * im.w + x] }
            val f = face(n)!!.scale(sw.toFloat(), sh.toFloat())
            val m = ThumbCutout.cut(px, sw, sh, f)
            assertNotNull("$n cutout", m); m!!
            // face centre in, top corners (wall/roof) out, coverage person-sized
            assertTrue(m.at(f.cx.toInt(), f.cy.toInt()) > 200)
            assertTrue("$n top-left", m.at(4, 4) < 30); assertTrue("$n top-right", m.at(sw - 5, 4) < 30)
            assertTrue("$n coverage ${m.coverage}", m.coverage in 0.12f..0.6f)
            out.append("$n coverage=%.2f\n".format(m.coverage))
        }
        report("cutout.txt", out.toString())
        // nonsense input (no person shape) → null, the painter falls back to the photo panel
        assertNull(ThumbCutout.cut(IntArray(200 * 300) { 0xFF808080.toInt() }, 200, 300, TBox(90f, 100f, 96f, 106f)))
    }
}
