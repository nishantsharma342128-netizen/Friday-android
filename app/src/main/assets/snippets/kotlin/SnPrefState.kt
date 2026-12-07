package __PKG__

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.platform.LocalContext

/** A String state that writes itself to SharedPreferences("app") on every change. */
class SnPrefState(private val ctx: Context, private val key: String, initial: String) : MutableState<String> {
    private val inner = mutableStateOf(ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getString(key, initial) ?: initial)
    override var value: String
        get() = inner.value
        set(v) {
            inner.value = v
            ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString(key, v).apply()
        }
    override fun component1() = value
    override fun component2(): (String) -> Unit = { value = it }
}

@Composable
fun snRememberPref(key: String, initial: String): MutableState<String> {
    val ctx = LocalContext.current.applicationContext
    return remember(key) { SnPrefState(ctx, key, initial) }
}

/** Loads a list stored as lines; call snSavePrefList after changes. */
fun snLoadPrefList(ctx: Context, key: String): SnapshotStateList<String> =
    (ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getString(key, "") ?: "")
        .split("\n").filter { it.isNotEmpty() }.toMutableStateList()

fun snSavePrefList(ctx: Context, key: String, list: List<String>) =
    ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString(key, list.joinToString("\n")).apply()
