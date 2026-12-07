package com.nishant.jarvis

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v1.37 built-in live wallpapers (12 new + the 4 v1.31 styles). Every frame is a pure function of (w, h, time): no state, no allocation
 * of bitmaps, so the same code draws the full-screen wallpaper, the 3-column animated gallery tiles and the demo video.
 * Sizes are in "design px" of a 720-wide screen, scaled by [u].
 */
object PresetPainter {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private fun rnd(i: Int, k: Int): Float { var x = i * 374761393 + k * 668265263; x = (x xor (x ushr 13)) * 1274126177; x = x xor (x ushr 16); return (x and 0xffffff) / 16777216f }
    private fun frac(x: Float) = x - kotlin.math.floor(x)

    fun draw(c: Canvas, w: Int, h: Int, id: String, tMs: Long) {
        val t = (tMs % 3_600_000L) / 1000f
        val u = w / 720f
        p.reset(); p.isAntiAlias = true
        when (id) {
            "nebula" -> nebula(c, w, h, t, u)
            "reactor_pulse" -> reactor(c, w, h, t, u)
            "rain_glass" -> rain(c, w, h, t, u)
            "aurora" -> aurora(c, w, h, t, u)
            "waves" -> waves(c, w, h, t, u)
            "fireflies" -> fireflies(c, w, h, t, u)
            "neon_grid" -> neonGrid(c, w, h, t, u)
            "warp" -> warp(c, w, h, t, u)
            "bubbles" -> bubbles(c, w, h, t, u)
            "galaxy" -> galaxy(c, w, h, t, u)
            "snow" -> snow(c, w, h, t, u)
            "lava" -> lava(c, w, h, t, u)
            else -> { val s = LivePainter.State().also { it.t = tMs }; LivePainter.draw(c, w, h, id, s) }
        }
        p.shader = null; p.maskFilter = null
    }

