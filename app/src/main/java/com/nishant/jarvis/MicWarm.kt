package com.nishant.jarvis

/**
 * v1.71 mic latency fix (his "mic dabane ke baad bahut der se sunna shuru karta hai"). Root causes on the tap path were:
 *  1. a NEW SpeechRecognizer was created and destroyed for every tap (each one has to bind the recognition service again before
 *     onReadyForSpeech), 2. the command start waited a fixed 160 ms after the chirp even with no wake session to hand over,
 *  3. the LISTENING state (orb / overlay "sun rahi hoon") was shown only after that wait + the recognizer creation,
 *  4. MicDiag wrote its log file synchronously on the main thread several times per tap,
 *  5. SpeechRecognizer.isRecognitionAvailable (a PackageManager query) ran on every tap.
 * Now: one command recognizer is kept warm and REUSED after a clean end (results / no speech / our own cancel), pre-bound once the
 * screen opens (API 33+ checkRecognitionSupport), the UI flips to listening at once, logging is off the main thread and the
 * availability answer is cached. Pure decisions here so they are unit-tested (V171MicLatencyTest).
 */
object MicWarm {
    /** A parked recognizer older than this is thrown away (service may have been killed in between). */
    const val MAX_PARK_MS = 5 * 60_000L
    /** How long a "recognition is available" answer is trusted. */
    const val AVAIL_TTL_MS = 60_000L
    /** Error code we use for "we cancelled it ourselves" (a new tap, stop button). */
    const val CANCELLED = -1

    /**
     * May a finished COMMAND recognizer be kept for the next tap? Yes after results (error null), no-match (7), speech timeout (6)
     * or our own cancel; NO after busy / client / audio / server / network errors — those get a fresh recognizer.
     */
    fun shouldPark(error: Int?): Boolean = error == null || error == CANCELLED || error == 6 || error == 7

    /** Use the parked recognizer for this tap? Only for command listens and only while it is fresh. */
    fun reuse(commandMode: Boolean, parkedAgeMs: Long): Boolean = commandMode && parkedAgeMs in 0 until MAX_PARK_MS

    /** Cached "is speech recognition available" check: re-ask only when the cached answer is old or was negative. */
    fun needsAvailCheck(lastCheckAt: Long, lastResult: Boolean, now: Long): Boolean = !lastResult || lastCheckAt <= 0L || now - lastCheckAt >= AVAIL_TTL_MS

    /** Show the listening UI right away on a tap (not on wake / follow-up, which have their own sound + orb flow). */
    fun instantUi(origin: String): Boolean = origin == "manual" || origin == "gesture" || origin == "overlay" || origin == "tile" || origin == "widget"
}
