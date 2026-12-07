package com.nishant.jarvis

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Typeface
import android.media.FaceDetector
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.SingleColorLut
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import java.io.File
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * v1.4 FRIDAY auto edit — the Android half: audio decode for silence detection + Gemini, face scan, thumbnail frame,
 * and the Media3 Transformer export (cuts, 1080x1920 crop, 30 fps, LUT grade, zoom punches, overlays, music bed).
 */
@OptIn(markerClass = [UnstableApi::class])
object AutoEditEngine {
    const val OUT_W = 1080
    const val OUT_H = 1920

    class Analysis(val durationMs: Long, val pcm: ShortArray, val speech: List<Span>, val face: NBox?)

    fun fonts(ctx: Context): Pair<Typeface, Typeface> {
        val hook = try { Typeface.createFromAsset(ctx.assets, "fonts/Anton-Regular.ttf") } catch (_: Exception) { Typeface.create("sans-serif-condensed", Typeface.BOLD) }
        val cap = try { Typeface.createFromAsset(ctx.assets, "fonts/MontserratAlternates-ExtraBold.ttf") } catch (_: Exception) { Typeface.DEFAULT_BOLD }
        return hook to cap
    }

    // ------------------------------------------------------------------ analysis
    fun analyze(ctx: Context, uri: Uri, opts: EditOptions, progress: (Float) -> Unit): Analysis {
        val dur = durationMs(ctx, uri)
        val pcm = decodeMono16k(ctx, uri, dur) { progress(it * 0.85f) }
        val db = Silence.frameDb(pcm, 16000, 20)
        val speech = Silence.speech(db, Silence.Opts(minSilenceMs = opts.minSilenceMs, padMs = opts.padMs), max(dur, db.size * 20L))
        progress(0.9f)
        val face = try { detectFace(ctx, uri, dur) } catch (_: Throwable) { null }
        progress(1f)
        return Analysis(dur, pcm, speech, face)
    }

