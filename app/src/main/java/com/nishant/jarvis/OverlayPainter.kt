package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

/**
 * v1.4: draws every overlay of one output frame (vignette, hook title + flash, captions, emoji pops, thumbnail end
 * frame) on a transparent 1080x1920 canvas. Used by the export (as a Media3 BitmapOverlay), by the in-app preview
 * frames, and by the desktop proof render (Robolectric native graphics). Never draws in the top 40% of the frame.
 */
class OverlayPainter(
    private val edl: Edl,
    private val hookFont: Typeface,
    private val capFont: Typeface,
    private val thumb: Bitmap?,
    private val emoji: (String, Int) -> Bitmap? = ::systemEmoji,
) {
    companion object {
        const val W = 1080
        const val H = 1920
        const val YELLOW = 0xFFFDE500.toInt()

        fun systemEmoji(e: String, size: Int): Bitmap? = try {
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * 0.82f; textAlign = Paint.Align.CENTER }
            val c = Canvas(b)
            val fm = p.fontMetrics
            c.drawText(e, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p)
            b
        } catch (_: Exception) { null }

        private fun ease(x: Float): Float { val c = x.coerceIn(0f, 1f); return 1f - (1f - c) * (1f - c) }
        /** overshoot pop 0 -> 1.12 -> 1 */
        fun pop(ms: Long, dur: Long = 260): Float {
            if (ms >= dur) return 1f
            val x = ms / dur.toFloat()
            return if (x < 0.6f) 0.55f + 0.57f * ease(x / 0.6f) else 1.12f - 0.12f * ease((x - 0.6f) / 0.4f)
        }
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; color = Color.BLACK }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val emojiCache = HashMap<String, Bitmap?>()
    private val vignette: Bitmap? by lazy {
        if (edl.grade == "none") null else Bitmap.createBitmap(W / 4, H / 4, Bitmap.Config.ARGB_8888).also { b ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(b.width / 2f, b.height * 0.45f, b.height * 0.62f, intArrayOf(0, 0, 0x5A000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            Canvas(b).drawRect(0f, 0f, b.width.toFloat(), b.height.toFloat(), p)
        }
    }

    fun caption(t: Long): Caption? = edl.captions.firstOrNull { t >= it.startMs && t < it.endMs }
    private fun emojiBeat(t: Long): Beat? = edl.beats.lastOrNull { it.emoji != null && t >= it.tMs && t < it.tMs + 1100 }

    /** Changes only when the picture changes, so the export re-uploads the overlay texture only then. */
    fun key(t: Long): String {
        if (edl.thumbnail && t >= edl.thumbStartMs) return "thumb"
        val sb = StringBuilder()
        edl.hook?.let { h -> if (t < h.endMs) sb.append("h").append(if (t < 330) t / 33 else if (t > h.endMs - 240) 100 + (t - (h.endMs - 240)) / 40 else 99) }
        if (t < 160) sb.append("f").append(t / 33)
        caption(t)?.let { c -> sb.append("c").append(c.startMs).append(':').append(min(4, (t - c.startMs) / 33)) }
        emojiBeat(t)?.let { b -> val d = t - b.tMs; sb.append("e").append(b.tMs).append(':').append(if (d < 300) d / 33 else if (d > 900) 20 + (d - 900) / 50 else 19) }
        return sb.toString()
    }

    fun draw(c: Canvas, t: Long) {
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        if (edl.thumbnail && t >= edl.thumbStartMs) { drawThumb(c); return }
        vignette?.let { c.drawBitmap(it, null, Rect(0, 0, W, H), null) }
        caption(t)?.let { drawCaption(c, it, t) }
        emojiBeat(t)?.let { drawEmoji(c, it, t) }
        edl.hook?.let { if (t < it.endMs) drawHook(c, it, t) }
        if (t < 160 && edl.hook != null) { fill.color = Color.argb((140 * (1f - t / 160f)).toInt().coerceIn(0, 255), 255, 255, 255); c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill) }
    }

    // ---------------------------------------------------------------- captions
    private fun drawCaption(c: Canvas, cap: Caption, t: Long) {
        var size = maxOf(84f, CaptionFit.fontPx(W) * 1.05f)   // v1.28: size rule wired (≥ 0.085 × width, bold)
        fill.typeface = capFont; fill.textSize = size
        val space = fill.measureText(" ")
        var widths = cap.words.map { fill.measureText(it) }
        var total = widths.sum() + space * (cap.words.size - 1)
        val maxW = W * 0.88f
        if (total > maxW) { size *= maxW / total; fill.textSize = size; widths = cap.words.map { fill.measureText(it) }; total = widths.sum() + fill.measureText(" ") * (cap.words.size - 1) }
        val sc = if (t - cap.startMs < 120) 0.86f + 0.14f * ease((t - cap.startMs) / 120f) else 1f
        val cy = edl.layout.captionY * H
        c.save(); c.scale(sc, sc, W / 2f, cy)
        val baseline = cy - (fill.fontMetrics.ascent + fill.fontMetrics.descent) / 2f
        var x = (W - total) / 2f
        stroke.typeface = capFont; stroke.textSize = size; stroke.strokeWidth = size * 0.16f
        shadow.typeface = capFont; shadow.textSize = size
        val sp = fill.measureText(" ")
        for ((i, w) in cap.words.withIndex()) {
            c.drawText(w, x + 5, baseline + 7, shadow)
            c.drawText(w, x, baseline, stroke)
            fill.color = if (i == cap.hi) YELLOW else Color.WHITE
            c.drawText(w, x, baseline, fill)
            x += widths[i] + sp
        }
        c.restore()
    }

    // ---------------------------------------------------------------- hook
    fun hookLines(text: String, paint: Paint, maxW: Float): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        val lines = ArrayList<String>()
        var cur = ""
        for (w in words) {
            val cand = if (cur.isEmpty()) w else "$cur $w"
            if (paint.measureText(cand) > maxW && cur.isNotEmpty()) { lines.add(cur); cur = w } else cur = cand
        }
        if (cur.isNotEmpty()) lines.add(cur)
        return lines
    }

    private fun drawHook(c: Canvas, h: Hook, t: Long) {
        var size = 132f
        fill.typeface = hookFont; fill.textSize = size
        var lines = hookLines(h.text, fill, W * 0.86f)
        while (lines.size > 2 && size > 70f) { size -= 8f; fill.textSize = size; lines = hookLines(h.text, fill, W * 0.86f) }
        val maxLineW = lines.maxOf { fill.measureText(it) }
        if (maxLineW > W * 0.9f) { size *= W * 0.9f / maxLineW; fill.textSize = size }
        val alpha = if (t > h.endMs - 240) (255 * (1f - (t - (h.endMs - 240)) / 240f)).toInt().coerceIn(0, 255) else 255
        val sc = pop(t, 330)
        val lineH = size * 1.08f
        val cy = edl.layout.hookY * H
        val top = cy - lineH * lines.size / 2f
        c.save(); c.scale(sc, sc, W / 2f, cy); c.rotate(-2.5f, W / 2f, cy)
        // a soft dark plate keeps it readable on any background
        fill.color = Color.argb((alpha * 0.45f).toInt(), 0, 0, 0)
        val plateW = lines.maxOf { fill.measureText(it) } + size * 0.6f
        c.drawRoundRect(RectF(W / 2f - plateW / 2, top - size * 0.12f, W / 2f + plateW / 2, top + lineH * lines.size + size * 0.1f), size * 0.25f, size * 0.25f, fill)
        stroke.typeface = hookFont; stroke.textSize = size; stroke.strokeWidth = size * 0.13f; stroke.alpha = alpha
        for ((i, line) in lines.withIndex()) {
            val w = fill.measureText(line)
            val x = (W - w) / 2f
            val base = top + lineH * (i + 1) - size * 0.16f
            c.drawText(line, x, base, stroke)
            fill.color = if (lines.size == 1 || i == lines.size - 1) YELLOW else Color.WHITE
            if (lines.size == 1) {
                // one line: last word yellow, the rest white
                val ws = line.split(" ")
                var xx = x
                for ((j, word) in ws.withIndex()) {
                    fill.color = if (j == ws.size - 1 && ws.size > 1) YELLOW else Color.WHITE; fill.alpha = alpha
                    c.drawText(word, xx, base, fill); xx += fill.measureText("$word ")
                }
            } else { fill.alpha = alpha; c.drawText(line, x, base, fill) }
        }
        stroke.alpha = 255
        c.restore()
    }

    // ---------------------------------------------------------------- emoji pop
    private fun drawEmoji(c: Canvas, b: Beat, t: Long) {
        val e = b.emoji ?: return
        val px = 150
        val bmp = emojiCache.getOrPut(e) { emoji(e, px) } ?: return
        val d = t - b.tMs
        val sc = pop(d, 300)
        val alpha = if (d > 900) (255 * (1f - (d - 900) / 200f)).toInt().coerceIn(0, 255) else 255
        val cx = edl.layout.emojiX * W
        val cy = edl.layout.emojiY * H
        val half = px * sc / 2f
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
        c.save(); c.rotate(if ((b.tMs / 1000) % 2 == 0L) -10f else 10f, cx, cy)
        c.drawBitmap(bmp, null, RectF(cx - half, cy - half, cx + half, cy + half), p)
        c.restore()
    }

    // ---------------------------------------------------------------- thumbnail end frame
    private fun drawThumb(c: Canvas) {
        val b = thumb ?: run { fill.color = Color.BLACK; c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill); return }
        val s = max(W / b.width.toFloat(), H / b.height.toFloat())
        val w = b.width * s; val h = b.height * s
        c.drawBitmap(b, null, RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
    }
}

