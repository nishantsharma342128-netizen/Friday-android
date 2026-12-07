package __PKG__;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.widget.ImageView;

/** Pick an image with ACTION_GET_CONTENT; call handle() from onActivityResult. */
public final class SnImagePicker {
    public static final int REQ = 4101;

    private SnImagePicker() {}

    public static void open(Activity a) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        a.startActivityForResult(Intent.createChooser(i, "Photo chuno"), REQ);
    }

    /** Returns the picked Uri (or null) and shows it in target if given. */
    public static Uri handle(Activity a, int requestCode, int resultCode, Intent data, ImageView target) {
        if (requestCode != REQ || resultCode != Activity.RESULT_OK || data == null) return null;
        Uri uri = data.getData();
        if (uri != null && target != null) target.setImageURI(uri);
        return uri;
    }
}
