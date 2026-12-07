package com.nishant.jarvis

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v1.14: 15 extra HUD / orb styles (the classic arc reactor stays in [OrbView]). Plain Canvas lines/arcs/circles only —
 * no bitmaps, no blur, no per-frame allocation — so a budget GPU (Galaxy M06) keeps 60 fps. [level] is 0..1 voice energy.
 */
object HudPainter {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.MONOSPACE; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val rect = RectF()

    private fun a(c: Int, al: Int) = Color.argb(al.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    private fun line(cv: Canvas, c: Int, al: Int, w: Float) { stroke.color = a(c, al); stroke.strokeWidth = w }
    private fun glowCircle(cv: Canvas, cx: Float, cy: Float, r: Float, c: Int, al: Int) {
        fill.shader = RadialGradient(cx, cy, r, intArrayOf(a(c, al), a(c, al / 4), Color.TRANSPARENT), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, fill); fill.shader = null
    }
    private fun core(cv: Canvas, cx: Float, cy: Float, r: Float, c: Int, light: Int) {
        fill.shader = RadialGradient(cx, cy, r, intArrayOf(Color.WHITE, a(light, 230), a(c, 110), Color.TRANSPARENT), floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, r, fill); fill.shader = null
    }
    private fun rnd(i: Int, k: Int): Float { val x = sin(i * 12.9898 + k * 78.233) * 43758.5453; return (x - Math.floor(x)).toFloat() }

    fun draw(id: String, cv: Canvas, cx: Float, cy: Float, r: Float, t: Float, level: Float, c: Int, c2: Int, light: Int, speed: Float) {
        when (id) {
            "rings" -> {
                glowCircle(cv, cx, cy, r, c, 70 + (level * 90).toInt())
                for (k in 0 until 5) {
                    val rr = r * (0.3f + k * 0.13f) * (1f + level * 0.08f * sin(t * 6 + k))
                    line(cv, if (k % 2 == 0) c else c2, 200 - k * 25, r * 0.012f * (5 - k) * 0.5f + 1f)
                    rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
                    val rot = t * (30f + k * 18f) * speed * (if (k % 2 == 0) 1 else -1)
                    cv.drawArc(rect, rot, 300f - k * 30f, false, stroke)
                }
                core(cv, cx, cy, r * (0.2f + level * 0.12f), c, light)
            }
            "radar" -> {
                glowCircle(cv, cx, cy, r, c, 50)
                line(cv, c, 120, r * 0.01f)
                for (k in 1..4) cv.drawCircle(cx, cy, r * 0.22f * k, stroke)
                cv.drawLine(cx - r * 0.9f, cy, cx + r * 0.9f, cy, stroke); cv.drawLine(cx, cy - r * 0.9f, cx, cy + r * 0.9f, stroke)
                val sweep = (t * 120f * speed) % 360f
                for (k in 0 until 18) {
                    line(cv, c2, 200 - k * 11, r * 0.025f)
                    val ang = Math.toRadians((sweep - k * 2.5f).toDouble())
                    cv.drawLine(cx, cy, cx + r * 0.88f * cos(ang).toFloat(), cy + r * 0.88f * sin(ang).toFloat(), stroke)
                }
                for (i in 0 until 7) {
                    val ang = rnd(i, 1) * 360f; val d = (0.25f + rnd(i, 2) * 0.6f) * r
                    val age = ((sweep - ang + 360f) % 360f) / 360f
                    fill.color = a(light, (255 * (1f - age)).toInt())
                    val rad = Math.toRadians(ang.toDouble())
                    cv.drawCircle(cx + d * cos(rad).toFloat(), cy + d * sin(rad).toFloat(), r * 0.025f, fill)
                }
                core(cv, cx, cy, r * (0.12f + level * 0.1f), c, light)
            }
            "wave" -> {
                glowCircle(cv, cx, cy, r, c, 40 + (level * 80).toInt())
                for (k in 0 until 3) {
                    line(cv, if (k == 1) c2 else c, 230 - k * 60, r * (0.022f - k * 0.005f))
                    path.reset()
                    val n = 64
                    for (i in 0..n) {
                        val x = cx - r * 0.95f + i * (1.9f * r / n)
                        val env = sin(Math.PI * i / n).toFloat()
                        val amp = r * (0.06f + level * 0.42f) * env
                        val y = cy + amp * sin(i * 0.38f + t * (6f + k * 2f) * speed + k) * (0.7f + 0.3f * sin(t * 2.1f + i * 0.1f))
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    cv.drawPath(path, stroke)
                }
            }
            "hex" -> {
                glowCircle(cv, cx, cy, r, c, 60 + (level * 80).toInt())
                for (k in 0 until 4) {
                    val rr = r * (0.28f + k * 0.17f) * (1f + level * 0.06f)
                    val rot = t * 14f * speed * (if (k % 2 == 0) 1 else -1)
                    line(cv, if (k % 2 == 0) c else c2, 210 - k * 35, r * 0.016f)
                    path.reset()
                    for (i in 0..6) {
                        val ang = Math.toRadians((i * 60 + rot).toDouble())
                        val x = cx + rr * cos(ang).toFloat(); val y = cy + rr * sin(ang).toFloat()
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    cv.drawPath(path, stroke)
                }
                core(cv, cx, cy, r * (0.2f + level * 0.12f), c, light)
            }
            "particles" -> {
                glowCircle(cv, cx, cy, r * 0.8f, c, 60)
                for (i in 0 until 90) {
                    val base = rnd(i, 3) * 6.2832f
                    val ang = base + t * (0.3f + rnd(i, 4) * 0.9f) * speed * (if (i % 2 == 0) 1 else -1)
                    val d = r * (0.25f + rnd(i, 5) * 0.65f) * (1f + level * 0.25f * sin(t * 5 + i))
                    fill.color = a(if (i % 3 == 0) c2 else if (i % 3 == 1) c else light, (120 + 135 * rnd(i, 6)).toInt())
                    cv.drawCircle(cx + d * cos(ang), cy + d * sin(ang), r * (0.008f + 0.014f * rnd(i, 7)) * (1f + level), fill)
                }
                core(cv, cx, cy, r * (0.18f + level * 0.14f), c, light)
            }
            "bars" -> {
                glowCircle(cv, cx, cy, r, c, 50)
                val n = 48
                for (i in 0 until n) {
                    val ang = Math.toRadians((i * 360.0 / n) + t * 10 * speed)
                    val e = 0.15f + level * (0.5f + 0.5f * abs(sin(i * 0.7f + t * 7f))) + 0.05f * sin(t * 2 + i)
                    val r1 = r * 0.42f; val r2 = r1 + r * 0.45f * e
                    line(cv, if (i % 2 == 0) c else c2, 220, r * 0.03f)
                    cv.drawLine(cx + r1 * cos(ang).toFloat(), cy + r1 * sin(ang).toFloat(), cx + r2 * cos(ang).toFloat(), cy + r2 * sin(ang).toFloat(), stroke)
                }
                line(cv, light, 160, r * 0.012f); cv.drawCircle(cx, cy, r * 0.38f, stroke)
                core(cv, cx, cy, r * 0.3f, c, light)
            }
            "galaxy" -> {
                glowCircle(cv, cx, cy, r, c2, 50)
                for (arm in 0 until 3) for (i in 0 until 40) {
                    val f = i / 40f
                    val ang = arm * 2.094f + f * 4.2f + t * 0.6f * speed
                    val d = r * (0.08f + f * 0.85f)
                    fill.color = a(if (arm == 1) c2 else c, (240 * (1f - f * 0.7f)).toInt())
                    cv.drawCircle(cx + d * cos(ang), cy + d * sin(ang) * 0.85f, r * (0.028f * (1f - f * 0.6f)) * (1f + level * 0.8f), fill)
                }
                core(cv, cx, cy, r * (0.2f + level * 0.15f), c, light)
            }
            "pulse" -> {
                for (k in 0 until 5) {
                    val ph = ((t * 0.6f * speed + k / 5f) % 1f)
                    line(cv, if (k % 2 == 0) c else c2, (230 * (1f - ph)).toInt(), r * 0.02f * (1f - ph) + 1f)
                    cv.drawCircle(cx, cy, r * (0.2f + ph * 0.75f), stroke)
                }
                core(cv, cx, cy, r * (0.24f + level * 0.18f + 0.03f * sin(t * 4f)), c, light)
            }
            "globe" -> {
                glowCircle(cv, cx, cy, r, c, 45 + (level * 60).toInt())
                val gr = r * 0.78f
                line(cv, c, 200, r * 0.012f); cv.drawCircle(cx, cy, gr, stroke)
                for (k in -3..3) { val y = cy + gr * k / 4f; val w = gr * kotlin.math.sqrt(1f - (k / 4f) * (k / 4f)); rect.set(cx - w, y - w * 0.08f, cx + w, y + w * 0.08f); cv.drawOval(rect, stroke) }
                line(cv, c2, 190, r * 0.012f)
                for (k in 0 until 6) {
                    val ph = (k / 6f * 3.1416f + t * 0.7f * speed)
                    val w = abs(cos(ph)) * gr
                    rect.set(cx - w, cy - gr, cx + w, cy + gr); cv.drawOval(rect, stroke)
                }
                core(cv, cx, cy, r * (0.14f + level * 0.14f), c, light)
            }
            "triangle" -> {
                glowCircle(cv, cx, cy, r, c, 60)
                for (k in 0 until 3) {
                    val rr = r * (0.35f + k * 0.2f) * (1f + level * 0.07f)
                    val rot = -90f + t * 20f * speed * (if (k % 2 == 0) 1 else -1)
                    line(cv, if (k == 1) c2 else c, 220 - k * 40, r * 0.018f)
                    path.reset()
                    for (i in 0..3) { val ang = Math.toRadians((rot + i * 120).toDouble()); val x = cx + rr * cos(ang).toFloat(); val y = cy + rr * sin(ang).toFloat(); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                    cv.drawPath(path, stroke)
                }
                core(cv, cx, cy, r * (0.18f + level * 0.14f), c, light)
            }
            "sun" -> {
                glowCircle(cv, cx, cy, r, c, 90 + (level * 80).toInt())
                val n = 36
                for (i in 0 until n) {
                    val ang = Math.toRadians(i * 10.0 + t * 8 * speed)
                    val len = r * (0.18f + 0.12f * abs(sin(t * 3 + i * 1.3f)) + level * 0.25f)
                    val r1 = r * 0.42f
                    line(cv, if (i % 2 == 0) light else c2, 200, r * 0.02f)
                    cv.drawLine(cx + r1 * cos(ang).toFloat(), cy + r1 * sin(ang).toFloat(), cx + (r1 + len) * cos(ang).toFloat(), cy + (r1 + len) * sin(ang).toFloat(), stroke)
                }
                core(cv, cx, cy, r * 0.42f, c, light)
            }
            "dna" -> {
                glowCircle(cv, cx, cy, r, c, 40)
                val n = 22
                for (i in 0 until n) {
                    val y = cy - r * 0.85f + i * (1.7f * r / (n - 1))
                    val ph = i * 0.45f + t * 2.2f * speed
                    val w = r * (0.32f + level * 0.2f)
                    val x1 = cx + w * sin(ph); val x2 = cx - w * sin(ph)
                    line(cv, light, (90 + 100 * abs(cos(ph))).toInt(), r * 0.008f); cv.drawLine(x1, y, x2, y, stroke)
                    fill.color = a(c, 230); cv.drawCircle(x1, y, r * 0.028f, fill)
                    fill.color = a(c2, 230); cv.drawCircle(x2, y, r * 0.028f, fill)
                }
            }
            "matrix" -> {
                glowCircle(cv, cx, cy, r, c, 40)
                text.textSize = r * 0.09f
                val cols = 13
                for (col in 0 until cols) {
                    val x = cx - r * 0.85f + col * (1.7f * r / (cols - 1))
                    val sp = 0.4f + rnd(col, 9) * 0.8f
                    val head = ((t * sp * speed + rnd(col, 8)) % 1.4f) * 2f * r - r * 1.2f
                    for (k in 0 until 9) {
                        val y = cy + head - k * r * 0.1f
                        val dy = (y - cy) / r; val dx = (x - cx) / r
                        if (dx * dx + dy * dy > 0.85f) continue
                        text.color = if (k == 0) Color.WHITE else a(if (col % 4 == 0) c2 else c, 230 - k * 24)
                        val ch = "01JARVIS<>{}=+"[(col * 7 + k * 3 + (t * 6).toInt()) % 14]
                        cv.drawText(ch.toString(), x, y, text)
                    }
                }
                line(cv, c, 160, r * 0.012f); cv.drawCircle(cx, cy, r * 0.93f, stroke)
            }
            "minimal" -> {
                glowCircle(cv, cx, cy, r * (0.5f + level * 0.4f), c, 120)
                core(cv, cx, cy, r * (0.16f + level * 0.2f + 0.015f * sin(t * 2f)), c, light)
                line(cv, c, 90, r * 0.006f); cv.drawCircle(cx, cy, r * 0.62f, stroke)
            }
            "shield" -> {
                glowCircle(cv, cx, cy, r, c, 55 + (level * 70).toInt())
                for (k in 0 until 3) {
                    val rr = r * (0.48f + k * 0.16f)
                    rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
                    val segs = 8 + k * 4
                    line(cv, if (k == 1) c2 else c, 220 - k * 40, r * (0.05f - k * 0.012f))
                    val rot = t * (12f + k * 9f) * speed * (if (k % 2 == 0) 1 else -1)
                    for (i in 0 until segs) cv.drawArc(rect, rot + i * 360f / segs, 360f / segs - 7f, false, stroke)
                }
                core(cv, cx, cy, r * (0.25f + level * 0.14f), c, light)
            }
        }
    }
}
