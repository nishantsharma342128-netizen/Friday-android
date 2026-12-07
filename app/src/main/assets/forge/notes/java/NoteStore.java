package __PKG__;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** All notes as one JSON array in SharedPreferences (newest first). */
public final class NoteStore {
    private NoteStore() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("app", Context.MODE_PRIVATE); }

    public static List<JSONObject> load(Context c) {
        List<JSONObject> out = new ArrayList<JSONObject>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("notes", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (Exception ignored) { }
        return out;
    }

    public static JSONObject find(Context c, long id) {
        for (JSONObject n : load(c)) if (n.optLong("id") == id) return n;
        return null;
    }

    public static void save(Context c, long id, String title, String body) {
        List<JSONObject> notes = load(c);
        JSONArray a = new JSONArray();
        try {
            a.put(new JSONObject().put("id", id).put("title", title).put("body", body).put("at", System.currentTimeMillis()));
            for (JSONObject n : notes) if (n.optLong("id") != id) a.put(n);
        } catch (Exception ignored) { }
        prefs(c).edit().putString("notes", a.toString()).apply();
    }

    public static void delete(Context c, long id) {
        JSONArray a = new JSONArray();
        for (JSONObject n : load(c)) if (n.optLong("id") != id) a.put(n);
        prefs(c).edit().putString("notes", a.toString()).apply();
    }
}
