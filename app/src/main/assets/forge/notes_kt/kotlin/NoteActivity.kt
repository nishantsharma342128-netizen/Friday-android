package __PKG__

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.View
import android.widget.EditText
import android.widget.TextView

class NoteActivity : Activity() {
    private var id = 0L
    private lateinit var title: EditText
    private lateinit var body: EditText
    private lateinit var words: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_note)
        title = findViewById<EditText>(R.id.title)
        body = findViewById<EditText>(R.id.body)
        words = findViewById<TextView>(R.id.words)
        val barTitle = findViewById<TextView>(R.id.bar_title)
        val meta = findViewById<TextView>(R.id.meta)
        id = intent.getLongExtra("id", 0L)
        var isNew = true
        if (id != 0L) {
            NoteStore.find(this, id)?.let { n ->
                isNew = false
                title.setText(n.optString("title"))
                body.setText(n.optString("body"))
                meta.text = getString(R.string.edited_fmt, DateFormat.format("d MMM, h:mm a", MainActivity.timeOf(n)).toString())
            }
        } else {
            id = System.currentTimeMillis()
        }
        if (isNew) {
            barTitle.setText(R.string.new_title)
            meta.text = DateFormat.format("EEEE, d MMM", System.currentTimeMillis())
        }
        updateWords()
        body.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = updateWords()
            override fun afterTextChanged(s: Editable?) {}
        })
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        val save = View.OnClickListener {
            if (title.text.toString().isNotBlank() || body.text.toString().isNotBlank())
                UiKit.snack(this, getString(R.string.saved))
            finish()
        }
        findViewById<View>(R.id.save).setOnClickListener(save)
        findViewById<View>(R.id.done).setOnClickListener(save)
        findViewById<View>(R.id.share).setOnClickListener {
            val s = Intent(Intent.ACTION_SEND)
            s.type = "text/plain"
            s.putExtra(Intent.EXTRA_TEXT, "${title.text}\n\n${body.text}")
            startActivity(Intent.createChooser(s, getString(R.string.share)))
        }
        findViewById<View>(R.id.delete).setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage(R.string.delete_q)
                .setPositiveButton(R.string.delete) { _, _ ->
                    NoteStore.delete(this, id)
                    id = -1L
                    finish()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        UiKit.polish(this)
    }

    private fun updateWords() {
        val s = body.text.toString().trim()
        val n = if (s.isEmpty()) 0 else s.split(Regex("\\s+")).size
        words.text = getString(R.string.words_fmt, n)
    }

    override fun onPause() {
        super.onPause()
        if (id == -1L) return
        val t = title.text.toString().trim()
        val b = body.text.toString()
        if (t.isNotEmpty() || b.isNotBlank()) NoteStore.save(this, id, t, b)
    }
}
