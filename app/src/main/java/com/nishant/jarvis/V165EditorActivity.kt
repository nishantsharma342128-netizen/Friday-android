package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * v1.65 🎛️ Timeline editor — THE manual editor (Video Hub "Timeline", Smart Edit result "Timeline mein kholo", voice "timeline
 * kholo / editor kholo"). Preview on top (ExoPlayer + the SAME ProPainter the export uses, so text / stickers / 3D titles / code /
 * strips / captions look exactly like the saved video), the timeline below, one row of big Hinglish tools that change with the
 * selection. Every change = one undo step + autosave (resume later). Export = [V165Run.export] → the one EditRunner render.
 */
class V165EditorActivity : Activity(), V165TrackView.Listener {
    companion object {
        const val EXTRA_FROM_SMART = "from_smart"
        const val REQ_CLIP = 6501; const val REQ_MUSIC = 6502
    }
    lateinit var hist: TlHistory; private set
    val project: TlProject get() = hist.now
    lateinit var track: V165TrackView; private set
    private lateinit var tools: LinearLayout
    private lateinit var timeLbl: TextView
    private lateinit var previewBox: FrameLayout
    private lateinit var texture: TextureView
    private lateinit var photo: PhotoView
    private lateinit var overlay: OverlayView
    private lateinit var playBtn: TextView
    private lateinit var undoBtn: TextView; private lateinit var redoBtn: TextView
    private var player: ExoPlayer? = null
    private var playing = false
    private var sel: TlSel? = null
    private var recorder: MediaRecorder? = null; private var recFile: File? = null; private var recAt = 0L
    private val fonts by lazy { ProEngine.fonts(this) }
    private var painter: ProPainter? = null
    private var painterFor: TlProject? = null

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        val start = (if (intent.getBooleanExtra(EXTRA_FROM_SMART, false)) V165Run.loadSmart(this) else null) ?: V165Run.load(this) ?: TlProject(name = "Mera project")
        hist = TlHistory(start)
        buildUi()
        reloadPlayer()
        refresh()
    }

    override fun onPause() { super.onPause(); pause(); V165Run.save(this, project) }
    override fun onDestroy() { super.onDestroy(); player?.release(); player = null; try { recorder?.release() } catch (_: Exception) {} }

    // ------------------------------------------------------------------ UI
    private fun pill(s: String, primary: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 15f; setTextColor(if (primary) UiKit.ON_ACCENT else UiKit.TEXT); gravity = Gravity.CENTER; paint.isFakeBoldText = true
        setPadding(dp(14), 0, dp(14), 0); minHeight = dp(48); minWidth = dp(48)
        background = UiKit.bg(context, if (primary) UiKit.ACCENT else UiKit.SURFACE2, 14); isClickable = true; contentDescription = s
        setOnClickListener { onClick() }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(UiKit.BG) }
        setContentView(root); Perms.applyInsets(root)
        // top bar: back · title · undo · redo · export
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(6)) }
        bar.addView(pill("←") { finish() })
        bar.addView(UiKit.text(this, "🎛️ Timeline", 18f, black = true).apply { setPadding(dp(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        undoBtn = pill("↶") { if (hist.undo()) committed() }; redoBtn = pill("↷") { if (hist.redo()) committed() }
        bar.addView(undoBtn, LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(6) })
        bar.addView(redoBtn, LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(6) })
        bar.addView(pill("Export ⬆", primary = true) { exportNow() }, LinearLayout.LayoutParams(-2, dp(48)))
        root.addView(bar)
        // preview
        previewBox = object : FrameLayout(this) {      // 9:16 (or 16:9) box, as big as the space allows
            override fun onMeasure(wm: Int, hm: Int) {
                val W = MeasureSpec.getSize(wm); val H = MeasureSpec.getSize(hm); val ar = if (project.aspect == "16:9") 16f / 9f else 9f / 16f
                var w = W; var h = (W / ar).toInt(); if (H in 1 until h) { h = H; w = (H * ar).toInt() }
                super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            }
        }.apply { setBackgroundColor(0xFF000000.toInt()) }
        texture = TextureView(this); photo = PhotoView().apply { visibility = View.GONE }
        overlay = OverlayView()
        previewBox.addView(texture, FrameLayout.LayoutParams(-1, -1)); previewBox.addView(photo, FrameLayout.LayoutParams(-1, -1)); previewBox.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        val pw = FrameLayout(this); pw.addView(previewBox, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        root.addView(pw, LinearLayout.LayoutParams(-1, 0, 1f))
        // transport
        val tr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(4), dp(10), dp(4)) }
        playBtn = pill("▶") { if (playing) pause() else play() }
        tr.addView(playBtn, LinearLayout.LayoutParams(dp(64), dp(48)))
        timeLbl = UiKit.text(this, "0:00.0 / 0:00.0", 15f).apply { setPadding(dp(12), 0, 0, 0) }
        tr.addView(timeLbl, LinearLayout.LayoutParams(0, -2, 1f))
        tr.addView(pill("−") { track.zoom(0.7f) }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(6) })
        tr.addView(pill("+") { track.zoom(1.4f) }, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(tr)
        track = V165TrackView(this).apply { listener = this@V165EditorActivity; thumb = { c -> thumbOf(c) } }
        root.addView(track, LinearLayout.LayoutParams(-1, -2))
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(8), dp(8), dp(10)) }
        hs.addView(tools); root.addView(hs)
    }


    private fun tool(row: LinearLayout, s: String, f: () -> Unit) { row.addView(pill(s, onClick = f), LinearLayout.LayoutParams(-2, dp(52)).apply { marginEnd = dp(8) }) }

    /** The tool row for the current selection (nothing / a clip / a text-sticker-smart item / an audio item). */
    fun refreshTools() {
        tools.removeAllViews()
        val p = project; val s = sel
        val clip = if (s?.kind == TlSel.CLIP) p.clips.firstOrNull { it.id == s.id } else null
        val item = if (s?.kind == TlSel.ITEM) p.items.firstOrNull { it.id == s.id } else null
        val au = if (s?.kind == TlSel.AUDIO) p.audio.firstOrNull { it.id == s.id } else null
        when {
            clip != null -> {
                tool(tools, "✂️ Split") { change { TlOps.split(it, track.playhead) } }
                tool(tools, "🗑 Delete") { change { TlOps.deleteClip(it, clip.id) }; select(null) }
                tool(tools, "⧉ Copy") { change { TlOps.duplicateClip(it, clip.id) } }
                tool(tools, "⏩ Speed ${clip.speed}x") { choose("Speed", listOf("0.5x", "0.75x", "1x", "1.25x", "1.5x", "2x")) { v -> change { TlOps.speed(it, clip.id, v.removeSuffix("x").toFloat()) } } }
                tool(tools, "🔊 Volume") { slider("Volume", (clip.volume * 100).toInt(), 200) { v -> change { TlOps.volume(it, clip.id, v / 100f) } } }
                tool(tools, if (clip.mute) "🔈 Unmute" else "🔇 Mute") { change { TlOps.mute(it, clip.id, !clip.mute) } }
                tool(tools, if (clip.fit == "fit") "⬜ Crop 9:16" else "⬛ Fit") { change { TlOps.fit(it, clip.id, if (clip.fit == "fit") "crop" else "fit") } }
                tool(tools, "⟳ Rotate") { change { TlOps.rotate(it, clip.id) } }
                tool(tools, "🎨 Filter") { choose("Filter", V165.FILTERS) { v -> change { TlOps.filter(it, clip.id, v) } } }
                tool(tools, if (clip.kenBurns) "🔍 Zoom off" else "🔍 Ken-Burns") { change { TlOps.kenBurns(it, clip.id, !clip.kenBurns) } }
                if (p.clips.lastOrNull()?.id != clip.id) tool(tools, "✨ Transition: ${clip.trans}") { choose("Agli clip tak transition", V165.TRANSITIONS) { v -> change { TlOps.transition(it, clip.id, v) } } }
            }
            item != null -> {
                if (item.kind != TlItem.ZOOM && item.kind != TlItem.BROLL) tool(tools, "✏️ Text") { edit(if (item.kind == TlItem.CODE) item.code else item.text) { v -> change { q -> TlOps.item(q, item.id) { if (it.kind == TlItem.CODE) it.copy(code = v) else it.copy(text = v) } } } }
                if (item.kind == TlItem.TEXT) {
                    tool(tools, "🔤 Font") { choose("Font", V165.FONTS) { v -> change { q -> TlOps.item(q, item.id) { it.copy(font = v) } } } }
                    tool(tools, "🎨 Colour") { palette { c -> change { q -> TlOps.item(q, item.id) { it.copy(color = c) } } } }
                    tool(tools, if (item.stroke) "◯ Outline off" else "◯ Outline") { change { q -> TlOps.item(q, item.id) { it.copy(stroke = !it.stroke) } } }
                    tool(tools, if (item.shadow) "▣ Shadow off" else "▣ Shadow") { change { q -> TlOps.item(q, item.id) { it.copy(shadow = !it.shadow) } } }
                    tool(tools, "▶ In: ${item.animIn}") { choose("Aate waqt", V165.ANIMS) { v -> change { q -> TlOps.item(q, item.id) { it.copy(animIn = v) } } } }
                    tool(tools, "⏹ Out: ${item.animOut}") { choose("Jaate waqt", listOf("none", "fade", "slide")) { v -> change { q -> TlOps.item(q, item.id) { it.copy(animOut = v) } } } }
                }
                if (item.kind == TlItem.TITLE || item.kind == TlItem.STRIP) tool(tools, "🎨 Colour") { choose("Colour", listOf("yellow", "orange", "teal", "white")) { v -> change { q -> TlOps.item(q, item.id) { it.copy(colorName = v) } } } }
                if (item.kind == TlItem.TEXT || item.kind == TlItem.STICKER) {
                    tool(tools, "A+") { change { q -> TlOps.item(q, item.id) { it.copy(size = (it.size * 1.15f).coerceAtMost(0.4f)) } } }
                    tool(tools, "A−") { change { q -> TlOps.item(q, item.id) { it.copy(size = (it.size / 1.15f).coerceAtLeast(0.02f)) } } }
                }
                tool(tools, "⧉ Copy") { change { TlOps.duplicateItem(it, item.id) } }
                tool(tools, "🗑 Delete") { change { TlOps.deleteItem(it, item.id) }; select(null) }
            }
            au != null -> {
                tool(tools, "🔊 Volume") { slider("Volume", (au.volume * 100).toInt(), 200) { v -> change { q -> TlOps.audio(q, au.id) { it.copy(volume = v / 100f) } } } }
                tool(tools, "↗ Fade in") { choose("Fade in", listOf("0", "0.5", "1", "2")) { v -> change { q -> TlOps.audio(q, au.id) { it.copy(fadeIn = (v.toFloat() * 1000).toLong()) } } } }
                tool(tools, "↘ Fade out") { choose("Fade out", listOf("0", "0.5", "1", "2", "3")) { v -> change { q -> TlOps.audio(q, au.id) { it.copy(fadeOut = (v.toFloat() * 1000).toLong()) } } } }
                tool(tools, "🗑 Delete") { change { TlOps.deleteItem(it, au.id) }; select(null) }
            }
            else -> {
                tool(tools, "➕ Clip") { pick(REQ_CLIP, arrayOf("video/*", "image/*")) }
                tool(tools, "T Text") { edit("") { v -> if (v.isNotBlank()) change { TlOps.addText(it, v, track.playhead) } } }
                tool(tools, "😀 Sticker") { choose("Sticker", listOf("🔥", "😂", "😮", "🎯", "💻", "🚀", "✅", "❌", "💰", "👇", "❤️", "⭐")) { v -> change { TlOps.addSticker(it, v, track.playhead) } } }
                tool(tools, "🎵 Music") { pick(REQ_MUSIC, arrayOf("audio/*")) }
                tool(tools, if (recorder != null) "⏹ Stop" else "🎤 Voice") { if (recorder != null) stopVoice() else startVoice() }
                tool(tools, "🔍 Zoom") { change { TlOps.addItem(it, TlItem(0, TlItem.ZOOM, track.playhead, 450, "🔍")) } }
                if (p.captions.isNotEmpty()) tool(tools, if (p.captionsOn) "💬 Captions off" else "💬 Captions on") { change { it.copy(captionsOn = !it.captionsOn) } }
                tool(tools, "📐 ${if (p.aspect == "16:9") "16:9" else "9:16"}") { change { it.copy(aspect = if (it.aspect == "16:9") "9:16" else "16:9") }; previewBox.requestLayout(); painter = null; painterFor = null }
                tool(tools, "🎬 Smart Edit") { startActivity(Intent(this, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_PICK, true).putExtra(AutoEditActivity.EXTRA_STYLE, SmartEntry.STYLE)) }
                if (V165Run.smartFile(this).exists()) tool(tools, "📥 Smart Edit ka result") { V165Run.loadSmart(this)?.let { q -> change { q }; reloadPlayer() } }
            }
        }
    }

    private val thumbs = HashMap<String, android.graphics.Bitmap?>()
    private fun thumbOf(c: TlClip): android.graphics.Bitmap? {
        val key = c.path + "@" + c.inMs
        if (thumbs.containsKey(key)) return thumbs[key]
        thumbs[key] = null
        if (c.photo) { thumbs[key] = try { android.graphics.BitmapFactory.decodeFile(c.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }) } catch (_: Throwable) { null }; return thumbs[key] }
        Thread {
            val bm = try {
                MediaMetadataRetriever().let { r -> try { r.setDataSource(c.path); r.getScaledFrameAtTime(c.inMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 96, 170) } finally { r.release() } }
            } catch (_: Throwable) { null }
            if (bm != null) runOnUiThread { thumbs[key] = bm; track.invalidate() }
        }.start()
        return null
    }

    private fun select(s: TlSel?) { sel = s; track.selected = s; refreshTools() }

    // ------------------------------------------------------------------ edits
    /** one undo step + autosave */
    fun change(f: (TlProject) -> TlProject) {
        val before = project
        hist.apply(f)
        if (project !== before) committed(clipsChanged = before.clips != project.clips)
    }
    private fun committed(clipsChanged: Boolean = true) {
        V165Run.save(this, project)
        if (sel != null && TlLayout.blocks(project).none { it.sel == sel }) sel = null
        if (clipsChanged) reloadPlayer()
        refresh()
    }
    private fun refresh() {
        track.project = project; track.selected = sel; track.setPlayhead(track.playhead)
        UiKit.setEnabledLook(undoBtn, hist.canUndo); UiKit.setEnabledLook(redoBtn, hist.canRedo)
        refreshTools(); showAt(track.playhead)
    }

    override fun onScrub(t: Long) { pause(); seekTo(t); showAt(t) }
    override fun onSelect(sel: TlSel?) { select(sel) }
    override fun onMoveItem(sel: TlSel, newStart: Long) {
        if (sel.kind == TlSel.ITEM) change { TlOps.moveItem(it, sel.id, newStart) }
        else if (sel.kind == TlSel.AUDIO) change { q -> TlOps.audio(q, sel.id) { it.copy(t = newStart.coerceIn(0L, max(0L, q.duration - 300))) } }
    }
    override fun onTrim(sel: TlSel, startEdge: Boolean, deltaMs: Long) {
        when (sel.kind) {
            TlSel.CLIP -> change { q -> val c = q.clips.first { it.id == sel.id }; val d = (deltaMs * c.speed).toLong()
                if (startEdge) TlOps.trim(q, c.id, c.inMs + d, c.outMs) else TlOps.trim(q, c.id, c.inMs, c.outMs + d) }
            TlSel.ITEM -> change { q -> val i = q.items.first { it.id == sel.id }; if (startEdge) TlOps.trimItem(q, i.id, i.t + deltaMs, i.t + i.dur) else TlOps.trimItem(q, i.id, i.t, i.t + i.dur + deltaMs) }
            TlSel.AUDIO -> change { q -> TlOps.audio(q, sel.id) { a -> if (startEdge) { val d = deltaMs.coerceIn(-a.inMs, a.dur - 500); a.copy(t = max(0L, a.t + d), inMs = a.inMs + d, dur = a.dur - d) } else a.copy(dur = max(500L, a.dur + deltaMs)) } }
        }
    }
    override fun onReorder(from: Int, to: Int) { if (from != to) change { TlOps.move(it, from, to) } }

    // ------------------------------------------------------------------ preview: ExoPlayer main track + the export's own painter
    private fun reloadPlayer() {
        val p = project
        val pl = player ?: ExoPlayer.Builder(this).build().also { player = it; it.setVideoTextureView(texture)
            it.addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { applyClipLook() }
                // a phone that cannot play an item (a photo on an old decoder, a broken file): skip it instead of freezing the preview
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    val i = it.currentMediaItemIndex
                    if (i + 1 < it.mediaItemCount) { it.seekTo(i + 1, 0); it.prepare(); if (playing) it.play() } else pause()
                }
            }) }
        pl.clearMediaItems()
        for (c in p.clips) pl.addMediaItem(if (c.photo) MediaItem.Builder().setUri(Uri.fromFile(File(c.path))).setImageDurationMs(c.len).build()
            else MediaItem.Builder().setUri(Uri.fromFile(File(c.path))).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.inMs).setEndPositionMs(c.outMs).build()).build())
        try { pl.prepare() } catch (_: Exception) {}
        seekTo(track.playhead.coerceAtMost(p.duration))
    }
    private fun seekTo(t: Long) {
        val pl = player ?: return; val p = project
        val src = V165Compile.srcAt(p, t) ?: return
        val i = p.clips.indexOf(src.first)
        try { pl.seekTo(i, src.second - src.first.inMs) } catch (_: Exception) {}
        applyClipLook()
    }
    private fun timelineNow(): Long {
        val pl = player ?: return track.playhead; val p = project
        val i = pl.currentMediaItemIndex; if (i !in p.clips.indices) return track.playhead
        return p.clipStart(i) + (pl.currentPosition / p.clips[i].speed).toLong()
    }
    private val ticker = object : Runnable { override fun run() {
        if (!playing) return
        val t = timelineNow(); track.setPlayhead(t); showAt(t)
        if (t >= project.duration - 30) pause() else overlay.postOnAnimation(this) } }
    private fun play() { if (project.clips.isEmpty()) return; playing = true; playBtn.text = "⏸"; applyClipLook(); player?.play(); overlay.postOnAnimation(ticker) }
    private fun pause() { playing = false; if (::playBtn.isInitialized) playBtn.text = "▶"; player?.pause() }

    /** per-clip look in the preview = the bake's: speed, volume, rotate, fit, filter, Ken-Burns / transition (V165Compile.look). */
    private fun applyClipLook() {
        val pl = player ?: return; val p = project
        val i = pl.currentMediaItemIndex; val c = p.clips.getOrNull(i) ?: return
        pl.playbackParameters = PlaybackParameters(c.speed); pl.volume = if (c.mute) 0f else min(1f, c.volume)
        val paint = Paint(); V165Compile.filterMatrix(c.filter)?.let { paint.colorFilter = ColorMatrixColorFilter(ColorMatrix(it)) }
        if (texture.isHardwareAccelerated) texture.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        showPhoto(c)
    }
    /** a photo clip shows in an ImageView over the (idle) video surface */
    private fun showPhoto(c: TlClip) {
        photo.visibility = if (c.photo) View.VISIBLE else View.GONE
        if (c.photo && photo.tag != c.path) { photo.tag = c.path
            photo.bmp = try { android.graphics.BitmapFactory.decodeFile(c.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }) } catch (_: Throwable) { null } }
        photo.fit = c.fit == "fit"; photo.rot = c.rotate; photo.invalidate()
    }
    private fun lookAt(t: Long) {
        val p = project; val segs = V165Compile.segments(p); val src = V165Compile.srcAt(p, t) ?: return
        showPhoto(src.first)
        val s = segs.firstOrNull { it.clipId == src.first.id } ?: return
        val l = V165Compile.look(s, t - s.t)
        val w = texture.width.toFloat(); val h = texture.height.toFloat(); if (w <= 0 || h <= 0) return
        val vs = player?.videoSize; val vw = (vs?.width ?: 0).takeIf { it > 0 }?.toFloat() ?: w; val vh = (vs?.height ?: 0).takeIf { it > 0 }?.toFloat() ?: h
        val rot = s.rotate % 180 != 0
        val cw = if (rot) vh else vw; val ch = if (rot) vw else vh
        val k = if (s.fit == "fit") min(w / cw, h / ch) else max(w / cw, h / ch)
        val m = Matrix()
        m.setScale(vw / w, vh / h)               // TextureView stretches the video to the view: undo that
        m.postScale(k, k); m.postRotate(s.rotate.toFloat(), 0f, 0f)
        // centre
        val rect = android.graphics.RectF(0f, 0f, w, h); m.mapRect(rect); m.postTranslate((w - rect.width()) / 2 - rect.left, (h - rect.height()) / 2 - rect.top)
        m.postScale(l.scale, l.scale, w / 2, h / 2); m.postTranslate(l.dx * w, l.dy * h)
        texture.setTransform(m); texture.alpha = l.alpha; photo.alpha = l.alpha; photo.scaleX = l.scale; photo.scaleY = l.scale; photo.translationX = l.dx * w
    }
    private fun showAt(t: Long) {
        timeLbl.text = "${V165TrackView.fmt(t)} / ${V165TrackView.fmt(project.duration)}"
        lookAt(t); overlay.t = t; overlay.invalidate()
    }
    /** the export's own painter on the compiled project (rebuilt only when the project changed) */
    /** while a finger drags a text on the preview: the moved project, shown live, committed as ONE undo step on finger-up */
    private var live: TlProject? = null
    private fun painterNow(): ProPainter? {
        val pr = live ?: project
        if (pr.clips.isEmpty()) return null
        if (painterFor !== pr) {
            painterFor = pr
            painter = try { ProPainter(V165Run.edl(pr, CreatorReel.options(ProOptions()), null), fonts, null, null) { _, _ -> null }.also { it.shadow = V163Shadow.get(this) } } catch (_: Throwable) { null }
        }
        return painter
    }
    /** photo clip: centre-crop (or fit) + rotate, drawn directly (same geometry as the bake's Presentation) */
    inner class PhotoView : View(this@V165EditorActivity) {
        var bmp: android.graphics.Bitmap? = null; var fit = false; var rot = 0
        private val pt = Paint(Paint.FILTER_BITMAP_FLAG)
        override fun onDraw(c: Canvas) {
            val b = bmp ?: return; val w = width.toFloat(); val h = height.toFloat()
            val bw = if (rot % 180 != 0) b.height.toFloat() else b.width.toFloat(); val bh = if (rot % 180 != 0) b.width.toFloat() else b.height.toFloat()
            val k = if (fit) min(w / bw, h / bh) else max(w / bw, h / bh)
            c.save(); c.translate(w / 2, h / 2); c.rotate(rot.toFloat()); c.scale(k, k)
            c.drawBitmap(b, -b.width / 2f, -b.height / 2f, pt); c.restore()
        }
    }
    inner class OverlayView : View(this@V165EditorActivity) {
        var t = 0L
        private var drag: Int? = null
        private var buf: android.graphics.Bitmap? = null
        private val bp = Paint(Paint.FILTER_BITMAP_FLAG)
        override fun onDraw(c: Canvas) {
            val pp = painterNow() ?: run { if (project.clips.isEmpty()) { val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = UiKit.DIM; textSize = 15 * resources.displayMetrics.density; textAlign = Paint.Align.CENTER }
                c.drawText("➕ Clip dabao: gallery se video / photo", width / 2f, height / 2f, tp) }; return }
            // the painter CLEARs its canvas first (it is built for the export's overlay bitmap) → paint into our own half-size
            // bitmap, then lay that over the video; drawing straight on the view canvas would punch a hole through the preview
            val bw = ProPainter.W / 2; val bh = ProPainter.H / 2
            val b = buf?.takeIf { it.width == bw && it.height == bh } ?: android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888).also { buf = it }
            val bc = Canvas(b); bc.scale(0.5f, 0.5f)
            try { pp.draw(bc, t) } catch (_: Throwable) { b.eraseColor(0) }
            c.drawBitmap(b, null, android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), bp)
        }
        /** drag a selected text / sticker on the preview to place it */
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val s = sel; val it0 = if (s?.kind == TlSel.ITEM) project.items.firstOrNull { it.id == s.id && (it.kind == TlItem.TEXT || it.kind == TlItem.STICKER) } else null
            if (it0 == null) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> drag = it0.id
                MotionEvent.ACTION_MOVE -> { live = TlOps.position(project, it0.id, e.x / width, e.y / height); invalidate() }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { drag = null; val l = live; live = null; if (l != null && e.actionMasked == MotionEvent.ACTION_UP) change { l } else invalidate() }
            }
            return true
        }
    }

    // ------------------------------------------------------------------ dialogs (big, simple)
    private fun choose(title: String, opts: List<String>, f: (String) -> Unit) { AlertDialog.Builder(this).setTitle(title).setItems(opts.toTypedArray()) { _, k -> f(opts[k]) }.show() }
    private fun edit(cur: String, f: (String) -> Unit) {
        val e = EditText(this).apply { setText(cur); textSize = 18f; setSelection(cur.length) }
        AlertDialog.Builder(this).setTitle("Text likho").setView(FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(e) })
            .setPositiveButton("Theek") { _, _ -> f(e.text.toString()) }.setNegativeButton("Rehne do", null).show()
    }
    private fun slider(title: String, cur: Int, maxV: Int, f: (Int) -> Unit) {
        val lbl = UiKit.text(this, "$cur%", 18f); val sb = SeekBar(this).apply { max = maxV; progress = cur; setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { lbl.text = "$p%" }; override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {} }) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(lbl); addView(sb, LinearLayout.LayoutParams(-1, dp(56))) }
        AlertDialog.Builder(this).setTitle(title).setView(box).setPositiveButton("Theek") { _, _ -> f(sb.progress) }.show()
    }
    private fun palette(f: (Int) -> Unit) {
        val names = listOf("Safed", "Teal dark", "Teal", "Orange", "Gold", "Yellow", "Kaala")
        AlertDialog.Builder(this).setTitle("Colour").setItems(names.toTypedArray()) { _, k -> f(V165.COLORS[k]) }.show()
    }

    // ------------------------------------------------------------------ media in
    private fun pick(req: Int, mimes: Array<String>) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_MIME_TYPES, mimes).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, req == REQ_CLIP)
        try { startActivityForResult(i, req) } catch (_: Exception) { Toast.makeText(this, "Gallery nahi khul paayi", Toast.LENGTH_SHORT).show() }
    }
    @Deprecated("framework callback")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
        if (res != RESULT_OK || data == null) return
        val uris = ArrayList<Uri>(); data.clipData?.let { cd -> for (k in 0 until cd.itemCount) uris.add(cd.getItemAt(k).uri) } ?: data.data?.let { uris.add(it) }
        Thread {
            val added = uris.mapNotNull { u -> importMedia(u) }
            runOnUiThread {
                for ((f, ms, image) in added) change { q -> if (req == REQ_MUSIC) TlOps.addAudio(q, f.absolutePath, f.nameWithoutExtension.take(18), ms, track.playhead) else TlOps.addClip(q, f.absolutePath, ms, image) }
                if (added.isEmpty()) Toast.makeText(this, "File khul nahi paayi", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }
    private fun importMedia(u: Uri): Triple<File, Long, Boolean>? = try {
        val type = contentResolver.getType(u) ?: ""
        val image = type.startsWith("image/")
        val ext = when { image -> ".jpg"; type.startsWith("audio/") -> ".m4a"; else -> ".mp4" }
        val f = File(File(V165Run.dir(this), "media").apply { mkdirs() }, "m" + System.currentTimeMillis() + ext)
        contentResolver.openInputStream(u)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
        val ms = if (image) 3000L else MediaMetadataRetriever().let { r -> try { r.setDataSource(f.absolutePath); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { r.release() } }
        if (ms <= 0) null else Triple(f, ms, image)
    } catch (_: Exception) { null }

    private fun startVoice() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 7); return }
        try {
            val f = File(File(V165Run.dir(this), "media").apply { mkdirs() }, "voice" + System.currentTimeMillis() + ".m4a")
            @Suppress("DEPRECATION") val r = MediaRecorder().apply { setAudioSource(MediaRecorder.AudioSource.MIC); setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(48000); setAudioEncodingBitRate(128000); setOutputFile(f.absolutePath); prepare(); start() }
            recorder = r; recFile = f; recAt = track.playhead; play(); refreshTools()
        } catch (e: Exception) { Toast.makeText(this, "Mic shuru nahi hua", Toast.LENGTH_SHORT).show() }
    }
    private fun stopVoice() {
        val r = recorder ?: return; recorder = null; pause()
        try { r.stop() } catch (_: Exception) {}; r.release()
        val f = recFile ?: return
        val ms = try { MediaMetadataRetriever().let { m -> try { m.setDataSource(f.absolutePath); m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { m.release() } } } catch (_: Exception) { 0L }
        if (ms > 300) change { TlOps.addAudio(it, f.absolutePath, "Meri awaaz", ms, recAt, kind = "voice") } else refreshTools()
    }

    // ------------------------------------------------------------------ export
    private fun exportNow() {
        if (project.clips.isEmpty()) { Toast.makeText(this, "Pehle ➕ Clip daalo", Toast.LENGTH_SHORT).show(); return }
        pause()
        val lbl = UiKit.text(this, "Clips jod rahi hoon…", 17f).apply { setPadding(dp(24), dp(16), dp(24), dp(8)) }
        val dlg = AlertDialog.Builder(this).setTitle("Export ${if (project.aspect == "16:9") "1920×1080" else "1080×1920"}").setView(lbl).setCancelable(false).show()
        V165Run.export(this, project, { s -> runOnUiThread { lbl.text = s; if (s.startsWith("Video bana")) { dlg.dismiss(); startActivity(Intent(this, AutoEditActivity::class.java)) } } },
            { why -> runOnUiThread { dlg.dismiss(); AlertDialog.Builder(this).setTitle("Export nahi hua").setMessage(why).setPositiveButton("Theek", null).show() } })
    }
}
