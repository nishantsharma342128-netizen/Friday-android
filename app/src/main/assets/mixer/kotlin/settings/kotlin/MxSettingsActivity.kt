package __PKG__

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Settings block (ISHA App Mixer): dark mode for the whole app, font size, vibration, clear data. */
class MxSettingsActivity : Activity() {
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_settings)
        UiKit.polish(this)
        findViewById<Button>(R.id.mx_back).setOnClickListener { finish() }
        val dark = findViewById<Switch>(R.id.mx_settings_dark)
        val big = findViewById<Switch>(R.id.mx_settings_big)
        val vibe = findViewById<Switch>(R.id.mx_settings_vibe)
        dark.isChecked = UiKit.isDark(this)
        big.isChecked = prefs.getBoolean("mx_settings_big", false)
        vibe.isChecked = prefs.getBoolean("mx_settings_vibe", true)
        applyFont()
        dark.setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("dark", on).apply(); recreate() }
        big.setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("mx_settings_big", on).apply(); applyFont() }
        vibe.setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("mx_settings_vibe", on).apply() }
        findViewById<Button>(R.id.mx_settings_clear).setOnClickListener {
            AlertDialog.Builder(this).setTitle("Sab data clear karein?")
                .setMessage("List, notes, form entries, scores… sab hat jayega. (Dark mode aur PIN rahenge)")
                .setPositiveButton("Clear") { _, _ -> clearAll() }
                .setNegativeButton("Nahi", null).show()
        }
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0" } catch (e: Exception) { "1.0" }
        findViewById<TextView>(R.id.mx_settings_info).text = "Version $version · Android ${Build.VERSION.RELEASE}\nISHA App Mixer (JARVIS) se bana"
    }

    private fun applyFont() {
        val s = if (prefs.getBoolean("mx_settings_big", false)) 21f else 17f
        listOf(R.id.mx_settings_dark, R.id.mx_settings_big, R.id.mx_settings_vibe).forEach { findViewById<Switch>(it).textSize = s }
    }

    private fun clearAll() {
        val e = prefs.edit()
        prefs.all.keys.filter { it != "dark" && it != "mx_login_pin" }.forEach { e.remove(it) }
        e.apply()
        UiKit.snack(this, "Data clear ho gaya ✅")
    }
}
