package __PKG__

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Builds a simple input -> result screen without any layout XML. */
object SnBuildUiKt {
    fun form(c: Context, title: String = "Naam likho", onSubmit: (String) -> String): View {
        val d = c.resources.displayMetrics.density
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((24 * d).toInt(), (48 * d).toInt(), (24 * d).toInt(), 0)
        }
        val head = TextView(c).apply { text = title; textSize = 22f }
        val input = EditText(c).apply { hint = "Yahan likho" }
        val result = TextView(c).apply { textSize = 18f; setPadding(0, (16 * d).toInt(), 0, 0) }
        val btn = Button(c).apply {
            text = "OK"
            setOnClickListener { result.text = onSubmit(input.text.toString().trim()) }
        }
        root.addView(head)
        root.addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(btn)
        root.addView(result)
        return root
    }
}
