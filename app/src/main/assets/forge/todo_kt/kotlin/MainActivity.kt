package __PKG__

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Paint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.ProgressBar
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private class Task(val text: String, var done: Boolean)

    private val tasks = mutableListOf<Task>()
    private lateinit var prefs: SharedPreferences
    private lateinit var adapter: TaskAdapter
    private lateinit var input: EditText
    private lateinit var count: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        input = findViewById<EditText>(R.id.input)
        count = findViewById<TextView>(R.id.count)
        val list = findViewById<ListView>(R.id.list)
        list.emptyView = findViewById<View>(R.id.empty)
        load()
        adapter = TaskAdapter()
        list.adapter = adapter
        findViewById<View>(R.id.add).setOnClickListener { addTask() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addTask()
                true
            } else false
        }
        list.setOnItemLongClickListener { _, _, position, _ ->
            AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_q))
                .setPositiveButton(R.string.delete) { _, _ ->
                    tasks.removeAt(position)
                    changed()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }
        findViewById<View>(R.id.theme).setOnClickListener { UiKit.toggleDark(this) }
        findViewById<View>(R.id.clearDone).setOnClickListener {
            tasks.removeAll { it.done }
            changed()
        }
        updateCount()
        UiKit.polish(this)
    }

    private fun addTask() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) {
            UiKit.snack(this, getString(R.string.empty_task))
            return
        }
        tasks.add(0, Task(t, false))
        input.setText("")
        changed()
    }

    private fun changed() {
        save()
        adapter.notifyDataSetChanged()
        updateCount()
    }

    private fun updateCount() {
        val left = tasks.count { !it.done }
        count.text = getString(R.string.left_fmt, left, tasks.size)
        findViewById<ProgressBar>(R.id.progress).progress = if (tasks.isEmpty()) 0 else (tasks.size - left) * 100 / tasks.size
    }

    private fun load() {
        tasks.clear()
        try {
            val a = JSONArray(prefs.getString("tasks", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                tasks.add(Task(o.optString("t"), o.optBoolean("d")))
            }
        } catch (e: Exception) {
        }
    }

    private fun save() {
        val a = JSONArray()
        for (t in tasks) a.put(JSONObject().put("t", t.text).put("d", t.done))
        prefs.edit().putString("tasks", a.toString()).apply()
    }

    private inner class TaskAdapter : BaseAdapter() {
        override fun getCount(): Int = tasks.size
        override fun getItem(i: Int): Any = tasks[i]
        override fun getItemId(i: Int): Long = i.toLong()

        override fun getView(i: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(this@MainActivity).inflate(R.layout.item_task, parent, false)
            val t = tasks[i]
            val box = view.findViewById<CheckBox>(R.id.done)
            val text = view.findViewById<TextView>(R.id.text)
            box.setOnCheckedChangeListener(null)
            box.isChecked = t.done
            text.text = t.text
            text.paintFlags = if (t.done) text.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            else text.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            text.alpha = if (t.done) 0.45f else 1f
            view.findViewById<View>(R.id.tag).visibility = if (t.done) View.VISIBLE else View.GONE
            if (view.tag == null) { view.tag = "in"; UiKit.enter(view, 30L * i) }
            box.setOnCheckedChangeListener { _, checked ->
                t.done = checked
                changed()
            }
            return view
        }
    }
}
