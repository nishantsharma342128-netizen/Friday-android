package __PKG__

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun SnSwipeList(items: List<String>, onDelete: (String) -> Unit) {
    LazyColumn {
        items(items, key = { it }) { item ->
            val state = rememberSwipeToDismissBoxState()
            if (state.currentValue != SwipeToDismissBoxValue.Settled) onDelete(item)
            SwipeToDismissBox(
                state = state,
                backgroundContent = {
                    Box(Modifier.fillMaxSize().background(Color(0xFFEF4444)).padding(16.dp), contentAlignment = Alignment.CenterEnd) {
                        Text("🗑 Delete", color = Color.White)
                    }
                }
            ) {
                Text(
                    item,
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(16.dp)
                )
            }
        }
    }
}
