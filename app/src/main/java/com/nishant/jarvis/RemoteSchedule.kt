package com.nishant.jarvis

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import java.util.Calendar

/** A timed local notification, NOT a background WhatsApp send. The owner taps to open a prefilled chat and taps Send. */
object RemoteScheduledWa {
    private fun p(c: Context) = c.getSharedPreferences("jarvis_wa_schedule", Context.MODE_PRIVATE)
    fun schedule(c: Context, number: String, text: String, at: Long) {
        require(RemoteCore.normalizedNumber(number) != null && text.isNotBlank() && at > System.currentTimeMillis())
        p(c).edit().putString("number", number).putString("text", text.take(500)).putLong("at", at).apply()
        arm(c)
    }
    fun whenAt(c: Context) = p(c).getLong("at", 0)
    fun arm(c: Context) {
        val at = whenAt(c); if (at <= System.currentTimeMillis()) return
        val alarm = c.getSystemService(AlarmManager::class.java)
        val fire = PendingIntent.getBroadcast(c, 11719, Intent(c, RemoteScheduledWaReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val show = PendingIntent.getActivity(c, 11719, Intent(c, RemoteScheduleActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        Compat.alarmClock(c, at, show, fire)
    }
    fun cancel(c: Context) {
        val fire = PendingIntent.getBroadcast(c, 11719, Intent(c, RemoteScheduledWaReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(AlarmManager::class.java).cancel(fire)
        p(c).edit().clear().apply()
    }
    fun ready(c: Context): Pair<String, String>? {
        val number = p(c).getString("number", "") ?: ""; val text = p(c).getString("text", "") ?: ""
        return if (RemoteCore.normalizedNumber(number) != null && text.isNotBlank()) number to text else null
    }
}

class RemoteScheduledWaReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val (number, text) = RemoteScheduledWa.ready(c) ?: return
        if (RemoteScheduledWa.whenAt(c) > System.currentTimeMillis() + 30_000L) return
        val url = Uri.parse("https://wa.me/${number.filter(Char::isDigit)}?text=${Uri.encode(text)}")
        val open = PendingIntent.getActivity(c, 11720, Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("wa_scheduled", "Scheduled WhatsApp", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(11719, Notification.Builder(c, "wa_scheduled").setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("WhatsApp message ready for $number").setContentText("Tap to open draft; SEND tap zaroori hai").setContentIntent(open).setAutoCancel(true).build())
        RemoteState.log(c, "Local", "Scheduled WhatsApp draft reminder shown; not sent")
        RemoteScheduledWa.cancel(c)
    }
}

class RemoteScheduleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🕒 Scheduled WhatsApp", { finish() }))
        c.addView(UiKit.helper(this, "Time par notification aayega. Tap karoge to WhatsApp chat mein draft khulega; send tumhe dabana hai. Bina tap ke WhatsApp message nahi jaata."))
        val existing = RemoteScheduledWa.whenAt(this)
        if (existing > System.currentTimeMillis()) c.addView(UiKit.helper(this, "Scheduled: ${android.text.format.DateFormat.format("dd MMM, hh:mm a", existing)} (new entry replaces this)"))
        val num = UiKit.field(this, "Phone +919876543210", "")
        val time = UiKit.field(this, "Time 18:30 (next occurrence)", "")
        val text = UiKit.field(this, "WhatsApp message", "")
        c.addView(UiKit.section(this, "Recipient number")); c.addView(num)
        c.addView(UiKit.section(this, "Time (24h HH:mm)")); c.addView(time)
        c.addView(UiKit.section(this, "Text")); c.addView(text)
        foot.addView(UiKit.primary(this, "Save reminder") {
            val n = RemoteCore.normalizedNumber(num.text.toString())
            val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(time.text.toString().trim())
            val hour = m?.groupValues?.get(1)?.toIntOrNull(); val minute = m?.groupValues?.get(2)?.toIntOrNull()
            if (n == null || hour == null || hour !in 0..23 || minute == null || minute !in 0..59 || text.text.isBlank()) { Toast.makeText(this, "Number, HH:mm aur message check karo", Toast.LENGTH_LONG).show(); return@primary }
            val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1) }
            try { RemoteScheduledWa.schedule(this, n, text.text.toString(), cal.timeInMillis); Toast.makeText(this, "Reminder set · SEND tap lagega", Toast.LENGTH_LONG).show(); finish() }
            catch (_: Exception) { Toast.makeText(this, "Alarm set nahi ho saka", Toast.LENGTH_LONG).show() }
        })
        if (existing > System.currentTimeMillis()) foot.addView(UiKit.secondary(this, "Cancel reminder") { RemoteScheduledWa.cancel(this); finish() })
    }
}
