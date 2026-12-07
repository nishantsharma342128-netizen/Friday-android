package __PKG__

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Note(val id: Long, val title: String, val body: String, val at: Long)

/** Saare notes ek JSON array mein SharedPreferences ke andar (naya sabse upar). */
class NoteStore(private val prefs: SharedPreferences) {
    fun load(): List<Note> {
        val out = mutableListOf<Note>()
        try {
            val a = JSONArray(prefs.getString("notes", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                var at = o.optLong("at", 0L)
                if (at == 0L) at = o.optLong("time", 0L)
                out.add(Note(o.optLong("id"), o.optString("title"), o.optString("body"), at))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun save(id: Long, title: String, body: String) {
        val a = JSONArray()
        a.put(JSONObject().put("id", id).put("title", title).put("body", body).put("at", System.currentTimeMillis()))
        for (n in load()) if (n.id != id) a.put(toJson(n))
        prefs.edit().putString("notes", a.toString()).apply()
    }

    fun delete(id: Long) {
        val a = JSONArray()
        for (n in load()) if (n.id != id) a.put(toJson(n))
        prefs.edit().putString("notes", a.toString()).apply()
    }

    private fun toJson(n: Note): JSONObject =
        JSONObject().put("id", n.id).put("title", n.title).put("body", n.body).put("at", n.at)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("app", Context.MODE_PRIVATE)
        val store = NoteStore(prefs)
        val startEditor = intent?.getStringExtra("screen") == "editor"
        setContent {
            val ctx = LocalContext.current
            val startDark = kitDark(ctx)
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", startDark)) }
            KitTheme(dark = dark) {
                NotesApp(store, startEditor, onToggleTheme = {
                    dark = !dark
                    prefs.edit().putBoolean("dark", dark).apply()
                })
            }
        }
    }
}

@Composable
fun NotesApp(store: NoteStore, startEditor: Boolean, onToggleTheme: () -> Unit) {
    // 0 = list screen, warna jis note ka id khula hai (naya note = naya id)
    var openId by rememberSaveable { mutableStateOf(if (startEditor) System.currentTimeMillis() else 0L) }
    var notes by remember { mutableStateOf(store.load()) }
    if (openId == 0L) {
        NoteListScreen(
            notes = notes,
            onOpen = { openId = it },
            onNew = { openId = System.currentTimeMillis() },
            onToggleTheme = onToggleTheme
        )
    } else {
        NoteEditorScreen(
            store = store,
            id = openId,
            existing = notes.firstOrNull { it.id == openId },
            onClose = {
                notes = store.load()
                openId = 0L
            }
        )
    }
}

fun agoText(at: Long): String {
    if (at <= 0L) return ""
    val m = maxOf(0L, System.currentTimeMillis() - at) / 60000L
    return when {
        m < 1 -> "abhi"
        m < 60 -> "$m min pehle"
        m < 60 * 24 -> "${m / 60} ghante pehle"
        m / (60 * 24) == 1L -> "kal"
        else -> "${m / (60 * 24)} din pehle"
    }
}

fun initialOf(title: String): String {
    val t = title.trim()
    if (t.isEmpty()) return "📝"
    return String(Character.toChars(Character.toUpperCase(t.codePointAt(0))))
}

@Composable
fun NoteListScreen(notes: List<Note>, onOpen: (Long) -> Unit, onNew: () -> Unit, onToggleTheme: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim().lowercase(Locale.getDefault())
    val shown = notes.filter {
        q.isEmpty() || it.title.lowercase(Locale.getDefault()).contains(q) || it.body.lowercase(Locale.getDefault()).contains(q)
    }
    val cs = MaterialTheme.colorScheme
    Scaffold(
        containerColor = cs.background,
        floatingActionButton = { KitFab(onClick = onNew, symbol = "＋", modifier = Modifier.navigationBarsPadding()) }
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding())) {
            GradientHeader(
                title = "Notes",
                subtitle = "Apne vichaar ✨",
                actions = { HeaderAction("🌙", onToggleTheme) }
            ) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatChip(value = notes.size.toString(), label = "notes", onHeader = true)
                    StatChip(value = notes.count { System.currentTimeMillis() - it.at < 7L * 24 * 3600 * 1000 }.toString(), label = "is hafte", onHeader = true)
                }
                Spacer(Modifier.height(18.dp))
            }
            // Search card, header ke upar thoda chadha hua
            AppCard(modifier = Modifier.padding(horizontal = 16.dp).offset(y = (-26).dp), padding = 6.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🔍", fontSize = 18.sp, modifier = Modifier.padding(start = 10.dp, end = 8.dp))
                    Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                        if (query.isEmpty()) Text("Notes mein dhoondo…", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                            cursorBrush = SolidColor(cs.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("✕", color = cs.onSurfaceVariant) }
                }
            }
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize().offset(y = (-26).dp), contentAlignment = Alignment.Center) {
                    if (notes.isEmpty()) EmptyState("📝", "Abhi koi note nahi", "Neeche ＋ dabao aur pehla note likho")
                    else EmptyState("🔎", "Kuch nahi mila", "Koi aur shabd try karo")
                }
            } else {
                SectionTitle("Saare notes", Modifier.padding(start = 16.dp).offset(y = (-16).dp))
                LazyColumn(
                    modifier = Modifier.fillMaxSize().offset(y = (-16).dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 110.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(shown, key = { _, n -> n.id }) { i, n ->
                        AnimatedItem(i) { NoteCard(n, onClick = { onOpen(n.id) }) }
                    }
                }
            }
        }
    }
}

