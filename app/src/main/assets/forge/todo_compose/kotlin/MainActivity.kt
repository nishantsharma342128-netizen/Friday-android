package __PKG__

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class Task(val text: String, val done: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("app", Context.MODE_PRIVATE)
        setContent {
            val start = kitDark(LocalContext.current)
            var dark by remember { mutableStateOf(start) }
            KitTheme(dark = dark) {
                TodoScreen(prefs, onToggleTheme = {
                    dark = !dark
                    prefs.edit().putBoolean("dark", dark).apply()
                })
            }
        }
    }
}

fun loadTasks(prefs: SharedPreferences): List<Task> {
    val out = mutableListOf<Task>()
    try {
        val a = JSONArray(prefs.getString("tasks", "[]"))
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            out.add(Task(o.optString("t"), o.optBoolean("d")))
        }
    } catch (e: Exception) {
    }
    return out
}

fun saveTasks(prefs: SharedPreferences, tasks: List<Task>) {
    val a = JSONArray()
    for (t in tasks) a.put(JSONObject().put("t", t.text).put("d", t.done))
    prefs.edit().putString("tasks", a.toString()).apply()
}

@Composable
fun TodoScreen(prefs: SharedPreferences, onToggleTheme: () -> Unit) {
    val tasks = remember { mutableStateListOf<Task>().apply { addAll(loadTasks(prefs)) } }
    var input by remember { mutableStateOf("") }
    var askDelete by remember { mutableStateOf(-1) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun changed() = saveTasks(prefs, tasks)

    fun add() {
        val t = input.trim()
        if (t.isEmpty()) {
            scope.launch { snackbar.showSnackbar("Pehle kuch likho") }
            return
        }
        tasks.add(0, Task(t, false))
        input = ""
        changed()
        scope.launch { snackbar.showSnackbar("Kaam add ho gaya ✅") }
    }

    val left = tasks.count { !it.done }
    val progress = if (tasks.isEmpty()) 0f else (tasks.size - left).toFloat() / tasks.size

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) }
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding())) {
            GradientHeader(
                title = "Todo",
                subtitle = "Aaj ke kaam ✨",
                actions = { HeaderAction(if (MaterialTheme.colorScheme.background.red < 0.5f) "☀️" else "🌙", onToggleTheme) }
            ) {
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatChip("$left", "baaki", onHeader = true)
                    StatChip("${tasks.size - left}", "ho gaye", onHeader = true)
                    StatChip("${tasks.size}", "total", onHeader = true)
                }
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(end = 8.dp).height(8.dp).clip(RoundedCornerShape(8.dp)),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.25f)
                )
                Spacer(Modifier.height(14.dp))
            }
            AppCard(modifier = Modifier.padding(horizontal = 16.dp).offset(y = (-22).dp), padding = 10.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KitTextField(
                        value = input,
                        onValueChange = { input = it },
                        label = "Naya kaam",
                        placeholder = "Kya karna hai?",
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    PrimaryButton("＋ Add", onClick = { add() })
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("Tasks", Modifier.weight(1f))
                TextButton(onClick = {
                    tasks.removeAll { it.done }
                    changed()
                }) { Text("Done wale hatao") }
            }
            if (tasks.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState("📝", "Sab kaam ho gaye 🎉", "Upar likho aur Add dabao")
                }
            } else {
                LazyColumn(
                    contentPadding = KitContentPadding,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(tasks) { index, task ->
                        AnimatedItem(index) {
                            ListRow(
                                title = task.text,
                                subtitle = if (task.done) "Ho gaya ✓" else "Tap = done · dabaye rakho = delete",
                                modifier = Modifier.alpha(if (task.done) 0.6f else 1f),
                                onClick = {
                                    tasks[index] = task.copy(done = !task.done)
                                    changed()
                                },
                                onLongClick = { askDelete = index },
                                trailing = {
                                    Checkbox(
                                        checked = task.done,
                                        onCheckedChange = { checked ->
                                            tasks[index] = task.copy(done = checked)
                                            changed()
                                        },
                                        colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (askDelete >= 0 && askDelete < tasks.size) {
        AlertDialog(
            onDismissRequest = { askDelete = -1 },
            title = { Text("Delete karein?") },
            text = { Text(tasks[askDelete].text) },
            shape = RoundedCornerShape(24.dp),
            confirmButton = {
                TextButton(onClick = {
                    tasks.removeAt(askDelete)
                    askDelete = -1
                    changed()
                }) { Text("Delete", color = Kit.Danger) }
            },
            dismissButton = { TextButton(onClick = { askDelete = -1 }) { Text("Cancel") } }
        )
    }
}
