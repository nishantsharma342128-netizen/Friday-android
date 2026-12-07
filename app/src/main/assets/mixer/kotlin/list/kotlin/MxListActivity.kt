package __PKG__

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray

/** List block (ISHA App Mixer): add items, tap = done ✅, long-press = delete. Saved on the phone. */
class MxListActivity : Activity() {
    private val key = "mx_list_items"
    private val doneMark = "✅ "
    private val items = ArrayList<String>()
    private lateinit var prefs: SharedPreferences
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var input: EditText
    private lateinit var count: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_list)
        UiKit.polish(this)
        findViewById<Button>(R.id.mx_back).setOnClickListener { finish() }
        input = findViewById<EditText>(R.id.mx_list_input)
        count = findViewById<TextView>(R.id.mx_list_count)
        val list = findViewById<ListView>(R.id.mx_list_list)
        list.emptyView = findViewById(R.id.mx_list_empty)
        load()
        adapter = object : ArrayAdapter<String>(this, R.layout.mx_list_row, R.id.mx_list_row_text, items) {
            override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
                val fresh = convertView == null
                val row = super.getView(pos, convertView, parent)
                val s = items[pos]
                val done = s.startsWith(doneMark)
                val t = row.findViewById<TextView>(R.id.mx_list_row_text)
                t.text = if (done) s.removePrefix(doneMark) else s
                t.alpha = if (done) 0.55f else 1f
                t.paintFlags = if (done) t.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else t.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                row.findViewById<TextView>(R.id.mx_list_row_icon).text = if (done) "✅" else "📌"
                row.findViewById<View>(R.id.mx_list_row_tag).visibility = if (done) View.VISIBLE else View.GONE
                if (fresh) UiKit.enter(row, 30L * pos)
                return row
            }
        }
        list.adapter = adapter
        findViewById<Button>(R.id.mx_list_add).setOnClickListener { add() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { add(); true } else false
        }
        list.setOnItemClickListener { _, _, pos, _ ->
            val s = items[pos]
            items[pos] = if (s.startsWith(doneMark)) s.removePrefix(doneMark) else doneMark + s
            changed()
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            AlertDialog.Builder(this)
                .setTitle("Delete karein?")
                .setMessage(items[pos])
                .setPositiveButton("Delete") { _, _ -> items.removeAt(pos); changed() }
                .setNegativeButton("Nahi", null)
                .show()
            true
        }
        updateCount()
    }

    private fun add() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) { UiKit.snack(this, "Pehle kuch likho"); return }
        items.add(0, t)
        input.setText("")
        changed()
    }

    private fun changed() {
        adapter.notifyDataSetChanged()
        save()
        updateCount()
    }

    private fun updateCount() {
        val done = items.count { it.startsWith(doneMark) }
        count.text = "${items.size} items · $done done"
    }

    private fun load() {
        items.clear()
        try {
            val a = JSONArray(prefs.getString(key, "[]"))
            for (i in 0 until a.length()) items.add(a.getString(i))
        } catch (e: Exception) { }
    }

    private fun save() {
        val a = JSONArray()
        items.forEach { a.put(it) }
        prefs.edit().putString(key, a.toString()).apply()
    }
}