@Composable
fun NoteCard(n: Note, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    AppCard(onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                Text(initialOf(n.title), fontSize = 18.sp, color = cs.primary, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (n.title.isEmpty()) "(bina title)" else n.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(agoText(n.at), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (n.body.isBlank()) "Khaali note" else n.body.trim().replace('\n', ' '),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun NoteEditorScreen(store: NoteStore, id: Long, existing: Note?, onClose: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var title by rememberSaveable(id) { mutableStateOf(existing?.title ?: "") }
    var body by rememberSaveable(id) { mutableStateOf(existing?.body ?: "") }
    var askDelete by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("EEEE, d MMM · h:mm a", Locale.getDefault()) }

    fun saveAndClose() {
        val t = title.trim()
        if (t.isNotEmpty() || body.isNotBlank()) store.save(id, t, body)
        onClose()
    }

    BackHandler { saveAndClose() }

    val words = body.trim().let { if (it.isEmpty()) 0 else it.split(Regex("\\s+")).size }
    Scaffold(
        containerColor = cs.background,
        topBar = {
            KitTopBar(title = if (existing == null) "Naya note" else "Note", onBack = { saveAndClose() }) {
                HeaderAction("📤") {
                    val s = Intent(Intent.ACTION_SEND)
                    s.type = "text/plain"
                    s.putExtra(Intent.EXTRA_TEXT, "$title\n\n$body")
                    context.startActivity(Intent.createChooser(s, "Share"))
                }
                Spacer(Modifier.width(6.dp))
                HeaderAction("🗑") { askDelete = true }
                Spacer(Modifier.width(6.dp))
                HeaderAction("✓") { saveAndClose() }
            }
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "$words shabd",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.primary,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer).padding(horizontal = 14.dp, vertical = 8.dp)
                )
                Spacer(Modifier.weight(1f))
                PrimaryButton("✓ Save", onClick = { saveAndClose() })
            }
        }
    ) { inner ->
        AppCard(modifier = Modifier.padding(inner).padding(16.dp).fillMaxSize(), padding = 20.dp) {
            Box {
                if (title.isEmpty()) Text("Title", style = MaterialTheme.typography.headlineMedium, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
                BasicTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (existing == null) fmt.format(Date()) else "Edit kiya: " + fmt.format(Date(existing.at)),
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant
            )
            HorizontalDivider(Modifier.padding(vertical = 14.dp), color = cs.outline.copy(alpha = 0.6f))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (body.isEmpty()) Text("Yahan likho…", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
                BasicTextField(
                    value = body,
                    onValueChange = {
                        body = it
                        // auto-save: likhte likhte save hota rahe
                        if (title.isNotBlank() || it.isNotBlank()) store.save(id, title.trim(), it)
                    },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface, lineHeight = 24.sp),
                    cursorBrush = SolidColor(cs.primary),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Note delete karein?") },
            text = { Text("Ye wapas nahi aayega.") },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = false
                    store.delete(id)
                    onClose()
                }) { Text("Delete", color = Kit.Danger) }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancel") } }
        )
    }
}
