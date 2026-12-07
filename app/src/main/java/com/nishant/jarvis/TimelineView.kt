package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** v1.12 Studio timeline data (pure Kotlin): clips on the video lane + every other lane's items, in EDIT time. */
data class TClip(val index: Int, val src: Span, val s: Long, val e: Long)
data class TItem(val lane: Int, val index: Int, val s: Long, val e: Long, val label: String, val color: Int, val key: String)
data class TSel(val lane: Int, val index: Int)

class TimelineModel(val edl: ProEdl, splits: List<Long> = emptyList(), val srcDb: FloatArray? = null) {
    companion object {
        const val VIDEO = 0; const val CAPS = 1; const val OVER = 2; const val MUSIC = 3; const val SFX = 4
        val LANES = listOf("🎬", "💬", "✨", "🎵", "🔊")
        val LANE_NAMES = listOf("Video", "Captions", "Text / B-roll / Stickers", "Music", "Sound FX")
    }
    val map = edl.map
    val duration: Long get() = edl.outMs
    val clips: List<TClip>
    val caps: List<TItem>
    val over: List<TItem>
    val sfx: List<TItem>
    val music: TItem?

    init {
        val cl = ArrayList<TClip>()
        val sp = splits.sorted()
        for (k in edl.keep) {
            var a = k.s
            for (x in sp) if (x > a + 150 && x < k.e - 150) { cl.add(TClip(cl.size, Span(a, x), map.toOut(a), map.toOut(x))); a = x }
            cl.add(TClip(cl.size, Span(a, k.e), map.toOut(a), map.toOut(k.e)))
        }
        clips = cl
        caps = edl.pages.mapIndexed { i, p -> TItem(CAPS, i, p.s, p.e, p.words.joinToString(" ") { it.text }, 0xFF0E4552.toInt(), Studio.pageKey(map, p).toString()) }
        val ov = ArrayList<TItem>()
        edl.hook?.let { ov.add(TItem(OVER, ov.size, it.s, it.e, "⚡ " + it.text, 0xFFFA963D.toInt(), "hook")) }
        edl.cards.forEach { ov.add(TItem(OVER, ov.size, it.t, it.t + it.dur, "▣ " + it.text, 0xFF6A3DF0.toInt(), Studio.cardKey(map, it))) }
        edl.broll.forEach { ov.add(TItem(OVER, ov.size, it.t, it.t + it.dur, "🎞 " + it.query, 0xFF1B8A97.toInt(), Studio.brollKey(map, it))) }
        edl.stickers.forEach { ov.add(TItem(OVER, ov.size, it.t, it.t + it.dur, "★ " + it.icon, 0xFFFFB300.toInt(), Studio.stickerKey(map, it))) }
        edl.layers.forEach { ov.add(if (V148Project.isV2Layer(it)) TItem(OVER, ov.size, it.t, it.t + it.dur, "</> " + it.text, 0xFF2E7D32.toInt(), V148Project.layerKey(map, it))   // v1.48 Auto Edit v2 code / CTA card
            else TItem(OVER, ov.size, it.t, it.t + it.dur, (if (it.emoji) "" else "T ") + it.text, 0xFFE91E8C.toInt(), "layer:" + it.id)) }
        edl.punches.forEach { ov.add(TItem(OVER, ov.size, it, it + 450, "🔍", 0xFF5C6BC0.toInt(), V148Project.zoomKey(map, it))) }   // v1.48 zoom beats: tap → on/off
        edl.endCard?.let { ov.add(TItem(OVER, ov.size, it.s, it.e, "🔔 Subscribe " + it.handle, 0xFFFF3B30.toInt(), "end")) }
        over = ov
        sfx = edl.sfx.mapIndexed { i, c -> TItem(SFX, i, c.t, c.t + 260, c.name, 0xFF3DDC97.toInt(), Studio.sfxKey(map, c)) }
        music = edl.opt.music?.let { TItem(MUSIC, 0, 0, edl.outMs, "♪ " + it.removePrefix("loop_").substringAfterLast('/'), 0xFF04717F.toInt(), "music") }
    }

