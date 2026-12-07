package com.nishant.jarvis

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar

/** Owner-confirmed exact alarm via setAlarmClock; never silently changes another app's alarms. */
object RemoteAlarm {
    private fun p(c: Context) = c.getSharedPreferences("jarvis_remote_alarm", Context.MODE_PRIVATE)
    fun schedule(c: Context, hour: Int, minute: Int) {
        require(hour in 0..23 && minute in 0..59)
        val whenAt = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        p(c).edit().putLong("at", whenAt).apply(); arm(c)
    }
    fun arm(c: Context) {
        val at = p(c).getLong("at", 0); if (at <= System.currentTimeMillis()) return
        val fire = PendingIntent.getBroadcast(c, 11731, Intent(c, RemoteAlarmReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(c, 11731, Intent(c, RemoteActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        Compat.alarmClock(c, at, open, fire)
    }
    fun fired(c: Context): Boolean {
        val at = p(c).getLong("at", 0)
        if (at <= 0 || at > System.currentTimeMillis() + 30_000L) return false
        p(c).edit().remove("at").apply(); return true
    }
}
class RemoteAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { if (RemoteAlarm.fired(c)) RemoteRinger.ring(c, false) }
}
