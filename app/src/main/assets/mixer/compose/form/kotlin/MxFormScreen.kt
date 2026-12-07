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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

data class MxFormEntry(val name: String, val phone: String, val email: String, val age: Int)

object MxFormStore {
    val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun load(ctx: Context): List<MxFormEntry> {
        val out = ArrayList<MxFormEntry>()
        try {
            val arr = JSONArray(ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getString("mx_form_entries", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(MxFormEntry(o.optString("n"), o.optString("p"), o.optString("e"), o.optInt("a")))
            }
        } catch (e: Exception) {
        }
        return out
    }

    fun save(ctx: Context, list: List<MxFormEntry>) {
        val arr = JSONArray()
        for (f in list) arr.put(JSONObject().put("n", f.name).put("p", f.phone).put("e", f.email).put("a", f.age))
        ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString("mx_form_entries", arr.toString()).apply()
    }
}

@Composable
fun MxFormField(value: String, onChange: (String) -> Unit, label: String, error: String, type: KeyboardType) {
    val cs = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = error.isNotEmpty(),
        supportingText = if (error.isNotEmpty()) ({ Text("⚠ " + error) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = cs.primary,
            unfocusedBorderColor = cs.outline,
            focusedContainerColor = cs.surface,
            unfocusedContainerColor = cs.surfaceVariant,
            errorContainerColor = cs.surface
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun MxFormScreen() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val entries = remember { mutableStateListOf<MxFormEntry>().apply { addAll(MxFormStore.load(ctx)) } }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var age by remember { mutableStateOf("") }
    var eName by remember { mutableStateOf("") }
    var ePhone by remember { mutableStateOf("") }
    var eEmail by remember { mutableStateOf("") }
    var eAge by remember { mutableStateOf("") }
    var askClear by remember { mutableStateOf(false) }

    val submit: () -> Unit = {
        eName = if (name.trim().length < 2) "Naam kam se kam 2 akshar ka ho" else ""
        ePhone = if (!Regex("^[0-9]{10}$").matches(phone.trim())) "Phone 10 digit ka hona chahiye" else ""
        eEmail = if (!MxFormStore.EMAIL.matches(email.trim())) "Sahi email daalo (jaise naam@gmail.com)" else ""
        val a = age.trim().toIntOrNull()
        eAge = if (a == null || a < 1 || a > 120) "Umar 1 se 120 ke beech number ho" else ""
        if (eName.isEmpty() && ePhone.isEmpty() && eEmail.isEmpty() && eAge.isEmpty() && a != null) {
            entries.add(0, MxFormEntry(name.trim(), phone.trim(), email.trim(), a))
            MxFormStore.save(ctx, entries)
            name = ""; phone = ""; email = ""; age = ""
            Toast.makeText(ctx, "Save ho gaya ✅", Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = KitContentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AppCard(padding = 18.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Kit.headerBrush), contentAlignment = Alignment.Center) {
                        Text("📋", fontSize = 22.sp)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("Form bharo", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                        Text("Sab details sahi bharo, phir Submit", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MxFormField(name, { name = it; eName = "" }, "👤 Naam", eName, KeyboardType.Text)
                    MxFormField(phone, { v -> phone = v.filter { it.isDigit() }.take(10); ePhone = "" }, "📞 Phone (10 digit)", ePhone, KeyboardType.Phone)
                    MxFormField(email, { email = it; eEmail = "" }, "✉️ Email", eEmail, KeyboardType.Email)
                    MxFormField(age, { v -> age = v.filter { it.isDigit() }.take(3); eAge = "" }, "🎂 Umar (age)", eAge, KeyboardType.Number)
                }
                Spacer(Modifier.height(16.dp))
                PrimaryButton("✔ Submit", onClick = submit, modifier = Modifier.fillMaxWidth())
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                SectionTitle("Saved entries · ${entries.size}", modifier = Modifier.weight(1f))
                if (entries.isNotEmpty()) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(Kit.Danger.copy(alpha = 0.12f)).clickable { askClear = true }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) { Text("Sab clear", style = MaterialTheme.typography.labelLarge, color = Kit.Danger) }
                }
            }
        }
        if (entries.isEmpty()) {
            item { EmptyState("🗂️", "Abhi koi entry nahi", "Upar form bharo — har entry yahan card mein dikhegi") }
        }
        itemsIndexed(entries) { index, e ->
            AnimatedItem(index) {
                AppCard(padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                            Text(e.name.trim().take(1).uppercase().ifEmpty { "👤" }, style = MaterialTheme.typography.titleLarge, color = cs.primary)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(e.name, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false))
                                Spacer(Modifier.width(8.dp))
                                Text("${e.age} saal", style = MaterialTheme.typography.labelMedium, color = cs.primary,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer).padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("📞 ${e.phone}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                            Text("✉ ${e.email}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(cs.surfaceVariant).clickable {
                                entries.removeAt(index)
                                MxFormStore.save(ctx, entries)
                            },
                            contentAlignment = Alignment.Center
                        ) { Text("🗑", fontSize = 16.sp) }
                    }
                }
            }
        }
    }
    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            shape = RoundedCornerShape(28.dp),
            containerColor = cs.surface,
            icon = { Text("🗂️", fontSize = 28.sp) },
            title = { Text("Saari entries delete karein?", style = MaterialTheme.typography.titleLarge) },
            confirmButton = { TextButton(onClick = { entries.clear(); MxFormStore.save(ctx, entries); askClear = false }) { Text("Haan, clear", color = Kit.Danger, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Nahi") } }
        )
    }
}
