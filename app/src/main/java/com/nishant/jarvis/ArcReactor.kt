package com.nishant.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * v1.34 arc-reactor orb (Canvas only, no bitmaps, no per-frame allocation except a colour lerp): glow, segmented outer ring,
 * live mic equalizer ticks (LISTENING), counter-spinning arcs (THINKING), a circular waveform following the TTS lip timeline (SPEAKING),
 * a yellow shockwave on wake, 10 coils + triangle core like Tony's Mk II. [draw] is deterministic in t → the box renders demo frames with it.
 */
class ArcReactorPainter {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val oval = RectF()
    private val m = Matrix()
    private var glowShader: RadialGradient? = null
    private var coreShader: RadialGradient? = null
    private var shaderKey = 0L

    private fun alpha(c: Int, a: Float) = Color.argb((Color.alpha(c) * a.coerceIn(0f, 1f)).toInt(), Color.red(c), Color.green(c), Color.blue(c))

    private fun shaders(t: HudCore.Tint) {
        val key = t.glow.toLong() shl 32 or (t.core.toLong() and 0xffffffffL)
        if (key == shaderKey && glowShader != null) return
        shaderKey = key
        // v0.8.1: no glow halo and no gradient core (plain solid overlay colours only); shaders stay null
        glowShader = null
        coreShader = null
    }
    private fun place(s: Shader, cx: Float, cy: Float, r: Float) { m.reset(); m.setScale(r, r); m.postTranslate(cx, cy); s.setLocalMatrix(m) }

