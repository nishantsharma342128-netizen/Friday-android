package com.nishant.jarvis

/** v1.30 Code Studio starter projects — every one runs as shipped (checked on the online runners from the build box). */
object CodeTemplates {
    fun files(kind: String, name: String = "My Project"): Map<String, String> = when (kind) {
        "html" -> mapOf(
            "index.html" to """<!doctype html>
<html lang="hi">
<head>
  <meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
  <title>$name</title>
  <link rel="stylesheet" href="style.css">
</head>
<body>
  <header><h1>$name</h1><p>JARVIS ne banaya 🚀</p></header>
  <main>
    <section class="card">
      <h2>Counter</h2>
      <p id="count">0</p>
      <button id="plus">+1</button> <button id="reset" class="ghost">Reset</button>
    </section>
  </main>
  <script src="script.js"></script>
</body>
</html>
""",
            "style.css" to """*{box-sizing:border-box}body{margin:0;font-family:system-ui,sans-serif;background:#0b1220;color:#e8f0ff}
header{padding:28px 18px;background:linear-gradient(135deg,#7c3aed,#0e7490)}h1{margin:0}
main{padding:18px}.card{background:#121b2e;border-radius:16px;padding:18px}
#count{font-size:56px;font-weight:800;margin:8px 0}
button{background:#7c3aed;color:#fff;border:0;border-radius:12px;padding:12px 18px;font-size:16px}
.ghost{background:transparent;border:1px solid #475569}
""",
            "script.js" to """let n = Number(localStorage.getItem('count') || 0);
const out = document.getElementById('count');
const show = () => { out.textContent = n; localStorage.setItem('count', n); };
document.getElementById('plus').onclick = () => { n++; show(); };
document.getElementById('reset').onclick = () => { n = 0; show(); };
show();
"""
        )
        "react" -> mapOf(
            "index.html" to """<!doctype html>
<html>
<head>
  <meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
  <title>$name</title>
  <link rel="stylesheet" href="style.css">
  <script crossorigin src="https://unpkg.com/react@18/umd/react.production.min.js"></script>
  <script crossorigin src="https://unpkg.com/react-dom@18/umd/react-dom.production.min.js"></script>
  <script src="https://unpkg.com/@babel/standalone/babel.min.js"></script>
</head>
<body>
  <div id="root">Loading React… (pehli baar internet chahiye)</div>
  <script type="text/babel" data-presets="react" src="components/TodoItem.jsx"></script>
  <script type="text/babel" data-presets="react" src="app.jsx"></script>
</body>
</html>
""",
            "components/TodoItem.jsx" to """function TodoItem({ item, onToggle, onDelete }) {
  return (
    <li className={item.done ? 'done' : ''}>
      <span onClick={() => onToggle(item.id)}>{item.done ? '✅' : '⬜'} {item.text}</span>
      <button onClick={() => onDelete(item.id)}>✕</button>
    </li>
  );
}
""",
            "app.jsx" to """function App() {
  const [items, setItems] = React.useState(() => JSON.parse(localStorage.getItem('todos') || '[]'));
  const [text, setText] = React.useState('');
  React.useEffect(() => localStorage.setItem('todos', JSON.stringify(items)), [items]);
  const add = (e) => { e.preventDefault(); if (!text.trim()) return; setItems([...items, { id: Date.now(), text, done: false }]); setText(''); };
  return (
    <div className="app">
      <h1>$name</h1>
      <form onSubmit={add}><input value={text} onChange={e => setText(e.target.value)} placeholder="Naya kaam…" /><button>Add</button></form>
      <ul>{items.map(it => <TodoItem key={it.id} item={it}
        onToggle={id => setItems(items.map(x => x.id === id ? { ...x, done: !x.done } : x))}
        onDelete={id => setItems(items.filter(x => x.id !== id))} />)}</ul>
    </div>
  );
}
ReactDOM.createRoot(document.getElementById('root')).render(<App />);
""",
            "style.css" to """body{margin:0;font-family:system-ui;background:#0f172a;color:#e2e8f0}.app{max-width:520px;margin:auto;padding:20px}
form{display:flex;gap:8px}input{flex:1;padding:12px;border-radius:10px;border:0}button{padding:10px 14px;border-radius:10px;border:0;background:#22d3ee}
li{display:flex;justify-content:space-between;padding:10px;background:#1e293b;margin:8px 0;border-radius:10px;list-style:none}.done span{text-decoration:line-through;opacity:.6}
"""
        )
        "python" -> mapOf(
            "main.py" to """from utils import grade, average

marks = {"Maths": 88, "Science": 92, "English": 76, "Hindi": 81, "Computer": 97}

for subject, m in marks.items():
    print(f"{subject:<10} {m:>3}  {grade(m)}")
avg = average(marks.values())
print("-" * 22)
print(f"Average    {avg:.1f}  {grade(avg)}")
""",
            "utils.py" to """def average(values):
    values = list(values)
    return sum(values) / len(values) if values else 0


def grade(m):
    if m >= 90:
        return "A+"
    if m >= 80:
        return "A"
    if m >= 70:
        return "B"
    if m >= 60:
        return "C"
    return "Needs work"
"""
        )
        "pyml" -> mapOf(
            "notebook.py" to """# %% [1] Data — chhota sa dataset (padhai ke ghante → marks)
import pandas as pd
import numpy as np

df = pd.DataFrame({
    "hours": [1, 2, 2.5, 3, 4, 4.5, 5, 6, 6.5, 7, 8, 9],
    "sleep": [8, 7, 6, 7, 6, 7, 6, 5, 6, 5, 6, 5],
    "marks": [35, 42, 48, 52, 60, 63, 68, 74, 77, 81, 88, 93],
})
print(df.describe().round(1))

# %% [2] Model — Linear Regression (scikit-learn)
from sklearn.linear_model import LinearRegression
from sklearn.model_selection import train_test_split
from sklearn.metrics import r2_score

X, y = df[["hours", "sleep"]], df["marks"]
X_train, X_test, y_train, y_test = train_test_split(X, y, test_size=0.25, random_state=1)
model = LinearRegression().fit(X_train, y_train)
print("R2 score:", round(r2_score(y_test, model.predict(X_test)), 3))
print("5.5 ghante padhai + 7 ghante neend →", round(float(model.predict(pd.DataFrame({"hours": [5.5], "sleep": [7]}))[0]), 1), "marks")

# %% [3] Graph — matplotlib
import matplotlib.pyplot as plt
plt.figure(figsize=(5, 3.5))
plt.scatter(df.hours, df.marks, label="students")
xs = np.linspace(1, 9, 50)
plt.plot(xs, model.predict(pd.DataFrame({"hours": xs, "sleep": 6})), color="orange", label="model")
plt.xlabel("Padhai (ghante)"); plt.ylabel("Marks"); plt.legend(); plt.tight_layout()
plt.show()
"""
        )
        "flask" -> mapOf(
            "app.py" to """from flask import Flask, jsonify, request, render_template

app = Flask(__name__)
notes = [{"id": 1, "text": "Pehla note: Friday ne backend banaya"}]


@app.get("/")
def home():
    return render_template("index.html")


@app.get("/api/notes")
def list_notes():
    return jsonify(notes)


@app.post("/api/notes")
def add_note():
    data = request.get_json(silent=True) or {}
    text = (data.get("text") or "").strip()
    if not text:
        return jsonify({"error": "text chahiye"}), 400
    note = {"id": (notes[-1]["id"] + 1) if notes else 1, "text": text}
    notes.append(note)
    return jsonify(note), 201


@app.delete("/api/notes/<int:note_id>")
def delete_note(note_id):
    notes[:] = [n for n in notes if n["id"] != note_id]
    return "", 204


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=5000, debug=True)
""",
            "requirements.txt" to "flask>=3.0\ngunicorn>=22.0\n",
            "templates/index.html" to """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><title>$name</title></head>
<body style="font-family:system-ui;max-width:520px;margin:auto;padding:16px">
<h1>📝 $name</h1><form id="f"><input id="t" placeholder="Naya note"><button>Add</button></form><ul id="l"></ul>
<script>
async function load(){const r=await fetch('/api/notes');const n=await r.json();l.innerHTML=n.map(x=>'<li>'+x.text+'</li>').join('')}
f.onsubmit=async e=>{e.preventDefault();await fetch('/api/notes',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({text:t.value})});t.value='';load()};load();
</script></body></html>
""",
            "README.md" to """# $name (Flask API)
Local: `pip install -r requirements.txt` → `python app.py` → http://localhost:5000
Free live (Render.com): GitHub pe repo daalo → render.com → New Web Service → repo chuno →
Build: `pip install -r requirements.txt`  Start: `gunicorn app:app` → Free plan → Create. Link mil jayega (thodi der sleep hota hai, free hai).
"""
        )
        "node" -> mapOf(
            "server.js" to """const express = require('express');
const notes = require('./routes/notes');

const app = express();
app.use(express.json());
app.use(express.static('public'));
app.use('/api/notes', notes);
app.get('/api/health', (req, res) => res.json({ ok: true }));

const PORT = process.env.PORT || 3000;
app.listen(PORT, () => console.log('Server chal raha hai: http://localhost:' + PORT));
""",
            "routes/notes.js" to """const router = require('express').Router();
let notes = [{ id: 1, text: 'Pehla note: JARVIS ne backend banaya' }];

router.get('/', (req, res) => res.json(notes));
router.post('/', (req, res) => {
  const text = String((req.body && req.body.text) || '').trim();
  if (!text) return res.status(400).json({ error: 'text chahiye' });
  const note = { id: notes.length ? notes[notes.length - 1].id + 1 : 1, text };
  notes.push(note);
  res.status(201).json(note);
});
router.delete('/:id', (req, res) => { notes = notes.filter(n => n.id !== Number(req.params.id)); res.status(204).end(); });

module.exports = router;
""",
            "package.json" to """{
  "name": "edith-backend",
  "version": "1.0.0",
  "main": "server.js",
  "scripts": { "start": "node server.js" },
  "dependencies": { "express": "^4.19.2" }
}
""",
            "public/index.html" to """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><title>$name</title></head>
<body style="font-family:system-ui;max-width:520px;margin:auto;padding:16px"><h1>📝 $name</h1><ul id="l"></ul>
<script>fetch('/api/notes').then(r=>r.json()).then(n=>l.innerHTML=n.map(x=>'<li>'+x.text+'</li>').join(''))</script></body></html>
""",
            "README.md" to """# $name (Node + Express API)
Local: `npm install` → `npm start` → http://localhost:3000
Free live (Render.com): GitHub pe repo daalo → render.com → New Web Service → repo → Build `npm install`, Start `npm start` → Free → Create.
"""
        )
        "javascript" -> mapOf("main.js" to """const marks = { Maths: 88, Science: 92, English: 76 };
const avg = Object.values(marks).reduce((a, b) => a + b, 0) / Object.keys(marks).length;
for (const [s, m] of Object.entries(marks)) console.log(s.padEnd(8), m);
console.log('Average:', avg.toFixed(1));
""")
        "c" -> mapOf("main.c" to """#include <stdio.h>

int main(void) {
    int n = 10;
    long long a = 0, b = 1;
    printf("Fibonacci (%d terms):\n", n);
    for (int i = 0; i < n; i++) {
        printf("%lld ", a);
        long long t = a + b; a = b; b = t;
    }
    printf("\n");
    return 0;
}
""")
        "cpp" -> mapOf(
            "main.cpp" to """#include <iostream>
#include <vector>
#include "math_utils.h"

int main() {
    std::vector<int> nums = {12, 7, 19, 3, 25};
    std::cout << "Numbers: ";
    for (int x : nums) std::cout << x << ' ';
    std::cout << "\nMax: " << maxOf(nums) << "\nPrime 19? " << (isPrime(19) ? "haan" : "nahi") << std::endl;
    return 0;
}
""",
            "math_utils.h" to """#pragma once
#include <vector>

inline int maxOf(const std::vector<int>& v) { int m = v.empty() ? 0 : v[0]; for (int x : v) if (x > m) m = x; return m; }
inline bool isPrime(int n) { if (n < 2) return false; for (int i = 2; i * i <= n; i++) if (n % i == 0) return false; return true; }
"""
        )
        "java" -> mapOf("Main.java" to """import java.util.*;

public class Main {
    public static void main(String[] args) {
        Map<String, Integer> marks = new LinkedHashMap<>();
        marks.put("Maths", 88); marks.put("Science", 92); marks.put("English", 76);
        int total = 0;
        for (Map.Entry<String, Integer> e : marks.entrySet()) {
            System.out.printf("%-8s %d%n", e.getKey(), e.getValue());
            total += e.getValue();
        }
        System.out.printf("Average: %.1f%n", total / (double) marks.size());
    }
}
""")
        "kotlin" -> mapOf("Main.kt" to """data class Student(val name: String, val marks: Int)

fun main() {
    val list = listOf(Student("Nishant", 92), Student("Aman", 81), Student("Riya", 88))
    list.sortedByDescending { it.marks }.forEachIndexed { i, s -> println("${'$'}{i + 1}. ${'$'}{s.name} — ${'$'}{s.marks}") }
    println("Average: " + "%.1f".format(list.map { it.marks }.average()))
}
""")
        "go" -> mapOf("main.go" to """package main

import "fmt"

func main() {
	marks := map[string]int{"Maths": 88, "Science": 92, "English": 76}
	total := 0
	for _, s := range []string{"Maths", "Science", "English"} {
		fmt.Printf("%-8s %d\n", s, marks[s])
		total += marks[s]
	}
	fmt.Printf("Average: %.1f\n", float64(total)/float64(len(marks)))
}
""")
        "rust" -> mapOf("main.rs" to """fn main() {
    let marks = vec![("Maths", 88), ("Science", 92), ("English", 76)];
    let mut total = 0;
    for (s, m) in &marks {
        println!("{:<8} {}", s, m);
        total += m;
    }
    println!("Average: {:.1}", total as f64 / marks.len() as f64);
}
""")
        "sql" -> mapOf("queries.sql" to """CREATE TABLE students (id INTEGER PRIMARY KEY, name TEXT, city TEXT, marks INTEGER);
INSERT INTO students (name, city, marks) VALUES
  ('Nishant', 'Haridwar', 92), ('Aman', 'Delhi', 81), ('Riya', 'Jaipur', 88), ('Kabir', 'Delhi', 67);

-- Top students
SELECT name, marks FROM students ORDER BY marks DESC LIMIT 3;
-- City-wise average
SELECT city, COUNT(*) AS students, ROUND(AVG(marks), 1) AS avg_marks FROM students GROUP BY city ORDER BY avg_marks DESC;
""")
        "android" -> android(name)
        else -> files("html", name)
    }

