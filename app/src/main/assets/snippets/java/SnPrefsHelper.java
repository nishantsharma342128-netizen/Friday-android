package __PKG__;

import android.content.Context;
import android.content.SharedPreferences;

/** Simple key-value storage wrapper over SharedPreferences ("app" file). */
public final class SnPrefsHelper {
    private SnPrefsHelper() {}

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("app", Context.MODE_PRIVATE);
    }

    public static void put(Context c, String key, String value) { p(c).edit().putString(key, value).apply(); }
    public static void putInt(Context c, String key, int value) { p(c).edit().putInt(key, value).apply(); }
    public static void putBool(Context c, String key, boolean value) { p(c).edit().putBoolean(key, value).apply(); }

    public static String get(Context c, String key, String def) { return p(c).getString(key, def); }
    public static int getInt(Context c, String key, int def) { return p(c).getInt(key, def); }
    public static boolean getBool(Context c, String key, boolean def) { return p(c).getBoolean(key, def); }

    public static void remove(Context c, String key) { p(c).edit().remove(key).apply(); }
    public static void clearAll(Context c) { p(c).edit().clear().apply(); }
}
