package __PKG__

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager

object SnUiExtKt {
    fun Int.dpToPx(c: Context): Int = (this * c.resources.displayMetrics.density).toInt()

    fun View.show() { visibility = View.VISIBLE }
    fun View.hide() { visibility = View.GONE }
    fun View.showIf(cond: Boolean) { visibility = if (cond) View.VISIBLE else View.GONE }

    fun Activity.hideKeyboard() {
        val v = currentFocus ?: window.decorView
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    /** Ignores taps that come faster than 600 ms (double-tap protection). */
    fun View.onSafeClick(action: (View) -> Unit) {
        var last = 0L
        setOnClickListener {
            val now = System.currentTimeMillis()
            if (now - last > 600) { last = now; action(it) }
        }
    }
}
