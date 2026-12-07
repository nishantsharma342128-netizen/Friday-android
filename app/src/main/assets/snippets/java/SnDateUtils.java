package __PKG__;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Date formatting helpers. */
public final class SnDateUtils {
    private SnDateUtils() {}

    public static String now(String pattern) { return format(System.currentTimeMillis(), pattern); }

    public static String format(long millis, String pattern) {
        return new SimpleDateFormat(pattern, Locale.getDefault()).format(new Date(millis));
    }

    /** "abhi", "5 min pehle", "3 ghante pehle", "2 din pehle". */
    public static String ago(long millis) {
        long s = (System.currentTimeMillis() - millis) / 1000;
        if (s < 60) return "abhi";
        if (s < 3600) return (s / 60) + " min pehle";
        if (s < 86400) return (s / 3600) + " ghante pehle";
        return (s / 86400) + " din pehle";
    }

    public static long daysBetween(long a, long b) { return Math.abs(b - a) / 86400000L; }

    /** 75 -> "01:15" (mm:ss) */
    public static String mmss(long seconds) {
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }
}
