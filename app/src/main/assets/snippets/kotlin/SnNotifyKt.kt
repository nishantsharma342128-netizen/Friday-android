package __PKG__

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** Notification helper; Android 13+ needs POST_NOTIFICATIONS granted at runtime. */
object SnNotifyKt {
    private const val CH = "sn_main_kt"

    @Suppress("DEPRECATION")
    fun show(c: Context, id: Int, title: String, text: String, open: Class<out Activity>) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val b = if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CH, "General", NotificationManager.IMPORTANCE_DEFAULT))
            Notification.Builder(c, CH)
        } else Notification.Builder(c)
        val intent = Intent(c, open).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(c, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        b.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
        nm.notify(id, b.build())
    }
}
