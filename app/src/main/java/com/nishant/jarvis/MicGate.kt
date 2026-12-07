package com.nishant.jarvis

/**
 * v1.57.2 — his Nov 1 7:42 PM report on v1.57.1: "app background mai active nahi hai aur overlay use kar raha hu to nahi
 * sun raha … app background mai active hota hai to sun leta hai". Mic dot on, nothing recognised — only when JARVIS was
 * not open / recently used.
 *
 * ROOT CAUSE (Android rule, not a JARVIS bug in the listen code): microphone is a "while-in-use" permission (Android 11+).
 * An app that is not on screen may hear the mic ONLY through a foreground service of type microphone that was STARTED
 * while the app was visible (or via a documented exemption: notification tap, widget, default assistant …). Holding
 * "Display over other apps" (the overlay) or an accessibility service is NOT such an exemption. JARVIS's mic service
 * ([JarvisService]) is started from the background when the app is cold — by the accessibility service after Samsung kills
 * the process (JarvisAccessibilityService.onServiceConnected → JarvisService.start(fromBackground = true)), by a
 * START_STICKY restart, by boot — or not at all. Then the overlay's tap calls Assistant.listenNow → SpeechRecognizer;
 * since Android 12 the recognizer records ON BEHALF OF JARVIS, the mic app-op for a background JARVIS is "ignored", the
 * mic indicator comes on and the recognizer receives pure silence (cmdMaxRms 0.00 → ERROR_SPEECH_TIMEOUT / NO_MATCH).
 * Android 14+ goes further: a microphone-type service cannot even be promoted from the background (SecurityException,
 * caught in JarvisService.goForeground → service stops). When JARVIS had been opened recently, its service was started
 * from the app screen and carries while-in-use access → the same tap works. That is exactly his "active ho to sun leta hai".
 *
 * FIX: before a listen that needs the mic, [route] decides. Not visible + the mic service is not known to hold while-in-use
 * access → the tap goes through [MicTrampolineActivity] (invisible, no animation, not in recents, ~0.3 s): an activity on
 * screen makes JARVIS "in use", the trampoline starts/promotes the mic service from there (startForegroundService +
 * startForeground(type MICROPHONE) now carries while-in-use access), then listens and finishes itself. The service stays up,
 * so later taps go direct. A listen that still comes back as pure silence is retried once with the trampoline held on
 * screen for the length of that listen.
 *
 * Pure decision logic here (unit-tested); Android glue in [MicTrampolineActivity], [JarvisService], [Assistant], [JarvisApp].
 */
object MicGate {
    const val LIVE_TEXT = "Sun raha hu…"
    /** rms (0..1, Assistant's scale) above this = real audio is arriving. A muted (app-op ignored) mic gives exactly 0. */
    const val LIVE_RMS = 0.05f
    /** How long the trampoline waits for the service to report it is foreground with the mic before it listens anyway. */
    const val PROMOTE_WAIT_MS = 1500L
    /** Held trampoline (silence retry): it stays (invisible, touch-through) at most this long. */
    const val HOLD_MAX_MS = 12_000L
    /** A trampoline launch that never came back (blocked) stops counting as "in flight" after this. */
    const val IN_FLIGHT_MS = 4000L

    enum class Route { DIRECT, TRAMPOLINE }

    data class In(
        val sdk: Int,
        val origin: String,
        /** listenNow called back BY the trampoline (never loop). */
        val gated: Boolean,
        /** one of JARVIS's own activities is started (on screen). */
        val appVisible: Boolean,
        val serviceRunning: Boolean,
        /** the mic service was promoted while JARVIS was visible / exempt (and has not died since). */
        val serviceWhileInUse: Boolean,
        val canDrawOverlays: Boolean,
        val trampolineInFlight: Boolean,
    )

    /** Origins that are a person asking to be heard right now (overlay tap, orb, tile, shake, notification, follow-up). */
    fun needsMic(origin: String) = origin != "wake"

