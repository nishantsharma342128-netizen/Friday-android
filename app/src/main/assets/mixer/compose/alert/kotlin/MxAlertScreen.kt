package __PKG__

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun MxAlertVibrate(ctx: Context, pattern: LongArray) {
    val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
    if (v == null || !v.hasVibrator()) {
        Toast.makeText(ctx, "Is phone mein vibration nahi hai", Toast.LENGTH_SHORT).show()
        return
    }
    if (Build.VERSION.SDK_INT >= 26) {
        v.vibrate(VibrationEffect.createWaveform(pattern, -1))
    } else {
        @Suppress("DEPRECATION")
        v.vibrate(pattern, -1)
    }
}

fun MxAlertNotify(ctx: Context, title: String, text: String): Boolean {
    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
    val channelId = "mx_alert_channel"
    if (Build.VERSION.SDK_INT >= 26) {
        val ch = NotificationChannel(channelId, "Alerts", NotificationManager.IMPORTANCE_DEFAULT)
        ch.description = "App ki notifications"
        nm.createNotificationChannel(ch)
    }
    val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent()
    open.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    val piFlags = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_UPDATE_CURRENT
    val pi = PendingIntent.getActivity(ctx, 0, open, piFlags)
    val b: Notification.Builder = if (Build.VERSION.SDK_INT >= 26) {
        Notification.Builder(ctx, channelId)
    } else {
        @Suppress("DEPRECATION")
        Notification.Builder(ctx)
    }
    b.setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(pi)
        .setAutoCancel(true)
    return try {
        nm.notify((System.currentTimeMillis() % 100000).toInt(), b.build())
        true
    } catch (e: SecurityException) {
        false
    }
}

@Composable
fun MxAlertSection(emoji: String, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Text(emoji, fontSize = 20.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MxAlertScreen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var title by remember { mutableStateOf(prefs.getString("mx_alert_title", "Yaad dilana") ?: "Yaad dilana") }
    var text by remember { mutableStateOf(prefs.getString("mx_alert_text", "Paani pee lo 💧") ?: "Paani pee lo 💧") }
    var sent by remember { mutableStateOf(prefs.getInt("mx_alert_count", 0)) }

    val send: () -> Unit = {
        prefs.edit().putString("mx_alert_title", title).putString("mx_alert_text", text).apply()
        if (MxAlertNotify(ctx, title.ifBlank { "Alert" }, text.ifBlank { "Notification aa gayi 🔔" })) {
            sent += 1
            prefs.edit().putInt("mx_alert_count", sent).apply()
            Toast.makeText(ctx, "Notification bhej di ✅", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(ctx, "Notification nahi gayi, permission check karo", Toast.LENGTH_LONG).show()
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) send() else Toast.makeText(ctx, "Notification ki permission nahi mili", Toast.LENGTH_LONG).show()
    }

    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AnimatedItem(0) {
            AppCard {
                MxAlertSection("📳", "Vibration", "Phone ko halka sa hilao")
                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("📳 Vibrate", onClick = { MxAlertVibrate(ctx, longArrayOf(0, 400)) }, modifier = Modifier.weight(1f))
                    SoftButton("〰️ Pattern", onClick = { MxAlertVibrate(ctx, longArrayOf(0, 150, 100, 150, 100, 400)) }, modifier = Modifier.weight(1f))
                }
            }
        }
        AnimatedItem(1) {
            AppCard {
                MxAlertSection("🔔", "Notification", "Apna message likho aur bhejo")
                Spacer(Modifier.height(14.dp))
                KitTextField(value = title, onValueChange = { title = it }, label = "Title")
                Spacer(Modifier.height(10.dp))
                KitTextField(value = text, onValueChange = { text = it }, label = "Message", singleLine = false, minLines = 3)
                Spacer(Modifier.height(14.dp))
                SectionTitle("Preview")
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceVariant).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Kit.headerBrush), contentAlignment = Alignment.Center) {
                        Text("🔔", fontSize = 17.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title.ifBlank { "Alert" }, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1)
                        Text(text.ifBlank { "Notification aa gayi 🔔" }, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2)
                    }
                    Text("abhi", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(14.dp))
                PrimaryButton(
                    "🔔 Notification bhejo",
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            send()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        ListRow(
            title = if (sent > 0) "$sent notification bheji" else "Abhi tak koi notification nahi",
            subtitle = if (sent > 0) "Sab badhiya chal raha hai ✅" else "Upar se pehli notification bhejo",
            emoji = "📨",
            trailing = null
        )
    }
}
