package __PKG__

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

@Composable
fun SnTabs(titles: List<String>, content: @Composable (Int) -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    Column {
        TabRow(selectedTabIndex = selected) {
            titles.forEachIndexed { i, t ->
                Tab(selected = selected == i, onClick = { selected = i }, text = { Text(t) })
            }
        }
        content(selected)
    }
}
