package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class ProFonts(val anton: Typeface, val black: Typeface, val bangers: Typeface, val italic: Typeface, val alt: Typeface,
                    /** v1.32 Creator Reel captions: Montserrat ExtraBold (the desktop face-reel font); null = Poppins Black. */
                    val reel: Typeface? = null)

/**
 * v1.5: draws every overlay of one output frame on a transparent 1080x1920 canvas — word-by-word animated captions
 * (5 styles), animated hook, icon stickers, keyword cards, B-roll cutaways (full / PiP), transitions (light leak,
 * glitch, flash), progress bar, vignette and the thumbnail end frame. Used by the Media3 export (BitmapOverlay) and by
 * the desktop proof (Robolectric native graphics). Text never goes in the top 40% and never over the face.
 */
class ProPainter(
    private val edl: ProEdl,
    private val f: ProFonts,
    private val thumb: Bitmap?,
    private val avatar: Bitmap?,
    private val brollFrame: (BrollSlot, Long) -> Bitmap?,
) {
    companion object {
        const val W = 1080
        const val H = 1920
        /** v1.9 split-screen: captions sit on the seam between the B-roll panel and his face. */
        const val SPLIT_CAP_Y = 0.468f
        const val SPLIT_PANEL = 0.5f
        fun clamp01(x: Float) = x.coerceIn(0f, 1f)
        fun easeOut(x: Float): Float { val c = clamp01(x); return 1f - (1f - c) * (1f - c) * (1f - c) }
        fun easeInOut(x: Float): Float { val c = clamp01(x); return if (c < 0.5f) 4 * c * c * c else 1 - (-2 * c + 2) * (-2 * c + 2) * (-2 * c + 2) / 2 }
        /** overshoot pop 0.5 -> 1.12 -> 1 over [dur] ms */
        fun pop(ms: Long, dur: Long = 220, from: Float = 0.5f): Float {
            if (ms >= dur) return 1f
            if (ms < 0) return from
            val x = ms / dur.toFloat()
            return if (x < 0.6f) from + (1.12f - from) * easeOut(x / 0.6f) else 1.12f - 0.12f * easeInOut((x - 0.6f) / 0.4f)
        }
        fun withAlpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((clamp01(a) * 255).toInt() shl 24)
        val ICON_COLORS = mapOf(
            "code" to intArrayOf(0xFF1E1E2E.toInt(), 0xFF3A3A5C.toInt()), "python" to intArrayOf(0xFF2B5B84.toInt(), 0xFF3C7DB8.toInt()),
            "ai" to intArrayOf(0xFF6A3DF0.toInt(), 0xFFB04DFF.toInt()), "app" to intArrayOf(0xFF0A84FF.toInt(), 0xFF35C2FF.toInt()),
            "web" to intArrayOf(0xFF0F9D58.toInt(), 0xFF34C77B.toInt()), "phone" to intArrayOf(0xFF333333.toInt(), 0xFF5A5A5A.toInt()),
            "laptop" to intArrayOf(0xFF3D4C5C.toInt(), 0xFF6B7F94.toInt()), "money" to intArrayOf(0xFF0E9F4F.toInt(), 0xFF2FD37A.toInt()),
            "time" to intArrayOf(0xFFFF8A00.toInt(), 0xFFFFB347.toInt()), "calendar" to intArrayOf(0xFFE53935.toInt(), 0xFFFF6F61.toInt()),
            "target" to intArrayOf(0xFFE53935.toInt(), 0xFFFF5252.toInt()), "brain" to intArrayOf(0xFFE91E8C.toInt(), 0xFFFF6FB5.toInt()),
            "rocket" to intArrayOf(0xFF5B2EFF.toInt(), 0xFF8C6CFF.toInt()), "idea" to intArrayOf(0xFFFFB300.toInt(), 0xFFFFD54F.toInt()),
            "check" to intArrayOf(0xFF12A150.toInt(), 0xFF3DDC84.toInt()), "cross" to intArrayOf(0xFFD32F2F.toInt(), 0xFFFF5252.toInt()),
            "warning" to intArrayOf(0xFFFF8F00.toInt(), 0xFFFFC107.toInt()), "fire" to intArrayOf(0xFFFF5722.toInt(), 0xFFFF9800.toInt()),
            "chart" to intArrayOf(0xFF00897B.toInt(), 0xFF26C6DA.toInt()), "book" to intArrayOf(0xFF6D4C41.toInt(), 0xFFA1887F.toInt()),
            "youtube" to intArrayOf(0xFFFFFFFF.toInt(), 0xFFF2F2F2.toInt()), "bell" to intArrayOf(0xFFFF3D00.toInt(), 0xFFFF7043.toInt()),
            "lock" to intArrayOf(0xFF37474F.toInt(), 0xFF607D8B.toInt()), "bug" to intArrayOf(0xFF2E7D32.toInt(), 0xFF66BB6A.toInt()),
            "star" to intArrayOf(0xFFFFA000.toInt(), 0xFFFFD740.toInt()))
    }

    /** v1.12: real channel avatar for the subscribe end card (Studio > Channel), null = face crop / initials. */
    var channelAvatar: Bitmap? = null

    private val o = edl.opt
    private val cam = edl.camera()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeMiter = 2f; color = Color.BLACK }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val cartoon = CartoonShort.isOn(o)
    /** v1.63 his bottom shadow as black + alpha (assets/edit/bottom_shadow.png, see V163Shadow); null = not loaded. */
    var shadow: Bitmap? = null
    private val shadowPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val reel = CreatorReel.isOn(o) || cartoon
    /** v1.52 Viral Bright / Dark. */
    private val viral = ViralPreset.isOn(o)
    private val vp: V152Painter by lazy { V152Painter(edl, f, cam, brollFrame) }
    /** v1.32 Cartoon Short presenter image (square). */
    var presenter: Bitmap? = null
    /** v1.64 Smart Edit (pro): person masks by source ms (3D titles behind his head); default = the saved masks of the plan. */
    var smartMasks: ((Long) -> V164Comp.Mask?)? = null
    private val sp: V164Painter? by lazy { edl.smart?.let { s ->
        val base: (Long) -> V164Comp.Mask? = smartMasks ?: try { V164Seg.loader(s.maskDir) } catch (_: Throwable) { { _: Long -> null } }
        // v1.65 timeline: the joined edit's ms → the source ms his masks were made at
        val m: (Long) -> V164Comp.Mask? = if (s.maskSrc.isEmpty()) base else { t -> V165Compile.maskTime(s.maskSrc, t).takeIf { it >= 0 }?.let { base(it) } }
        V164Painter(edl, s, f, cam, m) } }
    private val vignette: Bitmap? by lazy {
        if (o.grade == "none" || reel) null else Bitmap.createBitmap(W / 4, H / 4, Bitmap.Config.ARGB_8888).also { b ->
            val q = Paint(Paint.ANTI_ALIAS_FLAG)
            q.shader = RadialGradient(b.width / 2f, b.height * 0.42f, b.height * 0.66f, intArrayOf(0, 0, 0x66000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            Canvas(b).drawRect(0f, 0f, b.width.toFloat(), b.height.toFloat(), q)
        }
    }

    // ------------------------------------------------------------------ frame key (redraw only when something changes)
    fun key(t: Long): String {
        if (t >= edl.mainMs) return "thumb"
        if (o.progressBar || cartoon) return "a$t"      // cartoon: the presenter talks every frame
        val h = edl.hook
        if (h != null && t < h.e + 50) return "a$t"
        if (edl.cardAt(t) != null || edl.brollAt(t) != null) return "a$t"
        if (edl.stickers.any { t >= it.t && t < it.t + it.dur }) return "a$t"
        if (edl.transitions.any { t >= it.t - 160 && t < it.t + 280 }) return "a$t"
        if (edl.layers.any { t >= it.t && t < it.t + it.dur }) return "a$t"
        if (edl.smart?.any(t) == true) return "a$t"
        edl.endCard?.let { if (t >= it.s && t < it.e) return "a$t" }
        val pg = edl.page(t) ?: return "none"
        if (t - pg.s < 260) return "a$t"
        val n = pg.words.count { it.s <= t }
        if (pg.words.any { t >= it.s && t < it.s + 240 }) return "a$t"
        val active = pg.words.indexOfLast { it.s <= t }
        return "p${pg.s}:$n:$active"
    }

    fun draw(c: Canvas, t: Long) {
        c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)
        if (t >= edl.mainMs) { thumb?.let { c.drawBitmap(it, null, RectF(0f, 0f, W.toFloat(), H.toFloat()), p) }; return }
        vignette?.let { c.drawBitmap(it, null, RectF(0f, 0f, W.toFloat(), H.toFloat()), p) }
        if (viral) vp.grade(c)
        val b = edl.brollAt(t)
        if (cartoon && (b == null || b.mode != CartoonShort.CLIP_MODE)) drawCartoon(c, t, b)     // opaque: his real picture never shows
        if (b != null) { when (b.mode) { "split" -> drawSplit(c, b, t); "phone" -> drawPhone(c, b, t); CartoonShort.ICON_MODE -> {}; AutoBroll.MODE -> drawAutoBroll(c, b, t); V152.STOCK_MODE -> vp.stock(c, b, t); else -> drawBroll(c, b, t) } }
        if (cartoon && b != null && b.mode == CartoonShort.CLIP_MODE) drawBadge(c, t)
        val card = edl.cardAt(t)
        if (card != null) when (card.kind) { "screen" -> drawScreen(c, card, t); "cta" -> drawCta(c, card, t); V152.CARD_VS -> vp.vs(c, card, t); V152.CARD_CTA -> vp.cta(c, card, t); else -> drawCard(c, card, t) }
        if (b == null || b.mode == "pip") sp?.drawUnder(c, t)      // v1.64 3D titles behind his head + code windows (never over a B-roll insert)
        // v1.63 his bottom shadow: multiply == black at alpha (255 − grey) for a grey image; over video / B-roll / cards, under stickers + captions
        if (edl.shadow) shadow?.let { c.drawBitmap(it, null, RectF(0f, 0f, W.toFloat(), H.toFloat()), shadowPaint) }
        for (s in edl.stickers) if (t >= s.t && t < s.t + s.dur && card == null && (b == null || b.mode == "pip")) drawSticker(c, s, t)
        if (b == null || b.mode == "pip") sp?.drawOver(c, t)       // v1.64 colour strips + emoji pops (over the shadow, under the captions)
        val h = edl.hook
        val hookOn = h != null && t < h.e
        if (!hookOn && (card == null || card.kind == V152.CARD_VS || card.kind == V152.CARD_CTA)) edl.page(t)?.let { drawCaption(c, it, t, captionYOnCard(t, b) ?: (if (viral) vp.vsCaptionY(card, t) else null)) }
        if (edl.focus != null && t < 140) { fill.color = withAlpha(Color.WHITE, 0.30f * (1f - t / 140f)); c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill) }
        if (hookOn) { if (reel) drawReelHook(c, h!!, t) else drawHook(c, h!!, t) }
        for (l in edl.layers) if (t >= l.t && t < l.t + l.dur) drawLayer(c, l, t)
        edl.endCard?.let { if (t >= it.s && t < it.e) drawEndCard(c, it, t) }
        for (tr in edl.transitions) if (t >= tr.t - 160 && t < tr.t + 280) drawTransition(c, tr, t)
        if (h != null && t < 140) { fill.color = withAlpha(Color.WHITE, (if (reel) 0.22f else 0.55f) * (1f - t / 140f)); c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), fill) }
        if (o.progressBar) drawProgress(c, t)
    }

    // ------------------------------------------------------------------ text helpers
    private fun textPaint(tf: Typeface, size: Float, color: Int): Paint { fill.reset(); fill.isAntiAlias = true; fill.typeface = tf; fill.textSize = size; fill.color = color; return fill }

    /** Draws [s] centred at (cx, baseline) scaled by [k] about its centre, with outline + drop shadow. */
    private fun word(c: Canvas, s: String, cx: Float, base: Float, tf: Typeface, size: Float, color: Int, k: Float, strokeW: Float,
                     shadow: Int = 0xAA000000.toInt(), glow: Int = 0, rot: Float = 0f, alpha: Float = 1f, box: Int = 0) {
        if (k <= 0.01f || alpha <= 0.01f) return
        c.save()
        val midY = base - size * 0.35f
        c.translate(cx, midY); c.scale(k, k); if (rot != 0f) c.rotate(rot); c.translate(-cx, -midY)
        val tp = textPaint(tf, size, color)
        val w = tp.measureText(s)
        val x = cx - w / 2
        if (box != 0) {
            val r = RectF(x - size * 0.16f, base - size * 0.82f, x + w + size * 0.16f, base + size * 0.14f)
            val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = withAlpha(box, alpha) }
            c.drawRoundRect(r, size * 0.14f, size * 0.14f, bp)
        }
        if (shadow != 0) { val sp = Paint(tp).apply { this.color = withAlpha(shadow, (shadow ushr 24) / 255f * alpha) }; if (strokeW > 0) { sp.style = Paint.Style.STROKE; sp.strokeWidth = strokeW; sp.strokeJoin = Paint.Join.ROUND }; c.drawText(s, x + size * 0.03f, base + size * 0.06f, sp) }
        if (strokeW > 0) { stroke.typeface = tf; stroke.textSize = size; stroke.strokeWidth = strokeW; stroke.color = withAlpha(Color.BLACK, alpha); c.drawText(s, x, base, stroke) }
        tp.color = withAlpha(color, alpha * (color ushr 24) / 255f)
        if (glow != 0) tp.setShadowLayer(size * 0.28f, 0f, 0f, glow)
        c.drawText(s, x, base, tp)
        tp.clearShadowLayer()
        c.restore()
    }

    private fun measure(s: String, tf: Typeface, size: Float): Float = textPaint(tf, size, Color.WHITE).measureText(s)

    /** Lays [words] on lines no wider than [maxW]; returns line index per word. */
    private fun wrap(words: List<String>, tf: Typeface, size: Float, maxW: Float, maxLines: Int): List<Int> {
        val sp = measure(" ", tf, size)
        val line = IntArray(words.size); var cur = 0f; var li = 0
        for ((i, w) in words.withIndex()) {
            val ww = measure(w, tf, size)
            if (cur > 0 && cur + sp + ww > maxW && li < maxLines - 1) { li++; cur = 0f }
            cur += (if (cur > 0) sp else 0f) + ww
            line[i] = li
        }
        return line.toList()
    }

    // ------------------------------------------------------------------ captions
    private fun drawCaption(c: Canvas, pg: CapPage, t: Long, yOnCard: Float? = null) {
        val y = yOnCard ?: (edl.layout.capY * H)
        if (viral) { vp.caption(c, pg, t, y); return }     // v1.52 keyword captions
        when (o.capStyle) {
            CapStyle.CREATOR -> creator(c, pg, t, y)
            CapStyle.HORMOZI -> karaoke(c, pg, t, y, f.black, 104f, 14f, box = false)
            CapStyle.MRBEAST -> beast(c, pg, t, y)
            CapStyle.MINIMAL -> minimal(c, pg, t, y)
            CapStyle.NEON -> neon(c, pg, t, y)
            CapStyle.KEYWORD -> keyword(c, pg, t, if (cam.inSplit(t)) H * SPLIT_CAP_Y else y)
            CapStyle.REEL -> reelCaption(c, pg, t, y)
        }
    }

    // ------------------------------------------------------------------ v1.32 Creator Reel (port of the desktop render_caption)
    private val reelBounds = android.graphics.Rect()

    /** UPPERCASE <= 3 words, 82 px Montserrat ExtraBold, white + #0A343F stroke, keyword #FDE500, spoken word on an orange pill. */
    private fun reelCaption(c: Canvas, pg: CapPage, t: Long, cy: Float) {
        val tf = f.reel ?: f.black
        val since = t - pg.s
        val k = if (since in 0..99) 0.92f + 0.08f * since / 100f else 1f
        val size = CreatorReel.CAP_PX * k * (if (o.videoType == VideoType.Kind.FACELESS.id) 1.15f else 1f)     // v1.52 faceless: bigger captions
        val toks = pg.words.map { it.text.uppercase().replace(Regex("[^\\p{L}\\p{N}\\p{M}?'%]"), "") }
        if (toks.all { it.isEmpty() }) return
        val tp = textPaint(tf, size, Color.WHITE)
        val sp = 30f * k
        val widths = toks.map { tp.measureText(it) }
        val lines = ArrayList<MutableList<Int>>(); lines.add(ArrayList()); var lw = 0f
        for ((i, wd) in widths.withIndex()) {
            if (lines.last().isNotEmpty() && lw + sp + wd > 920f) { lines.add(ArrayList()); lw = 0f }
            lines.last().add(i); lw += (if (lw > 0f) sp else 0f) + wd
        }
        val lh = size * 1.22f
        val top = cy - lh * lines.size / 2f
        val active = activeIdx(pg, t)
        val dark = 0xFF0A343F.toInt()
        for ((li, line) in lines.withIndex()) {
            val tw = line.sumOf { widths[it].toDouble() }.toFloat() + sp * (line.size - 1)
            var x = (W - tw) / 2f
            val base = top + lh * li + size * 0.98f
            for (i in line) {
                val s = toks[i]
                if (i == active) {
                    tp.getTextBounds(s, 0, s.length, reelBounds)
                    val pad = 12f * k
                    val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = o.accent2; setShadowLayer(10f, 4f, 6f, 0x8C0A343F.toInt()) }
                    c.drawRoundRect(RectF(x - pad, base + reelBounds.top - pad + 2, x + widths[i] + pad, base + reelBounds.bottom + pad - 2), 14f, 14f, pill)
                    c.drawText(s, x, base, textPaint(tf, size, dark))
                } else {
                    stroke.typeface = tf; stroke.textSize = size; stroke.strokeWidth = 18f * k; stroke.color = dark
                    stroke.setShadowLayer(10f, 4f, 6f, 0x8C0A343F.toInt())
                    c.drawText(s, x, base, stroke)
                    stroke.clearShadowLayer()
                    c.drawText(s, x, base, textPaint(tf, size, if (pg.words[i].emph) o.accent else Color.WHITE))
                }
                x += widths[i] + sp
            }
        }
    }

    /** Hook (first ~2 s): his strongest line as big Anton text in the caption band (low-middle, never on the face), pop-in, balanced 1-2 lines. */
    private fun drawReelHook(c: Canvas, h: ProHook, t: Long) {
        val maxW = W * 0.84f   // v1.51: room for the slam overshoot + shake
        var size = 150f
        var lines = listOf(h.text)
        if (measure(h.text, f.anton, size) > maxW) {
            val one = size * maxW / measure(h.text, f.anton, size)
            if (one >= 118f) size = one else { lines = CaptionFit.split2(h.text); val lw = lines.maxOf { measure(it, f.anton, size) }; if (lw > maxW) size *= maxW / lw }
        }
        val lh = size * 1.02f
        // top of the caption band (same as the captions it replaces), never above the padded chin; grows downwards
        val fb = cam.faceOut(t)?.let { CreatorReel.safeFace(it).b } ?: 0.64f
        val top = max(edl.layout.capY - ProLayout.CAP_H / 2 + 0.025f, fb + 0.02f) * H      // + head-movement margin
        val exit = clamp01((t - (h.e - 200)) / 200f)
        val accentLine = lines.indexOfFirst { l -> l.any { it.isDigit() } || l.contains("?") || l.contains("!") }.let { if (it < 0) lines.size - 1 else it }
        for ((li, txt) in lines.withIndex()) {
            val d = t - li * 90L
            if (d < 0) continue
            val base = top + lh * (li + 1) - size * 0.1f
            // v1.51 slam: lands big (1.35x) and hits 1.0 in 150 ms with a short shake — frame 1 already reads
            val slam = if (d < 150) 1.35f - 0.35f * easeOut(d / 150f) else pop(d - 150, 160, 0.94f)
            val k = slam * (1f - exit * 0.15f)
            val shake = if (d in 150..420) (sin(d / 18.0) * 9f * (1f - (d - 150) / 270f)).toFloat() else 0f
            c.save(); c.translate(shake, 0f)
            word(c, txt, W / 2f, base, f.anton, size, if (li == accentLine) o.accent else Color.WHITE, k, size * 0.13f, 0xC00A343F.toInt(), alpha = 1f - exit)
            c.restore()
        }
    }


    // ------------------------------------------------------------------ v1.51 painted coding B-roll cards
    private val mono: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    /** Card box (px) for time t: the free area beside / above his face, 16:9-ish, never over the padded face. */
    fun autoCardRect(t: Long): RectF? {
        // v1.52 (his 11:58 AM: cards too small / too brief): big card ≥ 45 % of the width — above his head, beside him, or the
        // lower panel under his chin with the captions on its top edge; never over the padded face, never above 15 %
        val r = BigCard.rect(BigCard.spot(cam.faceOut(t), edl.layout.capY) ?: return null)
        return RectF(r.l * W, r.t * H, r.r * W, r.b * H)
    }

    /** v1.52: the caption centre while a card / stock clip fills the lower panel (captions ride on the card's top edge); null = normal. */
    private fun captionYOnCard(t: Long, b: BrollSlot?): Float? {
        if (b == null || (b.mode != AutoBroll.MODE && b.mode != V152.STOCK_MODE)) return null
        val sp = if (b.mode == V152.STOCK_MODE && viral) ViralLayout.stockSpot(cam.faceOut(t), edl.layout.capY) else BigCard.spot(cam.faceOut(t), edl.layout.capY)
        return sp?.takeIf { it.captionsOnTop }?.let { (it.box.t + BigCard.CAP_HEADER / 2f) * H }
    }

    private fun drawAutoBroll(c: Canvas, b: BrollSlot, t: Long) {
        val kind = AutoBroll.parse(b.query) ?: return
        val box = autoCardRect(t) ?: return
        val d = t - b.t
        val prog = clamp01(d / (b.dur * 0.72f))
        val exit = clamp01((d - (b.dur - 200)) / 200f)
        val k = pop(d, 220, 0.82f)
        val alpha = 1f - exit
        c.save()
        c.scale(k, k, box.centerX(), box.centerY())
        c.translate(0f, exit * 30f)
        val rad = box.height() * 0.07f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(V151.TEAL_DARK, 0.94f * alpha) }
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(Color.BLACK, 0.35f * alpha) }
        c.drawRoundRect(RectF(box.left + 10, box.top + 14, box.right + 10, box.bottom + 14), rad, rad, sh)
        c.drawRoundRect(box, rad, rad, bg)
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(3f, box.height() * 0.012f); color = withAlpha(V151.TEAL, alpha) }
        c.drawRoundRect(box, rad, rad, border)
        // title bar: three dots + title
        val barH = box.height() * 0.15f
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((i, col) in listOf(V151.ORANGE, V151.YELLOW, V151.TEAL).withIndex()) { dot.color = withAlpha(col, alpha); c.drawCircle(box.left + barH * (0.55f + i * 0.55f), box.top + barH * 0.55f, barH * 0.17f, dot) }
        val title = when (kind) { AutoBroll.Kind.BACKEND -> "server.js"; AutoBroll.Kind.DB -> "query.sql"; AutoBroll.Kind.PROMPT -> "AI prompt"; AutoBroll.Kind.BROWSER -> "localhost:3000"
            AutoBroll.Kind.API -> "POST /api/order"; AutoBroll.Kind.CHIPS -> "frontend"; AutoBroll.Kind.PROGRESS -> "skill.js"; AutoBroll.Kind.ALIVE -> "webdev.js"; else -> "app.js" }
        val tp = textPaint(f.black, barH * 0.5f, withAlpha(V151.YELLOW_SOFT, alpha))
        c.drawText(title, box.left + barH * 2.3f, box.top + barH * 0.72f, tp)
        val body = RectF(box.left + box.width() * 0.05f, box.top + barH * 1.25f, box.right - box.width() * 0.05f, box.bottom - box.height() * 0.06f)
        when (kind) {
            AutoBroll.Kind.BROWSER -> autoBrowser(c, body, prog, alpha)
            AutoBroll.Kind.CHIPS -> autoChips(c, body, d, alpha)
            AutoBroll.Kind.API -> autoApi(c, body, prog, alpha)
            AutoBroll.Kind.PROGRESS -> autoProgress(c, body, prog, alpha)
            else -> autoCode(c, body, AutoBroll.code(kind), prog, alpha)
        }
        c.restore()
    }

    private val KW = setOf("const", "let", "await", "async", "function", "return", "SELECT", "FROM", "WHERE", "ORDER", "BY", "DESC", "AI", "Prompt:", "console")

    private fun autoCode(c: Canvas, r: RectF, lines: List<String>, prog: Float, alpha: Float) {
        val longest = lines.maxOf { it.length }.coerceAtLeast(10)
        var size = min(r.height() / (lines.size * 1.35f), r.width() / (longest * 0.62f))
        size = size.coerceAtMost(46f)
        val p = textPaint(mono, size, Color.WHITE)
        val total = lines.sumOf { it.length }
        var shown = (prog * total).toInt()
        var y = r.top + size
        for (line in lines) {
            if (shown <= 0) break
            val vis = line.take(shown); shown -= line.length
            var x = r.left
            // colour: strings orange, keywords yellow, comments teal, rest white
            val parts = Regex("(\"[^\"]*\"?|'[^']*'?|//.*|\\s+|[^\\s\"']+)").findAll(vis).map { it.value }
            for (part in parts) {
                p.color = withAlpha(when { part.startsWith("\"") || part.startsWith("'") -> V151.ORANGE; part.startsWith("//") -> 0xFF5FD3C9.toInt()
                    part.trim().trimEnd('(', ',', ';') in KW || part.trim().startsWith("app.") || part.trim().startsWith("db.") -> V151.YELLOW; else -> Color.WHITE }, alpha)
                c.drawText(part, x, y, p); x += p.measureText(part)
            }
            if (shown <= 0) { p.color = withAlpha(V151.YELLOW, alpha); c.drawRect(x + 2, y - size * 0.8f, x + size * 0.45f, y + size * 0.1f, p) }
            y += size * 1.35f
        }
    }

    private fun autoBrowser(c: Canvas, r: RectF, prog: Float, alpha: Float) {
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val h = r.height()
        q.color = withAlpha(V151.TEAL, alpha); c.drawRoundRect(RectF(r.left, r.top, r.right, r.top + h * 0.16f), h * 0.04f, h * 0.04f, q)
        word(c, "Brew & Code", r.left + r.width() * 0.25f, r.top + h * 0.12f, f.black, h * 0.09f, Color.WHITE, 1f, 0f, shadow = 0, alpha = alpha)
        val blocks = listOf(RectF(r.left, r.top + h * 0.22f, r.right, r.top + h * 0.52f), RectF(r.left, r.top + h * 0.58f, r.left + r.width() * 0.31f, r.bottom),
            RectF(r.left + r.width() * 0.345f, r.top + h * 0.58f, r.left + r.width() * 0.655f, r.bottom), RectF(r.left + r.width() * 0.69f, r.top + h * 0.58f, r.right, r.bottom))
        val cols = listOf(V151.ORANGE, V151.YELLOW_SOFT, V151.YELLOW_SOFT, V151.YELLOW_SOFT)
        for ((i, bl) in blocks.withIndex()) {
            val a = clamp01(prog * 5f - i)
            if (a <= 0f) continue
            q.color = withAlpha(cols[i], alpha * a); c.drawRoundRect(bl, h * 0.04f, h * 0.04f, q)
        }
        if (prog > 0.3f) word(c, "Fresh coffee, fast code", r.centerX(), r.top + h * 0.40f, f.black, h * 0.085f, V151.TEAL_DARK, 1f, 0f, shadow = 0, alpha = alpha * clamp01((prog - 0.3f) * 4))
        if (prog > 0.85f) word(c, "Order ✓", blocks[2].centerX(), blocks[2].centerY() + h * 0.04f, f.black, h * 0.1f, V151.TEAL_DARK, pop(((prog - 0.85f) * 3000).toLong(), 200, 0.6f), 0f, shadow = 0, alpha = alpha)
    }

    private fun autoChips(c: Canvas, r: RectF, d: Long, alpha: Float) {
        val chips = listOf("HTML" to V151.ORANGE, "CSS" to V151.TEAL, "JS" to V151.YELLOW)
        val cw = r.width() / 3.4f; val chH = r.height() * 0.42f
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((i, ch) in chips.withIndex()) {
            val k = pop(d - 120 - i * 260L, 220, 0.4f)
            if (d < 120 + i * 260L) continue
            val cx = r.left + cw * 0.6f + i * (cw * 1.1f) + cw * 0.5f - cw * 0.1f
            val rr = RectF(cx - cw / 2, r.top + r.height() * 0.08f, cx + cw / 2, r.top + r.height() * 0.08f + chH)
            c.save(); c.scale(k, k, rr.centerX(), rr.centerY())
            q.color = withAlpha(ch.second, alpha); c.drawRoundRect(rr, chH * 0.25f, chH * 0.25f, q)
            word(c, ch.first, rr.centerX(), rr.centerY() + chH * 0.2f, f.black, chH * 0.5f, if (ch.second == V151.YELLOW) V151.TEAL_DARK else Color.WHITE, 1f, 0f, shadow = 0, alpha = alpha)
            c.restore()
        }
        if (d > 1000) word(c, "= FRONTEND (UI)", r.centerX(), r.bottom - r.height() * 0.08f, f.black, r.height() * 0.2f, V151.YELLOW, pop(d - 1000, 220, 0.6f), r.height() * 0.025f, alpha = alpha)
    }

    private fun autoApi(c: Canvas, r: RectF, prog: Float, alpha: Float) {
        val names = listOf("App", "API", "DB")
        val nw = r.width() * 0.24f; val nh = r.height() * 0.38f
        val cy = r.top + r.height() * 0.36f
        val xs = listOf(r.left + nw / 2, r.centerX(), r.right - nw / 2)
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val ln = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = max(4f, r.height() * 0.025f); color = withAlpha(V151.YELLOW_SOFT, alpha) }
        c.drawLine(xs[0] + nw / 2, cy, xs[1] - nw / 2, cy, ln); c.drawLine(xs[1] + nw / 2, cy, xs[2] - nw / 2, cy, ln)
        for ((i, n) in names.withIndex()) {
            val rr = RectF(xs[i] - nw / 2, cy - nh / 2, xs[i] + nw / 2, cy + nh / 2)
            q.color = withAlpha(if (i == 1) V151.ORANGE else V151.TEAL, alpha); c.drawRoundRect(rr, nh * 0.2f, nh * 0.2f, q)
            word(c, n, rr.centerX(), rr.centerY() + nh * 0.17f, f.black, nh * 0.42f, Color.WHITE, 1f, 0f, shadow = 0, alpha = alpha)
        }
        // a request travels App -> API -> DB, then the answer comes back
        val x = if (prog < 0.6f) xs[0] + (xs[2] - xs[0]) * (prog / 0.6f) else xs[2] - (xs[2] - xs[0]) * clamp01((prog - 0.6f) / 0.35f)
        q.color = withAlpha(V151.YELLOW, alpha); c.drawCircle(x, cy, r.height() * 0.06f, q)
        if (prog > 0.9f) word(c, "200 OK ✓", r.centerX(), r.bottom - r.height() * 0.04f, f.black, r.height() * 0.2f, V151.YELLOW, pop(((prog - 0.9f) * 4000).toLong(), 200, 0.6f), r.height() * 0.025f, alpha = alpha)
    }

    private fun autoProgress(c: Canvas, r: RectF, prog: Float, alpha: Float) {
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        word(c, if (prog < 1f) "SKILL LOADING…" else "FUTURE SKILL ✓", r.centerX(), r.top + r.height() * 0.3f, f.black, r.height() * 0.2f, if (prog < 1f) Color.WHITE else V151.YELLOW, 1f, r.height() * 0.02f, alpha = alpha)
        val bar = RectF(r.left, r.top + r.height() * 0.48f, r.right, r.top + r.height() * 0.66f)
        q.color = withAlpha(0xFF124C57.toInt(), alpha); c.drawRoundRect(bar, bar.height() / 2, bar.height() / 2, q)
        q.color = withAlpha(V151.ORANGE, alpha); c.drawRoundRect(RectF(bar.left, bar.top, bar.left + bar.width() * max(0.06f, prog), bar.bottom), bar.height() / 2, bar.height() / 2, q)
        word(c, "${(prog * 100).toInt()}%", r.centerX(), r.bottom - r.height() * 0.04f, f.black, r.height() * 0.18f, V151.YELLOW_SOFT, 1f, 0f, shadow = 0, alpha = alpha)
    }

    private fun activeIdx(pg: CapPage, t: Long) = pg.words.indexOfLast { it.s <= t }

    /** Desktop style: small italic lead words, then the big Anton keyword line (accent), word-by-word pop. */
    private fun creator(c: Canvas, pg: CapPage, t: Long, cy: Float) {
        stroke.color = if (o.capStroke != 0) o.capStroke else Color.BLACK      // v1.63 his reel's teal outline (reference look)
        try { creator0(c, pg, t, cy) } finally { stroke.color = Color.BLACK }
    }

    private fun creator0(c: Canvas, pg: CapPage, t: Long, cy: Float) {
        val lead = pg.words.subList(0, pg.bigFrom)
        val big = pg.words.subList(pg.bigFrom, pg.words.size)
        var bigSize = 150f
        val bigText = big.map { it.text }
        val maxW = W * 0.88f
        var lines = wrap(bigText, f.anton, bigSize, maxW, 2)
        val longest = bigText.withIndex().groupBy { lines[it.index] }.values.maxOf { g -> measure(g.joinToString(" ") { it.value }, f.anton, bigSize) }
        if (longest > maxW) { bigSize *= maxW / longest; lines = wrap(bigText, f.anton, bigSize, maxW, 2) }
        val nBig = (lines.maxOrNull() ?: 0) + 1
        val leadSize = 84f   // v1.48: lead words were 62 px — read as a tiny orphan word on the phone ("lekin"); 84 px stays clearly secondary to the 150 px keyword
        val leadH = if (lead.isEmpty()) 0f else leadSize * 1.25f
        val bigH = bigSize * 1.02f * nBig
        val top = cy - (leadH + bigH) / 2
        if (lead.isNotEmpty()) {
            val txt = lead.map { it.text.lowercase() }
            val sp = measure(" ", f.italic, leadSize)
            val ws = txt.map { measure(it, f.italic, leadSize) }
            var x = (W - (ws.sum() + sp * (ws.size - 1))) / 2
            for ((i, w) in lead.withIndex()) {
                if (w.s <= t) word(c, txt[i], x + ws[i] / 2, top + leadSize, f.italic, leadSize, Color.WHITE, pop(t - w.s, 180, 0.7f), 9f, 0x99000000.toInt())
                x += ws[i] + sp
            }
        }
        val sp = measure(" ", f.anton, bigSize)
        for (li in 0 until nBig) {
            val idx = big.indices.filter { lines[it] == li }
            val ws = idx.map { measure(bigText[it], f.anton, bigSize) }
            var x = (W - (ws.sum() + sp * (ws.size - 1))) / 2
            val base = top + leadH + bigSize * 0.98f * (li + 1)
            for ((k, i) in idx.withIndex()) {
                val w = big[i]
                if (w.s <= t) {
                    val col = if (w.emph) o.accent else Color.WHITE
                    val kk = pop(t - w.s, 220, 0.45f) * (if (w.emph && t - w.s < 600) 1.04f else 1f)
                    word(c, bigText[i], x + ws[k] / 2, base, f.anton, bigSize, col, kk, bigSize * 0.12f, 0xB0000000.toInt(), rot = if (t - w.s < 140) -3f * (1 - (t - w.s) / 140f) else 0f)
                }
                x += ws[k] + sp
            }
        }
    }

    /** Hormozi: page appears whole, the spoken word lights up in the accent and bounces. */
    private fun karaoke(c: Canvas, pg: CapPage, t: Long, cy: Float, tf: Typeface, size0: Float, sw: Float, box: Boolean) {
        val txt = pg.words.map { it.text }
        var size = size0
        val maxW = W * 0.86f
        var lines = wrap(txt, tf, size, maxW, 2)
        val longest = txt.withIndex().groupBy { lines[it.index] }.values.maxOf { g -> measure(g.joinToString(" ") { it.value }, tf, size) }
        if (longest > maxW) { size *= maxW / longest; lines = wrap(txt, tf, size, maxW, 2) }
        val n = (lines.maxOrNull() ?: 0) + 1
        val lh = size * 1.12f
        val top = cy - lh * n / 2
        val act = activeIdx(pg, t)
        val inK = pop(t - pg.s, 160, 0.8f)
        val sp = measure(" ", tf, size)
        for (li in 0 until n) {
            val idx = txt.indices.filter { lines[it] == li }
            val ws = idx.map { measure(txt[it], tf, size) }
            var x = (W - (ws.sum() + sp * (ws.size - 1))) / 2
            for ((k, i) in idx.withIndex()) {
                val on = i == act
                val w = pg.words[i]
                val col = if (on) (if (w.emph) o.accent2 else o.accent) else Color.WHITE
                val kk = inK * (if (on) pop(t - w.s, 200, 1.0f) * (if (w.emph) 1.14f else 1.07f) else 1f)
                word(c, txt[i], x + ws[k] / 2, top + lh * (li + 1) - size * 0.2f, tf, size, col, kk, sw, 0xC0000000.toInt(), box = if (box && on) o.accent else 0)
                x += ws[k] + sp
            }
        }
    }

    /** MrBeast: 1-2 huge comic words, thick outline, colour per page, bounce + tilt. */
    private fun beast(c: Canvas, pg: CapPage, t: Long, cy: Float) {
        val s = pg.words.filter { it.s <= t || it == pg.words.first() }.joinToString(" ") { it.text }
        var size = 168f
        val w = measure(s, f.bangers, size)
        if (w > W * 0.9f) size *= W * 0.9f / w
        val cols = intArrayOf(o.accent, Color.WHITE, 0xFF3DFF6E.toInt(), o.accent2)
        val pi = edl.pages.indexOf(pg)
        val anyEm = pg.words.any { it.emph }
        val col = if (anyEm) o.accent else cols[pi % cols.size]
        val k = pop(t - pg.s, 240, 0.4f)
        word(c, s, W / 2f, cy + size * 0.35f, f.bangers, size, col, k, size * 0.16f, 0xFF000000.toInt(), rot = if (pi % 2 == 0) -3f else 3f)
    }

    private fun minimal(c: Canvas, pg: CapPage, t: Long, cy: Float) {
        val s = pg.words.joinToString(" ") { it.text }
        var size = 70f
        val w = measure(s, f.black, size)
        if (w > W * 0.86f) size *= W * 0.86f / w
        val a = clamp01((t - pg.s) / 120f)
        val txt = pg.words.map { it.text }
        val ws = txt.map { measure(it, f.black, size) }
        val sp = measure(" ", f.black, size)
        var x = (W - (ws.sum() + sp * (ws.size - 1))) / 2
        val act = activeIdx(pg, t)
        for (i in txt.indices) {
            word(c, txt[i], x + ws[i] / 2, cy + size * 0.35f, f.black, size, Color.WHITE, 1f, 0f, 0x88000000.toInt(), alpha = a)
            if (i == act) { fill.reset(); fill.isAntiAlias = true; fill.color = withAlpha(o.accent, a); c.drawRoundRect(RectF(x, cy + size * 0.5f, x + ws[i] * easeOut((t - pg.words[i].s) / 160f), cy + size * 0.5f + 9f), 5f, 5f, fill) }
            x += ws[i] + sp
        }
    }

    private fun neon(c: Canvas, pg: CapPage, t: Long, cy: Float) {
        val txt = pg.words.map { it.text }
        var size = 96f
        val all = txt.joinToString(" ")
        val w = measure(all, f.alt, size)
        if (w > W * 0.86f) size *= W * 0.86f / w
        val ws = txt.map { measure(it, f.alt, size) }
        val sp = measure(" ", f.alt, size)
        var x = (W - (ws.sum() + sp * (ws.size - 1))) / 2
        val act = activeIdx(pg, t)
        for (i in txt.indices) {
            val on = i == act
            val k = if (pg.words[i].s <= t) pop(t - pg.words[i].s, 200, 0.7f) else 0f
            word(c, txt[i], x + ws[i] / 2, cy + size * 0.35f, f.alt, size, if (on) o.accent2 else Color.WHITE, k, 0f, 0, glow = if (on) o.accent2 else 0xFF35E8FF.toInt())
            x += ws[i] + sp
        }
    }

    // ------------------------------------------------------------------ hook
    private fun drawHook(c: Canvas, h: ProHook, t: Long) {
        val words = h.text.split(" ").filter { it.isNotBlank() }
        var size = 168f
        val maxW = W * 0.9f
        var lines = wrap(words, f.anton, size, maxW, 3)
        val nL = (lines.maxOrNull() ?: 0) + 1
        val lineTexts = (0 until nL).map { li -> words.indices.filter { lines[it] == li }.joinToString(" ") { words[it] } }
        val longest = lineTexts.maxOf { measure(it, f.anton, size) }
        if (longest > maxW) size *= maxW / longest
        lines = wrap(words, f.anton, size, maxW, 3)
        val lh = size * 1.0f
        val cy = edl.layout.hookY * H
        val top = cy - lh * nL / 2
        val exit = clamp01((t - (h.e - 220)) / 220f)
        val accentLine = lineTexts.indexOfFirst { l -> l.any { it.isDigit() } || l.contains("?") || l.contains("!") }.let { if (it < 0) nL - 1 else it }
        for (li in 0 until nL) {
            val txt = lineTexts[li]
            val d = t - li * 110L
            val base = top + lh * (li + 1) - size * 0.08f
            val col = if (li == accentLine) o.accent else Color.WHITE
            when (h.style) {
                "slide" -> {
                    val dir = if (li % 2 == 0) -1 else 1
                    val k = easeOut(d / 260f)
                    if (d < 0) continue
                    c.save(); c.translate(dir * (1 - k) * W * 0.9f, 0f)
                    word(c, txt, W / 2f, base, f.anton, size, col, 1f - exit * 0.1f, size * 0.12f, 0xC0000000.toInt(), alpha = 1f - exit)
                    c.restore()
                }
                "type" -> {
                    val n = ((t - li * 300L) / 45L).toInt().coerceIn(0, txt.length)
                    if (n == 0) continue
                    val shown = txt.substring(0, n)
                    val fullW = measure(txt, f.anton, size)
                    val x0 = (W - fullW) / 2 + measure(shown, f.anton, size) / 2
                    word(c, shown, x0, base, f.anton, size, col, 1f, size * 0.12f, 0xC0000000.toInt(), alpha = 1f - exit)
                }
                else -> {
                    if (d < 0) continue
                    val k = pop(d, 260, 0.2f) * (1f - exit * 0.15f)
                    word(c, txt, W / 2f, base, f.anton, size, col, k, size * 0.12f, 0xC0000000.toInt(), rot = -4f * (1f - easeOut(d / 260f)), alpha = 1f - exit)
                }
            }
        }
    }

    // ------------------------------------------------------------------ v1.12 Studio layers + subscribe end card
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private fun drawLayer(c: Canvas, l: TextLayer, t: Long) {
        if (V148CodeCard.isCode(l)) { V148CodeCard.draw(c, l, t, W, H); return }     // v1.48: real dark code window
        if (l.font.isNotEmpty() || l.animIn.isNotEmpty()) { drawTimelineLayer(c, l, t); return }      // v1.65 timeline text / sticker
        val d = t - l.t
        val k = pop(d, 260, 0.3f) * easeOut(clamp01((l.t + l.dur - t) / 160f))
        if (k <= 0.01f) return
        val size = l.size * W
        val cx = l.x * W; val cy = l.y * H
        if (l.emoji) {
            c.save(); c.translate(cx, cy); c.scale(k, k); c.rotate(6f * sin(d / 260f) * max(0f, 1f - d / 700f))
            emojiPaint.textSize = size; val fm = emojiPaint.fontMetrics
            c.drawText(l.text, 0f, -(fm.ascent + fm.descent) / 2, emojiPaint); c.restore()
        } else {
            var sz = size; val maxW = W * 0.92f
            val w = measure(l.text, f.anton, sz); if (w > maxW) sz *= maxW / w
            word(c, l.text, cx, cy + sz * 0.35f, f.anton, sz, if (l.color == 0) Color.WHITE else l.color, k, sz * 0.14f, 0xB0000000.toInt())
        }
    }

    /** v1.65 timeline text: his font, colour, outline, shadow, position, in animation (pop / slide / typewriter) and out (fade / slide). */
    private fun drawTimelineLayer(c: Canvas, l: TextLayer, t: Long) {
        val a = V165Anim.at(l.animIn, l.animOut, t - l.t, l.dur, l.text.length)
        if (a.alpha <= 0.01f || a.chars == 0) return
        val cx = l.x * W + a.dx * W; val cy = l.y * H + a.dy * H
        val size = l.size * W
        if (l.emoji) {
            c.save(); c.translate(cx, cy); c.scale(a.scale, a.scale)
            emojiPaint.textSize = size; emojiPaint.alpha = (a.alpha * 255).toInt(); val fm = emojiPaint.fontMetrics
            c.drawText(l.text, 0f, -(fm.ascent + fm.descent) / 2, emojiPaint); emojiPaint.alpha = 255; c.restore(); return
        }
        val tf = when (l.font) { "anton" -> f.anton; "montserrat" -> f.reel ?: f.black; "bangers" -> f.bangers; else -> f.black }
        val shown = l.text.take(a.chars)
        var sz = size; val maxW = W * 0.92f
        val w = measure(l.text, tf, sz); if (w > maxW) sz *= maxW / w
        word(c, shown, cx, cy + sz * 0.35f, tf, sz, if (l.color == 0 || l.color == -1) Color.WHITE else l.color, a.scale,
            if (l.stroke) sz * 0.12f else 0f, if (l.shadow) 0xB0000000.toInt() else 0, alpha = a.alpha)
    }

    private fun drawEndCard(c: Canvas, ec: EndCard, t: Long) {
        // his approved Oct 26 edit: white card at the TOP (above his head, never on the face), avatar + channel name + handle,
        // SUBSCRIBE (red) -> tap -> SUBSCRIBED (grey) + a yellow bell ringing under the card
        val d = t - ec.s
        val enter = easeOut(d / 320f); val exit = clamp01((ec.e - t) / 200f)
        val k = enter * exit
        if (k <= 0.01f) return
        val cw = W * 0.86f; val ch = 210f
        val cy = H * 0.135f - (1f - enter) * 260f
        val r = RectF(W / 2f - cw / 2, cy - ch / 2, W / 2f + cw / 2, cy + ch / 2)
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        q.color = withAlpha(0x000000, 0.30f * k); c.drawRoundRect(RectF(r.left + 6, r.top + 12, r.right + 6, r.bottom + 12), 40f, 40f, q)
        q.color = withAlpha(0xFFFFFF, 0.97f * k); c.drawRoundRect(r, 40f, 40f, q)
        val ar = 68f; val ax = r.left + 34f + ar; val ay = cy
        q.color = withAlpha(0x04717F, k); c.drawCircle(ax, ay, ar + 5f, q)
        val av = channelAvatar ?: avatar
        if (av != null) {
            c.save(); val path = Path().apply { addCircle(ax, ay, ar, Path.Direction.CW) }; c.clipPath(path)
            val sc = max(2 * ar / av.width, 2 * ar / av.height); val aw = av.width * sc; val ah = av.height * sc
            p.alpha = (255 * k).toInt(); c.drawBitmap(av, null, RectF(ax - aw / 2, ay - ah / 2, ax + aw / 2, ay + ah / 2), p); p.alpha = 255
            c.restore()
        } else {
            q.color = withAlpha(0x0A343F, k); c.drawCircle(ax, ay, ar, q)
            word(c, ec.handle.trim('@').take(1).uppercase(), ax, ay + 30f, f.black, 84f, Color.WHITE, 1f, 0f, shadow = 0, alpha = k)
        }
        // button (right)
        val subbed = t >= ec.tapAt
        val label = if (subbed) "SUBSCRIBED" else "SUBSCRIBE"
        val bp = textPaint(f.anton, 46f, Color.WHITE); val lw = bp.measureText(label)
        val press = if (abs(t - ec.tapAt) < 110) 0.9f else 1f
        val br = RectF(r.right - 30f - lw - 56f, cy - 42f, r.right - 30f, cy + 42f)
        c.save(); c.translate(br.centerX(), br.centerY()); c.scale(press, press); c.translate(-br.centerX(), -br.centerY())
        q.color = withAlpha(if (subbed) 0xE3E3E3 else 0xFF0000, k); c.drawRoundRect(br, 42f, 42f, q)
        bp.color = withAlpha(if (subbed) 0x222222 else 0xFFFFFF, k); c.drawText(label, br.left + 28f, br.centerY() + 17f, bp)
        c.restore()
        // name + handle (between avatar and button)
        val tx = ax + ar + 26f; val maxTw = br.left - 18f - tx
        val name = EndCard.nameFor(ec.handle)
        val np = textPaint(f.black, 46f, withAlpha(0x111111, k)); if (np.measureText(name) > maxTw) np.textSize = 46f * maxTw / np.measureText(name)
        c.drawText(name, tx, cy - 4f, np)
        val hp = textPaint(f.black, 32f, withAlpha(0x777777, k)); if (hp.measureText(ec.handle) > maxTw) hp.textSize = 32f * maxTw / hp.measureText(ec.handle)
        c.drawText(ec.handle, tx, cy + 40f, hp)
        // tap cursor ring
        if (abs(t - ec.tapAt) < 360) { val g = 1f - abs(t - ec.tapAt) / 360f; q.style = Paint.Style.STROKE; q.strokeWidth = 7f; q.color = withAlpha(0x333333, 0.8f * g * k); c.drawCircle(br.centerX() + 40f, br.centerY() + 52f, 44f + (1f - g) * 30f, q); q.style = Paint.Style.FILL }
        // yellow bell under the card, rings after the tap
        if (subbed) {
            val ring = t - ec.tapAt - 120
            val bk = pop(ring, 240, 0.2f)
            val sw = if (ring in 0..700) 22f * sin(ring / 700f * 6.283f * 3f) * (1f - ring / 700f) else 0f
            val bx = br.centerX() + 30f; val by = r.bottom + 110f
            c.save(); c.translate(bx, by); c.scale(bk, bk); c.rotate(sw, 0f, -30f); drawBell(c, 0f, 0f, 120f, withAlpha(0xFDB813, k)); c.restore()
        }
    }

    private fun drawBell(c: Canvas, cx: Float, cy: Float, s: Float, col: Int) {
        val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col }
        val path = android.graphics.Path()
        path.moveTo(cx - s * 0.5f, cy + s * 0.3f)
        path.quadTo(cx - s * 0.42f, cy - s * 0.55f, cx, cy - s * 0.55f)
        path.quadTo(cx + s * 0.42f, cy - s * 0.55f, cx + s * 0.5f, cy + s * 0.3f)
        path.close()
        c.drawPath(path, q)
        c.drawRect(cx - s * 0.58f, cy + s * 0.26f, cx + s * 0.58f, cy + s * 0.38f, q)
        c.drawCircle(cx, cy + s * 0.5f, s * 0.12f, q)
        c.drawCircle(cx, cy - s * 0.6f, s * 0.08f, q)
    }

    // ------------------------------------------------------------------ stickers (vector app-icon badges)
    private fun drawSticker(c: Canvas, s: Sticker, t: Long) {
        val d = t - s.t
        val exitK = clamp01((s.t + s.dur - t) / 180f)
        val k = pop(d, 300, 0f) * easeOut(exitK)
        if (k <= 0.01f) return
        val size = s.size * W
        val cx = s.x * W
        val cy = s.y * H - 10f * sin(d / 1500f * 6.283f)
        c.save()
        c.translate(cx, cy); c.scale(k, k); c.rotate(8f * sin(d / 120f) * max(0f, 1f - d / 600f) + (if (s.x > 0.5f) 6f else -6f)); c.translate(-cx, -cy)
        icon(c, s.icon, cx, cy, size)
        c.restore()
    }

    fun icon(c: Canvas, name: String, cx: Float, cy: Float, size: Float) {
        val r = RectF(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)
        val cols = ICON_COLORS[name] ?: ICON_COLORS["star"]!!
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        q.color = 0x66000000; c.drawRoundRect(RectF(r.left + 8, r.top + 14, r.right + 8, r.bottom + 14), size * 0.24f, size * 0.24f, q)
        q.color = Color.BLACK   // opaque: a paint's alpha also scales its shader
        q.shader = LinearGradient(r.left, r.top, r.right, r.bottom, cols[1], cols[0], Shader.TileMode.CLAMP)
        c.drawRoundRect(r, size * 0.24f, size * 0.24f, q)
        q.shader = null
        q.color = 0x33FFFFFF; c.drawRoundRect(RectF(r.left + 6, r.top + 6, r.right - 6, r.top + size * 0.45f), size * 0.2f, size * 0.2f, q)
        Glyphs.draw(c, name, cx, cy, size * 0.62f, f.black)
    }

    // ------------------------------------------------------------------ keyword card (full-screen, like the desktop edits)
    private fun drawCard(c: Canvas, card: Card, t: Long) {
        val d = t - card.t
        val inK = easeOut(d / 240f)
        c.save()
        c.translate(0f, (1 - inK) * H)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, 0f, 0f, H.toFloat(), 0xFFFFFFFF.toInt(), 0xFFEDEDE6.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)
        bg.shader = null; bg.color = 0x0F000000; bg.strokeWidth = 2f
        var gx = 0f; while (gx < W) { c.drawLine(gx, 0f, gx, H.toFloat(), bg); gx += 90f }
        var gy = 0f; while (gy < H) { c.drawLine(0f, gy, W.toFloat(), gy, bg); gy += 90f }
        // avatar
        val ay = H * 0.33f; val ar = 150f
        val ak = pop(d - 80, 260, 0f)
        if (avatar != null && ak > 0.01f) {
            c.save(); c.translate(W / 2f, ay); c.scale(ak, ak); c.translate(-W / 2f, -ay)
            bg.color = o.accent; c.drawCircle(W / 2f, ay, ar + 14, bg)
            val path = Path().apply { addCircle(W / 2f, ay, ar, Path.Direction.CW) }
            c.save(); c.clipPath(path)
            val s = max(2 * ar / avatar.width, 2 * ar / avatar.height)
            val aw = avatar.width * s; val ah = avatar.height * s
            c.drawBitmap(avatar, null, RectF(W / 2f - aw / 2, ay - ah / 2, W / 2f + aw / 2, ay + ah / 2), p)
            c.restore(); c.restore()
        }
        // big text with an accent swipe behind it
        var size = 190f
        val tw = measure(card.text, f.anton, size)
        if (tw > W * 0.86f) size *= W * 0.86f / tw
        val w2 = measure(card.text, f.anton, size)
        val base = H * 0.55f
        val sw = easeOut((d - 150) / 260f)
        if (sw > 0) {
            val hp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = o.accent }
            val l = W / 2f - w2 / 2 - 30; val rr = l + (w2 + 60) * sw
            val path = Path().apply { moveTo(l + 20, base - size * 0.5f); lineTo(rr + 20, base - size * 0.5f); lineTo(rr - 10, base + size * 0.12f); lineTo(l - 10, base + size * 0.12f); close() }
            c.drawPath(path, hp)
        }
        word(c, card.text, W / 2f, base, f.anton, size, 0xFF111111.toInt(), pop(d - 60, 260, 0.6f), 0f, 0)
        if (card.sub.isNotBlank()) {
            var ss = 66f
            val sw2 = measure(card.sub, f.italic, ss); if (sw2 > W * 0.84f) ss *= W * 0.84f / sw2
            word(c, card.sub, W / 2f, base + size * 0.62f, f.italic, ss, 0xFF444444.toInt(), 1f, 0f, 0, alpha = clamp01((d - 260) / 200f))
        }
        c.restore()
    }


    // ------------------------------------------------------------------ v1.9 Focused Trader pieces
    private val pageIndex: Map<Long, Int> by lazy { edl.pages.withIndex().associate { it.value.s to it.index } }

    /** Keyword caption: 1-2 big words (white / lemon) + a small italic context line. Pops in, no karaoke, no outline. */
    private fun keyword(c: Canvas, pg: CapPage, t: Long, cy: Float) {
        if (pg.words.isEmpty()) return
        val idx = pageIndex[pg.s] ?: 0
        val (key, ctx) = FocusDirector.split(pg)
        val raw = key.joinToString(" ") { FocusDirector.clean(pg.words[it].text) }
        val ctxS = ctx.joinToString(" ") { FocusDirector.clean(pg.words[it].text) }.lowercase()
        if (key.isEmpty() && ctx.isEmpty()) return
        val ctxAbove = ctx.isNotEmpty() && key.isNotEmpty() && ctx.first() < key.first()
        val d = t - pg.s
        val k = 0.88f + 0.12f * easeOut(d / 180f)
        val a = clamp01(d / 110f)
        val deva = (raw + ctxS).any { it in '\u0900'..'\u097F' }      // offline hi-IN captions: brand fonts have no Devanagari
        val punch = !deva && raw.length in 3..9 && idx % 4 == 2
        val tf = if (deva) Typeface.DEFAULT_BOLD else if (punch) f.anton else f.alt
        val text = if (punch) raw.uppercase() else raw.lowercase().replaceFirstChar { it.uppercase() }
        var size = if (punch) 160f else 128f   // v1.12: a touch bigger, like his approved Oct 26 edit
        // v1.28: the v1.27 size rule is now wired — the key line never shrinks below CaptionFit.fontPx (0.085 × width: 92 px here, ≈61 px on a 720 export);
        // a key too long for one line at that size wraps to two lines instead of turning tiny.
        val minKey = CaptionFit.fontPx(W)
        var keyLines = listOf(text)
        val tw = measure(text, tf, size)
        if (tw > W * 0.88f) {
            size *= W * 0.88f / tw
            if (size < minKey) {
                keyLines = CaptionFit.split2(text)
                size = if (punch) 160f else 128f
                val lw = keyLines.maxOf { measure(it, tf, size) }; if (lw > W * 0.88f) size *= W * 0.88f / lw
                size = max(size, minKey * 0.92f)
            }
        }
        val color = if (FocusDirector.isLemon(pg, idx)) FocusedTrader.LEMON else Color.WHITE
        var cs = max(if (key.isEmpty()) 68f else 54f, CaptionFit.ctxPx(W))
        if (ctxS.isNotBlank()) { val cw = measure(ctxS, f.italic, cs); if (cw > W * 0.86f) cs *= W * 0.86f / cw }
        // block: [ctx] key [ctx], centred on cy
        val keyH = if (key.isEmpty()) 0f else size * 0.78f + (keyLines.size - 1) * size * 0.98f; val gap = if (key.isEmpty()) 0f else 14f
        val total = keyH + (if (ctxS.isNotBlank()) cs + gap else 0f)
        val top = cy - total / 2
        val keyBase: Float; val ctxBase: Float
        if (ctxAbove) { ctxBase = top + cs * 0.8f; keyBase = top + cs + gap + keyH }
        else { keyBase = top + keyH; ctxBase = top + keyH + gap + cs * 0.8f }
        val shadow = 0x8C000000.toInt()
        if (key.isEmpty()) { }
        else for ((li, ln) in keyLines.withIndex()) {
            val kb = keyBase - (keyLines.size - 1 - li) * size * 0.98f
            if (punch) {
                c.save(); c.translate(W / 2f, kb - size * 0.35f); c.skew(-0.18f, 0f); c.translate(-W / 2f, -(kb - size * 0.35f))
                word(c, ln, W / 2f, kb, tf, size, color, k, 0f, shadow = shadow, alpha = a); c.restore()
            } else word(c, ln, W / 2f, kb, tf, size, color, k, 0f, shadow = shadow, alpha = a)
        }
        if (ctxS.isNotBlank()) word(c, ctxS, W / 2f, ctxBase, if (deva) Typeface.DEFAULT else f.italic, cs, Color.WHITE, k, 0f, shadow = shadow, alpha = clamp01((d - 40) / 140f))
    }

    /** Split-screen: B-roll fills the top half; his face is already framed in the bottom half by the camera. */
    private fun drawSplit(c: Canvas, b: BrollSlot, t: Long) {
        val rel = t - b.t
        val r = RectF(0f, 0f, W.toFloat(), H * SPLIT_PANEL)
        val bmp = brollFrame(b, rel)
        c.save(); c.clipRect(r)
        if (bmp != null) {
            val prog = rel / b.dur.toFloat()
            val zoomIn = if (rel < 200) 1.12f - 0.12f * easeOut(rel / 200f) else 1f
            cover(c, bmp, r, zoomIn * (1.0f + 0.05f * prog))
        } else {
            // graceful: no clip downloaded -> a dark graphic panel with the B-roll word (never an empty half)
            val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, r.bottom, 0xFF0F2A33.toInt(), 0xFF173F4A.toInt(), Shader.TileMode.CLAMP) }
            c.drawRect(r, g)
            val txt = b.query.uppercase().take(22)
            var size = 120f; val tw = measure(txt, f.anton, size); if (tw > W * 0.84f) size *= W * 0.84f / tw
            word(c, txt, W / 2f, r.bottom * 0.52f, f.anton, size, FocusedTrader.LEMON, pop(rel, 240, 0.7f), 0f)
        }
        // soft shadow at the seam so the caption reads on both halves
        val sg = Paint().apply { shader = LinearGradient(0f, r.bottom - 220f, 0f, r.bottom, 0x00000000, 0x88000000.toInt(), Shader.TileMode.CLAMP) }
        c.drawRect(0f, r.bottom - 220f, W.toFloat(), r.bottom, sg)
        c.restore()
    }

    /** Bright screen card with a circle face-cam: the card has a round hole exactly where his real face is. */
    private fun drawScreen(c: Canvas, card: Card, t: Long) {
        val d = t - card.t
        val fo = cam.faceOut(t)
        val fcx = (fo?.cx ?: 0.5f) * W; val fcy = (fo?.cy ?: 0.40f) * H
        val rad = (fo?.let { max((it.r - it.l) * W, (it.b - it.t) * H) * 0.56f } ?: 300f).coerceIn(220f, 420f)
        val inK = easeOut(d / 220f)
        c.save()
        val hole = Path().apply { addCircle(fcx, fcy, rad * (2.2f - 1.2f * inK), Path.Direction.CW) }
        c.clipOutPath(hole)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, 0f, 0f, H.toFloat(), 0xFFFCE4EC.toInt(), 0xFFFFFFFF.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)
        c.restore()
        // ring
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 12f; color = 0xFF3D8BFF.toInt() }
        c.drawCircle(fcx, fcy, rad * (2.2f - 1.2f * inK), ring)
        // the "screen" card: rounded white card with a code-editor strip and the keyword
        val top = min(H * 0.88f - 520f, fcy + rad + 60f).coerceAtLeast(H * 0.52f)
        val cr = RectF(W * 0.07f, top + (1 - inK) * 300f, W * 0.93f, top + 520f + (1 - inK) * 300f)
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
        c.drawRoundRect(RectF(cr.left + 8, cr.top + 14, cr.right + 8, cr.bottom + 14), 40f, 40f, sh)
        val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        c.drawRoundRect(cr, 40f, 40f, cp)
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E1E2E.toInt() }
        val code = RectF(cr.left + 36, cr.top + 40, cr.right - 36, cr.top + 250)
        c.drawRoundRect(code, 22f, 22f, bar)
        val dots = intArrayOf(0xFFFF5F57.toInt(), 0xFFFEBC2E.toInt(), 0xFF28C840.toInt())
        for (i in 0..2) { cp.color = dots[i]; c.drawCircle(code.left + 40f + i * 34f, code.top + 34f, 10f, cp) }
        val typed = clamp01((d - 150) / 700f)
        val line1 = "// " + card.text.lowercase()
        val line2 = card.sub.ifBlank { "jarvis.focus()" }
        val n1 = (line1.length * typed).toInt(); val n2 = (line2.length * clamp01((d - 500) / 700f)).toInt()
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = f.black; textSize = 40f; color = 0xFF7EE787.toInt() }
        c.drawText(line1.take(n1), code.left + 30f, code.top + 110f, tp)
        tp.color = 0xFFE6EDF3.toInt(); tp.textSize = 36f
        c.drawText(line2.take(n2).take(34), code.left + 30f, code.top + 170f, tp)
        var size = 110f; val tw = measure(card.text, f.alt, size); if (tw > cr.width() * 0.86f) size *= cr.width() * 0.86f / tw
        word(c, card.text.lowercase().replaceFirstChar { it.uppercase() }, W / 2f, cr.top + 400f, f.alt, size, 0xFF111111.toInt(), pop(d - 120, 240, 0.7f), 0f, shadow = 0)
    }

    /** End CTA over his talking head: blue COMMENT tag + giant lemon keyword at chest level, Follow -> Following tap. */
    private fun drawCta(c: Canvas, card: Card, t: Long) {
        val d = t - card.t
        val cy = edl.layout.capY * H
        val tag = "COMMENT"
        val tp = 64f
        val tw = measure(tag, f.anton, tp)
        val tk = pop(d, 240, 0.4f)
        c.save(); c.translate(W / 2f, cy - 120f); c.scale(tk, tk); c.translate(-W / 2f, -(cy - 120f))
        val tr = RectF(W / 2f - tw / 2 - 30, cy - 120f - 52f, W / 2f + tw / 2 + 30, cy - 120f + 30f)
        val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F6BFF.toInt() }
        c.drawRoundRect(tr, 14f, 14f, bp)
        c.restore()
        word(c, tag, W / 2f, cy - 120f + 12f, f.anton, tp, Color.WHITE, tk, 0f, shadow = 0)
        var size = 170f; val kw = "\"" + card.text + "\""
        val w2 = measure(kw, f.anton, size); if (w2 > W * 0.9f) size *= W * 0.9f / w2
        c.save(); c.translate(W / 2f, cy + 60f); c.skew(-0.18f, 0f); c.translate(-W / 2f, -(cy + 60f))
        word(c, kw, W / 2f, cy + 60f + size * 0.35f, f.anton, size, FocusedTrader.LEMON, pop(d - 80, 260, 0.6f), 0f, shadow = 0x8C000000.toInt())
        c.restore()
        // Follow button tap
        val tapAt = card.dur * 55 / 100
        val following = d >= tapAt
        val by = min(H * 0.90f, cy + 60f + size * 0.35f + 150f)
        val label = if (following) "Following" else "Follow"
        val lw = measure(label, f.black, 54f)
        val br = RectF(W / 2f - lw / 2 - 60, by - 62f, W / 2f + lw / 2 + 60, by + 30f)
        val fk = pop(d - 300, 260, 0.5f) * (if (abs(d - tapAt) < 120) 0.92f else 1f)
        c.save(); c.translate(br.centerX(), br.centerY()); c.scale(fk, fk); c.translate(-br.centerX(), -br.centerY())
        bp.color = if (following) 0xFF3A3A3C.toInt() else 0xFF0095F6.toInt()
        c.drawRoundRect(br, 26f, 26f, bp)
        c.restore()
        word(c, label, W / 2f, by + 4f, f.black, 54f, Color.WHITE, fk, 0f, shadow = 0)
        if (abs(d - tapAt) < 260) { val rp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(Color.WHITE, 0.5f * (1f - abs(d - tapAt) / 260f)) }; c.drawCircle(br.right - 70f, br.centerY(), 46f, rp) }
    }

    // ------------------------------------------------------------------ B-roll
    private fun drawBroll(c: Canvas, b: BrollSlot, t: Long) {
        val rel = t - b.t
        val bmp = brollFrame(b, rel) ?: return
        val prog = rel / b.dur.toFloat()
        if (b.mode == "pip") {
            val fo = cam.faceOut(t)
            val left = fo == null || fo.l >= 1f - fo.r
            val pw = W * 0.30f; val ph = pw * 16f / 9f
            val k = pop(rel, 260, 0.3f) * easeOut((b.dur - rel) / 160f)
            val r = if (left) RectF(W * 0.04f, H * 0.42f, W * 0.04f + pw, H * 0.42f + ph) else RectF(W * 0.96f - pw, H * 0.42f, W * 0.96f, H * 0.42f + ph)
            c.save(); c.translate(r.centerX(), r.centerY()); c.scale(k, k); c.translate(-r.centerX(), -r.centerY())
            val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
            c.drawRoundRect(RectF(r.left + 10, r.top + 16, r.right + 10, r.bottom + 16), 36f, 36f, sh)
            val path = Path().apply { addRoundRect(r, 36f, 36f, Path.Direction.CW) }
            c.save(); c.clipPath(path); cover(c, bmp, r, 1.0f + 0.06f * prog); c.restore()
            val bd = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 10f; color = Color.WHITE }
            c.drawRoundRect(r, 36f, 36f, bd)
            c.restore()
            return
        }
        // v1.63: push / whip in = the insert slides in from the right (whip: + motion-blur ghosts), zoom in = the old 1.18 → 1 zoom
        val inKind = edl.transitions.firstOrNull { it.t == b.t && (it.kind == "push" || it.kind == "whip") }?.kind
        if (inKind != null && rel < 200) {
            val off = W * (1f - easeOut(rel / 200f))
            if (inKind == "whip") { val gp = Paint(p).apply { alpha = 70 }; for (g in 1..3) { c.save(); c.translate(off + g * 38f * (1f - rel / 200f), 0f); coverP(c, bmp, RectF(0f, 0f, W.toFloat(), H.toFloat()), 1f, gp); c.restore() } }
            c.save(); c.translate(off, 0f); cover(c, bmp, RectF(0f, 0f, W.toFloat(), H.toFloat()), 1f); c.restore()
        } else {
        val zoomIn = if (rel < 200 && inKind == null) 1.18f - 0.18f * easeOut(rel / 200f) else 1f
        cover(c, bmp, RectF(0f, 0f, W.toFloat(), H.toFloat()), zoomIn * (1.0f + 0.07f * prog))
        }
        // legibility gradient under the captions
        val g = Paint().apply { shader = LinearGradient(0f, H * 0.5f, 0f, H.toFloat(), 0x00000000, 0x99000000.toInt(), Shader.TileMode.CLAMP) }
        c.drawRect(0f, H * 0.5f, W.toFloat(), H.toFloat(), g)
    }

    /**
     * v1.32 his own clip in a phone frame on the teal background (the desktop reel's 3D-phone B-roll, flattened for the
     * phone encoder): crossfade in 110 ms / out 80 ms, the phone settles in with a small tilt, slow push, a light sweep.
     */
    private fun drawPhone(c: Canvas, b: BrollSlot, t: Long) {
        val rel = t - b.t
        val prog = clamp01(rel / b.dur.toFloat())
        val a = min(clamp01(rel / 110f), clamp01((b.dur - rel) / 80f))
        if (a <= 0.01f) return
        c.saveLayerAlpha(0f, 0f, W.toFloat(), H.toFloat(), (a * 255).toInt())
        val tealD = 0xFF0A343F.toInt()
        tealBg(c, t)
        // phone body: screen 9:19.5, bottom edge above the caption band
        // screen is 9:16 like the extracted frames (no double crop of his recording)
        val ph = H * 0.555f; val pw = (ph - ph * 0.04f) * 9f / 16f + ph * 0.04f
        val cx = W / 2f; val cy = H * 0.37f
        val settle = easeOut(rel / 450f)
        val k = (0.86f + 0.14f * settle) * (1f + 0.04f * prog)
        c.save()
        c.translate(cx, cy); c.rotate(-5f * (1f - settle)); c.scale(k, k); c.translate(-cx, -cy)
        val body = RectF(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2)
        val r = pw * 0.11f
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(tealD, 0.7f); setShadowLayer(48f, 0f, 30f, 0xAA000000.toInt()) }
        c.drawRoundRect(body, r, r, sh)
        val bez = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF121216.toInt() }
        c.drawRoundRect(body, r, r, bez)
        val inset = ph * 0.02f
        val scr = RectF(body.left + inset, body.top + inset, body.right - inset, body.bottom - inset)
        val sr = r - inset
        c.save(); c.clipPath(Path().apply { addRoundRect(scr, sr, sr, Path.Direction.CW) })
        val bmp = brollFrame(b, rel)
        if (bmp != null) cover(c, bmp, scr, 1f) else { bez.color = tealD; c.drawRect(scr, bez) }
        // light sweep across the glass
        val sx = scr.left - scr.width() + (scr.width() * 3f) * prog
        val sw = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(sx, scr.top, sx + scr.width() * 0.5f, scr.bottom, intArrayOf(0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP) }
        c.drawRect(scr, sw)
        c.restore()
        // camera island + edge highlight
        val isl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
        c.drawRoundRect(RectF(cx - pw * 0.12f, scr.top + pw * 0.03f, cx + pw * 0.12f, scr.top + pw * 0.085f), pw * 0.03f, pw * 0.03f, isl)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = 0x553A3A44 }
        c.drawRoundRect(body, r, r, edge)
        c.restore()
        c.restore()
    }

    /** Logo-palette studio background: teal radial + drifting orange glow + warm yellow corner. Opaque. */
    private fun tealBg(c: Canvas, t: Long) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = RadialGradient(W * 0.5f, H * 0.42f, H * 0.75f, intArrayOf(0xFF036069.toInt(), 0xFF082C35.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)
        val gx = W * (0.78f + 0.05f * sin(t / 1250f)); val gy = H * (0.18f + 0.03f * cos(t / 1660f))
        bg.shader = RadialGradient(gx, gy, W * 0.62f, intArrayOf(withAlpha(0xFFFA963D.toInt(), 0.36f), withAlpha(0xFFFA963D.toInt(), 0f)), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)
        bg.shader = RadialGradient(W * 0.15f, H * 0.85f, W * 0.66f, intArrayOf(0x1FFCC565, 0x00FCC565), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)
    }

    /** Voice level 0..1 at output time [t] (source-time loudness through the cut map, ~60 ms smoothing). */
    private fun voiceAmp(t: Long): Float {
        val db = edl.voiceDb ?: return 0f
        if (db.isEmpty()) return 0f
        val src = edl.map.toSrc(t)
        val i = (src / 20).toInt()
        var a = 0f; var n = 0
        for (k in i - 2..i + 1) if (k in db.indices) { a += CartoonShort.amp(db[k]); n++ }
        return if (n == 0) 0f else a / n
    }

    /**
     * v1.32 Cartoon Short base layer: the presenter talking on the teal set (wide / close-up by stretch), or a keyword
     * icon scene. Mouth = audio-driven jaw stretch of the presenter image (drawBitmapMesh), head = loudness bob.
     */
    private fun drawCartoon(c: Canvas, t: Long, b: BrollSlot?) {
        tealBg(c, t)
        if (b != null && b.mode == CartoonShort.ICON_MODE) { drawIconScene(c, b, t); drawBadge(c, t); return }
        val img = presenter
        val amp = voiceAmp(t)
        val zoom = CartoonShort.framing(edl.broll, t)
        val since = t - (edl.broll.lastOrNull { it.t + it.dur <= t }?.let { it.t + it.dur } ?: 0L)
        val settle = if (edl.broll.isEmpty() && t < 500) easeOut(t / 500f) else if (since < 380) easeOut(since / 380f) else 1f
        val d = CartoonShort.PD * W
        val cx = CartoonShort.PX * W; val cy = CartoonShort.PY * H
        c.save()
        val zy = CartoonShort.ZOOM_Y * H
        val s = zoom * (0.94f + 0.06f * settle) * (1f + 0.018f * amp) * (1f + 0.012f * ((t % 4000) / 4000f))
        c.translate(cx, zy); c.scale(s, s); c.rotate(1.1f * sin(t / 900f)); c.translate(-cx, -zy)
        c.translate(0f, -0.006f * H * amp)
        val r = d / 2
        // ring shadow + orange halo
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A343F.toInt(); setShadowLayer(60f, 0f, 30f, 0xAA000000.toInt()) }
        c.drawCircle(cx, cy, r, sh)
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 10f; color = withAlpha(0xFFFA963D.toInt(), 0.55f + 0.35f * amp) }
        c.drawCircle(cx, cy, r + 14f, halo)
        if (img != null) {
            c.save(); c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
            val mw = 24; val mh = 24
            val verts = FloatArray((mw + 1) * (mh + 1) * 2)
            val open = amp * 0.05f
            var k = 0
            for (j in 0..mh) for (i in 0..mw) {
                val u = i / mw.toFloat(); val v = j / mh.toFloat()
                verts[k++] = cx - r + u * d
                verts[k++] = cy - r + (v + open * CartoonShort.jaw(u, v)) * d
            }
            c.drawBitmapMesh(img, mw, mh, verts, 0, null, 0, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            c.restore()
        } else {
            fill.color = 0xFF04717F.toInt(); c.drawCircle(cx, cy, r, fill)
        }
        c.restore()
    }

    /** keyword icon scene (picture of what he is saying): glow disc + big icon popping in, slow float. */
    private fun drawIconScene(c: Canvas, b: BrollSlot, t: Long) {
        val rel = t - b.t
        val k = pop(rel, 320, 0f) * easeOut((b.dur - rel) / 140f)
        val cx = W / 2f; val cy = H * 0.38f - 14f * sin(rel / 700f)
        val g = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(cx, cy, W * 0.42f, intArrayOf(0x66FCC565, 0x00FCC565), null, Shader.TileMode.CLAMP) }
        c.drawCircle(cx, cy, W * 0.42f, g)
        val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A343F.toInt(); setShadowLayer(40f, 0f, 20f, 0x88000000.toInt()) }
        c.save(); c.translate(cx, cy); c.scale(k, k); c.rotate(-4f * (1f - min(1f, rel / 400f))); c.translate(-cx, -cy)
        c.drawCircle(cx, cy, W * 0.30f, disc)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 12f; color = 0xFFFDE500.toInt() }
        c.drawCircle(cx, cy, W * 0.30f, ring)
        icon(c, b.query.removePrefix(CartoonShort.ICON), cx, cy, W * 0.40f)
        c.restore()
    }

    /** small presenter badge, top-left (brand continuity on icon / clip scenes) — an image, never text. */
    private fun drawBadge(c: Canvas, t: Long) {
        val img = presenter ?: return
        val r = W * 0.075f; val cx = W * 0.12f; val cy = H * 0.075f
        val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFDE500.toInt(); setShadowLayer(16f, 0f, 6f, 0x88000000.toInt()) }
        c.drawCircle(cx, cy, r + 6f, sh)
        c.save(); c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
        c.drawBitmap(img, null, RectF(cx - r, cy - r, cx + r, cy + r), Paint(Paint.FILTER_BITMAP_FLAG))
        c.restore()
    }

    private fun cover(c: Canvas, bmp: Bitmap, r: RectF, zoom: Float) {
        val s = max(r.width() / bmp.width, r.height() / bmp.height) * zoom
        val w = bmp.width * s; val h = bmp.height * s
        c.drawBitmap(bmp, null, RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2), p)
    }
    private fun coverP(c: Canvas, bmp: Bitmap, r: RectF, zoom: Float, paint: Paint) {
        val s = max(r.width() / bmp.width, r.height() / bmp.height) * zoom
        val w = bmp.width * s; val h = bmp.height * s
        c.drawBitmap(bmp, null, RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2), paint)
    }

    // ------------------------------------------------------------------ transitions
    private fun drawTransition(c: Canvas, tr: Transition, t: Long) {
        val d = t - tr.t                         // -160 .. 280
        val bell = if (d < 0) easeOut((d + 160) / 160f) else 1f - easeInOut(d / 280f)
        when (tr.kind) {
            "leak" -> {
                val q = Paint(Paint.ANTI_ALIAS_FLAG)
                val x = W * (-0.3f + 1.6f * clamp01((d + 160) / 440f))
                q.shader = RadialGradient(x, H * 0.45f, W * 0.95f, intArrayOf(withAlpha(0xFFFFB24D.toInt(), 0.85f * bell), withAlpha(0xFFFF4F7B.toInt(), 0.45f * bell), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), q)
                q.shader = RadialGradient(W - x, H * 0.75f, W * 0.7f, intArrayOf(withAlpha(0xFFFFF1A8.toInt(), 0.55f * bell), 0), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), q)
            }
            "glitch" -> {
                if (d < -60 || d > 160) return
                val rnd = java.util.Random(t / 33)
                val q = Paint()
                for (i in 0 until 14) {
                    val y = rnd.nextInt(H).toFloat(); val hh = 8f + rnd.nextInt(70)
                    q.color = if (i % 3 == 0) 0x6635E8FF else if (i % 3 == 1) 0x66FF2BD6 else 0x44FFFFFF
                    val off = (rnd.nextFloat() - 0.5f) * 160f
                    c.drawRect(off, y, W + off, y + hh, q)
                }
                q.color = withAlpha(Color.WHITE, 0.25f * bell); c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), q)
            }
            "push", "bump" -> {}      // v1.63: pure camera / B-roll slide moves (no overlay)
            "zoom" -> {               // v1.63 like his reel: a short white flash as the zoom lands
                if (d < 0 || d > 200) return
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { color = withAlpha(Color.WHITE, 0.40f * (1f - d / 200f)) })
            }
            "whip" -> {               // v1.63 motion streaks while the camera whips
                if (d < -140 || d > 180) return
                val k = if (d < 0) (d + 140) / 140f else 1f - d / 180f
                val rnd = java.util.Random(tr.t)
                val q = Paint(Paint.ANTI_ALIAS_FLAG)
                for (i in 0 until 18) {
                    val y = rnd.nextInt(H).toFloat(); val hh = 6f + rnd.nextInt(40); val x0 = rnd.nextInt(W).toFloat() - W * 0.3f
                    q.color = withAlpha(Color.WHITE, (0.10f + 0.18f * rnd.nextFloat()) * k)
                    c.drawRect(x0, y, x0 + W * (0.4f + 0.5f * rnd.nextFloat()), y + hh, q)
                }
            }
            else -> {
                if (d < -40 || d > 120) return
                val a = if (d < 0) (d + 40) / 40f else 1f - d / 120f
                val q = Paint().apply { color = withAlpha(Color.WHITE, 0.8f * a) }
                c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), q)
            }
        }
    }

    private fun drawProgress(c: Canvas, t: Long) {
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val y = H - 22f
        q.color = 0x55000000; c.drawRoundRect(RectF(0f, y, W.toFloat(), y + 12f), 6f, 6f, q)
        q.color = o.accent; c.drawRoundRect(RectF(0f, y, W * clamp01(t / edl.mainMs.toFloat()), y + 12f), 6f, 6f, q)
    }
}

