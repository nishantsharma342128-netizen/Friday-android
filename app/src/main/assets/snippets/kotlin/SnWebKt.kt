package __PKG__

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient

object SnWebKt {
    @SuppressLint("SetJavaScriptEnabled")
    fun setup(w: WebView, onProgress: (Int) -> Unit = {}) {
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.builtInZoomControls = true
        w.settings.displayZoomControls = false
        w.webViewClient = WebViewClient()
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(newProgress)
        }
    }

    fun back(w: WebView): Boolean = if (w.canGoBack()) { w.goBack(); true } else false
}
