package __PKG__

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun MxShareIntent(text: String): Intent {
    val i = Intent(Intent.ACTION_SEND)
    i.type = "text/plain"
    i.putExtra(Intent.EXTRA_TEXT, text)
    return i
}

fun MxShareChooser(ctx: Context, text: String) {
    try {
        val c = Intent.createChooser(MxShareIntent(text), "Kahan bhejna hai?")
        c.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(c)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "Share karne wala koi app nahi mila", Toast.LENGTH_LONG).show()
    }
}

val MxShareQuick = listOf("Good morning ☀️", "Kahan ho? 📍", "Happy birthday 🎂", "Thank you 🙏")

@Composable
fun MxShareChip(text: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (dark) cs.surfaceVariant else cs.primaryContainer)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (dark) Color.White else cs.primary)
    }
}

@Composable
fun MxShareScreen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    var text by remember { mutableStateOf(prefs.getString("mx_share_last", "") ?: "") }
    val save: () -> Unit = { prefs.edit().putString("mx_share_last", text).apply() }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Text("📤", fontSize = 20.sp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Message likho", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("Phir WhatsApp ya kisi bhi app pe bhejo", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(14.dp))
            KitTextField(
                value = text,
                onValueChange = { text = it },
                label = "Message",
                singleLine = false,
                minLines = 5,
                placeholder = "Yahan likho…"
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${text.length} akshar", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (text.isNotEmpty()) {
                    Text(
                        "🧹 Saaf karo",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { text = ""; save() }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
        SectionTitle("Jaldi wale messages")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            MxShareChip(MxShareQuick[0]) { text = MxShareQuick[0] }
            MxShareChip(MxShareQuick[1]) { text = MxShareQuick[1] }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            MxShareChip(MxShareQuick[2]) { text = MxShareQuick[2] }
            MxShareChip(MxShareQuick[3]) { text = MxShareQuick[3] }
        }
        Spacer(Modifier.height(2.dp))
        PrimaryButton(
            "📤 Share karo",
            onClick = {
                if (text.isBlank()) {
                    Toast.makeText(ctx, "Pehle kuch likho", Toast.LENGTH_SHORT).show()
                } else {
                    save()
                    MxShareChooser(ctx, text)
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        SoftButton(
            "💬 WhatsApp pe bhejo",
            onClick = {
                if (text.isBlank()) {
                    Toast.makeText(ctx, "Pehle kuch likho", Toast.LENGTH_SHORT).show()
                } else {
                    save()
                    val i = MxShareIntent(text)
                    i.setPackage("com.whatsapp")
                    try {
                        ctx.startActivity(i)
                    } catch (e: ActivityNotFoundException) {
                        Toast.makeText(ctx, "WhatsApp nahi mila, dusra app chuno", Toast.LENGTH_SHORT).show()
                        MxShareChooser(ctx, text)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
