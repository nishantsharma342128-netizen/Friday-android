@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.nishant.jarvis

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * v1.7: the whole PRO soundtrack is rendered in plain Kotlin, off the Media3 graph: voice cut to the EDL, sped up
 * with pitch kept (Sonic, the same algorithm Media3 uses), loudness gain, + the music/SFX bed, soft limiter, one
 * 48 kHz stereo WAV in stage time. Media3 then only has to carry one ready-made audio track (or none, see [Remux]).
 * The v1.5/1.6 graph did all of this inside Transformer (interlinked speed effect + custom processors + a second
 * mixed sequence) — the part of the pro graph most likely to break on a budget phone.
 */
object AudioMaster {
    const val RATE = 48000
    /** v1.10: every join is an equal-power crossfade this long, centred on the cut (no clicks, no hard onsets). */
    const val XFADE_MS = 30L

    /** Output frames (48 kHz) of each kept span at [speed], cumulative rounding so the total never drifts. */
    fun spanFrames(keep: List<Span>, speed: Float): IntArray {
        var cum = 0L; var prev = 0L
        return IntArray(keep.size) { i -> cum += keep[i].len; val end = (cum * 48.0 / speed).roundToLong(); val n = (end - prev).toInt(); prev = end; n }
    }

    fun framesOf(ms: Long) = (ms * 48).toInt()

    /** Time-stretches interleaved stereo 16-bit PCM by [speed] with pitch kept; returns exactly [frames] frames. */
    fun stretch(st: ShortArray, speed: Float, frames: Int): ShortArray {
        if (kotlin.math.abs(speed - 1f) < 1e-3f || st.size < 4) return fit(st, frames)
        val s = SonicAudioProcessor()
        s.setSpeed(speed); s.setPitch(1f)
        s.configure(AudioProcessor.AudioFormat(RATE, 2, C.ENCODING_PCM_16BIT))
        s.flush()
        val inBuf = ByteBuffer.allocateDirect(st.size * 2).order(ByteOrder.nativeOrder())
        inBuf.asShortBuffer().put(st)
        s.queueInput(inBuf)
        s.queueEndOfStream()
        val out = ShortArray(frames * 2)
        var o = 0
        var guard = 0
        while (!s.isEnded && guard++ < 100000) {
            val b = s.output
            if (!b.hasRemaining()) { if (s.isEnded) break else continue }
            val sb = b.order(ByteOrder.nativeOrder()).asShortBuffer()
            val n = min(sb.remaining(), out.size - o)
            sb.get(out, o, n); o += n
            b.position(b.limit())
        }
        s.reset()
        return out
    }

    fun fit(st: ShortArray, frames: Int): ShortArray = if (st.size == frames * 2) st else st.copyOf(frames * 2)

    /**
     * Renders the stage soundtrack: stereo 48 kHz interleaved, exactly [TimeWarp.stageOutMs] long.
     * [voice] returns the stereo 48 kHz source audio of a span; [bed] is the music+SFX bed in EDIT time
     * (AudioBed.render, edl.outMs long) or null.
     */
    /** v1.12: what the voice chain + master did on the last render (export report). */
    @Volatile var lastReport: String = ""

