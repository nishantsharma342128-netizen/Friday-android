package __PKG__

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Saare notes ek JSON array mein SharedPreferences ke andar (naya sabse upar). */
object NoteStore {
    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun load(c: Context): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        try {
            val a = JSONArray(prefs(c).getString("notes", "[]"))
            for (i in 0 until a.length()) out.add(a.getJSONObject(i))
        } catch (e: Exception) {
        }
        return out
    }

    fun find(c: Context, id: Long): JSONObject? = load(c).firstOrNull { it.optLong("id") == id }

    fun save(c: Context, id: Long, title: String, body: String) {
        val a = JSONArray()
        a.put(JSONObject().put("id", id).put("title", title).put("body", body).put("at", System.currentTimeMillis()))
        for (n in load(c)) if (n.optLong("id") != id) a.put(n)
        prefs(c).edit().putString("notes", a.toString()).apply()
    }

    fun delete(c: Context, id: Long) {
        val a = JSONArray()
        for (n in load(c)) if (n.optLong("id") != id) a.put(n)
        prefs(c).edit().putString("notes", a.toString()).apply()
    }
}
