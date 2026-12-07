package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/**
 * v1.47 🖼️ draws one thumbnail from a [ThumbPlan]: blurred + teal-graded background from his own frame, his cutout
 * (or a feathered photo panel) with a rim glow, huge Anton hook with outline + shadow + keyword colour, and the
 * stickers (arrow, emoji, code-window card, circle). Dark/teal surfaces only — no white cards.
 */
object ThumbPainter {
    class Fonts(val hook: Typeface, val mono: Typeface = Typeface.MONOSPACE)
    class Rendered(val bitmap: Bitmap, val plan: ThumbPlan, val check: Checklist, val cutout: Boolean)

    /** Emoji sticker source: system emoji font on the phone; tests inject bitmaps (no colour-emoji font in Robolectric). */
    @Volatile var emoji: (String, Int) -> Bitmap? = { e, px -> textEmoji(e, px) }

    val DEFAULT_CODE = listOf("def jarvis():", "    app = AI(\"voice\")", "    return app.run()  # 🔥")

    fun measurer(font: Typeface): (String, Float) -> Float {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font }
        return { s, size -> p.textSize = size; p.measureText(s) + size * 0.14f }   // + outline on both sides
    }

    fun render(frame: Bitmap, faceN: TBox?, mask: ThumbCutout.Mask?, hook: ThumbHook, size: ThumbSize, v: ThumbVariant, fonts: Fonts,
               code: List<String> = DEFAULT_CODE, sharpN: Float = 1f, faceBright: Float = 0.55f, maxUpscale: Float = 0f): Rendered {
        val plan = ThumbLayout.plan(size, v, frame.width, frame.height, faceN, hook, measurer(fonts.hook), maxUpscale)
        val W = size.w; val H = size.h
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        background(c, frame, plan)
        val cut = mask?.let { subjectCutout(frame, it) }
        if (cut != null) drawCutout(c, cut, plan) else drawPanel(c, frame, plan)
        // light vignette pulls the eye to the face + text
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply {
            shader = RadialGradient((plan.face?.cx ?: W / 2f), (plan.face?.cy ?: H / 2f), max(W, H) * 0.75f, intArrayOf(0x00000000, 0x00000000, 0x8C000000.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP) })
        val bg = sampleAvg(out, plan.textBox)
        for (s in plan.stickers.filter { it.kind == "code" || it.kind == "circle" }) sticker(c, s, plan, fonts, code)
        text(c, plan, fonts)
        for (s in plan.stickers.filter { it.kind != "code" && it.kind != "circle" }) sticker(c, s, plan, fonts, code)
        return Rendered(out, plan, CtrCheck.check(plan, bg, sharpN, faceBright), cut != null)
    }

    // ---------------------------------------------------------------- background
    private fun background(c: Canvas, frame: Bitmap, p: ThumbPlan) {
        val W = p.size.w.toFloat(); val H = p.size.h.toFloat()
        // his own frame, cover-scaled around the face and blurred hard (bokeh, not a flat template)
        val small = blur(frame, 22)
        val s = max(W / frame.width, H / frame.height) * 1.15f
        val fx = (p.face?.let { (it.cx - p.subject.l) / (p.subject.w) } ?: 0.5f)
        val dw = frame.width * s; val dh = frame.height * s
        val left = (W / 2f - fx * dw).coerceIn(W - dw, 0f); val top = (H - dh) / 2f
        c.drawBitmap(small, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.55f) }) })
        val teal = ThumbPalette.TEAL_DARK; val teal2 = ThumbPalette.TEAL
        val grad = Paint()
        when (p.variant) {
            ThumbVariant.A -> {
                val (x0, x1) = if (p.subjectSide == "right") 0f to W else W to 0f
                grad.shader = if (p.size.landscape) LinearGradient(x0, 0f, x1, 0f, intArrayOf(alpha(teal, 0.96f), alpha(teal, 0.80f), alpha(teal2, 0.45f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                    else LinearGradient(0f, 0f, 0f, H, intArrayOf(alpha(teal, 0.95f), alpha(teal, 0.6f), alpha(teal2, 0.35f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W, H, grad)
                glow(c, p, ThumbPalette.ORANGE, 0.55f)
            }
            ThumbVariant.B -> {
                grad.shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(alpha(0xFF02161B.toInt(), 0.82f), alpha(teal, 0.72f), alpha(0xFF02161B.toInt(), 0.9f)), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W, H, grad)
                glow(c, p, ThumbPalette.YELLOW_SOFT, 0.40f)
            }
            ThumbVariant.C -> {
                grad.shader = LinearGradient(0f, 0f, W, H, intArrayOf(alpha(0xFF041A20.toInt(), 0.97f), alpha(teal, 0.93f)), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W, H, grad)
                // faint code grid
                val g = Paint().apply { color = 0x1404717F; strokeWidth = 1.5f }
                val step = min(W, H) / 12f
                var x = 0f; while (x < W) { c.drawLine(x, 0f, x, H, g); x += step }
                var y = 0f; while (y < H) { c.drawLine(0f, y, W, y, g); y += step }
                glow(c, p, 0xFF19C3D6.toInt(), 0.50f)
            }
        }
    }

    private fun glow(c: Canvas, p: ThumbPlan, color: Int, a: Float) {
        val f = p.face ?: return
        val r = f.h * 2.0f
        c.drawCircle(f.cx, f.cy + f.h * 0.4f, r, Paint().apply { shader = RadialGradient(f.cx, f.cy + f.h * 0.4f, r, intArrayOf(alpha(color, a), alpha(color, a * 0.35f), 0x00000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP) })
    }

    /** Cheap strong blur: two downscales and a filtered upscale. */
    private fun blur(b: Bitmap, factor: Int): Bitmap {
        val w1 = max(4, b.width / 6); val h1 = max(4, b.height / 6)
        val s1 = Bitmap.createScaledBitmap(b, w1, h1, true)
        val s2 = Bitmap.createScaledBitmap(s1, max(2, b.width / factor), max(2, b.height / factor), true)
        return Bitmap.createScaledBitmap(s2, w1, h1, true)
    }

    // ---------------------------------------------------------------- subject
    private fun subjectCutout(frame: Bitmap, m: ThumbCutout.Mask): Bitmap? = try {
        val a = Bitmap.createBitmap(m.w, m.h, Bitmap.Config.ARGB_8888)
        a.setPixels(IntArray(m.w * m.h) { (m.a[it].toInt() and 255) shl 24 }, 0, m.w, 0, 0, m.w, m.h)
        // upscale the soft mask first, then re-sharpen it with a smoothstep curve → smooth curved edges, no staircase
        val big = Bitmap.createScaledBitmap(a, frame.width, frame.height, true)
        val px = IntArray(frame.width * frame.height); big.getPixels(px, 0, frame.width, 0, 0, frame.width, frame.height)
        // v1.48.1: wider ramp = soft feathered edge (the old tight ramp + crisp rim showed every jag of the 200 px mask)
        val curve = IntArray(256) { v -> val t = ((v - 40f) / 190f).coerceIn(0f, 1f); (t * t * (3 - 2 * t) * 255).toInt() }
        for (i in px.indices) px[i] = curve[px[i] ushr 24] shl 24
        big.setPixels(px, 0, frame.width, 0, 0, frame.width, frame.height)
        val out = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(frame, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = pop() })
        c.drawBitmap(big, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        out
    } catch (_: Throwable) { null }

    /** Subject "pop": a little contrast + saturation, like a pro grade. */
    private fun pop() = ColorMatrixColorFilter(ColorMatrix().apply {
        setSaturation(1.18f)
        val k = 1.10f; val o = -255f * (k - 1f) / 2f + 6f
        postConcat(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, o, 0f, k, 0f, 0f, o, 0f, 0f, k, 0f, o, 0f, 0f, 0f, 1f, 0f)))
    })

    private fun drawCutout(c: Canvas, cut: Bitmap, p: ThumbPlan) {
        val dst = RectF(p.subject.l, p.subject.t, p.subject.r, p.subject.b)
        val sil = cut.extractAlpha()
        val u = min(p.size.w, p.size.h).toFloat()
        val rim = when (p.variant) { ThumbVariant.A -> ThumbPalette.ORANGE; ThumbVariant.B -> ThumbPalette.YELLOW_SOFT; ThumbVariant.C -> 0xFF19C3D6.toInt() }
        // soft outer glow only (v1.48.1: the crisp sticker rim is gone — it traced the rough mask and looked cheap)
        try { c.drawBitmap(sil, null, dst, Paint(Paint.FILTER_BITMAP_FLAG).apply { color = alpha(rim, 0.45f); maskFilter = BlurMaskFilter(u * 0.045f, BlurMaskFilter.Blur.OUTER) }) } catch (_: Throwable) {}
        c.drawBitmap(cut, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    /** No cutout: his frame as a panel melting into the background on the text side. */
    private fun drawPanel(c: Canvas, frame: Bitmap, p: ThumbPlan) {
        val W = p.size.w.toFloat(); val H = p.size.h.toFloat()
        val dst = RectF(p.subject.l, p.subject.t, p.subject.r, p.subject.b)
        val layer = c.saveLayer(0f, 0f, W, H, null)
        c.drawBitmap(frame, null, dst, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = pop() })
        val fade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        val f = p.faceSafe
        fade.shader = when {
            p.size.landscape && p.subjectSide == "right" -> { val x1 = (f?.l ?: W * 0.5f); LinearGradient(x1 - W * 0.16f, 0f, x1, 0f, 0x00000000, 0xFF000000.toInt(), Shader.TileMode.CLAMP) }
            p.size.landscape -> { val x1 = (f?.r ?: W * 0.5f); LinearGradient(x1 + W * 0.16f, 0f, x1, 0f, 0x00000000, 0xFF000000.toInt(), Shader.TileMode.CLAMP) }
            else -> { val y1 = (f?.t ?: H * 0.4f); LinearGradient(0f, y1 - H * 0.12f, 0f, y1, 0x00000000, 0xFF000000.toInt(), Shader.TileMode.CLAMP) }
        }
        c.drawRect(0f, 0f, W, H, fade)
        c.restoreToCount(layer)
    }

    // ---------------------------------------------------------------- hook text
    private fun text(c: Canvas, p: ThumbPlan, fonts: Fonts) {
        val size = p.fit.size
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = fonts.hook; textSize = size }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = fonts.hook; textSize = size; style = Paint.Style.STROKE; strokeWidth = size * 0.10f; strokeJoin = Paint.Join.ROUND; color = ThumbPalette.INK }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = fonts.hook; textSize = size; style = Paint.Style.FILL_AND_STROKE; strokeWidth = size * 0.10f; strokeJoin = Paint.Join.ROUND; color = 0x99000000.toInt() }
        try { shadow.maskFilter = BlurMaskFilter(size * 0.06f, BlurMaskFilter.Blur.NORMAL) } catch (_: Throwable) {}
        val pad = size * 0.07f
        for ((li, line) in p.fit.lines.withIndex()) {
            val words = line.map { p.hook.words[it] }
            val space = fill.measureText(" ") * 0.9f
            val lw = words.sumOf { fill.measureText(it).toDouble() }.toFloat() + space * (words.size - 1)
            val x0 = when (p.align) { "left" -> p.textBox.l + pad; "right" -> p.textBox.r - pad - lw; else -> p.textBox.cx - lw / 2f }
            val base = p.textBox.t + p.fit.lineH * (li + 1) - size * 0.13f
            var x = x0
            for ((wi, w) in words.withIndex()) {
                val idx = line[wi]; val key = idx == p.hook.key
                val ww = fill.measureText(w)
                if (key && p.variant == ThumbVariant.B) {
                    // keyword on an orange pill, dark text (his palette, not a white card)
                    val r = RectF(x - size * 0.10f, base - size * 0.88f, x + ww + size * 0.10f, base + size * 0.14f)
                    c.drawRoundRect(RectF(r.left + size * 0.04f, r.top + size * 0.06f, r.right + size * 0.04f, r.bottom + size * 0.06f), size * 0.14f, size * 0.14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88000000.toInt() })
                    c.drawRoundRect(r, size * 0.14f, size * 0.14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ThumbPalette.ORANGE })
                    fill.color = ThumbPalette.INK
                    c.drawText(w, x, base, fill)
                } else {
                    c.drawText(w, x + size * 0.035f, base + size * 0.06f, shadow)
                    c.drawText(w, x, base, stroke)
                    fill.color = when {
                        !key -> ThumbPalette.WHITE
                        p.variant == ThumbVariant.A -> ThumbPalette.YELLOW
                        else -> ThumbPalette.ORANGE
                    }
                    c.drawText(w, x, base, fill)
                }
                x += ww + space
            }
        }
    }

    // ---------------------------------------------------------------- stickers
    private fun sticker(c: Canvas, s: ThumbSticker, p: ThumbPlan, fonts: Fonts, code: List<String>) {
        val u = min(p.size.w, p.size.h).toFloat()
        val b = s.box
        when (s.kind) {
            "arrow" -> {
                val toRight = p.subjectSide != "left"
                val (sx, sy, cx, cy, ex, ey) = if (!p.size.landscape) Six(b.l, b.t, b.r, b.t, b.r - b.w * 0.15f, b.b)
                    else if (toRight) Six(b.l, b.t, b.l + b.w * 0.15f, b.b, b.r, b.t + b.h * 0.55f) else Six(b.r, b.t, b.r - b.w * 0.15f, b.b, b.l, b.t + b.h * 0.55f)
                val path = Path().apply { moveTo(sx, sy); quadTo(cx, cy, ex, ey) }
                val ang = atan2(ey - cy, ex - cx)
                val hl = u * 0.065f
                val head = Path().apply {
                    moveTo(ex + Math.cos(ang.toDouble()).toFloat() * hl * 0.35f, ey + Math.sin(ang.toDouble()).toFloat() * hl * 0.35f)
                    lineTo(ex + Math.cos(ang + 2.5).toFloat() * hl, ey + Math.sin(ang + 2.5).toFloat() * hl)
                    lineTo(ex + Math.cos(ang - 2.5).toFloat() * hl, ey + Math.sin(ang - 2.5).toFloat() * hl); close()
                }
                val w = u * 0.024f
                val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w + u * 0.012f; strokeCap = Paint.Cap.ROUND; color = ThumbPalette.INK }
                c.drawPath(path, ink); c.drawPath(head, ink.apply { style = Paint.Style.FILL_AND_STROKE; strokeJoin = Paint.Join.ROUND })
                val o = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; color = ThumbPalette.ORANGE }
                c.drawPath(path, o); c.drawPath(head, o.apply { style = Paint.Style.FILL })
            }
            "emoji" -> {
                val px = b.w.toInt().coerceAtLeast(16)
                val bm = emoji(s.text, px) ?: return
                c.save(); c.rotate(10f, b.cx, b.cy)
                c.drawCircle(b.cx + u * 0.006f, b.cy + u * 0.01f, b.w * 0.42f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000; try { maskFilter = BlurMaskFilter(u * 0.02f, BlurMaskFilter.Blur.NORMAL) } catch (_: Throwable) {} })
                c.drawBitmap(bm, null, RectF(b.l, b.t, b.r, b.b), Paint(Paint.FILTER_BITMAP_FLAG))
                c.restore()
            }
            "code" -> codeCard(c, b, fonts, code, u, ring = p.stickers.any { it.kind == "circle" })
            "circle" -> {}   // drawn by codeCard around the real code line (the plan box is its face-safe allowance)
        }
    }

    private data class Six(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float)

    private fun codeCard(c: Canvas, b: TBox, fonts: Fonts, code: List<String>, u: Float, ring: Boolean = false) {
        c.save(); c.rotate(-4f, b.cx, b.cy)
        val r = RectF(b.l, b.t, b.r, b.b); val rad = u * 0.022f
        c.drawRoundRect(RectF(r.left + u * 0.01f, r.top + u * 0.016f, r.right + u * 0.01f, r.bottom + u * 0.016f), rad, rad,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt(); try { maskFilter = BlurMaskFilter(u * 0.02f, BlurMaskFilter.Blur.NORMAL) } catch (_: Throwable) {} })
        c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF20B1A20.toInt() })
        c.drawRoundRect(r, rad, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = u * 0.004f; color = 0xAA04717F.toInt() })
        val bar = b.h * 0.18f
        val dotR = bar * 0.17f
        for ((i, col) in listOf(0xFFFF5F57.toInt(), 0xFFFEBC2E.toInt(), 0xFF28C840.toInt()).withIndex())
            c.drawCircle(b.l + bar * 0.55f + i * dotR * 3.0f, b.t + bar * 0.52f, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
        c.drawLine(b.l, b.t + bar, b.r, b.t + bar, Paint().apply { color = 0x3304717F; strokeWidth = u * 0.002f })
        val lines = code.take(4)
        val avail = b.h - bar * 1.5f
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = fonts.mono; textSize = min(avail / (lines.size * 1.35f), b.w * 0.92f / max(1, lines.maxOf { it.length }) / 0.6f) }
        var y = b.t + bar * 1.15f + tp.textSize
        for ((li, ln) in lines.withIndex()) {
            val x0 = b.l + b.w * 0.05f; var x = x0
            for ((tok, col) in tokens(ln)) { tp.color = col; c.drawText(tok, x, y, tp); x += tp.measureText(tok) }
            if (ring && li == lines.size - 1) {
                // hand-drawn yellow ring around the punch line of the code
                val r = RectF(x0 - tp.textSize * 1.1f, y - tp.textSize * 1.45f, x + tp.textSize * 1.0f, y + tp.textSize * 0.75f)
                val pnt = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = u * 0.008f; strokeCap = Paint.Cap.ROUND; color = ThumbPalette.YELLOW }
                c.drawArc(r, 200f, 330f, false, pnt)
                c.drawArc(RectF(r.left + u * 0.006f, r.top - u * 0.005f, r.right - u * 0.004f, r.bottom + u * 0.004f), 150f, 80f, false, pnt)
            }
            y += tp.textSize * 1.35f
        }
        c.restore()
    }

    private val KW = setOf("def", "return", "print", "import", "fun", "val", "var", "class", "if", "for", "in", "from", "const", "let", "function")
    /** Tiny syntax colouring: keywords orange, strings yellow, comments teal, names light. */
    fun tokens(line: String): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        val re = Regex("(#.*$|//.*$)|(\"[^\"]*\"|'[^']*')|([A-Za-z_][A-Za-z0-9_]*)|(\\d+)|(\\s+)|(.)")
        for (m in re.findAll(line)) {
            val t = m.value
            val col = when {
                m.groupValues[1].isNotEmpty() -> 0xFF4FB3BF.toInt()
                m.groupValues[2].isNotEmpty() -> ThumbPalette.YELLOW_SOFT
                m.groupValues[3].isNotEmpty() && t in KW -> ThumbPalette.ORANGE
                m.groupValues[3].isNotEmpty() -> 0xFFE6F1F3.toInt()
                m.groupValues[4].isNotEmpty() -> 0xFF19C3D6.toInt()
                else -> 0xFF9FC4CA.toInt()
            }
            out.add(t to col)
        }
        return out
    }

    // ---------------------------------------------------------------- helpers
    fun alpha(c: Int, a: Float): Int = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (c and 0xFFFFFF)

    fun sampleAvg(b: Bitmap, box: TBox): Int {
        var r = 0L; var g = 0L; var bl = 0L; var n = 0
        for (i in 0 until 16) for (j in 0 until 8) {
            val x = (box.l + box.w * (i + 0.5f) / 16).toInt().coerceIn(0, b.width - 1); val y = (box.t + box.h * (j + 0.5f) / 8).toInt().coerceIn(0, b.height - 1)
            val p = b.getPixel(x, y); r += p shr 16 and 255; g += p shr 8 and 255; bl += p and 255; n++
        }
        return Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
    }

    private fun textEmoji(e: String, px: Int): Bitmap? = try {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = px * 0.82f; textAlign = Paint.Align.CENTER }
        Canvas(b).drawText(e, px / 2f, px * 0.80f, p); b
    } catch (_: Throwable) { null }

    /** Phone-size check: the thumbnail as it looks in YouTube's list on his 720 px screen (small + title). */
    fun feedPreview(thumb: Bitmap, title: String, channel: String = "Phone To Code"): Bitmap {
        val W = 720; val tw = if (thumb.width > thumb.height) 300 else 150; val th = tw * thumb.height / thumb.width
        val H = th + 32
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(0xFF0F0F0F.toInt())
        c.drawBitmap(thumb, null, RectF(16f, 16f, 16f + tw, 16f + th), Paint(Paint.FILTER_BITMAP_FLAG))
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF1F1F1.toInt(); textSize = 28f; typeface = Typeface.DEFAULT_BOLD }
        var y = 52f; var line = ""
        for (w in title.split(" ")) { val cand = if (line.isEmpty()) w else "$line $w"; if (tp.measureText(cand) > W - tw - 56 && line.isNotEmpty()) { c.drawText(line, tw + 36f, y, tp); y += 36f; line = w } else line = cand }
        c.drawText(line, tw + 36f, y, tp)
        c.drawText("$channel · 1.2K views", tw + 36f, y + 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFAAAAAA.toInt(); textSize = 22f })
        return out
    }
}
