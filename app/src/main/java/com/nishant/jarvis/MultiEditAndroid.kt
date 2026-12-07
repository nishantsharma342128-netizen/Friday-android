@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.media.FaceDetector
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** v1.23 per-clip analysis result. */
class ClipAnalysis(val clip: MClip, val frames: List<MFrame>, val audio: MAudio?, val segs: List<MSeg>)

/** Project persistence (on-device): clips, reference, params, his keep/reject/order, last result. */
object MultiStore {
    private var dir: File? = null
    private var loaded = false
    fun init(ctx: Context) { if (dir == null) dir = File(ctx.filesDir, "multi_edit").apply { mkdirs() } }
    fun reinit(ctx: Context) { dir = null; loaded = false; init(ctx) }
    /** Loads the saved project once per process (in-memory state is always saved on change). */
    fun ensureLoaded() { if (!loaded) { load() } }
    private fun f(n: String) = File(dir ?: error("MultiStore.init"), n)

    var clips: List<MClip> = emptyList()
    var ref: MClip? = null
    var params = MParams(type = MType.REEL)
    val rejected = LinkedHashSet<String>()
    var order: List<String> = emptyList()
    var lastOut: String? = null
    var lastOutAt: Long = 0L
    var lastSummary: String = ""

    fun clipJson(c: MClip) = JSONObject().put("id", c.id).put("uri", c.uri).put("name", c.name).put("dur", c.durMs).put("photo", c.photo).put("w", c.w).put("h", c.h)
    fun clipOf(o: JSONObject) = MClip(o.optInt("id"), o.optString("uri"), o.optString("name"), o.optLong("dur"), o.optBoolean("photo"), o.optInt("w"), o.optInt("h"))

    fun paramsJson(p: MParams): JSONObject = JSONObject().put("type", p.type.name).put("target", p.targetMs).put("aspect", p.aspect?.name ?: "").put("max", p.maxScenes)
        .put("slow", p.slowMo).put("pace", p.pace.toDouble()).put("captions", p.captions?.toString() ?: "").put("music", p.music ?: "").put("mi", p.musicIndex)
        .put("tone", p.tone?.name ?: "").put("hd", p.hd).put("hd148", true).put("ref", p.useRef).put("hook", p.hook ?: "").put("sfx", p.sfx?.toString() ?: "")
        .put("trans", p.transitions?.name ?: "").put("fast", p.fast).put("chrono", p.chrono?.toString() ?: "")
    fun paramsOf(o: JSONObject): MParams {
        fun e(k: String) = o.optString(k).takeIf { it.isNotBlank() }
        return MParams(type = try { MType.valueOf(o.optString("type", "REEL")) } catch (_: Exception) { MType.REEL }, targetMs = o.optLong("target"),
            aspect = e("aspect")?.let { a -> MAspect.values().firstOrNull { it.name == a } }, maxScenes = o.optInt("max"), slowMo = o.optBoolean("slow"),
            pace = o.optDouble("pace", 1.0).toFloat(), captions = e("captions")?.toBoolean(), music = e("music"), musicIndex = o.optInt("mi"),
            tone = e("tone")?.let { t -> MTone.values().firstOrNull { it.name == t } }, hd = if (o.has("hd148")) o.optBoolean("hd", true) else true, useRef = o.optBoolean("ref"), hook = e("hook"),
            sfx = e("sfx")?.toBoolean(), transitions = e("trans")?.let { t -> MTrans.values().firstOrNull { it.name == t } }, fast = o.optBoolean("fast"), chrono = e("chrono")?.toBoolean())
    }

    fun save() {
        loaded = true
        try {
            val o = JSONObject().put("clips", JSONArray().apply { clips.forEach { put(clipJson(it)) } }).put("params", paramsJson(params))
                .put("rejected", JSONArray(rejected.toList())).put("order", JSONArray(order)).put("lastOut", lastOut ?: "").put("lastOutAt", lastOutAt).put("summary", lastSummary)
            ref?.let { o.put("ref", clipJson(it)) }
            f("project.json").writeText(o.toString())
        } catch (_: Exception) {}
    }

    fun load() {
        loaded = true
        try {
            val file = f("project.json"); if (!file.exists()) return
            val o = JSONObject(file.readText())
            val a = o.optJSONArray("clips") ?: JSONArray()
            clips = (0 until a.length()).map { clipOf(a.getJSONObject(it)) }
            ref = o.optJSONObject("ref")?.let { clipOf(it) }
            params = paramsOf(o.optJSONObject("params") ?: JSONObject())
            rejected.clear(); o.optJSONArray("rejected")?.let { r -> for (i in 0 until r.length()) rejected.add(r.getString(i)) }
            order = o.optJSONArray("order")?.let { r -> (0 until r.length()).map { r.getString(it) } } ?: emptyList()
            lastOut = o.optString("lastOut").takeIf { it.isNotBlank() }; lastOutAt = o.optLong("lastOutAt"); lastSummary = o.optString("summary")
        } catch (_: Exception) {}
    }

    fun clear() { clips = emptyList(); ref = null; rejected.clear(); order = emptyList(); save() }

    // ---- analysis cache (resumable: a clip already analysed is not decoded again)
    fun cacheKey(c: MClip, fast: Boolean) = Integer.toHexString((c.uri + "|" + c.durMs + "|" + fast).hashCode())
    fun cacheFile(c: MClip, fast: Boolean) = f("cache_${cacheKey(c, fast)}.json")

    fun saveAnalysis(a: ClipAnalysis, fast: Boolean) {
        try {
            val fr = JSONArray()
            for (x in a.frames) fr.put(JSONArray().put(x.tMs).put(x.sharp.toDouble()).put(x.bright.toDouble()).put(x.sat.toDouble()).put(x.warmth.toDouble()).put(x.dhash)
                .put(x.motion.toDouble()).put(x.edgeMotion.toDouble()).put(x.centerMotion.toDouble()).put(x.shiftX.toDouble()).put(x.shiftY.toDouble()).put(x.faces)
                .put(x.hist.joinToString(",") { String.format(java.util.Locale.US, "%.4f", it) }).put(x.textBands.joinToString(",") { String.format(java.util.Locale.US, "%.3f", it) }))
            val o = JSONObject().put("v", 1).put("frames", fr)
            a.audio?.let { au -> o.put("afm", au.frameMs).put("db", au.db.joinToString(",") { it.roundToInt().toString() }).put("sp", au.speech.joinToString("") { if (it) "1" else "0" }) }
            cacheFile(a.clip, fast).writeText(o.toString())
        } catch (_: Exception) {}
    }

    fun loadAnalysis(c: MClip, fast: Boolean): Pair<List<MFrame>, MAudio?>? = try {
        val file = cacheFile(c, fast)
        if (!file.exists()) null else {
            val o = JSONObject(file.readText())
            val fr = o.getJSONArray("frames")
            val frames = (0 until fr.length()).map { i ->
                val r = fr.getJSONArray(i)
                fun fl(k: Int) = r.getDouble(k).toFloat()
                MFrame(r.getLong(0), r.getString(12).split(",").map { it.toFloat() }.toFloatArray(), fl(1), fl(2), fl(3), fl(4), r.getLong(5), fl(6), fl(7), fl(8), fl(9), fl(10),
                    r.getString(13).split(",").filter { it.isNotBlank() }.map { it.toFloat() }.toFloatArray(), r.getInt(11))
            }
            val audio = if (o.has("db")) MAudio(o.getInt("afm"), o.getString("db").split(",").filter { it.isNotBlank() }.map { it.toFloat() }.toFloatArray(),
                o.getString("sp").map { it == '1' }.toBooleanArray()) else null
            frames to audio
        }
    } catch (_: Exception) { null }
}