/** White vector glyphs for the icon badges (no emoji font needed). */
object Glyphs {
    fun draw(c: Canvas, name: String, cx: Float, cy: Float, s: Float, bold: Typeface) {
        val w = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = s * 0.09f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val fl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val h = s / 2
        fun text(t: String, size: Float, col: Int = Color.WHITE) { val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textSize = size; color = col; textAlign = Paint.Align.CENTER }; val fm = tp.fontMetrics; c.drawText(t, cx, cy - (fm.ascent + fm.descent) / 2, tp) }
        when (name) {
            "code" -> { val p = Path(); p.moveTo(cx - h * 0.35f, cy - h * 0.55f); p.lineTo(cx - h * 0.9f, cy); p.lineTo(cx - h * 0.35f, cy + h * 0.55f)
                p.moveTo(cx + h * 0.35f, cy - h * 0.55f); p.lineTo(cx + h * 0.9f, cy); p.lineTo(cx + h * 0.35f, cy + h * 0.55f)
                p.moveTo(cx + h * 0.15f, cy - h * 0.7f); p.lineTo(cx - h * 0.15f, cy + h * 0.7f); c.drawPath(p, w.apply { color = 0xFF7CFFB2.toInt() }) }
            "python" -> { text("Py", s * 0.62f, 0xFFFFD43B.toInt()) }
            "ai" -> { c.drawRoundRect(RectF(cx - h * 0.6f, cy - h * 0.6f, cx + h * 0.6f, cy + h * 0.6f), h * 0.15f, h * 0.15f, w)
                for (i in -1..1) { val o = i * h * 0.35f; c.drawLine(cx + o, cy - h * 0.6f, cx + o, cy - h * 0.9f, w); c.drawLine(cx + o, cy + h * 0.6f, cx + o, cy + h * 0.9f, w); c.drawLine(cx - h * 0.6f, cy + o, cx - h * 0.9f, cy + o, w); c.drawLine(cx + h * 0.6f, cy + o, cx + h * 0.9f, cy + o, w) }
                text("AI", s * 0.42f) }
            "app", "phone" -> { c.drawRoundRect(RectF(cx - h * 0.5f, cy - h * 0.85f, cx + h * 0.5f, cy + h * 0.85f), h * 0.2f, h * 0.2f, w)
                if (name == "app") { for (i in 0..1) for (j in 0..1) c.drawRoundRect(RectF(cx - h * 0.3f + i * h * 0.34f, cy - h * 0.4f + j * h * 0.34f, cx - h * 0.04f + i * h * 0.34f, cy - h * 0.14f + j * h * 0.34f), 6f, 6f, fl) }
                else c.drawCircle(cx, cy + h * 0.62f, h * 0.07f, fl) }
            "web" -> { c.drawCircle(cx, cy, h * 0.8f, w); c.drawOval(RectF(cx - h * 0.35f, cy - h * 0.8f, cx + h * 0.35f, cy + h * 0.8f), w); c.drawLine(cx - h * 0.8f, cy, cx + h * 0.8f, cy, w) }
            "laptop" -> { c.drawRoundRect(RectF(cx - h * 0.65f, cy - h * 0.6f, cx + h * 0.65f, cy + h * 0.25f), 8f, 8f, w); c.drawLine(cx - h * 0.95f, cy + h * 0.5f, cx + h * 0.95f, cy + h * 0.5f, w) }
            "money" -> text("₹", s * 0.95f)
            "time" -> { c.drawCircle(cx, cy, h * 0.8f, w); c.drawLine(cx, cy, cx, cy - h * 0.5f, w); c.drawLine(cx, cy, cx + h * 0.38f, cy + h * 0.15f, w) }
            "calendar" -> { c.drawRoundRect(RectF(cx - h * 0.75f, cy - h * 0.6f, cx + h * 0.75f, cy + h * 0.8f), 10f, 10f, w); c.drawLine(cx - h * 0.75f, cy - h * 0.2f, cx + h * 0.75f, cy - h * 0.2f, w); text("4", s * 0.5f).also { } }
            "target" -> { c.drawCircle(cx, cy, h * 0.82f, w); c.drawCircle(cx, cy, h * 0.5f, w); c.drawCircle(cx, cy, h * 0.18f, fl) }
            "brain" -> { c.drawCircle(cx - h * 0.3f, cy - h * 0.1f, h * 0.48f, w); c.drawCircle(cx + h * 0.3f, cy - h * 0.1f, h * 0.48f, w); c.drawLine(cx, cy - h * 0.55f, cx, cy + h * 0.6f, w) }
            "rocket" -> { val p = Path(); p.moveTo(cx, cy - h * 0.9f); p.cubicTo(cx + h * 0.5f, cy - h * 0.4f, cx + h * 0.4f, cy + h * 0.3f, cx + h * 0.3f, cy + h * 0.5f); p.lineTo(cx - h * 0.3f, cy + h * 0.5f); p.cubicTo(cx - h * 0.4f, cy + h * 0.3f, cx - h * 0.5f, cy - h * 0.4f, cx, cy - h * 0.9f); c.drawPath(p, fl)
                fl.color = 0xFFFF9800.toInt(); c.drawCircle(cx, cy + h * 0.7f, h * 0.18f, fl) }
            "idea" -> { c.drawCircle(cx, cy - h * 0.2f, h * 0.55f, fl); c.drawRect(cx - h * 0.25f, cy + h * 0.35f, cx + h * 0.25f, cy + h * 0.75f, fl) }
            "check" -> { val p = Path(); p.moveTo(cx - h * 0.6f, cy); p.lineTo(cx - h * 0.15f, cy + h * 0.5f); p.lineTo(cx + h * 0.7f, cy - h * 0.5f); c.drawPath(p, w.apply { strokeWidth = s * 0.14f }) }
            "cross" -> { w.strokeWidth = s * 0.14f; c.drawLine(cx - h * 0.55f, cy - h * 0.55f, cx + h * 0.55f, cy + h * 0.55f, w); c.drawLine(cx + h * 0.55f, cy - h * 0.55f, cx - h * 0.55f, cy + h * 0.55f, w) }
            "warning" -> { val p = Path(); p.moveTo(cx, cy - h * 0.8f); p.lineTo(cx + h * 0.85f, cy + h * 0.7f); p.lineTo(cx - h * 0.85f, cy + h * 0.7f); p.close(); c.drawPath(p, w); text("!", s * 0.55f) }
            "fire" -> { val p = Path(); p.moveTo(cx, cy - h * 0.9f); p.cubicTo(cx + h * 0.9f, cy - h * 0.1f, cx + h * 0.6f, cy + h * 0.85f, cx, cy + h * 0.85f); p.cubicTo(cx - h * 0.6f, cy + h * 0.85f, cx - h * 0.8f, cy, cx - h * 0.2f, cy - h * 0.3f); p.cubicTo(cx - h * 0.1f, cy, cx, cy - h * 0.4f, cx, cy - h * 0.9f); c.drawPath(p, fl) }
            "chart" -> { for (i in 0..2) c.drawRect(cx - h * 0.7f + i * h * 0.5f, cy + h * 0.7f - (i + 1) * h * 0.4f, cx - h * 0.4f + i * h * 0.5f, cy + h * 0.7f, fl)
                val p = Path(); p.moveTo(cx - h * 0.8f, cy - h * 0.1f); p.lineTo(cx + h * 0.7f, cy - h * 0.8f); c.drawPath(p, w); c.drawLine(cx + h * 0.7f, cy - h * 0.8f, cx + h * 0.35f, cy - h * 0.8f, w); c.drawLine(cx + h * 0.7f, cy - h * 0.8f, cx + h * 0.65f, cy - h * 0.45f, w) }
            "book" -> { c.drawRoundRect(RectF(cx - h * 0.7f, cy - h * 0.75f, cx + h * 0.7f, cy + h * 0.75f), 8f, 8f, w); c.drawLine(cx, cy - h * 0.75f, cx, cy + h * 0.75f, w) }
            "youtube" -> { fl.color = 0xFFFF0000.toInt(); c.drawRoundRect(RectF(cx - h * 0.85f, cy - h * 0.58f, cx + h * 0.85f, cy + h * 0.58f), h * 0.3f, h * 0.3f, fl)
                val p = Path(); p.moveTo(cx - h * 0.22f, cy - h * 0.3f); p.lineTo(cx + h * 0.35f, cy); p.lineTo(cx - h * 0.22f, cy + h * 0.3f); p.close(); fl.color = Color.WHITE; c.drawPath(p, fl) }
            "bell" -> { val p = Path(); p.moveTo(cx - h * 0.65f, cy + h * 0.45f); p.cubicTo(cx - h * 0.5f, cy + h * 0.2f, cx - h * 0.6f, cy - h * 0.75f, cx, cy - h * 0.75f); p.cubicTo(cx + h * 0.6f, cy - h * 0.75f, cx + h * 0.5f, cy + h * 0.2f, cx + h * 0.65f, cy + h * 0.45f); p.close(); c.drawPath(p, fl); c.drawCircle(cx, cy + h * 0.65f, h * 0.15f, fl) }
            "lock" -> { c.drawRoundRect(RectF(cx - h * 0.6f, cy - h * 0.1f, cx + h * 0.6f, cy + h * 0.8f), 10f, 10f, fl); c.drawArc(RectF(cx - h * 0.4f, cy - h * 0.75f, cx + h * 0.4f, cy + h * 0.15f), 180f, 180f, false, w) }
            "bug" -> { c.drawOval(RectF(cx - h * 0.45f, cy - h * 0.55f, cx + h * 0.45f, cy + h * 0.75f), fl); for (i in -1..1) { c.drawLine(cx - h * 0.45f, cy + i * h * 0.3f + h * 0.1f, cx - h * 0.85f, cy + i * h * 0.4f + h * 0.1f, w); c.drawLine(cx + h * 0.45f, cy + i * h * 0.3f + h * 0.1f, cx + h * 0.85f, cy + i * h * 0.4f + h * 0.1f, w) } }
            else -> { val p = Path(); for (i in 0 until 10) { val a = -Math.PI / 2 + i * Math.PI / 5; val rr = if (i % 2 == 0) h * 0.85f else h * 0.38f; val x = cx + (rr * cos(a)).toFloat(); val y = cy + (rr * sin(a)).toFloat(); if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }; p.close(); c.drawPath(p, fl) }
        }
    }
}

/** Circle avatar for keyword cards: the face from a still, with headroom. */
object ProAvatar {
    fun crop(still: Bitmap?, face: NBox?): Bitmap? {
        still ?: return null
        val f = face ?: NBox(0.3f, 0.2f, 0.7f, 0.45f)
        val cx = f.cx * still.width; val cy = f.cy * still.height
        val side = (maxOf(f.r - f.l, (f.b - f.t) * still.height / still.width) * still.width * 1.9f).toInt().coerceIn(32, minOf(still.width, still.height))
        val l = (cx - side / 2).toInt().coerceIn(0, still.width - side); val t = (cy - side / 2).toInt().coerceIn(0, still.height - side)
        return Bitmap.createBitmap(still, l, t, side, side)
    }
}
