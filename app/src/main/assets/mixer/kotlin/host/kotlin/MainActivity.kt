package __PKG__

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

data class MxItem(val id: String, val emoji: String, val title: String)

/** Home screen made by ISHA App Mixer (JARVIS): a button for every screen you picked. */
class MainActivity : Activity() {
    companion object {
        val ITEMS = listOf<MxItem>(
/*@ITEMS*/
        )
        const val TABS = __TABS__
    }

    private lateinit var prefs: SharedPreferences
    private var darkAtStart = false

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        darkAtStart = UiKit.isDark(this)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
/*@GATE*/
        setContentView(R.layout.mx_home)
        findViewById<Button>(R.id.mx_theme).setOnClickListener { UiKit.toggleDark(this) }
        findViewById<Button>(R.id.mx_theme).text = if (darkAtStart) "☀️" else "🌙"
        findViewById<TextView>(R.id.mx_sub).text = "${ITEMS.size} screens · kisi pe tap karo ✨"
        val grid = findViewById<LinearLayout>(R.id.mx_grid)
        ITEMS.chunked(2).forEachIndexed { r, pair ->
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.addView(card(pair[0], r * 2), cell())
            if (pair.size > 1) row.addView(card(pair[1], r * 2 + 1), cell()) else row.addView(View(this), cell())
            grid.addView(row)
        }
        val tabs = findViewById<LinearLayout>(R.id.mx_tabs)
        if (TABS && ITEMS.isNotEmpty()) {
            tabs.visibility = View.VISIBLE
            tabs.addView(tab(MxItem("home", "🏠", "Home"), true), tabCell())
            ITEMS.take(4).forEach { tabs.addView(tab(it, false), tabCell()) }
        }
        UiKit.polish(this)
    }

    override fun onRestart() {
        super.onRestart()
        if (UiKit.isDark(this) != darkAtStart) recreate()
    }

    private fun cell(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp.setMargins(dp(6), dp(6), dp(6), dp(6))
        return lp
    }

    private fun tabCell(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp.setMargins(dp(3), 0, dp(3), 0)
        return lp
    }

    private fun attrColor(attr: Int): Int {
        val tv = TypedValue()
        theme.resolveAttribute(attr, tv, true)
        return tv.data
    }

    /** A feature card: emoji tile, title, "Kholo →". */
    private fun card(item: MxItem, index: Int): View {
        val c = LinearLayout(this, null, 0, R.style.Kit_Card_Clickable)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(16), dp(16), dp(18))
        val e = TextView(this, null, 0, R.style.Kit_IconTile)
        e.text = item.emoji
        e.gravity = Gravity.CENTER
        c.addView(e, LinearLayout.LayoutParams(dp(52), dp(52)))
        val t = TextView(this, null, 0, R.style.Kit_Subtitle)
        t.text = item.title
        val tl = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        tl.topMargin = dp(14)
        c.addView(t, tl)
        val s = TextView(this, null, 0, R.style.Kit_Caption)
        s.text = "Kholo  →"
        c.addView(s)
        c.setOnClickListener { open(item.id) }
        UiKit.press(c)
        UiKit.enter(c, 60L * index)
        return c
    }

    private fun tab(item: MxItem, selected: Boolean): TextView {
        val b = TextView(this, null, 0, R.style.Kit_Tab)
        b.text = "${item.emoji}\n${item.title}"
        b.gravity = Gravity.CENTER
        b.isClickable = true
        if (selected) {
            b.setBackgroundResource(R.drawable.kit_tab_selected)
            b.setTextColor(attrColor(R.attr.kitPrimary))
        }
        b.setOnClickListener { if (item.id != "home") open(item.id) }
        return b
    }

    private fun open(id: String) {
        val c = target(id) ?: return
        startActivity(Intent(this, c))
        if (TABS) overridePendingTransition(0, 0)
    }

    private fun target(id: String): Class<*>? = when (id) {
/*@ROUTES*/
        else -> null
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
}
