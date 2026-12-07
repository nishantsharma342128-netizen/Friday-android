package com.nishant.jarvis

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Tiny view-builder helpers for the code-built screens (keeps the APK free of extra libraries). */
object Ui {
    fun dp(ctx: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    fun column(ctx: Context, pad: Int = 16) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, pad), dp(ctx, pad), dp(ctx, pad), dp(ctx, pad))
    }

    fun title(ctx: Context, s: String, size: Float = 22f) = TextView(ctx).apply {
        text = s
        setTextColor(ctx.getColor(R.color.cyan))
        textSize = size
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        letterSpacing = 0.12f
        setShadowLayer(12f, 0f, 0f, ctx.getColor(R.color.cyan))
        setPadding(0, dp(ctx, 8), 0, dp(ctx, 6))
    }

    fun section(ctx: Context, s: String) = TextView(ctx).apply {
        text = s.uppercase()
        setTextColor(ctx.getColor(R.color.teal))
        textSize = 12f
        typeface = Typeface.MONOSPACE
        letterSpacing = 0.15f
        setPadding(0, dp(ctx, 18), 0, dp(ctx, 6))
    }

    fun body(ctx: Context, s: String, dim: Boolean = false, size: Float = 14f) = TextView(ctx).apply {
        text = s
        setTextColor(ctx.getColor(if (dim) R.color.text_dim else R.color.text))
        textSize = size
        setLineSpacing(0f, 1.15f)
        setPadding(0, dp(ctx, 3), 0, dp(ctx, 3))
    }

    fun button(ctx: Context, s: String, onClick: (View) -> Unit) = Button(ctx).apply {
        text = s
        isAllCaps = false
        setTextColor(ctx.getColor(R.color.cyan))
        background = ctx.getDrawable(R.drawable.btn_hud)
        textSize = 14f
        minHeight = dp(ctx, 48)
        setOnClickListener(onClick)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(ctx, 8) }
    }

    fun field(ctx: Context, hint: String, value: String, password: Boolean = false) = EditText(ctx).apply {
        this.hint = hint
        setText(value)
        setTextColor(ctx.getColor(R.color.text))
        setHintTextColor(ctx.getColor(R.color.text_dim))
        background = ctx.getDrawable(R.drawable.field_hud)
        textSize = 14f
        isSingleLine = true
        inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_CLASS_TEXT
        minHeight = dp(ctx, 48)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(ctx, 4) }
    }

    fun toggle(ctx: Context, label: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 6), 0, dp(ctx, 6))
        }
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(body(ctx, label))
        if (sub != null) texts.addView(body(ctx, sub, dim = true, size = 12f))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(ctx).apply { isChecked = value; minHeight = dp(ctx, 48); setOnCheckedChangeListener { _, b -> onChange(b) } }
        row.addView(sw)
        return row
    }
}