/** Shared job state (analysis / render), observed by the screen and the notification. */
object MultiJob {
    enum class Phase { IDLE, ANALYZING, READY, RENDERING, DONE, ERROR }
    @Volatile var phase = Phase.IDLE
    @Volatile var progress = 0f
    @Volatile var etaSec = -1
    @Volatile var message = ""
    val cancel = AtomicBoolean(false)
    val analyses = LinkedHashMap<Int, ClipAnalysis>()
    @Volatile var refStyle: MRefStyle? = null
    @Volatile var musicBeats: List<Long> = emptyList()
    @Volatile var musicBpm: Float = 0f
    @Volatile var musicId: String? = null
    @Volatile var edl: MEdl? = null
    @Volatile var output: String? = null
    @Volatile var startedAt = 0L
    /** Holds only the application context (the export is started with ctx.applicationContext). */
    @android.annotation.SuppressLint("StaticFieldLeak") var transformer: Transformer? = null
    private val listeners = ArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    fun listen(l: () -> Unit) { synchronized(listeners) { listeners.add(l) } }
    fun unlisten(l: () -> Unit) { synchronized(listeners) { listeners.remove(l) } }
    fun changed() { main.post { synchronized(listeners) { listeners.toList() }.forEach { try { it() } catch (_: Exception) {} } } }
    fun set(p: Phase, pr: Float, msg: String, eta: Int = -1) { phase = p; progress = pr; message = msg; etaSec = eta; changed() }

    /** All scenes he has not rejected, near-duplicates removed. */
    fun scenes(): List<MSeg> = MScore.dedupe(analyses.values.flatMap { it.segs })
    fun keptScenes(): List<MSeg> = scenes().filter { it.key !in MultiStore.rejected }
}

/** On-device scene analysis: low-res frames (2 fps, 160 px) + 16 kHz audio level, background thread. */
object MultiAnalyzer {
    fun name(ctx: Context, uri: Uri): String = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment ?: "clip"
    } catch (_: Exception) { uri.lastPathSegment ?: "clip" }

    /** Builds an MClip (duration/size) without decoding frames. */
    fun probe(ctx: Context, uri: Uri, id: Int): MClip? {
        val type = try { ctx.contentResolver.getType(uri) ?: "" } catch (_: Exception) { "" }
        val nm = name(ctx, uri)
        if (type.startsWith("image/") || Regex("(?i)\\.(jpe?g|png|webp|heic)$").containsMatchIn(nm)) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            try { ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } } catch (_: Exception) {}
            return MClip(id, uri.toString(), nm, 2_500, true, o.outWidth, o.outHeight)
        }
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            if (d <= 0) null else MClip(id, uri.toString(), nm, d, false, w, h)
        } catch (_: Exception) { null } finally { try { r.release() } catch (_: Exception) {} }
    }

    /** Small thumbnail of a clip at [ms] (for the picker / scene grid). */
    fun thumb(ctx: Context, c: MClip, ms: Long, side: Int = 240): Bitmap? = try {
        if (c.photo) {
            val o = BitmapFactory.Options().apply { inSampleSize = max(1, max(c.w, c.h) / side) }
            ctx.contentResolver.openInputStream(Uri.parse(c.uri))?.use { BitmapFactory.decodeStream(it, null, o) }
        } else frame(ctx, Uri.parse(c.uri), ms, side, false, null)
    } catch (_: Exception) { null }

    private fun frame(ctx: Context, uri: Uri, ms: Long, side: Int, fast: Boolean, r0: MediaMetadataRetriever?): Bitmap? {
        val r = r0 ?: MediaMetadataRetriever().apply { setDataSource(ctx, uri) }
        try {
            val opt = if (fast) MediaMetadataRetriever.OPTION_CLOSEST_SYNC else MediaMetadataRetriever.OPTION_CLOSEST
            val b = if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, opt, side, side) else r.getFrameAtTime(ms * 1000, opt)
            return b
        } finally { if (r0 == null) try { r.release() } catch (_: Exception) {} }
    }

    private fun faces(b: Bitmap): Int = try {
        var w = b.width; if (w % 2 == 1) w--
        val small = Bitmap.createScaledBitmap(b, w, b.height, true).copy(Bitmap.Config.RGB_565, false)
        val arr = arrayOfNulls<FaceDetector.Face>(3)
        FaceDetector(small.width, small.height, 3).findFaces(small, arr)
    } catch (_: Throwable) { 0 }

    /** Analyses one clip (blocking, worker thread). [progress] 0..1 for this clip. */
    fun analyze(ctx: Context, c: MClip, fast: Boolean, cancel: AtomicBoolean, progress: (Float) -> Unit): ClipAnalysis {
        MultiStore.loadAnalysis(c, fast)?.let { (fr, au) -> progress(1f); return ClipAnalysis(c, fr, au, segsOf(c, fr, au)) }
        val side = if (fast) MultiEdit.FAST_SIDE else MultiEdit.SIDE
        val frames = ArrayList<MFrame>()
        if (c.photo) {
            val b = thumb(ctx, c, 0, 320)
            if (b != null) {
                val s = Bitmap.createScaledBitmap(b, side, max(8, side * b.height / max(1, b.width)), true)
                val px = IntArray(s.width * s.height); s.getPixels(px, 0, s.width, 0, 0, s.width, s.height)
                frames.add(MFeatures.of(0, s.width, s.height, px, null, faces(b)))
            }
            val a = ClipAnalysis(c, frames, null, segsOf(c, frames, null)); MultiStore.saveAnalysis(a, fast); progress(1f); return a
        }
        val uri = Uri.parse(c.uri)
        val fps = if (fast) MultiEdit.FAST_FPS else MultiEdit.FPS
        val step = (1000 / fps).toLong()
        val count = (c.durMs / step).toInt().coerceAtLeast(1).let { if (fast) min(it, 90) else min(it, 1200) }
        val stepMs = c.durMs / count
        val h = if (c.w > 0 && c.h > 0) max(8, side * c.h / c.w) else side * 16 / 9
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            var prev: IntArray? = null
            val faceEvery = if (fast) 4 else 4    // one face check every ~2 s (normal) / ~4 s (fast)
            for (i in 0 until count) {
                if (cancel.get()) throw InterruptedException("cancel")
                val t = i * stepMs + stepMs / 2
                val b = try { frame(ctx, uri, t, max(side * 2, 320), fast, r) } catch (_: Exception) { null } ?: continue
                val s = Bitmap.createScaledBitmap(b, side, h, true)
                val px = IntArray(side * h); s.getPixels(px, 0, side, 0, 0, side, h)
                val fc = if (i % faceEvery == 0) faces(b) else frames.lastOrNull()?.faces ?: 0
                frames.add(MFeatures.of(t, side, h, px, prev, fc))
                prev = px
                if (s !== b) s.recycle(); b.recycle()
                progress(0.85f * (i + 1) / count)
            }
        } finally { try { r.release() } catch (_: Exception) {} }
        val audio = try {
            if (c.durMs > 20 * 60_000L) null else {
                val pcm = AutoEditEngine.decodeMono16k(ctx, uri, c.durMs) { progress(0.85f + 0.15f * it) }
                if (pcm.isEmpty()) null else MAudio.of(pcm, 16000, 50)
            }
        } catch (_: Exception) { null }
        val a = ClipAnalysis(c, frames, audio, segsOf(c, frames, audio))
        MultiStore.saveAnalysis(a, fast)
        progress(1f)
        return a
    }

    fun segsOf(c: MClip, fr: List<MFrame>, au: MAudio?) = MScore.segments(c.id, fr, au, c.durMs, photo = c.photo)

    /** Reference style (frames + its own audio's beat); style only — its footage is never used. */
    fun reference(ctx: Context, c: MClip, cancel: AtomicBoolean, progress: (Float) -> Unit): MRefStyle {
        val a = analyze(ctx, c, false, cancel) { progress(it * 0.8f) }
        var bpm = 0f; var beats = emptyList<Long>()
        try {
            val (rate, ch, raw) = ProEngine.decodePcm(ctx, Uri.parse(c.uri), min(c.durMs, 90_000))
            val mono = mono(raw, ch)
            if (mono.isNotEmpty()) { val r = MBeats.detect(mono, rate); if (r.strength > 0.05f) { bpm = r.bpm; beats = r.beats } }
        } catch (_: Exception) {}
        progress(1f)
        return MRefExtract.extract(a.frames, if (a.frames.size > 1) 1000f / max(1L, a.frames[1].tMs - a.frames[0].tMs) else 2f, c.w, c.h, c.durMs, beats, bpm, a.audio)
    }

    fun mono(raw: ShortArray, ch: Int): ShortArray = if (ch <= 1) raw else ShortArray(raw.size / ch) { i -> var s = 0; for (k in 0 until ch) s += raw[i * ch + k]; (s / ch).toShort() }

    /** Beat grid of the chosen music (bundled loop or his own file), extended over [totalMs]. */
    fun musicBeats(ctx: Context, music: String?, totalMs: Long): Pair<Float, List<Long>> {
        val u = AutoEditEngine.musicUri(music) ?: return 0f to emptyList()
        return try {
            val (rate, ch, raw) = ProEngine.decodePcm(ctx, u, 60_000)
            val r = MBeats.detect(mono(raw, ch), rate)
            if (r.beats.size < 4) 0f to emptyList() else r.bpm to MBeats.extend(r.beats, r.bpm, totalMs + 2_000)
        } catch (_: Exception) { 0f to emptyList() }
    }
}

