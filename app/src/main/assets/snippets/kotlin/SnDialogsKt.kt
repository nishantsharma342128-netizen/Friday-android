package __PKG__

import android.app.AlertDialog
import android.content.Context
import android.widget.EditText

/** AlertDialog helpers with lambdas. */
object SnDialogsKt {
    fun confirm(c: Context, title: String, message: String = "", onYes: () -> Unit) {
        AlertDialog.Builder(c)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Haan") { _, _ -> onYes() }
            .setNegativeButton("Nahi", null)
            .show()
    }

    fun input(c: Context, title: String, prefill: String = "", onText: (String) -> Unit) {
        val box = EditText(c)
        box.setText(prefill)
        val pad = (20 * c.resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad / 2, pad, pad / 2)
        AlertDialog.Builder(c)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                val t = box.text.toString().trim()
                if (t.isNotEmpty()) onText(t)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun choose(c: Context, title: String, items: Array<String>, onPick: (Int) -> Unit) {
        AlertDialog.Builder(c).setTitle(title).setItems(items) { _, which -> onPick(which) }.show()
    }
}
