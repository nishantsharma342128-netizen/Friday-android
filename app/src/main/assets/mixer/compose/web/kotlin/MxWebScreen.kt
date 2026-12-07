package __PKG__

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

fun MxWebFix(input: String): String {
    val t = input.trim()
    if (t.isEmpty()) return "https://www.google.com"
    if (t.startsWith("http://") || t.startsWith("https://")) return t
    if (t.contains(".") && !t.contains(" ")) return "https://$t"
    return "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8")
}

@Composable
fun MxWebPill(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(50))
            .background(if (MaterialTheme.colorScheme.background.luminance() < 0.5f) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color.White else MaterialTheme.colorScheme.primary, maxLines = 1)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MxWebScreen() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app", Context.MODE_PRIVATE) }
    val start = remember { prefs.getString("mx_web_last", "https://www.google.com") ?: "https://www.google.com" }
    var url by remember { mutableStateOf(start) }
    var loading by remember { mutableStateOf(true) }
    var progress by remember { mutableStateOf(0f) }
    var canBack by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, u: String?, favicon: Bitmap?) {
                    loading = true
                    error = ""
                    if (u != null) url = u
                }
                override fun onPageFinished(view: WebView?, u: String?) {
                    loading = false
                    canBack = view?.canGoBack() == true
                    if (u != null) {
                        url = u
                        prefs.edit().putString("mx_web_last", u).apply()
                    }
                }
                @Suppress("DEPRECATION")
                override fun onReceivedError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {
                    loading = false
                    error = "Page nahi khula: " + (description ?: "net check karo")
                }
            }
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress / 100f
                }
            }
            loadUrl(start)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            web.stopLoading()
            web.destroy()
        }
    }
    BackHandler(enabled = canBack) {
        web.goBack()
        canBack = web.canGoBack()
    }
    var field by remember { mutableStateOf(start) }
    val go: () -> Unit = {
        val u = MxWebFix(field)
        field = u
        web.loadUrl(u)
    }
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppCard(padding = 6.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
                    Text(if (field.startsWith("https://")) "🔒" else "🌐", fontSize = 17.sp)
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (field.isEmpty()) Text("URL ya search likho", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                    BasicTextField(
                        value = field,
                        onValueChange = { field = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { go() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Kit.headerBrush)
                        .clickable { go() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("➜", fontSize = 18.sp, color = Color.White)
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MxWebPill("‹ Peeche", enabled = canBack, modifier = Modifier.weight(1f)) { if (web.canGoBack()) web.goBack() }
            MxWebPill("🔄 Reload", modifier = Modifier.weight(1f)) { web.reload() }
            MxWebPill("🏠 Google", modifier = Modifier.weight(1f)) { field = "https://www.google.com"; go() }
        }
        if (loading) {
            LinearProgressIndicator(
                progress = { progress },
                color = cs.primary,
                trackColor = cs.primaryContainer,
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50))
            )
        }
        if (error.isNotEmpty()) {
            Text(
                "⚠️ " + error,
                style = MaterialTheme.typography.bodyMedium,
                color = cs.error,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.error.copy(alpha = 0.10f)).padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
        val shape = RoundedCornerShape(Kit.Radius)
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(shape)
                .background(cs.surface)
                .border(1.dp, cs.outline.copy(alpha = 0.6f), shape)
        ) {
            AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
        }
    }
}
