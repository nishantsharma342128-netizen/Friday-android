package com.nishant.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What is selected on the v1.65 timeline. */
data class TlSel(val kind: String, val id: Int) { companion object { const val CLIP = "clip"; const val ITEM = "item"; const val AUDIO = "audio" } }

/** Pure geometry of the timeline rows (tests + the view): which row an item sits on, and hit-testing in timeline ms. */
object TlLayout {
    const val ROWS = 5
    val NAMES = listOf("🎬 Video", "T Text", "😀 Sticker", "✨ Smart", "🎵 Audio")
    fun row(i: TlItem) = TlItem.track(i.kind)
    data class Block(val sel: TlSel, val row: Int, val s: Long, val e: Long, val label: String, val color: Int)
    fun blocks(p: TlProject): List<Block> {
        val out = ArrayList<Block>()
        var t = 0L
        p.clips.forEachIndexed { k, c -> out.add(Block(TlSel(TlSel.CLIP, c.id), 0, t, t + c.len, "${k + 1}" + (if (c.speed != 1f) " ${c.speed}x" else "") + (if (c.mute) " 🔇" else "") + (if (c.filter != "none") " ${c.filter}" else ""), 0xFF04717F.toInt())); t += c.len }
        for (i in p.items) out.add(Block(TlSel(TlSel.ITEM, i.id), row(i), i.t, i.t + i.dur, label(i), color(i)))
        for (a in p.audio) out.add(Block(TlSel(TlSel.AUDIO, a.id), 4, a.t, a.t + a.dur, (if (a.kind == "voice") "🎤 " else "♪ ") + a.label, 0xFF3DDC97.toInt()))
        return out
    }
    fun label(i: TlItem) = when (i.kind) { TlItem.TITLE -> "3D " + i.text; TlItem.CODE -> "</> " + i.title.ifBlank { i.lang }; TlItem.STRIP -> "▬ " + i.text; TlItem.ZOOM -> "🔍"; TlItem.BROLL -> "🎞 B-roll"; else -> i.text }
    fun color(i: TlItem) = when (i.kind) { TlItem.TEXT -> 0xFFE91E8C.toInt(); TlItem.STICKER -> 0xFFFFB300.toInt(); TlItem.ZOOM -> 0xFF5C6BC0.toInt(); TlItem.TITLE -> 0xFFFA963D.toInt(); TlItem.CODE -> 0xFF2E7D32.toInt(); TlItem.BROLL -> 0xFF1B8A97.toInt(); else -> 0xFF6A3DF0.toInt() }
    fun hit(p: TlProject, row: Int, t: Long, slop: Long): Block? {
        val l = blocks(p).filter { it.row == row }
        return l.firstOrNull { t >= it.s && t < it.e } ?: l.filter { abs(t - it.s) < slop || abs(t - it.e) < slop }.minByOrNull { abs(t - (it.s + it.e) / 2) }
    }
}

/**
 * v1.65 timeline (CapCut style): fixed centre playhead, drag to scrub, pinch to zoom, time ruler, 5 rows (video clips, text,
 * stickers, smart layers, audio). Tap = select; drag a selected block = move; its edge handles = trim; long-press a clip = drag
 * to reorder. Big touch targets (rows 52 dp, handles 22 dp). Edits are reported on finger-up (one undo step each).
 */
