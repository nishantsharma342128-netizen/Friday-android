package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.concurrent.Executors

/**
 * v1.7: walks the [ExportStage] ladder. Probe (~3 s) → full export with the first stage whose probe passed →
 * on failure the next stage. Main-thread driven; audio premix and remux run off the main thread.
 */
@OptIn(markerClass = [UnstableApi::class])
class StagedExport(
    private val app: Context,
    private val src: Uri,
    private val prep: ProEngine.Prepared,
    private val thumb: Bitmap?,
    private val stages: List<ExportStage>,
    private val out: File,
    private val log: ExportLog,
    private val listener: Listener,
    private val probeMs: Long = PROBE_MS,
    private val probeOnly: Boolean = false,
) {
    interface Listener {
        fun onStatus(p: Float, msg: String)
        fun onFinished(out: File?, stage: ExportStage?, log: ExportLog)
    }
    companion object { const val PROBE_MS = 3000L; @Volatile var keepProbes = false }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val work = File(app.cacheDir, "autoedit/stage").apply { mkdirs() }
    private var sourcePcm: SourcePcm? = null
    private var sourcePcmTried = false
    private val wavBySpeed = HashMap<String, File>()
    @Volatile private var cancelled = false
    private var current: Transformer? = null
    private var index = 0
    private var finished = false
    val passed = ArrayList<String>()

    fun start() { main.post { next() } }

    fun cancel() {
        cancelled = true
        main.post { try { current?.cancel() } catch (_: Throwable) {}; current = null; finish(null, null) }
    }

    private fun finish(file: File?, stage: ExportStage?) {
        if (finished) return
        finished = true
        io.shutdown()
        listener.onFinished(file, stage, log)
    }

    private fun next() {
        if (cancelled || finished) return
        if (index >= stages.size) { finish(null, null); return }
        val st = stages[index++]
        if (!probeOnly && V146AE.skip(st, log)) { log.add(st.id, "skip", true, 0, "graphics kept: no earlier failure was an overlay problem"); next(); return }   // v1.46
        val needsAudio = st.audio != AudioRoute.SOURCE
        val lastResort = st.cutOnly && !probeOnly
        status(0.40f, "Video check: ${label(st)}…")
        if (needsAudio) withAudio(st) { wav -> if (lastResort) full(st, wav) else probe(st, wav) }
        else if (lastResort) full(st, null) else probe(st, null)
    }

    private fun label(st: ExportStage) = when (st.overlay) {
        OverlayLevel.FULL -> "pro ${st.width}p"
        OverlayLevel.LIGHT -> "captions + graphics ${st.width}p"
        OverlayLevel.CAPTIONS -> "captions ${st.width}p"
        OverlayLevel.NONE -> if (st.cutOnly) "sirf cuts ${st.width}p" else "base ${st.width}p"
    }

    /** Premixed soundtrack for the stage's speed (cached; two variants at most). */
    private fun withAudio(st: ExportStage, then: (File) -> Unit) {
        val warp = ProEngine.warpFor(prep.edl, st)
        val key = "%.3f".format(java.util.Locale.ROOT, warp.factor)
        wavBySpeed[key]?.let { then(it); return }
        val t0 = System.currentTimeMillis()
        status(0.40f, "Audio master bana rahi hoon (voice + music + SFX)…")
        io.execute {
            try {
                if (!sourcePcmTried) { sourcePcmTried = true; sourcePcm = SourcePcm.decode(app, src, File(work, "source.pcm")) }
                val bed = prep.bed?.takeIf { it.isFile && it.length() > 44 }?.let { AudioBed.readWav(it.readBytes()).third }
                val edl = prep.edl
                val sp = sourcePcm
                val pcm = AudioMaster.render(edl.keep, edl.tail, warp, prep.voiceGainDb,
                    { span -> sp?.stereo48k(span) ?: ShortArray(AudioMaster.framesOf(span.len) * 2) }, bed, edl.keepGainDb, prep.studioAudio)
                val f = File(work, "master_$key.wav")
                f.writeBytes(AudioBed.wav(pcm))
                main.post {
                    log.add("audio", "master", true, System.currentTimeMillis() - t0, "${pcm.size / 2 / 48}ms" + (if (sp == null) " (source has no audio)" else "") + " | " + AudioMaster.lastReport)
                    wavBySpeed[key] = f; then(f)
                }
            } catch (e: Throwable) {
                main.post {
                    log.add("audio", "master", false, System.currentTimeMillis() - t0, ExportSupport.diagnostic("AUDIO_MASTER", e))
                    // nothing that needs the master can run; jump to the cut-only stage
                    while (index < stages.size && stages[index].audio != AudioRoute.SOURCE) index++
                    next()
                }
            }
        }
    }

    private fun probe(st: ExportStage, wav: File?) {
        if (cancelled) return
        val f = File(work, "probe_${st.id}.mp4")
        val t0 = System.currentTimeMillis()
        try {
            val cb = object : AutoEditEngine.Callback {
                override fun onProgress(p: Float, etaSec: Int) {}
                override fun onDone(out: File) {
                    current = null
                    val ok = out.isFile && out.length() > 1000
                    log.add(st.id, "probe", ok, System.currentTimeMillis() - t0, if (ok) "${out.length() / 1024}KB" else "empty output")
                    if (!keepProbes) out.delete()
                    if (!ok) { next(); return }
                    passed.add(st.id)
                    if (probeOnly) next() else full(st, wav)
                }
                override fun onError(msg: String) {
                    current = null
                    log.add(st.id, "probe", false, System.currentTimeMillis() - t0, msg)
                    f.delete()
                    if (ExportSupport.fatal(msg)) finish(null, null) else next()
                }
            }
            current = if (st.legacy) ProEngine.exportLegacy(app, src, prep, thumb, f, cb, compatible = false, probeMs = probeMs)
                      else ProEngine.exportStage(app, src, prep, thumb, st, wav, f, probeMs, cb)
        } catch (e: Throwable) {
            log.add(st.id, "probe", false, System.currentTimeMillis() - t0, ExportSupport.diagnostic("START", e))
            next()
        }
    }

    private fun full(st: ExportStage, wav: File?) {
        if (cancelled) return
        val t0 = System.currentTimeMillis()
        status(0.42f, "Video bana rahi hoon (${label(st)})…")
        try {
            current = ProEngine.exportStage(app, src, prep, thumb, st, wav, out, 0, object : AutoEditEngine.Callback {
                override fun onProgress(p: Float, etaSec: Int) {
                    status(0.42f + 0.58f * p, "Video bana rahi hoon (${label(st)})… ${(p * 100).toInt()}%" + if (etaSec >= 0) "  •  ~${etaSec}s baaki" else "")
                }
                override fun onDone(out: File) {
                    current = null
                    val ok = out.isFile && out.length() > 1000
                    log.add(st.id, "full", ok, System.currentTimeMillis() - t0, if (ok) "${out.length() / 1024}KB" else "empty output")
                    if (ok) finish(out, st) else next()
                }
                override fun onError(msg: String) {
                    current = null
                    log.add(st.id, "full", false, System.currentTimeMillis() - t0, msg)
                    if (ExportSupport.fatal(msg)) finish(null, null) else next()
                }
            }) { phase -> if (phase == "mux") status(0.99f, "Audio jod rahi hoon…") }
        } catch (e: Throwable) {
            log.add(st.id, "full", false, System.currentTimeMillis() - t0, ExportSupport.diagnostic("START", e))
            next()
        }
    }

    private fun status(p: Float, msg: String) { if (!cancelled) listener.onStatus(p, msg) }
}
