package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * v1.5: keeps an auto-edit alive while the screen is off / the app is in the background / swiped from recents:
 * foreground service (type mediaProcessing on Android 15+, dataSync before) + a partial wake lock, with a live
 * progress notification. The actual work is [EditRunner]; this only keeps the process and CPU awake and shows %.
 */
class EditExportService : Service() {
    companion object {
        private const val CH = "friday_edit"
        private const val CH_DONE = "friday_edit_done"
        private const val ID = 4411
        private const val ID_DONE = 4412
        private const val ACTION_STOP = "stop"
        private const val ACTION_CANCEL = "cancel"
        private var wake: PowerManager.WakeLock? = null
        @Volatile private var running = false
        private var lastPct = -1

        fun start(ctx: Context, msg: String) {
            val i = Intent(ctx, EditExportService::class.java).putExtra("msg", msg)
            try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (_: Throwable) { }
            acquire(ctx)
        }

        private fun acquire(ctx: Context) {
            if (wake?.isHeld == true) return
            try {
                wake = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:autoedit").apply {
                    setReferenceCounted(false); acquire(3 * 60 * 60 * 1000L)
                }
            } catch (_: Throwable) { }
        }

        private fun release() { try { if (wake?.isHeld == true) wake?.release() } catch (_: Throwable) { }; wake = null }

        fun update(ctx: Context, pct: Int, etaSec: Int, msg: String) {
            if (!running || pct == lastPct) return
            lastPct = pct
            try { nm(ctx).notify(ID, build(ctx, pct, msg, etaSec)) } catch (_: Throwable) { }
        }

        fun finish(ctx: Context, ok: Boolean, msg: String, output: String?) {
            stop(ctx)
            try { nm(ctx).notify(ID_DONE, doneNotification(ctx, ok, msg, output)) } catch (_: Throwable) { }
        }

        /** v1.55: the app process came back and an export was left unfinished → one honest notification (tap = editor with "🔁 Fir se shuru karo"). */
        fun notifyInterrupted(ctx: Context) {
            try { nm(ctx).notify(ID_DONE, doneNotification(ctx, false, "Pichla edit beech mein ruk gaya — tap karke 🔁 fir se shuru karo", null)) } catch (_: Throwable) { }
        }

        fun doneNotification(ctx: Context, ok: Boolean, msg: String, output: String?): Notification {
            channels(ctx)
            val b = builder(ctx, CH_DONE).setContentTitle(if (ok) "Friday: Video ready ✅" else "Friday: edit ruk gaya").setContentText(msg)
                .setAutoCancel(true).setContentIntent(openEditor(ctx))
            if (ok && output != null) {
                val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, android.net.Uri.parse(output)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val chooser = Intent.createChooser(send, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val pi = PendingIntent.getActivity(ctx, 9, chooser, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                @Suppress("DEPRECATION")
                b.addAction(Notification.Action.Builder(null, "Share", pi).build())
            }
            if (ok) {
                // v1.14: re-edit the full project in Studio / open the video library
                val studio = PendingIntent.getActivity(ctx, 11, StudioLoad.intent(ctx, StudioLoad.latestProject(ctx), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val lib = PendingIntent.getActivity(ctx, 12, Intent(ctx, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VIDEOS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                V148AutoEdit.notifAction(ctx, output)?.let { b.addAction(it) }                    // v1.48: "InShot mein kholo" (replaces "Meri Videos"; 3 actions show)
                @Suppress("DEPRECATION") b.addAction(Notification.Action.Builder(null, "✏️ Edit Studio mein kholo", studio).build())
                if (output == null) { @Suppress("DEPRECATION") b.addAction(Notification.Action.Builder(null, "Meri Videos", lib).build()) }
            }
            return b.build()
        }

        fun stop(ctx: Context) {
            release(); lastPct = -1
            try { ctx.startService(Intent(ctx, EditExportService::class.java).setAction(ACTION_STOP)) } catch (_: Throwable) {
                try { nm(ctx).cancel(ID) } catch (_: Throwable) { }
            }
        }

        private fun nm(ctx: Context) = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        private fun channels(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            nm(ctx).createNotificationChannel(NotificationChannel(CH, "Video edit progress", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            nm(ctx).createNotificationChannel(NotificationChannel(CH_DONE, "Video ready", NotificationManager.IMPORTANCE_DEFAULT))
        }

        @Suppress("DEPRECATION")
        private fun builder(ctx: Context, ch: String) = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, ch) else Notification.Builder(ctx))
            .setSmallIcon(R.drawable.ic_stat_jarvis)

        private fun openEditor(ctx: Context): PendingIntent = PendingIntent.getActivity(ctx, 7, Intent(ctx, AutoEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun build(ctx: Context, pct: Int, msg: String, etaSec: Int = -1): Notification {
            channels(ctx)
            val cancel = PendingIntent.getService(ctx, 8, Intent(ctx, EditExportService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            @Suppress("DEPRECATION")
            // v1.48: "Step 4/5: Video encode… 63%  •  ~2 min baaki" (the runner's real stages: analyse, plan, overlays, encode, save)
            return builder(ctx, CH).setContentTitle(V148Steps.title(pct, msg, etaSec)).setSubText("Friday video edit").setContentText(msg)
                .setProgress(100, pct.coerceIn(0, 100), pct <= 0).setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(openEditor(ctx)).addAction(Notification.Action.Builder(null, "Cancel", cancel).build()).build()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { running = false; stopForegroundCompat(); stopSelf(); return START_NOT_STICKY }
            ACTION_CANCEL -> { EditRunner.cancel(applicationContext); Assistant.say(Masti.maybe("Edit cancel kar diya.", Masti.Ev.CANCEL)); running = false; stopForegroundCompat(); stopSelf(); return START_NOT_STICKY }
        }
        val n = build(this, (EditRunner.progress * 100).toInt(), intent?.getStringExtra("msg") ?: EditRunner.status)
        try {
            if (Build.VERSION.SDK_INT >= 35) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            else if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(ID, n)
            running = true
        } catch (e: Throwable) {
            // e.g. a background-start restriction: the edit still runs while the app process lives
            Assistant.addLog("SYS", "Edit service foreground failed: ${e.message}")
        }
        acquire(this)
        if (!EditRunner.busy) { running = false; stopForegroundCompat(); stopSelf() }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun stopForegroundCompat() { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true) }

    /** Swiped from recents: keep going (the runner lives in this process); the notification stays. */
    override fun onTaskRemoved(rootIntent: Intent?) { super.onTaskRemoved(rootIntent) }

    /** Android 15 time-limit callback for mediaProcessing/dataSync: stop cleanly instead of crashing. */
    override fun onTimeout(startId: Int, fgsType: Int) { EditRunner.cancel(applicationContext); stopSelf() }
    override fun onDestroy() { running = false; release(); super.onDestroy() }
}
