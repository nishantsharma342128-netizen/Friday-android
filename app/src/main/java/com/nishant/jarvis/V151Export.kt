package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/**
 * v1.51 post-export checks on the FINAL saved file (his Nov 1 report claimed "-14 LUFS, captions 49, overlays 9" while
 * the file he shared — the "_clean" twin — had no captions and measured −20.7 LUFS):
 *  - loudness is measured on the muxed MP4 itself (decoded AAC, BS.1770); off by more than 1 LU → the audio is re-encoded
 *    with the corrective gain (soft limiter, −1 dBFS ceiling) and re-measured;
 *  - captions / overlays: frames at caption times are decoded from the saved file and compared with the source frame
 *    at the same moment ([FinalCheck.textScore]); fewer than half changed → FAIL, and the report stops claiming them.
 */
object V151Export {
    data class Line(val kind: String, val stage: String, val ok: Boolean, val ms: Long, val detail: String)
    class Result(val lines: List<Line>, val overlaysOk: Boolean?, val lufs: Double?)

    data class Level(val lufs: Double, val peakDb: Double)

    /** Decoded audio of [file] as interleaved stereo 48 kHz, or null when it has no audio. */
    fun stereo(ctx: Context, file: File): ShortArray? {
        val tmp = File(ctx.cacheDir, "autoedit/final_check.pcm")
        try {
            val sp = SourcePcm.decode(ctx, Uri.fromFile(file), tmp) ?: return null
            val b = tmp.readBytes()
            val mono = ShortArray(b.size / 2) { k -> ((b[2 * k].toInt() and 255) or (b[2 * k + 1].toInt() shl 8)).toShort() }
            return AudioBed.toStereo48k(mono, sp.rate, sp.channels)
        } finally { tmp.delete() }
    }

    fun measure(st: ShortArray): Level {
        val f = FloatArray(st.size) { st[it].toFloat() }
        var pk = 1
        for (v in st) { val a = abs(v.toInt()); if (a > pk) pk = a }
        return Level(VoiceChain.lufsStereo(f, 48000), 20 * log10(pk / 32768.0))
    }