/** Renders an [MEdl] with the app's existing Media3 Transformer path + a premixed WAV soundtrack (voice + ducked music + SFX). */
object MultiRender {
    interface Cb { fun onProgress(p: Float, etaSec: Int); fun onDone(out: File); fun onError(msg: String) }

    /**
     * Soundtrack (worker thread): kept source audio, music bed ducked under speech, event SFX → stereo 48 kHz WAV.
     * Memory-lean for the M06: voice is one mono 16-bit track, the mix is streamed to the file in chunks.
     */
    fun soundtrack(ctx: Context, clips: List<MClip>, edl: MEdl, work: File): File {
        val frames = AudioMaster.framesOf(edl.outMs)
        val voice = ShortArray(frames)
        val pcms = HashMap<Int, SourcePcm?>()
        for (s in edl.shots) {
            if (!s.sourceAudio || s.photo) continue
            val c = clips.firstOrNull { it.id == s.clip } ?: continue
            val src = pcms.getOrPut(c.id) { try { SourcePcm.decode(ctx, Uri.parse(c.uri), File(work, "src_${c.id}.pcm")) } catch (_: Exception) { null } } ?: continue
            val st = src.stereo48k(Span(s.srcS, s.srcE))
            val o = AudioMaster.framesOf(s.outS); val n = min(st.size / 2, AudioMaster.framesOf(s.outLen))
            val fade = min(n / 2, 48 * 15)
            for (k in 0 until n) {
                val i = o + k; if (i >= frames) break
                val g = when { k < fade -> k / fade.toFloat(); k > n - fade -> (n - k) / fade.toFloat(); else -> 1f }
                voice[i] = ((st[2 * k] + st[2 * k + 1]) * 0.5f * g + voice[i]).toInt().coerceIn(-32768, 32767).toShort()
            }
        }
        pcms.values.forEach { it?.file?.delete() }
        val hasVoice = voice.any { abs(it.toInt()) > 100 }
        val vg = if (hasVoice) 10f.pow(Loud.voiceGainDb(Loud.lufs(voice, 48000)).coerceIn(-12f, 18f) / 20f) else 1f
        val db = Silence.frameDb(voice, 48000, 20)
        var music: ShortArray? = null; var mg = 0f
        AutoEditEngine.musicUri(edl.music)?.let { mu ->
            try {
                val (r, ch, s) = ProEngine.decodePcm(ctx, mu, 90_000)
                if (s.isNotEmpty()) {
                    val m = AudioBed.toStereo48k(s, r, ch); music = m
                    val lufs = Loud.lufs(ShortArray(m.size / 2) { ((m[2 * it] + m[2 * it + 1]) / 2).toShort() }, 48000)
                    mg = if (edl.duck && hasVoice) AudioBed.musicGain(lufs, 1f) else 10f.pow((edl.musicDb - lufs) / 20f)
                }
            } catch (_: Exception) {}
        }
        val env = if (edl.duck && hasVoice) Ducking.envelope(db, 20, AudioBed.MUSIC_OPEN_DB, 0f, edl.outMs) else Ducking.envelope(FloatArray(0), 20, 0f, 0f, edl.outMs)
        val sfx = if (edl.sfx.isEmpty()) emptyMap() else Sfx.NAMES.associateWith { n -> ctx.assets.open("sfx/$n.wav").use { it.readBytes() }.let { AudioBed.readWav(it) }.let { (r, ch, s) -> AudioBed.toStereo48k(s, r, ch).let { st -> ShortArray(st.size / 2) { k -> st[2 * k] } } } }
        val wav = File(work, "multi_bed.wav")
        streamMix(wav, frames, voice, vg, music, mg, env, sfx, edl.sfx)
        return wav
    }

