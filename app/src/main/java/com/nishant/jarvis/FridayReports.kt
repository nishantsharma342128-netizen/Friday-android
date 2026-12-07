package com.nishant.jarvis

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.util.Calendar
import java.util.TimeZone

/** Optional local report alert. Inexact Android alarms may be delayed by battery saving. */
object FridayAlerts {
    const val CHANNEL = "friday_daily"
    fun schedule(ctx: Context, enabled: Boolean) {
        val alarm = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 160, Intent(ctx, FridayReportReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.cancel(pi)
        if (!enabled) return
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
        }
        alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP, cal.timeInMillis,
            AlarmManager.INTERVAL_DAY, pi)
    }
}

class FridayReportReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val store = FridayStore(ctx)
        if (!store.isDailyEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(FridayAlerts.CHANNEL, "Friday daily report", NotificationManager.IMPORTANCE_DEFAULT))
        val now = System.currentTimeMillis()
        if (!store.claimNotification(now)) return
        store.saveReport(now)
        val pi = PendingIntent.getActivity(ctx, 161, Intent(ctx, FridayManagerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, FridayAlerts.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("Friday · daily content report")
            .setContentText("Your report is ready in Friday. Tap to review sources and drafts.")
            .setContentIntent(pi).setAutoCancel(true).build()
        try { nm.notify(160, n) } catch (_: SecurityException) { }
    }
}
