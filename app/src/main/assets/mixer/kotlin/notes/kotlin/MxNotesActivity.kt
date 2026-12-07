package __PKG__

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Notes block (ISHA App Mixer): list of notes, tap to edit, "Naya note" to add. Saved on the phone. */
class MxNotesActivity : Activity() {
    companion object {
        const val KEY = "mx_notes_all"
    }

    private val rows = ArrayList<String>()
    private val ids = ArrayList<Long>()
    private lateinit var prefs: SharedPreferences
    private lateinit var adapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_notes)
        UiKit.polish(this)
        findViewById<Button>(R.id.mx_back).setOnClickListener { finish() }
        val list = findViewById<ListView>(R.id.mx_notes_list)
        list.emptyView = findViewById(R.id.mx_notes_empty)
        adapter = object : ArrayAdapter<String>(this, R.layout.mx_notes_row, R.id.mx_notes_row_title, rows) {
            override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
                val fresh = convertView == null
                val row = super.getView(pos, convertView, parent)
                val p = rows[pos].split("\n")
                row.findViewById<TextView>(R.id.mx_notes_row_title).text = p[0]
                val b = row.findViewById<TextView>(R.id.mx_notes_row_body)
                b.text = p.getOrElse(1) { "" }
                b.visibility = if (p.getOrElse(1) { "" }.isNotEmpty()) View.VISIBLE else View.GONE
                row.findViewById<TextView>(R.id.mx_notes_row_time).text = if (p.size > 2) "🕒 " + p[2] else ""
                if (fresh) UiKit.enter(row, 30L * pos)
                return row
            }
        }
        list.adapter = adapter
        findViewById<Button>(R.id.mx_notes_new).setOnClickListener { startActivity(Intent(this, MxNoteEditActivity::class.java)) }
        list.setOnItemClickListener { _, _, pos, _ ->
            startActivity(Intent(this, MxNoteEditActivity::class.java).putExtra("id", ids[pos]))
        }
    }

    override fun onResume() {
        super.onResume()
        rows.clear()
        ids.clear()
        val f = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault())
        try {
            val a = JSONArray(prefs.getString(KEY, "[]"))
            for (i in a.length() - 1 downTo 0) {
                val o = a.getJSONObject(i)
                val body = o.optString("body")
                var title = o.optString("title")
                if (title.isEmpty()) title = if (body.isNotEmpty()) body.lines().first() else "(khali note)"
                var first = body.replace('\n', ' ')
                if (first.length > 60) first = first.take(60) + "…"
                rows.add(title + "\n" + first + "\n" + f.format(Date(o.optLong("time"))))
                ids.add(o.optLong("id"))
            }
        } catch (e: Exception) { }
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.mx_notes_count).text = if (rows.isEmpty()) "Saare notes" else "${rows.size} notes"
    }
}
