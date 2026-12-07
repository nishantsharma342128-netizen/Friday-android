package __PKG__;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;

/** Online / WiFi checks (needs ACCESS_NETWORK_STATE). */
public final class SnNetworkStatus {
    private SnNetworkStatus() {}

    private static NetworkCapabilities caps(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null || Build.VERSION.SDK_INT < 23) return null;
        Network n = cm.getActiveNetwork();
        return n == null ? null : cm.getNetworkCapabilities(n);
    }

    public static boolean isOnline(Context c) {
        NetworkCapabilities nc = caps(c);
        return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    public static boolean isWifi(Context c) {
        NetworkCapabilities nc = caps(c);
        return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    public static String describe(Context c) {
        if (!isOnline(c)) return "Offline";
        return isWifi(c) ? "WiFi" : "Mobile data";
    }
}
