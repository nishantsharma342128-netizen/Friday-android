package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * v1.64 person mask on the phone for "3D text behind his head": MediaPipe's selfie segmenter model (assets/edit/selfie_segmenter.tflite,
 * 250 KB, Apache-2.0) run by the TensorFlow Lite runtime that Google Play services already has on the phone (play-services-tflite-java:
 * the APK carries only its small JNI client stub, the runtime itself comes with Play services). Only the source instants inside 3D-title windows are segmented (every ~100 ms), saved as 256×256
 * 8-bit masks in the app's files. No Play-services TFLite → no masks → the painter falls back to the face-box silhouette ([V164Comp.template]).
 */
object V164Seg {
    const val MODEL = "edit/selfie_segmenter.tflite"
    const val N = 256
    @Volatile var lastNote: String = ""

    fun dirFor(ctx: Context, source: String): File = File(ctx.filesDir, "smart_masks/" + Integer.toHexString(source.hashCode()))

    /** Segments [times] (source ms) of [src] into [dir]; returns masks written. Never throws. */
    fun run(ctx: Context, src: Uri, times: LongArray, dir: File, progress: (Int, Int) -> Unit): Int {
        dir.mkdirs()
        val todo = times.filter { !File(dir, "$it.m").exists() }
        if (todo.isEmpty()) return times.size
        val interp = try { open(ctx) } catch (e: Throwable) { lastNote = "segmenter nahi chala (${e.javaClass.simpleName}) — chehre ke hisaab se mask"; return 0 }
        val mmr = MediaMetadataRetriever()
        var n = 0
        try {
            mmr.setDataSource(ctx, src)
            val inp = ByteBuffer.allocateDirect(N * N * 3 * 4).order(ByteOrder.nativeOrder())
            val out = ByteBuffer.allocateDirect(N * N * 4).order(ByteOrder.nativeOrder())
            val px = IntArray(N * N); val conf = FloatArray(N * N)
            for ((k, t) in todo.withIndex()) {
                progress(k, todo.size)
                val fr = frame(mmr, t) ?: continue
                val sq = Bitmap.createScaledBitmap(fr, N, N, true)
                sq.getPixels(px, 0, N, 0, 0, N, N)
                inp.rewind()
                for (p in px) { inp.putFloat(((p shr 16) and 0xFF) / 255f); inp.putFloat(((p shr 8) and 0xFF) / 255f); inp.putFloat((p and 0xFF) / 255f) }
                inp.rewind(); out.rewind()
                interp.run(inp, out)
                out.rewind(); for (i in 0 until N * N) conf[i] = out.float
                val m = V164Comp.fromConfidence(conf, N, N)
                File(dir, "$t.m").writeBytes(m.a)
                n++
                if (sq !== fr) sq.recycle(); fr.recycle()
            }
            lastNote = "person mask: $n frames (on-device)"
        } catch (e: Throwable) { lastNote = "segmenter ruk gaya (${e.javaClass.simpleName}) — $n frames" }
        finally { try { mmr.release() } catch (_: Throwable) {}; try { interp.close() } catch (_: Throwable) {} }
        return n + (times.size - todo.size)
    }

    private fun frame(mmr: MediaMetadataRetriever, ms: Long): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 27) mmr.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 288, 512)
        else mmr.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
    } catch (_: Throwable) { null }

    private fun open(ctx: Context): org.tensorflow.lite.InterpreterApi {
        com.google.android.gms.tasks.Tasks.await(com.google.android.gms.tflite.java.TfLite.initialize(ctx), 60, java.util.concurrent.TimeUnit.SECONDS)
        val bytes = ctx.assets.open(MODEL).use { it.readBytes() }
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()); buf.put(bytes); buf.rewind()
        val opt = org.tensorflow.lite.InterpreterApi.Options().setRuntime(org.tensorflow.lite.InterpreterApi.Options.TfLiteRuntime.FROM_SYSTEM_ONLY).setNumThreads(4)
        return org.tensorflow.lite.InterpreterApi.create(buf, opt)
    }

    /** Masks saved in [dir] → lookup by source ms (nearest within 220 ms), small in-memory cache. */
    fun loader(dir: String): (Long) -> V164Comp.Mask? {
        if (dir.isBlank()) return { null }
        val d = File(dir)
        val times = (d.list() ?: emptyArray()).mapNotNull { it.removeSuffix(".m").toLongOrNull() }.sorted().toLongArray()
        if (times.isEmpty()) return { null }
        val cache = object : LinkedHashMap<Long, V164Comp.Mask>(16, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, V164Comp.Mask>?) = size > 24 }
        return { ms ->
            val i = V164Comp.nearest(times, ms)
            if (i < 0) null else synchronized(cache) {
                cache.getOrPut(times[i]) { V164Comp.Mask(N, N, File(d, "${times[i]}.m").readBytes()) }
            }
        }
    }
}
