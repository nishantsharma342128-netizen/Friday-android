package com.nishant.jarvis

import android.content.Context

/**
 * v1.45.1 (his 3:35 PM screenshot "abhi aise aa raha hai"): ONE rule for which overlay every entry point shows.
 * The Iron Man HUD (small edge orb → tap = glass window + listening) is the look everywhere — wake word, tile, launcher
 * shortcuts, widget mic, notification Listen, clap/shake, the assist gesture (home long-press / corner swipe), the side
 * key and the lock screen. The old full-body character / face comes back ONLY when he picks "classic" himself in
 * Settings → Wake word test → "Naya JARVIS HUD overlay" OFF.
 */
object OverlayEntry {
    enum class Look { HUD, HUD_IN_WINDOW, CLASSIC }

    /** How long the empty assist window may wait for the screen text before it hides (the HUD is already up). */
    const val ASSIST_WAIT_MS = 1500L
    const val QUICK_HIDE_MS = 120L

    /** Tests: force the lock state (null = ask the KeyguardManager). */
    @Volatile var lockedOverride: Boolean? = null
    /** Tests: force the overlay permission (null = ask Settings). */
    @Volatile var canOverlayOverride: Boolean? = null

    /** Last look shown, and from where — the self-check / tests read these. */
    @Volatile var lastLook: Look? = null
        private set
    @Volatile var lastEntry: String? = null
        private set
    fun note(entry: String, look: Look) { lastEntry = entry; lastLook = look }
    fun resetForTests() { lastLook = null; lastEntry = null }

    /** Pure decision (unit-tested): classic only when he chose it; overlays can't draw over the lock screen → HUD inside our own window. */
    fun decide(style: String, canOverlay: Boolean, locked: Boolean): Look = when {
        style == "classic" -> Look.CLASSIC
        canOverlay && !locked -> Look.HUD
        else -> Look.HUD_IN_WINDOW
    }

    fun locked(ctx: Context): Boolean = lockedOverride ?: try { HandsFree.locked(ctx) } catch (_: Throwable) { false }
    fun canOverlay(ctx: Context): Boolean = canOverlayOverride ?: BottomFace.canOverlay(ctx)
    fun style(): String = try { Prefs.overlayStyle } catch (_: Throwable) { "hud" }

    /** v0.9.2 (Nishant, 5:16 PM): the assistant gesture and the wake overlay show ONE plain orb. The HUD card and the classic face are not drawn. */
    fun lookFor(ctx: Context): Look = Look.CLASSIC

    /** Logged so a corner-swipe / side-key launch is never mistaken for a wake-word false trigger (as the classic host did). */
    fun logGesture() {
        try { WakeLog.add(WakeGate.Event(System.currentTimeMillis(), "side key / assistant gesture", Persona.name.lowercase(java.util.Locale.ROOT), 1.0, WakeGate.Verdict.ACCEPT, "phone ke assistant button/gesture se khula (wake word nahi)", 0f, WakeLog.mediaActive(), WakeLog.screenOn())) } catch (_: Throwable) {}
    }
}