    fun items(lane: Int): List<TItem> = when (lane) { CAPS -> caps; OVER -> over; SFX -> sfx; MUSIC -> listOfNotNull(music); else -> clips.map { TItem(VIDEO, it.index, it.s, it.e, "", 0, "clip") } }
    fun clipAt(t: Long): TClip? = clips.firstOrNull { t >= it.s && t < it.e } ?: clips.lastOrNull()?.takeIf { t >= it.e }
    fun hit(lane: Int, t: Long, slopMs: Long): TItem? {
        val l = items(lane)
        return l.firstOrNull { t >= it.s && t < it.e } ?: l.filter { abs(t - it.s) < slopMs || abs(t - it.e) < slopMs }.minByOrNull { abs(t - (it.s + it.e) / 2) }
    }
    /** Voice level (dB) heard at edit time [t]. */
    fun dbAt(t: Long): Float { val d = srcDb ?: return -60f; if (d.isEmpty()) return -60f; val src = map.toSrc(t); return d[(src / 20).toInt().coerceIn(0, d.size - 1)] }
}

/**
 * v1.12 Studio multi-track timeline (CapCut-style): fixed centre playhead, drag to scrub, fling, pinch to zoom,
 * filmstrip + voice waveform, caption / overlay / music / SFX lanes, tap to select, trim handles on the selected clip.
 */
class TimelineView(ctx: Context) : View(ctx) {
    interface Listener {
        fun onScrub(t: Long, fromUser: Boolean)
        fun onSelect(sel: TSel?)
        fun onTrim(clip: TClip, start: Boolean, deltaMs: Long)
    }
    var listener: Listener? = null
    var model: TimelineModel? = null; set(v) { field = v; invalidate() }
    var thumbs: ((Long) -> Bitmap?)? = null
    var selected: TSel? = null; set(v) { field = v; invalidate() }
    var playhead: Long = 0; private set
    var pxPerMs = 0.12f; private set