    /** Streams voice*gain + looped music*envelope + SFX cues (stereo 16-bit 48 kHz) to [out]. Pure JVM (used by tests). */
    fun streamMix(out: File, frames: Int, voice: ShortArray, vg: Float, music: ShortArray?, mg: Float, env: FloatArray, sfx: Map<String, ShortArray>, cues: List<SfxCue>) {
        val rate = AudioBed.RATE
        java.io.BufferedOutputStream(java.io.FileOutputStream(out), 1 shl 16).use { os ->
            val data = frames * 4
            fun i32(v: Int) { os.write(v and 255); os.write(v shr 8 and 255); os.write(v shr 16 and 255); os.write(v shr 24 and 255) }
            fun i16(v: Int) { os.write(v and 255); os.write(v shr 8 and 255) }
            os.write("RIFF".toByteArray()); i32(36 + data); os.write("WAVEfmt ".toByteArray()); i32(16); i16(1); i16(2); i32(rate); i32(rate * 4); i16(4); i16(16)
            os.write("data".toByteArray()); i32(data)
            val chunk = 4096
            val buf = ByteArray(chunk * 4)
            val mf = if (music != null && music.size >= 4) music.size / 2 else 0
            val gains = cues.map { 10f.pow(it.gainDb / 20f) }
            val starts = cues.map { (it.t * rate / 1000).toInt() }
            var f0 = 0
            while (f0 < frames) {
                val n = min(chunk, frames - f0)
                val l = FloatArray(n); val r = FloatArray(n)
                for (k in 0 until n) {
                    val i = f0 + k
                    val v = voice[i] / 32768f * vg; l[k] = v; r[k] = v
                    if (mf > 0) { val e = env[min(env.size - 1, i / (rate / 50))] * mg; val j = (i % mf) * 2; l[k] += music!![j] / 32768f * e; r[k] += music[j + 1] / 32768f * e }
                }
                for ((ci, c) in cues.withIndex()) {
                    val s = sfx[c.name] ?: continue
                    val a = starts[ci]; if (a >= f0 + n || a + s.size <= f0) continue
                    for (k in max(0, a - f0) until min(n, a + s.size - f0)) { val v = s[f0 + k - a] / 32768f * gains[ci]; l[k] += v; r[k] += v }
                }
                for (k in 0 until n) {
                    val a = (Loud.limit(l[k]) * 32767f).toInt().coerceIn(-32768, 32767); val b = (Loud.limit(r[k]) * 32767f).toInt().coerceIn(-32768, 32767)
                    buf[4 * k] = (a and 255).toByte(); buf[4 * k + 1] = (a shr 8 and 255).toByte(); buf[4 * k + 2] = (b and 255).toByte(); buf[4 * k + 3] = (b shr 8 and 255).toByte()
                }
                os.write(buf, 0, n * 4)
                f0 += n
            }
        }
    }

    /** 16 kHz mono of the kept speech in output time (for captions). */
    fun voice16k(wav: File): ShortArray {
        val (rate, ch, s) = AudioBed.readWav(wav.readBytes())
        val m = MultiAnalyzer.mono(s, ch); val step = rate / 16000f
        return ShortArray((m.size / step).toInt()) { m[(it * step).toInt().coerceAtMost(m.size - 1)] }
    }

    /** Caption cues from transcript words (Gemini if a key exists, else the phone's own recogniser). */
    fun captions(ctx: Context, edl: MEdl, wav: File, why: (String) -> Unit): List<MText> {
        if (!edl.captions) return emptyList()
        return try {
            val pcm = voice16k(wav)
            val plan: AiPlan? = if (Prefs.apiKey.isNotBlank() && pcm.size <= 16000 * 240) try { FridayAi.plan(FridayAi.wav(pcm)) } catch (e: Exception) { why("Gemini captions fail: ${e.message?.take(40)}"); null } else null
            val p2 = plan ?: run {
                val spans = Silence.speech(Silence.frameDb(pcm, 16000), Silence.Opts(), pcm.size / 16L)
                OfflineCaptions.transcribe(ctx, pcm, spans, why) {}?.let { FridayAi.parsePlan(it) }
            }
            val words = p2?.words.orEmpty()
            if (words.isEmpty()) { why("captions: shabd nahi mile"); return emptyList() }
            words.chunked(3).map { g -> MText(g.first().s, max(g.last().e, g.first().s + 400), g.joinToString(" ") { it.text }, MPlan.CAPTION_Y, kind = "caption") }
        } catch (e: Exception) { why("captions skip: ${e.javaClass.simpleName}"); emptyList() }
    }