    fun render(keep: List<Span>, tail: Span?, warp: TimeWarp, voiceGainDb: Float, voice: (Span) -> ShortArray, bed: ShortArray?,
               clipGainDb: FloatArray? = null, studio: Boolean = true): ShortArray {
        val stageSpeed = warp.edlSpeed / warp.factor
        val sf = spanFrames(keep, stageSpeed)
        val mainFrames = sf.sum()
        val tailFrames = tail?.let { framesOf(it.len) } ?: 0
        val total = mainFrames + tailFrames
        // bed in stage time
        val bedSt: ShortArray? = bed?.let { b ->
            if (kotlin.math.abs(warp.factor - 1f) < 1e-3f) fit(b, total)
            else {
                val edlMain = min(b.size / 2, framesOf(warp.edlMainMs))
                val main = stretch(b.copyOfRange(0, edlMain * 2), 1f / warp.factor, mainFrames)
                val t = b.copyOfRange(edlMain * 2, b.size)
                fit(main + t, total)
            }
        }
        val voiceMix = voiceTrack(keep, stageSpeed, sf, voice, clipGainDb)
        val rep = StringBuilder()
        var g = 10f.pow(voiceGainDb / 20f)
        if (studio) {
            try {
                rep.append(VoiceChain.process(voiceMix, RATE))
                val vl = VoiceChain.lufsStereo(voiceMix, RATE)
                if (vl > -60) g = 10.0.pow((Master.TARGET_LUFS - vl) / 20).toFloat().coerceIn(0.05f, 20f)
            } catch (e: Throwable) { rep.append("voice chain skipped: ").append(e.javaClass.simpleName) }
        }
        val mixF = FloatArray(total * 2)
        for (idx in 0 until mixF.size) {
            val v = if (idx < voiceMix.size) voiceMix[idx] * g else 0f   // tail: bed only
            val b = if (bedSt != null && idx < bedSt.size) bedSt[idx].toFloat() else 0f
            mixF[idx] = v + b
        }
        val mix = ShortArray(total * 2)
        if (studio) {
            try {
                rep.append(" | ").append(Master.process(mixF, RATE))
                for (i in mix.indices) mix[i] = mixF[i].toInt().coerceIn(-32768, 32767).toShort()
                lastReport = rep.toString()
                return mix
            } catch (e: Throwable) { rep.append(" | master skipped: ").append(e.javaClass.simpleName) }
        }
        lastReport = rep.toString()
        for (i in mix.indices) mix[i] = (Loud.limit(mixF[i] / 32768f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        return mix
    }

    /**
     * v1.10: the cut voice with a [XFADE_MS] equal-power crossfade at every join. Each span is read [XFADE_MS]/2 past
     * its cut on the joined sides, so the output length (and A/V sync) is exactly the hard-cut length.
     */
    fun voiceTrack(keep: List<Span>, speed: Float, sf: IntArray, voice: (Span) -> ShortArray, clipGainDb: FloatArray? = null): FloatArray {
        val mainFrames = sf.sum()
        val acc = FloatArray(mainFrames * 2)
        val half = XFADE_MS / 2
        var o = 0
        for ((i, k) in keep.withIndex()) {
            val pre = if (i > 0) min(half, k.len / 4) else 0L
            val post = if (i < keep.size - 1) min(half, k.len / 4) else 0L
            val preF = (pre * 48.0 / speed).roundToLong().toInt(); val postF = (post * 48.0 / speed).roundToLong().toInt()
            val n = sf[i] + preF + postF
            val v = stretch(voice(Span(k.s - pre, k.e + post)), speed, n)
            val cg = clipGainDb?.getOrNull(i)?.let { 10f.pow(it / 20f) } ?: 1f
            val start = o - preF
            val fin = 2 * preF; val fout = 2 * postF
            for (f in 0 until n) {
                val idx = start + f
                if (idx < 0 || idx >= mainFrames) continue
                var w = cg
                if (fin > 0 && f < fin) w *= kotlin.math.sin((Math.PI / 2 * (f + 0.5) / fin)).toFloat()
                if (fout > 0 && f >= n - fout) w *= kotlin.math.cos((Math.PI / 2 * (f - (n - fout) + 0.5) / fout)).toFloat()
                acc[idx * 2] += v[f * 2] * w; acc[idx * 2 + 1] += v[f * 2 + 1] * w
            }
            o += sf[i]
        }
        return acc
    }

    private fun mixOne(voice: Float, bed: ShortArray?, idx: Int): Short {
        val b = if (bed != null && idx < bed.size) bed[idx].toFloat() else 0f
        return (Loud.limit((voice + b) / 32768f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
    }
}

/** The source's audio decoded once to a raw file (native rate / channels) so spans can be read without holding it all. */
class SourcePcm(val file: File, val rate: Int, val channels: Int, val startOffsetFrames: Long) {
    val frames: Long get() = file.length() / (2L * channels)

    /** Stereo 48 kHz samples of [span] (source ms). Missing audio reads as silence. */
    fun stereo48k(span: Span): ShortArray {
        val a = max(0L, span.s * rate / 1000 - startOffsetFrames)
        val b = max(a, span.e * rate / 1000 - startOffsetFrames)
        val want = (b - a).toInt()
        val raw = ShortArray(want * channels)
        if (want > 0 && a < frames) {
            RandomAccessFile(file, "r").use { f ->
                val n = min(want.toLong(), frames - a).toInt()
                val bytes = ByteArray(n * channels * 2)
                f.seek(a * channels * 2); f.readFully(bytes)
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(raw, 0, n * channels)
            }
        }
        val st = AudioBed.toStereo48k(raw, rate, channels)
        return AudioMaster.fit(st, AudioMaster.framesOf(span.len))
    }

    companion object {
        /** Streams the first audio track through MediaCodec into [out]. Returns null when the video has no audio. */
        fun decode(ctx: Context, uri: Uri, out: File): SourcePcm? {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(ctx, uri, null)
                var track = -1; var fmt: MediaFormat? = null
                for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break } }
                if (track < 0) return null
                ex.selectTrack(track)
                var rate = fmt!!.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
                codec.configure(fmt, null, null, 0); codec.start()
                val info = MediaCodec.BufferInfo()
                var inDone = false; var outDone = false
                var firstPtsUs = -1L
                out.parentFile?.mkdirs()
                java.io.BufferedOutputStream(java.io.FileOutputStream(out), 1 shl 16).use { os ->
                    var idle = 0
                    while (!outDone && idle < 2000) {
                        if (!inDone) { val ii = codec.dequeueInputBuffer(5000); if (ii >= 0) { val buf = codec.getInputBuffer(ii)!!; val n = ex.readSampleData(buf, 0)
                            if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true } else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() } } }
                        val oi = codec.dequeueOutputBuffer(info, 5000)
                        if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val of = codec.outputFormat; ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT); rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE) }
                        if (oi >= 0) {
                            idle = 0
                            if (info.size > 0) {
                                if (firstPtsUs < 0) firstPtsUs = info.presentationTimeUs
                                val b = codec.getOutputBuffer(oi)!!; val arr = ByteArray(info.size); b.position(info.offset); b.get(arr)
                                if (ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) for (k in 0 until arr.size - 1 step 2) { val t = arr[k]; arr[k] = arr[k + 1]; arr[k + 1] = t }
                                os.write(arr)
                            }
                            codec.releaseOutputBuffer(oi, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                        } else idle++
                    }
                }
                codec.stop(); codec.release()
                // A track that starts late (e.g. 20 ms) is shifted so source time t reads frame t*rate.
                val off = if (firstPtsUs > 0) -(firstPtsUs * rate / 1_000_000) else 0L
                return SourcePcm(out, rate, ch, off)
            } finally { ex.release() }
        }
    }
}

