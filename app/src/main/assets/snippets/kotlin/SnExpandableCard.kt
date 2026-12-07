package __PKG__

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SnExpandableCard(title: String, body: String) {
    var open by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(8.dp).clickable { open = !open }) {
        Column(Modifier.padding(16.dp).animateContentSize()) {
            Row {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(if (open) "▲" else "▼")
            }
            if (open) Text(body, Modifier.padding(top = 8.dp))
        }
    }
}
