package __PKG__

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun SnAppTheme(dark: Boolean, accent: Color = Color(0xFF7C3AED), content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(primary = accent, secondary = accent)
    else lightColorScheme(primary = accent, secondary = accent)
    MaterialTheme(colorScheme = scheme) {
        Surface(color = MaterialTheme.colorScheme.background, content = content)
    }
}
