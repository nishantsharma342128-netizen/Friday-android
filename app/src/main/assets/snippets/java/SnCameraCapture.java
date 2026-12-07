package __PKG__;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.provider.MediaStore;
import android.widget.ImageView;
import android.widget.Toast;

/** Opens the camera app; result is a small thumbnail bitmap. */
public final class SnCameraCapture {
    public static final int REQ = 4102;

    private SnCameraCapture() {}

    public static void open(Activity a) {
        try { a.startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ); }
        catch (ActivityNotFoundException e) { Toast.makeText(a, "Camera app nahi mila", Toast.LENGTH_SHORT).show(); }
    }

    public static Bitmap handle(int requestCode, int resultCode, Intent data, ImageView target) {
        if (requestCode != REQ || resultCode != Activity.RESULT_OK || data == null || data.getExtras() == null) return null;
        Object o = data.getExtras().get("data");
        if (!(o instanceof Bitmap)) return null;
        Bitmap bmp = (Bitmap) o;
        if (target != null) target.setImageBitmap(bmp);
        return bmp;
    }
}
