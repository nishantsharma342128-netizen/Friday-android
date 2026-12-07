package __PKG__

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun SnQuizCard(question: String, options: List<String>, correct: Int, onAnswered: (Boolean) -> Unit) {
    var picked by remember(question) { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(question, style = MaterialTheme.typography.titleLarge)
        options.forEachIndexed { i, o ->
            val color = when {
                picked == -1 -> MaterialTheme.colorScheme.primary
                i == correct -> Color(0xFF16A34A)
                i == picked -> Color(0xFFDC2626)
                else -> Color.Gray
            }
            Button(
                onClick = { if (picked == -1) { picked = i; onAnswered(i == correct) } },
                colors = ButtonDefaults.buttonColors(containerColor = color),
                modifier = Modifier.fillMaxWidth()
            ) { Text(o) }
        }
        if (picked != -1) Text(if (picked == correct) "✅ Sahi jawab!" else "❌ Galat. Sahi: ${options[correct]}")
    }
}
