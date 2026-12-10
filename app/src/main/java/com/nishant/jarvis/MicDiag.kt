package com.nishant.jarvis

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v0.9.3 — every mic start and every mic failure in one place.
 * A failure puts one short line on the orb (a SYS log line with the overlay prefix) and appends the same line, with a
 * timestamp, to friday_mic.log in the app's files directory. A normal start or a handled recognizer error is written to
 * the file only. The file is capped at 256 KB (the old half is dropped when it fills).
 */
object MicDiag {
    const val FILE = "friday_mic.log"
    private const val TAG = "FridayMic"
    private const val MAX_BYTES = 256L * 1024L
    @Volatile private var dir: File? = null
    private val lock = Any()

    fun init(ctx: Context) { try { if (dir == null) dir = ctx.applicationContext.filesDir } catch (_: Throwable) {} }

    /** The file-only line: a start, a handled step, a fallback that is not a failure. */
    fun note(step: String, detail: String) = write("$step | $detail")

    /** A failure: one readable line on the orb and in the file. */
    fun fail(step: String, human: String, detail: String = "") {
        val line = if (detail.isBlank()) human else "$human · $detail"
        write("FAIL $step | $line")
        try { Assistant.addLog("SYS", VoiceMiss.OVERLAY_PREFIX + line) } catch (_: Throwable) {}
    }

    /** A recognizer error: silence and no-match are normal (the orb already says "kuch suna nahi"); the rest is a visible failure. */
    fun recognizerError(origin: String, mode: String, code: Int, maxRms: Float) {
        val detail = "code $code (${VoiceMiss.name(code)}) · $origin · max level ${String.format(Locale.ROOT, "%.2f", maxRms)}"
        if (VoiceMiss.isNoSpeech(code)) note("error $mode", detail)
        else fail("error $mode", "mic: error $code", detail)
    }

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date())

    /** v1.71: file appends run on one background thread (they were on the main thread, several per mic tap). Tests may set it true. */
    @Volatile var syncForTests = false
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "mic-diag").apply { isDaemon = true } }

    private fun write(s: String) {
        val line = "${stamp()} $s"
        try { Log.i(TAG, line) } catch (_: Throwable) {}
        val d = dir ?: return
        if (syncForTests) append(d, line) else try { io.execute { append(d, line) } } catch (_: Throwable) {}
    }
    private fun append(d: File, line: String) {
        synchronized(lock) {
            try {
                val f = File(d, FILE)
                if (f.length() > MAX_BYTES) f.delete()
                f.appendText(line + "\n")
            } catch (_: Throwable) {}
        }
    }
}
