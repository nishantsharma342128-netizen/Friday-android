package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Android 14+ doesn't let a microphone service start at boot, so we post a one-tap "Start JARVIS" notification. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            intent.action != Intent.ACTION_TIME_CHANGED && intent.action != Intent.ACTION_TIMEZONE_CHANGED) return
        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) { try { PostScheduler.rearmAll(ctx); AutoPilot.schedule(ctx) } catch (_: Exception) {}; try { HfReminders.rescheduleAll(ctx) } catch (_: Throwable) {}; return }
        Prefs.init(ctx)
        if (RemoteState.on(ctx)) RemoteWatchService.sync(ctx)
        try { RemoteScheduledWa.arm(ctx) } catch (_: Exception) {}
        try { RemoteAlarm.arm(ctx) } catch (_: Exception) {}
        FridayAlerts.schedule(ctx, FridayStore(ctx).isDailyEnabled())
        try { PowerPack.scheduleReminders(ctx) } catch (_: Exception) {}
        try { McuStore.init(ctx); McuEco.schedule(ctx) } catch (_: Exception) {}   // v1.21
        try { PostScheduler.rearmAll(ctx) } catch (_: Exception) {}   // v1.29 FRIDAY posts
        try { HfReminders.rescheduleAll(ctx) } catch (_: Throwable) {}   // v1.45 voice reminders
        try { J2Alarm.rearm(ctx) } catch (_: Throwable) {}   // v1.46 J2: briefing / score alerts / daily wallpaper / sleep timer
        try { AutoPilot.schedule(ctx) } catch (_: Exception) {}
        try { TelegramBotService.sync(ctx) } catch (_: Exception) {}   // v1.31 Telegram bot restarts after reboot / update
        if (!Prefs.serviceWanted) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel("jarvis_boot", "Friday start reminder", NotificationManager.IMPORTANCE_DEFAULT))
        val pi = PendingIntent.getActivity(ctx, 5, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, "jarvis_boot")
            .setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentTitle("Tap once to start Friday")
            .setContentText("Phone restart hua hai. Ek baar tap karo, \"Friday\" wake word wapas sunne lagega")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { nm.notify(8, n) } catch (_: SecurityException) {}
    }
}