    private val d = resources.displayMetrics.density
    private val gutter = 40 * d
    private val rulerH = 22 * d
    private var laneH = floatArrayOf(58 * d, 30 * d, 30 * d, 24 * d, 24 * d)
    /** v1.48 Edit Studio: slimmer lanes so the 9:16 preview gets the room (same lanes, same touch logic). */
    fun compact() { laneH = floatArrayOf(48 * d, 28 * d, 28 * d, 20 * d, 20 * d); requestLayout() }
    private val gap = 5 * d
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 11 * d; isFakeBoldText = true }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = UiKit.DIM; textSize = 9.5f * d }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d }
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1 * d; color = 0x55FFFFFF; pathEffect = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f) }
    private val scroller = OverScroller(ctx)
    private var trimClip: TClip? = null; private var trimStart = false; private var trimDx = 0f

    fun laneTop(lane: Int): Float { var y = rulerH + gap; for (i in 0 until lane) y += laneH[i] + gap; return y }
    fun totalHeight(): Float = laneTop(laneH.size)
    private fun cx() = gutter + (width - gutter) / 2f
    fun xOf(t: Long) = cx() + (t - playhead) * pxPerMs
    fun tOf(x: Float) = (playhead + (x - cx()) / pxPerMs).toLong()

    fun setPlayhead(t: Long, fromUser: Boolean = false) {
        val m = model ?: return
        playhead = t.coerceIn(0, m.duration)
        invalidate(); if (fromUser) listener?.onScrub(playhead, true)
    }
    fun zoom(f: Float) { pxPerMs = (pxPerMs * f).coerceIn(0.012f, 1.2f); invalidate() }
    fun fitAll() { val m = model ?: return; if (width > 0) pxPerMs = ((width - gutter) * 0.9f / max(1L, m.duration)).coerceIn(0.012f, 1.2f); invalidate() }

    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(MeasureSpec.getSize(w), (totalHeight() + 6 * d).toInt()) }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF061A20.toInt())
        val m = model ?: run { text.color = UiKit.DIM; c.drawText("Auto Edit dabao — Friday timeline bhar degi", gutter + 12 * d, height / 2f, text); text.color = Color.WHITE; return }
        // ruler
        val step = listOf(250L, 500L, 1000L, 2000L, 5000L, 10000L, 30000L).first { it * pxPerMs >= 54 * d }
        var t0 = (tOf(gutter) / step) * step
        fill.color = 0xFF0A2A31.toInt(); c.drawRect(gutter, 0f, width.toFloat(), rulerH, fill)
        while (true) {
            val x = xOf(t0); if (x > width) break
            if (x >= gutter && t0 >= 0 && t0 <= m.duration) {
                fill.color = 0x66FFFFFF; c.drawRect(x, rulerH - 7 * d, x + d, rulerH, fill)
                c.drawText(fmt(t0), x + 3 * d, rulerH - 9 * d, small)
            }
            t0 += step
        }
        val left = xOf(0); val right = xOf(m.duration)
        for (lane in 0 until 5) {
            val top = laneTop(lane); val bot = top + laneH[lane]
            fill.color = 0xFF08242B.toInt(); c.drawRect(max(gutter, left), top, min(width.toFloat(), right), bot, fill)
            when (lane) {
                TimelineModel.VIDEO -> drawVideo(c, m, top, bot)
                TimelineModel.MUSIC -> drawMusic(c, m, top, bot)
                else -> for (it in m.items(lane)) drawItem(c, it, top, bot, lane == TimelineModel.SFX)
            }
        }
        // gutter (lane icons) on top of scrolled content
        fill.color = 0xFF051B21.toInt(); c.drawRect(0f, 0f, gutter, height.toFloat(), fill)
        val ic = Paint(text).apply { textSize = 16 * d; textAlign = Paint.Align.CENTER }
        for (lane in 0 until 5) { val top = laneTop(lane); c.drawText(TimelineModel.LANES[lane], gutter / 2, top + laneH[lane] / 2 + 6 * d, ic) }
        // playhead
        val x = cx()
        fill.color = Color.WHITE; c.drawRect(x - d, 0f, x + d, height.toFloat(), fill)
        c.drawCircle(x, 4 * d, 5 * d, fill)
    }

    private fun drawVideo(c: Canvas, m: TimelineModel, top: Float, bot: Float) {
        val h = bot - top
        for (cl in m.clips) {
            val l = xOf(cl.s); var r = xOf(cl.e)
            if (trimClip?.index == cl.index) { if (trimStart) { /* ghost */ } else r += trimDx }
            if (r < gutter || l > width) continue
            val rect = RectF(l + d, top, r - d, bot)
            fill.color = 0xFF0E4552.toInt(); c.drawRoundRect(rect, 6 * d, 6 * d, fill)
            // filmstrip: one thumb per tile width
            val tw = h * 9f / 16f
            c.save(); c.clipRect(RectF(max(rect.left, gutter), rect.top, rect.right, rect.bottom))
            var x = rect.left
            while (x < rect.right) {
                if (x + tw >= gutter && x <= width) {
                    val t = tOf(x + tw / 2).coerceIn(cl.s, max(cl.s, cl.e - 1))
                    val bmp = thumbs?.invoke(m.map.toSrc(t))
                    if (bmp != null) c.drawBitmap(bmp, null, RectF(x, top, x + tw, bot), fill) else { fill.color = 0xFF12505C.toInt(); c.drawRect(x + d, top + d, x + tw - d, bot - d, fill) }
                }
                x += tw
            }
            // voice waveform along the bottom
            fill.color = 0xAA3DDC97.toInt()
            var wx = max(rect.left, gutter)
            val base = bot - 2 * d
            while (wx < min(rect.right, width.toFloat())) {
                val db = m.dbAt(tOf(wx))
                val a = ((db + 50f) / 50f).coerceIn(0f, 1f) * h * 0.38f
                c.drawRect(wx, base - a, wx + 1.6f * d, base, fill)
                wx += 2.6f * d
            }
            c.restore()
            val sel = selected?.lane == TimelineModel.VIDEO && selected?.index == cl.index
            line.color = if (sel) UiKit.ACCENT else 0x66000000; line.strokeWidth = (if (sel) 2.5f else 1f) * d
            c.drawRoundRect(rect, 6 * d, 6 * d, line)
            if (sel) {
                fill.color = UiKit.ACCENT
                c.drawRoundRect(RectF(rect.left - 7 * d, top, rect.left + 3 * d, bot), 3 * d, 3 * d, fill)
                c.drawRoundRect(RectF(rect.right - 3 * d, top, rect.right + 7 * d, bot), 3 * d, 3 * d, fill)
                fill.color = UiKit.ON_ACCENT
                c.drawRect(rect.left - 3 * d, top + h * 0.35f, rect.left - d, bot - h * 0.35f, fill)
                c.drawRect(rect.right + d, top + h * 0.35f, rect.right + 3 * d, bot - h * 0.35f, fill)
                c.drawText("${fmt(cl.e - cl.s)}", rect.left + 6 * d, top + 13 * d, text)
            }
        }
        // join markers (cuts FRIDAY made)
        for (i in 1 until m.edl.keep.size) { val x = xOf(m.map.segStartOut(i)); if (x in gutter..width.toFloat()) { fill.color = 0xFFFA963D.toInt(); c.drawRect(x - d, top - 3 * d, x + d, top + 4 * d, fill) } }
    }

    private fun drawMusic(c: Canvas, m: TimelineModel, top: Float, bot: Float) {
        val it = m.music ?: run { c.drawText("Music off", max(gutter, xOf(0)) + 8 * d, top + (bot - top) / 2 + 4 * d, small); return }
        val rect = RectF(max(gutter, xOf(it.s)) + d, top, min(width.toFloat(), xOf(it.e)) - d, bot)
        fill.color = 0xFF07434C.toInt(); c.drawRoundRect(rect, 5 * d, 5 * d, fill)
        // duck envelope: low while he talks
        fill.color = 0xFF1B8A97.toInt()
        var x = rect.left
        while (x < rect.right) { val talk = m.dbAt(tOf(x)) > -32f; val hh = (bot - top) * (if (talk) 0.3f else 0.75f); c.drawRect(x, bot - hh, x + 2 * d, bot, fill); x += 3 * d }
        c.drawText(it.label, rect.left + 6 * d, top + 15 * d, text)
        if (selected?.lane == TimelineModel.MUSIC) { line.color = UiKit.ACCENT; line.strokeWidth = 2.5f * d; c.drawRoundRect(rect, 5 * d, 5 * d, line) }
    }

    private fun drawItem(c: Canvas, it: TItem, top: Float, bot: Float, dot: Boolean) {
        val l = xOf(it.s); val r = if (dot) l + 54 * d else xOf(it.e)
        if (r < gutter || l > width) return
        val rect = RectF(l + d, top + if (dot) 3 * d else 0f, max(l + 8 * d, r - d), bot - if (dot) 3 * d else 0f)
        fill.color = it.color; c.drawRoundRect(rect, 5 * d, 5 * d, fill)
        c.save(); c.clipRect(rect)
        c.drawText(it.label, rect.left + 5 * d, rect.centerY() + 4 * d, text)
        c.restore()
        if (selected?.lane == it.lane && selected?.index == it.index) { line.color = UiKit.ACCENT; line.strokeWidth = 2.5f * d; c.drawRoundRect(rect, 5 * d, 5 * d, line) }
    }

    private fun fmt(ms: Long): String = if (ms < 60_000) "%.1fs".format(java.util.Locale.US, ms / 1000f) else "%d:%04.1f".format(java.util.Locale.US, ms / 60000, (ms % 60000) / 1000f)

    // ------------------------------------------------------------------ gestures
    private fun laneAt(y: Float): Int { for (i in 0 until 5) { val t = laneTop(i); if (y >= t - gap / 2 && y < t + laneH[i] + gap / 2) return i }; return -1 }

    private val scale = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(det: ScaleGestureDetector): Boolean { zoom(det.scaleFactor); return true }
    })
    private val gest = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            val m = model ?: return true
            val sel = selected
            if (sel != null && sel.lane == TimelineModel.VIDEO && laneAt(e.y) == 0) {
                val cl = m.clips.getOrNull(sel.index)
                if (cl != null) {
                    if (abs(e.x - xOf(cl.s)) < 18 * d) { trimClip = cl; trimStart = true; trimDx = 0f }
                    else if (abs(e.x - xOf(cl.e)) < 18 * d) { trimClip = cl; trimStart = false; trimDx = 0f }
                }
            }
            return true
        }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scale.isInProgress) return true
            if (trimClip != null) { trimDx -= dx; invalidate(); return true }
            setPlayhead(playhead + (dx / pxPerMs).toLong(), true); return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (trimClip != null) return true
            val m = model ?: return true
            scroller.fling((playhead * pxPerMs).toInt(), 0, (-vx).toInt(), 0, 0, (m.duration * pxPerMs).toInt(), 0, 0)
            postInvalidateOnAnimation(); return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val m = model ?: return true
            val lane = laneAt(e.y)
            if (lane < 0 || e.x < gutter) { selected = null; listener?.onSelect(null); return true }
            val t = tOf(e.x)
            val it = m.hit(lane, t, (12 * d / pxPerMs).toLong())
            val s = it?.let { TSel(lane, it.index) }
            selected = if (s == selected) null else s
            listener?.onSelect(selected)
            return true
        }
    })

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) { setPlayhead((scroller.currX / pxPerMs).toLong(), true); postInvalidateOnAnimation() }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        scale.onTouchEvent(e)
        gest.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            val cl = trimClip
            if (cl != null) {
                val delta = (trimDx / pxPerMs).toLong()
                trimClip = null; trimDx = 0f; invalidate()
                if (abs(delta) > 60) listener?.onTrim(cl, trimStart, delta)
            }
        }
        return true
    }
}
