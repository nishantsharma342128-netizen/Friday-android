package com.nishant.jarvis

/** v1.44 mock answers: per stack one "basic" free-model app (plain LinearLayout / Column, no kit) and the kit version the
 *  design rules ask for (used as the AI restyle answer and as a "followed the rules" generation). */
object MockV144 {
    fun contract(name: String, files: List<String>, xml: Boolean) = "{\"name\":\"" + name + "\",\"files\":[" + files.joinToString(",") { "{\"path\":\"" + it + "\",\"what\":\"screen\"}" } + "]," +
        "\"ids\":" + (if (xml) "{\"activity_main\":[\"weight\",\"height\",\"calc\",\"result\"]}" else "{}") + ",\"perms\":[],\"notes\":\"prefs 'app'\"}"
    fun reply(name: String, say: String, files: Map<String, String>, only: List<String>? = null) = buildString {
        append("<<<NAME>>> ").append(name).append("\n<<<PERMS>>> none\n<<<SAY>>> ").append(say).append("\n")
        for ((k, v) in files) if (only == null || k in only) append("<<<FILE ").append(k).append(">>>\n").append(v.trimEnd()).append("\n<<<END>>>\n")
    }

    // ---------------------------------------------------------------- Java + XML: BMI Calculator
    val JAVA_STRINGS = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="title">BMI Calculator</string>
    <string name="weight">Weight (kg)</string>
    <string name="height">Height (cm)</string>
    <string name="calc">Calculate BMI</string>
    <string name="hint">Apna weight aur height daalo</string>
</resources>"""
    val JAVA_BASIC_LAYOUT = """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:padding="16dp">
    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="@string/title"
        android:textSize="24sp" />
    <EditText
        android:id="@+id/weight"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="@string/weight"
        android:inputType="numberDecimal" />
    <EditText
        android:id="@+id/height"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="@string/height"
        android:inputType="numberDecimal" />
    <Button
        android:id="@+id/calc"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:text="@string/calc" />
    <TextView
        android:id="@+id/result"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="@string/hint"
        android:textSize="18sp" />
</LinearLayout>"""
    val JAVA_KIT_LAYOUT = """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    style="@style/Kit.Screen"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical">
    <LinearLayout
        style="@style/Kit.Header"
        android:layout_width="match_parent"
        android:layout_height="wrap_content">
        <TextView
            style="@style/Kit.HeaderTitle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/title" />
        <TextView
            style="@style/Kit.HeaderSubtitle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/hint" />
    </LinearLayout>
    <ScrollView
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1">
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="vertical"
            android:padding="16dp">
            <LinearLayout
                style="@style/Kit.Card"
                android:layout_width="match_parent"
                android:layout_height="wrap_content">
                <TextView
                    style="@style/Kit.InputLabel"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:text="@string/weight" />
                <EditText
                    android:id="@+id/weight"
                    style="@style/Kit.Input"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:hint="@string/weight"
                    android:inputType="numberDecimal" />
                <TextView
                    style="@style/Kit.InputLabel"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:text="@string/height" />
                <EditText
                    android:id="@+id/height"
                    style="@style/Kit.Input"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:hint="@string/height"
                    android:inputType="numberDecimal" />
                <Button
                    android:id="@+id/calc"
                    style="@style/Kit.Button"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="16dp"
                    android:text="@string/calc" />
            </LinearLayout>
            <TextView
                android:id="@+id/result"
                style="@style/Kit.Display"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginTop="20dp"
                android:text="@string/hint" />
        </LinearLayout>
    </ScrollView>
</LinearLayout>"""
    fun javaMain(kit: Boolean) = """package com.nishant.bmicalc;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
""" + (if (kit) "" else "import android.widget.Toast;\n") + """
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
""" + (if (kit) "        UiKit.theme(this);\n" else "") + """        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        final EditText w = findViewById(R.id.weight);
        final EditText h = findViewById(R.id.height);
        final TextView result = findViewById(R.id.result);
        Button calc = findViewById(R.id.calc);
        calc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    double kg = Double.parseDouble(w.getText().toString());
                    double m = Double.parseDouble(h.getText().toString()) / 100.0;
                    double bmi = kg / (m * m);
                    String what = bmi < 18.5 ? "Underweight" : bmi < 25 ? "Normal" : bmi < 30 ? "Overweight" : "Obese";
                    result.setText(String.format(java.util.Locale.US, "%.1f · %s", bmi, what));
                } catch (Exception e) {
""" + (if (kit) "                    UiKit.snack(MainActivity.this, \"Sahi number daalo\");\n" else "                    Toast.makeText(MainActivity.this, \"Sahi number daalo\", Toast.LENGTH_SHORT).show();\n") + """                }
            }
        });
