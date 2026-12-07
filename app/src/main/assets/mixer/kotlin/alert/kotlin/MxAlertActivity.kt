package __PKG__

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.widget.EditText
import android.widget.TextView

/** 🔔 Alert: phone vibrate karo aur apni notification bhejo. */
class MxAlertActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var title: EditText
    private lateinit var text: EditText
    private lateinit var info: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_alert)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        title = findViewById<EditText>(R.id.mx_alert_title)
        text = findViewById<EditText>(R.id.mx_alert_text)
        info = findViewById<TextView>(R.id.mx_alert_info)
        title.setText(prefs.getString("mx_alert_title", ""))
        text.setText(prefs.getString("mx_alert_text", ""))
        findViewById<View>(R.id.mx_alert_vibrate).setOnClickListener { vibrate() }
        findViewById<View>(R.id.mx_alert_notify).setOnClickListener { askAndNotify() }
        info.text = "Ab tak ${prefs.getInt("mx_alert_count", 0)} notification bheji"
        val w = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { preview() }
        }
        title.addTextChangedListener(w)
        text.addTextChangedListener(w)
        preview()
    }

    private fun preview() {
        val t = title.text.toString().trim()
        val m = text.text.toString().trim()
        findViewById<TextView>(R.id.mx_alert_preview_title).text = if (t.isEmpty()) getString(R.string.app_name) else t
        findViewById<TextView>(R.id.mx_alert_preview_text).text = if (m.isEmpty()) "Ye notification Karen App Mixer app se aayi 🔔" else m
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        if (vib == null || !vib.hasVibrator()) {
            UiKit.snack(this, "Is phone mein vibration nahi hai")
            return
        }
        val pattern = longArrayOf(0, 300, 150, 300)
        if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(pattern, -1))
        else vib.vibrate(pattern, -1)
    }

    private fun askAndNotify() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(PERM) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(PERM), REQ_NOTIF)
            return
        }
        notifyNow()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_NOTIF) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) notifyNow()
        else UiKit.snack(this, "Notification ki permission nahi mili — Settings se allow karo")
    }

    @Suppress("DEPRECATION")
    private fun notifyNow() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val t = title.text.toString().trim().ifEmpty { getString(R.string.app_name) }
        val m = text.text.toString().trim().ifEmpty { "Ye notification Karen App Mixer app se aayi 🔔" }
        val b = if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Alerts", NotificationManager.IMPORTANCE_DEFAULT)
            ch.description = "App ki notifications"
            nm.createNotificationChannel(ch)
            Notification.Builder(this, CHANNEL)
        } else {
            Notification.Builder(this)
        }
        val open = Intent(this, MxAlertActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        b.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(t)
            .setContentText(m)
            .setStyle(Notification.BigTextStyle().bigText(m))
            .setContentIntent(pi)
            .setAutoCancel(true)
        val count = prefs.getInt("mx_alert_count", 0) + 1
        nm.notify(5800 + count % 50, b.build())
        prefs.edit().putInt("mx_alert_count", count).apply()
        info.text = "Notification bhej di ✅ (ab tak $count)"
        UiKit.pop(info)
    }

    override fun onPause() {
        super.onPause()
        prefs.edit().putString("mx_alert_title", title.text.toString())
            .putString("mx_alert_text", text.text.toString()).apply()
    }

    companion object {
        private const val CHANNEL = "mx_alert"
        private const val PERM = "android.permission.POST_NOTIFICATIONS"
        private const val REQ_NOTIF = 5801
    }
}
