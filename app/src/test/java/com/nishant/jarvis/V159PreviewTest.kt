package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * v1.59 previews (real renders): the carousel contact sheet from CarouselRender, and the EDITH sample site — the real EDITH prompts
 * are dumped to /tmp/v159 (an AI on the box answers them), and the recorded answers run through the real EdithPipeline + guard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V159PreviewTest {
    private val out = File("/tmp/v159").apply { mkdirs() }

    @Test fun carouselContactSheet() {
        val ig = StudioChannels.byId(StudioChannels.DEFAULTS, StudioChannels.INSTA)
        val p = StudioPacks.instaPack("Python list comprehension", ig)
        val cols = 4; val w = 360; val h = 450; val gap = 24
        val rows = (p.slides.size + cols - 1) / cols
        val sheet = Bitmap.createBitmap(cols * w + (cols + 1) * gap, rows * h + (rows + 1) * gap + 70, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet); c.drawColor(Color.rgb(0x0E, 0x12, 0x14))
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 30f; typeface = Typeface.DEFAULT_BOLD }
        c.drawText("FRIDAY carousel · \"Python list comprehension\" · ${p.slides.size} slides · 1080×1350", gap.toFloat(), 46f, label)
        p.slides.forEachIndexed { i, s ->
            val b = CarouselRender.render(s, p.slides.size, ig.handle)
            val x = gap + (i % cols) * (w + gap); val y = 70 + gap + (i / cols) * (h + gap)
            c.drawBitmap(b, null, Rect(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
            if (i == 0) File(out, "slide1.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (i == 2) File(out, "slide3.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        File(out, "carousel_sheet.jpg").outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        assertTrue(File(out, "carousel_sheet.jpg").length() > 50_000)
    }

    @Test fun edithSampleSite() {
        val request = "Landing page for my coding course 'Phone to Code Bootcamp' — learn Python and web development using only an Android phone, in Hinglish. Free first week, then Rs 499. Sign-up form (name, email). Instagram @phone2codee, YouTube @phonetocode."
        val dir = DesignDeal.ALL.first { it.id == "editorial" }
        File(out, "edith_system.txt").writeText(Edith.SYSTEM)
        File(out, "edith_build_prompt.txt").writeText(Edith.buildPrompt(request, "Phone to Code Bootcamp", false, dir))
        val reply = File(out, "edith_reply.txt").takeIf { it.isFile }?.readText() ?: return
        val guardPromptFile = File(out, "edith_guard_prompt.txt"); val guardReply = File(out, "edith_guard_reply.txt")
        val r = EdithPipeline.run(Edith.Project("bootcamp", "Phone to Code Bootcamp"), request, EdithPipeline.Mode.BUILD, now = 1L, direction = dir) { prompt, stage ->
            if (stage == "guard") { guardPromptFile.writeText(prompt); if (guardReply.isFile) guardReply.readText() to "recorded" else throw IllegalStateException("no guard reply yet") }
            else reply to "recorded"
        }
        val site = File(out, "site").apply { deleteRecursively(); mkdirs() }
        for ((k, v) in Edith.injectPwa(r.project)) File(site, k).apply { parentFile?.mkdirs(); writeText(v) }
        val c = r.check!!
        File(out, "edith_check.txt").writeText(c.line() + "\nrepaired=" + c.repaired + "\nfixed=" + c.fixed + "\ndesign=" + c.design + "\nsecurity=" + c.security + "\nnotes=" + r.notes + "\nsay=" + r.say + "\n")
    }
}
