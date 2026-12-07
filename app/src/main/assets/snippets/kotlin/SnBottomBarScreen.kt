package __PKG__

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
fun SnBottomBarScreen(
    tabs: List<Pair<String, String>> = listOf("🏠" to "Home", "🔍" to "Search", "👤" to "Profile")
) {
    var sel by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { i, (emoji, label) ->
                NavigationBarItem(
                    selected = sel == i,
                    onClick = { sel = i },
                    icon = { Text(emoji) },
                    label = { Text(label) }
                )
            }
        }
    }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
            Text("${tabs[sel].second} screen", style = MaterialTheme.typography.headlineMedium)
        }
    }
}