    private fun android(name: String) = mapOf(
        "settings.gradle" to "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositories { google(); mavenCentral() } }\nrootProject.name = \"${Edith.safeName(name)}\"\ninclude ':app'\n",
        "build.gradle" to "plugins {\n    id 'com.android.application' version '8.5.2' apply false\n    id 'org.jetbrains.kotlin.android' version '2.0.21' apply false\n}\n",
        "gradle.properties" to "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2g\n",
        "app/build.gradle" to """plugins { id 'com.android.application'; id 'org.jetbrains.kotlin.android' }
android {
    namespace 'com.example.app'
    compileSdk 34
    defaultConfig { applicationId 'com.example.app'; minSdk 24; targetSdk 34; versionCode 1; versionName '1.0' }
    compileOptions { sourceCompatibility JavaVersion.VERSION_17; targetCompatibility JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = '17' }
}
""",
        "app/src/main/AndroidManifest.xml" to """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="$name" android:theme="@android:style/Theme.Material.NoActionBar">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
        </activity>
    </application>
</manifest>
""",
        "app/src/main/res/layout/activity_main.xml" to """<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="match_parent"
    android:orientation="vertical" android:gravity="center" android:background="#0B1220" android:padding="24dp">
    <TextView android:id="@+id/count" android:layout_width="wrap_content" android:layout_height="wrap_content" android:text="0" android:textSize="64sp" android:textColor="#FFFFFF" />
    <Button android:id="@+id/plus" android:layout_width="wrap_content" android:layout_height="wrap_content" android:text="+1" />
</LinearLayout>
""",
        "app/src/main/java/com/example/app/MainActivity.kt" to """package com.example.app

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.TextView

class MainActivity : Activity() {
    private var n = 0
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val count = findViewById<TextView>(R.id.count)
        findViewById<Button>(R.id.plus).setOnClickListener { n++; count.text = n.toString() }
    }
}
""",
        ".github/workflows/build.yml" to """name: Build APK
on: [push, workflow_dispatch]
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: '17' }
      - uses: gradle/actions/setup-gradle@v4
        with: { gradle-version: '8.9' }
      - run: gradle assembleDebug
      - uses: actions/upload-artifact@v4
        with: { name: app-debug, path: app/build/outputs/apk/debug/*.apk }
""",
        "README.md" to """# $name (Android, Kotlin)
APK free mein (bina laptop): GitHub pe naya repo → ye ZIP ki files upload karo → Actions tab → "Build APK" → Run →
2-3 min baad Artifacts → app-debug → APK download → install.
"""
    )

