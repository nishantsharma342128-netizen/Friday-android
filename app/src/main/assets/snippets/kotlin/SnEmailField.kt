package __PKG__

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType

private val SnEmailRegex = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

fun snIsEmail(s: String) = SnEmailRegex.matches(s.trim())

@Composable
fun SnEmailField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val bad = value.isNotEmpty() && !snIsEmail(value)
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("Email") },
        singleLine = true,
        isError = bad,
        supportingText = { if (bad) Text("Email sahi nahi hai") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = modifier.fillMaxWidth()
    )
}