    fun durationMs(ctx: Context, uri: Uri): Long {
        val r = MediaMetadataRetriever()
        return try { r.setDataSource(ctx, uri); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { r.release() }
    }

    /** v1.8: what the last decode delivered vs the container (goes into the copyable report). */
    @Volatile var lastDecodeNote: String = ""

    /**
     * Decodes the first audio track to 16 kHz mono 16-bit. v1.8: when the decoder stops early (delivered audio much
     * shorter than the video), a second, independent decode path is tried and the longer result kept; any part that
     * still could not be decoded is KEPT by the planner (SmartCut.withUndecodedTail), never treated as silence.
     */
    fun decodeMono16k(ctx: Context, uri: Uri, durMs: Long, progress: (Float) -> Unit): ShortArray {
        var pcm = try { decodeMono16kOnce(ctx, uri, durMs, progress) } catch (e: Exception) { lastDecodeNote = "decode1 fail ${e.javaClass.simpleName}"; ShortArray(0) }
        val got1 = pcm.size / 16L
        var note = "decode ${got1}ms/${durMs}ms"
        if (durMs > 0 && got1 < durMs - 1500) {
            try {
                val (rate, ch, raw) = ProEngine.decodePcm(ctx, uri, durMs + 3000)
                val alt = Pcm16.toMono16k(raw, rate, ch)
                note += " retry ${alt.size / 16}ms"
                if (alt.size > pcm.size) pcm = alt
            } catch (e: Exception) { note += " retry fail ${e.javaClass.simpleName}" }
        }
        lastDecodeNote = note
        return pcm
    }

    private fun decodeMono16kOnce(ctx: Context, uri: Uri, durMs: Long, progress: (Float) -> Unit): ShortArray {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var track = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break }
        }
        if (track < 0 || fmt == null) { ex.release(); return ShortArray(0) }
        ex.selectTrack(track)
        val mime = fmt.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(fmt, null, null, 0)
        codec.start()
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var floatPcm = false
        val out = ShortArrayBuilder(((durMs / 1000.0 + 1) * 16000).toInt())
        var acc = 0.0; var cnt = 0; var pos = 0.0
        val info = MediaCodec.BufferInfo()
        var inEos = false; var outEos = false
        try {
            while (!outEos) {
                if (!inEos) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                        else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floatPcm = Build.VERSION.SDK_INT >= 24 && f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    val buf = codec.getOutputBuffer(oi)!!.order(ByteOrder.nativeOrder())
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    val step = rate / 16000.0
                    if (floatPcm) {
                        val fb = buf.asFloatBuffer()
                        while (fb.remaining() >= channels) {
                            var m = 0f; for (c in 0 until channels) m += fb.get(); m /= channels
                            acc += m * 32767.0; cnt++; pos += 1.0
                            if (pos >= step) { out.add((acc / cnt).toInt().coerceIn(-32768, 32767).toShort()); acc = 0.0; cnt = 0; pos -= step }
                        }
                    } else {
                        val sb = buf.asShortBuffer()
                        while (sb.remaining() >= channels) {
                            var m = 0; for (c in 0 until channels) m += sb.get(); m /= channels
                            acc += m; cnt++; pos += 1.0
                            if (pos >= step) { out.add((acc / cnt).toInt().toShort()); acc = 0.0; cnt = 0; pos -= step }
                        }
                    }
                    if (durMs > 0) progress((info.presentationTimeUs / 1000f / durMs).coerceIn(0f, 1f))
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outEos = true
                }
            }
        } finally {
            try { codec.stop() } catch (_: Exception) {}
            codec.release(); ex.release()
        }
        return out.toArray()
    }

    private class ShortArrayBuilder(cap: Int) {
        private var a = ShortArray(max(16, cap)); private var n = 0
        fun add(v: Short) { if (n == a.size) a = a.copyOf(a.size * 2); a[n++] = v }
        fun toArray() = a.copyOf(n)
    }

    /** Video frame at [ms], upright (some decoders ignore the rotation flag). */
    fun frameAt(ctx: Context, uri: Uri, ms: Long, maxW: Int = 720): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val vw = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val vh = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            var b = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val wantPortrait = if (rot % 180 == 90) vw > vh else vh > vw
            if (rot != 0 && (b.height > b.width) != wantPortrait) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
            if (b.width > maxW) b = Bitmap.createScaledBitmap(b, maxW, (b.height * maxW.toFloat() / b.width).toInt(), true)
            return b
        } catch (_: Exception) { return null } finally { r.release() }
    }

    /** Maps a box in the source frame to the 1080x1920 output (centre crop of SCALE_TO_FIT_WITH_CROP). */
    fun toOutputBox(b: NBox, srcW: Int, srcH: Int): NBox {
        val srcAr = srcW.toFloat() / srcH; val outAr = OUT_W.toFloat() / OUT_H
        return if (srcAr > outAr) {
            val f = outAr / srcAr; val o = (1 - f) / 2
            NBox((b.l - o) / f, b.t, (b.r - o) / f, b.b)
        } else {
            val f = srcAr / outAr; val o = (1 - f) / 2
            NBox(b.l, (b.t - o) / f, b.r, (b.b - o) / f)
        }
    }

    /**
     * v1.10: is he facing the camera? android.media.FaceDetector (built into Android, offline, no download; it only
     * finds frontal faces with both eyes visible, which is exactly "looking at the camera") on small frames, ~5 fps.
     * Sampled where it matters first (the start, the end, the pauses), within [budgetMs] so a slow phone never stalls
     * the edit; whatever is not sampled simply has no face vote.
     */
    fun facingTrack(ctx: Context, uri: Uri, durMs: Long, phrases: List<Phrases.Phrase>, budgetMs: Long = 18_000): FacingTrack? {
        val t0 = System.currentTimeMillis()
        val want = LinkedHashSet<Long>()
        fun add(a: Long, b: Long, step: Long = 200) { var t = (max(0, a) / step) * step; while (t <= min(durMs - 1, b)) { want.add(t); t += step } }
        val first = phrases.firstOrNull()?.core?.s ?: 0L
        val last = phrases.lastOrNull()?.core?.e ?: durMs
        add(0, first + 2500)                  // the start: setup, turning to the phone, first words
        add(last - 1500, durMs)               // the end
        for (i in 1 until phrases.size) { val g = Span(phrases[i - 1].core.e, phrases[i].core.s); if (g.len >= 300) add(g.s - 200, g.e + 200) }   // pauses
        add(0, durMs, 1000)                   // a sparse pass over everything else
        val r = MediaMetadataRetriever()
        val out = ArrayList<FaceSample>()
        try {
            r.setDataSource(ctx, uri)
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            for (t in want) {
                if (System.currentTimeMillis() - t0 > budgetMs) break
                var b: Bitmap? = try {
                    if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 240, 240)
                    else r.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                } catch (_: Exception) { null } ?: continue
                if (rot != 0) b = Bitmap.createBitmap(b!!, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
                val sw = 180f / max(1, b!!.width)
                val w = (b.width * sw).toInt() and 1.inv(); val h = (b.height * sw).toInt()
                if (w < 40 || h < 40) continue
                val b565 = Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.RGB_565, false)
                val faces = arrayOfNulls<FaceDetector.Face>(1)
                val n = try { FaceDetector(w, h, 1).findFaces(b565, faces) } catch (_: Exception) { 0 }
                out.add(FaceSample(t, n > 0 && (faces[0]?.confidence() ?: 0f) >= 0.3f))
            }
        } catch (_: Exception) { } finally { try { r.release() } catch (_: Exception) {} }
        if (out.size < 5) return null
        // a phone that never finds a face (dark room, glasses, odd angle) gives no vote rather than "always looking away"
        if (out.count { it.facing } < out.size * 0.3f) return null
        return FacingTrack(out, "${out.size}/${want.size} samples in ${(System.currentTimeMillis() - t0) / 1000}s")
    }

    /** android.media.FaceDetector on 5 frames; returns the union box (conservative: overlays avoid all of it). */
    fun detectFace(ctx: Context, uri: Uri, durMs: Long): NBox? {
        var box: NBox? = null
        for (k in 1..5) {
            val src = frameAt(ctx, uri, durMs * k / 6, 480) ?: continue
            val w = src.width and 1.inv(); val h = src.height
            val b565 = Bitmap.createScaledBitmap(src, w, h, true).copy(Bitmap.Config.RGB_565, false)
            val faces = arrayOfNulls<FaceDetector.Face>(2)
            val n = try { FaceDetector(w, h, 2).findFaces(b565, faces) } catch (_: Exception) { 0 }
            for (i in 0 until n) {
                val f = faces[i] ?: continue
                if (f.confidence() < 0.3f) continue
                val p = android.graphics.PointF(); f.getMidPoint(p)
                val e = f.eyesDistance()
                val nb = NBox((p.x - e * 1.4f) / w, (p.y - e * 1.5f) / h, (p.x + e * 1.4f) / w, (p.y + e * 2.1f) / h)
                val ob = toOutputBox(nb, w, h)
                box = box?.let { NBox(min(it.l, ob.l), min(it.t, ob.t), max(it.r, ob.r), max(it.b, ob.b)) } ?: ob
            }
        }
        return box?.let { NBox(it.l.coerceIn(0f, 1f), it.t.coerceIn(0f, 1f), it.r.coerceIn(0f, 1f), it.b.coerceIn(0f, 1f)) }
    }

    // ------------------------------------------------------------------ export
    fun lut(ctx: Context, grade: String): SingleColorLut? {
        if (grade == "none") return null
        return try {
            val bytes = ctx.assets.open("lut/$grade.lut").use { it.readBytes() }
            val n = bytes[0].toInt() and 255
            val cube = Array(n) { Array(n) { IntArray(n) } }
            for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
                val i = 1 + ((b * n + g) * n + r) * 3
                cube[r][g][b] = (0xFF shl 24) or ((bytes[i].toInt() and 255) shl 16) or ((bytes[i + 1].toInt() and 255) shl 8) or (bytes[i + 2].toInt() and 255)
            }
            SingleColorLut.createFromCube(cube)
        } catch (_: Exception) { null }
    }

    private fun volume(v: Float): AudioProcessor = ChannelMixingAudioProcessor().apply {
        putChannelMixingMatrix(ChannelMixingMatrix.create(1, 1).scaleBy(v))
        putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2).scaleBy(v))
    }

    /** Zoom punches about the face, in normalised device coordinates. */
    class ZoomFx(private val curve: ZoomCurve, fx: Float, fy: Float) : MatrixTransformation {
        private val px = 2 * fx - 1
        private val py = 1 - 2 * fy
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            val s = curve.scaleAt(presentationTimeUs / 1000)
            return Matrix().apply { postTranslate(-px, -py); postScale(s, s); postTranslate(px, py) }
        }
    }

    class PainterOverlay(private val painter: OverlayPainter) : BitmapOverlay() {
        private val bmp = Bitmap.createBitmap(OUT_W, OUT_H, Bitmap.Config.ARGB_8888)
        private var lastKey: String? = null
        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val t = presentationTimeUs / 1000
            val k = painter.key(t)
            if (k != lastKey) { painter.draw(android.graphics.Canvas(bmp), t); lastKey = k }
            return bmp
        }
    }

    fun musicUri(id: String?): Uri? = when {
        id.isNullOrBlank() -> null
        id.startsWith("content:") || id.startsWith("file:") -> Uri.parse(id)
        else -> Uri.parse("asset:///music/$id.m4a")
    }

    interface Callback {
        fun onProgress(p: Float, etaSec: Int)
        fun onDone(out: File)
        fun onError(msg: String)
    }

    /** Starts the export on the calling (main) looper. Returns the transformer (cancel()) and the progress poller. */
    fun export(ctx: Context, src: Uri, edl: Edl, thumb: Bitmap?, out: File, cb: Callback): Transformer {
        val items = ArrayList<EditedMediaItem>()
        fun clip(s: Span, mute: Boolean): EditedMediaItem {
            val mi = MediaItem.Builder().setUri(src).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.s).setEndPositionMs(s.e).build()).build()
            val b = EditedMediaItem.Builder(mi)
            if (mute) b.setEffects(Effects(listOf(volume(0f)), emptyList()))
            return b.build()
        }
        edl.keep.forEach { items.add(clip(it, false)) }
        edl.tail?.let { items.add(clip(it, true)) }
        val video = EditedMediaItemSequence.Builder(items).build()
        val sequences = ArrayList<EditedMediaItemSequence>()
        sequences.add(video)
        musicUri(edl.music)?.let { mu ->
            val m = EditedMediaItem.Builder(MediaItem.fromUri(mu)).setRemoveVideo(true)
                .setEffects(Effects(listOf(volume(edl.musicVolume)), emptyList())).build()
            sequences.add(EditedMediaItemSequence.Builder(m).setIsLooping(true).build())
        }
        val (hookF, capF) = fonts(ctx)
        val fx = ArrayList<Effect>()
        fx.add(FrameDropEffect.createDefaultFrameDropEffect(30f))
        fx.add(Presentation.createForWidthAndHeight(OUT_W, OUT_H, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
        lut(ctx, edl.grade)?.let { fx.add(it) }
        fx.add(ZoomFx(edl.zoom(), edl.layout.focusX, edl.layout.focusY))
        fx.add(OverlayEffect(ImmutableList.of<TextureOverlay>(PainterOverlay(OverlayPainter(edl, hookF, capF, thumb)))))
        val composition = Composition.Builder(sequences).setEffects(Effects(emptyList(), fx)).build()

        val started = System.currentTimeMillis()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val holder = ProgressHolder()
        var done = false
        val tf = Transformer.Builder(ctx)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setEnableFallback(true)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(9_000_000).build()).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { done = true; cb.onDone(out) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done = true; cb.onError(exportException.errorCodeName + ": " + (exportException.cause?.message ?: exportException.message ?: ""))
                }
            }).build()
        out.parentFile?.mkdirs(); out.delete()
        tf.start(composition, out.absolutePath)
        handler.post(object : Runnable {
            override fun run() {
                if (done) return
                if (tf.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val p = holder.progress / 100f
                    val el = (System.currentTimeMillis() - started) / 1000f
                    cb.onProgress(p, if (p > 0.03f) (el / p * (1 - p)).toInt() else -1)
                }
                handler.postDelayed(this, 500)
            }
        })
        return tf
    }

    /** Copies the export to Movies/JARVIS (gallery) and returns its content uri. */
    fun publish(ctx: Context, f: File, name: String): Uri? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Friday"); put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv)
            uri?.also { u ->
                ctx.contentResolver.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
                cv.clear(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0); ctx.contentResolver.update(u, cv, null, null)
            }
        } else {
            @Suppress("DEPRECATION")
            val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Friday").apply { mkdirs() }
            val dst = File(d, name); f.copyTo(dst, overwrite = true); Uri.fromFile(dst)
        }
    } catch (e: Exception) { Assistant.addLog("SYS", "Gallery save failed: ${e.message?.take(80)}"); null }
}
