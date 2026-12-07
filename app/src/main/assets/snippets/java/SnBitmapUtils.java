package __PKG__;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import java.io.File;
import java.io.FileOutputStream;

/** Small Bitmap helpers. */
public final class SnBitmapUtils {
    private SnBitmapUtils() {}

    /** Scale so the longest side is maxSide px (keeps ratio). */
    public static Bitmap scaleTo(Bitmap src, int maxSide) {
        int w = src.getWidth(), h = src.getHeight();
        float s = Math.min(1f, (float) maxSide / Math.max(w, h));
        if (s >= 1f) return src;
        return Bitmap.createScaledBitmap(src, Math.round(w * s), Math.round(h * s), true);
    }

    public static Bitmap rotate(Bitmap src, float degrees) {
        Matrix m = new Matrix();
        m.postRotate(degrees);
        return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
    }

    public static boolean saveJpg(Bitmap bmp, File out) {
        try {
            FileOutputStream fos = new FileOutputStream(out);
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            fos.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
