package __PKG__

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SnAvatarColors = listOf(0xFF7C3AED, 0xFF10B981, 0xFFF59E0B, 0xFFEF4444, 0xFF3B82F6, 0xFFDB2777)

@Composable
fun SnInitialsAvatar(name: String, size: Dp = 48.dp) {
    val initials = name.trim().split(" ").filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }
    val color = Color(SnAvatarColors[(name.hashCode() and 0x7fffffff) % SnAvatarColors.size])
    Box(Modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Text(initials.ifEmpty { "?" }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value / 2.6f).sp)
    }
}