    private fun vgrad(c: Canvas, w: Int, h: Int, top: Int, bottom: Int) { p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP); p.style = Paint.Style.FILL; c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null }
    private fun glow(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Int) {
        if (r <= 0.5f) return
        p.shader = RadialGradient(x, y, r, intArrayOf(Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)), Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))), null, Shader.TileMode.CLAMP)
        p.style = Paint.Style.FILL; c.drawCircle(x, y, r, p); p.shader = null
    }
    private fun stars(c: Canvas, w: Int, h: Int, t: Float, u: Float, n: Int, seed: Int) {
        p.style = Paint.Style.FILL
        for (i in 0 until n) {
            val x = rnd(i, seed) * w; val y = rnd(i, seed + 1) * h
            val tw = 0.55f + 0.45f * sin(t * (0.8f + rnd(i, seed + 2) * 2.5f) + i)
            p.color = Color.argb((60 + 170 * tw).toInt().coerceIn(0, 255), 230, 240, 255); c.drawCircle(x, y, (0.8f + rnd(i, seed + 3) * 1.8f) * u, p)
        }
    }

    private fun nebula(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(6, 4, 22), Color.rgb(2, 2, 8))
        val cols = intArrayOf(Color.rgb(140, 40, 200), Color.rgb(20, 120, 220), Color.rgb(240, 70, 140), Color.rgb(20, 190, 200), Color.rgb(250, 150, 61))
        for (i in 0 until 7) {
            val a = t * (0.05f + 0.03f * i) + i * 1.7f
            val x = w * (0.5f + 0.32f * sin(a) * (0.6f + 0.4f * rnd(i, 1))); val y = h * (0.45f + 0.3f * cos(a * 0.8f + i))
            glow(c, x, y, (260 + 160 * rnd(i, 2)) * u * (1f + 0.12f * sin(t * 0.4f + i)), cols[i % cols.size], 120)
        }
        stars(c, w, h, t, u, 140, 11)
    }

    private fun reactor(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(2, 14, 22), Color.rgb(0, 2, 6))
        val cx = w / 2f; val cy = h * 0.46f; val pulse = 0.5f + 0.5f * sin(t * 2.4f)
        glow(c, cx, cy, 330 * u * (0.85f + 0.25f * pulse), Color.rgb(60, 220, 255), (90 + 80 * pulse).toInt())
        // shock rings
        for (k in 0 until 3) { val ph = frac(t * 0.45f + k / 3f); p.style = Paint.Style.STROKE; p.strokeWidth = 3 * u; p.color = Color.argb(((1 - ph) * 160).toInt(), 120, 230, 255); c.drawCircle(cx, cy, (120 + 300 * ph) * u, p) }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 14 * u; p.color = Color.argb(220, 40, 170, 210); c.drawCircle(cx, cy, 150 * u, p)
        // 10 coils, rotating
        p.strokeWidth = 18 * u; p.strokeCap = Paint.Cap.BUTT
        val rot = t * 20f
        for (i in 0 until 10) { p.color = Color.argb(200 + (55 * pulse).toInt(), 150, 235, 255); val a = rot + i * 36f; c.drawArc(cx - 118 * u, cy - 118 * u, cx + 118 * u, cy + 118 * u, a, 22f, false, p) }
        p.strokeWidth = 4 * u; p.color = Color.argb(200, 200, 250, 255); c.drawCircle(cx, cy, 92 * u, p)
        // triangle core (Mk II)
        path.reset(); val r = 62 * u
        for (i in 0 until 3) { val a = (-90 + i * 120 - rot * 0.5f) * PI.toFloat() / 180f; val x = cx + r * cos(a); val y = cy + r * sin(a); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        path.close(); p.strokeWidth = 7 * u; p.color = Color.argb(255, 220, 252, 255); c.drawPath(path, p)
        p.style = Paint.Style.FILL; glow(c, cx, cy, 70 * u, Color.WHITE, (180 + 70 * pulse).toInt())
        // HUD ticks
        p.style = Paint.Style.STROKE; p.strokeWidth = 2 * u
        for (i in 0 until 60) { val a = (i * 6f - rot * 0.3f) * PI.toFloat() / 180f; val r1 = 205 * u; val r2 = (if (i % 5 == 0) 225 else 214) * u; p.color = Color.argb(140, 90, 220, 255); c.drawLine(cx + r1 * cos(a), cy + r1 * sin(a), cx + r2 * cos(a), cy + r2 * sin(a), p) }
    }

    private fun rain(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(10, 22, 40), Color.rgb(25, 18, 30))
        // blurred city bokeh behind the glass
        val cols = intArrayOf(Color.rgb(250, 150, 61), Color.rgb(252, 197, 101), Color.rgb(60, 200, 230), Color.rgb(240, 90, 120))
        for (i in 0 until 26) glow(c, rnd(i, 3) * w, h * (0.45f + 0.5f * rnd(i, 4)), (40 + 60 * rnd(i, 5)) * u, cols[i % 4], (60 + 50 * (0.5f + 0.5f * sin(t * 0.7f + i))).toInt())
        // static droplets
        p.style = Paint.Style.FILL
        for (i in 0 until 90) { val x = rnd(i, 7) * w; val y = rnd(i, 8) * h; val r = (1.5f + 3.5f * rnd(i, 9)) * u; p.color = Color.argb(70, 200, 230, 255); c.drawCircle(x, y, r, p); p.color = Color.argb(150, 255, 255, 255); c.drawCircle(x - r * 0.3f, y - r * 0.3f, r * 0.35f, p) }
        // running drops with trails
        for (i in 0 until 22) {
            val speed = 0.06f + 0.12f * rnd(i, 10); val ph = frac(t * speed + rnd(i, 11)); val x = rnd(i, 12) * w + sin(ph * 9f + i) * 4 * u; val y = ph * (h + 80 * u) - 40 * u
            val r = (4f + 4f * rnd(i, 13)) * u
            p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.7f; p.color = Color.argb(60, 210, 235, 255); c.drawLine(x, y - 120 * u * rnd(i, 14), x, y, p)
            p.style = Paint.Style.FILL; p.color = Color.argb(110, 220, 240, 255); c.drawCircle(x, y, r, p); p.color = Color.argb(200, 255, 255, 255); c.drawCircle(x - r * 0.3f, y - r * 0.35f, r * 0.3f, p)
        }
    }

    private fun aurora(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(2, 8, 20), Color.rgb(4, 22, 30))
        stars(c, w, (h * 0.7f).toInt(), t, u, 110, 21)
        val cols = intArrayOf(Color.rgb(40, 255, 160), Color.rgb(60, 200, 255), Color.rgb(170, 90, 255))
        p.style = Paint.Style.FILL
        for (band in 0 until 3) {
            val baseY = h * (0.22f + band * 0.09f)
            val step = max(4f, 10 * u)
            var x = 0f
            while (x <= w) {
                val n = sin(x / (w * 0.21f) + t * (0.35f + band * 0.1f) + band) * 0.6f + sin(x / (w * 0.09f) - t * 0.5f + band * 2) * 0.4f
                val y = baseY + n * 70 * u
                val len = (180 + 140 * (0.5f + 0.5f * sin(x / (w * 0.13f) + t * 0.8f + band))) * u
                val col = cols[band]
                p.shader = LinearGradient(x, y, x, y + len, intArrayOf(Color.argb(150, Color.red(col), Color.green(col), Color.blue(col)), Color.argb(0, Color.red(col), Color.green(col), Color.blue(col))), null, Shader.TileMode.CLAMP)
                p.isAntiAlias = false   // edge-to-edge columns: no AA seams, no double-alpha stripes
                c.drawRect(kotlin.math.floor(x), y, kotlin.math.floor(x + step), y + len, p)
                x += step
            }
            p.shader = null; p.isAntiAlias = true
        }
        // mountains silhouette
        path.reset(); path.moveTo(0f, h.toFloat()); var x = 0f
        while (x <= w) { path.lineTo(x, h * 0.78f - (abs(sin(x / (w * 0.17f))) * 120 + sin(x / (w * 0.05f)) * 18) * u); x += 8 * u }
        path.lineTo(w.toFloat(), h.toFloat()); path.close(); p.color = Color.rgb(3, 8, 12); c.drawPath(path, p)
    }

    private fun waves(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(8, 20, 48), Color.rgb(2, 6, 16))
        glow(c, w * 0.7f, h * 0.2f, 70 * u, Color.rgb(255, 245, 220), 255); glow(c, w * 0.7f, h * 0.2f, 220 * u, Color.rgb(160, 200, 255), 70)
        stars(c, w, (h * 0.45f).toInt(), t, u, 60, 31)
        p.style = Paint.Style.FILL
        for (k in 0 until 6) {
            val y0 = h * (0.5f + k * 0.085f); val amp = (14 + k * 6) * u; val sp = 0.6f + k * 0.25f
            path.reset(); path.moveTo(0f, h.toFloat()); var x = 0f
            while (x <= w + 8) { path.lineTo(x, y0 + sin(x / (w * (0.18f - k * 0.012f)) + t * sp + k) * amp + sin(x / (w * 0.07f) - t * sp * 1.3f) * amp * 0.25f); x += 8 * u }
            path.lineTo(w.toFloat(), h.toFloat()); path.close()
            val a = 255; val g = 40 + k * 18; p.color = Color.argb(a, 4 + k * 4, g / 2 + 20, 70 + k * 22); c.drawPath(path, p)
        }
        // moon path shimmer
        for (i in 0 until 30) { val y = h * (0.53f + rnd(i, 33) * 0.4f); val ww = (20 + 50 * rnd(i, 34)) * u * (0.6f + 0.4f * sin(t * 2 + i)); p.color = Color.argb(90, 220, 235, 255); c.drawRect(w * 0.7f - ww / 2, y, w * 0.7f + ww / 2, y + 2.5f * u, p) }
    }

    private fun fireflies(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(4, 16, 18), Color.rgb(2, 6, 4))
        // grass / tree silhouettes
        p.style = Paint.Style.FILL; p.color = Color.rgb(2, 10, 6)
        for (i in 0 until 40) { val x = rnd(i, 41) * w; val hh = (120 + 260 * rnd(i, 42)) * u; path.reset(); path.moveTo(x - 6 * u, h.toFloat()); path.quadTo(x + sin(t + i) * 10 * u, h - hh * 0.6f, x + 10 * u * sin(t * 0.7f + i), h - hh); path.lineTo(x + 6 * u, h.toFloat()); path.close(); c.drawPath(path, p) }
        for (i in 0 until 45) {
            val x = w * (rnd(i, 43) + 0.08f * sin(t * (0.2f + 0.3f * rnd(i, 44)) + i)) ; val y = h * (0.3f + 0.65f * rnd(i, 45) + 0.05f * cos(t * (0.25f + 0.2f * rnd(i, 46)) + i * 2))
            val blink = (0.5f + 0.5f * sin(t * (1.2f + rnd(i, 47) * 2f) + i * 3)).let { it * it }
            glow(c, x, y, 22 * u * (0.6f + blink), Color.rgb(220, 255, 120), (40 + 200 * blink).toInt()); p.color = Color.argb((120 + 135 * blink).toInt(), 255, 255, 200); c.drawCircle(x, y, 2.2f * u, p)
        }
    }

    private fun neonGrid(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(18, 2, 40), Color.rgb(40, 0, 50))
        stars(c, w, (h * 0.5f).toInt(), t, u, 70, 51)
        val hy = h * 0.58f
        // sun with stripes
        val sr = 170 * u; val sx = w / 2f; val sy = hy - 60 * u
        glow(c, sx, sy, sr * 1.9f, Color.rgb(255, 60, 160), 110)
        p.shader = LinearGradient(0f, sy - sr, 0f, sy + sr, Color.rgb(253, 229, 0), Color.rgb(255, 40, 150), Shader.TileMode.CLAMP); p.style = Paint.Style.FILL
        c.save(); c.clipRect(0f, 0f, w.toFloat(), hy); c.drawCircle(sx, sy, sr, p); p.shader = null
        p.color = Color.rgb(30, 0, 50); for (i in 0 until 6) { val yy = sy + sr * (0.1f + i * 0.16f); c.drawRect(sx - sr, yy, sx + sr, yy + (4 + i * 2.5f) * u, p) }
        c.restore()
        // floor grid
        p.color = Color.rgb(16, 0, 30); c.drawRect(0f, hy, w.toFloat(), h.toFloat(), p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f * u
        for (i in -14..14) { p.color = Color.argb(200, 255, 60, 200); c.drawLine(sx + i * 30 * u, hy, sx + i * w * 0.22f, h.toFloat(), p) }
        val ph = frac(t * 0.6f)
        for (k in 0 until 14) { val z = (k + ph) / 14f; val y = hy + (h - hy) * z * z; p.color = Color.argb((60 + 195 * z).toInt().coerceAtMost(255), 80, 220, 255); c.drawLine(0f, y, w.toFloat(), y, p) }
        p.strokeWidth = 4 * u; p.color = Color.rgb(255, 120, 230); c.drawLine(0f, hy, w.toFloat(), hy, p)
    }

    private fun warp(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        p.style = Paint.Style.FILL; p.color = Color.rgb(1, 2, 8); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val cx = w / 2f; val cy = h * 0.45f; val maxR = sqrt((w * w + h * h).toFloat()) * 0.6f
        glow(c, cx, cy, 160 * u, Color.rgb(90, 150, 255), 90)
        p.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 160) {
            val a = rnd(i, 61) * 2 * PI.toFloat(); val z = frac(rnd(i, 62) + t * (0.18f + 0.1f * rnd(i, 63)))
            val r1 = maxR * z * z * z; val r2 = maxR * (z * 0.93f).let { it * it * it }
            p.style = Paint.Style.STROKE; p.strokeWidth = (0.6f + 3.2f * z) * u
            p.color = Color.argb((40 + 215 * z).toInt().coerceAtMost(255), (180 + 75 * rnd(i, 64)).toInt(), 220, 255)
            c.drawLine(cx + cos(a) * r2, cy + sin(a) * r2, cx + cos(a) * r1, cy + sin(a) * r1, p)
        }
    }

    private fun bubbles(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(4, 52, 63), Color.rgb(1, 14, 26))
        for (i in 0 until 6) { val x = w * rnd(i, 71); p.shader = LinearGradient(x, 0f, x + 90 * u, h.toFloat(), Color.argb(40, 160, 240, 255), Color.argb(0, 160, 240, 255), Shader.TileMode.CLAMP); p.style = Paint.Style.FILL; path.reset(); path.moveTo(x, 0f); path.lineTo(x + (60 + 60 * rnd(i, 72)) * u, 0f); path.lineTo(x + 240 * u, h.toFloat()); path.lineTo(x + 120 * u, h.toFloat()); path.close(); c.drawPath(path, p) }
        p.shader = null
        for (i in 0 until 40) {
            val sp = 0.03f + 0.06f * rnd(i, 73); val ph = frac(t * sp + rnd(i, 74)); val r = (6 + 34 * rnd(i, 75)) * u
            val x = rnd(i, 76) * w + sin(t * 1.3f + i) * 14 * u; val y = h + r - ph * (h + 2 * r)
            p.style = Paint.Style.FILL; p.color = Color.argb(28, 180, 240, 255); c.drawCircle(x, y, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * u; p.color = Color.argb(150, 200, 245, 255); c.drawCircle(x, y, r, p)
            p.style = Paint.Style.FILL; p.color = Color.argb(200, 255, 255, 255); c.drawCircle(x - r * 0.38f, y - r * 0.38f, r * 0.18f, p)
        }
    }

    private fun galaxy(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        p.style = Paint.Style.FILL; p.color = Color.rgb(2, 2, 10); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        stars(c, w, h, t, u, 90, 81)
        val cx = w / 2f; val cy = h * 0.47f
        glow(c, cx, cy, 300 * u, Color.rgb(120, 80, 255), 70)
        val rot = t * 0.12f
        for (i in 0 until 520) {
            val arm = i % 3; val d = rnd(i, 82); val r = d * 330 * u
            val a = arm * 2.094f + d * 5.2f + rot + (rnd(i, 83) - 0.5f) * 0.5f
            val x = cx + cos(a) * r; val y = cy + sin(a) * r * 0.62f
            val col = if (d < 0.25f) Color.rgb(255, 230, 190) else if (arm == 0) Color.rgb(150, 190, 255) else if (arm == 1) Color.rgb(230, 150, 255) else Color.rgb(120, 230, 255)
            p.color = Color.argb((90 + 160 * (1 - d)).toInt().coerceAtMost(255), Color.red(col), Color.green(col), Color.blue(col)); c.drawCircle(x, y, (0.8f + 2.2f * rnd(i, 84)) * u, p)
        }
        glow(c, cx, cy, 70 * u, Color.rgb(255, 240, 210), 230)
    }

    private fun snow(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(10, 20, 44), Color.rgb(30, 44, 70))
        glow(c, w * 0.28f, h * 0.17f, 60 * u, Color.rgb(250, 250, 240), 255); glow(c, w * 0.28f, h * 0.17f, 200 * u, Color.rgb(180, 210, 255), 60)
        // hills + pines
        p.style = Paint.Style.FILL; p.color = Color.rgb(220, 232, 245); path.reset(); path.moveTo(0f, h.toFloat()); var x = 0f
        while (x <= w) { path.lineTo(x, h * 0.82f - sin(x / (w * 0.3f)) * 50 * u); x += 10 * u }; path.lineTo(w.toFloat(), h.toFloat()); path.close(); c.drawPath(path, p)
        p.color = Color.rgb(10, 30, 36)
        for (i in 0 until 9) { val px = w * (0.05f + i * 0.11f + 0.03f * rnd(i, 91)); val base = h * 0.82f - sin(px / (w * 0.3f)) * 50 * u; val th = (110 + 90 * rnd(i, 92)) * u
            path.reset(); path.moveTo(px, base - th); path.lineTo(px - th * 0.28f, base); path.lineTo(px + th * 0.28f, base); path.close(); c.drawPath(path, p) }
        for (i in 0 until 130) {
            val sp = 0.04f + 0.08f * rnd(i, 93); val ph = frac(t * sp + rnd(i, 94)); val r = (1.2f + 3.5f * rnd(i, 95)) * u
            val sx = rnd(i, 96) * w + sin(t * 0.8f + i) * 20 * u; val sy = ph * (h + 10) - 5
            p.color = Color.argb((140 + 110 * rnd(i, 97)).toInt(), 255, 255, 255); c.drawCircle(sx, sy, r, p)
        }
    }

    private fun lava(c: Canvas, w: Int, h: Int, t: Float, u: Float) {
        vgrad(c, w, h, Color.rgb(40, 6, 30), Color.rgb(10, 2, 14))
        val cols = intArrayOf(Color.rgb(250, 150, 61), Color.rgb(253, 229, 0), Color.rgb(255, 80, 60), Color.rgb(255, 120, 160))
        for (i in 0 until 9) {
            val ph = t * (0.05f + 0.04f * rnd(i, 101)) + rnd(i, 102) * 6.28f
            val x = w * (0.2f + 0.6f * rnd(i, 103) + 0.12f * sin(ph * 1.3f)); val y = h * (0.5f + 0.42f * sin(ph))
            val r = (90 + 90 * rnd(i, 104)) * u * (1f + 0.15f * sin(t * 0.9f + i))
            glow(c, x, y, r * 1.9f, cols[i % 4], 90)
            p.shader = RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.2f, intArrayOf(Color.rgb(255, 230, 150), cols[i % 4], Color.argb(200, Color.red(cols[i % 4]), Color.green(cols[i % 4]) / 2, 20)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            p.style = Paint.Style.FILL; c.drawCircle(x, y, r, p); p.shader = null
        }
    }

    /** A still frame for the lock screen ("live" lock isn't allowed for other apps on stock Android / One UI). */
    fun still(w: Int, h: Int, id: String, tMs: Long = 4_200L): android.graphics.Bitmap {
        val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        draw(Canvas(b), w, h, id, tMs); return b
    }
}

/** Animated preview (gallery tile or full screen): redraws only while attached + shown, at [fps] (tiles 12, full preview = the preset's own cap). */
class PresetView(ctx: android.content.Context, var presetId: String, private val fps: Int = 12) : android.view.View(ctx) {
    /** Wall-clock time, so the Clock / HUD presets show the real time in the tiles too. */
    var clock: () -> Long = { System.currentTimeMillis() }
    var animate = true
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (width <= 0 || height <= 0) return
        PresetPainter.draw(c, width, height, presetId, clock())
        if (animate && isAttachedToWindow && isShown) postInvalidateDelayed(1000L / fps.coerceIn(1, LivePresets.FPS_CAP))
    }
}
