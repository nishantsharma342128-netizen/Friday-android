package __PKG__

import org.json.JSONArray
import org.json.JSONObject

/** org.json examples in Kotlin. */
object SnJsonKt {
    data class SnUser(val name: String, val age: Int)

    /** {"users":[{"name":"A","age":20}]} */
    fun parseUsers(json: String): List<SnUser> {
        val arr = try { JSONObject(json).optJSONArray("users") } catch (e: Exception) { null } ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SnUser(o.optString("name", "?"), o.optInt("age", 0))
        }
    }

    fun userJson(name: String, age: Int, hobbies: List<String> = emptyList()): String =
        JSONObject().put("name", name).put("age", age).put("hobbies", JSONArray(hobbies)).toString(2)
}
