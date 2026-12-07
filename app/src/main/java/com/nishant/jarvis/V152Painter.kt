package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.min

/**
 * v1.52 Viral Bright / Viral Dark drawing (called by ProPainter when ViralPreset.isOn): keyword captions (big yellow /
 * gold keyword over a small white italic sub-line, soft shadow, no outline; ₹ / % on a black box; red = bad, green =
 * good), stock B-roll in a split-top band or PiP (never over the face, never above 15 %), "A vs B" card in the 15–35 %
 * band, "Comment KEYWORD" + Follow button end, Dark = low-key vignette.
 */
class V152Painter(private val edl: ProEdl, private val f: ProFonts, private val cam: Camera, private val frame: (BrollSlot, Long) -> Bitmap?) {
    private val W = ProPainter.W.toFloat()
    private val H = ProPainter.H.toFloat()
    val p = ViralPreset.params(edl.opt)
    private val dark = p.id == ViralPreset.Id.VIRAL_DARK
    private val kw = HashMap<Long, KeywordPager.KwPage?>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds = Rect()

    private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
    private fun easeOut(x: Float): Float { val c = clamp01(x); return 1f - (1f - c) * (1f - c) * (1f - c) }
    private fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((clamp01(a) * 255).toInt() shl 24)

    private val vignette: Bitmap? by lazy {
        if (p.vignette <= 0) null else Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888).also { b ->
            val q = Paint(Paint.ANTI_ALIAS_FLAG)
            q.shader = RadialGradient(135f, 480 * 0.42f, 480 * 0.62f, intArrayOf(0, 0, p.vignette shl 24), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            Canvas(b).drawRect(0f, 0f, 270f, 480f, q)
        }
    }

    /** Dark: low-key cinematic vignette over the whole frame (the colour itself is the preset's Enhance numbers). */
    fun grade(c: Canvas) { vignette?.let { c.drawBitmap(it, null, RectF(0f, 0f, W, H), paint) } }

    private fun text(tf: android.graphics.Typeface, size: Float, color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = size; this.color = color }

