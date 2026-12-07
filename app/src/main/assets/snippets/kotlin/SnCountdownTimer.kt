package __PKG__

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun SnCountdownTimer(seconds: Int = 60, onFinish: () -> Unit = {}) {
    var left by remember { mutableIntStateOf(seconds) }
    var running by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        while (running && left > 0) {
            delay(1000)
            left--
        }
        if (running && left == 0) { running = false; onFinish() }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("%02d:%02d".format(left / 60, left % 60), style = MaterialTheme.typography.displayMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { if (left == 0) left = seconds; running = !running }) { Text(if (running) "Pause" else "Start") }
            OutlinedButton(onClick = { running = false; left = seconds }) { Text("Reset") }
        }
    }
}
