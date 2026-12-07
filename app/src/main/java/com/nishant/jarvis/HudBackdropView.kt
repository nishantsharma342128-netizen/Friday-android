package com.nishant.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View

/**
 * v1.14.1: translucent sci-fi HUD behind the full-body character in the name-call overlay (like the reel):
 * a soft accent glow, two thin rings and slowly turning arc segments around the upper body. Cheap: ~30 fps, a few
 * strokes, no bitmaps; turns faster while listening/speaking.
 */
class HudBackdropView(ctx: Context) : View(ctx) {
    var persona: String = Persona.JARVIS
        set(v) { field = v; invalidate() }
    var jstate: JState = JState.IDLE
        set(v) { field = v; invalidate() }
    /** For renders/tests: a fixed clock instead of uptime. */
    var clock: (() -> Long)? = null
    private val born = SystemClock.uptimeMillis()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val oval = RectF()

    private fun now() = clock?.invoke() ?: (SystemClock.uptimeMillis() - born)

    override fun onDraw(c: Canvas) {
        val pal = OverlayRoute.palette(persona)
        val a = pal[0]; val b = pal[1]
        val live = jstate == JState.SPEAKING || jstate == JState.LISTENING
        val t = now() / 1000f
        val cx = width / 2f; val cy = height * 0.42f
        val r = minOf(width * 0.48f, height * 0.36f)
        fun col(c0: Int, alpha: Int) = Color.argb(alpha, Color.red(c0), Color.green(c0), Color.blue(c0))
        // soft glow
        // v0.8.1: flat translucent grey disc (was a coloured radial glow)
        fill.shader = null; fill.color = col(a, if (live) 36 else 22)
        c.drawCircle(cx, cy, r * 1.25f, fill)
        // rings
        line.strokeWidth = r * 0.012f; line.color = col(a, 90); c.drawCircle(cx, cy, r, line)
        line.strokeWidth = r * 0.006f; line.color = col(b, 70); c.drawCircle(cx, cy, r * 0.82f, line)
        // turning arc segments
        val speed = if (live) 60f else 18f
        line.strokeWidth = r * 0.03f; line.strokeCap = Paint.Cap.ROUND
        oval.set(cx - r * 0.91f, cy - r * 0.91f, cx + r * 0.91f, cy + r * 0.91f)
        line.color = col(a, if (live) 170 else 110)
        for (i in 0 until 3) c.drawArc(oval, t * speed + i * 120f, 38f, false, line)
        oval.set(cx - r * 1.08f, cy - r * 1.08f, cx + r * 1.08f, cy + r * 1.08f)
        line.strokeWidth = r * 0.012f; line.color = col(b, if (live) 140 else 80)
        for (i in 0 until 4) c.drawArc(oval, -t * speed * 0.7f + i * 90f, 22f, false, line)
        line.strokeCap = Paint.Cap.BUTT
        // tick marks
        line.strokeWidth = r * 0.008f; line.color = col(a, 60)
        for (i in 0 until 36) {
            val ang = Math.toRadians(i * 10.0); val r1 = r * 1.14f; val r2 = r * (if (i % 3 == 0) 1.2f else 1.17f)
            c.drawLine(cx + (r1 * Math.cos(ang)).toFloat(), cy + (r1 * Math.sin(ang)).toFloat(), cx + (r2 * Math.cos(ang)).toFloat(), cy + (r2 * Math.sin(ang)).toFloat(), line)
        }
        if (clock == null && isAttachedToWindow && visibility == VISIBLE) postInvalidateDelayed(33)
    }
}