    /** Camera per output time: punch zooms, zoom/whip transitions, slow push-in on photos. */
    class Camera(private val edl: MEdl) : MatrixTransformation {
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            val t = presentationTimeUs / 1000
            val i = edl.shotAt(t); val s = edl.shots.getOrNull(i) ?: return Matrix()
            val local = t - s.outS
            var scale = s.zoom; var tx = 0f
            if (s.zoom > 1f) scale = 1f + (s.zoom - 1f) * min(1f, local / 180f)
            if (s.photo) scale *= 1f + 0.08f * (local.toFloat() / max(1L, s.outLen))
            when (s.transIn) {
                MTrans.ZOOM -> if (local < 320) scale *= 1f + 0.25f * (1f - local / 320f)
                MTrans.WHIP -> if (local < 220) tx = 0.7f * (1f - local / 220f)
                else -> {}
            }
            return Matrix().apply { postScale(scale, scale); postTranslate(tx, 0f) }
        }
    }

    /** Fades, flashes, the before/after wipe, hook / meme / label / caption text. Drawn at output size. */
    class Overlay(private val edl: MEdl, private val texts: List<MText>, w: Int, h: Int, private val freeze: Map<Int, Bitmap>) : BitmapOverlay() {
        private val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        private val c = Canvas(bmp)
        private var lastKey = ""
        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val t = presentationTimeUs / 1000
            val key = MultiPaint.key(edl, texts, t)
            if (key != lastKey) { c.drawColor(0, PorterDuff.Mode.CLEAR); MultiPaint.draw(c, bmp.width, bmp.height, edl, texts, t, freeze); lastKey = key }
            return bmp
        }
    }

    fun toneEffects(t: MTone): List<Effect> = when (t) {
        MTone.WARM -> listOf(RgbAdjustment.Builder().setRedScale(1.07f).setBlueScale(0.92f).build())
        MTone.COOL -> listOf(RgbAdjustment.Builder().setRedScale(0.93f).setBlueScale(1.08f).build())
        MTone.VIVID -> listOf(HslAdjustment.Builder().adjustSaturation(25f).build())
        MTone.BW -> listOf(RgbFilter.createGrayscaleFilter())
        MTone.MOODY -> listOf(HslAdjustment.Builder().adjustSaturation(-15f).adjustLightness(-6f).build(), RgbAdjustment.Builder().setBlueScale(1.04f).build())
        MTone.NONE -> emptyList()
    }

    fun freezeFrames(ctx: Context, clips: List<MClip>, edl: MEdl, w: Int, h: Int): Map<Int, Bitmap> {
        val out = HashMap<Int, Bitmap>()
        for ((i, s) in edl.shots.withIndex()) {
            if (s.transIn != MTrans.WIPE || i == 0) continue
            val p = edl.shots[i - 1]; val c = clips.firstOrNull { it.id == p.clip } ?: continue
            val b = MultiAnalyzer.thumb(ctx, c, max(p.srcS, p.srcE - 80), max(w, h)) ?: continue
            out[i] = MultiPaint.cover(b, w, h)
        }
        return out
    }

    fun bitrate(w: Int, h: Int) = if (max(w, h) >= 1800) 8_000_000 else 4_500_000

    /** Main thread. Returns the Transformer (cancel()). */
    /** Fallback plan after an encoder/effect error: same shots, speed 1 (slow-mo shots get real-time footage of the same length), 720p. */
    fun compatible(edl: MEdl, clips: List<MClip>): MEdl {
        val shots = edl.shots.map { s ->
            if (s.speed == 1f || s.photo) s else {
                val dur = clips.firstOrNull { it.id == s.clip }?.durMs ?: s.srcE
                val e = min(dur, s.srcS + s.outLen); s.copy(speed = 1f, srcE = e, fixedOut = s.outLen)
            }
        }
        return edl.copy(shots = MPlan.retime(shots), hd = false)
    }

    fun export(ctx: Context, clips: List<MClip>, edl: MEdl, texts: List<MText>, wav: File?, freeze: Map<Int, Bitmap>, out: File, cb: Cb, plain: Boolean = false): Transformer {
        val (w, h) = edl.size
        val items = ArrayList<EditedMediaItem>()
        for (s in edl.shots) {
            val c = clips.first { it.id == s.clip }
            val b = if (s.photo) {
                EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.parse(c.uri)).setImageDurationMs(s.outLen).build()).setFrameRate(30)
            } else {
                val mi = MediaItem.Builder().setUri(Uri.parse(c.uri)).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.srcS).setEndPositionMs(s.srcE).build()).build()
                EditedMediaItem.Builder(mi).setRemoveAudio(true).also { if (s.speed != 1f) it.setEffects(Effects(emptyList(), listOf<Effect>(androidx.media3.effect.SpeedChangeEffect(s.speed)))) }
            }
            items.add(b.build())
        }
        val seqs = ArrayList<EditedMediaItemSequence>()
        seqs.add(EditedMediaItemSequence.Builder(items).build())
        if (wav != null) seqs.add(EditedMediaItemSequence.Builder(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(wav))).setRemoveVideo(true).build()).build())
        val fx = ArrayList<Effect>()
        fx.add(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
        if (!plain) {
            fx.addAll(toneEffects(edl.tone))
            if (edl.shots.any { it.zoom > 1f || it.photo || it.transIn == MTrans.ZOOM || it.transIn == MTrans.WHIP }) fx.add(Camera(edl))
            if (texts.isNotEmpty() || edl.shots.any { it.transIn in setOf(MTrans.FADE, MTrans.FLASH, MTrans.WIPE) }) fx.add(OverlayEffect(ImmutableList.of<TextureOverlay>(Overlay(edl, texts, w, h, freeze))))
        }
        val comp = Composition.Builder(seqs).setEffects(Effects(emptyList(), fx)).build()
        val started = System.currentTimeMillis()
        val handler = Handler(Looper.getMainLooper())
        var done = false
        fun fail(m: String) { if (!done) { done = true; cb.onError(m) } }
        val tf = Transformer.Builder(ctx)
            .setMaxDelayBetweenMuxerSamplesMs(C.TIME_UNSET)
            .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setEnableFallback(true).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate(w, h)).build()).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (!done) { done = true; cb.onDone(out) } }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    fail(ExportSupport.diagnostic("${exportException.errorCodeName}(${exportException.errorCode})", exportException))
                }
            }).build()
        out.parentFile?.mkdirs(); out.delete()
        tf.start(comp, out.absolutePath)
        val holder = ProgressHolder()
        var lastLen = -1L; var lastChange = System.currentTimeMillis()
        handler.post(object : Runnable {
            override fun run() {
                if (done) return
                val now = System.currentTimeMillis()
                val len = out.length(); if (len != lastLen) { lastLen = len; lastChange = now }
                val pr = if (tf.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) { lastChange = now; holder.progress / 100f }
                    else ((len.toFloat() / ((bitrate(w, h) + 192_000L) / 8 * max(1L, edl.outMs) / 1000)).coerceIn(0f, 0.97f))
                val el = (now - started) / 1000f
                cb.onProgress(pr, if (pr > 0.04f) (el / pr * (1 - pr)).toInt() else -1)
                if (now - lastChange > 180_000L) { try { tf.cancel() } catch (_: Throwable) {}; fail("STALL_NO_PROGRESS 180s"); return }
                handler.postDelayed(this, 500)
            }
        })
        return tf
    }

    /** Copies the result to Movies/JARVIS (MediaStore on Android 10+). */
    fun publish(ctx: Context, f: File, name: String): Uri? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Friday"); put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)
            if (uri != null) {
                ctx.contentResolver.openOutputStream(uri)?.use { os -> f.inputStream().use { it.copyTo(os) } }
                cv.clear(); cv.put(MediaStore.Video.Media.IS_PENDING, 0); ctx.contentResolver.update(uri, cv, null, null)
            }
            uri
        } else AutoEditEngine.publish(ctx, f, name)
    } catch (_: Exception) { null }

    /** Self-check "Editor test": a 3 s sample from two bundled pictures + music through the same multi-clip path. */
    fun selfTest(ctx: Context, done: (Boolean, String) -> Unit): Transformer? {
        val dir = File(ctx.cacheDir, "multi_edit/selftest").apply { mkdirs() }
        return try {
            val names = (ctx.assets.list("channels") ?: emptyArray()).filter { it.endsWith(".jpg") || it.endsWith(".png") }.take(2)
            if (names.isEmpty()) { done(false, "test picture missing"); return null }
            val clips = names.mapIndexed { i, n ->
                val f = File(dir, "p$i.jpg"); ctx.assets.open("channels/$n").use { inp -> f.outputStream().use { inp.copyTo(it) } }
                MClip(i, Uri.fromFile(f).toString(), n, 1_500, true, 512, 512)
            }
            val shots = MPlan.retime(clips.mapIndexed { i, c -> MShot(c.id, 0, 1_500, 1f, 0, 0, if (i == 0) MTrans.CUT else MTrans.FADE, 1f, null, false, true) })
            val edl = MEdl(MType.MONTAGE, shots, 3_000, MAspect.P9_16, false, "loop_upbeat", -16f, false, emptyList(),
                listOf(MText(0, 3_000, "Friday EDITOR TEST", MPlan.HOOK_Y, big = true)), listOf(SfxCue(1_400, "whoosh", -10f)), MTone.NONE, false, emptyList())
            val t0 = System.currentTimeMillis()
            val wav = soundtrack(ctx, clips, edl, dir)
            val out = File(dir, "editor_test.mp4")
            export(ctx, clips, edl, edl.texts, wav, emptyMap(), out, object : Cb {
                override fun onProgress(p: Float, etaSec: Int) {}
                override fun onDone(out: File) {
                    val r = MediaMetadataRetriever()
                    val d = try { r.setDataSource(out.absolutePath); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } catch (_: Exception) { 0L } finally { try { r.release() } catch (_: Exception) {} }
                    val ok = out.length() > 10_000 && d in 2_000..4_500
                    done(ok, if (ok) "3s sample bana (${out.length() / 1024} KB, ${(System.currentTimeMillis() - t0) / 1000}s mein)" else "file adhuri: ${out.length() / 1024} KB, ${d}ms")
                }
                override fun onError(msg: String) { done(false, msg.take(160)) }
            })
        } catch (e: Throwable) { done(false, ExportSupport.diagnostic("SELFTEST", e)); null }
    }
}

