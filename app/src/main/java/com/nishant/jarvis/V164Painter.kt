package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * v1.64 Smart Edit (pro) look on the phone — the desktop reel's render_v2.py / v2_build_v2.py ported to Canvas (drawn into the same
 * transparent 1080×1920 overlay [ProPainter] gives the Media3 export, so preview = export):
 *  - 3D titles BEHIND his head: Anton text, 14 extruded layers through android.graphics.Camera (perspective), gradient face, soft
 *    drop shadow, ease-out-back swing in; then the person mask ([V164Comp.cutOut]) removes his head/body from the title.
 *  - code / terminal windows ≥ 62 % of the width with real code typing in (syntax colours, orange caret), never over his face.
 *  - colour strips (lower thirds) wiping in above the captions, emoji pops beside his face, the thumbnail end frame.
 */
class V164Painter(private val e: ProEdl, private val ed: V164Smart.Edit, private val f: ProFonts, private val cam: Camera,
                  private val masks: (Long) -> V164Comp.Mask?) {
    companion object {
        const val W = ProPainter.W; const val H = ProPainter.H
        const val LAYERS = 14
        fun ease(u: Float): Float { val x = u.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }
        fun easeOutBack(u: Float): Float { val x = u.coerceIn(0f, 1f) - 1f; val c = 1.9f; return 1 + (c + 1) * x * x * x + c * x * x }
        val KW = Regex("\\b(const|let|var|function|return|if|else|for|while|class|def|import|from|int|public|static|void|new|override|fun|val|in|print|console|async|await|SELECT|FROM|WHERE|true|false|null)\\b")
        fun tokens(line: String): List<Pair<String, Int>> {
            val out = ArrayList<Pair<String, Int>>()
            val ci = listOf("//", "#").map { line.indexOf(it) }.filter { it >= 0 && !(line.startsWith("#!")) }.minOrNull()
            val code = if (ci != null) line.substring(0, ci) else line
            val rx = Regex("(\"[^\"]*\"?|'[^']*'?)|\\b\\d+(\\.\\d+)?\\b|[A-Za-z_][A-Za-z0-9_]*(?=\\()|" + KW.pattern)
            var i = 0
            for (m in rx.findAll(code)) {
                if (m.range.first > i) out.add(code.substring(i, m.range.first) to 0xFFE6E6E6.toInt())
                val s = m.value
                val col = when {
                    s.startsWith("\"") || s.startsWith("'") -> 0xFF98C379.toInt()
                    s[0].isDigit() -> 0xFFD19A66.toInt()
                    KW.matches(s) -> 0xFFC678DD.toInt()
                    else -> 0xFF61AFEF.toInt()
                }
                out.add(s to col); i = m.range.last + 1
            }
            if (i < code.length) out.add(code.substring(i) to 0xFFE6E6E6.toInt())
            if (ci != null) out.add(line.substring(ci) to 0xFF7F848E.toInt())
            return out
        }
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private var titleBmp: Bitmap? = null
    private val g3 = android.graphics.Camera()
    private val mono: Typeface = Typeface.MONOSPACE
    private val reelFont: Typeface get() = f.reel ?: f.black

    fun busy(t: Long) = ed.any(t)

    /** under the bottom shadow + captions: 3D titles, code windows */
    fun drawUnder(c: Canvas, t: Long) {
        ed.titles.forEachIndexed { i, ti -> if (t >= ti.t && t < ti.t + ti.dur) SmartStats.paint(c, SmartStats.TITLE, i) { drawTitle(c, ti, t, i) } }
        ed.codes.forEachIndexed { i, w -> if (t >= w.t && t < w.t + w.dur) SmartStats.paint(c, SmartStats.CODE, i) { drawCode(c, w, t) } }
    }
    /** over the shadow, under the captions: strips, emoji (v1.64.1: every layer drawn is counted for the export log; a crash in one is counted, not fatal) */
    fun drawOver(c: Canvas, t: Long) {
        ed.strips.forEachIndexed { i, s -> if (t >= s.t && t < s.t + s.dur) SmartStats.paint(c, SmartStats.STRIP, i) { drawStrip(c, s, t) } }
        ed.emojis.forEachIndexed { i, m -> if (t >= m.t && t < m.t + V164Smart.EMOJI_MS) SmartStats.paint(c, SmartStats.EMOJI, i) { drawEmoji(c, m, t) } }
    }

    // ------------------------------------------------------------------ 3D title
    /** The title texture with its 3D pose into [bc] (size of [r]); public for the thumbnail. */
    fun title3d(bc: Canvas, r: RectF, text: String, color: String, ry: Float, rx: Float, scale: Float) {
        val lines = text.split('\n').filter { it.isNotBlank() }.ifEmpty { return }
        val cols = V164Smart.titleColors(color)
        tp.reset(); tp.isAntiAlias = true; tp.typeface = f.anton; tp.textAlign = Paint.Align.CENTER; tp.letterSpacing = 0.03f
        var size = 250f
        tp.textSize = size
        val maxW = lines.maxOf { tp.measureText(it) }
        size = min(size * (r.width() * 0.86f) / max(1f, maxW), (r.height() * 0.80f) / (lines.size * 0.98f)).coerceIn(60f, 250f)
        tp.textSize = size
        val lh = size * 0.98f
        val cx = r.width() / 2f; val cy = r.height() / 2f
        val top = cy - lh * lines.size / 2f
        val depth = size * 0.20f
        fun matrix(z: Float, dx: Float = 0f, dy: Float = 0f): Matrix {
            val m = Matrix()
            g3.save(); g3.setLocation(0f, 0f, -22f); g3.rotateX(rx); g3.rotateY(ry); g3.translate(0f, 0f, z); g3.getMatrix(m); g3.restore()
            m.preTranslate(-cx, -cy); m.postScale(scale, scale); m.postTranslate(cx + dx, cy + dy)
            return m
        }
        fun drawLines(cv: Canvas) { lines.forEachIndexed { i, s -> cv.drawText(s, cx, top + lh * (i + 0.84f), tp) } }
        // soft shadow
        bc.save(); bc.concat(matrix(depth * 1.2f, size * 0.08f, size * 0.13f))
        tp.color = 0x8C000000.toInt(); tp.maskFilter = BlurMaskFilter(size * 0.09f, BlurMaskFilter.Blur.NORMAL); drawLines(bc); tp.maskFilter = null
        bc.restore()
        // extrusion: back (dark teal) → front (teal)
        for (k in LAYERS downTo 1) {
            val u = k / LAYERS.toFloat()
            tp.color = mix(cols[2], cols[3], u)
            bc.save(); bc.concat(matrix(depth * u)); drawLines(bc); bc.restore()
        }
        // face: vertical gradient + dark edge
        bc.save(); bc.concat(matrix(0f))
        tp.shader = LinearGradient(0f, top, 0f, top + lh * lines.size, cols[0], cols[1], Shader.TileMode.CLAMP); tp.color = Color.WHITE
        drawLines(bc); tp.shader = null
        tp.style = Paint.Style.STROKE; tp.strokeWidth = size * 0.022f; tp.color = ProPainter.withAlpha(V164Smart.TEAL, 0.55f); drawLines(bc); tp.style = Paint.Style.FILL
        bc.restore()
    }
    private fun mix(a: Int, b: Int, u: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - u) + ((b shr s) and 0xFF) * u).toInt() and 0xFF
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun titleRect(t: Long): RectF { val b = V164Smart.Place.title(cam.faceOut(t)); return RectF(b.l * W, b.t * H, b.r * W, b.b * H) }

    private fun drawTitle(c: Canvas, ti: V164Smart.Title, t: Long, idx: Int) {
        val rel = t - ti.t
        val r = titleRect(t)
        val bw = r.width().toInt().coerceAtLeast(8); val bh = r.height().toInt().coerceAtLeast(8)
        val bmp = titleBmp?.takeIf { it.width == bw && it.height == bh } ?: Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888).also { titleBmp = it }
        bmp.eraseColor(0)
        val bc = Canvas(bmp)
        val side = if (idx % 2 == 0) -1f else 1f
        val out = ((ti.dur - rel) / 250f).coerceIn(0f, 1f)
        var ry: Float; var sc: Float; var alpha: Float; var dx = 0f
        if (ti.hook) {
            val u = ease(rel / 160f); sc = 1.35f - 0.35f * u
            val sh = if (rel < 160) 0f else (kotlin.math.exp(-(rel - 160) / 1000f * 9f) * sin((rel - 160) / 1000f * 60f)).toFloat()
            dx = sh * 12f; ry = -14f + (1 - u) * -25f + rel / 1000f * 3f; alpha = out
        } else {
            val u = rel / 450f; val po = easeOutBack(u)
            ry = 14f * side + (1 - ease(u)) * 70f * side - side * (rel / 1000f) * 2f
            sc = 0.55f + 0.45f * po; alpha = min(1f, u * 3f) * out
        }
        if (out < 1f) { ry += (1 - out) * -40f * side; sc *= 0.85f + 0.15f * out }
        bc.save(); bc.translate(dx, 0f)
        title3d(bc, RectF(0f, 0f, bw.toFloat(), bh.toFloat()), ti.text, ti.color, ry, 5f, sc)
        bc.restore()
        // behind his head: the person mask (on-device segmenter; else the face-box silhouette)
        val mask = masks(e.map.toSrc(t)) ?: e.face?.let { V164Comp.template(it) }
        if (mask != null) {
            val px = IntArray(bw * bh); bmp.getPixels(px, 0, bw, 0, 0, bw, bh)
            V164Comp.cutOut(px, bw, bh, r.left.toInt(), r.top.toInt(), W, H, mask, cam.at(t))
            bmp.setPixels(px, 0, bw, 0, 0, bw, bh)
        }
        p.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        c.drawBitmap(bmp, r.left, r.top, p); p.alpha = 255
    }

    // ------------------------------------------------------------------ code window
    private fun drawCode(c: Canvas, w: V164Smart.CodeWin, t: Long) {
        val rel = t - w.t
        val r = RectF(w.box.l * W, w.box.t * H, w.box.r * W, w.box.b * H)
        val k = ProPainter.pop(rel, 280, 0.7f)
        val a = (min(rel / 140f, (w.dur - rel) / 200f)).coerceIn(0f, 1f)
        if (a <= 0.01f) return
        val fromLeft = r.centerX() < W / 2f
        val dx = (1f - ProPainter.easeOut(rel / 280f)) * W * 0.35f * (if (fromLeft) -1 else 1)
        c.saveLayerAlpha(0f, 0f, W.toFloat(), H.toFloat(), (a * 255).toInt())
        c.translate(dx, 0f); c.save(); c.scale(k, k, r.centerX(), r.centerY())
        val rad = 30f
        p.color = 0x73000000; c.drawRoundRect(RectF(r.left + 10, r.top + 18, r.right + 10, r.bottom + 18), rad, rad, p)
        p.color = 0xF2111418.toInt(); c.drawRoundRect(r, rad, rad, p)
        val hh = min(64f, r.height() * 0.17f)
        p.color = 0xFF1E2128.toInt(); c.save(); c.clipRect(r.left, r.top, r.right, r.top + hh); c.drawRoundRect(r, rad, rad, p); c.restore()
        intArrayOf(0xFFFF5F57.toInt(), 0xFFFEBC2E.toInt(), 0xFF28C840.toInt()).forEachIndexed { i, col -> p.color = col; c.drawCircle(r.left + 34f + i * 30f, r.top + hh / 2, 9f, p) }
        tp.reset(); tp.isAntiAlias = true; tp.typeface = reelFont; tp.textSize = hh * 0.42f; tp.color = 0xFFBEBEBE.toInt()
        c.drawText(w.title, r.left + 140f, r.top + hh * 0.64f, tp)
        // accent bar (his orange) on the left edge
        p.color = V164Smart.ORANGE; c.drawRect(r.left, r.top + hh + 14, r.left + 7, r.bottom - 18, p)
        val lines = w.code.lines()
        val maxLen = max(18, lines.maxOf { it.length })
        tp.typeface = mono
        val pad = 34f
        val size = min((r.width() - 2 * pad) / (maxLen * 0.61f), (r.height() - hh - 2 * pad + 10) / (lines.size * 1.30f)).coerceIn(22f, 48f)
        tp.textSize = size
        val typed = ((rel - 220) * 0.048f).toInt()      // ~48 chars / s
        var shown = 0
        var y = r.top + hh + pad + size * 0.9f
        var caret: Pair<Float, Float>? = null
        for (ln in lines) {
            val n = (typed - shown).coerceIn(0, ln.length)
            var x = r.left + pad
            var left = n
            for ((s, col) in tokens(ln)) {
                if (left <= 0) break
                val part = s.take(left); tp.color = col; c.drawText(part, x, y, tp); x += tp.measureText(part); left -= part.length
            }
            if (n < ln.length && caret == null && typed >= shown) caret = Pair(x, y)
            shown += ln.length + 1
            y += size * 1.30f
        }
        if (caret == null && typed >= 0) caret = Pair(r.left + pad + tp.measureText(lines.last()), y - size * 1.30f)
        caret?.let { (x, yy) -> if ((t / 280) % 2 == 0L) { p.color = V164Smart.ORANGE; c.drawRect(x + 3, yy - size * 0.82f, x + 3 + size * 0.42f, yy + size * 0.12f, p) } }
        c.restore(); c.restore()
    }

    // ------------------------------------------------------------------ strip / lower third
    private fun drawStrip(c: Canvas, s: V164Smart.Strip, t: Long) {
        val rel = t - s.t
        val r = RectF(s.box.l * W, s.box.t * H, s.box.r * W, s.box.b * H)
        val inK = ProPainter.easeOut(rel / 260f); val outK = ProPainter.easeOut((s.dur - rel) / 220f)
        val wv = r.width() * min(inK, outK)
        if (wv < 4f) return
        val bg = V164Smart.stripColor(s.color)
        val fg = if (bg == V164Smart.YEL) V164Smart.TEAL else Color.WHITE
        p.color = 0x59000000; c.drawRoundRect(RectF(r.left + 8, r.top + 12, r.left + wv + 8, r.bottom + 12), 18f, 18f, p)
        p.color = bg; c.drawRoundRect(RectF(r.left, r.top, r.left + wv, r.bottom), 18f, 18f, p)
        p.color = if (bg == V164Smart.ORANGE) V164Smart.TEAL else V164Smart.ORANGE
        c.drawRoundRect(RectF(r.left, r.top, r.left + min(wv, 22f), r.bottom), 10f, 10f, p)
        tp.reset(); tp.isAntiAlias = true; tp.typeface = reelFont; tp.color = fg; tp.textAlign = Paint.Align.CENTER
        tp.textSize = r.height() * 0.56f
        val tw = tp.measureText(s.text); if (tw > r.width() * 0.88f) tp.textSize *= r.width() * 0.88f / tw
        c.save(); c.clipRect(r.left, r.top, r.left + wv, r.bottom)
        val ta = ((rel - 120) / 180f).coerceIn(0f, 1f); tp.alpha = (ta * 255).toInt()
        c.drawText(s.text, r.centerX() + 11f, r.centerY() + tp.textSize * 0.36f, tp)
        c.restore()
    }

    // ------------------------------------------------------------------ emoji pop
    private fun drawEmoji(c: Canvas, m: V164Smart.Emo, t: Long) {
        val rel = t - m.t
        val k = ProPainter.pop(rel, 260, 0.2f)
        val a = ((V164Smart.EMOJI_MS - rel) / 220f).coerceIn(0f, 1f)
        val x = m.x * W; val y = m.y * H - rel * 0.03f
        tp.reset(); tp.isAntiAlias = true; tp.textAlign = Paint.Align.CENTER; tp.textSize = 200f; tp.alpha = (a * 255).toInt()
        c.save(); c.translate(x, y); c.rotate(sin(rel / 140f) * 8f); c.scale(k, k)
        tp.setShadowLayer(18f, 0f, 8f, 0x66000000); c.drawText(m.emoji, 0f, 70f, tp); tp.clearShadowLayer()
        c.restore()
    }

    // ------------------------------------------------------------------ thumbnail (last 0.5 s)
    /** [frame] = a still of his video already framed 1080×1920; draws shadow, the 3D hook title behind his head and the pill. */
    fun thumbnail(frame: Bitmap, shadow: Bitmap?, mask: V164Comp.Mask?): Bitmap {
        val out = frame.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        shadow?.let { c.drawBitmap(it, null, RectF(0f, 0f, W.toFloat(), H.toFloat()), p) }
        val h = ed.thumb ?: return out
        val face = e.face
        val tb = V164Smart.Place.title(face); val r = RectF(tb.l * W, tb.t * H, tb.r * W, tb.b * H)
        val bw = r.width().toInt(); val bh = r.height().toInt()
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        title3d(Canvas(bmp), RectF(0f, 0f, bw.toFloat(), bh.toFloat()), V164Smart.fitTitle(h.text), "yellow", -12f, 6f, 1f)
        val m = mask ?: face?.let { V164Comp.template(it) }
        if (m != null) { val px = IntArray(bw * bh); bmp.getPixels(px, 0, bw, 0, 0, bw, bh); V164Comp.cutOut(px, bw, bh, r.left.toInt(), r.top.toInt(), W, H, m, Cam(1f, 0f, 0f)); bmp.setPixels(px, 0, bw, 0, 0, bw, bh) }
        c.drawBitmap(bmp, r.left, r.top, p)
        if (h.sub.isNotBlank()) {
            val y = ((face?.b ?: 0.48f) + 0.05f) * H
            tp.reset(); tp.isAntiAlias = true; tp.typeface = reelFont; tp.textSize = 76f; tp.color = Color.WHITE; tp.textAlign = Paint.Align.CENTER
            val tw = tp.measureText(h.sub)
            val pr = RectF(W / 2f - tw / 2 - 44, y, W / 2f + tw / 2 + 44, y + 118)
            p.color = 0x66000000; c.drawRoundRect(RectF(pr.left + 8, pr.top + 12, pr.right + 8, pr.bottom + 12), 59f, 59f, p)
            p.color = V164Smart.ORANGE; c.drawRoundRect(pr, 59f, 59f, p)
            c.drawText(h.sub, W / 2f, pr.centerY() + 27f, tp)
        }
        return out
    }
}
