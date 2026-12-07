package __PKG__

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/** Form block (ISHA App Mixer): fields with validation, saved entries (long-press = delete). */
class MxFormActivity : Activity() {
    private val key = "mx_form_entries"
    private val rows = ArrayList<String>()
    private var entries = JSONArray()
    private lateinit var prefs: SharedPreferences
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var name: EditText
    private lateinit var phone: EditText
    private lateinit var email: EditText
    private lateinit var age: EditText
    private lateinit var count: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_form)
        UiKit.polish(this)
        findViewById<Button>(R.id.mx_back).setOnClickListener { finish() }
        name = findViewById<EditText>(R.id.mx_form_name)
        phone = findViewById<EditText>(R.id.mx_form_phone)
        email = findViewById<EditText>(R.id.mx_form_email)
        age = findViewById<EditText>(R.id.mx_form_age)
        count = findViewById<TextView>(R.id.mx_form_count)
        val list = findViewById<ListView>(R.id.mx_form_list)
        list.emptyView = findViewById(R.id.mx_form_empty)
        adapter = object : ArrayAdapter<String>(this, R.layout.mx_form_row, R.id.mx_form_row_title, rows) {
            override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
                val fresh = convertView == null
                val row = super.getView(pos, convertView, parent)
                val o = entries.optJSONObject(entries.length() - 1 - pos)
                if (o != null) {
                    val n = o.optString("name")
                    row.findViewById<TextView>(R.id.mx_form_row_avatar).text = if (n.isNotEmpty()) n.substring(0, 1).uppercase() else "👤"
                    row.findViewById<TextView>(R.id.mx_form_row_title).text = n
                    row.findViewById<TextView>(R.id.mx_form_row_sub).text = "📞 " + o.optString("phone") + "\n✉️ " + o.optString("email")
                    row.findViewById<TextView>(R.id.mx_form_row_age).text = "${o.optInt("age")} saal"
                }
                if (fresh) UiKit.enter(row, 30L * pos)
                return row
            }
        }
        list.adapter = adapter
        entries = try { JSONArray(prefs.getString(key, "[]")) } catch (e: Exception) { JSONArray() }
        refresh()
        findViewById<Button>(R.id.mx_form_submit).setOnClickListener { submit() }
        findViewById<Button>(R.id.mx_form_clear).setOnClickListener {
            AlertDialog.Builder(this).setTitle("Saari entries delete karein?")
                .setPositiveButton("Haan") { _, _ -> entries = JSONArray(); save() }
                .setNegativeButton("Nahi", null).show()
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            val real = entries.length() - 1 - pos
            val out = JSONArray()
            for (i in 0 until entries.length()) if (i != real) out.put(entries.opt(i))
            entries = out
            save()
            UiKit.snack(this, "Entry delete ho gayi")
            true
        }
    }

    private fun submit() {
        val n = name.text.toString().trim()
        val p = phone.text.toString().trim()
        val e = email.text.toString().trim()
        val ageN = age.text.toString().trim().toIntOrNull() ?: -1
        var ok = true
        if (n.length < 2) { name.error = "Naam kam se kam 2 akshar"; ok = false }
        if (!Regex("[6-9][0-9]{9}").matches(p)) { phone.error = "Sahi 10 digit mobile number daalo"; ok = false }
        if (!Patterns.EMAIL_ADDRESS.matcher(e).matches()) { email.error = "Email sahi nahi hai"; ok = false }
        if (ageN < 1 || ageN > 120) { age.error = "Umar 1 se 120 ke beech"; ok = false }
        if (!ok) return
        val o = JSONObject()
        o.put("name", n); o.put("phone", p); o.put("email", e); o.put("age", ageN); o.put("time", System.currentTimeMillis())
        entries.put(o)
        save()
        name.setText(""); phone.setText(""); email.setText(""); age.setText("")
        name.requestFocus()
        UiKit.snack(this, "Entry save ho gayi ✅")
    }

    private fun save() {
        prefs.edit().putString(key, entries.toString()).apply()
        refresh()
    }

    private fun refresh() {
        rows.clear()
        for (i in entries.length() - 1 downTo 0) {
            val o = entries.optJSONObject(i) ?: continue
            rows.add("👤 ${o.optString("name")} (${o.optInt("age")})\n📞 ${o.optString("phone")}  ✉️ ${o.optString("email")}")
        }
        adapter.notifyDataSetChanged()
        count.text = "${entries.length()} entries · long-press = delete"
    }
}
