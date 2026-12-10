package com.nishant.jarvis

/**
 * v1.49.1 hand-off of the microphone from the passive "Jarvis" wake loop (a SpeechRecognizer) to a command listen started
 * from the overlay / HUD orb / in-app mic / a wake hit. Android gives the mic to one capture at a time; a recognizer started
 * while the previous one is still letting go gets ERROR_RECOGNIZER_BUSY / ERROR_CLIENT or plain silence. Pure numbers + rules,
 * driven by [Assistant] (listenNow → stop+destroy wake → wait → start command → on any end resumeWake after a pause).
 */
object MicHandoff {
    /** v1.71: was 160 ms — the chirp no longer holds the mic back (the recognizer needs longer than this to get ready anyway). */
    const val CHIRP_MS = 60L
    /** Time the recognition service gets to free the mic after the wake recognizer was cancelled + destroyed. */
    const val SETTLE_AFTER_WAKE_MS = 450L
    /** The wake loop comes back this long after a command ended (results, error, timeout). Was 350 ms. */
    const val RESUME_AFTER_MS = 600L
    /** Wait before the one retry of a command recognizer that refused at start. */
    const val RETRY_DELAY_MS = 450L
    /** A start refusal arrives within this window (later errors are real errors, not the hand-off). */
    const val START_WINDOW_MS = 2500L

    /** Delay before the command recognizer starts. */
    fun startDelay(wakeWasActive: Boolean, withChirp: Boolean, msSinceWakeStop: Long): Long {
        val chirp = if (withChirp) CHIRP_MS else 0L
        val settle = if (wakeWasActive) (SETTLE_AFTER_WAKE_MS - msSinceWakeStop.coerceAtLeast(0)).coerceAtLeast(0) else 0L
        return maxOf(chirp, settle)
    }

    /** Busy / client / audio / server-disconnected: what a recognizer says when the mic or the service is still held. */
    fun isHandoffError(code: Int) = code == 3 || code == 5 || code == 8 || code == 11

    /** One fresh retry when the command recognizer refused at start and had not heard anything yet. */
    fun retryCommand(code: Int, heardAnything: Boolean, retriesDone: Int, msSinceStart: Long): Boolean =
        isHandoffError(code) && !heardAnything && retriesDone == 0 && msSinceStart in 0..START_WINDOW_MS

    /**
     * The whole hand-off as a tiny state machine (what the Assistant does, step by step) so every path is unit-tested:
     * the wake loop must be OFF the moment a command is requested, and must come back after every way a command can end.
     */
    class Machine(var wakeOn: Boolean) {
        enum class S { IDLE, WAKE, PENDING, COMMAND }
        var state = if (wakeOn) S.WAKE else S.IDLE; private set
        var retries = 0; private set
        val log = ArrayList<String>()
        /** Overlay / orb / in-app mic / wake hit asked to listen. Returns the delay before the command recognizer starts. */
        fun request(withChirp: Boolean, msSinceWakeStop: Long = 0): Long {
            val wasWake = state == S.WAKE
            if (wasWake) log.add("stopWake")
            state = S.PENDING; retries = 0
            return startDelay(wasWake, withChirp, msSinceWakeStop).also { log.add("startIn $it") }
        }
        /** The wake loop tries to come back (its retry timer, a late callback of the cancelled session). */
        fun wakeTries(): Boolean = (wakeOn && state == S.IDLE).also { if (it) state = S.WAKE }
        fun started() { if (state == S.PENDING) state = S.COMMAND }
        /** Command error; true = retried (still PENDING). */
        fun error(code: Int, heard: Boolean, msSinceStart: Long): Boolean {
            if (state != S.COMMAND) return false
            if (retryCommand(code, heard, retries, msSinceStart)) { retries++; state = S.PENDING; log.add("retry"); return true }
            end(); return false
        }
        fun results() { if (state == S.COMMAND) end() }
        fun timeout() { if (state == S.COMMAND || state == S.PENDING) end() }
        private fun end() { state = S.IDLE; if (wakeOn) log.add("resumeWake $RESUME_AFTER_MS") }
    }
}
