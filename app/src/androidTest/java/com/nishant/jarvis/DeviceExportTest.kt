package com.nishant.jarvis

import android.net.Uri
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * On-device (emulator) proof of the v1.7 export ladder. Args (am instrument -e):
 *   src   = file under /data/local/tmp to edit (copied in through the shell)
 *   plan  = plan JSON under /data/local/tmp (optional; Gemini plan for captions)
 *   mode  = ladder | matrix | legacy | stage:<id>
 * Writes report + output to the app's external files dir (adb pull /sdcard/Android/data/com.nishant.jarvis/files/devtest).
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class DeviceExportTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val args = InstrumentationRegistry.getArguments()
    private val outDir = File(ctx.getExternalFilesDir(null), "devtest").apply { mkdirs() }

    private fun shellCopy(remote: String, dst: File) {
        val pfd = ins.uiAutomation.executeShellCommand("cat $remote")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
    }

    private fun note(s: String) { Log.i("FRIDAYTEST", s); File(outDir, "log.txt").appendText(s + "\n") }

    private fun prepared(): Triple<Uri, ProEngine.Prepared, Int> {
        args.getString("stallScale")?.toFloatOrNull()?.let { ProEngine.stallScale = it }
        StagedExport.keepProbes = args.getString("keepProbe") == "1"
        try { Prefs.init(ctx) } catch (_: Throwable) {}
        val srcName = args.getString("src") ?: "raw.mp4"
        val src = File(ctx.cacheDir, "devtest_src.mp4")
        shellCopy("/data/local/tmp/$srcName", src)
        note("src $srcName ${src.length()} bytes")
        val uri = Uri.fromFile(src)
        val j = AutoEditJob(src.absolutePath)
        j.pro = ProOptions().copy(broll = args.getString("broll") == "1")
        val a = AutoEditEngine.analyze(ctx, uri, EditOptions(minSilenceMs = j.pro.minSilenceMs, padMs = j.pro.padMs)) {}
        j.durationMs = a.durationMs; j.speech = a.speech; j.face = a.face
        args.getString("plan")?.let { pn -> val pf = File(ctx.cacheDir, "plan.json"); shellCopy("/data/local/tmp/$pn", pf); j.planRaw = pf.readText(); j.plan = ProAi.parse(j.planRaw!!).base }
        val t0 = System.currentTimeMillis()
        val prep = ProEngine.withTestCaptions(ProEngine.prepare(ctx, uri, j, a.pcm) { _, _ -> })
        val e = prep.edl
        note("prepare ${System.currentTimeMillis() - t0}ms: out ${e.outMs}ms keep ${e.keep.size} speed ${e.speed} pages ${e.pages.size} hook ${e.hook != null} stickers ${e.stickers.size} cards ${e.cards.size} broll ${e.broll.size} sfx ${e.sfx.size} bed ${prep.bed?.length()} grade ${e.opt.grade} notes ${prep.notes}")
        val r = android.media.MediaMetadataRetriever(); r.setDataSource(ctx, uri)
        val native = ExportStage.nativeSide(r.extractMetadata(18)?.toInt() ?: 0, r.extractMetadata(19)?.toInt() ?: 0); r.release()
        return Triple(uri, prep, native)
    }

    private fun runStaged(stages: List<ExportStage>, probeOnly: Boolean, tag: String) {
        val (uri, prep, native) = prepared()
        val log = ExportLog(android.os.Build.MODEL, android.os.Build.VERSION.SDK_INT, "devtest $tag native $native")
        val latch = CountDownLatch(1)
        val out = File(outDir, "out_$tag.mp4")
        val t0 = System.currentTimeMillis()
        var lastPct = -1
        StagedExport(ctx, uri, prep, null, stages, out, log, object : StagedExport.Listener {
            override fun onStatus(p: Float, msg: String) { val pc = (p * 100).toInt(); if (pc / 5 != lastPct / 5) { lastPct = pc; note("status $pc% $msg") } }
            override fun onFinished(out: File?, stage: ExportStage?, log: ExportLog) {
                log.final = if (probeOnly) "PROBE ONLY (${log.attempts.count { it.kind == "probe" && it.ok }}/${log.attempts.count { it.kind == "probe" }} passed)" else stage?.describe()
                note("FINISHED in ${System.currentTimeMillis() - t0}ms stage=${stage?.id} out=${out?.length()}")
                latch.countDown()
            }
        }, probeOnly = probeOnly).start()
        latch.await(170, TimeUnit.MINUTES)
        File(outDir, "report_$tag.txt").writeText(log.text())
        if (args.getString("keepProbe") == "1") File(ctx.cacheDir, "autoedit/stage").listFiles()?.forEach { f -> if (f.name.endsWith(".mp4")) f.copyTo(File(outDir, f.name), true) }
        note(log.text())
    }

    @Test fun export() {
        when (val mode = args.getString("mode") ?: "ladder") {
            "ladder" -> { val (_, _, n) = Triple(0, 0, 0); runStaged(ExportStage.ladder(args.getString("native")?.toInt() ?: 720), false, "ladder") }
            "matrix" -> runStaged(ExportStage.diagnosticMatrix(args.getString("native")?.toInt() ?: 720), true, "matrix")
            "legacy" -> legacy(args.getString("compatible") == "1")
            else -> if (mode.startsWith("stage:")) {
                val id = mode.removePrefix("stage:")
                val all = ExportStage.ladder(args.getString("native")?.toInt() ?: 720) + ExportStage.diagnosticMatrix(args.getString("native")?.toInt() ?: 720)
                runStaged(listOf(all.first { it.id == id }), args.getString("probe") == "1", "stage_$id")
            }
        }
    }

    private fun legacy(compatible: Boolean) {
        val (uri, prep, _) = prepared()
        val latch = CountDownLatch(1)
        val out = File(outDir, "out_legacy${if (compatible) "_compat" else ""}.mp4")
        val t0 = System.currentTimeMillis()
        ins.runOnMainSync {
            ProEngine.exportLegacy(ctx, uri, prep, null, out, object : AutoEditEngine.Callback {
                var last = -1
                override fun onProgress(p: Float, etaSec: Int) { val pc = (p * 100).toInt(); if (pc / 5 != last / 5) { last = pc; note("legacy $pc%") } }
                override fun onDone(out: File) { note("LEGACY OK ${System.currentTimeMillis() - t0}ms ${out.length()}"); latch.countDown() }
                override fun onError(msg: String) { note("LEGACY FAIL ${System.currentTimeMillis() - t0}ms $msg"); latch.countDown() }
            }, compatible)
        }
        latch.await(170, TimeUnit.MINUTES)
    }
}
