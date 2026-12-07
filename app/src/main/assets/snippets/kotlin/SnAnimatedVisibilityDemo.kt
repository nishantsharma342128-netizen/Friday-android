package __PKG__

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SnAnimatedVisibilityDemo() {
    var show by remember { mutableStateOf(false) }
    Column(Modifier.padding(16.dp)) {
        Button(onClick = { show = !show }) { Text(if (show) "Chhupao" else "Dikhao") }
        AnimatedVisibility(visible = show, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Card(Modifier.padding(top = 12.dp)) {
                Text("Namaste! Main animate ho ke aaya 👋", Modifier.padding(16.dp))
            }
        }
    }
}
