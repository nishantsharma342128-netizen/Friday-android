package com.nishant.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** v1.66 ISHA edge glow painter: soft purple light along the rounded screen edge, brightest in the 4 corners. */
object IshaGlowPainter {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val corner = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val m = Matrix()
    // v0.8.1: edge light is plain white / grey (was purple + pink neon sweep)
    private val COLORS = intArrayOf(HudCore.OVL_WHITE, HudCore.OVL_LIGHT, HudCore.OVL_GREY, HudCore.OVL_MID, HudCore.OVL_WHITE)

    fun draw(c: Canvas, w: Int, h: Int, intensity: Float, angle: Float, radius: Float, density: Float) {
        if (intensity <= 0.01f) return
        val k = intensity.coerceIn(0f, 1f)
        val sweep = SweepGradient(w / 2f, h / 2f, COLORS, null)
        m.reset(); m.setRotate(angle, w / 2f, h / 2f); sweep.setLocalMatrix(m)
        stroke.shader = sweep
        // layered strokes: thick + faint outside → thin + bright at the very edge
        val layers = 14
        for (i in layers downTo 1) {
            val sw = density * (2f + i * 2.4f)
            stroke.strokeWidth = sw
            stroke.alpha = (255 * k * (0.035f + 0.42f / (i * 1.05f))).toInt().coerceIn(0, 255)
            val inset = sw / 2f - density * 1.5f
            r.set(inset, inset, w - inset, h - inset)
            val rr = (radius - inset).coerceAtLeast(density * 6f)
            c.drawRoundRect(r, rr, rr, stroke)
        }
        // v0.8.1: corner blooms (coloured radial glows) removed: plain edge line only
    }
}

/** The glow as a pass-through overlay over any app (ISHA woken elsewhere); added on the way up, REMOVED at zero (no idle cost). */
object IshaGlowOverlay {
    private val fader = IshaGlow.Fader()
    private var view: View? = null
    @Volatile var lastMode = IshaGlow.Mode.OFF; private set
    /** Tests: count of add / remove (Robolectric has no real window manager drawing). */
    @Volatile var adds = 0; @Volatile var removes = 0

    /** v0.8.2 (Nishant, 4:18 PM): no coloured side glow over other apps. */
    fun enabled(ctx: Context): Boolean = false

    /** Called on every Assistant state change (main thread). */
    fun onState(ctx: Context, st: JState) {
        val m = IshaGlow.mode(try { Prefs.persona } catch (_: Throwable) { Persona.JARVIS }, st, enabled(ctx))
        lastMode = m
        // inside Desk Buddy the eyes screen draws its own glow (same painter) — no second window over it
        val inBuddy = DeskBuddyGate.open
        fader.set(if (inBuddy) IshaGlow.Mode.OFF else m, System.currentTimeMillis())
        if (fader.attached && view == null && !inBuddy && BottomFace.canOverlay(ctx)) attach(ctx)
        view?.postInvalidateOnAnimation()
    }

    private fun attach(ctx: Context) {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val d = ctx.resources.displayMetrics.density
        val v = object : View(ctx.applicationContext) {
            override fun onDraw(canvas: Canvas) {
                val now = System.currentTimeMillis()
                if (!fader.step(now)) { post { detach(ctx) }; return }
                val voice = if (fader.mode == IshaGlow.Mode.SPEAK && BuddyLevel.age(now) in 0..350) BuddyLevel.level else 0.35f
                IshaGlowPainter.draw(canvas, width, height, fader.level * IshaGlow.intensity(fader.mode.takeIf { it != IshaGlow.Mode.OFF } ?: IshaGlow.Mode.LISTEN, now, voice), IshaGlow.angle(fader.mode, now), cornerRadius(this, d), d)
                postInvalidateOnAnimation()
            }
        }
        @Suppress("DEPRECATION")
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            // into the cutout on every edge, so the glow reaches the corners in portrait, landscape and reverse landscape
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try { wm.addView(v, lp); view = v; adds++ } catch (_: Throwable) { view = null }
    }

    private fun detach(ctx: Context) {
        val v = view ?: return
        view = null; removes++
        try { (ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.removeView(v) } catch (_: Throwable) {}
    }
    fun showing(): Boolean = view != null

    /** The display's real rounded corner (Android 12+), else ~40 dp. */
    fun cornerRadius(v: View, density: Float): Float {
        if (Build.VERSION.SDK_INT >= 31) try {
            val rc = v.rootWindowInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)
            if (rc != null && rc.radius > 0) return rc.radius.toFloat()
        } catch (_: Throwable) {}
        return 40f * density
    }
}
