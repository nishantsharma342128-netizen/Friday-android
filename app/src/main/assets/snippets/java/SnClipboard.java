package __PKG__;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

/** Copy / paste plain text. */
public final class SnClipboard {
    private SnClipboard() {}

    public static void copy(Context c, String text) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", text));
    }

    public static String paste(Context c) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip().getItemCount() == 0) return "";
        CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(c);
        return t == null ? "" : t.toString();
    }
}
