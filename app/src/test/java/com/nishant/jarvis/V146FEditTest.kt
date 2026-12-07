package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONObject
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

/** FRIDAY Auto Edit v2, steps 2–5 on a real transcript: the words of Nishant's Oct 31 face reel (source timings rebuilt from Tab's own tl.json)
 *  plus a filler, a false start and a stutter added; then the overlay layer painted over a real frame of his raw video → /tmp/v146/f/screens/autoedit_v2_*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V146FEditTest {
    private fun fx(n: String) = (javaClass.classLoader!!.getResourceAsStream("v146f/$n") ?: File("src/test/resources/v146f/$n").inputStream()).readBytes()
    private val words by lazy { V146FEdit.wordsOf(String(fx("face_words.json"))) }
    private val face = V146FEdit.Box(0.42f, 0.37f, 0.74f, 0.66f)     // his head in raw30.jpg (ML Kit gives this per video on the phone)

    @Test fun step2CleanDropsFillersRestartsAndSilences() {
        val drop = V146FEdit.drops(words)
        val dropped = drop.map { words[it].w }
        assertTrue(dropped.toString(), "umm" in dropped)
        assertEquals("false start (first 'lekin aapse sabhi') dropped", 3, drop.count { words[it].s in 12.3..13.3 })
        assertFalse(drop.any { words[it].s > 13.7 && words[it].s < 14.5 })                // the real take stays
        assertTrue(0 in V146FEdit.drops(listOf(V146FEdit.W("main", 0.0, 0.2), V146FEdit.W("main", 0.3, 0.5), V146FEdit.W("bolunga", 0.55, 0.9))))
        val segs = V146FEdit.clean(words)
        assertTrue(segs.size >= 6)
        for (s in segs) { val ws = (s.wa..s.wb).map { words[it] }; assertTrue("no silence > 0.35 s inside ${s.n}", ws.zipWithNext().all { it.second.s - it.first.e <= 0.35 + 1e-6 }) }
        assertTrue(segs.zipWithNext().all { it.first.b <= it.second.a + 1e-9 })
        val kept = segs.sumOf { it.len }; val raw = words.last().e - words.first().s
        assertTrue("cut ${"%.1f".format(kept)} of ${"%.1f".format(raw)} s", kept < raw * 0.95)
    }

    @Test fun step3HookFirstThenOrder() {
        val segs = V146FEdit.story(words, V146FEdit.clean(words))
        assertEquals("hook", segs[0].n)
        assertEquals(0.0, segs[0].ts, 1e-9)
        val hookText = (segs[0].wa..segs[0].wb).joinToString(" ") { words[it].w }
        assertTrue(hookText, hookText.startsWith("2027 mein coding"))
        assertTrue(segs[0].len <= 3.7)
        assertTrue("rest in source order", segs.drop(1).zipWithNext().all { it.first.a < it.second.a })
        assertTrue("contiguous output", segs.zipWithNext().all { kotlin.math.abs(it.first.ts + it.first.len - it.second.ts) < 1e-6 })
        assertTrue(V146FEdit.hookScore(listOf(V146FEdit.W("kya", 0.0, 0.3), V146FEdit.W("aap", 0.3, 0.5), V146FEdit.W("jaante", 0.5, 0.9), V146FEdit.W("ho", 0.9, 1.4)), 0.5) >
            V146FEdit.hookScore(listOf(V146FEdit.W("to", 0.0, 0.3), V146FEdit.W("main", 0.3, 0.5), V146FEdit.W("bolunga", 0.5, 0.9), V146FEdit.W("ki", 0.9, 1.4)), 0.5))
    }

    @Test fun step4And5TimelineLikeTabs() {
        val tl = V146FEdit.plan(words, face)
        val j = tl.json()
        for (k in listOf("SEGS", "words", "events", "SPEECH_END", "END", "TOTAL")) assertTrue(k, j.has(k))
        assertEquals("hook", j.getJSONArray("SEGS").getJSONObject(0).getString("n"))
        assertEquals(30, j.getJSONArray("SEGS").getJSONObject(0).getInt("fade_ms"))
        assertEquals(tl.end + 0.5, tl.total, 1e-9)                                            // thumbnail frame = last 0.5 s
        val types = tl.events.groupingBy { it.type }.eachCount()
        assertEquals(1, types["hook"]); assertEquals(1, types["cta"]); assertEquals(1, types["thumb"])
        assertTrue(types.toString(), (types["logo"] ?: 0) >= 2)                                   // Python / Java / Kotlin pops
        assertTrue(types.toString(), (types["code"] ?: 0) >= 1)
        assertTrue(types.toString(), (types["sticker"] ?: 0) >= 2)
        assertTrue(types.toString(), (types["zoom"] ?: 0) >= 3)
        assertTrue(V146FEdit.captionsOk(tl))
        assertFalse("never a lone dash or filler", tl.events.filter { it.type == "caption" }.any { it.text.trim() == "-" || it.text.lowercase().split(' ').any { w -> w in V146FEdit.FILLERS } })
        assertFalse("face box stays clear", V146FEdit.faceCovered(tl, face))
        for (e in tl.events) e.box?.let { assertTrue("above captions ${e.text}", it.b <= V146FEdit.CAP_Y - 0.03f); assertTrue(it.l >= 0f && it.r <= 1f) }
        assertTrue("beat every ≤ 4 s (got ${tl.let { V146FEdit.maxBeatGap(it) }})", V146FEdit.maxBeatGap(tl) <= 4.0)
        assertTrue(tl.events.filter { it.type == "sfx" }.all { it.sfx == "whoosh1" }); assertTrue(tl.events.count { it.type == "sfx" } == tl.segs.size - 1)
        assertTrue(tl.events.filter { it.type in setOf("sticker", "logo") }.all { it.sfx == "pop" })
        assertEquals("ding", tl.events.first { it.type == "cta" }.sfx)
        assertTrue(tl.events.filter { it.type == "zoom" }.all { it.scale == 1.15f })
        val kc = tl.events.filter { it.type == "caption" && it.key.isNotBlank() }; assertTrue(kc.size * 2 > tl.events.count { it.type == "caption" })
        assertTrue(kc.all { it.color in V146FEdit.PALETTE })
        val out = File("/tmp/v146/f/screens").takeIf { it.parentFile?.exists() == true } ?: File("build/screens146f"); out.mkdirs()
        File(out, "autoedit_v2_timeline.json").writeText(j.toString(1)); File(out, "autoedit_v2_checks.txt").writeText(V146FEdit.checks(tl, face))
        assertTrue(V146FEdit.checks(tl, face).contains("Face covered? nahi"))
        for (f2 in listOf(V146FEdit.Box(0.28f, 0.16f, 0.72f, 0.50f), V146FEdit.Box(0.20f, 0.30f, 0.80f, 0.68f), V146FEdit.Box(0.05f, 0.25f, 0.55f, 0.60f)))
            assertFalse("face $f2 stays clear", V146FEdit.faceCovered(V146FEdit.plan(words, f2), f2))
    }

    @Test fun overlayLayerOnHisFrame() {
        val tl = V146FEdit.plan(words, face)
        val src = BitmapFactory.decodeByteArray(fx("raw30.jpg").let { it }, 0, fx("raw30.jpg").size)
        val out = File("/tmp/v146/f/screens").takeIf { it.parentFile?.exists() == true } ?: File("build/screens146f"); out.mkdirs()
        val picks = listOf(1.0 to "hook", (tl.events.first { it.type == "logo" }.t + 0.5) to "logo", (tl.events.first { it.type == "code" }.t + 0.5) to "code",
            (tl.events.first { it.type == "sticker" }.t + 0.5) to "sticker", (tl.events.first { it.type == "zoom" }.t + 0.4) to "zoom", (tl.end - 1.0) to "cta")
        val tiles = ArrayList<Bitmap>()
        for ((t, name) in picks) {
            val f = V146FEditPaint.frame(src, 1080, 1920, tl, t, face, showFace = name == "zoom")
            FileOutputStream(File(out, "autoedit_v2_$name.png")).use { f.compress(Bitmap.CompressFormat.PNG, 90, it) }
            tiles.add(Bitmap.createScaledBitmap(f, 360, 640, true))
            assertTrue(name, tl.at(t).isNotEmpty())
        }
        val sheet = Bitmap.createBitmap(360 * 3 + 40, 640 * 2 + 30 + 60, Bitmap.Config.ARGB_8888); val c = Canvas(sheet); c.drawColor(Color.rgb(20, 20, 24))
        tiles.forEachIndexed { i, b -> c.drawBitmap(b, 10f + (i % 3) * 370f, 60f + (i / 3) * 650f, null) }
        c.drawText("FRIDAY Auto Edit v2 — overlay layer on his raw frame (hook · logo · code · sticker · zoom+face box · CTA)", 12f, 38f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 22f })
        FileOutputStream(File(out, "autoedit_v2_sheet.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
        assertTrue(File(out, "autoedit_v2_sheet.png").length() > 10_000)
    }
}
