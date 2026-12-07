package __PKG__

import android.content.Context
import android.content.SharedPreferences

/** Key-value storage in the "app" SharedPreferences file. */
object SnPrefsKt {
    private fun p(c: Context): SharedPreferences = c.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun put(c: Context, key: String, value: String) = p(c).edit().putString(key, value).apply()
    fun putInt(c: Context, key: String, value: Int) = p(c).edit().putInt(key, value).apply()
    fun putBool(c: Context, key: String, value: Boolean) = p(c).edit().putBoolean(key, value).apply()

    fun get(c: Context, key: String, def: String = ""): String = p(c).getString(key, def) ?: def
    fun getInt(c: Context, key: String, def: Int = 0): Int = p(c).getInt(key, def)
    fun getBool(c: Context, key: String, def: Boolean = false): Boolean = p(c).getBoolean(key, def)

    fun remove(c: Context, key: String) = p(c).edit().remove(key).apply()
}
