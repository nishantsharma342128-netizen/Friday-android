package __PKG__

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.AdapterView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * ISHA Design Kit helpers (no libraries). Call UiKit.theme(this) before super.onCreate(),
 * and UiKit.polish(this) after setContentView(): pressed buttons/cards shrink a little,
 * screens fade + slide in. UiKit.snack(this, "Saved") shows a rounded message at the bottom.
 */
object UiKit {
    @JvmStatic fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("app", Context.MODE_PRIVATE)

    /** Dark if the user chose it (◐), otherwise follow the phone. */
    @JvmStatic fun isDark(c: Context): Boolean {
        val p = prefs(c)
        if (p.contains("dark")) return p.getBoolean("dark", false)
        return (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    /** Call before super.onCreate(). */
    @JvmStatic fun theme(a: Activity) {
        a.setTheme(if (isDark(a)) R.style.AppTheme_Dark else R.style.KitLight)
    }

    @JvmStatic fun toggleDark(a: Activity) {
        prefs(a).edit().putBoolean("dark", !isDark(a)).apply()
        a.recreate()
    }

    @JvmStatic fun dp(c: Context, v: Float): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    /** Press feedback + entrance animation for the whole screen. Call after setContentView(). */
    @JvmStatic fun polish(a: Activity) {
        val content = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        pressAll(content)
        val root = if (content.childCount > 0) content.getChildAt(0) else null
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) enter(root.getChildAt(i), 40L * i)
        } else if (root != null) {
            enter(root, 0)
        }
    }

    /** Every clickable view in the tree shrinks a little while pressed. */
    @JvmStatic fun pressAll(v: View) {
        if (v is AdapterView<*>) return
        if (v.isClickable && !(v is ViewGroup && v.childCount > 6)) press(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) pressAll(v.getChildAt(i))
    }

    @JvmStatic fun press(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(OvershootInterpolator(2f)).start()
            }
            false
        }
    }

    /** Fade + slide up. */
    @JvmStatic fun enter(v: View, delayMs: Long) {
        v.alpha = 0f
        v.translationY = dp(v.context, 18f).toFloat()
        v.animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(320)
            .setInterpolator(DecelerateInterpolator(1.6f)).start()
    }

    /** Small pop (e.g. a counter number changing). */
    @JvmStatic fun pop(v: View) {
        v.scaleX = 0.85f
        v.scaleY = 0.85f
        v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start()
    }

    /** A rounded message that slides up from the bottom (nicer than a Toast). */
    @JvmStatic fun snack(a: Activity, text: CharSequence) {
        val content = a.findViewById<FrameLayout>(android.R.id.content) ?: return
        val t = TextView(a)
        t.text = text
        t.setTextColor(0xFFFFFFFF.toInt())
        t.textSize = 14f
        t.setPadding(dp(a, 20f), dp(a, 14f), dp(a, 20f), dp(a, 14f))
        val bg = GradientDrawable()
        bg.setColor(0xF01E293B.toInt())
        bg.cornerRadius = dp(a, 16f).toFloat()
        t.background = bg
        t.elevation = dp(a, 10f).toFloat()
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        lp.setMargins(dp(a, 16f), 0, dp(a, 16f), dp(a, 24f))
        content.addView(t, lp)
        t.translationY = dp(a, 80f).toFloat()
        t.alpha = 0f
        t.animate().translationY(0f).alpha(1f).setDuration(250).start()
        t.postDelayed({
            t.animate().translationY(dp(t.context, 80f).toFloat()).alpha(0f).setDuration(220)
                .withEndAction { content.removeView(t) }.start()
        }, 2200)
    }

    /** A list row built in code: emoji avatar circle, title, subtitle, chevron. */
    @JvmStatic fun row(c: Context, emoji: String, title: String, subtitle: String?, chevron: Boolean): LinearLayout {
        val row = LinearLayout(c, null, 0, R.style.Kit_ListRow)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.minimumHeight = dp(c, 72f)
        row.isClickable = true
        row.isFocusable = true
        val av = TextView(c, null, 0, R.style.Kit_Avatar)
        av.text = emoji
        av.gravity = Gravity.CENTER
        row.addView(av, LinearLayout.LayoutParams(dp(c, 46f), dp(c, 46f)))
        val texts = LinearLayout(c)
        texts.orientation = LinearLayout.VERTICAL
        val tl = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        tl.leftMargin = dp(c, 14f)
        val t1 = TextView(c, null, 0, R.style.Kit_Subtitle)
        t1.text = title
        texts.addView(t1)
        if (!subtitle.isNullOrEmpty()) {
            val t2 = TextView(c, null, 0, R.style.Kit_Caption)
            t2.text = subtitle
            texts.addView(t2)
        }
        row.addView(texts, tl)
        if (chevron) {
            val ch = ImageView(c)
            ch.setImageResource(R.drawable.kit_ic_chevron)
            val cl = LinearLayout.LayoutParams(dp(c, 20f), dp(c, 20f))
            cl.leftMargin = dp(c, 8f)
            row.addView(ch, cl)
        }
        press(row)
        return row
    }

    /** Empty state: big emoji in a soft circle, title, hint. */
    @JvmStatic fun empty(c: Context, emoji: String, title: String, text: String): LinearLayout {
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(dp(c, 24f), dp(c, 32f), dp(c, 24f), dp(c, 32f))
        val e = TextView(c, null, 0, R.style.Kit_EmptyEmoji)
        e.text = emoji
        e.gravity = Gravity.CENTER
        box.addView(e, LinearLayout.LayoutParams(dp(c, 112f), dp(c, 112f)))
        val t = TextView(c, null, 0, R.style.Kit_EmptyTitle)
        t.text = title
        t.gravity = Gravity.CENTER
        val tp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        tp.topMargin = dp(c, 16f)
        box.addView(t, tp)
        val s = TextView(c, null, 0, R.style.Kit_EmptyText)
        s.text = text
        s.gravity = Gravity.CENTER
        val sp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        sp.topMargin = dp(c, 6f)
        box.addView(s, sp)
        return box
    }

    /** A card container (rounded, soft shadow) built in code. */
    @JvmStatic fun card(c: Context): LinearLayout {
        val card = LinearLayout(c, null, 0, R.style.Kit_Card)
        card.orientation = LinearLayout.VERTICAL
        val p = dp(c, 16f)
        card.setPadding(p, p, p, p + dp(c, 2f))
        return card
    }
}
