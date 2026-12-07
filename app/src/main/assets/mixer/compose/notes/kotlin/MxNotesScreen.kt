package __PKG__

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class MxNotesNote(val id: Long, val title: String, val body: String, val time: Long)

object MxNotesStore {
    fun load(ctx: Context): List<MxNotesNote> {
        val out = ArrayList<MxNotesNote>()
        try {
            val arr = JSONArray(ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getString("mx_notes_data", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(MxNotesNote(o.optLong("id"), o.optString("title"), o.optString("body"), o.optLong("time")))
            }
        } catch (e: Exception) {
        }
        return out.sortedByDescending { it.time }
    }

    fun save(ctx: Context, notes: List<MxNotesNote>) {
        val arr = JSONArray()
        for (n in notes) arr.put(JSONObject().put("id", n.id).put("title", n.title).put("body", n.body).put("time", n.time))
        ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString("mx_notes_data", arr.toString()).apply()
    }

    fun date(t: Long): String = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(t))
}

@Composable
fun MxNotesScreen() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val notes = remember { mutableStateListOf<MxNotesNote>().apply { addAll(MxNotesStore.load(ctx)) } }
    // -1 = list screen, 0 = new note, else editing note id
    var editing by remember { mutableStateOf(-1L) }
    if (editing == -1L) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = KitContentPadding,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Mere Notes", style = MaterialTheme.typography.headlineMedium, color = cs.onBackground)
                            Text(if (notes.isEmpty()) "Pehla note likho" else "${notes.size} notes · sab is phone mein",
                                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        }
                    }
                }
                if (notes.isEmpty()) {
                    item { EmptyState("🗒️", "Abhi koi note nahi", "Neeche ＋ dabao aur apna pehla note likho") }
                }
                itemsIndexed(notes, key = { _, n -> n.id }) { index, n ->
                    AnimatedItem(index) {
                        AppCard(onClick = { editing = n.id }, padding = 16.dp) {
                            Row(verticalAlignment = Alignment.Top) {
                                val letter = n.title.trim().take(1).uppercase()
                                Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                                    Text(if (letter.isEmpty()) "📝" else letter, style = MaterialTheme.typography.titleLarge, color = cs.primary)
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(n.title.ifBlank { "(Bina title)" }, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val first = n.body.lineSequence().firstOrNull { it.isNotBlank() } ?: ""
                                    if (first.isNotEmpty()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(first, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = cs.onSurfaceVariant)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text("🕒 " + MxNotesStore.date(n.time), style = MaterialTheme.typography.labelMedium, color = cs.primary)
                                }
                                Text("›", fontSize = 24.sp, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            KitFab(onClick = { editing = 0L }, symbol = "+", modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp))
        }
    } else {
        val existing = notes.firstOrNull { it.id == editing }
        MxNotesEditor(
            note = existing,
            onSave = { title, body ->
                val now = System.currentTimeMillis()
                if (existing == null) {
                    notes.add(0, MxNotesNote(now, title, body, now))
                } else {
                    val i = notes.indexOfFirst { it.id == existing.id }
                    if (i >= 0) notes.removeAt(i)
                    notes.add(0, existing.copy(title = title, body = body, time = now))
                }
                MxNotesStore.save(ctx, notes)
                Toast.makeText(ctx, "Save ho gaya ✅", Toast.LENGTH_SHORT).show()
                editing = -1L
            },
            onDelete = {
                if (existing != null) {
                    notes.removeAll { it.id == existing.id }
                    MxNotesStore.save(ctx, notes)
                    Toast.makeText(ctx, "Note delete ho gaya", Toast.LENGTH_SHORT).show()
                }
                editing = -1L
            },
            onBack = { editing = -1L }
        )
    }
}

@Composable
private fun MxNotesDangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Kit.ButtonRadius)
    Box(
        modifier.height(52.dp).clip(shape).background(Kit.Danger.copy(alpha = 0.12f)).clickable(onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = Kit.Danger) }
}

@Composable
fun MxNotesEditor(note: MxNotesNote?, onSave: (String, String) -> Unit, onDelete: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var title by remember(note?.id) { mutableStateOf(note?.title ?: "") }
    var body by remember(note?.id) { mutableStateOf(note?.body ?: "") }
    var askDelete by remember { mutableStateOf(false) }
    BackHandler { onBack() }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer).clickable { onBack() }.padding(horizontal = 16.dp, vertical = 10.dp)
            ) { Text("← Notes", style = MaterialTheme.typography.labelLarge, color = cs.primary) }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                if (note != null) "✏️ " + MxNotesStore.date(note.time) else "✨ Naya note",
                style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(14.dp))
        AppCard(modifier = Modifier.weight(1f), padding = 14.dp) {
            KitTextField(value = title, onValueChange = { title = it }, label = "Title", placeholder = "Note ka naam")
            Spacer(Modifier.height(10.dp))
            KitTextField(
                value = body, onValueChange = { body = it }, label = "Note likho…", singleLine = false, minLines = 6,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.height(6.dp))
            Text("${body.length} akshar", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                modifier = Modifier.align(Alignment.End))
        }
        Spacer(modifier = Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton("💾 Save", onClick = {
                if (title.isBlank() && body.isBlank()) Toast.makeText(ctx, "Khali note save nahi hoga", Toast.LENGTH_SHORT).show()
                else onSave(title.trim(), body)
            }, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(10.dp))
            if (note == null) {
                OutlineButton("Cancel", onClick = onBack, modifier = Modifier.weight(0.7f))
            } else {
                MxNotesDangerButton("🗑 Delete", onClick = { askDelete = true }, modifier = Modifier.weight(0.7f))
            }
        }
    }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = cs.surface,
            icon = { Text("🗑", fontSize = 28.sp) },
            title = { Text("Note delete karein?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("Ye wapas nahi aayega.", color = cs.onSurfaceVariant) },
            confirmButton = { TextButton(onClick = { askDelete = false; onDelete() }) { Text("Haan, delete", color = Kit.Danger, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Nahi") } }
        )
    }
}
