package __PKG__;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Opens the system share sheet. */
public final class SnShare {
    private SnShare() {}

    public static void text(Context c, String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text);
        Intent ch = Intent.createChooser(i, "Share karo");
        ch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(ch);
    }

    /** Share a content:// uri (e.g. from image picker). */
    public static void uri(Context c, Uri uri, String mime) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent ch = Intent.createChooser(i, "Share karo");
        ch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(ch);
    }
}
