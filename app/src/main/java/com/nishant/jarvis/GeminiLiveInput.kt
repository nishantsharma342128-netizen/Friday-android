package com.nishant.jarvis

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * v0.6.0 Friday live voice INPUT. The mic streams as native audio straight to Gemini Live (the same Live endpoint and
 * models GeminiVoice already uses for Friday's voice output), and Gemini's input transcript comes back as the words
 * Friday routes through the normal chat path (text, phone actions, editing, coding, memory). Friday's spoken reply
 * still goes out through the Gemini Live voice (GeminiVoice). The model's own audio reply is discarded here.
 * Any failure (no key, no socket, model refused, mic error) calls onFail and the caller falls back to the phone recognizer.
 */
object GeminiLiveInput {
    private const val TAG = "GeminiLiveInput"
    interface Callbacks {
        fun onPartial(id: Int, text: String)
        fun onFinal(id: Int, text: String)
        fun onFail(id: Int, why: String)
    }

    private const val RATE = 16000
    private const val CHUNK_BYTES = 3200          // 100 ms of 16 kHz 16-bit mono PCM
    private const val NO_SPEECH_MS = 9000L        // nothing heard in this long → end with empty
    private const val MAX_MS = 25000L             // hard stop for one command
    private const val IDLE_FINAL_MS = 2200L       // transcript has stopped growing → it is final
    /** v0.9.3: a socket that connects but never sends setupComplete used to hang the listen (orb on 'listening', no mic, no line). */
    private const val SETUP_MS = 1500L   // v0.9.4: was 5000; only used when "Live voice" is switched ON
    private val setupWatch = Handler(Looper.getMainLooper())

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    private val lock = Any()
    @Volatile private var current: Session? = null

    /** The switch: default ON when a Gemini key is in AI Brain (shared prefs "friday_live_input" · "on"). */
    fun wanted(ctx: Context): Boolean =
        try { Prefs.apiKey.isNotBlank() && ctx.getSharedPreferences("friday_live_input", Context.MODE_PRIVATE).getBoolean("on", false) }   // v0.9.4: default OFF — phone mic opens at once
        catch (_: Throwable) { false }

    fun setOn(ctx: Context, v: Boolean) { ctx.getSharedPreferences("friday_live_input", Context.MODE_PRIVATE).edit().putBoolean("on", v).apply(); if (!v) stop() }

    fun isOn(ctx: Context): Boolean = ctx.getSharedPreferences("friday_live_input", Context.MODE_PRIVATE).getBoolean("on", false)

    private class Session(val id: Int, val cb: Callbacks, val modelIdx: Int) {
        @Volatile var ws: WebSocket? = null
        @Volatile var rec: AudioRecord? = null
        @Volatile var running = true
        @Volatile var setupDone = false
        @Volatile var finished = false
        @Volatile var lastTextAt = 0L
        val text = StringBuilder()
        val startedAt = System.currentTimeMillis()
        var key = ""
        var ctx: Context? = null
    }

    /** Starts one command listen. Returns false when it cannot start at all (no key). id is the caller's generation. */
    fun start(ctx: Context, id: Int, cb: Callbacks): Boolean {
        MicDiag.init(ctx)
        val key = try { Prefs.apiKey.trim() } catch (_: Throwable) { "" }
        if (key.isEmpty()) { MicDiag.note("live", "no key, phone mic"); return false }
        stop()
        val s = Session(id, cb, 0)
        s.key = key
        s.ctx = ctx.applicationContext
        synchronized(lock) { current = s }
        open(s)
        return true
    }

    /** Ends the current listen without a result (mic button, new command, screen change). */
    fun stop() {
        val s = synchronized(lock) { val c = current; current = null; c } ?: return
        s.running = false
        s.finished = true
        teardown(s)
    }

    private fun teardown(s: Session) {
        try { s.rec?.stop() } catch (_: Throwable) {}
        try { s.rec?.release() } catch (_: Throwable) {}
        s.rec = null
        try { s.ws?.close(1000, null) } catch (_: Throwable) {}
    }

    private fun open(s: Session) {
        val model = GeminiVoiceCore.MODELS.getOrNull(s.modelIdx)
        if (model == null) { fail(s, "Gemini Live model nahi mila"); return }
        val req = Request.Builder().url(GeminiVoiceCore.url(s.key)).build()
        s.ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(setupJson(model))
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (s !== current) return
                try { handle(s, JSONObject(text)) } catch (e: Exception) { Log.w(TAG, "parse", e) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (s !== current || s.finished) return
                if (!s.setupDone) { retryNextModel(s, "socket: ${t.message ?: "?"}"); return }
                if (s.text.isNotBlank()) finish(s) else fail(s, "socket: ${t.message ?: "?"}")
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (s !== current || s.finished) return
                if (s.text.isNotBlank()) finish(s) else if (!s.setupDone) retryNextModel(s, "closed $code") else fail(s, "closed $code")
            }
        })
        // v0.9.3: no setupComplete within SETUP_MS → this listen is over (the caller falls back to the phone mic, and says so)
        setupWatch.postDelayed({
            if (s === current && !s.setupDone && !s.finished) { MicDiag.note("live", "no setupComplete in ${SETUP_MS} ms (model $model)"); fail(s, "setup timeout") }
        }, SETUP_MS)
    }

    private fun retryNextModel(s: Session, why: String) {
        val next = Session(s.id, s.cb, s.modelIdx + 1)
        next.key = s.key; next.ctx = s.ctx
        if (next.modelIdx >= GeminiVoiceCore.MODELS.size) { fail(s, why); return }
        synchronized(lock) { if (current !== s) return; current = next }
        s.finished = true   // the old socket is done: its late callbacks are ignored
        try { s.ws?.cancel() } catch (_: Throwable) {}
        open(next)
    }

    private fun setupJson(model: String): String =
        "{\"setup\":{\"model\":\"models/${GeminiVoiceCore.esc(model)}\"," +
        "\"generationConfig\":{\"responseModalities\":[\"AUDIO\"]}," +
        "\"systemInstruction\":{\"parts\":[{\"text\":\"You are a speech transcriber. Write down exactly what the user says, in the words they used " +
        "(Hindi, English or Hinglish). Never answer, never add words, never comment.\"}]}," +
        "\"inputAudioTranscription\":{}}}"

    private fun handle(s: Session, j: JSONObject) {
        if (j.has("setupComplete")) {
            s.setupDone = true
            startMic(s)
            s.lastTextAt = System.currentTimeMillis()
            scheduleWatchdog(s)
            return
        }
        if (j.has("error")) { if (s.text.isNotBlank()) finish(s) else retryNextModel(s, "error"); return }
        val sc = j.optJSONObject("serverContent") ?: return
        val tr = sc.optJSONObject("inputTranscription")
        if (tr != null) {
            val t = tr.optString("text", "")
            if (t.isNotEmpty()) {
                synchronized(s.text) { s.text.append(t) }
                s.lastTextAt = System.currentTimeMillis()
                val now = s.text.toString().trim()
                s.cb.onPartial(s.id, now)
            }
        }
        // the user's turn is final once the model starts answering (we discard that answer) or the turn completes
        val answering = sc.has("modelTurn") || sc.optBoolean("turnComplete", false) || sc.optBoolean("generationComplete", false)
        if (answering && s.text.isNotBlank()) finish(s)
    }

    private fun scheduleWatchdog(s: Session) {
        val t = Thread {
            while (s.running && !s.finished) {
                try { Thread.sleep(150) } catch (_: InterruptedException) { break }
                val now = System.currentTimeMillis()
                val heard = synchronized(s.text) { s.text.isNotBlank() }
                if (now - s.startedAt > MAX_MS) { finish(s); break }
                if (heard && now - s.lastTextAt > IDLE_FINAL_MS) { finish(s); break }
                if (!heard && now - s.startedAt > NO_SPEECH_MS) { finish(s); break }
            }
        }
        t.name = "friday-live-watch"
        t.isDaemon = true
        t.start()
    }

    private fun finish(s: Session) {
        synchronized(lock) {
            if (s.finished) return
            s.finished = true
            if (current === s) current = null
        }
        s.running = false
        val text = synchronized(s.text) { s.text.toString().trim() }
        teardown(s)
        s.cb.onFinal(s.id, text)
    }

    private fun fail(s: Session, why: String) {
        synchronized(lock) {
            if (s.finished) return
            s.finished = true
            if (current === s) current = null
        }
        s.running = false
        teardown(s)
        MicDiag.note("live", "fail: $why")
        s.cb.onFail(s.id, why)
    }

    @SuppressLint("MissingPermission")
    private fun startMic(s: Session) {
        try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) { fail(s, "mic buffer"); return }
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, CHUNK_BYTES * 4))
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); fail(s, "mic: busy"); return }
            s.rec = rec
            rec.startRecording()
            MicDiag.note("live", "mic start, AudioRecord recording at ${RATE} Hz")
            Thread({
                val buf = ByteArray(CHUNK_BYTES)
                while (s.running && !s.finished) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n < 0) { MicDiag.note("live", "AudioRecord.read returned $n, mic loop ends"); break }
                    if (n == 0) continue
                    val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                    val msg = "{\"realtimeInput\":{\"audio\":{\"mimeType\":\"audio/pcm;rate=$RATE\",\"data\":\"$b64\"}}}"
                    try { s.ws?.send(msg) } catch (_: Throwable) {}
                }
            }, "friday-live-mic").apply { isDaemon = true }.start()
        } catch (e: Exception) {
            Log.w(TAG, "mic", e)
            MicDiag.note("live", "startMic exception ${e.javaClass.simpleName}: ${e.message}")
            fail(s, "mic: ${e.message ?: "?"}")
        }
    }
}
