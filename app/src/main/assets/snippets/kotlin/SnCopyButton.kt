package __PKG__

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
fun SnCopyButton(text: String, label: String = "📋 Copy") {
    val context = LocalContext.current
    FilledTonalButton(onClick = {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("text", text))
        Toast.makeText(context, "Copy ho gaya ✅", Toast.LENGTH_SHORT).show()
    }) { Text(label) }
}
