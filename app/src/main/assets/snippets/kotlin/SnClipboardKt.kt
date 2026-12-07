package __PKG__

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

object SnClipboardKt {
    fun copy(c: Context, text: String) {
        (c.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
            ?.setPrimaryClip(ClipData.newPlainText("text", text))
    }

    fun paste(c: Context): String {
        val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(c)?.toString() ?: ""
    }
}