    fun route(i: In): Route = when {
        i.gated -> Route.DIRECT
        !needsMic(i.origin) -> Route.DIRECT
        i.sdk < 30 -> Route.DIRECT                     // before Android 11 no while-in-use rule for the mic
        i.appVisible -> Route.DIRECT                   // JARVIS on screen = in use
        i.serviceRunning && i.serviceWhileInUse -> Route.DIRECT
        !i.canDrawOverlays -> Route.DIRECT             // no overlay permission = Android won't let us start the activity from the background anyway
        i.trampolineInFlight -> Route.DIRECT           // never two trampolines; the one in flight will listen
        else -> Route.TRAMPOLINE
    }

    /**
     * A command listen ended without words: was it the muted-mic case (retry once with the trampoline held on screen)?
     * code 6 = SPEECH_TIMEOUT, 7 = NO_MATCH. Silence that is real (he said nothing in a normal room) still shows rms > 0.
     */
    fun silentRetry(sdk: Int, origin: String, error: Int, heard: Boolean, maxRms: Float, appVisible: Boolean, retriesThisTap: Int, canDrawOverlays: Boolean): Boolean =
        sdk >= 30 && origin != "wake" && origin != "followup" &&   // a quiet follow-up window is normal: the overlay sleeps
            (error == 6 || error == 7) && !heard && maxRms < LIVE_RMS && !appVisible && retriesThisTap < 1 && canDrawOverlays

    // ------------------------------------------------------------------ state (written by the Android glue)
    /** started-activity counter (JarvisApp lifecycle callbacks). */
    @Volatile var startedActivities = 0
        private set
    @Volatile var serviceWhileInUse = false
        private set
    @Volatile var promotedAt = 0L
        private set
    @Volatile var trampolineAt = 0L
        private set
    @Volatile var retriesThisTap = 0
    /** what the last promotion was based on (shown in the Wake test / trace). */
    @Volatile var lastReason = ""
        private set
    private val waiters = mutableListOf<(Boolean) -> Unit>()

    fun appVisible() = startedActivities > 0
    fun onActivityStarted() { startedActivities++ }
    fun onActivityStopped() { startedActivities = (startedActivities - 1).coerceAtLeast(0) }

    fun inFlight(now: Long) = trampolineAt > 0 && now - trampolineAt < IN_FLIGHT_MS
    fun trampolineLaunched(now: Long) { trampolineAt = now }
    fun trampolineDone() { trampolineAt = 0L }

    /**
     * The mic service just went foreground. [visible] = a JARVIS activity was on screen (the trampoline counts), [exempt] = a
     * start Android exempts (notification action). Only those carry while-in-use mic access.
     */
    fun onPromoted(ok: Boolean, visible: Boolean, exempt: Boolean, now: Long) {
        if (ok) {
            val wiu = visible || exempt
            // once granted for this service instance it stays; a later background re-start does not take it away
            if (wiu) { serviceWhileInUse = true; promotedAt = now }
            lastReason = if (wiu) (if (visible) "app dikh raha tha" else "notification se") else "background se (mic bina awaaz)"
        } else lastReason = "foreground mana (Android 14 background rule)"
        val w = synchronized(waiters) { waiters.toList().also { waiters.clear() } }
        w.forEach { try { it(ok) } catch (_: Throwable) {} }
    }

    /** The service died: the next tap needs a fresh promotion. */
    fun onServiceGone() { serviceWhileInUse = false; promotedAt = 0L }

    /** A listen heard pure silence although we believed we had access: stop believing it. */
    fun markMuted(why: String) { serviceWhileInUse = false; lastReason = why }

    fun awaitPromotion(cb: (Boolean) -> Unit) { synchronized(waiters) { waiters.add(cb) } }
    fun dropWaiter(cb: (Boolean) -> Unit) { synchronized(waiters) { waiters.remove(cb) } }

    /** tests only */
    internal fun resetForTests() { startedActivities = 0; serviceWhileInUse = false; promotedAt = 0; trampolineAt = 0; retriesThisTap = 0; lastReason = ""; synchronized(waiters) { waiters.clear() } }
}