/**
 * Muxes a video-only MP4 (Transformer output, copied sample by sample, rotation kept) with a 16-bit stereo
 * 48 kHz WAV encoded to AAC-LC by MediaCodec. No Media3 audio graph involved.
 */
object Remux {
    fun mux(video: File, wav: File, out: File, maxMs: Long = 0) {
        val (rate, ch, full) = AudioBed.readWav(wav.readBytes())
        val pcm = if (maxMs > 0) full.copyOf(minOf(full.size, (maxMs * rate / 1000).toInt() * ch)) else full
        // ---- encode audio first (AAC 192 kbps), keep packets in memory (~1.4 MB/min)
        val packets = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        val afmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, ch).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var audioOutFmt: MediaFormat? = null
        try {
            enc.configure(afmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); enc.start()
            val info = MediaCodec.BufferInfo()
            var pos = 0; var inDone = false; var outDone = false; var guard = 0
            while (!outDone && guard < 2_000_000) {
                guard++
                if (!inDone) {
                    val ii = enc.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = enc.getInputBuffer(ii)!!; buf.clear()
                        val n = min((buf.capacity() / 2 / ch) * ch, pcm.size - pos)
                        val pts = (pos / ch).toLong() * 1_000_000L / rate
                        if (n <= 0) { enc.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { buf.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, pos, n); pos += n; enc.queueInputBuffer(ii, 0, n * 2, pts, 0) }
                    }
                }
                val oi = enc.dequeueOutputBuffer(info, 5000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) audioOutFmt = enc.outputFormat
                else if (oi >= 0) {
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val b = enc.getOutputBuffer(oi)!!; val arr = ByteArray(info.size); b.position(info.offset); b.get(arr)
                        val ci = MediaCodec.BufferInfo(); ci.set(0, info.size, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                        packets.add(arr to ci)
                    }
                    enc.releaseOutputBuffer(oi, false)
                    if (eos) outDone = true
                }
            }
            check(outDone) { "AAC encoder did not finish" }
        } finally { try { enc.stop() } catch (_: Throwable) {}; enc.release() }
        val af = checkNotNull(audioOutFmt) { "AAC encoder gave no format" }

        // ---- mux
        val ex = MediaExtractor()
        ex.setDataSource(video.absolutePath)
        var vt = -1; var vfmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) { vt = i; vfmt = f; break } }
        check(vt >= 0) { "no video track in stage output" }
        ex.selectTrack(vt)
        out.delete()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            val rot = if (vfmt!!.containsKey(MediaFormat.KEY_ROTATION)) vfmt.getInteger(MediaFormat.KEY_ROTATION) else 0
            if (rot != 0) muxer.setOrientationHint(rot)
            val mv = muxer.addTrack(vfmt)
            val ma = muxer.addTrack(af)
            muxer.start(); started = true
            val cap = if (vfmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) max(vfmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), 1 shl 20) else 4 shl 20
            val vb = ByteBuffer.allocateDirect(cap)
            val vi = MediaCodec.BufferInfo()
            var ai = 0
            while (true) {
                vb.clear()
                val n = ex.readSampleData(vb, 0)
                if (n < 0) break
                val t = ex.sampleTime
                while (ai < packets.size && packets[ai].second.presentationTimeUs <= t) { val (a, inf) = packets[ai++]; muxer.writeSampleData(ma, ByteBuffer.wrap(a), inf) }
                vi.set(0, n, t, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(mv, vb, vi)
                ex.advance()
            }
            while (ai < packets.size) { val (a, inf) = packets[ai++]; muxer.writeSampleData(ma, ByteBuffer.wrap(a), inf) }
        } finally {
            ex.release()
            try { if (started) muxer.stop() } finally { muxer.release() }
        }
    }
}