class V165TrackView(ctx: Context) : View(ctx) {
    interface Listener {
        fun onScrub(t: Long)
        fun onSelect(sel: TlSel?)
        fun onMoveItem(sel: TlSel, newStart: Long)
        fun onTrim(sel: TlSel, startEdge: Boolean, deltaMs: Long)
        fun onReorder(from: Int, to: Int)
    }
    var listener: Listener? = null
    /** clip thumbnail (filmstrip tiles); null until loaded */
    var thumb: ((TlClip) -> android.graphics.Bitmap?)? = null
    var project: TlProject = TlProject(); set(v) { field = v; invalidate() }
    var selected: TlSel? = null; set(v) { field = v; invalidate() }
    var playhead = 0L; private set
    var pxPerMs = 0.10f; private set
    private val d = resources.displayMetrics.density
    private val ruler = 26 * d; private val rowH = 52 * d; private val gap = 6 * d; private val gutter = 0f; private val handle = 22 * d
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13 * d; isFakeBoldText = true }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = UiKit.DIM; textSize = 11 * d }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; color = Color.WHITE }

    fun rowTop(r: Int) = ruler + gap + r * (rowH + gap)
    private fun cx() = width / 2f
    fun xOf(t: Long) = cx() + (t - playhead) * pxPerMs
    fun tOf(x: Float) = (playhead + (x - cx()) / pxPerMs).toLong()
    fun setPlayhead(t: Long) { playhead = t.coerceIn(0, max(0L, project.duration)); invalidate() }
    fun zoom(f: Float) { pxPerMs = (pxPerMs * f).coerceIn(0.01f, 1.5f); invalidate() }

    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(MeasureSpec.getSize(w), (rowTop(TlLayout.ROWS) + 4 * d).toInt()) }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF061A20.toInt())
        val p = project
        // ruler
        val step = listOf(250L, 500L, 1000L, 2000L, 5000L, 10000L, 30000L).first { it * pxPerMs >= 60 * d }
        fill.color = 0xFF0A2A31.toInt(); c.drawRect(0f, 0f, width.toFloat(), ruler, fill)
        var t0 = max(0L, (tOf(0f) / step) * step)
        while (true) { val x = xOf(t0); if (x > width || t0 > p.duration) break; fill.color = 0x88FFFFFF.toInt(); c.drawRect(x, ruler - 8 * d, x + d, ruler, fill)
            if (x + 40 * d < cx() || x > cx() + 60 * d) c.drawText(fmt(t0), x + 3 * d, ruler - 10 * d, small); t0 += step }
        for (r in 0 until TlLayout.ROWS) {
            val top = rowTop(r)
            fill.color = 0xFF08242B.toInt(); c.drawRect(max(0f, xOf(0)), top, min(width.toFloat(), xOf(p.duration)), top + rowH, fill)
            if (p.duration == 0L || r > 0 && TlLayout.blocks(p).none { it.row == r }) c.drawText(TlLayout.NAMES[r], 8 * d, top + rowH / 2 + 5 * d, small)
        }
        for (b in TlLayout.blocks(p)) {
            val top = rowTop(b.row) + 3 * d; val bot = top + rowH - 6 * d
            val l = xOf(b.s) + (if (b.row == 0) d else 0f); val rr = xOf(b.e) - (if (b.row == 0) d else 0f)
            if (rr < 0 || l > width) continue
            val rect = RectF(l, top, max(l + 6 * d, rr), bot)
            fill.color = b.color; c.drawRoundRect(rect, 8 * d, 8 * d, fill)
            if (b.row == 0) project.clips.firstOrNull { it.id == b.sel.id }?.let { cl -> thumb?.invoke(cl)?.let { bm ->      // filmstrip
                c.save(); c.clipRect(rect); val th = rect.height(); val tw = th * bm.width / bm.height.coerceAtLeast(1)
                var x = rect.left; while (x < rect.right) { c.drawBitmap(bm, null, RectF(x, rect.top, x + tw, rect.bottom), null); x += tw }
                fill.color = 0x55000000; c.drawRect(rect, fill); c.restore() } }
            c.save(); c.clipRect(rect); c.drawText(b.label, rect.left + 8 * d, rect.centerY() + 5 * d, txt); c.restore()
            if (b.sel == selected) {
                c.drawRoundRect(rect, 8 * d, 8 * d, stroke)
                fill.color = Color.WHITE
                c.drawRoundRect(RectF(rect.left - handle / 2, top, rect.left + handle / 2 - 6 * d, bot), 4 * d, 4 * d, fill)
                c.drawRoundRect(RectF(rect.right - handle / 2 + 6 * d, top, rect.right + handle / 2, bot), 4 * d, 4 * d, fill)
            }
        }
        // transitions markers between clips
        var tt = 0L
        for ((k, cl) in p.clips.withIndex()) { tt += cl.len; if (k < p.clips.size - 1 && cl.trans != "none") { val x = xOf(tt); fill.color = UiKit.ACCENT; c.drawCircle(x, rowTop(0) + rowH / 2, 9 * d, fill) } }
        // reorder ghost
        dragClip?.let { (i, x) -> fill.color = 0x99FFFFFF.toInt(); c.drawRect(x - 3 * d, rowTop(0), x + 3 * d, rowTop(0) + rowH, fill); c.drawText("${i + 1}", x + 6 * d, rowTop(0) + 18 * d, txt) }
        // playhead
        fill.color = Color.WHITE; c.drawRect(cx() - 1.5f * d, 0f, cx() + 1.5f * d, height.toFloat(), fill)
        c.drawText(fmt(playhead), cx() + 6 * d, ruler - 10 * d, txt)
    }

    // ------------------------------------------------------------------ touch
    private enum class Mode { NONE, SCRUB, MOVE, TRIM_L, TRIM_R, REORDER }
    private var mode = Mode.NONE; private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var startPlay = 0L; private var moved = false
    private var target: TlLayout.Block? = null
    private var dragClip: Pair<Int, Float>? = null
    private val longPress = Runnable { val b = target; if (b != null && b.row == 0 && !moved) { mode = Mode.REORDER; dragClip = project.clips.indexOfFirst { it.id == b.sel.id } to downX; performHapticFeedback(0); invalidate() } }
    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() { override fun onScale(det: ScaleGestureDetector): Boolean { zoom(det.scaleFactor); return true } })

    private fun rowAt(y: Float): Int { for (r in 0 until TlLayout.ROWS) if (y >= rowTop(r) && y < rowTop(r) + rowH + gap) return r; return -1 }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        if (scaler.isInProgress || e.pointerCount > 1) { mode = Mode.NONE; removeCallbacks(longPress); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = e.x; downY = e.y; lastX = e.x; startPlay = playhead; moved = false
                val r = rowAt(e.y); val t = tOf(e.x)
                target = if (r >= 0) TlLayout.hit(project, r, t, (12 * d / pxPerMs).toLong()) else null
                val sel = selected; val b = target
                mode = Mode.SCRUB
                if (b != null && sel == b.sel) {
                    val l = xOf(b.s); val rr = xOf(b.e)
                    mode = when { abs(e.x - l) < handle -> Mode.TRIM_L; abs(e.x - rr) < handle -> Mode.TRIM_R; b.row != 0 -> Mode.MOVE; else -> Mode.SCRUB }
                }
                if (b != null && b.row == 0) postDelayed(longPress, 450)
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(e.x - downX) > 8 * d || abs(e.y - downY) > 8 * d) { if (!moved) removeCallbacks(longPress); moved = true }
                when (mode) {
                    Mode.SCRUB -> { playhead = (startPlay - ((e.x - downX) / pxPerMs).toLong()).coerceIn(0, project.duration); listener?.onScrub(playhead) }
                    Mode.REORDER -> dragClip = dragClip?.copy(second = e.x)
                    else -> {}
                }
                lastX = e.x; invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                val b = target; val dms = ((e.x - downX) / pxPerMs).toLong()
                when {
                    mode == Mode.REORDER && b != null -> { val from = dragClip?.first ?: -1; dragClip = null; if (from >= 0) listener?.onReorder(from, project.clipAt(tOf(e.x)).coerceAtLeast(0)) }
                    mode == Mode.MOVE && b != null && moved -> listener?.onMoveItem(b.sel, b.s + dms)
                    (mode == Mode.TRIM_L || mode == Mode.TRIM_R) && b != null && moved -> listener?.onTrim(b.sel, mode == Mode.TRIM_L, dms)
                    !moved && e.actionMasked == MotionEvent.ACTION_UP -> { selected = if (b?.sel == selected) null else b?.sel; listener?.onSelect(selected) }
                }
                mode = Mode.NONE; invalidate()
            }
        }
        return true
    }
    companion object { fun fmt(ms: Long) = "%d:%04.1f".format(java.util.Locale.US, ms / 60000, (ms % 60000) / 1000.0) }
}
