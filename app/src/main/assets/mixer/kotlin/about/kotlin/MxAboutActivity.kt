package __PKG__

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast

/** ℹ️ About: app ka naam, version aur share button. */
class MxAboutActivity : Activity() {
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_about)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        val version = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
        } catch (e: PackageManager.NameNotFoundException) {
            "1.0"
        }
        findViewById<TextView>(R.id.mx_about_version).text = "Version $version"
        val opens = prefs.getInt("mx_about_opens", 0) + 1
        prefs.edit().putInt("mx_about_opens", opens).apply()
        findViewById<TextView>(R.id.mx_about_device).text =
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\nYe screen $opens baar khuli"
        findViewById<View>(R.id.mx_about_share).setOnClickListener {
            val name = getString(R.string.app_name)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, name)
                putExtra(Intent.EXTRA_TEXT, "Mera app \"$name\" (v$version) dekho! Karen App Mixer (Karen) se bana 🧩")
            }
            try {
                startActivity(Intent.createChooser(i, "App share karo"))
            } catch (e: ActivityNotFoundException) {
                UiKit.snack(this, "Share karne wala app nahi mila")
            }
        }
    }
}
