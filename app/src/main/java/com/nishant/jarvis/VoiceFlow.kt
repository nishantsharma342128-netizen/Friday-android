package com.nishant.jarvis

import java.util.Locale

/**
 * v1.49.2 "overlay sun raha hai par reply nahi de raha" (Nishant, Nov 1 9:39 AM, Galaxy M06 / Android 16).
 * The pure half of the command-listen → router → reply → TTS → wake-resume path, used by [Assistant] and unit-tested (V1492Test):
 *  - [pickText]: the command text = first non-blank final result, else the last partial the overlay already showed him.
 *    Google's recognizer on Samsung often shows partials and then ends with an EMPTY final list or ERROR_NO_MATCH (7) /
 *    SPEECH_TIMEOUT (6) / CLIENT (5) / SERVER_DISCONNECTED (11): the overlay showed his words, the command was dropped as
 *    "kuch suna nahi" and nothing replied. [rescueOnError] runs the heard partial instead.
 *  - [Fence]: one id per command listen; a session that ended (results or error) is closed so a late second callback
 *    (onError after onResults) can no longer reset the state, overwrite the reply on the HUD or restart the wake loop.
 *  - [Gate]: the wake loop is held from "heard" until the reply finished speaking (TTS done/error) or [REPLY_HOLD_MS] with no reply.
 */
object VoiceFlow {
    /** The wake loop stays off this long after a heard command when nothing speaks (silent actions). Speaking/thinking hold it anyway. */
    const val REPLY_HOLD_MS = 6000L
    /** No say() this long after a heard command (and not thinking) → the trace says where it stopped and the overlay says so. */
    const val NO_REPLY_CHECK_MS = 9000L
    /** While THINKING the check waits up to this long in total. */
    const val NO_REPLY_MAX_MS = 45000L
    const val PERSONA = "VOICE"

    enum class Src { FINAL, PARTIAL, NONE }
    data class Picked(val text: String, val src: Src)

    fun clean(s: String?): String = s?.replace(Regex("\\s+"), " ")?.trim().orEmpty()

    fun pickText(finals: List<String>?, lastPartial: String?): Picked {
        val f = finals.orEmpty().map { clean(it) }.firstOrNull { it.isNotEmpty() }
        if (f != null) return Picked(f, Src.FINAL)
        val p = clean(lastPartial)
        return if (p.length >= 2) Picked(p, Src.PARTIAL) else Picked("", Src.NONE)
    }

    /** A command listen that ended in an error after the overlay already showed his words runs those words (not permission / language errors). */
    fun rescueOnError(code: Int, lastPartial: String?): Boolean = clean(lastPartial).length >= 2 && code != 9 && code != 12 && code != 13

    /** One id per recognizer session; ended sessions stay closed. */
    class Fence {
        var id = 0; private set
        private var open = false
        fun start(): Int { id++; open = true; return id }
        /** Cancelled / stopped / finished: late callbacks of [id] are dropped from now on. */
        fun end() { if (open) { id++; open = false } }
        fun current(session: Int) = open && session == id
        val isOpen get() = open
    }

    /** Holds the passive wake loop from a heard command until its reply finished speaking. */
    class Gate {
        /** A heard voice command is in flight (heard → reply finished / no reply / new listen). */
        var active = false; private set
        var heardAt = 0L; private set
        var holdUntil = 0L; private set
        var replyStarted = false; private set
        var speaking = false; private set
        fun heard(now: Long) { active = true; heardAt = now; holdUntil = now + REPLY_HOLD_MS; replyStarted = false; speaking = false }
        fun reply(now: Long) { replyStarted = true; if (holdUntil > 0) holdUntil = maxOf(holdUntil, now + REPLY_HOLD_MS) }
        fun ttsStart() { speaking = true }
        /** TTS onDone / onError / onStop / watchdog / nothing to speak: the reply is over. */
        fun ttsEnd() { speaking = false; holdUntil = 0L }
        fun cancel() { active = false; speaking = false; holdUntil = 0L }
        /** 0 = the wake loop may start now, else wait this long. */
        fun wakeDelay(now: Long): Long = if (speaking) REPLY_HOLD_MS else (holdUntil - now).coerceAtLeast(0L)
        /** Should the "no reply" check fire now? */
        fun noReply(now: Long, thinking: Boolean): Boolean =
            active && !replyStarted && now - heardAt >= NO_REPLY_CHECK_MS && (!thinking || now - heardAt >= NO_REPLY_MAX_MS)
    }

