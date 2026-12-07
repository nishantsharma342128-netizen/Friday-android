package __PKG__

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import java.security.MessageDigest

/** Login block (ISHA App Mixer): local app lock. First time = set a PIN/password, later = enter it. Only a SHA-256 hash is saved. */
class MxLoginActivity : Activity() {
    companion object {
        var unlocked = false
        private const val KEY = "mx_login_pin"
        fun hash(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(("mx-" + s).toByteArray(Charsets.UTF_8)).joinToString("") { String.format("%02x", it) }
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var pin: EditText
    private lateinit var pin2: EditText
    private lateinit var msg: TextView
    private var wrong = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_login)
        UiKit.polish(this)
        pin = findViewById<EditText>(R.id.mx_login_pin)
        pin2 = findViewById<EditText>(R.id.mx_login_pin2)
        msg = findViewById<TextView>(R.id.mx_login_msg)
        val first = prefs.getString(KEY, "").isNullOrEmpty()
        msg.text = if (first) "Pehli baar: apna PIN ya password banao (4+ akshar)" else "PIN / password daalo"
        pin2.visibility = if (first) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.mx_login_go).setOnClickListener { go(first) }
    }

    private fun go(first: Boolean) {
        val p = pin.text.toString()
        if (first) {
            if (p.length < 4) { pin.error = "Kam se kam 4 akshar"; return }
            if (p != pin2.text.toString()) { pin2.error = "Dono same nahi hain"; return }
            prefs.edit().putString(KEY, hash(p)).apply()
            open()
        } else if (hash(p) == prefs.getString(KEY, "")) {
            open()
        } else {
            wrong++
            pin.setText("")
            msg.text = "❌ Galat PIN ($wrong baar). Dobara try karo"
        }
    }

    private fun open() {
        unlocked = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
