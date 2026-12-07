package com.nishant.jarvis

import android.net.Uri
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** v1.14 export fix: verified gallery save with fallbacks, private copy + project kept, auto-edit project → Studio round-trip. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V114VideoTest {
    private val u = Uri.parse("content://media/external/video/media/7")

    @Test fun firstTargetVerified() {
        val r = VideoSave.firstVerified(VideoSave.targets(35), 1000, { t -> if (t == VideoSave.Target.MOVIES) u to 1000L else null })
        assertTrue(r.ok); assertEquals(VideoSave.Target.MOVIES, r.target)
    }
    @Test fun moviesFailsThenDownloads() {
        val tried = ArrayList<VideoSave.Target>()
        val r = VideoSave.firstVerified(VideoSave.targets(35), 1000, { t -> tried.add(t); when (t) {
            VideoSave.Target.MOVIES -> throw SecurityException("no permission")
            VideoSave.Target.DOWNLOADS -> u to 1000L
            else -> null } })
        assertTrue(r.ok); assertEquals(VideoSave.Target.DOWNLOADS, r.target); assertEquals(listOf(VideoSave.Target.MOVIES, VideoSave.Target.DOWNLOADS), tried)
    }
    @Test fun sizeMismatchIsNotSuccess() {
        val r = VideoSave.firstVerified(VideoSave.targets(35), 1000, { t -> when (t) { VideoSave.Target.MOVIES -> u to 0L; VideoSave.Target.DOWNLOADS -> u to 999L; else -> null } })
        assertFalse(r.ok); assertTrue(r.error, r.error.contains("MOVIES") && r.error.contains("DOWNLOADS") && r.error.contains("LEGACY"))
    }
    @Test fun emptyFileNeverVerifies() { assertFalse(VideoSave.verify(0, 0)); assertTrue(VideoSave.verify(5, 5)) }
    @Test fun oldPhonesUseLegacy() { assertEquals(listOf(VideoSave.Target.LEGACY), VideoSave.targets(28)) }

    @Test fun projectRoundTripToStudio() {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx)
        val dir = File(ctx.filesDir, "autoedit").apply { mkdirs() }
        val src = File(dir, "source.mp4").apply { writeBytes(ByteArray(4000) { 1 }) }
        val job = AutoEditJob(src.absolutePath, durationMs = 64_000, speech = listOf(Span(0, 1200), Span(1500, 4000)), aiNote = "x")
        job.options = job.options.copy(hookText = "Phone se APP banao!", musicVolume = 0.2f)
        job.summary = "64s → 43s · 12 pauses"
        val keep = File(VideoProjects.dir(ctx), "FRIDAY_20261026_190000.mp4").apply { writeBytes(ByteArray(2000) { 2 }) }
        val res = VideoSave.Result(u, VideoSave.Target.MOVIES, "")
        assertNotNull(VideoProjects.record(ctx, job, "FRIDAY_20261026_190000", keep, res))
        // a new pick replaces source.mp4 (rename-over) — the project still has ITS source
        val tmp = File(dir, "source.mp4.tmp").apply { writeBytes(ByteArray(10) { 9 }) }; tmp.renameTo(src)
        val e = VideoProjects.list(ctx).first()
        assertEquals("FRIDAY_20261026_190000", e.base); assertEquals(u.toString(), e.publicUri); assertEquals(keep, e.privateFile)
        assertTrue(VideoProjects.reedit(ctx, e, null))
        val loaded = AutoEditJob.last(ctx)!!
        assertEquals(64_000L, loaded.durationMs)
        assertEquals(2, loaded.speech.size)
        assertEquals("Phone se APP banao!", loaded.options.hookText)
        assertEquals(0.2f, loaded.options.musicVolume, 0.001f)
        assertEquals("64s → 43s · 12 pauses", loaded.summary)
        assertEquals(4000L, File(loaded.source).length())          // the original clip, not the newer 10-byte pick
        assertEquals(keep.absolutePath, loaded.outputFile)
    }

    @Test fun reeditWithoutProjectOpensMp4AsOneClip() {
        val ctx = RuntimeEnvironment.getApplication()
        val f = File(ctx.filesDir, "autoedit/old.mp4").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(100)) }
        assertTrue(VideoProjects.reedit(ctx, null, f))
        val j = AutoEditJob.last(ctx)!!
        assertEquals(f.absolutePath, j.source); assertNull(j.plan)
    }

    @Test fun libraryRecoversOldPrivateExports() {
        val ctx = RuntimeEnvironment.getApplication()
        File(ctx.filesDir, "autoedit").mkdirs()
        File(ctx.filesDir, "autoedit/last_edit.mp4").writeBytes(ByteArray(500) { 3 })
        val items = VideoLibrary.all(ctx)
        assertTrue(items.toString(), items.any { it.file?.name == "last_edit.mp4" && !it.inGallery })
    }

    @Test fun pruneKeepsUnsavedPrivateCopies() {
        val ctx = RuntimeEnvironment.getApplication()
        val d = VideoProjects.dir(ctx)
        for (i in 0 until VideoProjects.KEEP + 3) {
            val base = "FRIDAY_2026102${i.toString().padStart(2, '0')}"
            File(d, "$base.mp4").writeBytes(ByteArray(10))
            File(d, "$base.json").writeText(JSONObject().put("base", base).put("time", 1000L + i).put("job", JSONObject().put("output", if (i == 0) JSONObject.NULL else "content://x/$i")).toString())
        }
        VideoProjects.prune(ctx)
        assertTrue("unsaved oldest must survive", File(d, "FRIDAY_202610200.mp4").exists() || File(d, "FRIDAY_2026102" + "00" + ".mp4").exists())
        assertFalse(File(d, "FRIDAY_202610201.mp4").exists())
    }
}
