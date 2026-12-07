package __PKG__

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** Notes block: the editor (title + body, Save, Delete). */
class MxNoteEditActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private var id = 0L
    private lateinit var title: EditText
    private lateinit var body: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_notes_edit)
        UiKit.polish(this)
        findViewById<Button>(R.id.mx_back).setOnClickListener { finish() }
        title = findViewById<EditText>(R.id.mx_notes_title)
        body = findViewById<EditText>(R.id.mx_notes_body)
        id = intent.getLongExtra("id", 0L)
        val o = find(load(), id)
        if (o != null) {
            title.setText(o.optString("title"))
            body.setText(o.optString("body"))
        }
        val del = findViewById<Button>(R.id.mx_notes_delete)
        del.visibility = if (o == null) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.mx_notes_save).setOnClickListener { save() }
        del.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Note delete karein?")
                .setPositiveButton("Delete") { _, _ -> delete() }
                .setNegativeButton("Nahi", null)
                .show()
        }
    }

    private fun load(): JSONArray = try { JSONArray(prefs.getString(MxNotesActivity.KEY, "[]")) } catch (e: Exception) { JSONArray() }

    private fun find(a: JSONArray, id: Long): JSONObject? {
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o != null && o.optLong("id") == id) return o
        }
        return null
    }

    private fun save() {
        val t = title.text.toString().trim()
        val b = body.text.toString()
        if (t.isEmpty() && b.isBlank()) { UiKit.snack(this, "Note khali hai"); return }
        val a = load()
        var o = find(a, id)
        if (o == null) {
            id = System.currentTimeMillis()
            o = JSONObject()
            o.put("id", id)
            a.put(o)
        }
        o.put("title", t)
        o.put("body", b)
        o.put("time", System.currentTimeMillis())
        prefs.edit().putString(MxNotesActivity.KEY, a.toString()).apply()
        UiKit.snack(this, "Save ho gaya ✅")
        finish()
    }

    private fun delete() {
        val a = load()
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o != null && o.optLong("id") != id) out.put(o)
        }
        prefs.edit().putString(MxNotesActivity.KEY, out.toString()).apply()
        UiKit.snack(this, "Delete ho gaya")
        finish()
    }
}
