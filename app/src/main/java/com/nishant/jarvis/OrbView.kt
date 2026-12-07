package com.nishant.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Animated arc-reactor style orb. Reacts to Assistant.state and mic level. */
class OrbView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    var compact = false
    /** v0.9.2: the plain overlay orb: white / grey, no ticks, no arcs, no glow; it breathes slowly and swells with the voice. */
    var plain = false
    /** v1.14: draw this HUD style instead of the saved one (the style gallery tiles). */
    var styleOverride: String? = null
    private var level = 0f
    private val start = SystemClock.uptimeMillis()
    /** v0.8.2: the spoken reply's lip timeline (from the voice), so the orb pulses while Friday talks. */
    private var timeline: List<Pair<Char, Int>> = emptyList()
    private var timelineAt = 0L
    fun lipWords(json: String) { timeline = HudCore.parseTimeline(json); timelineAt = SystemClock.uptimeMillis() }
    fun lipStop() { timeline = emptyList() }

    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val path = android.graphics.Path()

    init {
        isClickable = true
    }

    override fun performClick(): Boolean = super.performClick()

    // v0.8.1: plain white / grey for every state (no neon cyan, pink, purple or amber)
    private fun colorFor(s: JState): Int = when (s) {
        JState.LISTENING -> HudCore.OVL_LIGHT
        JState.THINKING -> HudCore.OVL_WHITE
        JState.SPEAKING -> HudCore.OVL_WHITE
        JState.WAKE -> HudCore.OVL_GREY
        JState.IDLE -> HudCore.OVL_MID
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = Assistant.state
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        val target = when (s) {
            JState.LISTENING -> 0.25f + Assistant.rms * 0.75f
            JState.SPEAKING -> 0.45f + 0.35f * (0.5f + 0.5f * sin(t * 9f)) * (0.6f + 0.4f * sin(t * 3.3f))
            JState.THINKING -> 0.35f + 0.15f * sin(t * 6f)
            JState.WAKE -> 0.12f + Assistant.rms * 0.25f
            JState.IDLE -> 0.08f + 0.04f * sin(t * 1.5f)
        }
        level += (target - level) * 0.22f

        val cx = width / 2f
        // v1.14: HUD style + orb size + position (Power Pack › HUD). "compact" (floating bubble) keeps the classic look.
        val style = if (compact) "reactor" else (styleOverride ?: try { Prefs.hudStyle } catch (_: Exception) { "reactor" })
        val scale = if (compact || styleOverride != null) 1f else try { HudStyles.clampSize(Prefs.orbSize) } catch (_: Exception) { 1f }
        val cy = if (compact || styleOverride != null) height / 2f else height * (try { HudStyles.yFrac(Prefs.orbPosition) } catch (_: Exception) { 0.5f })
        // v0.8.2: voice pulse: mic level while he talks, the reply's envelope while Friday talks (level fallback when no timeline)
        val speakEnv = if (timeline.isNotEmpty()) HudCore.envelope(timeline, SystemClock.uptimeMillis() - timelineAt) else level
        val voice = when (s) { JState.LISTENING -> level; JState.SPEAKING -> speakEnv; else -> 0f }.coerceIn(0f, 1f)
        val r = min(width, height) / 2f * 0.92f * scale * (1f + 0.14f * voice)
        val c = colorFor(s)
        val speed = when (s) { JState.THINKING -> 4f; JState.LISTENING, JState.SPEAKING -> 2f; else -> 1f }
        if (plain) {
            drawPlain(canvas, cx, cy, min(width, height) / 2f * 0.80f, t, voice, c)
            if (isAttachedToWindow && visibility == VISIBLE) postInvalidateOnAnimation()
            return
        }
        if (style != "reactor") {
            HudPainter.draw(style, canvas, cx, cy, r, t, level, c, HudCore.OVL_MID, HudCore.OVL_LIGHT, speed)
            if (isAttachedToWindow && visibility == VISIBLE && HomeLook.animate()) postInvalidateOnAnimation()
            return
        }

        // background glow
        // v0.8.1: flat translucent grey disc instead of the coloured radial glow
        fill.shader = null; fill.color = withA(HudCore.OVL_DEEP, 90 + (level * 60).toInt())
        canvas.drawCircle(cx, cy, r, fill)

        if (!compact) {
            // tick ring
            tick.color = withA(c, 110)
            tick.strokeWidth = r * 0.012f
            val rot = t * 6f * speed
            for (i in 0 until 72) {
                val a = Math.toRadians((i * 5 + rot).toDouble())
                val r1 = r * 0.86f
                val r2 = r * (if (i % 6 == 0) 0.80f else 0.83f)
                canvas.drawLine(cx + r1 * cos(a).toFloat(), cy + r1 * sin(a).toFloat(), cx + r2 * cos(a).toFloat(), cy + r2 * sin(a).toFloat(), tick)
            }
        }

        // outer segmented arcs (rotating)
        drawArcs(canvas, cx, cy, r * (if (compact) 0.82f else 0.74f), r * 0.045f, 6, 42f, t * 40f * speed, c, 230)
        // inner arcs (counter-rotating)
        drawArcs(canvas, cx, cy, r * (if (compact) 0.6f else 0.58f), r * 0.03f, 4, 60f, -t * 65f * speed, HudCore.OVL_MID, 200)

        // voice wave ring
        if (s == JState.LISTENING || s == JState.SPEAKING || (!compact && s == JState.WAKE)) {
            wave.color = withA(c, 200)
            wave.strokeWidth = r * 0.018f
            path.reset()
            val base = r * 0.44f
            val n = 96
            for (i in 0..n) {
                val a = i * (2 * Math.PI / n)
                val amp = r * 0.09f * level * (0.6f + 0.4f * sin(a * 6 + t * 7).toFloat()) * sin(a * 3 - t * 5).toFloat()
                val rr = base + amp
                val x = cx + rr * cos(a).toFloat(); val y = cy + rr * sin(a).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, wave)
        }

        // core
        val coreR = r * (0.22f + level * 0.16f)
        // v0.8.1: solid light-grey core (was a pastel radial glow)
        fill.shader = null; fill.color = withA(HudCore.OVL_LIGHT, 220)
        canvas.drawCircle(cx, cy, coreR * 1.2f, fill)

        // triangle (arc-reactor)
        if (!compact) {
            arc.color = withA(HudCore.OVL_GREY, 220)
            arc.strokeWidth = r * 0.02f
            path.reset()
            for (k in 0..3) {
                val a = Math.toRadians((-90 + k * 120 + t * 10 * speed).toDouble())
                val x = cx + coreR * 0.95f * cos(a).toFloat(); val y = cy + coreR * 0.95f * sin(a).toFloat()
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, arc)
        }

        if (isAttachedToWindow && visibility == VISIBLE && HomeLook.animate()) postInvalidateOnAnimation()
    }

    /** v0.9.2: the overlay orb. A slow breath (about 4.5 s per in-and-out), a soft grey disc, a white core; no glow. */
    private fun drawPlain(canvas: Canvas, cx: Float, cy: Float, base: Float, t: Float, voice: Float, c: Int) {
        val breath = (sin(2.0 * Math.PI * t / 4.5) * 0.5 + 0.5).toFloat()
        val r = base * (0.86f + 0.07f * breath + 0.10f * voice)
        fill.shader = null
        fill.color = withA(HudCore.OVL_DEEP, 70)
        canvas.drawCircle(cx, cy, r, fill)                       // soft disc, flat (no halo)
        fill.color = withA(HudCore.OVL_MID, 170)
        canvas.drawCircle(cx, cy, r * 0.88f, fill)
        arc.color = withA(c, 150)
        arc.strokeWidth = r * 0.02f
        canvas.drawCircle(cx, cy, r * 0.88f, arc)                // thin rim, same colour family
        fill.color = withA(HudCore.OVL_LIGHT, 225)
        canvas.drawCircle(cx, cy, r * (0.34f + 0.05f * breath + 0.10f * voice), fill)   // the core breathes with the disc
    }

    private fun drawArcs(canvas: Canvas, cx: Float, cy: Float, rad: Float, w: Float, count: Int, sweep: Float, rot: Float, color: Int, alpha: Int) {
        rect.set(cx - rad, cy - rad, cx + rad, cy + rad)
        arc.color = withA(color, alpha)
        arc.strokeWidth = w
        val step = 360f / count
        for (i in 0 until count) {
            val st = rot + i * step
            // v0.8.1: the wide faint glow strokes under each arc are gone (plain sharp arcs)
            canvas.drawArc(rect, st, sweep, false, arc)
        }
    }

    private fun withA(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postInvalidateOnAnimation()
    }
}
