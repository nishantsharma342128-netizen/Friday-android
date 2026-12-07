package com.nishant.jarvis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/**
 * v1.11 simple UI kit (Nishant: "buttons aur sara UI jo samajh aye"). Dark teal surfaces, ONE orange primary button per
 * screen pinned at the bottom, big touch targets (primary 60dp, secondary 56dp, rows >= 60dp, cards >= 98dp),
 * text never below 13sp. Colours from the approved mockups (jarvis_ui_mockups/src). Ui.kt stays untouched.
 */
object UiKit {
    const val BG = 0xFF051B21.toInt()
    const val SURFACE = 0xFF0A343F.toInt()
    const val SURFACE2 = 0xFF0E4552.toInt()
    const val PRIMARY = 0xFF04717F.toInt()
    /** v1.24: "theme orange/blue kar" — his accent, app-wide on UiKit screens (default orange #FA963D). */
    val ACCENT: Int get() = try { HomeLook.look.accent } catch (_: Throwable) { 0xFFFA963D.toInt() }
    const val ON_ACCENT = 0xFF231200.toInt()
    const val TEXT = 0xFFF4F8F8.toInt()
    const val DIM = 0xFFA6C8CD.toInt()
    const val OK = 0xFF3DDC97.toInt()
    const val ERR = 0xFFFF7A6B.toInt()
    const val WARN_BG = 0xFF2A1D0E.toInt()
    const val OK_BG = 0xFF0B3A31.toInt()
    const val STROKE = 0xFF12505C.toInt()
    const val STROKE2 = 0xFF1B8A97.toInt()
    const val DASH = 0xFF2A6A76.toInt()
    const val TODO = 0xFF1D4C56.toInt()

    /** v1.24 "text bada kar": 0.85–1.45 on every UiKit text. */
    fun textScale(): Float = try { HomeLook.look.textScale } catch (_: Throwable) { 1f }
    fun dp(ctx: Context, v: Int) = Ui.dp(ctx, v)
    fun dpf(ctx: Context, v: Float) = v * ctx.resources.displayMetrics.density

    fun bg(ctx: Context, color: Int, radiusDp: Int, stroke: Int = 0, strokeDp: Float = 0f, dashed: Boolean = false) = GradientDrawable().apply {
        setColor(color); cornerRadius = dpf(ctx, radiusDp.toFloat())
        if (stroke != 0 && strokeDp > 0) { if (dashed) setStroke(dpf(ctx, strokeDp).toInt().coerceAtLeast(2), stroke, dpf(ctx, 7f), dpf(ctx, 5f)) else setStroke(dpf(ctx, strokeDp).toInt().coerceAtLeast(1), stroke) }
    }

    private fun mp() = ViewGroup.LayoutParams.MATCH_PARENT
    private fun wc() = ViewGroup.LayoutParams.WRAP_CONTENT
    fun lp(ctx: Context, top: Int = 0, h: Int = -2) = LinearLayout.LayoutParams(mp(), if (h == -2) wc() else dp(ctx, h)).apply { topMargin = dp(ctx, top) }

    fun text(ctx: Context, s: CharSequence, sp: Float = 16f, color: Int = TEXT, bold: Boolean = false, black: Boolean = false) = TextView(ctx).apply {
        text = s; textSize = maxOf(13f, sp) * textScale(); setTextColor(color); setLineSpacing(0f, 1.15f)
        typeface = when { black -> Typeface.create("sans-serif-black", Typeface.NORMAL); bold -> Typeface.DEFAULT_BOLD; else -> Typeface.DEFAULT }
    }
    fun title(ctx: Context, s: String) = text(ctx, s, 24f, TEXT, black = true).apply { setPadding(0, dp(ctx, 14), 0, dp(ctx, 2)) }
    fun label(ctx: Context, s: String) = text(ctx, s, 16f, TEXT, bold = true)
    fun helper(ctx: Context, s: String) = text(ctx, s, 14f, DIM)
    fun section(ctx: Context, s: String) = text(ctx, s.uppercase(), 13f, ACCENT, bold = true).apply { letterSpacing = 0.08f; setPadding(0, dp(ctx, 18), 0, dp(ctx, 6)) }