/** Overlay painter (pure Canvas, also used by the Robolectric renders + the box harness preview). */
object MultiPaint {
    fun key(edl: MEdl, texts: List<MText>, t: Long): String {
        val i = edl.shotAt(t); val s = edl.shots.getOrNull(i)
        val local = if (s == null) 0 else t - s.outS
        val tr = if (s != null && local < 400 && s.transIn != MTrans.CUT) "${s.transIn}${local / 33}" else ""
        val out = if (s != null && i + 1 < edl.shots.size && edl.shots[i + 1].transIn == MTrans.FADE && s.outE - t < 250) "fo${(s.outE - t) / 33}" else ""
        val tx = texts.filter { t >= it.s && t < it.e }.joinToString("|") { it.text + if (it.big && t - it.s < 300) (t - it.s) / 50 else "" }
        return "$i/$tr/$out/$tx"
    }

    fun cover(b: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        val sc = max(w / b.width.toFloat(), h / b.height.toFloat())
        val m = Matrix().apply { postScale(sc, sc); postTranslate((w - b.width * sc) / 2, (h - b.height * sc) / 2) }
        c.drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG)); return out
    }

    private val ORANGE = Color.parseColor("#FA963D"); private val YELLOW = Color.parseColor("#FCC565"); private val TEAL = Color.parseColor("#0A343F")

    fun draw(c: Canvas, w: Int, h: Int, edl: MEdl, texts: List<MText>, t: Long, freeze: Map<Int, Bitmap>) {
        val i = edl.shotAt(t); val s = edl.shots.getOrNull(i)
        if (s != null) {
            val local = t - s.outS
            when (s.transIn) {
                MTrans.FADE -> if (local < 250) c.drawColor(Color.argb(((1f - local / 250f) * 255).toInt().coerceIn(0, 255), 0, 0, 0))
                MTrans.FLASH -> if (local < 160) c.drawColor(Color.argb(((1f - local / 160f) * 230).toInt().coerceIn(0, 255), 255, 255, 255))
                MTrans.WIPE -> freeze[i]?.let { fb ->
                    val wipeMs = 600f; val p = (local / wipeMs).coerceIn(0f, 1f)
                    if (p < 1f) {
                        val x = (w * p).toInt()
                        c.save(); c.clipRect(x, 0, w, h); c.drawBitmap(fb, 0f, 0f, null); c.restore()
                        c.drawRect(x - 4f, 0f, x + 4f, h.toFloat(), Paint().apply { color = ORANGE })
                    } else if (local < wipeMs + 1800) {
                        // split: BEFORE (freeze) on the left half, AFTER playing on the right half
                        c.save(); c.clipRect(0, 0, w / 2, h); c.drawBitmap(fb, -w / 4f, 0f, null); c.restore()
                        c.drawRect(w / 2f - 3, 0f, w / 2f + 3, h.toFloat(), Paint().apply { color = ORANGE })
                    }
                    Unit
                }
                else -> {}
            }
            // fade out into the next shot's fade-in
            if (i + 1 < edl.shots.size && edl.shots[i + 1].transIn == MTrans.FADE && s.outE - t < 250) c.drawColor(Color.argb(((1f - (s.outE - t) / 250f) * 255).toInt().coerceIn(0, 255), 0, 0, 0))
        }
        // before/after split phase: BEFORE on the left half, AFTER on the right half
        val split = s != null && s.transIn == MTrans.WIPE && freeze[i] != null && t - s.outS in 600 until 2400
        for (x in texts) if (t >= x.s && t < x.e) {
            if (split && x.kind == "label") { text(c, w, h, x.copy(text = "BEFORE"), t, w / 4f); text(c, w, h, x, t, w * 0.75f) }
            else text(c, w, h, x, t)
        }
    }

    private fun text(c: Canvas, w: Int, h: Int, x: MText, t: Long, cx: Float = w / 2f) {
        val big = x.big
        val size = (if (big) 0.085f else 0.075f) * min(w, h) * (if (h > w) 1f else 0.8f)
        val pop = if (big) (0.7f + 0.3f * min(1f, (t - x.s) / 200f)) else 1f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * pop; typeface = android.graphics.Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
            color = when (x.kind) { "caption" -> YELLOW; "label" -> Color.WHITE; else -> Color.WHITE } }
        val lines = wrap(x.text, p, if (cx != w / 2f) w * 0.45f else w * 0.86f)
        val lh = p.textSize * 1.15f
        val y0 = h * x.y - (lines.size - 1) * lh / 2
        for ((k, ln) in lines.withIndex()) {
            val y = y0 + k * lh
            if (x.kind == "label" || x.kind == "hook") {
                val tw = p.measureText(ln)
                c.drawRoundRect(RectF(cx - tw / 2 - size * 0.4f, y - p.textSize * 0.95f, cx + tw / 2 + size * 0.4f, y + p.textSize * 0.3f), size * 0.25f, size * 0.25f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (x.kind == "label") ORANGE else TEAL; alpha = 230 })
            }
            val st = Paint(p).apply { style = Paint.Style.STROKE; strokeWidth = p.textSize * 0.14f; color = Color.BLACK; strokeJoin = Paint.Join.ROUND }
            c.drawText(ln, cx, y, st); c.drawText(ln, cx, y, p)
        }
    }

    private fun wrap(s: String, p: Paint, maxW: Float): List<String> {
        val out = ArrayList<String>(); var cur = ""
        for (word in s.split(" ")) { val tr = if (cur.isEmpty()) word else "$cur $word"; if (p.measureText(tr) > maxW && cur.isNotEmpty()) { out.add(cur); cur = word } else cur = tr }
        if (cur.isNotEmpty()) out.add(cur); return out.take(3)
    }
}

