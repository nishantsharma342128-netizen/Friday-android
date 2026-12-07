package com.nishant.jarvis

import com.nishant.jarvis.GeminiVoiceCore.Fail
import java.io.ByteArrayOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * v1.57: the Gemini Live voice engine without Android in it (the phone wires a real WebSocket, AudioTrack and AAC cache in
 * [GeminiVoice]; JVM tests wire fakes). One line at a time:
 *  cache hit → play it (instant, works offline) · else gate (switch / key / internet / quota) · else Live models in order
 *  with ONE 4 s first-audio deadline · audio started → that line is Gemini's, nothing else speaks it · no audio → exactly one
 *  fallback to the old default voice.
 */
class GeminiVoiceEngine(
    private val transport: Transport,
    private val newPlayer: () -> Player,
    private val cache: Cache,
    private val env: Env,
    private val now: () -> Long = System::currentTimeMillis,
    private val firstAudioMs: Long = GeminiVoiceCore.FIRST_AUDIO_TIMEOUT_MS,
    private val stallMs: Long = GeminiVoiceCore.STALL_MS,
) {
    sealed class Event {
        class Frame(val text: String) : Event()
        class Closed(val code: Int, val reason: String) : Event()
        class Failed(val code: Int, val text: String) : Event()
    }
    interface Conn { fun send(text: String): Boolean; fun close() }
    interface Transport { fun open(url: String, setupJson: String, sink: (Event) -> Unit): Conn }
    interface Player {
        /** Blocking write of 16-bit mono PCM; returns false once stopped. */
        fun write(pcm: ByteArray): Boolean
        /** Wait until everything written has been heard (or stopped). */
        fun drain()
        fun release()
    }
    interface Cache {
        /** Play a saved line; [onStart] when sound begins. False = not saved / could not play (then Live is tried). */
        fun play(key: String, onStart: () -> Unit, stopped: () -> Boolean): Boolean
        fun put(key: String, pcm: ByteArray)
    }
    interface Env {
        fun on(): Boolean
        fun key(): String
        fun online(): Boolean
        fun book(): GeminiVoiceCore.QuotaBook
        fun saveBook(b: GeminiVoiceCore.QuotaBook)
        fun countLine()
        fun log(s: String) {}
    }
    interface Out { fun start(id: String); fun done(id: String); fun fallback(id: String, why: GeminiVoiceCore.Fail) }

    class Job(val id: String, val text: String, val pv: GeminiVoiceCore.PVoice, val out: Out)
    enum class Result { CACHE, LIVE, LIVE_PARTIAL, FALLBACK, STOPPED }

    private class Outcome(val fail: GeminiVoiceCore.Fail?, val started: Boolean, val complete: Boolean = false, val pcm: ByteArray? = null, val stopped: Boolean = false)

    @Volatile private var conn: Conn? = null
    @Volatile private var player: Player? = null
    @Volatile var lastModel: String = ""; private set
    @Volatile var lastFirstAudioMs: Long = -1; private set

    /** Abort whatever is playing / connecting right now (the caller's stop flag ends the job). */
    fun abort() { try { conn?.close() } catch (_: Throwable) {}; try { player?.release() } catch (_: Throwable) {} }

    fun run(job: Job, stopped: () -> Boolean = { false }): Result {
        val key = GeminiVoiceCore.cacheKey(job.pv.persona, job.pv.voice, job.text)
        val apiKey = env.key()
        if (!env.on() || apiKey.isBlank()) { job.out.fallback(job.id, if (!env.on()) Fail.OFF else Fail.NO_KEY); return Result.FALLBACK }
        if (GeminiVoiceCore.cacheable(job.text)) {
            val hit = try { cache.play(key, { job.out.start(job.id) }, stopped) } catch (_: Throwable) { false }
            if (hit) { job.out.done(job.id); return Result.CACHE }
        }
        if (stopped()) return Result.STOPPED
        val book = env.book()
        GeminiVoiceCore.gate(true, true, env.online(), book, now())?.let { job.out.fallback(job.id, it); return Result.FALLBACK }
        val arb = GeminiVoiceCore.Arbiter()
        val t0 = now()
        val deadline = t0 + firstAudioMs
        var last: GeminiVoiceCore.Fail? = null
        var bookChanged = false
        for (m in book.models(t0)) {
            if (stopped()) { arb.cancel(); return Result.STOPPED }
            if (now() >= deadline) { last = Fail.TIMEOUT; break }
            val o = live(job, m, apiKey, arb, deadline, stopped, t0)
            if (o.stopped) { arb.cancel(); return Result.STOPPED }
            if (o.started) {
                lastModel = m
                if (o.complete && o.pcm != null) {
                    env.countLine()
                    if (GeminiVoiceCore.cacheable(job.text)) try { cache.put(key, o.pcm) } catch (_: Throwable) {}
                }
                job.out.done(job.id)
                return if (o.complete) Result.LIVE else Result.LIVE_PARTIAL
            }
            last = o.fail ?: Fail.OTHER
            env.log("$m: ${GeminiVoiceCore.why(last)}")
            when (last) {
                Fail.QUOTA_DAY, Fail.RATE_MINUTE, Fail.MODEL -> { book.note(m, last, now()); bookChanged = true }
                Fail.BAD_KEY -> { for (x in GeminiVoiceCore.MODELS) book.note(x, last, now()); bookChanged = true }
                else -> {}
            }
            if (last == Fail.TIMEOUT || last == Fail.BAD_KEY) break
        }
        if (bookChanged) env.saveBook(book)
        if (arb.fallback()) job.out.fallback(job.id, last ?: Fail.TIMEOUT)
        return Result.FALLBACK
    }

    private fun live(job: Job, model: String, apiKey: String, arb: GeminiVoiceCore.Arbiter, deadline: Long, stopped: () -> Boolean, t0: Long): Outcome {
        val q = LinkedBlockingQueue<Event>()
        val c = try { transport.open(GeminiVoiceCore.url(apiKey), GeminiVoiceCore.setupJson(model, job.pv)) { q.offer(it) } }
            catch (e: Throwable) { return Outcome(GeminiVoiceCore.classify(0, GeminiVoiceCore.redact(e.message, apiKey)), false) }
        conn = c
        var started = false
        var setupDone = false
        var p: Player? = null
        val buf = ByteArrayOutputStream()
        var lastAt = now()
        try {
            while (true) {
                if (stopped()) return Outcome(null, started, stopped = true)
                val left = if (!started) deadline - now() else lastAt + stallMs - now()
                if (left <= 0) return if (!started) Outcome(Fail.TIMEOUT, false) else Outcome(null, true, complete = false)
                val ev = q.poll(minOf(left, 200L), TimeUnit.MILLISECONDS) ?: continue
                when (ev) {
                    is Event.Frame -> for (m in GeminiVoiceCore.parse(ev.text)) when (m) {
                        is GeminiVoiceCore.Msg.SetupDone -> if (!setupDone) { setupDone = true; c.send(GeminiVoiceCore.turnJson(job.text)) }
                        is GeminiVoiceCore.Msg.Audio -> {
                            if (!started) {
                                if (!arb.startLive()) return Outcome(Fail.TIMEOUT, false)     // the old voice already took this line
                                started = true; lastFirstAudioMs = now() - t0
                                p = newPlayer(); player = p
                                job.out.start(job.id)
                            }
                            buf.write(m.pcm)
                            lastAt = now()
                            if (p?.write(m.pcm) == false || stopped()) return Outcome(null, true, stopped = true)
                            lastAt = now()
                        }
                        is GeminiVoiceCore.Msg.TurnDone -> {
                            if (!started) return Outcome(Fail.OTHER, false)
                            p?.drain()
                            if (stopped()) return Outcome(null, true, stopped = true)
                            return Outcome(null, true, complete = true, pcm = buf.toByteArray())
                        }
                        is GeminiVoiceCore.Msg.Error -> return if (started) Outcome(null, true) else Outcome(GeminiVoiceCore.classify(m.code, m.message), false)
                        else -> {}
                    }
                    is Event.Closed -> return if (started) { p?.drain(); Outcome(null, true) } else Outcome(GeminiVoiceCore.classify(if (ev.code == 1000) 0 else ev.code, GeminiVoiceCore.redact(ev.reason, apiKey)), false)
                    is Event.Failed -> return if (started) { p?.drain(); Outcome(null, true) } else Outcome(GeminiVoiceCore.classify(ev.code, GeminiVoiceCore.redact(ev.text, apiKey)), false)
                }
            }
        } finally {
            try { c.close() } catch (_: Throwable) {}
            conn = null
            try { p?.release() } catch (_: Throwable) {}
            player = null
        }
    }
}