    fun readme(p: CodeProject): String = "# ${p.name}\nJARVIS (Friday) ne banaya — ${p.lang.label}.\n\n" + when (p.lang.run) {
        CodeLang.Run.WEB -> "index.html browser mein kholo. Free live: Netlify Drop (app.netlify.com/drop) pe ye folder/ZIP daalo."
        CodeLang.Run.ONLINE -> "Run: ${p.lang.main} (online runners: Judge0 CE / Wandbox, ya apne computer pe)."
        CodeLang.Run.PYODIDE -> "Google Colab mein bhi chalega: colab.research.google.com → Upload → notebook.py ke cells copy karo."
        CodeLang.Run.SERVER -> "Local run + Render.com free deploy steps README mein."
        CodeLang.Run.ANDROID -> "GitHub Actions se APK: Actions → Build APK → Artifacts."
    }

    /** Kotlin raw strings above use $name; Kotlin templates inside Main.kt are escaped. */
    fun newProject(kind: String, name: String, now: Long): CodeProject {
        val f = files(kind, name); val main = CodeLang.byId(kind).main
        return CodeProject(java.util.UUID.randomUUID().toString().take(10), name, kind, f, listOf(f.keys.firstOrNull { it == main } ?: f.keys.first()), f.keys.firstOrNull { it == main } ?: f.keys.first(), now, now)
    }
}
