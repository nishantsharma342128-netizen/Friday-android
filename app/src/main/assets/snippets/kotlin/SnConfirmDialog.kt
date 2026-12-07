package __PKG__

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
fun SnConfirmDialog(title: String, message: String = "Pakka?", onYes: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = { onYes(); onDismiss() }) { Text("Haan") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Nahi") } }
    )
}
