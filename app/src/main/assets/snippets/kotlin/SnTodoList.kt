package __PKG__

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

data class SnTodoItem(val text: String, val done: Boolean = false)

@Composable
fun SnTodoList() {
    val items = remember { mutableStateListOf<SnTodoItem>() }
    var input by remember { mutableStateOf("") }
    Column(Modifier.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), label = { Text("Naya kaam") }, singleLine = true)
            Button(onClick = {
                if (input.isNotBlank()) { items.add(0, SnTodoItem(input.trim())); input = "" }
            }, Modifier.padding(start = 8.dp)) { Text("Add") }
        }
        LazyColumn {
            itemsIndexed(items) { i, item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(item.done, { items[i] = item.copy(done = it) })
                    Text(
                        item.text, Modifier.weight(1f),
                        textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None
                    )
                    TextButton(onClick = { items.removeAt(i) }) { Text("🗑") }
                }
            }
        }
    }
}
