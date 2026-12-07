package com.nishant.jarvis

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * v1.48 "🎨 Color" panel — Video Enhancer + full colour grading behind ONE button (CONTRACT the Studio calls):
 *   V148ColorUi.open(activity, current, frame) { newSettings -> studio stores it in ProOptions.enhance + updates preview }
 *   V148ColorUi.open(activity, current, frame, clipSrcStart) { … }   // "Sirf ye clip" available for that clip
 *
 * Bottom sheet: before/after preview (hold = before), ✨ Auto enhance, 12 one-tap looks with live thumbnails of HIS
 * frame, tabs Light / Colour / HSL / Curves / Detail / LUT, and "Pura video / Sirf ye clip". The preview is the exact
 * export LUT (same numbers as the video), computed off the main thread. onChange fires once, when the sheet closes
 * with changes (✓ Done, back, or tap outside); ✕ discards.
 */
object V148ColorUi {
    /** Robolectric: run the preview / thumbnail work inline. */
    @JvmStatic var syncForTests = false
    /** The sheet open() is showing (tests); cleared when it closes. */
    @android.annotation.SuppressLint("StaticFieldLeak")
    @JvmStatic var lastPanel: Panel? = null
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "v148-color").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    fun open(act: Activity, current: V148Enhance.Settings, frame: Bitmap?, onChange: (V148Enhance.Settings) -> Unit): Dialog =
        open(act, current, frame, null, onChange)

    fun open(act: Activity, current: V148Enhance.Settings, frame: Bitmap?, clipSrcStart: Long? = null, onChange: (V148Enhance.Settings) -> Unit): Dialog {
        val d = Dialog(act)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = Panel(act, current, frame, clipSrcStart)
        lastPanel = panel
        var discard = false
        panel.onDone = { d.dismiss() }
        panel.onCancel = { discard = true; d.dismiss() }
        d.setContentView(panel.root)
        d.setCanceledOnTouchOutside(true)
        d.setOnDismissListener { if (lastPanel === panel) lastPanel = null; if (!discard && panel.result != current) onChange(panel.result) }
        d.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setGravity(Gravity.BOTTOM)
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (act.resources.displayMetrics.heightPixels * 0.92f).toInt())
            w.setWindowAnimations(android.R.style.Animation_InputMethod)
            w.setDimAmount(0.55f)
        }
        d.show()
        return d
    }

    private fun run(work: () -> Unit) { if (syncForTests) work() else exec.execute { try { work() } catch (_: Throwable) {} } }
    private fun ui(work: () -> Unit) { if (syncForTests || Looper.myLooper() == Looper.getMainLooper()) work() else main.post(work) }

    enum class Tab(val emoji: String, val label: String) { LIGHT("☀️", "Light"), COLOUR("🎨", "Colour"), HSL("🌈", "HSL"), CURVES("📈", "Curves"), DETAIL("🔍", "Detail"), LUT("🎞️", "LUT") }

    /** The sheet's views + state (public so tests can drive it and screenshot it). */
    class Panel(val ctx: Context, initial: V148Enhance.Settings, frame: Bitmap?, val clipSrcStart: Long?) {
        private fun dp(v: Int) = UiKit.dp(ctx, v)
        private val ORANGE = 0xFFFA963D.toInt(); private val YELLOW = 0xFFFCC565.toInt()

        /** Whole-video settings (with the per-clip map). */
        var global: V148Enhance.Settings = initial
        /** true = editing only the clip at [clipSrcStart]. */
        var clipScope = false
            private set
        var tab = Tab.LIGHT
            private set
        var hslBand = 1                      // Orange = skin by default
        var curveCh = "m"
        var onDone: () -> Unit = {}
        var onCancel: () -> Unit = {}
        val result: V148Enhance.Settings get() = global

        private val small: Bitmap? = frame?.let { scaled(it, 560) }
        private val thumb: Bitmap? = frame?.let { scaled(it, 150) }
        private var after: Bitmap? = small
        private var showBefore = false
        private var gen = 0

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(UiKit.BG); cornerRadii = FloatArray(8) { i -> if (i < 4) UiKit.dpf(ctx, 22f) else 0f } }
            setPadding(dp(14), dp(8), dp(14), dp(10))
        }
        val preview = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.BLACK) }
        private val beforeTag = UiKit.text(ctx, "After ✨", 12f, Color.WHITE, bold = true).apply { background = UiKit.bg(ctx, 0x99000000.toInt(), 12); setPadding(dp(10), dp(4), dp(10), dp(4)) }
        private val looksRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        private val lookStrength = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        private val tabsRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        private val scopeRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; background = UiKit.bg(ctx, UiKit.SURFACE, 14); setPadding(dp(3), dp(3), dp(3), dp(3)) }
        private val summary = UiKit.text(ctx, "", 12f, UiKit.DIM)
        private val thumbs = HashMap<String, Bitmap>()

        /** Settings being edited right now (the clip's own, or the whole video's). */
        var cur: V148Enhance.Settings
            get() = if (clipScope && clipSrcStart != null) global.clips[clipSrcStart] ?: global.copy(clips = emptyMap(), auto = false) else global
            set(v) {
                global = if (clipScope && clipSrcStart != null) {
                    val g = if (global.on) global else V148Enhance.Settings(on = true, auto = false)   // whole video stays as it was (neutral)
                    g.withClip(clipSrcStart, v.copy(on = true))
                } else v.copy(clips = global.clips)
            }

        init { build(); refreshAll() }

        private fun build() {
            root.addView(View(ctx).apply { background = UiKit.bg(ctx, UiKit.STROKE2, 3) }, LinearLayout.LayoutParams(dp(44), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(6) })
            // header: ✕  🎨 Color  ✓ Done
            val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(pill("✕", UiKit.SURFACE, UiKit.DIM) { onCancel() }, LinearLayout.LayoutParams(dp(44), dp(44)))
            head.addView(UiKit.text(ctx, "🎨 Color", 21f, UiKit.TEXT, black = true).apply { setPadding(dp(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(pill("✓ Done", ORANGE, UiKit.ON_ACCENT) { onDone() }, LinearLayout.LayoutParams(-2, dp(44)))
            root.addView(head)
            // scope
            root.addView(scopeRow, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })
            // preview (takes the space that is left)
            val pv = FrameLayout(ctx).apply { background = UiKit.bg(ctx, Color.BLACK, 16); clipToOutline = true }
            pv.addView(preview, FrameLayout.LayoutParams(-1, -1))
            pv.addView(beforeTag, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
            pv.addView(UiKit.text(ctx, "👆 Daba ke rakho = Before", 11f, Color.WHITE).apply { background = UiKit.bg(ctx, 0x99000000.toInt(), 12); setPadding(dp(8), dp(3), dp(8), dp(3)) },
                FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(8) })
            pv.setOnTouchListener { _, e ->
                when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { showBefore = true; showPreview() }; MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { showBefore = false; showPreview() } }
                true
            }
            root.addView(pv, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
            root.addView(summary.apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(0, dp(3), 0, 0) })
            // ✨ Auto enhance · Off · ↺
            val ar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            ar.addView(pill("✨ Auto enhance", ORANGE, UiKit.ON_ACCENT, 17f) { autoEnhance() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
            ar.addView(pill("Off", UiKit.SURFACE, UiKit.TEXT) { cur = cur.copy(on = false); refreshAll() }, LinearLayout.LayoutParams(dp(62), dp(48)).apply { rightMargin = dp(6) })
            ar.addView(pill("↺", UiKit.SURFACE, UiKit.TEXT, 18f) { cur = V148Enhance.Settings(on = clipScope || global.clips.isNotEmpty(), auto = false); refreshAll() }.apply { contentDescription = "Reset" }, LinearLayout.LayoutParams(dp(52), dp(48)))
            root.addView(ar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            // looks
            root.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(looksRow) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            root.addView(lookStrength)
            // tabs + tool
            root.addView(tabsRow, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(6) })
            root.addView(ScrollView(ctx).apply { addView(content) }, LinearLayout.LayoutParams(-1, dp(224)).apply { topMargin = dp(4) })
        }

        // ------------------------------------------------------------ small widgets
        fun pill(s: String, bg: Int, fg: Int, sp: Float = 15f, onClick: () -> Unit) = UiKit.text(ctx, s, sp, fg, bold = true).apply {
            gravity = Gravity.CENTER; background = UiKit.bg(ctx, bg, 14); setPadding(dp(14), 0, dp(14), 0); isClickable = true; setOnClickListener { onClick() }
        }

        private fun slider(label: String, value: Float, min: Float = -1f, max: Float = 1f, onSet: (Float) -> Unit): View {
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(2)) }
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            val vtxt = UiKit.text(ctx, fmt(value, min), 15f, if (abs(value) > 0.004f && min < 0f) YELLOW else UiKit.DIM, bold = true)
            row.addView(UiKit.text(ctx, label, 15f, UiKit.TEXT, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(vtxt)
            col.addView(row)
            val steps = ((max - min) * 100).roundToInt()
            val sb = SeekBar(ctx).apply {
                this.max = steps; progress = ((value - min) * 100).roundToInt()
                progressTintList = android.content.res.ColorStateList.valueOf(ORANGE); thumbTintList = android.content.res.ColorStateList.valueOf(YELLOW)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(UiKit.STROKE2)
                minimumHeight = dp(40); setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        val v = min + p / 100f; vtxt.text = fmt(v, min); vtxt.setTextColor(if (abs(v) > 0.004f && min < 0f) YELLOW else UiKit.DIM)
                        onSet(v); renderPreview()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) { refreshSummary() }
                })
            }
            col.addView(sb, LinearLayout.LayoutParams(-1, dp(40)))
            row.setOnClickListener { val z = if (min < 0f) 0f else 0f; sb.progress = ((z - min) * 100).roundToInt(); vtxt.text = fmt(z, min); onSet(z); renderPreview(); refreshSummary() }  // tap label = reset
            return col
        }
        /** One-line 0..1 slider (look strength). */
        private fun compact(label: String, value: Float, onSet: (Float) -> Unit): View {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val vtxt = UiKit.text(ctx, "${(value * 100).roundToInt()}%", 13f, YELLOW, bold = true)
            row.addView(UiKit.text(ctx, label, 13f, UiKit.DIM, bold = true))
            row.addView(SeekBar(ctx).apply {
                max = 100; progress = (value * 100).roundToInt()
                progressTintList = android.content.res.ColorStateList.valueOf(ORANGE); thumbTintList = android.content.res.ColorStateList.valueOf(YELLOW)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(UiKit.STROKE2)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) { vtxt.text = "$p%"; onSet(p / 100f); renderPreview() } }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) { refreshSummary() }
                })
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
            row.addView(vtxt, LinearLayout.LayoutParams(dp(44), -2))
            return row
        }
        private fun fmt(v: Float, min: Float): String { val n = (v * 100).roundToInt(); return if (min < 0f && n > 0) "+$n" else "$n" }

        /** Every manual change: on, no longer "auto". */
        private fun edit(f: (V148Enhance.Settings) -> V148Enhance.Settings) { cur = f(cur).copy(on = true, auto = false) }

        // ------------------------------------------------------------ state → views
        fun refreshAll() { buildScope(); buildLooks(); buildTabs(); buildContent(); refreshSummary(); renderPreview(); renderThumbs() }

        private fun buildScope() {
            scopeRow.removeAllViews()
            fun seg(s: String, on: Boolean, enabled: Boolean, click: () -> Unit) = UiKit.text(ctx, s, 14f, if (on) UiKit.ON_ACCENT else if (enabled) UiKit.TEXT else UiKit.DIM, bold = true).apply {
                gravity = Gravity.CENTER; background = if (on) UiKit.bg(ctx, YELLOW, 12) else null; alpha = if (enabled) 1f else 0.5f
                setOnClickListener { if (enabled) click() else Toast.makeText(ctx, "Timeline pe clip chuno, phir 🎨 Color", Toast.LENGTH_SHORT).show() }
            }
            scopeRow.addView(seg("🎞️ Pura video", !clipScope, true) { clipScope = false; refreshAll() }, LinearLayout.LayoutParams(0, -1, 1f))
            scopeRow.addView(seg("✂️ Sirf ye clip", clipScope, clipSrcStart != null) { clipScope = true; refreshAll() }, LinearLayout.LayoutParams(0, -1, 1f))
        }

        private fun buildLooks() {
            looksRow.removeAllViews()
            val s = cur
            val items = listOf<Pair<String?, String>>(null to "Original") + V148Grade.LOOKS.map { it.id to it.name }
            for ((id, name) in items) {
                val sel = if (id == null) s.look == null || !s.on else s.on && s.look == id
                val cell = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                val iv = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP; tag = "look:" + (id ?: "none")
                    background = UiKit.bg(ctx, UiKit.SURFACE, 10, if (sel) ORANGE else UiKit.STROKE, if (sel) 3f else 1f)
                    setPadding(dp(if (sel) 3 else 1), dp(if (sel) 3 else 1), dp(if (sel) 3 else 1), dp(if (sel) 3 else 1))
                    clipToOutline = true
                    (if (id == null) thumb else thumbs[id])?.let { setImageBitmap(it) }
                }
                cell.addView(iv, LinearLayout.LayoutParams(dp(52), dp(78)))
                cell.addView(UiKit.text(ctx, name, 10.5f, if (sel) ORANGE else UiKit.TEXT, bold = sel).apply { gravity = Gravity.CENTER; maxLines = 1 }, LinearLayout.LayoutParams(dp(74), -2))
                cell.setOnClickListener { if (id == null) cur = cur.copy(look = null) else edit { it.copy(look = id, lookAmount = if (it.look == id) it.lookAmount else 1f) }; refreshAll() }
                looksRow.addView(cell)
            }
            lookStrength.removeAllViews()
            if (s.on && s.look != null) lookStrength.addView(compact("Strength", s.lookAmount) { v -> edit { it.copy(lookAmount = v) } })
        }

        private fun buildTabs() {
            tabsRow.removeAllViews()
            for (t in Tab.values()) {
                val on = t == tab
                val cell = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    background = if (on) UiKit.bg(ctx, UiKit.SURFACE2, 12, ORANGE, 2f) else UiKit.bg(ctx, UiKit.SURFACE, 12)
                    setOnClickListener { tab = t; buildTabs(); buildContent() }
                }
                cell.addView(UiKit.text(ctx, t.emoji, 17f).apply { gravity = Gravity.CENTER })
                cell.addView(UiKit.text(ctx, t.label, 11f, if (on) ORANGE else UiKit.TEXT, bold = true).apply { gravity = Gravity.CENTER })
                tabsRow.addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            }
        }

        fun selectTab(t: Tab) { tab = t; buildTabs(); buildContent() }
        fun setClipScope(on: Boolean) { if (!on || clipSrcStart != null) { clipScope = on; refreshAll() } }

        private fun buildContent() {
            content.removeAllViews()
            val s = cur
            when (tab) {
                Tab.LIGHT -> {
                    content.addView(slider("☀️ Exposure", s.brightness) { v -> edit { it.copy(brightness = v) } })
                    content.addView(slider("◐ Contrast", s.contrast) { v -> edit { it.copy(contrast = v) } })
                    content.addView(slider("🔆 Highlights", s.highlights) { v -> edit { it.copy(highlights = v) } })
                    content.addView(slider("🌑 Shadows", s.shadows) { v -> edit { it.copy(shadows = v) } })
                }
                Tab.COLOUR -> {
                    content.addView(slider("🎨 Saturation", s.saturation) { v -> edit { it.copy(saturation = v) } })
                    content.addView(slider("🌡️ Temperature (− thanda · + garam)", s.warmth) { v -> edit { it.copy(warmth = v) } })
                    content.addView(slider("💗 Tint (− hara · + gulabi)", s.tint) { v -> edit { it.copy(tint = v) } })
                    content.addView(UiKit.helper(ctx, "Skin safe: saturation badhane pe chehra orange/laal nahi hota.").apply { setPadding(0, dp(6), 0, 0) })
                }
                Tab.HSL -> {
                    val dots = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                    for (k in 0..7) {
                        val on = k == hslBand
                        dots.addView(View(ctx).apply {
                            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(V148Grade.BAND_COLORS[k]); if (on) setStroke(dp(3), Color.WHITE) }
                            contentDescription = V148Grade.BAND_NAMES[k]
                            setOnClickListener { hslBand = k; buildContent() }
                        }, LinearLayout.LayoutParams(dp(if (on) 38 else 32), dp(if (on) 38 else 32)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
                    }
                    content.addView(dots)
                    content.addView(UiKit.text(ctx, "${V148Grade.BAND_NAMES[hslBand]} colour" + if (hslBand == 1) " (skin)" else "", 14f, UiKit.DIM).apply { gravity = Gravity.CENTER })
                    fun hv(i: Int) = s.hsl.getOrNull(hslBand * 3 + i) ?: 0f
                    fun setH(i: Int, v: Float) = edit { st -> val l = MutableList(24) { st.hsl.getOrNull(it) ?: 0f }; l[hslBand * 3 + i] = v; st.copy(hsl = l) }
                    content.addView(slider("Hue", hv(0)) { setH(0, it) })
                    content.addView(slider("Saturation", hv(1)) { setH(1, it) })
                    content.addView(slider("Luminance", hv(2)) { setH(2, it) })
                }
                Tab.CURVES -> {
                    val chs = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                    for ((k, lab, col) in listOf(Triple("m", "RGB", Color.WHITE), Triple("r", "R", 0xFFFF6B6B.toInt()), Triple("g", "G", 0xFF5BE37D.toInt()), Triple("b", "B", 0xFF5AA8FF.toInt()))) {
                        val on = k == curveCh
                        chs.addView(UiKit.text(ctx, lab, 14f, if (on) UiKit.ON_ACCENT else col, bold = true).apply {
                            gravity = Gravity.CENTER; background = UiKit.bg(ctx, if (on) YELLOW else UiKit.SURFACE, 12); setOnClickListener { curveCh = k; buildContent() }
                        }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
                    }
                    chs.addView(pill("↺", UiKit.SURFACE, UiKit.TEXT) { edit { it.copy(curves = it.curves - curveCh) }; buildContent(); renderPreview(); refreshSummary() }, LinearLayout.LayoutParams(dp(48), dp(40)))
                    content.addView(chs)
                    val cv = CurveView(ctx, curveCh, s.curves[curveCh] ?: listOf(0f, 0f, 1f, 1f)) { pts, done -> edit { it.copy(curves = it.curves + (curveCh to pts)) }; renderPreview(); if (done) refreshSummary() }
                    content.addView(cv, LinearLayout.LayoutParams(-1, dp(176)).apply { topMargin = dp(6) })
                    content.addView(UiKit.helper(ctx, "Point kheecho · khaali jagah tap = naya point · point pe double-tap = hatao").apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) })
                }
                Tab.DETAIL -> {
                    content.addView(slider("🔍 Sharpen", s.sharpen, 0f, 1f) { v -> edit { it.copy(sharpen = v) } })
                    content.addView(slider("🧽 Noise kam (denoise)", s.denoise, 0f, 1f) { v -> edit { it.copy(denoise = v) } })
                    content.addView(UiKit.helper(ctx, "Stabilise: abhi nahi — phone pe offline stabiliser bahut heavy hai, isliye nahi daala.").apply { setPadding(0, dp(8), 0, 0) })
                }
                Tab.LUT -> {
                    val has = s.lutPath != null
                    content.addView(UiKit.text(ctx, if (has) "🎞️ ${s.lutName ?: "Mera LUT"}" else "Koi LUT nahi lagaya", 16f, if (has) YELLOW else UiKit.DIM, bold = true).apply { setPadding(0, dp(6), 0, dp(6)) })
                    content.addView(pill("📂 Apna .cube LUT chuno", UiKit.SURFACE2, UiKit.TEXT) { pickLut() }, LinearLayout.LayoutParams(-1, dp(52)))
                    if (has) {
                        content.addView(slider("LUT strength", s.lutAmount, 0f, 1f) { v -> edit { it.copy(lutAmount = v) } })
                        content.addView(pill("❌ LUT hatao", UiKit.SURFACE, UiKit.ERR) { edit { it.copy(lutPath = null, lutName = null, lutAmount = 1f) }; refreshAll() }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(6) })
                    }
                    content.addView(UiKit.helper(ctx, ".cube (3D, size 17/33/65) — CapCut, Lightroom, Resolve wale LUT chalte hain. File phone mein hi rehti hai.").apply { setPadding(0, dp(8), 0, 0) })
                }
            }
        }

        private fun refreshSummary() {
            val s = cur
            summary.text = (if (clipScope) "✂️ Sirf ye clip: " else "🎞️ Pura video: ") + V148Enhance.label(s) + (if (!clipScope && global.clips.isNotEmpty()) " · ${global.clips.size} clip alag" else "")
        }

        // ------------------------------------------------------------ actions
        fun autoEnhance() {
            val base = cur
            if (small == null) { cur = V148Enhance.AUTO.copy(look = base.look, lookAmount = base.lookAmount, lutPath = base.lutPath, lutName = base.lutName, lutAmount = base.lutAmount, hsl = base.hsl, curves = base.curves); refreshAll(); return }
            cur = V148Enhance.autoFromBitmaps(base, listOf(small))
            refreshAll()
        }

        private fun pickLut() {
            val act = ctx as? Activity ?: return
            V148LutPick.pick(act) { r ->
                r.onSuccess { (path, name) -> edit { it.copy(lutPath = path, lutName = name, lutAmount = 1f) }; tab = Tab.LUT; refreshAll(); Toast.makeText(ctx, "LUT lag gaya: $name", Toast.LENGTH_SHORT).show() }
                r.onFailure { Toast.makeText(ctx, it.message ?: "LUT nahi chala", Toast.LENGTH_LONG).show() }
            }
        }

        // ------------------------------------------------------------ preview
        private fun showPreview() {
            preview.setImageBitmap(if (showBefore) small else after ?: small)
            beforeTag.text = if (showBefore) "Before" else "After ✨"
        }

        fun renderPreview() {
            val src = small ?: return showPreview()
            val s = cur; val g = ++gen
            run {
                val out = V148Enhance.applyBitmap(src, s)
                ui { if (g == gen) { after = out; showPreview() } }
            }
        }

        private fun renderThumbs() {
            val t = thumb ?: return
            val base = cur.copy(on = true, look = null, lutPath = cur.lutPath)
            val key = base.copy(lookAmount = 1f).encode()
            if (thumbs.isNotEmpty() && thumbsKey == key) return
            thumbsKey = key
            run {
                val px0 = V148Enhance.pixels(t)
                val made = HashMap<String, Bitmap>()
                for (l in V148Grade.LOOKS) {
                    val px = px0.copyOf()
                    V148Grade.applyTable(px, V148Grade.Grader(base.copy(look = l.id, lookAmount = 1f).params()).table(17), 17)
                    made[l.id] = Bitmap.createBitmap(t.width, t.height, Bitmap.Config.ARGB_8888).also { it.setPixels(px, 0, t.width, 0, 0, t.width, t.height) }
                }
                ui { thumbs.putAll(made); buildLooks() }
            }
        }
        private var thumbsKey = ""

        private fun scaled(b: Bitmap, maxH: Int): Bitmap {
            val h = minOf(maxH, b.height); val w = (b.width * h / b.height.toFloat()).roundToInt().coerceAtLeast(1)
            return if (h == b.height) b.copy(Bitmap.Config.ARGB_8888, false) else Bitmap.createScaledBitmap(b, w, h, true)
        }
    }

    /** Simple RGB curve: 2–6 points, drag; tap empty = add; double-tap point = remove (end points stay). */
    class CurveView(ctx: Context, val ch: String, start: List<Float>, val onChange: (List<Float>, Boolean) -> Unit) : View(ctx) {
        private val pts = start.chunked(2).filter { it.size == 2 }.map { floatArrayOf(it[0], it[1]) }.sortedBy { it[0] }.toMutableList().also {
            if (it.none { p -> p[0] <= 0.001f }) it.add(0, floatArrayOf(0f, 0f)); if (it.none { p -> p[0] >= 0.999f }) it.add(floatArrayOf(1f, 1f))
        }
        private val col = when (ch) { "r" -> 0xFFFF6B6B.toInt(); "g" -> 0xFF5BE37D.toInt(); "b" -> 0xFF5AA8FF.toInt(); else -> Color.WHITE }
        private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF; strokeWidth = UiKit.dpf(ctx, 1f) }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; strokeWidth = UiKit.dpf(ctx, 3f); style = Paint.Style.STROKE }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFCC565.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = UiKit.dpf(ctx, 2f) }
        private val bgp = Paint().apply { color = UiKit.SURFACE }
        private val pad = UiKit.dpf(ctx, 14f)
        private val curvePath = Path()
        private var drag = -1; private var lastTap = 0L; private var lastTapIdx = -1
        val points: List<Float> get() = pts.flatMap { listOf(it[0], it[1]) }

        private fun box(): FloatArray { val s = minOf(width, height) - 2 * pad; val l = (width - s) / 2f; val t = (height - s) / 2f; return floatArrayOf(l, t, s) }
        override fun onDraw(c: Canvas) {
            val (l, t, s) = box().let { Triple(it[0], it[1], it[2]) }
            c.drawRect(l, t, l + s, t + s, bgp)
            for (i in 0..4) { val v = s * i / 4; c.drawLine(l + v, t, l + v, t + s, grid); c.drawLine(l, t + v, l + s, t + v, grid) }
            c.drawLine(l, t + s, l + s, t, grid)
            val tab = V148Grade.curveTable(points, 96)
            val path = curvePath.apply { reset() }
            tab.forEachIndexed { i, y -> val x = l + s * i / (tab.size - 1); val yy = t + s * (1 - y); if (i == 0) path.moveTo(x, yy) else path.lineTo(x, yy) }
            c.drawPath(path, line)
            for (p in pts) { val x = l + s * p[0]; val y = t + s * (1 - p[1]); c.drawCircle(x, y, UiKit.dpf(context, 9f), dot); c.drawCircle(x, y, UiKit.dpf(context, 9f), ring) }
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val (l, t, s) = box().let { Triple(it[0], it[1], it[2]) }
            val x = ((e.x - l) / s).coerceIn(0f, 1f); val y = (1 - (e.y - t) / s).coerceIn(0f, 1f)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    drag = pts.indices.minByOrNull { hypot((pts[it][0] - x) * s, (pts[it][1] - y) * s) }?.takeIf { hypot((pts[it][0] - x) * s, (pts[it][1] - y) * s) < UiKit.dpf(context, 28f) } ?: -1
                    val now = e.eventTime
                    if (drag >= 0 && drag == lastTapIdx && now - lastTap < 300 && drag != 0 && drag != pts.size - 1) { pts.removeAt(drag); drag = -1; lastTapIdx = -1; invalidate(); onChange(points, true); return true }
                    lastTap = now; lastTapIdx = drag
                    if (drag < 0 && pts.size < 6) { pts.add(floatArrayOf(x, y)); pts.sortBy { it[0] }; drag = pts.indexOfFirst { it[0] == x }; invalidate(); onChange(points, false) }
                }
                MotionEvent.ACTION_MOVE -> if (drag >= 0) {
                    val p = pts[drag]
                    p[0] = when (drag) { 0 -> 0f; pts.size - 1 -> 1f; else -> x.coerceIn(pts[drag - 1][0] + 0.03f, pts[drag + 1][0] - 0.03f) }
                    p[1] = y; invalidate(); onChange(points, false)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (drag >= 0) onChange(points, true); drag = -1 }
            }
            return true
        }
    }
}

/** Picks his .cube LUT with the system file picker (ACTION_OPEN_DOCUMENT) from any screen, without the Studio forwarding results. */
class V148LutPick : Activity() {
    companion object {
        private var cb: ((Result<Pair<String, String>>) -> Unit)? = null
        fun pick(act: Activity, done: (Result<Pair<String, String>>) -> Unit) { cb = done; act.startActivity(Intent(act, V148LutPick::class.java)) }
    }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b == null) try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 7)
        } catch (e: Exception) { finishWith(Result.failure(e)) }
    }
    @Deprecated("platform API") override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri? = data?.data
        if (resultCode != RESULT_OK || uri == null) return finishWith(null)
        val app = applicationContext
        Thread {
            val r = try { Result.success(V148Enhance.importLut(app, uri)) } catch (e: Throwable) { Result.failure<Pair<String, String>>(Exception(e.message ?: "LUT nahi chala")) }
            runOnUiThread { finishWith(r) }
        }.start()
    }
    private fun finishWith(r: Result<Pair<String, String>>?) { val c = cb; cb = null; finish(); if (r != null) c?.invoke(r) }
}
