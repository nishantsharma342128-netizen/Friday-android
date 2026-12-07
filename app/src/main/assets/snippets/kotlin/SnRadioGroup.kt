package __PKG__

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
fun SnRadioGroup(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Column {
        options.forEach { o ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = o == selected, onClick = { onSelect(o) }),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = o == selected, onClick = { onSelect(o) })
                Text(o)
            }
        }
    }
}
