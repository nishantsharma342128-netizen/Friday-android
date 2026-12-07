package __PKG__

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale

class MainActivity : Activity() {
    private val all = mutableListOf<JSONObject>()
    private val shown = mutableListOf<JSONObject>()
    private val animated = HashSet<Long>()
    private lateinit var adapter: NoteAdapter
    private lateinit var prefs: SharedPreferences
    private lateinit var search: EditText
    private lateinit var count: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val list = findViewById<ListView>(R.id.list)
        list.emptyView = findViewById<View>(R.id.empty)
        search = findViewById<EditText>(R.id.search)
        count = findViewById<TextView>(R.id.count)
        adapter = NoteAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val i = Intent(this, NoteActivity::class.java)
            i.putExtra("id", shown[position].optLong("id"))
            startActivity(i)
        }
        findViewById<View>(R.id.add).setOnClickListener {
            startActivity(Intent(this, NoteActivity::class.java))
        }
        findViewById<View>(R.id.theme).setOnClickListener { UiKit.toggleDark(this) }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = filter()
            override fun afterTextChanged(s: Editable?) {}
        })
        UiKit.polish(this)
    }

    override fun onResume() {
        super.onResume()
        all.clear()
        all.addAll(NoteStore.load(this))
        filter()
    }

    private fun filter() {
        val q = search.text.toString().trim().lowercase(Locale.getDefault())
        shown.clear()
        for (n in all) {
            val t = n.optString("title")
            val b = n.optString("body")
            if (q.isEmpty() || t.lowercase(Locale.getDefault()).contains(q) || b.lowercase(Locale.getDefault()).contains(q)) shown.add(n)
        }
        val n = all.size
        count.text = when (n) {
            0 -> getString(R.string.count_zero)
            1 -> getString(R.string.count_one)
            else -> getString(R.string.count_fmt, n)
        }
        adapter.notifyDataSetChanged()
    }

    private fun ago(t: Long): String {
        if (t <= 0L) return ""
        val m = maxOf(0L, System.currentTimeMillis() - t) / 60000L
        return when {
            m < 1 -> getString(R.string.just_now)
            m < 60 -> getString(R.string.min_ago, m.toInt())
            m < 60 * 24 -> getString(R.string.hr_ago, (m / 60).toInt())
            m / (60 * 24) == 1L -> getString(R.string.yesterday)
            else -> getString(R.string.days_ago, (m / (60 * 24)).toInt())
        }
    }

    inner class NoteAdapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(p: Int): Any = shown[p]
        override fun getItemId(p: Int) = shown[p].optLong("id")

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: LayoutInflater.from(this@MainActivity).inflate(R.layout.item_note, parent, false)
            val n = shown[pos]
            val t = n.optString("title")
            val b = n.optString("body").trim().replace('\n', ' ')
            v.findViewById<TextView>(R.id.avatar).text = initial(t)
            v.findViewById<TextView>(R.id.itemTitle).text = if (t.isEmpty()) getString(R.string.untitled) else t
            v.findViewById<TextView>(R.id.preview).text = if (b.isEmpty()) getString(R.string.no_body) else b
            v.findViewById<TextView>(R.id.time).text = ago(timeOf(n))
            if (animated.add(n.optLong("id"))) UiKit.enter(v, 40L * pos)
            return v
        }
    }

    companion object {
        fun timeOf(n: JSONObject): Long {
            var t = n.optLong("at", 0L)
            if (t == 0L) t = n.optLong("time", 0L)
            if (t == 0L) t = n.optLong("id", 0L)
            return t
        }

        fun initial(title: String): String {
            val t = title.trim()
            if (t.isEmpty()) return "📝"
            val cp = t.codePointAt(0)
            return String(Character.toChars(Character.toUpperCase(cp)))
        }
    }
}
