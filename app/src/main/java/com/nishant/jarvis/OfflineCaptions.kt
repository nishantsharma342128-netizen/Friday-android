package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * v1.8 captions WITHOUT a Gemini key: the phone's own speech recogniser (Android 13+ can listen to an audio stream
 * instead of the mic, EXTRA_AUDIO_SOURCE). Each detected speech span is recognised separately, so every phrase gets
 * the span's real start/end; words are spread inside it (Transcript.wordsFromPhrases). Best effort and labelled as
 * "offline/approx" — if the phone has no recogniser the editor says captions need a Gemini key.
 */
object OfflineCaptions {
    /** Speech spans grouped into recognition chunks of <= [maxMs] (long spans are split). Pure. */
    fun chunks(speech: List<Span>, maxMs: Long = 9_000, minMs: Long = 400): List<Span> {
        val out = ArrayList<Span>()
        for (s in speech) {
            if (s.len < minMs) continue
            var a = s.s
            while (s.e - a > maxMs) { out.add(Span(a, a + maxMs)); a += maxMs }
            if (s.e - a >= minMs) out.add(Span(a, s.e)) else if (out.isNotEmpty() && out.last().e == a) out[out.size - 1] = Span(out.last().s, s.e)
        }
        return out
    }

    /** Plan JSON in the same shape Gemini returns, so captions/B-roll/hook reuse one path. Pure. */
    fun planJson(phrases: List<Pair<Span, String>>): String {
        val segs = JSONArray()
        for ((sp, t) in phrases) if (t.isNotBlank()) segs.put(JSONObject().put("s", sp.s / 1000.0).put("e", sp.e / 1000.0).put("t", t.trim()))
        val first = phrases.firstOrNull { it.second.isNotBlank() }?.second?.trim()?.split(Regex("\\s+"))?.take(5)?.joinToString(" ") ?: ""
        return JSONObject().put("segments", segs).put("hook", first).put("source", "offline").toString()
    }

    fun available(ctx: Context): Boolean = Build.VERSION.SDK_INT >= 33 && try { SpeechRecognizer.isRecognitionAvailable(ctx) } catch (_: Throwable) { false }

    /** Blocking (worker thread). Returns plan JSON or null; [why] gets the reason on failure. */
    fun transcribe(ctx: Context, pcm: ShortArray, speech: List<Span>, why: (String) -> Unit, progress: (Float) -> Unit): String? {
        if (Build.VERSION.SDK_INT < 33) { why("Android 13+ chahiye"); return null }
        if (!available(ctx)) { why("phone mein speech recogniser nahi"); return null }
        val parts = chunks(speech).take(40)
        if (parts.isEmpty()) { why("speech nahi mili"); return null }
        val main = Handler(Looper.getMainLooper())
        val phrases = ArrayList<Pair<Span, String>>()
        val started = System.currentTimeMillis()
        var errors = 0; var lastErr = 0
        for ((i, sp) in parts.withIndex()) {
            if (System.currentTimeMillis() - started > 150_000) break
            progress(i / parts.size.toFloat())
            val a = (sp.s * 16).toInt().coerceIn(0, pcm.size); val b = (sp.e * 16).toInt().coerceIn(a, pcm.size)
            if (b - a < 16 * 300) continue
            val text = AtomicReference<String?>(null)
            val err = AtomicReference<Int?>(null)
            val done = CountDownLatch(1)
            val pipe = ParcelFileDescriptor.createPipe()
            var rec: SpeechRecognizer? = null
            main.post {
                try {
                    rec = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
                    rec!!.setRecognitionListener(object : RecognitionListener {
                        override fun onResults(r: Bundle?) { text.set(r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()); done.countDown() }
                        override fun onError(e: Int) { err.set(e); done.countDown() }
                        override fun onReadyForSpeech(p: Bundle?) {}
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(v: Float) {}
                        override fun onBufferReceived(b: ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onPartialResults(p: Bundle?) {}
                        override fun onEvent(t: Int, p: Bundle?) {}
                    })
                    val it = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 600L)
                    rec!!.startListening(it)
                } catch (e: Throwable) { err.set(-1); done.countDown() }
            }
            // feed the chunk (+0.6 s silence so the recogniser hears an end), then close the pipe
            val feeder = Thread {
                try {
                    FileOutputStream(pipe[1].fileDescriptor).use { os ->
                        val buf = java.nio.ByteBuffer.allocate((b - a + 9600) * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        for (k in a until b) buf.putShort(pcm[k]); for (k in 0 until 9600) buf.putShort(0)
                        os.write(buf.array())
                    }
                } catch (_: Throwable) {} finally { try { pipe[1].close() } catch (_: Throwable) {} }
            }
            feeder.start()
            val ok = done.await(20, TimeUnit.SECONDS)
            main.post { try { rec?.cancel(); rec?.destroy() } catch (_: Throwable) {} }
            try { pipe[0].close() } catch (_: Throwable) {}
            val t = text.get()
            if (ok && !t.isNullOrBlank()) phrases.add(sp to t) else { errors++; lastErr = err.get() ?: 0 }
            if (i >= 2 && phrases.isEmpty()) { why("recogniser ne kuch nahi suna (error $lastErr)"); return null }
        }
        progress(1f)
        if (phrases.isEmpty()) { why("recogniser fail (error $lastErr)"); return null }
        return planJson(phrases)
    }
}
