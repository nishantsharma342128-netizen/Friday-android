@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File

/**
 * v1.15 on-device reel encoder for the scene camera moves. Frames come from the scene viewer (WebGL → JPEG → Bitmap) one by one;
 * each is drawn onto the H.264 encoder's input Surface and muxed to MP4 with frame-exact timestamps (we rewrite the encoder's
 * output pts to i/fps, so slow frame production never changes the video speed). Optional music: a second pass through Media3
 * Transformer (the same export stack FRIDAY uses) adds the track trimmed/looped to the video length (AAC).
 */
class SceneEncoder(private val prm: SceneCamera.Params, private val out: File) {
    private val codec: MediaCodec
    private val surface: Surface
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var written = 0
    private val info = MediaCodec.BufferInfo()
    var frames = 0; private set

    init {
        out.parentFile?.mkdirs(); out.delete()
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, prm.width, prm.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, prm.bitrate); setInteger(MediaFormat.KEY_FRAME_RATE, prm.fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try { codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
        catch (e: Exception) { // some budget encoders refuse 10 Mbps at 1080p: retry at a safe bitrate
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000); codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
        surface = codec.createInputSurface()
        codec.start()
        muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    /** Draws one frame (scaled to fill) and drains what the encoder has ready. Call from ONE worker thread. */
    fun addFrame(bmp: Bitmap) {
        val c: Canvas = try { surface.lockHardwareCanvas() } catch (_: Exception) { surface.lockCanvas(null) }
        try { c.drawColor(Color.BLACK); c.drawBitmap(bmp, null, Rect(0, 0, prm.width, prm.height), null) } finally { surface.unlockCanvasAndPost(c) }
        frames++
        drain(false)
    }

    fun finish(): File {
        codec.signalEndOfInputStream()
        drain(true)
        try { codec.stop() } catch (_: Exception) {}
        codec.release(); surface.release()
        try { muxer?.stop() } catch (_: Exception) {}
        muxer?.release(); muxer = null
        return out
    }

    fun cancel() { try { codec.stop() } catch (_: Exception) {}; try { codec.release() } catch (_: Exception) {}; try { surface.release() } catch (_: Exception) {}
        try { muxer?.release() } catch (_: Exception) {}; muxer = null; out.delete() }

    private fun drain(end: Boolean) {
        val deadline = System.currentTimeMillis() + if (end) 8000 else 40
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (end) 20_000 else 2_000)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> { if (!end || System.currentTimeMillis() > deadline) return }
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer!!.addTrack(codec.outputFormat); muxer!!.start() }
                idx >= 0 -> {
                    val buf = codec.getOutputBuffer(idx)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && buf != null && track >= 0) {
                        info.presentationTimeUs = prm.ptsUs(written)   // frame-exact time, independent of render speed
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        muxer!!.writeSampleData(track, buf, info); written++
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }
}

object SceneMusic {
    /** Bundled free loops (assets/music, same as FRIDAY) + "none". */
    val BUNDLED = listOf("loop_lofi.m4a" to "🎧 Lo-fi", "loop_upbeat.m4a" to "⚡ Upbeat", "loop_hiphop.m4a" to "🎤 Hip-hop")

    fun assetToFile(ctx: Context, name: String): File? = try {
        val f = File(File(ctx.cacheDir, "scene_music").apply { mkdirs() }, name)
        if (!f.exists() || f.length() == 0L) ctx.assets.open("music/$name").use { i -> f.outputStream().use { i.copyTo(it) } }
        f
    } catch (_: Exception) { null }

    /** Adds [music] (file or content uri) to [video] → [out], trimmed to the video and looped if short. Callback on the main thread. */
    fun mux(ctx: Context, video: File, music: Uri, durationMs: Long, out: File, done: (File?, String?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        main.post {
            try {
                out.delete()
                val v = EditedMediaItemSequence.Builder(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(video))).build()).build()
                val a = EditedMediaItemSequence.Builder(EditedMediaItem.Builder(MediaItem.Builder().setUri(music)
                        .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(durationMs).build()).build()).setRemoveVideo(true).build())
                    .setIsLooping(true).build()
                val tf = Transformer.Builder(ctx).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setEnableFallback(true).build())
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) { done(out, null) }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { done(null, exportException.errorCodeName) }
                    }).build()
                tf.start(Composition.Builder(listOf(v, a)).build(), out.absolutePath)
            } catch (e: Exception) { done(null, e.javaClass.simpleName + ": " + (e.message ?: "").take(60)) }
        }
    }
}
