package __PKG__;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Examples of reading and building JSON with org.json. */
public final class SnJsonParse {
    private SnJsonParse() {}

    /** {"users":[{"name":"A","age":20}, ...]} -> ["A (20)", ...] */
    public static List<String> names(String json) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray users = new JSONObject(json).optJSONArray("users");
            if (users == null) return out;
            for (int i = 0; i < users.length(); i++) {
                JSONObject u = users.getJSONObject(i);
                out.add(u.optString("name", "?") + " (" + u.optInt("age", 0) + ")");
            }
        } catch (JSONException ignored) { }
        return out;
    }

    public static String build(String name, int age, List<String> hobbies) {
        try {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("age", age);
            o.put("hobbies", new JSONArray(hobbies));
            return o.toString(2);
        } catch (JSONException e) {
            return "{}";
        }
    }
}
