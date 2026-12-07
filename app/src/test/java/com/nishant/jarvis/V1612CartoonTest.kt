package com.nishant.jarvis

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.61.2 Edit Studio "🎨 Cartoon mein badlo" (his Nov 2 ask: his JARVIS-edited video → the faceless cartoon style, button at the
 * TOP of the Edit Studio). Same Cartoon Short engine (CartoonShort.options / ProBuilder / CartoonShort.finish), his cuts + captions
 * + voice/music kept, a NEW export (his original video and project untouched). Fixture: his real Oct 30 take plan (v132).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V1612CartoonTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val face = NBox(0.32f, 0.333f, 0.73f, 0.562f)
    private fun plan() = ProAi.parse(javaClass.getResourceAsStream("/v132/nishant_oct30_plan.json")!!.readBytes().toString(Charsets.UTF_8))
    private fun build(o: ProOptions): ProEdl {
        val p = plan()
        val sp = ArrayList<Span>(); for (w in p.base.words) { if (sp.isNotEmpty() && w.s - sp.last().e < 120) sp[sp.size - 1] = Span(sp.last().s, w.e) else sp.add(Span(w.s, w.e)) }
        val db = FloatArray(69_500 / 20) { k -> if (p.base.words.any { w -> k * 20L in w.s..w.e }) -18f - (k % 7) * 3f else -60f }
        return ProBuilder.build(sp, 69_500, p, face, o, db)
    }
    private fun capWords(e: ProEdl) = e.pages.flatMap { pg -> pg.words.map { it.text.lowercase() } }
    private fun src(n: String) = File("src/main/java/com/nishant/jarvis/$n").readText()

    @Test fun a_creatorReelProjectBecomesCartoonWithHisCutsAndCaptions() {
        val fix = mapOf(12_340L to "React")
        val mine = CreatorReel.options().copy(speed = 1.1f, removeRetakes = false, musicLevel = 0.6f, music = "loop_lofi", capFix = fix,
            forceCut = listOf(Span(20_000, 21_000)), studio = StudioEdits(duck = false).encode())
        val orig = build(mine)
        val c = CartoonShort.fromEdit(mine, orig.keep)
        assertTrue("same Cartoon Short engine switch as the Video Editor chip", CartoonShort.isOn(c))
        assertEquals(CartoonShort.NAME, c.styleName)
        // his cuts / captions / audio choices stay
        assertEquals(1.1f, c.speed, 0.001f); assertFalse(c.removeRetakes); assertEquals(mine.forceCut, c.forceCut)
        assertEquals("loop_lofi", c.music); assertEquals(0.6f, c.musicLevel, 0.001f); assertEquals(fix, c.capFix); assertEquals(mine.studio, c.studio)
        val toon = build(c)
        assertEquals("cuts identical", orig.keep, toon.keep)
        assertEquals("captions: the same words", capWords(orig), capWords(toon))
        assertTrue(orig.pages.isNotEmpty())
        // only the picture changed: presenter plan (icon scenes), no face camera, no stickers / cards
        assertNull(toon.face); assertTrue(toon.stickers.isEmpty()); assertTrue(toon.cards.isEmpty())
        assertTrue(toon.broll.all { it.mode == CartoonShort.ICON_MODE || it.mode == CartoonShort.CLIP_MODE })
        assertTrue("cartoon icon scenes present", toon.broll.any { it.mode == CartoonShort.ICON_MODE })
    }

    @Test fun b_classicProjectCutsArePinned() {
        val mine = ProOptions(removeRetakes = true, music = null)
        val orig = build(mine)
        val toon = build(CartoonShort.fromEdit(mine, orig.keep))
        assertEquals("non-reel project: his kept spans pinned, so the reel's extra cuts cannot change them", orig.keep, toon.keep)
        assertNull("no music stays no music (his audio)", CartoonShort.fromEdit(mine, orig.keep).music)
        assertEquals(CartoonShort.mergeSpans(orig.keep), CartoonShort.mergeSpans(CartoonShort.fromEdit(mine, orig.keep).forceKeep))
        // a reel needs no pins (same cut code) — forceKeep stays exactly his
        assertEquals(emptyList<Span>(), CartoonShort.fromEdit(CreatorReel.options(), orig.keep).forceKeep)
        assertEquals(listOf(Span(0, 30), Span(40, 50)), CartoonShort.mergeSpans(listOf(Span(10, 30), Span(0, 20), Span(40, 50), Span(60, 60))))
    }

    @Test fun c_forkIsANewJobAndTheOriginalIsUntouched() {
        val j = AutoEditJob("/x/src.mp4", durationMs = 64_500)
        j.planRaw = """{"title":"t"}"""; j.pro = CreatorReel.options().copy(musicLevel = 0.7f)
        j.output = "content://media/1"; j.outputFile = "/x/FRIDAY_1.mp4"; j.thumbFile = "/x/t.jpg"
        val before = j.toJson().toString()
        val c = CartoonShort.fork(j, listOf(Span(0, 1000)))
        assertEquals("original job untouched", before, j.toJson().toString())
        assertTrue(CartoonShort.isOn(c.pro)); assertFalse(CartoonShort.isOn(j.pro))
        assertEquals(j.source, c.source); assertEquals(j.planRaw, c.planRaw); assertEquals(j.durationMs, c.durationMs)
        assertNull("new export, never the old file", c.outputFile); assertNull(c.output); assertNull(c.thumbFile)
    }

    @Test fun d_buttonSitsAtTheTopOfTheEditStudio() {
        Prefs.init(ctx); Prefs.onboarded = true; Prefs.introSeen = true
        val dir = File(ctx.filesDir, "autoedit").apply { mkdirs() }
        val srcF = File(dir, "source.mp4").apply { writeBytes(ByteArray(4096) { 7 }) }
        val j = AutoEditJob(srcF.absolutePath, durationMs = 64_500L); j.planRaw = """{"title":"Phone se app"}"""
        val keep = File(VideoProjects.dir(ctx), "FRIDAY_20261102_131000.mp4").apply { writeBytes(ByteArray(8192) { 3 }) }
        j.outputFile = keep.absolutePath; j.save(ctx)
        val proj = VideoProjects.record(ctx, j, "FRIDAY_20261102_131000", keep, VideoSave.Result(null, null, "test"))!!
        val projBefore = proj.readText(); val keepBefore = keep.readBytes()
        val a = Robolectric.buildActivity(StudioActivity::class.java, StudioLoad.intent(ctx, proj, keep)).setup().get()
        val btn = a.window.decorView.findViewWithTag<TextView>(CartoonShort.STUDIO_TAG)
        assertNotNull("🎨 button in the Edit Studio", btn)
        assertEquals(CartoonShort.STUDIO_BUTTON, btn.text.toString())
        assertEquals(View.VISIBLE, btn.visibility)
        // directly under the top bar, above the preview — the 2nd row of the screen, full width, not inside a menu / sheet
        val col = btn.parent as LinearLayout
        assertEquals(LinearLayout.VERTICAL, col.orientation)
        assertEquals(1, col.indexOfChild(btn))
        assertTrue("first row is the Edit Studio top bar", texts(col.getChildAt(0)).contains("Edit Studio"))
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, btn.layoutParams.width)
        assertTrue("big", btn.layoutParams.height >= Ui.dp(a, 48))
        // one tap: a COPY of his project goes into the existing FRIDAY export as a Cartoon Short; his project + video stay his
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        btn.performClick()
        if (EditRunner.busy) {
            val running = EditRunner.job!!
            assertTrue("the export runs the Cartoon Short engine", CartoonShort.isOn(running.pro))
            assertEquals("same video his project edits (his cuts are planned from it)", a.loadResult!!.job!!.source, running.source)
            assertNull("a NEW file, never his old export", running.outputFile)
            EditRunner.cancel(ctx)
        }
        Thread.sleep(300)
        val pj = org.json.JSONObject(proj.readText()).getJSONObject("job")
        assertFalse("his own project is not turned into a cartoon", CartoonShort.isOn(AutoEditJob.fromJson(pj).pro))
        assertEquals(keep.absolutePath, pj.optString("outputFile"))
        assertTrue("his exported video untouched", keepBefore.contentEquals(keep.readBytes()))
        assertTrue(projBefore.isNotEmpty())
    }

    @Test fun e_routesIntoTheExistingEngineAndExport() {
        val s = src("StudioActivity.kt")
        val body = s.substringAfter("fun cartoonNow()").substringBefore("private fun adoptCartoon")
        assertTrue("copy through the Cartoon Short engine", body.contains("CartoonShort.fork(j, edl?.keep)"))
        assertTrue("the one FRIDAY export", body.contains("EditRunner.start(this, c, analyze = false)"))
        assertTrue("existing progress panel", body.contains("showProgress()"))
        assertFalse("his original is never exported over / switched to cartoon in place", body.contains("change {") || body.contains("j.pro ="))
        assertTrue("result card (share / InShot / Meri Videos) after the cartoon copy", s.contains("adoptCartoon(job)") && s.contains("showResult(job, if (cartoon)"))
        // exports always land in a NEW file (EditRunner.complete) — the cartoon copy cannot overwrite his video
        assertTrue(src("EditRunner.kt").contains("val keep = File(VideoProjects.dir(app), \"\$base.mp4\")"))
        // no second cartoon engine: the only presenter / scene planner is CartoonShort
        val all = File("src/main/java/com/nishant/jarvis").listFiles()!!.filter { it.name.endsWith(".kt") }
        assertEquals(listOf("CartoonShort.kt"), all.filter { it.readText().contains("fun scenes(pages: List<CapPage>") }.map { it.name })
        // VideoHub chip unchanged (same engine)
        assertTrue(src("VideoHub.kt").contains("putExtra(AutoEditActivity.EXTRA_STYLE, if (cartoon) \"cartoon short\""))
    }

    @Test fun f_versionAndNoNewPermissions() {
        assertTrue(AppVersion.CODE >= 74); assertTrue(AppVersion.NAME >= "1.61")   /* v1.62 moved on */   // v1.61.3 moved on (V1613 pins nothing new; gradle = AppVersion)
        val g = File("build.gradle").readText()
        assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
        val m = File("src/main/AndroidManifest.xml").readText()
        assertEquals("v1.61.1 permission set, unchanged", 42, Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"").findAll(m).map { it.groupValues[1] }.toSet().size)
    }

    private fun texts(v: View): List<String> = when (v) { is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }; else -> emptyList() }
}
