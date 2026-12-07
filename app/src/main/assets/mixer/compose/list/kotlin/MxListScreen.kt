package __PKG__

import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

data class MxListEntry(val text: String, val done: Boolean)

object MxListStore {
fun load(ctx: Context): List<MxListEntry> {
    val out = ArrayList<MxListEntry>()
    try {
        val arr = JSONArray(ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getString("mx_list_items", "[]") ?: "[]")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o != null) {
                out.add(MxListEntry(o.optString("t"), o.optBoolean("d")))
            } else {
                // older/simple format: plain strings ("✅ " prefix = done)
                val s = arr.optString(i, "")
                if (s.isNotBlank()) {
                    val done = s.startsWith("✅")
                    out.add(MxListEntry(if (done) s.removePrefix("✅").trim() else s, done))
                }
            }
        }
    } catch (e: Exception) {
    }
    return out
}

fun save(ctx: Context, items: List<MxListEntry>) {
    val arr = JSONArray()
    for (it in items) arr.put(JSONObject().put("t", it.text).put("d", it.done))
    ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString("mx_list_items", arr.toString()).apply()
}
}

@Composable
fun MxListScreen() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val items = remember { mutableStateListOf<MxListEntry>().apply { addAll(MxListStore.load(ctx)) } }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val add: () -> Unit = {
        val t = text.trim()
        if (t.isEmpty()) {
            error = "Pehle kuch likho ✍️"
        } else {
            items.add(0, MxListEntry(t, false))
            MxListStore.save(ctx, items)
            text = ""
            error = ""
        }
    }
    val done = items.count { it.done }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = KitContentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            val shape = RoundedCornerShape(Kit.Radius + 4.dp)
            Column(Modifier.fillMaxWidth().shadow(Kit.Elevation, shape).clip(shape).background(Kit.headerBrush).padding(20.dp)) {
                Text(if (items.isEmpty()) "Shuru karte hain ✨" else if (done == items.size) "Sab ho gaya! 🎉" else "Aaj ka plan",
                    style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text("${done} / ${items.size} kaam poore", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
                Spacer(Modifier.height(14.dp))
                val p = if (items.isEmpty()) 0f else done.toFloat() / items.size
                LinearProgressIndicator(
                    progress = { p },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.28f)
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatChip("${items.size}", "Kul", Modifier.weight(1f), onHeader = true)
                    StatChip("$done", "Ho gaye", Modifier.weight(1f), onHeader = true)
                    StatChip("${items.size - done}", "Baaki", Modifier.weight(1f), onHeader = true)
                }
            }
        }
        item {
            AppCard(padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; error = "" },
                        modifier = Modifier.weight(1f),
                        label = { Text("Naya item") },
                        placeholder = { Text("Kya karna hai?") },
                        singleLine = true,
                        isError = error.isNotEmpty(),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = cs.primary,
                            unfocusedBorderColor = cs.outline,
                            focusedContainerColor = cs.surface,
                            unfocusedContainerColor = cs.surfaceVariant
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { add() })
                    )
                    Spacer(Modifier.width(10.dp))
                    KitFab(onClick = add, symbol = "+", modifier = Modifier.padding(top = 6.dp))
                }
                if (error.isNotEmpty()) {
                    Text(error, color = cs.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
                }
            }
        }
        if (items.isEmpty()) {
            item { EmptyState("📝", "List abhi khali hai", "Upar likho aur ＋ dabao — sab isi phone mein save rahega") }
        } else {
            item { SectionTitle("Saare items · ${items.size}") }
        }
        itemsIndexed(items) { index, item ->
            AnimatedItem(index) {
                AppCard(
                    padding = 14.dp,
                    onClick = {
                        items[index] = item.copy(done = !item.done)
                        MxListStore.save(ctx, items)
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (item.done) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Kit.Success), contentAlignment = Alignment.Center) {
                                Text("✓", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Box(Modifier.size(30.dp).clip(CircleShape).border(2.dp, cs.outline, CircleShape))
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            item.text,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                            color = if (item.done) cs.onSurfaceVariant else cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(cs.surfaceVariant).clickable {
                                items.removeAt(index)
                                MxListStore.save(ctx, items)
                            },
                            contentAlignment = Alignment.Center
                        ) { Text("🗑", fontSize = 16.sp) }
                    }
                }
            }
        }
    }
}
