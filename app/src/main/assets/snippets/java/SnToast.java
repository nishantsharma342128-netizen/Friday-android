package __PKG__;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** Toast from any thread (posts to main thread). */
public final class SnToast {
    private SnToast() {}

    public static void show(final Context c, final String msg) { show(c, msg, false); }

    public static void showLong(final Context c, final String msg) { show(c, msg, true); }

    private static void show(final Context c, final String msg, final boolean longer) {
        final Context app = c.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                Toast.makeText(app, msg, longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
            }
        });
    }
}
