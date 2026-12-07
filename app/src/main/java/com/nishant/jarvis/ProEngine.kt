@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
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
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * v1.5 FRIDAY PRO export on the phone: Gemini plan (+ icons/cards/B-roll/fillers), B-roll fetch, music+SFX bed with
 * ducking (AudioBed), voice speed with pitch kept (Media3 SpeedChangingAudioProcessor = Sonic) + loudness gain,
 * a soft limiter on the mix, auto white balance (RgbAdjustment), grade LUT, camera framing (MatrixTransformation)
 * and the ProPainter overlay — one Media3 Transformer pass.
 */
object ProEngine {
    const val OUT_W = 1080
    const val OUT_H = 1920

    class Prepared(val edl: ProEdl, val bed: File?, val voiceGainDb: Float, val rgb: FloatArray, val brollDir: File, val thumb: Bitmap?, val avatar: Bitmap?, val notes: List<String>) {
        /** v1.65: timeline items NOT found in the render (export fails loud on any) + the project. */
        var timelineMiss: List<String> = emptyList()
        var timeline: TlProject? = null
        /** v1.8: B-roll clips actually fetched (of edl.broll.size) and why any are missing — summary card + report. */
        var brollOk: Int = 0
        var brollNote: String = ""
        /** v1.52: preset used, stock clips (provider, count), fallback reason, licenses — never the key. */
        var viralNote: String = ""
        /** v1.52: "cuts: N, mid-word M". */
        var cutNote: String = ""
        var syncNote: String = ""   // v1.53 "Caption sync: avg ±X ms, worst Y ms"
        /** v1.12: studio voice chain + -14 LUFS master (Settings/Studio can turn it off). */
        var studioAudio: Boolean = true
        /** v1.12: the real YouTube channel avatar for the subscribe end card. */
        var channelAvatar: Bitmap? = null
        /** v1.48 🎨 Color (Video Enhancer + grading) resolved at prepare (auto measured from the frames); null = off = v1.47 graph. */
        var enhance: V148Enhance.Settings? = null
    }

    /** v1.12: bundled @phonetocode / @phone2codee avatar or the image picked in Studio > Channel. */
    fun channelAvatar(ctx: Context): Bitmap? = try {
        val a = Prefs.channelAvatar
        if (a.startsWith("asset:")) ctx.assets.open("channels/" + a.removePrefix("asset:") + ".jpg").use { android.graphics.BitmapFactory.decodeStream(it) }
        else android.graphics.BitmapFactory.decodeFile(a)
    } catch (_: Throwable) { null }

