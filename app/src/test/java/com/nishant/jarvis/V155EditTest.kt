package com.nishant.jarvis

import android.net.Uri
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.55 editor bug (his Nov 1 1:58 PM): "pehli baar upload karke app band karo to edit nahi hoti; roko karke dobara karo to ho jaati hai".
 * Cause: the step-3 preview plan (no foreground service, looked like the export, blocked "Video banao" as busy, ignored Roko) vs the real
 * export. Now ONE job: the preview is upgraded to the export under the foreground service; stale work can never touch the live job.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V155EditTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() = Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun fakeVideo(name: String = "raw.mp4"): File = File(app.cacheDir, name).apply { writeBytes(ByteArray(4096) { (it % 251).toByte() }) }

    @Before fun clean() { Prefs.init(app); EditRunner.cancel(app); idle(); EditRunner.clearPending(app); Shadows.shadowOf(app).clearStartedServices() }

    // ---------------------------------------------------------------- the pure gate
    @Test fun a_firstUpload_and_reEdit_areTheSameOneJob() {
        val first = EditJobGate()
        val pv = first.preview("/a/source.mp4")!!
        val (k1, t1) = first.export("/a/source.mp4")               // he taps "Video banao" while the cuts are still being found
        assertEquals(EditJobGate.Start.UPGRADED, k1); assertEquals(pv.gen, t1!!.gen)   // same job, not a second one
        assertEquals(EditJobGate.After.CONTINUE_EXPORT, first.previewDone(pv))        // plan ready → goes straight on to the export
        assertTrue(first.exporting)
        val redo = EditJobGate()
        val (k2, t2) = redo.export("/a/source.mp4")                // Roko → "Video banao" again (the path that used to work)
        assertEquals(EditJobGate.Start.NEW, k2); assertTrue(redo.exporting)
        assertEquals(first.mode, redo.mode); assertEquals(t1.source, t2!!.source)
        // and the export spec is identical for both paths
        val j1 = AutoEditJob("/data/files/autoedit/source.mp4"); val j2 = AutoEditJob("/data/files/autoedit/source.mp4")
        assertEquals(EditSpec.of("/data/files", j1, analyze = false), EditSpec.of("/data/files", j2, analyze = true))
    }

    @Test fun b_roko_reallyCancels_andStaleWorkIsIgnored() {
        val g = EditJobGate()
        val pv = g.preview("/s.mp4")!!
        g.cancel()                                                   // Roko
        assertFalse(g.live(pv)); assertEquals(EditJobGate.After.STALE, g.previewDone(pv))
        val (k, t) = g.export("/s.mp4"); assertEquals(EditJobGate.Start.NEW, k)
        assertEquals("the old preview can't end the new export", EditJobGate.After.STALE, g.previewDone(pv))
        assertFalse(g.finish(pv)); assertTrue(g.exporting)
        assertTrue(g.finish(t!!)); assertEquals(EditJobGate.Mode.IDLE, g.mode)
        // a preview not upgraded just ends
        val p2 = g.preview("/s.mp4")!!; assertEquals(EditJobGate.After.DONE, g.previewDone(p2)); assertEquals(EditJobGate.Mode.IDLE, g.mode)
        // a different video while one runs: busy (never two editors at once)
        g.preview("/x.mp4"); assertEquals(EditJobGate.Start.BUSY, g.export("/y.mp4").first)
        g.cancel(); g.export("/x.mp4"); assertNull(g.preview("/x.mp4")); assertEquals(EditJobGate.Start.BUSY, g.export("/x.mp4").first)
    }

    // ---------------------------------------------------------------- the runner on a (Robolectric) phone
    @Test fun c_export_runsInForegroundService_andSurvivesTheScreen() {
        val src = EditImport.copyIn(app, Uri.fromFile(fakeVideo()), "source.mp4")!!
        val j = AutoEditJob(src.absolutePath)
        val act = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        assertTrue(EditRunner.start(act.get(), j, analyze = true))
        val svc = Shadows.shadowOf(app).nextStartedService
        assertEquals(EditExportService::class.java.name, svc.component!!.className)   // foreground service + notification
        assertTrue(EditRunner.exporting)
        act.pause().stop().destroy()                                                    // app closed / screen gone
        assertTrue("edit not owned by the screen", EditRunner.busy || EditRunner.interrupted(app) == null)
        assertEquals(src.absolutePath, app.getSharedPreferences("friday_export", 0).getString("pending_src", null))
        EditRunner.cancel(app); idle()
        assertFalse(EditRunner.busy); assertNull(app.getSharedPreferences("friday_export", 0).getString("pending_src", null))
    }

    @Test fun d_firstUpload_tapDuringPreview_upgradesInsteadOfFailing() {
        val src = EditImport.copyIn(app, Uri.fromFile(fakeVideo("first.mp4")), "source.mp4")!!
        val j = AutoEditJob(src.absolutePath)
        assertTrue(EditRunner.planOnly(app, j) { _, _ -> })
        assertFalse("the preview is not the export (no export screen)", EditRunner.exporting)
        assertTrue("\"Video banao\" during the preview used to fail as busy", EditRunner.start(app, j, analyze = false))
        assertTrue(EditRunner.exporting)
        assertEquals(EditExportService::class.java.name, Shadows.shadowOf(app).nextStartedService.component!!.className)
        assertFalse("never two jobs", EditRunner.start(app, AutoEditJob(File(app.filesDir, "other.mp4").absolutePath), analyze = false))
        EditRunner.cancel(app); idle(); assertFalse(EditRunner.busy)
    }

    @Test fun e_uriCopiedIntoAppStorage_beforeWorkStarts() {
        val raw = fakeVideo("picked.mp4")
        val f = EditImport.copyIn(app, Uri.fromFile(raw), "source.mp4")!!
        assertTrue(f.absolutePath.startsWith(app.filesDir.absolutePath)); assertArrayEquals(raw.readBytes(), f.readBytes())
        assertTrue(EditSpec.of(app.filesDir.absolutePath, AutoEditJob(f.absolutePath), false).inAppStorage)
        assertNull(EditImport.copyIn(app, Uri.parse("content://nope/none"), "x.mp4"))
        // the activity's picker goes through the same copy (no content:// handed to background work)
        val a = File("src/main/java/com/nishant/jarvis/AutoEditActivity.kt").readText()
        assertTrue(a.contains("EditImport.copyIn(this, uri, name)"))
    }

    @Test fun f_killedEdit_isNeverSilentlyForgotten() {
        val src = EditImport.copyIn(app, Uri.fromFile(fakeVideo("k.mp4")), "source.mp4")!!
        EditRunner.markPending(app, AutoEditJob(src.absolutePath))
        assertEquals(src.absolutePath, EditRunner.interrupted(app))          // app restarted: "🔁 Fir se shuru karo" card
        assertTrue(EditRunner.interruptedFirstTime(app)); assertFalse(EditRunner.interruptedFirstTime(app))   // one notification, not every start
        EditRunner.clearPending(app); assertNull(EditRunner.interrupted(app))
        val a = File("src/main/java/com/nishant/jarvis/AutoEditActivity.kt").readText()
        assertTrue(a.contains("Fir se shuru karo")); assertTrue(a.contains("if (!EditRunner.exporting) { planLine"))
    }
}
