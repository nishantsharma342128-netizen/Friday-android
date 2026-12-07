package com.nishant.jarvis

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File

/**
 * v1.65 timeline on the phone: the project file (autosave / resume), the Smart Edit → timeline import, the main-track bake
 * (Media3 Transformer: every clip's trim / speed / volume / mute / rotate / fit / filter / Ken-Burns / transition) and the export
 * handed to the SAME EditRunner the Smart Edit uses (captions, smart layers, text, stickers, audio master −14 LUFS, Gallery save).
 */
object V165Run {
    fun dir(ctx: Context) = File(ctx.filesDir, "timeline").apply { mkdirs() }
    fun projectFile(ctx: Context) = File(dir(ctx), "project.json")
    fun smartFile(ctx: Context) = File(dir(ctx), "from_smart_edit.json")

    fun save(ctx: Context, p: TlProject) { try { val f = projectFile(ctx); val tmp = File(f.parentFile, "project.tmp"); tmp.writeText(TlJson.write(p)); tmp.renameTo(f) } catch (_: Exception) {} }
    fun load(ctx: Context): TlProject? = try { projectFile(ctx).takeIf { it.exists() }?.let { TlJson.read(it.readText()) } } catch (_: Exception) { null }
    fun loadSmart(ctx: Context): TlProject? = try { smartFile(ctx).takeIf { it.exists() }?.let { TlJson.read(it.readText()) } } catch (_: Exception) { null }

    /** Called by EditRunner when a Smart Edit export finishes: its project becomes an editable timeline (the source stays). */
    fun saveFromEdit(ctx: Context, source: String, e: ProEdl) {
        try { smartFile(ctx).writeText(TlJson.write(V165Compile.fromEdit(source, e))) } catch (_: Throwable) {}
    }

    fun edl(p: TlProject, o: ProOptions, face: NBox?): ProEdl =
        V165Compile.edl(p, o, face, p.maskDir, if (p.maskDir.isNotBlank() && p.fromJob.isNotBlank()) V165Compile.maskSrc(p, p.fromJob) else emptyList(),
            shadowOn = try { V163Edit.cfg().shadow } catch (_: Throwable) { false })

    fun outSize(p: TlProject): Pair<Int, Int> = if (p.aspect == "16:9") 1920 to 1080 else 1080 to 1920

    // ------------------------------------------------------------------ bake: main track → one file
    interface Cb { fun onProgress(f: Float); fun onDone(out: File); fun onError(msg: String) }

    /** 4x5 Android ColorMatrix → 4x4 column-major GL matrix (offsets dropped; ±10 levels only). */
    fun glMatrix(m: FloatArray): FloatArray = floatArrayOf(m[0], m[5], m[10], 0f, m[1], m[6], m[11], 0f, m[2], m[7], m[12], 0f, 0f, 0f, 0f, 1f)