/** v1.4: auto thumbnail = a frame of the video + the hook in big Anton letters (lower middle, white/yellow). */
object ThumbMaker {
    fun make(frame: Bitmap, hook: String, hookFont: Typeface, layout: Layout): Bitmap {
        val W = OverlayPainter.W; val H = OverlayPainter.H
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val s = max(W / frame.width.toFloat(), H / frame.height.toFloat())
        val w = frame.width * s; val h = frame.height * s
        c.drawBitmap(frame, null, RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        // darken the lower part for the text
        val g = Paint().apply { shader = android.graphics.LinearGradient(0f, H * 0.45f, 0f, H.toFloat(), 0x00000000, 0xC0000000.toInt(), Shader.TileMode.CLAMP) }
        c.drawRect(0f, H * 0.45f, W.toFloat(), H.toFloat(), g)
        val text = hook.uppercase().ifBlank { return out }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = hookFont; textSize = 170f }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = hookFont; textSize = 170f; style = Paint.Style.STROKE; strokeWidth = 22f; color = Color.BLACK; strokeJoin = Paint.Join.ROUND }
        val words = text.split(" ").filter { it.isNotBlank() }
        val lines = ArrayList<String>(); var cur = ""
        for (wd in words) { val cand = if (cur.isEmpty()) wd else "$cur $wd"; if (fill.measureText(cand) > W * 0.9f && cur.isNotEmpty()) { lines.add(cur); cur = wd } else cur = cand }
        if (cur.isNotEmpty()) lines.add(cur)
        val maxW = lines.maxOf { fill.measureText(it) }
        if (maxW > W * 0.92f) { val k = W * 0.92f / maxW; fill.textSize *= k; stroke.textSize *= k; stroke.strokeWidth *= k }
        val lineH = fill.textSize * 1.04f
        val top = max(H * Layout.TOP_LIMIT + 10, min(H * 0.86f - lineH * lines.size, layout.hookY * H - lineH * lines.size / 2f))
        for ((i, line) in lines.withIndex()) {
            val x = (W - fill.measureText(line)) / 2f
            val base = top + lineH * (i + 1) - fill.textSize * 0.15f
            c.drawText(line, x, base, stroke)
            fill.color = if (i % 2 == 1 || lines.size == 1) OverlayPainter.YELLOW else Color.WHITE
            c.drawText(line, x, base, fill)
        }
        return out
    }
}
