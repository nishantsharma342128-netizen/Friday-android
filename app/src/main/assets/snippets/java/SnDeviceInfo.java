package __PKG__;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.DisplayMetrics;

/** Device + app info summary. */
public final class SnDeviceInfo {
    private SnDeviceInfo() {}

    public static String appVersion(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    public static String summary(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        return "Phone: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nAndroid: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nScreen: " + dm.widthPixels + "x" + dm.heightPixels + " @" + dm.densityDpi + "dpi"
                + "\nApp version: " + appVersion(c);
    }
}
