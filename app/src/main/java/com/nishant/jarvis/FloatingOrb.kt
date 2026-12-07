package com.nishant.jarvis

import android.view.View

/**
 * v1.57.3 — his Nov 1 9:32 PM screenshot: "jarvis ke 2 overlay … ek hi aana chahiye". Two JARVIS buttons sat on the right edge:
 * the old classic "Floating bubble" (Settings, default OFF — ON on his phone) and the HUD edge dot (default ON). Both were added by
 * JarvisService.applySettings whenever the service ran, and v1.57.2's mic trampoline (re)starts the service on every overlay tap.
 *
 * Rules now:
 *  1. Only ONE JARVIS button on screen: when the HUD edge dot is in use, the classic bubble is never added ([wantClassic]).
 *  2. The classic bubble is a process-wide singleton ([FloatingOrb]): adding a new one always removes any earlier one first,
 *     even one left behind by a previous JarvisService instance — so no service restart / promote / settings refresh can stack them.
 */
object OrbPolicy {
    /** The HUD edge dot is JARVIS's button (HUD style + "Kinare pe chhota dot" ON). */
    fun hudDotWanted(hudOn: Boolean, hudDot: Boolean, canOverlay: Boolean): Boolean = hudOn && hudDot && canOverlay
    /** The classic floating bubble shows only when he switched it ON and the HUD dot is NOT the button. */
    fun wantClassic(bubblePref: Boolean, canOverlay: Boolean, hudOn: Boolean, hudDot: Boolean): Boolean =
        bubblePref && canOverlay && !hudDotWanted(hudOn, hudDot, canOverlay)
}

/** The one classic floating orb of this process. All calls on the main thread. */
object FloatingOrb {
    /** Thin window seam (WindowManager in the app, a fake in tests). */
    interface Windows { fun add(v: View); fun remove(v: View) }

    @Volatile private var view: View? = null
    private var windows: Windows? = null
    val showing: Boolean get() = view != null
    internal val viewForTests: View? get() = view

    /** Adds [v] as THE orb. Any orb already on screen (this or an earlier service instance) is removed first. Returns true when added. */
    @Synchronized fun show(w: Windows, v: View): Boolean {
        removeAll()
        return try { w.add(v); view = v; windows = w; true } catch (e: Exception) { view = null; windows = null; false }
    }

    /** Removes the orb, whoever added it. Never throws. */
    @Synchronized fun removeAll() {
        val v = view ?: return
        val w = windows
        view = null; windows = null
        try { w?.remove(v) } catch (_: Throwable) {}
    }

    internal fun resetForTests() { view = null; windows = null }
}
