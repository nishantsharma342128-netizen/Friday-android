package com.nishant.jarvis

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * v1.3: plays replies in the free neural voice ([EdgeTts]) with a sentence-chunk queue, a small disk cache for short
 * repeated phrases and exact WordBoundary lip sync. Any failure hands the unspoken text back to [Listener.onFail]
 * so Assistant can finish it in the phone's own voice. Main-thread API.
 */
object NaturalVoice {
    interface Listener {
        fun onStart(id: String)
        fun onChunk(id: String, timelineJson: String)
        fun onDone(id: String)
        fun onFail(id: String, unspoken: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private val synthPool = Executors.newFixedThreadPool(2)
    private val waitPool = Executors.newSingleThreadExecutor()

    private class Job(val id: String, val chunks: List<String>, val futures: List<Future<EdgeTts.Result>>, val pauses: List<Int> = emptyList()) { var idx = 0; var started = false }
    private val queue = ArrayDeque<Job>()
    private var current: Job? = null
    private var player: MediaPlayer? = null
    private var listener: Listener? = null
    private var brokenUntil = 0L
    @Volatile var lastError: String = ""
        private set

    private const val SENTENCE_GAP_MS = 90L
    private const val CACHE_MAX_CHARS = 140
    private const val CACHE_MAX_FILES = 150

    fun online(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Exception) { true }

    /** Natural voice chosen in Settings, phone online and the service not failing in the last minute. */
    fun usable(ctx: Context) = Prefs.voiceMode == "natural" && System.currentTimeMillis() > brokenUntil && online(ctx)

    fun isBusy() = current != null || queue.isNotEmpty()

    fun speak(ctx: Context, id: String, text: String, l: Listener, voice: String = Prefs.naturalVoice, speed: Float = Prefs.naturalSpeed) {
        listener = l
        // v1.11: Hinglish normalisation + sentence pieces with real pauses (150-280 ms) + a slightly slower rate.
        // The first piece is short and synthesised first, so it plays while the rest is still being made.
        val pieces = SpeechPrep.pieces(text)
        val chunks = pieces.map { it.text }
        if (chunks.isEmpty()) { l.onDone(id); return }
        val rate = SpeechPrep.rate(speed)
        val dir = File(ctx.cacheDir, "tts").apply { mkdirs() }
        val futures = chunks.map { c -> synthPool.submit(Callable { synthCached(dir, c, voice, rate) }) }
        queue.add(Job(id, chunks, futures, pieces.map { it.pauseAfterMs }))
        if (current == null) next()
    }

    fun stop() {
        for (j in queue) j.futures.forEach { it.cancel(true) }
        queue.clear()
        current?.futures?.forEach { it.cancel(true) }
        current = null
        releasePlayer()
    }

    private fun releasePlayer() {
        val p = player ?: return
        player = null
        try { p.stop() } catch (_: Exception) {}
        try { p.release() } catch (_: Exception) {}
    }

    private fun next() {
        val job = queue.poll() ?: run { current = null; return }
        current = job
        playChunk(job)
    }

    private fun playChunk(job: Job) {
        if (current !== job) return
        if (job.idx >= job.chunks.size) {
            current = null
            listener?.onDone(job.id)
            next()
            return
        }
        val f = job.futures[job.idx]
        waitPool.execute {
            val r: EdgeTts.Result? = try { f.get(20, TimeUnit.SECONDS) } catch (e: Exception) { lastError = (e.cause ?: e).toString(); null }
            main.post {
                if (current !== job) return@post
                if (r == null) fail(job) else start(job, r)
            }
        }
    }

    private fun start(job: Job, r: EdgeTts.Result) {
        try {
            val f = File(Assistant.app.cacheDir, "tts_play_${job.idx % 2}.mp3")
            f.writeBytes(r.mp3)
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(f.absolutePath)
            var advanced = false
            val advance = advance@{
                if (advanced) return@advance
                advanced = true
                if (player === mp) releasePlayer()
                if (current !== job) return@advance
                job.idx++
                main.postDelayed({ playChunk(job) }, job.pauses.getOrNull(job.idx - 1)?.toLong() ?: SENTENCE_GAP_MS)
            }
            mp.setOnPreparedListener {
                if (current !== job || player !== mp) return@setOnPreparedListener
                if (!job.started) { job.started = true; listener?.onStart(job.id) }
                mp.start()
                listener?.onChunk(job.id, LipSync.toJson(LipSync.boundaryTimeline(r.words)))
                // v1.11: every Edge clip ends with ~1 s of silence, so v1.10 paused ~1.2 s between sentences (robotic).
                // Stop right after the last word and let the punctuation pause (150-280 ms) be the only gap.
                val speechEnd = speechEndMs(r.words, mp.duration)
                if (speechEnd > 0) main.postDelayed({ if (player === mp) advance() }, speechEnd)
            }
            mp.setOnCompletionListener { advance() }
            mp.setOnErrorListener { _, what, extra ->
                lastError = "MediaPlayer $what/$extra"
                if (player === mp) releasePlayer()
                if (current === job) fail(job)
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            lastError = e.toString()
            fail(job)
        }
    }

    /** Service failed: the rest of this reply and everything queued go to the phone voice (in order). */
    private fun fail(job: Job) {
        brokenUntil = System.currentTimeMillis() + 60_000
        releasePlayer()
        val l = listener
        val failed = ArrayList<Pair<String, String>>()
        failed.add(job.id to job.chunks.drop(job.idx).joinToString(" "))
        for (j in queue) { j.futures.forEach { it.cancel(true) }; failed.add(j.id to j.chunks.joinToString(" ")) }
        queue.clear()
        current = null
        failed.forEach { (id, text) -> l?.onFail(id, text) }
    }

    /** Where the speech in a clip ends (last word + 90 ms), or -1 when the word timings are missing / implausible. */
    fun speechEndMs(words: List<EdgeTts.Word>, durationMs: Int): Long {
        val last = words.lastOrNull() ?: return -1
        val end = last.offsetMs.toLong() + last.durMs + TAIL_KEEP_MS
        return if (end in 300L..(durationMs - 120L)) end else -1
    }
    const val TAIL_KEEP_MS = 90L

    // ------------------------------------------------------------------ cache
    private fun synthCached(dir: File, text: String, voice: String, rate: String): EdgeTts.Result {
        val cacheable = text.length <= CACHE_MAX_CHARS
        val key = EdgeTts.sha1("$voice|$rate|$text")
        val mp3 = File(dir, "$key.mp3"); val meta = File(dir, "$key.txt")
        if (cacheable && mp3.exists() && meta.exists()) {
            try {
                val words = meta.readLines().mapNotNull { line ->
                    val p = line.split('\t'); if (p.size == 3) EdgeTts.Word(p[0].toInt(), p[1].toInt(), p[2]) else null
                }
                mp3.setLastModified(System.currentTimeMillis())
                return EdgeTts.Result(mp3.readBytes(), words)
            } catch (_: Exception) {}
        }
        // v1.4: Multilingual voices read Roman Hinglish as English; Devanagari makes them speak Hindi
        val pre = EdgeTts.resolve(voice)            // v1.13: "Boss" presets = voice + rate/pitch offsets
        val r = EdgeTts.synth(if (Hinglish.needsDevanagari(pre.voice)) Hinglish.toDevanagari(text) else text, pre.voice, EdgeTts.addPct(rate, pre.rateAdj), EdgeTts.pitchHz(pre.pitchHz))
        if (cacheable) {
            try {
                mp3.writeBytes(r.mp3)
                meta.writeText(r.words.joinToString("\n") { "${it.offsetMs}\t${it.durMs}\t${it.text.replace('\t', ' ').replace('\n', ' ')}" })
                val files = dir.listFiles { f -> f.name.endsWith(".mp3") }?.sortedBy { it.lastModified() } ?: emptyList()
                if (files.size > CACHE_MAX_FILES) files.take(files.size - CACHE_MAX_FILES).forEach {
                    it.delete(); File(dir, it.name.removeSuffix(".mp3") + ".txt").delete()
                }
            } catch (_: Exception) {}
        }
        return r
    }
}
