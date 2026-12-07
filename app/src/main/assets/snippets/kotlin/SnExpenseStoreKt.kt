package __PKG__

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persists a list of expenses as a JSON array in SharedPreferences. */
object SnExpenseStoreKt {
    data class SnExpense(val title: String, val amount: Double, val time: Long)

    private const val KEY = "sn_expenses"

    fun load(c: Context): MutableList<SnExpense> {
        val raw = c.getSharedPreferences("app", Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val out = mutableListOf<SnExpense>()
        try {
            val a = JSONArray(raw)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(SnExpense(o.optString("t"), o.optDouble("a", 0.0), o.optLong("ts")))
            }
        } catch (e: Exception) { }
        return out
    }

    fun save(c: Context, list: List<SnExpense>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("t", it.title).put("a", it.amount).put("ts", it.time)) }
        c.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply()
    }

    fun add(c: Context, title: String, amount: Double) {
        val l = load(c)
        l.add(0, SnExpense(title, amount, System.currentTimeMillis()))
        save(c, l)
    }

    fun total(c: Context) = load(c).sumOf { it.amount }
}
