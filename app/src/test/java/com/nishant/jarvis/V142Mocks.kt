package com.nishant.jarvis

/** v1.42 mock provider answers (realistic free-model output, with the mistakes they make: missing imports, R import, wrong view type, material-icons, unescaped '). */
object MockKt {
    val CONTRACT = """{"name":"Water Tracker","files":[{"path":"kotlin/WaterStore.kt","what":"object: today's glass count, goal, history in SharedPreferences"},{"path":"kotlin/MainActivity.kt","what":"big count, +1 glass, reset, history button, dark toggle"},{"path":"kotlin/HistoryActivity.kt","what":"ListView of past days"},{"path":"res/layout/activity_main.xml","what":"main screen"},{"path":"res/layout/activity_history.xml","what":"history list"},{"path":"res/values/strings.xml","what":"texts"}],
"ids":{"activity_main":["txtCount","txtGoal","btnAdd","btnReset","btnHistory","btnTheme"],"activity_history":["listHistory","txtEmpty"]},"perms":[],"notes":"prefs 'app': count, goal, day, history (JSON array)"}"""
    val RES = """<<<NAME>>> Water Tracker
<<<PERMS>>> none
<<<SAY>>> Maine Water Tracker bana diya — har glass pe +1 dabao, history bhi dikhegi!
<<<FILE res/values/strings.xml>>>
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="add_glass">+1 Glass 💧</string>
    <string name="reset">Reset</string>
    <string name="history">History</string>
    <string name="goal_fmt">Goal: %1${'$'}d glass</string>
    <string name="empty">Abhi koi history nahi</string>
    <string name="dont_forget">Paani peena don't bhoolna & khush raho</string>
</resources>
<<<END>>>
<<<FILE res/layout/activity_main.xml>>>
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="?android:attr/colorBackground"
    android:fitsSystemWindows="true"
    android:gravity="center_horizontal"
    android:orientation="vertical"
    android:padding="24dp">

    <TextView
        android:id="@+id/btnTheme"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="end"
        android:padding="8dp"
        android:text="◐"
        android:textColor="?android:attr/textColorPrimary"
        android:textSize="24sp" />

    <TextView
        android:id="@+id/txtCount"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginTop="40dp"
        android:text="0"
        android:textColor="@color/forge_accent"
        android:textSize="96sp" />

    <TextView
        android:id="@+id/txtGoal"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:textColor="?android:attr/textColorSecondary"
        android:textSize="18sp" />

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginTop="8dp"
        android:text="@string/dont_forget"
        android:textColor="?android:attr/textColorSecondary" />

    <Button
        android:id="@+id/btnAdd"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="32dp"
        android:text="@string/add_glass"
        android:textSize="20sp" />

    <Button
        android:id="@+id/btnReset"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:text="@string/reset" />

    <Button
        android:id="@+id/btnHistory"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:text="@string/history" />
</LinearLayout>
<<<END>>>
<<<FILE res/layout/activity_history.xml>>>
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="?android:attr/colorBackground"
    android:fitsSystemWindows="true"
    android:orientation="vertical"
    android:padding="16dp">

    <TextView
        android:id="@+id/txtEmpty"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="@string/empty"
        android:textColor="?android:attr/textColorSecondary" />

    <ListView
        android:id="@+id/listHistory"
        android:layout_width="match_parent"
        android:layout_height="match_parent" />
</LinearLayout>
<<<END>>>"""
    val STORE = """<<<FILE kotlin/WaterStore.kt>>>
package com.nishant.watertracker

import android.content.Context
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object WaterStore {
    private fun prefs(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun today(): String = SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date())

    fun count(c: Context): Int {
        val p = prefs(c)
        val day = p.getString("day", "") ?: ""
        if (day != today()) {
            if (day.isNotEmpty()) addHistory(c, day + ": " + p.getInt("count", 0) + " glass")
            p.edit().putString("day", today()).putInt("count", 0).apply()
        }
        return p.getInt("count", 0)
    }

    fun add(c: Context): Int {
        val n = count(c) + 1
        prefs(c).edit().putInt("count", n).apply()
        return n
    }

    fun reset(c: Context) = prefs(c).edit().putInt("count", 0).apply()

    fun goal(c: Context): Int = prefs(c).getInt("goal", 8)

    fun history(c: Context): List<String> {
        val a = JSONArray(prefs(c).getString("history", "[]") ?: "[]")
        return (0 until a.length()).map { a.getString(it) }.reversed()
    }

    private fun addHistory(c: Context, line: String) {
        val a = JSONArray(prefs(c).getString("history", "[]") ?: "[]")
        a.put(line)
        prefs(c).edit().putString("history", a.toString()).apply()
    }
}
<<<END>>>"""
    val HISTORY = """<<<FILE kotlin/HistoryActivity.kt>>>
package com.nishant.watertracker

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView

class HistoryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        setTheme(if (prefs.getBoolean("dark", false)) R.style.AppTheme_Dark else R.style.AppTheme)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        val items = WaterStore.history(this)
        findViewById<ListView>(R.id.listHistory).adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
        findViewById<TextView>(R.id.txtEmpty).visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }
}
<<<END>>>"""
    val MAIN = """<<<FILE kotlin/MainActivity.kt>>>
package com.nishant.watertracker

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import com.nishant.watertracker.R

class MainActivity : Activity() {
    private lateinit var txtCount: TextView
    private lateinit var txtGoal: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        setTheme(if (prefs.getBoolean("dark", false)) R.style.AppTheme_Dark else R.style.AppTheme)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        txtCount = findViewById(R.id.txtCount)
        txtGoal = findViewById(R.id.txtGoal)
        findViewById<Button>(R.id.btnAdd).setOnClickListener {
            val n = WaterStore.add(this)
            if (n == WaterStore.goal(this)) Toast.makeText(this, "Goal poora! 💧", Toast.LENGTH_SHORT).show()
            show()
        }
        findViewById<Button>(R.id.btnReset).setOnClickListener { WaterStore.reset(this); show() }
        findViewById<Button>(R.id.btnHistory).setOnClickListener { startActivity(Intent(this, HistoryActivity::class.java)) }
        findViewById<Button>(R.id.btnTheme).setOnClickListener {
            prefs.edit().putBoolean("dark", !prefs.getBoolean("dark", false)).apply()
            recreate()
        }
        show()
    }

    private fun show() {
        txtCount.text = WaterStore.count(this).toString()
        txtGoal.text = getString(R.string.goal_fmt, WaterStore.goal(this))
    }
}
<<<END>>>"""
    val REPAIR = """<<<PATCH kotlin/MainActivity.kt>>>
<<<<<<< SEARCH
        findViewById<Button>(R.id.btnTheme).setOnClickListener {
=======
        findViewById<TextView>(R.id.btnTheme).setOnClickListener {
>>>> REPLACE
<<<END>>>"""
}

