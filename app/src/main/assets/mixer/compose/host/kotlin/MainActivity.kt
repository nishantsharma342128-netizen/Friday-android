package __PKG__

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class MxItem(val id: String, val emoji: String, val title: String)

/** Screens picked in ISHA App Mixer (JARVIS). */
val MX_ITEMS = listOf<MxItem>(
/*@ITEMS*/
)
const val MX_TABS = __TABS__
const val MX_LOGIN = __LOGIN__

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MixApp() }
    }
}

@Composable
fun MixApp() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    val startDark = kitDark(ctx)
    var dark by remember { mutableStateOf(startDark) }
    val onDark: (Boolean) -> Unit = { v -> dark = v; prefs.edit().putBoolean("dark", v).apply() }
    var cur by remember { mutableStateOf((ctx as? android.app.Activity)?.intent?.getStringExtra("screen") ?: "home") }
    var locked by remember { mutableStateOf(MX_LOGIN) }
    val onUnlock: () -> Unit = { locked = false }
    KitTheme(dark = dark) {
        if (locked) {
            MxGate(onUnlock = onUnlock)
        } else {
            BackHandler(enabled = cur != "home") { cur = "home" }
            val item = MX_ITEMS.firstOrNull { it.id == cur }
            val tabs = (listOf(MxItem("home", "🏠", "Home")) + MX_ITEMS.take(4))
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    if (item != null) KitTopBar(item.emoji + "  " + item.title, onBack = if (MX_TABS) null else ({ cur = "home" }),
                        actions = { HeaderAction(if (dark) "☀️" else "🌙") { onDark(!dark) } })
                },
                bottomBar = {
                    if (MX_TABS && MX_ITEMS.isNotEmpty()) {
                        KitBottomBar(tabs.map { it.emoji to it.title }, tabs.indexOfFirst { it.id == cur }.coerceAtLeast(0)) { cur = tabs[it].id }
                    }
                }
            ) { inner ->
                Box(modifier = Modifier.padding(inner).fillMaxSize()) {
                    when (cur) {
/*@ROUTES*/
                        else -> MxHome(dark = dark, onDark = { onDark(!dark) }, onOpen = { cur = it })
                    }
                }
            }
        }
    }
}

@Composable
fun MxHome(dark: Boolean, onDark: () -> Unit, onOpen: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize()) {
        GradientHeader(
            title = stringResource(R.string.app_name),
            subtitle = "Namaste 👋",
            actions = { HeaderAction(if (dark) "☀️" else "🌙", onDark) }
        ) {
            Spacer(Modifier.height(14.dp))
            Text("${MX_ITEMS.size} screens · kisi pe tap karo ✨", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(MX_ITEMS) { i, item ->
                AnimatedItem(i) { FeatureCard(item.emoji, item.title, "Kholo  →", onClick = { onOpen(item.id) }) }
            }
        }
    }
}

@Composable
fun MxGate(onUnlock: () -> Unit) {
/*@GATE*/
}
