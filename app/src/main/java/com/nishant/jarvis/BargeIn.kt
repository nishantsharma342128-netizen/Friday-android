package com.nishant.jarvis

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import kotlin.math.sqrt

/**
 * v0.8.0 barge-in (Nishant, Nov 12 3:53 PM: "jab mai bolu to friday bich mai ruk jaye"): while Friday's reply is playing,
 * a light mic watch listens for Nishant starting to speak. When his voice is loud for a sustained stretch, the reply
 * stops and the command listen starts (Gemini Live input when on, else the phone recognizer).
 *
 * Echo: the watch uses the VOICE_COMMUNICATION source (the phone's echo cancel where it exists), ignores the first
 * [GRACE_MS] of the reply, and needs RMS above max([MIN_RMS], 4 x the room's floor) for [NEED_MS]. Speaker echo can
 * still trip it on some phones; that is stated in the report, not hidden. Not tested on a phone.
 */
object BargeIn {
    private const val RATE = 16000
    private const val FRAME = 320          // 20 ms of 16-bit mono
    private const val GRACE_MS = 900L      // the first words of the reply are not checked
    private const val NEED_MS = 240L       // loud this long = speech, not a click or a cough
    private const val MIN_RMS = 1500.0

    @Volatile private var gen = 0
    @Volatile private var running = false

    /** Start watching while a reply plays. [onSpeech] runs on a background thread, once. */
    @SuppressLint("MissingPermission")
    fun arm(maxMs: Long, onSpeech: () -> Unit) {
        if (!Prefs.bargeIn || !Assistant.hasMic()) return
        val my = ++gen
        running = true
        Thread({ watch(my, maxMs, onSpeech) }, "barge-in").start()
    }

    /** Stop watching (reply finished, or stopped). The watch thread releases its recorder itself. */
    fun disarm() { gen++; running = false }

    private fun watch(my: Int, maxMs: Long, onSpeech: () -> Unit) {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) } catch (_: Throwable) {}
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, FRAME * 2 * 4))
        } catch (_: Throwable) { null } ?: return
        if (rec.state != AudioRecord.STATE_INITIALIZED) { try { rec.release() } catch (_: Throwable) {}; return }
        val buf = ShortArray(FRAME)
        var floor = 300.0
        var loudSince = -1L
        val t0 = System.currentTimeMillis()
        var fired = false
        try {
            rec.startRecording()
            while (my == gen && running && System.currentTimeMillis() - t0 < maxMs) {
                val n = rec.read(buf, 0, FRAME)
                if (n <= 0) { Thread.sleep(10); continue }
                var s = 0.0
                for (i in 0 until n) { val v = buf[i].toDouble(); s += v * v }
                val rms = sqrt(s / n)
                val now = System.currentTimeMillis()
                if (now - t0 < GRACE_MS) { floor = floor * 0.9 + rms * 0.1; continue }
                val thr = maxOf(MIN_RMS, floor * 4.0)
                if (rms > thr) {
                    if (loudSince < 0) loudSince = now
                    if (now - loudSince >= NEED_MS) { fired = true; break }
                } else {
                    loudSince = -1
                    floor = floor * 0.95 + rms * 0.05
                }
            }
        } catch (_: Throwable) {
        } finally {
            try { rec.stop() } catch (_: Throwable) {}
            try { rec.release() } catch (_: Throwable) {}
        }
        if (fired && my == gen) { running = false; onSpeech() }
    }
}