    /** [st] with [gainDb] applied; boosts go through the soft limiter (ceiling −1 dBFS). */
    fun gain(st: ShortArray, gainDb: Double): ShortArray {
        val g = Math.pow(10.0, gainDb / 20.0).toFloat()
        return ShortArray(st.size) { k ->
            val x = st[k] / 32768f * g
            val y = if (gainDb > 0) com.nishant.jarvis.Loud.limit(x, 0.80f, 0.891f) else x
            (y * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    /** Measures [file]; when it is off by > 1 LU, rewrites its audio at −14 LUFS (video samples copied). */
    fun loudness(ctx: Context, file: File, label: String): Line {
        val t0 = System.currentTimeMillis()
        val st = stereo(ctx, file) ?: return Line("final", label, true, System.currentTimeMillis() - t0, "file has no audio track")
        val m = measure(st)
        val g = FinalCheck.gainFor(m.lufs)
        if (g == 0.0) return Line("final", label, true, System.currentTimeMillis() - t0, "saved file ${fmt(m.lufs)} LUFS, peak ${fmt(m.peakDb)} dBFS (target -14 +-1, measured on the final mux)")
        val wav = File(ctx.cacheDir, "autoedit/final_fix.wav")
        val fixed = File(file.parentFile, file.nameWithoutExtension + "_lufs.mp4")
        try {
            val st2 = gain(st, g)
            wav.writeBytes(AudioBed.wav(st2))
            Remux.mux(file, wav, fixed)
            val m2 = stereo(ctx, fixed)?.let { measure(it) }
            val ok = m2 != null && abs(m2.lufs - FinalCheck.TARGET_LUFS) <= FinalCheck.TOL_LU + 0.3
            if (ok && fixed.length() > 0) { fixed.copyTo(file, overwrite = true) }
            return Line("final", label, ok, System.currentTimeMillis() - t0,
                "saved file was ${fmt(m.lufs)} LUFS -> gain ${fmt(g)} dB -> ${m2?.let { fmt(it.lufs) } ?: "?"} LUFS, peak ${m2?.let { fmt(it.peakDb) } ?: "?"} dBFS" + if (ok) " (fixed)" else " (fix FAILED, file left as is)")
        } catch (e: Throwable) {
            return Line("final", label, false, System.currentTimeMillis() - t0, "saved file ${fmt(m.lufs)} LUFS, loudness fix failed: ${ExportSupport.diagnostic("LUFS_FIX", e)}")
        } finally { wav.delete(); fixed.delete() }
    }

    private fun fmt(d: Double) = "%.1f".format(java.util.Locale.US, d)

    private fun pixels(b: Bitmap): IntArray = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    private fun portrait(b: Bitmap, rot: Int): List<Bitmap> {
        if (b.height >= b.width) return listOf(b)
        return listOf(rot.takeIf { it != 0 } ?: 90, (rot.takeIf { it != 0 } ?: 90) + 180).map { r -> Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(r.toFloat()) }, true) }
    }

    private fun frame(r: MediaMetadataRetriever, tMs: Long): Bitmap? = try {
        if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(tMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 540, 960)
        else r.getFrameAtTime(tMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
    } catch (_: Throwable) { null }

    /** Caption pixels at caption times: saved file vs source. */
    fun overlays(ctx: Context, file: File, src: Uri, edl: ProEdl, stage: ExportStage): Pair<Line, Boolean?> {
        val t0 = System.currentTimeMillis()
        if (stage.overlay == OverlayLevel.NONE || !edl.opt.captions) return Line("final", "overlays", true, 0, "skip (this stage draws no captions)") to null
        if (stage.landscape) return Line("final", "overlays", true, 0, "skip (16:9 timeline export: the caption-band check is for 9:16)") to null
        val times = FinalCheck.sampleTimes(edl.pages, edl.hook?.e ?: 0L, 6)   // v1.53: 6 samples (was 4)
        if (times.isEmpty()) return Line("final", "overlays", true, 0, "skip (no caption pages)") to null
        val out = MediaMetadataRetriever(); val inp = MediaMetadataRetriever()
        try {
            out.setDataSource(file.absolutePath)
            inp.setDataSource(ctx, src)
            val rot = out.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val srot = inp.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val y0 = edl.layout.capY - 0.075f; val y1 = edl.layout.capY + 0.075f
            val viral = ViralPreset.isOn(edl.opt)     // v1.52 keyword captions: soft shadow, no outline
            val passes = ArrayList<Boolean>()
            val map = edl.map
            val used = ArrayList<Long>()
            for (t in times) {
                // v1.53: sample the page's middle in OUTPUT time; the source frame is the same moment through the exact cut map (+ speed)
                val o = frame(out, t) ?: continue
                val so = portrait(o, rot).maxOf { b -> ViralCheck.score2(pixels(b), b.width, b.height, edl.layout.capY) }
                val s = frame(inp, map.toSrc(t))?.let { b -> portrait(b, srot).minOf { p -> ViralCheck.score2(pixels(p), p.width, p.height, edl.layout.capY) } } ?: 0f
                passes.add(FinalCheck.samplePass2(so, s)); used.add(t)
            }
            val v = FinalCheck.verdict(passes, used)
            return Line("final", "overlays", v.ok, System.currentTimeMillis() - t0, v.line()) to v.ok
        } catch (e: Throwable) {
            return Line("final", "overlays", false, System.currentTimeMillis() - t0, "could not read the saved file: ${ExportSupport.diagnostic("VERIFY", e)}") to null
        } finally { try { out.release() } catch (_: Throwable) {}; try { inp.release() } catch (_: Throwable) {} }
    }

    /** Both checks on the file about to be saved (main pro edit). */
    fun check(ctx: Context, file: File, src: Uri, edl: ProEdl, stage: ExportStage): Result {
        val lines = ArrayList<Line>()
        val (ov, ok) = overlays(ctx, file, src, edl, stage)
        lines.add(ov)
        val ld = loudness(ctx, file, "audio")
        lines.add(ld)
        val lufs = Regex("-> (-?\\d+\\.\\d) LUFS|saved file (-?\\d+\\.\\d) LUFS,").find(ld.detail)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toDoubleOrNull()
        return Result(lines, ok, lufs)
    }

    /** The report claim for a stage whose overlays were checked. */
    fun resultClaim(line: String, overlaysOk: Boolean?, width: Int): String =
        if (overlaysOk == false) "${width}p, captions/overlays NOT in the saved file (verify FAIL)" else line + if (overlaysOk == true) " (verified in saved file)" else ""
}