    fun fonts(ctx: Context): ProFonts {
        fun tf(n: String, d: Typeface) = try { Typeface.createFromAsset(ctx.assets, "fonts/$n") } catch (_: Exception) { d }
        return ProFonts(tf("Anton-Regular.ttf", Typeface.DEFAULT_BOLD), tf("Poppins-Black.ttf", Typeface.DEFAULT_BOLD), tf("Bangers-Regular.ttf", Typeface.DEFAULT_BOLD),
            tf("Poppins-SemiBoldItalic.ttf", Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)), tf("MontserratAlternates-ExtraBold.ttf", Typeface.DEFAULT_BOLD),
            tf("Montserrat-ExtraBold.ttf", Typeface.DEFAULT_BOLD))
    }

    // ------------------------------------------------------------------ Gemini plan (v1.5 prompt; raw text kept for re-parse)
    fun aiPlan(wav: ByteArray): String {
        val key = Prefs.apiKey
        if (key.isBlank()) throw NetError(-1, "no key")
        val b64 = Base64.encodeToString(wav, Base64.NO_WRAP)
        // v1.11: tell Gemini the real duration (16 kHz mono 16-bit WAV, 44-byte header) so its clock matches the clip
        val durSec = maxOf(0, wav.size - 44) / 32000.0
        var last: Exception? = null; var quota = false
        for (model in LinkedHashSet(FridayAi.MODELS)) {
            for (attempt in 0..1) {
                try {
                    val gen = JSONObject().put("temperature", 0.2).put("maxOutputTokens", 12000).put("responseMimeType", "application/json")
                    if (attempt == 0 && model.startsWith("gemini-3")) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
                    val body = JSONObject()
                        .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", ProAi.PLAN_SYS))))
                        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
                            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", b64)))
                            .put(JSONObject().put("text", "The audio is exactly %.2f seconds long. All times are numbers in seconds from 0 to %.2f. Transcribe and plan the professional edit. JSON only.".format(java.util.Locale.US, durSec, durSec))))))
                        .put("generationConfig", gen)
                    val resp = Net.postJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent", body, mapOf("x-goog-api-key" to key), timeoutMs = 180_000)
                    val text = textOf(resp)
                    if (ProAi.parse(text).base.words.isEmpty()) throw NetError(0, "empty transcript")
                    return text
                } catch (e: NetError) {
                    last = e
                    when { e.code == 401 || e.code == 403 -> throw NetError(401, "bad key"); e.code == 429 -> { quota = true; break }; e.code == 404 -> break; else -> if (attempt == 0) continue else break }
                } catch (e: Exception) { last = e; if (attempt == 1) break }
            }
        }
        if (quota) throw NetError(429, "quota")
        throw last ?: NetError(0, "failed")
    }

    fun textOf(resp: String): String {
        val o = JSONObject(resp)
        val parts = o.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) { val p = parts.optJSONObject(i); if (p != null && !p.optBoolean("thought")) sb.append(p.optString("text")) }
        return sb.toString()
    }

    // ------------------------------------------------------------------ prepare (worker thread)
    fun prepare(ctx: Context, src: Uri, j: AutoEditJob, pcm: ShortArray?, status: (Float, String) -> Unit): Prepared {
        val o = j.pro
        val notes = ArrayList<String>()
        V146AE.lastNote = ""
        val p16 = pcm ?: AutoEditEngine.decodeMono16k(ctx, src, j.durationMs) {}
        val db = Silence.frameDb(p16, 16000)
        val speech = Silence.speech(db, Silence.Opts(padMs = o.padMs, minSilenceMs = o.minSilenceMs), max(j.durationMs, db.size * 20L))
        val plan = j.planRaw?.let { ProAi.parse(it) } ?: j.plan?.let { ProPlan(it) }
        // v1.65 timeline editor: the project he built IS the edit (joined main track = this source; overlays / smart layers / captions from it)
        val tl = o.timeline?.let { p -> try { TlJson.read(File(p).readText()) } catch (_: Throwable) { throw IllegalStateException("timeline project padha nahi gaya") } }
        // v1.10: the cut planner hears the PCM (phrases, audio retakes, valley joins) and sees the face track
        val edl = if (tl != null) V165Run.edl(tl, o, j.face)
            else V148Project.edl(speech, j.durationMs, plan, j.face, o, db, CutAudio.of(p16), FacingTrack.decode(j.facing))   // v1.46 no white cards + v2 overlays; v1.48 = the Studio's exact project
        val studioEd = StudioEdits.decode(o.studio)
        // B-roll
        val bdir = File(ctx.cacheDir, "autoedit/broll").apply { deleteRecursively(); mkdirs() }
        var brollOk = 0
        val brollMiss = ArrayList<String>()
        // v1.52 Viral presets: online stock clips (Pixabay with his key → Wikimedia, no key) → painted card when none
        val brollOut = edl.broll.toMutableList()
        val stockUsed = ArrayList<StockNet.Clip>(); val stockMiss = ArrayList<String>()
        val stockBudget = longArrayOf(StockNet.MAX_TOTAL_BYTES); val stockT0 = System.currentTimeMillis()
        val pixKey = Prefs.pixabayKey.trim().ifBlank { null }
        val v163Miss = LinkedHashSet<Int>()
        for ((i, b) in edl.broll.withIndex()) {
            if (b.mode == V152.STOCK_MODE) {
                val q = V152.queryOf(b)
                var why: String? = null
                if (System.currentTimeMillis() - stockT0 > V152Stock.TIME_BUDGET_MS) why = "time limit (internet slow)"
                else {
                    status(0.2f + 0.02f * i, "Stock clip dhoondh rahi hoon: \"$q\"…")
                    try {
                        val fnd = StockNet.find(q, pixKey, V152Stock.Http(), stockUsed.map { it.url }.toSet())
                        val clip = fnd.clip
                        if (clip == null) why = fnd.reason.ifBlank { "\"$q\" nahi mila" }
                        else {
                            val file = V152Stock.download(ctx, clip, stockBudget)
                            extractFrames(ctx, Uri.fromFile(file), File(bdir, i.toString()), b.dur + 300)
                            if (File(bdir, i.toString()).list()?.isNotEmpty() == true) { stockUsed.add(clip); brollOk++ }
                            else why = "${clip.provider} clip decode nahi hua"
                        }
                    } catch (e: Exception) { why = StockNet.redact(ExportSupport.clean(e.javaClass.simpleName + " " + (e.message ?: ""), 60), pixKey) }
                }
                if (why != null) { File(bdir, i.toString()).deleteRecursively(); brollOut[i] = V152.fallbackOf(b); stockMiss.add(StockNet.redact(why, pixKey)); brollOk++ }
                continue
            }
            if (b.query.startsWith(V164Smart.PREFIX)) {
                // v1.64 Smart Edit (pro): the director's clip, already downloaded before the render (no internet here)
                status(0.2f + 0.02f * i, "B-roll ${i + 1}/${edl.broll.size} laga rahi hoon…")
                try {
                    extractFrames(ctx, Uri.fromFile(File(b.query.removePrefix(V164Smart.PREFIX))), File(bdir, i.toString()), b.dur + 300)
                    if (File(bdir, i.toString()).list()?.isNotEmpty() == true) brollOk++ else { v163Miss.add(i); brollMiss.add("smart clip ${i + 1} frames nahi bane") }
                } catch (e: Exception) { v163Miss.add(i); brollMiss.add("smart clip ${i + 1} ${ExportSupport.clean(e.javaClass.simpleName, 30)}") }
                continue
            }
            if (b.query.startsWith(CartoonShort.ICON)) { brollOk++; continue }   // v1.32 cartoon icon scene: painted, nothing to fetch
            if (b.query.startsWith(AutoBroll.PREFIX)) { brollOk++; continue }      // v1.51 painted coding card: nothing to fetch
            if (b.query.startsWith(CreatorReel.MYCLIP)) {
                // v1.32: his own clip (screen recording / B-roll he picked) — from its start, never internet stock
                val k = b.query.removePrefix(CreatorReel.MYCLIP).toIntOrNull() ?: continue
                val path = o.myClips.getOrNull(k) ?: continue
                status(0.2f + 0.05f * i, "Tumhari clip ${k + 1} laga rahi hoon…")
                try {
                    extractFrames(ctx, Uri.fromFile(File(path)), File(bdir, i.toString()), b.dur + 300, fromStart = true)
                    if (File(bdir, i.toString()).list()?.isNotEmpty() == true) brollOk++ else brollMiss.add("clip ${k + 1} frames nahi bane")
                } catch (e: Exception) { brollMiss.add("clip ${k + 1} ${ExportSupport.clean(e.javaClass.simpleName, 30)}") }
                continue
            }
            if (V163Edit.isOurs(b)) {
                // v1.63: his spoken keyword → Pixabay (his key) → Wikimedia; not found = the insert leaves the edit (never a filler card)
                val q = V163Edit.queryOf(b)
                status(0.2f + 0.04f * i, "B-roll (Pixabay): \"$q\"…")
                var why: String? = null
                if (System.currentTimeMillis() - stockT0 > V152Stock.TIME_BUDGET_MS) why = "time limit (internet slow)"
                else try {
                    val fnd = StockNet.find(q, pixKey, V152Stock.Http(), stockUsed.map { it.url }.toSet())
                    val clip = fnd.clip
                    if (clip == null) why = fnd.reason.ifBlank { "\"$q\" nahi mila" }
                    else {
                        val file = V152Stock.download(ctx, clip, stockBudget)
                        extractFrames(ctx, Uri.fromFile(file), File(bdir, i.toString()), b.dur + 300)
                        if (File(bdir, i.toString()).list()?.isNotEmpty() == true) { stockUsed.add(clip); brollOk++ } else why = "${clip.provider} clip decode nahi hua"
                    }
                } catch (e: Exception) { why = StockNet.redact(ExportSupport.clean(e.javaClass.simpleName + " " + (e.message ?: ""), 60), pixKey) }
                if (why != null) { File(bdir, i.toString()).deleteRecursively(); v163Miss.add(i); brollMiss.add(StockNet.redact("\"$q\": $why", pixKey)) }
                continue
            }
            status(0.2f + 0.05f * i, "B-roll dhoondh rahi hoon: \"${b.query}\"…")
            try {
                val clip = StockClient.search(b.query, Prefs.pexelsKey)
                if (clip == null) { brollMiss.add("\"${b.query}\" clip nahi mila"); continue }
                val f = StockClient.download(clip.url, File(bdir, "clip$i.mp4"))
                extractFrames(ctx, Uri.fromFile(f), File(bdir, i.toString()), b.dur + 300)
                if (File(bdir, i.toString()).list()?.isNotEmpty() == true) brollOk++ else brollMiss.add("\"${b.query}\" frames nahi bane")
            } catch (e: Exception) { notes.add("B-roll \"${b.query}\" nahi mila"); brollMiss.add("\"${b.query}\" ${ExportSupport.clean(e.javaClass.simpleName + " " + (e.message ?: ""), 40)}") }
        }
        val viralOn = ViralPreset.isOn(o)
        val v163N = edl.broll.count { V163Edit.isOurs(it) }
        val brollNote0 = when {
            viralOn -> "stock ${stockUsed.size} (" + (stockUsed.groupBy { it.provider }.entries.joinToString(", ") { "${it.key} ${it.value.size}" }.ifBlank { "none" }) + "), painted cards ${brollOut.count { it.mode == AutoBroll.MODE }}"
            edl.broll.isNotEmpty() && edl.broll.all { it.query.startsWith(AutoBroll.PREFIX) } -> "auto cards " + edl.broll.mapNotNull { AutoBroll.parse(it.query)?.name?.lowercase() }.distinct().joinToString(" + ")
            !o.broll && !o.autoBroll && o.myClips.isEmpty() -> "off"
            // v1.51: was "no slot fit (hook/cards/length)" — the report's path filter turned "/cards/length)" into "<path>"
            edl.broll.isEmpty() -> AutoBroll.whyNone(edl, o.myClips.size)
            brollMiss.isEmpty() -> if (Prefs.pexelsKey.isBlank()) "free Mixkit" else "Pexels"
            else -> (if (Prefs.pexelsKey.isBlank()) "Pexels key nahi; " else "") + brollMiss.joinToString("; ")
        }
        val smartN = edl.broll.count { it.query.startsWith(V164Smart.PREFIX) }
        val brollNote = if (smartN > 0) "Smart B-roll ${smartN - v163Miss.size}/$smartN (Gemini ne chuni, pehle se downloaded)" + (if (brollMiss.isEmpty()) "" else " (" + brollMiss.take(3).joinToString("; ") + ")")
            else if (v163N == 0) brollNote0 else "Pixabay B-roll ${v163N - v163Miss.size}/$v163N" + (if (v163Miss.isEmpty()) "" else " (" + brollMiss.take(3).joinToString("; ") + ")")
        // v1.63: inserts with no clip leave (frames renumbered so slot i still reads bdir/i), with their transitions + whoosh
        var edlB = edl
        if (v163Miss.isNotEmpty()) {
            val keepIdx = edl.broll.indices.filter { it !in v163Miss }
            keepIdx.forEachIndexed { j, i -> if (i != j) File(bdir, i.toString()).takeIf { it.exists() }?.renameTo(File(bdir, "n$j")) }
            keepIdx.indices.forEach { j -> File(bdir, "n$j").takeIf { it.exists() }?.let { f -> File(bdir, j.toString()).deleteRecursively(); f.renameTo(File(bdir, j.toString())) } }
            edlB = V163Edit.dropInserts(edl, v163Miss)
            for (k in v163Miss.sortedDescending()) brollOut.removeAt(k)
        }
        // bed: music + SFX with ducking
        status(0.36f, "Music aur sound effects mix kar rahi hoon…")
        var tlMixed: Set<Int> = emptySet()
        var bed: File? = null
        try {
            val sfx = Sfx.NAMES.associateWith { n -> ctx.assets.open("sfx/$n.wav").use { it.readBytes() }.let { AudioBed.readWav(it) }.let { (r, ch, s) -> AudioBed.toStereo48k(s, r, ch).let { st -> ShortArray(st.size / 2) { k -> st[2 * k] } } } }
            var music: ShortArray? = null; var mg = 0f
            if (tl != null) {      // v1.65: his music / voice-over items, his volumes + fades (no auto level)
                val mx = V165Audio.mix(tl.audio, edl.outMs) { a -> val (r, ch, s) = decodePcm(ctx, Uri.fromFile(File(a.path)), a.inMs + a.dur + 200); if (s.isEmpty()) null else AudioBed.toStereo48k(s, r, ch) }
                music = mx.pcm; mg = 1f; tlMixed = mx.mixed
                if (mx.missed.isNotEmpty()) notes.add("audio decode nahi hua: " + mx.missed.take(3).joinToString(", "))
            } else AutoEditEngine.musicUri(o.music)?.let { mu ->
                val (r, ch, s) = decodePcm(ctx, mu, 90_000)
                if (s.isNotEmpty()) { music = AudioBed.toStereo48k(s, r, ch); val m = music!!; mg = AudioBed.musicGain(Loud.lufs(ShortArray(m.size / 2) { ((m[2 * it] + m[2 * it + 1]) / 2).toShort() }, 48000), o.musicLevel) }
            }
            val env = if (tl != null) Ducking.envelope(FloatArray(0), 20, 0f, 0f, edl.outMs)
                else if (studioEd.duck) Ducking.envelope(AudioBed.voiceDbOut(db, edl.map), 20, AudioBed.MUSIC_OPEN_DB, 0f, edl.outMs)
                else Ducking.envelope(FloatArray(0), 20, 0f, 0f, edl.outMs)   // ducking off: steady bed
            val pcmBed = AudioBed.render(edl.outMs, music, mg, env, sfx, edlB.sfx)
            bed = File(ctx.cacheDir, "autoedit/bed.wav").also { it.writeBytes(AudioBed.wav(pcmBed)) }
        } catch (e: Exception) { notes.add("music/SFX mix fail: ${e.message?.take(40)}") }
        val gain = Loud.voiceGainDb(AudioBed.keptLufs(p16, edl.keep))
        // white balance from 5 frames, thumbnail + avatar
        val frames = (1..5).mapNotNull { k -> AutoEditEngine.frameAt(ctx, src, j.durationMs * k / 6, 240) }
        val rgb = if (o.autoBalance) ColorNorm.gains(frames.map { b -> IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) } }) else floatArrayOf(1f, 1f, 1f)
        val stillAt = edl.keep[(edl.keep.size * 0.35f).toInt().coerceIn(0, edl.keep.size - 1)].let { (it.s + it.e) / 2 }
        val still = AutoEditEngine.frameAt(ctx, src, stillAt, 1080)
        // v1.32 cartoon short: his real face is never used anywhere (avatar = the presenter)
        val avatar = if (CartoonShort.isOn(o)) CartoonShort.presenter(ctx, o) else ProAvatar.crop(still, j.face)
        val edlV = if (brollOut != edlB.broll) edlB.copy(broll = brollOut) else edlB
        val viralNote = if (viralOn) ViralBuild.report(edlV, stockUsed, stockMiss) else ""
        // v1.65: every timeline item must be in what the renderer gets (B-roll that could not decode is named, not silently dropped)
        val tlMiss = if (tl != null) V165Compile.audit(tl, V165Compile.segments(tl), edl, tlMixed) + (if (v163Miss.isNotEmpty()) listOf("B-roll ${v163Miss.size} clip decode nahi hue") else emptyList()) else emptyList()
        return Prepared(edlV, bed, gain, rgb, bdir, null, avatar, notes).also { it.timelineMiss = tlMiss; it.timeline = tl; it.viralNote = viralNote; it.cutNote = CutGuard.reportLine(edlV.keep, db); it.syncNote = try { SpeechAlign.syncLine(edlV.pages, edlV.map, db) } catch (_: Throwable) { "n/a" }; it.brollOk = brollOk; it.brollNote = brollNote; it.studioAudio = Prefs.studioAudio; it.channelAvatar = channelAvatar(ctx); it.enhance = V148Enhance.resolve(o.enhance, frames) }
    }

    /** 15 fps JPEG frames of a stock clip, cover-cropped to 540x960 (what BrollFrames reads). */
    fun extractFrames(ctx: Context, uri: Uri, dir: File, durMs: Long, fromStart: Boolean = false) {
        dir.mkdirs()
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val total = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: durMs
            // stock clips usually show the action mid-way: start ~35% in when the clip is long enough
            val start = if (fromStart) (if (total > durMs + 1500) 300L else 0L) else if (total > durMs + 1000) (total * 0.35f).toLong().coerceIn(500L, total - durMs - 200) else 0L
            val n = (min(durMs, total - start) * BrollFrames.FPS / 1000).toInt()
            for (i in 0 until n) {
                val t = (start + i * 1000L / BrollFrames.FPS) * 1000
                val b = (if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST, 960, 960) else r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST)) ?: continue
                val s = max(540f / b.width, 960f / b.height)
                val sw = (b.width * s).toInt().coerceAtLeast(540); val sh = (b.height * s).toInt().coerceAtLeast(960)
                val sc = Bitmap.createScaledBitmap(b, sw, sh, true)
                val crop = Bitmap.createBitmap(sc, (sw - 540) / 2, (sh - 960) / 2, 540, 960)
                FileOutputStream(File(dir, "f%04d.jpg".format(i + 1))).use { crop.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            }
        } finally { r.release() }
    }

    /** Decodes the first audio track to interleaved 16-bit PCM at its own rate (max [maxMs]). */
    fun decodePcm(ctx: Context, uri: Uri, maxMs: Long): Triple<Int, Int, ShortArray> {
        val ex = MediaExtractor()
        if (uri.scheme == "asset") { val afd = ctx.assets.openFd(uri.path!!.trimStart('/')); ex.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length) } else ex.setDataSource(ctx, uri, null)
        var track = -1; var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; fmt = f; break } }
        if (track < 0) { ex.release(); return Triple(48000, 2, ShortArray(0)) }
        ex.selectTrack(track)
        val rate = fmt!!.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0); codec.start()
        val out = java.io.ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var inDone = false; var outDone = false
        val limit = maxMs * rate / 1000 * ch * 2
        while (!outDone && out.size() < limit) {
            if (!inDone) { val ii = codec.dequeueInputBuffer(5000); if (ii >= 0) { val buf = codec.getInputBuffer(ii)!!; val n = ex.readSampleData(buf, 0)
                if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true } else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() } } }
            val oi = codec.dequeueOutputBuffer(info, 5000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) ch = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            if (oi >= 0) { val b = codec.getOutputBuffer(oi)!!; val arr = ByteArray(info.size); b.position(info.offset); b.get(arr); out.write(arr); codec.releaseOutputBuffer(oi, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true }
        }
        codec.stop(); codec.release(); ex.release()
        val bytes = out.toByteArray()
        val sb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return Triple(rate, ch, ShortArray(sb.remaining()).also { sb.get(it) })
    }

    // ------------------------------------------------------------------ audio processors
    /** Constant voice gain (loudness to -14 LUFS). */
    class GainProcessor(db: Float) : BaseAudioProcessor() {
        private val g = Math.pow(10.0, db / 20.0).toFloat()
        override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (f.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(f)
            return f
        }
        override fun queueInput(input: ByteBuffer) {
            val out = replaceOutputBuffer(input.remaining())
            while (input.remaining() >= 2) { val v = input.short * g; out.putShort(v.toInt().coerceIn(-32768, 32767).toShort()) }
            out.flip()
        }
    }

    /** Soft limiter on the final mix (Loud.limit curve). */
    class LimiterProcessor : BaseAudioProcessor() {
        override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (f.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(f)
            return f
        }
        override fun queueInput(input: ByteBuffer) {
            val out = replaceOutputBuffer(input.remaining())
            while (input.remaining() >= 2) out.putShort((Loud.limit(input.short / 32768f) * 32767f).toInt().toShort())
            out.flip()
        }
    }

    class ConstSpeed(private val s: Float) : SpeedProvider {
        override fun getSpeed(timeUs: Long): Float = s
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
    }

    /** Camera framing: visible window (scale, left, top) -> NDC matrix. */
    class CameraFx(private val cam: Camera) : MatrixTransformation {
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            val c = cam.at(presentationTimeUs / 1000)
            val w = 1f / c.scale
            val cx = 2 * (c.left + w / 2) - 1; val cy = 1 - 2 * (c.top + w / 2)
            return Matrix().apply { postTranslate(-cx, -cy); postScale(c.scale, c.scale) }
        }
    }

    class ProOverlay(private val painter: ProPainter, w: Int = OUT_W, h: Int = OUT_H, private val warp: TimeWarp? = null) : BitmapOverlay() {
        // v1.7: the overlay bitmap must match the OUTPUT frame size — Media3 draws an overlay at its own pixel size
        // relative to the frame, so a 1080x1920 bitmap on a 720p frame would be 1.5x too big and cropped.
        private val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // v1.65 16:9: the 9:16 layout is scaled uniformly into a centred column (no stretch); portrait stays exactly as before
        private val sx = if (w > h) h / ProPainter.H.toFloat() else w / ProPainter.W.toFloat()
        private val sy = h / ProPainter.H.toFloat()
        private val tx = if (w > h) (w - ProPainter.W * sx) / 2f else 0f
        private var lastKey: String? = null
        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val ms = presentationTimeUs / 1000
            val t = warp?.toEdl(ms) ?: ms
            val k = painter.key(t)
            if (k != lastKey) {
                val c = android.graphics.Canvas(bmp)
                c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)
                c.save(); c.translate(tx, 0f); c.scale(sx, sy)
                painter.draw(c, t); c.restore(); lastKey = k
            }
            return bmp
        }
    }

    /** Camera framing in stage time. */
    class WarpedCameraFx(private val cam: Camera, private val warp: TimeWarp) : MatrixTransformation {
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            val c = cam.at(warp.toEdl(presentationTimeUs / 1000))
            val w = 1f / c.scale
            val cx = 2 * (c.left + w / 2) - 1; val cy = 1 - 2 * (c.top + w / 2)
            return Matrix().apply { postTranslate(-cx, -cy); postScale(c.scale, c.scale) }
        }
    }

    /** Export test: if the edit has no captions (no Gemini key / quota) draw test captions so the caption path is still probed. */
    fun withTestCaptions(p: Prepared): Prepared {
        val e = p.edl
        if (e.pages.isNotEmpty()) return p
        val pages = ArrayList<CapPage>()
        var t = 0L; val words = listOf("FRIDAY", "EXPORT", "TEST")
        while (t + 1200 <= e.mainMs) { pages.add(CapPage(t, t + 1200, words.mapIndexed { i, w -> CapWord(w, t + i * 300L, t + i * 300L + 300, i == 1) }, 1)); t += 1200 }
        return Prepared(e.copy(pages = pages), p.bed, p.voiceGainDb, p.rgb, p.brollDir, p.thumb, p.avatar, p.notes)
    }

    fun edlFor(edl: ProEdl, level: OverlayLevel): ProEdl = when (level) {
        OverlayLevel.FULL -> edl
        // v1.9: no B-roll panel on this stage -> no split framing either (his face never moves under a missing panel)
        OverlayLevel.NONE -> noSplit(edl)
        OverlayLevel.LIGHT -> noSplit(edl).copy(broll = emptyList())
        OverlayLevel.CAPTIONS -> noSplit(edl).copy(broll = emptyList(), stickers = emptyList(), cards = emptyList(), transitions = emptyList())
    }

    fun noSplit(edl: ProEdl): ProEdl = if (edl.focus == null || edl.focus.splits.isEmpty()) edl else edl.copy(focus = edl.focus.copy(splits = emptyList()))

    /** v1.9: the EDL a stage really renders. A stage without camera framing cannot move his face down, so split B-roll
     *  becomes picture-in-picture there (named in the report as "split-screen -> PiP"). */
    fun stageEdl(edl: ProEdl, zoom: Boolean, level: OverlayLevel): ProEdl {
        val e = edlFor(edl, level)
        if (zoom || e.focus == null || e.broll.none { it.mode == "split" }) return e
        return noSplit(e).copy(broll = e.broll.map { if (it.mode == "split") it.copy(mode = "pip") else it })
    }

    fun warpFor(edl: ProEdl, stage: ExportStage) = TimeWarp(edl.mainMs, edl.outMs, edl.speed, if (stage.speed) edl.speed else 1f)

    /** Kept spans for a probe: the first [probeMs] of stage time (the hook + first captions), last span clipped. */
    fun probeSpans(keep: List<Span>, stageSpeed: Float, probeMs: Long): List<Span> {
        val out = ArrayList<Span>(); var acc = 0.0
        for (k in keep) {
            val outLen = k.len / stageSpeed.toDouble()
            if (acc + outLen >= probeMs) { val need = ((probeMs - acc) * stageSpeed).toLong().coerceAtLeast(300L); out.add(Span(k.s, min(k.e, k.s + need))); break }
            out.add(k); acc += outLen
        }
        return out
    }

    /** Watchdog scale (tests on a software emulator run ~30x slower than a phone). */
    @Volatile var stallScale = 1f

    fun bitrateFor(w: Int) = ExportPolicy.bitrate(w)

    /**
     * Colour effects of a stage. [span] null = the composition (white balance, Grade LUT, then v1.48 🎨 Color); a span =
     * one clip (only when 🎨 Color has per-clip overrides: then white balance + Grade + that clip's colour ride each item,
     * in the same order). Colour off = exactly the v1.47 list.
     */
    fun colourFx(ctx: Context, p: Prepared, stage: ExportStage, span: Span?): List<Effect> {
        if (!stage.grade) return emptyList()
        val enh = V148Enhance.forExport(p)
        val perClip = V148Enhance.perClip(enh)
        if ((span != null) != perClip) return emptyList()
        val fx = ArrayList<Effect>()
        if (p.rgb.any { it != 1f }) fx.add(RgbAdjustment.Builder().setRedScale(p.rgb[0]).setGreenScale(p.rgb[1]).setBlueScale(p.rgb[2]).build())
        AutoEditEngine.lut(ctx, p.edl.opt.grade)?.let { fx.add(it) }
        if (enh != null) fx.addAll(V148Enhance.effects(if (span != null) enh.forSpan(span.s, span.e) else enh, V148Enhance.detailOn(stage)))
        return fx
    }

    /**
     * v1.7 stage export (main thread). [audioWav] is the stage soundtrack from [AudioMaster] (TRACK / REMUX);
     * SOURCE keeps the v1.6 cut-only path that is proven on the Galaxy M06. [probeMs] > 0 exports only that much.
     */
    fun exportStage(ctx: Context, src: Uri, p: Prepared, thumb: Bitmap?, stage: ExportStage, audioWav: File?, out: File,
                    probeMs: Long, cb: AutoEditEngine.Callback, onPhase: (String) -> Unit = {}): Transformer {
        val edl = p.edl
        val warp = warpFor(edl, stage)
        val stageSpeed = if (stage.speed) edl.speed else 1f
        val keep = if (probeMs > 0) probeSpans(edl.keep, stageSpeed, probeMs) else edl.keep
        val items = ArrayList<EditedMediaItem>()
        fun clip(s: Span, isTail: Boolean): EditedMediaItem {
            val mi = MediaItem.Builder().setUri(src).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.s).setEndPositionMs(s.e).build()).build()
            val b = EditedMediaItem.Builder(mi)
            if (stage.audio == AudioRoute.SOURCE) { if (isTail) b.setRemoveAudio(true) }
            else {
                b.setRemoveAudio(true)
                if (!isTail && stage.speed && edl.speed != 1f) b.setEffects(Effects(emptyList(), listOf<Effect>(androidx.media3.effect.SpeedChangeEffect(edl.speed)) + colourFx(ctx, p, stage, s)))
                else colourFx(ctx, p, stage, s).takeIf { it.isNotEmpty() }?.let { b.setEffects(Effects(emptyList(), it)) }   // v1.48 per-clip colour
            }
            return b.build()
        }
        keep.forEach { items.add(clip(it, false)) }
        if (probeMs <= 0) edl.tail?.let { items.add(clip(it, true)) }
        val sequences = ArrayList<EditedMediaItemSequence>()
        sequences.add(EditedMediaItemSequence.Builder(items).build())
        val remux = stage.audio == AudioRoute.REMUX
        if (stage.audio == AudioRoute.TRACK) {
            val wav = checkNotNull(audioWav) { "no premixed audio" }
            val mi = if (probeMs > 0) MediaItem.Builder().setUri(Uri.fromFile(wav)).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(probeMs).build()).build()
                     else MediaItem.fromUri(Uri.fromFile(wav))
            sequences.add(EditedMediaItemSequence.Builder(EditedMediaItem.Builder(mi).setRemoveVideo(true).build()).build())
        }
        val fx = ArrayList<Effect>()
        fx.add(Presentation.createForWidthAndHeight(stage.width, stage.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
        fx.addAll(colourFx(ctx, p, stage, null))
        val se = stageEdl(edl, stage.zoom, stage.overlay)
        if (stage.zoom) fx.add(WarpedCameraFx(se.camera(), warp))
        if (stage.overlay != OverlayLevel.NONE) {
            val e2 = se
            val frames = BrollFrames(p.brollDir, e2.broll)
            fx.add(OverlayEffect(ImmutableList.of<TextureOverlay>(ProOverlay(ProPainter(e2, fonts(ctx), thumb, p.avatar) { s, r -> frames.frame(s, r) }.also { it.channelAvatar = p.channelAvatar; it.presenter = if (CartoonShort.isOn(e2.opt)) CartoonShort.presenter(ctx, e2.opt) else null; it.shadow = V163Shadow.get(ctx) }, stage.width, stage.height, warp))))
        }
        val composition = Composition.Builder(sequences).setEffects(Effects(emptyList(), fx)).build()
        val target = if (remux) File(out.parentFile, out.nameWithoutExtension + "_v.mp4") else out

        val started = System.currentTimeMillis()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val holder = ProgressHolder()
        var done = false
        lateinit var tf: Transformer
        fun finishError(msg: String) { if (done) return; done = true; cb.onError(msg) }
        tf = Transformer.Builder(ctx)
            .setMaxDelayBetweenMuxerSamplesMs(C.TIME_UNSET)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setEnableFallback(true)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrateFor(stage.width))
                    .setEncodingProfileLevel(android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileHigh, android.media.MediaCodecInfo.CodecProfileLevel.AVCLevel41).build()).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (done) return
                    val codecs = codecNames(exportResult)
                    if (!remux) { done = true; cb.onDone(out); return }
                    onPhase("mux")
                    Thread {
                        try {
                            Remux.mux(target, checkNotNull(audioWav) { "no premixed audio" }, out, if (probeMs > 0) probeMs + 200 else 0)
                            target.delete()
                            handler.post { if (!done) { done = true; cb.onDone(out) } }
                        } catch (e: Throwable) {
                            handler.post { finishError(ExportSupport.diagnostic("REMUX", e) + " | $codecs") }
                        }
                    }.start()
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    finishError(ExportSupport.diagnostic("${exportException.errorCodeName}(${exportException.errorCode})", exportException) + " | " + codecNames(exportResult))
                }
            }).build()
        out.parentFile?.mkdirs(); out.delete(); target.delete()
        tf.start(composition, target.absolutePath)
        val stallMs = ((if (probeMs > 0) 60_000L else 150_000L) * stallScale).toLong()
        var lastPct = -1; var lastChange = System.currentTimeMillis(); var lastLen = -1L
        // Expected output length, for an estimate when Media3 reports no progress (multi-sequence compositions).
        val expectMs = if (probeMs > 0) probeMs else warp.stageOutMs
        handler.post(object : Runnable {
            override fun run() {
                if (done) return
                val now = System.currentTimeMillis()
                // Liveness = Media3 progress OR the output file growing (progress is UNAVAILABLE for 2-sequence graphs).
                val len = target.length()
                if (len != lastLen) { lastLen = len; lastChange = now }
                if (tf.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    if (holder.progress != lastPct) { lastPct = holder.progress; lastChange = now }
                    val pr = holder.progress / 100f
                    val el = (now - started) / 1000f
                    cb.onProgress(pr, if (pr > 0.03f) (el / pr * (1 - pr)).toInt() else -1)
                } else if (len > 0) {
                    // rough: bytes written vs expected bytes at the requested bitrate (+ audio)
                    val expBytes = (bitrateFor(stage.width) + 256_000L) / 8 * expectMs / 1000
                    cb.onProgress((len.toFloat() / expBytes).coerceIn(0f, 0.97f), -1)
                }
                if (now - lastChange > (if (lastPct >= 95) stallMs * 2 else stallMs)) {
                    try { tf.cancel() } catch (_: Throwable) {}
                    finishError("STALL_NO_PROGRESS ${stallMs / 1000}s at ${max(lastPct, 0)}% ${lastLen / 1024}KB")
                    return
                }
                handler.postDelayed(this, 500)
            }
        })
        return tf
    }

    private fun codecNames(r: ExportResult): String = ExportSupport.clean(
        "enc=${r.videoEncoderName ?: "-"} aenc=${r.audioEncoderName ?: "-"}", 160)

    // ------------------------------------------------------------------ export (main thread)
    /** The v1.5/1.6 single-pass graph, kept only for the diagnostic matrix (D10-legacy) and comparison tests. */
    fun exportLegacy(ctx: Context, src: Uri, p: Prepared, thumb: Bitmap?, out: File, cb: AutoEditEngine.Callback, compatible: Boolean = false, probeMs: Long = 0): Transformer {
        val edl = p.edl
        val items = ArrayList<EditedMediaItem>()
        fun clip(s: Span, mute: Boolean): EditedMediaItem {
            val mi = MediaItem.Builder().setUri(src).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.s).setEndPositionMs(s.e).build()).build()
            val b = EditedMediaItem.Builder(mi)
            val audio = ArrayList<AudioProcessor>(); val video = ArrayList<Effect>()
            if (!compatible && !mute && edl.speed != 1f) { val pair = Effects.createExperimentalSpeedChangingEffect(ConstSpeed(edl.speed)); audio.add(pair.first); video.add(pair.second) }
            if (compatible) { if (mute) b.setRemoveAudio(true) }
            else { audio.add(GainProcessor(if (mute) -90f else p.voiceGainDb)); b.setEffects(Effects(audio, video)) }
            return b.build()
        }
        val keepL = if (probeMs > 0) probeSpans(edl.keep, edl.speed, probeMs) else edl.keep
        keepL.forEach { items.add(clip(it, false)) }
        if (probeMs <= 0) edl.tail?.let { items.add(clip(it, true)) }
        val sequences = ArrayList<EditedMediaItemSequence>()
        sequences.add(EditedMediaItemSequence.Builder(items).build())
        if (!compatible) p.bed?.takeIf { it.isFile && it.length() > 44 }?.let {
            val bedItem = if (probeMs > 0) MediaItem.Builder().setUri(Uri.fromFile(it)).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(probeMs).build()).build() else MediaItem.fromUri(Uri.fromFile(it))
            sequences.add(EditedMediaItemSequence.Builder(EditedMediaItem.Builder(bedItem).setRemoveVideo(true).build()).build())
        }
        val fx = ArrayList<Effect>()
        if (!compatible) fx.add(FrameDropEffect.createDefaultFrameDropEffect(30f))
        fx.add(Presentation.createForWidthAndHeight(if (compatible) 720 else OUT_W,
            if (compatible) 1280 else OUT_H, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
        if (!compatible && p.rgb.any { it != 1f }) fx.add(RgbAdjustment.Builder().setRedScale(p.rgb[0]).setGreenScale(p.rgb[1]).setBlueScale(p.rgb[2]).build())
        if (!compatible) {
            AutoEditEngine.lut(ctx, edl.opt.grade)?.let { fx.add(it) }
            fx.add(CameraFx(edl.camera()))
            val frames = BrollFrames(p.brollDir, edl.broll)
            fx.add(OverlayEffect(ImmutableList.of<TextureOverlay>(ProOverlay(ProPainter(edl, fonts(ctx), thumb, p.avatar) { s, r -> frames.frame(s, r) }.also { it.channelAvatar = p.channelAvatar; it.presenter = if (CartoonShort.isOn(edl.opt)) CartoonShort.presenter(ctx, edl.opt) else null; it.shadow = V163Shadow.get(ctx) }))))
        }
        // Compatible retry: one video/audio sequence, pause cuts kept, 720x1280 H.264/AAC.
        // No GL overlays, speed effects, audio processors, or second WAV track.
        val composition = Composition.Builder(sequences)
            .setEffects(Effects(if (compatible) emptyList() else listOf<AudioProcessor>(LimiterProcessor()), fx)).build()

        val started = System.currentTimeMillis()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val holder = ProgressHolder()
        var done = false
        val tf = Transformer.Builder(ctx)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setEnableFallback(true)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(if (compatible) 3_500_000 else 9_000_000).build()).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { done = true; cb.onDone(out) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done = true; cb.onError(ExportSupport.diagnostic(exportException.errorCodeName, exportException))
                }
            }).build()
        out.parentFile?.mkdirs(); out.delete()
        tf.start(composition, out.absolutePath)
        handler.post(object : Runnable {
            override fun run() {
                if (done) return
                if (tf.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val pr = holder.progress / 100f
                    val el = (System.currentTimeMillis() - started) / 1000f
                    cb.onProgress(pr, if (pr > 0.03f) (el / pr * (1 - pr)).toInt() else -1)
                }
                handler.postDelayed(this, 500)
            }
        })
        return tf
    }
}