    /**
     * [t] seconds, [level] 0..1 mic level (used only in LISTENING), [speak] 0..1 TTS envelope (SPEAKING), [flash] 0..1 progress of the wake shockwave
     * (≥1 = none), [small] = the edge dot (glow + core + one ring only).
     */
    fun draw(c: Canvas, cx: Float, cy: Float, r: Float, t: Float, mode: HudCore.Mode, level: Float, speak: Float, tint: HudCore.Tint, flash: Float = 1f, small: Boolean = false) {
        shaders(tint)
        val breath = 0.5f + 0.5f * sin(t * 2f * PI.toFloat() / 4f)            // 4 s breathing
        val lv = if (HudCore.usesMic(mode)) level.coerceIn(0f, 1f) else 0f
        val sp = if (mode == HudCore.Mode.SPEAKING) speak.coerceIn(0f, 1f) else 0f
        val energy = when (mode) {
            HudCore.Mode.SLEEP -> 0.18f + 0.10f * breath
            HudCore.Mode.WAKE -> 1f
            HudCore.Mode.LISTENING -> 0.55f + 0.45f * lv
            HudCore.Mode.THINKING -> 0.6f + 0.15f * sin(t * 9f)
            HudCore.Mode.SPEAKING -> 0.55f + 0.45f * sp
            HudCore.Mode.DONE -> 0.7f
        }
        // 1. glow
        // 1. (v0.8.1) glow halo removed: plain solid colours
        val ringCol = if (mode == HudCore.Mode.SLEEP) alpha(tint.ring, 0.55f) else tint.ring
        val spin = when (mode) { HudCore.Mode.SLEEP -> 6f; HudCore.Mode.LISTENING -> 24f; HudCore.Mode.THINKING -> 220f; HudCore.Mode.SPEAKING -> 45f; HudCore.Mode.WAKE -> 120f; HudCore.Mode.DONE -> 30f }
        // 2. outer segmented ring
        stroke.color = ringCol; stroke.strokeWidth = r * (if (small) 0.12f else 0.055f); stroke.shader = null
        val ro = r * 0.92f
        oval.set(cx - ro, cy - ro, cx + ro, cy + ro)
        val segs = if (small) 3 else 10
        val step = 360f / segs
        for (i in 0 until segs) c.drawArc(oval, t * spin + i * step, step * 0.68f, false, stroke)
        if (!small) {
            // 3. thinking: two counter-rotating arcs
            if (mode == HudCore.Mode.THINKING) {
                val r2 = r * 0.80f; oval.set(cx - r2, cy - r2, cx + r2, cy + r2)
                stroke.strokeWidth = r * 0.06f
                stroke.color = HudCore.OVL_WHITE; c.drawArc(oval, t * 330f, 70f, false, stroke)
                stroke.color = tint.glow; c.drawArc(oval, -t * 260f + 180f, 95f, false, stroke)
            }
            // 4. ticks: equalizer (listening) / waveform (speaking) / calm ticks
            val rt = r * 0.70f
            if (mode == HudCore.Mode.SPEAKING) {
                path.rewind()
                val n = 96
                for (i in 0..n) {
                    val a = (i % n) * 2f * PI.toFloat() / n
                    val wobble = sin(a * 6f + t * 11f) * 0.6f + sin(a * 11f - t * 7f) * 0.4f
                    val rr = rt + r * (0.015f + 0.13f * sp) * wobble
                    val x = cx + rr * cos(a); val y = cy + rr * sin(a)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                stroke.color = tint.core; stroke.strokeWidth = r * 0.035f; c.drawPath(path, stroke)
            } else {
                val n = 48
                stroke.strokeWidth = r * 0.026f
                for (i in 0 until n) {
                    val a = i * 2f * PI.toFloat() / n + t * 0.15f
                    val bar = when (mode) {
                        HudCore.Mode.LISTENING -> r * (0.03f + 0.17f * lv * (0.55f + 0.45f * sin(i * 1.7f + t * 10f)))
                        HudCore.Mode.WAKE -> r * 0.12f
                        else -> r * 0.035f
                    }
                    val ca = cos(a); val sa = sin(a)
                    stroke.color = if (i % 4 == 0) tint.core else ringCol
                    c.drawLine(cx + ca * (rt - bar * 0.3f), cy + sa * (rt - bar * 0.3f), cx + ca * (rt + bar), cy + sa * (rt + bar), stroke)
                }
            }
            // 5. ten coils around the core (Mk I/II)
            val c0 = r * 0.40f; val c1 = r * 0.56f
            fill.color = alpha(tint.deep, 0.9f); stroke.color = alpha(tint.core, 0.35f + 0.5f * energy); stroke.strokeWidth = r * 0.018f
            val rot = t * (if (mode == HudCore.Mode.THINKING) 60f else 8f)
            for (i in 0 until 10) {
                val a0 = Math.toRadians((rot + i * 36f - 12f).toDouble()).toFloat(); val a1 = Math.toRadians((rot + i * 36f + 12f).toDouble()).toFloat()
                path.rewind()
                path.moveTo(cx + c0 * cos(a0), cy + c0 * sin(a0)); path.lineTo(cx + c1 * cos(a0 - 0.05f), cy + c1 * sin(a0 - 0.05f))
                path.lineTo(cx + c1 * cos(a1 + 0.05f), cy + c1 * sin(a1 + 0.05f)); path.lineTo(cx + c0 * cos(a1), cy + c0 * sin(a1)); path.close()
                c.drawPath(path, fill); c.drawPath(path, stroke)
            }
        }
        // 6. core
        val cr = r * (if (small) 0.55f else 0.34f) * (0.92f + 0.12f * energy)
        core.shader = null; core.color = alpha(HudCore.OVL_LIGHT, 0.35f + 0.65f * energy); c.drawCircle(cx, cy, cr, core)
        if (!small) {
            // Mk II triangle
            val tr = r * 0.22f
            path.rewind()
            for (k in 0..2) { val a = (-90f + k * 120f) * PI.toFloat() / 180f; val x = cx + tr * cos(a); val y = cy + tr * sin(a); if (k == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            path.close()
            stroke.color = alpha(Color.WHITE, 0.25f + 0.55f * energy); stroke.strokeWidth = r * 0.03f; c.drawPath(path, stroke)
        }
        // 7. wake shockwave + done ring
        if (flash < 1f) {
            val p = flash.coerceIn(0f, 1f)
            stroke.color = alpha(HudCore.OVL_WHITE, 1f - p); stroke.strokeWidth = r * 0.08f * (1f - p) + 1f
            c.drawCircle(cx, cy, r * (0.5f + 0.9f * p), stroke)
        }
        if (mode == HudCore.Mode.DONE && !small) {
            stroke.color = alpha(tint.core, 0.9f); stroke.strokeWidth = r * 0.05f
            oval.set(cx - r, cy - r, cx + r, cy + r); c.drawArc(oval, -90f, 360f, false, stroke)
        }
    }
}

/** The orb as a View: 60 fps while active, ~12 fps as the sleeping dot, stops when hidden/detached. [clock] is replaceable for offscreen renders. */
class ArcReactorView(ctx: Context) : View(ctx) {
    val painter = ArcReactorPainter()
    var mode = HudCore.Mode.SLEEP
    var tint = HudCore.JARVIS_TINT
    var small = false
    var level = 0f          // target mic level
    private var shown = 0f  // smoothed
    var speak = 0f
    var flashStart = -1L
    var clock: () -> Long = { SystemClock.uptimeMillis() }
    var animate = true
    init { contentDescription = "Friday orb" }

    fun flash() { flashStart = clock() }

    override fun onDraw(c: Canvas) {
        val now = clock()
        shown += (level - shown) * 0.35f
        val f = if (flashStart < 0) 1f else ((now - flashStart) / HudCore.WAKE_FLASH_MS.toFloat()).coerceAtMost(1f)
        // v0.9.0: the big orb breathes with the voice: mic level while he talks, the spoken-reply envelope while Friday talks
        val voice = if (small) 0f else when (mode) { HudCore.Mode.LISTENING -> shown; HudCore.Mode.SPEAKING -> speak; else -> 0f }.coerceIn(0f, 1f)
        val r = minOf(width, height) / 2f * (if (small) 0.6f else 0.74f) * (1f + 0.14f * voice)   // the HUD row does not clip children
        painter.draw(c, width / 2f, height / 2f, r, (now % 3_600_000L) / 1000f, mode, shown, speak, tint, f, small)
        if (animate && isAttachedToWindow && isShown && display?.state != android.view.Display.STATE_OFF) postInvalidateDelayed(HudCore.frameDelayMs(mode, small))
    }
}
