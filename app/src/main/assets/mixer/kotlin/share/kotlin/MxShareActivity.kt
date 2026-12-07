package __PKG__

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView

/** 📤 Share: koi bhi text WhatsApp ya kisi bhi app pe bhejo. */
class MxShareActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var text: EditText
    private lateinit var info: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_share)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        text = findViewById<EditText>(R.id.mx_share_text)
        info = findViewById<TextView>(R.id.mx_share_info)
        text.setText(prefs.getString("mx_share_draft", ""))
        findViewById<View>(R.id.mx_share_send).setOnClickListener { share(false) }
        findViewById<View>(R.id.mx_share_wa).setOnClickListener { share(true) }
        for (id in intArrayOf(R.id.mx_share_chip1, R.id.mx_share_chip2, R.id.mx_share_chip3, R.id.mx_share_chip4)) {
            findViewById<TextView>(id).setOnClickListener { v ->
                text.setText((v as TextView).text)
                text.setSelection(text.text.length)
                UiKit.pop(v)
            }
        }
        showCount()
    }

    private fun share(whatsapp: Boolean) {
        val s = text.text.toString().trim()
        if (s.isEmpty()) {
            UiKit.snack(this, "Pehle kuch likho ✍️")
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, s)
        }
        prefs.edit().putInt("mx_share_count", prefs.getInt("mx_share_count", 0) + 1).apply()
        showCount()
        if (whatsapp) {
            try {
                startActivity(Intent(send).setPackage("com.whatsapp"))
                return
            } catch (e: ActivityNotFoundException) {
                UiKit.snack(this, "WhatsApp nahi mila — dusra app chuno")
            }
        }
        try {
            startActivity(Intent.createChooser(send, "Kahan share karna hai?"))
        } catch (e: ActivityNotFoundException) {
            UiKit.snack(this, "Share karne wala koi app nahi mila")
        }
    }

    private fun showCount() {
        val n = prefs.getInt("mx_share_count", 0)
        info.text = if (n == 0) "Likho aur share karo — WhatsApp, Telegram, Gmail kuch bhi" else "Ab tak $n baar share kiya"
    }

    override fun onPause() {
        super.onPause()
        prefs.edit().putString("mx_share_draft", text.text.toString()).apply()
    }
}
