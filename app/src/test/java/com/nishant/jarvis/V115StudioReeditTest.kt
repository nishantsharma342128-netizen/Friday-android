package com.nishant.jarvis

import android.content.Intent
import org.json.JSONObject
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** v1.15 fix for his 8:20 PM bug: "Studio mein re-edit karo" must open THAT export in FRIDAY Studio (never an empty editor). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V115StudioReeditTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private fun prefs() { Prefs.init(ctx); Prefs.onboarded = true; Prefs.introSeen = true }

    /** What EditRunner.complete leaves behind after an auto edit: source clip, private export, project JSON, last.json. */
    private fun fakeExport(): Pair<File, File> {
        val dir = File(ctx.filesDir, "autoedit").apply { mkdirs() }
        val src = File(dir, "source.mp4").apply { writeBytes(ByteArray(4096) { 7 }) }
        val j = AutoEditJob(src.absolutePath, durationMs = 64_500L)
        j.planRaw = """{"title":"Phone se app"}"""
        val keep = File(VideoProjects.dir(ctx), "FRIDAY_20261026_201500.mp4").apply { writeBytes(ByteArray(8192) { 3 }) }
        j.outputFile = keep.absolutePath; j.save(ctx)
        val proj = VideoProjects.record(ctx, j, "FRIDAY_20261026_201500", keep, VideoSave.Result(null, null, "test"))!!
        return proj to keep
    }

    @Test fun resolverOrderAndFallbacks() {
        val tmp = File(ctx.cacheDir, "rs").apply { mkdirs() }
        val clip = File(tmp, "clip.mp4").apply { writeBytes(ByteArray(10) { 1 }) }
        val job = AutoEditJob(clip.absolutePath, durationMs = 0)
        val proj = File(tmp, "p.json").apply { writeText(JSONObject().put("job", job.toJson()).toString()) }
        val out = File(tmp, "out.mp4").apply { writeBytes(ByteArray(10) { 2 }) }
        // project with its clip: used, duration probed when 0
        var r = StudioLoad.resolve(proj, null, out, null) { 47_000L }
        assertEquals("project", r.route); assertEquals(47_000L, r.job!!.durationMs); assertTrue(r.line().isBlank())
        // project whose clip is gone + corrupt last job -> the exported mp4 opens as one clip, and the reasons are kept
        clip.delete()
        val bad = File(tmp, "last.json").apply { writeText("{not json") }
        r = StudioLoad.resolve(proj, bad, out, null) { 30_000L }
        assertEquals("video", r.route); assertEquals(out.absolutePath, r.job!!.source); assertEquals(30_000L, r.job!!.durationMs)
        assertTrue(r.problems.any { it.contains("project") }); assertTrue(r.problems.any { it.contains("pichla job") })
        assertTrue(r.line().contains("ek clip"))
        // nothing usable: a visible reason, not silence
        r = StudioLoad.resolve(File(tmp, "missing.json"), null, null, File(tmp, "nope.mp4")) { 0 }
        assertNull(r.job); assertFalse(r.ok); assertTrue(r.line().startsWith("⚠️")); assertTrue(r.line().contains("Video chuno"))
    }

    @Test fun resultScreenButtonIntentOpensThatProjectInStudio() {
        prefs()
        val (proj, keep) = fakeExport()
        // last.json gets overwritten by something unrelated (e.g. "FRIDAY se dobara edit" of another video whose file is gone)
        AutoEditJob("/sdcard/nowhere.mp4").save(ctx)
        // exactly what AutoEditActivity's "✏️ Studio mein re-edit karo" sends
        val i = StudioLoad.intent(ctx, StudioLoad.latestProject(ctx), keep)
        assertEquals(proj.absolutePath, i.getStringExtra(StudioLoad.EXTRA_PROJECT))
        val a = Robolectric.buildActivity(StudioActivity::class.java, i).setup().get()
        val lr = a.loadResult!!
        assertEquals("project", lr.route)
        assertTrue("source = the export's own kept clip", lr.job!!.source.endsWith("_src.mp4") || lr.job!!.source.endsWith("source.mp4"))
        assertEquals(64_500L, lr.job!!.durationMs)
        assertNotNull(lr.job!!.planRaw)
        // and it became the current job, so later Studio edits / Auto Edit continue on it
        assertEquals(lr.job!!.source, AutoEditJob.last(ctx)!!.source)
    }

    @Test fun noProjectFallsBackToTheMp4AndNoDataShowsAPicker() {
        prefs()
        val (_, keep) = fakeExport()
        VideoProjects.dir(ctx).listFiles()?.filter { it.name.endsWith("_src.mp4") }?.forEach { it.delete() }
        File(ctx.filesDir, "autoedit/source.mp4").delete()
        val a = Robolectric.buildActivity(StudioActivity::class.java, StudioLoad.intent(ctx, StudioLoad.latestProject(ctx), keep)).setup().get()
        assertEquals("video", a.loadResult!!.route); assertEquals(keep.absolutePath, a.loadResult!!.job!!.source)
        // nothing at all → visible reason + "📂 Video chuno" (no dead end)
        File(ctx.filesDir, "autoedit").deleteRecursively()
        val b = Robolectric.buildActivity(StudioActivity::class.java, Intent(ctx, StudioActivity::class.java)).setup().get()
        assertNull(b.loadResult!!.job)
        fun texts(v: android.view.View): List<String> = when (v) { is android.widget.TextView -> listOf(v.text.toString())
            is android.view.ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }; else -> emptyList() }
        val all = texts(b.window.decorView)
        assertTrue(all.any { it.contains("Video chuno") }); assertTrue(all.any { it.startsWith("⚠️") })
    }

    @Test fun doneNotificationAndMeriVideosCarryTheProject() {
        prefs()
        val (proj, keep) = fakeExport()
        val n = EditExportService.doneNotification(ctx, true, "Saved", "content://media/external/video/media/9")
        val act = n.actions.first { it.title.toString().contains("Edit Studio") }
        val sent = shadowOf(act.actionIntent).savedIntent
        assertEquals(proj.absolutePath, sent.getStringExtra(StudioLoad.EXTRA_PROJECT))
        assertTrue(VideoProjects.reedit(ctx, VideoProjects.list(ctx).first(), null))
        val started = shadowOf(ctx).nextStartedActivity
        assertEquals(StudioActivity::class.java.name, started.component!!.className)
        assertEquals(proj.absolutePath, started.getStringExtra(StudioLoad.EXTRA_PROJECT))
        assertEquals(keep.absolutePath, started.getStringExtra(StudioLoad.EXTRA_VIDEO))
    }
}
