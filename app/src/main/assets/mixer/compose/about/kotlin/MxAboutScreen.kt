package __PKG__

import android.content.Context
import android.content.Intent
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object MxAboutInfo {
    fun version(ctx: Context): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= 33) ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0))
            else @Suppress("DEPRECATION") ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            info.versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }
    }
}

@Composable
fun MxAboutScreen() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val name = stringResource(R.string.app_name)
    val version = remember { MxAboutInfo.version(ctx) }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val shape = RoundedCornerShape(Kit.Radius + 8.dp)
        Column(
            Modifier.fillMaxWidth().shadow(Kit.Elevation, shape).clip(shape).background(Kit.headerBrush).padding(vertical = 28.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)).background(Color.White.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                Text("🧩", fontSize = 48.sp)
            }
            Spacer(Modifier.height(14.dp))
            Text(name, style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("Version $version", style = MaterialTheme.typography.labelLarge, color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f)).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        AppCard(padding = 4.dp) {
            val rows = listOf(
                Triple("🧩", "Karen App Mixer se bana", "Karen ke andar, bina AI ke"),
                Triple("⚡", "Bina internet chalta hai", "Koi server nahi, koi login nahi"),
                Triple("🔒", "Data sirf aapke phone mein", "Kahin upload nahi hota"),
                Triple("💜", "Kotlin + Jetpack Compose", "Modern Android, Material 3")
            )
            rows.forEachIndexed { i, r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                        Text(r.first, fontSize = 18.sp)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.second, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                        Text(r.third, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                }
                if (i < rows.size - 1) HorizontalDivider(color = cs.outline.copy(alpha = 0.5f), modifier = Modifier.padding(start = 68.dp, end = 12.dp))
            }
        }
        PrimaryButton("⭐ Share app", onClick = {
            try {
                val send = Intent(Intent.ACTION_SEND)
                send.type = "text/plain"
                send.putExtra(Intent.EXTRA_SUBJECT, name)
                send.putExtra(Intent.EXTRA_TEXT, "Ye app try karo: $name ($version) — Karen App Mixer (Karen) se bana 🚀")
                val chooser = Intent.createChooser(send, "Share karo")
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(chooser)
            } catch (e: Exception) {
                Toast.makeText(ctx, "Share nahi ho paya", Toast.LENGTH_SHORT).show()
            }
        }, modifier = Modifier.fillMaxWidth())
        Text("Made with Karen ✨", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
    }
}
