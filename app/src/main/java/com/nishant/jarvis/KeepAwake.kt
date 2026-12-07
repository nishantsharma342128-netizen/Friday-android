package com.nishant.jarvis

import android.content.Context
import android.os.PowerManager
import android.view.Window
import android.view.WindowManager

/**
 * v1.5: "Kaam ke time screen on rakho" — the screen must not turn off while JARVIS/FRIDAY is doing a task.
 * Window flag FLAG_KEEP_SCREEN_ON on whatever JARVIS window is on screen (bottom face overlay, assistant session,
 * activities while busy); only when JARVIS has no window on screen (e.g. overlay permission missing) a short,
 * time-limited screen wakelock is used. Released as soon as the work ends.
 */
object KeepAwake {
    /** Long work outside the brain's state (editor export, upload): the editor sets/clears this. */
    @Volatile var exporting = false
    /** Accessibility automation in flight (WhatsApp send, YouTube tap): until this time. */
    @Volatile var automationUntil = 0L

    fun markAutomation(ms: Long = 15_000) { automationUntil = System.currentTimeMillis() + ms }

    fun busyState(s: JState) = s == JState.LISTENING || s == JState.THINKING || s == JState.SPEAKING

    /** Pure decision. */
    fun shouldKeepOn(enabled: Boolean, state: JState, overlayShowing: Boolean, automationActive: Boolean, exporting: Boolean): Boolean =
        enabled && (busyState(state) || overlayShowing || automationActive || exporting)

    fun now(state: JState = Assistant.state): Boolean = shouldKeepOn(
        try { Prefs.keepScreenOn } catch (_: Exception) { true }, state,
        Assistant.overlayActive, System.currentTimeMillis() < automationUntil, exporting
    )

    fun apply(window: Window?, on: Boolean) {
        window ?: return
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun flags(base: Int, on: Boolean): Int = if (on) base or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else base and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()

    // ---- fallback when no JARVIS window is visible
    private var lock: PowerManager.WakeLock? = null

    @Suppress("DEPRECATION")
    fun holdScreen(ctx: Context, on: Boolean) {
        if (on) {
            if (lock?.isHeld == true) return
            try {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                lock = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "jarvis:task").apply { setReferenceCounted(false); acquire(10 * 60_000L) }
            } catch (_: Exception) {}
        } else {
            try { lock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
            lock = null
        }
    }
}