    fun column(ctx: Context, padH: Int = 18, padV: Int = 8) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(ctx, padH), dp(ctx, padV), dp(ctx, padH), dp(ctx, padV))
    }

    /** 56dp bar: round 48dp "‹" back + 20sp bold title (+ optional view on the right). */
    fun appBar(ctx: Context, title: String, onBack: (() -> Unit)?, right: View? = null): LinearLayout {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(ctx, 56) }
        if (onBack != null) row.addView(TextView(ctx).apply {
            text = "‹"; textSize = 26f; setTextColor(TEXT); gravity = Gravity.CENTER; background = bg(ctx, SURFACE, 24)
            contentDescription = "Peeche"; setOnClickListener { onBack() }
        }, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)).apply { marginEnd = dp(ctx, 12) })
        row.addView(text(ctx, title, 20f, TEXT, bold = true), LinearLayout.LayoutParams(0, wc(), 1f))
        if (right != null) row.addView(right)
        return row
    }

    /** "1 Video chuno · 2 Style chuno · 3 Export" with done / current / todo circles. */
    fun stepper(ctx: Context, current: Int, labels: List<String> = listOf("Video chuno", "Style chuno", "Export")): View {
        val row = object : LinearLayout(ctx) {
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = dpf(ctx, 3f) }
            init { setWillNotDraw(false) }
            override fun onDraw(c: Canvas) {
                val n = childCount; if (n < 2) return
                val y = paddingTop + dpf(ctx, 18f)
                for (i in 0 until n - 1) {
                    val a = getChildAt(i); val b = getChildAt(i + 1)
                    line.color = if (i + 1 < current) PRIMARY else TODO
                    c.drawLine(a.left + a.width / 2f + dpf(ctx, 22f), y, b.left + b.width / 2f - dpf(ctx, 22f), y, line)
                }
            }
        }.apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(ctx, 6), 0, dp(ctx, 6)) }
        for ((i, l) in labels.withIndex()) {
            val n = i + 1
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            col.addView(TextView(ctx).apply {
                text = if (n < current) "✓" else "$n"; gravity = Gravity.CENTER; textSize = 16f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (n == current) ON_ACCENT else TEXT)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(when { n < current -> PRIMARY; n == current -> ACCENT; else -> TODO }) }
            }, LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36)))
            col.addView(text(ctx, l, 13f, if (n == current) TEXT else DIM, bold = n == current).apply { gravity = Gravity.CENTER })
            row.addView(col, LinearLayout.LayoutParams(0, wc(), 1f))
        }
        return row
    }

    /** Home card: 64dp icon tile + 20sp title + helper + accent "›". */
    fun bigCard(ctx: Context, emoji: String, title: String, helper: String, hero: Boolean = false, onClick: () -> Unit): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(ctx, 98)
            setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
            background = if (hero) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(PRIMARY, SURFACE)).apply { cornerRadius = dpf(ctx, 20f); setStroke(dp(ctx, 2), STROKE2) }
                         else bg(ctx, SURFACE, 20, STROKE, 1.5f)
            isClickable = true; isFocusable = true; contentDescription = title
            setOnClickListener { onClick() }
        }
        row.addView(TextView(ctx).apply { text = emoji; textSize = 30f; gravity = Gravity.CENTER; background = bg(ctx, if (hero) 0x33000000 else PRIMARY, 16) },
            LinearLayout.LayoutParams(dp(ctx, 64), dp(ctx, 64)).apply { marginEnd = dp(ctx, 14) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(ctx, title, 20f, TEXT, black = true))
        texts.addView(text(ctx, helper, 14f, if (hero) 0xFFD8EEF0.toInt() else DIM))
        row.addView(texts, LinearLayout.LayoutParams(0, wc(), 1f))
        row.addView(text(ctx, "›", 30f, ACCENT, bold = true).apply { setPadding(dp(ctx, 8), 0, 0, 0) })
        return row.also { it.layoutParams = lp(ctx, 12) }
    }

    private fun btn(ctx: Context, s: String, h: Int, color: Int, txt: Int, stroke: Int, sp: Float, onClick: () -> Unit) = Button(ctx).apply {
        text = s; isAllCaps = false; textSize = sp; setTextColor(txt); typeface = Typeface.DEFAULT_BOLD
        background = bg(ctx, color, 16, stroke, if (stroke != 0) 1.5f else 0f); stateListAnimator = null
        minHeight = dp(ctx, h); minimumHeight = dp(ctx, h); setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0)
        setOnClickListener { onClick() }
        layoutParams = lp(ctx, 10, h)
    }
    fun primary(ctx: Context, s: String, onClick: () -> Unit): Button = btn(ctx, s, 60, ACCENT, ON_ACCENT, 0, 18f, onClick)
    fun secondary(ctx: Context, s: String, onClick: () -> Unit): Button = btn(ctx, s, 56, SURFACE2, TEXT, STROKE2, 16f, onClick)
    fun ghost(ctx: Context, s: String, onClick: () -> Unit): Button = btn(ctx, s, 52, Color.TRANSPARENT, DIM, 0, 15f, onClick)
    fun setEnabledLook(b: View, on: Boolean) { b.isEnabled = on; b.alpha = if (on) 1f else 0.4f }

    fun box(ctx: Context, warn: Boolean = false, ok: Boolean = false) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        background = when { warn -> bg(ctx, WARN_BG, 18, ACCENT, 1.5f); ok -> bg(ctx, OK_BG, 18, OK, 1.5f); else -> bg(ctx, SURFACE, 18, STROKE, 1.5f) }
        layoutParams = lp(ctx, 12)
    }

    enum class ChipKind { NORMAL, OK, WARN }
    fun chip(ctx: Context, s: String, kind: ChipKind = ChipKind.NORMAL) = text(ctx, s, 13f, when (kind) { ChipKind.OK -> OK; ChipKind.WARN -> ACCENT; else -> TEXT }, bold = true).apply {
        setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
        background = bg(ctx, when (kind) { ChipKind.OK -> 0xFF0C3B33.toInt(); ChipKind.WARN -> WARN_BG; else -> SURFACE2 }, 20,
            when (kind) { ChipKind.OK -> 0xFF1F7A5C.toInt(); ChipKind.WARN -> ACCENT; else -> STROKE2 }, 1f)
    }

    /** A wrapping row of chips (simple flow layout). */
    fun chips(ctx: Context, views: List<View>): View = FlowRow(ctx).apply { views.forEach { addView(it) } }

    class FlowRow(ctx: Context) : ViewGroup(ctx) {
        private val gap = Ui.dp(ctx, 8)
        override fun onMeasure(w: Int, h: Int) {
            val maxW = MeasureSpec.getSize(w) - paddingLeft - paddingRight
            var x = 0; var y = 0; var rowH = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i); if (c.visibility == GONE) continue
                measureChild(c, MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
                x += c.measuredWidth + gap; rowH = maxOf(rowH, c.measuredHeight)
            }
            setMeasuredDimension(MeasureSpec.getSize(w), y + rowH + paddingTop + paddingBottom)
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val maxW = r - l - paddingLeft - paddingRight
            var x = 0; var y = 0; var rowH = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i); if (c.visibility == GONE) continue
                if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
                c.layout(paddingLeft + x, paddingTop + y, paddingLeft + x + c.measuredWidth, paddingTop + y + c.measuredHeight)
                x += c.measuredWidth + gap; rowH = maxOf(rowH, c.measuredHeight)
            }
        }
    }

    private fun rowBase(ctx: Context, emoji: String, label: String, helper: String?): Pair<LinearLayout, LinearLayout> {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(ctx, 60)
            setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8)); background = bg(ctx, SURFACE, 16, STROKE, 1f)
            isClickable = true; isFocusable = true; contentDescription = label; layoutParams = lp(ctx, 8)
        }
        if (emoji.isNotEmpty()) row.addView(text(ctx, emoji, 20f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(ctx, 36), wc()).apply { marginEnd = dp(ctx, 8) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(ctx, label))
        if (!helper.isNullOrBlank()) texts.addView(helper(ctx, helper))
        row.addView(texts, LinearLayout.LayoutParams(0, wc(), 1f))
        return row to texts
    }

    /** Whole row flips the switch. */
    fun toggleRow(ctx: Context, emoji: String, label: String, helper: String?, value: Boolean, onChange: (Boolean) -> Unit): View {
        val (row, _) = rowBase(ctx, emoji, label, helper)
        val sw = Switch(ctx).apply { isChecked = value; contentDescription = label; setOnCheckedChangeListener { _, b -> onChange(b) } }
        row.addView(sw)
        row.setOnClickListener { sw.isChecked = !sw.isChecked }
        return row
    }

    /** Row with a value pill (accent text) and a tap action. */
    fun valueRow(ctx: Context, emoji: String, label: String, helper: String?, value: String, onClick: () -> Unit): View {
        val (row, _) = rowBase(ctx, emoji, label, helper)
        if (value.isNotEmpty()) row.addView(text(ctx, value, 14f, ACCENT, bold = true).apply { setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4)); background = bg(ctx, SURFACE2, 14) })
        row.addView(text(ctx, "›", 24f, ACCENT, bold = true).apply { setPadding(dp(ctx, 8), 0, 0, 0) })
        row.setOnClickListener { onClick() }
        return row
    }

    /** Dashed 58dp header; ▾/▴ toggles [content]'s visibility (content views are built up front). */
    fun expander(ctx: Context, title: String, content: View, open: Boolean = false, onToggle: ((Boolean) -> Unit)? = null): LinearLayout {
        val wrap = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutParams = lp(ctx, 12) }
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(ctx, 58)
            setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0); background = bg(ctx, Color.TRANSPARENT, 16, DASH, 1.5f, dashed = true)
            isClickable = true; contentDescription = title
        }
        val t = label(ctx, title); val arrow = text(ctx, if (open) "▴" else "▾", 18f, DIM, bold = true)
        head.addView(t, LinearLayout.LayoutParams(0, wc(), 1f)); head.addView(arrow)
        content.visibility = if (open) View.VISIBLE else View.GONE
        head.setOnClickListener {
            val nowOpen = content.visibility != View.VISIBLE
            content.visibility = if (nowOpen) View.VISIBLE else View.GONE
            arrow.text = if (nowOpen) "▴" else "▾"; onToggle?.invoke(nowOpen)
        }
        wrap.addView(head); wrap.addView(content)
        return wrap
    }

    fun field(ctx: Context, hint: String, value: String, password: Boolean = false) = EditText(ctx).apply {
        this.hint = hint; setText(value); setTextColor(TEXT); setHintTextColor(DIM); textSize = 16f; isSingleLine = true
        inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_CLASS_TEXT
        background = bg(ctx, BG, 14, STROKE2, 1.5f); setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0)
        minHeight = dp(ctx, 54); layoutParams = lp(ctx, 8)
    }

    /**
     * A screen: scrolling [body] + a [footer] pinned OUTSIDE the scroll, so the one orange button never scrolls away.
     * Returns (root, body, footer).
     */
    fun screen(ctx: Context): Triple<FrameLayout, LinearLayout, LinearLayout> {
        val root = FrameLayout(ctx).apply { setBackgroundColor(BG) }
        val scroll = ScrollView(ctx).apply { isFillViewport = true; clipToPadding = false }
        val body = column(ctx, 18, 6)
        scroll.addView(body)
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(ctx, 18), dp(ctx, 6), dp(ctx, 18), dp(ctx, 12)); setBackgroundColor(BG)
        }
        root.addView(scroll, FrameLayout.LayoutParams(mp(), mp()))
        root.addView(footer, FrameLayout.LayoutParams(mp(), wc(), Gravity.BOTTOM))
        footer.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> val h = v.height; if (scroll.paddingBottom != h) scroll.setPadding(0, 0, 0, h) }
        return Triple(root, body, footer)
    }

    /** Big percentage ring for export progress. */
    class RingView(ctx: Context) : View(ctx) {
        var progress = 0f; set(v) { field = v.coerceIn(0f, 1f); invalidate() }
        var sub: String = ""; set(v) { field = v; invalidate() }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = SURFACE; strokeWidth = Ui.dp(ctx, 16).toFloat() }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = ACCENT; strokeWidth = Ui.dp(ctx, 16).toFloat(); strokeCap = Paint.Cap.ROUND }
        private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEXT; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-black", Typeface.NORMAL); textSize = Ui.dp(ctx, 46).toFloat() }
        private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = DIM; textAlign = Paint.Align.CENTER; textSize = Ui.dp(ctx, 14).toFloat() }
        override fun onDraw(c: Canvas) {
            val s = minOf(width, height).toFloat(); val pad = track.strokeWidth
            val r = RectF((width - s) / 2 + pad, (height - s) / 2 + pad, (width + s) / 2 - pad, (height + s) / 2 - pad)
            c.drawArc(r, 0f, 360f, false, track)
            c.drawArc(r, -90f, 360f * progress, false, arc)
            c.drawText("${(progress * 100).toInt()}%", width / 2f, height / 2f + big.textSize / 3, big)
            if (sub.isNotEmpty()) c.drawText(sub, width / 2f, height / 2f + big.textSize / 3 + small.textSize * 1.6f, small)
        }
    }
}
