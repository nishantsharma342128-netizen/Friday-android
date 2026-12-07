package __PKG__;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/** Check / request dangerous permissions (also declare them in the manifest). */
public final class SnPermissions {
    public static final int REQ = 4103;

    private SnPermissions() {}

    public static boolean has(Context c, String perm) {
        return Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasAll(Context c, String... perms) {
        for (String p : perms) if (!has(c, p)) return false;
        return true;
    }

    public static void ask(Activity a, String... perms) {
        if (Build.VERSION.SDK_INT >= 23) a.requestPermissions(perms, REQ);
    }

    /** Call from onRequestPermissionsResult; true if everything was granted. */
    public static boolean granted(int requestCode, int[] results) {
        if (requestCode != REQ || results.length == 0) return false;
        for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }
}
