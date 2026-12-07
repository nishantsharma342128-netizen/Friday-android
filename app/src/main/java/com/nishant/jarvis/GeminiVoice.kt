package com.nishant.jarvis

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * v1.57 "Gemini awaaz": JARVIS = Charon, EDITH = Sulafat, FRIDAY = Aoede through the Gemini Live API with HIS AI Brain
 * Gemini key. Every line Assistant speaks comes here first when [route] says so; no audio within 4 s / no internet /
 * limit khatam → [Listener.onFallback] and Assistant speaks it with the v1.56 default voice (natural or phone), exactly once.
 * Fully received short lines are saved as AAC (.m4a, ~20 KB per 5 s) in cache/gvoice and replay instantly, offline too.
 */
object GeminiVoice {
    private const val TAG = "GeminiVoice"
    interface Listener { fun onStart(id: String); fun onDone(id: String); fun onFallback(id: String, why: String) }

    private val main = Handler(Looper.getMainLooper())
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "gemini-voice").apply { isDaemon = true } }
    private val gen = AtomicInteger(0)
    private val saver = Executors.newSingleThreadExecutor { r -> Thread(r, "gemini-voice-save").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val released = ConcurrentHashMap<String, CountDownLatch>()
    @Volatile private var app: Context? = null
    @Volatile private var curPlayer: MediaPlayer? = null
    @Volatile var lastError: String = ""; private set

    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_gemini_voice", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ settings
    fun hasKey(): Boolean = try { Prefs.apiKey.isNotBlank() } catch (_: Throwable) { false }
    /** The switch (More settings › Awaaz). Default ON when a Gemini key is in AI Brain. */
    fun on(ctx: Context): Boolean = GeminiVoiceCore.isOn(if (sp(ctx).contains("on")) sp(ctx).getBoolean("on", true) else null, hasKey())
    fun switchValue(ctx: Context): Boolean = if (sp(ctx).contains("on")) sp(ctx).getBoolean("on", true) else true
    fun setOn(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("on", v).apply(); if (!v) stop() }
    fun book(ctx: Context): GeminiVoiceCore.QuotaBook = GeminiVoiceCore.QuotaBook.decode(sp(ctx).getString("book", null))
    fun clearLimits(ctx: Context) = sp(ctx).edit().remove("book").apply()
    fun linesToday(ctx: Context): Int { val s = sp(ctx); return if (s.getString("day", "") == GeminiVoiceCore.ptDay(System.currentTimeMillis())) s.getInt("count", 0) else 0 }
    private fun countLine(ctx: Context) { val s = sp(ctx); val d = GeminiVoiceCore.ptDay(System.currentTimeMillis())
        val n = if (s.getString("day", "") == d) s.getInt("count", 0) else 0; s.edit().putString("day", d).putInt("count", n + 1).apply() }

    /** One status line for Settings: lines today, limit state, cache size. */
    fun status(ctx: Context): String {
        val now = System.currentTimeMillis()
        val b = book(ctx); val until = b.blockedUntil(now)
        val lim = when {
            !hasKey() -> "Gemini key nahi — AI Brain mein daalo"
            until > now -> GeminiVoiceCore.why(b.reason(now)) + " · wapas " + GeminiVoiceCore.resetLabel(until, now)
            else -> "Limit theek hai"
        }
        val (n, bytes) = cacheStats(ctx)
        return "Aaj Gemini se ${linesToday(ctx)} nayi lines · $lim\nSaved lines: $n (${GeminiVoiceCore.mb(bytes)} / 30 MB) — dobara bolne pe turant, free"
    }

    // ------------------------------------------------------------------ routing
    /** The persona's Gemini voice when this line should go to Gemini first (else null = v1.56 path directly). */
    fun route(ctx: Context, persona: String?, text: String): GeminiVoiceCore.PVoice? {
        val pv = GeminiVoiceCore.voiceFor(persona) ?: return null
        if (!on(ctx)) return null
        if (GeminiVoiceCore.cacheable(text) && cacheFile(ctx, GeminiVoiceCore.cacheKey(pv.persona, pv.voice, text)).exists()) return pv
        return if (GeminiVoiceCore.gate(true, true, NaturalVoice.online(ctx), book(ctx), System.currentTimeMillis()) == null) pv else null
    }

    fun speak(ctx: Context, id: String, text: String, pv: GeminiVoiceCore.PVoice, l: Listener) {
        app = ctx.applicationContext
        val g = gen.get()
        released[id] = CountDownLatch(1)
        exec.execute {
            val c = app ?: return@execute
            val stopped = { gen.get() != g }
            if (stopped()) { released.remove(id); return@execute }
            val out = object : GeminiVoiceEngine.Out {
                override fun start(id: String) { main.post { if (!stopped()) l.onStart(id) } }
                override fun done(id: String) { main.post { l.onDone(id) } }
                override fun fallback(id: String, why: GeminiVoiceCore.Fail) { lastError = GeminiVoiceCore.why(why); main.post { l.onFallback(id, GeminiVoiceCore.why(why)) } }
            }
            val r = try { engine(c).run(GeminiVoiceEngine.Job(id, text, pv, out), stopped) }
                catch (e: Throwable) { Log.w(TAG, "engine: " + GeminiVoiceCore.redact(e.message, Prefs.apiKey)); out.fallback(id, GeminiVoiceCore.Fail.OTHER); GeminiVoiceEngine.Result.FALLBACK }
            // the old voice is speaking this line now — wait for it so the next Gemini line does not talk over it
            if (r == GeminiVoiceEngine.Result.FALLBACK && !stopped()) try { released[id]?.await(25_000L + text.length * 140L, TimeUnit.MILLISECONDS) } catch (_: Throwable) {}
            released.remove(id)
        }
    }

    /** Assistant finished an utterance (any voice). */
    fun release(id: String) { released[id]?.countDown() }

    fun stop() {
        gen.incrementAndGet()
        try { eng?.abort() } catch (_: Throwable) {}
        try { curPlayer?.stop() } catch (_: Throwable) {}
        for (l in released.values) l.countDown()
    }

    fun busy(): Boolean = released.isNotEmpty()

    /** Settings ▶: play the persona's Gemini voice once (saved after the first time). */
    fun preview(ctx: Context, persona: String, onResult: (String) -> Unit) = preview(ctx, persona, null, onResult)

    /** v1.63 ▶ for ANY Gemini voice in the picker ([voice] null = the persona's pick): first play live, then from the phone's cache (offline). */
    fun preview(ctx: Context, persona: String, voice: String?, onResult: (String) -> Unit) {
        val pv = (if (voice != null) GeminiVoiceCore.pv(persona, voice) else GeminiVoiceCore.voiceFor(persona)) ?: return
        val line = GeminiVoiceCore.sampleLine(persona)
        stop()
        speak(ctx, "preview_${persona}_${System.nanoTime()}", line, pv, object : Listener {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { onResult("") }
            override fun onFallback(id: String, why: String) { release(id); onResult(why) }
        })
    }

    // ------------------------------------------------------------------ wiring
    @Volatile private var eng: GeminiVoiceEngine? = null
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    }

    private fun engine(ctx: Context): GeminiVoiceEngine = eng ?: GeminiVoiceEngine(OkTransport(), { TrackPlayer() }, FileCache(ctx), object : GeminiVoiceEngine.Env {
        override fun on() = on(ctx)
        override fun key() = Prefs.apiKey
        override fun online() = NaturalVoice.online(ctx)
        override fun book() = book(ctx)
        override fun saveBook(b: GeminiVoiceCore.QuotaBook) = sp(ctx).edit().putString("book", b.encode()).apply()
        override fun countLine() = countLine(ctx)
        override fun log(s: String) { Log.i(TAG, GeminiVoiceCore.redact(s, Prefs.apiKey)) }
    }).also { eng = it }

    private class OkTransport : GeminiVoiceEngine.Transport {
        override fun open(url: String, setupJson: String, sink: (GeminiVoiceEngine.Event) -> Unit): GeminiVoiceEngine.Conn {
            val ws = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send(setupJson) }
                override fun onMessage(webSocket: WebSocket, text: String) { sink(GeminiVoiceEngine.Event.Frame(text)) }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) { sink(GeminiVoiceEngine.Event.Frame(bytes.utf8())) }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { sink(GeminiVoiceEngine.Event.Closed(code, reason)); try { webSocket.close(1000, null) } catch (_: Throwable) {} }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val body = try { response?.body?.string()?.take(400) } catch (_: Throwable) { null }
                    sink(GeminiVoiceEngine.Event.Failed(response?.code ?: 0, listOfNotNull(body, t.message).joinToString(" · ")))
                }
            })
            return object : GeminiVoiceEngine.Conn {
                override fun send(text: String) = ws.send(text)
                override fun close() { try { ws.close(1000, null) } catch (_: Throwable) {}; ws.cancel() }
            }
        }
    }

    /** Streams 24 kHz 16-bit mono PCM to the speaker as it arrives (same music stream the phone voice uses). */
    private class TrackPlayer : GeminiVoiceEngine.Player {
        private val min = AudioTrack.getMinBufferSize(GeminiVoiceCore.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        private val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(GeminiVoiceCore.SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, GeminiVoiceCore.SAMPLE_RATE))   // ~0.5 s
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        @Volatile private var dead = false
        private var frames = 0L
        init { track.play() }
        override fun write(pcm: ByteArray): Boolean {
            if (dead) return false
            var off = 0
            while (off < pcm.size && !dead) { val n = track.write(pcm, off, pcm.size - off, AudioTrack.WRITE_BLOCKING); if (n <= 0) return false; off += n }
            frames += pcm.size / 2
            try { BuddyLevel.feed(pcm) } catch (_: Throwable) {}   // v1.66: Desk Buddy mouth follows ISHA's voice
            return !dead
        }
        override fun drain() {
            val end = System.currentTimeMillis() + frames * 1000L / GeminiVoiceCore.SAMPLE_RATE + 1500L
            // a short line may never fill the buffer: pad with silence so the hardware starts / flushes it
            try { if (!dead) track.write(ByteArray(GeminiVoiceCore.SAMPLE_RATE / 5), 0, GeminiVoiceCore.SAMPLE_RATE / 5, AudioTrack.WRITE_BLOCKING) } catch (_: Throwable) {}
            while (!dead && System.currentTimeMillis() < end) {
                val head = try { track.playbackHeadPosition.toLong() and 0xffffffffL } catch (_: Throwable) { frames }
                if (head >= frames) break
                try { Thread.sleep(30) } catch (_: InterruptedException) { break }
            }
        }
        override fun release() { if (dead) return; dead = true; try { track.pause(); track.flush(); track.stop() } catch (_: Throwable) {}; try { track.release() } catch (_: Throwable) {} }
    }

    // ------------------------------------------------------------------ cache (cacheDir/gvoice/<key>.m4a, LRU 30 MB)
    fun cacheDir(ctx: Context): File = File(ctx.cacheDir, "gvoice").apply { mkdirs() }
    private fun cacheFile(ctx: Context, key: String) = File(cacheDir(ctx), "$key.m4a")
    fun cacheStats(ctx: Context): Pair<Int, Long> { val fs = cacheDir(ctx).listFiles { f -> f.name.endsWith(".m4a") } ?: emptyArray(); return fs.size to fs.sumOf { it.length() } }
    fun clearCache(ctx: Context): Long { var n = 0L; cacheDir(ctx).listFiles()?.forEach { n += it.length(); it.delete() }; return n }

    private class FileCache(val ctx: Context) : GeminiVoiceEngine.Cache {
        override fun play(key: String, onStart: () -> Unit, stopped: () -> Boolean): Boolean {
            val f = cacheFile(ctx, key)
            if (!f.exists() || f.length() < 200) return false
            val done = CountDownLatch(1)
            var ok = true
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                mp.setDataSource(f.path)
                mp.setOnCompletionListener { done.countDown() }
                mp.setOnErrorListener { _, _, _ -> ok = false; done.countDown(); true }
                mp.prepare()
                curPlayer = mp
                mp.start()
                f.setLastModified(System.currentTimeMillis())   // LRU: used just now
                onStart()
                val end = System.currentTimeMillis() + mp.duration.coerceAtLeast(500) + 2500L
                while (!done.await(100, TimeUnit.MILLISECONDS)) { if (stopped() || System.currentTimeMillis() > end) break }
                return true
            } catch (e: Throwable) {
                Log.w(TAG, "cache play: ${e.message}"); try { f.delete() } catch (_: Throwable) {}
                return false
            } finally { curPlayer = null; try { mp.release() } catch (_: Throwable) {} ; if (!ok) try { f.delete() } catch (_: Throwable) {} }
        }

        override fun put(key: String, pcm: ByteArray) {
            if (pcm.size < GeminiVoiceCore.SAMPLE_RATE / 2) return
            val f = cacheFile(ctx, key)
            saver.execute { if (encodeM4a(pcm, f)) evict() }   // off the voice thread: the next line is not held up
        }

        private fun evict() {
            val fs = cacheDir(ctx).listFiles { x -> x.name.endsWith(".m4a") } ?: return
            val drop = GeminiVoiceCore.evict(fs.map { GeminiVoiceCore.Entry(it.name, it.length(), it.lastModified()) }).toSet()
            fs.filter { it.name in drop }.forEach { it.delete() }
        }
    }

    /** 16-bit mono 24 kHz PCM → AAC-LC 32 kbps in an .m4a (MediaCodec + MediaMuxer, both built into Android). */
    fun encodeM4a(pcm: ByteArray, out: File): Boolean {
        val tmp = File(out.path + ".tmp")
        var codec: MediaCodec? = null; var mux: MediaMuxer? = null; var muxStarted = false
        try {
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, GeminiVoiceCore.SAMPLE_RATE, 1)
            fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
            fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)
            val cd = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC); codec = cd
            cd.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); cd.start()
            val mx = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); mux = mx
            var track = -1; var inOff = 0; var inDone = false; var outDone = false
            val info = MediaCodec.BufferInfo()
            val t0 = System.currentTimeMillis()
            while (!outDone && System.currentTimeMillis() - t0 < 20_000L) {
                if (!inDone) {
                    val ii = cd.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val b = cd.getInputBuffer(ii)!!; b.clear()
                        val n = minOf(b.remaining(), 4096, pcm.size - inOff) and 1.inv()
                        val pts = inOff.toLong() * 1_000_000L / (GeminiVoiceCore.SAMPLE_RATE * 2L)
                        if (n <= 0) { cd.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { b.put(pcm, inOff, n); cd.queueInputBuffer(ii, 0, n, pts, 0); inOff += n }
                    }
                }
                val oi = cd.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mx.addTrack(cd.outputFormat); mx.start(); muxStarted = true }
                else if (oi >= 0) {
                    val ob = cd.getOutputBuffer(oi)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxStarted && ob != null) { ob.position(info.offset); ob.limit(info.offset + info.size); mx.writeSampleData(track, ob, info) }
                    cd.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
            }
            try { cd.stop() } catch (_: Throwable) {}
            if (muxStarted) mx.stop()
            mx.release(); mux = null
            cd.release(); codec = null
            if (!outDone || !muxStarted || tmp.length() < 200) { tmp.delete(); return false }
            return tmp.renameTo(out)
        } catch (e: Throwable) {
            Log.w(TAG, "encode: ${e.message}")
            try { codec?.release() } catch (_: Throwable) {}
            try { if (muxStarted) mux?.stop() } catch (_: Throwable) {}
            try { mux?.release() } catch (_: Throwable) {}
            tmp.delete(); return false
        }
    }
}
