package __PKG__

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SnSearchList(items: List<String>, onClick: (String) -> Unit = {}) {
    var q by remember { mutableStateOf("") }
    val shown = items.filter { it.contains(q.trim(), ignoreCase = true) }
    Column(Modifier.padding(12.dp)) {
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            label = { Text("🔍 Search") }, modifier = Modifier.fillMaxWidth()
        )
        if (shown.isEmpty()) Text("Kuch nahi mila", Modifier.padding(16.dp))
        LazyColumn {
            items(shown) { item ->
                Text(item, Modifier.fillMaxWidth().clickable { onClick(item) }.padding(14.dp))
                HorizontalDivider()
            }
        }
    }
}