/**
 * v1.5 reference style: Gemini video understanding (Files API upload -> generateContent with the STYLE prompt), or the
 * local analyser when there is no key / quota (frames via MediaMetadataRetriever, audio via MediaCodec).
 */
object StyleRef {
    const val BASE = "https://generativelanguage.googleapis.com"

    fun analyze(ctx: Context, uri: Uri, status: (String) -> Unit): StyleProfile {
        if (Prefs.apiKey.isNotBlank()) {
            try { status("Gemini reference video dekh rahi hai…"); return gemini(ctx, uri) }
            catch (e: NetError) { status(if (e.code == 429) "Gemini quota khatam — local analysis kar rahi hoon…" else "Gemini se nahi hua — local analysis…") }
            catch (e: Exception) { status("Gemini se nahi hua — local analysis…") }
        }
        return local(ctx, uri)
    }

    /** v1.9 "Reference add karo": full local learning (cut rhythm, punch-ins, captions, loudness, music/SFX) with progress. */
    fun learnLocal(ctx: Context, uri: Uri, status: (String) -> Unit = {}): RefReport {
        val dur = AutoEditEngine.durationMs(ctx, uri).coerceAtLeast(1000)
        val use = min(dur, 75_000L)
        val r = MediaMetadataRetriever()
        val frames = ArrayList<StyleAnalyzer.Frame>()
        try {
            r.setDataSource(ctx, uri)
            var t = 0L; var lastPct = -1
            while (t < use) {
                val b = (if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 72, 128) else r.getFrameAtTime(t * 1000))
                if (b != null) { val s = Bitmap.createScaledBitmap(b, 72, 128, true); val px = IntArray(72 * 128); s.getPixels(px, 0, 72, 0, 0, 72, 128); frames.add(StyleAnalyzer.Frame(72, 128, px)) }
                val pct = (t * 100 / use).toInt(); if (pct / 10 != lastPct / 10) { lastPct = pct; status("Cuts aur zoom gin rahi hoon… $pct%") }
                t += 200
            }
        } finally { r.release() }
        status("Awaaz, music aur SFX sun rahi hoon…")
        val pcm = try { AutoEditEngine.decodeMono16k(ctx, uri, use) {} } catch (_: Exception) { ShortArray(0) }
        return RefLearn.analyze(frames, 5f, pcm, frames.size * 200L, "Reference")
    }

    fun local(ctx: Context, uri: Uri): StyleProfile {
        val dur = AutoEditEngine.durationMs(ctx, uri).coerceAtLeast(1000)
        val use = min(dur, 90_000L)
        val r = MediaMetadataRetriever()
        val frames = ArrayList<StyleAnalyzer.Frame>()
        try {
            r.setDataSource(ctx, uri)
            var t = 0L
            while (t < use) {
                val b = (if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 72, 128) else r.getFrameAtTime(t * 1000))
                if (b != null) { val s = Bitmap.createScaledBitmap(b, 72, 128, true); val px = IntArray(72 * 128); s.getPixels(px, 0, 72, 0, 0, 72, 128); frames.add(StyleAnalyzer.Frame(72, 128, px)) }
                t += 200
            }
        } finally { r.release() }
        val pcm = try { AutoEditEngine.decodeMono16k(ctx, uri, use) {} } catch (_: Exception) { ShortArray(0) }
        return StyleAnalyzer.analyze(frames, 5f, pcm, use).first
    }

    private fun conn(url: String, method: String, headers: Map<String, String>): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 20000; c.readTimeout = 120000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        return c
    }

    private fun read(c: HttpURLConnection): String {
        val code = c.responseCode
        val s = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        if (code !in 200..299) throw NetError(code, s.take(200))
        return s
    }

    /** Files API resumable upload, wait for ACTIVE, then ask for the STYLE PROFILE JSON. */
    fun gemini(ctx: Context, uri: Uri, base: String = BASE, key: String = Prefs.apiKey): StyleProfile {
        val mime = ctx.contentResolver.getType(uri) ?: "video/mp4"
        val len = ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it > 0 } ?: ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().size.toLong() }
        val fileUri = upload(base, key, mime, len) { ctx.contentResolver.openInputStream(uri)!! }
        return profileFor(base, key, fileUri, mime)
    }

    fun upload(base: String, key: String, mime: String, len: Long, open: () -> java.io.InputStream): String {
        val h = mapOf("x-goog-api-key" to key)
        val c = conn("$base/upload/v1beta/files", "POST", h + mapOf("X-Goog-Upload-Protocol" to "resumable", "X-Goog-Upload-Command" to "start",
            "X-Goog-Upload-Header-Content-Length" to len.toString(), "X-Goog-Upload-Header-Content-Type" to mime, "Content-Type" to "application/json"))
        c.doOutput = true
        c.outputStream.use { it.write("{\"file\":{\"display_name\":\"jarvis_reference\"}}".toByteArray()) }
        read(c)
        val up = c.getHeaderField("X-Goog-Upload-URL") ?: c.getHeaderField("x-goog-upload-url") ?: throw NetError(0, "no upload url")
        val u = conn(up, "POST", h + mapOf("X-Goog-Upload-Offset" to "0", "X-Goog-Upload-Command" to "upload, finalize", "Content-Length" to len.toString()))
        u.doOutput = true; u.setFixedLengthStreamingMode(len)
        open().use { inp -> u.outputStream.use { inp.copyTo(it) } }
        val file = JSONObject(read(u)).optJSONObject("file") ?: throw NetError(0, "no file")
        val name = file.optString("name"); var state = file.optString("state"); val fu = file.optString("uri")
        var waited = 0
        while (state == "PROCESSING" && waited < 120) {
            Thread.sleep(2000); waited += 2
            state = JSONObject(read(conn("$base/v1beta/$name", "GET", h))).optString("state")
        }
        if (state == "FAILED") throw NetError(0, "file failed")
        return fu
    }

    fun profileFor(base: String, key: String, fileUri: String, mime: String): StyleProfile {
        var quota = false; var last: Exception? = null
        for (model in LinkedHashSet(FridayAi.MODELS)) {
            try {
                val body = JSONObject()
                    .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", ProAi.STYLE_SYS))))
                    .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
                        .put(JSONObject().put("file_data", JSONObject().put("mime_type", mime).put("file_uri", fileUri)))
                        .put(JSONObject().put("text", "Describe this video's editing style. JSON only.")))))
                    .put("generationConfig", JSONObject().put("temperature", 0.2).put("responseMimeType", "application/json"))
                val c = conn("$base/v1beta/models/$model:generateContent", "POST", mapOf("x-goog-api-key" to key, "Content-Type" to "application/json"))
                c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) }
                val text = ProEngine.textOf(read(c))
                if (text.contains("{")) return StyleProfile.fromJson(text, "gemini")
            } catch (e: NetError) { last = e; if (e.code == 429) quota = true; if (e.code == 401 || e.code == 403) throw e }
            catch (e: Exception) { last = e }
        }
        if (quota) throw NetError(429, "quota")
        throw last ?: NetError(0, "failed")
    }
}