""" + (if (kit) "        UiKit.polish(this);\n" else "") + """    }
}"""
    val JAVA_PATHS = listOf("res/values/strings.xml", "res/layout/activity_main.xml", "java/MainActivity.java")
    fun javaFiles(kit: Boolean) = linkedMapOf("res/values/strings.xml" to JAVA_STRINGS, "res/layout/activity_main.xml" to (if (kit) JAVA_KIT_LAYOUT else JAVA_BASIC_LAYOUT), "java/MainActivity.java" to javaMain(kit))

    // ---------------------------------------------------------------- Kotlin + XML: Expense Note (same screen shape, Kotlin code)
    val KT_STRINGS = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="title">Kharcha Note</string>
    <string name="weight">Kitna kharcha (₹)</string>
    <string name="height">Kis cheez pe</string>
    <string name="calc">Add karo</string>
    <string name="hint">Aaj ka kharcha likho</string>
</resources>"""
    fun ktMain(kit: Boolean) = """package com.nishant.kharchanote

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
""" + (if (kit) "" else "import android.widget.Toast\n") + """
class MainActivity : Activity() {
    private var total = 0.0

    override fun onCreate(savedInstanceState: Bundle?) {
""" + (if (kit) "        UiKit.theme(this)\n" else "") + """        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val amount = findViewById<EditText>(R.id.weight)
        val what = findViewById<EditText>(R.id.height)
        val result = findViewById<TextView>(R.id.result)
        total = getSharedPreferences("app", MODE_PRIVATE).getFloat("total", 0f).toDouble()
        result.text = "Total: ₹" + total
        findViewById<Button>(R.id.calc).setOnClickListener {
            val v = amount.text.toString().toDoubleOrNull()
            if (v == null) {
""" + (if (kit) "                UiKit.snack(this, \"Amount daalo\")\n" else "                Toast.makeText(this, \"Amount daalo\", Toast.LENGTH_SHORT).show()\n") + """                return@setOnClickListener
            }
            total += v
            getSharedPreferences("app", MODE_PRIVATE).edit().putFloat("total", total.toFloat()).apply()
            result.text = "Total: ₹" + total + " (" + what.text.toString() + ")"
            amount.setText("")
        }
""" + (if (kit) "        UiKit.polish(this)\n" else "") + """    }
}"""
    val KT_PATHS = listOf("res/values/strings.xml", "res/layout/activity_main.xml", "kotlin/MainActivity.kt")
    fun ktFiles(kit: Boolean) = linkedMapOf("res/values/strings.xml" to KT_STRINGS, "res/layout/activity_main.xml" to (if (kit) JAVA_KIT_LAYOUT else JAVA_BASIC_LAYOUT), "kotlin/MainActivity.kt" to ktMain(kit))

    // ---------------------------------------------------------------- Compose: Mood Diary
    fun composeMain(kit: Boolean) = if (!kit) """package com.nishant.mooddiary

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface { App() } } }
    }
}

@Composable
fun App() {
    var mood by remember { mutableStateOf("") }
    var count by remember { mutableStateOf(0) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Mood Diary", fontSize = 24.sp)
        Text("Aaj kaisa feel ho raha hai? " + mood)
        Row {
            listOf("😀", "🙂", "😐", "😢").forEach { m ->
                Button(onClick = { mood = m; count++ }, modifier = Modifier.padding(4.dp)) { Text(m) }
            }
        }
        Text("Entries: " + count)
    }
}""" else """package com.nishant.mooddiary

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startDark = kitDark(this)
        setContent {
            var dark by remember { mutableStateOf(startDark) }
            KitTheme(dark) { App(dark) { dark = !dark } }
        }
    }
}

@Composable
fun App(dark: Boolean, onTheme: () -> Unit) {
    var mood by remember { mutableStateOf("") }
    var count by remember { mutableStateOf(0) }
    Column(modifier = Modifier.fillMaxSize()) {
        GradientHeader(title = "Mood Diary", subtitle = "Aaj kaisa feel ho raha hai?", actions = { HeaderAction(if (dark) "☀️" else "🌙", onTheme) }) {
            Spacer(Modifier.height(12.dp))
            StatChip(count.toString(), "entries", onHeader = true)
        }
        Column(modifier = Modifier.padding(KitContentPadding)) {
            SectionTitle("Mood chuno")
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("😀", "🙂", "😐", "😢").forEach { m -> SoftButton(m, onClick = { mood = m; count++ }, modifier = Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (mood.isEmpty()) EmptyState("🌤", "Abhi koi mood nahi", "Upar se aaj ka mood chuno")
            else AppCard(modifier = Modifier.fillMaxWidth()) { Text("Aaj: " + mood, style = MaterialTheme.typography.headlineSmall) }
        }
    }
}"""
    val CO_PATHS = listOf("kotlin/MainActivity.kt")
    fun composeFiles(kit: Boolean) = linkedMapOf("kotlin/MainActivity.kt" to composeMain(kit))
}
