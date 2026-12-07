package __PKG__

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun SnAnimateStateBox() {
    var on by remember { mutableStateOf(false) }
    val color by animateColorAsState(if (on) Color(0xFF10B981) else Color(0xFF7C3AED), label = "c")
    val size by animateDpAsState(if (on) 180.dp else 120.dp, animationSpec = spring(), label = "s")
    Box(
        Modifier.size(size).clip(RoundedCornerShape(24.dp)).background(color).clickable { on = !on },
        contentAlignment = Alignment.Center
    ) { Text(if (on) "ON ✅" else "Tap karo", color = Color.White) }
}