    // ------------------------------------------------------------------ keyword captions
    fun caption(c: Canvas, pg: CapPage, t: Long, cy: Float) {
        questionLabel(c, t)
        val k = kw.getOrPut(pg.s) { KeywordPager.split(pg) } ?: return
        val since = t - pg.s
        val pop = if (since < 140) 0.86f + 0.14f * easeOut(since / 140f) else 1f
        val tf = f.reel ?: f.black
        var size = p.keySizePctW * W / 0.72f * pop
        val key = k.key
        val kp = text(tf, size, Color.WHITE)
        val maxW = W * 0.88f
        val kwid = kp.measureText(key)
        if (kwid > maxW) { size *= maxW / kwid; kp.textSize = size }
        val subSize = p.subSizePctW * W / 0.72f
        val sp = text(f.italic, subSize, p.subColor)
        val hasSub = k.sub.isNotEmpty()
        val blockH = size * 1.0f + (if (hasSub) subSize * 1.35f else 0f)
        val top = cy - blockH / 2f
        val base = top + size * 0.86f
        val w = kp.measureText(key)
        val x = (W - w) / 2f
        val color = if (k.plain) Color.WHITE else KeywordPager.colorOf(k.tone, p)
        if (k.tone == ToneWords.Tone.NUMBER) {
            kp.getTextBounds(key, 0, key.length, bounds)
            val pad = size * 0.16f
            val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xF2000000.toInt(); setShadowLayer(16f, 0f, 6f, 0x66000000) }
            c.drawRoundRect(RectF(x - pad * 1.4f, base + bounds.top - pad, x + w + pad * 1.4f, base + bounds.bottom + pad), size * 0.18f, size * 0.18f, box)
            kp.color = p.keyColor
            c.drawText(key, x, base, kp)
        } else {
            kp.setShadowLayer(14f, 0f, 6f, 0x99000000.toInt())        // soft shadow, no outline (the creators' look)
            kp.color = color
            if (dark && k.tone == ToneWords.Tone.KEY && !k.plain) kp.shader = LinearGradient(0f, base - size * 0.8f, 0f, base, p.keyColor, p.keyColor2, Shader.TileMode.CLAMP)
            c.drawText(key, x, base, kp)
            kp.shader = null
        }
        if (hasSub) {
            val subA = clamp01((since - 60) / 160f)
            sp.color = alpha(p.subColor, subA)
            sp.setShadowLayer(10f, 0f, 4f, alpha(Color.BLACK, 0.6f * subA))
            var s = k.sub
            while (sp.measureText(s) > maxW && s.length > 4) s = s.dropLast(2).trimEnd() + "…"
            c.drawText(s, (W - sp.measureText(s)) / 2f, base + subSize * 1.30f, sp)
        }
    }

    /** Smart Edit QUESTION_LABEL line: a small white question pill in the 15–35 % band (only when that band is free of his face). */
    fun questionLabel(c: Canvas, t: Long) {
        val d = edl.director ?: return
        val src = edl.map.toSrc(t)
        val it = d.items.firstOrNull { src >= it.s && src < it.e && it.style == Director.Style.QUESTION_LABEL } ?: return
        val box = ViralLayout.label(cam.faceOut(t)) ?: return
        val txt = (it.emph.firstOrNull()?.uppercase() ?: "SOCHO") + "?"
        val tp = text(f.reel ?: f.black, 58f, 0xFF111111.toInt())
        val w = tp.measureText(txt) + 70f
        val cy = (box.t + box.b) / 2f * H
        val r = RectF((W - w) / 2f, cy - 50f, (W + w) / 2f, cy + 50f)
        c.drawRoundRect(r, 50f, 50f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(14f, 0f, 6f, 0x66000000) })
        c.drawText(txt, r.left + 35f, cy + 20f, tp)
    }

    // ------------------------------------------------------------------ stock B-roll
    private fun cover(c: Canvas, bmp: Bitmap, r: RectF) {
        val s = max(r.width() / bmp.width, r.height() / bmp.height)
        val sw = r.width() / s; val sh = r.height() / s
        val src = Rect(((bmp.width - sw) / 2f).toInt(), ((bmp.height - sh) / 2f).toInt(), ((bmp.width + sw) / 2f).toInt(), ((bmp.height + sh) / 2f).toInt())
        c.drawBitmap(bmp, src, r, paint)
    }

    fun stock(c: Canvas, b: BrollSlot, t: Long) {
        val rel = t - b.t
        val bmp = frame(b, rel) ?: return
        val place = ViralLayout.stock(cam.faceOut(t), edl.layout.capY, p.splitTopH) ?: return
        val inK = easeOut(rel / 200f); val outK = easeOut((b.t + b.dur - t) / 160f); val k = min(inK, outK)
        val bx = place.box
        if (place.kind == ViralLayout.Kind.SPLIT) {
            val r = RectF(bx.l * W, bx.t * H, bx.r * W, bx.b * H)
            c.save(); c.clipRect(RectF(r.left, r.top, r.right, r.top + r.height() * k)); cover(c, bmp, r); c.restore()
            val edge = Paint().apply { shader = LinearGradient(0f, r.bottom - 26f, 0f, r.bottom, 0, 0x99000000.toInt(), Shader.TileMode.CLAMP) }
            if (k > 0.98f) c.drawRect(r.left, r.bottom - 26f, r.right, r.bottom, edge)
        } else {
            val r = RectF(bx.l * W, bx.t * H, bx.r * W, bx.b * H)       // already a big-card box (≥ 45 % wide)
            val s = 0.82f + 0.18f * k
            val rr = RectF(r.centerX() - r.width() * s / 2, r.centerY() - r.height() * s / 2, r.centerX() + r.width() * s / 2, r.centerY() + r.height() * s / 2)
            val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(Color.WHITE, k); setShadowLayer(18f, 0f, 8f, 0x80000000.toInt()) }
            c.drawRoundRect(RectF(rr.left - 7, rr.top - 7, rr.right + 7, rr.bottom + 7), 30f, 30f, sh)
            c.save(); val path = android.graphics.Path().apply { addRoundRect(rr, 24f, 24f, android.graphics.Path.Direction.CW) }; c.clipPath(path); cover(c, bmp, rr); c.restore()
        }
    }

    // ------------------------------------------------------------------ "A vs B" (15–35 % only)
    fun vs(c: Canvas, card: Card, t: Long) {
        val sp = ViralLayout.vsSpot(cam.faceOut(t), edl.layout.capY) ?: return
        val bx = if (sp.captionsOnTop) BigCard.rect(sp) else sp.box
        val d = t - card.t
        val k = easeOut(d / 220f) * easeOut((card.t + card.dur - t) / 160f)
        val r = RectF(bx.l * W, bx.t * H, bx.r * W, bx.b * H)
        val gap = r.width() * 0.10f
        val cw = (r.width() - gap) / 2f
        val ch = min(r.height() * 0.86f, cw * 0.62f)
        val cy = r.centerY()
        fun side(x0: Float, label: String, bg: Int, fg: Int, delay: Long) {
            val kk = easeOut((d - delay) / 200f) * k
            if (kk <= 0f) return
            val rr = RectF(x0, cy - ch / 2 * kk, x0 + cw, cy + ch / 2 * kk)
            c.drawRoundRect(rr, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg; setShadowLayer(18f, 0f, 8f, 0x80000000.toInt()) })
            val tp = text(f.reel ?: f.black, ch * 0.30f, fg)
            var s = tp.textSize
            while (tp.measureText(label) > cw * 0.86f && s > 20f) { s *= 0.92f; tp.textSize = s }
            c.drawText(label, rr.centerX() - tp.measureText(label) / 2f, rr.centerY() + s * 0.35f, tp)
        }
        val lightBg = if (dark) 0xFF1C1F24.toInt() else Color.WHITE
        val lightFg = if (dark) Color.WHITE else 0xFF111111.toInt()
        side(r.left, card.text, lightBg, lightFg, 0)
        side(r.left + cw + gap, card.sub, p.keyColor, 0xFF111111.toInt(), 120)
        if (k > 0.2f) {
            val rad = gap * 0.75f
            c.drawCircle(r.centerX(), cy, rad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = V152.RED; setShadowLayer(12f, 0f, 4f, 0x80000000.toInt()) })
            val tp = text(f.anton, rad * 0.95f, Color.WHITE)
            c.drawText("VS", r.centerX() - tp.measureText("VS") / 2f, cy + rad * 0.34f, tp)
        }
    }

    /** Caption centre while the "A vs B" card sits in the lower panel (captions on its top edge), else null. */
    fun vsCaptionY(card: Card?, t: Long): Float? {
        if (card == null || card.kind != V152.CARD_VS) return null
        val sp = ViralLayout.vsSpot(cam.faceOut(t), edl.layout.capY) ?: return null
        return if (sp.captionsOnTop) (sp.box.t + BigCard.CAP_HEADER / 2f) * H else null
    }

    // ------------------------------------------------------------------ "Comment KEYWORD" + Follow (last 1–2 s)
    fun cta(c: Canvas, card: Card, t: Long) {
        val d = t - card.t
        val k = easeOut(d / 220f)
        val top = max(edl.layout.capY + 0.085f, 0.775f).coerceAtMost(0.86f) * H
        val tf = f.reel ?: f.black
        val a = text(tf, 54f, Color.WHITE); val kwp = text(tf, 64f, p.keyColor)
        val w1 = a.measureText("COMMENT "); val w2 = kwp.measureText("\"${card.text}\"")
        val bw = w1 + w2 + 64f
        val box = RectF((W - bw) / 2f, top, (W + bw) / 2f, top + 104f)
        c.save(); c.translate(0f, (1f - k) * 60f)
        c.drawRoundRect(box, 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(0xFF000000.toInt(), 0.82f * k); setShadowLayer(16f, 0f, 6f, 0x66000000) })
        a.alpha = (255 * k).toInt(); kwp.alpha = (255 * k).toInt()
        c.drawText("COMMENT ", box.left + 32f, box.top + 72f, a)
        c.drawText("\"${card.text}\"", box.left + 32f + w1, box.top + 74f, kwp)
        // Instagram-style Follow button that taps into "Following"
        val fd = d - 250
        if (fd > 0) {
            val kk = easeOut(fd / 200f)
            val following = d > card.dur * 0.6f
            val label = if (following) "Following ✓" else "+ Follow"
            val bp = text(f.black, 46f, Color.WHITE)
            val fw = bp.measureText(label) + 80f
            val fb = RectF((W - fw) / 2f, box.bottom + 26f, (W + fw) / 2f, box.bottom + 26f + 92f)
            val s = 0.7f + 0.3f * kk * (if (!following && d > card.dur * 0.5f) 0.94f else 1f)
            c.save(); c.scale(s, s, fb.centerX(), fb.centerY())
            c.drawRoundRect(fb, 20f, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (following) 0xFF3A3D42.toInt() else V152.FOLLOW_BLUE; setShadowLayer(14f, 0f, 5f, 0x66000000) })
            c.drawText(label, fb.centerX() - bp.measureText(label) / 2f, fb.centerY() + 16f, bp)
            c.restore()
        }
        c.restore()
    }
}
