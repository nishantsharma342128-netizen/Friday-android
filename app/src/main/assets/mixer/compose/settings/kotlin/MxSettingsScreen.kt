package __PKG__

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object MxSettingsInfo {
    fun version(ctx: Context): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= 33) ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0))
            else @Suppress("DEPRECATION") ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            (info.versionName ?: "1.0") + " (" + code + ")"
        } catch (e: Exception) {
            "1.0"
        }
    }
}

@Composable
fun MxSettingsRow(title: String, sub: String, checked: Boolean, big: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    // "🌙 Dark mode" -> emoji avatar + "Dark mode"
    val parts = title.split(" ", limit = 2)
    val hasEmoji = parts.size == 2 && parts[0].isNotEmpty() && !parts[0][0].isLetterOrDigit()
    AppCard(padding = 14.dp, onClick = { onChange(!checked) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (hasEmoji) {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                    Text(parts[0], fontSize = 20.sp)
                }
                Spacer(Modifier.width(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(if (hasEmoji) parts[1] else title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, fontSize = if (big) 20.sp else 16.sp)
                Text(sub, style = MaterialTheme.typography.bodyMedium, fontSize = if (big) 16.sp else 14.sp, color = cs.onSurfaceVariant)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = cs.primary,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = cs.surfaceVariant,
                    uncheckedBorderColor = cs.outline
                )
            )
        }
    }
}

@Composable
fun MxSettingsScreen(dark: Boolean, onDark: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var big by remember { mutableStateOf(prefs.getBoolean("mx_settings_big", false)) }
    var askClear by remember { mutableStateOf(false) }
    val version = remember { MxSettingsInfo.version(ctx) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val shape = RoundedCornerShape(Kit.Radius + 4.dp)
        Row(
            Modifier.fillMaxWidth().shadow(Kit.Elevation, shape).clip(shape).background(Kit.headerBrush).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                Text("⚙️", fontSize = 26.sp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Settings", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text("App ko apne hisaab se set karo", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
            }
        }
        SectionTitle("Dikhawat")
        MxSettingsRow("🌙 Dark mode", if (dark) "On hai · aankhon ko aaram" else "Off hai", dark, big) { onDark(it) }
        MxSettingsRow("🔠 Font bada", if (big) "Bade akshar on" else "Normal size", big, big) { v ->
            big = v
            prefs.edit().putBoolean("mx_settings_big", v).apply()
        }
        SectionTitle("Data")
        AppCard(padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Kit.Danger.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Text("🧹", fontSize = 20.sp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Saara data saaf karo", style = MaterialTheme.typography.titleMedium, color = cs.onSurface, fontSize = if (big) 20.sp else 16.sp)
                    Text("Dark mode aur PIN rahega", style = MaterialTheme.typography.bodyMedium, fontSize = if (big) 16.sp else 14.sp, color = cs.onSurfaceVariant)
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(Kit.ButtonRadius)).background(Kit.Danger.copy(alpha = 0.12f))
                    .clickable { askClear = true },
                contentAlignment = Alignment.Center
            ) { Text("🗑 Sab data clear karo", style = MaterialTheme.typography.labelLarge, color = Kit.Danger) }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text("ℹ️ Version $version", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium, fontSize = if (big) 16.sp else 12.sp, color = cs.onSurfaceVariant)
    }

    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = cs.surface,
            icon = { Text("🧹", fontSize = 28.sp) },
            title = { Text("Sab data clear karein?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("List, notes, form entries, counter sab hat jayenge. Ye wapas nahi aayega.", color = cs.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    val ed = prefs.edit()
                    for (k in prefs.all.keys) {
                        if (k != "dark" && k != "mx_login_pin") ed.remove(k)
                    }
                    ed.apply()
                    big = false
                    askClear = false
                    Toast.makeText(ctx, "Data clear ho gaya ✅", Toast.LENGTH_SHORT).show()
                }) { Text("Haan, clear karo", color = Kit.Danger, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Nahi") } }
        )
    }
}