object MockCompose {
    val CONTRACT = """{"name":"Habit Streak","files":[{"path":"kotlin/HabitStore.kt","what":"Habit data class + JSON save in SharedPreferences"},{"path":"kotlin/MainActivity.kt","what":"ComponentActivity, theme, dark toggle"},{"path":"kotlin/HabitScreen.kt","what":"Scaffold, add field, LazyColumn of habit cards with streak"}],"ids":{},"perms":[],"notes":"HabitScreen(onTheme: () -> Unit); HabitStore.load/save"}"""
    val FILES = """<<<NAME>>> Habit Streak
<<<PERMS>>> none
<<<SAY>>> Maine Habit Streak bana diya — roz tick karo, streak badhti jayegi 🔥
<<<FILE kotlin/HabitStore.kt>>>
package com.nishant.habitstreak

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Habit(val name: String, val streak: Int, val doneToday: Boolean)

object HabitStore {
    fun load(c: Context): List<Habit> {
        val a = JSONArray(c.getSharedPreferences("app", Context.MODE_PRIVATE).getString("habits", "[]") ?: "[]")
        return (0 until a.length()).map { val o = a.getJSONObject(it); Habit(o.getString("n"), o.optInt("s"), o.optBoolean("d")) }
    }

    fun save(c: Context, list: List<Habit>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("n", it.name).put("s", it.streak).put("d", it.doneToday)) }
        c.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString("habits", a.toString()).apply()
    }
}
<<<END>>>
<<<FILE kotlin/MainActivity.kt>>>
package com.nishant.habitstreak

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFF10B981)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("app", MODE_PRIVATE)
        setContent {
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", false)) }
            MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Accent) else lightColorScheme(primary = Accent)) {
                HabitScreen(onTheme = { dark = !dark; prefs.edit().putBoolean("dark", dark).apply() })
            }
        }
    }
}
<<<END>>>
<<<FILE kotlin/HabitScreen.kt>>>
package com.nishant.habitstreak

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

@Composable
fun HabitScreen(onTheme: () -> Unit) {
    val context = LocalContext.current
    val habits = remember { mutableStateListOf<Habit>().apply { addAll(HabitStore.load(context)) } }
    var name by remember { mutableStateOf("") }
    fun save() = HabitStore.save(context, habits.toList())
    Scaffold(
        topBar = { TopAppBar(title = { Text("Habit Streak 🔥") }, actions = { TextButton(onClick = onTheme) { Text("◐") } }) },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                if (name.isNotBlank()) { habits.add(Habit(name.trim(), 0, false)); name = ""; save() }
            }) { Icon(Icons.Default.Add, contentDescription = "Add") }
        }
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).fillMaxSize()) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nayi aadat") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            if (habits.isEmpty()) Text("Abhi koi habit nahi — upar likho aur + dabao")
            LazyColumn {
                itemsIndexed(habits) { i, h ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(h.name, fontWeight = FontWeight.Bold)
                                Text("Streak: ${'$'}{h.streak} din")
                            }
                            Button(onClick = {
                                habits[i] = if (h.doneToday) h.copy(doneToday = false, streak = maxOf(0, h.streak - 1)) else h.copy(doneToday = true, streak = h.streak + 1)
                                save()
                            }) { Text(if (h.doneToday) "✓ Ho gaya" else "Aaj kiya") }
                            TextButton(onClick = { habits.removeAt(i); save() }) { Text("🗑") }
                        }
                    }
                }
            }
        }
    }
}
<<<END>>>"""
    val REPAIR = """<<<PATCH kotlin/HabitScreen.kt>>>
<<<<<<< SEARCH
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
=======
>>>> REPLACE
<<<<<<< SEARCH
            }) { Icon(Icons.Default.Add, contentDescription = "Add") }
=======
            }) { Text("+", fontSize = 26.sp) }
>>>> REPLACE
<<<END>>>"""
}
