package __PKG__;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;

/** Saves a List<String> as a JSON array inside SharedPreferences. */
public final class SnJsonListStore {
    private SnJsonListStore() {}

    public static void save(Context c, String key, List<String> items) {
        JSONArray a = new JSONArray();
        for (String s : items) a.put(s);
        c.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString(key, a.toString()).apply();
    }

    public static List<String> load(Context c, String key) {
        List<String> out = new ArrayList<>();
        String raw = c.getSharedPreferences("app", Context.MODE_PRIVATE).getString(key, "[]");
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }
}