    private class LookFx(private val s: V165Compile.Seg) : MatrixTransformation {
        private var t0 = Long.MIN_VALUE
        override fun getMatrix(presentationTimeUs: Long): android.graphics.Matrix {
            if (t0 == Long.MIN_VALUE || presentationTimeUs < t0) t0 = presentationTimeUs
            val l = V165Compile.look(s, (presentationTimeUs - t0) / 1000)
            return android.graphics.Matrix().apply { postScale(l.scale, l.scale); postTranslate(2f * l.dx, -2f * l.dy) }
        }
    }
    private class FadeFx(private val s: V165Compile.Seg, private val base: FloatArray?) : RgbMatrix {
        private var t0 = Long.MIN_VALUE
        override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
            if (t0 == Long.MIN_VALUE || presentationTimeUs < t0) t0 = presentationTimeUs
            val a = V165Compile.look(s, (presentationTimeUs - t0) / 1000).alpha
            val m = base?.let { glMatrix(it) } ?: floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
            return FloatArray(16) { i -> if (i % 4 < 3 && i < 12) m[i] * a else m[i] }
        }
    }

    fun items(ctx: Context, p: TlProject): List<EditedMediaItem> {
        val (w, h) = outSize(p)
        return V165Compile.segments(p).map { s ->
            val uri = Uri.fromFile(File(s.path))
            val mi = if (s.photo) MediaItem.Builder().setUri(uri).setImageDurationMs(s.len).build()
                else MediaItem.Builder().setUri(uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.inMs).setEndPositionMs(s.outMs).build()).build()
            val video = ArrayList<Effect>(); val audio = ArrayList<AudioProcessor>()
            if (s.speed != 1f && !s.photo) { val pair = Effects.createExperimentalSpeedChangingEffect(ProEngine.ConstSpeed(s.speed)); audio.add(pair.first); video.add(pair.second) }
            if (s.volume != 1f && !s.mute) audio.add(ChannelMixingAudioProcessor().apply {
                putChannelMixingMatrix(ChannelMixingMatrix.create(1, 1).scaleBy(s.volume)); putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2).scaleBy(s.volume)) })
            if (s.rotate != 0) video.add(ScaleAndRotateTransformation.Builder().setRotationDegrees(-s.rotate.toFloat()).build())
            video.add(Presentation.createForWidthAndHeight(w, h, if (s.fit == "fit") Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
            if (s.kenBurns || s.transIn != "none" || s.transOut != "none") video.add(LookFx(s))
            val fm = V165Compile.filterMatrix(s.filter)
            if (fm != null || s.transIn == "fade" || s.transOut == "fade") video.add(FadeFx(s, fm))
            EditedMediaItem.Builder(mi).setRemoveAudio(s.mute || s.photo).setEffects(Effects(audio, video)).apply { if (s.photo) setFrameRate(30) }.build()
        }
    }

    fun bake(ctx: Context, p: TlProject, out: File, cb: Cb): Transformer {
        val (w, h) = outSize(p)
        val seq = EditedMediaItemSequence.Builder(items(ctx, p)).build()
        val comp = Composition.Builder(listOf(seq)).experimentalSetForceAudioTrack(true).setEffects(Effects(emptyList(), listOf<Effect>(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)))).build()
        val hd = Handler(Looper.getMainLooper()); val ph = ProgressHolder()
        var done = false
        lateinit var tf: Transformer
        tf = Transformer.Builder(ctx).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { done = true; cb.onDone(out) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { done = true; cb.onError("main track: " + (exportException.message ?: exportException.errorCodeName).take(80)) }
            }).build()
        tf.start(comp, out.absolutePath)
        val tick = object : Runnable { override fun run() { if (done) return; if (tf.getProgress(ph) == Transformer.PROGRESS_STATE_AVAILABLE) cb.onProgress(ph.progress / 100f); hd.postDelayed(this, 400) } }
        hd.postDelayed(tick, 400)
        return tf
    }

    /**
     * Export = bake the main track, then the SAME EditRunner export (overlays from this project, audio master, final checks, Gallery).
     * [onPhase] gets "bake 37%" style progress for the screen; the EditRunner listener carries the rest.
     */
    fun export(ctx: Context, p: TlProject, onPhase: (String) -> Unit, onFail: (String) -> Unit) {
        val app = ctx.applicationContext
        if (p.clips.isEmpty()) { onFail("Pehle ek clip daalo"); return }
        save(app, p)
        val pf = File(dir(app), "export_project.json").apply { writeText(TlJson.write(p)) }
        val out = File(dir(app), "main_track.mp4")
        bake(app, p, out, object : Cb {
            override fun onProgress(f: Float) { onPhase("Clips jod rahi hoon… ${(f * 100).toInt()}%") }
            override fun onError(msg: String) { onFail(msg) }
            override fun onDone(out: File) {
                val from = AutoEditJob.last(app)?.takeIf { it.source == p.fromJob }
                val base = (from?.pro ?: CreatorReel.options(ProOptions())).copy(timeline = pf.absolutePath, smartPro = false, smartPlan = null, studio = null,
                    hook = false, thumbnail = false, broll = false, music = null)
                val j = AutoEditJob(out.absolutePath, durationMs = p.duration, speech = listOf(Span(0, p.duration)), face = from?.face, plan = null, pro = base)
                j.captionSource = if (p.captionsOn && p.captions.isNotEmpty()) "timeline" else ""
                onPhase("Video bana rahi hoon…")
                if (!EditRunner.start(app, j, analyze = false)) onFail("Ek aur edit chal raha hai, thoda ruko")
            }
        })
    }
}