    /** One line for Settings › Wake word test (step + detail). */
    fun traceText(step: String, detail: String): String = String.format(Locale.ROOT, "%s: %s", step, detail.replace('\n', ' ').take(110))

    /** What the overlay says when a heard command produced no reply at all. */
    fun noReplyText(heard: String, stage: String): String = "Suna: \"${heard.take(40)}\" — jawab nahi aaya ($stage)"

    // ---- v1.50 (his 10:14 AM report: "hello jarvis" on the overlay → no reply): the name / a greeting is never dropped silently
    enum class NameKind { COMMAND, NAME_ONLY, GREETING }
    private val GREET = setOf("hello", "helo", "hallo", "hlo", "hi", "hii", "hey", "hay", "namaste", "namaskar", "namaskaar", "salaam", "salam", "pranam",
        "good", "morning", "evening", "afternoon", "night", "gm", "yo", "sup", "oye", "oy", "arre", "arey", "are")
    private val FILLER = setOf("ok", "okay", "please", "plz", "ji", "haan", "han", "ha", "hmm", "hm", "um", "uh", "aa", "oh", "o", "the", "a", "sir", "boss", "bhai", "yaar", "bro", "dost", "mere", "mera", "my", "dear")

    /** Raw-token split that keeps his own script; a token is the name when it cleans to a JARVIS spelling. */
    private fun tokens(text: String): List<Pair<String, String>> = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        .map { it to WakeWord.clean(it) }

    /** "jarvis" / "hello jarvis" / "हेलो जार्विस" / "hi jarvis sir" vs a real sentence ("kaise ho jarvis", "jarvis whatsapp kholo"). */
    fun nameKind(text: String): NameKind {
        val toks = tokens(text).flatMap { (_, c) -> c.split(" ").filter { it.isNotBlank() } }
        if (toks.isEmpty()) return NameKind.NAME_ONLY
        val rest = toks.filterNot { WakeStrict.isJarvis(it) }
        if (rest.isEmpty()) return NameKind.NAME_ONLY
        if (rest.all { it in GREET || it in FILLER }) return if (rest.any { it in GREET }) NameKind.GREETING else NameKind.NAME_ONLY
        return NameKind.COMMAND
    }

    /** The sentence without the name ("kaise ho jarvis" → "kaise ho"); unchanged when nothing would be left. */
    fun stripName(text: String): String {
        val kept = tokens(text).filterNot { (_, c) -> c.isNotBlank() && c.split(" ").all { WakeStrict.isJarvis(it) } }.joinToString(" ") { it.first }
            .trim().trim(',', '.', '!', '?', ' ')
        return if (kept.isBlank()) text.trim() else kept
    }

    /** What JARVIS says to the bare name / a greeting (then it keeps listening). */
    fun nameReply(kind: NameKind, hour: Int, persona: String = "Friday"): String = when (kind) {
        NameKind.GREETING -> (when (hour) { in 4..11 -> "Good morning sir!"; in 12..16 -> "Hello sir!"; in 17..21 -> "Good evening sir!"; else -> "Hello sir!" }) + " Boliye, kya karna hai?"
        else -> "Haan sir, boliye."
    }

    /** An AI answer that came back empty / failed is never silence. */
    const val AI_FALLBACK = "Sir, abhi internet ya AI se jawab nahi mila. Thodi der baad dobara poochiye."
    fun spokenOrFallback(spoken: String?, text: String?): String = spoken?.trim()?.takeIf { it.isNotEmpty() } ?: text?.trim()?.takeIf { it.isNotEmpty() }?.let { SpeakShort.of(it) }?.takeIf { it.isNotBlank() } ?: AI_FALLBACK
}