/** Foreground service: keeps analysis / render alive with a progress notification + Cancel (mediaProcessing on 15+, dataSync below). */
class MultiEditService : Service() {
    companion object {
        private const val CH = "friday_multi"
        private const val ID = 4511
        private const val ID_DONE = 4512
        private var wake: PowerManager.WakeLock? = null
        @Volatile var running = false

        fun start(ctx: Context, msg: String) {
            val i = Intent(ctx, MultiEditService::class.java).putExtra("msg", msg)
            try { ctx.startForegroundService(i) } catch (_: Throwable) {}
            if (wake?.isHeld != true) try {
                wake = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:multiedit").apply { setReferenceCounted(false); acquire(2 * 60 * 60 * 1000L) }
            } catch (_: Throwable) {}
        }
        fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, MultiEditService::class.java)) } catch (_: Throwable) {}; try { if (wake?.isHeld == true) wake?.release() } catch (_: Throwable) {}; wake = null }

        private fun channel(ctx: Context) {
            ctx.getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(CH, "Friday multi-clip editor", NotificationManager.IMPORTANCE_LOW))
        }
        private fun builder(ctx: Context): Notification.Builder { channel(ctx); return Notification.Builder(ctx, CH) }
        private fun openPi(ctx: Context) = PendingIntent.getActivity(ctx, 41, Intent(ctx, MultiEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun progress(ctx: Context, title: String, pct: Int, eta: Int): Notification {
            val cancel = PendingIntent.getService(ctx, 42, Intent(ctx, MultiEditService::class.java).setAction("cancel"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            @Suppress("DEPRECATION")
            return builder(ctx).setSmallIcon(android.R.drawable.ic_menu_slideshow).setContentTitle(title)
                .setContentText("$pct%" + if (eta > 0) " · ${MultiEstimate.hinglish(eta)} baaki" else "").setProgress(100, pct, pct <= 0)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openPi(ctx)).addAction(Notification.Action.Builder(null, "Cancel", cancel).build()).build()
        }

        fun update(ctx: Context, title: String, pct: Int, eta: Int) { if (running) try { ctx.getSystemService(NotificationManager::class.java)?.notify(ID, progress(ctx, title, pct, eta)) } catch (_: Throwable) {} }

        fun finished(ctx: Context, ok: Boolean, msg: String, output: String?) {
            stop(ctx)
            try {
                val b = builder(ctx).setSmallIcon(android.R.drawable.ic_menu_slideshow).setContentTitle(if (ok) "Friday: video ready ✅" else "Friday: edit ruk gaya").setContentText(msg).setAutoCancel(true).setContentIntent(openPi(ctx))
                if (ok && output != null) {
                    val send = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, Uri.parse(output)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    @Suppress("DEPRECATION") b.addAction(Notification.Action.Builder(null, "Share", PendingIntent.getActivity(ctx, 43, send, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build())
                }
                ctx.getSystemService(NotificationManager::class.java)?.notify(ID_DONE, b.build())
            } catch (_: Throwable) {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "cancel") { MultiFlow.cancel(this); return START_NOT_STICKY }
        val n = progress(this, intent?.getStringExtra("msg") ?: "FRIDAY kaam kar rahi hai…", 0, -1)
        try {
            if (Build.VERSION.SDK_INT >= 35) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            else if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, n)
            running = true
        } catch (_: Throwable) { running = false }
        return START_NOT_STICKY
    }
    override fun onDestroy() { running = false; super.onDestroy() }
}

/** The whole flow: analyse (resumable) → plan → render → publish. Called by the screen and by voice. */
object MultiFlow {
    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null

    fun busy() = MultiJob.phase == MultiJob.Phase.ANALYZING || MultiJob.phase == MultiJob.Phase.RENDERING

    fun cancel(ctx: Context) {
        MultiJob.cancel.set(true)
        try { MultiJob.transformer?.cancel() } catch (_: Throwable) {}
        MultiJob.transformer = null
        MultiEditService.stop(ctx)
        MultiJob.set(if (MultiJob.analyses.isNotEmpty()) MultiJob.Phase.READY else MultiJob.Phase.IDLE, 0f, "Cancel kar diya. Jo clips analyse ho chuke, wo yaad hain — dobara dabao to wahi se shuru.")
    }

    /** Analyses every clip not yet analysed (+ the reference). [then] runs on the main thread when done. */
    fun analyze(ctx: Context, then: (() -> Unit)? = null) {
        if (busy()) return
        val app = ctx.applicationContext
        val clips = MultiStore.clips; val ref = MultiStore.ref; val fast = MultiStore.params.fast
        if (clips.isEmpty()) { MultiJob.set(MultiJob.Phase.IDLE, 0f, "Pehle videos chuno (max ${MultiEdit.MAX_CLIPS})"); return }
        MultiJob.cancel.set(false)
        MultiJob.analyses.keys.retainAll(clips.map { it.id }.toSet())
        MultiJob.startedAt = System.currentTimeMillis()
        MultiJob.set(MultiJob.Phase.ANALYZING, 0f, "Scenes dekh rahi hoon…")
        MultiEditService.start(app, "Friday: scenes dekh rahi hai")
        worker = Thread {
            try {
                val todo = clips.filter { it.id !in MultiJob.analyses }
                val weights = todo.map { if (it.photo) 500L else it.durMs } + (if (ref != null && MultiJob.refStyle == null) listOf(ref.durMs) else emptyList())
                val total = max(1L, weights.sum()); var doneW = 0L
                for ((k, c) in todo.withIndex()) {
                    val w = weights[k]
                    val a = MultiAnalyzer.analyze(app, c, fast, MultiJob.cancel) { p ->
                        val pr = (doneW + w * p) / total
                        val el = (System.currentTimeMillis() - MultiJob.startedAt) / 1000f
                        val eta = if (pr > 0.03f) (el / pr * (1 - pr)).toInt() else -1
                        MultiJob.progress = pr; MultiJob.etaSec = eta; MultiJob.message = "Clip ${k + 1}/${todo.size}: ${c.name.take(24)}"
                        MultiJob.changed(); MultiEditService.update(app, "Friday: scenes dekh rahi hai", (pr * 100).toInt(), eta)
                    }
                    MultiJob.analyses[c.id] = a; doneW += w
                }
                if (ref != null && MultiJob.refStyle == null) {
                    MultiJob.message = "Reference ka style naap rahi hoon…"; MultiJob.changed()
                    MultiJob.refStyle = MultiAnalyzer.reference(app, ref, MultiJob.cancel) { p -> MultiJob.progress = (doneW + ref.durMs * p) / total; MultiJob.changed() }
                }
                main.post {
                    MultiEditService.stop(app)
                    val n = MultiJob.scenes().size
                    MultiJob.set(MultiJob.Phase.READY, 1f, "$n achhe scenes mile (duplicate hata ke). ✅/❌ se chuno ya seedha \"Video banao\" dabao.")
                    then?.invoke()
                }
            } catch (_: InterruptedException) {
                main.post { MultiEditService.stop(app) }
            } catch (e: Throwable) {
                main.post { MultiEditService.stop(app); MultiJob.set(MultiJob.Phase.ERROR, 0f, "Analysis ruk gaya: ${e.javaClass.simpleName} ${e.message?.take(60) ?: ""}") }
            }
        }.apply { name = "multi-analyze"; start() }
    }

    /** Plans the EDL from the current analyses + params (pure part), main or worker thread. */
    fun plan(ctx: Context): MEdl {
        val p = MultiStore.params
        val segs = MultiJob.keptScenes()
        val speech = MultiJob.analyses.mapValues { (_, a) -> a.audio?.speechSpans() ?: emptyList() }
        val ref = if (p.useRef) MultiJob.refStyle else null
        val musicPick = MPlan.recipe(p, if (p.type == MType.AUTO) MRecipes.auto(MRecipes.stats(MultiStore.clips, segs)) else p.type, ref).music
        if (musicPick != MultiJob.musicId) {
            val (bpm, beats) = MultiAnalyzer.musicBeats(ctx, musicPick, 600_000)
            MultiJob.musicBpm = bpm; MultiJob.musicBeats = beats; MultiJob.musicId = musicPick
        }
        val edl = MPlan.build(MultiStore.clips, segs, p, ref, MultiJob.musicBeats, speech, MultiStore.order.filter { k -> segs.any { it.key == k } })
        MultiJob.edl = edl
        return edl
    }

    /** Plan + render in the background; publishes to Movies/JARVIS. */
    fun render(ctx: Context, onDone: ((Boolean, String) -> Unit)? = null) {
        if (busy()) return
        val app = ctx.applicationContext
        if (MultiJob.analyses.isEmpty() || MultiJob.analyses.size < MultiStore.clips.size) { analyze(app) { render(app, onDone) }; return }
        MultiJob.cancel.set(false)
        MultiJob.startedAt = System.currentTimeMillis()
        MultiJob.set(MultiJob.Phase.RENDERING, 0f, "Plan bana rahi hoon…")
        MultiEditService.start(app, "Friday: video bana rahi hai")
        val notes = ArrayList<String>()
        worker = Thread {
            try {
                val edl = plan(app)
                if (edl.shots.isEmpty()) { main.post { MultiEditService.stop(app); MultiJob.set(MultiJob.Phase.ERROR, 0f, "Koi scene nahi bacha. ❌ kam karo ya aur clips do."); onDone?.invoke(false, "no scenes") }; return@Thread }
                val work = File(app.cacheDir, "multi_edit").apply { mkdirs() }
                MultiJob.message = "Awaaz + music mix…"; MultiJob.progress = 0.05f; MultiJob.changed()
                val wav = MultiRender.soundtrack(app, MultiStore.clips, edl, work)
                if (MultiJob.cancel.get()) return@Thread
                val caps = if (edl.captions) { MultiJob.message = "Captions…"; MultiJob.changed(); MultiRender.captions(app, edl, wav) { notes.add(it) } } else emptyList()
                val (w, h) = edl.size
                val freeze = MultiRender.freezeFrames(app, MultiStore.clips, edl, w, h)
                val texts = edl.texts + caps
                main.post {
                    if (MultiJob.cancel.get()) return@post
                    var retried = false
                    var used = edl; var tried720 = false                    // v1.48: what was really exported (1080 / 720) for the result text
                    val out = File(work, "multi_out.mp4")
                    MultiJob.transformer = MultiRender.export(app, MultiStore.clips, edl, texts, wav, freeze, out, object : MultiRender.Cb {
                        override fun onProgress(p: Float, etaSec: Int) {
                            val pr = 0.1f + 0.9f * p
                            MultiJob.progress = pr; MultiJob.etaSec = etaSec; MultiJob.message = "Render ${(pr * 100).toInt()}% (${edl.size.first}×${edl.size.second})"
                            MultiJob.changed(); MultiEditService.update(app, "Friday: video bana rahi hai", (pr * 100).toInt(), etaSec)
                        }
                        override fun onDone(out: File) {
                            MultiJob.transformer = null
                            val name = "JARVIS_${edl.type.label.replace("/", "-").replace(" ", "")}_${System.currentTimeMillis() / 1000}.mp4"
                            val uri = MultiRender.publish(app, out, name)
                            val shown = uri?.toString() ?: Uri.fromFile(out).toString()
                            MultiJob.output = shown; MultiStore.lastOut = shown; MultiStore.lastOutAt = System.currentTimeMillis(); MultiStore.lastSummary = used.summary(); MultiStore.save()
                            val secs = (System.currentTimeMillis() - MultiJob.startedAt) / 1000
                            val msg = "${used.summary()} · ${secs}s mein bana" + (if (uri != null) " · Movies/Friday" else "") + (if (notes.isNotEmpty()) "\n" + notes.joinToString("; ") else "")
                            MultiJob.set(MultiJob.Phase.DONE, 1f, msg)
                            MultiEditService.finished(app, true, used.summary(), shown)
                            HomeCards.video(used.summary(), shown, "", fromMulti = true)   // v1.24 chat card
                            onDone?.invoke(true, msg)
                        }
                        override fun onError(msg: String) {
                            MultiJob.transformer = null
                            if (MultiJob.cancel.get()) return
                            // v1.48: 1080 is the default now; the phone's encoder failing at 1080 → the SAME edit (effects, text) at 720 first
                            if (used.hd && !tried720 && !ExportSupport.fatal(msg)) {
                                tried720 = true; used = edl.copy(hd = false)
                                notes.add("1080p is phone pe nahi chala ($msg) — 720p mein banaya, sab effects ke saath")
                                MultiJob.message = "1080p nahi chala — 720p mein dobara (effects same)…"; MultiJob.changed()
                                MultiJob.transformer = MultiRender.export(app, MultiStore.clips, used, texts, wav, V148AutoEdit.scaleFreeze(freeze, used.size.first, used.size.second), out, this)
                                return
                            }
                            if (!retried && !ExportSupport.fatal(msg)) {
                                // one retry like the v1.6 editor: 720p, no effects / slow motion (footage, cuts, music and SFX stay)
                                retried = true
                                notes.add("Pehli koshish fail ($msg) — simple 720p mein banaya: transitions/text/colour/slow-mo skip")
                                MultiJob.message = "Simple mode mein dobara…"; MultiJob.changed()
                                used = MultiRender.compatible(edl, MultiStore.clips)
                                MultiJob.transformer = MultiRender.export(app, MultiStore.clips, used, emptyList(), wav, emptyMap(), out, this, plain = true)
                                return
                            }
                            MultiJob.set(MultiJob.Phase.ERROR, 0f, "Render fail: $msg\nSettings › 🩺 Self-check › Editor test chala ke screenshot bhejo.")
                            MultiEditService.finished(app, false, msg.take(80), null)
                            onDone?.invoke(false, msg)
                        }
                    })
                }
            } catch (e: Throwable) {
                main.post { MultiEditService.stop(app); MultiJob.set(MultiJob.Phase.ERROR, 0f, "Render ruk gaya: ${e.javaClass.simpleName} ${e.message?.take(60) ?: ""}"); onDone?.invoke(false, e.javaClass.simpleName) }
            }
        }.apply { name = "multi-render"; start() }
    }
}

/** Voice / text entry: "in sab se ek 30 sec ki reel bana is reference jaisi" → FRIDAY (CONTENT owner) opens the multi-clip editor. */
object MultiEditHooks {
    @Volatile var screen: java.lang.ref.WeakReference<MultiEditActivity>? = null
    @Volatile var resumed = false

    /** True when it took the text. */
    fun handle(ctx: Context, text: String): Boolean {
        val open = screen?.get()
        MultiStore.init(ctx); MultiStore.ensureLoaded()
        val parsed = MCommands.parse(text)
        if (open != null && resumed && parsed.ops.isNotEmpty()) { open.applyCommand(text); return true }
        if (!MCommands.isMultiStart(text)) {
            // follow-up re-edit on the last multi-clip result (within 20 min) from anywhere
            MultiStore.init(ctx)
            val recent = MultiStore.lastOut != null && System.currentTimeMillis() - MultiStore.lastOutAt < 20 * 60_000L
            if (!(recent && parsed.ops.isNotEmpty() && !parsed.isNew && Regex("(?i)\\b(?:video|reel|edit|clip|music|captions?|slow motion|cuts?|colou?r|scenes?)\\b").containsMatchIn(text))) return false
        }
        val owner = RoleBook.owner(RoleBook.Cat.CONTENT, McuStore.roles) ?: Persona.FRIDAY
        val addressed = PersonaRouter.explicit(text)?.first ?: Prefs.persona
        val work = {
            ctx.startActivity(Intent(ctx, MultiEditActivity::class.java).putExtra("cmd", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            try { Persona.route(owner) } catch (_: Exception) {}
            try { Assistant.say(if (MultiStore.clips.isEmpty()) "Chalo! Videos chuno (10 tak) aur reference ho to woh bhi — main best scenes khud chun lungi." else "Theek hai, ${MCommands.describe(parsed.ops).ifBlank { "edit" }} — kar rahi hoon.") } catch (_: Exception) {}
        }
        if (McuStore.strict && addressed != owner) Assistant.say(McuStyle.line(addressed, McuStyle.Ev.HANDOFF_OUT, McuStyle.display(owner))) { work() } else work()
        return true
    }
}
