package __PKG__

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

@Composable
fun SnSnackbarScreen() {
    val host = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Item hai") }
    Scaffold(snackbarHost = { SnackbarHost(host) }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
            Button(onClick = {
                status = "Delete ho gaya"
                scope.launch {
                    val r = host.showSnackbar("Item delete hua", actionLabel = "Undo")
                    if (r == SnackbarResult.ActionPerformed) status = "Wapas aa gaya"
                }
            }) { Text("$status — Delete") }
        }
    }
}
