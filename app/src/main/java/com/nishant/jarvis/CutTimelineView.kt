package com.nishant.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** v1.8 cut timeline: the whole source as one bar; green = kept, coloured = cut (by reason). Tap a piece to toggle it. */
class CutTimelineView(ctx: Context) : View(ctx) {
    var segs: List<CutSeg> = emptyList(); set(v) { field = v; invalidate() }
    var totalMs: Long = 1
    var onTap: ((CutSeg) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    companion object {
        fun color(s: CutSeg): Int = when {
            s.keep && s.user -> Color.rgb(80, 220, 255)
            s.keep -> Color.rgb(61, 220, 110)
            else -> when (s.kind) {
                CutKind.RETAKE -> Color.rgb(250, 150, 61)
                CutKind.FILLER -> Color.rgb(190, 120, 255)
                CutKind.USER -> Color.rgb(255, 70, 70)
                CutKind.TRIM -> Color.rgb(255, 70, 70)
                CutKind.LOOKAWAY -> Color.rgb(255, 205, 60)
                CutKind.NOISE -> Color.rgb(120, 110, 150)
                else -> Color.rgb(70, 76, 88)
            }
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.color = Color.rgb(25, 28, 34); r.set(0f, 0f, w, h); c.drawRoundRect(r, 10f, 10f, p)
        val t = totalMs.coerceAtLeast(1).toFloat()
        for (s in segs) {
            p.color = color(s)
            val x0 = s.s / t * w; val x1 = (s.e / t * w).coerceAtLeast(x0 + 1.5f)
            r.set(x0, if (s.keep) h * 0.12f else h * 0.38f, x1, if (s.keep) h * 0.88f else h * 0.62f)
            c.drawRect(r, p)
        }
        // second ticks every 10 s
        p.color = Color.argb(140, 255, 255, 255)
        var k = 10_000L
        while (k < totalMs) { val x = k / t * w; c.drawRect(x - 1f, h - 8f, x + 1f, h, p); k += 10_000 }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val ms = (e.x / width.coerceAtLeast(1) * totalMs).toLong()
            // nearest piece within ~1.5 % of the bar (tiny cuts are still tappable)
            val tol = totalMs / 65
            val hit = segs.firstOrNull { ms >= it.s && ms < it.e && it.len >= tol } ?: segs.minByOrNull { if (ms < it.s) it.s - ms else if (ms > it.e) ms - it.e else 0L }
            hit?.let { onTap?.invoke(it) }
            performClick()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
