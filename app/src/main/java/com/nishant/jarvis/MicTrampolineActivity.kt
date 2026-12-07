package com.nishant.jarvis

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager

/**
 * v1.57.2 mic trampoline (see [MicGate] for the Android rule). Invisible (Theme.Translucent.NoTitleBar, no animation,
 * not in recents, no history, own task affinity so JARVIS's main screen never comes forward), touch-through. While it is on
 * screen JARVIS counts as "in use", so the mic service it starts/promotes gets real microphone access; then it starts the
 * listen and finishes itself — he stays on the app he was in.
 *
 * hold = true (silence retry): it stays (still invisible + touch-through) until that listen ends, max [MicGate.HOLD_MAX_MS].
 */
class MicTrampolineActivity : Activity() {

    companion object {
        const val EXTRA_ORIGIN = "origin"
        const val EXTRA_CHIRP = "chirp"
        const val EXTRA_HOLD = "hold"

        fun intent(ctx: Context, origin: String, withChirp: Boolean, hold: Boolean): Intent =
            Intent(ctx, MicTrampolineActivity::class.java)
                .putExtra(EXTRA_ORIGIN, origin).putExtra(EXTRA_CHIRP, withChirp).putExtra(EXTRA_HOLD, hold)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_HISTORY)

        /** From the overlay tap. A user's tap on our overlay + "Display over other apps" lets Android start this from the background. */
        fun launch(ctx: Context, origin: String, withChirp: Boolean, hold: Boolean): Boolean {
            val now = System.currentTimeMillis()
            return try {
                MicGate.trampolineLaunched(now)
                ctx.startActivity(intent(ctx, origin, withChirp, hold))
                true
            } catch (e: Throwable) {
                MicGate.trampolineDone()
                MicDiag.fail("trampoline", "mic: background se nahi khula", "${e.javaClass.simpleName}: ${e.message?.take(60)}")   // v0.9.3
                false
            }
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private var listened = false
    private var finished = false
    private var hold = false
    private val waiter: (Boolean) -> Unit = { _ -> h.post { listenThenMaybeFinish() } }
    private val timeout = Runnable { listenThenMaybeFinish() }
    private val holdEnd = Runnable { finishQuiet() }
    @Volatile private var sawListening = false
    /** hold: end with the listen (LISTENING → anything else; a handoff retry goes back to LISTENING within ~0.5 s). */
    private val stateL: (JState) -> Unit = { s ->
        if (s == JState.LISTENING) sawListening = true
        else if (hold && listened && sawListening) h.postDelayed({ if (Assistant.state != JState.LISTENING) finishQuiet() }, 700)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        noAnim()
        // touch-through + never steals the keyboard / back key from the app he is in
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        hold = intent?.getBooleanExtra(EXTRA_HOLD, false) == true
    }

    private var promoted = false
    override fun onResume() {
        super.onResume()
        if (promoted || finished) return
        promoted = true
        // resumed = JARVIS is the top app right now → this start carries while-in-use mic access (Android 11+, also 14+)
        MicGate.awaitPromotion(waiter)
        val ok = try {
            JarvisService.promote(this)
            true
        } catch (e: Throwable) {
            MicDiag.fail("service", "mic: background se nahi khula", "mic service start: ${e.javaClass.simpleName}: ${e.message?.take(60)}")   // v0.9.3
            false
        }
        if (!ok) { MicGate.dropWaiter(waiter); listenThenMaybeFinish(); return }
        MicDiag.note("trampoline", "service promote asked, waiting ${MicGate.PROMOTE_WAIT_MS} ms")
        h.postDelayed(timeout, MicGate.PROMOTE_WAIT_MS)
    }

    private fun listenThenMaybeFinish() {
        if (listened || finished) return
        listened = true
        h.removeCallbacks(timeout); MicGate.dropWaiter(waiter)
        val origin = intent?.getStringExtra(EXTRA_ORIGIN) ?: "overlay"
        val chirp = intent?.getBooleanExtra(EXTRA_CHIRP, true) != false
        try { Assistant.listenNow(withChirp = chirp, origin = origin, gated = true) } catch (_: Throwable) {}
        if (hold) {
            Assistant.onState(stateL)
            h.postDelayed(holdEnd, MicGate.HOLD_MAX_MS)
        } else {
            // a beat so the service's startForeground lands while we are still on screen, then gone
            h.postDelayed({ finishQuiet() }, 250)
        }
    }

    private fun finishQuiet() {
        if (finished) return
        finished = true
        h.removeCallbacksAndMessages(null)
        try { Assistant.offState(stateL) } catch (_: Throwable) {}
        MicGate.trampolineDone()
        try { finish() } catch (_: Throwable) {}
        noAnim()
    }

    @Suppress("DEPRECATION")
    private fun noAnim() {
        try {
            if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overridePendingTransition(0, 0)
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        MicGate.dropWaiter(waiter)
        try { Assistant.offState(stateL) } catch (_: Throwable) {}
        if (!finished) MicGate.trampolineDone()
        super.onDestroy()
    }
}
